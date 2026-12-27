package com.jithish.jarvis.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithish.jarvis.core.BoardNext
import com.jithish.jarvis.core.BoardTile
import com.jithish.jarvis.core.Mission
import com.jithish.jarvis.core.MissionStage
import com.jithish.jarvis.core.TvBoard
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.sin

/*
 * 3.7.0: the command centre across the room. One still screen for a TV: the jobs round the core on the
 * left, how each goes and the business in counts on the right, and along the bottom what was said into
 * the remote and what JARVIS answered. Big letters, nothing to scroll, and one button: OK to talk.
 */

/** How the TV and the phone stand, and what the TV itself is doing. */
data class WallFace(
    val board: TvBoard? = null, /** The phone's clock, as the TV reckons it. */ val now: Long = System.currentTimeMillis(), val linked: Boolean = false,
    /** The code to type on the phone, when the two aren't paired yet. */ val code: String = "", val phone: String = "",
    /** The remote's microphone is open, and what it has caught. */ val listening: Boolean = false, val hearing: String = "", val level: Float = 0f, val speaking: Boolean = false, val problem: String = "",
    /** A few steps this way and that over the hours, so no line stays in one place on the screen. */ val drift: Int = 0,
    /** 4.0.0: where the character stands on this screen, so the board makes room; whether the arrows move it now; and a question with two answers, the chosen one lit (-1: none). */
    val person: com.jithish.jarvis.persona.Spot? = null, val moving: Boolean = false, val ask: Int = -1, val askLine: String = "",
)

private val leaf = Color(0xFF7BE3A4)
private val clockShape = DateTimeFormatter.ofPattern("h:mm", Locale.ENGLISH); private val half = DateTimeFormatter.ofPattern("a", Locale.ENGLISH); private val dayShape = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)

@Composable
fun WallDeck(f: WallFace) {
    val b = f.board
    Box(Modifier.fillMaxSize().background(Color(0xFF020409))) {
        val mood = if (f.listening) HoloMood.Listening else when (b?.mood) { "thinking" -> HoloMood.Thinking; "listening" -> HoloMood.Listening; "speaking" -> HoloMood.Speaking; else -> if (f.speaking) HoloMood.Speaking else HoloMood.Calm }
        val tint by animateColorAsState(moodTint(mood), tween(700), label = "wall")
        Canvas(Modifier.fillMaxSize()) { roomLight(0f, tint, 0.55f) }
        val dx = listOf(0, 3, 5, 3, 0, -3, -5, -3)[f.drift % 8]; val dy = listOf(0, 2, 0, -2)[f.drift / 2 % 4]
        // The character has the room it stands in: the board moves up beside it, unless it was put in the middle.
        val wide = f.person?.takeIf { f.board != null && f.code.isBlank() }?.let { it.size * com.jithish.jarvis.persona.Spot.WIDE * 540f * 0.80f } ?: 0f; val x = f.person?.x ?: 0.5f
        val left by androidx.compose.animation.core.animateFloatAsState(if (wide > 0f && x < 0.34f) wide else 0f, tween(500), label = "left"); val right by androidx.compose.animation.core.animateFloatAsState(if (wide > 0f && x > 0.66f) wide else 0f, tween(500), label = "right")
        Column(Modifier.fillMaxSize().offset(dx.dp, dy.dp).padding(start = (46f + left).dp, end = (46f + right).dp, top = 26.dp, bottom = 26.dp)) {
            if (f.code.isNotBlank()) Pairing(f) else if (b == null) Waiting(f) else { Head(f, b); Spacer(Modifier.height(6.dp)); Middle(f, b, Modifier.weight(1f)); Spacer(Modifier.height(10.dp)); Voice(f, b, mood, tint) }
        }
        if (f.moving) Text("The arrows move me. OK sets me down.", color = Color(0xFF04121C), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.TopStart).padding(start = (206f + left).dp, top = 26.dp).background(J.cyan, RoundedCornerShape(20.dp)).padding(horizontal = 20.dp, vertical = 10.dp))
        if (f.ask >= 0) Box(Modifier.fillMaxSize().background(Color(0xCC01030A)), contentAlignment = Alignment.Center) { Column(Modifier.width(560.dp).glass(RoundedCornerShape(26.dp), strong = true).padding(30.dp)) {
            Text(f.askLine, color = J.text, fontSize = 21.sp, lineHeight = 30.sp, fontWeight = FontWeight.Light); Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { listOf("Yes, show me", "Not now").forEachIndexed { i, t -> val on = f.ask == i; Text(t, color = if (on) Color(0xFF04121C) else J.text, fontSize = 17.sp, fontWeight = FontWeight.Medium, modifier = Modifier.background(if (on) J.cyan else Color(0x33FFFFFF), RoundedCornerShape(16.dp)).padding(horizontal = 24.dp, vertical = 12.dp)) } } } }
    }
}

