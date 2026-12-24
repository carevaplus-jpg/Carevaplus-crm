package com.jithish.jarvis.core

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class StepState { Waiting, Working, Done, Failed }

data class MissionStep(val title: String, val state: StepState = StepState.Waiting, val note: String = "")

enum class MissionStage { Planning, Working, Checking, Done, Stopped, Failed }

/** One big job JARVIS plans, works through and checks. */
data class Mission(
    val id: Long, val goal: String, val steps: List<MissionStep> = emptyList(), val stage: MissionStage = MissionStage.Planning,
    val report: String = "", val at: Long = id,
) {
    val running get() = stage == MissionStage.Planning || stage == MissionStage.Working || stage == MissionStage.Checking
    val done get() = steps.count { it.state == StepState.Done }
    /** 0 to 1, for the ring on screen. */
    val progress: Float get() = when (stage) {
        MissionStage.Planning -> 0.04f
        MissionStage.Done -> 1f
        else -> if (steps.isEmpty()) 0f else (done + (if (steps.any { it.state == StepState.Working }) 0.4f else 0f)) / (steps.size + 0.6f)
    }
}

/**
 * 2.0.0: missions. The brain first writes a short plan, then each step gets its own turn with the
 * phone tools, and at the end the work is checked against what was asked; anything missing is
 * done before JARVIS reports. Calls, messages and anything risky still ask the owner first,
 * because the same tools run with the same confirmations.
 */
