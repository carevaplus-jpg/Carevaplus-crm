package com.jithish.jarvis.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.util.concurrent.TimeUnit

/*
 * 3.1.0: the business in numbers. JARVIS reads counts and totals from CarevaPlus and the Kojiba
 * shop through a door that can only read, with a key made by the owner's own sign-in. The answers
 * are put together on the phone, so no number goes to a brain, and no name or note ever leaves the
 * servers.
 */

/** A business JARVIS can read. [url] is the server the business's own app already uses. */
data class BizSite(val id: String, val name: String, val what: String, val url: String, val account: String) {
    val door get() = "$url/functions/v1/jarvis-numbers"
    companion object {
        val careva = BizSite("careva", "CarevaPlus", "Duties, patients, staff, enquiries and bills, as counts", "https://prjedhzcrrboyhewvcar.supabase.co", "your CarevaPlus office sign-in")
        val kojiba = BizSite("kojiba", "Kojiba shop", "Orders, sales, packing and stock, as counts", "https://xfunjgycpbtyxhuwwork.supabase.co", "your Auravelle Orders sign-in")
        val all = listOf(careva, kojiba)
        fun of(id: String) = all.firstOrNull { it.id == id }
    }
}

/** What went wrong, in words for the owner. */
class BizProblem(val kind: String, message: String) : Exception(message)

/** Counts and totals, day by day and as they stand now. */
data class BizNumbers(val who: String, val today: LocalDate, val at: Long, val from: LocalDate, val days: Map<LocalDate, Map<String, Double>>, val now: Map<String, Double>) {
    fun sum(k: String, a: LocalDate, b: LocalDate) = days.entries.sumOf { (d, m) -> if (d < a || d > b) 0.0 else m[k] ?: 0.0 }
    fun n(k: String) = (now[k] ?: 0.0).toLong()

    companion object {
        /** Reads the server's answer, taking only numbers from it: any text in it is left out. */
        fun parse(json: String): BizNumbers? = runCatching {
            val o = JarvisJson.parseToJsonElement(json) as JsonObject
            fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
            fun nums(e: Any?) = (e as? JsonObject).orEmpty().mapNotNull { (k, v) -> (v as? JsonPrimitive)?.takeIf { !it.isString }?.let { it.doubleOrNull ?: if (it.contentOrNull == "true") 1.0 else null }?.let { k to it } }.toMap()
            BizNumbers(s("who")!!.takeIf { it == "careva" || it == "kojiba" }!!, LocalDate.parse(s("today")), s("at")!!.toDouble().toLong(), LocalDate.parse(s("from")),
                (o["days"] as? JsonObject).orEmpty().mapNotNull { (d, m) -> runCatching { LocalDate.parse(d) }.getOrNull()?.let { it to nums(m) } }.toMap(), nums(o["now"]))
        }.getOrNull()
    }
}

/** The phone's side of the door. The password is used once, to sign in, and is not kept. */
class BizLink(private val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()) {
    private val json = "application/json".toMediaType()

