package com.jithish.jarvis.core

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer

/**
 * "Hey Jarvis" detector, running fully on the phone. It follows openWakeWord's streaming
 * pipeline: 16 kHz audio in 80 ms chunks -> mel spectrogram -> speech embeddings -> the
 * hey_jarvis model, which gives a score from 0 to 1 for the last 1.3 seconds of audio.
 *
 * Models: openWakeWord v0.5.1 by David Scripka (code Apache 2.0, models CC BY-NC-SA 4.0,
 * so personal, non-commercial use only).
 */
class OpenWakeWord(
    melModel: ByteArray,
    embeddingModel: ByteArray,
    wakeModel: ByteArray,
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment(),
) : AutoCloseable {
    private val opts = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(1)
        setInterOpNumThreads(1)
    }
    private val mel = env.createSession(melModel, opts)
    private val emb = env.createSession(embeddingModel, opts)
    private val wake = env.createSession(wakeModel, opts)
    private val wakeInput = wake.inputNames.first()

    private val raw = FloatArray(RAW_KEEP)
    private var rawCount = 0
    private val pending = ShortArray(CHUNK)
    private var pendingCount = 0

    private val melFrames = ArrayDeque<FloatArray>()
    private val features = ArrayDeque<FloatArray>()
    private var chunksSeen = 0

    init { reset() }

    fun reset() {
        rawCount = 0; pendingCount = 0; chunksSeen = 0
        melFrames.clear(); features.clear()
        repeat(EMB_WINDOW) { melFrames.addLast(FloatArray(MEL_BINS) { 1f }) }
    }

    /**
     * Feeds 16-bit, 16 kHz mono audio of any length. Returns the newest wake score after each
     * complete 80 ms chunk, or null if no chunk was completed.
     */
    fun process(samples: ShortArray, length: Int = samples.size): Float? {
        var score: Float? = null
        var i = 0
        while (i < length) {
            val take = minOf(CHUNK - pendingCount, length - i)
            System.arraycopy(samples, i, pending, pendingCount, take)
            pendingCount += take; i += take
            if (pendingCount == CHUNK) {
                score = processChunk(pending)
                pendingCount = 0
            }
        }
        return score
    }

    private fun processChunk(chunk: ShortArray): Float {
        // Keep the last RAW_KEEP samples.
        val shift = (rawCount + CHUNK - RAW_KEEP).coerceAtLeast(0)
        if (shift > 0) {
            System.arraycopy(raw, shift, raw, 0, rawCount - shift)
            rawCount -= shift
        }
        for (s in chunk) raw[rawCount++] = s.toFloat()
        chunksSeen++

        // Mel spectrogram of the last 1760 samples (the new 1280 plus 480 of context).
        val n = minOf(rawCount, CHUNK + 160 * 3)
        val input = FloatBuffer.wrap(raw, rawCount - n, n).slice()
        OnnxTensor.createTensor(env, input, longArrayOf(1, n.toLong())).use { t ->
            mel.run(mapOf(mel.inputNames.first() to t)).use { out ->
                @Suppress("UNCHECKED_CAST")
                val spec = out[0].value as Array<Array<Array<FloatArray>>> // [1][1][frames][32]
                for (frame in spec[0][0]) {
                    melFrames.addLast(FloatArray(MEL_BINS) { k -> frame[k] / 10f + 2f })
                }
            }
        }
        while (melFrames.size > MEL_KEEP) melFrames.removeFirst()

        // One speech embedding from the last 76 mel frames.
        val window = FloatArray(EMB_WINDOW * MEL_BINS)
        val start = melFrames.size - EMB_WINDOW
        for (f in 0 until EMB_WINDOW) System.arraycopy(melFrames[start + f], 0, window, f * MEL_BINS, MEL_BINS)
        OnnxTensor.createTensor(env, FloatBuffer.wrap(window), longArrayOf(1, EMB_WINDOW.toLong(), MEL_BINS.toLong(), 1)).use { t ->
            emb.run(mapOf(emb.inputNames.first() to t)).use { out ->
                @Suppress("UNCHECKED_CAST")
                val e = out[0].value as Array<Array<Array<FloatArray>>> // [1][1][1][96]
                features.addLast(e[0][0][0].copyOf())
            }
        }
        while (features.size > FEATURE_KEEP) features.removeFirst()

        // The wake model looks at the last 16 embeddings (about 1.3 s).
        if (features.size < WAKE_FRAMES || chunksSeen <= WARMUP_CHUNKS) return 0f
        val flat = FloatArray(WAKE_FRAMES * EMB_DIM)
        val from = features.size - WAKE_FRAMES
        for (f in 0 until WAKE_FRAMES) System.arraycopy(features[from + f], 0, flat, f * EMB_DIM, EMB_DIM)
        return OnnxTensor.createTensor(env, FloatBuffer.wrap(flat), longArrayOf(1, WAKE_FRAMES.toLong(), EMB_DIM.toLong())).use { t ->
            wake.run(mapOf(wakeInput to t)).use { out ->
                @Suppress("UNCHECKED_CAST")
                (out[0].value as Array<FloatArray>)[0][0]
            }
        }
    }

    override fun close() {
        runCatching { mel.close() }; runCatching { emb.close() }; runCatching { wake.close() }
        runCatching { opts.close() }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val CHUNK = 1280
        private const val RAW_KEEP = CHUNK + 160 * 3
        private const val MEL_BINS = 32
        private const val EMB_WINDOW = 76
        private const val EMB_DIM = 96
        private const val WAKE_FRAMES = 16
        private const val MEL_KEEP = 10 * 97
        private const val FEATURE_KEEP = 120
        private const val WARMUP_CHUNKS = 5
    }
}

