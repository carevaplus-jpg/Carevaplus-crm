package com.jithish.jarvis.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/*
 * 3.1.0: learning from being put right. "No, I meant Ravi Shankar" does the job again the right
 * way and is kept, so next time it goes right at once. Only the owner's own voice or typing can
 * teach JARVIS; nothing it reads can. Everything learnt is on one page, to change or delete.
 */

/**
 * One thing the owner put right.
 * name: when they say [from] in a [slot] (who, app, place, music), they mean [to].
 * words: when they say the whole of [from], they want the order [to].
 */
@Serializable
data class Lesson(val id: Long, val kind: String, val from: String, val to: String, val at: Long, val slot: String = "", val used: Int = 0) {
    fun line(): String = if (kind == "words") "\u201C$from\u201D means: $to" else "\u201C$from\u201D means $to" + when (slot) { "app" -> ", the app"; "place" -> ", the place"; "music" -> ", when you want music"; else -> "" }
}

class LessonBook(initial: List<Lesson> = emptyList(), private val now: () -> Long = System::currentTimeMillis) {
    private val list = initial.toMutableList()
    val all: List<Lesson> get() = list.toList()

    /** Keeps a lesson. A newer one about the same words takes the older one's place; the opposite one goes. Null when it teaches nothing. */
    fun add(kind: String, from: String, to: String, slot: String = ""): Lesson? {
        val f = tidy(from); val t = tidy(to)
        if (f.isEmpty() || t.isEmpty() || f.length > 160 || t.length > 240 || sound(f) == sound(t)) return null
        if (kind == "words" && !canStandFor(f)) return null
        // "Raj means Ravi" after "Ravi means Raj": they've changed it back.
        val back = list.removeAll { it.kind == kind && it.slot == slot && sound(it.from) == sound(t) && sound(it.to) == sound(f) }
        list.removeAll { it.kind == kind && it.slot == slot && sound(it.from) == sound(f) }
        if (back && kind == "name") return null
        val l = Lesson((list.maxOfOrNull { it.id } ?: 0) + 1, kind, f, t, now(), slot)
        list += l
        while (list.size > MAX) list.removeAt(0)
        return l
    }

    fun remove(id: Long) = list.removeAll { it.id == id }
    fun edit(id: Long, to: String): Boolean { val i = list.indexOfFirst { it.id == id }; val t = tidy(to); if (i < 0 || t.isEmpty() || t.length > 240) return false; list[i] = list[i].copy(to = t, at = now()); return true }
    fun used(id: Long) { val i = list.indexOfFirst { it.id == id }; if (i >= 0) list[i] = list[i].copy(used = list[i].used + 1) }
    fun clear() = list.clear()

    /** The order the owner taught for exactly these words. */
    fun order(text: String): Lesson? { val s = sound(text); return if (s.isEmpty()) null else list.lastOrNull { it.kind == "words" && sound(it.from) == s } }

    /** The same act with the name they really mean in it. */
    fun mend(call: ToolCall): Pair<ToolCall, Lesson>? {
        val (key, slot) = Slots.of(call) ?: return null
        val said = call.str(key)?.trim().orEmpty(); if (said.isEmpty()) return null
        val l = list.lastOrNull { it.kind == "name" && it.slot == slot && sound(it.from) == sound(said) } ?: return null
        return Slots.with(call, key, l.to) to l
    }

    /** For the brain: how the owner uses names, when the question has one of them. */
    fun promptFor(question: String): String {
        val keys = Translit.keys(question)
        return list.filter { it.kind == "name" && Translit.keys(it.from).any { k -> k in keys } }.takeLast(6).joinToString("\n") { "- When the owner says \"${it.from}\", they mean ${it.to}." }
    }

    fun toJson(): String = JarvisJson.encodeToString(ListSerializer(Lesson.serializer()), list)

