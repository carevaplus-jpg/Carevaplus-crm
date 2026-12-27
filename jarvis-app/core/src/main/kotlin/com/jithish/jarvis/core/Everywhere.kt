package com.jithish.jarvis.core

/*
 * 3.4.0: JARVIS works in the open whatever it's asked. Its shortcuts (opening an app, a message, a switch, an
 * alarm) show the same light, arrow and words as a job worked by hand; a job whose words say it all is done
 * from those words, with no thought in between; and a job in an app goes straight to work.
 */

/** Where the arrow goes while a shortcut works, when there's nothing on the page to point at yet. */
enum class ShowSpot { MIDDLE, TOP, LOW }

/** What the owner sees while a shortcut works, and when it has worked. */
data class Shown(val doing: String, val done: String, val at: ShowSpot = ShowSpot.MIDDLE)

object Showing {
    private fun cap(s: String?) = s.orEmpty().trim().replaceFirstChar { it.uppercase() }.let { if (it.length > 22) it.take(21).trimEnd() + "…" else it }

    /** Null for what doesn't happen on this phone's screen, and for what shows its own work. */
    fun of(c: ToolCall): Shown? = when (c.name) {
        Tools.OPEN_APP -> cap(c.str("name")).let { Shown("Opening $it", "$it is open") }
        Tools.CALL -> cap(c.str("who")).let { Shown("Calling $it", "Calling $it") }
        Tools.MESSAGE -> cap(c.str("to")).let { Shown("Writing to $it", "Sent to $it", ShowSpot.LOW) }
        Tools.ALARM -> Shown("Setting the alarm", "Alarm set")
        Tools.TIMER -> Shown("Starting the timer", "Timer running")
        Tools.WEB -> Shown("Searching", "Here it is", ShowSpot.TOP)
        Tools.NAVIGATE -> Shown("Finding the way", "On the map")
        Tools.MUSIC -> Shown("Finding ${cap(c.str("query"))}", "Here it is")
        Tools.TORCH -> if (on(c) != false) Shown("Torch on", "Torch is on", ShowSpot.TOP) else Shown("Torch off", "Torch is off", ShowSpot.TOP)
        Tools.MEDIA -> cap(c.str("action")).let { Shown(it, it) }
        Tools.VOLUME -> Shown("Volume", "Volume set", ShowSpot.TOP)
        Tools.DND -> Shown("Do Not Disturb", "Do Not Disturb set", ShowSpot.TOP)
        Tools.PHONE_SWITCH -> cap(c.str("what")).let { w -> val s = on(c)?.let { if (it) " on" else " off" }.orEmpty(); Shown("$w$s", "$w$s", ShowSpot.TOP) }
        // The screen goes dark, or into the picture, so nothing is drawn over it.
        Tools.PHONE_CONTROL -> when (c.str("action")?.lowercase()) { "home" -> Shown("Going home", "Home"); "back" -> Shown("Going back", "Back"); "recents" -> Shown("Your open apps", "Your open apps"); else -> null }
        Tools.SCREEN_ACTION -> when (c.str("action")?.lowercase()) {
            "tap" -> cap(c.str("text")).let { Shown(it, it) }; "type" -> Shown("Typing", "Typed", ShowSpot.LOW); "scroll_down", "scroll_up" -> Shown("Scrolling", "Scrolled")
            "back" -> Shown("Going back", "Back"); "home" -> Shown("Going home", "Home"); "notifications" -> Shown("Notifications", "Notifications", ShowSpot.TOP); else -> null }
        Tools.READ_SCREEN, Tools.SCREEN_SENSE, Tools.TRANSLATE_SCREEN -> Shown("Reading the screen", "Read")
        Tools.NOTIFICATIONS -> Shown("Reading your notifications", "Read", ShowSpot.TOP)
        Tools.OPEN_FILE -> cap(c.str("name")).let { Shown("Opening $it", "$it is open") }
        else -> null
    }

    private fun on(c: ToolCall): Boolean? = when (c.str("on")?.lowercase()) { "true", "on", "yes" -> true; "false", "off", "no" -> false; else -> null }

    /** The word beside the arrow once it's over. */
    fun end(s: Shown, out: String): String = when {
        ToolTalk.failed(out) || Regex("""^(?:okay, i|please unlock|that didn't)""", RegexOption.IGNORE_CASE).containsMatchIn(out) -> "Not done"
        out.trimEnd().endsWith("?") -> "Asking you"
        s.done.startsWith("Sent to") && !out.startsWith("Sent") -> "Over to you"
        else -> s.done
    }
}

