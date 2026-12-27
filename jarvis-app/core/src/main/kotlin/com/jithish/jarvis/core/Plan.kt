package com.jithish.jarvis.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.math.BigInteger
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.IsoFields
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/*
 * 3.2.0: "Continue with ChatGPT". The owner signs in on OpenAI's own page and JARVIS thinks with the
 * ChatGPT plan they already pay for, the way OpenAI offers it to open-source apps that run on their
 * owner's own device (developers.openai.com/siwc). No key, no password seen, nothing billed by JARVIS:
 * when the plan's share is used up, OpenAI says so and JARVIS moves to its free brains.
 */

/** What's kept of the sign-in, encrypted on the phone. The client and host stay after signing out, so coming back is the same connection. */
@Serializable
data class PlanPass(
    val clientId: String = "", val host: String = "", val subject: String = "", val name: String = "", val email: String = "",
    val idToken: String = "", val access: String = "", val refresh: String = "", val expiresAt: Long = 0, val scopes: String = "",
) {
    val signedIn get() = access.isNotBlank()
    /** The owner may sign in and still not let JARVIS use the plan. */
    val mayThink get() = signedIn && ChatGptPlan.USE in scopes.split(' ')
}

interface PlanKeep { fun load(): PlanPass?; fun save(p: PlanPass) }

data class PlanModel(val slug: String, val name: String)

/** Something OpenAI said no to, in plain words. [signIn] when only a new sign-in helps. */
class PlanProblem(message: String, val signIn: Boolean = false, val code: String = "") : Exception(message)

