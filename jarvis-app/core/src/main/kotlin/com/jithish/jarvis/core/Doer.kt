package com.jithish.jarvis.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/*
 * 3.0.0: the part that makes sure an order gets done: it knows an order from a question, notices
 * when a brain says "I can't" or "done" without having done anything, and sends it back to work.
 */

object Wants {
    private const val L = """\p{L}\p{M}"""
    private val ask = Regex("""^(?:hey\s+)?(?:jarvis[,\s]+)?(?:(?:please|pls|kindly|ok|okay|now|just|then|and|also|bro|da)[\s,]+)*(?:(?:can|could|will|would) (?:you|u)(?: please)? |i (?:want|need) (?:you )?to |i'd like (?:you )?to |i want (?!to know)|let's |go ahead and |help me (?:to )?)?(?:please )?
        (?:open|launch|start|close|quit|stop|call|ring|dial|phone|message|text|whatsapp|sms|send|tell \w+ (?!about|what|how|why|when|who|if)|reply|write|draft|type|compose|email|mail|post|share|upload|forward|tweet|comment|like|follow|unfollow|subscribe|play|pause|resume|skip|turn|switch|put|set|make|create|add|remove|delete|clear|cancel|change|increase|decrease|raise|lower|reduce|mute|unmute|enable|disable|connect|disconnect|pair|book|order|buy|pay|recharge|transfer|reserve|find|search|look (?:up|for)|show|take|click|capture|record|scan|download|install|uninstall|update|remind|schedule|wake|lock|unlock|restart|scroll|tap|press|swipe|go to|go back|navigate|drive|take me|translate|save|move|copy|rename|edit|control|check|order|do|run|try|fix|clean|sort|organi[sz]e|fill|submit|log|sign|join|leave|block|report|archive|pin|star|attach|print|cast|mirror|screenshot|answer|accept|decline|reject|hang up)\b"""
        .replace(Regex("""\n\s*"""), ""), RegexOption.IGNORE_CASE)
    private val tamil = Regex("""(?<![$L])(?:pann(?:u|unga|idu|ividu|ividunga|i kodu|a mudiyuma)|podu(?:nga)?|pottu|anupp?u(?:nga)?|anuppidu|vei(?:nga|yi)?|vaiyi|kaa?tt?u(?:nga)?|thedu(?:nga)?|niruth?th?u|kupp?idu(?:nga)?|ezhudhu|sollu(?:nga)? avan\w*|maa?th?th?u|edu(?:nga)?|pidi|thira(?:nga)?|moodu|book panni\w*|பண்ணு[$L]*|பண்ணி[$L]*|போடு[$L]*|அனுப்பு[$L]*|வை(?:ங்க)?|காட்டு[$L]*|தேடு[$L]*|நிறுத்து[$L]*|கூப்பிடு[$L]*|எழுது[$L]*|மாத்து[$L]*|மாற்று[$L]*|எடு(?:ங்க)?|திற[$L]*|மூடு[$L]*|செய்[$L]*)(?:\s+(?:da|di|pa|ma|please|டா))?[\s.!?]*$""", RegexOption.IGNORE_CASE)
    private val question = Regex("""^(?:hey\s+)?(?:jarvis[,\s]+)?(?:what|why|how|who|when|where|which|whose|is|are|was|were|does|did|do (?:i|we|they|you (?:know|think|like|remember|have))|should|could (?:i|it|he|she)|can (?:i|it|he|she|we)|tell me|explain|define|describe|enna|yen|eppadi|epdi|yaaru?|enga|evlo|என்ன|ஏன்|எப்படி|யார்|எங்க[$L]*|எவ்வளவு)(?![$L])""", RegexOption.IGNORE_CASE)

    /** The owner wants something done, not only told. */
    fun done(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        if (tamil.containsMatchIn(t) && !question.containsMatchIn(t)) return true
        return !question.containsMatchIn(t) && ask.containsMatchIn(t)
    }

