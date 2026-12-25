package com.jithish.jarvis.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertNull

class VoiceTest {
    @Test fun packsResolveSavedChoices() {
        assertEquals("george", VoicePacks.resolve("studio/george")!!.second.id)
        assertEquals(26, VoicePacks.resolve("studio/george")!!.second.sid)
        assertEquals("alan", VoicePacks.resolve("alan")!!.second.id)
        assertEquals("george", VoicePacks.resolve("studio/nobody")!!.second.id)
        assertNull(VoicePacks.resolve("phone"))
        assertNull(VoicePacks.resolve(""))
        assertEquals("studio/lewis", VoicePacks.choiceId(VoicePacks.studio, VoicePacks.studio.speakers[1]))
        assertEquals("67 MB", VoicePacks.alan.sizeLabel)
        assertEquals("132 MB", VoicePacks.studio.sizeLabel)
        assertTrue(VoicePacks.all.all { it.url.startsWith("https://github.com/k2-fsa/sherpa-onnx/releases/download/") })
    }

    @Test fun symbolsAreSaidAsWords() {
        assertEquals("It's 24 degrees and 80 percent humid.", VoiceText.clean("It's 24°C and 80% humid."))
        assertEquals("That costs 2999 rupees.", VoiceText.clean("That costs ₹2,999."))
        assertEquals("Salt and pepper, 5 dollars.", VoiceText.clean("Salt & pepper, $5."))
        assertEquals("Done, sir.", VoiceText.clean("**Done**, sir. ✅"))
        assertEquals("1500 steps", VoiceText.clean("1,500 steps"))
    }

    @Test fun longSentencesAreCutAtPauses() {
        val s = "Your standup starts in ten minutes, the weather is clear with a light breeze from the sea, and you have three new messages from Priya about the launch plan for Friday."
        val p = VoiceText.pieces(s, max = 80)
        assertTrue(p.size >= 2)
        assertTrue(p.all { it.length <= 80 })
        assertEquals(s.replace(Regex("\\s+"), " "), p.joinToString(" "))
        assertTrue(p.first().endsWith(","))
        assertEquals(listOf("Short one."), VoiceText.pieces("Short one."))
        assertEquals(emptyList(), VoiceText.pieces("   "))
        val noPause = "a".repeat(30) + " " + "b".repeat(200)
        assertTrue(VoiceText.pieces(noPause, 80).all { it.length <= 80 })
    }

    @Test fun softLimitKeepsQuietSoundsAndCapsLoudOnes() {
        assertEquals(0.5f, softLimit(0.5f))
        assertEquals(-0.3f, softLimit(-0.3f))
        assertTrue(softLimit(1.7f) < 1f && softLimit(1.7f) > 0.9f)
        assertTrue(softLimit(-3f) >= -1f)
        assertTrue(softLimit(0.9f) > softLimit(0.85f))
        assertEquals(1.7f, VoicePacks.studio.gain)
    }

    @Test fun speedVerdicts() {
        val v = VoiceSpeed()
        assertEquals("Not measured yet", v.verdict())
        v.add(300, 1000)
        assertEquals("Fast on this phone", v.verdict())
        v.add(2700, 1000)
        assertEquals(1.5f, v.ratio)
        assertTrue(v.verdict().startsWith("Slow"))
        v.add(100, 0)
        assertEquals(1.5f, v.ratio)
    }
}
