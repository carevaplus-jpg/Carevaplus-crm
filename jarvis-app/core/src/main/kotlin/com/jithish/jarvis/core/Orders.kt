package com.jithish.jarvis.core

import kotlinx.serialization.json.JsonPrimitive

/*
 * 3.0.0: everyday orders understood on the phone itself, in English, Tamil and the mix most
 * people really speak, one at a time or several in a breath. No brain, no waiting, no limits.
 */

/** Tamil letters written in English ones, and a rough "sounds like" key, so அம்மா finds Amma. */
object Translit {
    private val vowels = mapOf('அ' to "a", 'ஆ' to "aa", 'இ' to "i", 'ஈ' to "ee", 'உ' to "u", 'ஊ' to "oo", 'எ' to "e", 'ஏ' to "e", 'ஐ' to "ai", 'ஒ' to "o", 'ஓ' to "o", 'ஔ' to "au", 'ஃ' to "")
    private val signs = mapOf('ா' to "aa", 'ி' to "i", 'ீ' to "ee", 'ு' to "u", 'ூ' to "oo", 'ெ' to "e", 'ே' to "e", 'ை' to "ai", 'ொ' to "o", 'ோ' to "o", 'ௌ' to "au", '்' to "")
    private val consonants = mapOf('க' to "k", 'ங' to "ng", 'ச' to "s", 'ஞ' to "nj", 'ட' to "t", 'ண' to "n", 'த' to "th", 'ந' to "n", 'ப' to "p", 'ம' to "m", 'ய' to "y", 'ர' to "r", 'ல' to "l", 'வ' to "v", 'ழ' to "zh", 'ள' to "l", 'ற' to "r", 'ன' to "n", 'ஜ' to "j", 'ஷ' to "sh", 'ஸ' to "s", 'ஹ' to "h")

    fun latin(s: String): String {
        if (s.none { it in '\u0B80'..'\u0BFF' }) return s
        val out = StringBuilder(); var i = 0
        while (i < s.length) {
            val c = s[i]
            val con = consonants[c]
            if (con != null) {
                val f = s.getOrNull(i - 1) == 'ஃ' && c == 'ப'
                out.append(if (f) "f" else con)
                val sign = s.getOrNull(i + 1)?.let { signs[it] }
                if (sign != null) { out.append(sign); i += 2 } else { out.append('a'); i++ }
            } else { out.append(vowels[c] ?: c); i++ }
        }
        return out.toString()
    }

    /** One word as it sounds: spelling differences like Karthik/Kaarthick/கார்த்திக் come out the same. */
    fun key(word: String): String {
        var w = latin(word).lowercase().filter { it.isLetterOrDigit() }
        for ((a, b) in listOf("zh" to "l", "sh" to "s", "ch" to "s", "th" to "t", "dh" to "t", "ph" to "f", "bh" to "p", "gh" to "k", "kh" to "k", "ck" to "k", "ng" to "nk", "nj" to "n", "gn" to "n", "x" to "ks", "q" to "k", "w" to "v", "z" to "s", "j" to "s", "c" to "k", "g" to "k", "d" to "t", "b" to "p", "f" to "p", "ee" to "i", "oo" to "u", "y" to "i")) w = w.replace(a, b)
        val first = w.take(1).let { if (it in "aeiou") it else "" }
        val body = w.filterIndexed { i, c -> c !in "aeiou" || i == 0 && first.isNotEmpty() }.replace("h", "")
        return body.replace(Regex("""(.)\1+"""), "$1")
    }

    private val ending = Regex("""(?:வுக்கு|உக்கு|க்கு|கு|ukku|kku|vukku|ku|kitta|கிட்ட|[-’']s)$""", RegexOption.IGNORE_CASE)
    fun keys(text: String): Set<String> = text.split(Regex("""[^\p{L}\p{M}\p{N}]+""")).filter { it.length > 1 }.flatMap { listOf(key(it), key(it.replace(ending, ""))) }.filter { it.length > 1 || it.isNotEmpty() && it[0] in "aeiou" }.toSet()

    /** How well a name said matches a name saved, 0 to 100. */
    fun match(said: String, saved: String): Int {
        val a = said.split(Regex("""[^\p{L}\p{M}\p{N}]+""")).filter { it.isNotBlank() }.map(::key).filter { it.isNotEmpty() }
        val b = saved.split(Regex("""[^\p{L}\p{M}\p{N}]+""")).filter { it.isNotBlank() }.map(::key).filter { it.isNotEmpty() }
        if (a.isEmpty() || b.isEmpty()) return 0
        return when { a == b -> 90; a.size <= b.size && b.take(a.size) == a -> 72; a.all { it in b } -> 68; else -> 0 }
    }
}