    companion object {
        const val MAX = 300
        fun fromJson(json: String?, now: () -> Long = System::currentTimeMillis) = LessonBook(runCatching { JarvisJson.decodeFromString(ListSerializer(Lesson.serializer()), json ?: "[]") }.getOrDefault(emptyList()), now)
        private fun tidy(s: String) = s.trim().trim('"', '\u201C', '\u201D', '\'', ',', '.', '!').replace(Regex("""\s+"""), " ").trim()
        private val small = setOf("the", "a", "an", "my", "to", "for")

        /** How a sentence sounds, so another spelling or script still finds it. */
        fun sound(text: String): String = Orders.clean(text).split(Regex("""[^\p{L}\p{M}\p{N}]+""")).filter { it.isNotBlank() && it.lowercase() !in small }.joinToString(" ") { w -> if (w.all(Char::isDigit)) w else Translit.key(w).ifEmpty { Translit.latin(w).lowercase() } }

        /** "Yes", "stop" and "go back" keep their own meaning whatever happens. */
        fun canStandFor(from: String): Boolean = sound(from).length >= 2 && Reflex.parse(from) == null && !Own.saysYes(from) && !Regex("""^(?:no|nope|yes|ok(?:ay)?|sure|thanks?|thank you|hello|hi|hey|jarvis|illa|aama|seri|இல்லை?|ஆமா|சரி)$""", RegexOption.IGNORE_CASE).matches(Orders.clean(from).ifBlank { from.trim() })
    }
}

/** The part of an act that is a name the owner can put right. */
object Slots {
    fun of(call: ToolCall): Pair<String, String>? = when (call.name) {
        Tools.CALL -> "who" to "who"
        Tools.MESSAGE -> "to" to "who"
        Tools.OPEN_APP -> "name" to "app"
        Tools.NAVIGATE -> "place" to "place"
        Tools.MUSIC -> "query" to "music"
        Tools.TV -> if (call.str("action") == "open_app") "value" to "app" else null
        else -> null
    }

    fun with(call: ToolCall, key: String, value: String): ToolCall {
        val o = call.args().toMutableMap(); o[key] = JsonPrimitive(value)
        return call.copy(arguments = JsonObject(o).toString())
    }
}

/** What the owner's sentence says went wrong. */
sealed class Fix {
    /** They said what's right. [sure] when the words can't mean anything else ("I meant", "wrong"). */
    data class Right(val right: String, val wrong: String = "", val sure: Boolean = true) : Fix()
    /** How to do such things from now on. */
    data class Rule(val text: String) : Fix()
    /** "When I say X, do Y": works any time, not only after a mistake. */
    data class When(val said: String, val doThis: String) : Fix()
    /** Only that it was wrong. */
    data object Wrong : Fix()
}

object Corrections {
    private val I = RegexOption.IGNORE_CASE
    private const val HEY = """^(?:hey\s+)?(?:jarvis[,\s]+)?(?:please\s+)?"""
    private const val NO = """(?:(?:no+|nope|nah|hey|illa+i?|இல்லை?|ille|aiyo|ஐயோ|ayyo|oh)[,.!\s]+(?:(?:da|di|pa|bro|sir|டா|பா)[,.!\s]+)?)"""
    private const val NU = """\s*-?\s*(?:nnu|nu|ன்னு|னு|என்று|என)"""
    private const val VERB = """(?:open|turn|switch|play|call|send|set|put|start|stop|show|tell|message|go|take|reply|mute|unmute|close|launch|text|run|read|make|find|search|lock|whatsapp|record|remind|do)"""

    private val whenSay = Regex("""$HEY(?:when(?:ever)?|if|every time)\s+i\s+(?:say|ask for|tell you|ask you)\s+(?:["“'](.{2,80}?)["”'],?|(.{2,80}?)(?:,|(?=\s+(?:i mean|it means|that means|you should|you must|you have to|please|just|then)\b)))\s*(?:(?:i mean|it means|that means|you should|you must|you have to|please|just|then|do this)[,:]?\s+)*(.{2,200})$""", I)
    private val whenVerb = Regex("""$HEY(?:when(?:ever)?|if|every time)\s+i\s+say\s+(.{2,60}?)\s+($VERB\b.{2,200})$""", I)
    private val whenTamil = Regex("""$HEY(?:naan\s+|நான்\s+)?["“']?(.{2,80}?)["”']?$NU\s+(?:sonna+l?|sonnaa|சொன்னா(?:ல்)?|kettaa?|கேட்டா(?:ல்)?)[, ]+(.{2,200})$""", I)