/** One thing the owner's words ask for that needs no thinking. */
sealed class Wish {
    data class Open(val app: String) : Wish()
    data class Press(val words: String) : Wish()
    data class Find(val query: String) : Wish()
    data class Write(val text: String) : Wish()
    data class Flip(val words: String, val on: Boolean) : Wish()
    data class Scroll(val down: Boolean) : Wish()
    data object Back : Wish()
    data object Home : Wish()
}

/** [rest]: there's more in the words than this, which needs a thought once this is done. */
data class Plain(val wishes: List<Wish>, val rest: Boolean)

object PlainWords {
    private fun r(p: String) = Regex("^(?:$p)$", RegexOption.IGNORE_CASE)
    private val lead = Regex("""^\W*(?:(?:hey\s+)?jarvis\W+)?(?:(?:please|can you|could you|will you|now|ok|okay|just)\s+)*""", RegexOption.IGNORE_CASE)
    private val tail = Regex("""[\s.!,]*(?:\b(?:please|for me|now|sir)\b[\s.!,]*)*$""", RegexOption.IGNORE_CASE)
    private val cut = Regex("""\s*,\s*(?:and\s+)?(?:then\s+)?|\s+and\s+then\s+|\s+then\s+|\s+and\s+""", RegexOption.IGNORE_CASE)
    /** Which one is meant can't be told from the words alone. */
    private val vague = Regex("""\b(?:first|second|third|last|next|latest|newest|oldest|top|any|some|something|it|its|that|this|these|those|one|him|her|his|them|same|other|another|best|cheapest|random|results?|video|song|photo|picture|everything|all|my \w+'s|who|which|whatever)\b""", RegexOption.IGNORE_CASE)
    private val open = r("""(?:open|launch|start|go to|go into|go in|enter|show(?: me)?)\s+(?:up\s+)?(?:the\s+|my\s+)?(.+)""")
    private val inPage = r("""(.+?)(?:\s+(?:page|section|tab|option|menu))?\s+(?:in|under|inside|of|from)\s+(?:the\s+|my\s+)?(.+?)\s+settings?(?:\s+page)?""")
    private val page = r("""(.+?)\s+settings?(?:\s+(?:page|section|menu))?""")
    private val press = r("""(?:tap|press|click|hit|select|choose)\s+(?:on\s+)?(?:the\s+)?["“']?(.+?)["”']?(?:\s+(?:button|tab|icon|option|key))?""")
    private val find = r("""(?:search|look|find|search up|look up)\s*(?:for\s+|up\s+)?["“']?(.+?)["”']?""")
    private val findIn = r("""(?:search|look|find)\s*(?:for\s+|up\s+)?["“']?(.+?)["”']?\s+(?:on|in|inside)\s+(?:the\s+)?(.+?)""")
    private val inFind = r("""search\s+(?:in\s+|on\s+)?(?:the\s+)?(.+?)\s+for\s+["“']?(.+?)["”']?""")
    private val quoted = r("""(?:type|write|enter)\s+["“'](.+)["”']""")
    private val typed = r("""type\s+(?:in\s+)?(.+)""")
    private val flip = r("""(?:turn|switch|put)\s+(on|off)\s+(?:the\s+)?(.+)""")
    private val flipped = r("""(?:turn|switch|put)\s+(?:the\s+)?(.+?)\s+(on|off)""")
    private val scroll = r("""scroll\s+(up|down)(?:\s+(?:a bit|a little))?|scroll""")
    private val back = r("""go\s+back|back"""); private val home = r("""go\s+(?:to\s+)?(?:the\s+)?home(?:\s+screen)?|home""")
    /** A part that starts like this asks for something of its own; it isn't the end of the part before it. */
    private val verb = Regex("""^(?:open|launch|start|go|search|look|find|tap|press|click|hit|select|choose|type|write|enter|turn|switch|put|scroll|back|tell|see|check|watch|show|read|let|give|get|wait|say|pick|use|take|keep|leave|mark|reply|send|share|post|like|play|pause|stop|call|message|set|change|make|add|remove|delete|buy|order|book|pay|save|copy|paste|download|upload|follow|subscribe|if|when|until|ask|do|don't|close|sort|filter|compare|count|note|remember|remind|zoom|swipe|move|create|edit|attach|log|sign|update|install|uninstall|comment|unfollow|unsubscribe|fill|submit|translate|clear|clean|cancel|connect|scan|record|print|report|block|join|mute|unmute|capture|click)\b""", RegexOption.IGNORE_CASE)

