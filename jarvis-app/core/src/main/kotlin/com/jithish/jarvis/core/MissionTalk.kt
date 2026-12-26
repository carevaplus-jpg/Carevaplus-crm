package com.jithish.jarvis.core

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 3.6.0: what the owner says about their big jobs, understood on the phone with no brain needed: starting several, asking how one is going, changing, pausing and stopping it. */
sealed class JobOrder {
    data class Start(val goals: List<String>) : JobOrder()
    data class Status(val jobs: List<Long>) : JobOrder()
    data class Pause(val jobs: List<Long>) : JobOrder()
    data class Resume(val jobs: List<Long>) : JobOrder()
    data class Stop(val jobs: List<Long>) : JobOrder()
    data class Change(val job: Long, val text: String) : JobOrder()
    /** More than one job fits what was said. */
    data class Which(val jobs: List<Long>, val what: String) : JobOrder()
    /** Nothing fits it. */
    data class None(val what: String) : JobOrder()
    data object Show : JobOrder()
}

object MissionTalk {
    private const val L = """\p{L}\p{M}"""
    private val I = RegexOption.IGNORE_CASE
    private fun w(p: String) = Regex("""(?<![$L\p{N}])(?:$p)(?![$L\p{N}])""", I)

    private val lead = Regex("""^(?:hey\s+)?(?:jarvis[,\s]+)?(?:(?:can|could|will) you |please |i want you to |i need you to )*""", I)
    private const val JOB = """jobs?|missions?|velai\w*|வேலை[$L]*"""
    private val noun = w(JOB)
    private val pause = w("""pause|hold|put .* on hold|niruthi ?vai|நிறுத்தி ?வை[$L]*"""); private val resume = w("""resume|continue|carry on|go on|restart|unpause|thodar\w*|தொடர்[$L]*|தொடங்கு""")
    private val stop = w("""stop|cancel|end|drop|kill|abort|niruth\w*|நிறுத்து[$L]*|ரத்து[$L]*"""); private val all = w("""all|every(?:thing)?|both|ellam|ellaam|எல்லா[$L]*""")
    private val state = w("""how(?:'s| is| are)|status|progress|is .* (?:ready|done|finished|over)|what(?:'s| is| are) .*(?:doing|working on|running|happening)|eppadi|epdi|எப்படி|mudinj\w*|முடிஞ்ச[$L]*|முடிந்த[$L]*|எங்க[$L]* இருக்கு""")
    private val show = Regex("""^(?:open|show)(?: me)?(?: the| my)? (?:command (?:cent(?:er|re)|deck)|jobs|missions)[.!]?$""", I)
    private val fill = ("a an the my our your this that of for to on in with and or is are how what whats hows going doing coming along it its about now please jarvis sir up far so me i you tell give be been yet ready done finished over status progress update working work " +
        "job jobs mission missions task plan project thing one velai eppadi epdi pogudhu poguthu irukku mudinjudha mudinjidha la oda da ah pannu it's how's what's").split(' ').toSet()
    private val fillTa = Regex("""^(?:வேலை|எப்படி|போகுது|போகிறது|இருக்கு|முடிஞ்ச|முடிந்த|நிறுத்|தொடர்|எல்லா)""")

    private fun words(s: String) = Regex("""[$L\p{N}]+""").findAll(s.lowercase()).map { it.value }.toList()
    private fun like(a: String, b: String) = a == b || a.length > 3 && b.length > 3 && (a.startsWith(b.dropLast(1)) || b.startsWith(a.dropLast(1)) || a.take(5) == b.take(5) && a.length > 5 && b.length > 5)

