package com.jithish.jarvis.core

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 0.8.0: two quick claps wake JARVIS. Listens to the same 16 kHz microphone sound as "Hey Jarvis"
 * in 10 ms frames. A clap is a sudden loud crack that dies away within a few hundredths of a
 * second; speech, music and door slams build up or ring on, so they don't count. Two claps
 * between 0.15 and 0.7 seconds apart, with quiet in between, are a double clap.
 */
class ClapDetector(
    private val sampleRate: Int = 16_000,
    /** 0 = needs louder claps, 2 = hears softer ones. */
    sensitivity: Int = 1,
) {
    private val frame = sampleRate / 100
    private val minPeak = when (sensitivity) { 0 -> 12_000; 2 -> 5_000; else -> 8_000 }
    private var background = 300.0
    private var prevRms = 0.0
    private var t = 0L // frames since start

    /** A clap being checked: when it started and how loud it was. */
    private var onsetAt = -1L
    private var onsetRms = 0.0
    /** The first good clap of a pair. */
    private var firstAt = -1L
    private var cooldownUntil = 0L
    private val pending = ShortArray(frame)
    private var pendingN = 0

    /** Feeds microphone sound; true when a double clap has just ended. */
    fun feed(buf: ShortArray, n: Int): Boolean {
        var heard = false
        var i = 0
        while (i < n) {
            val take = minOf(frame - pendingN, n - i)
            System.arraycopy(buf, i, pending, pendingN, take)
            pendingN += take; i += take
            if (pendingN == frame) { if (frame(pending)) heard = true; pendingN = 0 }
        }
        return heard
    }

    private fun frame(f: ShortArray): Boolean {
        t++
        var sum = 0.0; var peak = 0
        for (v in f) { val a = abs(v.toInt()); if (a > peak) peak = a; sum += v.toDouble() * v }
        val rms = sqrt(sum / f.size)
        var result = false
        val sharpRise = rms > background * 6 && rms > prevRms * 3 && peak >= minPeak
        when {
            onsetAt >= 0 -> {
                val age = t - onsetAt
                // A clap is quiet again 40 to 80 ms after it starts.
                if (age in 4..8 && rms < onsetRms * 0.3) {
                    result = accept(onsetAt)
                    onsetAt = -1
                } else if (age > 8) onsetAt = -1 // it rang on: not a clap
            }
            sharpRise && t >= cooldownUntil -> { onsetAt = t; onsetRms = rms }
            // Something loud between the two claps (speech, music) cancels the first one.
            firstAt >= 0 && rms > background * 5 && t - firstAt > 8 -> firstAt = -1
        }
        if (onsetAt < 0 && !sharpRise) background = background * 0.98 + minOf(rms, background * 3 + 50) * 0.02
        prevRms = rms
        if (firstAt >= 0 && t - firstAt > 70) firstAt = -1
        return result
    }

    private fun accept(at: Long): Boolean {
        if (firstAt >= 0) {
            val gap = at - firstAt
            if (gap in 15..70) {
                firstAt = -1
                cooldownUntil = t + 200 // two seconds
                return true
            }
        }
        firstAt = at
        return false
    }

    fun reset() { onsetAt = -1; firstAt = -1; pendingN = 0; prevRms = 0.0 }
}

/**
 * 0.8.0: "Daddy's home". When the owner comes home (or says "I'm home"), JARVIS welcomes them
 * like a butler at the door: a greeting, what they missed, the evening ahead, and the TV on if
 * they want. All lines are original.
 */
object Homecoming {
    private val said = Regex("""\b(daddy'?s home|i'?m home|i am home|back home|i'?m back)\b""", RegexOption.IGNORE_CASE)

    fun isHomePhrase(text: String) = said.containsMatchIn(text.trim())

    /**
     * Arriving home is when the phone joins Wi-Fi and the owner's TV or computer answers on it
     * after being away at least [awayMinutes]; and only once every few hours.
     */
    fun arrived(nowMs: Long, lastAwayMs: Long, lastWelcomeMs: Long, awayMinutes: Int = 30): Boolean =
        lastAwayMs > 0 && nowMs - lastAwayMs >= awayMinutes * 60_000L && nowMs - lastWelcomeMs > 3 * 3600_000L

    fun welcome(
        hour: Int,
        address: String,
        missedCalls: Int,
        messagesFrom: List<String>,
        nextEvent: String?,
        tvOn: Boolean,
    ): String {
        val a = address.ifBlank { "sir" }
        val hello = when (hour) {
            in 4..11 -> "Welcome home, $a. Good morning."
            in 12..16 -> "Welcome home, $a. Good afternoon."
            in 17..21 -> "Welcome home, $a. Good evening."
            else -> "Welcome home, $a. A late one, I see."
        }
        val parts = mutableListOf(hello)
        val who = messagesFrom.distinct().take(3)
        when {
            missedCalls > 0 && who.isNotEmpty() -> parts += "While you were out: ${plural(missedCalls, "missed call")}, and messages from ${list(who)}."
            missedCalls > 0 -> parts += "While you were out: ${plural(missedCalls, "missed call")}."
            who.isNotEmpty() -> parts += "While you were out, ${list(who)} wrote to you."
            else -> parts += "Nothing urgent came in while you were out."
        }
        nextEvent?.let { parts += "Next up: $it." }
        if (tvOn) parts += "I've switched the TV on for you."
        return parts.joinToString(" ")
    }

    private fun plural(n: Int, word: String) = if (n == 1) "one $word" else "$n ${word}s"
    private fun list(xs: List<String>) = when (xs.size) { 1 -> xs[0]; 2 -> "${xs[0]} and ${xs[1]}"; else -> "${xs[0]}, ${xs[1]} and ${xs[2]}" }
}
