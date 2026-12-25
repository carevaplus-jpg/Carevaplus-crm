package com.jithish.jarvis.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/*
 * 3.0.0: getting to know the owner. JARVIS picks up what they say about themselves and how they
 * like things, on the phone, and shows it all on one page where they can change or delete it.
 * It keeps facts, not judgements, and leaves health, money, faith and politics alone.
 */

/** One thing learnt: either about the owner or about a person in their life. */
sealed class Learnt {
    data class About(val text: String, val kind: String, val subject: String = "") : Learnt()
    data class Person(val name: String, val relation: String, val birthday: String = "") : Learnt()
    data class Name(val name: String) : Learnt()
}

object Learn {
    internal val private = Regex("""\b(?:sick|ill|illness|disease|cancer|diabet\w*|pregnan\w*|depress\w*|anxiety|therap\w*|doctor|hospital|medicine|tablet|surgery|hiv|salary|loan|debt|emi|bank|money|rupees|lakhs?|crores?|income|tax|god|temple|church|mosque|hindu|muslim|christian|caste|religio\w*|party|vote|election|bjp|dmk|admk|congress|police|court|divorce|sex\w*|gay|lesbian|affair|drunk|drink(?:ing)?|alcohol|suicid\w*|die|kill)\b|மருத்துவ|நோய்|சம்பளம்|கடன்|சாதி|மதம்|கட்சி""", RegexOption.IGNORE_CASE)
    private const val REL = """wife|husband|mother|mom|mum|father|dad|sister|brother|son|daughter|friend|best friend|boss|manager|uncle|aunt|grandmother|grandfather|cousin|partner|colleague|neighbou?r|teacher|driver|girlfriend|boyfriend|amma|appa|akka|anna|thambi|thangai|thangachi|paati|thaatha|chithi|chithappa|mama|athai"""
    private val I = RegexOption.IGNORE_CASE
    private const val N = """[A-Z\u0B80-\u0BFF][\p{L}\p{M}]{1,20}(?: [A-Z\u0B80-\u0BFF][\p{L}\p{M}]{1,20})?"""

    private val name = Regex("""\b(?:my name is|call me|[Ee]n peru|[Ee]n peyar|என் பெயர்)\s+($N)""")
    private val relIs = Regex("""\b(?:[Mm]y|[Ee]n|என்)\s+((?i:$REL))(?:'s name)?(?:\s+(?:peru|peyar|name))?\s*(?:is|,)?\s+($N)(?!\s+(?:is|was))""")
    private val isRel = Regex("""\b($N) is my\s+((?i:$REL))\b""")
    private val bday = Regex("""\b(?:[Mm]y\s+(?:((?i:$REL))(?:'s)?\s+)?|($N)'s\s+)birthday\s+is\s+(?:on\s+)?([\p{L}\d ]{3,20})""")
    private val fav = Regex("""\bmy favou?rite\s+([\p{L} ]{2,24}?)\s+is\s+([\p{L}\p{N}' ]{2,40})""", I)
    private val like = Regex("""^(?:jarvis,?\s+)?(?:you know,?\s+|well,?\s+|see,?\s+)?i\s+(?:really\s+|just\s+|absolutely\s+|so\s+)?(like|love|enjoy|prefer|hate|dislike|don't like|do not like|can't stand)\s+(?!to know\b|it\b|that\b|this\b|you\b|when you\b|how\b|the way\b)([\p{L}\p{N}' ,&-]{3,60})""", I)
    private val live = Regex("""\b[Ii](?:'m| am)?\s+(live|living|stay|staying|from|based)\s+(?:in|at)?\s*($N)""")
    private val work = Regex("""\bi\s+(?:work|am working)\s+(as|at|for|in)\s+(?:an?\s+|the\s+)?([\p{L}\p{N}&' ]{2,40})""", I)
    private val run = Regex("""\bi\s+(run|own|manage)\s+(?:an?\s+|the\s+)?([\p{L}\p{N}&' ]{3,40})""", I)
    private val usual = Regex("""\bi\s+(?:usually|always|normally|generally)\s+([\p{L}\p{N}:.' ]{5,70})|\bevery (?:morning|evening|night|day|weekday|sunday|saturday)\s+i\s+([\p{L}\p{N}:.' ]{4,60})""", I)
    private val never = Regex("""\bi\s+never\s+([\p{L}\p{N}' ]{4,60})""", I)
    private val tamilLike = Regex("""(?:enakku|enaku|எனக்கு)\s+(.{2,40}?)\s+(?:(?:romba|ரொம்ப)\s+)?(pidi(?:k|kk)um|pidikathu|pidikkaadhu|pudi(?:k|kk)um|pudikathu|pudikkathu|பிடிக்கும்|பிடிக்காது|புடிக்கும்|புடிக்காது)""", I)
    private val way = Regex("""^(?:jarvis,?\s+)?(?:please\s+)?(?:from now on|from today|next time|in future|always|never again|remember to always|don't ever|stop)\b[, ]*(.{4,120})$""", I)
    private val stopWord = Regex("""^(?:jarvis,?\s+)?(?:please\s+)?stop\s+(?:the|playing|it|that|this|now|music|listening|talking|recording|timer|alarm|navigation)\b|^(?:jarvis,?\s+)?stop[.! ]*$""", I)
    private val say = Regex("""\b(?:say|call|calling|speak|speaking|talk|answer|reply|use|using|tell|ask|asking|read|send|message|be|sound|open|play|keep|give|remind)\w*\b""", I)

