package com.jithish.jarvis.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithish.jarvis.core.VoicePacks
import com.jithish.jarvis.engine.Engine
import com.jithish.jarvis.engine.Phase
import com.jithish.jarvis.engine.Telemetry
import com.jithish.jarvis.engine.UiState
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * 0.4.0 "God mode": the full-screen voice interface. Everything here is original artwork drawn
 * in code: an energy field that flows into the core while JARVIS listens and out while it talks,
 * a 96-bar ring that moves with the real sound of its voice, counter-rotating rings and a
 * bright reactor heart. No film assets.
 */

private val Mono = FontFamily.Monospace
private val Ice = Color(0xFF9BF3FF)
private val Gold = Color(0xFFFFC24B)
private val Ember = Color(0xFFFF7A2F)

/** The colours of each mood: idle blue, listening ice, thinking violet, speaking gold. */
private data class Mood(val main: Color, val second: Color, val heart: Color)

private fun moodOf(phase: Phase, talking: Boolean): Mood = when {
    talking || phase == Phase.Speaking -> Mood(Gold, Ember, Color(0xFFFFF1C9))
    phase == Phase.Listening -> Mood(Ice, J.teal, Color.White)
    phase == Phase.Thinking -> Mood(J.violet, J.cyan, Color(0xFFE9DDFF))
    else -> Mood(J.cyan, J.blue, Color(0xFFDDF7FF))
}

@Composable
private fun rememberClock(): Float {
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameMillis { it }
        while (true) withFrameMillis { t = (it - start) / 1000f }
    }
    return t
}

private fun frac(x: Float) = x - kotlin.math.floor(x)

/** Full-screen energy field: drifting particles, a faint grid and a scan line. */
@Composable
fun GodField(phase: Phase, level: Float, talking: Boolean, modifier: Modifier = Modifier) {
    val t = rememberClock()
    val mood = moodOf(phase, talking)
    val main by androidx.compose.animation.animateColorAsState(mood.main, tween(600), label = "fieldColor")
    val seeds = remember { List(150) { i -> floatArrayOf(((i * 7919) % 1000) / 1000f, ((i * 104729) % 997) / 997f, 0.03f + ((i * 31) % 17) / 170f) } }
    Canvas(modifier.fillMaxSize()) {
        val c = Offset(size.width / 2, size.height * 0.42f)
        val reach = max(size.width, size.height) * 0.75f
        drawRect(Brush.radialGradient(listOf(main.copy(alpha = 0.10f + level * 0.08f), Color.Transparent), c, reach))
        // Grid of faint points.
        val step = 34.dp.toPx()
        var y = (t * 6f) % step
        while (y < size.height) {
            var x = 0f
            while (x < size.width) { drawCircle(Color.White.copy(alpha = 0.035f), 1.1f, Offset(x, y)); x += step }
            y += step
        }
        // Particles flow in while listening and thinking, out while talking.
        val outward = talking || phase == Phase.Speaking
        val speed = when (phase) { Phase.Thinking -> 2.2f; Phase.Listening -> 1.4f; else -> 0.6f } + level * 2f
        for (s in seeds) {
            val a = s[0] * 2f * PI.toFloat() + t * 0.05f
            var p = frac(s[1] + t * s[2] * speed)
            if (!outward) p = 1f - p
            val r = 40f + p * reach
            val pos = Offset(c.x + cos(a) * r, c.y + sin(a) * r)
            val alpha = (if (outward) 1f - p else p).let { (it * (1f - it) * 3.2f).coerceIn(0f, 1f) } * 0.55f
            drawCircle(main.copy(alpha = alpha), 1.4f + s[2] * 18f, pos)
        }
        // A scan line sweeping down the screen.
        val sy = frac(t * 0.12f) * size.height
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, main.copy(alpha = 0.07f), Color.Transparent), sy - 60f, sy + 60f),
            Offset(0f, sy - 60f), Size(size.width, 120f))
    }
}

