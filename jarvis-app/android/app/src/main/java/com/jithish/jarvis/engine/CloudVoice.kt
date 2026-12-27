package com.jithish.jarvis.engine

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import com.jithish.jarvis.core.CloudVoices
import com.jithish.jarvis.core.SpeechRequest
import com.jithish.jarvis.core.VoiceText
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.sqrt

/**
 * 0.8.0: a plug-in cloud voice (ElevenLabs, or the owner's own speech server). Each sentence is
 * fetched as raw sound and played while it's still arriving, and the next sentence is fetched
 * while this one plays, so there are no gaps. If the service fails, the sentence is spoken by
 * the voice on the phone instead, so JARVIS never goes silent.
 */
class CloudSpeaker(
    private val onUtteranceDone: () -> Unit,
    private val fallback: (String) -> Unit,
    private val onProblem: (String) -> Unit,
    /** 4.0.0: where the character reads its mouth. */ private val lips: com.jithish.jarvis.persona.LipTrack = com.jithish.jarvis.persona.LipTrack(),
) {
    @Volatile var level: Float = 0f; private set
    @Volatile var volume = 1f
    private val http = OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).build()
    private val fetchers = Executors.newFixedThreadPool(2) { r -> Thread(r, "jarvis-cloud-voice") }
    private val player = Executors.newSingleThreadExecutor { r -> Thread(r, "jarvis-cloud-audio").apply { priority = Thread.MAX_PRIORITY } }
    private val epoch = AtomicInteger(0)
    private val pending = AtomicInteger(0)
    @Volatile private var track: AudioTrack? = null
    private var trackRate = 0
    @Volatile private var written = 0L
    /** How long the last first sound took to arrive, for Settings. */
    @Volatile var lastFirstSoundMs: Long = -1; private set

    val isSpeaking: Boolean get() = pending.get() > 0

    /** 4.1.0: opens the line to the voice service while the owner is still talking, so the first words don't wait for it. Nothing is asked and no key is sent. */
    fun warm(like: SpeechRequest) {
        val now = SystemClock.elapsedRealtime(); if (now - warmedAt < 20_000) return; warmedAt = now
        val base = like.url.substringBefore('?').let { u -> u.substringBefore("://") + "://" + u.substringAfter("://").substringBefore('/') + "/" }
        fetchers.execute { runCatching { http.newCall(Request.Builder().url(base).head().build()).execute().close() } }
    }
    @Volatile private var warmedAt = -60_000L

    private object End
    private class Failed(val why: String)

    /** Speaks [text]; [request] builds the cloud request for one piece of it. */
    fun speak(text: String, request: (String) -> SpeechRequest?) {
        val e = epoch.get()
        for (piece in VoiceText.pieces(VoiceText.clean(text), max = 220)) {
            val req = request(piece)
            if (req == null) { fallback(piece); continue }
            pending.incrementAndGet()
            val queue = LinkedBlockingQueue<Any>()
            val asked = SystemClock.elapsedRealtime()
            fetchers.execute { fetch(req, queue, e) }
            player.execute { play(queue, req.sampleRate, e, piece, asked) }
        }
    }

    private val sender = Executors.newSingleThreadExecutor { r -> Thread(r, "jarvis-voice-away") }
    /** 4.0.0: the same voice for another loudspeaker: nothing is played here. */
    fun send(text: String, request: (String) -> SpeechRequest?, out: (ShortArray, Int, String?) -> Unit, failed: (String) -> Unit) {
        val e = epoch.get()
        for (piece in VoiceText.pieces(VoiceText.clean(text), max = 220)) {
            val req = request(piece); if (req == null) { sender.execute { if (epoch.get() == e) failed(piece) }; continue }
            val queue = LinkedBlockingQueue<Any>(); fetchers.execute { fetch(req, queue, e) }
            sender.execute { var first = true
                while (epoch.get() == e) { val x = queue.poll(15, TimeUnit.SECONDS) ?: break
                    if (x === End) break; if (x is Failed) { onProblem(x.why); if (first) failed(piece); break }
                    val b = x as ByteArray; out(ShortArray(b.size / 2) { ((b[2 * it + 1].toInt() shl 8) or (b[2 * it].toInt() and 0xff)).toShort() }, req.sampleRate, if (first) piece else null); first = false } }
        }
    }

    private fun fetch(req: SpeechRequest, queue: LinkedBlockingQueue<Any>, e: Int) {
        if (epoch.get() != e) { queue.put(End); return }
        val builder = Request.Builder().url(req.url).post(req.body.toString().toRequestBody("application/json".toMediaType()))
        req.headers.forEach { (k, v) -> builder.header(k, v) }
        try {
            http.newCall(builder.build()).execute().use { r ->
                if (!r.isSuccessful) { queue.put(Failed(CloudVoices.problem(r.code))); return }
                val src = r.body?.source() ?: run { queue.put(Failed(CloudVoices.problem(-1))); return }
                val buf = ByteArray(4096)
                var carry: Byte? = null
                while (epoch.get() == e) {
                    val n = src.read(buf)
                    if (n <= 0) break
                    // Keep whole 16-bit samples together.
                    var bytes = buf.copyOf(n)
                    carry?.let { c -> bytes = byteArrayOf(c) + bytes; carry = null }
                    if (bytes.size % 2 == 1) { carry = bytes.last(); bytes = bytes.copyOf(bytes.size - 1) }
                    if (bytes.isNotEmpty()) queue.put(bytes)
                }
            }
        } catch (t: Throwable) {
            queue.put(Failed(CloudVoices.problem(-1)))
            return
        }
        queue.put(End)
    }

    private fun play(queue: LinkedBlockingQueue<Any>, rate: Int, e: Int, text: String, asked: Long) {
        var played = false; val reads = com.jithish.jarvis.persona.Lips(rate)
        try {
            while (epoch.get() == e) {
                val item = queue.poll(15, TimeUnit.SECONDS) ?: break
                when (item) {
                    End -> break
                    is Failed -> {
                        onProblem(item.why)
                        if (!played) fallback(text)
                        break
                    }
                    is ByteArray -> {
                        if (!played) { lastFirstSoundMs = SystemClock.elapsedRealtime() - asked; android.util.Log.i("JarvisVoice", "cloud voice first sound in $lastFirstSoundMs ms") }
                        write(item, rate, e, reads, if (played) null else text)
                        played = true
                    }
                }
            }
        } finally {
            finish(e)
        }
    }

    private fun trackFor(rate: Int): AudioTrack {
        track?.let { if (trackRate == rate) return it; it.release() }
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(min, rate / 5 * 2))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        // 4.1.0: sound comes out from the first few hundredths of a second; by itself Android waits until the whole buffer is full.
        if (android.os.Build.VERSION.SDK_INT >= 31) runCatching { t.startThresholdInFrames = rate / 20 }
        track = t; trackRate = rate; written = 0
        return t
    }

    private fun write(bytes: ByteArray, rate: Int, e: Int, reads: com.jithish.jarvis.persona.Lips, words: String?) {
        if (epoch.get() != e) return
        val t = trackFor(rate)
        runCatching { t.setVolume(volume) }
        if (t.playState != AudioTrack.PLAYSTATE_PLAYING) {
            runCatching { t.play() }
            written = t.playbackHeadPosition.toLong() and 0xffffffffL
        }
        val shorts = ShortArray(bytes.size / 2)
        var sum = 0.0
        for (i in shorts.indices) {
            val v = ((bytes[2 * i + 1].toInt() shl 8) or (bytes[2 * i].toInt() and 0xff)).toShort()
            shorts[i] = v
            val f = v / 32768.0
            sum += f * f
        }
        if (shorts.isNotEmpty()) {
            val rms = sqrt(sum / shorts.size).toFloat()
            level = level * 0.55f + (rms * 4.5f).coerceIn(0f, 1f) * 0.45f
        }
        // When this sound will come out of the loudspeaker, so the character's mouth moves with it.
        val at = SystemClock.uptimeMillis() + (written - (t.playbackHeadPosition.toLong() and 0xffffffffL)).coerceAtLeast(0) * 1000 / rate + com.jithish.jarvis.persona.LipTrack.EAR
        if (words != null) lips.begin(at, words); val mouths = ArrayList<com.jithish.jarvis.persona.Mouth>(); reads.hear(shorts) { mouths += it }; lips.follow(at, mouths)
        var off = 0
        while (off < shorts.size && epoch.get() == e) {
            val w = t.write(shorts, off, shorts.size - off)
            if (w <= 0) break
            off += w; written += w
        }
    }

    private fun finish(e: Int) {
        if (epoch.get() != e) return
        track?.let { t ->
            var waited = 0
            while (epoch.get() == e && waited < 3000 && (t.playbackHeadPosition.toLong() and 0xffffffffL) < written) {
                level *= 0.8f; Thread.sleep(20); waited += 20
            }
        }
        if (epoch.get() != e) return
        if (pending.decrementAndGet() <= 0) {
            pending.set(0); level = 0f
            track?.let { t -> runCatching { t.stop() } }
            written = 0
            onUtteranceDone()
        }
    }

    fun stop() {
        epoch.incrementAndGet()
        pending.set(0)
        level = 0f
        track?.let { t -> runCatching { t.pause(); t.flush() } }
        written = 0
    }
}
