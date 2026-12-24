package com.jithish.jarvis.core

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConnectTest {
    private fun args(s: String) = JarvisJson.parseToJsonElement(s) as JsonObject
    private class Keep : AppKeep {
        val keys = mutableMapOf<String, String>(); val signed = mutableMapOf<String, Pass>(); val places = mutableMapOf<String, SignInPlace>(); var more = listOf<ExtraApp>(); val known = mutableMapOf<String, List<AppTool>>(); val offs = mutableSetOf<String>()
        override fun key(id: String) = keys[id].orEmpty(); override fun tokens(id: String) = signed[id]; override fun save(id: String, t: Pass?) { if (t == null) signed.remove(id) else signed[id] = t }
        override fun place(id: String) = places[id]; override fun extras() = more; override fun tools(id: String) = known[id].orEmpty(); override fun saveTools(id: String, t: List<AppTool>) { known[id] = t }; override fun off(id: String) = id in offs
    }
    private class Phone(val apps: Set<String> = emptySet(), var allowed: Boolean = true) : AppPhone {
        val events = mutableListOf<DayEvent>(); val jobs = mutableListOf<String>()
        override fun installed(card: AppCard) = card.id in apps
        override suspend fun work(job: String): String { jobs += job; return "On it, sir." }
        override fun calendarAllowed() = allowed
        override suspend fun events(from: Long, to: Long) = events.filter { it.end > from && it.start < to }
        override suspend fun addEvent(title: String, start: Long, end: Long, place: String, note: String): Boolean { events += DayEvent(events.size + 1L, title, start, end, false, place); return true }
        override suspend fun changeEvent(e: DayEvent, title: String?, start: Long?, end: Long?, place: String?): Boolean { events.replaceAll { if (it.id != e.id) it else it.copy(title = title ?: it.title, start = start ?: it.start, end = end ?: it.end) }; return true }
        override suspend fun removeEvent(e: DayEvent) = events.removeAll { it.id == e.id }
        val handed = mutableListOf<Triple<String, String, String>>(); var answer = Handed.READY; var plan = false
        override suspend fun hand(card: AppCard, text: String, link: String): Handed { handed += Triple(card.id, text, link); return answer }
        override fun planReady() = plan
        override suspend fun planCheck() = AppCheck(true, "Using your plan.")
        override suspend fun planAsk(q: String) = "Because of the air."
        override fun zone(): java.time.ZoneId = java.time.ZoneId.of("Asia/Kolkata")
    }

    /** A stand-in service speaking MCP, that wants a sign-in first and whose keys run out. */
    private class Service : Dispatcher() {
        val server = MockWebServer().also { it.dispatcher = this; it.start() }
        val root get() = server.url("/").toString().trimEnd('/')
        var good = "key-1"; var refreshes = 0; val calls = mutableListOf<String>(); var closed = false; var stream = true
        override fun dispatch(r: RecordedRequest): MockResponse {
            val body = r.body.readUtf8(); fun json(s: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(s)
            return when {
                r.path!!.startsWith("/.well-known/oauth-protected-resource") -> json("""{"resource":"$root/mcp","authorization_servers":["$root"],"scopes_supported":["read","write"]}""")
                r.path!!.startsWith("/.well-known/oauth-authorization-server") -> json("""{"authorization_endpoint":"$root/allow","token_endpoint":"$root/token"${if (closed) "" else ",\"registration_endpoint\":\"$root/register\""}}""")
                r.path == "/register" -> json("""{"client_id":"jarvis-7"}""")
                r.path == "/token" -> if ("grant_type=refresh_token" in body) { refreshes++; good = "key-${refreshes + 1}"; json("""{"access_token":"$good","refresh_token":"again-$refreshes","expires_in":3600}""") } else if ("code=OK" in body && "code_verifier=" in body) json("""{"access_token":"$good","refresh_token":"again-0","expires_in":3600}""") else MockResponse().setResponseCode(400).setBody("""{"error":"invalid_grant"}""")
                r.getHeader("Authorization") != "Bearer $good" -> MockResponse().setResponseCode(401).setHeader("WWW-Authenticate", "Bearer resource_metadata=\"$root/.well-known/oauth-protected-resource/mcp\"")
                else -> { val o = McpClient.obj(body)!!; val id = o["id"]
                    fun ok(res: String) = """{"jsonrpc":"2.0","id":$id,"result":$res}""".let { if (stream) MockResponse().setHeader("Content-Type", "text/event-stream").setHeader("Mcp-Session-Id", "s1").setBody("event: message\ndata: {\"jsonrpc\":\"2.0\",\"method\":\"note\"}\n\ndata: $it\n\n") else json(it) }
                    when (o.str("method")) {
                        "initialize" -> ok("""{"protocolVersion":"2025-06-18","serverInfo":{"name":"Board"}}"""); "notifications/initialized" -> MockResponse().setResponseCode(202)
                        "tools/list" -> ok("""{"tools":[{"name":"search-cards","description":"Search the board","inputSchema":{"type":"object","properties":{"q":{"type":"string"}}}},{"name":"create-card","description":"Make a card","inputSchema":{"type":"object"}},{"name":"delete-card","description":"Delete","annotations":{"destructiveHint":true},"inputSchema":{"type":"object"}}]}""")
                        "tools/call" -> { calls += body; ok("""{"content":[{"type":"text","text":"3 cards: ship it"}]}""") }
                        else -> MockResponse().setResponseCode(400) } }
            }
        }
    }

    @Test fun signsInThroughTheBrowserAndWorks() = runBlocking {
        val s = Service(); val keep = Keep().apply { more = listOf(ExtraApp("board", "Board", s.root + "/mcp")) }; val desk = AppDesk(keep, Phone(), AppApis())
        assertContains(desk.check("board").line, "sign in"); assertNull(desk.way("board"))
        val si = SignIn(); val place = si.discover(s.root + "/mcp", null, Apps.RETURN); assertEquals("jarvis-7", place.clientId); assertEquals("read write", place.scope)
        val st = si.start(place, Apps.RETURN); assertContains(st.url, "code_challenge_method=S256"); assertContains(st.url, "client_id=jarvis-7"); assertTrue(st.verifier.length in 43..128)
        assertTrue(SignIn.answer("/jarvis?code=OK&state=other", st.state).isFailure); assertContains(SignIn.answer("/jarvis?error=access_denied&state=${st.state}", st.state).exceptionOrNull()!!.message!!, "didn't allow")
        val t = si.finish(place, st, SignIn.answer("/jarvis?code=OK&state=${st.state}", st.state).getOrThrow()); assertEquals("key-1", t.access)
        keep.places["board"] = place; keep.signed["board"] = t
        assertEquals(AppCheck(true, "Connected. 3 things I can do there."), desk.check("board")); assertEquals(Way.SIGN_IN, desk.way("board"))
        assertTrue(desk.specs("what's the weather").isEmpty()); val specs = desk.specs("find ship it on the Board").map(Toolbox::nameOf); assertContains(specs, "board__search-cards")
        assertEquals("3 cards: ship it", desk.run(ToolCall("1", "board__search-cards", """{"q":"ship"}"""))); assertContains(s.calls.single(), "\"q\":\"ship\"")
        // The key runs out behind JARVIS's back: it renews itself and carries on.
        s.good = "gone"; assertEquals("3 cards: ship it", desk.run(ToolCall("1", "board__create-card", "{}"))); assertEquals(1, s.refreshes); assertEquals("again-1", keep.signed["board"]!!.refresh)
        keep.signed["board"] = keep.signed["board"]!!.copy(expiresAt = System.currentTimeMillis()); s.stream = false; assertEquals("3 cards: ship it", desk.run(ToolCall("1", "board__search-cards", "{}"))); assertEquals(2, s.refreshes)
        assertEquals(Weight.ERASES, Consent.weigh(ToolCall("1", "board__delete-card", "{}")))
        s.closed = true; assertContains(assertFailsWith<McpProblem> { si.discover(s.root + "/mcp", null, Apps.RETURN) }.message!!, "approved itself")
        desk.forget("board"); assertNull(desk.way("board")); assertContains(desk.run(ToolCall("1", "board__search-cards", "{}")), "isn't connected")
    }

    @Test fun onlySafeAddresses() { assertTrue(McpClient.safe("https://mcp.example.com/mcp")); assertFalse(McpClient.safe("http://mcp.example.com/mcp")); assertTrue(McpClient.safe("http://192.168.1.5:3000/mcp")); assertFalse(McpClient.safe("ftp://x")); assertFalse(McpClient.safe("nonsense")) }

    @Test fun everyCardIsHonest() {
        for (c in Apps.all) { assertTrue(c.uses.isNotBlank() && c.start.isNotBlank(), c.id); assertTrue(c.ways.isNotEmpty() && c.can.isNotBlank() && c.steps.isNotEmpty() && c.cost.isNotBlank(), c.id); if (Way.KEY in c.ways) assertTrue(c.page.startsWith("https://"), c.id); if (Way.APP in c.ways) assertTrue(c.packages.isNotEmpty(), c.id) }
        assertEquals(listOf("calendar", "chatgpt", "claude", "gemini", "figma", "elevenlabs", "canva", "adobe"), Apps.all.map { it.id })
    }

    @Test fun appsWithoutAKeyAreWorkedOnTheScreen() = runBlocking {
        val phone = Phone(setOf("gemini", "adobe", "canva")); val keep = Keep(); val desk = AppDesk(keep, phone, AppApis())
        assertEquals(Way.APP, desk.way("gemini")); assertNull(desk.way("chatgpt")); assertNull(desk.way("figma")); assertEquals(listOf("Calendar", "Gemini", "Canva", "Adobe"), desk.names())
        assertEquals("On it, sir.", desk.run(ToolCall("1", "gemini__ask", """{"question":"why is the sky blue"}"""))); assertContains(phone.jobs.single(), "why is the sky blue"); assertContains(phone.jobs.single(), "Gemini app")
        desk.run(ToolCall("1", "canva__use_app", """{"job":"make a Pongal poster"}""")); assertContains(phone.jobs.last(), "Pongal poster")
        assertContains(desk.check("claude").line, "isn't on this phone"); assertEquals(listOf("canva__use_app"), desk.specs("make me a poster for Pongal").map(Toolbox::nameOf))
        keep.offs += "gemini"; assertNull(desk.way("gemini"))
    }

    /** Where a company doesn't let others work inside its app, JARVIS writes the question, opens the app and leaves the send button. */
    @Test fun claudeAndChatGptAreHandedOver() = runBlocking {
        val phone = Phone(setOf("claude", "chatgpt", "figma")); val desk = AppDesk(Keep(), phone, AppApis())
        for (id in listOf("claude", "chatgpt", "figma")) assertEquals(Way.HAND, desk.way(id), id)
        val said = desk.run(ToolCall("1", "claude__ask", """{"question":"why is the sky blue"}""")); assertEquals(Triple("claude", "why is the sky blue", ""), phone.handed.single()); assertTrue(phone.jobs.isEmpty(), "never worked on the screen"); assertContains(said.lowercase(), "send"); assertFalse(ToolTalk.failed(said))
        phone.answer = Handed.COPIED; assertContains(desk.run(ToolCall("1", "claude__ask", """{"question":"x"}""")).lowercase(), "paste"); phone.answer = Handed.NO; assertTrue(ToolTalk.failed(desk.run(ToolCall("1", "claude__ask", """{"question":"x"}"""))))
        desk.run(ToolCall("1", "figma__open_file", """{"link":"https://www.figma.com/design/AbCdEf1234567890Xy/Home"}""")); assertContains(phone.handed.last().third, "figma.com/design")
    }

    @Test fun theChatGptPlanComesFirst() = runBlocking {
        val phone = Phone(setOf("chatgpt")).apply { plan = true }; val keep = Keep().apply { keys["chatgpt"] = "k" }; val desk = AppDesk(keep, phone, AppApis())
        assertEquals(Way.PLAN, desk.way("chatgpt")); assertEquals("Using your plan.", desk.check("chatgpt").line); assertContains(desk.run(ToolCall("1", "chatgpt__ask", """{"question":"sky"}""")), "Because of the air"); assertTrue(phone.handed.isEmpty())
    }

    @Test fun keysAreCheckedForReal() = runBlocking {
        val w = MockWebServer(); w.start(); val api = AppApis(base = Apps.all.associate { it.id to w.url("/").toString().trimEnd('/') }, keep = { n, _, b -> "$n (${b.size})" })
        w.enqueue(MockResponse().setBody("""{"character_count":2500,"character_limit":10000}""")); assertEquals("Connected: 7,500 of 10,000 credits left this month.", api.check("elevenlabs", "k").line); assertEquals("k", w.takeRequest().getHeader("xi-api-key"))
        w.enqueue(MockResponse().setResponseCode(403).setBody("""{"status":403,"err":"Invalid token"}""")); api.check("figma", "bad").let { assertFalse(it.ok); assertContains(it.line, "didn't accept the key") }; assertEquals("bad", w.takeRequest().getHeader("X-Figma-Token"))
        w.enqueue(MockResponse().setBody("""{"content":[{"type":"text","text":"Rayleigh scattering."}]}""")); assertEquals("Claude says: Rayleigh scattering.", api.run("claude", "k", "ask", args("""{"question":"sky"}"""))); w.takeRequest().let { assertEquals("k", it.getHeader("x-api-key")); assertEquals("/v1/messages", it.path); assertFalse("temperature" in it.body.readUtf8()) }
        w.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":{"message":"You exceeded your current quota"}}""")); assertContains(api.run("chatgpt", "k", "ask", args("""{"question":"x"}""")), "out of credit"); w.takeRequest()
        w.enqueue(MockResponse().setBody("""{"choices":[{"message":{"content":"Hi"}}]}""")); assertEquals("Gemini says: Hi", api.run("gemini", "k", "ask", args("""{"question":"x"}"""))); assertEquals("Bearer k", w.takeRequest().getHeader("Authorization"))
        w.enqueue(MockResponse().setBody("""{"voices":[{"name":"Asha","voice_id":"v1"},{"name":"Ravi","voice_id":"v2"}]}""")); w.enqueue(MockResponse().setBody("mp3!")); assertEquals("Saved Welcome to our shop.mp3 (4) in Downloads.", api.run("elevenlabs", "k", "create_recording", args("""{"text":"Welcome to our shop","voice":"ravi"}"""))); w.takeRequest(); assertContains(w.takeRequest().path!!, "/v1/text-to-speech/v2")
    }

    @Test fun figmaReadsAndExports() = runBlocking {
        val w = MockWebServer(); w.start(); val root = w.url("/").toString().trimEnd('/'); val api = AppApis(base = mapOf("figma" to root), keep = { n, m, _ -> "$n as $m" }); val link = args("""{"link":"https://www.figma.com/design/AbCdEf1234567890Xy/Home?node-id=12-34","text":"Nice"}""")
        w.enqueue(MockResponse().setBody("""{"name":"Home","lastModified":"2026-12-20T10:00:00Z","document":{"type":"DOCUMENT","children":[{"type":"CANVAS","name":"Page 1","children":[{"type":"FRAME","id":"12:34","name":"Hero","children":[{"type":"TEXT","name":"t","characters":"Welcome"}]}]}]}}""")); val r = api.run("figma", "k", "read_file", link); assertContains(r, "\"Home\", last changed 2026-12-20"); assertContains(r, "\"Welcome\""); assertContains(w.takeRequest().path!!, "ids=12:34")
        w.enqueue(MockResponse().setBody("""{"images":{"12:34":"$root/pic.png"}}""")); w.enqueue(MockResponse().setBody("PNG")); assertEquals("Saved Figma 12-34.png as image/png in Downloads.", api.run("figma", "k", "export_picture", link)); w.takeRequest(); assertNull(w.takeRequest().getHeader("X-Figma-Token"), "the key isn't sent with the picture")
        w.enqueue(MockResponse().setBody("""{"id":"1"}""")); assertEquals("Comment posted in Figma.", api.run("figma", "k", "post_comment", link)); assertContains(api.run("figma", "k", "read_file", args("""{"link":"my file"}""")), "link")
    }

    @Test fun theCalendarAddsMovesAndRemoves() = runBlocking {
        val phone = Phone(); val z = phone.zone(); val at = java.time.ZonedDateTime.of(2026, 12, 24, 9, 0, 0, 0, z).toInstant().toEpochMilli(); val desk = AppDesk(Keep(), phone, AppApis(), now = { at })
        assertEquals("Added: Site visit, Fri 25 Dec 5:00 pm at Salem.", desk.run(ToolCall("1", "calendar__create_event", """{"title":"Site visit","start":"2026-12-25T17:00","place":"Salem"}""")).replace("PM", "pm"))
        assertContains(desk.run(ToolCall("1", "calendar__create_event", """{"title":"Call Ravi","start":"2026-12-25T17:30"}""")), "overlaps Site visit")
        assertContains(desk.run(ToolCall("1", "calendar__update_event", """{"event":"site visit","start":"2026-12-26T10:00"}""")), "Sat 26 Dec"); assertEquals(3600_000L, phone.events[0].let { it.end - it.start })
        assertContains(desk.run(ToolCall("1", "calendar__delete_event", """{"event":"call ravi"}""")), "Removed Call Ravi"); assertContains(desk.run(ToolCall("1", "calendar__delete_event", """{"event":"dentist"}""")), "couldn't find")
        assertContains(desk.run(ToolCall("1", "calendar__list_events", """{"from":"2026-12-26","to":"2026-12-27"}""")), "Site visit"); assertEquals(Weight.ERASES, Consent.weigh(ToolCall("1", "calendar__delete_event", "{}"))); assertEquals(Weight.ORDINARY, Consent.weigh(ToolCall("1", "calendar__create_event", "{}")))
        assertNotNull(desk.specs("add a meeting with Ravi tomorrow at 5").singleOrNull { Toolbox.nameOf(it) == "calendar__create_event" }); phone.allowed = false; assertContains(desk.run(ToolCall("1", "calendar__list_events", "{}")), "isn't connected")
    }

    @Test fun geminiIsABrainToo() {
        val r = BrainSettings(keys = mapOf("gemini" to "k", "groq" to "g")).routes(); assertTrue(r.any { it.providerId == "gemini" && it.model == "gemini-3.8-flash" && it.reasoningEffort == "low" })
        assertTrue(BrainSettings(keys = mapOf("gemini" to "k")).visionRoutes().isNotEmpty())
    }
}

class AskAppTest {
    @kotlin.test.Test fun passesTheOwnersWordsOn() {
        kotlin.test.assertEquals("claude" to "Write a poem about rain", AskApp.parse("ask Claude to write a poem about rain"))
        kotlin.test.assertEquals("chatgpt" to "Tell me about the moon", AskApp.parse("Jarvis, ask chat gpt about the moon."))
        kotlin.test.assertEquals("gemini" to "Give me a caption for my soap", AskApp.parse("please ask gemini for a caption for my soap"))
        for (t in listOf("ask Ravi to call me", "ask Claude", "what is Claude")) kotlin.test.assertNull(AskApp.parse(t))
    }
}
