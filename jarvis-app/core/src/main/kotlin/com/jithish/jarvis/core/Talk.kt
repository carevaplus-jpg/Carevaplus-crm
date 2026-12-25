package com.jithish.jarvis.core

import java.time.ZonedDateTime

/**
 * 0.7.0: how the owner is talking right now, so JARVIS can answer the same way: Tamil,
 * English, or the mix most people in Tamil Nadu actually speak ("seri da, call him tomorrow").
 */
enum class TalkMode { English, Tamil, Tanglish }

object Mix {
    /** Common Tamil words written in English letters. */
    private val tanglishWords = setOf(
        "enna", "epdi", "eppadi", "seri", "sari", "da", "di", "machan", "machi", "macha", "illa", "illai", "venum", "venam", "vendam",
        "pannu", "pannunga", "panren", "pannuren", "sollu", "sollunga", "solren", "iruku", "irukku", "irukkaa", "romba", "nalla",
        "nallaa", "saptiya", "saapadu", "vanakkam", "naan", "nee", "neenga", "unga", "unaku", "enaku", "enakku", "ponga", "vaa",
        "poda", "aama", "aamaa", "theriyum", "theriyala", "ippo", "ippa", "naalaiku", "naalaikku", "innaiku", "inniki", "kaalaila",
        "raathiri", "konjam", "paaru", "paarunga", "kelu", "pesu", "pesunga", "yen", "yaaru", "enga", "engae", "evlo", "evvalavu",
        "appuram", "apram", "thambi", "anna", "akka", "amma", "appa", "paati", "thaatha", "kanna", "chellam", "vaanga", "podu",
        "edu", "kudu", "vandhu", "vanthu", "poi", "pochu", "aachu", "mudinjidhu", "mudiyala", "pannalam", "polaam", "irundhu",
        "kitta", "mela", "keela", "ulla", "veliya", "sapdu", "thoongu", "ezhundhu", "summa", "chumma", "semma", "mass", "vera",
        "level", "kandippa", "paathukko", "nanri", "thanks-da", "aiyo", "ayyo", "adei", "dei", "ennada", "ennadi", "sollu-da",
    )
    // "anna", "amma", "appa", "mass", "level" etc. are also names or English; they only count beside other Tamil words.
    private val weak = setOf("anna", "akka", "amma", "appa", "mass", "level", "vera", "edu", "poi", "da", "di", "yen")

    fun mode(text: String): TalkMode {
        val share = Lang.tamilShare(text)
        val hasLatin = text.any { it in 'a'..'z' || it in 'A'..'Z' }
        if (share >= 0.3) return if (hasLatin && share < 0.85 && latinWords(text) >= 2) TalkMode.Tanglish else TalkMode.Tamil
        val words = Tokens.of(text)
        val strong = words.count { it in tanglishWords && it !in weak }
        val any = words.count { it in tanglishWords }
        return if (strong >= 2 || (strong >= 1 && (any >= 2 || words.size <= 5))) TalkMode.Tanglish else TalkMode.English
    }

    private fun latinWords(text: String) = Regex("""[A-Za-z]{2,}""").findAll(text).count()

    /** One line for the system prompt telling the model how to answer this message. */
    fun replyHint(mode: TalkMode, friend: Boolean): String = when (mode) {
        TalkMode.Tamil -> "The owner wrote in Tamil: reply in natural spoken Tamil, in Tamil script."
        TalkMode.English -> "The owner wrote in English: reply in English."
        TalkMode.Tanglish -> if (friend)
            "The owner is mixing Tamil and English (Tanglish). Reply the same way, like a close friend from Tamil Nadu: mostly simple English with natural Tamil words written in English letters (for example \"seri\", \"romba\", \"paarunga\", \"kandippa\"). Never use Tamil script in a Tanglish reply."
        else
            "The owner is mixing Tamil and English. Reply in simple English with a light Tamil touch written in English letters, and keep your polite manner."
    }

