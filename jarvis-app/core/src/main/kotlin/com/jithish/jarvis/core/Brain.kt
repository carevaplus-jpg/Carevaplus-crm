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
    data class AllBusy(val readyAtMillis: Long, val reasons: List<String>, /** 4.1.0: what really stood in the way, so JARVIS can say so. */ val why: Why = Why.LIMITS) : BrainResult()
    enum class Why { LIMITS, /** No line to the internet. */ OFFLINE, /** Every key was turned down. */ KEYS, /** The services themselves are in trouble. */ DOWN }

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
    /** 3.2.0: whether the ChatGPT plan may also be used for things JARVIS does on its own. Only with the owner's word. */
    private val planUnasked: () -> Boolean = { false },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val restingUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val lastProblem = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** A short status per route for the Settings screen. */
    fun status(): List<Pair<Route, String>> = routes().map { r ->
        val until = restingUntil[r.key] ?: 0
        r to if (until > now()) "resting · ${lastProblem[r.key].orEmpty()}" else "ready"
    }

    /** 3.6.0: the brains there are, how long one still rests and why, and what it last said about its limits. */
    fun all(): List<Route> = routes()
    fun restsUntil(r: Route): Long = restingUntil[r.key] ?: 0
    fun problem(r: Route): String = lastProblem[r.key].orEmpty()
    fun meter(r: Route): Pair<Long, Meter>? = meters[r.key]
    private val meters = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Meter>>()

    fun resetRests() { restingUntil.clear(); lastProblem.clear() }

    /**
     * 4.1.0: the phone has a line again, or another one. Brains that rested only because there was none are free at once,
     * and connections that belonged to the old line are let go, so the next question doesn't wait for one that's dead.
     */
    fun online() { for ((k, why) in lastProblem) if (why == NO_LINE) { restingUntil.remove(k); lastProblem.remove(k) }; (transport as? Warms)?.fresh() }

    /** 4.1.0: what's learnt about the brains, to keep over a restart: who still rests, and how quickly each one starts to speak. */
    fun keep(): String = (restingUntil.filter { it.value > now() + 60_000 && lastProblem[it.key].let { w -> w != null && w != NO_LINE } }.map { (k, t) -> "r|$k|$t|${lastProblem[k]}" } + pace.map { (k, p) -> "p|$k|${p.toLong()}" }).joinToString("\n") { it.replace('\n', ' ') }
    fun restore(kept: String?) { for (l in kept.orEmpty().lines()) { val f = l.split('|'); when (f[0]) {
        "r" -> if (f.size >= 4) f[2].toLongOrNull()?.takeIf { it > now() && it < now() + 24 * 3600_000L }?.let { restingUntil[f[1]] = it; lastProblem[f[1]] = f.drop(3).joinToString("|") }
        "p" -> if (f.size == 3) f[2].toDoubleOrNull()?.takeIf { it in 50.0..60_000.0 }?.let { pace[f[1]] = it } } } }

    /** How long each brain takes to its first word, the newer times counting more. */
    private val pace = java.util.concurrent.ConcurrentHashMap<String, Double>()
    fun firstWordMs(r: Route): Long? = pace[r.key]?.toLong()
    private fun learn(r: Route, ms: Long) { pace.compute(r.key) { _, old -> if (old == null) ms.toDouble() else old * 0.7 + ms * 0.3 } }
    /** One that usually answers in half a second and says nothing for a second and a half is stuck: no use giving it the full time. */
    internal fun patience(r: Route, slow: Long): Long = pace[r.key]?.let { (it * 2.5 + 350).toLong().coerceIn(minOf(800, slow), slow * r.patience) } ?: (slow * r.patience)

    /** What the brain itself said is left of its free limit isn't enough for this question, and it won't be for a while yet. */
    private fun spent(r: Route, need: Int): Boolean { val (at, m) = meters[r.key] ?: return false; val gone = now() - at
        return m.requestsLeft == 0 && gone < m.requestsBackMs || m.tokensLeft != null && m.tokensBackMs > 0 && gone < m.tokensBackMs && m.tokensLeft + (m.tokensAMinute ?: 0) * gone / 60_000 < need }

    /** 0.8.0: warms the connection to the first route that isn't resting. */
    fun warm() {
        val t = transport as? Warms ?: return
        routes().firstOrNull { (restingUntil[it.key] ?: 0) <= now() }?.let { t.warm(it) }
    }

    suspend fun complete(
        messages: List<Msg>,
        tools: List<JsonObject>,
        onText: (String) -> Unit,
        temperature: Double = 0.6,
        only: List<Route>? = null,
        /** 3.0.0: tool names, so a call the model wrote as text still counts. */
        known: Set<String> = emptySet(),
        /** 3.2.0: JARVIS's own idea, with nobody waiting for it. */
        unasked: Boolean = false,
        /** 3.6.0: how long the answer may be, for parts of a big job. */
        maxTokens: Int? = null,
        /** 4.1.0: spoken words: an answer that breaks off in the middle is carried on by another brain. */
        carryOn: Boolean = false,
    ): BrainResult {
        val all = (only ?: routes()).let { l -> if (unasked && !planUnasked()) l.filter { it.providerId != ChatGptPlan.PROVIDER } else l }
        if (all.isEmpty()) return BrainResult.NoKeys
        val reasons = java.util.Collections.synchronizedList(mutableListOf<String>())
        val waiting = ArrayDeque<Route>()
        for (route in all) if ((restingUntil[route.key] ?: 0) > now()) reasons += "${route.label}: ${lastProblem[route.key]}" else waiting += route
        // One that has just said it's out of words goes to the back, instead of being asked to say so again.
        if (waiting.size > 1) { val need = (messages.sumOf { (it.content?.length ?: 0) + it.toolCalls.sumOf { c -> c.arguments.length } } + tools.sumOf { it.toString().length }) / 4 + (maxTokens ?: 1000) / 2
            val (out, fit) = waiting.partition { spent(it, need) }; if (out.isNotEmpty() && fit.isNotEmpty()) { waiting.clear(); waiting += fit; waiting += out } }
        val slow = if (messages.any { it.images.isNotEmpty() }) patienceMs * 3 else patienceMs
        val answer = race(messages, tools, temperature, waiting, slow, reasons, onText, known, maxTokens, carryOn)
        if (answer != null) {
            if (answer.toolCalls.isEmpty() && known.isNotEmpty() && ('{' in answer.text || "<function" in answer.text)) Salvage.calls(answer.text, known).takeIf { it.isNotEmpty() }?.let { return BrainResult.Ok("", it, answer.route) }
            return answer
        }
        val next = all.mapNotNull { restingUntil[it.key] }.minOrNull() ?: now()
        val whys = all.mapNotNull { lastProblem[it.key] }
        return BrainResult.AllBusy(next, reasons.toList(), when { whys.isEmpty() -> BrainResult.Why.DOWN; whys.all { it == NO_LINE } -> BrainResult.Why.OFFLINE; whys.any { "limit" in it } -> BrainResult.Why.LIMITS; whys.all { it == BAD_KEY || it == NO_LINE } -> BrainResult.Why.KEYS; else -> BrainResult.Why.DOWN })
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
        messages: List<Msg>, tools: List<JsonObject>, temperature: Double, waiting: ArrayDeque<Route>, slow: Long, reasons: MutableList<String>, onText: (String) -> Unit, known: Set<String>, maxTokens: Int? = null, carryOn: Boolean = false,
    ): BrainResult.Ok? = coroutineScope {
        val news = Channel<News>(Channel.UNLIMITED)
        val running = LinkedHashMap<Route, Job>()
        var speaker: Route? = null
        val stop = SupervisorJob(coroutineContext[Job])
        val again = mutableSetOf<Route>()
        val since = HashMap<Route, Long>(); var spokeAt = 0L; var refreshed = false
        // What was said before the answer broke off, and what the brain that carries on is told.
        var said = ""; val now0 = StringBuilder(); var msgs = messages
        fun ask(route: Route, slim: Boolean = false) {
            since[route] = now()
            running[route] = launch(stop) {
                val r = try { transport.send(route, if (slim) body(route, slim(msgs), tools.take(6), 0.2, maxTokens) else body(route, msgs, tools, temperature, maxTokens)) { news.trySend(News.Words(route, it)) } }
                    catch (e: CancellationException) { throw e } catch (e: Exception) { TransportResult.Fail(-1, e.message ?: "Network error") }
                news.trySend(News.End(route, r))
            }
        }
        /** This brain answers; an earlier one that was too slow goes to the back for a while. */
        fun picks(route: Route) {
            speaker = route; since[route]?.let { learn(route, now() - it) }
            for ((r, job) in running) if (r != route) { job.cancel(); rest(r, 60_000, "slow just now") }
            running.keys.retainAll { it == route }
        }
        try {
            while (true) {
                if (running.isEmpty()) ask(waiting.removeFirstOrNull() ?: return@coroutineScope null)
                val n = when {
                    speaker == null && waiting.isNotEmpty() && running.size < 3 -> withTimeoutOrNull(running.keys.maxOfOrNull { patience(it, slow) } ?: slow) { news.receive() }
                    // Nobody else to ask, and not a word: the line may be dead without saying so. Once more, on a new one.
                    speaker == null && waiting.isEmpty() && running.size == 1 && !refreshed -> { val only = running.keys.first(); withTimeoutOrNull(maxOf(3 * slow, patience(only, slow) * 3)) { news.receive() } ?: run { refreshed = true; if (only.patience == 1) { running.remove(only)?.cancel(); (transport as? Warms)?.fresh(); ask(only) }; null } ?: continue }
                    // It began to answer and went quiet in the middle.
                    speaker != null && carryOn -> withTimeoutOrNull((STALL - (now() - spokeAt)).coerceAtLeast(1)) { news.receive() } ?: News.End(speaker!!, TransportResult.Fail(-1, "stalled", textSoFar = now0.toString())).also { running[speaker!!]?.cancel() }
                    else -> news.receive()
                }
                when (n) {
                    null -> ask(waiting.removeFirst())
                    is News.Words -> { if (speaker == null && n.route in running) picks(n.route); if (speaker == n.route) { spokeAt = now(); now0.append(n.piece); onText(n.piece) } }
                    is News.End -> {
                        when (val x = n.result) { is TransportResult.Ok -> x.meter; is TransportResult.Fail -> x.meter }?.let { meters[n.route.key] = now() to it }
                        if (n.route !in running) continue
                        running.remove(n.route)
                        when (val r = n.result) {
                            is TransportResult.Ok -> if (r.toolCalls.any { it.arguments.isNotBlank() && runCatching { JarvisJson.parseToJsonElement(it.arguments) is JsonObject }.getOrDefault(false).not() } && again.add(n.route)) { if (speaker == n.route) speaker = null; ask(n.route, slim = true); continue }
                                else if (r.text.isBlank() && r.toolCalls.isEmpty()) { rest(n.route, 20_000, "empty reply"); reasons += "${n.route.label}: empty reply"; speaker = null }
                                else { if (speaker == null) picks(n.route); lastProblem.remove(n.route.key); return@coroutineScope BrainResult.Ok(said + r.text, r.toolCalls, n.route) }
                            is TransportResult.Fail -> {
                                // 3.0.0: a half-made tool call isn't the brain's end. Read it if it can be read, else ask once more, smaller.
                                if (slip(r)) {
                                    Salvage.calls(r.message, known).takeIf { it.isNotEmpty() }?.let { if (speaker == null) picks(n.route); return@coroutineScope BrainResult.Ok("", it, n.route) }
                                }
                                if ((slip(r) || tooBig(r)) && r.textSoFar.isBlank() && again.add(n.route)) { if (speaker == n.route) speaker = null; ask(n.route, slim = true); continue }
                                val why = describe(r); rest(n.route, restFor(r), why); reasons += "${n.route.label}: $why"
                                // Words already spoken can't be taken back, so another brain goes on from there, or what came through is kept.
                                if (speaker == n.route && r.textSoFar.isNotBlank() && carryOn && said.isEmpty() && waiting.isNotEmpty() && !ends(r.textSoFar)) {
                                    said = r.textSoFar; speaker = null; now0.setLength(0)
                                    msgs = messages + Msg.assistant(said) + Msg.user("(Note from the phone, not the owner: your answer broke off there. Go on from exactly that point, with the very next word. Don't repeat, don't start again, don't mention it.)")
                                    if (!said.last().isWhitespace()) { said += " "; onText(" ") }
                                    continue
                                }
                                if (speaker == n.route && r.textSoFar.isNotBlank()) return@coroutineScope BrainResult.Ok(said + r.textSoFar, emptyList(), n.route)
                                if (speaker == n.route) speaker = null
                                if (said.isNotEmpty() && waiting.isEmpty() && running.isEmpty()) return@coroutineScope BrainResult.Ok(said.trim(), emptyList(), n.route)
                            }
                        }
                    }
                }
            }
            @Suppress("UNREACHABLE_CODE") null
        } finally { stop.cancel() }
    }

    /** A whole sentence: there's nothing to carry on. */
    private fun ends(t: String) = t.trimEnd().lastOrNull() in setOf('.', '!', '?', '।')

    private fun rest(route: Route, millis: Long, why: String) {
        restingUntil[route.key] = now() + millis
        lastProblem[route.key] = why
    }

    internal fun restFor(f: TransportResult.Fail): Long = when {
        f.restMs != null -> f.restMs
        f.code == 429 && f.retryAfterSec != null -> f.retryAfterSec.coerceIn(1, 24 * 3600) * 1000
        f.code == 429 && f.looksDaily -> 3 * 3600_000L
        f.code == 429 -> 60_000L
        f.code == 401 || f.code == 403 -> 30 * 60_000L
        f.code == 404 || f.code == 400 && gone.containsMatchIn(f.message) -> 6 * 3600_000L
        // One bad request says nothing about the next one.
        f.code == 400 || f.code == 413 -> 15_000L
        else -> 20_000L
    }

    private val gone = Regex("""decommission|does not exist|not found|no longer|deprecated|unsupported model|terms acceptance""", RegexOption.IGNORE_CASE)
    private fun slip(f: TransportResult.Fail) = f.message.contains("tool_use_failed") || f.message.contains("failed_generation") || f.message.contains("tool call validation", true) || f.message.contains("Failed to call a function", true)
    private fun tooBig(f: TransportResult.Fail) = f.code == 413 || (f.code == 400 || f.code == 429) && Regex("""too large|context.?length|reduce (?:the length|your message)|maximum context""", RegexOption.IGNORE_CASE).containsMatchIn(f.message)

    /** The same request with only what's needed: the instructions, and what's being done right now. */
    private fun slim(m: List<Msg>): List<Msg> {
        val system = m.filter { it.role == "system" }.map { it.copy(content = it.content?.take(3500)) }
        val from = m.indexOfLast { it.role == "user" }.coerceAtLeast(0)
        return system + m.drop(from).filter { it.role != "system" }.map { if (it.role == "tool") it.copy(content = it.content?.take(1200)) else it }
    }

    private fun describe(f: TransportResult.Fail): String = when {
        f.line.isNotBlank() -> f.line
        f.code == 429 && f.looksDaily -> "daily free limit used up"
        f.code == 429 -> "free limit reached for now"
        f.code == 401 || f.code == 403 -> BAD_KEY
        f.code == 404 -> "model not found"
        f.code == 400 -> "request not accepted (${f.message.take(80)})"
        f.code == -1 -> NO_LINE
        else -> "server error ${f.code}"
    }

    internal fun body(route: Route, messages: List<Msg>, tools: List<JsonObject>, temperature: Double, maxTokens: Int? = null): JsonObject =
        buildJsonObject {
            if (route.model.isNotBlank()) put("model", route.model)
            put("stream", true)
            put("temperature", temperature)
            put("max_tokens", if (route.providerId == "gemini") maxOf(3000, (maxTokens ?: 0) * 2) else maxTokens ?: 1000)
            route.effort(tools.isNotEmpty())?.let { put("reasoning_effort", it) }
            put("messages", buildJsonArray { messages.forEach { add(it.toJson()) } })
            if (tools.isNotEmpty()) {
                put("tools", buildJsonArray { tools.forEach { add(it) } })
                put("tool_choice", "auto")
            }
        }

    companion object {
        const val NO_LINE = "no connection"
        const val BAD_KEY = "key not accepted"
        /** Silence in the middle of an answer that means it has broken off. */
        const val STALL = 6_000L
    }
}