class MissionRunner(
    private val brain: Brain, private val tools: ToolRunner, private val specs: () -> List<JsonObject>, private val system: (String) -> String,
    private val clock: () -> ZonedDateTime = { ZonedDateTime.now() },
    private val ask: suspend (String) -> Boolean = { false },
) {
    private var guard = Guard(emptyList(), "", tools, ask)
    suspend fun run(goal: String, id: Long, onChange: (Mission) -> Unit): Mission {
        var m = Mission(id, goal.trim())
        // 3.0.0: what a page or a file says can't make a mission write to anyone.
        guard = Guard(listOf(goal), "", tools, this.ask)
        fun set(n: Mission) { m = n; onChange(n) }
        set(m)
        try {
            val plan = plan(goal) ?: return m.copy(stage = MissionStage.Failed, report = why).also(::set)
            set(m.copy(steps = plan.map { MissionStep(it) }, stage = MissionStage.Working))
            var i = 0; var extra = false
            while (true) {
                while (i < m.steps.size) {
                    set(m.copy(steps = m.steps.mapIndexed { k, s -> if (k == i) s.copy(state = StepState.Working) else s }))
                    val (ok, note) = step(m, i)
                    if (!ok && note == GONE) return m.copy(stage = MissionStage.Failed, report = why, steps = m.steps.mapIndexed { k, s -> if (k == i) s.copy(state = StepState.Failed, note = why) else s }).also(::set)
                    set(m.copy(steps = m.steps.mapIndexed { k, s -> if (k == i) s.copy(state = if (ok) StepState.Done else StepState.Failed, note = note) else s }))
                    i++
                }
                set(m.copy(stage = MissionStage.Checking))
                val (report, missing) = check(m)
                if (missing.isEmpty() || extra) return m.copy(stage = MissionStage.Done, report = report).also(::set)
                extra = true
                set(m.copy(steps = m.steps + missing.take(2).map { MissionStep(it) }, stage = MissionStage.Working))
            }
        } catch (e: CancellationException) {
            set(m.copy(stage = MissionStage.Stopped, report = "Stopped.", steps = m.steps.map { if (it.state == StepState.Working) it.copy(state = StepState.Failed, note = "Stopped") else it }))
            throw e
        }
    }

    private var why = ""

    private suspend fun ask(messages: List<Msg>, withTools: Boolean, temperature: Double): BrainResult.Ok? = when (val r = brain.complete(messages, if (withTools) specs() else emptyList(), {}, temperature)) {
        is BrainResult.Ok -> r
        BrainResult.NoKeys -> { why = "I need a free Groq key before I can plan a mission. Add one in Settings."; null }
        is BrainResult.AllBusy -> { why = "My cloud brain can't be reached right now, so I stopped. Try again in a few minutes."; null }
    }

    private suspend fun plan(goal: String): List<String>? {
        val r = ask(listOf(
            Msg.system("You plan jobs for JARVIS, an assistant on an Android phone. It has these tools: ${toolNames()}. Now: ${now()}.\n" +
                "Break the owner's job into 2 to 6 short steps JARVIS can really do with those tools or by thinking and writing. Order them so later steps can use earlier results. " +
                "Don't add steps the owner didn't ask for, and no step for confirming with the owner. Answer with only a JSON list of strings, each under 60 characters, starting with a verb."),
            Msg.user(goal)), false, 0.2) ?: return null
        return steps(r.text).ifEmpty { listOf(goal.trim().take(60)) }
    }

    /** One step: a few turns with the tools until the brain says what came of it. */
    private suspend fun step(m: Mission, i: Int): Pair<Boolean, String> {
        val earlier = m.steps.take(i).withIndex().joinToString("\n") { (k, s) -> "${k + 1}. ${s.title}: ${if (s.state == StepState.Done) s.note else "didn't work: ${s.note}"}" }
        val msgs = mutableListOf(
            Msg.system(system(m.goal) + "\n\nYou are in the middle of a mission. The owner's job: ${m.goal}\nThe plan:\n" + m.steps.withIndex().joinToString("\n") { (k, s) -> "${k + 1}. ${s.title}" } +
                (if (earlier.isBlank()) "" else "\nWhat came of the earlier steps:\n$earlier") +
                "\n\nDo only step ${i + 1} now, with tools where they help. When it's done, answer in one or two plain sentences with what came of it, including the facts later steps need. If it can't be done, start with FAILED: and say why."),
            Msg.user("Step ${i + 1}: ${m.steps[i].title}"),
        )
        repeat(TURNS) {
            val r = ask(msgs, true, 0.3) ?: return false to GONE
            val said = ThinkFilter.strip(r.text)
            if (r.toolCalls.isEmpty()) return !said.startsWith("FAILED", true) to said.replace(Regex("^FAILED:?\\s*", RegexOption.IGNORE_CASE), "").ifBlank { "Done." }.take(900)
            msgs += Msg("assistant", said.ifBlank { null }, r.toolCalls)
            for (c in r.toolCalls) {
                // A mission doesn't start another one inside itself.
                val out = if (c.name == Tools.MISSION) "You're already in a mission. Do this step yourself." else guard.run(c)
                msgs += Msg("tool", out.take(5000), toolCallId = c.id)
            }
        }
        return false to "It took too many tries."
    }

    /** Holds the work against the job: a short report to say, and any step that's still missing. */
    private suspend fun check(m: Mission): Pair<String, List<String>> {
        val results = m.steps.withIndex().joinToString("\n") { (k, s) -> "${k + 1}. ${s.title}: ${if (s.state == StepState.Done) "done. " else "NOT done. "}${s.note}" }
        val plain = if (m.steps.all { it.state == StepState.Done }) "All ${m.steps.size} steps are done." else "${m.done} of ${m.steps.size} steps are done. ${m.steps.firstOrNull { it.state == StepState.Failed }?.let { "\"${it.title}\" didn't work: ${it.note}" }.orEmpty()}"
        val r = ask(listOf(
            Msg.system("You check a finished job for JARVIS and report to the owner. Go only by the results given; never claim a step worked when it says NOT done. " +
                "Answer with only JSON: {\"report\": \"two or three short spoken sentences with the result itself, and plainly what didn't work\", \"missing\": [\"a step that was asked for and nobody did yet, at most 2; empty when nothing is missing or when it already failed\"]}"),
            Msg.user("The job: ${m.goal}\n\nResults:\n$results")), false, 0.2) ?: return plain to emptyList()
        val o = json(r.text) as? JsonObject ?: return plain to emptyList()
        val missing = (o["missing"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.take(80) }.filter { it.isNotBlank() }
        return ((o["report"] as? JsonPrimitive)?.contentOrNull?.trim()?.ifBlank { null } ?: plain) to missing
    }

    private fun toolNames() = specs().mapNotNull { ((it["function"] as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull }.filter { it != Tools.MISSION }.joinToString(", ")
    private fun now() = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, h:mm a", Locale.ENGLISH).format(clock())

    companion object {
        private const val TURNS = 6
        private const val GONE = "\u0000gone"

        private fun json(text: String) = ThinkFilter.strip(text).let { t ->
            val a = t.indexOfFirst { it == '[' || it == '{' }; val b = t.indexOfLast { it == ']' || it == '}' }
            if (a < 0 || b <= a) null else runCatching { JarvisJson.parseToJsonElement(t.substring(a, b + 1)) }.getOrNull()
        }

        /** The steps in a plan, whether it came as the JSON asked for or as a plain list. */
        fun steps(text: String): List<String> {
            val j = json(text); val arr = j as? JsonArray ?: ((j as? JsonObject)?.values?.firstOrNull { it is JsonArray } as? JsonArray)
            val list = arr?.mapNotNull { e -> (e as? JsonPrimitive)?.contentOrNull ?: ((e as? JsonObject)?.values?.firstOrNull { it is JsonPrimitive && it.isString } as? JsonPrimitive)?.contentOrNull }
                ?: ThinkFilter.strip(text).lines().mapNotNull { Regex("""^\s*(?:\d+[.)]|[-*•])\s+(.+)$""").find(it)?.groupValues?.get(1) }
            return list.map { it.trim().trimEnd('.').take(80) }.filter { it.isNotBlank() }.distinct().take(6)
        }

        private val ask = Regex("""^(?:jarvis[,\s]+)?(?:(?:start|begin|run|launch)\s+(?:a\s+|the\s+)?mission\s*(?:to|for|:|,)?|mission\s*(?:to\b|:|,))\s*(.+)$""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val tail = Regex("""^(?:jarvis[,\s]+)?(.{12,}?)[,.]?\s+(?:step by step|as a mission)[.!]?$""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        /** "mission: ..." or "..., as a mission": the job, or null when it isn't one. */
        fun asked(text: String): String? = (ask.find(text.trim()) ?: tail.find(text.trim())?.takeIf { it.value.contains("mission", true) })?.groupValues?.get(1)?.trim()?.takeIf { it.length > 3 }

        fun toJson(list: List<Mission>): String = buildJsonArray { list.take(12).forEach { m -> add(buildJsonObject {
            put("id", m.id); put("goal", m.goal); put("stage", m.stage.name); put("report", m.report); put("at", m.at)
            put("steps", buildJsonArray { m.steps.forEach { s -> add(buildJsonObject { put("t", s.title); put("s", s.state.name); put("n", s.note) }) } })
        }) } }.toString()

        /** Missions from before a restart; one that was still running reads as stopped. */
        fun fromJson(s: String?): List<Mission> = runCatching {
            (JarvisJson.parseToJsonElement(s ?: return emptyList()) as JsonArray).map { e ->
                val o = e as JsonObject; val stage = MissionStage.valueOf(o.str("stage")!!)
                val m = Mission(o.str("id")!!.toLong(), o.str("goal").orEmpty(), (o["steps"] as JsonArray).map { q -> (q as JsonObject).let { MissionStep(it.str("t").orEmpty(), StepState.valueOf(it.str("s")!!), it.str("n").orEmpty()) } }, stage, o.str("report").orEmpty(), o.str("at")!!.toLong())
                if (m.running) m.copy(stage = MissionStage.Stopped, report = "It stopped when the phone closed JARVIS.") else m
            }
        }.getOrDefault(emptyList())
    }
}

/** 2.0.0: the conversation, kept encrypted on the phone so a restart doesn't wipe it. */
object Talk {
    data class Line(val user: Boolean, val text: String, val note: String?, val at: Long)

    private const val KEEP = 40
    private const val DAYS = 7L

    fun add(list: List<Line>, ask: String, reply: String, note: String?, now: Long): List<Line> =
        (list + Line(true, ask.take(2000), null, now) + Line(false, reply.take(3000), note, now)).takeLast(KEEP)

    fun toJson(list: List<Line>): String = buildJsonArray { list.forEach { l -> add(buildJsonObject { put("u", l.user); put("t", l.text); l.note?.let { put("n", it) }; put("at", l.at) }) } }.toString()

    fun fromJson(s: String?, now: Long): List<Line> = runCatching {
        (JarvisJson.parseToJsonElement(s ?: return emptyList()) as JsonArray).map { (it as JsonObject).let { o -> Line(o.str("u") == "true", o.str("t").orEmpty(), o.str("n"), o.str("at")!!.toLong()) } }
            .filter { now - it.at < DAYS * 86_400_000 && it.text.isNotBlank() }
    }.getOrDefault(emptyList())

    /** What the brain is given again: the last few exchanges, as plain messages. */
    fun history(list: List<Line>): List<Msg> = list.takeLast(12).dropWhile { !it.user }.map { if (it.user) Msg.user(it.text) else Msg.assistant(it.text) }
}