class ChatGptPlan(
    private val keep: PlanKeep,
    private val http: OkHttpClient = client,
    private val auth: () -> String = { AUTH },
    private val api: () -> String = { API },
    private val now: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
) {
    data class Start(val url: String, val state: String, val nonce: String, val verifier: String, val redirect: String, val clientId: String)

    val pass: PlanPass get() = keep.load() ?: PlanPass()

    private fun word(n: Int) = b64.encodeToString(ByteArray(n).also(random::nextBytes))

    /** The page to open. The first time OpenAI gives JARVIS an identity of its own for this owner; later sign-ins use that one again. */
    fun start(redirect: String): Start {
        var p = pass
        if (p.host.isBlank()) { p = p.copy(host = UUID.randomUUID().toString()); keep.save(p) }
        val s = Start("", word(24), word(24), word(48), redirect, p.clientId)
        val u = (auth() + "/api/accounts/authorize").toHttpUrl().newBuilder()
            .addQueryParameter("client_id", p.clientId.ifBlank { NEW }).addQueryParameter("ext_agent_host_id", p.host)
        if (p.clientId.isBlank()) u.addQueryParameter("agent_name_hint", "JARVIS") else if (p.idToken.isNotBlank()) u.addQueryParameter("id_token_hint", p.idToken)
        u.addQueryParameter("response_type", "code").addQueryParameter("redirect_uri", redirect).addQueryParameter("scope", SCOPES).addQueryParameter("resource", RESOURCE)
            .addQueryParameter("state", s.state).addQueryParameter("nonce", s.nonce)
            .addQueryParameter("code_challenge_method", "S256").addQueryParameter("code_challenge", b64.encodeToString(MessageDigest.getInstance("SHA-256").digest(s.verifier.toByteArray())))
        return s.copy(url = u.build().toString())
    }

    /** The browser came back: checks that it's the answer to this very sign-in, swaps the code, and checks who signed in. */
    suspend fun finish(s: Start, pathAndQuery: String): PlanPass {
        val u = ("http://127.0.0.1$pathAndQuery").toHttpUrlOrNull() ?: throw PlanProblem("the sign-in came back broken")
        if (u.queryParameter("state") != s.state) throw PlanProblem("the sign-in didn't match, so I dropped it")
        u.queryParameter("error")?.let { throw PlanProblem(if (it == "access_denied") "you didn't allow it" else u.queryParameter("error_description") ?: it) }
        val code = u.queryParameter("code") ?: throw PlanProblem("the sign-in gave no code")
        val given = u.queryParameter("client_id").orEmpty()
        if (s.clientId.isNotBlank() && given.isNotBlank() && given != s.clientId) throw PlanProblem("the sign-in came back for another app, so I dropped it")
        val id = s.clientId.ifBlank { given }.ifBlank { throw PlanProblem("OpenAI didn't finish setting JARVIS up. Try once more") }
        val o = form(mapOf("grant_type" to "authorization_code", "client_id" to id, "code" to code, "code_verifier" to s.verifier, "redirect_uri" to s.redirect, "resource" to RESOURCE))
        val token = o.str("id_token") ?: throw PlanProblem("OpenAI didn't say who signed in")
        val who = who(token, id, s.nonce)
        val old = pass
        val fresh = taken(old.copy(clientId = id, subject = who.str("sub").orEmpty(), name = who.str("name").orEmpty(), email = who.str("email").orEmpty(), idToken = token, refresh = "", scopes = ""), o)
        keep.save(fresh)
        return fresh
    }

    private fun taken(p: PlanPass, o: JsonObject) = p.copy(
        access = o.str("access_token") ?: throw PlanProblem("the sign-in gave no pass"), refresh = o.str("refresh_token") ?: p.refresh,
        expiresAt = now() + (o.str("expires_in")?.toDoubleOrNull() ?: 3600.0).times(1000).toLong(), scopes = o.str("scope") ?: p.scopes, idToken = o.str("id_token") ?: p.idToken,
    )

    private suspend fun form(f: Map<String, String>): JsonObject = withContext(Dispatchers.IO) {
        val r = Request.Builder().url(auth() + "/api/accounts/oauth/token").header("Accept", "application/json").post(FormBody.Builder().apply { f.forEach { (k, v) -> add(k, v) } }.build()).build()
        val (code, text) = try { http.newCall(r).execute().use { it.code to it.body?.string().orEmpty() } } catch (e: IOException) { throw PlanProblem("OpenAI couldn't be reached") }
        val o = McpClient.obj(text)
        if (code == 200 && o != null) return@withContext o
        val e = o?.get("error"); val why = (e as? JsonObject)?.str("code") ?: (e as? JsonPrimitive)?.contentOrNull ?: o?.str("code").orEmpty()
        throw if (why in ended) PlanProblem("the sign-in has ended", signIn = true, code = why) else PlanProblem(if (code >= 500) "OpenAI is having trouble just now" else "OpenAI refused the sign-in${if (why.isBlank()) " ($code)" else ": $why"}", code = why)
    }

    /** Reads who signed in, only after checking OpenAI's own signature on it. */
    private suspend fun who(token: String, clientId: String, nonce: String): JsonObject = withContext(Dispatchers.IO) {
        val part = token.split('.'); if (part.size != 3) throw PlanProblem("OpenAI's answer made no sense")
        fun open(s: String) = McpClient.obj(String(Base64.getUrlDecoder().decode(s)))
        val head = open(part[0]); val body = open(part[1]) ?: throw PlanProblem("OpenAI's answer made no sense")
        val c = config(); val keys = get(c.str("jwks_uri").orEmpty())?.get("keys") as? JsonArray
        val key = keys?.objects()?.firstOrNull { it.str("kid") == head?.str("kid") && it.str("kty") == "RSA" } ?: throw PlanProblem("I couldn't check that the answer came from OpenAI")
        fun num(n: String) = BigInteger(1, Base64.getUrlDecoder().decode(key.str(n).orEmpty()))
        val good = head?.str("alg") == "RS256" && runCatching { Signature.getInstance("SHA256withRSA").run { initVerify(KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(num("n"), num("e")))); update("${part[0]}.${part[1]}".toByteArray()); verify(Base64.getUrlDecoder().decode(part[2])) } }.getOrDefault(false)
        val aud = body["aud"].let { a -> (a as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: listOfNotNull((a as? JsonPrimitive)?.contentOrNull) }
        val exp = (body["exp"] as? JsonPrimitive)?.longOrNull ?: 0
        if (!good || body.str("iss") != c.str("issuer") || clientId !in aud || exp * 1000 < now() - 60_000 || body.str("nonce") != nonce) throw PlanProblem("the answer didn't check out as OpenAI's, so I dropped it")
        body
    }

    private fun config() = get(auth() + "/.well-known/openid-configuration")?.takeIf { it.str("issuer") == auth() } ?: throw PlanProblem("OpenAI couldn't be reached")
    private fun get(url: String): JsonObject? = runCatching { if (!McpClient.safe(url)) null else http.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { if (it.isSuccessful) McpClient.obj(it.body?.string().orEmpty()) else null } }.getOrNull()

    /** A renewal pass works only once, so one renewal at a time. */
    private val renewing = Mutex()

    /** A pass that's good right now. */
    suspend fun access(force: Boolean = false): String {
        val p = pass
        if (!p.signedIn) throw PlanProblem("you're not signed in to ChatGPT", signIn = true)
        if (!force && p.expiresAt > now() + 60_000) return p.access
        return renewing.withLock {
            val l = pass
            if (!l.signedIn) throw PlanProblem("you're not signed in to ChatGPT", signIn = true)
            if (l.access != p.access) return@withLock l.access
            if (l.refresh.isBlank()) { keep.save(l.copy(access = "")); throw PlanProblem("the ChatGPT sign-in has run out", signIn = true) }
            val o = try { form(mapOf("grant_type" to "refresh_token", "client_id" to l.clientId, "refresh_token" to l.refresh, "resource" to RESOURCE)) }
                catch (e: PlanProblem) { if (e.signIn) keep.save(l.copy(access = "", refresh = "")); throw e }
            taken(l, o).also(keep::save).access
        }
    }

    /** The models this owner's plan offers, in OpenAI's own order. */
    suspend fun models(): List<PlanModel> = withContext(Dispatchers.IO) {
        suspend fun ask(t: String) = try { http.newCall(Request.Builder().url(api() + "/models").header("Authorization", "Bearer $t").build()).execute().use { it.code to it.body?.string().orEmpty() } } catch (e: IOException) { throw PlanProblem("OpenAI couldn't be reached") }
        var (code, text) = ask(access()); if (code == 401) ask(access(force = true)).let { code = it.first; text = it.second }
        val o = McpClient.obj(text)
        if (code != 200) throw PlanErrors.read(code, text).let { PlanProblem(it.line, it.signIn, it.code) }
        (o?.get("models") as? JsonArray)?.objects().orEmpty().filter { it.str("visibility") == "list" }.mapNotNull { m -> m.str("slug")?.let { PlanModel(it, m.str("display_name") ?: it) } }
    }

    /** Ends the connection at OpenAI too. False when OpenAI couldn't be told, so the owner can disconnect it in ChatGPT. */
    suspend fun signOut(): Boolean = withContext(Dispatchers.IO) {
        val p = pass
        val told = p.refresh.isBlank() || (1..2).any { runCatching {
            val end = config().str("revocation_endpoint")!!
            http.newCall(Request.Builder().url(end).post(FormBody.Builder().add("token", p.refresh).add("token_type_hint", "refresh_token").add("client_id", p.clientId).build()).build()).execute().use { it.isSuccessful }
        }.getOrDefault(false) }
        keep.save(PlanPass(clientId = p.clientId, host = p.host))
        told
    }

    companion object {
        const val AUTH = "https://auth.openai.com"
        const val API = "https://api.openai.com/v1"
        private const val RESOURCE = "https://api.openai.com/v1"
        private const val NEW = "dynamic_agent_client"
        const val USE = "chatgpt.tokens.use.direct"
        private const val SCOPES = "openid profile email offline_access resource.invoke $USE"
        const val RETURN = "http://127.0.0.1:8917/auth/callback"
        /** Where the owner sees and limits what each app takes from their plan. */
        const val USAGE = "https://chatgpt.com/settings/usage"
        const val TERMS = "https://openai.com/policies/sign-in-with-chatgpt-terms/"
        const val PROVIDER = "chatgptplan"
        private val ended = setOf("invalid_grant", "invalid_refresh_token", "token_expired", "refresh_token_expired", "refresh_token_invalidated", "refresh_token_reused")
        private val b64 = Base64.getUrlEncoder().withoutPadding()
        val client: OkHttpClient = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).retryOnConnectionFailure(false).build()

        fun route(model: String, name: String = model) = Route(PROVIDER, "Your ChatGPT plan · $name", API, model, "")

        /** For talking: the quickest model the plan lists. For hard jobs: the one OpenAI puts first. */
        fun quick(l: List<PlanModel>) = l.firstOrNull { Regex("""luna|mini|nano|instant|fast|flash|light""").containsMatchIn(it.slug.lowercase()) } ?: l.firstOrNull()
        fun deep(l: List<PlanModel>) = l.firstOrNull { !Regex("""luna|mini|nano|instant|flash|light""").containsMatchIn(it.slug.lowercase()) } ?: l.firstOrNull()
    }
}

