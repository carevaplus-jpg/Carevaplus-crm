package com.jithish.jarvis.core

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.ln

/**
 * 0.7.0: JARVIS's real memory, kept encrypted on the phone. Three kinds:
 *  - people the owner talks about (who they are, a note, a birthday),
 *  - past conversations, so "what did I say about the plumber?" works days later,
 *  - routines JARVIS notices from what the owner asks for at the same time of day.
 * Only the few lines that matter for the current question go into it, never the whole store.
 */
@Serializable
data class PersonNote(
    val name: String,
    val relation: String = "",
    val note: String = "",
    /** "MM-DD", when the owner said it. */
    val birthday: String = "",
    val updatedAt: Long = 0,
    val mentions: Int = 0,
)

@Serializable
data class Episode(val at: Long, val user: String, val reply: String)

@Serializable
data class HabitHit(val key: String, val label: String, val at: Long, val tool: String = "", val args: String = "")

@Serializable
data class LifeData(
    val people: List<PersonNote> = emptyList(),
    val episodes: List<Episode> = emptyList(),
    val habits: List<HabitHit> = emptyList(),
    /** Routine keys the owner said they don't want offered again. */
    val mutedHabits: List<String> = emptyList(),
    /** Last day each routine was offered, so an offer comes once a day at most. */
    val offered: Map<String, String> = emptyMap(),
)

/** A routine JARVIS has noticed: the owner does [label] around [hour] on several different days. */
data class Habit(val key: String, val label: String, val hour: Int, val days: Int, val weekdaysOnly: Boolean, val tool: String = "", val args: String = "")

class LifeMemory(initial: LifeData = LifeData(), private val now: () -> Long = System::currentTimeMillis, private val zone: () -> ZoneId = { ZoneId.systemDefault() }) {
    var data: LifeData = initial
        private set

    // ---------- People ----------

    val people: List<PersonNote> get() = data.people

    /** Adds or updates a person. Empty fields keep what was saved before. */
    fun rememberPerson(name: String, relation: String = "", note: String = "", birthday: String = ""): PersonNote? {
        val clean = name.trim().replace(Regex("""\s+"""), " ").take(60)
        if (clean.length < 2) return null
        val bday = normalizeBirthday(birthday)
        val existing = data.people.firstOrNull { same(it.name, clean) }
        val updated = if (existing == null) PersonNote(clean, relation.trim().take(60), note.trim().take(240), bday, now(), 1)
        else existing.copy(
            relation = relation.trim().ifBlank { existing.relation }.take(60),
            note = mergeNote(existing.note, note.trim()).take(400),
            birthday = bday.ifBlank { existing.birthday },
            updatedAt = now(), mentions = existing.mentions + 1,
        )
        data = data.copy(people = (data.people.filterNot { same(it.name, clean) } + updated).takeLast(MAX_PEOPLE))
        return updated
    }

    fun forgetPerson(name: String): Boolean {
        val before = data.people.size
        data = data.copy(people = data.people.filterNot { same(it.name, name) || it.name.lowercase().contains(name.trim().lowercase()) && name.trim().length >= 3 })
        return data.people.size < before
    }

    /** People named in [text], by their name or relation ("Amma", "my sister"). */
    fun peopleIn(text: String): List<PersonNote> {
        val words = Tokens.of(text).toSet()
        val lower = text.lowercase(); val roots = Kin.roots(text); val sounds = Translit.keys(text).filter { it.length >= 3 }.toSet()
        return data.people.filter { p ->
            Tokens.of(p.name).any { it in words || it.length >= 4 && Translit.key(it).let { k -> k.length >= 3 && k in sounds } } || p.relation.isNotBlank() && Kin.roots(p.relation).let { r -> r.isNotEmpty() && r.all { it in roots } } ||
                (p.relation.isNotBlank() && Regex("""(^|\s)(my\s+)?${Regex.escape(p.relation.lowercase())}($|\W)""").containsMatchIn(lower))
        }
    }

