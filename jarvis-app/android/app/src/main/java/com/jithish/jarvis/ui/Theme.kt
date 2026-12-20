package com.jithish.jarvis.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

object J {
    val bg = Color(0xFF04060B)
    val cyan = Color(0xFF4FD1FF)
    val blue = Color(0xFF3A7BFF)
    val violet = Color(0xFF8B5CF6)
    val pink = Color(0xFFFF5EA8)
    val teal = Color(0xFF2EE6C5)
    val amber = Color(0xFFFFB547)
    val text = Color(0xFFF2F5FA)
    val text2 = Color(0xFF9AA4B2)
    val text3 = Color(0xFF5E6878)
    val glass = Color.White.copy(alpha = 0.055f)
    val glassStrong = Color.White.copy(alpha = 0.09f)
    val line = Color.White.copy(alpha = 0.11f)
    val danger = Color(0xFFFF6B6B)
    val ok = Color(0xFF4ADE80)
}

@Composable
fun JarvisTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = J.cyan, onPrimary = Color(0xFF00131C), secondary = J.violet, background = J.bg, surface = Color(0xFF0B0F18),
        onBackground = J.text, onSurface = J.text, surfaceVariant = Color(0xFF151B28), onSurfaceVariant = J.text2, outline = J.line,
    )
    val type = MaterialTheme.typography.let { t ->
        t.copy(
            displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Light, fontSize = 34.sp, letterSpacing = (-0.5).sp),
            headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 22.sp, lineHeight = 30.sp),
            titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 16.sp),
            bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 23.sp),
            bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 20.sp),
            labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 1.6.sp),
        )
    }
    MaterialTheme(colorScheme = scheme, typography = type, content = content)
}

/**
 * 0.5.0 Liquid Glass panel, in the style of iOS 26: a clear body that lets the colours behind
 * show through, a bright specular highlight across the top, a light rim that is brightest on
 * the upper edge and a faint inner glow at the bottom, like light bending through glass.
 * Drawn in code; no Apple artwork.
 */
fun Modifier.glass(shape: Shape = RoundedCornerShape(26.dp), strong: Boolean = false): Modifier =
    this.clip(shape)
        .background(
            Brush.verticalGradient(
                if (strong) listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.10f))
                else listOf(Color.White.copy(alpha = 0.15f), Color.White.copy(alpha = 0.055f)),
            ),
        )
        .drawWithContent {
            // Specular highlight: a soft sheen across the upper part of the glass.
            drawRect(
                Brush.radialGradient(
                    listOf(Color.White.copy(alpha = if (strong) 0.20f else 0.14f), Color.Transparent),
                    Offset(size.width * 0.28f, -size.height * 0.15f), maxOf(size.width, size.height) * 0.75f,
                ),
            )
            // Light gathering along the bottom edge, as in thick glass.
            drawRect(
                Brush.verticalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.06f)), size.height * 0.7f, size.height),
            )
            drawContent()
        }
        .border(
            1.dp,
            Brush.linearGradient(
                listOf(Color.White.copy(alpha = 0.62f), Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.32f)),
                start = Offset.Zero, end = Offset.Infinite,
            ),
            shape,
        )

/**
 * Click with a springy squash, like buttons in iOS: the item shrinks a little while pressed and
 * bounces back.
 */
fun Modifier.springClick(onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.92f else 1f, spring(dampingRatio = 0.45f, stiffness = 600f), label = "press")
    this.graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = null, onClick = onClick)
}

@Composable
fun GlassCard(modifier: Modifier = Modifier, padding: Dp = 18.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.glass().padding(padding), content = content)
}

fun Modifier.plainClick(onClick: () -> Unit): Modifier = this.then(
    Modifier.clickable(interactionSource = MutableInteractionSource(), indication = null, onClick = onClick),
)

/**
 * 0.5.0: a vivid, slowly moving wallpaper of soft colour so the Liquid Glass has something to
 * bend: deep blue, violet, magenta and a warm orange, blurred where the phone supports it.
 */
