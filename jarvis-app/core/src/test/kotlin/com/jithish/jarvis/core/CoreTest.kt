package com.jithish.jarvis.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreamTest {
    @Test fun textAndToolCallsArriveInPieces() {
        val acc = StreamAccumulator()
        val lines = listOf(
            """data: {"choices":[{"delta":{"role":"assistant","content":"Hel"}}]}""",
            """data: {"choices":[{"delta":{"content":"lo"}}]}""",
            """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"c1","type":"function","function":{"name":"open_app","arguments":"{\"na"}}]}}]}""",
            """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"me\":\"YouTube\"}"}}]}}]}""",
            """data: {"choices":[{"delta":{},"finish_reason":"tool_calls"}]}""",
            "",
            "data: [DONE]",
        )
        val pieces = lines.mapNotNull { acc.feedLine(it) }
        assertEquals(listOf("Hel", "lo"), pieces)
        assertEquals("Hello", acc.text())
        val calls = acc.toolCalls()
        assertEquals(1, calls.size)
        assertEquals("open_app", calls[0].name)
        assertEquals("YouTube", calls[0].str("name"))
        assertEquals("tool_calls", acc.finishReason)
        assertTrue(acc.done)
    }

    @Test fun errorInsideStreamIsCaught() {
        val acc = StreamAccumulator()
        acc.feedLine("""data: {"error":{"message":"Rate limit reached for requests per day (RPD)"}}""")
        assertEquals("Rate limit reached for requests per day (RPD)", acc.error)
    }
}

class TransportTest {
    @Test fun streamsFromRealHttpServer() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setHeader("content-type", "text/event-stream").setBody(
                    "data: {\"choices\":[{\"delta\":{\"content\":\"Vanakkam\"}}]}\n\n" +
                        "data: {\"choices\":[{\"delta\":{\"content\":\" Jithish\"}}]}\n\ndata: [DONE]\n\n",
                ),
            )
            server.enqueue(MockResponse().setResponseCode(429).setHeader("retry-after", "7").setBody("""{"error":{"message":"Rate limit reached for model on tokens per minute"}}"""))
            server.start()
            val route = Route("groq", "Test", server.url("/openai/v1").toString(), "m", "k")
            val t = OkHttpTransport()
            val got = StringBuilder()
            val ok = t.send(route, JsonObject(emptyMap())) { got.append(it) }
            assertIs<TransportResult.Ok>(ok)
            assertEquals("Vanakkam Jithish", got.toString())
            val req = server.takeRequest()
            assertEquals("/openai/v1/chat/completions", req.path)
            assertEquals("Bearer k", req.getHeader("Authorization"))
            val fail = t.send(route, JsonObject(emptyMap())) {}
            assertIs<TransportResult.Fail>(fail)
            assertEquals(429, fail.code)
            assertEquals(7, fail.retryAfterSec)
            assertFalse(fail.looksDaily)
        }
    }
}

class BrainTest {
    private fun routes() = BrainSettings(
        keys = mapOf("groq" to "g", "cerebras" to "c"),
        models = mapOf("groq" to listOf("a", "b")),
    ).routes()

    @Test fun routesFollowKeysAndModels() {
        val r = routes()
        assertEquals(listOf("groq/a", "groq/b", "cerebras/qwen-3.8-27b", "cerebras/gpt-oss-120b"), r.map { it.key })
        val withCustom = BrainSettings(keys = mapOf("groq" to "g"), customBaseUrl = "https://me--llm.modal.run/v1", customModel = "qwen", customFirst = true).routes()
        assertEquals("custom/qwen", withCustom.first().key)
        assertEquals(0, BrainSettings().routes().size)
    }

