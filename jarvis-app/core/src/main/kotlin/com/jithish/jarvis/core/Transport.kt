package com.jithish.jarvis.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed class TransportResult {
    data class Ok(val text: String, val toolCalls: List<ToolCall>, val finishReason: String?, /** 3.6.0: what's left of this brain's free limit, when it says so. */ val meter: Meter? = null) : TransportResult()

    /** [code] is the HTTP status, or -1 when the network failed. */
    data class Fail(val code: Int, val message: String, val retryAfterSec: Long? = null, val textSoFar: String = "", /** 3.2.0: how long to leave this brain alone and why, when it said so itself. */ val restMs: Long? = null, val line: String = "", val meter: Meter? = null) : TransportResult() {
        /** Daily limits (requests or tokens per day) mean waiting hours, not seconds. */
        val looksDaily: Boolean
            get() = message.contains("per day", true) || message.contains("RPD", false) ||
                message.contains("TPD", false) || message.contains("daily", true)
    }
}

/** 3.6.0: a brain's own word on its limits, read from the head of its answer: tokens left this minute and requests left today. */
data class Meter(val tokensAMinute: Int? = null, val tokensLeft: Int? = null, val tokensBackMs: Long = 0, val requestsLeft: Int? = null, val requestsBackMs: Long = 0) {
    companion object {
        fun read(head: (String) -> String?): Meter? {
            fun n(k: String) = head("x-ratelimit-$k")?.trim()?.toDoubleOrNull()?.toInt()
            val m = Meter(n("limit-tokens"), n("remaining-tokens"), span(head("x-ratelimit-reset-tokens")), n("remaining-requests"), span(head("x-ratelimit-reset-requests")))
            return m.takeIf { it.tokensLeft != null || it.requestsLeft != null }
        }

        /** "2m59.56s", "7.66s", "120ms" or plain seconds, in milliseconds. */
        fun span(s: String?): Long {
            val t = s?.trim()?.lowercase() ?: return 0
            t.toDoubleOrNull()?.let { return (it * 1000).toLong() }
            return Regex("""([\d.]+)\s*(ms|h|m|s)""").findAll(t).sumOf { m -> (m.groupValues[1].toDoubleOrNull() ?: 0.0) * when (m.groupValues[2]) { "h" -> 3_600_000.0; "m" -> 60_000.0; "s" -> 1000.0; else -> 1.0 } }.toLong()
        }
    }
}

/** Sends one chat request and streams the reply. Kept as an interface so tests can fake it. */
interface Warms { fun warm(route: Route); /** 4.1.0: lets go of connections that may be dead. */ fun fresh() {} }

fun interface ChatTransport {
    suspend fun send(route: Route, body: JsonObject, onText: (String) -> Unit): TransportResult
}

/**
 * Builds up one streamed reply from the server-sent event lines of an OpenAI-style API:
 * text pieces, and tool calls whose arguments arrive in pieces too.
 */
class StreamAccumulator {
    private val text = StringBuilder()
    private val calls = sortedMapOf<Int, Triple<StringBuilder, StringBuilder, StringBuilder>>() // id, name, args
    var finishReason: String? = null; private set
    var error: String? = null; private set
    var done = false; private set

    /** Feeds one line; returns the new text piece, if any. */
    fun feedLine(raw: String): String? {
        val line = raw.trim()
        if (!line.startsWith("data:")) return null
        val data = line.removePrefix("data:").trim()
        if (data == "[DONE]") { done = true; return null }
        val obj = runCatching { JarvisJson.parseToJsonElement(data) as JsonObject }.getOrNull() ?: return null
        return feedChunk(obj)
    }

