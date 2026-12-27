package com.jithish.jarvis.core

/*
 * 3.3.0: how a job flows. One thought can hold several steps, each one held against the real screen
 * before it's done; the app the owner named is opened before the brain has answered; a hand on the
 * screen always comes first; and a message gets a short breath before it goes, for a "wait".
 */

/** How quickly JARVIS works: how long the arrow travels, and how long it holds a message back before sending. */
enum class Pace(val travel: Float, val breathMs: Long, val word: String) {
    CALM(1.2f, 3_500, "Calm"), STEADY(0.55f, 2_000, "Steady"), FAST(0.32f, 1_000, "Fast");
    fun quicker() = entries[(ordinal + 1).coerceAtMost(entries.size - 1)]
    fun slower() = entries[(ordinal - 1).coerceAtLeast(0)]
    companion object { fun of(name: String) = entries.firstOrNull { it.name.equals(name, true) } ?: STEADY }
}

/** Steps thought out ahead. Each must find its own thing on the screen as it is by then, or the rest is thought again. */
object Chain {
    const val MOST = 6
    private fun same(a: String, b: String) = a.trim().trimEnd('.', '…').equals(b.trim().trimEnd('.', '…'), ignoreCase = true)

    /** Whether a step ahead needs one thing on the screen before it can be done. */
    fun named(m: AgentMove) = m.step is AgentStep.Tap || m.step is AgentStep.LongPress || m.step is AgentStep.Type

    /** [move] with its number set for [now], or null when it isn't plain which thing is meant. [then] is the screen it was planned on. */
    fun resolve(move: AgentMove, then: ScreenView, now: ScreenView): AgentMove? {
        fun at(id: Int?): AgentMove = move.copy(step = when (val s = move.step) { is AgentStep.Tap -> s.copy(id = id!!); is AgentStep.LongPress -> s.copy(id = id!!); is AgentStep.Type -> s.copy(id = id); else -> s })
        val id = when (val s = move.step) { is AgentStep.Tap -> s.id; is AgentStep.LongPress -> s.id; is AgentStep.Type -> s.id
            // Scrolling the page needs no exact thing; its number belongs to the old screen.
            is AgentStep.Scroll -> return move.copy(step = s.copy(id = null))
            is AgentStep.Ask, is AgentStep.TapAt -> return null
            else -> return move }
        val typing = move.step is AgentStep.Type
        val boxes = now.nodes.filter { it.editable }
        if (move.target.isNotBlank()) {
            val named = now.nodes.filter { same(it.label, move.target) }
            val fits = if (typing) named.filter { it.editable } else named.filter { it.clickable }.ifEmpty { named }
            return when { fits.size == 1 -> at(fits[0].id); fits.size > 1 -> nested(fits)?.let(::at); typing && boxes.size == 1 -> at(boxes[0].id); else -> null }
        }
        if (id == null || id < 0) return if (typing && boxes.size == 1) at(boxes[0].id) else null
        val was = then.node(id) ?: return null
        if (now.app != then.app) return null
        val alike = now.nodes.filter { it.viewId == was.viewId && it.kind == was.kind && it.editable == was.editable && (it.label == was.label || was.editable && was.viewId.isNotEmpty()) }
        val there = alike.filter { it.left == was.left && it.top == was.top && it.right == was.right }
        return when { was.label.isBlank() && was.viewId.isBlank() -> there.singleOrNull(); alike.size == 1 -> alike[0]; else -> there.singleOrNull() }?.let { at(it.id) }
    }

    /** A row and the words inside it carry one label: that's one thing, not two. */
    internal fun nested(all: List<UiNode>): Int? { val big = all.maxBy { (it.right - it.left).toLong() * (it.bottom - it.top) }
        return if (all.all { it.left >= big.left && it.top >= big.top && it.right <= big.right && it.bottom <= big.bottom }) (all.firstOrNull { it.clickable } ?: big).id else null }

    fun failed(result: String) = Regex("""\b(didn't|there's no|couldn't|can't|blocked|that's a password)\b""", RegexOption.IGNORE_CASE).containsMatchIn(result)
}