/**
 * The reactor: tick bezel, rotating arc segments, a 96-bar sound ring, a ring of lettering,
 * orbiting sparks and the heart, all driven by [level] (the voice or the microphone).
 */
@Composable
fun GodCore(phase: Phase, level: Float, talking: Boolean, modifier: Modifier = Modifier, size: Dp = 320.dp) {
    val t = rememberClock()
    val mood = moodOf(phase, talking)
    val main by androidx.compose.animation.animateColorAsState(mood.main, tween(500), label = "coreMain")
    val second by androidx.compose.animation.animateColorAsState(mood.second, tween(500), label = "coreSecond")
    val heart by androidx.compose.animation.animateColorAsState(mood.heart, tween(500), label = "coreHeart")
    val lv by animateFloatAsState(level.coerceIn(0f, 1f), tween(70), label = "level")
    val spin = when (phase) { Phase.Thinking -> 4f; Phase.Listening -> 1.6f; else -> 1f }
    val text = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { typeface = android.graphics.Typeface.MONOSPACE; letterSpacing = 0.35f }
    }
    Canvas(modifier.size(size)) {
        val c = center
        val R = min(this.size.width, this.size.height) / 2f
        // Outer glow.
        drawCircle(Brush.radialGradient(listOf(main.copy(alpha = 0.22f + lv * 0.25f), Color.Transparent), c, R), R, c)

        // Bezel ticks, rotating slowly.
        rotate(t * 3f * spin, c) {
            for (i in 0 until 180) {
                val a = i / 180f * 2f * PI.toFloat()
                val long = i % 15 == 0
                val r1 = R * 0.97f; val r2 = R * (if (long) 0.90f else 0.94f)
                drawLine(main.copy(alpha = if (long) 0.8f else 0.28f), polarOf(c, r1, a), polarOf(c, r2, a), if (long) 2.2f else 1.1f)
            }
        }
        // Three long arcs, counter-rotating.
        rotate(-t * 22f * spin, c) {
            for (k in 0 until 3) arcAt(main.copy(alpha = 0.75f), R * 0.86f, k * 120f, 62f + lv * 30f, 3.2f)
        }
        rotate(t * 40f * spin, c) {
            for (k in 0 until 6) arcAt(second.copy(alpha = 0.55f), R * 0.81f, k * 60f + 10f, 18f, 1.8f)
        }

        // The sound ring: 96 bars that follow the voice, mirrored left and right.
        val bars = 96
        val inner = R * 0.56f
        for (i in 0 until bars) {
            val a = i / bars.toFloat() * 2f * PI.toFloat() - PI.toFloat() / 2f
            val m = if (i < bars / 2) i else bars - i
            val shape = 0.5f + 0.5f * sin(m * 0.55f + t * 7f) * sin(m * 0.21f - t * 3.3f)
            val idle = 0.05f + 0.03f * sin(t * 1.6f + m * 0.3f)
            val len = R * (idle + lv * 0.20f * (0.35f + shape))
            drawLine(
                Brush.linearGradient(listOf(main.copy(alpha = 0.9f), second.copy(alpha = 0.2f)), polarOf(c, inner, a), polarOf(c, inner + len, a)),
                polarOf(c, inner, a), polarOf(c, inner + len, a), strokeWidth = R * 0.016f, cap = StrokeCap.Round,
            )
        }

        // Ring of lettering.
        rotate(t * 8f * spin, c) {
            val path = android.graphics.Path().apply { addCircle(c.x, c.y, R * 0.47f, android.graphics.Path.Direction.CW) }
            text.color = main.copy(alpha = 0.55f).toArgb(); text.textSize = R * 0.052f
            drawContext.canvas.nativeCanvas.drawTextOnPath(
                "J.A.R.V.I.S  ·  VOICE INTERFACE  ·  ALL SYSTEMS NOMINAL  ·  J.A.R.V.I.S  ·  VOICE INTERFACE  ·  ", path, 0f, 0f, text,
            )
        }
        // Segment ring.
        rotate(-t * 14f * spin, c) {
            for (k in 0 until 24) {
                val on = ((k + (t * 6f).toInt()) % 5) != 0
                arcAt(main.copy(alpha = if (on) 0.5f else 0.12f), R * 0.40f, k * 15f, 10f, R * 0.035f)
            }
        }
        // Orbiting sparks.
        for (k in 0 until 3) {
            val a = t * (0.9f + k * 0.45f) * spin + k * 2.1f
            val p = polarOf(c, R * (0.34f + k * 0.035f), a)
            drawCircle(heart, R * 0.012f, p)
            drawCircle(main.copy(alpha = 0.25f), R * 0.035f, p)
        }
        // Thinking: a sweeping wedge.
        if (phase == Phase.Thinking) rotate(t * 220f, c) {
            drawArc(Brush.sweepGradient(listOf(Color.Transparent, main.copy(alpha = 0.35f)), c), 0f, 70f, true,
                Offset(c.x - R * 0.78f, c.y - R * 0.78f), Size(R * 1.56f, R * 1.56f))
        }
        // Listening: ripples out of the heart.
        if (phase == Phase.Listening) for (k in 0 until 3) {
            val p = frac(t * 0.8f + k / 3f)
            drawCircle(main.copy(alpha = (1f - p) * 0.45f), R * (0.2f + p * 0.5f), c, style = Stroke(1.6f))
        }
        // The heart.
        val hr = R * (0.17f + lv * 0.07f + 0.008f * sin(t * 2.4f))
        drawCircle(Brush.radialGradient(listOf(heart, main.copy(alpha = 0.9f), second.copy(alpha = 0.0f)), c, hr * 1.9f), hr * 1.9f, c)
        drawCircle(heart, hr * 0.55f, c)
        for (k in 0 until 3) arcAt(heart.copy(alpha = 0.8f), hr * 1.15f, t * 90f * spin + k * 120f, 70f, 2f)
    }
}