    /** What the owner's sentence says about them. Questions, orders and private matters give nothing. */
    fun from(text: String): List<Learnt> {
        val t = text.trim().trimEnd('.', '!')
        if (t.length !in 6..240 || t.endsWith("?")) return emptyList()
        val out = mutableListOf<Learnt>()
        way.find(t)?.takeIf { !stopWord.containsMatchIn(t) && say.containsMatchIn(it.groupValues[1]) }?.let { out += Learnt.About(t.replaceFirst(Regex("^(?:jarvis,?\\s+)?(?:please\\s+)?", I), "").replaceFirstChar(Char::uppercase), "way") }
        if (private.containsMatchIn(t)) return out
        name.find(t)?.let { val n = it.groupValues[1]; if (n.lowercase() !in notNames) out += Learnt.Name(n) }
        relIs.find(t)?.let { m -> if (m.groupValues[2].split(' ').first().lowercase() !in notNames) out += Learnt.Person(m.groupValues[2], m.groupValues[1].lowercase()) }
        isRel.find(t)?.let { m -> if (m.groupValues[1].lowercase() !in notNames) out += Learnt.Person(m.groupValues[1], m.groupValues[2].lowercase()) }
        bday.find(t)?.let { m -> val d = LifeMemory.normalizeBirthday(m.groupValues[3]); if (d.isNotBlank()) { val who = m.groupValues[2].ifBlank { m.groupValues[1] }; if (who.isBlank()) out += Learnt.About("Birthday: ${m.groupValues[3].trim()}", "about", "birthday") else out += Learnt.Person(who.replaceFirstChar(Char::uppercase), if (m.groupValues[2].isBlank()) who else "", d) } }
        fav.find(t)?.let { m -> out += Learnt.About("Favourite ${m.groupValues[1].trim().lowercase()}: ${cut(m.groupValues[2])}", "like", "fav:" + m.groupValues[1].trim().lowercase()) }
        like.find(t)?.let { m -> val v = m.groupValues[1].lowercase(); val no = v in setOf("hate", "dislike", "don't like", "do not like", "can't stand"); val what = cut(m.groupValues[2]); if (what.length > 2) out += Learnt.About((if (no) "Doesn't like " else if (v == "prefer") "Prefers " else "Likes ") + what, "like", "like:" + Tokens.of(what).take(3).joinToString(" ")) }
        tamilLike.find(t)?.let { m -> val no = Regex("(?:kathu|kaadhu|காது)$", I).containsMatchIn(m.groupValues[2]); out += Learnt.About((if (no) "Doesn't like " else "Likes ") + m.groupValues[1].trim(), "like", "like:" + Tokens.of(m.groupValues[1]).take(3).joinToString(" ")) }
        live.find(t)?.let { m -> out += if (m.groupValues[1] == "from") Learnt.About("From ${m.groupValues[2]}", "about", "from") else Learnt.About("Lives in ${m.groupValues[2]}", "about", "lives") }
        work.find(t)?.let { m -> out += Learnt.About("Works ${m.groupValues[1].lowercase()} ${cut(m.groupValues[2])}", "about", "work:" + m.groupValues[1].lowercase()) }
        run.find(t)?.let { m -> out += Learnt.About("${m.groupValues[1].lowercase().replaceFirstChar(Char::uppercase)}s ${cut(m.groupValues[2])}", "about") }
        usual.find(t)?.let { m -> out += Learnt.About("Usually " + cut(m.groupValues[1].ifBlank { m.groupValues[2] }), "habit") }
        never.find(t)?.let { m -> out += Learnt.About("Never " + cut(m.groupValues[1]), "habit") }
        return out.distinct()
    }