    @Test fun fallsBackWhenALimitIsHitAndRestsThatRoute() = runTest {
        var clock = 1_000_000L
        val tried = mutableListOf<String>()
        val transport = ChatTransport { route, _, onText ->
            tried += route.key
            if (route.key == "groq/a") TransportResult.Fail(429, "Rate limit reached: requests per day (RPD)")
            else { onText("hi"); TransportResult.Ok("hi", emptyList(), "stop") }
        }
        val brain = Brain(transport, ::routes) { clock }
        val first = brain.complete(listOf(Msg.user("x")), emptyList(), {})
        assertIs<BrainResult.Ok>(first)
        assertEquals("groq/b", first.route.key)
        tried.clear()
        brain.complete(listOf(Msg.user("x")), emptyList(), {})
        assertEquals(listOf("groq/b"), tried, "the daily-limited route rests")
        clock += 3 * 3600_000L + 1
        tried.clear()
        brain.complete(listOf(Msg.user("x")), emptyList(), {})
        assertEquals("groq/a", tried.first(), "after the rest it is tried again")
    }

    @Test fun allBusyAndNoKeys() = runTest {
        val brain = Brain({ _, _, _ -> TransportResult.Fail(429, "slow down") }, ::routes) { 0L }
        val r = brain.complete(listOf(Msg.user("x")), emptyList(), {})
        assertIs<BrainResult.AllBusy>(r)
        assertEquals(60_000L, r.readyAtMillis)
        assertEquals(BrainResult.NoKeys, Brain({ _, _, _ -> error("no") }, { emptyList() }).complete(emptyList(), emptyList(), {}))
    }

    @Test fun requestBody() {
        val brain = Brain({ _, _, _ -> error("no") }, ::routes)
        val r = Route("groq", "x", "https://api.groq.com/openai/v1", "openai/gpt-oss-120b", "k")
        val body = brain.body(r, listOf(Msg.user("hi")), Tools.specs(false), 0.5).toString()
        assertTrue(body.contains("\"reasoning_effort\":\"low\""))
        assertTrue(body.contains("\"stream\":true"))
        assertTrue(body.contains("\"name\":\"open_app\""))
        assertFalse(body.contains("screen_action"))
        fun effort(p: String, m: String, tools: Boolean) = Regex("\"reasoning_effort\":\"(\\w+)\"").find(brain.body(r.copy(providerId = p, model = m), emptyList(), if (tools) Tools.specs(false) else emptyList(), 0.5).toString())?.groupValues?.get(1)
        // 4.1.0: Qwen thinks at length unless it's told not to; the owner's own model is left as it is.
        assertEquals("low", effort("cerebras", "gpt-oss-120b", false)); assertEquals("none", effort("groq", "qwen/qwen3.8-27b", false)); assertEquals("low", effort("groq", "qwen/qwen3.8-27b", true))
        assertEquals(null, effort("custom", "qwen", true)); assertEquals(null, effort("openrouter", "openrouter/free", true))
    }
}

class QuickCommandsTest {
    private fun tool(s: String) = (QuickCommands.parse(s) as? QuickCommands.Quick.Tool)?.call

    @Test fun commonCommands() {
        assertEquals("open_app" to "WhatsApp", tool("Open WhatsApp")!!.let { it.name to it.str("name") })
        assertEquals("YouTube", tool("hey jarvis, launch the YouTube app")!!.str("name"))
        assertEquals("Amma", tool("Call Amma")!!.str("who"))
        assertEquals("true", tool("turn on the torch")!!.str("on"))
        assertEquals("false", tool("flashlight off")!!.str("on"))
        val alarm = tool("set an alarm for 6:30 am")!!
        assertEquals(6, alarm.int("hour")); assertEquals(30, alarm.int("minute"))
        assertEquals(19, tool("alarm at 7 pm")!!.int("hour"))
        assertEquals(0, tool("set alarm for 12 am")!!.int("hour"))
        assertEquals(300, tool("set a timer for 5 minutes")!!.int("seconds"))
        assertIs<QuickCommands.Quick.Time>(QuickCommands.parse("What time is it?"))
    }

