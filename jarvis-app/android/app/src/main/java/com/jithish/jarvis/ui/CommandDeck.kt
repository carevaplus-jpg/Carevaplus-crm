package com.jithish.jarvis.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithish.jarvis.core.DailyRoutine
import com.jithish.jarvis.core.JobClock
import com.jithish.jarvis.core.LaneView
import com.jithish.jarvis.core.Mission
import com.jithish.jarvis.core.MissionRunner
import com.jithish.jarvis.core.MissionStage
import com.jithish.jarvis.core.MissionStep
import com.jithish.jarvis.core.MissionTalk
import com.jithish.jarvis.core.StepState
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin

/*
 * 3.6.0: the command centre. The owner's jobs stand round the core as arcs, one piece for each part;
 * below them are the brains, and a line of light runs from a brain to the part it is working on. Under
 * that every job has its own time lanes, where parts worked on at the same moment lie side by side,
 * then the TV and the business in numbers. Nothing moves, and nothing is drawn again, while no job is
 * at work. No Android classes here, so any computer can draw it to check how it looks.
 */

data class CommandTv(val known: Boolean, val name: String, val line: String, val busy: Boolean = false)
data class CommandBiz(val id: String, val name: String, val on: Boolean, val busy: Boolean, val now: List<Pair<String, String>>, val line: String = "")

/** 3.7.0: the front desk in counts only. */
data class CommandDesk(val on: Boolean, val now: List<Pair<String, String>>, val talking: Boolean = false)

data class CommandFace(
    val missions: List<Mission>, val lanes: List<LaneView>, val now: Long, val tv: CommandTv? = null, val biz: List<CommandBiz> = emptyList(),
    val routines: List<DailyRoutine> = emptyList(), val laters: List<Triple<Long, String, String>> = emptyList(), /** The phone is saving battery: fewer pictures a second. */ val saving: Boolean = false, val desk: CommandDesk? = null,
)

class CommandActs(
    val back: () -> Unit, val tell: () -> Unit, val example: (String) -> Unit, val pause: (Long) -> Unit, val resume: (Long) -> Unit, val stop: (Long) -> Unit, val change: (Long, String) -> Unit, val sayChange: (Long) -> Unit,
    val screen: (Long, Int, Boolean) -> Unit, val forget: (Long) -> Unit, val open: (Mission) -> Unit, val share: (Mission) -> Unit, val tv: (String) -> Unit, val tvPage: () -> Unit, val bizPage: () -> Unit,
    val routine: (Long, Boolean) -> Unit, val removeRoutine: (Long) -> Unit, val addRoutine: () -> Unit, val removeLater: (Long) -> Unit, val deskPage: () -> Unit = {},
)

private val jobTints = listOf(Color(0xFF4FD1FF), Color(0xFFB18CFF), Color(0xFF2EE6C5), Color(0xFFFF8FC0))
private val ink = Color(0xFF02060C)

/** Each open job keeps its colour for as long as it's there. */
internal fun tints(open: List<Mission>): Map<Long, Color> = open.sortedBy { it.id }.mapIndexed { i, m -> m.id to jobTints[i % jobTints.size] }.toMap()

/** Time for the drawing. It stands still, and costs nothing, unless [on]. */
@Composable
internal fun workClock(on: Boolean, saving: Boolean): State<Float> {
    val t = remember { mutableFloatStateOf(0f) }; val gap = if (saving) 0.1f else 0.030f
    LaunchedEffect(on, gap) { if (!on) return@LaunchedEffect; val base = t.floatValue; var t0 = 0L; while (true) { withFrameNanos { n -> if (t0 == 0L) t0 = n; val now = base + (n - t0) / 1_000_000_000f; t.floatValue = now }; delay((gap * 1000).toLong() - 6) } }
    return t
}