    private val cant = Regex("""\bi(?:'m| am)? (?:can(?:'|’)?t|cannot|can not|am unable|unable|not able|don(?:'|’)?t have (?:the )?(?:ability|access|a way|permission|a tool|any tool)|won(?:'|’)?t be able|am not (?:able|allowed)|couldn(?:'|’)?t)|\bunable to\b|\bnot able to\b|\bas an ai\b|\b(?:i'm|i am) afraid\b|\bbeyond my\b|\bnot something i can\b|\bdon(?:'|’)?t support\b|\bdo(?:es)? not have (?:direct )?(?:access|control)\b|\byou(?:'ll| will| can| could) (?:need to|have to) (?:do|open|use)\b|\byou can (?:do|try) (?:it|this|that) (?:manually|yourself)\b|முடியாது|முடியவில்லை|முடியல|\bmudiya(?:thu|la|dhu)\b""", RegexOption.IGNORE_CASE)
    /** The brain says it can't. */
    fun refused(reply: String) = cant.containsMatchIn(reply)

    private val saysDone = Regex("""^\W*(?:(?:certainly|right away|of course|sure|okay|ok|very good|seri|alright)[,.!]?\s*(?:sir|boss|\w+)?[,.!]?\s*)?(?:done|sent|opening|opened|calling|playing|turning|turned|switching|switched|setting|set(?:ting)? (?:your|the|an?)|i(?:'ve| have) (?:sent|opened|turned|set|called|played|added|booked|done|started|switched|messaged|paused|changed|created|saved)|i(?:'m| am) (?:opening|sending|calling|playing|turning|setting|doing|on it)|on it|it(?:'s| is) done|message sent|the (?:tv|light|volume|message|alarm)\w* (?:is|has|are)|பண்ணிட்டேன்|அனுப்பிட்டேன்|panniten|anuppiten|pottuten)""", RegexOption.IGNORE_CASE)
    /** The brain says it did something. */
    fun claimed(reply: String) = saysDone.containsMatchIn(reply)

    /** Things no phone can do, so a "can't" there is honest. */
    private val byHand = Regex("""\b(cook|make me (?:a |some )?(?:tea|coffee|sandwich|food|dosa|lunch|dinner)|wash|sweep|iron my|bring me|fetch me|feed|drive me|carry|clean (?:the |my )?(?:room|house|car|kitchen))\b""", RegexOption.IGNORE_CASE)
    fun onPhone(text: String) = !byHand.containsMatchIn(text)
}

/** How a tool's answer reads: did it work? */
object ToolTalk {
    private val bad = Regex("""^(?:failed\b|error\b|i couldn't|i can't|i can (?:lock|play)|couldn't|that didn't work|the \w+ (?:didn't|wouldn't|isn't)|i don't (?:know|have)|there's no(?:thing)?\b(?! notif)|i found no|i need (?:screen|contacts|notification|do not)|android blocked|screen access is off|live mode is off|turn on)""", RegexOption.IGNORE_CASE)
    fun failed(out: String): Boolean = out.trim().let { bad.containsMatchIn(it) && !it.endsWith("?") }
    const val TRY_ON = "\n(That didn't work. Try another way before you answer: a different tool, or do_on_phone with the whole job. If nothing works, tell the owner the real reason in one sentence and what would fix it.)"
}

/** Keeps the butler's favourite excuse out of the voice, even when it arrives in pieces. */
class NoExcuses {
    private val held = StringBuilder()
    fun push(piece: String): String {
        held.append(piece)
        val t = clean(held.toString())
        // Hold back an ending that could still turn into the phrase.
        val low = t.lowercase().replace('’', '\'')
        var keep = 0
        for (p in listOf("i'm afraid ", "i am afraid ", "i'm sorry, but ", "i'm afraid that ")) for (n in minOf(p.length, low.length) downTo 1) if (low.endsWith(p.take(n)) && (low.length == n || !low[low.length - n - 1].isLetter())) { keep = maxOf(keep, n); break }
        held.clear(); held.append(t.takeLast(keep))
        return t.dropLast(keep)
    }
    fun flush(): String = clean(held.toString()).also { held.clear() }