    private val rule = Regex("""$HEY$NO*(?:(?:next time|from now on|in future|from next time)\b.{4,}|you should(?:n['’]t| not)?\s+(?:have|always|never)\b.{3,}|you (?:must|need to|have to) always\b.{3,}|(?:don['’]t|do not|never)\s+.{3,80}\s+(?:again|like that|next time|anymore)|(?:adutha|aduththa)\s+(?:thadavai?|murai|vaatti)\b.{3,}|ini(?:mel|me|mae)\b.{3,}|(?:அடுத்த\s+(?:தடவை?|முறை|வாட்டி)|இனிமேல்?|இனி)\s*.{3,})$""", I)

    private val bad = """(?:that(?:['’]?s| is| was)\s+(?:wrong|not right|not it|incorrect|a mistake|not what i (?:said|meant|asked(?: for)?|wanted))|(?:you(?:['’]re| are)|you got (?:it|that)|you did (?:it|that))\s+wrong|wrong(?:\s+(?:one|person|app|number|song|place|contact|guy|channel))?|not (?:that|this)(?:\s+(?:one|person|app|song))?|incorrect|that(?:['’]s| is)? not (?:the one|right)|thapp?u|தப்பு|(?:adhu|athu|idhu|அது|இது)\s+(?:illa+i?|இல்லை?|thapp?u|தப்பு))"""
    private const val MEANT = """(?:i\s+(?:actually\s+|really\s+)?(?:said|meant|mean|asked(?:\s+(?:you\s+)?(?:for|to))?|wanted(?:\s+you\s+to)?|told you(?:\s+to)?)(?:\s+that)?|it(?:['’]s| is| should be)|naan\s+sonnadhu|naan\s+sonnathu|நான்\s+சொன்னது|make it)"""
    private val wrongThen = Regex("""$HEY$NO*$bad[,.!:;\s]*(?:(?:da|di|pa|டா)[,.!\s]+)?(?:$MEANT[,:]?\s+)?(.*)$""", I)
    private val meant = Regex("""$HEY$NO*(?:i\s+(?:actually\s+|really\s+)?(?:said|meant|mean|asked(?:\s+(?:you\s+)?(?:for|to))|wanted\s+you\s+to|told you\s+to)|naan\s+sonn(?:adhu|athu)|நான்\s+சொன்னது)[,:]?\s+(?!that\b.{0,3}$)(.{2,})$""", I)
    private val notBut = Regex("""$HEY$NO*not\s+(.{1,60}?)(?:[,;]\s*(?:but\s+)?|\s+but\s+)(.{2,})$""", I)
    private val tamilNot = Regex("""$HEY$NO?(.{2,50}?)(?:$NU)?\s+(?:illa+i?|இல்லை?|alla|அல்ல)[,. ]+(?:(?:da|di|pa|டா)[, ]+)?(.{2,}?)(?:$NU)?(?:\s+(?:dhaan|thaan|than|தான்))?(?:\s+(?:sonnen|சொன்னேன்))?$""", I)
    private val tamilSaid = Regex("""$HEY$NO*(?:naan\s+|நான்\s+)?(.{2,}?)$NU\s+(?:dhaa?n\s+|thaa?n\s+|தான்\s+)?(?:sonn?en|சொன்னேன்|kett?en|கேட்டேன்)$""", I)
    private val soft = Regex("""$HEY$NO+(.{2,})$""", I)
    private val tailNot = Regex("""^(.{2,}?)[,;]?\s+not\s+(.{1,60})$""", I)
    private val polite = Regex("""^(?:thanks?|thank you|need|problem|worries|it['’]?s (?:ok|fine)|leave it|don['’]t|not now|later|later on|that['’]s all|that['’]s fine|nothing|venaam?|vendaam?|வேண்டாம்|வேணாம்|paravaa?yill?a|பரவாயில்ல.*|thanks.*|i (?:don['’]t|do not|didn['’]t|am|was|can|have|think|will|just)\b.*)$""", I)

    /** Works at any time: "when I say good night, turn off the TV". */
    fun whenISay(text: String): Fix.When? {
        val t = text.trim().trimEnd('.', '!'); if (t.length !in 8..300 || t.endsWith("?")) return null
        val m = whenSay.find(t); val (a, b) = when {
            m != null -> (m.groupValues[1] + m.groupValues[2]) to m.groupValues[3]
            else -> (whenVerb.find(t) ?: whenTamil.find(t))?.let { it.groupValues[1] to it.groupValues[2] } ?: return null
        }
        val said = a.trim().trim(',', '"').trim(); val what = b.trim().replace(Regex("""^i mean\s+""", I), "").trim()
        return if (said.isBlank() || what.length < 2) null else Fix.When(said, what)
    }