/** The owner's calendar by voice: "add lunch with Ravi to my calendar tomorrow at 1", "what's on my calendar on Friday". */
object Days {
    private val names = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private const val MONTH = """(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*"""
    private val day = Regex("""\b(?:on\s+|this\s+|for\s+|by\s+)?(?:(today|tonight|this evening|this morning|this afternoon)|(day after tomorrow|naalai marunaal|naalanniku)|(tomorrow|naalaikku|naalai|nalaiku)|(next\s+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday)|(?:the\s+)?(\d{1,2})(?:st|nd|rd|th)?\s+(?:of\s+)?$MONTH|$MONTH\s+(\d{1,2})(?:st|nd|rd|th)?)\b""", RegexOption.IGNORE_CASE)
    private const val HOUR = """(\d{1,2})(?:[:.](\d{2}))?\s*(am|pm|a\.m\.?|p\.m\.?|o'?clock)?"""
    private val span = Regex("""\b(?:from|between)\s+$HOUR\s*(?:to|till|until|and|-)\s*$HOUR(?!\w|:)""", RegexOption.IGNORE_CASE)
    private val hour = Regex("""\b(?:at|by|from|@)\s*$HOUR(?!\w|:)|\b(\d{1,2})(?:[:.](\d{2}))?\s*(am|pm|a\.m\.?|p\.m\.?)(?!\w)""", RegexOption.IGNORE_CASE)
    private val add = Regex("""^(?:add|put|schedule|create|make|enter|save|fix|set up)\s+(?:an?\s+|the\s+)?(?:(?:new\s+)?(?:calendar\s+)?(?:event|entry)\s+(?:for\s+|called\s+|named\s+)?)?(.+)$""", RegexOption.IGNORE_CASE)
    private val book = Regex("""\s*\b(?:to|on|in|into|for)\s+(?:my\s+|the\s+)?(?:google\s+)?calendar\b|\bcalendar\s?(?:la|ல)\b""", RegexOption.IGNORE_CASE)
    private val list = Regex("""^(?:(?:what(?:'s| is| do i have)|show(?: me)?|read(?: me)?|check|tell me|do i have (?:anything|something|any (?:meetings?|events?|appointments?)))\b.*\b(?:calendar|schedule|agenda|meetings?|events?|appointments?|planned|on)\b.*|(?:my\s+)?(?:calendar|schedule|agenda)\b.*|what do i have\b.*|do i have (?:anything|any (?:meetings?|events?|appointments?))\b.*)$""", RegexOption.IGNORE_CASE)

    private fun date(m: MatchResult, now: java.time.LocalDateTime): java.time.LocalDate? { val g = m.groupValues; val t = now.toLocalDate(); return when {
        g[1].isNotEmpty() -> t; g[2].isNotEmpty() -> t.plusDays(2); g[3].isNotEmpty() -> t.plusDays(1)
        g[5].isNotEmpty() -> { val d = java.time.DayOfWeek.of(names.indexOf(g[5].lowercase()) + 1); t.with(java.time.temporal.TemporalAdjusters.next(d)) }
        else -> { val n = (g[6] + g[9]).toIntOrNull() ?: return null; val mo = months.indexOf((g[7] + g[8]).lowercase().take(3)) + 1; runCatching { java.time.LocalDate.of(t.year, mo, n).let { if (it.isBefore(t)) it.plusYears(1) else it } }.getOrNull() }
    } }
    /** With no am or pm, a day's things happen between 7 in the morning and 7 at night. */
    private fun time(h0: String, m0: String, ap0: String, late: Boolean): java.time.LocalTime? { var h = h0.toIntOrNull() ?: return null; val mi = m0.toIntOrNull() ?: 0; val ap = ap0.lowercase().take(1); if (h > 23 || mi > 59) return null
        if (ap == "p" && h < 12) h += 12 else if (ap == "a" && h == 12) h = 0 else if ((ap.isEmpty() || ap == "o") && h < 12 && (late || h < 7)) h += 12
        return java.time.LocalTime.of(h, mi) }