/** What each of OpenAI's refusals means, and how long to leave the plan alone after it. */
object PlanErrors {
    data class Read(val code: String, val line: String, val restMs: Long, val signIn: Boolean = false, /** The part of the request OpenAI didn't take. */ val param: String = "")
    private const val MIN = 60_000L

    fun read(status: Int, body: String): Read {
        val o = McpClient.obj(body); val e = o?.get("error") as? JsonObject ?: (o?.get("response") as? JsonObject)?.get("error") as? JsonObject
        return of(status, e?.str("code") ?: e?.str("type").orEmpty(), e?.str("param").orEmpty(), e?.str("message") ?: o?.str("detail").orEmpty())
    }

    fun of(status: Int, code: String, param: String = "", said: String = ""): Read = when (code) {
        "subscription_sharing_usage_limit_exceeded" -> Read(code, "your ChatGPT plan's share for JARVIS is used up for now", 60 * MIN)
        "subscription_sharing_user_not_eligible" -> Read(code, "OpenAI says this ChatGPT account can't be used in other apps; it needs Plus or Pro", 12 * 60 * MIN)
        "subscription_sharing_unsupported_capability" -> Read(code, "ChatGPT didn't take part of that request${if (param.isBlank()) "" else " ($param)"}", 15_000, param = param)
        "subscription_sharing_usage_unavailable", "subscription_sharing_user_unavailable" -> Read(code, "OpenAI couldn't check your plan just now", 2 * MIN)
        "subscription_sharing_invalid_user" -> Read(code, "OpenAI didn't recognise the sign-in", 10 * MIN)
        "chatpass_v2_scope_not_authorized", "chatpass_v2_invalid_authorization_context", "subscription_sharing_route_not_supported" -> Read(code, "OpenAI hasn't allowed JARVIS to use your plan", 6 * 60 * MIN)
        else -> when {
            status == 401 -> Read(code, "OpenAI didn't accept the sign-in", 10 * MIN, signIn = true)
            status == 403 -> Read(code, "OpenAI doesn't allow this here${if (said.isBlank()) "" else ": ${said.take(120)}"}", 6 * 60 * MIN)
            status == 429 -> Read(code, "ChatGPT asked me to slow down", MIN)
            status == 400 || status == 404 -> Read(code, "ChatGPT didn't take that request${if (said.isBlank()) "" else ": ${said.take(120)}"}", 15_000, param = param)
            status >= 500 -> Read(code, "OpenAI is having trouble just now", MIN)
            else -> Read(code, said.ifBlank { "ChatGPT stopped halfway" }.take(140), 20_000)
        }
    }
}

