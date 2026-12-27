package com.jithish.jarvis.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithish.jarvis.engine.Engine
import com.jithish.jarvis.engine.Phase
import com.jithish.jarvis.engine.UiState
import kotlinx.coroutines.delay
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/*
 * 0.5.0 "Liquid Glass": an Apple-style look in the manner of iOS 26. Clear glass panels with
 * light rims, a glowing colour edge round the whole screen while JARVIS listens or talks, a
 * glass orb with colours swirling inside, and a face-scan style start-up animation. All shapes
 * and motion are drawn in code; no Apple icons, sounds or artwork are used.
 */

private val Blue = Color(0xFF3D7BFF)
private val Violet = Color(0xFFA35BFF)
private val Pink = Color(0xFFFF4FA3)
private val Orange = Color(0xFFFF9A3D)
private val Mint = Color(0xFF4CF0C8)
private val ScanGreen = Color(0xFF34D27B)

@Composable
private fun rememberSeconds(): Float {
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameMillis { it }
        while (true) withFrameMillis { t = (it - start) / 1000f }
    }
    return t
}

private fun glowColors(phase: Phase, talking: Boolean): List<Color> = when {
    talking || phase == Phase.Speaking -> listOf(Orange, Pink, Violet, Blue, Orange)
    phase == Phase.Thinking -> listOf(Violet, Blue, Mint, Violet)
    else -> listOf(Blue, Violet, Pink, Orange, Mint, Blue)
}

/**
 * A soft band of colour running round the edge of the screen, like the glow of a voice
 * assistant: it appears while JARVIS listens, thinks or talks, swirls round, and swells with
 * the sound.
 */
@Composable
fun EdgeGlow(phase: Phase, level: Float, talking: Boolean, modifier: Modifier = Modifier) {
    val active = phase != Phase.Idle || talking
    val shown by animateFloatAsState(if (active) 1f else 0f, tween(if (active) 450 else 700), label = "edgeShown")
    val lv by animateFloatAsState(level.coerceIn(0f, 1f), spring(stiffness = 300f), label = "edgeLevel")
    if (shown < 0.01f) return
    val t = rememberSeconds()
    val colors = glowColors(phase, talking)
    Canvas(modifier.fillMaxSize()) {
        val spin = t * (if (phase == Phase.Thinking) 160f else 70f)
        val corner = 44.dp.toPx()
        // Several passes, wide and faint to narrow and bright, give a soft glow.
        for ((width, alpha) in listOf(34f to 0.10f, 20f to 0.20f, 10f to 0.45f, 4f to 0.9f)) {
            val w = width.dp.toPx() * (0.6f + lv * 0.9f)
            // The colours turn round the edge: a sweep gradient whose start angle moves with time.
            val shader = android.graphics.SweepGradient(center.x, center.y, colors.map { it.copy(alpha = alpha * shown).toArgb() }.toIntArray(), null)
                .apply { setLocalMatrix(android.graphics.Matrix().apply { setRotate(spin, center.x, center.y) }) }
            drawRoundRect(
                brush = ShaderBrush(shader),
                topLeft = Offset(w / 2, w / 2), size = Size(size.width - w, size.height - w),
                cornerRadius = CornerRadius(corner), style = Stroke(w),
            )
        }
        // A bright travelling spark makes the swirl visible even on still frames.
        val per = 2 * (size.width + size.height)
        val d = ((spin / 360f) % 1f) * per
        val p = when {
            d < size.width -> Offset(d, 2f)
            d < size.width + size.height -> Offset(size.width - 2f, d - size.width)
            d < 2 * size.width + size.height -> Offset(size.width - (d - size.width - size.height), size.height - 2f)
            else -> Offset(2f, size.height - (d - 2 * size.width - size.height))
        }
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.7f * shown), Color.Transparent), p, 60.dp.toPx() * (0.6f + lv)), 60.dp.toPx() * (0.6f + lv), p)
    }
}

/**
 * A sphere of liquid glass with coloured light swirling inside. It breathes when idle, ripples
 * when listening, spins faster while thinking and swells with JARVIS's voice.
 */