/**
 * 4.1.0: rests the "Hey Jarvis" detector while the room is quiet, which is most of the day and all of the night, and
 * saves most of what listening costs the battery. The last second of sound is kept, so when somebody starts to speak
 * the detector hears it with everything that came just before, as if it had never rested.
 */
class WakeEar(private val detector: OpenWakeWord) {
    private val kept = ArrayDeque<ShortArray>(); private var floor = -1f; private var open = 0
    /** Chunks heard, and those the detector could rest through. */
    var heard = 0L; private set
    var rested = 0L; private set

    fun reset() { kept.clear(); open = 0; detector.reset() }

    /** Like [OpenWakeWord.process] for sound that comes in whole chunks; 0 while it rests. */
    fun process(samples: ShortArray, length: Int = samples.size): Float? {
        if (length != OpenWakeWord.CHUNK) { open = HOLD; while (kept.isNotEmpty()) detector.process(kept.removeFirst()); return detector.process(samples, length) }
        heard++
        var sum = 0.0; for (i in 0 until length) { val v = samples[i].toDouble(); sum += v * v }
        val loud = kotlin.math.sqrt(sum / length).toFloat()
        // The room's own sound is learnt: quickly when it gets quieter, slowly when it gets louder.
        floor = if (floor < 0) loud else floor + (loud - floor) * (if (loud < floor) 0.25f else 0.015f)
        if (loud > floor * RISE + 3f) open = HOLD
        if (open > 0) { open--; while (kept.isNotEmpty()) detector.process(kept.removeFirst()); return detector.process(samples, length) }
        rested++; kept.addLast(samples.copyOf(length)); while (kept.size > KEEP) kept.removeFirst()
        return 0f
    }

    private companion object { const val HOLD = 25; const val KEEP = 14; const val RISE = 1.12f }
}

/**
 * Turns raw scores into wake events: the score must stay above the threshold for two chunks
 * in a row, and after a wake it ignores the next two seconds.
 */
class WakeTrigger(private val threshold: Float = 0.5f, private val needed: Int = 2, private val cooldownChunks: Int = 25) {
    private var above = 0
    private var cooldown = 0

    fun feed(score: Float): Boolean {
        if (cooldown > 0) { cooldown--; return false }
        above = if (score >= threshold) above + 1 else 0
        if (above >= needed) { above = 0; cooldown = cooldownChunks; return true }
        return false
    }
}