    private val notNames = setOf("sir", "boss", "back", "later", "when", "if", "a", "the", "not", "now", "tomorrow", "please", "in", "at", "is", "was", "calling", "coming", "here", "waiting", "asking", "jarvis", "master")
    private fun cut(s: String) = s.split(Regex("""\s+(?:but|and then|because|so|though|when|if|which)\s+|[.,;]""")).first().trim()

    /** The owner asks for shorter or longer answers in passing; twice in a week makes it a habit of JARVIS's. */
    fun length(text: String): Int = when {
        Regex("""^\W*(?:too long|shorter|short(?:er)? (?:please|answer)|make it short|in short|briefly|summar\w+ it|get to the point|surukkama\w*|சுருக்கமா\S*)\b""", I).containsMatchIn(text) || Regex("""\b(?:too long|too much detail|just the answer)\b""", I).containsMatchIn(text) && text.length < 60 -> -1
        Regex("""^\W*(?:more detail\w*|in detail|explain more|tell me more|elaborate|longer|go deeper|virivaa\w*|விரிவா\S*)\b""", I).containsMatchIn(text) -> 1
        else -> 0
    }
}

/** Learning from a whole talk, with the brain that has already heard it. Off when the owner says so. */
object Distil {
    fun system(known: List<String>) = """You keep a short profile of the owner of a phone, for their own assistant. From what the OWNER said below, list new lasting facts that would help the assistant next time: what they like, how they want things done, their work and projects, their routines, people they named and who those are.
Rules: only what the owner said or clearly showed about themselves, never what the assistant said or guessed. Nothing about health, money, debts, religion, caste, politics, sex, crime or other people's private matters. No judgements of character or mood. No one-off things (today's errand, a single question). Skip what is already known. At most 5; an empty list is a good answer.
Known already: ${known.takeLast(40).joinToString("; ").ifBlank { "nothing" }}
Answer with only JSON: [{"kind":"way|like|about|habit","text":"short fact, under 12 words, without the owner's name"}]"""

    fun talk(e: List<Episode>) = e.takeLast(24).joinToString("\n") { "OWNER: ${it.user.take(220)}\nASSISTANT: ${it.reply.take(80)}" }

    fun parse(raw: String): List<Learnt.About> {
        val t = ThinkFilter.strip(raw); val a = t.indexOf('['); val b = t.lastIndexOf(']'); if (a < 0 || b <= a) return emptyList()
        val list = runCatching { JarvisJson.parseToJsonElement(t.substring(a, b + 1)) as? JsonArray }.getOrNull().orEmpty()
        return list.mapNotNull { o -> (o as? JsonObject)?.let { val text = (it["text"] as? JsonPrimitive)?.contentOrNull?.trim()?.trimEnd('.').orEmpty(); val kind = (it["kind"] as? JsonPrimitive)?.contentOrNull; if (text.length !in 4..120 || !clean(text)) null else Learnt.About(text.replaceFirstChar(Char::uppercase), if (kind in setOf("way", "like", "about", "habit")) kind!! else "fact") } }.take(5)
    }