@Composable
private fun Head(f: WallFace, b: TvBoard) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
    val z = Instant.ofEpochMilli(f.now).atZone(ZoneId.systemDefault()); val open = b.jobs.map(TvBoard::mission).filter { it.open }
    Column(Modifier.weight(1f)) {
        Text("J.A.R.V.I.S.", color = J.text, fontSize = 17.sp, letterSpacing = 6.sp, fontWeight = FontWeight.Medium)
        Text(if (!f.linked) "The phone is out of reach. This is how things stood." else headline(open), color = if (f.linked) J.text2 else J.amber, fontSize = 14.sp, modifier = Modifier.padding(top = 3.dp))
    }
    Column(horizontalAlignment = Alignment.End) {
        Row(verticalAlignment = Alignment.Bottom) { Text(clockShape.format(z), color = J.text, fontSize = 34.sp, lineHeight = 36.sp, fontWeight = FontWeight.Light); Text(half.format(z).uppercase(), color = J.text2, fontSize = 13.sp, modifier = Modifier.padding(start = 5.dp, bottom = 4.dp)) }
        Text(dayShape.format(z), color = J.text2, fontSize = 13.sp)
    }
}

@Composable
private fun Middle(f: WallFace, b: TvBoard, modifier: Modifier) = BoxWithConstraints(modifier.fillMaxWidth()) {
    val all = b.jobs.map(TvBoard::mission); val open = all.filter { it.open }.sortedBy { it.id }; val past = all.filterNot { it.open }.sortedByDescending { it.end }; val colour = tints(open)
    val clock = workClock(open.any { it.running } && f.linked, saving = true); val high = maxHeight.value
    // Beside the character there is less room across: a smaller ring, and fewer counts rather than cut ones.
    val ring = ((high - 50f) / 0.86f).coerceIn(240f, 400f).coerceAtMost(if (maxWidth.value < 760f) maxWidth.value * 0.40f else 400f); val side = maxWidth.value - ring - 26f; val counts = ((side - 144f) / 88f).toInt().coerceIn(1, 4); val tiles = if (side < 420f) 2 else 3
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(26.dp)) {
        // The ring, as wide as the height allows with the brains' names under it.
        Column(Modifier.width(ring.dp).fillMaxHeight(), verticalArrangement = Arrangement.Center) { Table(CommandFace(all, b.lanes.map(TvBoard::lane), f.now), open, colour, clock) }
        // The right side is filled from the top, and only with what there's room for.
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(GAP.dp)) {
            var left = high; fun fits(h: Float) = (left >= h).also { if (it) left -= h + GAP }
            if (b.asks.isNotBlank() && fits(76f)) Panel(J.amber) { Text(b.asks, color = J.text, fontSize = 16.sp, lineHeight = 21.sp, maxLines = 2, overflow = TextOverflow.Ellipsis); Text("Answer it on your phone.", color = J.amber, fontSize = 13.sp) }
            val show = open.sortedBy { if (it.stage == MissionStage.Asking) 0 else if (it.running) 1 else 2 }.take(if (b.asks.isNotBlank()) 1 else 2)
            val glance = show.size == 1 && b.tiles.isNotEmpty(); val forJobs = left - (if (glance) 86f + GAP else 0f) - (if (open.size > show.size) 26f else 0f)
            val each = if (show.isEmpty()) 0f else (forJobs - GAP * (show.size - 1)) / show.size; val most = ((each - 56f) / 42f).toInt().coerceIn(1, 7)
            show.forEach { m -> left -= 56f + 42f * minOf(m.steps.size, most) + GAP; Job(m, colour[m.id] ?: J.cyan, f.now, most) }
            if (open.size > show.size && fits(18f)) Text("and ${open.size - show.size} more ${if (open.size - show.size == 1) "job" else "jobs"}", color = J.text2, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
            if (glance) { left -= 86f + GAP; Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GAP.dp)) { b.tiles.take(tiles).forEach { t -> Glance(t, Modifier.weight(1f)) } } }
            if (open.isEmpty()) {
                past.firstOrNull()?.takeIf { f.now - it.end < 12 * 3_600_000L && fits(72f) }?.let { m -> val c = if (m.stage == MissionStage.Done) J.ok else J.amber; Panel(c) { Text(if (m.stage == MissionStage.Done) "Finished. The work itself is on your phone." else word(m), color = c, fontSize = 13.sp); Text(m.title, color = J.text, fontSize = 18.sp, lineHeight = 23.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
                b.tiles.take(3).forEach { t -> if (fits(66f)) Strip(t, counts) }
            }
            if (show.size < 2 && b.next.isNotEmpty() && left >= 60f) { Next(b.next.take(((left - 36f) / 24f).toInt().coerceIn(1, 4))) }
            if (open.isEmpty() && past.isEmpty() && b.tiles.isEmpty() && b.next.isEmpty()) Panel(J.cyan) { Text("Everything is quiet.", color = J.text, fontSize = 20.sp, fontWeight = FontWeight.Light); Text("Give me a big job and watch the parts being worked on here, side by side.", color = J.text2, fontSize = 14.sp, lineHeight = 20.sp) }
        }
    }
}
private const val GAP = 9f

