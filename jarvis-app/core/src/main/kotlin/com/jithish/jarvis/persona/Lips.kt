package com.jithish.jarvis.persona

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** How the mouth stands at one moment: how far open, how wide (ee), how round (oo), and how loud the voice is. */
class Mouth(val open: Float, val wide: Float, val round: Float, val loud: Float) { companion object { val SHUT = Mouth(0f, 0f, 0f, 0f) } }

/**
 * Reads the mouth out of the voice itself, so it works for every voice JARVIS can have and for Tamil as for
 * English: fifty times a second it looks at which pitches are strong. A wide-open "aa" is strong around 800,
 * "ee" is strong high up, "oo" only low down, "s" at the very top, and "m", "b" and "p" are nearly silent.
 */
class Lips(private val rate: Int) {
    private val hop = rate / STEPS; private val n = 512; private val buf = FloatArray(n); private val keep = FloatArray(n); private var filled = 0; private var since = 0
    private val re = FloatArray(n); private val im = FloatArray(n); private val win = FloatArray(n) { (0.5 - 0.5 * cos(2 * PI * it / (n - 1))).toFloat() }
    // Sound is brought down to about 16,000 a second first, so that a step in pitch means the same for every voice.
    private val thin = max(1, (rate + 8000) / 16000); private val eff = rate / thin; private var acc = 0f; private var accN = 0
    private var top = 0.05f; private var open = 0f; private var wide = 0f; private var round = 0f; private var at = 0

    /** Takes sound as it comes; gives a mouth for every fiftieth of a second in it. */
    fun hear(pcm: ShortArray, count: Int = pcm.size, out: (Mouth) -> Unit) {
        for (i in 0 until count) {
            acc += pcm[i] / 32768f; accN++
            if (accN == thin) { buf[at] = acc / thin; at = (at + 1) % n; acc = 0f; accN = 0; if (filled < n) filled++ }
            if (++since >= hop) { since = 0; out(look()) }
        }
    }

    private fun look(): Mouth {
        var sum = 0f; val short = eff / STEPS
        for (i in 0 until n) { val v = buf[(at + i) % n]; keep[i] = v; if (i >= n - short) sum += v * v }
        val rms = sqrt(sum / short); top = max(top * 0.9985f, max(rms, 0.03f)); val loud = sat((rms / top - 0.05f) / 0.75f)
        if (rms < 0.004f) { open *= 0.45f; wide *= 0.7f; round *= 0.7f; return Mouth(open, wide, round, 0f) }
        for (i in 0 until n) { re[i] = keep[i] * win[i]; im[i] = 0f }; fft(re, im)
        fun band(lo: Int, hi: Int): Float { var s = 0f; val a = lo * n / eff; val b = min(hi * n / eff, n / 2 - 1); for (k in a..b) s += re[k] * re[k] + im[k] * im[k]; return s }
        val low = band(180, 520); val mid = band(560, 1050); val upper = band(1100, 1750); val high = band(1800, 3200); val hiss = band(3800, 7600); val all = low + mid + upper + high + hiss + 1e-9f
        val aa = mid / all; val ee = high * 5f / (low + mid + upper + high * 5f + 1e-9f); val oo = sat((low + mid * 0.7f) / all * 1.15f - (upper + high) * 6f / all); val ss = sat(hiss * 2.2f / all - 0.25f)
        val body = loud.pow(0.62f); val wo = body * (0.34f + 0.95f * sat(aa * 1.7f) + 0.25f * sat(upper / all * 3f)) * (1f - 0.72f * ss) * (1f - 0.25f * oo)
        val ww = body * sat(ee * 1.5f - 0.15f) * (1f - oo * 0.6f) + 0.45f * ss; val wr = body * sat(oo - aa * 0.55f) * 0.95f
        open += (wo - open) * if (wo > open) 0.72f else 0.50f; wide += (ww - wide) * 0.42f; round += (wr - round) * 0.40f
        return Mouth(sat(open), sat(wide), sat(round), loud)
    }

