package com.jithish.jarvis.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * 1.3.0: JARVIS's own look, drawn in code: a core of light points held in rings over a projector
 * floor. The home screen, the lock screen, the upgrade chamber, reminders and the hologram all draw
 * this one core.
 */

internal const val TAU = (2 * PI).toFloat()
internal val gold = Color(0xFFFFD38A)

internal fun smooth(x: Float): Float { val t = x.coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
internal fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
/** A steady made-up number from 0 to 1 for item [i]. */
internal fun rnd(i: Int, salt: Int): Float { val s = sin(i * 127.1f + salt * 311.7f) * 43758.547f; return s - kotlin.math.floor(s) }

/** The points and plates of the core, worked out once. */
internal class HoloModel(val n: Int, plates: Boolean) {
    val hx = FloatArray(n); val hy = FloatArray(n); val hz = FloatArray(n)
    val sx = FloatArray(n); val sy = FloatArray(n); val sz = FloatArray(n)
    /** When each point sets off, from the bottom of the sphere to the top. */
    val wait = FloatArray(n)
    /** 4.1.0: where the drawing gathers its dots and lines before they're drawn. */
    val dots = Strokes(12, lines = false); val lines = Strokes(8, lines = true)
    /** Each plate: centre direction, then three corners, already shrunk a little so the seams show. */
    val tri: Array<FloatArray> = if (plates) geodesic() else emptyArray()

    init {
        val golden = PI * (3 - sqrt(5.0))
        for (i in 0 until n) {
            val y = 1 - 2 * (i + 0.5) / n; val r = sqrt(1 - y * y); val a = golden * i
            hx[i] = (cos(a) * r).toFloat(); hy[i] = y.toFloat(); hz[i] = (sin(a) * r).toFloat()
            val far = 1.7f + 1.3f * rnd(i, 1); val b = TAU * rnd(i, 2); val up = 2 * rnd(i, 3) - 1; val flat = sqrt(1 - up * up)
            sx[i] = cos(b) * flat * far; sy[i] = up * far * 0.8f; sz[i] = sin(b) * flat * far * 0.8f
            wait[i] = ((hy[i] + 1) / 2 * 0.74f + 0.08f * rnd(i, 4)).coerceIn(0f, 0.82f)
        }
    }

    /** An icosahedron with every face split in four: 80 plates. */
    private fun geodesic(): Array<FloatArray> {
        val p = ((1 + sqrt(5.0)) / 2).toFloat()
        val v = listOf(
            floatArrayOf(-1f, p, 0f), floatArrayOf(1f, p, 0f), floatArrayOf(-1f, -p, 0f), floatArrayOf(1f, -p, 0f),
            floatArrayOf(0f, -1f, p), floatArrayOf(0f, 1f, p), floatArrayOf(0f, -1f, -p), floatArrayOf(0f, 1f, -p),
            floatArrayOf(p, 0f, -1f), floatArrayOf(p, 0f, 1f), floatArrayOf(-p, 0f, -1f), floatArrayOf(-p, 0f, 1f),
        ).map(::unit)
        val f = intArrayOf(0,11,5, 0,5,1, 0,1,7, 0,7,10, 0,10,11, 1,5,9, 5,11,4, 11,10,2, 10,7,6, 7,1,8, 3,9,4, 3,4,2, 3,2,6, 3,6,8, 3,8,9, 4,9,5, 2,4,11, 6,2,10, 8,6,7, 9,8,1)
        val out = ArrayList<FloatArray>(80)
        for (k in f.indices step 3) {
            val a = v[f[k]]; val b = v[f[k + 1]]; val c = v[f[k + 2]]
            val ab = half(a, b); val bc = half(b, c); val ca = half(c, a)
            for (t in listOf(listOf(a, ab, ca), listOf(ab, b, bc), listOf(ca, bc, c), listOf(ab, bc, ca))) {
                val m = unit(floatArrayOf((t[0][0] + t[1][0] + t[2][0]) / 3, (t[0][1] + t[1][1] + t[2][1]) / 3, (t[0][2] + t[1][2] + t[2][2]) / 3))
                out += FloatArray(12).also { o -> for (j in 0..2) { o[j] = m[j]; for (q in 0..2) o[3 + q * 3 + j] = m[j] + (t[q][j] - m[j]) * 0.90f } }
            }
        }
        return out.toTypedArray()
    }
    private fun unit(a: FloatArray): FloatArray { val l = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]); return floatArrayOf(a[0] / l, a[1] / l, a[2] / l) }
    private fun half(a: FloatArray, b: FloatArray) = unit(floatArrayOf(a[0] + b[0], a[1] + b[1], a[2] + b[2]))
}

