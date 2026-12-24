package com.jithish.jarvis.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/*
 * 3.2.0: a keyboard in the air. The front camera follows the hands; a fingertip hovers over glowing
 * keys, and a quick tap of the finger or a pinch presses one. Everything that decides what was meant
 * is here, so it can be tested without a phone: smoothing, where the finger points, what counts as a
 * press, which key it was, and which word is likely.
 */

/** Smooths a shaky value without making it lag: still hands get a lot of smoothing, quick ones hardly any (the "1 euro" filter). */
class Steady(private val still: Float = 1.5f, private val quick: Float = 11f) {
    private var x = 0f; private var at = 0L; private var on = false
    var speed = 0f; private set
    fun feed(v: Float, ms: Long): Float {
        if (!on || ms - at > 400) { on = true; x = v; speed = 0f; at = ms; return x }
        val dt = max(ms - at, 1) / 1000f; at = ms
        speed += part(3.2f, dt) * ((v - x) / dt - speed)
        x += part(still + quick * abs(speed), dt) * (v - x)
        return x
    }
    private fun part(cut: Float, dt: Float): Float { val r = 2f * PI.toFloat() * cut * dt; return r / (r + 1f) }
}

/** One hand as the camera sees it, already mirrored. All in parts of the picture's height, so sideways and up count the same. */
data class AirHand(
    val tipX: Float, val tipY: Float, val thumbX: Float, val thumbY: Float,
    /** The first finger's knuckle and the wrist. */ val baseX: Float, val baseY: Float, val wristX: Float, val wristY: Float,
    /** Wrist to middle knuckle: how big the hand looks. */ val size: Float,
    /** All 21 joints, x then y, only to draw the hand. */ val joints: FloatArray = FloatArray(0),
) {
    /** Thumb to finger, in hands: about 1 when open, 0.2 when they touch. */
    val gap: Float get() = hypot(tipX - thumbX, tipY - thumbY) / size
    /** How far the fingertip hangs below its knuckle, in hands: it jumps when the finger taps, not when the hand moves. */
    val droop: Float get() = (tipY - baseY) / size

    companion object {
        /** [at] gives joint i's x and y in parts of the picture's width and height; [wide] is width over height. */
        fun of(wide: Float, at: (Int) -> Pair<Float, Float>): AirHand {
            val j = FloatArray(42); for (i in 0..20) { val (x, y) = at(i); j[i * 2] = (1f - x) * wide; j[i * 2 + 1] = y }
            fun x(i: Int) = j[i * 2]
            fun y(i: Int) = j[i * 2 + 1]
            return AirHand(x(8), y(8), x(4), y(4), x(5), y(5), x(0), y(0), hypot(x(9) - x(0), y(9) - y(0)).coerceAtLeast(0.02f), j)
        }
    }
}

/** A key: where it is on the board (0 to 1 both ways) and what it does. */
data class AirKey(val id: String, val x: Float, val y: Float, val w: Float, val h: Float, val label: String = id) {
    val cx: Float get() = x + w / 2; val cy: Float get() = y + h / 2
    val types: Boolean get() = id.length == 1
    fun holds(px: Float, py: Float, by: Float = 0f) = px >= x - w * by && px <= x + w * (1 + by) && py >= y - h * by && py <= y + h * (1 + by)
}

object AirBoard {
    const val BACK = "back"; const val ENTER = "enter"; const val SPACE = "space"; const val SHIFT = "shift"; const val PAGE = "page"; const val CLOSE = "close"; const val WORD = "word"
    private const val ROWS = 5f

    val letters: List<AirKey> = page("qwertyuiop", "asdfghjkl", "zxcvbnm", "123", ",", ".")
    val signs: List<AirKey> = page("1234567890", "@#₹%&-+()", "*\"':;!?", "abc", "/", ".")

    /** The three words offered, along the top; the last place on that row closes the board. */
    fun words(w: List<String>): List<AirKey> = List(3) { i -> AirKey(WORD + i, i * 0.29f, 0f, 0.29f, 1 / ROWS, w.getOrElse(i) { "" }) } + AirKey(CLOSE, 0.87f, 0f, 0.13f, 1 / ROWS, "Close")

