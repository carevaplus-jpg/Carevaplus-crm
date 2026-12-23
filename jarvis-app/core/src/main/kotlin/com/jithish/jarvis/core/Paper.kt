package com.jithish.jarvis.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** 2.0.0: something JARVIS does by itself at a set time, again and again. */
data class DailyRoutine(val id: Long, val hour: Int, val minute: Int, val days: Set<Int>, val ask: String, val on: Boolean = true) {
    /** The next time it runs, after [from]. */
    fun next(from: ZonedDateTime): ZonedDateTime {
        var t = from.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        while (!t.isAfter(from) || (days.isNotEmpty() && t.dayOfWeek.value !in days)) t = t.plusDays(1).withHour(hour).withMinute(minute)
        return t
    }

    val clock: String get() = LocalTime.of(hour, minute).format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))
    val when_: String get() = when {
        days.isEmpty() || days.size == 7 -> "Every day"
        days == setOf(1, 2, 3, 4, 5) -> "Weekdays"
        days == setOf(6, 7) -> "Weekends"
        else -> days.sorted().joinToString(", ") { DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, Locale.ENGLISH) }
    }
}

object DailyRoutines {
    private val every = Regex("""\b(?:every\s?day|daily|each\s+day|every\s+(?:single\s+)?(?:morning|evening|night|afternoon|weekday|weekend|mon\w*|tue\w*|wed\w*|thu\w*|fri\w*|sat\w*|sun\w*)s?|on\s+(?:weekdays|weekends|mondays|tuesdays|wednesdays|thursdays|fridays|saturdays|sundays)|தினமும்|தினம்)\b|தினமும்|தினம்""", RegexOption.IGNORE_CASE)
    private val dayWord = Regex("""\b(mon|tue|wed|thu|fri|sat|sun)[a-z]*\b""", RegexOption.IGNORE_CASE)
    private val time = Regex("""(?:\bat\s+|\bby\s+)?\b(\d{1,2})(?:[:.](\d{2}))?\s*(am|pm|a\.m\.?|p\.m\.?|o'?clock)?(?=[\s,.]|$)""", RegexOption.IGNORE_CASE)