@Composable
fun GlassWallpaper(accent: Color, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val t = rememberInfiniteTransition(label = "wallpaper")
    val a by t.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(30_000, easing = LinearEasing)), label = "a")
    Box(modifier.fillMaxSize().background(Color(0xFF05060C))) {
        Canvas(Modifier.fillMaxSize().then(if (android.os.Build.VERSION.SDK_INT >= 31) Modifier.blur(48.dp) else Modifier)) {
            val w = size.width; val h = size.height
            fun blob(cx: Float, cy: Float, r: Float, c: Color, alpha: Float) =
                drawCircle(Brush.radialGradient(listOf(c.copy(alpha = alpha), c.copy(alpha = alpha * 0.35f), Color.Transparent), Offset(cx, cy), r), r, Offset(cx, cy))
            blob(w * (0.15f + 0.12f * cos(a)), h * (0.12f + 0.05f * sin(a * 2)), w * 0.85f, Color(0xFF2F6BFF), 0.55f)
            blob(w * (0.95f + 0.08f * sin(a)), h * (0.35f + 0.08f * cos(a)), w * 0.75f, Color(0xFF9B4DFF), 0.45f)
            blob(w * (0.1f + 0.1f * sin(a * 0.7f)), h * (0.62f + 0.06f * cos(a * 1.3f)), w * 0.7f, Color(0xFFFF4FA3), 0.32f)
            blob(w * (0.75f + 0.12f * cos(a * 0.6f)), h * (0.95f + 0.03f * sin(a)), w * 0.9f, accent, 0.38f)
        }
        // Darken toward the middle so white text stays easy to read.
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.10f), Color.Black.copy(alpha = 0.38f), Color.Black.copy(alpha = 0.18f)))))
        content()
    }
}

/** Deep space background with slow aurora lights drifting behind the glass. */
@Composable
fun AuroraBackground(accent: Color, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val t = rememberInfiniteTransition(label = "aurora")
    val a by t.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(26_000, easing = LinearEasing)), label = "a")
    val pulse by t.animateFloat(0.85f, 1.1f, infiniteRepeatable(tween(7_000), RepeatMode.Reverse), label = "p")
    Box(modifier.fillMaxSize().background(J.bg)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            fun blob(cx: Float, cy: Float, r: Float, c: Color, alpha: Float) {
                drawCircle(Brush.radialGradient(listOf(c.copy(alpha = alpha), Color.Transparent), Offset(cx, cy), r), r, Offset(cx, cy))
            }
            blob(w * (0.2f + 0.12f * cos(a)), h * (0.18f + 0.06f * sin(a * 2)), w * 0.75f * pulse, J.blue, 0.22f)
            blob(w * (0.85f + 0.1f * sin(a)), h * (0.45f + 0.08f * cos(a)), w * 0.7f, J.violet, 0.16f)
            blob(w * (0.4f + 0.15f * sin(a * 0.5f)), h * (0.92f + 0.04f * cos(a)), w * 0.8f, accent, 0.13f)
            // Vignette
            drawRect(Brush.radialGradient(listOf(Color.Transparent, J.bg.copy(alpha = 0.85f)), Offset(w / 2, h * 0.42f), maxOf(w, h) * 0.9f))
        }
        content()
    }
}