    private fun page(a: String, b: String, c: String, flip: String, left: String, right: String): List<AirKey> = buildList {
        val h = 1 / ROWS; val w = 0.1f
        a.forEachIndexed { i, k -> add(AirKey("$k", i * w, h, w, h)) }
        b.forEachIndexed { i, k -> add(AirKey("$k", 0.05f + i * w, 2 * h, w, h)) }
        add(AirKey(SHIFT, 0f, 3 * h, 0.15f, h, "Shift")); c.forEachIndexed { i, k -> add(AirKey("$k", 0.15f + i * w, 3 * h, w, h)) }; add(AirKey(BACK, 0.85f, 3 * h, 0.15f, h, "Delete"))
        add(AirKey(PAGE, 0f, 4 * h, 0.15f, h, flip)); add(AirKey(left, 0.15f, 4 * h, w, h)); add(AirKey(SPACE, 0.25f, 4 * h, 0.4f, h, "space")); add(AirKey(right, 0.65f, 4 * h, w, h)); add(AirKey(ENTER, 0.75f, 4 * h, 0.25f, h, "Enter"))
    }

    /**
     * The key a point means. The key already under the finger holds on to it a little, so a shaky hand
     * doesn't flicker between two; letters that are [likely] next pull a little too.
     */
    fun near(keys: List<AirKey>, x: Float, y: Float, now: AirKey? = null, likely: (Char) -> Float = { 0f }): AirKey? {
        if (x < -0.06f || x > 1.06f || y < -0.08f || y > 1.10f) return null
        if (now != null && now in keys && now.holds(x, y, 0.16f)) return now
        return keys.filter { !(it.id.startsWith(WORD) && it.label.isBlank()) }.minByOrNull { k ->
            // Distance outside the key's box counts most; inside, how far from its middle.
            val dx = max(max(k.x - x, x - k.x - k.w), 0f) / 0.1f; val dy = max(max(k.y - y, y - k.y - k.h), 0f) * ROWS
            hypot(dx, dy) * 2 + hypot((x - k.cx) / k.w, (y - k.cy) / k.h) * 0.5f - if (k.types && k.id[0].isLetter()) likely(k.id[0]) * 0.24f else 0f
        }
    }
}

/** The part of the camera's picture that stands for the whole board. It follows a single hand that reaches past an edge, so nobody has to be placed just so. */
class AirZone(private val wide: Float = 0.75f) {
    var w = 0.44f; private set
    var h = 0.30f; private set
    var x = (wide - w) / 2; private set
    var y = 0.34f; private set
    fun boardX(px: Float) = (px - x) / w
    fun boardY(py: Float) = (py - y) / h
    fun follow(px: Float, py: Float, size: Float) {
        // A hand far away looks small and moves less in the picture: the zone shrinks with it.
        val want = (size * 2.0f).coerceIn(0.26f, 0.58f); val cx = x + w / 2; val cy = y + h / 2
        w += (want - w) * 0.06f; h = w * 0.68f; x = cx - w / 2; y = cy - h / 2
        if (px < x) x = px else if (px > x + w) x = px - w
        if (py < y) y = py else if (py > y + h) y = py - h
        x = x.coerceIn(-0.05f, wide - w + 0.05f); y = y.coerceIn(-0.02f, 1.02f - h)
    }
}

/** What one finger did. [x],[y] is where it pointed when it began, not where the press carried it. */
sealed class AirAct { data class Down(val x: Float, val y: Float, val pinch: Boolean) : AirAct(); data object Up : AirAct() }

/** Follows one finger: a steady place on the board, and its presses. */
class AirFinger(private val zone: AirZone) {
    private class Seen(val ms: Long, val x: Float, val y: Float, val gap: Float, val droop: Float)
    private val sx = Steady(); private val sy = Steady()
    private val past = ArrayDeque<Seen>()
    private var x = 0f; private var y = 0f; private var ms = 0L
    var pinching = false; private set
    /** Down in a tap: another can only start once the finger has come up again. */
    private var tapped = false; private var tapDeep = 0f; private var quietUntil = 0L
    var wristX = 0f; private set; var wristY = 0f; private set
    val seenAt: Long get() = ms