@Composable
private fun Panel(tint: Color, modifier: Modifier = Modifier, content: @Composable () -> Unit) = Row(modifier.fillMaxWidth().glass(RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 11.dp)) {
    Box(Modifier.padding(top = 4.dp).size(width = 3.dp, height = 20.dp).background(tint, RoundedCornerShape(2.dp))); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { content() } }

@Composable
private fun Job(m: Mission, tint: Color, now: Long, most: Int) = Panel(tint) {
    Row(verticalAlignment = Alignment.CenterVertically) { Text(m.title, color = J.text, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); Spacer(Modifier.width(10.dp))
        Text(if (m.steps.isEmpty()) word(m) else "${m.done}/${m.steps.size}", color = if (m.stage == MissionStage.Asking) J.amber else J.text, fontSize = if (m.steps.isEmpty()) 13.sp else 18.sp, fontWeight = FontWeight.Light) }
    if (m.stage == MissionStage.Asking || m.stage == MissionStage.Paused || m.stage == MissionStage.Resting) Text(word(m), color = J.amber, fontSize = 13.sp)
    if (m.steps.isNotEmpty()) { val l = if (m.steps.size <= most) m.steps else { val busy = m.steps.filter { it.state == com.jithish.jarvis.core.StepState.Working }; val rest = m.steps - busy.toSet(); val keep = (busy + rest.filter { it.state == com.jithish.jarvis.core.StepState.Waiting || it.state == com.jithish.jarvis.core.StepState.Held } + rest.asReversed()).distinct().take(most); m.steps.filter { it in keep } }
        TimeLanes(m.copy(steps = l), tint, now) }
}

