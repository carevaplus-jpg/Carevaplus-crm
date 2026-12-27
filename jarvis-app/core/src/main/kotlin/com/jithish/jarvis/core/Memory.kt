package com.jithish.jarvis.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

@Serializable
data class Fact(
    val id: Long, val text: String, val savedAt: Long,
    /** 3.0.0: what sort of thing it is: way (how they like things done), like, about, habit or fact. */
    val kind: String = "fact",
    /** told: the owner said it. noticed: JARVIS worked it out from what they said or did. */
    val source: String = "told",
    /** Two facts with the same subject can't both be true: the newer one wins ("lives in"). */
    val subject: String = "",
)

/**
 * What JARVIS knows about the owner: short facts they told it. The app keeps this list
 * encrypted on the phone; only the facts go into each question, never the whole history.
 */
class MemoryStore(initial: List<Fact> = emptyList(), dropped: Set<Int> = emptySet(), private val now: () -> Long = System::currentTimeMillis) {
    private val facts = initial.toMutableList()

    val all: List<Fact> get() = facts.toList()

    /** Adds a fact, or refreshes it if the same fact is already saved. Returns the saved fact. */
    fun add(text: String, kind: String = "fact", source: String = "told", subject: String = ""): Fact? {
        val clean = text.trim().trimEnd('.').replace(Regex("""\s+"""), " ")
        if (clean.length < 3) return null
        val norm = normalize(clean)
        facts.firstOrNull { normalize(it.text) == norm }?.let { return it }
        if (norm.hashCode() in gone && source == "noticed") return null
        if (subject.isNotBlank()) facts.removeAll { it.subject == subject }
        val fact = Fact((facts.maxOfOrNull { it.id } ?: 0) + 1, clean.take(240), now(), kind, source, subject)
        facts += fact
        // Room is made by letting go of what JARVIS only noticed, oldest first. What the owner said themselves goes last.
        while (facts.size > MAX) facts.remove(facts.firstOrNull { it.source == "noticed" && it.id != fact.id } ?: facts.firstOrNull { it.kind != "way" } ?: facts[0])
        return fact
    }

    /** Removes facts that match the words given. Returns how many were removed. */
    fun forget(words: String): Int {
        val needle = normalize(words)
        if (needle.isBlank()) return 0
        val before = facts.size
        facts.removeAll { normalize(it.text).contains(needle) || needle.contains(normalize(it.text)) }
        if (facts.size == before) {
            // Fall back to word overlap: forget the single best match.
            val wordsWanted = needle.split(" ").filter { it.length > 2 }.toSet()
            val best = facts.maxByOrNull { f -> normalize(f.text).split(" ").count { it in wordsWanted } }
            if (best != null && normalize(best.text).split(" ").count { it in wordsWanted } >= 2) facts.remove(best)
        }
        return before - facts.size
    }

    /** Something the owner deleted isn't noticed again. Only a number is kept of it, not the words. */
    private val gone = dropped.toMutableSet()
    fun remove(id: Long): Boolean { facts.firstOrNull { it.id == id }?.let { gone += normalize(it.text).hashCode() }; return facts.removeAll { it.id == id } }

    /** The owner put it right: from now on it's their own word. */
    fun edit(id: Long, text: String): Boolean {
        val i = facts.indexOfFirst { it.id == id }; val t = text.trim(); if (i < 0 || t.length < 3) return false
        facts[i] = facts[i].copy(text = t.take(240), source = "told", savedAt = now()); return true
    }

    fun confirm(id: Long) { val i = facts.indexOfFirst { it.id == id }; if (i >= 0) facts[i] = facts[i].copy(source = "told") }

    /** 3.0.0: only what matters for this question, how they like things first. */
    fun promptFor(question: String, max: Int = 16): String {
        val ways = facts.filter { it.kind == "way" }.takeLast(8)
        val rest = facts.filter { it.kind != "way" }; val fits = Kin.rank(question, rest.map(::page))
        val fit = rest.indices.map { rest[it] to fits[it] }.sortedWith(compareByDescending<Pair<Fact, Double>> { it.second }.thenByDescending { it.first.savedAt }.thenByDescending { it.first.id }).take((max - ways.size).coerceAtLeast(4)).map { it.first }.sortedBy { it.id }
        return (ways + fit).joinToString("\n") { "- ${it.text}" + if (it.source == "noticed") " (noticed)" else "" }
    }

    /** Each fact is only taken apart once. */
    private val pages = java.util.concurrent.ConcurrentHashMap<String, Kin.Page>()
    private fun page(f: Fact) = pages.getOrPut(f.text) { if (pages.size > MAX * 2) pages.clear(); Kin.Page(f.text) }

    fun clear() = facts.clear()

    /** The facts as lines for the system prompt, newest last. */
    fun promptBlock(limit: Int = 60): String = facts.takeLast(limit).joinToString("\n") { "- ${it.text}" }

    fun toJson(): String = JarvisJson.encodeToString(ListSerializer(Fact.serializer()), facts)
    fun goneJson(): String = gone.toList().takeLast(400).joinToString(",")

    companion object {
        const val MAX = 600

        fun fromJson(json: String?, gone: String? = null): MemoryStore =
            MemoryStore(runCatching { JarvisJson.decodeFromString(ListSerializer(Fact.serializer()), json ?: "[]") }.getOrDefault(emptyList()), gone.orEmpty().split(',').mapNotNull { it.toIntOrNull() }.toSet())

        private fun normalize(s: String) = s.lowercase().replace(Regex("""[^\p{L}\p{N} ]"""), "").replace(Regex("""\s+"""), " ").trim()
    }
}
