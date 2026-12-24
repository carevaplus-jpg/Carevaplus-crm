package com.jithish.jarvis.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit

/*
 * 3.0.0: the open standard many services now offer to assistants (MCP), so JARVIS can work in
 * any service that speaks it: it asks the service what it can do, and calls those tools.
 */

/** What a service answered when it didn't do as asked. */
class McpProblem(message: String, val signIn: String? = null, val code: Int = 0) : Exception(message)

data class McpTool(val name: String, val description: String, val schema: JsonObject, val readOnly: Boolean?, val destructive: Boolean?)

/** One connection to an MCP service over the web. [token] is asked for before every request, so a fresh one is always used. */
class McpClient(private val url: String, private val http: OkHttpClient = client, private val headers: Map<String, String> = emptyMap(), private val token: suspend () -> String?) {
    @Volatile private var session: String? = null
    @Volatile private var ready = false
    private var id = 0
    @Volatile var serverName = ""; private set

    private suspend fun post(body: JsonObject): JsonObject? = withContext(Dispatchers.IO) {
        val r = Request.Builder().url(url).post(body.toString().toRequestBody(JSON)).header("Accept", "application/json, text/event-stream").header("MCP-Protocol-Version", VERSION)
        headers.forEach { (k, v) -> r.header(k, v) }
        token()?.takeIf { it.isNotBlank() }?.let { r.header("Authorization", "Bearer $it") }
        session?.let { r.header("Mcp-Session-Id", it) }
        val resp = try { http.newCall(r.build()).execute() } catch (e: java.io.IOException) { throw McpProblem("it couldn't be reached") }
        resp.use {
            it.header("Mcp-Session-Id")?.let { s -> session = s }
            if (it.code == 401) throw McpProblem("it needs you to sign in", signIn = Regex("""resource_metadata="?([^",\s]+)""").find(it.header("WWW-Authenticate").orEmpty())?.groupValues?.get(1).orEmpty(), code = 401)
            if (it.code == 403) throw McpProblem("it doesn't let JARVIS in", code = 403)
            if (it.code == 404 && session != null) { session = null; ready = false; throw McpProblem("the session ended", code = 404) }
            if (it.code == 429) throw McpProblem("its limit is used up for now", code = 429)
            if (!it.isSuccessful) throw McpProblem("it answered with error ${it.code}", code = it.code)
            val want = (body["id"] as? JsonPrimitive)?.content ?: return@withContext null
            if (it.header("Content-Type").orEmpty().contains("event-stream")) {
                val src = it.body?.source() ?: return@withContext null
                val data = StringBuilder()
                while (true) {
                    val line = src.readUtf8Line() ?: break
                    if (line.startsWith("data:")) data.append(line.removePrefix("data:").trim())
                    else if (line.isBlank() && data.isNotEmpty()) { val o = obj(data.toString()); data.clear(); if ((o?.get("id") as? JsonPrimitive)?.content == want) return@withContext o }
                }
                obj(data.toString())
            } else obj(it.body?.string().orEmpty())
        }
    }

    private suspend fun ask(method: String, params: JsonObject): JsonObject {
        val o = post(buildJsonObject { put("jsonrpc", "2.0"); put("id", ++id); put("method", method); put("params", params) }) ?: throw McpProblem("it gave no answer")
        (o["error"] as? JsonObject)?.let { throw McpProblem((it["message"] as? JsonPrimitive)?.contentOrNull ?: "it refused") }
        return o["result"] as? JsonObject ?: throw McpProblem("its answer made no sense")
    }

    private suspend fun open() {
        if (ready) return
        val r = ask("initialize", buildJsonObject { put("protocolVersion", VERSION); putJsonObject("capabilities") {}; putJsonObject("clientInfo") { put("name", "JARVIS"); put("version", "3.2") } })
        serverName = ((r["serverInfo"] as? JsonObject)?.let { it["title"] ?: it["name"] } as? JsonPrimitive)?.contentOrNull.orEmpty()
        ready = true
        runCatching { post(buildJsonObject { put("jsonrpc", "2.0"); put("method", "notifications/initialized") }) }
    }

    private suspend fun <T> again(work: suspend () -> T): T = try { open(); work() } catch (e: McpProblem) { if (e.code != 404) throw e; open(); work() }

    suspend fun tools(): List<McpTool> = again {
        val out = mutableListOf<McpTool>(); var cursor: String? = null
        repeat(10) {
            val r = ask("tools/list", buildJsonObject { cursor?.let { put("cursor", it) } })
            (r["tools"] as? JsonArray)?.objects()?.forEach { t ->
                val a = t["annotations"] as? JsonObject
                out += McpTool(t.str("name") ?: return@forEach, t.str("description").orEmpty(), t["inputSchema"] as? JsonObject ?: JsonObject(emptyMap()), (a?.get("readOnlyHint") as? JsonPrimitive)?.booleanOrNull, (a?.get("destructiveHint") as? JsonPrimitive)?.booleanOrNull)
            }
            cursor = r.str("nextCursor") ?: return@again out
        }
        out
    }