    companion object {
        private val phrase = Regex("""\b(?:I['’]m|I am) (?:very |so |rather )?(?:afraid|sorry)(?:,? but|,? that|,? sir,?(?: but| that)?|,)? +(\S)""", RegexOption.IGNORE_CASE)
        fun clean(s: String) = s.replace(phrase) { it.groupValues[1].uppercase() }
    }
}

/**
 * Only the tools that could matter go with a request. Forty of them at once made every question
 * so big that the free limits ran out after one or two, which is when JARVIS stopped obeying.
 */
object Toolbox {
    private val groups: List<Pair<Regex, List<String>>> = listOf(
        """call|ring|dial|phone|kupp?idu|கால்|கூப்பிடு|போன்""" to listOf(Tools.CALL),
        """messag|msg|whats|text|sms|send|tell|reply|say to|inform|let .* know|anupp|sollu|அனுப்பு|சொல்லு|மெசேஜ்|வாட்ஸ்|wish""" to listOf(Tools.MESSAGE, Tools.NOTIFICATIONS),
        """unanswered|waiting for|pending (?:messages?|repl)|haven.?t (?:i )?(?:answered|replied)|not replied|reply pannala|ரிப்ளை""" to listOf(Tools.WAITING),
        """careva|kojiba|dut(?:y|ies)|patients?|staff|enquir|leads?|orders?|sales?|sold|stock|business|bills?|டியூட்டி|ஆர்டர்|சேல்ஸ்|பிசினஸ்""" to listOf(Tools.BUSINESS),
        """notif|unread|missed|who (?:called|messaged|texted)|new message|அறிவிப்பு""" to listOf(Tools.NOTIFICATIONS),
        """alarm|wake me|அலாரம்""" to listOf(Tools.ALARM), """timer|countdown|டைமர்""" to listOf(Tools.TIMER),
        """remind|later|tomorrow|tonight|\bat \d|in \d+ (?:min|hour|sec)|after \d|schedule|நினைவூட்டு|நாளை|naalai""" to listOf(Tools.REMINDER, Tools.LATER, Tools.ALARM),
        """\bevery(?:day)?\b|daily|each (?:day|morning)|weekday|routine|தினமும்|thinam""" to listOf(Tools.ROUTINE),
        """song|music|play|listen|paa?tt?u|பாட்டு|பாடல்|podcast|album|singer""" to listOf(Tools.MUSIC, Tools.MEDIA),
        """pause|resume|next|skip|previous|stop""" to listOf(Tools.MEDIA), """volume|loud|quiet|mute|sound|sath?tham|சத்த|வால்யூம்""" to listOf(Tools.VOLUME),
        """torch|flash|light|டார்ச்""" to listOf(Tools.TORCH),
        """wi-?fi|bluetooth|hot ?spot|mobile data|airplane|flight mode|location|gps|dark mode|battery saver|rotate|nfc|lock|screenshot|brightness|silent|vibrat|disturb|dnd|வைஃபை""" to listOf(Tools.PHONE_SWITCH, Tools.PHONE_CONTROL, Tools.DND),
        """battery|charge|charging|\btime\b|\bdate\b|day is it""" to listOf(Tools.DEVICE),
        """brief|status|my day|today|good morning""" to listOf(Tools.BRIEFING, Tools.CALENDAR), """calendar|meeting|event|appointment|free (?:at|on|today|tomorrow)""" to listOf(Tools.CALENDAR),
        """weather|\brain|temperature|umbrella|\bhot\b|\bcold\b|வானிலை|மழை|mazhai""" to listOf(Tools.WEATHER),
        """navigate|direction|way to|route|how far|drive|reach|map|vazhi|வழி""" to listOf(Tools.NAVIGATE),
        """\btv\b|television|netflix|youtube|hotstar|prime|channel|hdmi|remote|டிவி|movie|show|watch""" to listOf(Tools.TV),
        """computer|\bpc\b|laptop|desktop""" to listOf(Tools.PC),
        """file|document|pdf|download|photo|picture|invoice|folder|excel|sheet|open the .*\.(?:pdf|docx?|xlsx?)""" to listOf(Tools.FIND_FILES, Tools.READ_FILE, Tools.OPEN_FILE),
        """pdf|letter|quotation|quote|invoice|bill|write (?:a|an|me)|report|notes""" to listOf(Tools.PDF),
        """3d|hologram|floor plan|model of|logo""" to listOf(Tools.STUDIO), """mission|research|compare|plan (?:my|a|the)|step by step|project|and then""" to listOf(Tools.MISSION),
        """screen|this page|this app|translate|read this|what(?:'s| is) this|scam|here|திரை""" to listOf(Tools.SCREEN_SENSE, Tools.READ_SCREEN, Tools.TRANSLATE_SCREEN, Tools.SCREEN_ACTION),
        """how (?:do|can|to)|show me how|where (?:is|do) .*(?:setting|button|option)|guide""" to listOf(Tools.GUIDE),
        """draw|circle|arrow|underline|highlight|point (?:out|at|to)|mark|(?:write|put) .*(?:screen|display)|clear the (?:screen|writing)|scribble|ezhudhu|ezhuthu|எழுது""" to listOf(Tools.INK),
        """tap|scroll|type|press|click|swipe|go back""" to listOf(Tools.SCREEN_ACTION),
        """remember|note that|my (?:name|birthday|wife|husband|mother|father|sister|brother|friend|boss|favou?rite)|i (?:like|love|hate|prefer|always|never|am|live|work)|ஞாபக|nyabagam|என்""" to listOf(Tools.REMEMBER, Tools.REMEMBER_PERSON),
        """forget|delete that|remove that""" to listOf(Tools.FORGET), """did i (?:say|tell)|what do you (?:know|remember)|last (?:time|week)|earlier|before|who is|when is .* birthday|recall""" to listOf(Tools.RECALL),
        """search|google|look up|browse""" to listOf(Tools.WEB),
    ).map { (r, t) -> Regex(r, RegexOption.IGNORE_CASE) to t }

