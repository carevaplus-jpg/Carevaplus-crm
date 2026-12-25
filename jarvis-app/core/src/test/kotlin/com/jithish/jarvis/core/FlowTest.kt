package com.jithish.jarvis.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FlowTest {
    private fun b(id: Int, t: String, view: String = "", edit: Boolean = false, top: Int = id * 100) = UiNode(id, t, clickable = !edit, editable = edit, viewId = view, left = 0, top = top, right = 500, bottom = top + 80)
    private val list = ScreenView("com.whatsapp", listOf(b(1, "Search", "search"), b(2, "Ravi")))
    private val chat = ScreenView("com.whatsapp", listOf(b(4, "Message", "entry", edit = true), b(7, "Send", "send")))

    /** A small stand-in for an app: which screen follows which step. */
    private class Phone(var now: ScreenView, val next: (AgentStep, ScreenView) -> ScreenView) { val did = mutableListOf<AgentStep>(); fun act(s: AgentStep): String { did += s; now = next(s, now); return "ok" } }

    @Test fun `one thought does several steps, each found on its own screen`() = runBlocking {
        val p = Phone(list) { s, v -> if (s == AgentStep.Tap(2)) chat else if (s is AgentStep.Type) chat.copy(nodes = listOf(b(4, s.text, "entry", edit = true), b(7, "Send", "send"))) else v.copy(nodes = v.nodes + b(9, "Sent")) }
        var thoughts = 0; val nexts = mutableListOf<String>()
        val a = LiveAgent({ sys, _, _ -> if (sys == SecondLook.SYSTEM) """{"done": true}""" else { thoughts++; """{"action":"tap","id":2,"then":[{"action":"type","target":"Message","text":"I'm late"},{"action":"tap","target":"Send"},{"action":"done","summary":"Sent, sir."}]}""" } },
            { p.now }, { s, _ -> p.act(s) }, { true }, {}, owner = "tell Ravi on WhatsApp I'm late", prove = true, onNext = { nexts += it })
        val end = a.run("tell Ravi I'm late")
        assertEquals("Sent, sir.", (end as AgentOutcome.Finished).summary); assertEquals(1, thoughts); assertEquals(3, a.ahead)
        assertEquals(listOf(AgentStep.Tap(2), AgentStep.Type(4, "I'm late"), AgentStep.Tap(7)), p.did)
        assertTrue(nexts.any { it.startsWith("type \"I'm late\", then tap \"Send\"") }, nexts.toString())
    }

    @Test fun `when the next screen isn't what was expected it thinks again`() = runBlocking {
        val other = ScreenView("com.whatsapp", listOf(b(1, "Update WhatsApp")))
        val p = Phone(list) { s, v -> if (s == AgentStep.Tap(2)) other else v }
        val r = ArrayDeque(listOf("""{"action":"tap","id":2,"then":[{"action":"tap","target":"Send"}]}""", """{"action":"done","summary":"It wants an update first."}"""))
        val a = LiveAgent({ _, _, _ -> r.removeFirst() }, { p.now }, { s, _ -> p.act(s) }, { true }, {})
        assertTrue(a.run("message Ravi") is AgentOutcome.Finished); assertEquals(1, p.did.size); assertEquals(0, a.ahead)
    }

    @Test fun `a step ahead means one plain thing or nothing`() {
        fun tap(t: String) = AgentMove(AgentStep.Tap(-1), target = t)
        val two = ScreenView("a", listOf(b(1, "Ravi"), b(2, "Ravi")))
        assertNull(Chain.resolve(tap("Ravi"), list, two)); assertNull(Chain.resolve(tap("Rav"), list, list))
        assertEquals(AgentStep.Tap(2), Chain.resolve(tap("ravi"), list, list)!!.step)
        // A row and the words in it are one thing.
        val row = ScreenView("a", listOf(UiNode(1, "Ravi", clickable = true, right = 500, bottom = 100), UiNode(2, "Ravi", left = 10, top = 10, right = 90, bottom = 40)))
        assertEquals(AgentStep.Tap(1), Chain.resolve(tap("Ravi"), list, row)!!.step)
        // By number: the same thing after the list has moved, and not in another app.
        val moved = ScreenView("com.whatsapp", listOf(b(1, "New"), b(2, "Search", "search"), b(3, "Ravi")))
        assertEquals(AgentStep.Tap(3), Chain.resolve(AgentMove(AgentStep.Tap(2)), list, moved)!!.step)
        assertNull(Chain.resolve(AgentMove(AgentStep.Tap(2)), list, moved.copy(app = "com.bank")))
        assertEquals(AgentStep.Type(4, "hi"), Chain.resolve(AgentMove(AgentStep.Type(-1, "hi"), target = "Type a message"), list, chat)!!.step)
    }

    @Test fun `the plan is read, and a step it can't read ends it`() {
        val m = AgentParser.parse("""{"action":"tap","id":3,"then":[{"action":"scroll"},{"action":"fly"},{"action":"back"}]}""")!!
        assertEquals(listOf<AgentStep>(AgentStep.Scroll(true)), m.then.map { it.step })
        assertTrue(AgentParser.parse("""{"action":"ask","question":"Which?","then":[{"action":"back"}]}""")!!.then.isEmpty())
        assertNull(AgentParser.parse("""{"action":"tap","target":"Send"}"""))
    }

    @Test fun `passwords and paying are still held in a plan`() = runBlocking {
        val pay = ScreenView("shop", listOf(b(1, "Next"), b(2, "Pay now"))); var asked = 0
        val p = Phone(pay) { s, v -> v.copy(nodes = v.nodes + b(3 + 1, "x$s")) }
        val a = LiveAgent({ _, _, _ -> """{"action":"tap","id":1,"then":[{"action":"tap","target":"Pay now"}]}""" }, { p.now }, { s, _ -> p.act(s) }, { asked++; false }, {}, owner = "buy the soap")
        assertTrue(a.run("buy the soap") is AgentOutcome.Stopped); assertEquals(1, asked); assertEquals(1, p.did.size)
        val pw = ScreenView("x", listOf(b(1, "Next"), UiNode(2, "", "Password", editable = true, password = true)))
        val q = Phone(pw) { _, v -> v.copy(nodes = v.nodes + b(5, "y")) }
        val c = LiveAgent({ _, _, _ -> """{"action":"tap","id":1,"then":[{"action":"type","target":"Password","text":"x"}]}""" }, { q.now }, { s, _ -> q.act(s) }, { true }, {})
        assertTrue(c.run("sign in") is AgentOutcome.NeedsOwner); assertEquals(1, q.did.size)
    }

    @Test fun `a hand on the screen comes first, and the plan is made again`() = runBlocking {
        val hands = mutableListOf<Boolean>(); val turns = mutableListOf<String>(); lateinit var a: LiveAgent
        val p = Phone(list) { s, v -> if (s == AgentStep.Tap(1)) { a.touched(); chat } else v }
        a = LiveAgent({ _, t, _ -> turns += t; if (turns.size == 1) """{"action":"tap","id":1,"then":[{"action":"tap","target":"Send"}]}""" else """{"action":"done","summary":"Done."}""" }, { p.now }, { s, _ -> p.act(s) }, { true }, {}, onHand = { hands += it })
        a.letGoMs = 120; val from = System.currentTimeMillis()
        assertTrue(a.run("x") is AgentOutcome.Finished); assertEquals(listOf(true, false), hands); assertEquals(1, p.did.size)
        assertTrue(System.currentTimeMillis() - from >= 100); assertTrue(turns[1].contains("using the screen themselves"))
        // Touched while it was thinking: what it thought up isn't done.
        val did = mutableListOf<AgentStep>(); var k = 0; lateinit var c: LiveAgent
        c = LiveAgent({ _, _, _ -> if (k++ == 0) { c.touched(); """{"action":"tap","id":2}""" } else """{"action":"done","summary":"Done."}""" }, { list }, { s, _ -> did += s; "ok" }, { true }, {}); c.letGoMs = 60
        c.run("x"); assertTrue(did.isEmpty())
    }

    @Test fun `a message gets a breath, and a word from the owner holds it`() = runBlocking {
        val shown = mutableListOf<Long>(); val did = mutableListOf<AgentStep>(); val turns = mutableListOf<String>()
        fun agent(ms: Long) = LiveAgent({ _, t, _ -> turns += t; if (did.isEmpty() && turns.size == 1) """{"action":"tap","id":7}""" else """{"action":"done","summary":"Done."}""" }, { chat }, { s, _ -> did += s; "ok" }, { error("it doesn't ask") }, {}, owner = "send it to Ravi", breath = { ms }, onBreath = { ms, on -> shown += ms; if (ms > 0) assertEquals("Send", on!!.label) })
        val from = System.currentTimeMillis(); agent(200).run("send it"); assertEquals(listOf<AgentStep>(AgentStep.Tap(7)), did); assertEquals(listOf(200L, 0L), shown); assertTrue(System.currentTimeMillis() - from >= 190)
        did.clear(); turns.clear(); val b = agent(5_000); launch { delay(150); b.tell("no, not yet") }
        b.run("send it"); assertTrue(did.isEmpty()); assertTrue(turns[1].contains("no, not yet")); assertTrue(b.log.any { it.startsWith("held back") })
        did.clear(); turns.clear(); val c = agent(5_000); launch { delay(100); c.stop() }; assertTrue(c.run("send it") is AgentOutcome.Stopped); assertTrue(did.isEmpty())
    }

    @Test fun `the named app is opened before the first thought`() = runBlocking {
        val order = mutableListOf<String>()
        LiveAgent({ _, t, _ -> order += "think"; assertTrue(t.contains("open WhatsApp -> ")); """{"action":"done","summary":"Done."}""" }, { list }, { s, _ -> order += s.short(); "Opening WhatsApp." }, { true }, {}, opening = "WhatsApp").run("x")
        assertEquals(listOf("open WhatsApp", "think"), order)
    }

    @Test fun `which app the owner named`() {
        val apps = setOf("whatsapp", "youtube", "youtube music", "settings", "phone", "google pay", "gmail", "telegram", "messages"); val has = { n: String -> n.lowercase() in apps }
        for ((said, app) in listOf("message Ravi on WhatsApp that I'm running late" to "WhatsApp", "Hey Jarvis, open YouTube and search for AR Rahman" to "YouTube", "open youtube music and play something calm" to "youtube music",
            "open the Display settings" to "Settings", "find Ravi's last mail in my Gmail" to "Gmail", "take a photo with my phone" to null, "tell Ravi that I'm on Telegram" to null,
            "send the picture from WhatsApp on Telegram" to null, "turn on the hotspot" to null, "write \"meet me on Telegram\" to Ravi" to null)) assertEquals(app, HeadStart.app(said, has), said)
        assertEquals("YouTube", HeadStart.early("open YouTube and", has)); assertNull(HeadStart.early("open YouTube", has)); assertNull(HeadStart.early("open you", has)); assertNull(HeadStart.early("message Ravi on WhatsApp and", has))
        assertEquals("youtube music", HeadStart.early("open youtube music and play", has))
    }

    @Test fun `quicker and slower`() {
        assertEquals(Reflex.Speed(true), Reflex.parse("Jarvis, go faster")); assertEquals(Reflex.Speed(false), Reflex.parse("slow down"))
        assertEquals(Pace.FAST, Pace.STEADY.quicker()); assertEquals(Pace.FAST, Pace.FAST.quicker()); assertEquals(Pace.CALM, Pace.of("calm")); assertEquals(Pace.STEADY, Pace.of("?"))
        assertFalse(Pace.entries.any { it.breathMs < 1_000 }); assertNotNull(AgentPrompt.system("sir").takeIf { "\"then\"" in it })
    }
}