    private suspend fun post(url: String, body: JsonObject, vararg head: Pair<String, String>): Pair<Int, JsonObject> = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).post(body.toString().toRequestBody(json)).apply { head.forEach { (k, v) -> header(k, v) } }.build()
        try {
            http.newCall(req).execute().use { r -> r.code to (runCatching { JarvisJson.parseToJsonElement(r.body?.string().orEmpty()) as? JsonObject }.getOrNull() ?: JsonObject(emptyMap())) }
        } catch (e: java.io.IOException) { throw BizProblem("offline", "I can't reach the server just now.") }
    }
    private fun op(o: String) = buildJsonObject { put("op", o) }
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun closed(site: BizSite) = BizProblem("closed", "The read-only door on the ${site.name} server isn't open yet.")

    /** Signs in once with the owner's own account and comes back with a key that can only read numbers. */
    suspend fun connect(site: BizSite, email: String, password: String): String {
        val (c, hello) = post(site.door, op("hello")); val anon = hello.s("anon")
        if (c == 404) throw closed(site); if (c != 200 || anon.isEmpty()) throw BizProblem("server", "The ${site.name} server didn't answer properly. Try again in a minute.")
        val (code, who) = post("${site.url}/auth/v1/token?grant_type=password", buildJsonObject { put("email", email.trim()); put("password", password) }, "apikey" to anon)
        val token = who.s("access_token")
        if (code == 429) throw BizProblem("wait", "Too many tries. Wait a few minutes, then try again.")
        if (code !in 200..299 || token.isEmpty()) throw BizProblem("signin", "That email and password didn't match ${site.account}.")
        try {
            val (k, answer) = post(site.door, op("connect"), "Authorization" to "Bearer $token", "apikey" to anon)
            if (k == 403) throw BizProblem("denied", "That account can't see the ${site.name} numbers.")
            return answer.s("key").takeIf { k == 200 && it.startsWith("jn_") } ?: throw BizProblem("server", "The ${site.name} server didn't answer properly. Try again in a minute.")
        } finally {
            // The sign-in itself was only needed for this.
            runCatching { post("${site.url}/auth/v1/logout?scope=local", JsonObject(emptyMap()), "apikey" to anon, "Authorization" to "Bearer $token") }
        }
    }

    suspend fun numbers(site: BizSite, key: String): BizNumbers = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(site.door).post(op("numbers").toString().toRequestBody(json)).header("x-jarvis-key", key).build()
        val (code, body) = try { http.newCall(req).execute().use { it.code to it.body?.string().orEmpty() } } catch (e: java.io.IOException) { throw BizProblem("offline", "I can't reach the ${site.name} server just now.") }
        when (code) {
            200 -> BizNumbers.parse(body)?.takeIf { it.who == site.id } ?: throw BizProblem("server", "The ${site.name} server sent something I couldn't read.")
            401, 403 -> throw BizProblem("denied", "My key for ${site.name} doesn't work any more. Sign in again under My business.")
            404 -> throw closed(site)
            else -> throw BizProblem("server", "The ${site.name} server has a problem just now.")
        }
    }

    /** 3.7.0: puts one new caller in the office's list. "saved", "closed" (the office hasn't let this phone), "sign in", or "later". */
    suspend fun enquiry(site: BizSite, key: String, lead: JsonObject): String {
        val (code, body) = try { post(site.door, buildJsonObject { put("op", "enquiry"); put("lead", lead) }, "x-jarvis-key" to key) } catch (e: BizProblem) { return "later" }
        // A server that hasn't been given this yet answers "Unknown op".
        return when { code == 200 && body.s("ok") == "true" -> "saved"; code == 401 -> "sign in"; code == 403 || code == 404 || code == 400 && body.s("error") == "Unknown op" -> "closed"; else -> "later" }
    }

    /** Ends the key on the server too, so an old phone can't use it. */
    suspend fun bye(site: BizSite, key: String): Boolean = runCatching { post(site.door, op("bye"), "x-jarvis-key" to key).first == 200 }.getOrDefault(false)
}

/** What the owner wants to know: whose numbers, which one, and for when. */
data class BizAsk(val who: Set<String>, val what: String, val from: LocalDate?, val to: LocalDate?, val span: String)

object BizWords {
    private val I = RegexOption.IGNORE_CASE
    private const val L = """\p{L}\p{M}"""
    private fun w(p: String) = Regex("""(?<![$L])(?:$p)(?![$L])""", I)

