package com.jithish.jarvis.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A stand-in for OpenAI's sign-in and plan use, built from its published pages. */
class PlanTest {
    private class Keep(var p: PlanPass? = null) : PlanKeep { override fun load() = p; override fun save(p: PlanPass) { this.p = p } }
    private val b64 = Base64.getUrlEncoder().withoutPadding()

    private inner class OpenAi : Dispatcher() {
        val server = MockWebServer().also { it.dispatcher = this; it.start() }
        val root get() = server.url("/").toString().trimEnd('/')
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        var nonce = ""; var good = "pass-1"; var renewals = 0; var issued = "app_77"; var ended = false; var scope = "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct"; var revoked = false; var forge = false
        val asks = mutableListOf<JsonObject>(); val answers = ArrayDeque<MockResponse>()
        fun jwt(aud: String): String { fun num(n: java.math.BigInteger) = b64.encodeToString(n.toByteArray().dropWhile { it == 0.toByte() }.toByteArray())
            val body = b64.encodeToString("""{"alg":"RS256","kid":"k1"}""".toByteArray()) + "." + b64.encodeToString("""{"iss":"$root","aud":"$aud","sub":"user-9","name":"Test Owner","email":"owner@example.com","nonce":"$nonce","exp":${System.currentTimeMillis() / 1000 + 3600}}""".toByteArray())
            num((pair.public as RSAPublicKey).modulus)
            val key = if (forge) KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().private else pair.private
            return body + "." + b64.encodeToString(Signature.getInstance("SHA256withRSA").run { initSign(key); update(body.toByteArray()); sign() }) }
        override fun dispatch(r: RecordedRequest): MockResponse {
            val body = r.body.readUtf8(); fun json(s: String, c: Int = 200) = MockResponse().setResponseCode(c).setHeader("Content-Type", "application/json").setBody(s)
            fun num(n: java.math.BigInteger) = b64.encodeToString(n.toByteArray().dropWhile { it == 0.toByte() }.toByteArray())
            return when {
                r.path == "/.well-known/openid-configuration" -> json("""{"issuer":"$root","jwks_uri":"$root/jwks","revocation_endpoint":"$root/revoke"}""")
                r.path == "/jwks" -> (pair.public as RSAPublicKey).let { json("""{"keys":[{"kid":"k1","kty":"RSA","n":"${num(it.modulus)}","e":"${num(it.publicExponent)}"}]}""") }
                r.path == "/revoke" -> { revoked = "token_type_hint=refresh_token" in body && "client_id=$issued" in body; json("{}") }
                r.path == "/api/accounts/oauth/token" -> if ("grant_type=refresh_token" in body) { if (ended) json("""{"error":{"code":"refresh_token_expired"}}""", 400) else { renewals++; good = "pass-${renewals + 1}"; assertFalse("scope=" in body); json("""{"access_token":"$good","refresh_token":"r-$renewals","expires_in":3600,"scope":"$scope"}""") } }
                    else if ("code=OK" in body && "code_verifier=" in body && "client_id=$issued" in body && "client_secret" !in body) json("""{"access_token":"$good","refresh_token":"r-0","id_token":"${jwt(issued)}","expires_in":3600,"scope":"$scope"}""") else json("""{"error":"invalid_grant"}""", 400)
                r.getHeader("Authorization") != "Bearer $good" -> json("""{"detail":"no"}""", 401)
                r.path == "/v1/models" -> json("""{"models":[{"slug":"gpt-7-sol","display_name":"GPT-7 Sol","visibility":"list"},{"slug":"gpt-7-luna","display_name":"GPT-7 Luna","visibility":"list"},{"slug":"secret","visibility":"hide"}]}""")
                r.path == "/v1/responses" -> { asks += McpClient.obj(body)!!; answers.removeFirst() }
                else -> MockResponse().setResponseCode(404)
            }
        }
    }
    private fun sse(vararg e: String) = MockResponse().setHeader("Content-Type", "text/event-stream").setBody(e.joinToString("") { "event: x\ndata: $it\n\n" })
    private fun plan(o: OpenAi, k: Keep, now: () -> Long = System::currentTimeMillis) = ChatGptPlan(k, auth = { o.root }, api = { o.root + "/v1" }, now = now)
    private suspend fun signIn(o: OpenAi, p: ChatGptPlan): PlanPass { val s = p.start(ChatGptPlan.RETURN); o.nonce = s.nonce; return p.finish(s, "/auth/callback?code=OK&state=${s.state}&client_id=${o.issued}") }