    /** A part that asks for something by itself. */
    fun asks(part: String) = verb.containsMatchIn(part.trim())
    private val web = Regex("""^(?:https?://|www\.)?[\p{L}\p{N}-]+(?:\.[\p{L}\p{N}-]+)*\.(?:com|in|org|net|co|io|ai|app|dev|gov|edu|info|me|tv|shop|store)(?:/\S*)?$""", RegexOption.IGNORE_CASE)
    /** "carevaplus.com": an address on the web, not a place on the map. */
    fun site(s: String) = web.matches(s.trim().trimEnd('.'))
    private fun name(s: String) = s.trim().trim('.', ',', '!', '?', '"', '“', '”', '\'').trim()
    /** Words that could stand on a button. */
    private fun button(s: String): String? = name(s).replace(Regex("""^(?:the|my)\s+""", RegexOption.IGNORE_CASE), "").replace(Regex("""\s+(?:button|tab|icon|page|section|menu|option)$""", RegexOption.IGNORE_CASE), "").takeIf { it.length in 1..40 && it.split(' ').size <= 5 && !vague.containsMatchIn(it) }
    private fun app(s: String, isApp: (String) -> Boolean): String? = name(s).let { n -> listOf(n, n.replace(Regex("""\s+app$""", RegexOption.IGNORE_CASE), "")).firstOrNull { it.length > 1 && isApp(it) } }

    private fun one(c: String, before: List<Wish>, isApp: (String) -> Boolean): List<Wish>? {
        val opened = (before.lastOrNull { it is Wish.Open } as? Wish.Open)?.app
        fun within(name: String): List<Wish> = if (opened.equals(name, true)) emptyList() else listOf(Wish.Open(name))
        scroll.matchEntire(c)?.let { return listOf(Wish.Scroll(!it.groupValues[1].equals("up", true))) }
        if (back.matches(c)) return listOf(Wish.Back)
        if (home.matches(c)) return listOf(Wish.Home)
        open.matchEntire(c)?.groupValues?.get(1)?.let { what ->
            app(what, isApp)?.let { return listOf(Wish.Open(it)) }
            if (site(what)) return if (opened == null) null else listOf(Wish.Find(name(what)))
            // "open Instagram reels": the app, and a place in it. An app's own settings are somewhere different in each.
            if (!Regex("""\bsettings?\b""", RegexOption.IGNORE_CASE).containsMatchIn(what)) HeadStart.starts(what, isApp)?.let { (a, next) -> if (next != null && next != "," && !a.equals("settings", true)) return button(name(what).drop(a.length).trim().removePrefix("app ").trim())?.let { within(a) + Wish.Press(it) } }
            if (isApp("Settings")) {
                inPage.matchEntire(what)?.let { m -> val a = button(m.groupValues[1]); val b = button(m.groupValues[2]); return if (a == null || b == null) null else if (isApp("$b settings")) within("$b settings") + Wish.Press(a) else if (b.equals("phone", true)) within("Settings") + Wish.Press(a) else within("Settings") + Wish.Press(b) + Wish.Press(a) }
                page.matchEntire(what)?.let { m -> if (app(m.groupValues[1], isApp) != null) return null; return button(m.groupValues[1])?.let { if (opened != null && !opened.equals("settings", true)) null else within("Settings") + Wish.Press(it) } }
            }
            return if (before.isEmpty()) null else button(what)?.let { listOf(Wish.Press(it)) }
        }
        press.matchEntire(c)?.let { m -> return button(m.groupValues[1])?.let { listOf(Wish.Press(it)) } }
        inFind.matchEntire(c)?.let { m -> app(m.groupValues[1], isApp)?.let { return within(it) + Wish.Find(name(m.groupValues[2])) } }
        findIn.matchEntire(c)?.let { m -> app(m.groupValues[2], isApp)?.let { a -> return if (vague.containsMatchIn(m.groupValues[1]) && m.groupValues[1].split(' ').size < 3) null else within(a) + Wish.Find(name(m.groupValues[1])) } }
        // With no app named or open, a search is for the web, which has its own way.
        find.matchEntire(c)?.let { m -> val q = name(m.groupValues[1]); return if (opened == null || q.length !in 2..80 || q.split(' ').size < 3 && vague.containsMatchIn(q)) null else listOf(Wish.Find(q)) }
        quoted.matchEntire(c)?.let { return listOf(Wish.Write(it.groupValues[1])) }
        typed.matchEntire(c)?.let { m -> return if (vague.containsMatchIn(m.groupValues[1])) null else listOf(Wish.Write(m.groupValues[1])) }
        if (opened != null) {
            flip.matchEntire(c)?.let { m -> return button(m.groupValues[2])?.let { listOf(Wish.Flip(it, m.groupValues[1].equals("on", true))) } }
            flipped.matchEntire(c)?.let { m -> return button(m.groupValues[1])?.let { listOf(Wish.Flip(it, m.groupValues[2].equals("on", true))) } }
        }
        return null
    }

