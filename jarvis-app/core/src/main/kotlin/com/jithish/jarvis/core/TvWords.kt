package com.jithish.jarvis.core

import kotlinx.serialization.json.JsonPrimitive

/*
 * 3.0.0: what the owner means when they talk about the TV, worked out on the phone in English,
 * Tamil and the mix of both, so a TV command never waits for a cloud brain.
 */

/** One thing to do on the TV. [action] and [value] are the tv tool's own words; [title] is what was put on before it, for "again" and "next song". */
data class TvOrder(val action: String, val value: String = "", val title: String = "") {
    /** The title that's on, as far as JARVIS put it there. */
    val on: String get() = if (action == "watch") value else title
    fun call() = ToolCall("tv_$action", Tools.TV, """{"action":${JsonPrimitive(action)},"value":${JsonPrimitive(value)}}""")
}

object TvWords {
    private const val L = """\p{L}\p{M}"""

    /** Words that name the TV, in either script, with the endings Tamil adds. */
    private val tvName = Regex("""(?<![$L\p{N}])(?:(?:sony|google|android|smart)\s+)?(?:t\s?\.?\s?v\.?|television|telly|tivi|teevee|bravia|(?:டிவி|டீவி|டி\.வி\.?|டெலிவிஷன்|தொலைக்காட்சி)[$L]*|tv(?:la|le|ya|yai|yoda|oda|ku|il)|tv-(?:la|le|ya|ku))(?![$L\p{N}])""", RegexOption.IGNORE_CASE)

    private val words: List<Pair<Regex, String>> = listOf(
        // what to change
        """வால்யூம்[$L]*|வாலியூம்[$L]*|சவுண்ட்[$L]*|சவுண்டு[$L]*|சத்த[$L]*|ஒலி[$L]*|sath?tham[a-z]*|satham[a-z]*|sounda|volumea|vol|audio""" to "volume",
        """சேனல்[$L]*|channela""" to "channel",
        // which way
        """கூட்டு[$L]*|ஏத்து[$L]*|ஏற்று[$L]*|அதிக[$L]*|ஜாஸ்தி[$L]*|உயர்த்து[$L]*|koo?t+u[a-z]*|kootu[a-z]*|yeth+u[a-z]*|yeththu[a-z]*|ethu|yethu[a-z]*|jaa?sth?i|adhigam|athigam|adhigama|increase|raise|louder|boost|higher|crank""" to "up",
        """குறை[$L]*|கம்மி[$L]*|கொற[$L]*|kammi[a-z]*|kami|kora[a-z]*|kurai[a-z]*|kura|decrease|reduce|lower|quieter|softer""" to "down",
        """மியூட்[$L]*|மூட்[$L]*""" to "mute",
        """ஆன்|ஆண்""" to "on",
        """ஆஃப்|ஆப்|ஆப்ஃ|அணை[$L]*|anai[a-z]*""" to "off",
        """நிறுத்து[$L]*|niruth?th?[a-z]*|nippatu""" to "stop",
        // what to press
        """பாஸ்|பாஸ்|pass\s+pann[a-z]*""" to "pause",
        """ப்ளே|பிளே""" to "play",
        """ஹோம்""" to "home", """பேக்|பின்னாடி|pinnadi""" to "back",
        """அடுத்த[$L]*|adutha|aduththa""" to "next", """முந்தைய|mundhaya|munnadi""" to "previous",
        """ஓபன்|திற[$L]*|thira[a-z]*""" to "open",
        """போடு[$L]*|podu[a-z]*|potu|podunga|poda""" to "put",
        """தேடு[$L]*|thedu[a-z]*""" to "search",
        // apps
        """யூ\s?டியூப்|யூட்யூப்|யுடியூப்|you\s+tube|utube""" to "youtube",
        """நெட்ஃபிளிக்ஸ்|நெட்பிளிக்ஸ்|net\s+flix""" to "netflix",
        """ஹாட்ஸ்டார்|ஹாட்\s?ஸ்டார்|hot\s+star""" to "hotstar",
        """பிரைம்(?:\s+வீடியோ)?""" to "prime video", """சன்\s?நெக்ஸ்ட்|sun\s?nxt|sun\s+next""" to "sun nxt",
        """ஸ்பாட்டிஃபை""" to "spotify",
        // helpers that carry no meaning of their own
        """பண்ணு[$L]*|பண்ணி[$L]*|செய்[$L]*|வை|வைங்க|pann[a-z]*|panu|pani|seiy[a-z]*|vei|vai|vainga""" to "do",
        """konjam|konja|கொஞ்சம்""" to "bit", """innum|இன்னும்|innu""" to "more",
    ).map { (a, b) -> Regex("""(?<![$L\p{N}])(?:$a)(?![$L\p{N}])""", RegexOption.IGNORE_CASE) to b }

