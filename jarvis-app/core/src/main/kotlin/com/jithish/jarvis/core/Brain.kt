package com.jithish.jarvis.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

sealed class BrainResult {
    data class Ok(val text: String, val toolCalls: List<ToolCall>, val route: Route) : BrainResult()

    /** Every route is resting after a limit or error. [readyAtMillis] is when the first one is free again. */
    data class AllBusy(val readyAtMillis: Long, val reasons: List<String>) : BrainResult()

    /** No free key has been added yet. */
    data object NoKeys : BrainResult()
}

/**
 * Picks where each question goes. It tries the owner's routes in order and, when one hits its
 * free limit or fails, rests that route and moves to the next one, so JARVIS keeps answering
 * for free until every limit is used up.
 */
class Brain(
    private val transport: ChatTransport,
    private val routes: () -> List<Route>,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val restingUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val lastProblem = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** A short status per route for the Settings screen. */
    fun status(): List<Pair<Route, String>> = routes().map { r ->
        val until = restingUntil[r.key] ?: 0
        r to if (until > now()) "resting · ${lastProblem[r.key].orEmpty()}" else "ready"
    }

    fun resetRests() { restingUntil.clear(); lastProblem.clear() }

    /** 0.8.0: warms the connection to the first route that isn't resting. */
    fun warm() {
        val t = transport as? OkHttpTransport ?: return
        routes().firstOrNull { (restingUntil[it.key] ?: 0) <= now() }?.let { t.warm(it) }
    }

    suspend fun complete(
        messages: List<Msg>,
        tools: List<JsonObject>,
        onText: (String) -> Unit,
        temperature: Double = 0.6,
        only: List<Route>? = null,
    ): BrainResult {
        val all = only ?: routes()
        if (all.isEmpty()) return BrainResult.NoKeys
        val reasons = mutableListOf<String>()
        for (route in all) {
            val until = restingUntil[route.key] ?: 0
            if (until > now()) { reasons += "${route.label}: ${lastProblem[route.key]}"; continue }
            var streamed = false
            val result = transport.send(route, body(route, messages, tools, temperature)) { piece ->
                streamed = true
                onText(piece)
            }
            when (result) {
                is TransportResult.Ok -> {
                    if (result.text.isBlank() && result.toolCalls.isEmpty()) {
                        rest(route, 20_000, "empty reply"); reasons += "${route.label}: empty reply"; continue
                    }
                    lastProblem.remove(route.key)
                    return BrainResult.Ok(result.text, result.toolCalls, route)
                }
                is TransportResult.Fail -> {
                    val why = describe(result)
                    rest(route, restFor(result), why)
                    reasons += "${route.label}: $why"
                    // Words already spoken can't be taken back, so keep what came through.
                    if (streamed && result.textSoFar.isNotBlank()) {
                        return BrainResult.Ok(result.textSoFar, emptyList(), route)
                    }
                }
            }
        }
        val next = all.mapNotNull { restingUntil[it.key] }.minOrNull() ?: now()
        return BrainResult.AllBusy(next, reasons)
    }

    private fun rest(route: Route, millis: Long, why: String) {
        restingUntil[route.key] = now() + millis
        lastProblem[route.key] = why
    }

    internal fun restFor(f: TransportResult.Fail): Long = when {
        f.code == 429 && f.retryAfterSec != null -> f.retryAfterSec.coerceIn(1, 24 * 3600) * 1000
        f.code == 429 && f.looksDaily -> 3 * 3600_000L
        f.code == 429 -> 60_000L
        f.code == 401 || f.code == 403 -> 30 * 60_000L
        f.code == 404 || f.code == 400 -> 6 * 3600_000L
        f.code == 413 -> 60_000L
        else -> 20_000L
    }

    private fun describe(f: TransportResult.Fail): String = when {
        f.code == 429 && f.looksDaily -> "daily free limit used up"
        f.code == 429 -> "free limit reached for now"
        f.code == 401 || f.code == 403 -> "key not accepted"
        f.code == 404 -> "model not found"
        f.code == 400 -> "request not accepted (${f.message.take(80)})"
        f.code == -1 -> "no connection"
        else -> "server error ${f.code}"
    }

    internal fun body(route: Route, messages: List<Msg>, tools: List<JsonObject>, temperature: Double): JsonObject =
        buildJsonObject {
            if (route.model.isNotBlank()) put("model", route.model)
            put("stream", true)
            put("temperature", temperature)
            put("max_tokens", 1200)
            route.reasoningEffort?.let { put("reasoning_effort", it) }
            put("messages", buildJsonArray { messages.forEach { add(it.toJson()) } })
            if (tools.isNotEmpty()) {
                put("tools", buildJsonArray { tools.forEach { add(it) } })
                put("tool_choice", "auto")
            }
        }
}