    fun feed(h: AirHand, now: Long): AirAct? {
        wristX = h.wristX; wristY = h.wristY
        if (now - ms > 350) { past.clear(); pinching = false; tapped = false; quietUntil = now + 160 }
        ms = now
        x = sx.feed(zone.boardX(h.tipX), now); y = sy.feed(zone.boardY(h.tipY), now)
        val s = Seen(now, x, y, h.gap, h.droop); past.addLast(s); while (past.size > 24 || now - past.first().ms > 420) past.removeFirst()
        if (now < quietUntil) return null
        if (pinching) { if (h.gap > OPEN) { pinching = false; quietUntil = now + 40; return AirAct.Up }; return null }
        if (h.gap < SHUT && past.size > 2) {
            pinching = true; tapped = false
            val from = start { a, b -> b.gap > a.gap + 0.02f }
            return AirAct.Down(from.x, from.y, true)
        }
        if (tapped) { if (h.droop > tapDeep) tapDeep = h.droop; if (tapDeep - h.droop > TAP * 0.45f) up(now); return null }
        // A tap: the fingertip drops fast against its own hand, and then stops or turns. Pressed at the bottom, not after it.
        val top = start { a, b -> b.droop < a.droop - 0.012f }
        val fell = s.droop - top.droop; val before = past.getOrNull(past.size - 2)
        if (before != null && fell > TAP && now - top.ms in 20..260 && h.gap > SHUT + 0.08f) {
            val step = (s.droop - before.droop) / max(now - before.ms, 1); val mean = fell / max(now - top.ms, 1)
            if (step < mean * 0.55f || fell > TAP * 1.9f) { tapped = true; tapDeep = s.droop; return AirAct.Down(top.x, top.y, false) }
        }
        // A slow camera can miss the bottom: the finger is already on its way up again, and the last picture was the deepest.
        if (before != null && now - before.ms > 24 && before.ms > upAt && s.droop < before.droop - 0.03f && h.gap > SHUT + 0.08f) {
            val high = start(past.size - 2) { a, b -> b.droop < a.droop - 0.012f }; val drop = before.droop - high.droop
            if (drop > TAP && before.ms - high.ms in 20..260) { tapped = true; tapDeep = before.droop; if (tapDeep - h.droop > TAP * 0.45f) up(now); return AirAct.Down(high.x, high.y, false) }
        }
        return null
    }

    /** The finger is on its way up: what it did before this can't count as another tap. */
    private fun up(now: Long) { tapped = false; quietUntil = now + 30; upAt = now }
    private var upAt = 0L

    /** Walks back to where this movement began. */
    private inline fun start(end: Int = past.size - 1, still: (Seen, Seen) -> Boolean): Seen {
        var i = end; var miss = 0; var best = past[i]; val last = past[end].ms
        while (i > 0 && last - past[i - 1].ms <= 260 && past[i - 1].ms >= upAt) { if (still(best, past[i - 1])) { best = past[i - 1]; miss = 0 } else if (++miss > 1) break; i-- }
        return best
    }

    /** Where the finger is at [now]: a little ahead of the last picture, so the light keeps up with the hand. */
    fun at(now: Long, lag: Long = 0): Pair<Float, Float> { val t = (now - ms + lag).coerceIn(0, 60) / 1000f; val k = if (pinching) 0f else t; return (x + sx.speed * k) to (y + sy.speed * k) }

    private companion object { const val SHUT = 0.27f; const val OPEN = 0.40f; const val TAP = 0.20f }
}

/** Both hands on one board. [press] says which key went down; holding a pinch on Delete keeps deleting. */
class AirTypist(wide: Float = 0.75f, private val press: (AirKey, Int) -> Unit, private val release: (Int) -> Unit = {}) {
    val zone = AirZone(wide)
    class Hand(val finger: AirFinger) { var key: AirKey? = null; var held: AirKey? = null; var heldAt = 0L; var again = 0L; var x = 0f; var y = 0f; var joints = FloatArray(0) }
    val hands = arrayOfNulls<Hand>(2)
    @Volatile var keys: List<AirKey> = AirBoard.letters
    @Volatile var likely: (Char) -> Float = { 0f }

