package com.jithish.jarvis.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject

/*
 * 3.6.0: many jobs at once on free brains. Every brain (one model at one service) is a lane with a
 * free limit of its own: so many requests and so many tokens a minute, and so many a day. The parts
 * of the owner's jobs are spread over the lanes, each taking the one with the most room, and wait
 * their turn when all are busy. When a lane reaches its limit the part goes on in another one.
 */

/** How one brain is doing, for the screen. */
data class LaneView(val label: String, val busy: Int, /** 0 when it's free to work. */ val restsUntil: Long, val why: String, val asks: Int)

class Lanes(
    private val brain: Brain,
    private val now: () -> Long = System::currentTimeMillis,
    /** True while JARVIS is answering the owner: talking comes first, so jobs hold back. */
    private val talking: () -> Boolean = { false },
) {
    sealed class Answer {
        data class Ok(val result: BrainResult.Ok) : Answer()
        /** Nothing is free before [until]. */
        data class Rest(val until: Long, val why: String) : Answer()
        data object NoKeys : Answer()
    }

    private class Lane { var busy = 0; var asks = 0; val sent = ArrayDeque<LongArray>() /* time, tokens */ }
    private val lanes = HashMap<String, Lane>()
    private val turn = MutableStateFlow(0L)
    private fun lane(r: Route) = lanes.getOrPut(r.key) { Lane() }

    /** A minute's worth, kept a little under what each service gives for free (their own pages, Dec 2026), so there's always room to talk. */
    private data class Room(val asks: Int, val tokens: Int, val together: Int)
    private fun room(r: Route): Room = when {
        r.own -> Room(600, Int.MAX_VALUE, 1)
        r.providerId == ChatGptPlan.PROVIDER -> Room(20, Int.MAX_VALUE, 3)
        r.providerId == "groq" -> Room(8, 7200, 2)
        r.providerId == "gemini" -> Room(5, 200_000, 2)
        r.providerId == "cerebras" && r.model.contains("qwen") -> Room(60, 140_000, 3)
        r.providerId == "cerebras" -> Room(4, 27_000, 2)
        r.providerId == "openrouter" -> Room(12, Int.MAX_VALUE, 2)
        r.providerId == "nvidia" -> Room(20, Int.MAX_VALUE, 3)
        else -> Room(30, Int.MAX_VALUE, 2)
    }

    @Synchronized fun view(): List<LaneView> = brain.all().map { r ->
        val l = lanes[r.key]; val until = brain.restsUntil(r)
        LaneView(r.label, l?.busy ?: 0, if (until > now()) until else 0, if (until > now()) brain.problem(r) else "", l?.asks ?: 0)
    }

    private sealed class Pick { data class Go(val route: Route) : Pick(); data class Soon(val at: Long) : Pick(); data class Late(val at: Long, val why: String) : Pick(); data object Nobody : Pick() }

    @Synchronized private fun pick(cost: Int, not: Set<String>): Pick {
        val all = brain.all(); if (all.isEmpty()) return Pick.Nobody
        val t = now(); var soonest = Long.MAX_VALUE; var late = Long.MAX_VALUE; var why = ""
        var best: Route? = null; var bestScore = Double.MAX_VALUE
        for ((order, r) in all.withIndex()) {
            val l = lane(r); val room = room(r); val rest = brain.restsUntil(r)
            if (rest > t) { if (rest - t <= SHORT) soonest = minOf(soonest, rest) else if (rest < late) { late = rest; why = brain.problem(r) }; continue }
            if (r.key in not) continue
            while (l.sent.isNotEmpty() && l.sent.first()[0] <= t - MINUTE) l.sent.removeFirst()
            if (l.busy >= room.together) { soonest = minOf(soonest, t + 15_000); continue }
            if (l.sent.size >= room.asks) { soonest = minOf(soonest, l.sent[l.sent.size - room.asks][0] + MINUTE); continue }
            // What the service itself last said counts first, less what has gone out since.
            val m = brain.meter(r); val since = m?.first ?: 0
            if (m != null && m.second.requestsLeft == 0 && t < since + m.second.requestsBackMs) { val at = since + m.second.requestsBackMs; if (at - t <= SHORT) soonest = minOf(soonest, at) else if (at < late) { late = at; why = "daily free limit used up" }; continue }
            val cap = m?.second?.tokensAMinute ?: room.tokens
            val used = l.sent.sumOf { it[1] }
            val told = m?.second?.tokensLeft
            val left: Long = if (m != null && told != null && t - since < MINUTE) {
                val gone = (cap - told).toLong(); val refilled = (gone * (t - since) / m.second.tokensBackMs.coerceAtLeast(1)).coerceAtMost(gone)
                told + refilled - l.sent.filter { it[0] > since }.sumOf { it[1] }
            } else if (cap == Int.MAX_VALUE) Long.MAX_VALUE else cap - used
            // A request bigger than the whole minute goes when the minute is fresh; the brain itself makes it smaller if it must.
            if (left < cost && !(cost > cap && l.sent.isEmpty() && l.busy == 0)) { soonest = minOf(soonest, minOf((l.sent.firstOrNull()?.get(0) ?: t) + MINUTE, t + 20_000).coerceAtLeast(t + 1000)); continue }
            val score = l.busy * 10.0 + l.sent.size * 1.5 + order * 0.6
            if (score < bestScore) { bestScore = score; best = r }
        }
        best?.let { r -> val l = lane(r); l.busy++; l.asks++; l.sent.addLast(longArrayOf(t, cost.toLong())); return Pick.Go(r) }
        return if (soonest != Long.MAX_VALUE) Pick.Soon(soonest) else if (late != Long.MAX_VALUE) Pick.Late(late, why) else Pick.Soon(t + 5000)
    }

    @Synchronized private fun leave(r: Route) { lane(r).busy-- ; turn.value++ }

    /** Asks whichever brain has room, moving on when one is at its limit. [onLane] hears which one is at it; [onMove] why the last one was left. */
    suspend fun ask(
        messages: List<Msg>, tools: List<JsonObject> = emptyList(), known: Set<String> = emptySet(), temperature: Double = 0.3, maxTokens: Int = 1000,
        onMove: (from: Route, why: String) -> Unit = { _, _ -> }, onLane: (Route) -> Unit = {},
    ): Answer {
        val cost = size(messages, tools) + maxTokens; val began = now(); val not = mutableSetOf<String>(); var left: Pair<Route, String>? = null
        while (true) {
            var held = 0L; while (talking() && held < TALK) { delay(400); held += 400 }
            val seen = turn.value
            when (val p = pick(cost, not)) {
                Pick.Nobody -> return Answer.NoKeys
                is Pick.Late -> return Answer.Rest(p.at, p.why.ifBlank { "every brain is at its free limit" })
                is Pick.Soon -> {
                    if (left?.second == OFFLINE && now() - began > 40_000) return Answer.Rest(now() + 10 * MINUTE, "there's no connection")
                    // Waiting without an end helps nobody: after a few minutes the job goes to sleep instead.
                    if (now() - began > PATIENCE) return Answer.Rest(now() + 5 * MINUTE, left?.second ?: "the brains are busy")
                    if (not.isNotEmpty() && brain.all().all { it.key in not || brain.restsUntil(it) > now() }) not.clear()
                    withTimeoutOrNull((p.at - now()).coerceIn(250, 20_000)) { turn.first { it != seen } }
                }
                is Pick.Go -> {
                    left?.let { (r, why) -> if (r.key != p.route.key) onMove(r, why) }; left = null
                    onLane(p.route)
                    val r = try { brain.complete(messages, tools, {}, temperature, only = listOf(p.route), known = known, maxTokens = maxTokens) } finally { leave(p.route) }
                    when (r) {
                        is BrainResult.Ok -> return Answer.Ok(r)
                        BrainResult.NoKeys -> return Answer.NoKeys
                        is BrainResult.AllBusy -> { left = p.route to brain.problem(p.route); not += p.route.key }
                    }
                }
            }
        }
    }

    companion object {
        private const val MINUTE = 60_000L
        /** A rest this short is waited out on the spot. */
        const val SHORT = 90_000L
        private const val PATIENCE = 4 * MINUTE
        private const val TALK = 20_000L
        const val OFFLINE = "no connection"

        /** About how many tokens a request is. Tamil letters cost more than English ones. */
        fun size(messages: List<Msg>, tools: List<JsonObject>): Int {
            fun of(s: String) = s.fold(0.0) { a, c -> a + if (c.code < 128) 0.27 else 0.8 }
            return (messages.sumOf { m -> of(m.content.orEmpty()) + m.toolCalls.sumOf { of(it.arguments) } + 6 } + tools.sumOf { of(it.toString()) }).toInt()
        }
    }
}
