package com.jithish.jarvis.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jithish.jarvis.engine.Phase
import kotlin.math.PI
import kotlin.math.sin

/**
 * JARVIS's face: a glowing core inside turning HUD rings. It breathes when idle, ripples
 * with your voice when listening, spins up while thinking and pulses as it speaks.
 */
@Composable
fun Orb(phase: Phase, level: Float, modifier: Modifier = Modifier, size: Dp = 260.dp) {
    val accent by animateColorAsState(
        when (phase) {
            Phase.Idle -> J.cyan
            Phase.Listening -> J.teal
            Phase.Thinking -> J.violet
            Phase.Speaking -> J.blue
        }, tween(700), label = "accent",
    )
    val second by animateColorAsState(
        when (phase) {
            Phase.Thinking -> J.pink
            Phase.Listening -> J.cyan
            else -> J.violet
        }, tween(900), label = "second",
    )
    val voice by animateFloatAsState(level, spring(dampingRatio = 0.55f, stiffness = 300f), label = "level")
    val energy by animateFloatAsState(
        when (phase) { Phase.Idle -> 0f; Phase.Listening -> 0.6f; Phase.Thinking -> 1f; Phase.Speaking -> 0.8f },
        tween(900), label = "energy",
    )

    val t = rememberInfiniteTransition(label = "orb")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(14_000, easing = LinearEasing)), label = "spin")
    val fast by t.animateFloat(0f, 360f, infiniteRepeatable(tween(2_600, easing = LinearEasing)), label = "fast")
    val breath by t.animateFloat(0f, 1f, infiniteRepeatable(tween(3_800), RepeatMode.Reverse), label = "breath")
    val ripple by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1_900, easing = LinearEasing)), label = "ripple")
    val wave by t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(1_200, easing = LinearEasing)), label = "wave")

    Canvas(modifier.size(size)) {
        val c = center
        val base = this.size.minDimension * 0.2f
        val talk = if (phase == Phase.Speaking) 0.06f * (0.5f + 0.5f * sin(wave * 2)) else 0f
        val r = base * (1f + 0.035f * breath + 0.22f * voice + talk)

        // Ripples while listening.
        if (phase == Phase.Listening) {
            for (k in 0 until 3) {
                val p = (ripple + k / 3f) % 1f
                drawCircle(accent.copy(alpha = (1f - p) * (0.25f + 0.4f * voice)), r * (1.1f + p * 1.3f), c, style = Stroke(1.5.dp.toPx()))
            }
        }

        // Outer glow.
        drawCircle(
            Brush.radialGradient(listOf(accent.copy(alpha = 0.42f), second.copy(alpha = 0.12f), Color.Transparent), c, r * 2.5f),
            r * 2.5f, c,
        )

        // HUD rings: broken arcs turning in opposite directions.
        val ringW = 1.6.dp.toPx()
        val outer = base * 1.72f
        rotate(spin + energy * fast, c) {
            for (k in 0 until 4) {
                drawArc(
                    accent.copy(alpha = 0.75f), startAngle = k * 90f + 8f, sweepAngle = 62f, useCenter = false,
                    topLeft = Offset(c.x - outer, c.y - outer), size = Size(outer * 2, outer * 2), style = Stroke(ringW, cap = StrokeCap.Round),
                )
            }
        }
        val mid = base * 1.45f
        rotate(-spin * 1.6f - energy * fast * 0.5f, c) {
            for (k in 0 until 3) {
                drawArc(
                    second.copy(alpha = 0.55f), startAngle = k * 120f, sweepAngle = 34f, useCenter = false,
                    topLeft = Offset(c.x - mid, c.y - mid), size = Size(mid * 2, mid * 2), style = Stroke(ringW * 2.2f, cap = StrokeCap.Round),
                )
            }
        }
        // Tick marks.
        val tickR = base * 1.95f
        rotate(spin * 0.25f, c) {
            for (k in 0 until 60) {
                val a = (k / 60f) * 2 * PI.toFloat()
                val len = if (k % 5 == 0) 7.dp.toPx() else 3.dp.toPx()
                drawLine(
                    Color.White.copy(alpha = if (k % 5 == 0) 0.28f else 0.12f),
                    ringPoint(c.x, c.y, tickR, a), ringPoint(c.x, c.y, tickR + len, a), strokeWidth = 1.dp.toPx(),
                )
            }
        }

        // The core sphere with a highlight.
        drawCircle(
            Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.95f), accent, J.blue.copy(alpha = 0.9f), second.copy(alpha = 0.85f), Color(0xFF0A1024)),
                Offset(c.x - r * 0.35f, c.y - r * 0.4f), r * 1.55f,
            ),
            r, c,
        )
        drawCircle(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.35f)), c, r), r, c)
        drawCircle(Color.White.copy(alpha = 0.18f + 0.2f * energy), r, c, style = Stroke(1.dp.toPx()))
    }
}