@Composable
fun GlassOrb(phase: Phase, level: Float, talking: Boolean, modifier: Modifier = Modifier, size: Dp = 240.dp, mood: com.jithish.jarvis.core.Mood? = null) {
    val t = rememberSeconds()
    // 0.7.0: at rest the orb takes the colour of the hour's mood and breathes at its pace.
    val idleTint = mood?.let { Color(0xFF000000.toInt() or it.color) } ?: Blue
    val breathe = (mood?.breathsPerMin ?: 12f) / 12f * 1.3f
    val lv by animateFloatAsState(level.coerceIn(0f, 1f), spring(dampingRatio = 0.5f, stiffness = 400f), label = "orbLevel")
    val tint by animateColorAsState(
        when { talking || phase == Phase.Speaking -> Orange; phase == Phase.Listening -> Blue; phase == Phase.Thinking -> Violet; else -> idleTint },
        tween(500), label = "orbTint",
    )
    val speed = when (phase) { Phase.Thinking -> 2.6f; Phase.Listening -> 1.5f; else -> if (talking) 1.8f else 0.7f }
    Canvas(modifier.size(size)) {
        val c = center
        val R = min(this.size.width, this.size.height) / 2f * (0.80f + 0.06f * sin(t * breathe) * (if (phase == Phase.Idle && !talking) 1f else 0.3f) + lv * 0.14f)
        // Outer halo.
        drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.45f), Color.Transparent), c, R * 1.25f), R * 1.25f, c)
        // Swirling colour inside the glass.
        val blobs = listOf(Blue, Violet, Pink, Orange, Mint)
        for ((i, col) in blobs.withIndex()) {
            val a = t * speed * (0.6f + i * 0.17f) + i * 1.26f
            val r = R * (0.32f + 0.10f * sin(t * 0.9f + i))
            val p = Offset(c.x + cos(a) * R * 0.38f, c.y + sin(a * 1.1f) * R * 0.38f)
            drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.85f), col.copy(alpha = 0f)), p, r * 1.6f), r * 1.6f, p)
        }
        // The glass shell: a clear body, a rim of light and a bright highlight at the top.
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.16f)), c, R), R, c)
        drawCircle(
            Brush.linearGradient(listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.45f)), Offset(c.x - R, c.y - R), Offset(c.x + R, c.y + R)),
            R, c, style = Stroke(R * 0.025f),
        )
        val hl = Offset(c.x - R * 0.30f, c.y - R * 0.45f)
        drawOval(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f), Color.Transparent), hl, R * 0.45f), Offset(hl.x - R * 0.42f, hl.y - R * 0.2f), Size(R * 0.84f, R * 0.4f))
        // Listening: soft rings rolling out of the glass.
        if (phase == Phase.Listening) for (k in 0 until 2) {
            val p = ((t * 0.7f + k * 0.5f) % 1f)
            drawCircle(Color.White.copy(alpha = (1f - p) * 0.35f), R * (1f + p * 0.35f), c, style = Stroke(2f))
        }
    }
}

/**
 * Face-scan style animation: a ring of short lines around a softly drawn face that light up
 * one after another, then turn into a tick. It's an animation only; it doesn't recognise faces.
 */
