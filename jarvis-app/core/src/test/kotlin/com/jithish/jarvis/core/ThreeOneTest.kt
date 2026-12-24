package com.jithish.jarvis.core

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** 3.1.0: how the four new things sit in the talk itself. */
class ThreeOneTest {
    private fun jarvis(ran: MutableList<ToolCall>, bodies: MutableList<String> = mutableListOf(), tool: (ToolCall) -> String = { "Done." }, talk: (Int) -> TransportResult): Jarvis {
        var n = 0
        return Jarvis(brain = Brain({ _, body, _ -> bodies += body.toString(); talk(++n) }, { BrainSettings(keys = mapOf("groq" to "k")).routes().take(1) }),
            tools = { c -> ran += c; tool(c) }, memory = { MemoryStore() }, privacy = { PrivacyFilter() }, screenAccess = { true }, taught = { listOf("Pay the EB bill") }, more = { true to true })
    }
    private fun does(name: String, args: String) = TransportResult.Ok("", listOf(ToolCall("c", name, args)), "tool_calls")

    @Test fun businessNumbersNeverReachTheBrain() = runTest {
        val ran = mutableListOf<ToolCall>(); val bodies = mutableListOf<String>(); val heard = StringBuilder()
        val j = jarvis(ran, bodies, { "4 orders today, ₹1,196 in all." }) { does(Tools.BUSINESS, """{"question":"Kojiba orders today"}""") }
        val t = j.handle("is Kojiba doing any better with orders than before", emptyList(), { heard.append(it) })
        assertEquals("4 orders today, ₹1,196 in all.", heard.toString()); assertTrue(t.hush); assertEquals(1, bodies.size); assertFalse(t.newMessages.any { "1,196" in it.content.orEmpty() }); assertContains(t.newMessages.last().content!!, "told you that directly")
    }

    @Test fun aTaughtJobIsOfferedAndRunByName() = runTest {
        val ran = mutableListOf<ToolCall>(); val bodies = mutableListOf<String>()
        val t = jarvis(ran, bodies, { "Done, the way you showed me." }) { does(Tools.TAUGHT, """{"name":"Pay the EB bill"}""") }.handle("settle this month's EB for me", emptyList(), {})
        assertContains(bodies[0], "Pay the EB bill"); assertEquals("Pay the EB bill", ran.single().str("name")); assertEquals("Done, the way you showed me.", t.reply); assertFalse(t.hush)
        // Text that was only read can't start one.
        assertIs<Own.Answer.Ask>(Own.asked(ToolCall("1", Tools.TAUGHT, """{"name":"Pay the EB bill"}"""), listOf("what does this page say"), "", true))
    }

    @Test fun correctedActsRunAsTheyAre() = runTest {
        val ran = mutableListOf<ToolCall>(); val c = ToolCall("1", Tools.CALL, """{"who":"Ravi Shankar"}""")
        val t = jarvis(ran, tool = { "Calling Ravi Shankar." }) { error("no brain needed") }.handle("no, I meant Ravi Shankar", emptyList(), {}, ready = listOf(c))
        assertEquals("Ravi Shankar", ran.single().str("who")); assertEquals("phone", t.source)
    }

    @Test fun theNewToolsShowOnlyWhenTheyCanWork() {
        val names = Tools.specs(true).map(Toolbox::nameOf); assertTrue(Tools.DIRECT.none { it in names })
        assertTrue(Tools.DIRECT.all { it in Tools.specs(true, taught = listOf("x y"), business = true, waiting = true).map(Toolbox::nameOf) }); assertFalse(Tools.TAUGHT in Tools.specs(false, taught = listOf("x y")).map(Toolbox::nameOf))
        assertTrue(Tools.BUSINESS in Toolbox.pick("how many duties are there")); assertTrue(Tools.WAITING in Toolbox.pick("who haven't I answered"))
    }
}