@Composable
fun CommandDeck(f: CommandFace, a: CommandActs, inset: Modifier) {
    val open = f.missions.filter { it.open }.sortedBy { it.id }; val past = f.missions.filterNot { it.open }; val colour = tints(open)
    val clock = workClock(open.any { it.running }, f.saving)
    Box(Modifier.fillMaxSize().background(Color(0xFF020409))) {
        Canvas(Modifier.fillMaxSize()) { roomLight(0f, open.firstOrNull()?.let { colour[it.id] } ?: J.cyan, 0.5f) }
        Column(Modifier.fillMaxSize().then(inset).verticalScroll(rememberScrollState())) {
            Box(Modifier.padding(horizontal = 18.dp)) { HoloTop("Command centre", headline(open), a.back) { HoloIconButton(JIcons.Plus, "New job", a.tell) } }
            Table(f, open, colour, clock)
            Column(Modifier.padding(horizontal = 18.dp)) {
                // With nothing on, the work that was just finished comes first; a job that waits for the owner's word comes before the others.
                val fresh = if (open.isEmpty()) past.maxByOrNull { it.end }?.takeIf { f.now - it.end < 12 * 3_600_000L } else null
                if (fresh != null) { DoneCard(fresh, true, a); Spacer(Modifier.height(12.dp)) }
                if (open.isEmpty()) Welcome(a)
                open.sortedBy { if (it.stage == MissionStage.Asking || it.steps.any { s -> s.state == StepState.Held }) 0 else if (it.running) 1 else 2 }.forEachIndexed { i, m -> HoloRise(i) { JobCard(m, colour[m.id] ?: J.cyan, f.now, a) }; Spacer(Modifier.height(12.dp)) }
                if (open.isNotEmpty() && open.size < 4) HoloButton("Give me another job", Modifier.fillMaxWidth(), J.cyan, filled = false, icon = JIcons.Mic, onClick = a.tell)
                if (f.tv != null || f.biz.isNotEmpty()) { HoloSection("Your house and business", J.cyan); f.tv?.let { TvTile(it, a); Spacer(Modifier.height(10.dp)) }; f.desk?.let { DeskTile(it, a); Spacer(Modifier.height(10.dp)) }; BizTiles(f.biz, a) }
                (past - setOfNotNull(fresh)).let { l -> if (l.isNotEmpty()) { HoloSection("Finished", J.violet); l.forEach { m -> DoneCard(m, false, a); Spacer(Modifier.height(10.dp)) } } }
                Times(f, a)
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}

internal fun headline(open: List<Mission>): String {
    val busy = open.sumOf { it.busy }
    return when {
        open.isEmpty() -> "Ready for a big job"
        busy > 0 -> "${open.size} ${if (open.size == 1) "job" else "jobs"}, $busy ${if (busy == 1) "part" else "parts"} at work now"
        open.any { it.stage == MissionStage.Asking } -> "A job waits for your word"
        open.any { it.running } -> "Thinking it through"
        open.all { it.stage == MissionStage.Paused } -> "Paused"
        else -> "Waiting for a free brain"
    }
}

// ---------- the table: jobs round the core, brains below ----------

private class Piece(val job: Long, val step: MissionStep?, val from: Float, val sweep: Float, val tint: Color, val still: Boolean)

/** Where every part stands on the ring, in degrees, with a wider gap between jobs. */
private fun pieces(open: List<Mission>, colour: Map<Long, Color>): List<Piece> {
    if (open.isEmpty()) return emptyList()
    val each = open.map { maxOf(it.steps.size, 3) }; val between = if (open.size > 1) 16f else 0f
    val unit = (360f - between * open.size) / each.sum(); var at = -90f + between / 2; val out = mutableListOf<Piece>()
    open.forEachIndexed { i, m -> val c = colour[m.id] ?: J.cyan; val wide = unit * each[i]
        if (m.steps.isEmpty()) out += Piece(m.id, null, at, wide, c, !m.running)
        else { val s = wide / m.steps.size; m.steps.forEachIndexed { k, p -> out += Piece(m.id, p, at + k * s, s, c, !m.running) } }
        at += wide + between }
    return out
}

@Composable
internal fun Table(f: CommandFace, open: List<Mission>, colour: Map<Long, Color>, clock: State<Float>) {
    val ring = remember(open, colour) { pieces(open, colour) }
    val shown = remember(f.lanes, ring) { f.lanes.sortedByDescending { l -> (if (l.busy > 0) 4 else 0) + (if (ring.any { it.step?.state == StepState.Working && it.step.brain == MissionRunner.short(l.label) }) 8 else 0) + (if (l.restsUntil > 0) -1 else 1) }.take(5).let { top -> f.lanes.filter { it in top } } }
    val names = shown.map { MissionRunner.short(it.label) }
    val done = open.sumOf { it.done }; val all = open.sumOf { it.steps.size }; val busy = open.sumOf { it.busy }
    BoxWithConstraints(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = if (open.isEmpty()) "No jobs at work" else "$done of $all parts done, $busy at work" }) {
        val high = (maxWidth * 0.86f).coerceAtMost(450.dp); val centre = 0.42f
        // The way of each line of light is worked out once, and only its glow moves.
        Box(Modifier.fillMaxWidth().height(high).graphicsLayer().drawWithCache { val cy = size.height * centre; val beams = beams(size, density, ring, names, cy); onDrawBehind { table(clock.value, ring, names, shown, cy, beams) } })
        Box(Modifier.fillMaxWidth().height(high * centre * 2), contentAlignment = Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (all == 0) Text(if (open.isEmpty()) "READY" else "PLANNING", color = J.text, fontSize = 13.sp, letterSpacing = 3.sp, fontWeight = FontWeight.Medium)
            else { Row(verticalAlignment = Alignment.Bottom) { Text("$done", color = J.text, fontSize = 40.sp, lineHeight = 42.sp, fontWeight = FontWeight.Light); Text("/$all", color = J.text2, fontSize = 18.sp, lineHeight = 30.sp, fontWeight = FontWeight.Light) }
                Text(if (busy > 0) "$busy AT ONCE" else "PARTS DONE", color = J.cyan, fontSize = 10.5.sp, letterSpacing = 2.sp, fontWeight = FontWeight.SemiBold) }
        } }
    }
    // The brains' names stand under their own sockets. One whose part is reading a page is still at work on it.
    fun at(i: Int) = shown[i].busy > 0 || ring.any { !it.still && it.step?.state == StepState.Working && it.step.brain == names[i] }
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
        if (shown.isEmpty()) Text("No brain is set up yet. Add a free key in Settings.", color = J.amber, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        shown.forEachIndexed { i, l -> Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(names[i], color = if (l.restsUntil > 0) J.text3 else J.text, fontSize = 11.5.sp, lineHeight = 14.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(when { l.restsUntil > 0 -> "rests to\n${MissionTalk.clock(l.restsUntil).replace(" ", "\u00A0")}"; at(i) -> "working"; else -> "ready" }, color = if (l.restsUntil > 0) J.amber else if (at(i)) J.cyan else J.text3, fontSize = 10.5.sp, lineHeight = 13.sp, textAlign = TextAlign.Center, maxLines = 2, softWrap = false)
        } }
    }
    if (f.lanes.size > shown.size) Text("and ${f.lanes.size - shown.size} more ${if (f.lanes.size - shown.size == 1) "brain" else "brains"}", color = J.text3, fontSize = 10.5.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 3.dp))
    Spacer(Modifier.height(18.dp))
}