@Composable
fun FaceScan(progress: Float, done: Float, modifier: Modifier = Modifier, size: Dp = 150.dp) {
    val t = rememberSeconds()
    Canvas(modifier.size(size)) {
        val c = center
        val R = min(this.size.width, this.size.height) / 2f
        val ticks = 60
        for (i in 0 until ticks) {
            val a = i / ticks.toFloat() * 2f * PI.toFloat() - PI.toFloat() / 2f
            val lit = i / ticks.toFloat() < progress
            val col = if (done > 0f) ScanGreen.copy(alpha = 0.9f) else if (lit) Color.White else Color.White.copy(alpha = 0.18f)
            val r1 = R * 0.86f
            val r2 = R * (if (lit && done == 0f) 0.98f + 0.02f * sin(t * 8 + i) else 0.96f)
            drawLine(col, Offset(c.x + cos(a) * r1, c.y + sin(a) * r1), Offset(c.x + cos(a) * r2, c.y + sin(a) * r2), R * 0.035f, StrokeCap.Round)
        }
        val face = 1f - done
        if (face > 0.01f) {
            // A simple face made of soft strokes: eyes, nose line and a small smile.
            val w = R * 0.05f
            val col = Color.White.copy(alpha = 0.9f * face)
            drawLine(col, Offset(c.x - R * 0.24f, c.y - R * 0.22f), Offset(c.x - R * 0.24f, c.y - R * 0.08f), w, StrokeCap.Round)
            drawLine(col, Offset(c.x + R * 0.24f, c.y - R * 0.22f), Offset(c.x + R * 0.24f, c.y - R * 0.08f), w, StrokeCap.Round)
            val nose = Path().apply { moveTo(c.x + R * 0.02f, c.y - R * 0.18f); lineTo(c.x + R * 0.02f, c.y + R * 0.06f); lineTo(c.x - R * 0.06f, c.y + R * 0.06f) }
            drawPath(nose, col, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawArc(col, 20f, 140f, false, Offset(c.x - R * 0.26f, c.y - R * 0.02f), Size(R * 0.52f, R * 0.36f), style = Stroke(w, cap = StrokeCap.Round))
            // The scanning line sweeping over the face.
            val sy = c.y + R * 0.55f * sin(t * 3.2f)
            drawLine(Brush.horizontalGradient(listOf(Color.Transparent, Mint.copy(alpha = 0.8f * face), Color.Transparent), c.x - R * 0.6f, c.x + R * 0.6f),
                Offset(c.x - R * 0.6f, sy), Offset(c.x + R * 0.6f, sy), R * 0.02f)
        }
        if (done > 0f) {
            // The tick draws itself in.
            val path = android.graphics.Path().apply {
                moveTo(c.x - R * 0.30f, c.y + R * 0.02f); lineTo(c.x - R * 0.08f, c.y + R * 0.24f); lineTo(c.x + R * 0.34f, c.y - R * 0.22f)
            }
            val m = android.graphics.PathMeasure(path, false)
            var total = 0f
            do { total += m.length } while (m.nextContour())
            val out = android.graphics.Path()
            val m2 = android.graphics.PathMeasure(path, false)
            m2.getSegment(0f, total * done, out, true)
            drawContext.canvas.nativeCanvas.drawPath(out, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                style = android.graphics.Paint.Style.STROKE; strokeWidth = R * 0.07f; strokeCap = android.graphics.Paint.Cap.ROUND
                strokeJoin = android.graphics.Paint.Join.ROUND; color = android.graphics.Color.WHITE
            })
        }
    }
}


