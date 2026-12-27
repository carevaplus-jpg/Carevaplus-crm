package com.jithish.jarvis.core

import java.time.ZonedDateTime

/**
 * 0.6.0: the "very proactive" side of JARVIS. Decides what to say on its own, and when.
 * Everything here only speaks or shows a note: nothing is sent, called or bought.
 */
object Proactive {
    /** 0 = off, 1 = normal (battery and events), 2 = very proactive (also unlock briefings, rain, bedtime). */
    const val OFF = 0
    const val NORMAL = 1
    const val VERY = 2

    private val time = java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH)

    /**
     * What to say when the owner unlocks the phone: the morning briefing the first time after
     * 5 am, and a look at tomorrow the first time after 7 pm. Each once a day.
     */
    fun onUnlock(now: ZonedDateTime, lastMorning: String?, lastEvening: String?): String? {
        val today = now.toLocalDate().toString()
        return when (now.hour) {
            in 5..11 -> if (lastMorning != today) "morning" else null
            in 19..23 -> if (lastEvening != today) "evening" else null
            else -> null
        }
    }

    /** A short look at tomorrow, for the evening. */
    fun eveningPreview(now: ZonedDateTime, tomorrow: List<EventInfo>, weatherTomorrow: WeatherNow?, address: String, tamil: Boolean = false): String {
        val a = address.ifBlank { "sir" }
        val zone = now.zone
        val timed = tomorrow.filter { !it.allDay }.sortedBy { it.startMillis }
        val first = timed.firstOrNull() ?: tomorrow.firstOrNull()
        fun at(e: EventInfo) = if (e.allDay) (if (tamil) "நாள் முழுவதும்" else "all day") else time.format(java.time.Instant.ofEpochMilli(e.startMillis).atZone(zone))
        return if (tamil) buildString {
            append(Butler.greeting(now, a, true)).append(" ")
            if (tomorrow.isEmpty()) append("நாளை காலெண்டரில் எதுவும் இல்லை.")
            else append("நாளை ${tomorrow.size} நிகழ்வுகள். முதலாவது ${at(first!!)}-க்கு ${first.title}.")
            weatherTomorrow?.rainChance?.takeIf { it >= 50 }?.let { append(" நாளை மழைக்கு $it சதவீதம் வாய்ப்பு.") }
        } else buildString {
            append(Butler.greeting(now, a)).append(" ")
            when (tomorrow.size) {
                0 -> append("Your calendar is clear tomorrow.")
                1 -> append("Tomorrow you have one thing: ${first!!.title} at ${at(first)}.")
                else -> append("Tomorrow you have ${tomorrow.size} things. First up, ${first!!.title} at ${at(first)}.")
            }
            weatherTomorrow?.rainChance?.takeIf { it >= 50 }?.let { append(" There's a $it percent chance of rain tomorrow.") }
            if (timed.isNotEmpty() && java.time.Instant.ofEpochMilli(timed[0].startMillis).atZone(zone).hour < 9) append(" An early start, so an early night might be wise.")
        }
    }
}

/**
 * 0.6.0: JARVIS updates itself. The update file says which version is newest and where its
 * APK is; the app downloads it, checks the file's fingerprint and installs it.
 */
data class UpdateInfo(val versionCode: Int, val versionName: String, val apkUrl: String, val sha256: String, val sizeBytes: Long, val notes: String)

