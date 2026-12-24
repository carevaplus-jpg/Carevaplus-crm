package com.jithish.jarvis.core

import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 3.1.0: who is still waiting for an answer, with a reply ready and nothing sent by itself. */
class FollowUpsTest {
    private val wa = "com.whatsapp"; private val sms = "com.google.android.apps.messaging"
    private val noon = ZonedDateTime.of(2026, 12, 24, 12, 0, 0, 0, ZoneId.of("Asia/Kolkata")); private var t = noon.toInstant().toEpochMilli(); private val h = 3600_000L
    private fun book() = FollowBook(now = { t })
    private fun at() = java.time.Instant.ofEpochMilli(t).atZone(ZoneId.of("Asia/Kolkata"))

    @Test fun onlyPeopleCount() {
        for ((p, n, x) in listOf(Triple(wa, "Ravi", "Are you coming?"), Triple(sms, "+91 90000 00001", "When can you come?"), Triple("org.telegram.messenger", "Priya", "hi, free?"))) assertTrue(Chats.person(p, n, x, false), n)
        for ((p, n, x) in listOf(Triple(wa, "Family: Ravi", "hi"), Triple(wa, "Ravi @ Family", "hi"), Triple(wa, "WhatsApp", "Checking for new messages"), Triple(sms, "VM-HDFCBK", "Rs 500 debited"), Triple(sms, "56767", "Hello"), Triple(sms, "Ravi", "Your OTP is 482913, do not share"), Triple("com.phonepe.app", "Ravi", "paid you?"), Triple(wa, "Ravi", "3 new messages"), Triple(sms, "Shop", "Big sale! 50% off, click here https://x.y"))) assertFalse(Chats.person(p, n, x, false), "$n $x")
        assertFalse(Chats.person(wa, "Family", "Are you coming?", true))
    }

    @Test fun knowsWhatWantsAnAnswer() {
        for (s in listOf("Are you coming tomorrow?", "please send me the bill", "call me", "eppo varuveenga", "report anuppunga", "நாளைக்கு வருவீங்களா", "எப்போ கிடைக்கும்", "I'm waiting")) assertTrue(Chats.wants(listOf(s)), s)
        for (s in listOf("ok", "Thanks bro", "👍", "Good morning", "seri da", "நன்றி", "Photo", "Missed voice call", "haha", "ok thanks", "I reached home")) assertFalse(Chats.wants(listOf(s)), s)
        assertTrue(Chats.wants(listOf("I reached", "the shop is closed", "standing outside")))
    }

    @Test fun waitsAWhileThenSpeaksOnceInTheDaytime() {
        val b = book(); b.came(wa, "Ravi", "Are you coming tomorrow?", t); b.came(wa, "Ravi", "Are you coming tomorrow?", t + 2000); b.came(wa, "Priya", "ok thanks", t); assertEquals(1, b.all.first { it.who == "Ravi" }.lines.size)
        assertTrue(b.due(120, at()).isEmpty()); t += 2 * h + 60_000; assertEquals(listOf("Ravi"), b.due(120, at()).map { it.who }); b.told(b.due(120, at()).map { it.key }); assertTrue(b.due(120, at()).isEmpty()); assertEquals(1, b.open().size)
        // A new question starts a new wait only after an answer; late at night nobody is woken.
        b.came(sms, "+91 90000 00001", "Can you call me?", t); t += 9 * h; assertTrue(b.due(120, at()).isEmpty()); t += 12 * h; assertEquals(1, b.due(120, at()).size)
        t += 3 * 24 * h; assertTrue(b.open().isEmpty())
    }

    @Test fun anAnswerEndsIt() {
        val b = book(); b.came(wa, "Ravi Shankar", "Are you coming?", t); b.came(sms, "+91 90000 00001", "Free today?", t); t += h
        b.seen(wa, "Ravi Shankar"); assertTrue(b.open().first { it.who == "Ravi Shankar" }.opened); assertContains(FollowTalk.list(b.open(), t), "you've seen it")
        assertTrue(b.answered(null, "ravi")); assertFalse(b.answered(wa, "Priya")); assertTrue(b.answered(null, "9000000001")); assertTrue(b.open().isEmpty())
        b.came(wa, "Shop Kumar", "When will you pay?", t); b.mute(b.open()[0].key); b.came(wa, "Shop Kumar", "Hello? When?", t); assertTrue(b.open().isEmpty())
        val c = FollowBook.fromJson(b.toJson(), b.muted.joinToString("\n")) { t }; assertTrue(c.open().isEmpty()); assertEquals(1, c.muted.size); assertTrue(FollowBook.fromJson("x").all.isEmpty())
    }

    @Test fun aReplyInTheirOwnWordsGoesToWhoeverWaits() {
        val b = book(); b.came("com.whatsapp", "Ravi Kumar", "Can you come at 6?", t, false); b.came("com.whatsapp", "Meena", "Where are you?", t, false)
        fun a(s: String) = b.addressed(s)?.let { it.first.who + " | " + it.second }
        assertEquals("Ravi Kumar | Yes, I will come at 6", a("reply to Ravi Kumar yes, I will come at 6")); assertEquals("Ravi Kumar | On my way", a("Reply to Ravi: on my way")); assertEquals("Meena | I'm at the office", a("jarvis, reply Meena that I'm at the office"))
        assertEquals("Meena | ", a("reply to Meena")); assertEquals("Ravi Kumar | varen", a("Ravi-ku varen nu reply pannu")); assertEquals("Meena | வரேன்", a("மீனாவுக்கு வரேன்னு ரிப்ளை பண்ணு"))
        assertNull(a("reply to Karthik I'm late")); assertNull(a("reply with that")); assertNull(a("call Ravi")); assertNull(a("reply"))
    }