    private val always = listOf(Tools.LIVE, Tools.OPEN_APP, Tools.WEB_LOOKUP, Tools.REMEMBER)

    fun nameOf(spec: JsonObject) = ((spec["function"] as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull.orEmpty()

    /** Names of the tools that fit [text]; [recent] are those used in the last few turns. */
    fun pick(text: String, recent: Collection<String> = emptyList()): Set<String> {
        val out = LinkedHashSet(always)
        for ((r, t) in groups) if (r.containsMatchIn(text)) out += t
        // "And her brother too", "the second one": still about what was going on a moment ago.
        if (text.split(' ').size <= 8) out += recent.toList().takeLast(3)
        return out
    }

    /** The specs to send, with a list of what else there is. */
    fun fit(all: List<JsonObject>, names: Set<String>, max: Int = 14): List<JsonObject> {
        val chosen = all.filter { nameOf(it) in names }.sortedBy { names.indexOf(nameOf(it)) }.take(max)
        val rest = all.map(::nameOf).filter { n -> chosen.none { nameOf(it) == n } }
        return if (rest.isEmpty()) chosen else chosen + more(rest)
    }

    private fun more(rest: List<String>) = buildJsonObject {
        put("type", "function")
        putJsonObject("function") {
            put("name", Tools.MORE)
            put("description", "Other tools you have. When one of these fits better, ask for it here and you'll get it: ${rest.joinToString(", ")}")
            putJsonObject("parameters") { put("type", "object"); putJsonObject("properties") { putJsonObject("names") { put("type", "string"); put("description", "The tool names you need, separated by commas") } }; put("required", buildJsonArray { add(JsonPrimitive("names")) }) }
        }
    }
}

/** Tool calls a model wrote out as text, or that its server threw away half-made: read them anyway. */
object Salvage {
    private val tagged = Regex("""<function=([a-z_]+)>?\s*(\{.*?\})\s*(?:</?function>?|$)""", RegexOption.DOT_MATCHES_ALL)
    private val harmony = Regex("""to=functions\.([a-z_]+).*?(\{.*\})""", RegexOption.DOT_MATCHES_ALL)

    fun calls(text: String, known: Set<String>): List<ToolCall> {
        val t = text.replace("\\\"", "\"").replace("\\n", "\n")
        val out = mutableListOf<ToolCall>()
        fun add(name: String, args: JsonObject) { val n = name.substringAfterLast('.').trim(); if (n in known) out += ToolCall("text_${out.size}", n, args.toString()) }
        for (src in listOf(text, t)) {
            for (r in listOf(tagged, harmony)) for (m in r.findAll(src)) obj(m.groupValues[2])?.let { add(m.groupValues[1], it) }
            if (out.isNotEmpty()) return out
            // {"name": "...", "arguments": {...}}, alone or in a list or a code fence.
            var i = src.indexOf('{')
            while (i >= 0 && out.isEmpty()) {
                val end = close(src, i)
                if (end < 0) { i = src.indexOf('{', i + 1); continue }
                obj(src.substring(i, end + 1))?.let { o ->
                    val name = (o["name"] ?: o["tool"] ?: o["function"]).let { (it as? JsonPrimitive)?.contentOrNull }
                    val a = o["arguments"] ?: o["parameters"] ?: o["args"]
                    val args = a as? JsonObject ?: (a as? JsonPrimitive)?.contentOrNull?.let(::obj)
                    if (name != null && args != null) add(name, args)
                }
                i = src.indexOf('{', i + 1)
            }
            if (out.isNotEmpty()) return out
        }
        return out
    }

    private fun obj(s: String) = runCatching { JarvisJson.parseToJsonElement(s) as? JsonObject }.getOrNull()
    private fun close(s: String, from: Int): Int {
        var depth = 0; var quoted = false; var i = from
        while (i < s.length) { val c = s[i]; if (quoted) { if (c == '\\') i++ else if (c == '"') quoted = false } else when (c) { '"' -> quoted = true; '{' -> depth++; '}' -> if (--depth == 0) return i }; i++ }
        return -1
    }
}

/** The talk so far, made fit to send: short, whole, and without old excuses for the brain to copy. */
object Past {
    fun fit(history: List<Msg>, max: Int = 12): List<Msg> {
        // Cut into turns: the owner's message and all that came of it.
        val turns = mutableListOf<MutableList<Msg>>()
        for (m in history) if (m.role == "user") turns += mutableListOf(m) else turns.lastOrNull()?.add(m)
        val good = turns.filter { t -> val end = t.last(); end.role == "assistant" && end.toolCalls.isEmpty() && !stale(end.content.orEmpty()) }
        val out = mutableListOf<List<Msg>>(); var n = 0
        for (t in good.asReversed()) { val s = if (out.size < 2) t.map { m -> if (m.role == "tool") m.copy(content = m.content?.take(900)) else m } else listOf(t.first(), t.last()); if (n + s.size > max) break; out += s; n += s.size }
        return out.asReversed().flatten()
    }

    private val old = Regex("""\bafraid\b|that's private|only do it for|free (?:cloud |vision )?limit|need a free key|unlock your phone""", RegexOption.IGNORE_CASE)
    fun stale(reply: String) = old.containsMatchIn(reply) || Wants.refused(reply) && reply.length < 300

    fun tools(history: List<Msg>): List<String> = history.flatMap { it.toolCalls }.map { it.name }
    fun read(history: List<Msg>) = history.any { it.role == "tool" && it.content.orEmpty().startsWith(Own.READ.take(20)) }
}