object Updates {
    /** Reads the update file. Returns null when it's missing a part or the link isn't a safe https one. */
    fun parse(json: String): UpdateInfo? = runCatching {
        val o = kotlinx.serialization.json.Json.parseToJsonElement(json) as kotlinx.serialization.json.JsonObject
        fun str(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
        fun num(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { !it.isString }?.content?.toLongOrNull()
        val url = str("apk") ?: return null
        if (!safeUrl(url)) return null
        val sha = str("sha256")?.lowercase() ?: return null
        if (!Regex("[0-9a-f]{64}").matches(sha)) return null
        UpdateInfo(num("versionCode")?.toInt() ?: return null, str("versionName") ?: return null, url, sha, num("size") ?: 0L, str("notes").orEmpty())
    }.getOrNull()

    /** Only GitHub downloads of the owner's own JARVIS repository. */
    fun safeUrl(url: String): Boolean {
        val u = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        if (u.scheme != "https") return false
        val path = u.path ?: return false
        return when (u.host) {
            "github.com" -> path.startsWith("/$REPO/releases/download/")
            "raw.githubusercontent.com" -> path.startsWith("/$REPO/")
            else -> false
        } && !path.contains("..")
    }

    fun isNewer(info: UpdateInfo?, installedCode: Int) = info != null && info.versionCode > installedCode

    const val REPO = "carevaplus-jpg/Carevaplus-crm"
    const val FEED = "https://raw.githubusercontent.com/$REPO/jarvis-updates/jarvis/update.json"
    /** 3.3.0: the feed's own host can hand out a copy five minutes old, so a check the owner asks for also reads it from here, straight from the source. */
    const val FRESH = "https://api.github.com/repos/$REPO/contents/jarvis/update.json?ref=jarvis-updates"
    fun newest(a: UpdateInfo?, b: UpdateInfo?) = listOfNotNull(a, b).maxByOrNull { it.versionCode }

    /** 4.0.0: the same file from GitHub's other address, for a network that doesn't reach the usual one; null when there is no such way. */
    fun otherWay(url: String): String? { if (!safeUrl(url)) return null; val p = java.net.URI(url).path.removePrefix("/$REPO/"); if (java.net.URI(url).host != "raw.githubusercontent.com") return null; val ref = p.substringBefore('/'); val file = p.substringAfter('/', ""); if (ref.isBlank() || file.isBlank()) return null
        return "https://api.github.com/repos/$REPO/contents/$file?ref=$ref" }
    /** When to look by itself again: six hours after an answer, but a quarter of an hour after nothing was reached. */
    fun due(now: Long, answered: Long, tried: Long, hours: Long = 6): Boolean = now - answered > hours * 3_600_000 && now - tried > 15 * 60_000 || answered > now || tried > now
    /** What the page says about the versions, in words that can be checked: this one, the newest seen, and when it last looked. */
    fun line(installed: String, code: Int, newest: UpdateInfo?, answered: Long, tried: Long, now: Long): String {
        fun ago(t: Long): String { val m = ((now - t) / 60_000).coerceAtLeast(0); return when { m < 2 -> "just now"; m < 60 -> "$m minutes ago"; m < 120 -> "an hour ago"; m < 48 * 60 -> "${m / 60} hours ago"; else -> "${m / 1440} days ago" } }
        val seen = if (answered <= 0) "I haven't reached the update page yet." else if (newest == null || newest.versionCode <= code) "The newest is $installed. I looked ${ago(answered)}." else "The newest is ${newest.versionName}. I looked ${ago(answered)}."
        return "This phone has $installed. $seen" + if (tried > answered + 60_000) " My last try, ${ago(tried)}, didn't get through." else ""
    }
}

/** 0.6.0: microphone loudness on a decibel scale and a test for "the phone is giving us silence". */
object MicLevel {
    /** 0 at a whisper of noise, about 1 at a loud voice close to the phone. */
    fun meter(rms: Float): Float {
        val db = 20f * kotlin.math.log10(rms + 1f)
        return ((db - 20f) / 50f).coerceIn(0f, 1f)
    }

    /** Pure or near-pure silence: what Android gives an app that isn't allowed to hear. */
    fun isSilent(samples: ShortArray, n: Int): Boolean {
        var peak = 0
        for (k in 0 until n) { val v = kotlin.math.abs(samples[k].toInt()); if (v > peak) peak = v; if (peak > 3) return false }
        return true
    }
}