    private fun fft(a: FloatArray, b: FloatArray) {
        var j = 0; for (i in 1 until n) { var bit = n shr 1; while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }; j = j xor bit; if (i < j) { val t = a[i]; a[i] = a[j]; a[j] = t; val u = b[i]; b[i] = b[j]; b[j] = u } }
        var len = 2; while (len <= n) { val h = len / 2; val st = n / len; for (i in 0 until n step len) for (k in 0 until h) { val c = COS[k * st]; val s = SIN[k * st]; val x = a[i + k + h] * c - b[i + k + h] * s; val y = a[i + k + h] * s + b[i + k + h] * c; a[i + k + h] = a[i + k] - x; b[i + k + h] = b[i + k] - y; a[i + k] += x; b[i + k] += y }; len *= 2 }
    }

    companion object { /** Looks a second. */ const val STEPS = 50
        private val COS = FloatArray(256) { cos(-2 * PI * it / 512).toFloat() }; private val SIN = FloatArray(256) { sin(-2 * PI * it / 512).toFloat() }
        /** All of a finished piece of sound at once. */
        fun of(pcm: ShortArray, rate: Int): List<Mouth> { val l = ArrayList<Mouth>(pcm.size * STEPS / rate + 1); Lips(rate).hear(pcm) { l += it }; return l } }
}

/**
 * The mouths of what is being said, in step with the loudspeaker. Sound is made ready ahead of time, so each
 * mouth waits here until its own moment is heard. Any thread may add; the drawing asks.
 */
class LipTrack {
    private class Piece(var from: Long, val list: ArrayList<Mouth>, words: String) { val say = ArrayDeque<Pair<Long, String>>().apply { var at = 0L; for (s in Heart.sentences(words)) { addLast(at to s); at += s.length * LETTER } }; val end get() = from + list.size * 1000L / Lips.STEPS }
    private val pieces = ArrayDeque<Piece>(); private var last: Piece? = null
    /** Told of every stretch once it has a time, for a second screen that shows the same mouth: when it is heard, its mouths, its words. */
    @Volatile var tell: ((Long, List<Mouth>, String) -> Unit)? = null

    /** A stretch of sound that will be heard from [at] on (thousandths of a second, on the clock the drawing uses). */
    @Synchronized fun begin(at: Long, words: String = "") { val p = Piece(at, ArrayList(), words); add(p); last = p; if (words.isNotBlank()) tell?.invoke(at, emptyList(), words) }
    /** More sound of the stretch begun last, whose first moment is heard at [at]. When the line was slow and a gap came in between, the mouth waits too. */
    @Synchronized fun follow(at: Long, l: List<Mouth>) { var p = last ?: return; if (p.list.isEmpty()) p.from = at else if (abs(p.end - at) > 70) { val q = Piece(at, ArrayList(), ""); while (p.say.isNotEmpty() && p.from + p.say.first().first > p.end) { val (o, w) = p.say.removeFirst(); q.say.addLast((p.from + o - p.end).coerceAtLeast(0) to w) }; add(q); last = q; p = q }
        p.list += l; tell?.invoke(at, l, "") }
    /** A finished stretch, or one that goes on growing through [grow] while it is being heard. */
    @Synchronized fun put(at: Long, l: List<Mouth>, words: String = "") { add(Piece(at, l as? ArrayList<Mouth> ?: ArrayList(l), words)); tell?.invoke(at, l.toList(), words) }
    @Synchronized fun grow(l: ArrayList<Mouth>, more: List<Mouth>) { val p = pieces.lastOrNull { it.list === l }; val at = p?.end; l += more; if (at != null) tell?.invoke(at, more, "") }
    @Synchronized fun clear() { pieces.clear(); last = null; tell?.invoke(-1, emptyList(), "") }
    private fun add(p: Piece) { pieces.addLast(p); while (pieces.size > 90) pieces.removeFirst() }
    /** The sentence whose sound has just begun, told once. */
    @Synchronized fun news(now: Long): String { for (p in pieces) { if (p.from > now) break; val s = p.say.firstOrNull() ?: continue; if (p.from + s.first <= now) { p.say.removeFirst(); return s.second } }; return "" }
    /** The mouth at [now]; null when nothing is being said. */
    @Synchronized fun at(now: Long): Mouth? {
        while (pieces.size > 1 && pieces[1].from <= now) { val gone = pieces.removeFirst(); if (gone === last) last = null; val n = pieces[0]; if (n.say.isEmpty()) while (gone.say.isNotEmpty()) { val (o, w) = gone.say.removeFirst(); n.say.addLast((gone.from + o - n.from).coerceAtLeast(0) to w) } }
        val p = pieces.firstOrNull() ?: return null; val x = (now - p.from) * Lips.STEPS / 1000f; if (x < 0f) return null; val i = x.toInt(); if (i >= p.list.size) return null
        val a = p.list[i]; val b = p.list.getOrElse(i + 1) { a }; val t = x - i; return Mouth(mix(a.open, b.open, t), mix(a.wide, b.wide, t), mix(a.round, b.round, t), mix(a.loud, b.loud, t))
    }