    /** The calendar order in [t]: the tool and what to tell it. */
    fun order(t: String, now: java.time.LocalDateTime): Pair<String, List<Pair<String, Any>>>? {
        val on = day.find(t); val d = on?.let { date(it, now) }
        add.find(t)?.let { a ->
            val said = book.containsMatchIn(t); if (!said && !Regex("""^(?:schedule|create|fix|set up|add)\b.*\b(?:meeting|appointment|event|call|interview|lunch|dinner)\b""", RegexOption.IGNORE_CASE).containsMatchIn(t)) return null
            var rest = a.groupValues[1]; val late = Regex("tonight|evening|night|dinner", RegexOption.IGNORE_CASE).containsMatchIn(t)
            val s = span.find(rest); val h = if (s == null) hour.find(rest) else null
            val from = s?.groupValues?.let { g -> time(g[1], g[2], g[3].ifBlank { g[6].takeIf { (g[1].toIntOrNull() ?: 0) <= (g[4].toIntOrNull() ?: 0) }.orEmpty() }, late) } ?: h?.groupValues?.let { g -> time(g[1] + g[4], g[2] + g[5], g[3] + g[6], late) } ?: return null
            var to = s?.groupValues?.let { g -> time(g[4], g[5], g[6].ifBlank { if (from.hour >= 12) "pm" else "" }, late) }; if (to != null && !to.isAfter(from)) to = null
            (s ?: h)?.let { rest = rest.removeRange(it.range) }
            rest = rest.replace(day, " ").replace(book, " ").replace(Regex("""\s+"""), " ").trim().trim(',', '.').trim().replace(Regex("""\s+(?:on|at|for|to)$""", RegexOption.IGNORE_CASE), "")
            if (rest.length < 2 || rest.length > 80) return null
            val date = d ?: now.toLocalDate().let { if (from.isAfter(now.toLocalTime())) it else it.plusDays(1) }
            return "calendar__create_event" to listOfNotNull("title" to rest.replaceFirstChar(Char::uppercase), "start" to "${date}T$from", to?.let { "end" to "${date}T$it" })
        }
        if (list.matches(t) && !Regex("""\b(?:tv|screen|remind|with|about|at \d)\b""", RegexOption.IGNORE_CASE).containsMatchIn(t) && (Regex("""\b(?:calendar|schedule|agenda|meetings?|events?|appointments?|planned)\b""", RegexOption.IGNORE_CASE).containsMatchIn(t) || d != null)) {
            val week = Regex("""\b(?:this|the|next) week\b""", RegexOption.IGNORE_CASE).containsMatchIn(t); val from = d ?: now.toLocalDate()
            return "calendar__list_events" to listOf("from" to (if (d == null || d == now.toLocalDate()) "$from" + "T%02d:%02d".format(now.hour, now.minute) else "${from}T00:00"), "to" to "${from.plusDays(if (week) 7 else 1)}T00:00")
        }
        return null
    }
}

object Orders {
    /** The clock, so a test can stop it. */
    var today: () -> java.time.LocalDateTime = { java.time.LocalDateTime.now() }
    private const val L = """\p{L}\p{M}"""
    private const val DO = """(?:pann\w*|panu|pani\w*|podu\w*|podunga|seiy?\w*|vei\w*|vai\w*|vaa?inga|start|set|do|பண்ணு[$L]*|பண்ணி[$L]*|போடு[$L]*|செய்[$L]*|வை[$L]*)"""
    private const val TO = """(?:\s*-?\s*(?:kku|ku|ukku|vukku|kitta|ki?tte)|வுக்கு|உக்கு|க்கு|கிட்ட)"""
    private fun r(p: String) = Regex("^(?:$p)$", RegexOption.IGNORE_CASE)

    private val lead = Regex("""^(?:hey\s+)?(?:jarvis|ஜார்விஸ்)?[\s,.!]*(?:(?:please|pls|can you|could you|will you|would you|i want you to|i need you to|just|go ahead and|kindly|okay|ok|hey|da|machan|bro)[\s,]+)*""", RegexOption.IGNORE_CASE)
    private val tail = Regex("""[\s,.!?]*(?:please|pls|for me|right now|quickly|now|da|di|pa|bro|sir|jarvis|டா|கண்ணா)?[\s,.!?]*$""", RegexOption.IGNORE_CASE)

    private val tamilNumbers = mapOf("ஒரு" to 1, "ஒன்று" to 1, "இரண்டு" to 2, "ரெண்டு" to 2, "மூன்று" to 3, "மூணு" to 3, "நான்கு" to 4, "நாலு" to 4, "ஐந்து" to 5, "அஞ்சு" to 5, "ஆறு" to 6, "ஏழு" to 7, "எட்டு" to 8, "ஒன்பது" to 9, "பத்து" to 10, "பதினொன்று" to 11, "பன்னிரண்டு" to 12, "பதினைந்து" to 15, "இருபது" to 20, "முப்பது" to 30,
        "oru" to 1, "onnu" to 1, "rendu" to 2, "moonu" to 3, "naalu" to 4, "anju" to 5, "aaru" to 6, "ezhu" to 7, "ettu" to 8, "onbathu" to 9, "pathu" to 10, "pathinonnu" to 11, "pannendu" to 12, "irubathu" to 20, "muppathu" to 30)
    private fun digits(s: String) = tamilNumbers.entries.fold(s) { t, (w, n) -> t.replace(Regex("""(?<![$L])${Regex.escape(w)}(?![$L])""", RegexOption.IGNORE_CASE), "$n") }

    /** The owner's words with the "please" and "Jarvis" off both ends. */
    fun clean(text: String): String { var t = text.trim(); repeat(2) { t = t.replace(lead, "").replace(tail, "").trim() }; return t }

    private data class Rule(val at: Regex, val make: (MatchResult) -> ToolCall?)