    private val careva = w("""careva(?:\s?plus|\+)?|keva plus|care ?wa|கேர்வா\S*|கெரவா\S*|கேரவா\S*""")
    private val kojiba = w("""ko[jz]iba|kojiva|auravelle|soap (?:shop|orders?|sales?|business|stock)|soaps?|கோஜிபா\S*|சோப்[$L]*""")
    private val other = w("""amazon|flipkart|meesho|swiggy|zomato|blinkit|zepto|dunzo|instamart|ajio|myntra|food|pizza|uber|ola|cab|train|flight|jarvis|phone|whatsapp|electricity|eb|gas|water|school|exam|cricket|share|market|gold""")
    private val asks = w("""how (?:many|much|is|are|was|were|did|about|'s)|how's|what(?:'s| is| are| was| were)?|any|is there|are there|did (?:i|we|any)|do (?:i|we) have|have (?:i|we)|show(?: me)?|tell me|give me|check|status|update|report|count|total|numbers?|summary|today'?s|yesterday'?s|tomorrow'?s|this (?:week|month)'?s|who(?:'s| is)|when|evlo|evvalavu|yevlo|ethana|ethanai|eththanai|enna|eppadi|epdi|irukk?a|iruk?ku|vandh?u?(?:dha|cha|irukka)|sollu|எவ்வளவு|எவ்ளோ|எத்தனை|என்ன|எப்படி|இருக்கா|இருக்கு|வந்துச்சா|வந்ததா|சொல்லு""")

    private val duties = w("""dut(?:y|ies)|visits?|shifts?|டியூட்டி\S*|ட்யூட்டி\S*|விசிட்\S*""")
    private val patients = w("""patients|patient (?:count|list|numbers?)|நோயாளி\S*|பேஷண்ட்\S*|பேசன்ட்\S*""")
    private val staff = w("""staffs?|nurses?|care ?givers?|carers?|attenders?|ஸ்டாஃப்\S*|ஸ்டாப்\S*|நர்ஸ்\S*|ஊழியர்\S*""")
    private val leads = w("""enquir(?:y|ies)|inquir(?:y|ies)|leads?|என்கொயரி\S*|விசாரணை\S*|லீட்\S*""")
    private val calls = w("""call ?backs?|follow[- ]?ups?""")
    private val bills = w("""bills?|invoices?|dues?|outstanding|owes?|unpaid|pending payments?|payments? pending|பில்\S*|பாக்கி\S*|baakk?i""")
    private val orders = w("""orders?|ஆர்டர்\S*""")
    private val sales = w("""sales?|sell|sold|selling|revenue|turnover|earn(?:ed|ings?)?|income|collection|சேல்ஸ்\S*|விற்பனை\S*|viyabaram|வியாபாரம்\S*|வருமானம்\S*""")
    private val pack = w("""pack(?:ing|ed)?|பேக்\S*""")
    private val ship = w("""ship(?:ped|ping|ment)?|courier|dispatch(?:ed)?|sent out|டெலிவரி\S*|deliver(?:y|ed|ies)?""")
    private val pay = w("""paid|payments?|unpaid|பேமெண்ட்\S*""")
    private val stock = w("""stock|bars? left|soaps? left|inventory|ஸ்டாக்\S*""")
    private val money = w("""how much|evlo|evvalavu|yevlo|எவ்வளவு|எவ்ளோ|amount|rupees|₹""")
    private val whole = w("""(?:my |our |the )?business(?:es)?|company|companies|பிசினஸ்\S*|தொழில்\S*|thozhil|kadai|கடை\S*""")
    private val act = w("""order (?:me|a|an|some|the|food|from|for|\d+)|place (?:an?|the) order|pay (?:the|my|a|this)|call(?! ?backs?)|message|remind|open|send|write|make|create|add|cancel|bill payment|set|book|play|turn|text|email""")