    @Test fun signsInTheWayOpenAiDescribes() = runBlocking {
        val o = OpenAi(); val k = Keep(); val p = plan(o, k); val s = p.start(ChatGptPlan.RETURN); val u = s.url.toHttpUrl()
        assertEquals("dynamic_agent_client", u.queryParameter("client_id")); assertEquals("JARVIS", u.queryParameter("agent_name_hint")); assertEquals("http://127.0.0.1:8917/auth/callback", u.queryParameter("redirect_uri")); assertEquals("S256", u.queryParameter("code_challenge_method"))
        assertEquals("https://api.openai.com/v1", u.queryParameter("resource")); assertContains(u.queryParameter("scope")!!, "chatgpt.tokens.use.direct"); assertTrue(k.p!!.host.length > 20); assertFalse("@" in s.url)
        o.nonce = s.nonce
        assertContains(assertFailsWith<PlanProblem> { p.finish(s, "/auth/callback?code=OK&state=wrong&client_id=app_77") }.message!!, "didn't match")
        assertContains(assertFailsWith<PlanProblem> { p.finish(s, "/auth/callback?error=access_denied&state=${s.state}") }.message!!, "didn't allow")
        assertContains(assertFailsWith<PlanProblem> { p.finish(s, "/auth/callback?code=OK&state=${s.state}") }.message!!, "didn't finish")
        val got = p.finish(s, "/auth/callback?code=OK&state=${s.state}&client_id=app_77"); assertEquals("Test Owner", got.name); assertTrue(got.mayThink); assertEquals("app_77", got.clientId)
        assertEquals(listOf("GPT-7 Sol", "GPT-7 Luna"), p.models().map { it.name }); assertEquals("gpt-7-luna", ChatGptPlan.quick(p.models())!!.slug); assertEquals("gpt-7-sol", ChatGptPlan.deep(p.models())!!.slug)
        // Coming back is the same connection, and an answer for another app is dropped.
        val again = p.start(ChatGptPlan.RETURN); val u2 = again.url.toHttpUrl(); assertEquals("app_77", u2.queryParameter("client_id")); assertNull(u2.queryParameter("agent_name_hint")); assertEquals(k.p!!.host, u2.queryParameter("ext_agent_host_id")); assertTrue(u2.queryParameter("id_token_hint")!!.isNotBlank())
        assertFailsWith<PlanProblem> { p.finish(again, "/auth/callback?code=OK&state=${again.state}&client_id=app_99") }
        assertTrue(p.signOut()); assertTrue(o.revoked); assertFalse(p.pass.signedIn); assertEquals("app_77", p.pass.clientId); assertEquals("", p.pass.email)
    }

    @Test fun anAnswerThatIsntOpenAisIsDropped() = runBlocking {
        val o = OpenAi().apply { forge = true }; val k = Keep(); val p = plan(o, k); assertContains(assertFailsWith<PlanProblem> { signIn(o, p) }.message!!, "didn't check out"); assertFalse(p.pass.signedIn)
        o.forge = false; val s = p.start(ChatGptPlan.RETURN); o.nonce = "other"; assertFailsWith<PlanProblem> { p.finish(s, "/auth/callback?code=OK&state=${s.state}&client_id=app_77") }; assertFalse(p.pass.signedIn)
    }

    @Test fun signedInWithoutThePlanStaysOut() = runBlocking { val o = OpenAi().apply { scope = "openid profile email" }; val p = plan(o, Keep()); val got = signIn(o, p); assertTrue(got.signedIn); assertFalse(got.mayThink) }