    /** What [words] plainly ask for, in order; null when the first part already needs a thought. */
    fun parse(words: String, isApp: (String) -> Boolean): Plain? {
        val t = tail.replace(lead.replaceFirst(words.trim(), ""), "").trim()
        if (t.isEmpty() || t.length > 200 || t.endsWith("?")) return null
        // The words of a message can hold anything, so a job with quoted text is only read when it's one part.
        val cuts = cut.findAll(t).filter { m -> t.take(m.range.first).count { it == '"' || it == '“' || it == '”' } % 2 == 0 }.toList()
        val parts = mutableListOf<String>(); val joins = mutableListOf(""); var from = 0
        for (m in cuts) { parts += t.substring(from, m.range.first).trim(); joins += m.value; from = m.range.last + 1 }
        parts += t.substring(from).trim()
        val out = mutableListOf<Wish>()
        for ((i, p) in parts.withIndex()) {
            if (p.isEmpty()) return null
            val got = one(p, out, isApp)
            if (got != null) { out += got; continue }
            // "chicken and egg biryani", "Sound and vibration": the same thing goes on.
            val last = out.lastOrNull()
            if (last != null && !verb.containsMatchIn(p) && p.split(' ').size <= 5) {
                val more = joins[i] + p
                out[out.size - 1] = when (last) { is Wish.Find -> Wish.Find(last.query + more); is Wish.Press -> Wish.Press(last.words + more); is Wish.Write -> Wish.Write(last.text + more); else -> return Plain(out, true).takeIf { out[0] is Wish.Open } }
                continue
            }
            return Plain(out.toList(), true).takeIf { out.isNotEmpty() && out[0] is Wish.Open }
        }
        return Plain(out, false).takeIf { out.isNotEmpty() }
    }
}

/** Finds a thing on the screen by the words on it: one plain thing, or nothing. */
object OnPage {
    private fun norm(s: String) = s.lowercase().replace('&', ' ').replace(Regex("""\band\b"""), " ").replace(Regex("""[^\p{L}\p{M}\p{N}]+"""), " ").trim()

    fun one(v: ScreenView, words: String): UiNode? {
        val w = norm(words); if (w.isEmpty()) return null
        val all = v.nodes.filter { it.label.isNotBlank() && it.label.length <= 90 && !it.editable }.map { it to norm(it.label) }
        fun pick(l: List<UiNode>): UiNode? { val f = l.filter { it.clickable }.ifEmpty { l }; return if (f.size == 1) f[0] else if (f.isEmpty()) null else Chain.nested(f)?.let(v::node) }
        val same = all.filter { it.second == w }.map { it.first }
        if (same.isNotEmpty()) return pick(same)
        return pick(all.filter { it.second.startsWith("$w ") && it.second.length <= w.length + 26 }.map { it.first })
    }

    /** The on/off button that belongs to [words]: on the same row, or carrying the words itself. */
    fun switch(v: ScreenView, words: String): UiNode? {
        val all = v.nodes.filter { it.checked != null }; val row = one(v, words)
        if (row?.checked != null) return row
        if (row == null) return null
        val mid = (row.top + row.bottom) / 2
        return all.filter { mid in it.top..it.bottom || (it.top + it.bottom) / 2 in row.top..row.bottom }.let { l -> if (l.size > 1) Chain.nested(l)?.let(v::node) else l.firstOrNull() }
    }