    /** What the sentence puts right, said straight after JARVIS did or answered something. */
    fun read(text: String): Fix? {
        val t = text.trim().trimEnd('.', '!').replace(Regex("""\s+"""), " ")
        if (t.length !in 2..300 || t.endsWith("?")) return null
        whenISay(t)?.let { return it }
        if (rule.matches(t)) return Fix.Rule(t.replace(Regex("""$HEY$NO*""", I), "").trim())
        fun right(s: String, wrong: String = "", sure: Boolean = true): Fix? {
            var r = s.trim().trim(',', '.', '"', '\u201C', '\u201D').trim(); var w = wrong.trim()
            if (w.isEmpty()) tailNot.matchEntire(r)?.let { m -> r = m.groupValues[1].trim(); w = m.groupValues[2].trim() }
            return if (r.isEmpty()) Fix.Wrong else Fix.Right(r, w, sure)
        }
        notBut.find(t)?.takeIf { !Regex("""^(?:now|yet|today|bad|really|sure)$""", I).matches(it.groupValues[1].trim()) }?.let { m ->
            if (!Regex("""^(?:that|this|it)(?: one)?$""", I).matches(m.groupValues[1].trim())) return right(m.groupValues[2], m.groupValues[1]) }
        wrongThen.find(t)?.let { m -> return right(m.groupValues[1]) }
        tamilSaid.find(t)?.let { m -> tamilNot.find(m.groupValues[1])?.let { n -> return right(n.groupValues[2], n.groupValues[1]) }; return right(m.groupValues[1]) }
        meant.find(t)?.let { m -> return right(m.groupValues[1]) }
        soft.find(t)?.let { m ->
            val rest = m.groupValues[1].trim()
            if (polite.matches(rest)) return null
            tamilNot.find(rest)?.let { n -> return right(n.groupValues[2], n.groupValues[1]) }
            return right(rest, sure = false)
        }
        tamilNot.find(t)?.takeIf { it.groupValues[1].split(' ').size <= 4 }?.let { n -> return right(n.groupValues[2], n.groupValues[1], sure = false) }
        return null
    }
}

/** What was asked and done just before, so a correction has something to correct. */
data class LastTurn(val said: String, val calls: List<ToolCall>, val reply: String, val failed: Boolean = false, /** The phone understood it by itself, without a brain. */ val clear: Boolean = false, val at: Long = 0)

/** The right way to do it, and what to keep from it. */
data class Mended(val calls: List<ToolCall>? = null, val order: String = "", val kind: String = "", val from: String = "", val to: String = "", val slot: String = "", /** Kept only for now, and why. */ val note: String = "")

object Mend {
    private fun one(call: String) = (Orders.one(call) as? QuickCommands.Quick.Tool)?.call
    private val number = Regex("""\d{1,2}(?:[:.]\d{2})?\s*(?:am|pm|o'?clock)?""", RegexOption.IGNORE_CASE)

