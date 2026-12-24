package com.jithish.jarvis.core

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 1.1.0: reflexes, pause and the free brain's eyes. */
class LiveSessionTest {
    @Test fun reflexes() {
        assertEquals(Reflex.Stop, Reflex.parse("Stop"))
        assertEquals(Reflex.Stop, Reflex.parse("Jarvis, cancel that".replace(" that", "")))
        assertEquals(Reflex.Pause, Reflex.parse("hold on"))
        assertEquals(Reflex.Resume, Reflex.parse("Carry on."))
        assertEquals(Reflex.Do(AgentStep.Back, "Back."), Reflex.parse("go back"))
        assertEquals(Reflex.Do(AgentStep.Home, "Home."), Reflex.parse("Hey Jarvis go home"))
        assertEquals(Reflex.Do(AgentStep.Scroll(true), "Down."), Reflex.parse("scroll down please"))
        assertEquals(Reflex.Do(AgentStep.Scroll(false), "Up."), Reflex.parse("scroll up"))
        assertEquals(Reflex.Recap, Reflex.parse("what did you do?".trimEnd('?')))
        assertEquals(Reflex.EndSession, Reflex.parse("that's all"))
        assertEquals(Reflex.EndSession, Reflex.parse("Thats all"))
        assertEquals(Reflex.EndSession, Reflex.parse("end the session"))
        assertNull(Reflex.parse("go back to WhatsApp and tell Ravi I'm home"))
        assertNull(Reflex.parse("stop the music on Spotify"))
        assertEquals("I opened WhatsApp, then tapped \"Ravi\".", Reflex.recap(listOf("open WhatsApp: ok", "tap \"Ravi\": ok"), "sir"))
    }

    @Test fun pauseWaitsUntilResumed() = runBlocking {
        val view = ScreenView("x", listOf(UiNode(1, "A", clickable = true)))
        var acted = 0
        lateinit var agent: LiveAgent
        var i = 0
        val planner = AgentPlanner { _, _, _ -> if (i++ < 2) """{"action":"wait","seconds":1}""" else """{"action":"done","summary":"ok"}""" }
        agent = LiveAgent(planner, observe = { view.copy(nodes = listOf(UiNode(1, "A$i"))) }, act = { _, _ -> acted++; if (acted == 1) agent.pause(); "ok" }, confirm = { true }, narrate = {})
        val job = async { agent.run("x") }
        delay(600)
        assertEquals(1, acted)
        assertTrue(agent.paused)
        agent.resume()
        assertIs<AgentOutcome.Finished>(job.await())
        assertEquals(2, agent.log.size)
    }

    @Test fun picturesGoToVisionRoutes() = runBlocking {
        val sent = mutableListOf<Pair<Route, Boolean>>()
        val text = Route("groq", "Groq", "u", "gpt-oss", "k")
        val eyes = Route("groq", "Groq vision", "u", "qwen-vision", "k")
        val transport = ChatTransport { route, body, _ ->
            sent += route to body.toString().contains("image_url")
            TransportResult.Ok("""{"action":"back"}""", emptyList(), "stop")
        }
        val planner = BrainPlanner(Brain(transport, { listOf(text) })) { listOf(eyes) }
        planner.next("s", "t", null)
        planner.next("s", "t", "data:image/jpeg;base64,AA")
        assertEquals(listOf(text to false, eyes to true), sent)
        val blind = BrainPlanner(Brain(transport, { listOf(text) }))
        sent.clear(); blind.next("s", "t", "data:image/jpeg;base64,AA")
        assertEquals(listOf(text to false), sent)
        val best = Route("plan", "Plan", "u", "deep", "k")
        sent.clear(); BrainPlanner(Brain(transport, { listOf(text) }), { listOf(best, text) }).next("s", "t", null)
        assertEquals(listOf(best to false), sent)
    }
}
