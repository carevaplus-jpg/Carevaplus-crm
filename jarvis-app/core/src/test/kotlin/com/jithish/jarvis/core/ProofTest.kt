package com.jithish.jarvis.core

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProofTest {
    private class Phone(var works: List<Boolean>, val hands: Boolean = true) : Eyes {
        val ran = mutableListOf<String>(); val jobs = mutableListOf<String>(); var seen: Seen = Seen.No("it's at 30 percent")
        val tools = ToolRunner { c -> ran += c.name; val w = works.getOrElse(ran.size - 1) { works.last() }; seen = if (w) Seen.Yes else Seen.No("it's at 30 percent"); "Volume 50 percent." }
        override suspend fun look(c: ToolCall, before: Any?) = seen
        override suspend fun byHand(job: String): String? = if (hands) { jobs += job; "On it, sir." } else null
    }
    private fun run(p: Phone, c: ToolCall, book: ProofBook = ProofBook(), told: (String) -> Unit = {}) = runBlocking { CheckedTools(p.tools, p, book, tell = told, waits = listOf(0L)).run(c) } to book
    private val vol = ToolCall("1", Tools.VOLUME, """{"level":"50"}""")

    @Test fun seenAtOnceIsJustDone() { val p = Phone(listOf(true)); val (o, b) = run(p, vol); assertEquals("Volume 50 percent.", o); assertEquals(1, p.ran.size); assertEquals(Checked.YES, b.view.value.single().how); assertContains(b.last(System.currentTimeMillis())!!.spoken(), "Volume to 50 percent") }
    @Test fun aSecondTryIsSaid() { val p = Phone(listOf(false, true)); val (o, b) = run(p, vol); assertContains(o, "two tries"); assertEquals(Checked.FIXED, b.view.value.single().how) }
    @Test fun thenByHandOnTheScreen() { val p = Phone(listOf(false)); val (o, _) = run(p, vol); assertEquals(2, p.ran.size); assertContains(p.jobs.single(), "media volume to 50 percent"); assertContains(o, "on your screen"); assertFalse(ToolTalk.failed(o)) }
    @Test fun andTheTruthWhenNothingWorks() { val p = Phone(listOf(false), hands = false); val (o, b) = run(p, vol); assertTrue(ToolTalk.failed(o)); assertContains(o, "30 percent"); assertEquals(Checked.NO, b.view.value.single().how); assertContains(b.view.value.single().spoken(), "No.") }
    @Test fun louderIsntDoneTwice() { val p = Phone(listOf(false), hands = false); run(p, ToolCall("1", Tools.VOLUME, """{"level":"up"}""")); assertEquals(1, p.ran.size) }
    @Test fun aCallIsNeverRepeated() { val told = mutableListOf<String>(); val p = Phone(listOf(false)); val (_, b) = run(p, ToolCall("1", Tools.CALL, """{"who":"Ravi"}"""), told = { told += it }); assertEquals(listOf(Tools.CALL), p.ran); assertEquals(Checked.NO, b.view.value.single().how); assertEquals(1, told.size); assertTrue(p.jobs.isEmpty()) }
    @Test fun anAlarmIsNeverSetTwice() { val p = Phone(listOf(false)); val (o, _) = run(p, ToolCall("1", Tools.ALARM, """{"hour":6,"minute":30}""")); assertEquals(1, p.ran.size); assertTrue(ToolTalk.failed(o)); assertTrue(p.jobs.isEmpty()); assertEquals("Alarm for 6:30 am", CheckedTools.title(ToolCall("1", Tools.ALARM, """{"hour":6,"minute":30}"""))) }
    @Test fun messagesGoStraightThrough() { val p = Phone(listOf(false)); run(p, ToolCall("1", Tools.MESSAGE, """{"to":"Ravi","text":"hi"}""")); assertEquals(1, p.ran.size) }
    @Test fun musicThatDidntStartGetsAPress() { val told = mutableListOf<String>(); val p = Phone(listOf(false, true)); val (_, b) = run(p, ToolCall("1", Tools.MUSIC, """{"query":"Rahman"}"""), told = { told += it }); assertEquals(listOf(Tools.MUSIC, Tools.MEDIA), p.ran); assertEquals(Checked.FIXED, b.view.value.single().how); assertTrue(told.isEmpty()) }
    @Test fun aQuestionBackIsntChecked() = runBlocking { val b = ProofBook(); assertEquals("On or off?", CheckedTools({ "On or off?" }, Phone(listOf(true)), b).run(ToolCall("1", Tools.PHONE_SWITCH, "{}"))); assertTrue(b.view.value.isEmpty()) }
    @Test fun didThatWork() { for (t in listOf("did that work?", "Jarvis, are you sure?", "did it go through", "aacha?", "ஆச்சா", "check your work")) assertTrue(ProofBook.asked(t), t); for (t in listOf("did that movie work well at the box office", "are you sure about the weather tomorrow")) assertFalse(ProofBook.asked(t), t) }

    // ---------- the second look on a job in the apps ----------
    private fun agent(replies: List<String>, view: ScreenView = ScreenView("com.shop", listOf(UiNode(1, "Orders", clickable = true)))): Pair<LiveAgent, MutableList<String>> { val asked = mutableListOf<String>(); var i = 0
        return LiveAgent({ sys, turn, _ -> asked += (if (sys == SecondLook.SYSTEM) "CHECK " else "") + turn; replies[i++] }, { view }, { _, _ -> "tapped" }, { true }, {}, prove = true) to asked }
    @Test fun aJobThatOnlyLooksDoneGoesOn() = runBlocking {
        val (a, asked) = agent(listOf("""{"action":"tap","id":1}""", """{"action":"done","summary":"Sent."}""", """{"done":false,"why":"the message is still in the box"}""", """{"action":"tap","id":1}""", """{"action":"done","summary":"Sent now."}""", """{"done":true,"why":""}"""))
        assertEquals("Sent now.", (a.run("send it") as AgentOutcome.Finished).summary); assertEquals(true, a.proven); assertTrue(asked[2].startsWith("CHECK")); assertContains(asked[3], "still in the box")
    }
    @Test fun afterThreeDoubtsItSaysSo() = runBlocking { val d = """{"action":"done","summary":"Done."}"""; val no = """{"done":false,"why":"the switch is still off"}"""; val (a, _) = agent(listOf("""{"action":"tap","id":1}""", d, no, d, no, d, no)); assertContains((a.run("x") as AgentOutcome.Failed).reason, "switch is still off") }
    @Test fun anUnreadableCheckDoesntStopIt() { assertNull(SecondLook.missing("fine")); assertNull(SecondLook.missing("""{"done":true}""")); assertEquals("x", SecondLook.missing("""ok {"done":false,"why":"x"}""")) }

    // ---------- apps that don't let others in ----------
    @Test fun nothingIsReadOrTappedInClaude() = runBlocking {
        val v = ScreenView("com.anthropic.claude", listOf(UiNode(1, "A private answer", clickable = true)), image = "data:pic"); val (a, asked) = agent(listOf("""{"action":"tap","id":1}"""), v)
        val r = a.run("ask Claude why the sky is blue") as AgentOutcome.NeedsOwner; assertContains(r.question, "Claude doesn't let"); assertFalse("private answer" in asked.single()); assertEquals("ChatGPT", HandsOff.name("com.openai.chatgpt")); assertNull(HandsOff.name("com.canva.editor"))
    }
}
