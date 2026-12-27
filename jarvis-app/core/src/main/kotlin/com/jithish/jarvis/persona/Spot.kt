package com.jithish.jarvis.persona

import kotlinx.serialization.Serializable

/**
 * Where the character stands: the middle of it across and down the screen, 0 to 1, and how tall it is against
 * the screen's shorter side. The same three numbers mean the same place on any phone and any TV.
 */
@Serializable
data class Spot(val x: Float = 0.82f, val y: Float = 0.74f, val size: Float = 0.48f) {
    /** The nearest place where most of it can still be seen and caught again; [ratio] is the screen's width over its height. */
    fun kept(ratio: Float): Spot { val s = size.coerceIn(LEAST, MOST); val short = if (ratio < 1f) ratio else 1f; val high = s * short; val wide = high * WIDE / ratio
        return Spot(x.coerceIn(wide * 0.18f, 1f - wide * 0.18f), y.coerceIn(high * 0.35f, 1f - high * 0.28f), s) }
    /** Its box on a screen of [w] by [h]: left, top, width, height. */
    fun box(w: Int, h: Int): IntArray { val high = (size * minOf(w, h)).toInt(); val wide = (high * WIDE).toInt(); return intArrayOf((x * w - wide / 2f).toInt(), (y * h - high / 2f).toInt(), wide, high) }
    /** Standing in a corner or at an edge, wholly on the screen, a little in from the rim. */
    fun at(across: Float?, down: Float?, ratio: Float): Spot { val short = if (ratio < 1f) ratio else 1f; val high = size * short / 2; val wide = high * WIDE / ratio; fun put(v: Float, half: Float) = when { v < 0.34f -> half * 0.9f + 0.01f; v > 0.66f -> 1f - half * 0.9f - 0.01f; else -> 0.5f }
        return copy(x = across?.let { put(it, wide) } ?: x, y = down?.let { put(it, high) } ?: y) }

    /** Bigger or smaller by [by], with its head and feet still on the screen. */
    fun grown(by: Float, ratio: Float): Spot { val s = (size * by).coerceIn(LEAST, MOST); val short = if (ratio < 1f) ratio else 1f; val high = s * short / 2 * 0.96f; val wide = high * WIDE / ratio * 0.9f; return Spot(x.coerceIn(minOf(wide, 0.5f), maxOf(1f - wide, 0.5f)), y.coerceIn(minOf(high, 0.5f), maxOf(1f - high, 0.5f)), s) }

    companion object { /** Width of its picture against the height. */ const val WIDE = 0.8f; const val LEAST = 0.26f; const val MOST = 1.0f; val TV = Spot(0.87f, 0.70f, 0.52f) }
}

/** What the TV and the phone tell each other about the character on the TV. */
@Serializable
data class TvPerson(val on: Boolean = true, val who: String = "future", val x: Float = Spot.TV.x, val y: Float = Spot.TV.y, val size: Float = Spot.TV.size, /** Over other apps too. */ val over: Boolean = false, /** The TV lets it: "yes", "no", or "never" where the TV has no page for it. */ val may: String = "",
    /** The remote's arrows move it now. */ val moving: Boolean = false, /** Its version of this, so that the older of two never wins. */ val turn: Long = 0) {
    val spot get() = Spot(x, y, size)
    fun at(s: Spot) = copy(x = s.x, y = s.y, size = s.size)
}

