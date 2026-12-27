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
import androidx.compose.ui.draw.drawWithCache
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
    val text2 = Color(0xFFA9B6C6)
    val text3 = Color(0xFF8593A6)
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
 * 2.0.0: a panel of holographic glass: deep blue you can see the room through, lit along its top edge,
 * with a rim of light that fades down its sides. Every card, button and box in JARVIS is made of it.
 */
fun Modifier.glass(shape: Shape = RoundedCornerShape(22.dp), strong: Boolean = false): Modifier =
    this.clip(shape)
        .background(Brush.verticalGradient(if (strong) listOf(Color(0xE6173450), Color(0xE60B1C2E)) else listOf(Color(0xC70F2236), Color(0xBF081420))))
        // 4.1.0: the light on it is mixed once for its size, not for every picture.
        .drawWithCache {
            val glow = Brush.radialGradient(listOf(J.cyan.copy(alpha = if (strong) 0.20f else 0.11f), Color.Transparent), Offset(size.width * 0.22f, 0f), maxOf(size.width * 0.8f, 1f))
            // The lit edge along the top.
            val edge = Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = if (strong) 0.55f else 0.32f), Color.Transparent), 0f, size.width * 0.75f); val thin = androidx.compose.ui.geometry.Size(size.width, 1.2.dp.toPx())
            onDrawWithContent { drawRect(glow); drawRect(edge, size = thin); drawContent() }
        }
        .border(1.dp, Brush.linearGradient(listOf(J.cyan.copy(alpha = if (strong) 0.75f else 0.46f), J.cyan.copy(alpha = 0.12f), J.cyan.copy(alpha = 0.08f), J.blue.copy(alpha = 0.34f)), start = Offset.Zero, end = Offset.Infinite), shape)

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
val JIcons.Back: ImageVector get() = backIcon
val JIcons.Tune: ImageVector get() = tuneIcon
val JIcons.Flag: ImageVector get() = flagIcon
val JIcons.Page: ImageVector get() = pageIcon
val JIcons.Picture: ImageVector get() = pictureIcon
val JIcons.Share: ImageVector get() = shareIcon
val JIcons.Plus: ImageVector get() = plusIcon
val JIcons.Send: ImageVector get() = sendIcon
val JIcons.Tv: ImageVector get() = tvIcon
val JIcons.Link: ImageVector get() = linkIcon
val JIcons.You: ImageVector get() = youIcon
val JIcons.Pulse: ImageVector get() = pulseIcon
val JIcons.Power: ImageVector get() = powerIcon

/** An icon drawn in one pen: [draw] says where it goes. */
private fun line(name: String, draw: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
    path(stroke = SolidColor(Color.White), strokeLineWidth = 1.7f, strokeLineJoin = StrokeJoin.Round, strokeLineCap = StrokeCap.Round, pathBuilder = draw)
}.build()

private fun androidx.compose.ui.graphics.vector.PathBuilder.dot(x: Float, y: Float, r: Float) { moveTo(x - r, y); arcTo(r, r, 0f, true, true, x + r, y); arcTo(r, r, 0f, true, true, x - r, y); close() }
private val backIcon by lazy { line("back") { moveTo(14.5f, 5.5f); lineTo(8f, 12f); lineTo(14.5f, 18.5f) } }
private val tuneIcon by lazy { line("tune") { moveTo(4f, 7f); lineTo(12.5f, 7f); moveTo(17.5f, 7f); lineTo(20f, 7f); dot(15f, 7f, 2.3f); moveTo(4f, 17f); lineTo(6.5f, 17f); moveTo(11.5f, 17f); lineTo(20f, 17f); dot(9f, 17f, 2.3f) } }
private val flagIcon by lazy { line("mission") { dot(12f, 12f, 8.5f); dot(12f, 12f, 3.6f); moveTo(12f, 1.8f); lineTo(12f, 5f); moveTo(12f, 19f); lineTo(12f, 22.2f); moveTo(1.8f, 12f); lineTo(5f, 12f); moveTo(19f, 12f); lineTo(22.2f, 12f) } }
private val pageIcon by lazy { line("page") { moveTo(6f, 3.5f); lineTo(14f, 3.5f); lineTo(18.5f, 8f); lineTo(18.5f, 20.5f); lineTo(6f, 20.5f); close(); moveTo(14f, 3.5f); lineTo(14f, 8f); lineTo(18.5f, 8f); moveTo(9f, 12.5f); lineTo(15.5f, 12.5f); moveTo(9f, 16f); lineTo(13.5f, 16f) } }
private val pictureIcon by lazy { line("picture") { moveTo(4f, 5f); lineTo(20f, 5f); lineTo(20f, 19f); lineTo(4f, 19f); close(); moveTo(4f, 16f); lineTo(9f, 11f); lineTo(13f, 15f); lineTo(15.5f, 12.5f); lineTo(20f, 17f); dot(15.5f, 8.7f, 1.2f) } }
private val shareIcon by lazy { line("share") { moveTo(12f, 15f); lineTo(12f, 3.5f); moveTo(8f, 7f); lineTo(12f, 3.5f); lineTo(16f, 7f); moveTo(7f, 11f); lineTo(5f, 11f); lineTo(5f, 20.5f); lineTo(19f, 20.5f); lineTo(19f, 11f); lineTo(17f, 11f) } }
private val sendIcon by lazy { line("send") { moveTo(12f, 19.5f); lineTo(12f, 5f); moveTo(6f, 11f); lineTo(12f, 5f); lineTo(18f, 11f) } }
private val plusIcon by lazy { line("new") { moveTo(12f, 5f); lineTo(12f, 19f); moveTo(5f, 12f); lineTo(19f, 12f) } }
private val tvIcon by lazy { line("tv") { moveTo(3f, 5f); lineTo(21f, 5f); lineTo(21f, 17f); lineTo(3f, 17f); close(); moveTo(8f, 20.5f); lineTo(16f, 20.5f) } }
private val linkIcon by lazy { line("apps") { dot(6.5f, 6.5f, 2.8f); dot(17.5f, 6.5f, 2.8f); dot(12f, 17.5f, 2.8f); moveTo(9.3f, 6.5f); lineTo(14.7f, 6.5f); moveTo(7.8f, 9f); lineTo(10.7f, 15f); moveTo(16.2f, 9f); lineTo(13.3f, 15f) } }
private val youIcon by lazy { line("you") { dot(12f, 8f, 3.8f); moveTo(4.5f, 20f); curveTo(5.2f, 15.8f, 8.2f, 14f, 12f, 14f); curveTo(15.8f, 14f, 18.8f, 15.8f, 19.5f, 20f) } }
private val pulseIcon by lazy { line("check-up") { moveTo(2.5f, 12f); lineTo(7f, 12f); lineTo(9.5f, 5.5f); lineTo(14f, 18.5f); lineTo(16.5f, 12f); lineTo(21.5f, 12f) } }
private val powerIcon by lazy { line("power") { moveTo(12f, 3.5f); lineTo(12f, 11.5f); moveTo(7.4f, 6.8f); curveTo(5.5f, 8.2f, 4.5f, 10.2f, 4.5f, 12.6f); curveTo(4.5f, 16.8f, 7.8f, 20f, 12f, 20f); curveTo(16.2f, 20f, 19.5f, 16.8f, 19.5f, 12.6f); curveTo(19.5f, 10.2f, 18.5f, 8.2f, 16.6f, 6.8f) } }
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
