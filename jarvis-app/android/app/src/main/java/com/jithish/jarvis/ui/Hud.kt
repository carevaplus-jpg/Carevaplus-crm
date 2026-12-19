package com.jithish.jarvis.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithish.jarvis.engine.Phase
import com.jithish.jarvis.engine.Telemetry
import kotlinx.coroutines.delay
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Gold used for the HUD's warm accents (thinking, warnings). */
private val Gold = Color(0xFFFFC24B)
private val Mono = FontFamily.Monospace

/**
 * The arc-reactor style core of the HUD: tick rings, counter-rotating segment arcs, glowing coils
 * and a bright heart. It breathes when idle, pulses with your voice when listening, sweeps while
 * thinking and ripples while talking. The battery level runs round the amber arc.
 * Original artwork drawn in code.
 */
@Composable
fun HudCore(phase: Phase, level: Float, modifier: Modifier = Modifier, size: Dp = 300.dp, battery: Int? = null) {
    val accent by animateColorAsState(
        when (phase) { Phase.Idle -> J.cyan; Phase.Listening -> J.teal; Phase.Thinking -> Gold; Phase.Speaking -> Color(0xFF7FE3FF) },
        tween(600), label = "hud-accent",
    )
    val voice by animateFloatAsState(level, spring(dampingRatio = 0.45f, stiffness = 300f), label = "hud-voice")
    val energy by animateFloatAsState(
        when (phase) { Phase.Idle -> 0.25f; Phase.Listening -> 0.6f; Phase.Thinking -> 1f; Phase.Speaking -> 0.8f }, tween(800), label = "hud-energy",
    )
    val batt by animateFloatAsState((battery ?: 0) / 100f, tween(1200), label = "hud-batt")
    val t = rememberInfiniteTransition(label = "hud")
    val clock by t.animateFloat(0f, 1000f, infiniteRepeatable(tween(1_000_000, easing = LinearEasing)), label = "hud-clock")

    Canvas(modifier.size(size)) {
        val c = center
        val r = min(this.size.width, this.size.height) / 2f
        val sec = clock
        val breathe = 0.5f + 0.5f * sin(sec * 1.6f)

        // Soft glow behind everything.
        drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.22f + 0.18f * energy), Color.Transparent), c, r * 0.95f), r * 0.95f, c)

        // 1. Outer tick ring, slowly turning.
        rotate(sec * 4f, c) {
            for (i in 0 until 120) {
                val a = i * 3f * PI.toFloat() / 180f
                val long = i % 10 == 0
                val r1 = r * (if (long) 0.90f else 0.935f)
                drawLine(accent.copy(alpha = if (long) 0.85f else 0.35f), polar(c, r1, a), polar(c, r * 0.965f, a), if (long) 2.4f else 1.2f)
            }
        }
        drawCircle(accent.copy(alpha = 0.25f), r * 0.985f, c, style = Stroke(1f))

        // 2. Thinking: a bright scanner sweeping round the edge.
        if (energy > 0.85f || phase == Phase.Thinking) {
            rotate(sec * 220f, c) {
                drawArc(
                    Brush.sweepGradient(listOf(Color.Transparent, Gold.copy(alpha = 0.9f), Color.Transparent), c),
                    0f, 70f, false, topLeft = Offset(c.x - r * 0.95f, c.y - r * 0.95f), size = Size(r * 1.9f, r * 1.9f), style = Stroke(5f, cap = StrokeCap.Round),
                )
            }
        }

        // 3. Segmented arcs, turning the other way.
        rotate(-sec * (10f + 40f * energy), c) {
            for (k in 0 until 4) arc(accent.copy(alpha = 0.9f), r * 0.84f, k * 90f + 8f, 62f, 4.5f)
        }
        rotate(sec * (6f + 24f * energy), c) {
            for (k in 0 until 6) arc(accent.copy(alpha = 0.45f), r * 0.78f, k * 60f, 34f, 2f)
        }

        // 4. Battery arc (amber), with a small label gap at the top.
        if (battery != null) {
            arc(Gold.copy(alpha = 0.18f), r * 0.72f, -84f, 348f, 3f)
            arc(if (battery <= 20) J.danger else Gold.copy(alpha = 0.95f), r * 0.72f, -84f, 348f * batt, 3f)
        }

        // 5. Voice ring: bars that follow your voice, or ripple while JARVIS talks.
        val bars = 72
        for (i in 0 until bars) {
            val a = i * 2f * PI.toFloat() / bars
            val amp = when (phase) {
                Phase.Listening -> voice * (0.55f + 0.45f * abs(sin(i * 0.7f + sec * 9f)))
                Phase.Speaking -> 0.25f + 0.55f * abs(sin(i * 0.33f + sec * 7f) * cos(i * 0.11f - sec * 3f))
                Phase.Thinking -> 0.12f + 0.12f * abs(sin(i * 0.5f + sec * 12f))
                Phase.Idle -> 0.05f + 0.05f * breathe
            }
            val r1 = r * 0.63f
            drawLine(accent.copy(alpha = 0.35f + 0.5f * amp), polar(c, r1, a), polar(c, r1 + r * 0.075f * amp + 1f, a), 2.2f, cap = StrokeCap.Round)
        }

        // 6. Reactor coils.
        rotate(sec * 3f, c) {
            for (i in 0 until 10) {
                val a0 = (i * 36f + 4f) * PI.toFloat() / 180f
                val a1 = (i * 36f + 30f) * PI.toFloat() / 180f
                val path = Path().apply {
                    moveTo(polar(c, r * 0.43f, a0)); lineTo(polar(c, r * 0.58f, a0 - 0.02f))
                    lineTo(polar(c, r * 0.58f, a1 + 0.02f)); lineTo(polar(c, r * 0.43f, a1)); close()
                }
                val glow = 0.25f + 0.55f * energy * (0.6f + 0.4f * sin(sec * 4f + i))
                drawPath(path, accent.copy(alpha = glow * 0.55f))
                drawPath(path, accent.copy(alpha = 0.9f), style = Stroke(1.4f))
            }
        }
        drawCircle(accent.copy(alpha = 0.7f), r * 0.40f, c, style = Stroke(2.5f))
        drawCircle(accent.copy(alpha = 0.35f), r * 0.33f, c, style = Stroke(1.2f))

        // 7. The heart: white-hot centre, swelling with your voice.
        val heart = r * (0.24f + 0.04f * breathe * (1f - energy) + 0.06f * voice + 0.03f * energy)
        drawCircle(Brush.radialGradient(listOf(Color.White, accent.copy(alpha = 0.95f), accent.copy(alpha = 0.0f)), c, heart * 1.35f), heart * 1.35f, c)
        drawCircle(Color.White.copy(alpha = 0.85f), heart * 0.42f, c)
    }
}