    /** What the tool answered, as text. */
    suspend fun call(name: String, args: JsonObject): String = again {
        val r = ask("tools/call", buildJsonObject { put("name", name); put("arguments", args) })
        val text = (r["content"] as? JsonArray)?.objects().orEmpty().joinToString("\n") { c -> when (c.str("type")) { "text" -> c.str("text").orEmpty(); "resource_link" -> c.str("uri").orEmpty(); "image" -> "(a picture)"; else -> "" } }.trim()
            .ifBlank { (r["structuredContent"] as? JsonObject)?.toString().orEmpty() }
        if ((r["isError"] as? JsonPrimitive)?.booleanOrNull == true) "Failed: ${text.take(600)}" else text.ifBlank { "Done." }
    }

    companion object {
        const val VERSION = "2025-06-18"
        private val JSON = "application/json".toMediaType()
        val client: OkHttpClient = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).build()
        internal fun obj(s: String) = runCatching { JarvisJson.parseToJsonElement(s) as? JsonObject }.getOrNull()

        /** Only safe web addresses: https, or the owner's own network. */
        fun safe(url: String): Boolean { val u = url.trim().toHttpUrlOrNull() ?: return false; return u.isHttps || OpenJarvisLink.isPrivate(u.host) || u.host == "127.0.0.1" || u.host == "localhost" }
    }
}

/** A sign-in kept encrypted on the phone. */
data class Pass(val access: String, val refresh: String = "", val expiresAt: Long = 0) {
    fun stale(now: Long) = expiresAt in 1..(now + 60_000)
}

/** Where a service signs people in, and who JARVIS is to it. */
data class SignInPlace(val authorize: String, val token: String, val clientId: String, val clientSecret: String = "", val scope: String = "", val resource: String = "")

/** Signing in on the service's own page, in the phone's browser. JARVIS never sees the password. */
class SignIn(private val http: OkHttpClient = McpClient.client, private val now: () -> Long = System::currentTimeMillis) {
    data class Start(val url: String, val state: String, val verifier: String, val redirect: String)