private const val DEG = (PI / 180).toFloat()
/** How many pieces of a line its spark lights up behind it. */
private const val SPARK = 12f

private class Beam(val tint: Color, val seed: Float, val live: Boolean, val way: Path, val dots: List<Offset>)

private fun sockets(size: Size, density: Float, n: Int): List<Offset> { val pad = 10 * density; val wide = (size.width - 2 * pad) / n.coerceAtLeast(1); return List(n) { Offset(pad + wide * (it + 0.5f), size.height - 11 * density) } }

/** Each working part's line: up from its brain, on to an orbit round the ring, along it the short way, and in to the part. */
private fun beams(size: Size, density: Float, ring: List<Piece>, names: List<String>, cy: Float): List<Beam> {
    val c = Offset(size.width / 2, cy); val r = cy * 0.80f; val thick = r * 0.17f; val socket = sockets(size, density, names.size); val used = HashMap<Int, Int>()
    fun beam(i: Int, mid0: Float, tint: Color, seed: Float, live: Boolean): Beam {
        val nth = used.merge(i, 1, Int::plus)!! - 1; val a = Offset(socket[i].x + (if (nth == 0) 0f else if (nth % 2 == 1) 3.2f else -3.2f) * density, socket[i].y); val orbit = r * (1.17f + 0.030f * ((i + nth * 2) % 4))
        fun at(deg: Float, rad: Float) = Offset(c.x + cos(deg * DEG) * rad, c.y + sin(deg * DEG) * rad)
        val mid = mid0.let { d -> var x = d; while (x < -90f) x += 360f; while (x > 270f) x -= 360f; x }
        // Where it joins the orbit: as near below its own socket as the orbit goes.
        val side = ((a.x - c.x) / orbit).coerceIn(-0.80f, 0.80f); val join = 90f - (asin(side) / DEG)
        val dots = mutableListOf<Offset>(); val j = at(join, orbit); val turn = if (mid < join) -1f else 1f
        val lead = (a.y - j.y).coerceAtLeast(8 * density); val k1 = Offset(a.x, a.y - lead * 0.55f); val k2 = Offset(j.x - turn * -sin(join * DEG) * lead * 0.45f, j.y - turn * cos(join * DEG) * lead * 0.45f)
        fun curve(b1: Offset, b2: Offset, to: Offset, n: Int) { for (k in 0..n) { val q = k / n.toFloat(); val u = 1 - q; dots += Offset(u * u * u * a.x + 3 * u * u * q * b1.x + 3 * u * q * q * b2.x + q * q * q * to.x, u * u * u * a.y + 3 * u * u * q * b1.y + 3 * u * q * q * b2.y + q * q * q * to.y) } }
        fun done() = Beam(tint, seed, live, Path().apply { moveTo(dots[0].x, dots[0].y); dots.drop(1).forEach { lineTo(it.x, it.y) } }, dots)
        // Nearly above its own socket: straight in.
        if (!live || kotlin.math.abs(mid - join) < 16f) { val e = at(mid, r + thick * 0.52f); curve(Offset(a.x, a.y - (a.y - e.y) * 0.60f), at(mid, r * 1.30f), e, 20); return done() }
        curve(k1, k2, j, 14)
        // Round the orbit, and in with a small bend.
        val bend = 7f; val far = kotlin.math.abs(mid - join); if (far > bend) { val n = ((far - bend) / 3f).toInt().coerceAtLeast(1); for (k in 1..n) dots += at(join + turn * (far - bend) * k / n, orbit) }
        val e0 = dots.last(); val e1 = at(mid, orbit); val e2 = at(mid, r + thick * 0.52f); for (k in 1..7) { val q = k / 7f; val u = 1 - q; dots += Offset(u * u * e0.x + 2 * u * q * e1.x + q * q * e2.x, u * u * e0.y + 2 * u * q * e1.y + q * q * e2.y) }
        return done()
    }
    // With nothing on, every brain is joined to the empty ring, waiting.
    if (ring.isEmpty()) return names.indices.map { beam(it, 90f + (names.size / 2f - it - 0.5f) * 30f, J.cyan, 0f, false) }
    return ring.mapNotNull { p -> val s = p.step ?: return@mapNotNull null; val i = names.indexOf(s.brain); if (s.state != StepState.Working || p.still || i < 0) null else beam(i, p.from + p.sweep / 2, p.tint, s.id * 0.23f, true) }
}

