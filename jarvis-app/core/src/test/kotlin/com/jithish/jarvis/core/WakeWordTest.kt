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

    /** 4.1.0: resting in a quiet room never costs a wake: near or far, in a still or a noisy room, it hears what the tireless one hears. */
    @Test fun restingEarHearsTheSame() {
        var rested = 0L; var heard = 0L
        val one = detector(); val two = detector()
        for (name in listOf("alan", "george", "heart", "adam")) for (gain in listOf(1f, 0.12f, 0.03f)) for (noise in listOf(6, 60, 250)) {
            val bytes = javaClass.getResourceAsStream("/hey-jarvis/$name.raw")!!.readBytes()
            val voice = ShortArray(bytes.size / 2).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
            val rnd = java.util.Random(7); val pre = 1280 * 60
            val all = ShortArray((pre + voice.size) / 1280 * 1280) { i -> ((if (i >= pre) voice[i - pre] * gain else 0f) + rnd.nextGaussian() * noise).toInt().coerceIn(-32768, 32767).toShort() }
            one.reset(); val ear = WakeEar(two); ear.reset(); val t1 = WakeTrigger(); val t2 = WakeTrigger(); var a = false; var b = false; var best1 = 0f; var best2 = 0f
            for (i in all.indices step 1280) { val c = all.copyOfRange(i, i + 1280); one.process(c)!!.let { best1 = maxOf(best1, it); if (t1.feed(it)) a = true }; ear.process(c)!!.let { best2 = maxOf(best2, it); if (t2.feed(it)) b = true } }
            println("$name x$gain over $noise: always awake ${"%.2f".format(best1)} $a, resting ${"%.2f".format(best2)} $b, rested ${ear.rested} of ${ear.heard}")
            assertEquals(a, b, "$name x$gain over $noise"); rested += ear.rested; heard += ear.heard
        }
        one.close(); two.close()
        assertTrue(rested > heard * 6 / 10, "rested $rested of $heard")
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