    /** Feeds one parsed chunk (or a whole non-streamed reply); returns the new text piece, if any. */
    fun feedChunk(obj: JsonObject): String? {
        (obj["error"] as? JsonObject)?.let { e ->
            error = (e["message"] as? JsonPrimitive)?.contentOrNull ?: e.toString()
            return null
        }
        val choice = (obj["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        (choice["finish_reason"] as? JsonPrimitive)?.contentOrNull?.let { finishReason = it }
        val delta = (choice["delta"] as? JsonObject) ?: (choice["message"] as? JsonObject) ?: return null
        (delta["tool_calls"] as? JsonArray)?.objects()?.forEachIndexed { pos, tc ->
            val index = (tc["index"] as? JsonPrimitive)?.intOrNull ?: pos
            val slot = calls.getOrPut(index) { Triple(StringBuilder(), StringBuilder(), StringBuilder()) }
            (tc["id"] as? JsonPrimitive)?.contentOrNull?.let { if (slot.first.isEmpty()) slot.first.append(it) }
            (tc["function"] as? JsonObject)?.let { f ->
                (f["name"] as? JsonPrimitive)?.contentOrNull?.let { if (slot.second.isEmpty()) slot.second.append(it) }
                (f["arguments"] as? JsonPrimitive)?.contentOrNull?.let { slot.third.append(it) }
            }
        }
        val piece = (delta["content"] as? JsonPrimitive)?.contentOrNull
        if (!piece.isNullOrEmpty()) text.append(piece)
        return piece?.takeIf { it.isNotEmpty() }
    }

    fun text(): String = text.toString()

    fun toolCalls(): List<ToolCall> = calls.entries.mapNotNull { (i, s) ->
        val name = s.second.toString()
        if (name.isEmpty()) null else ToolCall(s.first.toString().ifEmpty { "call_$i" }, name, s.third.toString().ifBlank { "{}" })
    }
}

/** The real transport: OkHttp, streaming. */
class OkHttpTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build(),
) : ChatTransport, Warms {
    /** 0.8.0: a home server answers fast or not at all, so JARVIS gives up on it quickly and moves on. */
    private val homeClient: OkHttpClient by lazy { client.newBuilder().connectTimeout(1500, TimeUnit.MILLISECONDS).build() }

    private fun clientFor(route: Route): OkHttpClient {
        val host = route.baseUrl.substringAfter("://").substringBefore("/").substringBefore(":")
        return if (OpenJarvisLink.isPrivate(host)) homeClient else client
    }

    /**
     * 0.8.0: opens the connection to the brain while the owner is still talking, so the secure
     * handshake is done by the time the question is sent. Saves a few hundred milliseconds.
     */
    override fun warm(route: Route) {
        val req = Request.Builder().url(route.baseUrl.trimEnd('/') + "/models").get()
            .apply { if (route.apiKey.isNotBlank()) header("Authorization", "Bearer ${route.apiKey}") }.build()
        runCatching {
            clientFor(route).newCall(req).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {}
                override fun onResponse(call: Call, response: Response) { response.close() }
            })
        }
    }

    override fun fresh() { runCatching { client.connectionPool.evictAll() } }

    override suspend fun send(route: Route, body: JsonObject, onText: (String) -> Unit): TransportResult {
        val request = Request.Builder()
            .url(route.baseUrl.trimEnd('/') + "/chat/completions")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .header("Accept", "text/event-stream")
            .apply {
                if (route.apiKey.isNotBlank()) header("Authorization", "Bearer ${route.apiKey}")
                if (route.providerId == "openrouter") {
                    header("X-Title", "JARVIS")
                }
            }
            .build()
        val call = clientFor(route).newCall(request)
        // Stops a stalled stream at once when the owner interrupts JARVIS.
        val stopper = coroutineContext[Job]?.invokeOnCompletion { runCatching { call.cancel() } }
        try {
            val response = try {
                call.await()
            } catch (e: IOException) {
                return TransportResult.Fail(-1, e.message ?: "Network error")
            }
            return response.use { r -> withContext(Dispatchers.IO) { read(r, onText) } }
        } finally {
            stopper?.dispose()
        }
    }

    private suspend fun read(r: Response, onText: (String) -> Unit): TransportResult {
        val meter = Meter.read { r.header(it) }
        if (!r.isSuccessful) {
            val msg = runCatching { r.body?.string() }.getOrNull().orEmpty().take(4000)
            val retry = r.header("retry-after")?.trim()?.toDoubleOrNull()?.toLong()
            return TransportResult.Fail(r.code, msg.ifBlank { r.message }, retry, meter = meter)
        }
        val acc = StreamAccumulator()
        val source = r.body?.source() ?: return TransportResult.Fail(-1, "Empty reply")
        val isJson = r.header("content-type").orEmpty().contains("application/json")
        try {
            if (isJson) {
                val obj = JarvisJson.parseToJsonElement(source.readUtf8()) as JsonObject
                acc.feedChunk(obj)?.let(onText)
            } else {
                while (!acc.done) {
                    coroutineContext.ensureActive()
                    val line = source.readUtf8Line() ?: break
                    acc.feedLine(line)?.let(onText)
                }
            }
        } catch (e: IOException) {
            return TransportResult.Fail(-1, e.message ?: "Connection dropped", textSoFar = acc.text())
        }
        acc.error?.let { return TransportResult.Fail(500, it, textSoFar = acc.text()) }
        return TransportResult.Ok(acc.text(), acc.toolCalls(), acc.finishReason, meter)
    }
}

internal suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) { if (cont.isActive) cont.resumeWithException(e) }
        override fun onResponse(call: Call, response: Response) { cont.resume(response) }
    })
    cont.invokeOnCancellation { runCatching { cancel() } }
}

internal fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