private fun DrawScope.table(t: Float, ring: List<Piece>, names: List<String>, lanes: List<LaneView>, cy: Float, beams: List<Beam>) {
    val c = Offset(size.width / 2, cy); val r = cy * 0.80f; val thick = r * 0.17f; val px = 1.dp.toPx()
    fun at(deg: Float, rad: Float) = Offset(c.x + cos(deg * DEG) * rad, c.y + sin(deg * DEG) * rad)
    fun arc(tint: Color, from: Float, sweep: Float, rad: Float, w: Float, cap: StrokeCap = StrokeCap.Butt) = drawArc(tint, from, sweep, false, Offset(c.x - rad, c.y - rad), Size(rad * 2, rad * 2), style = Stroke(w, cap = cap))
    val working = ring.any { !it.still && (it.step == null || it.step.state == StepState.Working) }
    // The well the core sits in, and the scale round the outside.
    drawCircle(Brush.radialGradient(listOf(J.cyan.copy(alpha = if (working) 0.20f else 0.11f), Color.Transparent), c, r * 1.25f), r * 1.25f, c)
    for (k in 0 until 72) { val long = k % 6 == 0; val d = k * 5f; drawLine(Color.White.copy(alpha = if (long) 0.26f else 0.11f), at(d, r * 0.69f), at(d, r * (if (long) 0.655f else 0.672f)), px) }
    arc(J.cyan.copy(alpha = 0.22f), 0f, 360f, r * 0.80f, px)
    if (working) { arc(J.cyan.copy(alpha = 0.75f), t * 40f, 46f, r * 0.80f, 2 * px, StrokeCap.Round); arc(J.cyan.copy(alpha = 0.40f), 180f - t * 26f, 70f, r * 0.74f, px, StrokeCap.Round) }
    if (ring.isEmpty()) for (k in 0 until 24) { arc(J.cyan.copy(alpha = 0.10f), k * 15f + 0.9f, 13.2f, r, thick); arc(J.cyan.copy(alpha = 0.40f), k * 15f + 0.9f, 13.2f, r - thick * 0.48f, px) }

    // Sockets along the bottom, one for each brain.
    val wide = (size.width - 20.dp.toPx()) / names.size.coerceAtLeast(1); val socket = sockets(size, density, names.size)
    // The lines of light, under the ring; a spark runs along each from the brain to its part.
    for (b in beams) {
        if (!b.live) { drawPath(b.way, b.tint.copy(alpha = 0.26f), style = Stroke(px, cap = StrokeCap.Round, join = StrokeJoin.Round)); continue }
        drawPath(b.way, b.tint.copy(alpha = 0.12f), style = Stroke(6 * px, cap = StrokeCap.Round, join = StrokeJoin.Round)); drawPath(b.way, b.tint.copy(alpha = 0.62f), style = Stroke(1.5f * px, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val n = b.dots.size - 1; val head = ((t * 0.62f + b.seed) % 1f) * (n + SPARK); for (k in 1..n) { val back = head - k; if (back < 0 || back > SPARK) continue; val hot = 1 - back / SPARK
            drawLine(lerp(b.tint, Color.White, 0.9f * hot).copy(alpha = hot), b.dots[k - 1], b.dots[k], (1.5f + 1.6f * hot) * px) }
    }
    // The parts.
    for (p in ring) { val gap = minOf(3.2f, p.sweep * 0.14f); val from = p.from + gap / 2; val sweep = p.sweep - gap; val s = p.step; val c0 = p.tint
        when {
            s == null -> { arc(c0.copy(alpha = 0.10f), from, sweep, r, thick); val q = (t * 0.45f) % 1f; if (!p.still) for (k in 0..5) { val d = from + sweep * ((q + k * 0.02f) % 1f); arc(c0.copy(alpha = 0.16f + 0.11f * k), d, minOf(3f, from + sweep - d), r, thick) } }
            s.state == StepState.Done -> { arc(c0.copy(alpha = 0.16f), from, sweep, r, thick * 1.7f); arc(c0.copy(alpha = 0.92f), from, sweep, r, thick); arc(Color.White.copy(alpha = 0.55f), from, sweep, r + thick * 0.46f, px * 1.2f) }
            s.state == StepState.Working -> { val beat = 0.5f + 0.5f * sin(t * 3.4f + s.id)
                arc(c0.copy(alpha = 0.10f + 0.10f * beat), from, sweep, r, thick * 1.8f); arc(c0.copy(alpha = 0.26f), from, sweep, r, thick)
                val head = ((t * 0.42f + s.id * 0.31f) % 1f); val at0 = from + sweep * head * 0.72f; arc(c0.copy(alpha = 0.95f), at0, sweep * 0.28f, r, thick); arc(lerp(c0, Color.White, 0.6f), from, sweep, r + thick * 0.5f, 1.6f * px) }
            s.state == StepState.Failed -> { arc(J.amber.copy(alpha = 0.14f), from, sweep, r, thick); arc(J.amber.copy(alpha = 0.9f), from, sweep, r - thick * 0.46f, 1.8f * px) }
            s.state == StepState.Held -> { arc(Color.White.copy(alpha = 0.12f), from, sweep, r, thick); arc(Color.White.copy(alpha = 0.9f), from, sweep, r + thick * 0.46f, 2 * px); arc(Color.White.copy(alpha = 0.9f), from, sweep, r - thick * 0.46f, 2 * px) }
            else -> { arc(c0.copy(alpha = 0.09f), from, sweep, r, thick); arc(c0.copy(alpha = 0.45f), from, sweep, r - thick * 0.48f, px) }
        }
    }
    // The sockets themselves.
    socket.forEachIndexed { i, o -> val l = lanes[i]; val lit = ring.firstOrNull { !it.still && it.step?.state == StepState.Working && it.step.brain == names[i] }?.tint ?: if (l.busy > 0) J.cyan else null
        val tint = lit ?: if (l.restsUntil > 0) J.amber else Color.White
        drawLine(Color.White.copy(alpha = 0.12f), Offset(o.x - wide * 0.34f, o.y + 6 * px), Offset(o.x + wide * 0.34f, o.y + 6 * px), px)
        if (lit != null) drawCircle(tint.copy(alpha = 0.22f), 11 * px, o); drawCircle(ink, 6 * px, o); drawCircle(tint.copy(alpha = if (lit != null) 1f else if (l.restsUntil > 0) 0.7f else 0.35f), 6 * px, o, style = Stroke(1.6f * px)); if (lit != null) drawCircle(lerp(tint, Color.White, 0.5f), 2.8f * px, o) }
}

// ---------- one job ----------

internal fun word(m: Mission) = when (m.stage) { MissionStage.Planning -> "Splitting it into parts"; MissionStage.Working -> "At work"; MissionStage.Checking -> "Checking the work"; MissionStage.Done -> "Done"; MissionStage.Stopped -> "Stopped"; MissionStage.Failed -> "Didn't work"
    MissionStage.Paused -> "Paused"; MissionStage.Resting -> if (m.wakeAt > 0) "Goes on at ${MissionTalk.clock(m.wakeAt)}" else "Waiting"; MissionStage.Asking -> "Needs you" }

@Composable
private fun JobCard(m: Mission, tint: Color, now: Long, a: CommandActs) {
    var changing by remember(m.id) { mutableStateOf(false) }; var text by remember(m.id) { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp), strong = m.running).padding(horizontal = 16.dp, vertical = 15.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 4.dp, height = 34.dp).background(tint, RoundedCornerShape(2.dp))); Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(m.title, color = J.text, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(word(m), color = if (m.stage == MissionStage.Asking || m.stage == MissionStage.Resting) J.amber else lerp(tint, Color.White, 0.3f), fontSize = 12.5.sp)
            }
            if (m.steps.isNotEmpty()) Text("${m.done}/${m.steps.size}", color = J.text, fontSize = 19.sp, fontWeight = FontWeight.Light)
        }
        if (m.steps.isNotEmpty()) { Spacer(Modifier.height(12.dp)); TimeLanes(m, tint, now) }
        m.steps.firstOrNull { it.state == StepState.Held }?.let { h ->
            Column(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.07f)).border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(16.dp)).padding(13.dp)) {
                Text("I need your screen for \"${h.title}\". I'll work in your apps for a minute; you can watch and stop me.", color = J.text, fontSize = 14.sp, lineHeight = 19.sp)
                Spacer(Modifier.height(10.dp)); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { HoloChip("Use my screen", true, tint) { a.screen(m.id, h.id, true) }; HoloChip("Skip it", tint = tint) { a.screen(m.id, h.id, false) } }
            }
        }
        m.log.lastOrNull()?.let { l -> Text(l.text, color = J.text2, fontSize = 12.5.sp, lineHeight = 17.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp)) }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (m.stage == MissionStage.Paused || m.stage == MissionStage.Resting) HoloChip("Go on", true, tint) { a.resume(m.id) } else if (m.running) HoloChip("Pause", tint = tint) { a.pause(m.id) }
            HoloChip("Change it", changing, tint) { changing = !changing }; HoloChip("Stop", tint = J.amber) { a.stop(m.id) }
        }
        AnimatedVisibility(changing) { ChangeBox(text, { text = it }, tint, say = { changing = false; a.sayChange(m.id) }) { if (text.isNotBlank()) { a.change(m.id, text); text = ""; changing = false } } }
    }
}