    /** The jobs that [ref] can mean: by number, by their words, or all of [among] when it names none. Null when it has words of its own that fit no job. */
    private fun fits(ref: String, among: List<Mission>): List<Mission>? {
        val left = words(ref).filter { it !in fill && !fillTa.containsMatchIn(it) }
        if (left.isEmpty()) return among
        val nth = left.singleOrNull()?.let { listOf("first", "second", "third", "fourth").indexOf(it).takeIf { i -> i >= 0 } ?: it.toIntOrNull()?.minus(1) }
        if (nth != null) return listOfNotNull(among.sortedBy { it.id }.getOrNull(nth)).ifEmpty { null }
        if (left == listOf("last") || left == listOf("latest")) return listOfNotNull(among.maxByOrNull { it.id })
        return among.filter { m -> val own = words(m.goal + " " + m.name); left.all { x -> own.any { like(x, it) } } }.ifEmpty { null }
    }

    fun parse(text: String, jobs: List<Mission>): JobOrder? {
        val t = text.trim().trimEnd('.', '!', '?').replace(lead, "").trim(); if (t.isEmpty()) return null
        if (show.matches(t)) return JobOrder.Show
        val open = jobs.filter { it.open }; val named = noun.containsMatchIn(t)
        fun pick(verb: Regex, among: List<Mission>, what: String, make: (List<Long>) -> JobOrder): JobOrder? {
            val ref = verb.replace(all.replace(t, " "), " ")
            if (among.isEmpty()) return if (named && fits(ref, jobs)?.isNotEmpty() == true || named && jobs.isEmpty()) JobOrder.None(what) else null
            if (all.containsMatchIn(t) && named) return make(among.map { it.id })
            val hit = fits(ref, among)
            // With no job named and the word "job" not said, this was about something else, like music or the TV.
            if (!named && (hit == null || words(ref).none { it !in fill && !fillTa.containsMatchIn(it) })) return null
            return when { hit == null -> JobOrder.None(what); hit.size == 1 -> make(listOf(hit[0].id)); else -> JobOrder.Which(hit.map { it.id }, what) }
        }
        changes(t, jobs)?.let { return it }
        val first = words(t).firstOrNull().orEmpty()
        if (pause.containsMatchIn(t) && (first in setOf("pause", "hold", "put") || !first[0].let { it in 'a'..'z' } || named)) pick(pause, open.filter { it.stage != MissionStage.Paused }, "pause") { JobOrder.Pause(it) }?.let { return it }
        if (resume.containsMatchIn(t) && t.length < 80 && (first in setOf("resume", "continue", "carry", "go", "restart", "unpause") || named)) pick(resume, open.filter { it.stage == MissionStage.Paused || it.stage == MissionStage.Resting }.ifEmpty { open }, "go on with") { JobOrder.Resume(it) }?.let { return it }
        if (stop.containsMatchIn(t) && t.length < 80 && (first in setOf("stop", "cancel", "end", "drop", "kill", "abort") || named)) pick(stop, open, "stop") { JobOrder.Stop(it) }?.let { return it }
        if (state.containsMatchIn(t) && t.length < 80) {
            if (Regex("""what are you (?:working on|doing)|what(?:'s| is) running""", I).containsMatchIn(t)) return if (open.isEmpty()) null else JobOrder.Status(open.map { it.id })
            val among = open.ifEmpty { jobs.take(1) }
            val ref = t.replace(Regex("""how(?:'s| is| are)|what(?:'s| is| are)""", I), " ")
            val hit = fits(ref, among) ?: fits(ref, jobs)?.take(1)
            val own = words(ref).any { it !in fill && !fillTa.containsMatchIn(it) }
            if (hit != null && (named || own)) return if (hit.isEmpty()) JobOrder.None("tell you about") else JobOrder.Status(hit.map { it.id })
            if (named && jobs.isEmpty()) return JobOrder.None("tell you about")
        }
        return null
    }

    private val change = listOf(
        Regex("""^(?:change|update|edit|adjust|modify|correct)\s+(?:the\s+|my\s+)?(.{2,50}?)(?:\s*[:,]\s*|\s+(?:so that|to|and)\s+)(.{3,})$""", RegexOption.IGNORE_CASE),
        Regex("""^(?:in|for|to|on)\s+(?:the\s+|my\s+)?(.{2,50}?)\s*[:,]\s*(.{3,})$""", RegexOption.IGNORE_CASE),
        Regex("""^add\s+(.{3,}?)\s+to\s+(?:the\s+|my\s+)(.{2,50})$""", RegexOption.IGNORE_CASE),
        Regex("""^(?:tell|ask)\s+(?:the\s+|my\s+)?(.{2,50}?\s(?:job|mission))\s+(?:to\s+)?(.{3,})$""", RegexOption.IGNORE_CASE),
    )

