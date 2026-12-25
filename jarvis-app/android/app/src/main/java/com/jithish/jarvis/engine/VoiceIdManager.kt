package com.jithish.jarvis.engine

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.jithish.jarvis.core.JarvisJson
import com.jithish.jarvis.core.VoiceCheck
import com.jithish.jarvis.core.VoiceId
import com.jithish.jarvis.core.VoiceProfile
import com.jithish.jarvis.data.SecureStore
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class VoiceIdState(
    val modelReady: Boolean = false,
    val downloading: Boolean = false,
    val progress: Float = 0f,
    val enrolled: Boolean = false,
    /** During enrolment: which sample (1 to 5) we're on; 0 when not enrolling. */
    val sample: Int = 0,
    val recording: Boolean = false,
    val level: Float = 0f,
    val message: String = "",
    /** The last "Hey Jarvis" check: its score and whether it matched. */
    val lastScore: Float = 0f,
    val lastResult: VoiceCheck = VoiceCheck.Unknown,
    val threshold: Float = 0f,
)

/**
 * 0.7.0: Voice ID on the phone. Downloads a small speaker model (about 30 MB, once), learns the
 * owner's voice from five "Hey Jarvis" samples, and checks the "Hey Jarvis" that wakes JARVIS.
 * The samples are thrown away as soon as their fingerprint is made.
 */
