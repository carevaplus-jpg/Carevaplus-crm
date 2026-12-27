package com.jithish.jarvis.core

/*
 * 4.1.0: knowing when the owner has finished. The phone's listener waits for the same silence after every
 * sentence. JARVIS looks at the words: a whole order ends almost at once, and a sentence that hangs on "and"
 * or "to" gets the time to go on. It works in Tamil too, where the hanging word is usually the end of the last one.
 */
object TurnEnd {
    /** Words an English sentence can't end on, or that ask for more. */
    private val hanging = setOf("and", "or", "but", "so", "then", "to", "for", "with", "the", "a", "an", "my", "your", "his", "her", "our", "their", "at", "on", "in", "of", "from", "by", "about", "into", "than", "that", "which", "who", "saying", "says", "say", "called", "named", "is", "are", "was", "were", "am", "be", "because", "if", "when", "while", "until", "after", "before", "as", "like", "also", "plus", "please", "can", "could", "would", "will", "should", "i", "i'm", "you", "we", "he", "she", "they", "it's", "let", "let's", "um", "uh", "hmm", "er", "between", "next", "every", "very", "some", "any", "not", "no,", "well", "okay so")
    /** Words that end an order only when something was in front of them: "turn it on" is whole, "put it on" hangs on what came before. */
    private val fineAfter = Regex("""\b(?:turn|switch|put|keep|leave|come|go|log|sign|what|where|who|carry|hold|move|get|read)\b.*\b(?:on|in|by|to|from|for|about|like|of|with)$""", RegexOption.IGNORE_CASE)
    /** An order that's still missing what it's about. */
    private val open = Regex("""^(?:(?:hey |ok |okay )?jarvis[, ]*)?(?:please |can you |could you |will you )*(?:open|close|launch|call|dial|phone|ring|message|text|whatsapp|send|send a message|tell|ask|remind|remind me|set|set an alarm|set a timer|wake me up|play|search|search for|look up|find|google|translate|write|write a message|note|note down|add|create|make|book|order|show|show me|read|turn|switch|put|navigate|take me|go|what|what's|who|who's|where|where's|when|how|why|how much|how many|tell me|give me|i want|i need|start|stop the|delete|type|press|tap|click|scroll to|(?:message|text|whatsapp|tell|ask) \S+)$""", RegexOption.IGNORE_CASE)
    /** Tamil: joined by "and", "that", "then", or a noun still leaning on what comes next. */
    private val hangingTa = Regex("""(?:மற்றும்|அப்புறம்|பிறகு|ஆனால்|ஆனா|என்று|ன்னு|னு|அதனால|அதனால்|இல்லன்னா|ஒரு|அந்த|இந்த|என்|உன்|நான்|க்கு|வுக்கு|இருந்து|கிட்ட|ஓட|உடைய|ோட|உம்|ும்|ட்டு|த்து|ந்து|ச்சு|வந்து|போய்)$""")
    private val hangingTanglish = setOf("aprom", "appuram", "apram", "aana", "aanaal", "oru", "andha", "indha", "en", "naan", "nu", "nnu", "kitta", "ku", "kku", "mattrum", "adhuku", "apo")
    private val answer = Regex("""^(?:yes|yeah|yep|no|nope|ok|okay|sure|stop|cancel|wait|continue|go ahead|carry on|do it|don't|thanks|thank you|ஆமா|ஆமாம்|இல்ல|இல்லை|சரி|வேண்டாம்|நிறுத்து|aama|illa|sari|venda)[.!]?$""", RegexOption.IGNORE_CASE)
    private val asks = Regex("""^(?:(?:hey )?jarvis[, ]*)?(?:what|who|where|when|why|how|which|is|are|do|does|did|can|could|will|would|should|have|has)\b""", RegexOption.IGNORE_CASE)

    /** How sure it is that these words are all there is. */
    enum class Sure(val quiet: Long) { ANSWER(260), WHOLE(340), LIKELY(480), MAYBE(680), OPEN(1_500) }

