package com.jithish.jarvis.core

import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KnowTest {
    private val z = ZoneId.of("Asia/Kolkata"); private val now = ZonedDateTime.of(2026, 12, 24, 21, 0, 0, 0, z)
    private fun about(s: String) = Learn.from(s).filterIsInstance<Learnt.About>().map { it.text }

    @Test fun picksUpWhatTheOwnerSays() {
        assertEquals(listOf("Likes filter coffee"), about("I really like filter coffee")); assertEquals(listOf("Doesn't like crowded places"), about("I hate crowded places")); assertEquals(listOf("Favourite colour: dark blue"), about("my favourite colour is dark blue"))
        assertEquals(listOf("Lives in Salem"), about("I live in Salem")); assertEquals(listOf("Works as designer"), about("I work as a designer")); assertEquals(listOf("Usually wake up at 6"), about("I usually wake up at 6")); assertEquals(listOf("Likes biryani"), about("enakku biryani romba pidikkum")); assertEquals(listOf("Likes பிரியாணி"), about("எனக்கு பிரியாணி பிடிக்கும்"))
        assertEquals(listOf(Learnt.Person("Divya", "sister")), Learn.from("my sister is Divya")); assertEquals(listOf(Learnt.Person("Ravi", "manager")), Learn.from("Ravi is my manager")); assertEquals(listOf(Learnt.Name("Arun")), Learn.from("my name is Arun")); assertEquals(listOf(Learnt.Person("Priya", "", "03-04")), Learn.from("Priya's birthday is 4 March"))
        assertEquals("way", (Learn.from("From now on answer me in Tamil").single() as Learnt.About).kind); assertEquals(listOf("Stop calling me sir"), about("stop calling me sir"))
    }

    @Test fun leavesOtherThingsAlone() {
        for (s in listOf("do I like coffee?", "stop the music", "stop", "I like it", "my mother is calling", "call me later", "my brother is at home", "I have a loan with the bank", "I love my doctor", "my salary is 5000", "open YouTube", "I hate this party's election speech")) assertTrue(Learn.from(s).isEmpty(), "$s -> ${Learn.from(s)}")
        assertTrue(Distil.parse("""[{"kind":"about","text":"Has diabetes"},{"kind":"like","text":"Prefers short answers"},{"kind":"about","text":"Seems lazy"}]""").map { it.text } == listOf("Prefers short answers")); assertTrue(Distil.parse("none").isEmpty())
        assertEquals(-1, Learn.length("too long, make it short")); assertEquals(1, Learn.length("tell me more")); assertEquals(0, Learn.length("how long is the bridge"))
    }

    @Test fun newerWordsReplaceOlderAndDeletedStaysDeleted() {
        val m = MemoryStore(now = { 1 }); m.add("Lives in Salem", "about", "noticed", "lives"); m.add("Lives in Chennai", "about", "noticed", "lives"); assertEquals(listOf("Lives in Chennai"), m.all.map { it.text })
        val id = m.all[0].id; m.remove(id); assertNull(m.add("Lives in Chennai", "about", "noticed")); assertTrue(m.add("Lives in Chennai") != null, "the owner's own word counts")
        val e = m.all.single().id; m.edit(e, "Lives in Erode"); assertEquals("told", m.all.single().source); assertEquals("Lives in Erode", MemoryStore.fromJson(m.toJson()).all.single().text)
        assertEquals("Old", MemoryStore.fromJson("""[{"id":1,"text":"Old","savedAt":5}]""").all.single().text)
        repeat(40) { m.add("Thing number $it") }; m.add("Answer in Tamil", "way"); val p = m.promptFor("what about thing 7 number"); assertContains(p, "Answer in Tamil"); assertTrue(p.lines().size <= 16)
    }

    @Test fun analysesWithNumbersNotOpinions() {
        var t = now.minusDays(9).toInstant().toEpochMilli(); val life = LifeMemory(now = { t }, zone = { z })
        repeat(8) { life.noteHabit("call:amma", "call Amma"); life.noteHabit("msg:amma", "message Amma"); if (it % 2 == 0) life.noteHabit("tv:youtube", "open YouTube on the TV"); life.recordExchange("tell me something about space $it", "Sure", false); t += 24 * 3600_000 }
        val l = Insight.of(MemoryStore(), life, now); assertEquals("Amma (16 times).", l.first { it.title.startsWith("Who") }.text); assertContains(l.first { it.title == "On the TV" }.text, "YouTube (4 times)"); assertContains(l.first { it.title.startsWith("When") }.text, "9 pm")
        assertTrue(Insight.asks.matches("Jarvis, analyse me")); assertTrue(Insight.asks.matches("what do you know about me?")); assertFalse(Insight.asks.matches("what do you know about mars")); assertContains(Insight.spoken(MemoryStore(), LifeMemory(), now), "don't know much")
        assertContains(Insight.plain(MemoryStore().apply { add("Likes tea") }, life, now, "sir"), "likes tea")
        // A message can't be offered as a routine, a call can.
        assertEquals("call:amma", life.habitDue(now)?.key)
    }

    @Test fun theTimeInsideAReplyStaysInIt() {
        for (s in listOf("reply to Ravi Kumar yes, I will come at 6", "reply to Meena we'll be there in 20 minutes", "answer Ravi sure, see you at 7 pm")) assertNull(Later.parse(s, now), s)
        assertNotNull(Later.parse("at 6 pm reply to Ravi Kumar yes, I will come", now))
        assertEquals("Turn off the TV", Later.parse("turn off the TV at 10 pm", now)?.second)
    }

    @Test fun ordersForLater() {
        fun p(s: String) = Later.parse(s, now)?.let { (a, w) -> "${a.toLocalTime().toString().take(5)} $w" }
        assertEquals("21:20 Turn off the TV", p("turn off the TV in 20 minutes")); assertEquals("22:00 Turn off the wifi", p("at 10 pm turn off the wifi")); assertEquals("21:30 TV off pannu", p("30 nimishathula TV off pannu")); assertEquals("22:00 TV off pannu", p("night 10 maniku TV off pannu")); assertEquals("22:00 Play Ilaiyaraaja", p("play Ilaiyaraaja in an hour"))
        assertEquals("21:10 Message Ravi that I'm leaving", p("in 10 minutes message Ravi that I'm leaving"))
        for (s in listOf("remind me in 10 minutes to call Ravi", "tell Ravi that the meeting is at 10 pm", "set an alarm at 6", "what's on TV at 10 pm", "wake me up at 5", "turn off the TV", "add a meeting at 5 pm")) assertNull(Later.parse(s, now), s)
    }
}