    private val lead = Regex("""^(?:(?:hey|ok|okay|hi)\s+)?(?:jarvis|ஜார்விஸ்)?[\s,.!]*(?:(?:please|pls|can you|could you|will you|would you|i want you to|i need you to|i want to|let's|just|now|go ahead and|kindly|da|machan|bro)[\s,]+)*""", RegexOption.IGNORE_CASE)
    private val tail = Regex("""[\s,.!?]*(?:please|pls|now|for me|right now|quickly|da|di|ma|pa|bro|sir|jarvis|கண்ணா|டா)?[\s,.!?]*$""", RegexOption.IGNORE_CASE)

    /** Talking about a TV, not to it. */
    private val about = Regex("""\b(how much|price|cost|buy|buying|sell|which|best|worth|warranty|repair shop|why (?:is|does|did|are)|when did|who|review|compare|should i|do you think|tell me about|what's the difference|remind|every (?:day|morning|evening|night|week)|serial|news|mount|clean)\b|விலை|வாங்க|நினைவு""", RegexOption.IGNORE_CASE)
    private val later = Regex("""\b(?:at \d|in (?:\d+|an?|half|ten|five|twenty|thirty|fifteen) ?(?:an )?(?:minutes?|mins?|hours?|hrs?)|after \d|tomorrow|tonight|when i|once i|if )|மணிக்கு|நிமிட|\bmaniku\b|\bnimi[a-z]*""", RegexOption.IGNORE_CASE)

    private val numbers = mapOf(
        "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "fifteen" to 15,
        "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "hundred" to 100,
        "pathu" to 10, "irupathu" to 20, "iruvathu" to 20, "muppathu" to 30, "naapathu" to 40, "ambathu" to 50, "anju" to 5, "aindhu" to 5,
        "பத்து" to 10, "இருபது" to 20, "முப்பது" to 30, "நாற்பது" to 40, "ஐம்பது" to 50, "ஐந்து" to 5, "பதினைந்து" to 15,
    )

    /** Apps people ask for on a TV, by what they call them. */
    private val apps = listOf(
        "youtube music", "youtube kids", "youtube", "netflix", "prime video", "amazon prime", "prime", "jio hotstar", "jiohotstar", "disney hotstar", "hotstar", "disney", "spotify",
        "sony liv", "sonyliv", "zee5", "zee 5", "sun nxt", "aha", "jio cinema", "jiocinema", "jio tv", "jiotv", "airtel xstream", "apple tv", "plex", "kodi", "vlc", "mx player", "play store", "chrome", "aurora home", "aurora", "tata play", "etv win", "mubi", "twitch",
    )

    private fun number(s: String): Int? {
        Regex("""(?<![\d.])\d{1,4}(?![\d.])""").find(s)?.let { return it.value.toInt() }
        val hits = s.split(' ').mapNotNull { numbers[it] }
        return when { hits.isEmpty() -> null; hits.size == 2 && hits[0] in 20..90 && hits[1] in 1..9 -> hits[0] + hits[1]; else -> hits[0] }
    }

    /** The sentence in plain command words: Tamil and mixed words turned into their English ones. */
    fun plain(text: String): String {
        var t = text.trim().replace(lead, "").replace(tail, "")
        t = " " + t.replace(Regex("""\s+"""), " ") + " "
        for ((r, w) in words) t = t.replace(r, w)
        return t.replace(Regex("""\s+"""), " ").trim().lowercase()
    }

    fun namesTv(text: String) = tvName.containsMatchIn(text)