    fun start(p: SignInPlace, redirect: String, random: SecureRandom = SecureRandom()): Start {
        fun word(n: Int) = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(n).also(random::nextBytes))
        val verifier = word(48); val state = word(18)
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val u = p.authorize.toHttpUrlOrNull()!!.newBuilder().addQueryParameter("response_type", "code").addQueryParameter("client_id", p.clientId).addQueryParameter("redirect_uri", redirect)
            .addQueryParameter("code_challenge", challenge).addQueryParameter("code_challenge_method", "S256").addQueryParameter("state", state)
        if (p.scope.isNotBlank()) u.addQueryParameter("scope", p.scope)
        if (p.resource.isNotBlank()) u.addQueryParameter("resource", p.resource)
        return Start(u.build().toString(), state, verifier, redirect)
    }

    suspend fun finish(p: SignInPlace, s: Start, code: String): Pass = token(p, mapOf("grant_type" to "authorization_code", "code" to code, "redirect_uri" to s.redirect, "code_verifier" to s.verifier))
    suspend fun refresh(p: SignInPlace, t: Pass): Pass = token(p, mapOf("grant_type" to "refresh_token", "refresh_token" to t.refresh)).let { if (it.refresh.isBlank()) it.copy(refresh = t.refresh) else it }

    private suspend fun token(p: SignInPlace, form: Map<String, String>): Pass = withContext(Dispatchers.IO) {
        val b = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) }; if (p.clientSecret.isBlank()) add("client_id", p.clientId); if (p.resource.isNotBlank()) add("resource", p.resource) }
        val r = Request.Builder().url(p.token).post(b.build()).header("Accept", "application/json")
        if (p.clientSecret.isNotBlank()) r.header("Authorization", "Basic " + Base64.getEncoder().encodeToString("${p.clientId}:${p.clientSecret}".toByteArray()))
        try { http.newCall(r.build()).execute() } catch (e: java.io.IOException) { throw McpProblem("the sign-in page couldn't be reached") }.use { resp ->
            val o = McpClient.obj(resp.body?.string().orEmpty())
            if (!resp.isSuccessful) throw McpProblem(o?.str("error_description") ?: o?.str("message") ?: o?.str("error") ?: "the sign-in was refused (${resp.code})", signIn = "", code = resp.code)
            val access = o?.str("access_token") ?: throw McpProblem("the sign-in gave no key")
            Pass(access, o.str("refresh_token").orEmpty(), o.str("expires_in")?.toDoubleOrNull()?.let { now() + (it * 1000).toLong() } ?: 0)
        }
    }

    /** Works out where an MCP service signs people in, and registers JARVIS there when the service allows it. */
    suspend fun discover(mcp: String, metadata: String?, redirect: String): SignInPlace = withContext(Dispatchers.IO) {
        val base = mcp.toHttpUrlOrNull() ?: throw McpProblem("that address isn't right")
        val origin = "${base.scheme}://${base.host}" + if (base.port in setOf(80, 443)) "" else ":${base.port}"
        val path = base.encodedPath.trimEnd('/')
        val res = listOfNotNull(metadata?.takeIf { it.isNotBlank() }, "$origin/.well-known/oauth-protected-resource$path", "$origin/.well-known/oauth-protected-resource").firstNotNullOfOrNull(::get)
        val issuer = (res?.get("authorization_servers") as? JsonArray)?.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull } ?: origin
        if (!McpClient.safe(issuer)) throw McpProblem("its sign-in page isn't secure")
        val iu = issuer.toHttpUrlOrNull() ?: throw McpProblem("its sign-in page couldn't be found")
        val io = "${iu.scheme}://${iu.host}" + if (iu.port in setOf(80, 443)) "" else ":${iu.port}"; val ip = iu.encodedPath.trimEnd('/')
        val meta = listOf("$io/.well-known/oauth-authorization-server$ip", "$io/.well-known/openid-configuration$ip", "$io$ip/.well-known/openid-configuration", "$io/.well-known/oauth-authorization-server").distinct().firstNotNullOfOrNull(::get) ?: throw McpProblem("its sign-in page couldn't be found")
        val authorize = meta.str("authorization_endpoint") ?: throw McpProblem("it has no sign-in page"); val token = meta.str("token_endpoint") ?: throw McpProblem("it has no sign-in page")
        if (!McpClient.safe(authorize) || !McpClient.safe(token)) throw McpProblem("its sign-in page isn't secure")
        val reg = meta.str("registration_endpoint")
        val scope = ((res?.get("scopes_supported") ?: JsonNull) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.joinToString(" ").orEmpty()
        // 3.2.0: services that keep no list of apps read JARVIS's public page about itself instead.
        if (reg == null) { if ((meta["client_id_metadata_document_supported"] as? JsonPrimitive)?.booleanOrNull != true) throw McpProblem("it only lets apps in that it has approved itself, and JARVIS isn't one of them")
            return@withContext SignInPlace(authorize, token, ID_PAGE, "", scope, res?.str("resource") ?: mcp) }
        val body = buildJsonObject { put("client_name", "JARVIS"); put("redirect_uris", buildJsonArray { add(JsonPrimitive(redirect)) }); put("grant_types", buildJsonArray { add(JsonPrimitive("authorization_code")); add(JsonPrimitive("refresh_token")) }); put("response_types", buildJsonArray { add(JsonPrimitive("code")) }); put("token_endpoint_auth_method", "none") }
        val o = try { http.newCall(Request.Builder().url(reg).post(body.toString().toRequestBody("application/json".toMediaType())).build()).execute() } catch (e: java.io.IOException) { throw McpProblem("it couldn't be reached") }
            .use { r -> if (!r.isSuccessful) throw McpProblem("it only lets apps in that it has approved itself, and JARVIS isn't one of them", code = r.code); McpClient.obj(r.body?.string().orEmpty()) }
        SignInPlace(authorize, token, o?.str("client_id") ?: throw McpProblem("it didn't accept JARVIS"), o.str("client_secret").orEmpty(), scope, res?.str("resource") ?: mcp)
    }

    private fun get(url: String): JsonObject? = runCatching { if (!McpClient.safe(url)) null else http.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { if (it.isSuccessful) McpClient.obj(it.body?.string().orEmpty()) else null } }.getOrNull()

    companion object {
        /** JARVIS's public page about itself: its name and where the browser may come back to. No secrets, nothing about the owner. */
        const val ID_PAGE = "https://cdn.jsdelivr.net/gh/carevaplus-jpg/carevaplus-crm@jarvis-id/jarvis/client.json"

        /** The answer in the address the browser came back to: the code, or what went wrong. */
        fun answer(pathAndQuery: String, state: String): Result<String> {
            val u = ("http://127.0.0.1" + pathAndQuery).toHttpUrlOrNull() ?: return Result.failure(McpProblem("the sign-in came back broken"))
            u.queryParameter("error")?.let { return Result.failure(McpProblem(if (it == "access_denied") "you didn't allow it" else (u.queryParameter("error_description") ?: it))) }
            if (u.queryParameter("state") != state) return Result.failure(McpProblem("the sign-in didn't match, so I dropped it"))
            return u.queryParameter("code")?.let { Result.success(it) } ?: Result.failure(McpProblem("the sign-in gave no code"))
        }
    }
}
