package com.jithish.jarvis.core

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 1.0.0: the live agent loop. */
class LiveAgentTest {
    private val home = ScreenView("launcher", listOf(UiNode(1, "WhatsApp", clickable = true), UiNode(2, "Settings", clickable = true)))
    private val chats = ScreenView("com.whatsapp", listOf(UiNode(1, "Ravi", clickable = true), UiNode(2, "Amma", clickable = true)))
    private val chat = ScreenView("com.whatsapp", listOf(UiNode(1, "Message", editable = true), UiNode(2, "", desc = "Send", clickable = true)), keyboard = true)

    @Test fun parsesMovesLeniently() {
        assertEquals(AgentStep.Tap(4), AgentParser.parse("""Sure! ```json {"action":"tap","id":4,"say":"Opening it"} ```""")?.step)
        assertEquals(AgentStep.Type(3, "on my way", true), AgentParser.parse("""{"action":"type","id":"#3","text":"on my way","enter":true}""")?.step)
        assertEquals(AgentStep.Scroll(false), AgentParser.parse("""{"action":"scroll","direction":"up"}""")?.step)
        assertEquals(AgentStep.OpenApp("WhatsApp"), AgentParser.parse("""<think>hmm</think>{"action":"open_app","app":"WhatsApp"}""")?.step)
        assertIs<AgentStep.Done>(AgentParser.parse("""{"action":"done","summary":"Sent."}""")?.step)
        assertNull(AgentParser.parse("I'll tap the button"))
        assertNull(AgentParser.parse("""{"action":"tap"}"""))
    }

    @Test fun onlyPayingAndDeletingNeedAYes() {
        fun one(label: String, app: String = "shop") = ScreenView(app, listOf(UiNode(1, label, clickable = true)))
        val yes = JobYes(AskRules())
        assertNull(yes.question(AgentStep.Tap(2), chat, "message Ravi"))
        assertNull(yes.question(AgentStep.Tap(1), chats, "message Ravi"))
        assertNull(yes.question(AgentStep.Type(1, "hi", enter = true), chat, "message Ravi hi"))
        assertNotNull(yes.question(AgentStep.Tap(1), one("Place order"), "order it"))
        assertNotNull(yes.question(AgentStep.Tap(1), one("Delete"), "delete it"))
        // Sending wasn't the owner's idea: a page can't make it so.
        assertNotNull(yes.question(AgentStep.Tap(2), chat, "what's on this page"))
        val pw = ScreenView("bank", listOf(UiNode(1, "Password", editable = true, password = true)))
        assertNotNull(AgentRisk.blocked(AgentStep.Type(1, "secret"), pw))
        assertNotNull(AgentRisk.blocked(AgentStep.Type(1, "1234"), ScreenView("x", listOf(UiNode(1, "Enter OTP", editable = true)))))
        assertNull(AgentRisk.blocked(AgentStep.Type(1, "600001"), ScreenView("x", listOf(UiNode(1, "PIN code", editable = true)))))
    }

    private fun scripted(vararg replies: String) = object : AgentPlanner {
        var i = 0
        val turns = mutableListOf<String>()
        override suspend fun next(system: String, turn: String, image: String?): String { turns += turn; return replies[minOf(i++, replies.size - 1)] }
    }

    @Test fun doesAJobWithoutAskingToSend() = runBlocking {
        val screens = ArrayDeque(listOf(home, chats, chat, chat, chats))
        var current = home
        val done = mutableListOf<String>()
        val asked = mutableListOf<String>()
        val said = mutableListOf<String>()
        val planner = scripted(
            """{"action":"open_app","app":"WhatsApp","say":"Opening WhatsApp"}""",
            """{"action":"tap","id":1}""",
            """{"action":"type","id":1,"text":"Running late"}""",
            """{"action":"tap","id":2,"say":"Sending it"}""",
            """{"action":"done","summary":"Told Ravi you're running late, sir."}""",
        )
        val agent = LiveAgent(planner, observe = { current = screens.removeFirstOrNull() ?: current; current },
            act = { s, v -> done += s.short(v); "ok" }, confirm = { asked += it; true }, narrate = { said += it })
        val out = agent.run("tell Ravi on WhatsApp I'm running late")
        assertEquals(AgentOutcome.Finished("Told Ravi you're running late, sir.", 4), out)
        assertEquals(listOf("open WhatsApp", "tap \"Ravi\"", "type \"Running late\"", "tap \"Send\""), done)
        assertTrue(asked.isEmpty())
        assertEquals(listOf("Opening WhatsApp", "Sending it"), said)
        assertTrue(planner.turns.last().contains("tap \"Send\" -> ok"))
    }

