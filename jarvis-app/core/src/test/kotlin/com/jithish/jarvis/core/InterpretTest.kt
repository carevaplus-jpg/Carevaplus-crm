package com.jithish.jarvis.core

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InterpretTest {
    @Test fun passesBothWays() = runBlocking {
        val asked = mutableListOf<String>(); val i = Interpreter({ s, t -> asked += s; if ("Tamil Nadu" in s) "Translation: \"எங்கே வலிக்குது?\"" else "It hurts here." })
        i.pass("Where does it hurt?", Tongue.ENGLISH).let { assertEquals("எங்கே வலிக்குது?", it.out); assertEquals("", it.problem) }
        assertEquals("It hurts here.", i.pass("இங்க வலிக்குது", Tongue.TAMIL).out); assertContains(asked[0], "Never answer it"); assertContains(asked[1], "said in Tamil")
    }
    @Test fun aLostNumberIsAskedForAgainAndThenShown() = runBlocking {
        var n = 0; val i = Interpreter({ _, _ -> if (n++ == 0) "Take a tablet." else "Take 2 tablets at 8." }); i.pass("காலை 8 மணிக்கு 2 மாத்திரை", Tongue.TAMIL).let { assertEquals("Take 2 tablets at 8.", it.out); assertEquals("", it.check) }
        Interpreter({ _, _ -> "Pay later." }).pass("₹2,999 தரணும்", Tongue.TAMIL).let { assertEquals("Pay later.", it.out); assertEquals("2999", it.check) }
    }
    @Test fun numbersSurviveCommasAndWords() { assertTrue(Interpret.lost("₹2,999 at 6", "Rs 2999 at six").isEmpty()); assertTrue(Interpret.lost("at 05:30", "at 5:30").isEmpty()); assertEquals(listOf("500"), Interpret.lost("500 mg", "50 mg")); assertEquals(listOf("2"), Interpret.lost("2 and 2", "2")) }
    @Test fun theWrongLanguageIsntATranslation() { assertNull(Interpret.clean("Where does it hurt?", Tongue.TAMIL)); assertNull(Interpret.clean("எங்கே", Tongue.ENGLISH)); assertNull(Interpret.clean("  ", Tongue.ENGLISH)); assertEquals("5", Interpret.clean("5", Tongue.TAMIL)) }
    @Test fun privateWordsStayHere() = runBlocking { var sent = false; val i = Interpreter({ _, _ -> sent = true; "x" }, private = { PrivacyFilter().reason(it) }); assertContains(i.pass("my OTP is 4455", Tongue.ENGLISH).problem, "didn't send"); assertFalse(sent) }
    @Test fun noBrainIsSaidPlainly() = runBlocking { assertEquals("No connection.", Interpreter({ _, _ -> null }, why = { "No connection." }).pass("hello", Tongue.ENGLISH).problem) }
    @Test fun startsAndStopsByVoice() {
        for (t in listOf("open the translator", "Jarvis, translate for us", "be my interpreter", "translator mode", "start live translation", "help me talk to the patient in Tamil", "translate pannu", "மொழிபெயர்ப்பு")) assertTrue(Interpret.asked(t), t)
        for (t in listOf("translate good morning into Tamil", "translate this screen", "what does translator mean")) assertFalse(Interpret.asked(t), t); assertTrue(Interpret.ended("stop translating"))
    }
    @Test fun turnsGoBackAndForthAndRest() { var t: TurnTaking? = TurnTaking(Tongue.ENGLISH); t = t!!.passed(); assertEquals(Tongue.TAMIL, t.side); t = t.silent(); assertEquals(Tongue.ENGLISH, t!!.side); t = t.silent(); t = t!!.silent(); assertNull(t); assertNull(TurnTaking(Tongue.TAMIL, handsFree = false).silent()) }
}