/** The app the owner named, so it can be opened at once instead of after the first thought. */
object HeadStart {
    private val lead = Regex("""^\W*(?:(?:hey\s+)?jarvis\W+)?(?:(?:please|can you|could you|now|ok|okay)\s+)*""", RegexOption.IGNORE_CASE)
    private val opens = Regex("""^(?:open|launch|start|go to|go into)\s+(?:up\s+)?(?:the\s+|my\s+)?(.+)$""", RegexOption.IGNORE_CASE)
    private val within = Regex("""(?<![\p{L}\p{N}])(?:on|in|using|with|through|via|from|inside)\s+(?:the\s+|my\s+)?""", RegexOption.IGNORE_CASE)
    /** From here on it's what to write or look for, not where. */
    private val content = Regex("""["“‘:]|\s(?:saying|that says|that|to say|which says|named|called)\s""", RegexOption.IGNORE_CASE)
    private val joins = setOf("and", "then", "to", "so", "after")
    /** Words that are an app's name and an ordinary word: too little to go on. */
    private val plain = setOf("phone", "home", "contacts", "files", "store", "music", "photos", "gallery", "messages", "news", "notes", "clock", "maps app")

    /** The longest app name that [text] starts with, and the word after it. */
    internal fun starts(text: String, isApp: (String) -> Boolean): Pair<String, String?>? {
        val w = text.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
        for (n in minOf(4, w.size) downTo 1) {
            val name = w.take(n).joinToString(" ").trim('.', ',', '!', '?'); if (name.length < 2 || w.take(n - 1).any { it.endsWith(",") }) continue
            if (isApp(name)) return name to if (w[n - 1].endsWith(",")) "," else w.getOrNull(n)?.lowercase()?.trim(',')
        }
        return null
    }

    fun app(words: String, isApp: (String) -> Boolean): String? {
        val t = lead.replaceFirst(words.trim(), "").let { s -> content.find(s)?.let { s.take(it.range.first) } ?: s }
        opens.find(t)?.groupValues?.get(1)?.let { rest ->
            starts(rest, isApp)?.let { return it.first }
            // "open the Display settings"
            if (Regex("""^[\p{L}\p{N} -]{2,30}\s+settings?\b""", RegexOption.IGNORE_CASE).containsMatchIn(rest) && isApp("Settings")) return "Settings"
        }
        val named = within.findAll(t).mapNotNull { m -> starts(t.substring(m.range.last + 1), isApp)?.first }.filter { it.lowercase() !in plain }.distinctBy { it.lowercase() }.toList()
        return named.singleOrNull()
    }

    /** While the owner is still talking: "open YouTube and..." is already enough to open YouTube. */
    fun early(soFar: String, isApp: (String) -> Boolean): String? {
        val rest = opens.find(lead.replaceFirst(soFar.trim(), ""))?.groupValues?.get(1) ?: return null
        val (name, next) = starts(rest, isApp) ?: return null
        return name.takeIf { next == "," || next in joins }
    }
}

object StepWords {
    /** What the arrow says beside it, for one step. */
    fun AgentStep.beside(view: ScreenView?): String {
        fun thing(id: Int?) = view?.node(id)?.label.orEmpty().let { if (it.length > 24) it.take(23).trimEnd() + "…" else it }
        return when (this) {
            is AgentStep.Tap -> thing(id).ifBlank { "Tap" }
            is AgentStep.LongPress -> "Hold ${thing(id)}".trim()
            is AgentStep.TapAt -> what.take(24).ifBlank { "Tap" }
            is AgentStep.Type -> "Typing"
            is AgentStep.Scroll -> "Scrolling"
            is AgentStep.OpenApp -> "Opening $name"
            AgentStep.Back -> "Going back"
            AgentStep.Home -> "Going home"
            is AgentStep.Wait -> "Waiting for the page"
            is AgentStep.Ask -> "Asking you"
            is AgentStep.Done -> "Checking it"
        }
    }
}
