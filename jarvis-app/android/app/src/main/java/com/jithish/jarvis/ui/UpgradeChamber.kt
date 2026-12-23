package com.jithish.jarvis.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithish.jarvis.core.UpgradeShow
import com.jithish.jarvis.core.UpgradeStage
import com.jithish.jarvis.core.UpgradeView
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * 1.3.0: the upgrade chamber. An update is shown as JARVIS's own core being built in light over a
 * projector floor: loose points while it looks for a new version, points flying in and settling
 * from the bottom up as the file arrives, a green plane reading the core while the fingerprint is
 * checked, glass plates closing round it while Android takes it, and a burst when the new version
 * wakes. Every number on it is the real one. The design and motion are JARVIS's own, drawn in code.
 *
 * This file uses no Android classes, so it can be drawn on any computer to check how it looks.
 */

private const val TAU = (2 * PI).toFloat()
private val gold = Color(0xFFFFD38A)

private fun smooth(x: Float): Float { val t = x.coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
/** A steady made-up number from 0 to 1 for item [i]. */
private fun rnd(i: Int, salt: Int): Float { val s = sin(i * 127.1f + salt * 311.7f) * 43758.547f; return s - kotlin.math.floor(s) }

/** The points and plates of the core, worked out once. */
private class HoloModel(val n: Int, plates: Boolean) {
    val hx = FloatArray(n); val hy = FloatArray(n); val hz = FloatArray(n)
    val sx = FloatArray(n); val sy = FloatArray(n); val sz = FloatArray(n)
    /** When each point sets off, from the bottom of the sphere to the top. */
    val wait = FloatArray(n)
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
private class Eye {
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
private class HoloPose(
    val built: Float, val scan: Float, val shell: Float, val energy: Float, val fail: Float,
    val seek: Float, val flow: Float, val read: Float, val ring: Float, val bang: Float, val tint: Color,
)

/** Seconds since this first drew, moving with the screen's own frames. */
@Composable
private fun frameClock(): State<Float> {
    val t = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { var t0 = 0L; while (true) withFrameNanos { n -> if (t0 == 0L) t0 = n; t.floatValue = (n - t0) / 1_000_000_000f } }
    return t
}

@Composable
private fun poseOf(view: UpgradeView, clock: State<Float>): () -> HoloPose {
    val s = view.stage
    // A stopped update keeps the part it had built.
    val at = if (s == UpgradeStage.Failed) view.stoppedAt ?: UpgradeStage.Scan else s
    val builtTo = when (at) {
        UpgradeStage.Idle -> 0.0f; UpgradeStage.Scan -> 0f
        UpgradeStage.Download -> view.progress
        else -> 1f
    }.let { if (s == UpgradeStage.Failed) min(it, 0.62f) else it }
    val built by animateFloatAsState(builtTo, tween(if (s == UpgradeStage.Download) 420 else 1100, easing = FastOutSlowInEasing), label = "built")
    val scan by animateFloatAsState(when (s) { UpgradeStage.Verify -> view.progress; UpgradeStage.Install, UpgradeStage.Tap, UpgradeStage.Online -> 1f; else -> 0f }, tween(350), label = "scan")
    val shell by animateFloatAsState(when (s) { UpgradeStage.Install -> 0.30f + 0.70f * view.progress; UpgradeStage.Tap -> 1f; UpgradeStage.Online -> 1f; else -> 0f }, tween(450, easing = FastOutSlowInEasing), label = "shell")
    val energy by animateFloatAsState(when (s) {
        UpgradeStage.Idle -> 0.1f; UpgradeStage.Scan -> 0.35f; UpgradeStage.Download -> 0.6f; UpgradeStage.Verify -> 0.5f
        UpgradeStage.Install -> 0.9f; UpgradeStage.Tap -> 0.7f; UpgradeStage.Online -> 0.8f; UpgradeStage.Current -> 0.3f; UpgradeStage.Failed -> 0.15f
    }, tween(900), label = "energy")
    val fail by animateFloatAsState(if (s == UpgradeStage.Failed) 1f else 0f, tween(700), label = "fail")
    val seek by animateFloatAsState(if (s == UpgradeStage.Scan) 1f else 0f, tween(700), label = "seek")
    val flow by animateFloatAsState(if (s == UpgradeStage.Download) 1f else 0f, tween(600), label = "flow")
    val read by animateFloatAsState(if (s == UpgradeStage.Verify) 1f else 0f, tween(400), label = "read")
    val ring by animateFloatAsState(when (at) { UpgradeStage.Idle, UpgradeStage.Scan -> 0f; UpgradeStage.Download, UpgradeStage.Verify, UpgradeStage.Install -> view.progress; else -> 1f }, tween(260), label = "ring")
    val tint by animateColorAsState(stageColor(s), tween(700), label = "tint")
    var onlineAt by remember { mutableFloatStateOf(-1f) }
    LaunchedEffect(s) { onlineAt = if (s == UpgradeStage.Online) clock.value else -1f }
    return { HoloPose(built, scan, shell, energy, fail, seek, flow, read, ring, if (onlineAt < 0) -1f else clock.value - onlineAt, tint) }
}

private fun stageColor(s: UpgradeStage): Color = when (s) {
    UpgradeStage.Idle, UpgradeStage.Scan -> J.cyan
    UpgradeStage.Download -> Color(0xFF58B4FF)
    UpgradeStage.Verify, UpgradeStage.Current -> J.teal
    UpgradeStage.Install -> Color(0xFF9C8CFF)
    UpgradeStage.Tap -> Color(0xFF8FE9FF)
    UpgradeStage.Online -> Color(0xFF5CD6FF)
    UpgradeStage.Failed -> Color(0xFFFF8A5C)
}

// ---------- drawing ----------

/** The projector floor: a grid running towards you, and the light that holds the core up. */
private fun DrawScope.floor(t: Float, tint: Color, c: Offset, r: Float, energy: Float) {
    val horizon = c.y + r * 1.55f; val deep = size.height - horizon
    if (deep <= 0) return
    val glow = tint.copy(alpha = 0.10f + 0.08f * energy)
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, glow, Color.Transparent), horizon - r * 0.7f, horizon + deep * 0.8f), Offset(0f, horizon - r * 0.7f), Size(size.width, r * 0.7f + deep * 0.8f))
    for (k in -9..9) {
        val far = c.x + k * size.width * 0.055f; val near = c.x + k * size.width * 0.34f
        drawLine(Brush.verticalGradient(listOf(Color.Transparent, tint.copy(alpha = 0.22f), Color.Transparent), horizon, size.height), Offset(far, horizon), Offset(near, size.height), 1.1f)
    }
    val rows = 11
    for (k in 0 until rows) {
        val z = ((k + (t * (0.35f + energy)) % 1f) / rows)
        val y = horizon + deep * z.pow(2.4f)
        drawLine(Brush.horizontalGradient(listOf(Color.Transparent, tint.copy(alpha = 0.34f * sin(PI.toFloat() * z)), Color.Transparent)), Offset(0f, y), Offset(size.width, y), 1.2f)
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
private fun DrawScope.motes(t: Float, tint: Color) {
    for (i in 0 until 34) {
        val life = (rnd(i, 5) + t * (0.018f + 0.03f * rnd(i, 6))) % 1f
        val x = size.width * ((rnd(i, 7) + 0.03f * sin(t * 0.4f + i)) % 1f)
        drawCircle(tint.copy(alpha = 0.30f * sin(PI.toFloat() * life)), 0.8f + 1.6f * rnd(i, 8), Offset(x, size.height * (1.02f - life)))
    }
}

private fun DrawScope.ring3(e: Eye, c: Offset, radius: Float, tiltZ: Float, turn: Float, color: Color, width: Float, segs: Int, open: Float, alpha: Float) {
    val steps = 96; val cz = cos(tiltZ); val sz = sin(tiltZ)
    var px = 0f; var py = 0f; var has = false
    for (k in 0..steps) {
        val f = k / steps.toFloat(); val on = (f * segs) % 1f < open
        val a = f * TAU + turn; val x0 = cos(a) * radius; val z0 = sin(a) * radius
        e.at(x0 * cz, x0 * sz, z0)
        if (has && on) drawLine(color.copy(alpha = (alpha * (0.25f + 0.75f * ((e.z / radius + 1) / 2))).coerceIn(0f, 1f)), Offset(px, py), Offset(c.x + e.x, c.y + e.y), width * e.s, StrokeCap.Round)
        px = c.x + e.x; py = c.y + e.y; has = true
    }
}

private fun DrawScope.core(m: HoloModel, e: Eye, t: Float, p: HoloPose, c: Offset, r0: Float, detail: Boolean) {
    val bang = p.bang; val lit = if (bang < 0) 0f else smooth((bang - 0.55f) / 0.5f)
    // Breath in just before the new version wakes.
    val squeeze = if (bang in 0f..0.6f) 1f - 0.10f * sin(PI.toFloat() * bang / 0.6f) else 1f
    val r = r0 * squeeze * (1f + 0.014f * sin(t * 1.7f))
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

    // Rings behind.
    val open = 0.62f + 0.2f * p.energy
    val shake = p.fail * 0.05f * sin(t * 31f)
    ring3(e, c, 1.50f, 0.42f + shake, t * (0.5f + p.energy) , tint, 2.0f * u, 3, open, 0.75f)
    ring3(e, c, 1.66f, -0.55f - shake, -t * (0.35f + 0.8f * p.energy), lerp(tint, J.violet, 0.45f), 1.5f * u, 5, open, 0.6f)
    if (detail) ring3(e, c, 1.84f, 1.05f + shake, t * (0.25f + 0.5f * p.energy), lerp(tint, Color.White, 0.25f), 1.1f * u, 9, 0.5f, 0.5f)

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
    for (pass in 0..1) {
        for (i in 0 until m.n) {
            val q = smooth((p.built - m.wait[i]) / 0.16f)
            val turn = (1 - q) * (2.2f + 0.10f * t); val ct = cos(turn); val st = sin(turn)
            var x = mix(m.sx[i] * ct - m.sz[i] * st, m.hx[i], q); var y = mix(m.sy[i], m.hy[i], q); var z = mix(m.sx[i] * st + m.sz[i] * ct, m.hz[i], q)
            if (spread > 0.001f) { val j = 1 + spread * (0.5f + 1.5f * rnd(i, 14)) * (1 + 0.4f * sin(t * 9f + i)); x *= j; y *= j; z *= j }
            if (bang >= 0.55f) { val b = 1 + 0.16f * sin((bang - 0.55f) * 7f) * (-(bang - 0.55f) * 2.2f).let { kotlin.math.exp(it) }; x *= b; y *= b; z *= b }
            e.at(x, y, z)
            if ((e.z >= 0) != (pass == 1)) continue
            val depth = ((e.z + 1.2f) / 2.4f).coerceIn(0f, 1f)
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
        if (pass == 0) {
            // Glowing heart, growing with what has arrived.
            val h = r * (0.16f + 0.30f * p.built + 0.10f * lit) * (1 + 0.07f * sin(t * 4.2f) * p.energy)
            val warm = lerp(tint, gold, lit)
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f + 0.45f * p.built), warm.copy(alpha = 0.65f), Color.Transparent), c, h * 1.6f), h * 1.6f, c, blendMode = BlendMode.Plus)
            // Lines of latitude up to where it's built.
            for (k in -4..4) {
                val y = k * 0.2f; if ((y + 1) / 2 > p.built) continue
                val w = sqrt(1 - y * y); var lx = 0f; var ly = 0f
                for (s in 0..40) { val a = s / 40f * TAU; e.at(cos(a) * w, y, sin(a) * w); val nx = c.x + e.x; val ny = c.y + e.y
                    if (s > 0) drawLine(tint.copy(alpha = 0.06f + 0.16f * ((e.z + 1) / 2)), Offset(lx, ly), Offset(nx, ny), 0.9f * u); lx = nx; ly = ny }
            }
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
        val ticks = 120; val rr = r0 * 2.02f; val done = p.ring * ticks
        for (k in 0 until ticks) {
            val a = k / ticks.toFloat() * TAU - TAU / 4; val on = k < done; val near = (1 - abs(done - k) / 7f).coerceIn(0f, 1f) * (if (p.ring in 0.001f..0.999f) 1f else 0f)
            val flick = if (p.fail > 0.5f && sin(t * 17f + k) > 0.72f) 0.2f else 1f
            val len = r0 * ((if (k % 10 == 0) 0.115f else 0.07f) + 0.07f * near)
            val o = Offset(cos(a), sin(a)); val col = if (on) lerp(tint, Color.White, 0.8f * near) else Color.White
            drawLine(col.copy(alpha = (if (on) 0.85f else 0.13f) * flick), c + o * rr, c + o * (rr + len), (if (on) 2.1f else 1.2f) * u, StrokeCap.Round)
        }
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
private fun DrawScope.brackets(tint: Color, c: Offset, r: Float, t: Float) {
    val w = r * 2.42f + r * 0.03f * sin(t * 1.3f); val l = r * 0.30f; val s = Stroke(1.6f)
    for (sx in listOf(-1f, 1f)) for (sy in listOf(-1f, 1f)) {
        val x = c.x + sx * w; val y = c.y + sy * w * 0.98f
        drawPath(Path().apply { moveTo(x - sx * l, y); lineTo(x, y); lineTo(x, y - sy * l) }, tint.copy(alpha = 0.55f), style = s)
    }
}

// ---------- the screen ----------

/**
 * The full screen. [action] is the one button (null hides it), [onClose] leaves without stopping
 * anything. [inset] keeps the words clear of the phone's own bars while the picture fills the whole
 * screen. [news] are the lines shown once the new version is online.
 */
@Composable
fun UpgradeChamber(
    view: UpgradeView, news: List<String>, action: String?, onAction: () -> Unit, onClose: () -> Unit,
    inset: Modifier = Modifier, second: String? = null, onSecond: () -> Unit = {},
) {
    val clock = frameClock()
    val pose = poseOf(view, clock)
    val model = remember { HoloModel(460, plates = true) }
    val eye = remember { Eye() }
    val stage = view.stage
    val tint by animateColorAsState(stageColor(stage), tween(700), label = "text-tint")
    val online = stage == UpgradeStage.Online

    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF020409))) {
        val tall = maxHeight; val wide = maxWidth
        val short = tall < 640.dp
        // The core moves up and shrinks a little to make room for the list of what's new.
        val radius by animateFloatAsState(min(wide.value * 0.185f, tall.value * (if (short) 0.074f else 0.098f)) * (if (online && news.isNotEmpty()) 0.86f else 1f), spring(0.7f, 90f), label = "radius")
        val height by animateFloatAsState(if (online && news.isNotEmpty()) (if (short) 0.27f else 0.285f) else if (short) 0.275f else 0.335f, spring(0.8f, 90f), label = "height")
        Canvas(Modifier.fillMaxSize()) {
            val t = clock.value; val p = pose(); val c = Offset(size.width / 2, size.height * height); val r = radius.dp.toPx()
            floor(t, p.tint, c, r * 1.18f, p.energy)
            motes(t, p.tint)
            core(model, eye, t, p, c, r, detail = true)
            if (!short) brackets(p.tint, c, r, t)
            // Keep the words below easy to read over the floor.
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3020409), Color(0xE6020409)), size.height * 0.60f, size.height), Offset(0f, size.height * 0.60f), Size(size.width, size.height * 0.40f))
        }

        Column(Modifier.fillMaxSize().then(inset).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // Header: what this is, which version, and the way out.
            Row(Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("SYSTEM UPGRADE", color = J.text.copy(alpha = 0.85f), fontSize = 12.sp, letterSpacing = if (wide < 350.dp) 1.5.sp else 3.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
                        if (view.preview) Text("PREVIEW", maxLines = 1, softWrap = false, color = J.amber, fontSize = 10.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 10.dp).border(1.dp, J.amber.copy(alpha = 0.6f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                    val versions = when {
                        view.preview -> "Nothing is being installed"
                        view.to.isNotBlank() && view.from.isNotBlank() && view.to != view.from -> "${view.from}  →  ${view.to}"
                        else -> "Version ${view.to.ifBlank { view.from }}"
                    }
                    Text(versions, color = J.text2, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.size(44.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.07f)).clickable(MutableInteractionSource(), null, onClickLabel = "Close", role = Role.Button, onClick = onClose)
                    .semantics { contentDescription = "Close the upgrade screen" }, contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(13.dp)) { val s = 1.8.dp.toPx(); drawLine(J.text, Offset.Zero, Offset(size.width, size.height), s, StrokeCap.Round); drawLine(J.text, Offset(size.width, 0f), Offset(0f, size.height), s, StrokeCap.Round) }
                }
            }
            // The core is drawn in this space.
            Spacer(Modifier.height(tall * (if (short) 0.35f else if (online && news.isNotEmpty()) 0.42f else 0.45f)))

            Headline(view, tint, clock, short)
            Spacer(Modifier.height(if (short) 8.dp else 14.dp))
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
                AnimatedContent(
                    when { online -> 3; stage == UpgradeStage.Verify -> 1; stage == UpgradeStage.Download -> 0; else -> 2 },
                    transitionSpec = { (fadeIn(tween(350, 120)) + slideInVertically(tween(420, 80)) { it / 5 }) togetherWith (fadeOut(tween(160)) + slideOutVertically(tween(200)) { -it / 6 }) },
                    label = "detail",
                ) { which ->
                    when (which) {
                        0 -> Column(horizontalAlignment = Alignment.CenterHorizontally) { Readouts(view, tint); Notes(view, short) }
                        1 -> Fingerprint(view, clock)
                        3 -> News(news, clock)
                        else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(view.status, color = J.text, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp).semantics { liveRegion = LiveRegionMode.Polite })
                            if (stage == UpgradeStage.Install || stage == UpgradeStage.Tap && tall > 820.dp) Notes(view, short)
                        }
                    }
                }
            }
            if (!online) { Rail(view, tint, clock); Spacer(Modifier.height(if (short) 10.dp else 18.dp)) }
            if (action != null) ChamberButton(action, tint, clock, filled = true, onClick = onAction)
            if (second != null) { Spacer(Modifier.height(10.dp)); ChamberButton(second, tint, clock, filled = false, onClick = onSecond) }
            val busy = stage in setOf(UpgradeStage.Scan, UpgradeStage.Download, UpgradeStage.Verify, UpgradeStage.Install)
            if (busy && !view.preview && !short) Text("You can leave this screen. The update carries on.", color = J.text2, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun Headline(view: UpgradeView, tint: Color, clock: State<Float>, short: Boolean) {
    val stage = view.stage
    val counting = stage == UpgradeStage.Download || stage == UpgradeStage.Verify || stage == UpgradeStage.Install
    Column(Modifier.height(if (short) 74.dp else 86.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        if (counting) {
            val shown by animateFloatAsState(view.progress * 100, tween(260), label = "percent")
            Text(buildAnnotatedString {
                append("${shown.toInt().coerceIn(0, 100)}")
                withStyle(SpanStyle(fontSize = 22.sp, color = tint)) { append(" %") }
            }, color = J.text, fontSize = if (short) 44.sp else 56.sp, fontWeight = FontWeight.Thin, letterSpacing = (-1).sp, maxLines = 1,
                modifier = Modifier.clearAndSetSemantics { contentDescription = "${UpgradeShow.title(stage)}, ${(view.progress * 10).toInt() * 10} percent" })
            Text(UpgradeShow.title(stage).uppercase(), color = tint, fontSize = 12.sp, letterSpacing = 5.sp, fontWeight = FontWeight.Medium)
        } else {
            val name = if (stage == UpgradeStage.Online) "JARVIS ${view.to}" else UpgradeShow.title(stage)
            Text(if (stage == UpgradeStage.Online) name else name.uppercase(), color = J.text, fontSize = if (short) 28.sp else 34.sp, fontWeight = FontWeight.Light, letterSpacing = if (stage == UpgradeStage.Online) 1.sp else 5.sp, maxLines = 1)
            if (stage == UpgradeStage.Online) {
                Spacer(Modifier.height(4.dp))
                Text("ONLINE", color = gold, fontSize = 13.sp, letterSpacing = 7.sp, fontWeight = FontWeight.Medium, modifier = Modifier.alpha(0.78f + 0.22f * sin(clock.value * 3f)))
            }
        }
    }
}

@Composable
private fun Readouts(view: UpgradeView, tint: Color) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        Readout("RECEIVED", "${UpgradeShow.megabytes(view.got)} / ${UpgradeShow.megabytes(view.total)} MB", tint)
        Readout("SPEED", UpgradeShow.speed(view.bytesPerSec).ifBlank { "--" }, tint)
        Readout("TIME", UpgradeShow.left(view.got, view.total, view.bytesPerSec).ifBlank { "--" }, tint)
    }
}