    private val searchWord = Regex("""^(?:search|find|தேடு)\b.{0,40}$""", RegexOption.IGNORE_CASE); private val searchId = Regex("""search|query|url_bar""", RegexOption.IGNORE_CASE)
    fun searchBox(v: ScreenView) = v.nodes.filter { it.editable && !it.password }.let { l -> l.filter { searchWord.containsMatchIn(it.label) || searchId.containsMatchIn(it.viewId) }.let { s -> if (s.size == 1) s[0] else null } ?: l.singleOrNull() }
    fun searchButton(v: ScreenView) = v.nodes.filter { it.clickable && !it.editable && (searchWord.containsMatchIn(it.label) || searchId.containsMatchIn(it.viewId.substringAfterLast('/'))) }.minByOrNull { it.top }
}

/** Does a [plain] job step by step from the words alone. When the screen isn't as the words say, it steps aside and the brain takes over from there. */
class PlainJob(private val plain: Plain, /** Whether this app (by name) is the package in front; null when that can't be told. */ private val front: (String, String) -> Boolean?) {
    var over = false; private set
    /** Steps done without a thought. */
    var steps = 0; private set
    private var at = 0; private var stage = 0; private var scrolls = 0; private var before: Int? = null; private var asked = false; private var again = 0
    /** Another hand, word or idea has come in between. */
    fun leave() { over = true }
    /** The app was opened already, before the first look. */
    fun opened(app: String) { if ((plain.wishes.getOrNull(at) as? Wish.Open)?.app.equals(app, true)) asked = true }
    private fun on() { at++; stage = 0; scrolls = 0; asked = false; again = 0 }
    private fun go(s: AgentStep): AgentMove { steps++; again = 0; return AgentMove(s) }

    /** 4.1.0: whether there's a thing to look out for next, and that thing on [v] once it's there. */
    val aims: Boolean get() = !over && when (plain.wishes.getOrNull(at)) { is Wish.Press, is Wish.Flip, is Wish.Find, is Wish.Write -> true; else -> false }
    fun aim(v: ScreenView): UiNode? = when (val w = plain.wishes.getOrNull(at)) {
        is Wish.Press -> OnPage.one(v, w.words)
        is Wish.Flip -> OnPage.switch(v, w.words)
        is Wish.Write -> v.nodes.filter { it.editable && !it.password }.singleOrNull()
        is Wish.Find -> OnPage.searchBox(v) ?: if (stage == 0) OnPage.searchButton(v) else null
        else -> null
    }

    /** The next step on [v]; null once it's the brain's turn. [AgentStep.Done] when all of it is done. */
    fun next(v: ScreenView): AgentMove? {
        if (over) return null
        while (true) {
            val w = plain.wishes.getOrNull(at)
            if (w == null) {
                // The last press has to have done something. A slow page gets a moment, and then it's worth a thought.
                val still = before != null && before == v.fingerprint()
                if (still) wait(v)?.let { return it }
                over = true
                return if (plain.rest || still) null else AgentMove(AgentStep.Done(""))
            }
            when (w) {
                is Wish.Open -> { val there = front(w.app, v.app); if (there == true || there == null && asked) { on(); before = null; continue }
                    if (asked) return wait(v) ?: stop(); asked = true; return go(AgentStep.OpenApp(w.app)) }
                is Wish.Press -> { OnPage.one(v, w.words)?.let { n -> on(); before = v.fingerprint(); return go(AgentStep.Tap(n.id)) }; return further(v) }
                is Wish.Flip -> { val s = OnPage.switch(v, w.words) ?: return further(v)
                    if (s.checked == w.on) { on(); before = null; continue }
                    if (asked) return wait(v) ?: stop(); asked = true; return go(AgentStep.Tap(s.id)) }
                is Wish.Scroll -> { on(); before = null; return go(AgentStep.Scroll(w.down)) }
                Wish.Back -> { on(); before = null; return go(AgentStep.Back) }
                Wish.Home -> { on(); before = null; return go(AgentStep.Home) }
                is Wish.Write -> { val b = v.nodes.filter { it.editable && !it.password }.singleOrNull() ?: return stop(); on(); before = null; return go(AgentStep.Type(b.id, w.text)) }
                is Wish.Find -> {
                    if (stage < 2) OnPage.searchBox(v)?.let { stage = 2; return go(AgentStep.Type(it.id, w.query, enter = true)) }
                    if (stage == 0) { val b = OnPage.searchButton(v) ?: return wait(v) ?: stop(); stage = 1; return go(AgentStep.Tap(b.id)) }
                    if (stage == 1) return wait(v) ?: stop()
                    // Some apps want one of their own suggestions pressed.
                    if (v.keyboard) { val s = v.nodes.firstOrNull { it.clickable && !it.editable && it.label.equals(w.query, true) }; on(); before = null; if (s != null) return go(AgentStep.Tap(s.id)); return stop() }
                    on(); before = null; continue
                }
            }
        }
    }

