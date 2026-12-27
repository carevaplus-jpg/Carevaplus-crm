package com.jithish.jarvis.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/*
 * 2.0.0: the pieces every JARVIS screen is built from: the living core, the room behind it, titles,
 * buttons and the dock. No Android classes here, so any computer can draw them to check how they look.
 */

/** What the core is doing, in the drawing's own words. */
enum class HoloMood { Calm, Listening, Thinking, Speaking }

internal fun moodTint(m: HoloMood, calm: Color = J.cyan): Color = when (m) { HoloMood.Listening -> Color(0xFF86EAFF); HoloMood.Thinking -> Color(0xFFA08BFF); else -> calm }

/** JARVIS's core, alive: it leans in while it listens, comes apart while it thinks and moves with the voice. */
@Composable
fun LiveCore(mood: HoloMood, level: Float, tint: Color, size: Dp, modifier: Modifier = Modifier, room: Boolean = false, points: Int = 420) {
    val clock = frameClock(calm = mood == HoloMood.Calm)
    val model = remember(points) { HoloModel(points, plates = true) }; val eye = remember { Eye() }
    val now = androidx.compose.runtime.rememberUpdatedState(level); val pose = livePose(mood, { now.value }, tint)
    Canvas(modifier.size(size).graphicsLayer()) {
        val c = center; val r = this.size.minDimension * (if (room) 0.20f else 0.205f)
        holoCore(model, eye, clock.value, pose(), c, r, detail = true)
    }
}

@Composable
internal fun livePose(mood: HoloMood, level: () -> Float, tint: Color): () -> HoloPose {
    // 4.1.0: the loudness is eased here, as it's drawn, so it moves nothing but the drawing.
    val ease = remember { object { var v = 0f; var at = 0L; fun to(x: Float): Float { val t = System.nanoTime(); val dt = ((t - at) / 1e6f).coerceIn(0f, 100f); at = t; v += (x.coerceIn(0f, 1f) - v) * (1 - kotlin.math.exp(-dt / 45f)); return v } } }
    val listen by animateFloatAsState(if (mood == HoloMood.Listening) 1f else 0f, tween(420), label = "listen")
    val think by animateFloatAsState(if (mood == HoloMood.Thinking) 1f else 0f, tween(620), label = "think")
    val speak by animateFloatAsState(if (mood == HoloMood.Speaking) 1f else 0f, tween(420), label = "speak")
    val energy by animateFloatAsState(when (mood) { HoloMood.Calm -> 0.16f; HoloMood.Listening -> 0.45f; HoloMood.Thinking -> 0.95f; HoloMood.Speaking -> 0.6f }, tween(800), label = "energy")
    val color by animateColorAsState(tint, tween(600), label = "tint")
    return { HoloPose(1f, 0f, 0.42f + 0.25f * speak, energy, 0f, 0f, 0f, 0f, -1f, -1f, color, ease.to(level()), listen, think, speak) }
}

/** The room every screen stands in: near-black blue, a faint floor running away, and motes of light. */
@Composable
fun HoloRoom(tint: Color, modifier: Modifier = Modifier, quiet: Boolean = true, content: @Composable BoxScope.() -> Unit) {
    val clock = frameClock(calm = true); val color by animateColorAsState(tint, tween(900), label = "room")
    Box(modifier.fillMaxSize().background(Color(0xFF020409))) {
        SlowLight { roomGlow(it, color, if (quiet) 0.55f else 1f) }
        Canvas(Modifier.fillMaxSize().graphicsLayer()) { motes(clock.value, color) }
        content()
    }
}

/**
 * 4.1.0: a room's light changes so slowly that ten times a second is plenty. It's painted on a sheet of its own, and in between
 * the chip lays that sheet down as it is, instead of mixing the whole screen's light anew for every frame.
 */
@Composable
internal fun SlowLight(modifier: Modifier = Modifier, moving: Boolean = true, draw: DrawScope.(Float) -> Unit) {
    val t = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    if (moving) androidx.compose.runtime.LaunchedEffect(Unit) { val from = System.nanoTime(); while (true) { kotlinx.coroutines.delay(100); androidx.compose.runtime.withFrameNanos { }; t.floatValue = (System.nanoTime() - from) / 1_000_000_000f } }
    Canvas(modifier.fillMaxSize().graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }) { draw(t.floatValue) }
}

internal fun DrawScope.roomLight(t: Float, tint: Color, k: Float) { roomGlow(t, tint, k); motes(t, tint) }