/** One business in a line across. */
@Composable
private fun Strip(t: BoardTile, counts: Int) = Row(Modifier.fillMaxWidth().height(66.dp).glass(RoundedCornerShape(18.dp)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.width(112.dp)) { Row(verticalAlignment = Alignment.CenterVertically) { if (t.live) { Box(Modifier.size(8.dp).background(leaf, CircleShape)); Spacer(Modifier.width(6.dp)) }; Text(t.title, color = lerp(leaf, Color.White, 0.3f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }; if (t.live) Text("On a call now", color = leaf, fontSize = 11.5.sp, maxLines = 1) }
    if (t.counts.isEmpty()) Text(t.line, color = J.text2, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    t.counts.take(counts).forEach { c -> Column(Modifier.weight(1f)) { Text(c.value, color = J.text, fontSize = if (c.value.length > 8) 17.sp else 21.sp, lineHeight = 25.sp, fontWeight = FontWeight.Light, maxLines = 1, softWrap = false); Text(c.name, color = J.text2, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
}

/** The one count that says most, while a job has the room. */
@Composable
private fun Glance(t: BoardTile, modifier: Modifier) = Column(modifier.height(86.dp).glass(RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 9.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) { Text(t.title, color = lerp(leaf, Color.White, 0.3f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); if (t.live) Box(Modifier.size(8.dp).background(leaf, CircleShape)) }
    val c = if (t.id == "desk") t.counts.lastOrNull() else t.counts.firstOrNull()
    if (c == null) Text(t.line, color = J.text2, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) else { Text(c.value, color = J.text, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Light, maxLines = 1); Text(c.name, color = J.text2, fontSize = 11.5.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
private fun Next(l: List<BoardNext>) = Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 10.dp)) {
    Text("Coming up", color = J.teal, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    l.forEach { n -> Row(Modifier.fillMaxWidth().padding(top = 5.dp)) { Text(n.time, color = J.text2, fontSize = 13.5.sp, maxLines = 1, modifier = Modifier.widthIn(min = 96.dp).padding(end = 10.dp)); Text(n.what, color = J.text, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)) } }
}

/** What was said and answered, or how to begin. */
@Composable
private fun Voice(f: WallFace, b: TvBoard, mood: HoloMood, tint: Color) {
    val heard = if (f.listening) f.hearing else b.heard; val busy = mood != HoloMood.Calm
    Row(Modifier.fillMaxWidth().height(82.dp).glass(RoundedCornerShape(22.dp), strong = busy).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(46.dp).background(tint.copy(alpha = if (busy) 0.30f else 0.14f), CircleShape), contentAlignment = Alignment.Center) { Icon(JIcons.Mic, null, tint = lerp(tint, Color.White, 0.5f), modifier = Modifier.size(23.dp)) }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            when {
                f.problem.isNotBlank() -> Text(f.problem, color = J.amber, fontSize = 17.sp, lineHeight = 22.sp, maxLines = 2)
                f.listening && f.hearing.isBlank() -> Text("I'm listening\u2026", color = lerp(tint, Color.White, 0.5f), fontSize = 21.sp, fontWeight = FontWeight.Light)
                f.listening -> Text("\u201C${f.hearing}\u201D", color = lerp(tint, Color.White, 0.6f), fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.Light, maxLines = 2, overflow = TextOverflow.Ellipsis)
                heard.isBlank() && b.reply.isBlank() -> { Text("Press OK and talk to me", color = J.text, fontSize = 21.sp, fontWeight = FontWeight.Light); Text("\u201CHow is the job going?\u201D  \u00B7  \u201CHow many duties today?\u201D  \u00B7  \u201CPlay something calm\u201D", color = J.text2, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                else -> { if (heard.isNotBlank()) Text("\u201C$heard\u201D", color = J.text2, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); val r = b.reply.ifBlank { b.status.ifBlank { "Thinking" } + "\u2026" }; Text(r, color = J.text, fontSize = if (r.length > 150) 15.sp else 19.sp, lineHeight = if (r.length > 150) 19.sp else 24.sp, fontWeight = FontWeight.Light, maxLines = if (r.length > 150) 3 else 2, overflow = TextOverflow.Ellipsis) }
            }
        }
        if (f.listening || mood == HoloMood.Speaking) { val c = frameClock(); Canvas(Modifier.size(width = 92.dp, height = 40.dp)) { val n = 13; val w = size.width / n
            for (i in 0 until n) { val wave = 0.5f + 0.5f * sin(c.value * 7f + i * 0.9f); val h = size.height * (0.12f + (if (f.listening) f.level.coerceIn(0f, 1f) * 0.8f + 0.08f else 0.6f) * wave).coerceAtMost(1f); drawRoundRect(tint.copy(alpha = 0.85f), Offset(i * w + w * 0.28f, (size.height - h) / 2), Size(w * 0.44f, h), CornerRadius(w * 0.22f)) } } }
    }
}

@Composable
private fun Pairing(f: WallFace) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text("J.A.R.V.I.S.", color = J.text, fontSize = 20.sp, letterSpacing = 8.sp, fontWeight = FontWeight.Medium)
    Text("Join this TV to your phone", color = J.text, fontSize = 30.sp, fontWeight = FontWeight.Light, modifier = Modifier.padding(top = 26.dp))
    Text("On the phone, open JARVIS, then TV, then \u201CJARVIS on the TV\u201D, and type this code. Both must be on the same Wi-Fi.", color = J.text2, fontSize = 16.sp, lineHeight = 23.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp).widthIn(max = 560.dp))
    Text(f.code, color = J.cyan, fontSize = 62.sp, letterSpacing = 8.sp, fontWeight = FontWeight.Light, modifier = Modifier.padding(top = 26.dp))
    if (f.problem.isNotBlank()) Text(f.problem, color = J.amber, fontSize = 15.sp, modifier = Modifier.padding(top = 14.dp))
} }

@Composable
private fun Waiting(f: WallFace) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally) {
    LiveCore(HoloMood.Calm, 0f, J.cyan, 210.dp, points = 220)
    Text(if (f.linked) "One moment\u2026" else "Looking for ${f.phone.ifBlank { "your phone" }}", color = J.text, fontSize = 26.sp, fontWeight = FontWeight.Light, modifier = Modifier.padding(top = 18.dp))
    Text(f.problem.ifBlank { "Open JARVIS on the phone, on the same Wi-Fi. Hold OK here to pair another phone." }, color = J.text2, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp).widthIn(max = 560.dp).alpha(0.95f))
} }