@Composable
private fun ChangeBox(text: String, set: (String) -> Unit, tint: Color, say: () -> Unit, send: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xCC0A1624)).border(1.dp, tint.copy(alpha = 0.4f), RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 13.dp), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) Text("Keep it under \u20B920,000", color = J.text3, fontSize = 15.sp)
            BasicTextField(text, { set(it.take(600)) }, Modifier.fillMaxWidth().semantics { contentDescription = "What to change" }, textStyle = TextStyle(color = J.text, fontSize = 15.sp), cursorBrush = SolidColor(tint), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }))
        }
        Spacer(Modifier.width(8.dp)); if (text.isBlank()) HoloIconButton(JIcons.Mic, "Say the change", say) else HoloIconButton(JIcons.Send, "Send the change", send, lit = true)
    }
}

/** Every part on one clock: bars that lie over each other were worked on at the same moment. */
@Composable
internal fun TimeLanes(m: Mission, tint: Color, now: Long) {
    val line = JobClock(m.steps, now)
    m.steps.forEach { s ->
        val c = when (s.state) { StepState.Failed -> J.amber; StepState.Held -> Color.White; else -> tint }
        Column(Modifier.fillMaxWidth().padding(vertical = 5.dp).semantics(mergeDescendants = true) {}) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.title, color = if (s.state == StepState.Waiting) J.text2 else J.text, fontSize = 13.5.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(when (s.state) { StepState.Waiting -> if (s.restUntil > now) "until ${MissionTalk.clock(s.restUntil)}" else "waits"; StepState.Working -> s.brain.ifBlank { "in line" }; StepState.Done -> if (s.to > s.from && s.from > 0) MissionTalk.span(s.to - s.from) else "done"; StepState.Failed -> "didn't work"; StepState.Held -> "needs you" },
                    color = when (s.state) { StepState.Working -> lerp(tint, Color.White, 0.35f); StepState.Failed -> J.amber; else -> J.text3 }, fontSize = 11.5.sp, maxLines = 1, softWrap = false)
            }
            Canvas(Modifier.fillMaxWidth().padding(top = 4.dp).height(5.dp)) {
                val y = size.height / 2; drawLine(Color.White.copy(alpha = 0.09f), Offset(0f, y), Offset(size.width, y), size.height * 0.4f, StrokeCap.Round)
                if (s.from > 0 && s.state != StepState.Waiting && s.state != StepState.Held) { val x0 = line.at(s.from) * size.width; val x1 = line.at(if (s.to > 0) s.to else now) * size.width; val w = maxOf(x1, x0 + size.height)
                    drawLine(c.copy(alpha = if (s.state == StepState.Working) 1f else 0.72f), Offset(x0 + size.height / 2, y), Offset((w - size.height / 2).coerceAtLeast(x0 + size.height / 2), y), size.height, StrokeCap.Round)
                    if (s.state == StepState.Working) drawCircle(Color.White, size.height * 0.62f, Offset(w - size.height / 2, y)) }
            }
            if (s.state == StepState.Failed && s.note.isNotBlank()) Text(s.note, color = J.text2, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
        }
    }
}