/** Puts a chat request into the shape OpenAI's plan use asks for: Responses, nothing stored, streamed, tools in one group. */
object PlanBody {
    const val GROUP = "jarvis"

    fun of(chat: JsonObject, leaveOut: Set<String> = emptySet()): JsonObject = buildJsonObject {
        val msgs = (chat["messages"] as? JsonArray)?.objects().orEmpty()
        put("model", chat["model"] ?: JsonPrimitive("")); put("store", false); put("stream", true)
        msgs.filter { it.str("role") == "system" }.mapNotNull { it.str("content") }.joinToString("\n\n").takeIf { it.isNotBlank() }?.let { put("instructions", it) }
        if ("reasoning" !in leaveOut) put("reasoning", buildJsonObject { put("effort", "low") })
        put("input", buildJsonArray { for (m in msgs) when (m.str("role")) {
            "user" -> add(item("user", content(m)))
            "assistant" -> {
                m.str("content")?.takeIf { it.isNotBlank() }?.let { t -> add(item("assistant", buildJsonArray { add(text("output_text", t)) })) }
                (m["tool_calls"] as? JsonArray)?.objects()?.forEach { c -> val f = c["function"] as? JsonObject
                    add(buildJsonObject { put("type", "function_call"); put("call_id", c.str("id").orEmpty()); put("namespace", GROUP); put("name", f?.str("name").orEmpty()); put("arguments", f?.str("arguments") ?: "{}") }) }
            }
            "tool" -> add(buildJsonObject { put("type", "function_call_output"); put("call_id", m.str("tool_call_id").orEmpty()); put("output", m.str("content").orEmpty()) })
        } })
        (chat["tools"] as? JsonArray)?.objects()?.mapNotNull { it["function"] as? JsonObject }?.takeIf { it.isNotEmpty() }?.let { fs ->
            put("tools", buildJsonArray { add(buildJsonObject { put("type", "namespace"); put("name", GROUP); put("description", "What JARVIS can do on the owner's phone and in the owner's apps.")
                put("tools", buildJsonArray { fs.forEach { f -> add(buildJsonObject { put("type", "function"); f.forEach { (k, v) -> put(k, v) }; put("strict", false) }) } }) }) })
        }
    }