private fun polarOf(c: Offset, r: Float, a: Float) = Offset(c.x + r * cos(a), c.y + r * sin(a))

private fun DrawScope.arcAt(color: Color, radius: Float, start: Float, sweep: Float, width: Float) =
    drawArc(color, start, sweep, false, Offset(center.x - radius, center.y - radius), Size(radius * 2, radius * 2), style = Stroke(width, cap = StrokeCap.Round))

private fun phaseWord(phase: Phase, talking: Boolean) = when {
    talking || phase == Phase.Speaking -> "SPEAKING"
    phase == Phase.Listening -> "LISTENING"
    phase == Phase.Thinking -> "THINKING"
    else -> "STANDING BY"
}

/** The status strip along the top: time, power, weather and the voice in use. */
@Composable
private fun StatusStrip(tel: Telemetry, voiceName: String) {
    val now by produceState(ZonedDateTime.now()) { while (true) { value = ZonedDateTime.now(); kotlinx.coroutines.delay(1000) } }
    val parts = buildList {
        add(DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH).format(now))
        tel.batteryPct?.let { add("PWR $it%" + if (tel.charging) "+" else "") }
        tel.weather?.let { add("${Math.round(it.tempC)}°C") }
        add("VOX " + voiceName.uppercase())
    }
    Text(parts.joinToString("  ·  "), color = J.text2, fontFamily = Mono, fontSize = 10.sp, letterSpacing = 1.5.sp,
        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
}

fun voiceLabel(engine: Engine): String {
    val choice = engine.voicePacks.choice() ?: return "Phone"
    return choice.speaker.label
}

/**
 * The God mode home screen: the field and the core fill the phone, the words sit underneath,
 * and typing hides behind a keyboard button, because talking comes first.
 */