    /** People whose birthday is today (0) or tomorrow (1). */
    fun birthdays(today: LocalDate): List<Pair<PersonNote, Int>> = data.people.mapNotNull { p ->
        if (p.birthday.length != 5) return@mapNotNull null
        val md = p.birthday
        when (md) {
            "%02d-%02d".format(today.monthValue, today.dayOfMonth) -> p to 0
            today.plusDays(1).let { "%02d-%02d".format(it.monthValue, it.dayOfMonth) } -> p to 1
            else -> null
        }
    }

    // ---------- Past conversations ----------

    /** Keeps one exchange. Private exchanges ([private] true) are never kept. */
    fun recordExchange(user: String, reply: String, private: Boolean) {
        if (private) return
        val u = user.trim(); val r = reply.trim()
        if (u.length < 4 || r.isBlank()) return
        // Instant commands ("what's the time") aren't worth remembering.
        if (Tokens.of(u).size < 2) return
        data = data.copy(episodes = (data.episodes + Episode(now(), u.take(300), r.take(300))).takeLast(MAX_EPISODES))
    }

    /**
     * The past exchanges that best match [query]: shared words count more when they're rare,
     * and newer exchanges win ties. Exchanges from the last few minutes are left out, since
     * they're already in the conversation.
     */
    fun recall(query: String, limit: Int = 3, skipNewerThanMs: Long = 10 * 60_000L): List<Episode> {
        val cutoff = now() - skipNewerThanMs; val eps = data.episodes
        // The last few are in the talk already; anything before them isn't, however short a time ago it was.
        val pool = eps.filterIndexed { i, e -> e.at < cutoff || skipNewerThanMs > 0 && i < eps.size - IN_TALK }
        if (pool.isEmpty()) return emptyList()
        val score = Kin.rank(query, pool.map { e -> pages.getOrPut(e.at) { if (pages.size > MAX_EPISODES * 2) pages.clear(); Kin.Page(e.user + " " + e.reply) } })
        // One common word alone isn't a match.
        val least = if (pool.size > 12) kotlin.math.ln(1.0 + pool.size.toDouble() / maxOf(3.0, pool.size / 4.0)) * 0.6 else 0.01
        return pool.indices.filter { score[it] >= least }.sortedByDescending { score[it] + it * 1e-6 }.take(limit).map { pool[it] }.sortedBy { it.at }
    }
    private val pages = java.util.concurrent.ConcurrentHashMap<Long, Kin.Page>()

    fun forgetConversations() { data = data.copy(episodes = emptyList()) }

    // ---------- Routines ----------

    /** Notes that the owner just did something JARVIS could do for them at this time of day. */
    fun noteHabit(key: String, label: String, tool: String = "", args: String = "") {
        if (key.isBlank()) return
        data = data.copy(habits = (data.habits + HabitHit(key, label.take(80), now(), tool, args.take(400))).takeLast(MAX_HABIT_HITS))
    }

    /** Routines seen on at least [minDays] different days within the same hour (give or take one), in the last 3 weeks. */
    fun habits(minDays: Int = 3): List<Habit> {
        val z = zone()
        val recent = data.habits.filter { now() - it.at < 21L * 24 * 3600_000 }
        return recent.groupBy { it.key }.mapNotNull { (key, hits) ->
            if (key in data.mutedHabits) return@mapNotNull null
            val times = hits.map { Instant.ofEpochMilli(it.at).atZone(z) }
            // The busiest hour, counting the hours either side.
            fun daysNear(h: Int) = times.filter { kotlin.math.abs(it.hour - h) <= 1 }.map { it.toLocalDate() }.distinct().size
            fun daysAt(h: Int) = times.filter { it.hour == h }.map { it.toLocalDate() }.distinct().size
            val best = (0..23).maxWithOrNull(compareBy<Int>({ daysNear(it) }, { daysAt(it) })) ?: return@mapNotNull null
            val inWindow = times.filter { kotlin.math.abs(it.hour - best) <= 1 }
            val days = inWindow.map { it.toLocalDate() }.distinct()
            if (days.size < minDays) return@mapNotNull null
            val weekdaysOnly = inWindow.all { it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY }
            Habit(key, hits.last().label, best, days.size, weekdaysOnly && days.size >= 4, hits.last().tool, hits.last().args)
        }.sortedByDescending { it.days }
    }

