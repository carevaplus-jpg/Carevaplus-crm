package com.jithish.jarvis.core

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InkTest {
    private fun put(t: String) = (InkTalk.parse(t) as? InkTalk.Order.Put)?.ink
    @Test fun writes() {
        assertEquals(Ink(InkMark.WRITE, "buy milk at six", where = "bottom"), put("write buy milk at six at the bottom of the screen")); assertEquals(null, put("put the phone on vibrate"))
        assertEquals(Ink(InkMark.WRITE, "Happy Pongal"), put("Jarvis, write Happy Pongal on the screen")); assertEquals(Ink(InkMark.WRITE, "call Amma at 6", where = "top"), put("write \"call Amma at 6\" on my screen at the top"))
        assertEquals(Ink(InkMark.WRITE, "back in 5 minutes"), put("write on the screen: back in 5 minutes")); assertEquals("வணக்கம்", put("screen la வணக்கம் எழுது")!!.text); assertEquals("vanakkam", put("screen la vanakkam nu ezhudhu")!!.text)
        for (t in listOf("write a message to Ravi", "write a letter to the bank", "put the menu on the screen", "write to Ravi", "type hello")) assertNull(InkTalk.parse(t), t)
    }
    @Test fun draws() {
        assertEquals(Ink(InkMark.CIRCLE, target = "Send button"), put("circle the Send button")); assertEquals(Ink(InkMark.CIRCLE, target = "total"), put("draw a circle around the total on the screen")); assertEquals(Ink(InkMark.ARROW, target = "Pay now"), put("draw an arrow to Pay now"))
        assertEquals(Ink(InkMark.UNDERLINE, target = "second price"), put("underline the second price")); assertEquals(Ink(InkMark.BOX, target = "price"), put("put a box around the price")); assertNull(InkTalk.parse("circle this")); assertNull(InkTalk.parse("draw a picture of a cat"))
    }
    @Test fun wipesOnlyWhatsThere() {
        for (t in listOf("clear the screen", "wipe it off", "remove the arrow", "clear the writing", "erase that", "take off the drawings", "screen clear pannu")) { assertEquals(InkTalk.Order.Wipe, InkTalk.parse(t, true), t); assertNull(InkTalk.parse(t), t) }
        for (t in listOf("clear my notifications", "remove Ravi from the group", "delete the last photo")) assertNull(InkTalk.parse(t, true), t)
    }
    @Test fun findsTheRightThing() {
        val v = ScreenView("shop", listOf(UiNode(1, "Total amount to pay ₹449 before tax", right = 900, bottom = 300), UiNode(2, "Pay now", left = 40, top = 900, right = 400, bottom = 1000, clickable = true), UiNode(3, "", desc = "Pay later", left = 500, top = 900, right = 900, bottom = 1000), UiNode(4, "Total", left = 10, top = 500, right = 90, bottom = 540)))
        assertEquals(2, InkTalk.find(v, "Pay now button")!!.id); assertEquals(4, InkTalk.find(v, "total")!!.id); assertEquals(3, InkTalk.find(v, "pay later")!!.id); assertNull(InkTalk.find(v, "Cancel"))
    }
    @Test fun theBrainsWay() {
        assertEquals(InkTalk.Order.Put(Ink(InkMark.ARROW, "here", "Pay")), InkTalk.of(ToolCall("1", Tools.INK, """{"what":"arrow","target":"Pay","text":"here"}"""))); assertEquals(InkTalk.Order.Wipe, InkTalk.of(ToolCall("1", Tools.INK, """{"what":"clear"}"""))); assertNull(InkTalk.of(ToolCall("1", Tools.INK, """{"what":"circle"}""")))
        assertTrue(Tools.INK in Toolbox.pick("circle the important part")); assertTrue(Tools.INK !in Tools.specs(false).map(Toolbox::nameOf)); assertTrue(Tools.INK in Tools.specs(true).map(Toolbox::nameOf)); assertTrue(ToolTalk.failed(InkTalk.said(Ink(InkMark.CIRCLE, target = "x"), false)))
    }

    // ---------- a job carried to its last step, exactly as said ----------
    private val view = ScreenView("com.shop", listOf(UiNode(1, "Password", editable = true, password = true), UiNode(2, "Next", clickable = true)))
    @Test fun theOwnersOwnWordsGoWithEveryStep() = runBlocking {
        val asked = mutableListOf<String>(); val r = ArrayDeque(listOf("""{"action":"tap","id":2}""", """{"action":"done","summary":"Sent."}""", """{"done":false,"why":"Priya wasn't told"}""", """{"action":"tap","id":2}""", """{"action":"done","summary":"Told both."}""", """{"done":true}"""))
        val a = LiveAgent({ _, t, _ -> asked += t; r.removeFirst() }, { view }, { _, _ -> "tapped" }, { true }, {}, owner = "tell Ravi and Priya I'm late by 10 minutes", prove = true)
        assertEquals("Told both.", (a.run("message Ravi") as AgentOutcome.Finished).summary); assertEquals(6, asked.size); assertTrue(asked.all { "tell Ravi and Priya" in it }); assertContains(asked[3], "Priya wasn't told")
    }
    @Test fun aQuestionDoesntEndTheJob() = runBlocking {
        val asked = mutableListOf<String>(); val r = ArrayDeque(listOf("""{"action":"ask","question":"Which size?"}""", """{"action":"type","id":1,"text":"x"}""", """{"action":"tap","id":2}""", """{"action":"done","summary":"Ordered."}"""))
        val waits = mutableListOf<String>(); val did = mutableListOf<AgentStep>()
        val a = LiveAgent({ _, t, _ -> asked += t; r.removeFirst() }, { view }, { s, _ -> did += s; "ok" }, { true }, {}, wait = { q -> waits += q; if ("size" in q) "medium" else "carry on" })
        assertTrue(a.run("get the shirt") is AgentOutcome.Finished); assertContains(asked[1], "they said: medium"); assertContains(waits[1], "password box"); assertEquals(listOf<AgentStep>(AgentStep.Tap(2)), did, "the private box was never typed in"); assertContains(asked[2], "Don't touch it")
        val b = LiveAgent({ _, _, _ -> """{"action":"ask","question":"Which size?"}""" }, { view }, { _, _ -> "ok" }, { true }, {}, wait = { null }); assertEquals("Which size?", (b.run("x") as AgentOutcome.NeedsOwner).question)
    }
    @Test fun aMovingJobGetsMoreSteps() = runBlocking {
        var n = 0; val moving = LiveAgent({ _, _, _ -> if (n >= 7) """{"action":"done","summary":"Done."}""" else """{"action":"tap","id":2}""" }, { n++; ScreenView("a", listOf(UiNode(2, "Page $n", clickable = true))) }, { _, _ -> "ok" }, { true }, {}, maxSteps = 5)
        assertTrue(moving.run("x") is AgentOutcome.Finished); var m = 0
        val endless = LiveAgent({ _, _, _ -> """{"action":"tap","id":2}""" }, { m++; ScreenView("a", listOf(UiNode(2, "Page $m", clickable = true))) }, { _, _ -> "ok" }, { true }, {}, maxSteps = 5); assertContains((endless.run("x") as AgentOutcome.Failed).reason, "10 steps")
    }
    @Test fun itSaysItsDone() { assertEquals("Done, sir. The poster is on your phone.", AgentOutcome.Finished("The poster is on your phone.", 3).spoken("sir")); assertEquals("Sent to Ravi.", AgentOutcome.Finished("Sent to Ravi.", 3).spoken("sir")); assertFalse("Done" in AgentOutcome.Finished("I couldn't find Ravi.", 3).spoken("sir")) }
}