    private val never = Regex("""\b(?:sick|illness|disease|cancer|diabet\w*|pregnan\w*|depress\w*|anxi\w*|hospital|salary|loan|debt|income|religio\w*|hindu|muslim|christian|caste|politic\w*|vote\w*|divorce\w*|sex\w*|arrest\w*|lazy|angry|rude|insecure|stressed|lonely|password|otp)\b""", RegexOption.IGNORE_CASE)
    fun clean(s: String) = !never.containsMatchIn(s) && PrivacyFilter().reason(s) == null
}

/** What JARVIS can say about the owner from what really happened: counts and times, no opinions. */
object Insight {
    data class Line(val title: String, val text: String)

    fun of(memory: MemoryStore, life: LifeMemory, now: ZonedDateTime): List<Line> {
        val z: ZoneId = now.zone; val out = mutableListOf<Line>()
        val hits = life.data.habits.filter { now.toInstant().toEpochMilli() - it.at < 30L * 24 * 3600_000 }
        fun top(prefix: String, n: Int = 3) = hits.filter { it.key.startsWith(prefix) }.groupBy { it.key }.values.sortedByDescending { it.size }.take(n)
        fun named(l: List<HabitHit>, drop: String) = l.last().label.removePrefix(drop).trim() + if (l.size > 1) " (${l.size} times)" else ""
        val people = hits.filter { it.key.startsWith("call:") || it.key.startsWith("msg:") }.groupBy { it.key.substringAfter(':') }.values.sortedByDescending { it.size }.take(3)
        if (people.isNotEmpty()) out += Line("Who you reach most", people.joinToString(", ") { l -> l.last().label.substringAfter(' ') + if (l.size > 1) " (${l.size} times)" else "" } + ".")
        top("open:").takeIf { it.isNotEmpty() }?.let { out += Line("Apps you open through me", it.joinToString(", ") { l -> named(l, "open ") } + ".") }
        top("music:").takeIf { it.isNotEmpty() }?.let { out += Line("What you play", it.joinToString(", ") { l -> named(l, "play ") } + ".") }
        top("tv:").takeIf { it.isNotEmpty() }?.let { out += Line("On the TV", it.joinToString(", ") { l -> l.last().label.removePrefix("open ").removeSuffix(" on the TV") + if (l.size > 1) " (${l.size} times)" else "" } + ".") }
        val talk = life.data.episodes.map { Instant.ofEpochMilli(it.at).atZone(z) } + hits.map { Instant.ofEpochMilli(it.at).atZone(z) }
        if (talk.size >= 10) {
            val busy = talk.groupingBy { it.hour }.eachCount().maxByOrNull { it.value }!!; val day = talk.groupingBy { it.dayOfWeek }.eachCount().maxByOrNull { it.value }!!
            out += Line("When you talk to me", "Most around ${LifeMemory.hourWords(busy.key)}, and ${day.key.name.lowercase().replaceFirstChar(Char::uppercase)} is your busiest day with me.")
        }
        val modes = life.data.episodes.takeLast(80).groupingBy { Mix.mode(it.user) }.eachCount(); val total = modes.values.sum()
        if (total >= 10) out += Line("How you talk", modes.entries.sortedByDescending { it.value }.joinToString(", ") { (m, n) -> (when (m) { TalkMode.English -> "English"; TalkMode.Tamil -> "Tamil"; TalkMode.Tanglish -> "Tamil and English mixed" }) + " ${n * 100 / total}%" } + ".")
        life.habits().take(4).takeIf { it.isNotEmpty() }?.let { h -> out += Line("Your routines", h.joinToString(", ") { "${it.label} around ${LifeMemory.hourWords(it.hour)}${if (it.weekdaysOnly) " on weekdays" else ""}" } + ".") }
        return out
    }

