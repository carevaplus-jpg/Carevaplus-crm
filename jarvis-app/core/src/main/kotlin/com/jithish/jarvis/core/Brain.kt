package com.jithish.jarvis.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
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
    /** How long a brain may stay silent before the next one is asked as well. */
    private val patienceMs: Long = 2600,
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
        val reasons = java.util.Collections.synchronizedList(mutableListOf<String>())
        val waiting = ArrayDeque<Route>()
        for (route in all) if ((restingUntil[route.key] ?: 0) > now()) reasons += "${route.label}: ${lastProblem[route.key]}" else waiting += route
        val slow = if (messages.any { it.images.isNotEmpty() }) patienceMs * 3 else patienceMs
        val answer = race(messages, tools, temperature, waiting, slow, reasons, onText)
        if (answer != null) return answer
        val next = all.mapNotNull { restingUntil[it.key] }.minOrNull() ?: now()
        return BrainResult.AllBusy(next, reasons.toList())
    }

    private sealed class News {
        data class Words(val route: Route, val piece: String) : News()
        data class End(val route: Route, val result: TransportResult) : News()
    }

    /**
     * 2.0.0: asks the first brain, and when it hasn't said a word within [slow] ms, asks the next one
     * too (the owner's own computer gets six times as long). Whichever speaks first gives the whole answer; the others are cancelled.
     */
    private suspend fun race(
        messages: List<Msg>, tools: List<JsonObject>, temperature: Double, waiting: ArrayDeque<Route>, slow: Long, reasons: MutableList<String>, onText: (String) -> Unit,
    ): BrainResult.Ok? = coroutineScope {
        val news = Channel<News>(Channel.UNLIMITED)
        val running = LinkedHashMap<Route, Job>()
        var speaker: Route? = null
        val stop = SupervisorJob(coroutineContext[Job])
        fun ask(route: Route) {
            running[route] = launch(stop) {
                val r = try { transport.send(route, body(route, messages, tools, temperature)) { news.trySend(News.Words(route, it)) } }
                    catch (e: CancellationException) { throw e } catch (e: Exception) { TransportResult.Fail(-1, e.message ?: "Network error") }
                news.trySend(News.End(route, r))
            }
        }
        /** This brain answers; an earlier one that was too slow goes to the back for a while. */
        fun picks(route: Route) {
            speaker = route
            for ((r, job) in running) if (r != route) { job.cancel(); rest(r, 60_000, "slow just now") }
            running.keys.retainAll { it == route }
        }
        try {
            while (true) {
                if (running.isEmpty()) ask(waiting.removeFirstOrNull() ?: return@coroutineScope null)
                val n = if (speaker == null && waiting.isNotEmpty() && running.size < 3) withTimeoutOrNull(if (running.keys.any { it.own }) slow * 6 else slow) { news.receive() } else news.receive()
                when (n) {
                    null -> ask(waiting.removeFirst())
                    is News.Words -> { if (speaker == null && n.route in running) picks(n.route); if (speaker == n.route) onText(n.piece) }
                    is News.End -> {
                        if (n.route !in running) continue
                        running.remove(n.route)
                        when (val r = n.result) {
                            is TransportResult.Ok -> if (r.text.isBlank() && r.toolCalls.isEmpty()) { rest(n.route, 20_000, "empty reply"); reasons += "${n.route.label}: empty reply"; speaker = null }
                                else { if (speaker == null) picks(n.route); lastProblem.remove(n.route.key); return@coroutineScope BrainResult.Ok(r.text, r.toolCalls, n.route) }
                            is TransportResult.Fail -> {
                                val why = describe(r); rest(n.route, restFor(r), why); reasons += "${n.route.label}: $why"
                                // Words already spoken can't be taken back, so keep what came through.
                                if (speaker == n.route && r.textSoFar.isNotBlank()) return@coroutineScope BrainResult.Ok(r.textSoFar, emptyList(), n.route)
                                if (speaker == n.route) speaker = null
                            }
                        }
                    }
                }
            }
            @Suppress("UNREACHABLE_CODE") null
        } finally { stop.cancel() }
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
