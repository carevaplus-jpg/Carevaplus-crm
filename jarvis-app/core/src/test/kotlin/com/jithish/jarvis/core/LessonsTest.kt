package com.jithish.jarvis.core

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 3.1.0: put it right once, and it's right next time. */
class LessonsTest {
    private fun right(s: String) = (Corrections.read(s) as? Fix.Right)?.let { it.right + (if (it.wrong.isNotEmpty()) " | ${it.wrong}" else "") + (if (it.sure) "" else " ?") }
    private fun last(said: String, failed: Boolean = false, reply: String = "Done.") = Orders.all(said).let { c -> LastTurn(said, c ?: emptyList(), reply, failed, clear = c != null) }
    private fun mend(said: String, fix: String, someone: (String) -> Boolean = { false }) = Mend.of(Corrections.read(fix) as Fix.Right, last(said), null, someone)

    @Test fun hearsACorrection() {
        assertEquals("Ravi Shankar", right("No, I meant Ravi Shankar")); assertEquals("open the gallery", right("Jarvis, I said open the gallery"))
        assertEquals("call Raj", right("That's wrong, call Raj")); assertEquals("Raj", right("wrong person, Raj")); assertEquals("Raj | Ravi", right("not Ravi, Raj")); assertEquals("Raj | Ravi", right("no, I said Raj not Ravi"))
        assertEquals("Raj | Ravi", right("no no not Ravi but Raj")); assertEquals("YouTube Music ?", right("no, YouTube Music"))
        assertIs<Fix.Wrong>(Corrections.read("that's wrong")); assertIs<Fix.Wrong>(Corrections.read("தப்பு"))
        for (q in listOf("no thanks", "no, it's fine", "no, don't", "illa venaam", "what did I say", "call Ravi", "no", "tell Ravi I meant no harm", "is that wrong?", "no, I don't want that")) assertNull(Corrections.read(q), q)
    }

    @Test fun hearsItInTamilToo() {
        assertEquals("Raj | Ravi", right("Ravi illa, Raj").orEmpty().removeSuffix(" ?")); assertEquals("ராஜ் | ரவி", right("ரவி இல்ல, ராஜ்").orEmpty().removeSuffix(" ?"))
        assertEquals("Raj-ku call pannu", right("adhu illa, Raj-ku call pannu")); assertEquals("gallery open pannu", right("naan gallery open pannu nu sonnen")); assertEquals("கேலரி ஓபன் பண்ணு", right("தப்பு, கேலரி ஓபன் பண்ணு"))
        assertEquals("Raj ?", right("illa da, Raj")); assertEquals("ராஜ்", right("நான் சொன்னது ராஜ்"))
    }

    @Test fun rulesAndMeanings() {
        assertEquals("next time use WhatsApp for Ravi", assertIs<Fix.Rule>(Corrections.read("next time use WhatsApp for Ravi")).text)
        assertIs<Fix.Rule>(Corrections.read("you should have asked me first")); assertIs<Fix.Rule>(Corrections.read("don't read the whole thing again")); assertIs<Fix.Rule>(Corrections.read("adutha thadava Tamil-la sollu")); assertIs<Fix.Rule>(Corrections.read("இனிமேல் தமிழ்ல சொல்லு"))
        fun w(s: String) = Corrections.whenISay(s)?.let { it.said + " > " + it.doThis }
        assertEquals("good night > turn off the TV and torch", w("When I say good night, turn off the TV and torch")); assertEquals("boss > Karthik", w("when I say boss I mean Karthik")); assertEquals("movie time > open Netflix on the TV", w("when I say movie time open Netflix on the TV"))
        assertEquals("good night > torch off pannu", w("naan good night nu sonna torch off pannu")); assertEquals("சினிமா > டிவில நெட்ஃபிளிக்ஸ் போடு", w("நான் சினிமா-ன்னு சொன்னா டிவில நெட்ஃபிளிக்ஸ் போடு"))
        assertNull(w("when I say so, is it right?")); assertNull(w("when is my meeting"))
    }

    @Test fun aWrongPersonIsPutRightOnceAndForAll() {
        val m = assertNotNull(mend("call Ravi", "no, I meant Ravi Shankar")); assertEquals("Ravi Shankar", m.calls!!.single().str("who")); assertEquals(listOf("name", "Ravi", "Ravi Shankar", "who"), listOf(m.kind, m.from, m.to, m.slot))
        val book = LessonBook(now = { 5 }); val l = assertNotNull(book.add(m.kind, m.from, m.to, m.slot)); assertEquals("From now on, \"Ravi\" means Ravi Shankar.", LessonTalk.kept(l))
        val again = Orders.all("Ravi-ku call pannu")!!.single(); assertEquals("Ravi Shankar", book.mend(again)!!.first.str("who")); assertEquals("Ravi Shankar", book.mend(Orders.all("ரவிக்கு கால் பண்ணு")!!.single())!!.first.str("who"))
        assertEquals("Ravi Shankar", book.mend(ToolCall("1", Tools.MESSAGE, """{"to":"ravi","text":"hi"}"""))!!.first.str("to")); assertNull(book.mend(Orders.all("call Ravi Kumar")!!.single()))
        // A second correction amends the owner's word, not the first answer.
        val again2 = Mend.of(Fix.Right("Ravi Teja"), LastTurn("call Ravi", listOf(book.mend(again)!!.first), "", clear = true))!!; assertEquals("Ravi" to "Ravi Teja", again2.from to again2.to)
        book.add(again2.kind, again2.from, again2.to, again2.slot); assertEquals(1, book.all.size); assertEquals("Ravi Teja", book.mend(again)!!.first.str("who"))
    }