    /**
     * Works out the right act on the phone itself, when it can. [someone] says whether a name is really in
     * the contacts, so calling the right Raj once doesn't make every Ravi a Raj.
     */
    fun of(fix: Fix.Right, last: LastTurn, tv: TvOrder? = null, someone: (String) -> Boolean = { false }): Mended? {
        val r = fix.right.trim(); val was = last.calls.singleOrNull()
        Orders.all(r, tv != null, tv)?.let { calls ->
            val now = calls.singleOrNull()
            if (was != null && now != null && was.name == now.name) {
                val a = Slots.of(was); val b = Slots.of(now)
                if (a != null && b != null) return named(listOf(now), saidName(last, was, a.first), now.str(b.first).orEmpty(), a.second, someone)
                return Mended(calls)
            }
            return words(last, r, Mended(calls, r))
        }
        if (was != null && r.split(' ').size <= 6 && !Wants.done(r)) {
            val slot = Slots.of(was)
            if (slot != null) {
                val name = r.replace(Regex("""^(?:call|to|the|for|open|play)\s+""", RegexOption.IGNORE_CASE), "").replace(Regex("""(?:வுக்கு|உக்கு|க்கு|\s*-?\s*(?:ukku|kku|ku))$""", RegexOption.IGNORE_CASE), "").trim()
                if (name.isNotEmpty()) return named(listOf(Slots.with(was, slot.first, name)), saidName(last, was, slot.first), name, slot.second, someone)
            }
            // A different time or level is for this once, not a lesson.
            when (was.name) {
                Tools.ALARM -> number.find(r)?.let { m -> one("set an alarm for ${r.substring(m.range.first)}")?.let { return Mended(listOf(it)) } }
                Tools.VOLUME -> one("volume $r")?.takeIf { it.name == Tools.VOLUME }?.let { return Mended(listOf(it)) }
            }
        }
        // "Set the brightness to 80", "no, I meant 20": the same order with the other number, this once.
        Regex("""^(?:to\s+)?(\d{1,4})\s*(?:%|percent|per cent|minutes?|mins?|hours?|seconds?|சதவீதம்|நிமிடம்)?$""", RegexOption.IGNORE_CASE).find(r.trimEnd('.', '!'))?.let { m ->
            val n = Regex("""\d+""").findAll(last.said).toList().singleOrNull() ?: return@let
            Orders.all(last.said.replaceRange(n.range, m.groupValues[1]), tv != null, tv)?.let { return Mended(it) }
        }
        if (Wants.done(r)) return words(last, r, Mended(null, r))
        return null
    }

    /** The name as the owner said it, even when an older lesson had already changed it. */
    private fun saidName(last: LastTurn, was: ToolCall, key: String): String {
        val first = Orders.all(last.said)?.singleOrNull()
        return (if (first != null && Slots.of(first)?.second == Slots.of(was)?.second) first.str(Slots.of(first)!!.first) else null) ?: was.str(key).orEmpty()
    }

    private fun named(calls: List<ToolCall>, from: String, to: String, slot: String, someone: (String) -> Boolean): Mended {
        val more = Translit.keys(to).containsAll(Translit.keys(from))
        return if (slot == "who" && !more && someone(from)) Mended(calls, note = from) else Mended(calls, kind = "name", from = from, to = to, slot = slot)
    }

    /** An order that was perfectly clear keeps its meaning; only words that weren't understood get a new one. */
    private fun words(last: LastTurn, right: String, m: Mended): Mended {
        val clear = last.clear && !last.failed
        return if (clear || last.said.split(' ').size > 14 || !LessonBook.canStandFor(last.said)) m else m.copy(kind = "words", from = last.said, to = right)
    }

    /** The brain works out what the owner wants when the phone can't. */
    const val SYSTEM = """The owner of a phone just corrected their assistant. From their first request, what the assistant did, and the correction, write what they really want.
Answer with only JSON: {"order":"the full corrected request, as the owner would say it, complete on its own","again":true or false}
"again" is true when the first request's own words should always mean this from now on (a nickname, their own shorthand, a misheard word). It is false when they changed their mind or it was only this once (a time, an amount, a message's text).
Keep the owner's language. Add nothing they didn't say. If you can't tell what they want, order is ""."""

    fun ask(last: LastTurn, correction: String) = "First request: ${last.said.take(300)}\nThe assistant did: ${last.calls.joinToString("; ") { it.name + " " + it.arguments.take(160) }.ifBlank { "only answered" }}\nCorrection: ${correction.take(300)}"