/** A few hand-drawn icons, so the app doesn't need the big icon library. */
object JIcons {
    val Mic: ImageVector by lazy {
        ImageVector.Builder("mic", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(12f, 3f); curveTo(10.3f, 3f, 9f, 4.3f, 9f, 6f); verticalLineTo(12f)
                curveTo(9f, 13.7f, 10.3f, 15f, 12f, 15f); curveTo(13.7f, 15f, 15f, 13.7f, 15f, 12f)
                verticalLineTo(6f); curveTo(15f, 4.3f, 13.7f, 3f, 12f, 3f); close()
            }
            path(stroke = SolidColor(Color.White), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(6f, 11.5f); curveTo(6f, 15f, 8.7f, 17.6f, 12f, 17.6f); curveTo(15.3f, 17.6f, 18f, 15f, 18f, 11.5f)
                moveTo(12f, 17.6f); verticalLineTo(21f)
            }
        }.build()
    }
    val Stop: ImageVector by lazy {
        ImageVector.Builder("stop", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(7.5f, 6f); lineTo(16.5f, 6f); curveTo(17.3f, 6f, 18f, 6.7f, 18f, 7.5f); lineTo(18f, 16.5f)
                curveTo(18f, 17.3f, 17.3f, 18f, 16.5f, 18f); lineTo(7.5f, 18f); curveTo(6.7f, 18f, 6f, 17.3f, 6f, 16.5f)
                lineTo(6f, 7.5f); curveTo(6f, 6.7f, 6.7f, 6f, 7.5f, 6f); close()
            }
        }.build()
    }
    val Chat: ImageVector by lazy {
        ImageVector.Builder("chat", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.White), strokeLineWidth = 1.8f, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 5.5f); curveTo(4f, 4.7f, 4.7f, 4f, 5.5f, 4f); lineTo(18.5f, 4f); curveTo(19.3f, 4f, 20f, 4.7f, 20f, 5.5f)
                lineTo(20f, 14.5f); curveTo(20f, 15.3f, 19.3f, 16f, 18.5f, 16f); lineTo(9f, 16f); lineTo(5f, 20f); lineTo(5f, 16f)
                curveTo(4.4f, 15.8f, 4f, 15.2f, 4f, 14.5f); close()
            }
        }.build()
    }
    val Brain: ImageVector by lazy {
        ImageVector.Builder("memory", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.White), strokeLineWidth = 1.7f, strokeLineCap = StrokeCap.Round) {
                moveTo(12f, 4f); curveTo(9f, 4f, 7f, 5.8f, 7f, 8f); curveTo(5.3f, 8.4f, 4f, 9.9f, 4f, 11.8f)
                curveTo(4f, 13.4f, 4.9f, 14.7f, 6.2f, 15.3f); curveTo(6.4f, 17.9f, 8.4f, 20f, 11f, 20f); lineTo(12f, 20f)
                moveTo(12f, 4f); curveTo(15f, 4f, 17f, 5.8f, 17f, 8f); curveTo(18.7f, 8.4f, 20f, 9.9f, 20f, 11.8f)
                curveTo(20f, 13.4f, 19.1f, 14.7f, 17.8f, 15.3f); curveTo(17.6f, 17.9f, 15.6f, 20f, 13f, 20f); lineTo(12f, 20f)
                moveTo(12f, 4f); verticalLineTo(20f)
            }
        }.build()
    }
}

val JIcons.Eye: ImageVector get() = eyeIcon
val JIcons.Cube: ImageVector get() = cubeIcon
val JIcons.Hand: ImageVector get() = handIcon
val JIcons.Keyboard: ImageVector get() = keyboardIcon

private val keyboardIcon: ImageVector by lazy {
    ImageVector.Builder("keyboard", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.White), strokeLineWidth = 1.7f, strokeLineJoin = StrokeJoin.Round, strokeLineCap = StrokeCap.Round) {
            moveTo(4.5f, 6.5f); lineTo(19.5f, 6.5f); curveTo(20.3f, 6.5f, 21f, 7.2f, 21f, 8f); lineTo(21f, 16f)
            curveTo(21f, 16.8f, 20.3f, 17.5f, 19.5f, 17.5f); lineTo(4.5f, 17.5f); curveTo(3.7f, 17.5f, 3f, 16.8f, 3f, 16f)
            lineTo(3f, 8f); curveTo(3f, 7.2f, 3.7f, 6.5f, 4.5f, 6.5f); close()
            moveTo(8f, 14.5f); lineTo(16f, 14.5f)
        }
        path(fill = SolidColor(Color.White)) {
            for (x in listOf(6f, 9f, 12f, 15f, 18f)) { moveTo(x - 0.8f, 9.2f); lineTo(x + 0.8f, 9.2f); lineTo(x + 0.8f, 10.8f); lineTo(x - 0.8f, 10.8f); close() }
        }
    }.build()
}