// ---------- nothing on, and what's finished ----------

@Composable
private fun Welcome(a: CommandActs) {
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp)).padding(18.dp)) {
        Text("Give me a big job. I split it up, work on the parts together and bring you the finished work.", color = J.text, fontSize = 15.5.sp, lineHeight = 22.sp)
        Spacer(Modifier.height(14.dp)); HoloButton("Tell me the job", Modifier.fillMaxWidth(), J.cyan, icon = JIcons.Mic, still = true, onClick = a.tell)
        Spacer(Modifier.height(12.dp)); Text("Or try one of these", color = J.text2, fontSize = 12.5.sp); Spacer(Modifier.height(2.dp))
        for (e in listOf("Plan a festival offer for my shop, with posts in Tamil and English", "Compare three phones under \u20B920,000 and make a PDF", "Start two jobs: plan a family trip to Ooty; write a hiring advert for a nurse"))
            Text(e, color = lerp(J.cyan, Color.White, 0.45f), fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.fillMaxWidth().springClick { a.example(e) }.padding(vertical = 10.dp))
    }
}

@Composable
private fun DoneCard(m: Mission, first: Boolean, a: CommandActs) {
    var open by remember(m.id) { mutableStateOf(first) }; var reading by remember(m.id) { mutableStateOf(false) }; var changing by remember(m.id) { mutableStateOf(false) }; var text by remember(m.id) { mutableStateOf("") }
    val tint = if (m.stage == MissionStage.Done) J.ok else J.amber
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp)).plainClick { open = !open }.padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HoloRing(m.progress, tint, 40.dp, spinning = false) { if (m.steps.isNotEmpty()) Text("${m.done}/${m.steps.size}", color = J.text, fontSize = 11.sp, fontWeight = FontWeight.Medium) }
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(m.title, color = J.text, fontSize = 16.sp, lineHeight = 21.sp, maxLines = if (open) 6 else 1, overflow = TextOverflow.Ellipsis)
                Text(word(m) + if (m.together > 1 && m.end > m.id) " in ${MissionTalk.span(m.end - m.id)}, up to ${m.together} parts at once" else "", color = tint, fontSize = 12.5.sp)
            }
        }
        if (open) {
            if (m.report.isNotBlank()) Text(m.report, color = J.text, fontSize = 15.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 12.dp))
            if (reading) Reading(m.result)
            Spacer(Modifier.height(12.dp))
            if (m.file.isNotBlank()) { HoloButton("Open the document", Modifier.fillMaxWidth(), J.cyan, icon = JIcons.Page, still = true) { a.open(m) }; Spacer(Modifier.height(10.dp)) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (m.result.isNotBlank()) HoloChip(if (reading) "Close" else "Read it", reading) { reading = !reading }
                if (m.stage == MissionStage.Done && m.steps.isNotEmpty()) HoloChip("Change it", changing) { changing = !changing }
                if (m.file.isNotBlank()) HoloIconButton(JIcons.Share, "Share the document", { a.share(m) })
                Spacer(Modifier.weight(1f)); Text("Remove", color = J.text2, fontSize = 13.sp, modifier = Modifier.springClick { a.forget(m.id) }.padding(vertical = 13.dp))
            }
            AnimatedVisibility(changing) { ChangeBox(text, { text = it }, J.cyan, say = { changing = false; a.sayChange(m.id) }) { if (text.isNotBlank()) { a.change(m.id, text); text = ""; changing = false } } }
        }
    }
}