/** Start-up and wake animation: a quick face scan, a tick, then a greeting. */
@Composable
fun FaceScanIntro(greeting: String, fast: Boolean = false, onDone: () -> Unit) {
    val progress = remember { Animatable(0f) }
    val done = remember { Animatable(0f) }
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(if (fast) 650 else 1100, easing = FastOutSlowInEasing))
        done.animateTo(1f, tween(380))
        delay(if (fast) 250 else 650)
        visible = false
        delay(380)
        onDone()
    }
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut(tween(380))) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).plainClick {}, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.semantics { contentDescription = "Face scan" }) {
                Box(Modifier.size(190.dp).glass(RoundedCornerShape(48.dp), strong = true), contentAlignment = Alignment.Center) {
                    FaceScan(progress.value, done.value, size = 150.dp)
                }
                Spacer(Modifier.height(18.dp))
                Text(if (done.value > 0.5f) greeting else "Scanning", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

private fun statusWord(phase: Phase, talking: Boolean) = when {
    talking || phase == Phase.Speaking -> "Speaking"
    phase == Phase.Listening -> "Listening"
    phase == Phase.Thinking -> "Thinking"
    else -> ""
}

/** The Liquid Glass home screen: big title, a glass orb, the words in a glass card and a floating bar. */
@Composable
fun GlassHome(
    engine: Engine, state: UiState, talk: () -> Unit, onChat: () -> Unit, onSettings: () -> Unit,
    onVision: () -> Unit, onHologram: () -> Unit, onEnableWake: () -> Unit = {},
) {
    val settings by engine.settings.flow.collectAsState()
    val voice by engine.voiceLevel.collectAsState()
    val tel by engine.telemetry.collectAsState()
    val talking = voice > 0.015f
    val level = if (talking) voice else engine.loudness(state)
    var typing by rememberSaveable { mutableStateOf(false) }
    var typed by rememberSaveable { mutableStateOf("") }
    val idle = state.phase == Phase.Idle && !talking
    val tap: () -> Unit = { if (idle) talk() else engine.stopAll() }
    val now by produceState(ZonedDateTime.now()) { while (true) { value = ZonedDateTime.now(); delay(15_000) } }
    val mood by engine.mood.collectAsState()
    // 0.7.0: at rest the orb drifts a little, so JARVIS never looks frozen.
    val drift = rememberSeconds()

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 18.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH).format(now).uppercase(), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
                    Text("JARVIS", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
                }
                Pill(if (settings.listenLanguage == "ta-IN") "தமிழ்" else "EN") { engine.toggleListenLanguage() }
                Spacer(Modifier.width(8.dp))
                RoundButton(Icons.Filled.Settings, "Settings", onSettings)
            }
            // Small glass chips with the phone's state.
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                tel.batteryPct?.let { Chip("${it}%" + if (tel.charging) " charging" else "") }
                tel.weather?.let { Chip("${Math.round(it.tempC)}°  ${it.describe()}") }
                Chip(voiceLabel(engine))
            }

            if (!settings.wakeEnabled) WakeOffBanner(onEnableWake)
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                val fit = minOf(maxWidth * 0.78f, maxHeight * 0.92f, 300.dp)
                val dx = if (idle) (7f * sin(drift * 0.33f)) else 0f
                val dy = if (idle) (9f * sin(drift * 0.24f + 1f)) else 0f
                GlassOrb(state.phase, level, talking, Modifier.offset(dx.dp, dy.dp).semantics { contentDescription = "JARVIS orb" }.springClick(tap), size = fit,
                    mood = if (settings.moods) mood else null)
            }

            val word = statusWord(state.phase, talking)
            AnimatedContent(word, transitionSpec = { (fadeIn(tween(220)) + scaleIn(initialScale = 0.9f)) togetherWith fadeOut(tween(160)) }, label = "glassWord") { w ->
                if (w.isEmpty()) IdleTicker(engine, if (settings.wakeEnabled) "Say \u201CHey Jarvis\u201D" else "Tap the orb to talk")
                else Text(
                    w, color = Color.White.copy(alpha = 0.95f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(10.dp))
            val hasWords = state.heard.isNotBlank() || state.reply.isNotBlank() || !settings.hasCloudKey
            if (hasWords) {
                Column(Modifier.fillMaxWidth().heightIn(max = 180.dp).glass(RoundedCornerShape(28.dp)).verticalScroll(rememberScrollState()).padding(18.dp)) {
                    if (state.heard.isNotBlank()) {
                        Text("\u201C${state.heard}\u201D", color = Color.White.copy(alpha = 0.65f), fontStyle = FontStyle.Italic, fontSize = 15.sp)
                        Spacer(Modifier.height(6.dp))
                    }
                    when {
                        state.reply.isNotBlank() -> Text(state.reply, color = Color.White, fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium)
                        !settings.hasCloudKey -> Text("Add a free Groq key in Settings to give me my cloud brain.", color = Color.White.copy(alpha = 0.75f), fontSize = 15.sp)
                    }
                }
            }
            AnimatedVisibility(state.notice != null, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp).glass(RoundedCornerShape(22.dp)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(state.notice.orEmpty(), color = Color.White, modifier = Modifier.weight(1f), fontSize = 14.sp)
                    Icon(Icons.Filled.Close, "Dismiss", tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(20.dp).plainClick { engine.dismissNotice() })
                }
            }
            if (typing) {
                Row(Modifier.fillMaxWidth().padding(top = 10.dp).glass(RoundedCornerShape(30.dp), strong = true).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextField(
                        typed, { typed = it }, Modifier.weight(1f),
                        placeholder = { Text("Type to JARVIS", color = Color.White.copy(alpha = 0.5f)) },
                        maxLines = 3,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { if (typed.isNotBlank()) { engine.submitTyped(typed); typed = "" } }),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                            focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Blue,
                        ),
                    )
                    Box(Modifier.size(42.dp).clip(CircleShape).background(Blue).springClick { if (typed.isNotBlank()) { engine.submitTyped(typed); typed = "" } }, contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = Color.White, modifier = Modifier.size(19.dp))
                    }
                }
            }
            // The floating glass bar.
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 10.dp).glass(RoundedCornerShape(34.dp), strong = true).padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                BarIcon(JIcons.Eye, "Camera vision", onVision)
                BarIcon(JIcons.Keyboard, if (typing) "Hide keyboard" else "Type instead") { typing = !typing }
                Box(
                    Modifier.size(54.dp).clip(CircleShape)
                        .background(Brush.linearGradient(if (idle) listOf(Blue, Violet) else listOf(Pink, Orange)))
                        .semantics { contentDescription = if (idle) "Talk" else "Stop" }
                        .springClick(tap),
                    contentAlignment = Alignment.Center,
                ) { Icon(if (idle) JIcons.Mic else JIcons.Stop, null, tint = Color.White, modifier = Modifier.size(24.dp)) }
                BarIcon(JIcons.Cube, "Hologram", onHologram)
                BarIcon(JIcons.Chat, "Conversation", onChat)
            }
        }
        EdgeGlow(state.phase, level, talking)
    }
    state.confirm?.let { c -> ConfirmOverlay(c.title, c.detail, c.yesLabel, onYes = { engine.answerConfirm(true) }, onNo = { engine.answerConfirm(false) }) }
}

