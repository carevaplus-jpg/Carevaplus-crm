package com.jithish.jarvis.core

/*
 * 3.2.0: writing on the screen. JARVIS writes a note, or draws a ring, an arrow, a line or a box over
 * whatever is there, to point something out. It lies on top like chalk on glass: the app under it
 * isn't touched, and it goes when the owner says so.
 */

enum class InkMark { WRITE, CIRCLE, ARROW, UNDERLINE, BOX, TICK }

/** One thing to put on the glass. [text] is what to write, or the label beside a drawing; [target] the words on the screen it's about. */
data class Ink(val mark: InkMark, val text: String = "", val target: String = "", /** top, middle or bottom, for a note. */ val where: String = "")

object InkTalk {
    sealed class Order { data class Put(val ink: Ink) : Order(); data object Wipe : Order() }

    private const val LEAD = """^(?:(?:hey )?jarvis[,.!]?\s*)?(?:please |can you |could you )?"""
    private const val GLASS = """(?:on|onto|over|across) (?:the |my )?(?:phone(?:'s)? )?(?:screen|display)"""
    private const val SPOT = """(?:,? ?(?:at|on|near|in) (?:the )?(top|middle|centre|center|bottom)(?: of (?:the |my )?(?:screen|display))?)?"""
    private fun r(s: String) = Regex(LEAD + s + """[\s.!]*(?:please)?[\s.!]*$""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val write = r("""(?:write|put|show|scribble|note)(?: down)? (?:the words? )?["'“”‘’]?(.{1,200}?)["'“”‘’]? $GLASS$SPOT""")
    private val writeOn = r("""write $GLASS$SPOT[,:]? ["'“”‘’]?(.{1,200}?)["'“”‘’]?""")
    private val writeAt = r("""(?:write|put|show|scribble|note)(?: down)? (?:the words? )?["'“”‘’]?(.{1,200}?)["'“”‘’]? (?:at|on|near|in) (?:the )?(top|middle|centre|center|bottom) of (?:the |my )?(?:phone(?:'s)? )?(?:screen|display)""")
    private val tamil = r("""(?:screen|ஸ்கிரீன்|திரை)(?:[- ]?(?:la|ல|யில்))? ["'“”‘’]?(.{1,200}?)["'“”‘’]? (?:(?:nu |னு |என்று )?(?:ezhudhu|ezhuthu|eludhu|எழுது)(?:nga|ங்க|ங்கள்)?)""")
    private val ring = r("""(?:circle|draw a (?:circle|ring) (?:around|round|on)|put a (?:circle|ring) (?:around|round|on)|ring) (?:the )?(.{1,60}?)(?: $GLASS)?""")
    private val arrow = r("""(?:draw|put) an? (?:big |red |purple )?arrow (?:to|at|on|towards|pointing (?:to|at)) (?:the )?(.{1,60}?)(?: $GLASS)?""")
    private val line = r("""(?:underline|draw a line under|highlight) (?:the )?(.{1,60}?)(?: $GLASS)?""")
    private val box = r("""(?:draw|put) a (?:box|square|rectangle|frame) (?:around|round|on) (?:the )?(.{1,60}?)(?: $GLASS)?""")
    private val tick = r("""(?:draw|put) a (?:tick|check ?mark) (?:on|by|next to|beside|near) (?:the )?(.{1,60}?)(?: $GLASS)?""")
    private val wipe = r("""(?:(?:clear|wipe|erase|clean|rub out|remove|take (?:off|away)|get rid of) (?:off )?(?:all )?(?:of )?(?:the |my |your |that |those |this )?(?:screen|display|glass|writing|drawings?|marks?|markings?|ink|notes?|arrows?|circles?|rings?|box|lines?)(?: (?:off|from|on) (?:the |my )?(?:screen|display))?(?: clean)?|(?:clear|wipe|erase) (?:it|that|everything)(?: off)?|(?:screen|ezhuthu|எழுத்து|ஸ்கிரீன்)(?:-?ai|ஐ)? (?:clear pannu|azhi|அழி|துடை)(?:nga|ங்க)?)""")
    private val fromHere = Regex("""^(?:me|this|that|it|us|out)$""", RegexOption.IGNORE_CASE)

    /** [marked]: something of JARVIS's is on the screen now. Without that, "remove the notes" is about something else. */
    fun parse(text: String, marked: Boolean = false): Order? {
        val t = text.trim(); if (t.length !in 4..260) return null
        if (marked && wipe.matches(t)) return Order.Wipe
        writeOn.matchEntire(t)?.let { return Order.Put(Ink(InkMark.WRITE, it.groupValues[2].trim(), where = spot(it.groupValues[1]))) }
        (write.matchEntire(t) ?: writeAt.matchEntire(t))?.takeIf { !Regex("""^(?:me |a |an |the )?(?:message|email|letter|reply|translator|picture|photo|menu|time|brightness|keyboard)\b""", RegexOption.IGNORE_CASE).containsMatchIn(it.groupValues[1]) }?.let { return Order.Put(Ink(InkMark.WRITE, it.groupValues[1].trim(), where = spot(it.groupValues[2]))) }
        tamil.matchEntire(t)?.let { return Order.Put(Ink(InkMark.WRITE, it.groupValues[1].trim())) }
        for ((x, m) in listOf(ring to InkMark.CIRCLE, arrow to InkMark.ARROW, line to InkMark.UNDERLINE, box to InkMark.BOX, tick to InkMark.TICK)) x.matchEntire(t)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() && !fromHere.matches(it) }?.let { return Order.Put(Ink(m, target = it.trim('"', '\'', '“', '”'))) }
        return null
    }

    private fun spot(s: String) = when (s.lowercase()) { "top" -> "top"; "bottom" -> "bottom"; "" -> ""; else -> "middle" }

    /** The brain's way in: the mark_screen tool. */
    fun of(c: ToolCall): Order? {
        val text = c.str("text").orEmpty().trim().take(240); val target = c.str("target").orEmpty().trim().take(80)
        val m = when (c.str("what").orEmpty().trim().lowercase().replace('_', ' ')) {
            "clear", "wipe", "erase", "remove" -> return Order.Wipe
            "circle", "ring" -> InkMark.CIRCLE; "arrow", "point" -> InkMark.ARROW; "underline", "highlight", "line" -> InkMark.UNDERLINE; "box", "frame" -> InkMark.BOX; "tick", "check" -> InkMark.TICK
            else -> InkMark.WRITE
        }
        if (m == InkMark.WRITE && text.isEmpty() || m != InkMark.WRITE && target.isEmpty()) return null
        return Order.Put(Ink(m, text, target, spot(c.str("where").orEmpty().trim())))
    }

    /** What's on the screen that [target] means: the same words first, then the likeliest, the smallest when several hold it. */
    fun find(view: ScreenView, target: String): UiNode? {
        fun norm(s: String) = s.lowercase().replace(Regex("""[^\p{L}\p{M}\p{N}₹.% ]"""), " ").replace(Regex("""\s+"""), " ").trim()
        val w = norm(target); if (w.isEmpty()) return null
        val short = w.replace(Regex(""" (?:button|icon|tab|link|field|box|text|word|line|price|amount|option|switch)$"""), "")
        fun score(n: UiNode): Int { val l = norm(n.label); return when { l.isEmpty() || n.right <= n.left || n.bottom <= n.top -> 0; l == w || l == short -> 100; l.startsWith("$short ") -> 80; " $l ".contains(" $short ") -> 70; short.length >= 4 && l.contains(short) -> 50; l.length >= 4 && " $w ".contains(" $l ") -> 40; else -> 0 } }
        return view.nodes.map { it to score(it) }.filter { it.second > 0 }.sortedWith(compareByDescending<Pair<UiNode, Int>> { it.second }.thenBy { (it.first.right - it.first.left).toLong() * (it.first.bottom - it.first.top) }).firstOrNull()?.first
    }

    fun said(ink: Ink, found: Boolean): String = when {
        ink.mark == InkMark.WRITE && (ink.target.isBlank() || found) -> "It's on your screen. Say \"clear the screen\" when you've read it."
        !found -> "I couldn't find \"${ink.target}\" on the screen, so I've drawn nothing."
        else -> "${when (ink.mark) { InkMark.CIRCLE -> "Circled"; InkMark.ARROW -> "There's the arrow to"; InkMark.UNDERLINE -> "Underlined"; InkMark.BOX -> "Boxed"; else -> "Ticked" }} ${ink.target}."
    }
}
