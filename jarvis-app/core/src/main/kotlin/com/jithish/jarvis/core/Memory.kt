package com.jithish.jarvis.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

@Serializable
data class Fact(val id: Long, val text: String, val savedAt: Long)

/**
 * What JARVIS knows about the owner: short facts they told it. The app keeps this list
 * encrypted on the phone; only the facts go into each question, never the whole history.
 */
class MemoryStore(initial: List<Fact> = emptyList(), private val now: () -> Long = System::currentTimeMillis) {
    private val facts = initial.toMutableList()

    val all: List<Fact> get() = facts.toList()

    /** Adds a fact, or refreshes it if the same fact is already saved. Returns the saved fact. */
    fun add(text: String): Fact? {
        val clean = text.trim().trimEnd('.').replace(Regex("""\s+"""), " ")
        if (clean.length < 3) return null
        val norm = normalize(clean)
        facts.firstOrNull { normalize(it.text) == norm }?.let { return it }
        val fact = Fact((facts.maxOfOrNull { it.id } ?: 0) + 1, clean.take(240), now())
        facts += fact
        while (facts.size > MAX) facts.removeAt(0)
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

    fun remove(id: Long) = facts.removeAll { it.id == id }

    fun clear() = facts.clear()

    /** The facts as lines for the system prompt, newest last. */
    fun promptBlock(limit: Int = 60): String = facts.takeLast(limit).joinToString("\n") { "- ${it.text}" }

    fun toJson(): String = JarvisJson.encodeToString(ListSerializer(Fact.serializer()), facts)

    companion object {
        const val MAX = 300

        fun fromJson(json: String?): MemoryStore =
            MemoryStore(runCatching { JarvisJson.decodeFromString(ListSerializer(Fact.serializer()), json ?: "[]") }.getOrDefault(emptyList()))

        private fun normalize(s: String) = s.lowercase().replace(Regex("""[^\p{L}\p{N} ]"""), "").replace(Regex("""\s+"""), " ").trim()
    }
}
