package com.jithish.jarvis.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 4.1.0: a job goes on the moment the next thing can be pressed. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ReadyTest {
    private fun b(id: Int, t: String, top: Int = id * 100) = UiNode(id, t, clickable = true, right = 500, top = top, bottom = top + 80)
    private fun page(vararg t: String, app: String = "a", loading: Boolean = false) = ScreenView(app, t.mapIndexed { i, x -> b(i + 1, x) }, loading = loading)
    private val home = page("Display", "Sound")

    @Test fun `it goes as soon as the wanted thing stands still, though the page keeps moving`() = runTest {
        val v = Ready.wait(AgentStep.Tap(1), home, { s -> OnPage.one(s, "Screen timeout") }, {
            // The page is there after 200 ms, and a clock on it ticks for ever.
            if (currentTime < 200) home else page("Screen timeout", "Tick ${currentTime / 30}")
        }, { currentTime })
        assertEquals("Screen timeout", v.nodes[0].label); assertTrue(currentTime < 300, "took $currentTime")
    }

    @Test fun `on a slow phone that says nothing has moved, one look is enough`() = runTest {
        // A look takes half a second here. The page came at 300 ms, and nothing has moved since.
        var looks = 0; val moved = { if (currentTime >= 300) 300L else 0L }
        val v = Ready.wait(AgentStep.Tap(1), home, { s -> OnPage.one(s, "Screen timeout") }, { looks++; val now = if (currentTime < 300) home else page("Screen timeout"); delay(500); now }, { currentTime }, moved = moved)
        assertEquals("Screen timeout", v.nodes[0].label); assertEquals(2, looks); assertTrue(currentTime < 1_150, "took $currentTime")
        // Without word from the phone it has to see for itself.
        looks = 0; val from = currentTime
        Ready.wait(AgentStep.Tap(1), home, { s -> OnPage.one(s, "Screen timeout") }, { looks++; delay(500); page("Screen timeout") }, { currentTime }); assertEquals(2, looks); assertTrue(currentTime - from > 1_000)
        // A page that has moved while it was read is read again.
        looks = 0; val at = currentTime
        Ready.wait(AgentStep.Tap(1), home, { s -> OnPage.one(s, "Send") }, { looks++; val top = if (currentTime < at + 400) 900 else 400; delay(300); ScreenView("a", listOf(b(1, "Send", top = top))) }, { currentTime }, moved = { if (currentTime >= at + 400) at + 400 else currentTime }).let { assertEquals(400, it.nodes[0].top) }
    }

    @Test fun `where looking is slow, it waits for word that the page has come`() = runTest {
        // The press at 0 changes the page from 400 to 700 ms. One look, once it's at rest, is all it takes.
        Ready.cost = 300f; var looks = 0; val moved = { when { currentTime < 400 -> -1L; currentTime < 700 -> currentTime / 50 * 50; else -> 700L } }
        val v = Ready.wait(AgentStep.Tap(1), home, { s -> OnPage.one(s, "Screen timeout") }, { looks++; val now = if (currentTime < 700) home else page("Screen timeout"); delay(300); now }, { currentTime }, moved = moved, since = 0L)
        assertEquals("Screen timeout", v.nodes[0].label); assertEquals(1, looks); assertTrue(currentTime < 1_250, "took $currentTime")
        // Something small still stirs while the page is being read: where looks are slow, the one look has to do.
        looks = 0; val at = currentTime; Ready.cost = 300f
        Ready.wait(AgentStep.Tap(1), home, { s -> OnPage.one(s, "Screen timeout") }, { looks++; delay(300); page("Screen timeout") }, { currentTime }, moved = { if (currentTime < at + 330) at + 100 else at + 330 }, since = at); assertEquals(1, looks)
        // A press that does nothing is still over soon.
        val from = currentTime; Ready.wait(AgentStep.Tap(1), home, null, { delay(300); home }, { currentTime }, moved = { 700L }, since = from); assertTrue(currentTime - from < 1_900, "took ${currentTime - from}")
        Ready.cost = 0f
    }

    @Test fun `something still sliding in isn't pressed`() = runTest {
        val v = Ready.wait(AgentStep.Tap(1), home, { s -> OnPage.one(s, "Send") }, { ScreenView("a", listOf(b(1, "Send", top = (900 - currentTime).toInt().coerceAtLeast(400)))) }, { currentTime })
        assertEquals(400, v.nodes[0].top); assertTrue(currentTime in 500..650, "took $currentTime")
    }

    @Test fun `the same words on the page before the step don't count`() = runTest {
        // "Display" is on the first page too; what's meant is the one on the page that comes.
        val v = Ready.wait(AgentStep.Tap(1), home, { s -> OnPage.one(s, "Display") }, { if (currentTime < 300) home else page("Back", "Display") }, { currentTime })
        assertEquals("Back", v.nodes[0].label)
    }

    @Test fun `with nothing in mind it waits for the page to stand still, and longer while it loads`() = runTest {
        val v = Ready.wait(AgentStep.Tap(1), home, null, { when { currentTime < 100 -> home; currentTime < 900 -> page("Loading", loading = true); currentTime < 1000 -> page("One"); else -> page("One", "Two") } }, { currentTime })
        assertEquals(2, v.nodes.size); assertTrue(currentTime in 1_150..1_300, "took $currentTime")
    }

    @Test fun `a press that does nothing is over in half a second, and an empty moment between screens is waited out`() = runTest {
        Ready.wait(AgentStep.Tap(1), home, null, { home }, { currentTime }); assertTrue(currentTime < 600, "took $currentTime")
        val from = currentTime
        val v = Ready.wait(AgentStep.Tap(1), home, null, { if (currentTime - from < 700) ScreenView("", emptyList()) else page("New") }, { currentTime })
        assertEquals("New", v.nodes[0].label)
        val cut = currentTime; Ready.wait(AgentStep.Tap(1), home, null, { home }, { currentTime }, cut = { currentTime - cut > 60 }); assertTrue(currentTime - cut < 120)
    }

    @Test fun `the first step is read while the rest is still coming`() {
        val whole = """{"thought":"a {b} \"then\": c","say":"","action":"tap","id":2,"then":[{"action":"tap","target":"Send"}]}"""
        val at = (1..whole.length).first { AgentParser.head(whole.take(it)) != null }
        assertEquals(AgentStep.Tap(2), AgentParser.head(whole.take(at))!!.step); assertTrue(at <= whole.length - 35)
        assertNull(AgentParser.head("""{"action":"done","summary":"x","then":["""))
        assertNull(AgentParser.head("""{"action":"tap","id":2,"target":"then" """)); assertNull(AgentParser.head("""<think>{"action":"tap","id":2,"then":["""))
    }

    /** Pages that follow presses, each a moment later, and a brain that writes slowly. */
    private fun phone(clock: () -> Long): Triple<suspend () -> ScreenView, suspend (AgentStep, ScreenView) -> String, MutableList<String>> {
        var now = home; var coming: Pair<Long, ScreenView>? = null; val did = mutableListOf<String>()
        fun look(): ScreenView { coming?.takeIf { clock() >= it.first }?.let { now = it.second; coming = null }; return now }
        return Triple({ look() }, { s, v -> did += "${s.short(v)}@${clock()}"; coming = clock() + 250 to if (v.nodes[0].label == "Display") page("Brightness", "Screen timeout") else page("30 seconds", "1 minute"); "ok" }, did)
    }

    @Test fun `it acts while the brain still writes, then follows the plan without waiting`() = runTest {
        val (look, act, did) = phone { currentTime }
        val brain = object : AgentPlanner {
            override suspend fun next(system: String, turn: String, image: String?) = error("no")
            override suspend fun next(system: String, turn: String, image: String?, onText: (String) -> Unit): String {
                val s = """{"action":"tap","id":1,"then":[{"action":"tap","target":"Screen timeout"},{"action":"done","summary":"It's open, sir.","proof":"30 seconds"}]}"""
                s.chunked(10).forEach { delay(40); onText(it) }; return s
            }
        }
        val a = LiveAgent(brain, { look() }, act, { true }, {}, owner = "open the screen timeout page", prove = true, glance = look, clock = { currentTime })
        val end = a.run("open the screen timeout page")
        assertEquals("It's open, sir.", (end as AgentOutcome.Finished).summary); assertEquals(1, a.early); assertEquals(1, a.shown); assertEquals(true, a.proven)
        assertEquals(listOf("tap \"Display\"", "tap \"Screen timeout\""), did.map { it.substringBefore('@') })
        assertTrue(did[0].substringAfter('@').toLong() <= 200, did.toString()); assertTrue(currentTime < 1_300, "took $currentTime")
    }

    @Test fun `words alone go through several pages without a pause`() = runTest {
        val (look, act, did) = phone { currentTime }
        val plain = PlainJob(PlainWords.parse("tap Display and tap Screen timeout") { false }!!) { _, _ -> null }
        val end = LiveAgent({ _, _, _ -> error("no thought needed") }, { look() }, act, { true }, {}, plain = plain, glance = look, clock = { currentTime }).run("x")
        assertTrue(end is AgentOutcome.Finished); assertEquals(2, did.size); assertTrue(currentTime < 1_000, "took $currentTime")
    }

    @Test fun `what the screen shows settles a plain job, and nothing else`() {
        val end = page("Screen timeout", "30 seconds")
        fun shows(proof: String, said: String = "open the screen timeout page", first: ScreenView = home, last: String = "ok") = SecondLook.shows(proof, end, first, said, listOf(last))
        assertTrue(shows("30 seconds")); assertFalse(shows("")); assertFalse(shows("1 minute")); assertFalse(shows("30 seconds", first = end))
        assertFalse(shows("30 seconds", said = "set it to 30 seconds and tell Ravi")); assertFalse(shows("30 seconds", last = "\"x\" didn't respond"))
    }

    @Test fun `the brain reads each row once`() {
        fun n(id: Int, t: String, top: Int, bottom: Int, tap: Boolean = false, view: String = "") = UiNode(id, t, clickable = tap, left = 0, right = 500, top = top, bottom = bottom, viewId = view)
        val v = ScreenView("a", listOf(n(1, "", 0, 100, true), n(2, "Display", 10, 40), n(3, "Dark theme", 50, 90), n(4, "", 100, 200, true, "a:id/search_button"), n(5, "", 200, 300, true), n(6, "Send", 300, 400, true), n(7, "Send", 310, 390)))
        val t = v.describe().lines().drop(1)
        assertEquals(listOf("[2] \"Display\" (tap)", "[3] \"Dark theme\"", "[4] \"\" named search button (tap)", "[6] \"Send\" (tap)"), t)
    }
}
