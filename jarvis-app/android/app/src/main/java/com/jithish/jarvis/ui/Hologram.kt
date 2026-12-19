package com.jithish.jarvis.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithish.jarvis.core.Hologram3D
import com.jithish.jarvis.core.P3
import com.jithish.jarvis.engine.Phase
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * The 3D hologram core: a sphere of light points inside three tilted orbit rings, turning in
 * real 3D (nearer points are bigger and brighter). It swells with your voice when listening,
 * spins up while thinking and pulses while speaking.
 */
@Composable
fun HoloCore(phase: Phase, level: Float, modifier: Modifier = Modifier, size: Dp = 300.dp, scanLine: Boolean = true) {
    val accent by animateColorAsState(
        when (phase) { Phase.Idle -> J.cyan; Phase.Listening -> J.teal; Phase.Thinking -> J.violet; Phase.Speaking -> J.blue },
        tween(700), label = "holo-accent",
    )
    val voice by animateFloatAsState(level, spring(dampingRatio = 0.5f, stiffness = 260f), label = "holo-level")
    val energy by animateFloatAsState(
        when (phase) { Phase.Idle -> 0.15f; Phase.Listening -> 0.55f; Phase.Thinking -> 1f; Phase.Speaking -> 0.75f },
        tween(900), label = "holo-energy",
    )
    val t = rememberInfiniteTransition(label = "holo")
    val clock by t.animateFloat(0f, 1000f, infiniteRepeatable(tween(1_000_000, easing = LinearEasing)), label = "clock")

    val sphere = remember { Hologram3D.sphere(320) }
    val ring = remember { Hologram3D.ring(120) }
    val latitudes = remember { listOf(-0.6f, -0.3f, 0f, 0.3f, 0.6f) }

    Canvas(modifier.size(size)) {
        val r = min(this.size.width, this.size.height) * 0.30f
        val c = center
        val time = clock
        val spin = time * (0.35f + energy * 1.4f)
        val tilt = 0.35f + 0.08f * sin(time * 0.6f)
        val pulse = 1f + 0.05f * sin(time * 3.1f) * energy + voice * 0.18f

        // Soft glow behind everything.
        drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.28f + 0.2f * energy), Color.Transparent), c, r * 2.2f), r * 2.2f, c)

        // Sphere of points, back first so the front draws on top.
        val pts = sphere.map { p ->
            val wobble = 1f + 0.06f * sin(p.y * 9f + time * 4f) * (energy + voice)
            Hologram3D.project(Hologram3D.rotate(P3(p.x * wobble, p.y * wobble, p.z * wobble), tilt, spin), r * pulse)
        }.sortedBy { it.depth }
        for (p in pts) {
            val a = 0.12f + 0.78f * p.depth
            drawCircle(accent.copy(alpha = a), radius = (1.2f + 2.4f * p.depth) * p.scale * (this.size.minDimension / 600f), center = c + Offset(p.x, p.y))
        }

        // Latitude lines on the sphere.
        for (lat in latitudes) {
            val rr = kotlin.math.sqrt(1 - lat * lat)
            drawPath3D(ring.map { P3(it.x * rr, lat, it.z * rr) }, tilt, spin, r * pulse, c, accent.copy(alpha = 0.35f), 1.2f)
        }

        // Three orbit rings at different tilts and speeds.
        val ringColors = listOf(accent, J.violet, J.pink)
        for (i in 0..2) {
            val ax = tilt + 0.9f + i * 0.7f
            val ay = spin * (0.6f + i * 0.35f) * (if (i % 2 == 0) 1f else -1f)
            drawPath3D(ring.map { P3(it.x * (1.45f + i * 0.18f), 0f, it.z * (1.45f + i * 0.18f)) }, ax, ay, r, c,
                ringColors[i].copy(alpha = 0.55f + 0.3f * energy), 2.2f, az = i * 0.5f)
            // A bright "satellite" riding each ring.
            val a = time * (1.2f + i * 0.5f) + i
            val sat = Hologram3D.project(Hologram3D.rotate(P3(kotlin.math.cos(a) * (1.45f + i * 0.18f), 0f, kotlin.math.sin(a) * (1.45f + i * 0.18f)), ax, ay, i * 0.5f), r)
            drawCircle(ringColors[i].copy(alpha = 0.4f + 0.6f * sat.depth), radius = 4f * sat.scale, center = c + Offset(sat.x, sat.y))
        }

        // Bright core.
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.95f), accent.copy(alpha = 0.6f), Color.Transparent), c, r * 0.42f * pulse), r * 0.42f * pulse, c)

        // Outer HUD ticks, turning slowly the other way.
        val ticks = 72
        for (k in 0 until ticks) {
            val ang = (k.toFloat() / ticks) * 2f * PI.toFloat() - spin * 0.15f
            val long = k % 6 == 0
            val r1 = r * 2.05f; val r2 = r * (if (long) 2.18f else 2.11f)
            drawLine(accent.copy(alpha = if (long) 0.55f else 0.25f),
                c + Offset(kotlin.math.cos(ang) * r1, kotlin.math.sin(ang) * r1),
                c + Offset(kotlin.math.cos(ang) * r2, kotlin.math.sin(ang) * r2), strokeWidth = if (long) 2.2f else 1.2f, cap = StrokeCap.Round)
        }

        // A scan line sweeping down, like a projected hologram.
        if (scanLine) {
            val y = c.y - r * 2f + ((time * 0.35f) % 1f) * r * 4f
            drawLine(Brush.horizontalGradient(listOf(Color.Transparent, accent.copy(alpha = 0.35f), Color.Transparent), c.x - r * 2f, c.x + r * 2f),
                Offset(c.x - r * 2f, y), Offset(c.x + r * 2f, y), strokeWidth = 2f, blendMode = BlendMode.Plus)
        }
    }
}

private fun DrawScope.drawPath3D(points: List<P3>, ax: Float, ay: Float, radius: Float, c: Offset, color: Color, width: Float, az: Float = 0f) {
    val proj = points.map { Hologram3D.project(Hologram3D.rotate(it, ax, ay, az), radius) }
    for (i in proj.indices) {
        val a = proj[i]; val b = proj[(i + 1) % proj.size]
        val depth = (a.depth + b.depth) / 2f
        drawLine(color.copy(alpha = color.alpha * (0.15f + 0.85f * depth)), c + Offset(a.x, a.y), c + Offset(b.x, b.y),
            strokeWidth = width * (0.6f + 0.6f * depth), cap = StrokeCap.Round)
    }
}

/**
 * Full-screen hologram. In pyramid mode it draws four copies facing the middle, for the small
 * clear plastic pyramid you stand on the phone: the reflections float as a 3D JARVIS in the air.
 */
@Composable
fun HologramScreen(phase: Phase, level: Float, pyramid: Boolean, caption: String, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        if (!pyramid) {
            HoloCore(phase, level, size = minOf(maxWidth, maxHeight) * 0.95f)
            if (caption.isNotBlank()) Text(caption, color = J.text, fontSize = 18.sp, modifier = Modifier.align(Alignment.BottomCenter).padding(32.dp))
        } else {
            val cell = minOf(maxWidth, maxHeight) / 3f
            // Top, right, bottom, left; each copy has its "up" pointing away from the centre.
            listOf(0f to (0.dp to -cell), 90f to (cell to 0.dp), 180f to (0.dp to cell), 270f to (-cell to 0.dp)).forEach { (deg, off) ->
                Box(Modifier.offset(off.first, off.second).rotate(deg)) {
                    HoloCore(phase, level, size = cell, scanLine = false)
                }
            }
        }
    }
}