    @Test fun aNoStopsTheJob() = runBlocking {
        val shop = ScreenView("shop", listOf(UiNode(2, "Buy now ₹499", clickable = true)))
        val agent = LiveAgent(scripted("""{"action":"tap","id":2}"""), observe = { shop }, act = { _, _ -> error("must not act") }, confirm = { false }, narrate = {})
        assertEquals(AgentOutcome.Stopped(0), agent.run("buy it"))
    }

    @Test fun stopsWhenToldAndGivesUpOnNonsense() = runBlocking {
        lateinit var agent: LiveAgent
        agent = LiveAgent(scripted("""{"action":"scroll"}"""), observe = { home }, act = { _, _ -> agent.stop(); "ok" }, confirm = { true }, narrate = {})
        assertIs<AgentOutcome.Stopped>(agent.run("look around"))
        val confused = LiveAgent(scripted("I don't know"), observe = { home }, act = { _, _ -> "ok" }, confirm = { true }, narrate = {})
        assertIs<AgentOutcome.Failed>(confused.run("x"))
        val stuck = LiveAgent(scripted("""{"action":"tap","id":2}"""), observe = { home }, act = { _, _ -> "ok" }, confirm = { true }, narrate = {})
        val out = stuck.run("y")
        assertIs<AgentOutcome.Failed>(out); assertTrue(out.reason.contains("stopped changing"))
    }

    @Test fun askAndPasswordGoBackToTheOwner() = runBlocking {
        val ask = LiveAgent(scripted("""{"action":"ask","question":"Which Ravi, sir?"}"""), observe = { chats }, act = { _, _ -> "ok" }, confirm = { true }, narrate = {})
        assertEquals(AgentOutcome.NeedsOwner("Which Ravi, sir?", 0), ask.run("message Ravi"))
        val pw = ScreenView("bank", listOf(UiNode(1, "Password", editable = true, password = true)))
        val typing = LiveAgent(scripted("""{"action":"type","id":1,"text":"x"}"""), observe = { pw }, act = { _, _ -> error("no") }, confirm = { true }, narrate = {})
        assertIs<AgentOutcome.NeedsOwner>(typing.run("log in"))
    }

    @Test fun astraUsesTheResponsesApi() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":{"message":"image input is not supported for this model"}}"""))
        server.enqueue(MockResponse().setBody("""{"output":[{"type":"reasoning","summary":[]},{"type":"message","content":[{"type":"output_text","text":"{\"action\":\"back\"}"}]}],"usage":{"input_tokens":2000,"output_tokens":100}}"""))
        server.start()
        val astra = AstraPlanner("sk-test", baseUrl = server.url("/v1").toString())
        assertEquals("""{"action":"back"}""", astra.next("sys", "turn", "data:image/jpeg;base64,AAAA"))
        val first = JarvisJson.parseToJsonElement(server.takeRequest().body.readUtf8()) as JsonObject
        assertEquals("/v1/responses", server.takeRequest().path)
        assertEquals("gpt-6.3-astra", (first["model"] as JsonPrimitive).content)
        val content = ((first["input"] as JsonArray)[0] as JsonObject)["content"] as JsonArray
        assertEquals(2, content.size)
        assertEquals(0.02, astra.dollars(), 0.0001)
        server.enqueue(MockResponse().setResponseCode(401))
        assertTrue(runCatching { astra.next("s", "t", null) }.exceptionOrNull()?.message!!.contains("key"))
        server.shutdown()
    }

    @Test fun liveToolIsOffered() {
        assertTrue(Tools.specs(screenAccess = true).joinToString().contains(Tools.LIVE))
        assertTrue(home.describe().contains("[1] \"WhatsApp\" (tap)"))
    }
}