internal fun DrawScope.roomGlow(t: Float, tint: Color, k: Float) {
    val w = size.width; val h = size.height
    drawRect(Brush.radialGradient(listOf(tint.copy(alpha = 0.16f * k), Color.Transparent), Offset(w * (0.5f + 0.18f * sin(t * 0.11f)), h * 0.05f), w * 1.05f))
    drawRect(Brush.radialGradient(listOf(Color(0xFF2747C8).copy(alpha = 0.20f * k), Color.Transparent), Offset(w * (0.95f + 0.05f * cos(t * 0.13f)), h * 0.55f), w * 0.95f))
    drawRect(Brush.radialGradient(listOf(J.teal.copy(alpha = 0.09f * k), Color.Transparent), Offset(0f, h * 0.92f), w * 0.9f))
    // A fine grid of light, brighter where a slow band passes over it.
    val step = w / 9f; val band = h * ((t * 0.045f) % 1.4f - 0.2f)
    val down = Brush.verticalGradient(listOf(Color.Transparent, tint, Color.Transparent)); val across = Brush.horizontalGradient(listOf(Color.Transparent, tint, Color.Transparent))
    for (i in 1..8) drawLine(down, Offset(i * step, 0f), Offset(i * step, h), 1f, alpha = 0.055f * k)
    var y = step * 0.5f
    while (y < h) { val near = (1 - kotlin.math.abs(y - band) / (h * 0.12f)).coerceIn(0f, 1f); drawLine(across, Offset(0f, y), Offset(w, y), 1f, alpha = (0.045f + 0.13f * near) * k); y += step }
}

/** A section's name: a lit mark, the words, and a line running off into the dark. */
@Composable
fun HoloSection(text: String, tint: Color = J.cyan) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 24.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 3.dp, height = 13.dp).background(tint, RoundedCornerShape(2.dp)))
        Spacer(Modifier.width(9.dp))
        Text(text.uppercase(), color = lerp(tint, Color.White, 0.45f), fontSize = 11.5.sp, letterSpacing = 1.8.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(0.35f, fill = true).height(1.dp).background(Brush.horizontalGradient(listOf(tint.copy(alpha = 0.45f), Color.Transparent))))
    }
}

/** The top of a screen: the way back, its name, and one quiet line under it. */
@Composable
fun HoloTop(title: String, sub: String = "", onBack: (() -> Unit)?, backIcon: ImageVector? = null, tint: Color = J.cyan, end: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) { HoloIconButton(backIcon ?: JIcons.Back, "Back", onBack); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) {
            // A heading is large already, so with large letters it grows only a little and keeps its last word.
            val scale = LocalDensity.current.fontScale
            Text(title, color = J.text, fontSize = (23f * minOf(scale, 1.1f) / scale).sp, letterSpacing = if (scale > 1.15f) 0.sp else 1.2.sp, fontWeight = FontWeight.Light, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) Text(sub, color = tint.copy(alpha = 0.85f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        end()
    }
}

@Composable
fun HoloIconButton(icon: ImageVector, description: String, onClick: () -> Unit, tint: Color = J.text, lit: Boolean = false) {
    Box(Modifier.size(46.dp).springClick(onClick).glass(CircleShape, strong = lit).semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = if (lit) J.cyan else tint, modifier = Modifier.size(21.dp))
    }
}