    /** For "what do you know about me" and "analyse me". */
    fun spoken(memory: MemoryStore, life: LifeMemory, now: ZonedDateTime): String {
        val facts = memory.all; val lines = of(memory, life, now)
        if (facts.isEmpty() && lines.isEmpty() && life.people.isEmpty()) return "I don't know much about you yet. Talk to me, and tell me who and what matters to you. I'll remember it on this phone only."
        return buildString {
            appendLine("What I know about the owner. Tell them the most telling five or six things in your own words, as facts with their numbers, no judgements, and say the rest is on the page \"What I know about you\".")
            facts.takeLast(25).forEach { appendLine("- ${it.text}${if (it.source == "noticed") " (I noticed this, not sure)" else ""}") }
            life.people.sortedByDescending { it.mentions }.take(8).forEach { appendLine("- Person: ${LifeMemory.describe(it)}") }
            lines.forEach { appendLine("- ${it.title}: ${it.text}") }
        }.trim()
    }

    val asks = Regex("""^(?:hey\s+)?(?:jarvis[,\s]+)?(?:(?:what|how much|how well)\s+do\s+you\s+know\s+about\s+me|(?:please\s+)?anal[yi][sz]e\s+me|tell\s+me\s+about\s+(?:myself|me)|who\s+am\s+i|what\s+have\s+you\s+learn(?:t|ed)\s+about\s+me|enna\s+pathi\s+(?:enna\s+)?theriyum|என்னை?ப்?\s*பத்தி\s+(?:என்ன\s+)?தெரியும்)[\s?.!]*$""", RegexOption.IGNORE_CASE)

    /** The same, said by the phone itself when no brain can be reached. */
    fun plain(memory: MemoryStore, life: LifeMemory, now: ZonedDateTime, address: String): String {
        val bits = memory.all.sortedByDescending { it.source == "told" }.take(4).map { it.text.replaceFirstChar(Char::lowercase) }; val lines = of(memory, life, now)
        val p = life.people.sortedByDescending { it.mentions }.take(3).map { it.name + if (it.relation.isNotBlank()) ", your ${it.relation}" else "" }
        if (bits.isEmpty() && lines.isEmpty() && p.isEmpty()) return "Not much yet, $address. Talk to me, and I'll remember what matters to you, on this phone only."
        return listOfNotNull(bits.takeIf { it.isNotEmpty() }?.let { "Here's what I have, $address: ${it.joinToString("; ")}." }, p.takeIf { it.isNotEmpty() }?.let { "The people I know of: ${it.joinToString("; ")}." }, lines.take(3).joinToString(" ") { "${it.title}: ${it.text}" }.ifBlank { null }, "It's all on the page \"What I know about you\", where you can change it.").joinToString(" ")
    }
}

/** "Turn off the TV in 20 minutes", "10 maniku light off pannu": an order kept for later. */
object Later {
    private val inTa = Regex("""(\d{1,3})\s*(?:nimish\w*|nimida\w*|minutes?|mins?|நிமிட[\p{L}\p{M}]*|நிமிஷ[\p{L}\p{M}]*)\s*(?:la|le|kalichu|kazhichu|kazhithu|aprom|கழித்து|கழிச்சு|ல)""", RegexOption.IGNORE_CASE)
    private val atTa = Regex("""(?:(kaalai\w*|saayang?\w*|maalai|raath?i?ri|night|evening|morning|காலை|மாலை|இரவு|ராத்திரி)\s+)?(\d{1,2})(?:[:.](\d{2}))?\s*(?:maniku|manikku|mani-?ku|மணிக்கு)""", RegexOption.IGNORE_CASE)
    private val inEn = Regex("""\b(?:in|after)\s+(\d+|an?|one|two|three|five|ten|fifteen|twenty|thirty|half an)\s*(minutes?|mins?|hours?|hrs?)\b""", RegexOption.IGNORE_CASE)
    private val atEn = Regex("""\b(?:at|by)\s+(\d{1,2})(?:[:.](\d{2}))?\s*(am|pm|a\.m\.?|p\.m\.?|o'?clock)?(?:\s+(tomorrow|tonight|today|in the (?:morning|evening)|at night))?""", RegexOption.IGNORE_CASE)
    private val own = Regex("""\b(?:remind|alarm|timer|wake me|meeting|event|appointment|calendar|book|every|daily|for (?:tomorrow|today|tonight)|note)\b|அலாரம்|நினைவூட்டு|டைமர்|தினமும்""", RegexOption.IGNORE_CASE)