/** Telling the character where to stand and what to do, in English and Tamil. */
sealed interface PersonAsk { val tv: Boolean
    data class Go(val across: Float?, val down: Float?, override val tv: Boolean) : PersonAsk
    data class Size(val bigger: Boolean, override val tv: Boolean) : PersonAsk
    data class Show(val on: Boolean, override val tv: Boolean) : PersonAsk
    data class Do(val what: String, override val tv: Boolean) : PersonAsk
    data class Be(val who: String, override val tv: Boolean) : PersonAsk
    companion object {
        private const val START = """^(?:hey |ok |okay )?(?:jarvis[, ]*)?(?:please )?(?:can you |could you )?(?:please )?"""; private const val END = """(?: please)?[ .!?]*$"""
        private val TV = Regex(""" ?,? ?\b(?:on|in|over) (?:the |my )?(?:tv|television|big screen)\b|டிவி(?:யில்|ல) ?""", RegexOption.IGNORE_CASE)
        private val GO = Regex(START + """(?:move|go|stand|come|step|shift|walk|jump|hop|sit)(?: over| yourself| back)?(?: up| down)?(?: to| at| on| in| into)?(?: the| my)? ?((?:top|upper|bottom|lower|middle|centre|center|left|right|corner|side|edge|hand|and|of|the|screen|up|down|here| )+)""" + END, RegexOption.IGNORE_CASE)
        private val AIMED = Regex("""\b(to|at|on|in|into|yourself|side|corner|edge|stand|sit)\b""")
        private val GO_TA = Regex("""^(?:ஜார்விஸ் ?)?((?:மேல|மேலே|கீழ|கீழே|இடது|வலது|நடுவில|நடுவில்|பக்கம்|பக்கத்தில்|ஓரம்|ஓரத்தில்| )+)(?:போ|வா|நில்|நில்லு)[ .!]*$""")
        private val BIG = Regex(START + """(?:(?:get|become|be|grow|make yourself|look)(?: a (?:bit|little))? ?(bigger|larger|taller|smaller|shorter|tiny|big|small)|(grow|shrink))(?: a (?:bit|little))?""" + END, RegexOption.IGNORE_CASE)
        private val HIDE = Regex(START + """(?:(?:hide|vanish|disappear)(?: yourself| the character)?|(?:go|step) away|get off (?:the |my )?screen|leave (?:the |my )?screen)""" + END, RegexOption.IGNORE_CASE)
        private val SHOW = Regex(START + """(?:show yourself|show me yourself|show the character|come (?:back|out)|where are you|come (?:back )?(?:to|on)(?:to)? (?:the |my )?(?:screen|phone)|let me see you|appear)""" + END, RegexOption.IGNORE_CASE)
        private val ACT = Regex(START + """(wave(?: at me| to me| hello)?|dance(?: for me)?|jump|hop|bow|clap(?: for me)?|cheer|give me a thumbs? up|thumbs up|shrug|give me a heart|make a heart|say hi with your hand)""" + END, RegexOption.IGNORE_CASE)
        private val BE = Regex(START + """(?:change (?:in)?to|switch to|be|become|turn into|bring) (?:the )?(gentleman|bright one|futurist)""" + END, RegexOption.IGNORE_CASE)

        /** What [said] asks of the character, or null when it is about something else. [onTv]: it was said to the TV. */
        fun parse(said: String, onTv: Boolean = false): PersonAsk? {
            if (said.length > 90) return null; val tv = onTv || TV.containsMatchIn(said); val t = TV.replace(said.trim(), " ").trim().trimEnd(',').replace(Regex(" +"), " "); if (t.isEmpty()) return null
            SHOW.find(t)?.let { return Show(true, tv) }; HIDE.find(t)?.let { return Show(false, tv) }
            BE.find(t)?.let { return Be(when (it.groupValues[1].lowercase()) { "gentleman" -> "classic"; "bright one" -> "bright"; else -> "future" }, tv) }
            BIG.find(t)?.let { m -> val w = (m.groupValues[1] + m.groupValues[2]).lowercase(); return Size(w in setOf("bigger", "larger", "taller", "big", "grow"), tv) }
            ACT.find(t)?.let { m -> val w = m.groupValues[1].lowercase(); return Do(when { "danc" in w -> "dance"; "jump" in w || "hop" in w -> "hop"; "bow" in w -> "bow"; "clap" in w -> "clap"; "cheer" in w -> "cheer"; "thumb" in w -> "thumb"; "shrug" in w -> "shrug"; "heart" in w -> "heart"; else -> "wave" }, tv) }
            val w = GO.find(t)?.let { it.value.lowercase() } ?: GO_TA.find(t)?.groupValues?.get(1) ?: return null; fun has(vararg k: String) = k.any { it in w }
            val mid = has("middle", "centre", "center", "நடு"); val left = has("left", "இடது"); val right = has("right", "வலது"); val top = has("top", "upper", " up", "மேல"); val low = has("bottom", "lower", " down", "கீழ")
            if (!mid && !left && !right && !top && !low) return null
            // "Go left" and "move down" on their own are for the TV's menu or the page in front, not for the character.
            if (GO_TA.find(t) == null && listOf(mid, left, right, top, low).count { it } < 2 && !AIMED.containsMatchIn(w)) return null
            return Go(if (left) 0f else if (right) 1f else if (mid) 0.5f else null, if (top) 0f else if (low) 1f else if (mid) 0.5f else null, tv)
        }
    }
}