    @Synchronized fun feed(seen: List<AirHand>, now: Long) {
        for (i in 0..1) hands[i]?.let { if (now - it.finger.seenAt > 260) { if (it.held != null) release(i); hands[i] = null } }
        val free = mutableListOf(0, 1)
        // The hand nearest to where it was is the same hand.
        for (h in seen.take(2)) {
            val slot = free.filter { hands[it] != null }.minByOrNull { hypot(hands[it]!!.finger.wristX - h.wristX, hands[it]!!.finger.wristY - h.wristY) }?.takeIf { hypot(hands[it]!!.finger.wristX - h.wristX, hands[it]!!.finger.wristY - h.wristY) < 0.35f || seen.size == 1 }
                ?: free.firstOrNull { hands[it] == null } ?: free.first()
            free.remove(slot)
            val me = hands[slot] ?: Hand(AirFinger(zone)).also { hands[slot] = it }
            if (seen.size == 1 && !me.finger.pinching) zone.follow(h.tipX, h.tipY, h.size)
            val act = me.finger.feed(h, now); me.joints = h.joints
            val (px, py) = me.finger.at(now); me.x = px; me.y = py
            when (act) {
                is AirAct.Down -> AirBoard.near(keys, act.x, act.y, me.key, likely)?.let { k -> me.key = k; if (act.pinch) { me.held = k; me.heldAt = now; me.again = now + 480 }; press(k, slot) }
                AirAct.Up -> { me.held = null; release(slot) }
                null -> if (me.held == null) me.key = AirBoard.near(keys, px, py, me.key, likely)
            }
            if (me.held?.id == AirBoard.BACK && now >= me.again) { me.again = now + 90; press(me.held!!, slot) }
        }
    }
}

/** The text being typed: capitals after a full stop, words offered, and what a tap on one of them changes. */
class AirWords(own: List<String> = emptyList()) {
    private val list: List<String> = (COMMON.split(' ') + own.map { it.trim() }.filter { it.length in 2..24 }).distinctBy { it.lowercase() }
    private val rank = HashMap<String, Float>().apply { list.forEachIndexed { i, w -> put(w.lowercase(), 1f / (8f + if (i < 1200) i else 60)) } }

    fun prefix(before: String) = before.takeLastWhile { it.isLetter() || it == '\'' }
    fun capital(before: String): Boolean { val t = before.trimEnd(' '); return t.isEmpty() || t.last() in ".!?\n" && before.last() != t.last() || before.endsWith('\n') }

    fun offer(before: String): List<String> {
        val p = prefix(before); if (p.isEmpty()) return if (capital(before)) listOf("I", "The", "Hi") else listOf("the", "and", "you")
        val low = p.lowercase()
        val fits = list.filter { it.length > p.length && it.lowercase().startsWith(low) }.sortedByDescending { rank[it.lowercase()] ?: 0f }
        val near = if (fits.size >= 2 || low.length < 3) emptyList() else list.mapNotNull { w -> val l = w.lowercase(); if (l == low || abs(l.length - low.length) > 2) null else apart(l, low).takeIf { it <= if (low.length < 5) 1f else 1.5f }?.let { w to it - (rank[l] ?: 0f) } }.sortedBy { it.second }.map { it.first }
        return (fits + near).distinct().take(3).map { w -> if (p.length > 1 && p.all { it.isUpperCase() }) w.uppercase() else if (p[0].isUpperCase()) w.replaceFirstChar { it.uppercase() } else w }
    }

    /** How likely each letter is to come next in this word, 0 to 1. */
    fun next(before: String): (Char) -> Float {
        val low = prefix(before).lowercase(); val sum = HashMap<Char, Float>()
        for (w in list) { val l = w.lowercase(); if (l.length > low.length && l.startsWith(low)) sum.merge(l[low.length], rank[l] ?: 0f, Float::plus) }
        val top = sum.values.maxOrNull() ?: return { 0f }
        return { c -> (sum[c.lowercaseChar()] ?: 0f) / top }
    }