    private fun changes(t: String, jobs: List<Mission>): JobOrder? {
        for ((i, r) in change.withIndex()) {
            val m = r.find(t) ?: continue; val ref = m.groupValues[if (i == 2) 2 else 1]; val what = if (i == 2) "Add ${m.groupValues[1]}" else m.groupValues[2]
            val named = noun.containsMatchIn(ref); val own = words(ref).any { it !in fill }
            if (!named && !own) continue
            // A job that's over can still be changed for a while; an open one is meant first.
            val hit = fits(ref, jobs.filter { it.open }) ?: fits(ref, jobs.take(6)) ?: if (named && jobs.isNotEmpty()) return JobOrder.None("change") else continue
            if (hit.isEmpty()) { if (named) return JobOrder.None("change") else continue }
            return if (hit.size == 1) JobOrder.Change(hit[0].id, what.trim().replaceFirstChar { it.uppercase() }) else JobOrder.Which(hit.map { it.id }, "change")
        }
        return null
    }

    // ---------- starting ----------

    private val said = Regex("""^(?:(?:start|begin|run|launch|do)\s+(?:a\s+|the\s+|an?other\s+)?(?:new\s+|big\s+)?(?:mission|job)\s*(?:to|for|:|,)?|(?:big\s+)?(?:mission|job)\s*(?:to\b|:|,))\s*(.+)$""", setOf(I, RegexOption.DOT_MATCHES_ALL))
    private val several = Regex("""^(?:(?:start|begin|run|do)\s+)?(?:these\s+|those\s+)?(?:two|three|four|five|\d|some|several|these)\s+(?:big\s+)?(?:jobs|missions)(?:\s+(?:at once|together|at the same time|for me))?\s*[:,.-]?\s*(.+)$""", setOf(I, RegexOption.DOT_MATCHES_ALL))
    private val tail = Regex("""^(.{12,}?)[,.]?\s+(?:as a (?:mission|big job)|in the background|while i (?:use|work on) (?:the|my) phone)$""", setOf(I, RegexOption.DOT_MATCHES_ALL))
    private val plan = Regex("""^(?:plan|organi[sz]e|research|investigate)\s+(?!(?:my|the|a)\s+(?:day|route|way|trip home)\b)(?=\S+\s+\S+).{6,}$""", setOf(I, RegexOption.DOT_MATCHES_ALL))
    private val paper = Regex("""^(?:make|write|create|prepare|build|draft|give me|put together|work out)\s+(?:me\s+)?(?:an?\s+|the\s+)?(?:[\w-]+\s+){0,4}?(?:plan|strategy|report|proposal|guide|campaign|comparison|analysis|study|syllabus|roadmap)\s+(?:for|on|about|of|to|comparing)\s+.{4,}$""", setOf(I, RegexOption.DOT_MATCHES_ALL))
    private val tamil = Regex("""^(?=.{10,}).*(?<![$L])(?:plan|பிளான்|திட்டம்|research|ரிசர்ச்|ஆராய்ச்சி|report|ரிப்போர்ட்|அறிக்கை)\s*(?:ஒண்ணு\s+|onnu\s+|ஒன்று\s+)?(?:podu|pottu|pannu|pannitu|panni|thayar|ready|seyy?|ezhudhu|போடு|போட்டு|பண்ணு|பண்ணி|செய்|தயார்|எழுது|உருவாக்கு)[$L]*(?:\s+\S+){0,3}$""", setOf(I, RegexOption.DOT_MATCHES_ALL))

    fun asked(text: String): String? = start(text)?.first()