class VoiceIdManager(private val context: Context, private val store: SecureStore) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dir = File(context.filesDir, "voiceid").apply { mkdirs() }
    private val model = File(dir, MODEL_FILE)
    private val http = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private var extractor: SpeakerEmbeddingExtractor? = null
    private val lock = Any()
    private var job: Job? = null

    var profile: VoiceProfile? = store.get(KEY)?.let { runCatching { JarvisJson.decodeFromString(VoiceProfile.serializer(), it) }.getOrNull() }
        private set

    private val _state = MutableStateFlow(VoiceIdState(modelReady = modelOk(), enrolled = profile != null, threshold = profile?.let { VoiceId.threshold(it) } ?: 0f))
    val state: StateFlow<VoiceIdState> = _state.asStateFlow()

    /** Set while enrolling, so the wake word lets go of the microphone. */
    @Volatile var usingMic = false
        private set

    private fun modelOk() = model.exists() && model.length() == MODEL_BYTES

    fun download() {
        if (job?.isActive == true) return
        job = scope.launch {
            val part = File(dir, "$MODEL_FILE.part")
            _state.update { it.copy(downloading = true, progress = part.length().toFloat() / MODEL_BYTES, message = "") }
            try {
                var have = part.length()
                val req = Request.Builder().url(MODEL_URL).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("the download site answered ${resp.code}")
                    if (resp.code != 206) have = 0
                    FileOutputStream(part, have > 0).use { out ->
                        val input = resp.body?.byteStream() ?: error("empty download")
                        val buf = ByteArray(128 * 1024)
                        var shown = 0L
                        while (isActive) {
                            val n = input.read(buf); if (n < 0) break
                            out.write(buf, 0, n); have += n
                            if (have - shown > 500_000) { shown = have; _state.update { it.copy(progress = have.toFloat() / MODEL_BYTES) } }
                        }
                    }
                }
                if (part.length() != MODEL_BYTES) error("the file came out the wrong size; tap Download to resume")
                if (sha256(part) != MODEL_SHA256) { part.delete(); error("the file didn't match its fingerprint, so it was deleted") }
                part.renameTo(model)
                _state.update { it.copy(downloading = false, progress = 1f, modelReady = true, message = "Voice ID is ready to learn your voice.") }
            } catch (e: Exception) {
                _state.update { it.copy(downloading = false, message = "Download stopped: ${e.message}") }
            }
        }
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input -> val b = ByteArray(1 shl 16); while (true) { val n = input.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun extractor(): SpeakerEmbeddingExtractor? = synchronized(lock) {
        extractor?.let { return it }
        if (!modelOk()) return null
        runCatching {
            SpeakerEmbeddingExtractor(config = SpeakerEmbeddingExtractorConfig(model = model.path, numThreads = 2, debug = false, provider = "cpu"))
        }.onFailure { android.util.Log.e("JarvisVoiceId", "speaker model failed to load", it) }.getOrNull()?.also { extractor = it }
    }

    /** The fingerprint of a 16 kHz clip, or null when the clip is too short or the model isn't there. */
    fun embed(pcm: ShortArray): FloatArray? {
        if (VoiceId.voicedSeconds(pcm) < VoiceId.MIN_SECONDS * 0.5f) return null
        val ex = extractor() ?: return null
        return synchronized(lock) {
            runCatching {
                val s = ex.createStream()
                s.acceptWaveform(VoiceId.toFloats(pcm), 16000)
                s.inputFinished()
                val v = if (ex.isReady(s)) ex.compute(s) else null
                s.release()
                v
            }.getOrNull()
        }
    }

    /** Checks the "Hey Jarvis" clip that just woke JARVIS. */
    fun check(pcm: ShortArray?): VoiceCheck {
        val p = profile ?: return VoiceCheck.Unknown
        if (pcm == null) return VoiceCheck.Unknown
        val e = embed(pcm) ?: return VoiceCheck.Unknown
        lastHeard = e
        val score = VoiceId.score(p, e)
        val result = VoiceId.check(p, e)
        android.util.Log.i("JarvisVoiceId", "wake voice score %.3f (needs %.3f): %s".format(score, VoiceId.threshold(p), result))
        _state.update { it.copy(lastScore = score, lastResult = result) }
        return result
    }

    /** The fingerprint of the last "Hey Jarvis", until the next one; never saved unless the owner says it was them. */
    @Volatile private var lastHeard: FloatArray? = null

    /** 3.0.0: "that was me": JARVIS learns from its mistake, so the same voice passes next time. */
    fun itsMe(): Boolean {
        val p = profile ?: return false; val e = lastHeard ?: return false
        val better = VoiceId.learn(p, e); lastHeard = null; profile = better
        store.put(KEY, JarvisJson.encodeToString(VoiceProfile.serializer(), better))
        _state.update { it.copy(lastResult = VoiceCheck.Owner, threshold = VoiceId.threshold(better), message = "Got it. I've learnt from that one.") }
        return true
    }

    /**
     * Records five "Hey Jarvis" samples, about 2.5 seconds each, and saves the voice profile.
     * Runs only while the owner has the Voice ID card open.
     */
    fun enroll() {
        if (job?.isActive == true) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            _state.update { it.copy(message = "JARVIS needs microphone permission first.") }; return
        }
        job = scope.launch {
            usingMic = true
            val samples = mutableListOf<FloatArray>()
            try {
                delay(700) // let the wake word close the microphone
                var tries = 0
                while (samples.size < VoiceId.SAMPLES && tries < VoiceId.SAMPLES + 4 && isActive) {
                    tries++
                    _state.update { it.copy(sample = samples.size + 1, recording = false, message = "Get ready…") }
                    delay(900)
                    _state.update { it.copy(recording = true, message = "Say \"Hey Jarvis\" now, in your normal voice.") }
                    val clip = record(2600)
                    _state.update { it.copy(recording = false, level = 0f) }
                    if (clip == null) { _state.update { it.copy(message = "The microphone isn't available. Close other apps using it and try again.") }; return@launch }
                    if (VoiceId.voicedSeconds(clip) < VoiceId.MIN_SECONDS) { _state.update { it.copy(message = "I didn't hear enough. Let's try that one again.") }; delay(1300); continue }
                    val e = withContext(Dispatchers.Default) { embed(clip) }
                    if (e == null) { _state.update { it.copy(message = "That sample didn't work. Let's try again.") }; delay(1300); continue }
                    samples += e
                    _state.update { it.copy(message = "Got it (${samples.size} of ${VoiceId.SAMPLES}).") }
                    delay(500)
                }
                val p = VoiceId.enroll(samples, MODEL_FILE)
                if (p == null) { _state.update { it.copy(sample = 0, message = "I couldn't learn your voice this time. Try again somewhere quieter.") }; return@launch }
                if (VoiceId.consistency(p) < 0.45f) { _state.update { it.copy(sample = 0, message = "Those samples sounded too different from each other. Try again somewhere quieter, with only you speaking.") }; return@launch }
                profile = p
                store.put(KEY, JarvisJson.encodeToString(VoiceProfile.serializer(), p))
                _state.update { it.copy(sample = 0, enrolled = true, threshold = VoiceId.threshold(p), message = "I know your voice now. Only you can open private things after \"Hey Jarvis\".") }
            } finally {
                usingMic = false
                _state.update { it.copy(recording = false, level = 0f) }
            }
        }
    }

    fun cancel() { job?.cancel(); usingMic = false; _state.update { it.copy(sample = 0, recording = false, downloading = false, message = "") } }

    /** Forgets the voice profile (the model stays, to learn again quickly). */
    fun forget() {
        profile = null
        store.put(KEY, null)
        _state.update { it.copy(enrolled = false, lastScore = 0f, lastResult = VoiceCheck.Unknown, message = "Voice profile deleted.") }
    }

    @Suppress("MissingPermission")
    private suspend fun record(ms: Int): ShortArray? = withContext(Dispatchers.IO) {
        val rate = 16000
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val r = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, rate)) }.getOrNull()
            ?: return@withContext null
        if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); return@withContext null }
        val out = ShortArray(rate * ms / 1000)
        try {
            r.startRecording()
            var got = 0
            val buf = ShortArray(1280)
            while (got < out.size && isActive) {
                val n = r.read(buf, 0, minOf(buf.size, out.size - got))
                if (n <= 0) break
                System.arraycopy(buf, 0, out, got, n); got += n
                var s = 0.0; for (k in 0 until n) { val v = buf[k].toDouble(); s += v * v }
                _state.update { it.copy(level = com.jithish.jarvis.core.MicLevel.meter(kotlin.math.sqrt(s / n).toFloat())) }
            }
            if (got < out.size / 2) null else out
        } finally { runCatching { r.stop() }; r.release() }
    }

    companion object {
        private const val KEY = "voice_profile_v1"
        const val MODEL_FILE = "3dspeaker_speech_campplus_sv_en_voxceleb_16k.onnx"
        const val MODEL_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/speaker-recongition-models/$MODEL_FILE"
        const val MODEL_BYTES = 29_596_979L
        const val MODEL_SHA256 = "98daf9bcf1c8abf3db374fec4c27a5eda7c58705bb3f180d057b085a72a88bb5"
    }
}