    private fun call(name: String, vararg a: Pair<String, Any>) = ToolCall("order_$name", name, a.joinToString(",", "{", "}") { (k, v) -> JsonPrimitive(k).toString() + ":" + when (v) { is Int -> "$v"; is Boolean -> "$v"; else -> JsonPrimitive(v.toString()).toString() } })
    private fun g(m: MatchResult, i: Int) = m.groupValues.getOrElse(i) { "" }.trim()
    private fun name(s: String) = s.trim().trim(',', '.', '"').replace(Regex("""(?:வுக்கு|உக்கு|க்கு|கிட்ட)$"""), "").trim()
    private fun okName(s: String) = s.isNotBlank() && s.split(' ').size <= 4 && !Regex("""\b(everyone|all|my contacts|someone|somebody|back|me|him|her|them|it|that|this|a|an|the|when|if)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s)

    private const val APP = """(?:whats\s?app|வாட்ஸ்\s?அப்|வாட்சப்|sms|text)"""
    private fun app(s: String) = if (Regex("whats|வாட்", RegexOption.IGNORE_CASE).containsMatchIn(s)) "whatsapp" else if (Regex("sms", RegexOption.IGNORE_CASE).containsMatchIn(s)) "sms" else ""

    private fun send(to: String, text: String, via: String = ""): ToolCall? {
        val t = text.trim().trim('"').replace(Regex("""\s*(?:nu|னு|ன்னு|என்று)$""", RegexOption.IGNORE_CASE), "").trim()
        return if (!okName(name(to)) || t.isBlank()) null else call(Tools.MESSAGE, "to" to name(to), "text" to t.replaceFirstChar { it.uppercase() }, "app" to via)
    }

    private fun clock(h0: String, m0: String, part: String): Pair<Int, Int>? {
        var h = h0.toIntOrNull() ?: return null; val m = m0.toIntOrNull() ?: 0
        if (h !in 0..23 || m !in 0..59) return null
        val p = part.lowercase()
        if (h in 1..11 && Regex("""saay|maal|mathi|raa?th|nai?ght|even|after|pm|p\.m|மாலை|மதிய|இரவு|ராத்திரி|சாய""").containsMatchIn(p)) h += 12
        if (h == 12 && Regex("""am|காலை|kaal|raa?th|இரவு""").containsMatchIn(p)) h = 0
        return h to m
    }
    private const val PART = """(?:(kaalai\w*|saayang?\w*|saayan\w*|maalai|mathiyam|raath?i?ri|raathri|night|evening|morning|afternoon|காலை[$L]*|மாலை[$L]*|மதியம்|இரவு|ராத்திரி|சாயங்காலம்|நாளைக்கு காலை[$L]*)\s+)?"""

    private val rules: List<Rule> = listOf(
        // Messages: "message Ravi that I'm late", "tell Priya on WhatsApp I'm coming", "Ravi-ku naan late-nu message pannu"
        Rule(r("""(?:send\s+)?(?:an?\s+)?($APP|message|msg)\s+(?:(?:message|msg)\s+)?(?:to\s+)?(.{2,30}?)(?:\s+on\s+($APP))?\s*(?:,|:|\bthat\b|\bsaying\b|\bto say\b|\bsay\b)\s+(.+)""")) { m -> send(g(m, 2), g(m, 4), app(g(m, 1) + g(m, 3))) },
        // The same without a "that": the message starts where someone starts talking.
        Rule(r("""(?:(?:send|write)\s+)?($APP|message|msg|tell|inform)\s+(?:to\s+)?([$L.]+(?:\s+[$L.]+){0,2}?)(?:\s+on\s+($APP))?\s+((?:i|i'm|im|i'll|i've|we|we're|we'll|please|pls|sorry|thanks|thank you|happy|good (?:morning|night|evening|luck)|on my way|call me|come|reached|running late|don't|let's|can you|could you|are you|where are you|when are you|wait|ok|okay|yes|no|see you|it's|its|there's|dinner|lunch|meet me)\b.*)""")) { m -> send(g(m, 2), g(m, 4), app(g(m, 1).takeIf { !it.equals("tell", true) }.orEmpty() + g(m, 3))) },
        Rule(r("""send\s+(.{2,30}?)\s+(?:an?\s+)?(?:($APP)\s+)?(?:message|msg|text|$APP)\s*(?:,|:|\bthat\b|\bsaying\b|\bto say\b)?\s+(.+)""")) { m -> send(g(m, 1), g(m, 3), app(m.value)) },
        Rule(r("""(?:tell|inform|text)\s+(.{2,30}?)\s+(?:on\s+($APP)\s+)?(?:that\s+)(.+?)(?:\s+on\s+($APP))?""")) { m -> send(g(m, 1), g(m, 3), app(g(m, 2) + g(m, 4))) },
        Rule(r("""(?:send|say)\s+["“'](.+?)["”']\s+to\s+(.{2,30}?)(?:\s+on\s+($APP))?""")) { m -> send(g(m, 2), g(m, 1), app(g(m, 3))) },
        Rule(r("""(.{2,30}?)$TO\s+["“]?(.+?)["”]?\s*-?(?:nu|னு|ன்னு|என்று)\s+(?:($APP)\s*(?:la|ல|லே|le)?\s*)?(?:message|msg|மெசேஜ்|anupp?\w*|அனுப்பு[$L]*|sollu\w*|சொல்லு[$L]*|$APP)(?:\s+(?:$DO|anupp?\w*|அனுப்பு[$L]*))?""")) { m -> send(g(m, 1), g(m, 2), app(m.value)) },
        // Calls
        Rule(r("""(?:make a\s+|give\s+)?(?:video\s+)?(?:call|ring|dial|phone)\s+(?:to\s+|up\s+)?(.{2,40})""")) { m -> name(g(m, 1)).takeIf { okName(it) && !m.value.contains("video", true) }?.let { call(Tools.CALL, "who" to it) } },
        Rule(r("""give\s+(.{2,30}?)\s+a\s+(?:call|ring)""")) { m -> name(g(m, 1)).takeIf(::okName)?.let { call(Tools.CALL, "who" to it) } },
        Rule(r("""(.{2,30}?)$TO\s+(?:call|phone|கால்|போன்|ஃபோன்)(?:\s+$DO)?""")) { m -> name(g(m, 1)).takeIf(::okName)?.let { call(Tools.CALL, "who" to it) } },
        Rule(r("""(.{2,30}?)(?:\s*-?\s*(?:ai|a|va|ya))?\s*(?:ஐ|வை|யை)?\s+(?:kupp?idu\w*|கூப்பிடு[$L]*)""")) { m -> name(g(m, 1)).takeIf(::okName)?.let { call(Tools.CALL, "who" to it) } },
        // Torch
        Rule(r("""(?:torch|flash\s?light|light|டார்ச்|லைட்)(?:\s*(?:ஐ|லைட்|light))?\s+(on|off|ஆன்|ஆஃப்|ஆப்|anai\w*|அணை[$L]*|podu\w*|போடு[$L]*)(?:\s+$DO)?""")) { m -> call(Tools.TORCH, "on" to Regex("on|ஆன்|podu|போடு", RegexOption.IGNORE_CASE).containsMatchIn(g(m, 1))) },
        // Alarm, timer
        Rule(r("""(?:set\s+)?(?:an?\s+)?(?:alarm|அலாரம்)\s+(?:for|at)\s+(\d{1,2})(?:[:.](\d{2}))?\s*(?:o'?clock)?\s*(?:in the\s+)?(am|pm|a\.m\.?|p\.m\.?|morning|evening|afternoon|night)?(?:\s+(?:tomorrow|today|tonight))?""")) { m -> clock(g(m, 1), g(m, 2), g(m, 3))?.let { (h, mi) -> call(Tools.ALARM, "hour" to h, "minute" to mi) } },
        Rule(r("""wake me (?:up\s+)?(?:at\s+)?(\d{1,2})(?:[:.](\d{2}))?\s*(am|pm|a\.m\.?|p\.m\.?)?(?:\s+tomorrow)?""")) { m -> clock(g(m, 1), g(m, 2), g(m, 3))?.let { (h, mi) -> call(Tools.ALARM, "hour" to h, "minute" to mi) } },
        Rule(r("""$PART(\d{1,2})(?:[:.](\d{2}))?\s*(?:maniku|mani-?ku|manikku|மணிக்கு)\s+(?:alarm|அலாரம்|ezhupp?u\w*|எழுப்பு[$L]*)(?:\s+$DO)?""")) { m -> clock(g(m, 2), g(m, 3), g(m, 1))?.let { (h, mi) -> call(Tools.ALARM, "hour" to h, "minute" to mi) } },
        Rule(r("""(\d{1,3})\s*(nimish\w*|nimida\w*|min\w*|sec\w*|nodi\w*|hour\w*|mani ?nera\w*|நிமிட[$L]*|நிமிஷ[$L]*|வினாடி[$L]*|மணி\s?நேர[$L]*)\s*(?:ku|க்கு)?\s*(?:timer|டைமர்)(?:\s+$DO)?""")) { m -> val u = g(m, 2).lowercase(); val n = g(m, 1).toInt() * when { Regex("^(hour|mani|மணி)").containsMatchIn(u) -> 3600; Regex("^(sec|nodi|வினாடி)").containsMatchIn(u) -> 1; else -> 60 }; if (n in 1..86_400) call(Tools.TIMER, "seconds" to n) else null },
        // Sound on the phone
        Rule(r("""(?:phone\s+)?(?:volume|sound|சவுண்ட்|வால்யூம்|sath?tham\w*|சத்த[$L]*)(?:\s*(?:ஐ|a|ai))?\s+(?:konjam\s+|கொஞ்சம்\s+)?(up|down|full|mute|\d{1,3}|koo?t+u\w*|yeth?th?u\w*|jaa?sth?i|kammi|kora\w*|kurai\w*|கூட்டு[$L]*|ஏத்து[$L]*|அதிக[$L]*|குறை[$L]*|கம்மி[$L]*)(?:\s+$DO)?""")) { m -> val v = g(m, 1).lowercase(); call(Tools.VOLUME, "level" to when { v.toIntOrNull() != null -> v; v == "full" -> "100"; v == "mute" -> "mute"; Regex("^(down|kammi|kora|kurai|குறை|கம்மி)").containsMatchIn(v) -> "down"; else -> "up" }) },
        // Music
        Rule(r("""(?:play|put on|start)\s+(?:some\s+|the\s+|a\s+)?(?:song|songs|music)\s+(?:by|of|from|called)\s+(.{2,60})""")) { m -> call(Tools.MUSIC, "query" to g(m, 1)) },
        Rule(r("""play\s+(?!(?:the\s+)?(?:music|song|video|it|that|again|next|previous|game)$)(.{3,70}?)(?:\s+on\s+(?:spotify|youtube music|gaana|jiosaavn|wynk))?""")) { m -> if (Regex("""\b(on|in)\s+(?:the\s+|my\s+)?(tv|computer|pc|laptop|youtube|netflix|hotstar)\b|\bgame\b|\bvideo\b""", RegexOption.IGNORE_CASE).containsMatchIn(m.value)) null else call(Tools.MUSIC, "query" to g(m, 1)) },
        Rule(r("""(.{2,60}?)\s+(?:paa?tt?u|பாட்டு|பாடல்|songs?|சாங்)\s+(?:play\s+)?$DO""")) { m -> g(m, 1).takeIf { !Regex("""^(oru|ஒரு|1|nalla|next|adutha|அடுத்த)$""", RegexOption.IGNORE_CASE).matches(it) }?.let { call(Tools.MUSIC, "query" to it + " songs") } ?: if (Regex("next|adutha|அடுத்த", RegexOption.IGNORE_CASE).containsMatchIn(m.value)) call(Tools.MEDIA, "action" to "next") else null },
        Rule(r("""(?:(?:paa?tt?u|பாட்டு|music|song)[$L]*\s+)?(niruth?th?u\w*|நிறுத்து[$L]*|pause\s+pann\w*|stop\s+pann\w*)""")) { call(Tools.MEDIA, "action" to "pause") },
        // The phone's own switches
        Rule(r("""(?:turn|switch|put)\s+(on|off)\s+(?:the\s+|my\s+)?(wi-?\s?fi|bluetooth|hot\s?spot|mobile data|data|airplane mode|flight mode|aeroplane mode|location|gps|auto[- ]?rotate|dark mode|battery saver|power saving(?: mode)?|nfc|eye comfort(?: shield)?|blue light filter|night light)""")) { m -> switch(g(m, 2), g(m, 1)) },
        Rule(r("""(?:turn|switch|put)\s+(?:the\s+|my\s+)?(wi-?\s?fi|bluetooth|hot\s?spot|mobile data|data|airplane mode|flight mode|aeroplane mode|location|gps|auto[- ]?rotate|dark mode|battery saver|power saving(?: mode)?|nfc|eye comfort(?: shield)?|blue light filter|night light)\s+(on|off)""")) { m -> switch(g(m, 1), g(m, 2)) },
        Rule(r("""(wi-?\s?fi|வைஃ?பை|bluetooth|ப்ளூடூத்|புளூடூத்|hot\s?spot|ஹாட்ஸ்பாட்|mobile data|data|டேட்டா|airplane mode|flight mode|location|லொகேஷன்|dark mode|battery saver)(?:\s*ஐ|\s*யை)?\s+(on|off|ஆன்|ஆஃப்|ஆப்)(?:\s+$DO)?""")) { m -> switch(g(m, 1), if (Regex("on|ஆன்", RegexOption.IGNORE_CASE).matches(g(m, 2))) "on" else "off") },
        Rule(r("""(?:(?:put|set|keep|switch|turn|make)\s+)?(?:(?:the|my)\s+)?(?:(?:phone|mobile|it)\s+)?(?:(?:on|to|in|into)\s+)?(vibrat(?:e|ion)|silent|வைப்ரேட்|சைலன்ட்)(?:\s+mode)?(?:\s*(?:la|ல))?(?:\s+(on|off))?(?:\s+$DO)?""")) { m -> call(Tools.PHONE_SWITCH, "what" to (if (Regex("^(?:vib|வை)", RegexOption.IGNORE_CASE).containsMatchIn(g(m, 1))) "vibrate" else "silent"), "on" to !g(m, 2).equals("off", true)) },
        Rule(r("""(?:(?:put|set|switch|turn)\s+)?(?:(?:the|my)\s+)?(?:(?:phone|mobile|ringer)\s+)?(?:(?:back|on|to|in)\s+)*(?:normal|general|ring(?:er|ing)?|loud)\s+mode(?:\s+on)?|(?:turn|switch)\s+(?:the\s+)?ringer\s+(?:back\s+)?on""")) { call(Tools.PHONE_SWITCH, "what" to "silent", "on" to false) },
        Rule(r("""(?:(?:set|put|turn|change|make)\s+)?(?:the\s+|my\s+)?(?:screen\s+)?brightness\s+(?:to\s+|at\s+)?(\d{1,3})\s*(?:%|percent)?(?:\s+$DO)?""")) { m -> call(Tools.PHONE_SWITCH, "what" to "brightness", "level" to g(m, 1).toInt().coerceIn(0, 100)) },
        Rule(r("""(?:(?:turn|put|set|make|bring)\s+)?(?:the\s+|my\s+)?(?:screen\s+)?(?:brightness|வெளிச்ச[$L]*)\s+(?:to\s+|konjam\s+)?(up|down|full|max|maximum|low|minimum|koo?t+u\w*|kammi|kora\w*|kurai\w*|jaa?sth?i|கூட்டு[$L]*|குறை[$L]*)(?:\s+$DO)?|(increase|raise|decrease|reduce|lower|dim)\s+(?:the\s+|my\s+)?(?:screen(?:\s+brightness)?|brightness)|(?:make\s+)?(?:the\s+)?screen\s+(brighter|darker|dimmer)""")) { m ->
            val v = (g(m, 1) + g(m, 2) + g(m, 3)).lowercase(); val much = when (v) { "full", "max", "maximum" -> 100; "low", "minimum" -> 8; else -> null }
            if (much != null) call(Tools.PHONE_SWITCH, "what" to "brightness", "level" to much) else call(Tools.PHONE_SWITCH, "what" to "brightness", "on" to !Regex("down|decr|reduc|lower|dim|dark|kammi|kora|kurai|குறை").containsMatchIn(v)) },
        Rule(r("""(?:go|take me|get me)\s+(?:back\s+)?(?:to\s+)?(?:the\s+)?home(?:\s*screen)?""")) { call(Tools.PHONE_CONTROL, "action" to "home") },
        Rule(r("""read\s+(?:out\s+)?(?:all\s+)?(?:my|the)\s+(?:new\s+|unread\s+)?notifications|notifications?\s+(?:padi\w*|sollu\w*|படி[$L]*|சொல்லு[$L]*)""")) { call(Tools.NOTIFICATIONS) },
        Rule(r("""(?:play|put on)\s+(.{2,70}?)\s+(?:on|in)\s+(?:you\s?tube|yt)|you\s?tube\s?(?:la|ல)\s+(.{2,70}?)\s+(?:play\s+)?$DO""")) { m -> call(Tools.MUSIC, "query" to (g(m, 1) + g(m, 2)) + " on YouTube") },
        // Opening apps
        Rule(r("""(.{2,30}?)(?:\s*(?:ஐ|வை|யை|-?ai|-?a))?\s+(?:open|ஓபன்|திற[$L]*|thira\w*)(?:\s+$DO)?""")) { m -> g(m, 1).takeIf { it.split(' ').size <= 3 && !Regex("""\b(the|to|can|should|is|was|how|why|when|what|door|gate|shop)\b""", RegexOption.IGNORE_CASE).containsMatchIn(it) }?.let { call(Tools.OPEN_APP, "name" to Translit.latin(it).let { l -> known[Translit.key(l)] ?: l }) } },
        Rule(r("""(?:open|show|pull down)\s+(?:me\s+)?(?:the\s+|my\s+)?notifications?(?:\s+(?:panel|shade|bar))?""")) { call(Tools.SCREEN_ACTION, "action" to "notifications") },
        Rule(r("""(?:navigate|directions?|take me|drive|go)\s+(?:me\s+)?to\s+(.{2,60})""")) { m -> g(m, 1).takeIf { !PlainWords.site(it) && !Regex("""^(?:the\s+)?(home screen|sleep|settings|bed|next|previous|back|youtube|chat|page)\b""", RegexOption.IGNORE_CASE).containsMatchIn(it) }?.let { call(Tools.NAVIGATE, "place" to it) } },
        Rule(r("""(.{2,50}?)$TO\s+(?:vazhi|வழி|directions?|route)(?:\s+(?:kaa?tt?u\w*|காட்டு[$L]*|sollu\w*|சொல்லு[$L]*|$DO))?""")) { m -> call(Tools.NAVIGATE, "place" to g(m, 1)) },
    )

    /** How the big apps are spelt, by their sound, for names said or heard in Tamil. */
    private val known = listOf("WhatsApp", "YouTube", "Instagram", "Facebook", "Camera", "Gallery", "Chrome", "Maps", "Gmail", "Settings", "Calculator", "Phone", "Messages", "Telegram", "Spotify", "Netflix", "Amazon", "Flipkart", "Swiggy", "Zomato", "Paytm", "PhonePe", "Google Pay", "Uber", "Ola", "Rapido", "Clock", "Calendar", "Play Store", "Files", "Contacts", "Notes").associateBy { Translit.key(it.replace(" ", "")) }

    private fun switch(what: String, on: String): ToolCall {
        val w = what.lowercase().replace(Regex("""[\s-]+"""), " ")
        val n = when { Regex("wi ?fi|வை").containsMatchIn(w) -> "wifi"; Regex("blue ?tooth|ளூ").containsMatchIn(w) -> "bluetooth"; Regex("hot|ஹாட்").containsMatchIn(w) -> "hotspot"; Regex("data|டேட்டா").containsMatchIn(w) -> "mobile data"; Regex("airplane|flight|aero").containsMatchIn(w) -> "airplane mode"
            Regex("location|gps|லொ").containsMatchIn(w) -> "location"; "rotate" in w -> "auto rotate"; "dark" in w -> "dark mode"; Regex("battery|power").containsMatchIn(w) -> "battery saver"; Regex("eye|blue light|night").containsMatchIn(w) -> "eye comfort"; else -> w }
        return call(Tools.PHONE_SWITCH, "what" to n, "on" to (on.lowercase() == "on"))
    }

    private val tamilTime = r("""(?:mani|time|டைம்|மணி|நேரம்)\s+(?:enna|என்ன)(?:\s+(?:aachu|ஆச்சு|aaguthu|ஆகுது))?|(?:ippo|இப்போ|இப்ப)\s+(?:mani|time|மணி|டைம்)\s+(?:enna|என்ன)""")
    private val tamilWeather = Regex("""ma(?:zh|l)ai\s+varu\w*|veyil\s+eppadi|weather\s+(?:eppadi|epdi|enna)|வானிலை""", RegexOption.IGNORE_CASE)
    /** Questions, plans for later and long talk go to the brain. */
    private val think = Regex("""^(?:what|why|how|who|when|where|which|do|does|did|is|are|was|should|if|tell me|explain|enna|yen|eppadi|epdi|yaaru|yaar|ஏன்|எப்படி|யார்)\b|\b(?:every (?:day|morning|night|evening|week)|when (?:i|he|she|they|it)|after i|once i|unless|if (?:i|he|she|it|they))\b|தினமும்""", RegexOption.IGNORE_CASE)

    /** One order; null when it needs thought. */
    fun one(text: String): QuickCommands.Quick? {
        val raw = text.trim(); val t = digits(clean(raw))
        if (t.isEmpty() || t.length > 220) return null
        if (tamilTime.matches(t)) return QuickCommands.Quick.Time
        QuickCommands.parse(t)?.let { q ->
            // "Call Ravi and tell him" and the like are caught by the rules below, or by the brain.
            if (q !is QuickCommands.Quick.Tool || q.call.name !in setOf(Tools.CALL, Tools.OPEN_APP)) return q
            if (q.call.name == Tools.OPEN_APP) return q
        }
        if (tamilWeather.containsMatchIn(t) && t.split(' ').size <= 5) return QuickCommands.Quick.Tool(call(Tools.WEATHER))
        Days.order(t, today())?.let { (n, a) -> return QuickCommands.Quick.Tool(call(n, *a.toTypedArray())) }
        if (think.containsMatchIn(t)) return null
        for (rule in rules) rule.at.matchEntire(t)?.let { m -> rule.make(m)?.let { return QuickCommands.Quick.Tool(it) } }
        return null
    }

    /**
     * Everything asked for in one sentence, when all of it can be done right here; null otherwise.
     * [tv] is true shortly after a TV order, and [last] is that order.
     */
    fun all(text: String, tv: Boolean = false, last: TvOrder? = null): List<ToolCall>? {
        TvWords.parse(text, tv, last)?.let { return it.map(TvOrder::call) }
        val t = clean(text)
        // The words of a message can hold an "and", so a message is never cut up.
        (one(t) as? QuickCommands.Quick.Tool)?.let { return listOf(it.call) }
        if (think.containsMatchIn(t)) return null
        val parts = TvWords.split(t)
        if (parts.size !in 2..5) return null
        val out = mutableListOf<ToolCall>()
        for (p in parts) {
            val onTv = TvWords.parse(p, out.lastOrNull()?.name == Tools.TV, null)
            if (onTv != null) { out += onTv.map(TvOrder::call); continue }
            val c = (one(p) as? QuickCommands.Quick.Tool)?.call ?: (if (parts.indexOf(p) > 0) again(parts[0], p) else null) ?: return null
            if (c.name == Tools.MESSAGE) return null
            out += c
        }
        return out
    }

    /** "Turn on Bluetooth and Wi-Fi": the second part borrows the first one's verb. */
    private fun again(first: String, part: String): ToolCall? {
        // "Open Instagram and follow Ravi": the second part has a verb of its own, and isn't another app to open.
        if (PlainWords.asks(part)) return null
        val verb = Regex("""^((?:turn|switch) (?:on|off)|open|close|call)\b""", RegexOption.IGNORE_CASE).find(first)?.value ?: return null
        return (one("$verb $part") as? QuickCommands.Quick.Tool)?.call
    }
}