    /** The jobs in what was said: "plan the shop launch", "start three jobs: ...; ...; ...", "mission: ..." Null when it's an ordinary request. */
    fun start(text: String): List<String>? {
        val t = text.trim().trimEnd('.', '!').replace(lead, "").trim()
        fun ok(s: String?) = s?.trim()?.takeIf { it.length > 3 }
        several.find(t)?.let { m -> val l = split(m.groupValues[1]); if (l.size > 1) return l.take(4); return listOfNotNull(ok(m.groupValues[1])).ifEmpty { null } }
        ok(said.find(t)?.groupValues?.get(1))?.let { return listOf(it) }
        ok(tail.find(t)?.groupValues?.get(1))?.let { return listOf(it) }
        return if (plan.matches(t) || paper.matches(t) || tamil.matches(t)) listOf(t) else null
    }

    private fun split(s: String): List<String> {
        val byNumber = Regex("""(?:^|\s)\d[.)]\s+""").split(s).map { it.trim(' ', ',', ';', '.') }.filter { it.length > 3 }
        if (byNumber.size > 1) return byNumber
        for (r in listOf(Regex("""\s*[;\n]\s*(?:and\s+)?"""), Regex("""\s*,\s*(?:and\s+|then\s+)?|\s+and\s+(?=(?:plan|research|write|make|find|compare|prepare|create)\b)""", I))) r.split(s).map { it.trim(' ', ',', '.') }.filter { it.length > 3 }.let { if (it.size > 1) return it }
        return listOf(s)
    }

    // ---------- saying how it goes ----------

    fun clock(at: Long, zone: ZoneId = ZoneId.systemDefault()): String = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH).format(Instant.ofEpochMilli(at).atZone(zone))
    fun span(ms: Long): String { val s = (ms + 500) / 1000; return when { s < 60 -> "$s s"; s < 3600 -> "${s / 60} min" + if (s % 60 >= 1 && s < 600) " ${s % 60} s" else ""; else -> "${s / 3600} h ${s % 3600 / 60} min" } }

    /** How one job stands, in a sentence or two to say. */
    fun status(m: Mission, zone: ZoneId = ZoneId.systemDefault()): String {
        val name = m.title.let { if (it.length > 60) it.take(57) + "…" else it }
        val at = m.steps.filter { it.state == StepState.Working }.map { it.title.replaceFirstChar(Char::lowercase) }
        val parts = "${m.done} of ${m.steps.size} parts done"
        return when (m.stage) {
            MissionStage.Planning -> "$name: I'm splitting it into parts."
            MissionStage.Working -> "$name: $parts." + if (at.isEmpty()) "" else " Now I'm on ${if (at.size == 1) at[0] else at.dropLast(1).joinToString(", ") + " and " + at.last()}."
            MissionStage.Checking -> "$name: all parts are done and I'm checking the work."
            MissionStage.Paused -> "$name: paused, with $parts."
            MissionStage.Resting -> { val why = m.steps.firstOrNull { it.restUntil > 0 && it.note.startsWith("Waiting: ") }?.note?.removePrefix("Waiting: ") ?: "the free brains are at their limit"
                "$name: it goes on by itself at ${clock(m.wakeAt, zone)}, because $why. ${if (m.steps.isEmpty()) "" else parts.replaceFirstChar(Char::uppercase) + "."}".trim() }
            MissionStage.Asking -> "$name: $parts. I need your screen for \"${m.steps.firstOrNull { it.state == StepState.Held }?.title.orEmpty()}\"; open the command centre to let me."
            MissionStage.Done -> "$name is done. ${m.report}"
            MissionStage.Stopped -> "$name was stopped."
            MissionStage.Failed -> "$name didn't work. ${m.report}"
        }
    }

    fun status(list: List<Mission>, zone: ZoneId = ZoneId.systemDefault()): String =
        if (list.size == 1) status(list[0], zone) else "${list.size} jobs. " + list.joinToString(" ") { status(it, zone) }

    fun which(jobs: List<Mission>, what: String) = "Which one should I $what: " + jobs.joinToString(", or ") { it.title } + "?"
}