    /** 3.5.0: "play it on the TV", said of what's on the phone. */
    private val fromPhone = Regex("""^(?:(?:play|put|send|cast|move|show|continue|throw|open|watch|bring|start|mirror)\s+)?(?:this|that|it|what(?:'s|s| is)? (?:playing|on)(?: (?:on|in) (?:my|the) phone)?|what i'?m (?:watching|listening to|playing)|what(?:'s| is) on (?:my|the) phone|the (?:song|video|music)(?: (?:on|from) (?:my|the) phone)?|(?:this|that) (?:song|video|one|film|movie|music)|(?:my )?phone(?:'s)? (?:song|video|music))(?:\s+(?:song|video))?(?:\s+(?:up|over|playing|here))?\s+(?:(?:on|onto|to|in)\s+)?(?:to\s+)?(?:the |my |our )?§(?:\s*(?:la|le|ல|ku))?(?:\s+(?:put|play|do|open))*$|^(?:idha|idhu|ithu|itha|idhai|adha|இத|இதை|இது|அதை|அத)\s+(?:song|video|paattu|பாட்டு|வீடியோ)?\s*§(?:\s*(?:la|le|ல|ku))?(?:\s+(?:put|play|do|on|open))+$""", RegexOption.IGNORE_CASE)

    /**
     * The TV orders in a sentence, or null when it isn't a TV command. [recent] is true for a
     * little while after a TV command, when "louder" or "turn it off" still means the TV; [last]
     * is what was done then, for "a bit more" and "again".
     */
    fun parse(text: String, recent: Boolean = false, last: TvOrder? = null): List<TvOrder>? = read(Stations.hide(text.trim()), recent, last)?.map { if (it.action == "watch" || it.action == "find") it.copy(value = Stations.show(it.value)) else it }

    /** "On the TV, play …" is "play … on the TV". */
    private val first = Regex("""^(?:on|in) (?:the |my |our )?(?:tv|television)[,\s]+(?=(?:play|watch|show|put|open|search|find)\b)(.+)$""", RegexOption.IGNORE_CASE)
    private val unless = Regex("""\b(?:remind|every (?:day|morning|evening|night|week))\b|நினைவு|தினமும்""", RegexOption.IGNORE_CASE)
    private fun titled(whole: String) = plain(whole).let { Regex("""^(?:play|watch|put on)\s|\s(?:put|play)(?: do)?$""").containsMatchIn(it) && !Regex("""^(?:how|why|when|what|which|who|should|is|are|does|did)\b""").containsMatchIn(it) }

    private fun read(said: String, recent: Boolean, last: TvOrder?): List<TvOrder>? {
        val whole = first.matchEntire(said.replace(lead, ""))?.let { it.groupValues[1].trimEnd('.', '!', ' ') + " on the TV" } ?: said
        if (whole.isEmpty() || whole.length > 160) return null
        // "Sun TV podu": a station's name is enough to mean the TV.
        val named = namesTv(whole) || station(whole)
        if (!named && !recent) return null
        // A title may hold any word ("play Who Am I on the TV"); only a wish for later or for every day still counts.
        if ((if (titled(whole)) unless else about).containsMatchIn(whole) || later.containsMatchIn(whole)) return null
        // "Turn on the TV and open Netflix": each part on its own, the later ones still about the TV.
        val parts = split(whole)
        // "Play Tom and Jerry on the TV": the TV is named only at the very end, so it's one title.
        if (parts.size == 2 && !namesTv(parts[0]) && namesTv(parts[1]) && Regex("""^(?:play|watch|put on)\s""").containsMatchIn(plain(parts[0])) && !PlainWords.asks(parts[1])) one(whole, true, recent, last)?.takeIf { it.action == "watch" }?.let { return listOf(it) }
        if (parts.size in 2..5 && (recent || namesTv(parts[0]))) several(parts, last)?.let { return it }
        // Something else is asked for as well: that needs more than the TV.
        if (parts.size > 1 && namesTv(parts[0]) && one(parts[0], true, true, last) != null) return null
        return one(whole, named, recent, last)?.let { listOf(it) }
    }

    private fun station(whole: String): Boolean = Stations.show(plain(whole)).lowercase().let { p -> Regex("""^(?:(?:play|put on|put|watch|show(?: me)?|open|change to|switch to|go to)\s+)?(.+?)(?:\s+(?:put|play|do|open|on))*$""").matchEntire(p)?.let { m -> m.groupValues[1] != p && Stations.of(m.groupValues[1]) != null } } == true