/** Turns and flattens points; keeps the last answer in its own fields so drawing makes no garbage. */
internal class Eye {
    private var cx = 1f; private var sx = 0f; private var cy = 1f; private var sy = 0f
    var r = 1f; var x = 0f; var y = 0f; var s = 1f; var z = 0f
    fun set(tilt: Float, spin: Float, radius: Float) { cx = cos(tilt); sx = sin(tilt); cy = cos(spin); sy = sin(spin); r = radius }
    fun at(px: Float, py: Float, pz: Float) {
        val x1 = px * cy + pz * sy; val z1 = -px * sy + pz * cy
        val y2 = py * cx - z1 * sx; val z2 = py * sx + z1 * cx
        s = 4.2f / (4.2f - z2).coerceAtLeast(0.6f); x = x1 * r * s; y = -y2 * r * s; z = z2
    }
}

/** What the drawing needs, already eased, so a jump in the update never makes the picture jump. */
internal class HoloPose(
    val built: Float, val scan: Float, val shell: Float, val energy: Float, val fail: Float,
    val seek: Float, val flow: Float, val read: Float,
    /** How much of the outer ring is lit, or below 0 to let it dance with the voice instead. */
    val ring: Float,
    val bang: Float, val tint: Color,
    /** The living core: loudness now, and how much it is listening, thinking or speaking. */
    val voice: Float = 0f, val listen: Float = 0f, val think: Float = 0f, val speak: Float = 0f,
)

/**
 * How long one picture of the page takes when each is asked for right after the last. A phone that needs far longer than
 * the eye notices (an old one, or a hot one) gets a breath between two pictures, so that words, taps and answers aren't
 * kept waiting behind the drawing. On an ordinary phone this never comes into it.
 */
internal object Breath {
    private var each = 16f; private var turn = 0; private var late = 0; private var heavy = false
    /** Milliseconds to leave free before the next picture; 0 on a phone that keeps up. Every sixth is timed anew, to see whether it does again. */
    fun rest(): Long = if (!heavy || ++turn % 6 == 0) 0L else each.toLong().coerceIn(40, 160)
    /** One slow picture, as when a page opens, says nothing; six in a row do. One quick one is enough to go back. */
    fun took(ms: Float) {
        if (ms > 500f) return
        if (ms < 40f) { late = 0; heavy = false; each = 16f } else { late++; each = if (late == 1) ms else each + (ms - each) * 0.3f; if (late >= 6) heavy = true }
    }
}

/** Seconds since this first drew, moving with the screen's own frames. */
@Composable
internal fun frameClock(calm: Boolean = false): State<Float> {
    val t = remember { mutableFloatStateOf(0f) }
    val slow by rememberUpdatedState(calm)
    // Busy, it moves with every frame of the screen. At rest it's 60 a second while it's being looked at, and 30 after a quarter of a minute,
    // which saves battery; in between nothing wakes up for it.
    LaunchedEffect(Unit) { var t0 = 0L; var calmFrom = -1f; while (true) {
        val gap = if (!slow) { calmFrom = -1f; 0f } else { if (calmFrom < 0) calmFrom = t.floatValue; if (t.floatValue - calmFrom < 15f) 0.0140f else 0.030f }
        val rest = Breath.rest(); if (rest > 0) kotlinx.coroutines.delay(rest) else if (gap > 0.02f) kotlinx.coroutines.delay(22)
        val asked = System.nanoTime()
        withFrameNanos { n -> if (t0 == 0L) t0 = n; val now = (n - t0) / 1_000_000_000f; if (now - t.floatValue >= gap) t.floatValue = now }
        if (rest == 0L && gap < 0.02f) Breath.took((System.nanoTime() - asked) / 1_000_000f)
    } }
    return t
}

