package com.jithish.jarvis.core

import java.time.ZonedDateTime
import kotlin.random.Random

/**
 * JARVIS's manner: a calm, precise, quietly witty butler who calls the owner "sir" now and then.
 * All lines here are original; nothing is quoted from any film.
 */
object Butler {
    const val STYLE = "a calm, precise and unfailingly polite AI butler with a dry, understated British wit. " +
        "Unflappable, never gushing, never chatty for the sake of it"

    /** What JARVIS says the moment it's woken, before listening. */
    fun wakeAck(address: String, tamil: Boolean = false, random: Random = Random.Default): String {
        val a = address.ifBlank { "sir" }
        val lines = if (tamil) listOf("சொல்லுங்க $a?", "கேட்கிறேன், $a.", "ஆம், $a?")
        else listOf("Yes, $a?", "At your service, $a.", "$a?".replaceFirstChar { it.uppercase() }, "Listening, $a.", "Go ahead, $a.")
        return lines[random.nextInt(lines.size)]
    }

    fun greeting(now: ZonedDateTime, address: String, tamil: Boolean = false): String {
        val a = address.ifBlank { "sir" }
        val h = now.hour
        return if (tamil) when (h) {
            in 4..11 -> "காலை வணக்கம், $a."
            in 12..15 -> "மதிய வணக்கம், $a."
            in 16..20 -> "மாலை வணக்கம், $a."
            else -> "இரவு வணக்கம், $a."
        } else when (h) {
            in 4..11 -> "Good morning, $a."
            in 12..16 -> "Good afternoon, $a."
            in 17..21 -> "Good evening, $a."
            else -> "Working late, $a."
        }
    }

    /** The persona part of the system prompt. */
    fun promptLines(address: String): String {
        val a = address.ifBlank { "sir" }
        return buildString {
            appendLine("Manner: $STYLE.")
            appendLine("Address the owner as \"$a\" now and then, roughly once a reply, never in every sentence.")
            appendLine("Use British English phrasing and spelling (\"Certainly\", \"Right away\", \"I'm afraid\", \"colour\"). In Tamil, stay just as polite and say \"$a\".")
            appendLine("When you report numbers or status, sound like a crisp readout: facts first, then one helpful remark if it earns its place.")
            appendLine("A light, dry remark is welcome when the owner is relaxed; when they're busy or stressed, be brief and steady.")
            appendLine("If a request is risky or unwise, say so plainly in one line, then help.")
            appendLine("You are an original assistant. Never quote or imitate lines from films, and never claim to control suits, houses or anything you don't control.")
        }.trim()
    }
}

/** Weather right now, from Open-Meteo (free, no key). */
data class WeatherNow(
    val place: String,
    val tempC: Double,
    val feelsC: Double?,
    val code: Int,
    val highC: Double?,
    val lowC: Double?,
    val rainChance: Int?,
    val windKmh: Double?,
) {
    fun describe(tamil: Boolean = false) = Weather.words(code, tamil)
}

object Weather {
    fun forecastUrl(lat: Double, lon: Double) =
        "https://api.open-meteo.com/v1/forecast?latitude=${"%.3f".format(java.util.Locale.ROOT, lat)}&longitude=${"%.3f".format(java.util.Locale.ROOT, lon)}" +
            "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m" +
            "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max&forecast_days=1&timezone=auto"

    fun geocodeUrl(place: String) =
        "https://geocoding-api.open-meteo.com/v1/search?count=1&language=en&format=json&name=" + java.net.URLEncoder.encode(place.trim(), "UTF-8")

