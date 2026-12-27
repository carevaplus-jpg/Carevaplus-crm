package com.jithish.jarvis.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.StatFs
import android.os.SystemClock
import com.jithish.jarvis.core.VoiceKind
import com.jithish.jarvis.core.VoicePack
import com.jithish.jarvis.core.VoicePacks
import com.jithish.jarvis.core.VoiceSpeaker
import com.jithish.jarvis.core.VoiceSpeed
import com.jithish.jarvis.core.VoiceText
import com.jithish.jarvis.core.softLimit
import com.jithish.jarvis.data.SettingsRepo
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.sqrt

data class VoicesState(
    val downloadingId: String? = null,
    val progress: Float = 0f,
    val unpacking: Boolean = false,
    val installed: Set<String> = emptySet(),
    val message: String = "",
    val speed: String = "Not measured yet",
)

/** A voice ready to speak with: which pack, which speaker, and where its files are. */
data class NeuralChoice(val pack: VoicePack, val speaker: VoiceSpeaker, val dir: File) {
    val key: String get() = "${pack.id}:${dir.path}"
}

/**
 * Downloads and unpacks the neural voices. Nothing is downloaded until the owner taps Download.
 */
class VoiceManager(private val context: Context, private val settings: SettingsRepo) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val root = File(context.filesDir, "voices").apply { mkdirs() }
    private val http = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val _state = MutableStateFlow(VoicesState(installed = scan()))
    val state: StateFlow<VoicesState> = _state.asStateFlow()
    private var job: Job? = null

    private fun packDir(p: VoicePack) = File(File(root, p.id), p.folder)
    private fun isInstalled(p: VoicePack) = File(File(root, p.id), ".ready").exists() && File(packDir(p), p.modelFile).exists()
    private fun scan() = VoicePacks.all.filter { isInstalled(it) }.map { it.id }.toSet()

    /** The chosen voice if it's downloaded; null means use the phone's own voice. */
    fun choice(): NeuralChoice? {
        val (pack, speaker) = VoicePacks.resolve(settings.value.neuralVoice) ?: return null
        return if (isInstalled(pack)) NeuralChoice(pack, speaker, packDir(pack)) else null
    }

    fun setSpeed(text: String) = _state.update { it.copy(speed = text) }

    fun download(p: VoicePack) {
        if (job?.isActive == true) return
        job = scope.launch {
            val archive = File(root, "${p.id}.tar.bz2.part")
            val free = StatFs(root.path).availableBytes
            val need = (p.bytes - archive.length()) + p.bytes * 2
            if (free < need) {
                _state.update { it.copy(message = "Not enough free space: ${p.label} needs about ${need / 1_000_000} MB free while it unpacks.") }
                return@launch
            }
            _state.update { it.copy(downloadingId = p.id, progress = archive.length().toFloat() / p.bytes, message = "") }
            try {
                var have = archive.length()
                if (have < p.bytes) {
                    val req = Request.Builder().url(p.url).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
                    http.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) error("the download site answered ${resp.code}")
                        if (resp.code != 206) have = 0
                        val body = resp.body ?: error("empty download")
                        FileOutputStream(archive, have > 0).use { out ->
                            val buf = ByteArray(256 * 1024)
                            val input = body.byteStream()
                            var shown = 0L
                            while (isActive) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                have += n
                                if (have - shown > 1_000_000) { shown = have; _state.update { it.copy(progress = have.toFloat() / p.bytes) } }
                            }
                        }
                    }
                }
                if (!isActive) return@launch
                if (archive.length() != p.bytes) error("the file came out the wrong size (${archive.length()} of ${p.bytes} bytes); tap Download to resume")
                _state.update { it.copy(progress = 1f, unpacking = true) }
                val target = File(root, p.id)
                val tmp = File(root, "${p.id}.unpacking")
                tmp.deleteRecursively(); tmp.mkdirs()
                unpack(archive, tmp)
                if (!File(File(tmp, p.folder), p.modelFile).exists()) error("the voice files were not where expected")
                target.deleteRecursively()
                if (!tmp.renameTo(target)) error("couldn't move the voice into place")
                File(target, ".ready").writeText(p.bytes.toString())
                archive.delete()
                _state.update { it.copy(downloadingId = null, unpacking = false, installed = scan(), message = "${p.label} is ready.") }
                if (VoicePacks.resolve(settings.value.neuralVoice)?.first?.let { isInstalled(it) } != true) {
                    settings.update { it.copy(neuralVoice = VoicePacks.choiceId(p, p.speakers.first())) }
                }
            } catch (e: Exception) {
                _state.update { it.copy(downloadingId = null, unpacking = false, message = "Download stopped: ${e.message}. Tap Download to carry on.") }
            }
        }
    }

    fun cancel() { job?.cancel(); _state.update { it.copy(downloadingId = null, unpacking = false, message = "Download paused.") } }

    fun delete(p: VoicePack) {
        scope.launch {
            File(root, p.id).deleteRecursively(); File(root, "${p.id}.tar.bz2.part").delete()
            if (VoicePacks.resolve(settings.value.neuralVoice)?.first?.id == p.id) settings.update { it.copy(neuralVoice = "") }
            _state.update { it.copy(installed = scan(), message = "${p.label} deleted.") }
        }
    }

    /** Unpacks a .tar.bz2, refusing any entry that would land outside the target folder. */
    private fun unpack(archive: File, into: File) {
        val base = into.canonicalPath + File.separator
        TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(archive.inputStream(), 1 shl 16))).use { tar ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val e = tar.nextEntry ?: break
                val out = File(into, e.name)
                if (!out.canonicalPath.startsWith(base)) error("bad file name in the download")
                if (e.isDirectory) { out.mkdirs(); continue }
                if (e.isSymbolicLink || e.isLink) continue
                out.parentFile?.mkdirs()
                FileOutputStream(out).use { o -> while (true) { val n = tar.read(buf); if (n < 0) break; o.write(buf, 0, n) } }
            }
        }
    }
}