/** The projector floor: a grid running towards you, and the light that holds the core up. */
internal fun DrawScope.holoFloor(t: Float, tint: Color, c: Offset, r: Float, energy: Float) { stillFloor(tint, c, r, energy); movingFloor(t, tint, c, r, energy) }

/** 4.1.0: the part of the floor that never moves. */
internal fun DrawScope.stillFloor(tint: Color, c: Offset, r: Float, energy: Float) {
    val horizon = c.y + r * 1.55f; val deep = size.height - horizon
    if (deep <= 0) return
    val glow = tint.copy(alpha = 0.10f + 0.08f * energy)
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, glow, Color.Transparent), horizon - r * 0.7f, horizon + deep * 0.8f), Offset(0f, horizon - r * 0.7f), Size(size.width, r * 0.7f + deep * 0.8f))
    val fade = Brush.verticalGradient(listOf(Color.Transparent, tint.copy(alpha = 0.22f), Color.Transparent), horizon, size.height)
    for (k in -9..9) {
        val far = c.x + k * size.width * 0.055f; val near = c.x + k * size.width * 0.34f
        drawLine(fade, Offset(far, horizon), Offset(near, size.height), 1.1f)
    }
}

internal fun DrawScope.movingFloor(t: Float, tint: Color, c: Offset, r: Float, energy: Float) {
    val horizon = c.y + r * 1.55f; val deep = size.height - horizon
    if (deep <= 0) return
    val across = Brush.horizontalGradient(listOf(Color.Transparent, tint, Color.Transparent))
    val rows = 11
    for (k in 0 until rows) {
        val z = ((k + (t * (0.35f + energy)) % 1f) / rows)
        val y = horizon + deep * z.pow(2.4f)
        drawLine(across, Offset(0f, y), Offset(size.width, y), 1.2f, alpha = (0.34f * sin(PI.toFloat() * z)).coerceIn(0f, 1f))
    }
    // The projector and its beam.
    val base = Offset(c.x, horizon + deep * 0.10f)
    val beam = Path().apply { moveTo(base.x - r * 0.34f, base.y); lineTo(c.x - r * 1.25f, c.y); lineTo(c.x + r * 1.25f, c.y); lineTo(base.x + r * 0.34f, base.y); close() }
    drawPath(beam, Brush.verticalGradient(listOf(Color.Transparent, tint.copy(alpha = 0.10f + 0.07f * energy + 0.015f * sin(t * 21f))), c.y - r * 0.2f, base.y))
    for (k in 0..2) {
        val w = r * (0.42f + 0.30f * k); val h = w * 0.20f; val a = 0.62f - 0.18f * k
        drawOval(tint.copy(alpha = a * (0.75f + 0.25f * sin(t * 2.2f - k))), Offset(base.x - w, base.y - h), Size(w * 2, h * 2), style = Stroke(1.8f))
    }
    drawOval(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f), tint.copy(alpha = 0.35f), Color.Transparent), base, r * 0.42f), Offset(base.x - r * 0.42f, base.y - r * 0.085f), Size(r * 0.84f, r * 0.17f))
}