    /** The question, when it's about the business; null for everything else. [ready] are the ones connected. */
    fun parse(text: String, today: LocalDate, ready: Set<String> = emptySet()): BizAsk? {
        val t = Orders.clean(text).trimEnd('?', '.', '!', ' '); if (t.length !in 4..160) return null
        val c = careva.containsMatchIn(t); val k = kojiba.containsMatchIn(t); val named = c || k
        if (other.containsMatchIn(t) || act.containsMatchIn(t)) return null
        if (!asks.containsMatchIn(t) && !(named && t.split(' ').size <= 5)) return null
        val cw = when { duties.containsMatchIn(t) -> "duties"; calls.containsMatchIn(t) -> "calls"; leads.containsMatchIn(t) -> "leads"; patients.containsMatchIn(t) -> "patients"; staff.containsMatchIn(t) -> "staff"; bills.containsMatchIn(t) -> "bills"; else -> null }
        val kw = when { stock.containsMatchIn(t) -> "stock"; pack.containsMatchIn(t) -> "pack"; ship.containsMatchIn(t) && (k || orders.containsMatchIn(t)) -> "ship"
            orders.containsMatchIn(t) && pay.containsMatchIn(t) -> "pay"; sales.containsMatchIn(t) || k && money.containsMatchIn(t) && !orders.containsMatchIn(t) -> "sales"; orders.containsMatchIn(t) -> "orders"; else -> null }
        val biz = whole.containsMatchIn(t)
        val who: Set<String>; val what: String
        when {
            k && !c -> { who = setOf("kojiba"); what = kw ?: if (pay.containsMatchIn(t)) "pay" else "all" }
            c && !k -> { who = setOf("careva"); what = cw ?: if (sales.containsMatchIn(t) || pay.containsMatchIn(t) || money.containsMatchIn(t)) "bills" else "all" }
            c || biz && cw == null && kw == null -> { who = setOf("careva", "kojiba"); what = "all" }
            // Words both could mean are only taken for the business once it's connected.
            cw != null && kw == null -> { if ("careva" !in ready && cw !in setOf("duties")) return null; if (cw in setOf("calls", "bills") && "careva" !in ready) return null; who = setOf("careva"); what = cw }
            kw != null -> { if ("kojiba" !in ready) return null; if (kw == "sales" && "careva" in ready && !Regex("order|soap", I).containsMatchIn(t)) { who = setOf("careva", "kojiba"); what = "sales" } else { who = setOf("kojiba"); what = kw } }
            else -> return null
        }
        val (a, b, s) = span(t, today)
        return BizAsk(who, what, a, b, s)
    }

    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val dated = Regex("""(?<!\d)(\d{1,2})(?:st|nd|rd|th)?\s+(?:of\s+)?(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*|(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\s+(\d{1,2})(?!\d)""", I)

    /** The days meant, and how to say them: today, yesterday, this week... Empty when they gave no time. */
    fun span(t: String, today: LocalDate): Triple<LocalDate?, LocalDate?, String> {
        val mon = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)); val first = today.withDayOfMonth(1)
        dated.find(t)?.let { m -> val d = (m.groupValues[1] + m.groupValues[4]).toInt(); val mo = months.indexOf((m.groupValues[2] + m.groupValues[3]).lowercase()) + 1
            runCatching { LocalDate.of(today.year, mo, d) }.getOrNull()?.let { x -> val y = if (x.isAfter(today.plusDays(40))) x.minusYears(1) else x; return Triple(y, y, "date") } }
        Regex("""(?:last|past|previous)\s+(\d{1,2})\s+days|kadaisi\s+(\d{1,2})\s+naal|கடைசி\s+(\d{1,2})\s+நா\S*""", I).find(t)?.let { m -> val n = m.groupValues.drop(1).first { it.isNotEmpty() }.toLong().coerceIn(1, 60); return Triple(today.minusDays(n - 1), today, "days:$n") }
        fun has(p: String) = Regex(p, I).containsMatchIn(t)
        return when {
            has("""day before yesterday|mundha ?naal|முந்தா\s?நா\S*|muntha ?neth\w*""") -> Triple(today.minusDays(2), today.minusDays(2), "date")
            has("""yesterday|neth+u|naeth?thu|nethikku|நேற்று|நேத்து|நேத்தைக்கு""") -> Triple(today.minusDays(1), today.minusDays(1), "yesterday")
            has("""tomorrow|naal?aikk?u|naalai|நாளை\S*""") -> Triple(today.plusDays(1), today.plusDays(1), "tomorrow")
            has("""(?:last|previous|pona|போன|கடந்த)\s*(?:week|vaaram|varam|வார\S*)""") -> Triple(mon.minusDays(7), mon.minusDays(1), "last week")
            has("""(?:next|adutha|அடுத்த)\s*(?:week|vaaram|varam|வார\S*)""") -> Triple(mon.plusDays(7), mon.plusDays(13), "next week")
            has("""(?:this|indha|intha|இந்த)\s*(?:week|vaaram|varam|வார\S*)|\bweekly\b""") -> Triple(mon, mon.plusDays(6), "this week")
            has("""(?:last|previous|pona|போன|கடந்த)\s*(?:month|maasam|masam|maadham|மாச\S*|மாத\S*)""") -> Triple(first.minusMonths(1), first.minusDays(1), "last month")
            has("""(?:this|indha|intha|இந்த)\s*(?:month|maasam|masam|maadham|மாச\S*|மாத\S*)|\bmonthly\b""") -> Triple(first, first.plusMonths(1).minusDays(1), "this month")
            has("""today|tonight|inn?aikk?u|innikk?i|இன்று|இன்னைக்கு|இன்றைய|இன்னிக்கு|now\b|right now|ippo\w*|இப்போ\S*|இப்ப""") -> Triple(today, today, "today")
            has("""so far|overall|in all|in total|all time|till now|until now|altogether|ever\b|idhuvaraikkum|இதுவரை\S*|மொத்த\S*|motha\w*""") -> Triple(null, null, "all")
            else -> Triple(null, null, "")
        }
    }
}