/** Shown while "Hey Jarvis" is switched off, with one tap to switch it on. */
@Composable
fun WakeOffBanner(onEnable: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp).glass(RoundedCornerShape(22.dp)).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("\u201CHey Jarvis\u201D is off", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("Switch it on to call me hands-free, even with the screen off.", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
        }
        Spacer(Modifier.width(10.dp))
        Text("Turn on", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(Blue).springClick(onEnable).padding(horizontal = 14.dp, vertical = 8.dp))
    }
}

@Composable
private fun Chip(text: String) {
    Text(text, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1,
        modifier = Modifier.glass(RoundedCornerShape(14.dp)).padding(horizontal = 11.dp, vertical = 6.dp))
}

@Composable
private fun BarIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).springClick(onClick), contentAlignment = Alignment.Center) {
        Icon(icon, description, tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

/** The Liquid Glass voice screen shown over the lock screen after "Hey Jarvis". */
@Composable
fun GlassVoiceScreen(engine: Engine, onClose: () -> Unit, onOpenApp: () -> Unit) {
    val state by engine.state.collectAsState()
    val voice by engine.voiceLevel.collectAsState()
    val talking = voice > 0.015f
    val level = if (talking) voice else engine.loudness(state)
    val tap: () -> Unit = { if (state.phase == Phase.Idle && !talking) engine.talk() else engine.stopAll() }
    var quietSince by remember { mutableStateOf(System.currentTimeMillis()) }
    var scanning by remember { mutableStateOf(true) }
    LaunchedEffect(state.phase, talking, state.confirm) {
        if (state.phase != Phase.Idle || talking || state.confirm != null) quietSince = System.currentTimeMillis()
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            if (System.currentTimeMillis() - quietSince > 9_000) { onClose(); break }
        }
    }
    HoloRoom(Blue) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("JARVIS", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                RoundButton(Icons.Filled.Close, "Close", onClose)
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                val fit = minOf(maxWidth * 0.8f, maxHeight * 0.9f, 300.dp)
                val mood by engine.mood.collectAsState()
                GlassOrb(state.phase, level, talking, Modifier.semantics { contentDescription = "JARVIS orb" }.springClick(tap), size = fit,
                    mood = if (engine.settings.value.moods) mood else null)
            }
            Text(statusWord(state.phase, talking).ifEmpty { "Ready" }, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            if (state.heard.isNotBlank() || state.reply.isNotBlank()) {
                Column(Modifier.fillMaxWidth().heightIn(max = 200.dp).glass(RoundedCornerShape(28.dp)).verticalScroll(rememberScrollState()).padding(18.dp)) {
                    if (state.heard.isNotBlank()) Text("\u201C${state.heard}\u201D", color = Color.White.copy(alpha = 0.65f), fontStyle = FontStyle.Italic, fontSize = 15.sp)
                    if (state.reply.isNotBlank()) Text(state.reply, color = Color.White, fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
                }
            }
            state.notice?.let { Text(it, color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp)) }
            Spacer(Modifier.height(12.dp))
            Pill("Open JARVIS") { onOpenApp() }
        }
        EdgeGlow(state.phase, level, talking)
        if (scanning) FaceScanIntro("Hello, ${engine.settings.value.addressAs.ifBlank { "sir" }}", fast = true) { scanning = false }
        state.confirm?.let { c -> ConfirmOverlay(c.title, c.detail, c.yesLabel, onYes = { engine.answerConfirm(true) }, onNo = { engine.answerConfirm(false) }) }
    }
}