    companion object {
        /** About what sound takes from the app to the ear, thousandths of a second. */ const val EAR = 45L
        /** About how long a letter takes to say. */ private const val LETTER = 62L
        /** Mouths in a line of letters, four to a mouth, for the way to the TV; and back. */
        fun pack(l: List<Mouth>): String { fun c(v: Float) = CODE[(v * 63f + 0.5f).toInt().coerceIn(0, 63)]
            return buildString(l.size * 4) { for (m in l) { append(c(m.open)); append(c(m.wide)); append(c(m.round)); append(c(m.loud)) } } }
        fun unpack(s: String): List<Mouth> { fun v(ch: Char) = CODE.indexOf(ch).coerceAtLeast(0) / 63f
            return List(s.length / 4) { i -> Mouth(v(s[i * 4]), v(s[i * 4 + 1]), v(s[i * 4 + 2]), v(s[i * 4 + 3])) } }
        private const val CODE = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        /** For a voice that gives no sound to look at: mouths read from the letters, at [perLetter] thousandths each. Tamil letters are read by their vowel signs. */
        fun spell(text: String, perLetter: Int = 62): List<Mouth> {
            val out = ArrayList<Mouth>(); val step = 1000f / Lips.STEPS; var debt = 0f; var o = 0f; var w = 0f; var r = 0f
            for (ch in text.lowercase()) { val t = when (ch) {
                    'a', 'ஆ', 'ா', 'அ' -> floatArrayOf(0.85f, 0.2f, 0f); 'e', 'ே', 'ெ', 'ஏ', 'எ', 'ை' -> floatArrayOf(0.5f, 0.75f, 0f); 'i', 'y', 'ி', 'ீ', 'இ', 'ஈ' -> floatArrayOf(0.32f, 0.9f, 0f); 'o', 'ோ', 'ொ', 'ஓ', 'ஒ' -> floatArrayOf(0.6f, 0f, 0.8f); 'u', 'w', 'q', 'ு', 'ூ', 'உ', 'ஊ' -> floatArrayOf(0.35f, 0f, 1f)
                    'm', 'b', 'p', 'ம', 'ப' -> floatArrayOf(0f, 0f, 0.1f); 'f', 'v', 'வ' -> floatArrayOf(0.12f, 0.2f, 0f); 's', 'z', 'c', 'j', 'x', 'ச' -> floatArrayOf(0.15f, 0.5f, 0f); ' ' -> floatArrayOf(0.12f, 0.1f, 0.05f); '.', ',', '!', '?', ';', ':', '\n' -> floatArrayOf(0f, 0f, 0f); else -> floatArrayOf(if (ch.isLetter()) 0.42f else 0.2f, 0.25f, 0.05f) }
                debt += when (ch) { '.', '!', '?' -> perLetter * 5f; ',', ';', ':' -> perLetter * 3f; ' ' -> perLetter * 0.6f; else -> perLetter.toFloat() }
                while (debt >= step) { debt -= step; o += (t[0] - o) * 0.5f; w += (t[1] - w) * 0.4f; r += (t[2] - r) * 0.4f; out += Mouth(o, w, r, sat(o * 0.9f + 0.1f)) } }
            return out
        }
    }
}
