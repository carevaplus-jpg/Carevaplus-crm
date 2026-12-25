package com.jithish.jarvis.core

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WakeWordTest {
    private val dir = File(System.getProperty("oww.models"))
    private fun detector() = OpenWakeWord(
        File(dir, "melspectrogram.onnx").readBytes(),
        File(dir, "embedding_model.onnx").readBytes(),
        File(dir, "hey_jarvis_v0.1.onnx").readBytes(),
    )

    /** The same noise clip gives the same scores as the original Python openWakeWord, once warmed up. */
    @Test fun matchesReferenceImplementation() {
        val bytes = javaClass.getResourceAsStream("/noise.raw")!!.readBytes()
        val samples = ShortArray(bytes.size / 2).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
        val ref = javaClass.getResourceAsStream("/noise-ref-scores.txt")!!.bufferedReader().readText().trim().split(" ").map { it.toFloat() }
        val ours = mutableListOf<Float>()
        detector().use { d ->
            // Feed in odd-sized pieces, like a microphone would.
            var i = 0
            while (i < samples.size) {
                val n = minOf(1000, samples.size - i)
                d.process(samples.copyOfRange(i, i + n))?.let { ours += it }
                i += n
            }
        }
        assertEquals(ref.size, ours.size)
        // Python starts its feature history with random noise; from chunk 20 on both use only real audio.
        for (k in 20 until ref.size) {
            assertTrue(abs(ref[k] - ours[k]) < 0.01f, "chunk $k: python ${ref[k]} vs kotlin ${ours[k]}")
        }
    }

    /**
     * Real speech: "Hey Jarvis" said by four different synthetic voices (made with open voices,
     * 16 kHz, with silence either side). Each must wake, through the same trigger the phone uses.
     */
    @Test fun spokenHeyJarvisWakes() {
        for (name in listOf("alan", "george", "heart", "adam")) {
            val bytes = javaClass.getResourceAsStream("/hey-jarvis/$name.raw")!!.readBytes()
            val samples = ShortArray(bytes.size / 2).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
            var best = 0f
            var woke = false
            detector().use { d ->
                val trigger = WakeTrigger(0.5f)
                var i = 0
                while (i < samples.size) {
                    val n = minOf(640, samples.size - i)
                    d.process(samples.copyOfRange(i, i + n))?.let { s -> best = maxOf(best, s); if (trigger.feed(s)) woke = true }
                    i += n
                }
            }
            println("hey jarvis $name: best score $best, woke $woke")
            assertTrue(woke, "$name: best score $best")
        }
    }

    @Test fun silenceAndNoiseDoNotWake() {
        detector().use { d ->
            val trigger = WakeTrigger()
            var woke = false
            val rnd = java.util.Random(3)
            repeat(200) { n ->
                val chunk = ShortArray(1280) { if (n % 2 == 0) 0 else (rnd.nextGaussian() * 1500).toInt().toShort() }
                d.process(chunk)?.let { if (trigger.feed(it)) woke = true }
            }
            assertFalse(woke)
        }
    }

    @Test fun triggerNeedsTwoHighScoresAndCoolsDown() {
        val t = WakeTrigger(0.5f, 2, 3)
        assertFalse(t.feed(0.9f)); assertTrue(t.feed(0.8f))
        assertFalse(t.feed(0.9f)); assertFalse(t.feed(0.9f)); assertFalse(t.feed(0.9f))
        assertFalse(t.feed(0.9f)); assertTrue(t.feed(0.9f))
    }
}