    private fun stop(): AgentMove? { over = true; return null }
    /** A page that's still coming in gets a second look. */
    private fun wait(v: ScreenView): AgentMove? = if (again++ < 1) AgentMove(AgentStep.Wait(1)) else null
    /** Not on this part of the page: down it, as long as it goes. */
    private var seen = 0
    private fun further(v: ScreenView): AgentMove? {
        val print = v.nodes.joinToString("|") { "${it.label}${it.top}" }.hashCode()
        // 4.1.0: a slow phone may still show the page from before the press or the scroll. It's looked at once more before it's taken for the end.
        if (before != null && before == v.fingerprint() || scrolls > 0 && print == seen || v.nodes.none { it.scrollable }) wait(v)?.let { return it }
        if (scrolls > 0 && print == seen || scrolls >= 6 || v.nodes.none { it.scrollable }) return stop()
        seen = print; scrolls++; return go(AgentStep.Scroll(true))
    }
}

/** A job inside an app the owner named, which goes straight to work instead of first being talked over. */
object Straight {
    /** Words about another time, or about something said before. */
    private val other = Regex("""\b(?:earlier|before|yesterday|tomorrow|tonight|later|every(?:day)?|daily|when(?:ever)?|if|unless|until|remind|schedule|mission|you (?:said|told|made|found)|i (?:said|told|sent|gave))\b|\b(?:at|in|after) \d""", RegexOption.IGNORE_CASE)
    /** Words that lean on the talk so far; on a page that's open they mean what's there. */
    private val leans = Regex("""\b(?:it|him|her|them|that|this|those|these|same|there|again)\b""", RegexOption.IGNORE_CASE)
    private val here = Regex("""^\W*(?:(?:hey\s+)?jarvis\W+)?(?:(?:please|can you|could you|now|just)\s+)*(?:(?:double |long )?(?:tap|press|click)|scroll|swipe|select|like|unlike|follow|unfollow|subscribe|unsubscribe|comment|skip|zoom|fill|type|(?:close|delete|share|save|reply to|forward|download|copy|open|play|accept|reject|report|pin|archive) (?:this|that|the (?:first|second|third|fourth|last|next|top|latest)))\b""", RegexOption.IGNORE_CASE)
    private val elsewhere = Regex("""\b(?:tv|television|computer|pc|laptop|desktop|weather|calendar)\b""", RegexOption.IGNORE_CASE)
    private val fine = setOf(Tools.LIVE, Tools.OPEN_APP, Tools.WEB_LOOKUP, Tools.REMEMBER, Tools.SCREEN_ACTION, Tools.SCREEN_SENSE, Tools.READ_SCREEN, Tools.TRANSLATE_SCREEN, Tools.WEB, Tools.TV, Tools.MUSIC, Tools.MEDIA, Tools.FIND_FILES, Tools.READ_FILE, Tools.OPEN_FILE, Tools.REMEMBER_PERSON)

    /** [taken]: apps with a door of their own, or ones JARVIS may only open. [over]: another app is in front, so "this" is what's on it. */
    fun job(text: String, isApp: (String) -> Boolean, over: Boolean = false, taken: (String) -> Boolean = { false }): Boolean {
        val t = text.trim()
        if (t.length !in 4..300 || t.endsWith("?") || !Wants.onPhone(t) || other.containsMatchIn(t) || elsewhere.containsMatchIn(t)) return false
        // A shortcut that knows what it's opening is quicker still. "Open the Display settings" isn't the name of an app.
        Orders.all(t)?.let { o -> if (o.none { it.name == Tools.OPEN_APP && !isApp(it.str("name").orEmpty()) }) return false }
        val plain = PlainWords.parse(t, isApp)
        val app = HeadStart.app(t, isApp)
        if (app == null || plain?.rest == false) return if (plain != null && !plain.rest) plain.wishes.none { it is Wish.Open && taken(it.app) } && (over || plain.wishes[0] is Wish.Open) else over && here.containsMatchIn(t)
        return Wants.done(t) && !leans.containsMatchIn(t) && !taken(app) && Toolbox.pick(t.replace(app, "", ignoreCase = true)).all { it in fine }
    }
}
