package com.jithish.jarvis.core

import com.jithish.jarvis.core.TurnEnd.Sure
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TurnEndTest {
    @Test fun `a whole order ends at once and a hanging one is waited for`() {
        for (t in listOf("turn on the torch", "open WhatsApp", "set an alarm for 6 am", "volume up", "go back", "torch on")) assertTrue(TurnEnd.sure(t) <= Sure.WHOLE, "$t: ${TurnEnd.sure(t)}")
        for (t in listOf("open", "message Ravi", "tell Ravi that", "set an alarm for", "remind me to", "what is the", "open WhatsApp and", "I want to", "call", "search for", "Hey Jarvis can you", "play some", "உனக்கு ஒரு", "அம்மாவுக்கு", "ravi kitta", "tell"))
            assertEquals(Sure.OPEN, TurnEnd.sure(t), t)
        for (t in listOf("yes", "No.", "சரி", "stop", "go ahead")) assertEquals(Sure.ANSWER, TurnEnd.sure(t), t)
        for (t in listOf("what is the weather in Salem", "who is the prime minister", "இன்னைக்கு மழை வருமா சொல்லு")) assertTrue(TurnEnd.sure(t) <= Sure.LIKELY, "$t: ${TurnEnd.sure(t)}")
        // Ends on a little word and is whole all the same.
        for (t in listOf("turn the light on", "what is it about", "switch airplane mode on")) assertTrue(TurnEnd.sure(t) != Sure.OPEN, t)
    }

    @Test fun `the turn is over when words and voice are still`() {
        val w = TurnWatch(quick = true); var t = 0L
        repeat(10) { w.level(0.3f, t); t += 50 }; assertFalse(w.over(5_000))
        w.heard("turn on", t); w.level(0.9f, t); assertFalse(w.over(t + 400))
        t += 300; w.heard("turn on the torch", t); w.level(0.9f, t); assertFalse(w.over(t + 200)); assertTrue(w.over(t + 360))
        // Another word comes: it starts again.
        t += 300; w.heard("turn on the torch and", t); assertFalse(w.over(t + 900)); assertTrue(w.over(t + 1_600))
    }

    @Test fun `a voice that goes on holds it open, a noisy room doesn't`() {
        val w = TurnWatch(quick = true); w.level(0.3f, 0); w.heard("open WhatsApp", 100)
        var t = 100L; while (t < 700) { w.level(if (t % 100L == 0L) 0.95f else 0.5f, t); t += 50 }
        assertFalse(w.over(700)); assertTrue(w.over(1_100))
        val fan = TurnWatch(quick = true); t = 0; while (t < 4_000) { fan.level(0.6f + (t % 3) * 0.02f, t); t += 50 }
        fan.heard("open WhatsApp", t); val said = t; while (t < said + 340) { t += 50; fan.level(0.62f, t) }; assertTrue(fan.over(t))
    }

    @Test fun `it takes the name this phone knows`() {
        val known = setOf("ravi", "whatsapp", "priya nurse"); fun pick(vararg o: String) = Hearing.pick(o.toList()) { it.lowercase() in known }
        assertEquals("call Ravi", pick("call Robbie", "call Ravi", "call Rabi")); assertEquals("call Ravi", pick("call Ravi", "call Priya nurse"))
        assertEquals("call Robbie", pick("call Robbie", "all Ravi", "message Ravi")); assertEquals("what's the time", pick("what's the time", "call Ravi")); assertEquals("", pick())
        assertEquals("open WhatsApp", pick("open what's up", "open WhatsApp"))
    }

    @Test fun `hints are few, clean and names first`() {
        val h = Hearing.hints(List(200) { "Person $it" } + "Ravi 🌟", listOf("WhatsApp", "x"), listOf("Jarvis")); assertEquals("Jarvis", h[0]); assertTrue(h.size <= 100); assertTrue("WhatsApp" in h); assertFalse("x" in h)
    }
}

class PacedTest {
    private val long = "The weather in Salem today is warm and clear with a light breeze from the east and it should stay dry until the evening when a few clouds come in"
    @Test fun `the first piece is short enough to be heard soon, and the next is ready in time`() {
        for (r in listOf(0.3f, 0.5f, 0.8f)) {
            val p = VoiceText.paced(long, r); assertEquals(long, p.joinToString(" "))
            assertTrue(p[0].length * 66 * r <= 34 * 66 * 1.4f * maxOf(r, 0.3f), "$r: ${p[0]}"); for ((x, y) in p.zipWithNext()) assertTrue(y.length * r <= x.length * 1.35f + 6, "$r: $x | $y")
        }
    }
    @Test fun `short or quick enough stays whole`() { assertEquals(1, VoiceText.paced("Good evening, sir.", 0.6f).size); assertEquals(VoiceText.pieces(long), VoiceText.paced(long, 0.03f)); assertEquals(emptyList<String>(), VoiceText.paced(" ", 1f)) }
}