/** The answers, put together on the phone. */
object BizTalk {
    private val day = DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH); private val name = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
    private val clock = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

    /** ₹1,23,456: the way it's written in India. */
    fun rupees(v: Double): String { val n = Math.round(v); val s = Math.abs(n).toString(); val r = if (s.length <= 3) s else s.dropLast(3).reversed().chunked(2).joinToString(",").reversed() + "," + s.takeLast(3); return (if (n < 0) "-" else "") + "₹" + r }

    private fun count(n: Long, one: String, many: String = one + "s") = (if (n == 0L) "no" else "$n") + " " + if (n == 1L) one else many
    private fun List<String>.and() = if (size < 2) joinToString("") else dropLast(1).joinToString(", ") + " and " + last()
    private fun String.cap() = replaceFirstChar(Char::uppercase)

    private fun span(a: BizAsk, today: LocalDate, ta: Boolean): String = when {
        a.span == "date" -> a.from!!.let { d -> if (ta) "${d.dayOfMonth}/${d.monthValue} அன்று" else "on ${d.format(day)}" }
        a.span.startsWith("days:") -> a.span.drop(5).let { if (ta) "கடந்த $it நாட்களில்" else "in the last $it days" }
        ta -> mapOf("today" to "இன்று", "yesterday" to "நேற்று", "tomorrow" to "நாளை", "this week" to "இந்த வாரம்", "last week" to "போன வாரம்", "next week" to "அடுத்த வாரம்", "this month" to "இந்த மாதம்", "last month" to "போன மாதம்", "all" to "இதுவரை")[a.span] ?: "இன்று"
        a.span == "all" -> "so far"; else -> a.span
    }

    /** Before this day there's nothing to go by. */
    private fun early(a: BizAsk, n: BizNumbers) = a.from != null && a.from < n.from

    fun answer(a: BizAsk, got: Map<String, BizNumbers>, ta: Boolean = false): String {
        val parts = a.who.mapNotNull { got[it] }.map { n -> val s = if (n.who == "careva") careva(a, n, ta) else kojiba(a, n, ta); if (a.who.size > 1) (if (n.who == "careva") "CarevaPlus: " else if (ta) "Kojiba: " else "Kojiba: ") + s else s }
        return parts.joinToString(" ").trim()
    }

    /** When the numbers are from earlier, because the server can't be reached. */
    fun aged(at: Long, zone: java.time.ZoneId, ta: Boolean = false): String { val t = java.time.Instant.ofEpochMilli(at).atZone(zone); val s = (if (t.toLocalDate() == LocalDate.now(zone)) "" else t.format(day) + ", ") + t.format(clock); return if (ta) "(இது $s நிலவரம்; சர்வரை இப்போது அடைய முடியவில்லை.)" else "That's from $s; I can't reach the server just now." }

    private fun careva(a0: BizAsk, n: BizNumbers, ta: Boolean): String {
        val t = n.today; val a = if (a0.span.isEmpty()) a0.copy(from = t, to = t, span = "today") else a0; val sp = span(a, t, ta)
        val from = a.from ?: n.from; val to = a.to ?: t
        fun s(k: String) = n.sum(k, from, to).toLong()
        val old = if (early(a, n)) (if (ta) " ${n.from.dayOfMonth}/${n.from.monthValue}-க்கு முன் உள்ளவை என்னிடம் இல்லை." else " I only have days from ${n.from.format(day)}.") else ""
        return when (a.what) {
            "duties" -> {
                val d = s("duties"); val live = s("live"); val done = s("done"); val plan = s("planned"); val stuck = n.n("stillLive")
                val note = if (stuck > 0 && a.span == "today") (if (ta) " பழைய $stuck டியூட்டி இன்னும் நடப்பதாகக் காட்டுகிறது; யாரோ முடிக்க மறந்திருக்கலாம்." else " ${if (stuck == 1L) "One older duty still shows" else "$stuck older duties still show"} as running, so someone may have forgotten to end ${if (stuck == 1L) "it" else "them"}.") else ""
                if (d == 0L) { val next = n.days.filter { (x, m) -> x > maxOf(t, to) && (m["duties"] ?: 0.0) > 0 }.keys.minOrNull()
                    (if (ta) "$sp டியூட்டி எதுவும் இல்லை." else "No duties $sp.") + (next?.takeIf { a.to == null || a.to >= t }?.let { if (ta) " அடுத்தது ${it.dayOfMonth}/${it.monthValue}." else " The next one is on ${it.format(name)}, ${it.format(day)}." } ?: "") + note + old
                } else if (ta) "$sp $d டியூட்டி: " + listOfNotNull(if (live > 0) "$live நடக்கிறது" else null, if (done > 0) "$done முடிந்தது" else null, if (plan > 0) "$plan இன்னும் தொடங்கவில்லை" else null).joinToString(", ") + "." + note + old
                else { val bits = listOfNotNull(if (live > 0) "$live running" else null, if (done > 0) "$done done" else null, if (plan > 0) "$plan ${if (to < t) "never started" else "still to start"}" else null)
                    "${count(d, "duty", "duties").cap()} $sp" + (if (bits.isEmpty()) "" else if (bits.size == 1 && (live == d || done == d || plan == d)) ", " + (if (d == 1L) "" else "all ") + bits[0].substringAfter(' ') else ": " + bits.and()) + "." + note + old }
            }
            "patients" -> if (ta) "இப்போது ${n.n("patients")} நோயாளிகள் பராமரிப்பில் உள்ளனர்; மொத்தம் ${n.n("patientsAll")}." else "${count(n.n("patients"), "patient").cap()} in care now, out of ${n.n("patientsAll")} on the list."
            "staff" -> if (ta) "மொத்தம் ${n.n("staff")} ஊழியர்கள்: ${n.n("staffOn")} டியூட்டியில், ${n.n("staffFree")} ஓய்வில்" + (if (n.n("staffLeave") > 0) ", ${n.n("staffLeave")} விடுப்பில்" else "") + "."
                else "${n.n("staffOn")} of ${count(n.n("staff"), "caregiver")} on duty now, ${n.n("staffFree")} free" + (if (n.n("staffLeave") > 0) " and ${n.n("staffLeave")} on leave" else "") + "."
            "leads" -> if (a0.span.isEmpty() || a.span == "all") (if (ta) "மொத்தம் ${n.n("enquiries")} என்கொயரி: ${n.n("enquiriesNew")} புதியவை, ${n.n("enquiriesWon")} வெற்றி." else "${count(n.n("enquiries"), "enquiry", "enquiries").cap()} in all: ${n.n("enquiriesNew")} still new, ${n.n("enquiriesWon")} won" + (if (n.n("enquiriesLost") > 0) ", ${n.n("enquiriesLost")} lost" else "") + "." + s("enquiries").let { if (it > 0) " $it came today." else " None came today." })
                else (if (ta) "$sp ${s("enquiries")} என்கொயரி வந்தது." else "${count(s("enquiries"), "enquiry", "enquiries").cap()} $sp") + (if (ta) "" else before(a, n, "enquiries") + ".") + old
            "calls" -> if (ta) "${n.n("callBacks")} பேரைத் திரும்ப அழைக்க வேண்டும்." else if (n.n("callBacks") == 0L) "No call-backs are due today. An enquiry only counts here once it has a follow-up date." else "${count(n.n("callBacks"), "enquiry", "enquiries").cap()} to call back by today."
            "bills", "sales" -> {
                val due = n.n("billsDue"); val late = n.n("billsLate"); val paid = n.sum("paid", from, to); val timed = a0.span.isNotEmpty() || a.what == "sales"
                val got = if (timed) (if (ta) "$sp ${rupees(if (a.span == "all") n.sum("paid", n.from, t) else paid)} வந்துள்ளது. " else "${rupees(paid)} came in from bills ${if (a.span == "all") "since ${n.from.format(day)}" else sp}. ") else ""
                got + if (due == 0L) (if (ta) "பாக்கி எதுவும் இல்லை." else "No bills are waiting.") else if (ta) "$due பில் பாக்கி, ${rupees(n.now["dueTotal"] ?: 0.0)}" + (if (late > 0) "; அதில் $late தாமதம்" else "") + "." else "${count(due, "bill").cap()} waiting for payment, ${rupees(n.now["dueTotal"] ?: 0.0)} in all" + (if (late > 0) ", ${if (late == due) "all" else "$late"} past the due date" else "") + "."
            }
            else -> {
                val d = n.sum("duties", t, t).toLong(); val live = n.sum("live", t, t).toLong(); val e = n.sum("enquiries", t, t).toLong()
                if (ta) "இன்று $d டியூட்டி, ${n.n("patients")} நோயாளிகள், ${n.n("staffOn")}/${n.n("staff")} ஊழியர்கள் டியூட்டியில், $e புதிய என்கொயரி, ${n.n("billsDue")} பில் பாக்கி ${rupees(n.now["dueTotal"] ?: 0.0)}."
                else "${count(d, "duty", "duties")} today${if (live > 0) " ($live running)" else ""}, ${count(n.n("patients"), "patient")} in care, ${n.n("staffOn")} of ${n.n("staff")} caregivers on duty and ${count(e, "new enquiry", "new enquiries")}. ".cap() + if (n.n("billsDue") > 0) "${count(n.n("billsDue"), "bill").cap()} waiting, ${rupees(n.now["dueTotal"] ?: 0.0)}." else "No bills are waiting."
            }
        }
    }

    /** ", up from 3 last week", when there's a whole earlier stretch to hold it against. */
    private fun before(a: BizAsk, n: BizNumbers, k: String, money: Boolean = false): String {
        val (x, y, w) = when (a.span) { "today" -> Triple(n.today.minusDays(1), n.today.minusDays(1), "yesterday"); "last week" -> Triple(a.from!!.minusDays(7), a.from.minusDays(1), "the week before"); "this month" -> Triple(a.from!!.minusMonths(1), a.from.minusDays(1), "in all of last month"); "this week" -> Triple(a.from!!.minusDays(7), a.from.minusDays(1), "in all of last week"); else -> return "" }
        if (x < n.from) return ""
        val v = n.sum(k, x, y); return ", against ${if (money) rupees(v) else v.toLong().toString()} $w"
    }

    private fun kojiba(a0: BizAsk, n: BizNumbers, ta: Boolean): String {
        val t = n.today; val a = if (a0.span.isEmpty() && a0.what in setOf("orders", "sales")) a0.copy(from = t, to = t, span = "today") else a0; val sp = span(a, t, ta)
        val all = a.span == "all"; val from = a.from ?: n.from; val to = a.to ?: t
        fun s(k: String) = if (all) n.now[k] ?: 0.0 else n.sum(k, from, to)
        val old = if (early(a, n)) (if (ta) " ${n.from.dayOfMonth}/${n.from.monthValue}-க்கு முன் உள்ளவை என்னிடம் இல்லை." else " I only have days from ${n.from.format(day)}.") else ""
        val pack = n.n("toPack")
        return when (a.what) {
            "orders", "sales" -> {
                val o = s("orders").toLong(); val more = if (a.span == "today" && pack > 0) (if (ta) " $pack ஆர்டர் பேக் செய்ய வேண்டும்." else " ${count(pack, "order").cap()} ${if (pack == 1L) "is" else "are"} waiting to be packed.") else ""
                if (o == 0L) (if (ta) "$sp ஆர்டர் எதுவும் இல்லை." else "No orders $sp" + before(a, n, "orders") + ".") + more + old
                else if (ta) "$sp $o ஆர்டர், ${rupees(s("sales"))}." + more + old
                else if (a.what == "sales") "${rupees(s("sales"))} $sp from ${count(o, "order")}, ${count(s("bars").toLong(), "bar")}" + before(a, n, "sales", true) + "." + old
                else "${count(o, "order").cap()} $sp, ${rupees(s("sales"))} in all" + before(a, n, "orders") + "." + more + old
            }
            "pack" -> if (ta) (if (pack == 0L) "பேக் செய்ய எதுவும் இல்லை." else "$pack ஆர்டர் பேக் செய்ய வேண்டும்.") else if (pack == 0L) "Nothing is waiting to be packed." else "${count(pack, "order").cap()} to pack."
            "ship" -> if (ta) "${n.n("toShip")} அனுப்ப வேண்டும், ${n.n("shipped")} வழியில், ${n.n("delivered")} டெலிவரி ஆனது." else "${count(n.n("toShip"), "packed order").cap()} to send out, ${n.n("shipped")} on the way and ${n.n("delivered")} delivered."
            "pay" -> { val p = n.n("toPay"); val c = n.n("claimed"); if (p == 0L) (if (ta) "பணம் வர வேண்டிய ஆர்டர் இல்லை." else "No orders are waiting for payment.") else if (ta) "$p ஆர்டருக்கு பணம் இன்னும் உறுதியாகவில்லை, ${rupees(n.now["toPayTotal"] ?: 0.0)}." else "${count(p, "UPI order").cap()} still to be checked for payment, ${rupees(n.now["toPayTotal"] ?: 0.0)}" + (if (c > 0) "; $c ${if (c == 1L) "buyer says" else "buyers say"} they've paid" else "") + "." }
            "stock" -> n.now["stock"]?.let { b -> if (ta) "${b.toLong()} சோப் ஸ்டாக்கில் உள்ளது." + (if (n.n("low") > 0) " குறைவாக உள்ளது." else "") else "${count(b.toLong(), "bar").cap()} left in stock" + (if (n.n("low") > 0) ", which is low" else "") + "." } ?: if (ta) "ஸ்டாக் எண்ணிக்கை இன்னும் Orders app-ல் பதிவு செய்யப்படவில்லை." else "The stock count hasn't been set in the Orders app yet, so I can't say."
            else -> { val o = n.sum("orders", t, t).toLong()
                if (ta) "இன்று $o ஆர்டர், இதுவரை ${n.n("orders")} ஆர்டர், ${rupees(n.now["sales"] ?: 0.0)}. $pack பேக் செய்ய வேண்டும்."
                else "${count(o, "order")} today and ${n.n("orders")} so far, worth ${rupees(n.now["sales"] ?: 0.0)}. ".cap() + if (pack > 0) "${count(pack, "order").cap()} to pack." else "Nothing is waiting to be packed." }
        }
    }

    val HUSH get() = Jarvis.HUSH
    fun notYet(site: BizSite, ta: Boolean = false) = if (ta) "${site.name} இன்னும் இணைக்கப்படவில்லை. My business பக்கத்தில் ஒருமுறை உள்நுழையுங்கள்." else "${site.name} isn't connected yet. Sign in once under My business and I'll have the numbers."
    fun locked(ta: Boolean = false) = if (ta) "பிசினஸ் விவரங்களுக்கு போனை அன்லாக் செய்யுங்கள்." else "Unlock your phone and ask me again; I don't give business numbers on a locked phone."
}
