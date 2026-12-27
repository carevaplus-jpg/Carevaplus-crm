package com.jithish.jarvis.core

/** Tamil or English, decided from the script used. */
object Lang {
    fun tamilShare(text: String): Double {
        var tamil = 0; var letters = 0
        for (c in text) {
            if (c in '\u0B80'..'\u0BFF') { tamil++; letters++ } else if (c.isLetter()) letters++
        }
        return if (letters == 0) 0.0 else tamil.toDouble() / letters
    }

    fun isTamil(text: String) = tamilShare(text) >= 0.3
}

/**
 * Keeps private things on the phone. A message that mentions passwords, codes, bank details,
 * the owner's own health or money, or contains a long number like a card or account number,
 * is never sent to the cloud.
 */
class PrivacyFilter(extraWords: List<String> = emptyList()) {
    private val words = (DEFAULT_WORDS + extraWords).map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
    /** 4.1.0: made once, not for every sentence. */
    private val each = words.map { w -> w to pattern(w) }

    /** Returns the reason the text is private, or null when it can go to the cloud. */
    fun reason(text: String): String? {
        val lower = text.lowercase()
        words.indices.firstOrNull { i -> val w = words[i]; w in lower && each[i].second.containsMatchIn(lower) || (w.any { it in '\u0B80'..'\u0BFF' } && lower.contains(w)) }
            ?.let { return "mentions \"${words[it]}\"" }
        if (longNumber.containsMatchIn(text)) return "has a long number like a card or account number"
        return null
    }

    companion object {
        private val longNumber = Regex("""(?<!\d)(?:\d[ -]?){12,19}(?!\d)""")
        private val made = java.util.concurrent.ConcurrentHashMap<String, Regex>()
        private fun pattern(w: String) = made.getOrPut(w) { Regex("""(^|[^\p{L}])${Regex.escape(w)}($|[^\p{L}])""") }

        val DEFAULT_WORDS = listOf(
            "password", "passcode", "otp", "cvv", "pin number", "upi pin", "atm pin", "bank account",
            "account number", "ifsc", "aadhaar", "aadhar", "pan number", "credit card", "debit card",
            "my salary", "my loan", "my debt", "my diagnosis", "my medicine", "my medical", "my health",
            "கடவுச்சொல்", "ஓடிபி", "என் சம்பளம்", "என் கடன்",
        )
    }
}

/**
 * Cuts streamed text into sentences, so the voice can start on the first sentence while the
 * rest is still arriving.
 */
class SentenceChunker(private val minChars: Int = 12, private val eagerFirst: Boolean = false) {
    private val buf = StringBuilder()
    /** 0.8.0: the first piece may end at a comma, so the voice starts after a few words. */
    private var firstOut = false

    /** Adds a text piece and returns any sentences that are now complete. */
    fun push(piece: String): List<String> {
        buf.append(piece)
        val out = mutableListOf<String>()
        while (true) {
            val cut = findCut() ?: break
            val sentence = buf.substring(0, cut).trim()
            buf.delete(0, cut)
            if (sentence.isNotEmpty()) { out += sentence; firstOut = true }
        }
        return out
    }

    /** Whatever is left at the end of the reply. */
    fun flush(): String? = buf.toString().trim().also { buf.clear() }.ifEmpty { null }

    private fun findCut(): Int? {
        for (i in buf.indices) {
            val c = buf[i]
            val end = c == '\n' || ((c == '.' || c == '!' || c == '?' || c == '।') && (i + 1 < buf.length && buf[i + 1].isWhitespace()))
            if (!end) continue
            // Skip "e.g." style dots and numbers like 3.5, and wait for a sensible length.
            if (c == '.' && i > 0 && buf[i - 1].isDigit() && i + 1 < buf.length && buf[i + 1].isDigit()) continue
            if (i + 1 < minChars && c != '\n') continue
            return i + 1
        }
        if (eagerFirst && !firstOut) {
            // A clause of at least four words that ends in a comma, colon or semicolon.
            for (i in buf.indices) {
                val c = buf[i]
                if ((c == ',' || c == ';' || c == ':') && i + 1 < buf.length && buf[i + 1].isWhitespace() && i >= 18 &&
                    buf.substring(0, i).trim().split(Regex("\\s+")).size >= 4 && !(i > 0 && buf[i - 1].isDigit())) return i + 1
            }
        }
        return null
    }
}

/** Some open models write their private reasoning inside <think> tags; this hides it as it streams. */
class ThinkFilter {
    private var inside = false
    private val pending = StringBuilder()

    fun push(piece: String): String {
        pending.append(piece)
        val out = StringBuilder()
        while (pending.isNotEmpty()) {
            if (inside) {
                val end = pending.indexOf("</think>")
                if (end < 0) { keepTail("</think>"); return out.toString() }
                pending.delete(0, end + "</think>".length); inside = false
            } else {
                val start = pending.indexOf("<think>")
                if (start < 0) {
                    // Hold back a possible half tag at the end.
                    val hold = partialTagLength("<think>")
                    out.append(pending, 0, pending.length - hold)
                    pending.delete(0, pending.length - hold)
                    return out.toString()
                }
                out.append(pending, 0, start)
                pending.delete(0, start + "<think>".length); inside = true
            }
        }
        return out.toString()
    }

    fun flush(): String = if (inside) "" else pending.toString().also { pending.clear() }

    private fun keepTail(tag: String) {
        val hold = partialTagLength(tag)
        pending.delete(0, pending.length - hold)
    }

    private fun partialTagLength(tag: String): Int {
        for (n in minOf(tag.length - 1, pending.length) downTo 1) {
            if (pending.endsWith(tag.substring(0, n))) return n
        }
        return 0
    }

    companion object {
        fun strip(text: String) = text.replace(Regex("""<think>[\s\S]*?</think>"""), "").trim()
    }
}

/** Plain-voice version of a reply: no Markdown symbols read aloud. */
object Speakable {
    fun of(text: String): String = text
        .replace(Regex("""```[\s\S]*?```"""), " ")
        .replace(Regex("""\[([^\]]+)\]\([^)]+\)"""), "$1")
        .replace(Regex("""https?://\S+"""), "a link")
        .replace(Regex("""[*_#`>|]+"""), "")
        .replace(Regex("""^\s*[-•]\s+""", RegexOption.MULTILINE), "")
        .replace(Regex("""\s+"""), " ")
        .trim()
}