/** The finished work, read in place. */
@Composable
private fun Reading(text: String) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(16.dp)).background(Color(0x99020409)).padding(14.dp)) {
        for (l in text.lines().map { it.trim().replace("**", "") }) when {
            l.isEmpty() -> Spacer(Modifier.height(4.dp))
            l.startsWith("# ") -> Text(l.drop(2), color = J.cyan, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
            l.startsWith("#") -> Text(l.trimStart('#', ' '), color = J.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
            l.startsWith("- ") || l.startsWith("* ") -> Row(Modifier.padding(vertical = 2.dp)) { Box(Modifier.padding(top = 8.dp, end = 10.dp).size(5.dp).background(J.cyan, CircleShape)); Text(l.drop(2), color = J.text, fontSize = 14.5.sp, lineHeight = 21.sp) }
            else -> Text(l, color = J.text, fontSize = 14.5.sp, lineHeight = 21.sp, modifier = Modifier.padding(vertical = 2.dp))
        }
    }
}

// ---------- the TV and the business ----------

@Composable
private fun TvTile(tv: CommandTv, a: CommandActs) {
    val gold = Color(0xFFFFC46B)
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(horizontal = 15.dp, vertical = 13.dp)) {
        Row(Modifier.fillMaxWidth().springClick(a.tvPage), verticalAlignment = Alignment.CenterVertically) {
            Icon(JIcons.Tv, null, tint = gold, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) { Text(if (tv.known) tv.name.ifBlank { "Your TV" } else "Your TV", color = J.text, fontSize = 15.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (!tv.known) "Not set up yet. Tap to find it." else tv.line.ifBlank { "Set up on this Wi-Fi" }, color = J.text2, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            if (tv.busy) HoloRing(0.3f, gold, 22.dp, spinning = true)
        }
        if (tv.known) { Spacer(Modifier.height(11.dp)); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            @Composable fun key(label: String, say: String, order: String, icon: ImageVector? = null) = Box(Modifier.weight(1f).height(46.dp).springClick { a.tv(order) }.clip(RoundedCornerShape(14.dp)).background(Color(0xCC0A1624)).border(1.dp, gold.copy(alpha = 0.30f), RoundedCornerShape(14.dp)).semantics { contentDescription = say }, contentAlignment = Alignment.Center) {
                if (icon != null) Icon(icon, null, tint = J.ok, modifier = Modifier.size(20.dp)) else Text(label, color = J.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false) }
            key("", "TV on", "on", JIcons.Power); key("Off", "TV off", "off"); key("Vol \u2212", "TV volume down", "down"); key("Vol +", "TV volume up", "up"); key("Pause", "Pause the TV", "pause") } }
    }
}

@Composable
private fun DeskTile(d: CommandDesk, a: CommandActs) {
    val leaf = Color(0xFF7BE3A4)
    Column(Modifier.fillMaxWidth().springClick(a.deskPage).glass(RoundedCornerShape(20.dp)).padding(horizontal = 15.dp, vertical = 13.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Icon(JIcons.Chat, null, tint = leaf, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) { Text("Front desk", color = J.text, fontSize = 15.5.sp); Text(if (d.talking) "Talking to a caller now" else if (d.on) "I talk to customers you miss" else "Tap to let me talk to customers you miss", color = J.text2, fontSize = 12.5.sp) }
            if (d.talking) HoloRing(0.3f, leaf, 22.dp, spinning = true) }
        if (d.now.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 9.dp)) { d.now.forEach { (k, v) -> Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) { Text(v, color = J.text, fontSize = 23.sp, lineHeight = 27.sp, fontWeight = FontWeight.Light); Text(k, color = J.text2, fontSize = 12.sp) } } }
    }
}