@Composable
fun GodHome(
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
    val tap: () -> Unit = { if (state.phase == Phase.Idle && !talking) talk() else engine.stopAll() }

    Box(Modifier.fillMaxSize()) {
        GodField(state.phase, level, talking)
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("J.A.R.V.I.S", color = J.text, fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 14.sp, letterSpacing = 4.sp)
                Spacer(Modifier.weight(1f))
                Pill(if (settings.listenLanguage == "ta-IN") "தமிழ்" else "EN") { engine.toggleListenLanguage() }
                Spacer(Modifier.width(8.dp))
                RoundButton(JIcons.Chat, "Conversation", onChat)
                Spacer(Modifier.width(8.dp))
                RoundButton(Icons.Filled.Settings, "Settings", onSettings)
            }
            Spacer(Modifier.height(10.dp))
            StatusStrip(tel, voiceLabel(engine))
            if (!settings.wakeEnabled) WakeOffBanner(onEnableWake)

            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                val fit = minOf(maxWidth * 0.98f, maxHeight * 0.98f, 380.dp)
                GodCore(
                    state.phase, level, talking,
                    Modifier.semantics { contentDescription = "JARVIS orb" }.plainClick(tap), size = fit,
                )
            }

            AnimatedContent(phaseWord(state.phase, talking), transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) }, label = "phaseWord") { w ->
                Text(w, color = moodOf(state.phase, talking).main, fontFamily = Mono, fontSize = 13.sp, letterSpacing = 6.sp)
            }
            Spacer(Modifier.height(10.dp))
            Column(Modifier.fillMaxWidth().heightIn(min = 60.dp, max = 150.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                if (state.heard.isNotBlank()) {
                    Text("\u201C${state.heard}\u201D", color = J.text2, fontStyle = FontStyle.Italic, textAlign = TextAlign.Center, fontSize = 15.sp)
                    Spacer(Modifier.height(6.dp))
                }
                when {
                    state.reply.isNotBlank() -> Text(state.reply, color = J.text, textAlign = TextAlign.Center, fontSize = 20.sp, lineHeight = 27.sp)
                    !settings.hasCloudKey -> Text("Add a free Groq key in Settings to give me my cloud brain.", color = J.text2, textAlign = TextAlign.Center)
                    else -> Text(
                        if (settings.wakeEnabled) "Say \u201CHey Jarvis\u201D, or tap the core" else "Tap the core and speak",
                        color = J.text3, fontFamily = Mono, fontSize = 12.sp, letterSpacing = 1.sp, textAlign = TextAlign.Center,
                    )
                }
            }

            AnimatedVisibility(state.notice != null, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp).glass(RoundedCornerShape(18.dp)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(state.notice.orEmpty(), color = J.text, modifier = Modifier.weight(1f), fontSize = 14.sp)
                    Icon(Icons.Filled.Close, "Dismiss", tint = J.text2, modifier = Modifier.size(20.dp).plainClick { engine.dismissNotice() })
                }
            }

            if (typing) {
                Row(Modifier.fillMaxWidth().padding(top = 10.dp).glass(RoundedCornerShape(30.dp), strong = true).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextField(
                        typed, { typed = it }, Modifier.weight(1f),
                        placeholder = { Text("Type to JARVIS", color = J.text3) },
                        maxLines = 3,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { if (typed.isNotBlank()) { engine.submitTyped(typed); typed = "" } }),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                            focusedTextColor = J.text, unfocusedTextColor = J.text, cursorColor = J.cyan,
                        ),
                    )
                    Box(Modifier.size(44.dp).clip(CircleShape).background(J.cyan).plainClick { if (typed.isNotBlank()) { engine.submitTyped(typed); typed = "" } }, contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = Color(0xFF00131C), modifier = Modifier.size(20.dp))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                RoundButton(JIcons.Eye, "Camera vision", onVision)
                RoundButton(JIcons.Keyboard, if (typing) "Hide keyboard" else "Type instead", { typing = !typing })
                Box(
                    Modifier.size(58.dp).clip(CircleShape)
                        .background(Brush.radialGradient(listOf(moodOf(state.phase, talking).main, moodOf(state.phase, talking).main.copy(alpha = 0.4f))))
                        .semantics { contentDescription = if (state.phase == Phase.Idle && !talking) "Talk" else "Stop" }
                        .plainClick(tap),
                    contentAlignment = Alignment.Center,
                ) { Icon(if (state.phase == Phase.Idle && !talking) JIcons.Mic else JIcons.Stop, null, tint = Color(0xFF00131C), modifier = Modifier.size(26.dp)) }
                RoundButton(JIcons.Cube, "Hologram", onHologram)
                RoundButton(JIcons.Chat, "Conversation list", onChat)
            }
        }
    }
    state.confirm?.let { c -> ConfirmOverlay(c.title, c.detail, c.yesLabel, onYes = { engine.answerConfirm(true) }, onNo = { engine.answerConfirm(false) }) }
}