    @Test fun leavesRealQuestionsToTheBrain() {
        assertNull(QuickCommands.parse("open WhatsApp and tell Praveen I'm late"))
        assertNull(QuickCommands.parse("call me when the rain stops and remind me about the meeting"))
        assertNull(QuickCommands.parse("what is the capital of France"))
        assertNull(QuickCommands.parse("why is the torch app draining my battery so much today"))
        assertNull(QuickCommands.parse("set an alarm for 25:00"))
    }
}

class TextToolsTest {
    @Test fun privacy() {
        val p = PrivacyFilter()
        assertNotNull(p.reason("my OTP is 445566"))
        assertNotNull(p.reason("what is my salary after tax"))
        assertNotNull(p.reason("card 4111 1111 1111 1111 expires soon"))
        assertNotNull(p.reason("என் கடவுச்சொல் என்ன"))
        assertNull(p.reason("Book a nurse visit for Mr Raja at the hospital"))
        assertNull(p.reason("call 9876543210"))
        assertNotNull(PrivacyFilter(listOf("project x")).reason("status of Project X?"))
    }

    @Test fun sentences() {
        val c = SentenceChunker()
        val out = mutableListOf<String>()
        "Sure, I'll set that up. It costs 3.5 rupees per unit, which is cheap! Anything else?".chunked(7).forEach { out += c.push(it) }
        c.flush()?.let { out += it }
        assertEquals(listOf("Sure, I'll set that up.", "It costs 3.5 rupees per unit, which is cheap!", "Anything else?"), out)
    }

    @Test fun thinkTagsAreHidden() {
        val f = ThinkFilter()
        val out = StringBuilder()
        listOf("Hi <th", "ink>secret plan</thi", "nk> there").forEach { out.append(f.push(it)) }
        out.append(f.flush())
        assertEquals("Hi  there", out.toString())
        assertEquals("ok", ThinkFilter.strip("<think>a\nb</think>ok"))
    }

    @Test fun tamilAndSpeakable() {
        assertTrue(Lang.isTamil("வணக்கம், எப்படி இருக்கீங்க?"))
        assertFalse(Lang.isTamil("Vanakkam, epdi irukeenga?"))
        assertEquals("Open the link: a link", Speakable.of("**Open** the link: https://x.com/a"))
    }

    @Test fun confirmRules() {
        assertFalse(Tools.needsConfirm(ToolCall("1", Tools.CALL, """{"who":"Amma"}""")))
        assertFalse(Tools.needsConfirm(ToolCall("1", Tools.SCREEN_ACTION, """{"action":"tap","text":"Send"}""")))
        assertTrue(Tools.needsConfirm(ToolCall("1", Tools.SCREEN_ACTION, """{"action":"tap","text":"Send"}"""), AskRules(reach = true)))
        assertTrue(Tools.needsConfirm(ToolCall("1", Tools.SCREEN_ACTION, """{"action":"tap","text":"Pay ₹500"}""")))
        assertFalse(Tools.needsConfirm(ToolCall("1", Tools.SCREEN_ACTION, """{"action":"tap","text":"Pay ₹500"}"""), AskRules(pay = false)))
        assertFalse(Tools.needsConfirm(ToolCall("1", Tools.SCREEN_ACTION, """{"action":"tap","text":"Settings"}""")))
        assertFalse(Tools.needsConfirm(ToolCall("1", Tools.OPEN_APP, """{"name":"Maps"}""")))
    }
}

class MemoryTest {
    @Test fun addForgetAndSave() {
        val m = MemoryStore(now = { 5 })
        m.add("Prefers Tamil in the morning.")
        m.add("prefers tamil in the morning")
        m.add("Sister's name is Divya")
        assertEquals(2, m.all.size)
        assertEquals(1, m.forget("sister's name"))
        val back = MemoryStore.fromJson(m.toJson())
        assertEquals(listOf("Prefers Tamil in the morning"), back.all.map { it.text })
        assertEquals("- Prefers Tamil in the morning", back.promptBlock())
    }
}

class JarvisTest {
    private val fixed = ZonedDateTime.of(2026, 12, 18, 22, 30, 0, 0, ZoneId.of("Asia/Kolkata"))