    fun sure(words: String): Sure {
        val t = words.trim().trimEnd('.', '?', '!', '…').trim(); if (t.isEmpty()) return Sure.OPEN
        if (answer.matches(t)) return Sure.ANSWER
        val last = t.split(Regex("""\s+""")).last().lowercase().trim(',', '.')
        if (open.matches(t)) return Sure.OPEN
        if (Lang.isTamil(t)) return if (hangingTa.containsMatchIn(t)) Sure.OPEN else if (Orders.all(t) != null) Sure.WHOLE else if (t.split(' ').size >= 3) Sure.LIKELY else Sure.MAYBE
        if (last in hangingTanglish && t.contains(' ')) return Sure.OPEN
        if (last in setOf("on", "in") && Orders.all(t) != null) return Sure.WHOLE
        if (last in hanging && !fineAfter.containsMatchIn(t) && !Regex("""\d (?:am|a)$""", RegexOption.IGNORE_CASE).containsMatchIn(t)) return Sure.OPEN
        if (Orders.all(t) != null || Reflex.parse(t) != null) return Sure.WHOLE
        val n = t.split(Regex("""\s+""")).size
        return if (asks.containsMatchIn(t) && n >= 4 || n >= 6) Sure.LIKELY else Sure.MAYBE
    }

    /** How long both the words and the voice must have been still before the turn is over. */
    fun quiet(words: String, quick: Boolean, shortAnswer: Boolean = false): Long {
        val s = sure(words)
        val ms = if (shortAnswer && s != Sure.OPEN) minOf(s.quiet, Sure.LIKELY.quiet) else s.quiet
        return if (quick) ms else ms * 9 / 5
    }

    /** The listener's own patience, for when JARVIS doesn't hear the end itself: long enough not to cut a thought in half. */
    fun fallback(quick: Boolean, shortAnswer: Boolean): Pair<Long, Long> = when { shortAnswer -> 1_000L to 800L; quick -> 1_700L to 1_300L; else -> 2_200L to 1_700L }
}

/** Follows one turn: the words so far and how loud it is, and says when it's over. Times in milliseconds. */
class TurnWatch(private val quick: Boolean, private val shortAnswer: Boolean = false) {
    var words = ""; private set
    private var wordsAt = 0L; private var loudAt = 0L; private var floor = 0.35f; private var levels = 0

    fun heard(text: String, now: Long) { val t = text.trim(); if (t.isNotEmpty() && !t.equals(words, true)) { words = t; wordsAt = now } }

    /** [level] 0 to 1. The room's own noise is learnt as it goes, so a fan or a street doesn't hold the turn open. */
    fun level(level: Float, now: Long) {
        levels++
        floor += (level - floor) * (if (level < floor) 0.3f else 0.012f)
        if (level > floor + 0.22f) loudAt = now
    }

    /** True once the owner has finished. The words arrive a moment after the voice, so the words' own stillness counts most. */
    fun over(now: Long): Boolean {
        if (words.isEmpty()) return false
        val need = TurnEnd.quiet(words, quick, shortAnswer)
        if (now - wordsAt < need) return false
        // Still a voice after the last word: something more is coming, unless it goes on for long (a television, people talking).
        return levels == 0 || now - loudAt >= minOf(need, 300) || now - wordsAt >= need + 1_800
    }
}

/** Choosing among what the listener thinks it heard. */
object Hearing {
    private val call = Regex("""^(?:(?:hey |ok |okay )?jarvis[, ]*)?(?:please |can you )*(?:(?:make a )?(?:call|phone|dial|ring|message|text|whatsapp|tell|ask|open|launch|start)(?: to| up)?) +(.+)$""", RegexOption.IGNORE_CASE)
    /** The name or app an order is about, when it's plainly that kind of order. */
    fun about(t: String): String? = call.matchEntire(t.trim().trimEnd('.', '?', '!'))?.groupValues?.get(1)?.trim()?.takeIf { it.split(' ').size <= 4 }

    /**
     * The first is the likeliest, and it stays unless it names somebody or something this phone doesn't have
     * and another of them, for the same order, does.
     */
    fun pick(options: List<String>, known: (String) -> Boolean): String {
        val first = options.firstOrNull { it.isNotBlank() } ?: return ""
        val who = about(first) ?: return first
        if (known(who)) return first
        val verb = first.trim().dropLast(who.length).lowercase()
        return options.drop(1).firstOrNull { o -> about(o)?.let { it != who && o.trim().dropLast(it.length).lowercase() == verb && known(it) } == true } ?: first
    }

    /** What Android's listener should expect to hear: the owner's names first, then apps. It takes about a hundred words well. */
    fun hints(names: List<String>, apps: List<String>, own: List<String> = emptyList()): ArrayList<String> {
        fun clean(l: List<String>) = l.map { it.replace(Regex("""[^\p{L}\p{M}\p{N} '.&-]"""), " ").replace(Regex("""\s+"""), " ").trim() }.filter { it.length in 2..32 && it.any(Char::isLetter) }
        return ArrayList((clean(own) + clean(names).take(60) + clean(apps).take(40)).distinctBy { it.lowercase() }.take(100))
    }
}