/** Slow motes of light, so the room is never still. */
internal fun DrawScope.motes(t: Float, tint: Color) {
    for (i in 0 until 34) {
        val life = (rnd(i, 5) + t * (0.018f + 0.03f * rnd(i, 6))) % 1f
        val x = size.width * ((rnd(i, 7) + 0.03f * sin(t * 0.4f + i)) % 1f)
        drawCircle(tint.copy(alpha = 0.30f * sin(PI.toFloat() * life)), 0.8f + 1.6f * rnd(i, 8), Offset(x, size.height * (1.02f - life)))
    }
}

internal fun DrawScope.ring3(out: Strokes, e: Eye, c: Offset, radius: Float, tiltZ: Float, turn: Float, color: Color, width: Float, segs: Int, open: Float, alpha: Float) {
    val steps = 96; val cz = cos(tiltZ); val sz = sin(tiltZ)
    var px = 0f; var py = 0f; var has = false
    for (k in 0..steps) {
        val f = k / steps.toFloat(); val on = (f * segs) % 1f < open
        val a = f * TAU + turn; val x0 = cos(a) * radius; val z0 = sin(a) * radius
        e.at(x0 * cz, x0 * sz, z0)
        if (has && on) out.line(((e.z / radius + 1) / 2).coerceIn(0f, 1f), width * e.s, px, py, c.x + e.x, c.y + e.y)
        px = c.x + e.x; py = c.y + e.y; has = true
    }
    with(out) { flush { near -> color.copy(alpha = (alpha * (0.25f + 0.75f * near)).coerceIn(0f, 1f)) } }
}