/**
 * Speaks with a neural voice on the phone. One thread makes the audio while another plays it,
 * so the next sentence is ready by the time the last one ends. [level] follows the real sound,
 * which the HUD uses to move with the voice.
 */
class NeuralSpeaker(
    private val onUtteranceDone: () -> Unit,
    private val fallback: (String) -> Unit,
    private val onSpeed: (String) -> Unit,
    /** 4.0.0: where the character reads its mouth. */ private val lips: com.jithish.jarvis.persona.LipTrack = com.jithish.jarvis.persona.LipTrack(),
) {
    @Volatile var level: Float = 0f; private set
    private val maker = Executors.newSingleThreadExecutor { r -> Thread(r, "jarvis-voice").apply { priority = Thread.MAX_PRIORITY - 1 } }
    private val player = Executors.newSingleThreadExecutor { r -> Thread(r, "jarvis-audio").apply { priority = Thread.MAX_PRIORITY } }
    private val epoch = AtomicInteger(0)
    private val pending = AtomicInteger(0)
    private var tts: OfflineTts? = null
    private var loadedKey: String? = null
    @Volatile private var track: AudioTrack? = null
    private var trackRate = 0
    @Volatile private var written = 0L
    private val speed = VoiceSpeed()

    val isSpeaking: Boolean get() = pending.get() > 0

    /** 0.7.0: loudness from the hour's mood, 0 to 1. */
    @Volatile var volume = 1f

    /** 0.8.0: short lines already made into sound, keyed by voice and text. */
    private val ready = java.util.concurrent.ConcurrentHashMap<String, Pair<FloatArray, Int>>()
    private fun readyKey(text: String, c: NeuralChoice) = "${c.key}/${c.speaker.sid}|${VoiceText.clean(text)}"

    fun hasReady(text: String, c: NeuralChoice) = ready.containsKey(readyKey(text, c))

    /** Makes [lines] into sound in the background, once per voice. */
    fun prepare(lines: List<String>, choice: NeuralChoice, rate: Float) {
        maker.execute {
            val engine = runCatching { ensure(choice) }.getOrNull() ?: return@execute
            for (line in lines) {
                val k = readyKey(line, choice)
                if (ready.containsKey(k)) continue
                val audio = runCatching { engine.generate(VoiceText.clean(line), choice.speaker.sid, rate.coerceIn(0.6f, 1.8f)) }.getOrNull() ?: continue
                if (audio.samples.isNotEmpty()) ready[k] = audio.samples to audio.sampleRate
            }
            if (ready.size > 40) ready.keys.take(ready.size - 40).forEach { ready.remove(it) }
        }
    }

    /** Loads the voice ahead of time so the first answer isn't delayed. */
    fun warm(choice: NeuralChoice) { maker.execute { runCatching { ensure(choice) } } }

    fun speak(text: String, choice: NeuralChoice, rate: Float) {
        val e = epoch.get()
        // 4.1.0: only when nothing is being said yet does the first piece have to be a short one.
        val first = pending.getAndIncrement() == 0
        ready[readyKey(text, choice)]?.let { (samples, sr) ->
            val gain = choice.pack.gain
            player.execute { play(samples, sr, e, gain, text) }
            player.execute { finish(e) }
            return
        }
        maker.execute {
            if (epoch.get() != e) return@execute
            val engine = runCatching { ensure(choice) }.onFailure { android.util.Log.e("JarvisVoice", "voice failed to load", it) }.getOrNull()
            if (engine == null) {
                fallback(text)
                player.execute { finish(e) }
                return@execute
            }
            for (piece in if (first) VoiceText.paced(VoiceText.clean(text), speed.ratio) else VoiceText.pieces(VoiceText.clean(text))) {
                if (epoch.get() != e) break
                val t0 = SystemClock.elapsedRealtime()
                val audio = runCatching { engine.generate(piece, choice.speaker.sid, rate.coerceIn(0.6f, 1.8f)) }.getOrNull()
                if (audio == null || audio.samples.isEmpty()) continue
                val ms = audio.samples.size * 1000L / audio.sampleRate
                val made = SystemClock.elapsedRealtime() - t0
                speed.add(made, ms)
                android.util.Log.i("JarvisVoice", "made $ms ms of speech in $made ms with ${choice.speaker.label}")
                onSpeed(speed.verdict())
                val samples = audio.samples; val sr = audio.sampleRate; val gain = choice.pack.gain
                player.execute { play(samples, sr, e, gain, piece) }
            }
            player.execute { finish(e) }
        }
    }

    /** 4.0.0: the same voice for another loudspeaker: nothing is played here. */
    fun send(text: String, choice: NeuralChoice, rate: Float, out: (ShortArray, Int, String?) -> Unit, failed: (String) -> Unit) {
        val e = epoch.get()
        maker.execute {
            val engine = runCatching { ensure(choice) }.getOrNull(); if (engine == null) { if (epoch.get() == e) failed(text); return@execute }
            for (piece in VoiceText.pieces(VoiceText.clean(text))) { if (epoch.get() != e) break
                val a = runCatching { engine.generate(piece, choice.speaker.sid, rate.coerceIn(0.6f, 1.8f)) }.getOrNull(); if (a == null || a.samples.isEmpty()) { failed(piece); continue }
                val all = ShortArray(a.samples.size) { (softLimit(a.samples[it] * choice.pack.gain).coerceIn(-1f, 1f) * 32000f).toInt().toShort() }
                // In pieces of half a second, so that a stop is heard at once.
                val step = a.sampleRate / 2; var i = 0; while (i < all.size && epoch.get() == e) { out(all.copyOfRange(i, minOf(i + step, all.size)), a.sampleRate, if (i == 0) piece else null); i += step } }
        }
    }

    fun stop() {
        epoch.incrementAndGet()
        pending.set(0)
        level = 0f
        track?.let { t -> runCatching { t.pause(); t.flush() } }
        written = 0
    }

    private fun ensure(c: NeuralChoice): OfflineTts {
        tts?.let { if (loadedKey == c.key) return it }
        tts?.release(); tts = null
        val d = c.dir.path + "/"
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val model = when (c.pack.kind) {
            VoiceKind.PIPER -> OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(model = d + c.pack.modelFile, tokens = d + "tokens.txt", dataDir = d + "espeak-ng-data"),
                numThreads = threads, debug = false, provider = "cpu",
            )
            VoiceKind.KOKORO -> OfflineTtsModelConfig(
                kokoro = OfflineTtsKokoroModelConfig(
                    model = d + c.pack.modelFile, voices = d + "voices.bin", tokens = d + "tokens.txt", dataDir = d + "espeak-ng-data",
                    lexicon = if (c.pack.lexicon.isNotBlank()) d + c.pack.lexicon else "", lang = "en",
                ),
                numThreads = threads, debug = false, provider = "cpu",
            )
        }
        val t0 = SystemClock.elapsedRealtime()
        val t = OfflineTts(config = OfflineTtsConfig(model = model, maxNumSentences = 1))
        tts = t; loadedKey = c.key
        android.util.Log.i("JarvisVoice", "loaded ${c.pack.id} in ${SystemClock.elapsedRealtime() - t0} ms, ${t.sampleRate()} Hz")
        return t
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
        if (android.os.Build.VERSION.SDK_INT >= 31) runCatching { t.startThresholdInFrames = rate / 20 }
        track = t; trackRate = rate; written = 0
        return t
    }

    private fun play(samples: FloatArray, rate: Int, e: Int, gain: Float, words: String) {
        if (epoch.get() != e) return
        val t = trackFor(rate)
        runCatching { t.setVolume(volume) }
        if (t.playState != AudioTrack.PLAYSTATE_PLAYING) {
            runCatching { t.play() }
            written = t.playbackHeadPosition.toLong() and 0xffffffffL
        }
        // All of it is made already, so the character's mouth is read ahead and waits for its moment.
        val at = SystemClock.uptimeMillis() + (written - (t.playbackHeadPosition.toLong() and 0xffffffffL)).coerceAtLeast(0) * 1000 / rate + com.jithish.jarvis.persona.LipTrack.EAR
        lips.put(at, com.jithish.jarvis.persona.Lips.of(ShortArray(samples.size) { (samples[it].coerceIn(-1f, 1f) * 32000f).toInt().toShort() }, rate), words)
        val step = rate / 50 // 20 ms
        val chunk = ShortArray(step)
        var i = 0
        // A short fade in and out, so pieces join without clicks.
        val fade = minOf(rate / 200, samples.size / 4)
        while (i < samples.size && epoch.get() == e) {
            val n = minOf(step, samples.size - i)
            var sum = 0.0
            for (k in 0 until n) {
                val idx = i + k
                var v = softLimit(samples[idx] * gain)
                if (idx < fade) v *= idx.toFloat() / fade
                val tail = samples.size - 1 - idx
                if (tail < fade) v *= tail.toFloat() / fade
                sum += v * v
                chunk[k] = (v.coerceIn(-1f, 1f) * 32000f).toInt().toShort()
            }
            val rms = sqrt(sum / n).toFloat()
            level = (level * 0.55f + (rms * 4.5f).coerceIn(0f, 1f) * 0.45f)
            val w = t.write(chunk, 0, n)
            if (w > 0) written += w
            i += n
        }
    }

    private fun finish(e: Int) {
        if (epoch.get() != e) return
        // Wait until the last of the sound has actually come out of the speaker.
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
}