    private fun several(parts: List<String>, last: TvOrder?): List<TvOrder>? {
        val out = mutableListOf<TvOrder>()
        for (p in parts) out += one(p, namesTv(p), true, out.lastOrNull() ?: last, chained = true) ?: return null
        return out
    }

    /** The words the remote's own orders are made of; anything else means the owner is on about something else. */
    private val remote = setOf("turn", "switch", "put", "on", "off", "volume", "sound", "up", "down", "more", "bit", "less", "mute", "unmute", "silence", "pause", "resume", "play", "continue", "stop", "home", "back", "go", "next", "previous", "skip", "forward", "fast",
        "rewind", "ok", "select", "enter", "left", "right", "again", "repeat", "make", "now", "set", "channel", "hdmi", "input", "source", "press", "move", "scroll", "wake", "hold", "exit", "return", "subtitles", "subtitle", "captions", "menu", "settings", "options", "close", "start", "last", "one", "much", "too", "loud", "for", "me", "screen", "black", "max", "maximum", "full", "change")

    /** What's on now, after a title was asked for: "next song", "pause the video". */
    private val playing = setOf("song", "songs", "video", "track", "movie", "film", "episode", "music", "ad", "ads", "advert", "trailer", "paattu", "பாட்டு")

    internal fun split(s: String): List<String> = s.split(Regex("""\s*(?:,|;|\band then\b|\bthen\b|\band also\b|\band\b|\bafter that\b|\bapp?uram\b|\bapra?m\b|அப்புறம்|பிறகு|மற்றும்|அப்பறம்)\s*""", RegexOption.IGNORE_CASE)).map { it.trim() }.filter { it.isNotBlank() }

    private fun one(raw: String, named: Boolean, recent: Boolean, last: TvOrder?, chained: Boolean = false): TvOrder? {
        val o = read(raw, named, recent, last, chained) ?: return null
        if (named) return o
        if (elsewhere.containsMatchIn(raw)) return null
        return when (o.action) {
            "find", "watch" -> o.takeIf { chained || last?.on.orEmpty().isNotEmpty() || last?.action in setOf("find", "open_app") || Regex("""\b(?:trailer|songs?|movie|video)\b""").containsMatchIn(plain(raw)) && last?.action in setOf("on", "play", "pause", "next", "volume") }
            "open_app" -> o.takeIf { it.value !in setOf("chrome", "play store", "aurora", "aurora home") }
            "type" -> o
            else -> o.takeIf { plain(raw).split(Regex("""[\s%]+""")).all { w -> w in remote || last?.on.orEmpty().isNotEmpty() && w in playing || w in small || w in numbers || w.toIntOrNull() != null } }
        }
    }

    /** Named another place to play it, or something that isn't watched. */
    private val elsewhere = Regex("""\b(?:on|in|from) (?:my |the |this )?(?:phone|mobile|computer|pc|laptop|speaker|spotify|earphones|headphones)\b|\bgames?\b|\bwith me\b|\bphone ?(?:la|le)\b|ஃபோன்ல|போன்ல""", RegexOption.IGNORE_CASE)

    private val small = setOf("the", "my", "our", "this", "that", "it", "a", "an", "some", "little", "of", "by", "to", "do", "is", "be", "percent", "level", "")