    /**
     * A routine worth offering right now: its hour has come, it isn't done yet today, and it
     * hasn't been offered today. Marks it offered.
     */
    fun habitDue(at: ZonedDateTime): Habit? {
        val today = at.toLocalDate()
        val weekend = at.dayOfWeek == DayOfWeek.SATURDAY || at.dayOfWeek == DayOfWeek.SUNDAY
        val z = zone()
        val pick = habits().firstOrNull { h ->
            at.hour == h.hour && !h.key.startsWith("msg:") && !(h.weekdaysOnly && weekend) &&
                data.offered[h.key] != today.toString() &&
                data.habits.none { it.key == h.key && Instant.ofEpochMilli(it.at).atZone(z).toLocalDate() == today }
        } ?: return null
        data = data.copy(offered = data.offered + (pick.key to today.toString()))
        return pick
    }

    fun muteHabit(key: String) { data = data.copy(mutedHabits = (data.mutedHabits + key).distinct()) }

    fun clearRoutines() { data = data.copy(habits = emptyList(), offered = emptyMap()) }

    /** What JARVIS keeps track of for a routine, from a tool it just ran; null for tools that aren't routines. */
    fun habitFor(call: ToolCall): Pair<String, String>? {
        fun s(k: String) = call.str(k).orEmpty().trim()
        return when (call.name) {
            Tools.OPEN_APP -> s("name").takeIf { it.isNotBlank() }?.let { "open:${it.lowercase()}" to "open $it" }
            Tools.MUSIC -> s("query").takeIf { it.isNotBlank() }?.let { "music:${it.lowercase()}" to "play $it" }
            Tools.BRIEFING -> "briefing" to "hear your status briefing"
            Tools.WEATHER -> "weather" to "check the weather"
            Tools.NAVIGATE -> s("place").takeIf { it.isNotBlank() }?.let { "navigate:${it.lowercase()}" to "get directions to $it" }
            Tools.CALL -> s("who").takeIf { it.isNotBlank() }?.let { "call:${it.lowercase()}" to "call $it" }
            Tools.MESSAGE -> s("to").takeIf { it.isNotBlank() }?.let { "msg:${it.lowercase()}" to "message $it" }
            Tools.TV -> if (s("action") == "open_app" && s("value").isNotBlank()) "tv:${s("value").lowercase()}" to "open ${s("value")} on the TV"
                else if (s("action") == "watch" && s("value").isNotBlank() && s("value") != TvWish.PHONE) "tvplay:${s("value").lowercase()}" to "play ${s("value").substringBefore('|')} on the TV"
                else if (s("action") == "on") "tv:on" to "turn the TV on" else null
            else -> null
        }
    }

    // ---------- For the model ----------

    /** The lines about people, routines and past chats that matter for [question]. */
    fun promptBlock(question: String): String = buildString {
        val named = peopleIn(question)
        val shown = (named + data.people.sortedByDescending { it.mentions }.take(6)).distinctBy { it.name.lowercase() }.take(10)
        if (shown.isNotEmpty()) {
            appendLine("People in the owner's life:")
            shown.forEach { p -> appendLine("- " + describe(p)) }
        }
        val routines = habits().take(4)
        if (routines.isNotEmpty()) {
            appendLine("Routines you've noticed (offer help, don't assume):")
            routines.forEach { appendLine("- ${it.label} around ${hourWords(it.hour)}${if (it.weekdaysOnly) " on weekdays" else ""}") }
        }
        val past = recall(question)
        if (past.isNotEmpty()) {
            appendLine("Earlier conversations that may be relevant:")
            val z = zone()
            past.forEach { e ->
                val d = Instant.ofEpochMilli(e.at).atZone(z).toLocalDate()
                appendLine("- ${d}: owner said \"${e.user.take(140)}\"; you said \"${e.reply.take(140)}\"")
            }
        }
    }.trim()

