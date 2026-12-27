package com.jithish.jarvis.core

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 4.1.0: a brain that goes quiet, runs out or loses its line costs the owner as little time as can be, and JARVIS says what's really wrong. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BrainSteadyTest {
    private fun route(n: String) = Route(n, n, "https://$n.example/v1", "m", "k")
    private val a = route("a"); private val b = route("b")
    private val hi = listOf(Msg.system("s"), Msg.user("hello"))

    private class T(val asked: MutableList<Pair<String, String>> = mutableListOf(), val say: suspend (Route, (String) -> Unit) -> TransportResult) : ChatTransport, Warms {
        var fresh = 0
        override fun warm(route: Route) {}
        override fun fresh() { fresh++ }
        override suspend fun send(route: Route, body: JsonObject, onText: (String) -> Unit): TransportResult { asked += route.providerId to body.toString(); return say(route, onText) }
    }
    private fun TestScope.brain(t: T, vararg r: Route) = Brain(t, { r.toList() }, now = { 1_000_000 + currentTime })

    @Test fun `an answer that breaks off is carried on by another brain`() = runTest {
        val t = T { r, say -> if (r == a) { say("The capital of France is"); awaitCancellation() } else { say("Paris."); TransportResult.Ok("Paris.", emptyList(), "stop") } }
        val heard = StringBuilder(); val r = brain(t, a, b).complete(hi, emptyList(), { heard.append(it) }, carryOn = true) as BrainResult.Ok
        assertEquals("The capital of France is Paris.", heard.toString()); assertEquals("The capital of France is Paris.", r.text)
        assertTrue(currentTime in 5_900..6_500, "$currentTime"); assertTrue("broke off there" in t.asked[1].second)
    }

    @Test fun `a whole sentence isn't carried on, and a job's plan never is`() = runTest {
        val t = T { r, say -> if (r == a) { say("It's Paris."); TransportResult.Fail(-1, "reset", textSoFar = "It's Paris.") } else error("not needed") }
        assertEquals("It's Paris.", (brain(t, a, b).complete(hi, emptyList(), {}, carryOn = true) as BrainResult.Ok).text)
        val u = T { _, say -> say("{\"act"); TransportResult.Fail(-1, "reset", textSoFar = "{\"act") }
        assertEquals("{\"act", (brain(u, a, b).complete(hi, emptyList(), {}) as BrainResult.Ok).text); assertEquals(1, u.asked.size)
    }

    @Test fun `it learns how quick a brain is and doesn't wait long for one that's stuck`() = runTest {
        var stuck = false
        val t = T { r, say -> if (r == a && stuck) awaitCancellation(); delay(300); say("ok"); TransportResult.Ok("ok", emptyList(), "stop") }
        val br = brain(t, a, b); repeat(3) { br.complete(hi, emptyList(), {}) }; assertEquals(300L, br.firstWordMs(a))
        stuck = true; val from = currentTime; val r = br.complete(hi, emptyList(), {}) as BrainResult.Ok
        assertEquals(b, r.route); assertTrue(currentTime - from < 1_500, "${currentTime - from}")
        // It remembers over a restart.
        val again = brain(t, a, b); again.restore(br.keep()); assertEquals(300L, again.firstWordMs(a)); assertFalse("slow" in again.keep() && again.restsUntil(a) > 1_000_000 + currentTime + 60_000)
    }

    @Test fun `one that said it's out of words isn't asked first`() = runTest {
        val t = T { r, say -> say("ok"); TransportResult.Ok("ok", emptyList(), "stop", if (r == a) Meter(8000, 100, 45_000, 50, 0) else null) }
        val br = brain(t, a, b); assertEquals(a, (br.complete(hi, emptyList(), {}) as BrainResult.Ok).route)
        assertEquals(b, (br.complete(listOf(Msg.system("x".repeat(8000)), Msg.user("hello")), emptyList(), {}) as BrainResult.Ok).route); assertEquals(listOf("a", "b"), t.asked.map { it.first })
        delay(46_000); assertEquals(a, (br.complete(hi, emptyList(), {}) as BrainResult.Ok).route)
    }

    @Test fun `it says what's really in the way, and is back the moment the line is`() = runTest {
        var line = false
        val t = T { _, say -> if (!line) TransportResult.Fail(-1, "no route") else { say("ok"); TransportResult.Ok("ok", emptyList(), "stop") } }
        val br = brain(t, a, b); assertEquals(BrainResult.Why.OFFLINE, (br.complete(hi, emptyList(), {}) as BrainResult.AllBusy).why)
        line = true; assertTrue(br.complete(hi, emptyList(), {}) is BrainResult.AllBusy); br.online(); assertEquals(1, t.fresh); assertTrue(br.complete(hi, emptyList(), {}) is BrainResult.Ok)
        fun why(code: Int) = T { _, _ -> TransportResult.Fail(code, "x") }
        assertEquals(BrainResult.Why.KEYS, (brain(why(401), a, b).complete(hi, emptyList(), {}) as BrainResult.AllBusy).why)
        assertEquals(BrainResult.Why.LIMITS, (brain(why(429), a, b).complete(hi, emptyList(), {}) as BrainResult.AllBusy).why)
        assertEquals(BrainResult.Why.DOWN, (brain(why(503), a, b).complete(hi, emptyList(), {}) as BrainResult.AllBusy).why)
    }

    @Test fun `a dead line with only one brain is tried once more on a new one`() = runTest {
        var n = 0; val t = T { _, say -> if (n++ == 0) awaitCancellation(); say("ok"); TransportResult.Ok("ok", emptyList(), "stop") }
        assertTrue(brain(t, a).complete(hi, emptyList(), {}) is BrainResult.Ok); assertEquals(2, n); assertTrue(currentTime < 9_000, "$currentTime"); assertEquals(1, t.fresh)
    }

    @Test fun `a tool call cut in half is asked for once more`() = runTest {
        var n = 0; val t = T { _, _ -> TransportResult.Ok("", listOf(ToolCall("1", "open_app", if (n++ == 0) "{\"name\": \"Wh" else "{\"name\": \"WhatsApp\"}")), if (n == 1) "length" else "stop") }
        assertEquals("{\"name\": \"WhatsApp\"}", (brain(t, a).complete(hi, emptyList(), {}) as BrainResult.Ok).toolCalls[0].arguments)
    }

    @Test fun `without a line JARVIS says so instead of blaming the limits`() = runTest {
        val j = Jarvis(brain(T { _, _ -> TransportResult.Fail(-1, "x") }, a), { "" }, { MemoryStore() }, { PrivacyFilter() })
        val said = j.handle("why is the sky blue", emptyList(), {}).reply; assertTrue("internet" in said, said); assertFalse("limit" in said)
        val sys = j.systemPrompt("why is the sky blue"); assertTrue(sys.indexOf("Now: ") > sys.indexOf("web_lookup"))
        assertEquals(sys.substringBefore("Now: ").take(1200), j.systemPrompt("open WhatsApp").take(1200))
    }
}