    @Test fun privateMessagesNeverReachABrain() {
        for (s in listOf("Patient Lakshmi needs a new catheter, can you come?", "அம்மாவுக்கு காய்ச்சல், என்ன மருந்து?", "send me the OTP", "Can you lend me for the loan?", "BP is 180, what to do?", "My account number is 123456789012")) assertTrue(Chats.delicate(s), s)
        for (s in listOf("Are you coming tomorrow?", "Shall we meet at 5?", "பட்டியல் அனுப்புங்க")) assertFalse(Chats.delicate(s), s)
        val b = book(); val w = b.came(wa, "Ravi Kumar", "Hi, Ravi here. My number is 90000 00001, see https://x.y/z. Coming?", t)!!
        val ask = Drafts.ask(w); for (s in listOf("Ravi", "90000", "x.y")) assertFalse(s in ask, s); assertContains(ask, "Coming?")
    }

    @Test fun draftsAreSafe() {
        val b = book(); fun d(s: String) = Drafts.simple(b.came(wa, "A" + s.hashCode(), s, t)!!)
        assertEquals("Let me check, and I'll tell you soon.", d("Are you coming tomorrow?")); assertEquals("Saw this. I'll call you in a little while.", d("Call me please")); assertEquals("Check pannitu seekiram solren.", d("naalaikku varuveengala enna plan")); assertTrue(Lang.isTamil(d("நாளைக்கு வருவீங்களா?")))
        assertEquals("Let me check and tell you soon.", Drafts.fit("\"Let me check and tell you soon.\"")); assertEquals("Sure.", Drafts.fit("<think>x</think>Reply: Sure."))
        for (s in listOf("See https://evil.example", "Send ₹500 to 9000000001", "As an AI I can't", "[name], yes", "")) assertNull(Drafts.fit(s), s); assertContains(Drafts.system(listOf("Short replies")), "Short replies")
    }

    @Test fun understandsTheOwner() {
        for (s in listOf("who is waiting for my reply?", "Jarvis, any unanswered messages?", "do I have any messages I haven't answered", "which messages did I not reply to", "yaarukku innum reply pannala", "யாருக்கு இன்னும் ரிப்ளை பண்ணல", "show my pending replies")) assertTrue(FollowWord.asks(s), s)
        for (s in listOf("reply to Ravi that I'm coming", "read my messages", "who is Ravi")) assertFalse(FollowWord.asks(s), s)
        assertIs<FollowWord.Read>(FollowWord.parse("yes", false)); assertEquals(FollowWord.Send(), FollowWord.parse("yes", true)); assertEquals(FollowWord.Send(), FollowWord.parse("Send it", true)); assertEquals(FollowWord.Send("Ravi"), FollowWord.parse("send it to Ravi", true)); assertEquals(FollowWord.Send(all = true), FollowWord.parse("send them all", true)); assertEquals(FollowWord.Send(), FollowWord.parse("அனுப்பு", true))
        assertEquals(FollowWord.Change("I'll come at 6"), FollowWord.parse("no, say I'll come at 6", true)); assertEquals(FollowWord.Change("Tomorrow is better"), FollowWord.parse("change it to tomorrow is better", true)); assertEquals(FollowWord.Change("Naalaikku varen"), FollowWord.parse("naalaikku varen nu sollu", true)); assertEquals(FollowWord.Change("I'm busy"), FollowWord.parse("tell him I'm busy", true))
        assertIs<FollowWord.Skip>(FollowWord.parse("skip this one", true)); assertIs<FollowWord.Skip>(FollowWord.parse("no", false)); assertIs<FollowWord.Stop>(FollowWord.parse("that's enough", true)); assertIs<FollowWord.Mute>(FollowWord.parse("don't remind me about him", true)); assertNull(FollowWord.parse("turn on the torch", true)); assertNull(FollowWord.parse("call Ravi", true))
    }

    @Test fun saysNamesOnlyAndNothingWhenLocked() {
        val b = book(); b.came(wa, "Ravi", "Are you coming?", t); b.came(wa, "Priya", "Can you send it?", t + 1); t += 2 * h
        val s = FollowTalk.heads(b.open(), "sir"); assertEquals("Sir, 2 people are waiting for an answer: Ravi and Priya. I have replies ready. Shall I read them?", s); assertFalse("coming" in s); assertEquals("2 messages are waiting for your answer", FollowTalk.locked(2))
        val w = assertNotNull(b.find("ரவி")); b.draft(w.key, "Let me check.", "phone"); assertEquals("Ravi, 2 hours ago: \"Are you coming?\" My reply: \"Let me check.\" Shall I send it?", FollowTalk.one(b.find("Ravi")!!, t))
        b.came(wa, "Ravi", "Hello? Tell me", t); assertEquals("", b.find("Ravi")!!.draft)
    }
}