    /** How far apart two words are to a finger in the air: the key next door is half a mistake; a missed letter, an extra one or two swapped are one. */
    private fun apart(a: String, b: String): Float {
        val d = Array(a.length + 1) { FloatArray(b.length + 1) }
        for (i in 0..a.length) for (j in 0..b.length) d[i][j] = when {
            i == 0 -> j.toFloat(); j == 0 -> i.toFloat()
            else -> {
                var v = minOf(d[i - 1][j] + 1f, d[i][j - 1] + 1f, d[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0f else if (beside(a[i - 1], b[j - 1])) 0.5f else 1f)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = min(v, d[i - 2][j - 2] + 1f)
                v
            }
        }
        return d[a.length][b.length]
    }
    private fun beside(p: Char, q: Char): Boolean { val a = place[p] ?: return false; val b = place[q] ?: return false; return abs(a.cx - b.cx) < 0.12f && abs(a.cy - b.cy) < 0.25f }
    private val place = AirBoard.letters.filter { it.types }.associateBy { it.id[0] }

    companion object {
        private const val COMMON = "the and you to I a is in it that for of on have be this are with not will can me we my your please was at what do if so but just all call come send now today tomorrow okay yes no good morning thank thanks how when where who why which they he she his her from by an as or our us one get go know like time see make need want about up out there here some more new also only then than them would could should their been had has did does don't i'm i'll it's that's can't let's work home office order delivery payment meeting patient nurse doctor duty staff care health hospital price amount number address phone message reply video photo app website update open close start stop play music search map book ticket train bus flight hotel food water lunch dinner breakfast tea coffee money bank account pay paid bill invoice offer sale product soap skin brand customer company business team client project design logo poster story post share link download install check test change add remove delete save write read talk speak listen help show tell ask give take put keep find look think say said back again after before next last first second week month year day night evening afternoon Monday Tuesday Wednesday Thursday Friday Saturday Sunday January February March April May June July August September October November December hello hi hey sir madam brother sister mom dad father mother friend family happy birthday congratulations welcome sorry great nice best better well fine sure right left wrong true false maybe already still very much many few little big small long short high low fast slow quick easy hard early late free busy ready done sent received coming going leaving reached waiting working looking making getting doing being having tonight yesterday minute minutes hour hours available possible important urgent confirm confirmed cancel cancelled reschedule arrive arrived pick drop near far road street city village house room door key car bike shop store market school college class exam study English Tamil India Chennai Salem Coimbatore Bangalore because through between without every each other another same different under over always never often once twice into until while during against both own such even most any anyone anything everyone everything someone something nothing people person man woman men women child children boy girl name age life world way thing things place part point problem question answer idea reason example case fact word words number line page list file folder document email password screen keyboard camera battery light sound voice volume brightness turn switch off set setting settings timer alarm reminder calendar event note notes weather rain sun hot cold news score match game movie song display size storage wifi bluetooth network photos maps"
    }
}

object AirTalk {
    private val open = Regex("""^(?:(?:hey )?jarvis[,.!]?\s*)?(?:please |can you |could you |i want to |let me )?(?:(?:open|show|start|turn on|bring up|give me|use|launch)(?: (?:the|my|an|a))? (?:air|digital|virtual|floating|hologram|holographic) ?key ?board|(?:air|digital|virtual|holographic) ?key ?board(?: (?:on|open|podu|open pannu|venum))?|type in (?:the )?air|(?:air|காற்றில்) ?(?:la )?(?:type|டைப்) ?(?:pannanum|pannu|பண்ணு|பண்ணணும்)?|ஏர் ?கீ ?போர்டு?(?: (?:திற|ஓபன் பண்ணு|போடு))?)[\s.!]*(?:please)?[\s.!]*$""", RegexOption.IGNORE_CASE)
    private val shut = Regex("""^(?:(?:hey )?jarvis[,.!]?\s*)?(?:please )?(?:(?:close|hide|stop|turn off|remove|shut)(?: (?:the|my))?(?: (?:air|digital|virtual|floating|holographic))? ?key ?board|(?:air )?key ?board (?:off|close|close pannu)|stop (?:air )?typing)[\s.!]*(?:please)?[\s.!]*$""", RegexOption.IGNORE_CASE)
    fun opens(t: String) = t.length < 90 && open.matches(t.trim())
    fun shuts(t: String) = t.length < 90 && shut.matches(t.trim())
}

/** A glide towards a place that never jumps and never overshoots, whatever the screen's own rate. [ms] is how long most of the way takes. */
class Glide(private val ms: Float = 34f) {
    var v = 0f; private set; private var on = false
    fun to(target: Float, dtMs: Float): Float { if (!on) { on = true; v = target } else v += (target - v) * (1f - exp(-dtMs / (ms / 2.3f))); return v }
    fun off() { on = false }
}

/** A made-up hand that types [text], 30 pictures a second: to show the owner how it's done, and to try the board without a camera. */
class AirShow(private val typist: AirTypist, text: String, private val shake: Float = 0.0016f) {
    private val todo = ArrayDeque(text.lowercase().map { if (it == ' ') AirBoard.SPACE else "$it" }); private var x = 0.375f; private var y = 0.62f; private var press = 0; private var rest = 14; private var pinch = false; private var n = 0
    val over: Boolean get() = todo.isEmpty() && press == 0 && rest <= 0