/** The voice mode shown over the lock screen when you say "Hey Jarvis". */
@Composable
fun VoiceScreen(engine: Engine, onClose: () -> Unit, onOpenApp: () -> Unit) {
    val state by engine.state.collectAsState()
    val voice by engine.voiceLevel.collectAsState()
    val tel by engine.telemetry.collectAsState()
    val talking = voice > 0.015f
    val level = if (talking) voice else engine.loudness(state)
    val tap: () -> Unit = { if (state.phase == Phase.Idle && !talking) engine.talk() else engine.stopAll() }
    // Close by itself once the conversation has been quiet for a while.
    var quietSince by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.phase, talking, state.confirm) {
        if (state.phase != Phase.Idle || talking || state.confirm != null) quietSince = System.currentTimeMillis()
    }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(500)
            if (System.currentTimeMillis() - quietSince > 9_000) { onClose(); break }
        }
    }
    Box(Modifier.fillMaxSize().background(J.bg)) {
        GodField(state.phase, level, talking)
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("J.A.R.V.I.S", color = J.text, fontFamily = Mono, fontSize = 14.sp, letterSpacing = 4.sp)
                Spacer(Modifier.weight(1f))
                RoundButton(Icons.Filled.Close, "Close", onClose)
            }
            Spacer(Modifier.height(8.dp))
            StatusStrip(tel, voiceLabel(engine))
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                val fit = minOf(maxWidth, maxHeight * 0.98f, 400.dp)
                GodCore(state.phase, level, talking, Modifier.semantics { contentDescription = "JARVIS orb" }.plainClick(tap), size = fit)
            }
            Text(phaseWord(state.phase, talking), color = moodOf(state.phase, talking).main, fontFamily = Mono, fontSize = 13.sp, letterSpacing = 6.sp)
            Spacer(Modifier.height(10.dp))
            Column(Modifier.fillMaxWidth().heightIn(min = 60.dp, max = 170.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                if (state.heard.isNotBlank()) Text("\u201C${state.heard}\u201D", color = J.text2, fontStyle = FontStyle.Italic, textAlign = TextAlign.Center, fontSize = 15.sp)
                if (state.reply.isNotBlank()) Text(state.reply, color = J.text, textAlign = TextAlign.Center, fontSize = 20.sp, lineHeight = 27.sp, modifier = Modifier.padding(top = 6.dp))
            }
            state.notice?.let { Text(it, color = J.text2, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp)) }
            Spacer(Modifier.height(12.dp))
            Pill("Open JARVIS") { onOpenApp() }
        }
        state.confirm?.let { c -> ConfirmOverlay(c.title, c.detail, c.yesLabel, onYes = { engine.answerConfirm(true) }, onNo = { engine.answerConfirm(false) }) }
    }
}

/** For the voice picker: a pack's speakers as "George", "Lewis" and so on. */
fun voiceChoices(): List<Pair<String, String>> = VoicePacks.all.flatMap { p -> p.speakers.map { VoicePacks.choiceId(p, it) to "${it.label} (${if (p.id == "alan") "fast" else "studio"})" } }