    private fun jarvis(transport: ChatTransport, ran: MutableList<ToolCall>, memory: MemoryStore = MemoryStore()) = Jarvis(
        brain = Brain(transport, { BrainSettings(keys = mapOf("groq" to "k")).routes() }),
        tools = { c -> ran += c; if (c.name == Tools.REMEMBER) { memory.add(c.str("fact")!!); "Saved." } else "Opened ${c.str("name")}." },
        memory = { memory },
        privacy = { PrivacyFilter() },
        clock = { fixed },
    )

    @Test fun quickCommandSkipsTheCloud() = runTest {
        val ran = mutableListOf<ToolCall>()
        val j = jarvis({ _, _, _ -> error("cloud must not be used") }, ran)
        val t = j.handle("open YouTube", emptyList(), {})
        assertEquals("Opened YouTube.", t.reply)
        assertEquals("phone", t.source)
        assertEquals("It's 10:30 PM.", j.handle("what time is it", emptyList(), {}).reply)
    }

    @Test fun toolLoopThenAnswer() = runTest {
        val ran = mutableListOf<ToolCall>()
        val memory = MemoryStore()
        var step = 0
        val bodies = mutableListOf<String>()
        val transport = ChatTransport { _, body, onText ->
            bodies += body.toString()
            step++
            if (step == 1) TransportResult.Ok("", listOf(ToolCall("c1", Tools.REMEMBER, """{"fact":"Likes filter coffee"}""")), "tool_calls")
            else { onText("Noted, filter coffee it is."); TransportResult.Ok("Noted, filter coffee it is.", emptyList(), "stop") }
        }
        val spoken = StringBuilder()
        val t = jarvis(transport, ran, memory).handle("I really like filter coffee, remember that", emptyList(), { spoken.append(it) })
        assertEquals("Noted, filter coffee it is.", t.reply)
        assertEquals(spoken.toString(), t.reply)
        assertEquals(listOf(Tools.REMEMBER), ran.map { it.name })
        assertEquals(listOf("user", "assistant", "tool", "assistant"), t.newMessages.map { it.role })
        assertTrue(bodies[1].contains("\"tool_call_id\":\"c1\""))
        assertEquals("Likes filter coffee", memory.all.single().text)
        assertTrue(j2Prompt(memory).contains("- Likes filter coffee"))
    }

    private fun j2Prompt(memory: MemoryStore) = jarvis({ _, _, _ -> error("x") }, mutableListOf(), memory).systemPrompt()

    @Test fun privateThingsNeverLeaveThePhone() = runTest {
        val t = jarvis({ _, _, _ -> error("cloud must not be used") }, mutableListOf()).handle("my bank account number is 1234", emptyList(), {})
        assertTrue(t.reply.contains("kept it on your phone"))
        assertTrue(t.failed)
    }

    @Test fun offlineFallbackWhenLimitsRunOut() = runTest {
        val offline = object : OfflineBrain {
            override val ready = true
            override suspend fun reply(system: String, history: List<Msg>, user: String, onText: (String) -> Unit): String {
                onText("offline answer"); return "offline answer"
            }
        }
        val j = Jarvis(
            brain = Brain({ _, _, _ -> TransportResult.Fail(429, "per day") }, { BrainSettings(keys = mapOf("groq" to "k")).routes() }),
            tools = { "x" }, memory = { MemoryStore() }, privacy = { PrivacyFilter() }, offline = { offline },
        )
        assertEquals("offline answer", j.handle("tell me a joke", emptyList(), {}).reply)
        val noOffline = Jarvis(
            brain = Brain({ _, _, _ -> TransportResult.Fail(429, "per day") }, { BrainSettings(keys = mapOf("groq" to "k")).routes() }),
            tools = { "x" }, memory = { MemoryStore() }, privacy = { PrivacyFilter() },
        )
        assertTrue(noOffline.handle("tell me a joke", emptyList(), {}).reply.contains("used up"))
    }
}