    fun toJson(): String = JarvisJson.encodeToString(LifeData.serializer(), data)

    fun clear() { data = LifeData() }

    companion object {
        /** How many exchanges a brain still sees as they were said. */
        const val IN_TALK = 6
        const val MAX_PEOPLE = 120
        const val MAX_EPISODES = 600
        const val MAX_HABIT_HITS = 800

        fun fromJson(json: String?): LifeMemory = LifeMemory(
            runCatching { JarvisJson.decodeFromString(LifeData.serializer(), json ?: "") }.getOrDefault(LifeData()),
        )

        fun describe(p: PersonNote): String = buildString {
            append(p.name)
            if (p.relation.isNotBlank()) append(" (${p.relation})")
            if (p.note.isNotBlank()) append(": ${p.note}")
            if (p.birthday.isNotBlank()) append(" · birthday ${p.birthday}")
        }

        fun hourWords(h: Int): String = when {
            h == 0 -> "midnight"; h == 12 -> "noon"
            h < 12 -> "$h am"; else -> "${h - 12} pm"
        }

        /** "March 4", "4 March", "04-03" or "3/4" (day first, as in India) become "MM-DD". */
        fun normalizeBirthday(s: String): String {
            val t = s.trim().lowercase()
            if (t.isEmpty()) return ""
            Regex("""^(\d{1,2})-(\d{1,2})$""").matchEntire(t)?.let { m ->
                val mm = m.groupValues[1].toInt(); val dd = m.groupValues[2].toInt()
                if (mm in 1..12 && dd in 1..31) return "%02d-%02d".format(mm, dd)
            }
            Regex("""^(\d{1,2})[/.](\d{1,2})(?:[/.]\d{2,4})?$""").matchEntire(t)?.let { m ->
                val dd = m.groupValues[1].toInt(); val mm = m.groupValues[2].toInt()
                if (mm in 1..12 && dd in 1..31) return "%02d-%02d".format(mm, dd)
            }
            val month = months.entries.firstOrNull { t.contains(it.key) }?.value ?: return ""
            val day = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?\b""").find(t)?.groupValues?.get(1)?.toInt() ?: return ""
            return if (day in 1..31) "%02d-%02d".format(month, day) else ""
        }

        private val months = linkedMapOf(
            "january" to 1, "february" to 2, "march" to 3, "april" to 4, "may" to 5, "june" to 6, "july" to 7,
            "august" to 8, "september" to 9, "october" to 10, "november" to 11, "december" to 12,
            "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "jun" to 6, "jul" to 7, "aug" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12,
        )

        private fun same(a: String, b: String) = a.trim().lowercase() == b.trim().lowercase()

        private fun mergeNote(old: String, new: String): String = when {
            new.isBlank() -> old
            old.isBlank() -> new
            old.lowercase().contains(new.lowercase()) -> old
            else -> "$old; $new"
        }
    }
}

/** Words for matching: lower case, Tamil letters kept whole, very short words dropped. */
object Tokens {
    val stop = setOf(
        "the", "a", "an", "and", "or", "to", "of", "in", "on", "at", "for", "is", "it", "be", "are", "was", "i", "me", "my", "you",
        "your", "what", "how", "when", "can", "do", "did", "does", "this", "that", "with", "about", "please", "jarvis", "hey",
        "tell", "say", "will", "would", "should", "there", "have", "has", "had", "from", "just", "like", "want", "need", "know",
        "da", "pa", "enna", "ennoda", "naan", "nee", "oru", "ok", "okay", "yes", "no",
    )

    fun of(text: String): List<String> = text.lowercase()
        .split(Regex("""[^\p{L}\p{M}\p{N}]+"""))
        .filter { it.length >= 2 }
}