/** The main button: a bar of light with a glint crossing it now and then. */
@Composable
fun HoloButton(label: String, modifier: Modifier = Modifier, tint: Color = J.cyan, filled: Boolean = true, icon: ImageVector? = null, /** Without the light that runs over it, for pages that must rest. */ still: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp); val clock = if (filled && !still) frameClock(calm = true) else null
    Row(
        modifier.heightIn(min = 54.dp).springClick(onClick).clip(shape)
            .then(if (filled) Modifier.background(Brush.horizontalGradient(listOf(tint, lerp(tint, Color.White, 0.35f), tint))) else Modifier.background(tint.copy(alpha = 0.07f)).border(1.dp, tint.copy(alpha = 0.55f), shape))
            .drawBehind { if (clock != null) { val q = (clock.value * 0.4f) % 1.9f; val x = size.width * (q * 1.4f - 0.3f); val w = size.height * 1.1f
                drawPath(Path().apply { moveTo(x, 0f); lineTo(x + w * 0.5f, 0f); lineTo(x + w * 0.1f, size.height); lineTo(x - w * 0.4f, size.height); close() }, Color.White.copy(alpha = 0.26f)) } }
            .padding(horizontal = if (filled) 16.dp else 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = if (filled) Color(0xFF00131C) else J.text
        if (icon != null) { Icon(icon, null, tint = ink, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(label, color = ink, fontSize = if (filled) 16.sp else 14.5.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2)
    }
}

/** A small choice that can be on. */
@Composable
fun HoloChip(label: String, on: Boolean = false, tint: Color = J.cyan, icon: ImageVector? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(13.dp); val lit by animateFloatAsState(if (on) 1f else 0f, tween(260), label = "chip")
    Row(Modifier.heightIn(min = 42.dp).springClick(onClick).clip(shape).background(lerp(Color(0xCC0A1624), tint, 0.92f * lit)).border(1.dp, tint.copy(alpha = 0.30f + 0.5f * lit), shape).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val ink = lerp(J.text, Color(0xFF00131C), lit)
        if (icon != null) { Icon(icon, null, tint = ink, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(8.dp)) }
        Text(label, color = ink, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
    }
}

/** "Walls − +": one thing that goes up and down. */
@Composable
fun HoloStepper(label: String, value: String, tint: Color = J.cyan, onLess: () -> Unit, onMore: () -> Unit) {
    val shape = RoundedCornerShape(13.dp)
    Row(Modifier.height(42.dp).clip(shape).background(Color(0xCC0A1624)).border(1.dp, tint.copy(alpha = 0.30f), shape), verticalAlignment = Alignment.CenterVertically) {
        @Composable fun side(sign: String, what: String, go: () -> Unit) = Box(Modifier.width(40.dp).fillMaxHeight().springClick(go).semantics { contentDescription = what }, contentAlignment = Alignment.Center) { Text(sign, color = tint, fontSize = 20.sp, fontWeight = FontWeight.Medium) }
        side("\u2212", "Less: $label", onLess)
        Text(if (value.isBlank()) label else "$label $value", color = J.text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
        side("+", "More: $label", onMore)
    }
}

data class DockItem(val label: String, val icon: ImageVector, val description: String = label, val onClick: () -> Unit)

/** The dock: two doors either side of the talk button. */
@Composable
fun HoloDock(left: List<DockItem>, right: List<DockItem>, talking: Boolean, tint: Color, talkIcon: ImageVector, onTalk: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(92.dp), contentAlignment = Alignment.BottomCenter) {
        Row(Modifier.fillMaxWidth().height(70.dp).glass(RoundedCornerShape(24.dp)).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            @Composable fun RowScope.door(d: DockItem) = Column(Modifier.weight(1f).fillMaxHeight().springClick(d.onClick).semantics { contentDescription = d.description }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(d.icon, null, tint = lerp(tint, Color.White, 0.5f), modifier = Modifier.size(23.dp))
                Text(d.label, color = J.text2, fontSize = 10.5.sp, letterSpacing = 0.sp, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 5.dp))
            }
            left.forEach { door(it) }; Spacer(Modifier.width(76.dp)); right.forEach { door(it) }
        }
        val clock = frameClock(calm = !talking)
        Box(Modifier.align(Alignment.TopCenter).size(76.dp).springClick(onTalk).semantics { contentDescription = if (talking) "Stop" else "Talk" }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2; val t = clock.value
                drawCircle(Color(0xFF020409), r)
                drawCircle(Brush.radialGradient(listOf(lerp(tint, Color.White, 0.55f), tint, lerp(tint, Color(0xFF062338), 0.55f)), center - Offset(0f, r * 0.25f), r * 1.05f), r * 0.76f)
                for (k in 0..2) drawArc(tint.copy(alpha = 0.85f - 0.2f * k), t * (if (talking) 150f else 34f) + k * 120f, 74f, false, Offset(r * 0.09f, r * 0.09f), Size(r * 1.82f, r * 1.82f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            }
            Icon(talkIcon, null, tint = Color(0xFF00131C), modifier = Modifier.size(28.dp))
        }
    }
}

/** A ring that fills, with whatever stands in its middle. */
@Composable
fun HoloRing(progress: Float, tint: Color, size: Dp, spinning: Boolean, modifier: Modifier = Modifier, middle: @Composable () -> Unit = {}) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), tween(700, easing = FastOutSlowInEasing), label = "ring"); val clock = if (spinning) frameClock() else null
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().graphicsLayer()) {
            val r = this.size.minDimension / 2; val w = (r * 0.085f).coerceAtLeast(2f)
            for (k in 0 until 60) { val a = k / 60f * TAU - TAU / 4; val on = k / 60f < p; val o = Offset(cos(a), sin(a)); drawLine((if (on) tint else Color.White).copy(alpha = if (on) 0.95f else 0.14f), center + o * (r * 0.80f), center + o * (r * 0.95f), w * 0.55f, StrokeCap.Round) }
            clock?.let { val t = it.value; drawArc(tint.copy(alpha = 0.8f), t * 110f, 60f, false, Offset(r * 0.32f, r * 0.32f), Size(r * 1.36f, r * 1.36f), style = Stroke(w * 0.45f, cap = StrokeCap.Round)); drawArc(tint.copy(alpha = 0.4f), -t * 70f, 90f, false, Offset(r * 0.32f, r * 0.32f), Size(r * 1.36f, r * 1.36f), style = Stroke(w * 0.3f, cap = StrokeCap.Round)) }
        }
        middle()
    }
}

/** Lights up and rises into place, one item after another. */
@Composable
fun HoloRise(order: Int, content: @Composable () -> Unit) {
    var here by remember { mutableStateOf(false) }; LaunchedEffect(Unit) { here = true }
    val a by animateFloatAsState(if (here) 1f else 0f, tween(420, 40 * order.coerceAtMost(8), FastOutSlowInEasing), label = "rise")
    Box(Modifier.alpha(a).padding(top = ((1 - a) * 14).dp)) { content() }
}