    @Test fun anotherRealContactIsNotRenamed() {
        val m = assertNotNull(mend("call Ravi", "no, I meant Raj") { it == "Ravi" }); assertEquals("Raj", m.calls!!.single().str("who")); assertEquals("", m.kind); assertEquals("Ravi", m.note)
        assertEquals("name", mend("call boss", "no, call Karthik")!!.kind)
        // Same words, sent to the right person.
        val s = mend("tell Priya that the meeting is at 5", "wrong person, Preethi")!!.calls!!.single(); assertEquals("Preethi" to "The meeting is at 5", s.str("to") to s.str("text"))
    }

    @Test fun onceOnlyThingsAreNotLessons() {
        val a = mend("set an alarm for 6", "no, I said 7")!!; assertEquals(7, a.calls!!.single().int("hour")); assertEquals("", a.kind)
        assertEquals("", mend("volume up", "no, I meant volume down")!!.kind); assertEquals("", mend("call Amma", "no, message Amma that I'm late")!!.kind); assertEquals("", mend("turn on the torch", "no, turn off the torch")!!.kind)
        assertEquals("Prime Video", mend("open Prime", "no, Prime Video")!!.calls!!.single().str("name"))
    }

    @Test fun aRuleIsKeptWithoutItsNextTime() {
        assertEquals("Answer in short sentences", LessonTalk.ruleText("next time, answer in short sentences", null)); assertEquals("When you call Mom use WhatsApp", LessonTalk.ruleText("next time when you call Mom use WhatsApp", LastTurn("call Mom", emptyList(), "")))
        val now = java.time.ZonedDateTime.of(2026, 12, 24, 10, 0, 0, 0, java.time.ZoneId.of("Asia/Kolkata")); assertEquals("Daily report", Later.parse("daily report at 6 pm", now) { it.lowercase() == "daily report" }?.second); assertNull(Later.parse("daily report at 6 pm", now))
    }

    @Test fun anotherNumberIsTheSameOrder() {
        for ((a, b, c) in listOf(Triple("set the brightness to 80 percent", "no, I meant 20 percent", "20"), Triple("set a timer for 5 minutes", "no, I said 15 minutes", "900"), Triple("brightness 50 vei", "illa, 30", "30"))) { val m = assertNotNull(mend(a, b), "$a: ${Orders.all(a)} ${Corrections.read(b)}"); assertEquals("", m.kind); val call = m.calls!!.single(); assertEquals(Orders.all(a)!!.single().name, call.name); assertTrue(c in call.arguments, call.arguments) }
    }

    @Test fun wordsItDidNotUnderstandGetAMeaning() {
        val m = Mend.of(Corrections.read("no, I meant turn off the torch") as Fix.Right, LastTurn("sleepy time", emptyList(), "Rest well, sir."))!!
        assertEquals(listOf("words", "sleepy time", "turn off the torch"), listOf(m.kind, m.from, m.to))
        val b = LessonBook(); assertNotNull(b.add(m.kind, m.from, m.to)); assertEquals("turn off the torch", b.order("Jarvis, sleepy time please")!!.to); assertNull(b.order("sleepy time tomorrow"))
        assertNull(b.add("words", "stop", "open YouTube")); assertNull(b.add("words", "yes", "call Ravi")); assertNull(b.add("words", "இல்ல", "call Ravi"))
        val copy = LessonBook.fromJson(b.toJson()); assertEquals(b.all, copy.all); copy.remove(copy.all[0].id); assertTrue(copy.all.isEmpty()); assertTrue(LessonBook.fromJson("nonsense").all.isEmpty())
    }

    @Test fun theBrainHelpsWhenThePhoneCannot() {
        val l = LastTurn("remind me about the thing", emptyList(), "Which thing?")
        assertEquals("words", Mend.answer("""Sure: {"order":"remind me at 6 to call the bank","again":true}""", l)!!.kind); assertEquals("", Mend.answer("""{"order":"remind me at 6 to call the bank","again":false}""", l)!!.kind)
        assertNull(Mend.answer("""{"order":"","again":true}""", l)); assertNull(Mend.answer("I don't know", l)); assertContains(Mend.ask(l, "no, the bank one"), "no, the bank one")
    }

    @Test fun tellsWhatItLearnt() {
        for (q in listOf("What did you learn today?", "Jarvis, what have you learned from me so far", "innaikku enna kathukitta", "இன்னைக்கு என்ன கத்துக்கிட்ட?")) assertTrue(LessonTalk.asks.matches(q), q)
        for (q in listOf("forget that", "don't learn that", "adha marandhudu", "அத மறந்துடு")) assertTrue(LessonTalk.undo.matches(q), q); assertTrue(!LessonTalk.undo.matches("forget it"))
        val said = LessonTalk.today(listOf(Lesson(1, "name", "Ravi", "Ravi Shankar", 100, "who"), Lesson(2, "words", "old", "older", 5)), listOf("pay the EB bill"), listOf(Fact(1, "Likes filter coffee", 100, "like", "noticed")), 50, "sir")
        assertContains(said, "Ravi means Ravi Shankar"); assertContains(said, "pay the EB bill"); assertContains(said, "I noticed that"); assertTrue("older" !in said); assertContains(LessonTalk.today(emptyList(), emptyList(), emptyList(), 0, "sir"), "Nothing new")
        assertEquals("About \"message Ravi I'm late\": You should have used WhatsApp", LessonTalk.ruleText("you should have used WhatsApp", LastTurn("message Ravi I'm late", emptyList(), "")))
    }
}
