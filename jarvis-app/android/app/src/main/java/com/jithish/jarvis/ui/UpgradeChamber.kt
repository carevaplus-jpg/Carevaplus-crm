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
            holoFloor(t, p.tint, c, r * 1.18f, p.energy)
            motes(t, p.tint)
            holoCore(model, eye, t, p, c, r, detail = true)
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
        holoCore(model, eye, clock.value, pose(), center, this.size.minDimension * 0.235f, detail = false)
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