    fun answer(raw: String, last: LastTurn): Mended? {
        val t = ThinkFilter.strip(raw); val a = t.indexOf('{'); val b = t.lastIndexOf('}'); if (a < 0 || b <= a) return null
        val o = runCatching { JarvisJson.parseToJsonElement(t.substring(a, b + 1)) as? JsonObject }.getOrNull() ?: return null
        val order = (o["order"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty(); if (order.length !in 2..300) return null
        val again = (o["again"] as? JsonPrimitive)?.contentOrNull == "true"
        return if (again) words(last, order, Mended(null, order)) else Mended(null, order)
    }
}

/** What JARVIS says and shows about its lessons. */
object LessonTalk {
    fun kept(l: Lesson, tamil: Boolean = false): String = when {
        tamil && l.kind == "name" -> "இனி \"${l.from}\" என்றால் ${l.to} என்று நினைவில் வைத்துக்கொள்கிறேன்."
        tamil -> "இனி \"${l.from}\" என்றால் இதையே செய்வேன்."
        l.kind == "name" -> "From now on, \"${l.from}\" means ${l.to}."
        else -> "I'll do that whenever you say \"${l.from}\"."
    }
    /** When the first name is a real contact of its own. */
    fun once(from: String, to: String, tamil: Boolean = false) = if (tamil) "$from உங்கள் contacts-ல் இருப்பதால், இது இந்த முறைக்கு மட்டும்." else "You also have a contact called $from, so that was for this time only."
    fun rule(tamil: Boolean = false) = if (tamil) "புரிந்தது, அடுத்த முறை அப்படியே செய்கிறேன்." else "Understood. I'll do it that way next time."
    fun askRight(address: String, tamil: Boolean = false) = if (tamil) "மன்னிக்கவும். என்ன செய்திருக்க வேண்டும்?" else "Sorry, $address. What should I have done?"

    /** How a rule is kept: with what it was about, so it isn't used for everything. */
    fun ruleText(rule: String, last: LastTurn?): String {
        val whole = rule.trim()
        val t = whole.replace(Regex("""^(?:next time|from now on|in future|from next time)[,\s]+(?=\S+\s+\S)""", RegexOption.IGNORE_CASE), "").replaceFirstChar(Char::uppercase)
        val alone = last == null || Regex("""\b(?:next time|from now on|in future)\b.*\b(?:when|if|for|to|in|on|with)\b""", RegexOption.IGNORE_CASE).containsMatchIn(whole)
        return if (alone) t else "About \"${last!!.said.take(70)}\": $t"
    }

    val asks = Regex("""^(?:hey\s+)?(?:jarvis[,\s]+)?(?:what (?:did|have) you learn(?:t|ed)?(?: from me)?(?: (?:today|this week|so far|recently|lately|from me))*|what(?:'s| is) new (?:that )?you(?:'ve| have) learn(?:t|ed)|(?:inn?aikk?u|innikki|இன்னைக்கு|இன்று)\s+(?:enna|என்ன)\s+(?:kath\w*|kathukitt\w*|கத்து\S*|கற்\S*)(?:\s+\S+)?|(?:enna|என்ன)\s+(?:kathukitt\w*|கத்துக்கிட்\S*|கற்றுக்கொண்\S*))[\s?.!]*$""", RegexOption.IGNORE_CASE)
    val undo = Regex("""^(?:hey\s+)?(?:jarvis[,\s]+)?(?:no[,\s]+)?(?:(?:please\s+)?(?:forget|unlearn|undo|don['’]t (?:learn|remember|keep|save)) (?:that|this|what you (?:just )?learn(?:t|ed)|that lesson|the last (?:lesson|one))|(?:adh?a|atha|அதை?)\s*(?:marandh?udu|maranthudu|மறந்துடு|மறந்துவிடு))[\s.!]*$""", RegexOption.IGNORE_CASE)

    /** The day in a few sentences, from what's really saved. */
    fun today(lessons: List<Lesson>, jobs: List<String>, facts: List<Fact>, since: Long, address: String, tamil: Boolean = false): String {
        val l = lessons.filter { it.at >= since }.sortedBy { it.at }; val told = facts.filter { it.savedAt >= since && it.source == "told" }; val seen = facts.filter { it.savedAt >= since && it.source != "told" }
        if (l.isEmpty() && jobs.isEmpty() && told.isEmpty() && seen.isEmpty()) return if (tamil) "இன்று புதிதாக எதுவும் கற்கவில்லை. நான் தவறு செய்தால் திருத்துங்கள், நினைவில் வைத்துக்கொள்வேன்." else "Nothing new today, $address. When I get something wrong, put me right and I'll keep it."
        val bits = l.takeLast(4).map { if (it.kind == "name") "${it.from} means ${it.to}" else "\"${it.from}\" means \"${it.to}\"" } + jobs.takeLast(3).map { "how to do \"$it\"" } + told.takeLast(3).map { it.text.trimEnd('.') } + seen.takeLast(2).map { it.text.trimEnd('.') + " (I noticed that, so tell me if it's wrong)" }
        val more = l.size + jobs.size + told.size + seen.size - bits.size
        return (if (tamil) "இன்று கற்றது: " else "Today I learnt: ") + bits.joinToString("; ") + "." + if (more > 0) " And $more more, on the page What you've taught me." else ""
    }
}