    fun next(now: Long): AirHand {
        var gap = 0.85f; var droop = -0.95f
        when {
            press > 0 -> { val i = 7 - press; if (pinch) gap = PINCH[i] else droop = TAP[i]; press--; if (press == 0) { pinch = !pinch; if (todo.isEmpty()) rest = 24 } }
            rest > 0 -> rest--
            else -> todo.firstOrNull()?.let { id -> val k = typist.keys.firstOrNull { it.id == id }; if (k == null) todo.removeFirst() else {
                val dx = typist.zone.x + k.cx * typist.zone.w - x; val dy = typist.zone.y + k.cy * typist.zone.h - y; val far = hypot(dx, dy); val s = (far * 0.42f).coerceIn(0.004f, 0.06f)
                if (far > 0.006f) { x += dx / far * minOf(s, far); y += dy / far * minOf(s, far) } else { todo.removeFirst(); press = 7 } } }
        }
        n++; fun j(i: Int) = shake * kotlin.math.sin(n * (1.7f + i * 0.9f) + i)
        val size = 0.21f; val base = y + 0.95f * size; val tip = base + droop * size + j(1); val tx = x + j(2)
        val p = FloatArray(42); fun put(i: Int, px: Float, py: Float) { p[i * 2] = px; p[i * 2 + 1] = py }
        val wx = x + 0.05f; val wy = base + size * 1.0f; put(0, wx, wy)
        val thx = tx - gap * size * 0.8f; val thy = tip + gap * size * 0.6f
        for (i in 1..4) put(i, wx - 0.03f + (thx - wx + 0.03f) * i / 4f, wy + (thy - wy) * i / 4f)
        for (i in 0..3) put(5 + i, x + (tx - x) * i / 3f, base + (tip - base) * i / 3f)
        for (f in 1..3) for (i in 0..3) put(5 + f * 4 + i, x + f * 0.045f, base + f * 0.006f + (if (i == 0) 0f else 0.035f * i))
        return AirHand(tx, tip, thx, thy, x, base, wx, wy, size, p)
    }
    private companion object { val PINCH = floatArrayOf(0.62f, 0.4f, 0.2f, 0.16f, 0.2f, 0.5f, 0.8f); val TAP = floatArrayOf(-0.80f, -0.55f, -0.42f, -0.40f, -0.62f, -0.85f, -0.95f) }
}

/** A file kept as it is (not squeezed) inside a bundle of models. The bundle is a zip whose parts are padded, which Android's own zip reader won't step through. */
object Bundled {
    fun find(b: ByteArray, name: String): IntRange? {
        fun u2(i: Int) = (b[i].toInt() and 255) or ((b[i + 1].toInt() and 255) shl 8)
        fun u4(i: Int) = u2(i) or (u2(i + 2) shl 16)
        var end = b.size - 22; while (end >= 0 && u4(end) != 0x06054b50) end--
        if (end < 0) return null
        var i = u4(end + 16); repeat(u2(end + 10)) {
            if (i < 0 || i + 46 > b.size || u4(i) != 0x02014b50) return null
            val n = u2(i + 28); val head = u4(i + 42); val size = u4(i + 24)
            if (String(b, i + 46, n) == name) { if (u2(i + 10) != 0 || head + 30 > b.size) return null; val from = head + 30 + u2(head + 26) + u2(head + 28); return if (from + size <= b.size) from until from + size else null }
            i += 46 + n + u2(i + 30) + u2(i + 32)
        }
        return null
    }
}