    private fun item(role: String, c: JsonArray) = buildJsonObject { put("type", "message"); put("role", role); put("content", c) }
    private fun text(type: String, t: String) = buildJsonObject { put("type", type); put("text", t) }
    private fun content(m: JsonObject): JsonArray = (m["content"] as? JsonArray)?.let { parts -> buildJsonArray { parts.objects().forEach { p ->
        if (p.str("type") == "text") add(text("input_text", p.str("text").orEmpty())) else (p["image_url"] as? JsonObject)?.str("url")?.let { u -> add(buildJsonObject { put("type", "input_image"); put("image_url", u); put("detail", "auto") }) }
    } } } ?: buildJsonArray { add(text("input_text", m.str("content").orEmpty())) }
}

/** Puts one streamed answer together from OpenAI's events. */
class PlanStream {
    private val text = StringBuilder(); private val calls = mutableListOf<ToolCall>()
    var done = false; private set
    var failed: PlanErrors.Read? = null; private set
    var used = 0L; private set

    fun feed(line: String): String? {
        val d = line.trim(); if (!d.startsWith("data:")) return null
        val o = McpClient.obj(d.removePrefix("data:").trim()) ?: return null
        when (o.str("type")) {
            "response.output_text.delta" -> return o.str("delta")?.takeIf { it.isNotEmpty() }?.also { text.append(it) }
            "response.output_item.done" -> (o["item"] as? JsonObject)?.takeIf { it.str("type") == "function_call" }?.let { calls += ToolCall(it.str("call_id") ?: "call_${calls.size}", it.str("name").orEmpty().substringAfterLast('.'), it.str("arguments")?.ifBlank { null } ?: "{}") }
            "response.completed", "response.incomplete" -> { done = true; used = ((o["response"] as? JsonObject)?.get("usage") as? JsonObject)?.str("total_tokens")?.toLongOrNull() ?: 0
                if (o.str("type") == "response.incomplete" && text.isEmpty() && calls.isEmpty()) failed = PlanErrors.of(0, "", said = "ChatGPT stopped before it answered") }
            "response.failed" -> { done = true; failed = PlanErrors.read(0, d.removePrefix("data:").trim()) }
            "error" -> { done = true; failed = PlanErrors.of(0, o.str("code") ?: (o["error"] as? JsonObject)?.str("code").orEmpty(), o.str("param").orEmpty(), o.str("message") ?: (o["error"] as? JsonObject)?.str("message").orEmpty()) }
        }
        return null
    }
    fun text() = text.toString()
    fun calls(): List<ToolCall> = calls.filter { it.name.isNotBlank() }
}

/**
 * The way to all the brains: the ChatGPT plan goes its own road, everything else goes as before.
 * It never turns to a paid key or credits: when the plan says no, the answer is no.
 */