@Composable
private fun Readout(label: String, value: String, tint: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clearAndSetSemantics { }) {
        Text(label, color = tint.copy(alpha = 0.85f), fontSize = 10.sp, letterSpacing = 2.sp, maxLines = 1)
        Spacer(Modifier.height(3.dp))
        Text(value, color = J.text, fontSize = 14.sp, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun Notes(view: UpgradeView, short: Boolean) {
    if (view.notes.isBlank()) return
    Text(buildAnnotatedString {
        withStyle(SpanStyle(color = J.text, fontWeight = FontWeight.Medium)) { append("New in ${view.to}: ") }
        append(view.notes)
    }, color = J.text2, fontSize = 13.sp, lineHeight = 19.sp, textAlign = TextAlign.Center, maxLines = if (short) 2 else 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.dp))
}

/** The file's real SHA-256 fingerprint, settling into place as the file is read back. */
@Composable
private fun Fingerprint(view: UpgradeView, clock: State<Float>) {
    val hex = view.fingerprint.padEnd(64, '0').take(64)
    val beat = (clock.value * 14).toInt()
    val done by animateFloatAsState(view.progress, tween(200), label = "locked")
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clearAndSetSemantics { contentDescription = "Checking that the file is the real JARVIS" }) {
        for (row in 0..3) Text(buildAnnotatedString {
            for (k in 0..15) {
                val i = row * 16 + k; val locked = i < done * 64.5f
                val ch = if (locked) hex[i] else "0123456789abcdef"[(rnd(i, beat % 97 + 50) * 16).toInt().coerceIn(0, 15)]
                val fresh = locked && i > done * 64 - 5 && done < 0.99f
                withStyle(SpanStyle(color = if (fresh) Color.White else if (locked) J.ok else J.text3.copy(alpha = 0.55f), fontWeight = if (locked) FontWeight.Medium else FontWeight.Normal)) { append(ch) }
                if (k % 4 == 3 && k < 15) append(' ')
            }
        }, fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 21.sp, letterSpacing = 1.sp, maxLines = 1, softWrap = false)
        Spacer(Modifier.height(8.dp))
        Text(if (view.progress >= 0.99f) "Fingerprint matches. This is the real JARVIS." else view.status, color = J.text2, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

/** What's new, coming on one system at a time after the burst. */
@Composable
private fun News(lines: List<String>, clock: State<Float>) {
    val t0 = remember { clock.value }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        lines.forEachIndexed { i, line ->
            val since = clock.value - t0 - 1.1f - i * 0.42f
            val a = smooth(since / 0.4f)
            Row(Modifier.fillMaxWidth().alpha(a).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(20.dp)) {
                    val c = center; val rr = size.minDimension / 2 * 0.86f; val tick = smooth((since - 0.15f) / 0.35f)
                    drawArc(J.cyan.copy(alpha = 0.9f), -90f, 360f * smooth(since / 0.45f), false, c - Offset(rr, rr), Size(rr * 2, rr * 2), style = Stroke(1.5.dp.toPx()))
                    if (tick > 0) { val a0 = c + Offset(-rr * 0.42f, 0.02f * rr); val b = c + Offset(-rr * 0.08f, rr * 0.36f); val d = c + Offset(rr * 0.46f, -rr * 0.34f)
                        val one = (tick / 0.4f).coerceAtMost(1f); drawLine(gold, a0, a0 + (b - a0) * one, 1.9.dp.toPx(), StrokeCap.Round)
                        if (tick > 0.4f) drawLine(gold, b, b + (d - b) * ((tick - 0.4f) / 0.6f), 1.9.dp.toPx(), StrokeCap.Round) }
                }
                Spacer(Modifier.width(12.dp))
                Text(line, color = J.text, fontSize = 15.sp, lineHeight = 20.sp)
            }
        }
    }
}

/** Scan, receive, verify, install, online: lit up to where the update is. */
@Composable
private fun Rail(view: UpgradeView, tint: Color, clock: State<Float>) {
    val step = UpgradeShow.step(view.stage, view.stoppedAt)
    val names = listOf("SCAN", "RECEIVE", "VERIFY", "INSTALL", "ONLINE")
    val finished = view.stage == UpgradeStage.Current
    val within = when (view.stage) { UpgradeStage.Download, UpgradeStage.Verify, UpgradeStage.Install -> view.progress; UpgradeStage.Tap -> 0.5f; else -> 0f }
    val lit by animateFloatAsState((step + within).coerceIn(0f, 4f), tween(300), label = "rail")
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
        Canvas(Modifier.fillMaxWidth().height(18.dp)) {
            val y = size.height / 2; val gap = size.width / 5; val x0 = gap / 2
            drawLine(Color.White.copy(alpha = 0.14f), Offset(x0, y), Offset(x0 + gap * 4, y), 1.6.dp.toPx(), StrokeCap.Round)
            if (lit > 0) drawLine(tint, Offset(x0, y), Offset(x0 + gap * lit, y), 2.4.dp.toPx(), StrokeCap.Round)
            for (k in 0..4) {
                val o = Offset(x0 + gap * k, y); val on = k < step || finished && k == 0; val here = k == step && !finished
                drawCircle(Color(0xFF020409), 7.dp.toPx(), o)
                drawCircle(if (on || here) tint else Color.White.copy(alpha = 0.28f), 5.dp.toPx(), o, style = Stroke(1.6.dp.toPx()))
                if (on) drawCircle(tint, 3.dp.toPx(), o)
                if (here) { val q = (clock.value * 0.8f) % 1f; drawCircle(Color.White, 2.6.dp.toPx(), o); drawCircle(tint.copy(alpha = 0.7f * (1 - q)), (5 + 6 * q).dp.toPx(), o, style = Stroke(1.2.dp.toPx())) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 3.dp)) {
            names.forEachIndexed { k, n -> Text(n, color = if (k == step && !finished) J.text else if (k < step) tint.copy(alpha = 0.85f) else J.text3, fontSize = 10.sp, letterSpacing = 0.8.sp, textAlign = TextAlign.Center, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun ChamberButton(label: String, tint: Color, clock: State<Float>, filled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(27.dp)
    Box(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).springClick(onClick).clip(shape)
            .then(if (filled) Modifier.background(Brush.horizontalGradient(listOf(tint, lerp(tint, Color.White, 0.35f), tint))) else Modifier.border(1.dp, tint.copy(alpha = 0.55f), shape))
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        if (filled) Canvas(Modifier.matchParentSize()) { // a glint crossing now and then
            val q = (clock.value * 0.45f) % 1.6f; val x = size.width * (q * 1.5f - 0.3f); val w = size.height * 1.1f
            drawPath(Path().apply { moveTo(x, 0f); lineTo(x + w * 0.5f, 0f); lineTo(x + w * 0.1f, size.height); lineTo(x - w * 0.4f, size.height); close() }, Color.White.copy(alpha = 0.28f))
        }
        Text(label, color = if (filled) Color(0xFF00131C) else J.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ---------- small versions ----------

/** The core in miniature, for the Updates card in Settings. */
@Composable
fun UpgradeCoreMini(view: UpgradeView, size: Dp, modifier: Modifier = Modifier) {
    val clock = frameClock(); val pose = poseOf(view, clock)
    val model = remember { HoloModel(130, plates = true) }; val eye = remember { Eye() }
    Canvas(modifier.size(size).clip(CircleShape)) {
        core(model, eye, clock.value, pose(), center, this.size.minDimension * 0.235f, detail = false)
    }
}

/** The small pill on the other screens while an update runs; a tap opens the chamber. */
@Composable
fun UpgradeChip(view: UpgradeView, onClick: () -> Unit) {
    val tint by animateColorAsState(stageColor(view.stage), tween(500), label = "chip")
    val p by animateFloatAsState(view.progress, tween(300), label = "chip-progress")
    val counting = view.stage in setOf(UpgradeStage.Download, UpgradeStage.Verify, UpgradeStage.Install)
    val text = if (view.stage == UpgradeStage.Tap) "Upgrade ready" else if (counting) "${UpgradeShow.title(view.stage)}  ${(view.progress * 100).toInt()}%" else UpgradeShow.title(view.stage)
    Row(
        Modifier.springClick(onClick).clip(RoundedCornerShape(20.dp)).background(Color(0xE60A101A)).border(1.dp, tint.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
            .padding(horizontal = 14.dp, vertical = 9.dp).clearAndSetSemantics { contentDescription = "JARVIS update: ${UpgradeShow.title(view.stage)}. Open the upgrade screen." },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(18.dp)) {
            val w = 2.4.dp.toPx(); val r = size.minDimension / 2 - w / 2
            drawCircle(Color.White.copy(alpha = 0.16f), r, style = Stroke(w))
            drawArc(tint, -90f, 360f * (if (counting) p else if (view.stage == UpgradeStage.Tap) 1f else 0.25f), false, center - Offset(r, r), Size(r * 2, r * 2), style = Stroke(w, cap = StrokeCap.Round))
        }
        Spacer(Modifier.width(9.dp))
        Text(text, color = J.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