private val eyeIcon: ImageVector by lazy {
    ImageVector.Builder("eye", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.White), strokeLineWidth = 1.8f, strokeLineJoin = StrokeJoin.Round) {
            moveTo(2.5f, 12f); curveTo(4.8f, 7.5f, 8.2f, 5.5f, 12f, 5.5f); curveTo(15.8f, 5.5f, 19.2f, 7.5f, 21.5f, 12f)
            curveTo(19.2f, 16.5f, 15.8f, 18.5f, 12f, 18.5f); curveTo(8.2f, 18.5f, 4.8f, 16.5f, 2.5f, 12f); close()
        }
        path(fill = SolidColor(Color.White)) {
            moveTo(12f, 8.8f); curveTo(13.8f, 8.8f, 15.2f, 10.2f, 15.2f, 12f); curveTo(15.2f, 13.8f, 13.8f, 15.2f, 12f, 15.2f)
            curveTo(10.2f, 15.2f, 8.8f, 13.8f, 8.8f, 12f); curveTo(8.8f, 10.2f, 10.2f, 8.8f, 12f, 8.8f); close()
        }
    }.build()
}

private val cubeIcon: ImageVector by lazy {
    ImageVector.Builder("hologram", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.White), strokeLineWidth = 1.7f, strokeLineJoin = StrokeJoin.Round, strokeLineCap = StrokeCap.Round) {
            moveTo(12f, 3f); lineTo(20f, 7.5f); lineTo(20f, 16.5f); lineTo(12f, 21f); lineTo(4f, 16.5f); lineTo(4f, 7.5f); close()
            moveTo(4f, 7.5f); lineTo(12f, 12f); lineTo(20f, 7.5f); moveTo(12f, 12f); lineTo(12f, 21f)
        }
    }.build()
}

private val handIcon: ImageVector by lazy {
    ImageVector.Builder("hand", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.White), strokeLineWidth = 1.7f, strokeLineJoin = StrokeJoin.Round, strokeLineCap = StrokeCap.Round) {
            moveTo(8f, 12f); verticalLineTo(5.5f); curveTo(8f, 4.7f, 8.7f, 4f, 9.5f, 4f); curveTo(10.3f, 4f, 11f, 4.7f, 11f, 5.5f); verticalLineTo(11f)
            moveTo(11f, 4.5f); curveTo(11f, 3.7f, 11.7f, 3f, 12.5f, 3f); curveTo(13.3f, 3f, 14f, 3.7f, 14f, 4.5f); verticalLineTo(11f)
            moveTo(14f, 5.5f); curveTo(14f, 4.7f, 14.7f, 4f, 15.5f, 4f); curveTo(16.3f, 4f, 17f, 4.7f, 17f, 5.5f); verticalLineTo(14f)
            curveTo(17f, 18f, 14.8f, 21f, 11.5f, 21f); curveTo(9f, 21f, 7.6f, 19.6f, 6.3f, 17.5f); lineTo(4.4f, 14.2f)
            curveTo(4f, 13.5f, 4.2f, 12.6f, 4.9f, 12.2f); curveTo(5.6f, 11.8f, 6.5f, 12f, 6.9f, 12.7f); lineTo(8f, 14.5f)
        }
    }.build()
}

/** Little ticks around a circle, for the HUD rings. */
fun ringPoint(cx: Float, cy: Float, r: Float, angle: Float) = Offset(cx + r * cos(angle), cy + r * sin(angle))

@Composable
fun rememberPulse(): Float {
    val t = rememberInfiniteTransition(label = "pulse")
    val v by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "v")
    return remember(v) { v }
}