    @Test fun renewsOnceForManyAndSaysWhenItEnds() = runBlocking {
        var t = System.currentTimeMillis(); val o = OpenAi(); val p = plan(o, Keep(), { t }); signIn(o, p); t += 3600_000
        assertEquals(setOf("pass-2"), (1..6).map { async { p.access() } }.awaitAll().toSet()); assertEquals(1, o.renewals)
        t += 3600_000; o.ended = true; assertTrue(assertFailsWith<PlanProblem> { p.access() }.signIn); assertFalse(p.pass.signedIn); assertEquals("app_77", p.pass.clientId)
    }

    @Test fun thinksWithThePlan() = runBlocking {
        val o = OpenAi(); val p = plan(o, Keep()); signIn(o, p); var counted = 0L
        val other = ChatTransport { _, _, onText -> onText("free"); TransportResult.Ok("free", emptyList(), "stop") }
        val brain = Brain(PlanTransport(other, { p }, api = { o.root + "/v1" }, count = { counted += it }), { listOf(ChatGptPlan.route("gpt-7-luna"), Route("groq", "Groq", "https://x", "m", "k")) })
        o.answers += sse("""{"type":"response.created"}""", """{"type":"response.output_text.delta","delta":"On "}""", """{"type":"response.output_text.delta","delta":"it."}""", """{"type":"response.output_item.done","item":{"type":"function_call","call_id":"c1","namespace":"jarvis","name":"set_volume","arguments":"{\"level\":\"20\"}"}}""", """{"type":"response.completed","response":{"usage":{"total_tokens":321}}}""")
        val said = StringBuilder(); val tool = Tools.specs(false)
        val r = brain.complete(listOf(Msg.system("Be JARVIS."), Msg("user", "look", images = listOf("data:image/jpeg;base64,AA")), Msg("assistant", null, listOf(ToolCall("c0", "weather", "{}"))), Msg("tool", "Hot", toolCallId = "c0"), Msg.user("volume 20")), tool, { said.append(it) }) as BrainResult.Ok
        assertEquals("On it.", said.toString()); assertEquals("set_volume" to "20", r.toolCalls.single().let { it.name to it.str("level") }); assertEquals(321, counted)
        val b = o.asks.single(); assertEquals("false", b.str("store")); assertEquals("true", b.str("stream")); assertEquals("Be JARVIS.", b.str("instructions"))
        for (k in listOf("temperature", "max_tokens", "max_output_tokens", "messages", "user", "metadata", "tool_choice")) assertFalse(k in b, k)
        val input = (b["input"] as JsonArray).map { it as JsonObject }; assertEquals(listOf("message", "function_call", "function_call_output", "message"), input.map { it.str("type") }); assertContains(input[0].toString(), "input_image"); assertTrue(input.none { it.str("role") == "system" })
        val g = (b["tools"] as JsonArray).single() as JsonObject; assertEquals("namespace", g.str("type")); assertTrue((g["tools"] as JsonArray).size > 20); assertFalse("\"strict\":true" in g.toString())
    }

    @Test fun aUsedUpPlanMovesToTheFreeBrainAndRests() = runBlocking {
        val o = OpenAi(); val p = plan(o, Keep()); signIn(o, p); var frees = 0
        val other = ChatTransport { _, _, _ -> frees++; TransportResult.Ok("free", emptyList(), "stop") }; val brain = Brain(PlanTransport(other, { p }, api = { o.root + "/v1" }), { listOf(ChatGptPlan.route("gpt-7-luna"), Route("groq", "Groq", "https://x", "m", "k")) })
        // It can say so before the answer, or in the middle of it.
        o.answers += sse("""{"type":"response.failed","response":{"error":{"code":"subscription_sharing_usage_limit_exceeded","message":"limit"}}}""")
        assertEquals("free", (brain.complete(listOf(Msg.user("hi")), emptyList(), {}) as BrainResult.Ok).text); assertContains(brain.status().first().second, "used up")
        brain.complete(listOf(Msg.user("hi")), emptyList(), {}); assertEquals(1, o.asks.size, "a resting plan isn't asked again"); assertEquals(2, frees)
        brain.resetRests(); o.answers += MockResponse().setResponseCode(403).setBody("""{"error":{"code":"subscription_sharing_user_not_eligible"}}"""); brain.complete(listOf(Msg.user("hi")), emptyList(), {}); assertContains(brain.status().first().second, "Plus or Pro")
    }