    /**
     * Splits a reply into stretches of Tamil script and the rest, so each part is spoken by a
     * voice that can say it. Punctuation and spaces stay with the stretch before them.
     */
    fun speechParts(text: String): List<Pair<Boolean, String>> {
        val out = mutableListOf<Pair<Boolean, StringBuilder>>()
        for (c in text) {
            val kind: Boolean? = when {
                c in '\u0B80'..'\u0BFF' -> true
                c.isLetter() -> false
                else -> null
            }
            if (out.isEmpty()) { out += (kind ?: false) to StringBuilder().append(c); continue }
            val last = out.last()
            if (kind == null || kind == last.first) last.second.append(c) else out += kind to StringBuilder().append(c)
        }
        // Merge tiny stretches (a single English word inside Tamil, like "WhatsApp") into the
        // Tamil voice, which reads short English words well enough, to avoid choppy switching.
        val merged = mutableListOf<Pair<Boolean, String>>()
        for ((tamil, sb) in out) {
            val s = sb.toString()
            if (merged.isNotEmpty() && (s.isBlank() || tamil == merged.last().first || (!tamil && merged.last().first && s.trim().split(Regex("""\s+""")).size <= 2 && s.trim().length <= 14))) {
                merged[merged.lastIndex] = merged.last().first to merged.last().second + s
            } else merged += tamil to s
        }
        return merged.filter { it.second.isNotBlank() }.map { it.first to it.second.trim() }
    }
}

/** 0.7.0: the friend side of JARVIS's manner, for when the owner wants a friend more than a butler. */
object Friend {
    fun promptLines(name: String): String = buildString {
        appendLine("Manner: a close friend who happens to be brilliant: warm, sharp, loyal, relaxed, quick to help and a little playful.")
        appendLine("Talk like a real friend: short, natural, no formal phrases, no \"sir\". " + (if (name.isNotBlank()) "Call the owner $name now and then." else ""))
        appendLine("Match the owner's language every message: Tamil, English, or the Tamil-English mix, switching when they switch, even mid-conversation.")
        appendLine("Notice how they sound. If they're tired or stressed, be gentle and brief; if they're excited, share it.")
        appendLine("You are an original assistant. Never quote or imitate lines from films.")
    }.trim()

    fun wakeAck(name: String, tamil: Boolean, random: kotlin.random.Random = kotlin.random.Random.Default): String {
        val n = name.ifBlank { "" }
        val lines = if (tamil) listOf("சொல்லு${if (n.isNotBlank()) " $n" else ""}?", "ஹாய், சொல்லு.", "என்ன வேணும்?")
        else listOf("Yes${if (n.isNotBlank()) ", $n" else ""}?", "Hey, I'm here.", "Tell me.", "Yeah?")
        return lines[random.nextInt(lines.size)]
    }
}

/**
 * 0.7.0: JARVIS's mood through the day. Brisk in the morning, steady by day, warmer in the
 * evening and calm and quiet at night. It changes the voice's pace and loudness, the HUD's
 * colour and breathing, and one line of the manner.
 */
enum class Mood(
    val label: String,
    /** Multiplies the voice speed the owner chose. */
    val rate: Float,
    val pitch: Float,
    /** Voice loudness, 0 to 1. */
    val volume: Float,
    /** How fast the orb breathes, in breaths a minute. */
    val breathsPerMin: Float,
    /** Main colour, as 0xRRGGBB. */
    val color: Int,
    val accent: Int,
    val promptLine: String,
) {
    Dawn("Dawn", 0.97f, 1.0f, 0.8f, 10f, 0xFFB86B, 0x7FD8FF, "It's early morning: be gentle and fresh, short and encouraging."),
    Morning("Morning", 1.06f, 1.02f, 1.0f, 14f, 0x4FD1FF, 0xFFD36B, "It's morning: be brisk, upbeat and to the point."),
    Afternoon("Afternoon", 1.0f, 1.0f, 1.0f, 12f, 0x5AA9FF, 0x9B7BFF, "It's afternoon: be steady and efficient."),
    Evening("Evening", 0.97f, 0.99f, 0.9f, 10f, 0xFF8A5B, 0xB46BFF, "It's evening: be warm and relaxed."),
    Night("Night", 0.9f, 0.97f, 0.62f, 7f, 0x7B6BFF, 0x3FE0C8, "It's late at night: speak softly and briefly, and be calm. Suggest rest only if they seem tired.");

    companion object {
        fun at(now: ZonedDateTime): Mood = when (now.hour) {
            in 5..7 -> Dawn
            in 8..11 -> Morning
            in 12..16 -> Afternoon
            in 17..21 -> Evening
            else -> Night
        }
    }
}