internal fun DrawScope.holoCore(m: HoloModel, e: Eye, t: Float, p: HoloPose, c: Offset, r0: Float, detail: Boolean) {
    val bang = p.bang; val lit = if (bang < 0) 0f else smooth((bang - 0.55f) / 0.5f)
    // Breath in just before the new version wakes.
    val squeeze = if (bang in 0f..0.6f) 1f - 0.10f * sin(PI.toFloat() * bang / 0.6f) else 1f
    val r = r0 * squeeze * (1f + 0.014f * sin(t * 1.7f) + 0.10f * p.voice)
    val u = r0 / 120f
    val spin = t * (0.30f + 0.25f * p.energy); val tilt = 0.34f + 0.07f * sin(t * 0.5f)
    val tint = lerp(p.tint, gold, lit * 0.10f)
    e.set(tilt, spin, r)

    // Halo.
    val halo = r * (2.1f + 0.5f * lit)
    drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.10f + 0.22f * p.built * p.energy + 0.18f * lit), Color.Transparent), c, halo), halo, c)

    // Looking: pulses going out, and a hand sweeping round.
    if (p.seek > 0.01f) {
        for (k in 0..3) { val q = (t * 0.42f + k / 4f) % 1f; drawCircle(p.tint.copy(alpha = 0.55f * p.seek * (1 - q)), r * (0.25f + 1.75f * q), c, style = Stroke(1.6f * u)) }
        val sweep = t * 2.1f; val reach = r * 1.95f
        for (k in 0 until 40) {
            val a = sweep - k * 0.024f
            drawLine(p.tint.copy(alpha = 0.16f * p.seek * (1 - k / 40f)), c, c + Offset(cos(a) * reach, sin(a) * reach), 4.2f * u)
        }
        drawLine(Color.White.copy(alpha = 0.8f * p.seek), c, c + Offset(cos(sweep) * reach, sin(sweep) * reach), 1.6f * u, StrokeCap.Round)
        for (k in 0..5) {
            val a = TAU * rnd(k, 21); val d = r * (0.6f + 1.2f * rnd(k, 22)); val since = ((sweep - a) % TAU + TAU) % TAU
            val b = (1 - since / 2.4f).coerceIn(0f, 1f) * p.seek; val o = c + Offset(cos(a) * d, sin(a) * d)
            drawCircle(Color.White.copy(alpha = b), 2.4f * u, o); drawCircle(p.tint.copy(alpha = b * 0.8f), (5 + 9 * (1 - b)) * u, o, style = Stroke(1.2f * u))
        }
    }

    if (p.listen > 0.01f || p.speak > 0.01f) for (k in 0..2) {
        val q = (t * 0.55f + k / 3f) % 1f
        if (p.listen > 0.01f) drawCircle(p.tint.copy(alpha = 0.34f * p.listen * q), r0 * (1.95f - 0.85f * q), c, style = Stroke(1.3f * u))
        if (p.speak > 0.01f) drawCircle(p.tint.copy(alpha = 0.40f * p.speak * (0.35f + p.voice) * (1 - q)), r0 * (1.1f + 0.95f * q), c, style = Stroke(1.6f * u))
    }

    // Rings behind.
    val open = 0.62f + 0.2f * p.energy
    val shake = p.fail * 0.05f * sin(t * 31f)
    ring3(m.lines, e, c, 1.50f, 0.42f + shake, t * (0.5f + p.energy) , tint, 2.0f * u, 3, open, 0.75f)
    ring3(m.lines, e, c, 1.66f, -0.55f - shake, -t * (0.35f + 0.8f * p.energy), lerp(tint, J.violet, 0.45f), 1.5f * u, 5, open, 0.6f)
    if (detail) ring3(m.lines, e, c, 1.84f, 1.05f + shake, t * (0.25f + 0.5f * p.energy), lerp(tint, Color.White, 0.25f), 1.1f * u, 9, 0.5f, 0.5f)

    // The file coming in: streaks falling in a funnel to where the core is being built.
    if (p.flow > 0.01f) for (k in 0 until (if (detail) 44 else 14)) {
        val q = (rnd(k, 11) + t * (0.45f + 0.35f * rnd(k, 12))) % 1f
        fun at(x: Float): Offset { val w = r * mix(2.3f, 0.10f, smooth(x)); val a = TAU * rnd(k, 13) + x * 3.4f + t * 0.3f; return Offset(c.x + cos(a) * w, mix(c.y - r * 3.3f, c.y - r * mix(-0.85f, 0.85f, p.built), x) + sin(a) * w * 0.28f) }
        val head = at(q); val tail = at((q - 0.055f).coerceAtLeast(0f)); val a = p.flow * sin(PI.toFloat() * q).coerceAtLeast(0f)
        drawLine(Brush.linearGradient(listOf(Color.Transparent, tint.copy(alpha = 0.9f * a)), tail, head), tail, head, 2.0f * u, StrokeCap.Round)
        drawCircle(Color.White.copy(alpha = a), 1.7f * u, head)
    }

    // The points: far half first, then the near half over it.
    val green = 1f - 2f * p.scan // the reading plane's height
    val spread = p.fail * 0.10f
    // Built and at work, all points are one colour and only differ in how near they are, so they go to the chip together.
    val plain = p.built >= 1f && p.scan <= 0f && lit == 0f
    for (pass in 0..1) {
        for (i in 0 until m.n) {
            val q = smooth((p.built - m.wait[i]) / 0.16f)
            val turn = (1 - q) * (2.2f + 0.10f * t); val ct = cos(turn); val st = sin(turn)
            var x = mix(m.sx[i] * ct - m.sz[i] * st, m.hx[i], q); var y = mix(m.sy[i], m.hy[i], q); var z = mix(m.sx[i] * st + m.sz[i] * ct, m.hz[i], q)
            if (p.think > 0.01f) { // bands slide past each other and points lift off, like thoughts
                val w = p.think * (0.9f * sin(m.hy[i] * 5f + t * 1.6f)); val cw = cos(w); val sw = sin(w); val x0 = x; x = x0 * cw - z * sw; z = x0 * sw + z * cw
                val lift = 1 + 0.34f * p.think * rnd(i, 51) * (0.5f + 0.5f * sin(t * 2.6f + i * 0.7f)); x *= lift; y *= lift; z *= lift
            }
            if (p.voice > 0.005f) { // your voice ruffles it; its own voice runs down it in waves
                val v = 1 + p.voice * (p.listen * 0.42f * (rnd(i, 52) - 0.25f) * (0.6f + 0.4f * sin(t * 15f + i)) + p.speak * 0.20f * sin(m.hy[i] * 9f - t * 13f)); x *= v; y *= v; z *= v
            }
            if (spread > 0.001f) { val j = 1 + spread * (0.5f + 1.5f * rnd(i, 14)) * (1 + 0.4f * sin(t * 9f + i)); x *= j; y *= j; z *= j }
            if (bang >= 0.55f) { val b = 1 + 0.16f * sin((bang - 0.55f) * 7f) * (-(bang - 0.55f) * 2.2f).let { kotlin.math.exp(it) }; x *= b; y *= b; z *= b }
            e.at(x, y, z)
            if ((e.z >= 0) != (pass == 1)) continue
            val depth = ((e.z + 1.2f) / 2.4f).coerceIn(0f, 1f)
            if (plain) { m.dots.dot(depth, 2 * (1.0f + 1.7f * depth) * min(e.s, 1.35f) * u, c.x + e.x, c.y + e.y); continue }
            val moving = q > 0.01f && q < 0.99f
            val passed = p.scan > 0 && m.hy[i] > green
            var col = if (passed) lerp(tint, J.ok, 0.75f * (1 - lit) * (if (p.shell > 0.3f) 0.35f else 1f)) else tint
            if (moving) col = lerp(col, Color.White, 0.7f)
            if (lit > 0) col = lerp(col, Color.White, 0.25f * lit)
            val a = (mix(0.16f, 0.20f + 0.75f * depth, q) + (if (moving) 0.45f else 0f)).coerceAtMost(1f)
            val o = Offset(c.x + e.x, c.y + e.y); val size = (1.0f + 1.7f * depth) * min(e.s, 1.35f) * u * (if (moving) 1.35f else 1f)
            if (moving && detail) { val b = Offset(c.x + (e.x * 1.13f), c.y + (e.y * 1.13f)); drawLine(col.copy(alpha = a * 0.28f), b, o, size * 0.6f) }
            drawCircle(col.copy(alpha = a), size, o)
        }
        if (plain) with(m.dots) { flush { near -> tint.copy(alpha = (0.20f + 0.75f * near).coerceAtMost(1f)) } }
        if (pass == 0) {
            // Glowing heart, growing with what has arrived.
            val h = r * (0.16f + 0.30f * p.built + 0.10f * lit + 0.22f * p.voice) * (1 + 0.07f * sin(t * 4.2f) * p.energy)
            val warm = lerp(tint, gold, lit)
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f + 0.45f * p.built), warm.copy(alpha = 0.65f), Color.Transparent), c, h * 1.6f), h * 1.6f, c, blendMode = BlendMode.Plus)
            // Lines of latitude up to where it's built.
            for (k in -4..4) {
                val y = k * 0.2f; if ((y + 1) / 2 > p.built) continue
                val w = sqrt(1 - y * y); var lx = 0f; var ly = 0f
                for (s in 0..40) { val a = s / 40f * TAU; e.at(cos(a) * w, y, sin(a) * w); val nx = c.x + e.x; val ny = c.y + e.y
                    if (s > 0) m.lines.line((e.z + 1) / 2, 0.9f * u, lx, ly, nx, ny); lx = nx; ly = ny }
            }
            with(m.lines) { flush { near -> tint.copy(alpha = 0.06f + 0.16f * near) } }
        }
    }

    // The reading plane.
    if (p.read > 0.01f) {
        val y = green.coerceIn(-1f, 1f); val w = sqrt((1 - y * y).coerceAtLeast(0.02f)) * 1.12f
        val path = Path(); for (s in 0..48) { val a = s / 48f * TAU; e.at(cos(a) * w, y, sin(a) * w); if (s == 0) path.moveTo(c.x + e.x, c.y + e.y) else path.lineTo(c.x + e.x, c.y + e.y) }
        drawPath(path, J.ok.copy(alpha = 0.16f * p.read)); drawPath(path, J.ok.copy(alpha = 0.95f * p.read), style = Stroke(2.2f * u))
        e.at(0f, y, 0f); val ly = c.y + e.y
        drawLine(Brush.horizontalGradient(listOf(Color.Transparent, J.ok.copy(alpha = 0.7f * p.read), Color.Transparent), c.x - r * 2.1f, c.x + r * 2.1f), Offset(c.x - r * 2.1f, ly), Offset(c.x + r * 2.1f, ly), 1.4f * u, blendMode = BlendMode.Plus)
    }

    // The plates closing round it, and thrown off when the new version wakes.
    if (p.shell > 0.01f && m.tri.isNotEmpty()) {
        val away = if (bang < 0.55f) 0f else bang - 0.55f
        val fade = (1 - away / 1.1f).coerceIn(0f, 1f)
        if (fade > 0) for (pass in 0..1) for (k in m.tri.indices) {
            val f = m.tri[k]; val late = 0.58f * rnd(k, 31)
            val q = smooth((p.shell - late) / 0.42f); if (q <= 0f) continue
            val out = (1 - q) * 1.5f + away * (2.2f + 1.8f * rnd(k, 32))
            e.at(f[0], f[1], f[2]); if ((e.z >= 0) != (pass == 1)) continue
            val depth = (e.z + 1) / 2; val flash = (1 - abs(q - 0.93f) / 0.07f).coerceIn(0f, 1f)
            val path = Path(); val grow = 1.20f; val curl = (1 - q) * 1.1f + away * 2.4f * (rnd(k, 33) - 0.5f)
            for (j in 0..2) {
                // Corners pull in as the plate tumbles, so it reads as turning.
                val pull = cos(curl * (1 + 0.4f * j))
                val x = f[0] + (f[3 + j * 3] - f[0]) * pull; val y = f[1] + (f[4 + j * 3] - f[1]) * pull; val z = f[2] + (f[5 + j * 3] - f[2]) * pull
                e.at(x * grow + f[0] * out, y * grow + f[1] * out, z * grow + f[2] * out)
                if (j == 0) path.moveTo(c.x + e.x, c.y + e.y) else path.lineTo(c.x + e.x, c.y + e.y)
            }
            path.close()
            val wave = 0.5f + 0.5f * sin(t * 2.4f + f[1] * 4f)
            val seen = sqrt(q)
            val body = (0.05f + 0.15f * depth + 0.10f * wave * depth + 0.6f * flash) * seen * fade
            drawPath(path, lerp(tint, Color.White, 0.25f + 0.6f * flash).copy(alpha = body.coerceIn(0f, 1f)))
            drawPath(path, lerp(tint, Color.White, 0.35f).copy(alpha = ((0.16f + 0.66f * depth) * seen * fade).coerceIn(0f, 1f)), style = Stroke(1.15f * u))
        }
    }

    // How much is done, as a ring of ticks with a bright head.
    if (detail) {
        val ticks = 120; val rr = r0 * 2.02f; val done = p.ring * ticks; val dance = p.ring < 0
        for (k in 0 until ticks) {
            val a = k / ticks.toFloat() * TAU - TAU / 4; val on = k < done; val near = (1 - abs(done - k) / 7f).coerceIn(0f, 1f) * (if (p.ring in 0.001f..0.999f) 1f else 0f)
            val flick = if (p.fail > 0.5f && sin(t * 17f + k) > 0.72f) 0.2f else 1f
            if (dance) {
                val beat = abs(sin(k * 0.71f + t * 6.1f) * sin(k * 0.23f - t * 3.3f)) * p.voice + 0.5f * p.think * (0.5f + 0.5f * sin(k * 0.157f - t * 5f)).pow(6)
                val l = r0 * ((if (k % 10 == 0) 0.11f else 0.055f) + 0.42f * beat); val o = Offset(cos(a), sin(a))
                m.lines.line(((if (k % 10 == 0) 0.25f else 0f) + 0.75f * beat).coerceIn(0f, 1f), (1.3f + 0.9f * beat) * u, c.x + o.x * rr, c.y + o.y * rr, c.x + o.x * (rr + l), c.y + o.y * (rr + l))
                continue
            }
            val len = r0 * ((if (k % 10 == 0) 0.115f else 0.07f) + 0.07f * near)
            val o = Offset(cos(a), sin(a)); val col = if (on) lerp(tint, Color.White, 0.8f * near) else Color.White
            drawLine(col.copy(alpha = (if (on) 0.85f else 0.13f) * flick), c + o * rr, c + o * (rr + len), (if (on) 2.1f else 1.2f) * u, StrokeCap.Round)
        }
        if (dance) with(m.lines) { flush { b -> lerp(tint, Color.White, (b * 1.1f - 0.1f).coerceIn(0f, 0.8f)).copy(alpha = (0.30f + 0.75f * b).coerceAtMost(1f)) } }
        for (k in 0..1) { // two slim arcs turning against each other
            val turn = t * (if (k == 0) 24f else -15f); val w = r0 * (2.22f + 0.08f * k)
            for (j in 0..2) drawArc(tint.copy(alpha = 0.32f - 0.1f * k), turn + j * 120f, 46f - 14f * k, false, c - Offset(w, w), Size(w * 2, w * 2), style = Stroke(1.2f * u, cap = StrokeCap.Round))
        }
    }

    // The moment the new version wakes.
    if (bang in 0f..3.2f) {
        val flash = if (bang < 0.55f) smooth(bang / 0.55f) * 0.35f else (1 - (bang - 0.55f) / 0.5f).coerceIn(0f, 1f)
        if (flash > 0) drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = flash), gold.copy(alpha = 0.5f * flash), Color.Transparent), c, r0 * (1f + 3.4f * flash)), r0 * (1f + 3.4f * flash), c, blendMode = BlendMode.Plus)
        for (k in 0..2) {
            val q = ((bang - 0.55f - k * 0.16f) / 1.5f); if (q !in 0f..1f) continue
            val w = r0 * (0.8f + 4.6f * (1 - (1 - q) * (1 - q))); val h = w * (0.26f + 0.12f * k)
            drawOval(lerp(gold, tint, q).copy(alpha = 0.85f * (1 - q)), c - Offset(w, h), Size(w * 2, h * 2), style = Stroke((5f - 1.2f * k) * u * (1 - 0.7f * q)))
        }
        val s = (bang - 0.55f) / 1.6f
        if (s in 0f..1f) for (k in 0 until 90) {
            val a = TAU * rnd(k, 41); val v = r0 * (1.2f + 3.6f * rnd(k, 42)) * (1 - (1 - s) * (1 - s)); val drop = r0 * 0.9f * s * s
            val o = c + Offset(cos(a) * v, sin(a) * v * 0.85f + drop); val back = c + Offset(cos(a) * v * 0.93f, sin(a) * v * 0.79f + drop * 0.9f)
            drawLine(lerp(gold, tint, rnd(k, 43)).copy(alpha = (1 - s) * 0.95f), back, o, (0.8f + 1.6f * rnd(k, 44)) * u, StrokeCap.Round)
        }
    }
}

/** Corner marks round the whole picture, like a viewfinder locking on. */
internal fun DrawScope.brackets(tint: Color, c: Offset, r: Float, t: Float) {
    val w = r * 2.42f + r * 0.03f * sin(t * 1.3f); val l = r * 0.30f; val s = Stroke(1.6f)
    for (sx in listOf(-1f, 1f)) for (sy in listOf(-1f, 1f)) {
        val x = c.x + sx * w; val y = c.y + sy * w * 0.98f
        drawPath(Path().apply { moveTo(x - sx * l, y); lineTo(x, y); lineTo(x, y - sy * l) }, tint.copy(alpha = 0.55f), style = s)
    }
}