    @Test fun leavesOutWhatTheModelDoesntTakeAndRenewsAnOldPass() = runBlocking {
        val o = OpenAi(); val p = plan(o, Keep()); signIn(o, p); val t = PlanTransport({ _, _, _ -> error("not this way") }, { p }, api = { o.root + "/v1" }); val body = McpClient.obj("""{"messages":[{"role":"user","content":"hi"}]}""")!!
        o.answers += MockResponse().setResponseCode(400).setBody("""{"error":{"code":"subscription_sharing_unsupported_capability","param":"reasoning.effort"}}"""); o.answers += sse("""{"type":"response.output_text.delta","delta":"Hi"}""", """{"type":"response.completed","response":{}}""")
        o.good = "pass-9" // the phone's pass is refused, so it's renewed
        assertEquals("Hi", (t.send(ChatGptPlan.route("m"), body) {} as TransportResult.Ok).text); assertTrue("reasoning" in o.asks[0]); assertFalse("reasoning" in o.asks[1]); assertEquals(1, o.renewals)
        o.answers += sse("""{"type":"response.output_text.delta","delta":"Half"}"""); (t.send(ChatGptPlan.route("m"), body) {} as TransportResult.Fail).let { assertEquals("Half", it.textSoFar) }
    }

    @Test fun onlyWhatTheOwnerAskedForUsesThePlan() = runBlocking {
        val used = mutableListOf<String>(); val t = ChatTransport { r, _, _ -> used += r.providerId; TransportResult.Ok("x", emptyList(), "stop") }; var may = false
        val b = Brain(t, { listOf(ChatGptPlan.route("m"), Route("groq", "Groq", "https://x", "m", "k")) }, planUnasked = { may })
        b.complete(listOf(Msg.user("a")), emptyList(), {}, unasked = true); b.complete(listOf(Msg.user("a")), emptyList(), {}); may = true; b.complete(listOf(Msg.user("a")), emptyList(), {}, unasked = true)
        assertEquals(listOf("groq", ChatGptPlan.PROVIDER, ChatGptPlan.PROVIDER), used)
    }

    @Test fun theWeekIsCountedAndCapped() {
        val z = java.time.ZoneId.of("Asia/Kolkata"); val thu = java.time.ZonedDateTime.of(2026, 12, 24, 12, 0, 0, 0, z).toInstant().toEpochMilli(); var w = PlanWeek(); repeat(3) { w = w.plus(100, thu, z) }
        assertEquals(3 to 300L, w.asks to w.tokens); assertTrue(w.full(3, thu, z)); assertFalse(w.full(0, thu, z)); assertFalse(w.full(3, thu + 4 * 86400_000L, z)); assertEquals("2026-W53", PlanWeek.name(java.time.ZonedDateTime.of(2027, 1, 1, 1, 0, 0, 0, z).toInstant().toEpochMilli(), z))
    }

    @Test fun thePlanIsFirstOnlyIfWanted() {
        val s = BrainSettings(keys = mapOf("groq" to "k"), plan = ChatGptPlan.route("m")); assertEquals(ChatGptPlan.PROVIDER, s.routes().first().providerId); assertEquals(ChatGptPlan.PROVIDER, s.visionRoutes().first().providerId)
        assertEquals(ChatGptPlan.PROVIDER, s.copy(planFirst = false).routes().last().providerId); assertEquals(3, s.routes().first().patience); assertTrue(BrainSettings(plan = ChatGptPlan.route("m")).routes().size == 1)
    }
}