class PlanTransport(
    private val other: ChatTransport, /** Asked for only when a request goes out. */ private val plan: () -> ChatGptPlan,
    private val http: OkHttpClient = ChatGptPlan.client, private val api: () -> String = { ChatGptPlan.API },
    /** Each request that went to the plan, with its size, for the owner's weekly count. */
    private val count: (Long) -> Unit = {},
) : ChatTransport, Warms {
    /** What OpenAI has said this plan's models don't take. */
    private val leaveOut = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    override fun warm(route: Route) { if (route.providerId != ChatGptPlan.PROVIDER) (other as? Warms)?.warm(route) }
    override fun fresh() { (other as? Warms)?.fresh(); runCatching { http.connectionPool.evictAll() } }

    override suspend fun send(route: Route, body: JsonObject, onText: (String) -> Unit): TransportResult {
        if (route.providerId != ChatGptPlan.PROVIDER) return other.send(route, body, onText)
        var again = false; var trimmed = false; var renew = false
        while (true) {
            val token = try { plan().access(force = renew).also { renew = false } } catch (e: PlanProblem) { return no(PlanErrors.Read(e.code, e.message!!, if (e.signIn) 24 * 3600_000L else 60_000L, e.signIn), 401) }
            val r = Request.Builder().url(api() + "/responses").post(PlanBody.of(body, leaveOut).toString().toRequestBody("application/json".toMediaType())).header("Accept", "text/event-stream").header("Authorization", "Bearer $token").build()
            val call = http.newCall(r)
            val stopper = coroutineContext[Job]?.invokeOnCompletion { runCatching { call.cancel() } }
            try {
                val resp = try { call.await() } catch (e: IOException) { return TransportResult.Fail(-1, e.message ?: "Network error") }
                val out = resp.use { x -> withContext(Dispatchers.IO) {
                    if (!x.isSuccessful) return@withContext PlanErrors.read(x.code, x.body?.string().orEmpty()) to x.code
                    val s = PlanStream(); val src = x.body?.source() ?: return@withContext PlanErrors.of(500, "") to 500
                    try { while (!s.done) { coroutineContext.ensureActive(); val l = src.readUtf8Line() ?: break; s.feed(l)?.let(onText) } }
                    catch (e: IOException) { coroutineContext.ensureActive(); return@withContext TransportResult.Fail(-1, e.message ?: "Connection dropped", textSoFar = s.text()) to 0 }
                    s.failed?.let { f -> if (s.text().isEmpty()) return@withContext f to 0 else return@withContext no(f, 500, s.text()) to 0 }
                    if (!s.done) return@withContext TransportResult.Fail(-1, "ChatGPT's answer broke off", textSoFar = s.text()) to 0
                    count(s.used)
                    TransportResult.Ok(s.text(), s.calls(), "stop") to 200
                } }
                when (val a = out.first) {
                    is TransportResult -> return a
                    is PlanErrors.Read -> {
                        // An old pass is renewed once; a part the plan doesn't take is left out once. Nothing is sent twice the same.
                        if (out.second == 401 && a.code != "subscription_sharing_invalid_user" && !again) { again = true; renew = true; continue }
                        if (a.code == "subscription_sharing_unsupported_capability" && "reasoning" in a.param && !trimmed) { trimmed = true; leaveOut += "reasoning"; continue }
                        return no(a, out.second.takeIf { it > 0 } ?: 429)
                    }
                    else -> return TransportResult.Fail(-1, "ChatGPT gave no answer")
                }
            } finally { stopper?.dispose() }
        }
    }

    private fun no(r: PlanErrors.Read, status: Int, soFar: String = "") = TransportResult.Fail(status, r.line, textSoFar = soFar, restMs = r.restMs, line = r.line)
}

/** How much of the plan JARVIS has used this week, and the owner's own ceiling for it. */
@Serializable
data class PlanWeek(val week: String = "", val asks: Int = 0, val tokens: Long = 0) {
    fun at(now: Long, zone: ZoneId = ZoneId.systemDefault()): PlanWeek = name(now, zone).let { if (it == week) this else PlanWeek(it) }
    fun plus(t: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()) = at(now, zone).let { it.copy(asks = it.asks + 1, tokens = it.tokens + t) }
    /** [cap] 0 means no ceiling of JARVIS's own; OpenAI's always holds. */
    fun full(cap: Int, now: Long, zone: ZoneId = ZoneId.systemDefault()) = cap > 0 && at(now, zone).asks >= cap
    companion object { fun name(now: Long, zone: ZoneId) = Instant.ofEpochMilli(now).atZone(zone).let { "${it.get(IsoFields.WEEK_BASED_YEAR)}-W${it.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)}" } }
}