    private fun read(raw: String, named: Boolean, recent: Boolean, last: TvOrder?, chained: Boolean): TvOrder? {
        val said = plain(raw)
        // What's left once the TV's name and the small words are out.
        val t = (" " + said.replace(tvName, "§") + " ")
            .replace(Regex("""(?<!turn|switch|power|put|wake)\s(on|in|to|from|of|at) (?:the |my |our |this )?§"""), " ").replace("§", " ")
            .replace(Regex("""\b(the|my|our|this|that|it|a|an|some|little|of|by|to|do|is|be|percent|level)\b|%"""), " ").replace(Regex("""\s+"""), " ").trim()
        val w = t.split(' ').filter { it.isNotEmpty() }
        if (w.size > 14) return null
        fun has(vararg x: String) = x.any { q -> Regex("""(?<![$L\p{N}])${Regex.escape(q)}(?![$L\p{N}])""").containsMatchIn(t) }
        val n = number(t)
        val up = has("up", "more", "raise") ; val down = has("down", "less")

        // 3.5.0: whatever the phone is playing, over to the TV.
        if (named && fromPhone.matches(said.replace(tvName, "§"))) return TvOrder("watch", TvWish.PHONE)

        // Setting up and checking.
        if (named) {
            if (has("test", "check", "diagnose", "troubleshoot") || Regex("""\b(not working|isn't working|doesn't work|not connect\w*|not respond\w*|won't)\b""").containsMatchIn(said) || has("fix")) return TvOrder("test")
            if (Regex("""\b(set ?up|pair|connect|link|find|add)\b""").containsMatchIn(said)) return TvOrder("setup")
            if (Regex("""\b(control|take over|handle)\b""").containsMatchIn(said) && w.size <= 3) return TvOrder("ready")
            if (w.isEmpty()) return null
        }
        if (Regex("""\b(what|which)\b.*\b(playing|on|open|watching)\b""").containsMatchIn(said) || Regex("""^(is|are)\b""").containsMatchIn(said)) return if (named && w.size <= 5) TvOrder("status") else null
        if (Regex("""^(what|when|where|why|how|who|did|does|do you|have)\b""").containsMatchIn(said)) return null

        // Words typed into the box on the TV.
        Regex("""^(?:type|write|enter)\s+(.+?)(?:\s+(?:on|in|into)\s+(?:the|my)?.*)?$""").find(said.replace(tvName, "tv"))?.let { m -> if (named || recent && !has("message")) return TvOrder("type", keep(raw, m.groupValues[1].replace(Regex("""\s+(?:on|in)\s+tv$"""), ""))) }

        // Loudness.
        val loud = has("volume", "sound")
        if (has("mute", "unmute", "silence", "silent") && w.size <= 5) return TvOrder(if (has("unmute") || has("off") && loud.not() || has("remove")) "unmute" else "mute")
        if (loud) {
            if (has("max", "maximum", "full")) return TvOrder("volume", "100").takeIf { named || recent }
            if (n != null && (up || down)) return TvOrder("volume", if (Regex("""\bto \d""").containsMatchIn(said)) "$n" else (if (up) "+$n" else "-$n"))
            if (n != null && n <= 100) return TvOrder("volume", "$n")
            if (up || down) return TvOrder("volume", if (up) "up" else "down")
            if (has("off")) return TvOrder("mute"); if (has("on", "back")) return TvOrder("unmute")
            return null
        }

        // Inputs and channels.
        if (has("hdmi", "input", "source")) return TvOrder("input", Regex("""hdmi\s*(\d)""").find(t)?.groupValues?.get(1)?.let { "hdmi $it" } ?: n?.takeIf { it in 1..4 }?.let { "hdmi $it" }.orEmpty())
        if (has("channel") && !has("youtube", "subscribe")) return when { n != null -> TvOrder("channel", "$n"); has("next") || up -> TvOrder("channel_up"); has("previous", "last", "back") || down -> TvOrder("channel_down"); else -> null }

        // 3.5.0: an advert's Skip button waits for OK.
        if (has("ad", "ads", "advert", "advertisement") && has("skip", "next", "close", "stop")) return TvOrder("ok")

        // Opening apps, and finding something to watch.
        val app = apps.firstOrNull { has(it) }
        val on = " " + said.replace(tvName, "tv").replace(Regex("""\s+tv( (la|le|ல))?$"""), "") + " "
        Regex("""^(play|put on|put|search(?: for)?|find|show(?: me)?|watch|look up)\s+(.+)$""").find(said.replace(tvName, "tv"))?.let { m ->
            var q = m.groupValues[2].replace(Regex("""\s+(?:on|in|from)\s+(?:the |my )?tv\b.*$"""), "").replace(Regex("""\btv\b(?:\s*(?:la|le)(?![$L]))?"""), "").trim()
            val site = app ?: ""
            if (site.isNotBlank()) q = q.replace(Regex("""\s*(?:(?:on|in|from)\s+)?(?:the )?${Regex.escape(site)}(?: app)?\b"""), "").trim()
            q = q.replace(Regex("""^(?:for|some|the|a)\s+"""), "").trim()
            if (q.isNotBlank() && q !in setOf("video", "it", "that", "again", "it again", "that again", "movie", "tv", "music", "song", "on", "off", "do", "the", "my")) return TvOrder(if (Regex("^(?:search|find|look)").containsMatchIn(m.groupValues[1])) "find" else "watch", keep(raw, q) + if (site.isNotBlank() && site != "youtube") "|$site" else "")
        }
        // Tamil order: "<what> youtube la podu", "<what> tv la podu".
        if (Regex("""\b(put|play|search)( do)?$""").containsMatchIn(on.trim())) {
            val q = on.replace(Regex("""\btv\b(\s+(la|le|லே|ல)(?![$L]))?"""), " ").let { s -> if (app != null) s.replace(Regex("""\b${Regex.escape(app)}\b(\s*(la|le|ல)(?![$L]))?"""), " ") else s }
                .replace(Regex("""\b(put|play|search|do|on|open|bit)\b"""), " ").replace(Regex("""\s+"""), " ").trim()
            if (q.length > 2 && q !in setOf("video", "song", "music") && !has("off", "volume")) return TvOrder(if (Regex("""\bsearch\b""").containsMatchIn(on)) "find" else "watch", keep(raw, q) + if (app != null && app != "youtube") "|$app" else "")
        }
        if (app != null) return if (has("close", "exit", "stop", "quit", "off")) TvOrder("home") else TvOrder("open_app", app)

        if (has("subtitles", "subtitle", "captions") && w.size <= 5) return TvOrder("subtitles")
        // Power. "TV podu" and "TV on pannu" both mean on.
        if (has("off", "shut", "standby") || (named && has("stop", "close") && w.size <= 2) || (named && has("sleep"))) return TvOrder("off").takeIf { w.size <= 5 }
        if (has("wake") || (has("on", "start") && w.size <= 5) || (named && (t == "put" || t == "switch" || t == "open"))) return TvOrder("on")

        // The remote's own buttons.
        val short = w.size <= 4
        if (short && has("again", "repeat")) last?.takeIf { it.on.isNotEmpty() && it.action in setOf("watch", "play", "pause", "stop", "next", "previous", "home", "back", "forward", "rewind") }?.let { return TvOrder("watch", it.on) }
        if (short) {
            when {
                has("pause", "hold") -> return TvOrder("pause"); has("resume", "continue", "play", "unpause") -> return TvOrder("play"); has("stop") -> return TvOrder("stop")
                has("home") -> return TvOrder("home"); has("back", "return", "exit") -> return TvOrder("back")
                has("fast forward", "forward") -> return TvOrder("forward"); has("rewind") -> return TvOrder("rewind")
                has("next", "skip") -> return TvOrder("next"); has("previous") -> return TvOrder("previous")
                has("settings", "menu", "options") -> return TvOrder("options"); has("picture mode") -> return TvOrder("picture_mode")
                has("screen") && has("black", "dark", "blank") -> return TvOrder("screen_off"); has("ok", "select", "enter", "click", "confirm") -> return TvOrder("ok")
                has("left") -> return TvOrder("left"); has("right") -> return TvOrder("right")
            }
            // "A bit more", "again": the last thing once more.
            if (last != null && (has("again", "repeat") || t == "more" || t == "bit more" || t == "more bit" || t == "bit")) return last.takeIf { it.action in setOf("watch", "volume", "channel_up", "channel_down", "up", "down", "left", "right", "next", "forward", "rewind", "back", "ok") }?.let { if (it.action == "volume" && it.value.toIntOrNull() != null && it.value[0].isDigit()) null else it }
            // "Turn it up", "louder": volume, unless they were moving about the screen.
            if (up || down) return if (last != null && last.action in setOf("up", "down", "left", "right", "ok") && t in setOf("up", "down")) TvOrder(t) else if (named && t in setOf("up", "down") && Regex("""\b(go|move|scroll|press)\b""").containsMatchIn(said)) TvOrder(t) else if (t in setOf("up", "down", "turn up", "turn down", "up do", "down do", "more up", "more down", "bit up", "bit down", "up bit", "down bit", "up more", "down more") || w.size <= 3) TvOrder("volume", if (up && !down) "up" else "down") else null
        }
        if (chained && n != null && last?.action == "volume" && w.size == 1) return TvOrder("volume", "$n")
        return null
    }

    /** The owner's own spelling of [part], as they said it, when it can be found in the sentence. */
    private fun keep(raw: String, part: String): String {
        val p = part.trim()
        val at = raw.lowercase().indexOf(p.lowercase())
        return (if (at >= 0) raw.substring(at, at + p.length) else p).trim().trim('.', ',', '!', '?')
    }
}