    private val words = Regex("""^(?:please\s+)?(?:reply|respond|answer|write back)\s+(?:to\s+)?\S+.*\b(?:i|i'll|i'm|we|we'll|you|he|she|they|it|yes|no|ok|okay|sure|come|see|meet|say|saying)\b.*\b(?:at|by|in|after)\s+\w+""", RegexOption.IGNORE_CASE)

    /** When, and what to do then; null when it isn't an order for later. */
    fun parse(text: String, now: ZonedDateTime, known: (String) -> Boolean = { false }): Pair<ZonedDateTime, String>? {
        val t = Orders.clean(text)
        if (t.length > 160 || t.endsWith("?") || Regex("""^(?:what|who|when|where|why|how|which|is|are|will|does|do|did|enna|என்ன)\b""", RegexOption.IGNORE_CASE).containsMatchIn(t)) return null
        val (at, rest) = whenIn(t, now) ?: return null
        val ask = rest.replace(Regex("""\b(?:tomorrow|tonight|today)\b""", RegexOption.IGNORE_CASE), " ").replace(Regex("""\s+"""), " ").trim().trim(',', '.').trim()
        if (ask.length < 4 || !at.isAfter(now)) return null
        // The name of a job they showed counts whatever words it has in it.
        if (known(ask)) return at to ask.replaceFirstChar(Char::uppercase)
        if (own.containsMatchIn(t)) return null
        // It has to be something to do, and the words of a message stay in the message: "reply to Ravi I will come at 6" goes now.
        if (words.containsMatchIn(t)) return null
        if (Orders.all(ask) == null && !Wants.done(ask)) return null
        (Orders.one(ask) as? QuickCommands.Quick.Tool)?.let { if (it.call.name == Tools.MESSAGE && !Regex("""^\s*(?:at|in|after|by)\b""", RegexOption.IGNORE_CASE).containsMatchIn(t)) return null }
        return at to ask.replaceFirstChar(Char::uppercase)
    }

    private fun whenIn(t: String, now: ZonedDateTime): Pair<ZonedDateTime, String>? {
        inTa.find(t)?.let { return now.plusMinutes(it.groupValues[1].toLong()).withNano(0) to t.removeRange(it.range) }
        atTa.find(t)?.let { m -> val h = m.groupValues[2].toInt(); val late = Regex("saay|maalai|raath|night|evening|மாலை|இரவு|ராத்", RegexOption.IGNORE_CASE).containsMatchIn(m.groupValues[1]); val s = "at $h" + (m.groupValues[3].ifBlank { null }?.let { ":$it" } ?: "") + (if (late && h < 12) " pm" else if (m.groupValues[1].isNotBlank() && !late) " am" else ""); return Reminders.whenFrom(s, null, now)?.let { it to t.removeRange(m.range) } }
        inEn.find(t)?.let { m -> return Reminders.whenFrom(m.value.replace(Regex("^after", RegexOption.IGNORE_CASE), "in"), null, now)?.let { it to t.removeRange(m.range) } }
        atEn.find(t)?.let { m -> val part = m.groupValues[4].lowercase(); val h = m.groupValues[1].toInt()
            val s = m.value.replace(Regex("o'?clock", RegexOption.IGNORE_CASE), "") + (if (m.groupValues[3].isBlank() || "clock" in m.groupValues[3]) (if (Regex("night|evening").containsMatchIn(part) && h < 12) " pm" else if ("morning" in part) " am" else "") else "")
            return Reminders.whenFrom(s.replace(Regex("""^(at|by)\s+(\d{1,2}(?:[:.]\d{2})?)\s+.*?(am|pm)$""", RegexOption.IGNORE_CASE), "at $2 $3") + (if ("tomorrow" in t.lowercase()) " tomorrow" else ""), null, now)?.let { it to t.removeRange(m.range) } }
        return null
    }
}