    /** "every morning at 8, tell me the weather and my day" → a routine; null when it isn't one or has no time. */
    fun parse(text: String, id: Long): DailyRoutine? {
        val t = text.trim().replace(Regex("""^(?:hey\s+)?jarvis[,\s]+""", RegexOption.IGNORE_CASE), "")
        val e = every.find(t) ?: return null
        // The time stands next to "every ..." or after "at"; other numbers ("tell me 3 jokes") are left alone.
        val m = time.findAll(t).firstOrNull { x -> x.value.trim().startsWith("at", true) || x.value.trim().startsWith("by", true) || x.groupValues[2].isNotEmpty() || x.groupValues[3].isNotEmpty() } ?: return null
        var h = m.groupValues[1].toInt(); val min = m.groupValues[2].toIntOrNull() ?: 0; val ap = m.groupValues[3].lowercase().replace(".", "")
        if (h !in 0..23 || min !in 0..59) return null
        val late = Regex("""evening|night|afternoon""", RegexOption.IGNORE_CASE).containsMatchIn(t)
        if (ap == "pm" && h < 12) h += 12 else if (ap == "am" && h == 12) h = 0 else if (ap !in setOf("am", "pm") && late && h in 1..11) h += 12
        val days = when {
            Regex("""\bweekdays?\b""", RegexOption.IGNORE_CASE).containsMatchIn(e.value) -> setOf(1, 2, 3, 4, 5)
            Regex("""\bweekends?\b""", RegexOption.IGNORE_CASE).containsMatchIn(e.value) -> setOf(6, 7)
            else -> { val from = e.range.first; val to = minOf(t.length, maxOf(e.range.last, m.range.first) + 1)
                if (from < to) dayWord.findAll(t.substring(from, to)).map { listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun").indexOf(it.groupValues[1].lowercase()) + 1 }.toSet() else emptySet() }
        }
        val rest = t.removeRange(minOf(e.range.first, m.range.first), maxOf(e.range.last, m.range.last) + 1).trim().trim(',', '.', ':', ';').trim()
            .replace(Regex("""^(?:and|then|please|to|,)\s+""", RegexOption.IGNORE_CASE), "").trim()
        return if (rest.length < 3) null else DailyRoutine(id, h, min, days, rest.replaceFirstChar { it.uppercase() })
    }

    fun toJson(list: List<DailyRoutine>): String = buildJsonArray { list.forEach { r -> add(buildJsonObject { put("id", r.id); put("h", r.hour); put("m", r.minute); put("d", r.days.sorted().joinToString("")); put("ask", r.ask); put("on", r.on) }) } }.toString()
    fun fromJson(s: String?): List<DailyRoutine> = runCatching {
        (JarvisJson.parseToJsonElement(s ?: return emptyList()) as JsonArray).map { (it as JsonObject).let { o ->
            DailyRoutine(o.str("id")!!.toLong(), o.str("h")!!.toInt(), o.str("m")!!.toInt(), o.str("d").orEmpty().map { c -> c - '0' }.toSet(), o.str("ask").orEmpty(), o.str("on") != "false") } }
    }.getOrDefault(emptyList())
}

/** 2.0.0: a document JARVIS writes as a PDF: a letter, or a quotation or invoice with a table whose sums are worked out here, not by the brain. */
data class Paper(
    val kind: String, val title: String, val to: String, val from: String, val body: List<String>, val rows: List<Row>, val currency: String,
    val taxPercent: BigDecimal, val discount: BigDecimal, val closing: String, val date: String, val number: String,
) {
    data class Row(val name: String, val qty: BigDecimal, val price: BigDecimal) { val total: BigDecimal get() = qty.multiply(price).setScale(2, RoundingMode.HALF_UP) }

    val subtotal: BigDecimal get() = rows.fold(BigDecimal.ZERO) { a, r -> a + r.total }.setScale(2, RoundingMode.HALF_UP)
    val afterDiscount: BigDecimal get() = (subtotal - discount).max(BigDecimal.ZERO)
    val tax: BigDecimal get() = afterDiscount.multiply(taxPercent).divide(BigDecimal(100), 2, RoundingMode.HALF_UP)
    val total: BigDecimal get() = (afterDiscount + tax).setScale(2, RoundingMode.HALF_UP)

    fun money(v: BigDecimal): String {
        val plain = v.setScale(2, RoundingMode.HALF_UP).abs(); val whole = plain.toBigInteger().toString(); val cents = plain.remainder(BigDecimal.ONE).movePointRight(2).toInt()
        // Rupees are grouped the Indian way: 12,34,567.
        val grouped = if (currency == "₹" && whole.length > 3) whole.dropLast(3).reversed().chunked(2).joinToString(",").reversed() + "," + whole.takeLast(3) else whole.reversed().chunked(3).joinToString(",").reversed()
        return (if (v.signum() < 0) "-" else "") + currency + grouped + if (cents == 0) "" else ".%02d".format(cents)
    }

    val fileName: String get() = (title.ifBlank { kind }).replace(Regex("""[^\p{L}\p{M}\p{N} _-]"""), " ").replace(Regex("""\s+"""), " ").trim().take(60).ifBlank { "JARVIS document" }

    companion object {
        private fun num(s: String?): BigDecimal? = s?.replace(Regex("""[^\d.\-]"""), "")?.trim('.')?.toBigDecimalOrNull()

        /** Rows written one to a line as "name | quantity | price"; quantity may be left out. */
        fun rows(text: String): List<Row> = text.split('\n', ';').mapNotNull { line ->
            val p = line.split('|').map { it.trim() }.filter { it.isNotEmpty() }
            when { p.size >= 3 -> { val q = num(p[1]); val c = num(p[2]); if (q == null || c == null) null else Row(p[0], q, c) }
                p.size == 2 -> num(p[1])?.let { Row(p[0], BigDecimal.ONE, it) }
                else -> null }
        }

        fun of(call: ToolCall, from: String, now: ZonedDateTime): Paper {
            val rows = rows(call.str("items").orEmpty()); val kind = call.str("kind").orEmpty().ifBlank { if (rows.isEmpty()) "Letter" else "Quotation" }.replaceFirstChar { it.uppercase() }
            val cur = call.str("currency").orEmpty().trim().let { when (it.uppercase()) { "", "INR", "RS", "RS.", "₹" -> "₹"; "USD", "$" -> "$"; "EUR", "€" -> "€"; "GBP", "£" -> "£"; else -> "$it " } }
            return Paper(kind, call.str("title").orEmpty().ifBlank { kind }, call.str("to").orEmpty().trim(), call.str("from").orEmpty().ifBlank { from }.trim(),
                call.str("text").orEmpty().replace("\r", "").split(Regex("""\n\s*\n|\n""")).map { it.trim() }.filter { it.isNotEmpty() }, rows, cur,
                (num(call.str("tax_percent")) ?: BigDecimal.ZERO).max(BigDecimal.ZERO), (num(call.str("discount")) ?: BigDecimal.ZERO).max(BigDecimal.ZERO),
                call.str("closing").orEmpty().trim(), DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH).format(now), call.str("number").orEmpty().trim())
        }
    }
}