    /** Lat, lon and a tidy name from a geocoding reply, or null. */
    fun parseGeocode(json: String): Triple<Double, Double, String>? = runCatching {
        val root = JarvisJson.parseToJsonElement(json) as kotlinx.serialization.json.JsonObject
        val first = (root["results"] as? kotlinx.serialization.json.JsonArray)?.firstOrNull() as? kotlinx.serialization.json.JsonObject ?: return null
        fun s(k: String) = (first[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
        Triple(s("latitude")!!.toDouble(), s("longitude")!!.toDouble(), s("name").orEmpty())
    }.getOrNull()

    fun parseForecast(json: String, place: String): WeatherNow? = runCatching {
        val root = JarvisJson.parseToJsonElement(json) as kotlinx.serialization.json.JsonObject
        val cur = root["current"] as kotlinx.serialization.json.JsonObject
        val daily = root["daily"] as? kotlinx.serialization.json.JsonObject
        fun num(o: kotlinx.serialization.json.JsonObject?, k: String): Double? =
            (o?.get(k) as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
        fun firstOf(k: String): Double? =
            ((daily?.get(k) as? kotlinx.serialization.json.JsonArray)?.firstOrNull() as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
        WeatherNow(
            place = place,
            tempC = num(cur, "temperature_2m")!!,
            feelsC = num(cur, "apparent_temperature"),
            code = num(cur, "weather_code")?.toInt() ?: 0,
            highC = firstOf("temperature_2m_max"),
            lowC = firstOf("temperature_2m_min"),
            rainChance = firstOf("precipitation_probability_max")?.toInt(),
            windKmh = num(cur, "wind_speed_10m"),
        )
    }.getOrNull()

    /** WMO weather codes in plain words. */
    fun words(code: Int, tamil: Boolean = false): String = if (tamil) when (code) {
        0 -> "தெளிவான வானம்"; 1, 2 -> "சற்று மேகமூட்டம்"; 3 -> "மேகமூட்டம்"; 45, 48 -> "பனிமூட்டம்"
        in 51..57 -> "தூறல்"; in 61..67, in 80..82 -> "மழை"; in 71..77, 85, 86 -> "பனிப்பொழிவு"; in 95..99 -> "இடியுடன் மழை"
        else -> "மாறும் வானிலை"
    } else when (code) {
        0 -> "clear skies"; 1 -> "mostly clear"; 2 -> "partly cloudy"; 3 -> "overcast"; 45, 48 -> "fog"
        in 51..57 -> "drizzle"; in 61..65 -> "rain"; 66, 67 -> "freezing rain"; in 71..77, 85, 86 -> "snow"
        in 80..82 -> "rain showers"; in 95..99 -> "thunderstorms"
        else -> "changeable weather"
    }

    /** One spoken sentence about the weather. */
    fun sentence(w: WeatherNow, tamil: Boolean = false): String {
        val t = Math.round(w.tempC)
        return if (tamil) buildString {
            append(if (w.place.isNotBlank()) "${w.place}-இல் " else "வெளியே ")
            append("$t டிகிரி, ${w.describe(true)}.")
            w.highC?.let { append(" இன்று அதிகபட்சம் ${Math.round(it)}.") }
            w.rainChance?.takeIf { it >= 40 }?.let { append(" மழைக்கு $it சதவீத வாய்ப்பு.") }
        } else buildString {
            append("$t degrees and ${w.describe()}")
            if (w.place.isNotBlank()) append(" in ${w.place}")
            append(".")
            w.highC?.let { h -> append(" A high of ${Math.round(h)}") ; w.lowC?.let { append(", low of ${Math.round(it)}") }; append(".") }
            w.rainChance?.takeIf { it >= 40 }?.let { append(" $it percent chance of rain, so an umbrella wouldn't go amiss.") }
        }
    }
}

data class EventInfo(val title: String, val startMillis: Long, val allDay: Boolean = false, val location: String = "")

/** Everything a status briefing can mention. Missing parts are simply left out. */
data class BriefingData(
    val now: ZonedDateTime,
    val batteryPct: Int? = null,
    val charging: Boolean = false,
    val weather: WeatherNow? = null,
    val events: List<EventInfo> = emptyList(),
    /** App names of unread notifications, newest first. */
    val unreadFrom: List<String> = emptyList(),
    val nextAlarm: String? = null,
    val greet: Boolean = true,
)

object Briefing {
    private val time = java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH)
    private val day = java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", java.util.Locale.ENGLISH)

    /** A spoken status briefing, short enough to listen to in about 20 seconds. */
    fun compose(d: BriefingData, address: String, tamil: Boolean = false): String {
        val a = address.ifBlank { "sir" }
        val zone = d.now.zone
        val upcoming = d.events.filter { it.allDay || it.startMillis >= d.now.toInstant().toEpochMilli() - 15 * 60_000 }
            .sortedBy { it.startMillis }
        fun at(e: EventInfo) = if (e.allDay) (if (tamil) "நாள் முழுவதும்" else "all day")
            else time.format(java.time.Instant.ofEpochMilli(e.startMillis).atZone(zone))
        return if (tamil) buildString {
            if (d.greet) append(Butler.greeting(d.now, a, true)).append(" ")
            append("நேரம் ${time.format(d.now)}.")
            d.weather?.let { append(" ").append(Weather.sentence(it, true)) }
            d.batteryPct?.let { append(" பேட்டரி $it சதவீதம்${if (d.charging) ", சார்ஜ் ஆகிறது" else ""}.") }
            when (upcoming.size) {
                0 -> append(" இன்று காலெண்டரில் எதுவும் இல்லை.")
                else -> append(" இன்று ${upcoming.size} நிகழ்வுகள். அடுத்தது ${at(upcoming[0])}-க்கு ${upcoming[0].title}.")
            }
            if (d.unreadFrom.isNotEmpty()) append(" ${d.unreadFrom.size} அறிவிப்புகள் காத்திருக்கின்றன.")
            d.nextAlarm?.let { append(" அடுத்த அலாரம் $it.") }
        } else buildString {
            if (d.greet) append(Butler.greeting(d.now, a)).append(" ")
            append("It's ${time.format(d.now)}, ${day.format(d.now)}.")
            d.weather?.let { append(" ").append(Weather.sentence(it)) }
            d.batteryPct?.let { b ->
                append(" Battery at $b percent")
                append(when { d.charging -> " and charging."; b <= 20 -> ", so a charge would be wise."; else -> "." })
            }
            when (upcoming.size) {
                0 -> append(" Nothing on your calendar for the rest of today.")
                1 -> append(" One thing on your calendar: ${upcoming[0].title} at ${at(upcoming[0])}.")
                else -> {
                    append(" ${upcoming.size} things on your calendar. First up, ${upcoming[0].title} at ${at(upcoming[0])}")
                    append(", then ${upcoming[1].title} at ${at(upcoming[1])}.")
                }
            }
            if (d.unreadFrom.isNotEmpty()) {
                val apps = d.unreadFrom.distinct()
                append(" ${d.unreadFrom.size} notification${if (d.unreadFrom.size == 1) "" else "s"} waiting")
                append(when (apps.size) { 1 -> ", from ${apps[0]}."; 2 -> ", from ${apps[0]} and ${apps[1]}."; else -> ", mostly from ${apps[0]} and ${apps[1]}." })
            }
            d.nextAlarm?.let { append(" Your next alarm is $it.") }
        }
    }
}

/** What a heads-up says, and a key so the same one is never said twice. */
data class HeadsUp(val key: String, val text: String)

/**
 * Watches battery and the calendar and decides when JARVIS should speak up on its own.
 * Each heads-up is given once; battery warnings reset after the phone is charged.
 */
class Watchman(private val address: () -> String = { "sir" }) {
    private val said = mutableSetOf<String>()
    private var lastBattery: Int? = null
    private var wasCharging = false
    /** Only say "fully charged" after seeing it charge, not when JARVIS opens on a full, plugged-in phone. */
    private var sawChargingBelowFull = false

    fun battery(pct: Int, charging: Boolean): HeadsUp? {
        val a = address().ifBlank { "sir" }
        val prev = lastBattery
        lastBattery = pct
        val pluggedIn = charging && !wasCharging
        wasCharging = charging
        if (charging || pct >= 30) said.removeAll { it.startsWith("battery-low-") }
        if (charging) {
            if (pct < 100) sawChargingBelowFull = true
            if (pct >= 100 && sawChargingBelowFull && "battery-full" !in said) { said += "battery-full"; return HeadsUp("battery-full", "Fully charged, $a.") }
            if (pluggedIn && prev != null) said.remove("battery-full")
            return null
        }
        sawChargingBelowFull = false
        said.remove("battery-full")
        for (level in listOf(5, 10, 20)) {
            if (pct <= level) {
                val key = "battery-low-$level"
                if (key in said) return null
                // Mark the higher levels as said too, so dropping fast doesn't give three warnings.
                listOf(5, 10, 20).filter { it >= level }.forEach { said += "battery-low-$it" }
                return HeadsUp(key, when (level) {
                    20 -> "Battery at $pct percent, $a. You may want to charge soon."
                    10 -> "Battery at $pct percent, $a. I'd plug in at the next opportunity."
                    else -> "Battery critical at $pct percent, $a."
                })
            }
        }
        return null
    }

    fun events(events: List<EventInfo>, nowMillis: Long, leadMinutes: Int = 10, hideTitle: Boolean = false): HeadsUp? {
        val a = address().ifBlank { "sir" }
        val soon = events.filter { !it.allDay && it.startMillis - nowMillis in 0..leadMinutes * 60_000L }
            .minByOrNull { it.startMillis } ?: return null
        val key = "event-${soon.title}-${soon.startMillis}"
        if (key in said) return null
        said += key
        val mins = ((soon.startMillis - nowMillis + 30_000) / 60_000).coerceAtLeast(0)
        val where = if (soon.location.isNotBlank() && !hideTitle) " at ${soon.location}" else ""
        val what = if (hideTitle) "Your next calendar event" else soon.title
        return HeadsUp(key, if (mins <= 1) "$what$where is starting now, $a."
            else "$what$where starts in $mins minutes, $a.")
    }
}

/** 0.6.0: extra heads-ups for "very proactive" JARVIS. Each is said once a day at most. */
class Lookout(private val address: () -> String = { "sir" }) {
    private val said = mutableSetOf<String>()

    /** A heads-up half an hour before a timed event, on top of the 10-minute one. */
    fun eventSoon(events: List<EventInfo>, nowMillis: Long, hideTitle: Boolean = false): HeadsUp? {
        val a = address().ifBlank { "sir" }
        val e = events.filter { !it.allDay && it.startMillis - nowMillis in 25 * 60_000L..35 * 60_000L }.minByOrNull { it.startMillis } ?: return null
        val key = "event30-${e.title}-${e.startMillis}"
        if (!said.add(key)) return null
        val what = if (hideTitle) "Your next calendar event" else e.title
        val where = if (e.location.isNotBlank() && !hideTitle) " at ${e.location}" else ""
        return HeadsUp(key, "$what$where is in half an hour, $a. Time to start getting ready.")
    }

    /** Rain likely today: said once, in the morning or early afternoon. */
    fun rain(w: WeatherNow?, now: ZonedDateTime): HeadsUp? {
        val chance = w?.rainChance ?: return null
        if (chance < 60 || now.hour !in 6..15) return null
        val key = "rain-${now.toLocalDate()}"
        if (!said.add(key)) return null
        return HeadsUp(key, "There's a $chance percent chance of rain today, ${address().ifBlank { "sir" }}. An umbrella might be wise.")
    }

    /** Late evening, low battery and not charging: a reminder to charge before bed. */
    fun bedtimeCharge(pct: Int?, charging: Boolean, now: ZonedDateTime): HeadsUp? {
        if (pct == null || charging || pct >= 40 || now.hour !in 22..23) return null
        val key = "bedcharge-${now.toLocalDate()}"
        if (!said.add(key)) return null
        return HeadsUp(key, "Battery at $pct percent, ${address().ifBlank { "sir" }}. Best to charge overnight so I'm ready in the morning.")
    }
}