@Composable
private fun BizTiles(list: List<CommandBiz>, a: CommandActs) {
    val leaf = Color(0xFF7BE3A4); val on = list.filter { it.on }
    if (on.isEmpty()) { if (list.isNotEmpty()) Row(Modifier.fillMaxWidth().springClick(a.bizPage).glass(RoundedCornerShape(20.dp)).padding(15.dp), verticalAlignment = Alignment.CenterVertically) { Icon(JIcons.Pulse, null, tint = leaf, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(11.dp)); Text("Your business in numbers. Tap to sign in once.", color = J.text2, fontSize = 13.5.sp, lineHeight = 18.sp) }; return }
    on.forEachIndexed { i, b ->
        if (i > 0) Spacer(Modifier.height(10.dp))
        Column(Modifier.fillMaxWidth().springClick(a.bizPage).glass(RoundedCornerShape(20.dp)).padding(horizontal = 15.dp, vertical = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Text(b.name, color = lerp(leaf, Color.White, 0.3f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)); if (b.busy) HoloRing(0.3f, leaf, 18.dp, spinning = true) }
            if (b.now.isEmpty()) Text(b.line.ifBlank { "Looking\u2026" }, color = J.text2, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            b.now.chunked(2).forEach { row -> Row(Modifier.fillMaxWidth().padding(top = 9.dp)) { row.forEach { (k, v) -> Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) { Text(v, color = J.text, fontSize = 23.sp, lineHeight = 27.sp, fontWeight = FontWeight.Light, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(k, color = J.text2, fontSize = 12.sp) } }; if (row.size == 1) Spacer(Modifier.weight(1f)) } }
        }
    }
    Text("Counted on this phone. No job or outside brain sees these.", color = J.text3, fontSize = 11.5.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
}

@Composable
private fun Times(f: CommandFace, a: CommandActs) {
    if (f.laters.isNotEmpty()) { HoloSection("Coming up", J.cyan); Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp)).padding(horizontal = 18.dp, vertical = 12.dp)) {
        f.laters.forEach { (id, at, ask) -> Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(at, color = J.cyan, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold); Text(ask, color = J.text, fontSize = 15.sp, lineHeight = 20.sp) }
            Box(Modifier.size(44.dp).springClick { a.removeLater(id) }.semantics { contentDescription = "Don't do: $ask" }, contentAlignment = Alignment.Center) { Text("\u00D7", color = J.text2, fontSize = 20.sp) }
        } } } }
    HoloSection("Daily routines", J.teal)
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp)).padding(horizontal = 18.dp, vertical = 12.dp)) {
        if (f.routines.isEmpty()) Text("Nothing yet. Say \u201Cevery morning at 8, tell me the weather and my day\u201D.", color = J.text2, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(vertical = 6.dp))
        f.routines.forEach { r -> Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).alpha(if (r.on) 1f else 0.5f)) { Text("${r.clock}  \u00B7  ${r.when_}", color = J.teal, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold); Text(r.ask, color = J.text, fontSize = 15.sp, lineHeight = 20.sp) }
            HoloChip(if (r.on) "On" else "Off", r.on, J.teal) { a.routine(r.id, !r.on) }
            Box(Modifier.size(44.dp).springClick { a.removeRoutine(r.id) }.semantics { contentDescription = "Remove routine ${r.ask}" }, contentAlignment = Alignment.Center) { Text("\u00D7", color = J.text2, fontSize = 20.sp) }
        } }
        Spacer(Modifier.height(6.dp)); HoloButton("Add a routine", Modifier.fillMaxWidth(), J.teal, filled = false, icon = JIcons.Mic, onClick = a.addRoutine); Spacer(Modifier.height(6.dp))
    }
}