private fun DrawScope.arc(color: Color, radius: Float, start: Float, sweep: Float, width: Float) {
    drawArc(color, start, sweep, false, topLeft = Offset(center.x - radius, center.y - radius), size = Size(radius * 2, radius * 2), style = Stroke(width, cap = StrokeCap.Round))
}

private fun polar(c: Offset, r: Float, a: Float) = Offset(c.x + r * cos(a), c.y + r * sin(a))
private fun Path.moveTo(o: Offset) = moveTo(o.x, o.y)
private fun Path.lineTo(o: Offset) = lineTo(o.x, o.y)

/** A small labelled readout, like a gauge caption on a heads-up display. */
@Composable
private fun Readout(label: String, value: String, sub: String = "", align: Alignment.Horizontal = Alignment.Start, warn: Boolean = false) {
    Column(horizontalAlignment = align) {
        Text(label, color = J.text3, fontFamily = Mono, fontSize = 10.sp, letterSpacing = 2.sp)
        Text(value, color = if (warn) J.danger else J.text, fontFamily = Mono, fontSize = 20.sp, fontWeight = FontWeight.Medium)
        if (sub.isNotBlank()) Text(sub, color = J.text2, fontFamily = Mono, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The HUD home: the reactor core with live readouts in the corners (time, battery, weather,
 * next event and waiting notifications).
 */
@Composable
fun HudHome(phase: Phase, level: Float, telemetry: Telemetry, coreModifier: Modifier, coreSize: Dp = 290.dp) {
    val now by produceState(ZonedDateTime.now()) { while (true) { value = ZonedDateTime.now(); delay(1000) } }
    val time = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH).format(now)
    val date = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH).format(now).uppercase()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.Top) {
            Readout("TIME", time, date)
            Spacer(Modifier.weight(1f))
            val b = telemetry.batteryPct
            Readout("POWER", if (b == null) "--" else "$b%", if (telemetry.charging) "CHARGING" else "BATTERY", Alignment.End, warn = b != null && b <= 20 && !telemetry.charging)
        }
        // The core takes whatever room is left, so it never runs into the readouts on small phones.
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            val fit = minOf(maxWidth, maxHeight, coreSize)
            if (fit > 40.dp) HudCore(phase, level, coreModifier, fit, telemetry.batteryPct)
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), verticalAlignment = Alignment.Top) {
            val w = telemetry.weather
            Box(Modifier.weight(1f)) {
                Readout("ATMOS", if (w == null) "--" else "${Math.round(w.tempC)}°C", w?.let { (it.describe() + if (it.place.isNotBlank()) " · " + it.place else "").uppercase() } ?: "WEATHER")
            }
            val e = telemetry.nextEvent
            val sub = when {
                e != null && e.allDay -> e.title.uppercase()
                e != null -> DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH).format(java.time.Instant.ofEpochMilli(e.startMillis).atZone(now.zone)) + " " + e.title.uppercase()
                !telemetry.calendarAllowed -> "CALENDAR OFF"
                else -> "CLEAR"
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.TopEnd) {
                Readout("AGENDA", "${telemetry.eventsToday}", sub, Alignment.End)
            }
        }
    }
}

/** A short start-up readout when JARVIS opens, then it fades away. Shown once per launch. */
@Composable
fun BootSequence(lines: List<Pair<String, String>>, onDone: () -> Unit) {
    var shown by remember { mutableIntStateOf(0) }
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        for (i in lines.indices) { delay(170); shown = i + 1 }
        delay(650); visible = false; delay(400); onDone()
    }
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut(tween(400))) {
        Box(Modifier.fillMaxSize().background(J.bg.copy(alpha = 0.92f)), contentAlignment = Alignment.Center) {
            Column(Modifier.clip(RoundedCornerShape(16.dp)).padding(24.dp)) {
                Text("J.A.R.V.I.S.", color = J.cyan, fontFamily = Mono, fontSize = 22.sp, letterSpacing = 6.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(14.dp))
                lines.take(shown).forEach { (k, v) ->
                    Row(Modifier.width(280.dp).padding(vertical = 3.dp)) {
                        Text("▸ $k", color = J.text2, fontFamily = Mono, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Text(v, color = if (v == "OFF" || v == "NO KEY") Gold else J.teal, fontFamily = Mono, fontSize = 12.sp, textAlign = TextAlign.End)
                    }
                }
            }
        }
    }
}

/** Remembers that the boot readout already played in this run of the app. */
object BootState { var played = false }

