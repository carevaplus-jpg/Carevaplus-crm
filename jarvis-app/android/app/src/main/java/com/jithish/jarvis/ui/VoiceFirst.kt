package com.jithish.jarvis.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.jithish.jarvis.core.OpenJarvisLink
import com.jithish.jarvis.core.VoiceEngine
import com.jithish.jarvis.core.VoicePacks
import com.jithish.jarvis.engine.Engine
import com.jithish.jarvis.engine.Phase
import com.jithish.jarvis.engine.UiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 0.8.0: voice-first JARVIS. One reactor on a dark screen and nothing else to press: tap
 * anywhere to talk or to cut in, double-tap for the conversation, hold for Settings.
 */
@Composable
fun VoiceHome(engine: Engine, state: UiState, onChat: () -> Unit, onSettings: () -> Unit, onWorkbench: (() -> Unit)? = null) {
    val voice by engine.voiceLevel.collectAsState()
    val mood by engine.mood.collectAsState()
    val s by engine.settings.flow.collectAsState()
    val packs by engine.voicePacks.state.collectAsState()
    val talking = voice > 0.015f
    val level = if (talking) voice else state.level
    val tap: () -> Unit = {
        when {
            state.confirm != null -> {}
            state.phase == Phase.Idle && !talking -> engine.talk()
            // Cut in: stop talking and listen straight away.
            else -> { engine.stopAll(); engine.startListening() }
        }
    }
    // What shows under the reactor: the words being heard, then the answer, then nothing.
    var shownReply by remember { mutableStateOf("") }
    LaunchedEffect(state.reply, state.phase, talking) {
        if (state.reply.isNotBlank()) shownReply = state.reply
        if (state.phase == Phase.Idle && !talking) { delay(9000); shownReply = "" }
    }
    val accent = when {
        state.guarded -> J.amber
        state.phase == Phase.Thinking -> J.violet
        state.phase == Phase.Listening -> Color(0xFF7FE7FF)
        else -> Color(0xFF000000 or mood.accent.toLong())
    }
    Box(
        Modifier.fillMaxSize().background(Color(0xFF020409))
            .pointerInput(state.phase, talking, state.confirm) {
                detectTapGestures(onTap = { tap() }, onDoubleTap = { onChat() }, onLongPress = { onSettings() })
            }
            .semantics { contentDescription = "JARVIS voice screen. Tap to talk." },
    ) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // A quiet header: name and where the thinking happens.
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 380
                Text("J.A.R.V.I.S.", color = J.text.copy(alpha = 0.55f), fontSize = if (narrow) 11.sp else 12.sp, letterSpacing = if (narrow) 2.sp else 4.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
                Spacer(Modifier.weight(1f))
                // 0.9.0: the hologram workbench.
                if (onWorkbench != null) Text("WORKBENCH", color = Color(0xFF52FFC8).copy(alpha = 0.8f), fontSize = 11.sp, letterSpacing = if (narrow) 1.sp else 2.sp, maxLines = 1, softWrap = false,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF52FFC8).copy(alpha = 0.08f)).springClick(onWorkbench).padding(horizontal = 10.dp, vertical = 6.dp))
                Spacer(Modifier.width(if (narrow) 6.dp else 10.dp))
                Text(brainLabel(s), color = J.text3, fontSize = if (narrow) 10.sp else 11.sp, letterSpacing = if (narrow) 0.sp else 1.sp, maxLines = 1, softWrap = false)
            }
            Spacer(Modifier.weight(1f))
            Reactor(level = level, phase = state.phase, talking = talking, accent = accent, size = 270)
            Spacer(Modifier.height(30.dp))
            val phaseWord = when {
                state.confirm != null -> ""
                state.phase == Phase.Listening -> "Listening"
                state.phase == Phase.Thinking -> state.status.ifBlank { "Thinking" }
                talking -> ""
                // A problem worth knowing, like "I didn't catch that."
                else -> state.status
            }
            Text(phaseWord.uppercase(), color = accent.copy(alpha = 0.8f), fontSize = 11.sp, letterSpacing = 3.sp, modifier = Modifier.height(16.dp))
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.TopCenter) {
                val heard = state.heard
                // While JARVIS waits for a follow-up, its last answer stays on screen until you speak.
                val hearing = state.phase == Phase.Listening && heard.isNotBlank()
                val line = if (hearing) heard else shownReply
                val shown by animateFloatAsState(if (line.isNotBlank()) 1f else 0f, tween(if (line.isNotBlank()) 250 else 600), label = "caption")
                var lastLine by remember { mutableStateOf("") }
                if (line.isNotBlank()) lastLine = line
                Box(Modifier.alpha(shown)) {
                    Text(
                        if (hearing) "\u201C$lastLine\u201D" else lastLine,
                        color = if (hearing) J.text2 else if (state.phase == Phase.Listening) J.text.copy(alpha = 0.6f) else J.text, fontSize = if (hearing) 18.sp else 20.sp,
                        lineHeight = 27.sp, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Light,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            // The one thing worth asking for: JARVIS's own voice.
            if (VoiceEngine.of(s.voiceEngine) == VoiceEngine.NEURAL && engine.voicePacks.choice() == null) {
                VoiceDownloadPill(packs.downloadingId != null, packs.progress) {
                    engine.settings.update { it.copy(neuralVoice = VoicePacks.choiceId(VoicePacks.studio, VoicePacks.studio.speakers.first())) }
                    engine.voicePacks.download(VoicePacks.studio)
                }
                Spacer(Modifier.height(14.dp))
            }
            state.notice?.let { Text(it, color = J.amber, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 10.dp)) }
            Text("Tap to talk  ·  double-tap for the conversation  ·  hold for settings", color = J.text3.copy(alpha = 0.7f), fontSize = 11.sp, textAlign = TextAlign.Center,
                modifier = Modifier.padding(bottom = 18.dp))
        }
        state.confirm?.let { c -> ConfirmOverlay(c.title, c.detail, c.yesLabel, onYes = { engine.answerConfirm(true) }, onNo = { engine.answerConfirm(false) }) }
    }
}

/** The voice screen over the lock screen after "Hey Jarvis"; it closes itself once JARVIS has been quiet a while. */
@Composable
fun VoiceLockScreen(engine: Engine, onClose: () -> Unit, onOpenApp: () -> Unit) {
    val state by engine.state.collectAsState()
    val voice by engine.voiceLevel.collectAsState()
    val talking = voice > 0.015f
    LaunchedEffect(state.phase, talking, state.confirm) {
        if (state.phase == Phase.Idle && !talking && state.confirm == null) { delay(7000); onClose() }
    }
    VoiceHome(engine, state, onChat = onOpenApp, onSettings = onOpenApp)
}

private fun brainLabel(s: com.jithish.jarvis.data.AppSettings): String = when {
    s.customFirst && s.customBaseUrl.isNotBlank() -> "OPENJARVIS"
    s.keys["groq"].orEmpty().isNotBlank() -> "ONLINE"
    s.hasCloudKey -> "ONLINE"
    s.offlineEnabled -> "ON THE PHONE"
    else -> "NO BRAIN SET"
}

@Composable
private fun VoiceDownloadPill(downloading: Boolean, progress: Float, onDownload: () -> Unit) {
    Row(
        Modifier.glass(RoundedCornerShape(22.dp)).springClick { if (!downloading) onDownload() }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (downloading) "Downloading my voice · ${(progress * 100).toInt()}%" else "Give me my British voice · 132 MB, once",
            color = J.text, fontSize = 13.sp,
        )
    }
}

/**
 * An original arc-reactor style orb: a breathing core, three rings that turn at their own
 * pace, and a ring of ticks. Listening brightens it with your voice, thinking spins it up,
 * speaking makes the core pulse with JARVIS's own voice.
 */
@Composable
fun Reactor(level: Float, phase: Phase, talking: Boolean, accent: Color, size: Int) {
    val t = rememberInfiniteTransition(label = "reactor")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(16000, easing = LinearEasing)), label = "spin")
    val breathe by t.animateFloat(0f, 1f, infiniteRepeatable(tween(4200), RepeatMode.Reverse), label = "breathe")
    val speedUp by animateFloatAsState(if (phase == Phase.Thinking) 3.2f else if (phase == Phase.Listening) 1.6f else 1f, tween(700), label = "speed")
    val lv by animateFloatAsState(level.coerceIn(0f, 1f), tween(90), label = "level")
    val color by androidx.compose.animation.animateColorAsState(accent, tween(600), label = "colour")
    Canvas(Modifier.size(size.dp)) {
        val c = Offset(this.size.width / 2, this.size.height / 2)
        val r = this.size.minDimension / 2
        // Soft halo.
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.22f + 0.25f * lv), Color.Transparent), c, r), r, c)
        // Core.
        val core = r * (0.20f + 0.035f * breathe + 0.12f * lv)
        drawCircle(Brush.radialGradient(listOf(Color.White, color.copy(alpha = 0.95f), color.copy(alpha = 0f)), c, core * 1.9f), core * 1.9f, c)
        drawCircle(Color.White.copy(alpha = 0.92f), core * 0.55f, c)
        // Rings.
        val rings = listOf(0.46f to 1f, 0.62f to -0.6f, 0.78f to 0.35f)
        rings.forEachIndexed { i, (rr, dir) ->
            val radius = r * rr
            val angle = spin * dir * speedUp + i * 40f
            rotate(angle, c) {
                val segs = 3 + i * 2
                val sweep = 360f / segs
                for (k in 0 until segs) {
                    drawArc(
                        color.copy(alpha = 0.35f + 0.4f * lv + 0.1f * i), startAngle = k * sweep, sweepAngle = sweep * (0.55f + 0.2f * lv),
                        useCenter = false, topLeft = Offset(c.x - radius, c.y - radius), size = Size(radius * 2, radius * 2),
                        style = Stroke(width = (3.2f - i * 0.7f).dp.toPx() + 3.dp.toPx() * lv, cap = StrokeCap.Round), blendMode = BlendMode.Plus,
                    )
                }
            }
        }
        // Ticks round the edge, lifting with the sound.
        val ticks = 60
        for (k in 0 until ticks) {
            val a = (k * 360f / ticks + spin * 0.15f) * (PI / 180f).toFloat()
            val wave = (0.5f + 0.5f * sin(k * 0.7f + spin * 0.05f)) * lv
            val inner = r * 0.88f
            val outer = r * (0.92f + 0.07f * wave)
            drawLine(
                color.copy(alpha = 0.25f + 0.5f * wave), Offset(c.x + inner * cos(a), c.y + inner * sin(a)), Offset(c.x + outer * cos(a), c.y + outer * sin(a)),
                strokeWidth = 1.4.dp.toPx(), cap = StrokeCap.Round,
            )
        }
    }
}

/** 0.8.0 settings: voice-first JARVIS, the voice itself, the OpenJarvis brain, announcements and files. */
@Composable
fun VoiceFirstSettings(engine: Engine) {
    val context = LocalContext.current
    val s by engine.settings.flow.collectAsState()
    val problem by engine.voiceProblem.collectAsState()
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    var ojAddress by remember { mutableStateOf(s.customBaseUrl.takeIf { s.customFirst }.orEmpty().removeSuffix("/v1")) }
    var ojResult by remember { mutableStateOf("") }
    var ojModels by remember { mutableStateOf(emptyList<String>()) }
    var testing by remember { mutableStateOf(false) }

    Column {
        SectionTitle("Voice-first JARVIS")
        GlassCard {
            ToggleRow("Voice screen", "Just the reactor on a dark screen. Tap anywhere to talk or cut in, double-tap for the conversation, hold for Settings.", s.homeLook == "voice") { v ->
                engine.settings.update { it.copy(homeLook = if (v) "voice" else "glass") }
            }
            ToggleRow("Quick turn-taking", "I answer as soon as you pause, and start speaking after the first few words are ready.", s.quickTurns) { v -> engine.settings.update { it.copy(quickTurns = v) } }
            ToggleRow("Instant replies", "\"Yes, sir?\" and other short lines are made ahead of time, so they play with no delay.", s.instantAcks) { v -> engine.settings.update { it.copy(instantAcks = v) } }
            ToggleRow("Double clap to wake", "Clap twice, quickly, and I'm listening. Works while \"Hey Jarvis\" is on.", s.clapWake) { v -> engine.settings.update { it.copy(clapWake = v) } }
            ToggleRow("Welcome home", "When you get home (your TV, computer or OpenJarvis server answers on the Wi-Fi after you've been out), or when you say \"Daddy's home\": a greeting, missed calls and messages, and what's next.", s.homecoming) { v -> engine.settings.update { it.copy(homecoming = v) } }
            if (s.homecoming) ToggleRow("Switch the TV on when I get home", "Needs your Sony TV set up under Your devices.", s.homecomingTv) { v -> engine.settings.update { it.copy(homecomingTv = v) } }
            ToggleRow("Butler manner", "Calm, precise, dry British wit, \"sir\" now and then. Off: the friendly manner.", s.persona != "friend") { v -> engine.settings.update { it.copy(persona = if (v) "butler" else "friend") } }
        }

        SectionTitle("Live agent (1.0)")
        GlassCard {
            Text("Ask for a job, like \"message Ravi on WhatsApp that I'm running late\" or \"turn on the hotspot\", and I do it in your apps step by step while you watch, saying what I'm doing. A bar at the bottom shows each step with Stop; \"Hey Jarvis, stop\" works too. I always ask before anything that sends, pays, buys, deletes, posts or calls, and I never type passwords. Needs Screen access.", color = J.text3, fontSize = 12.sp)
            ToggleRow("Live agent", "Let me carry out jobs in your apps.", s.liveAgent) { v -> engine.settings.update { it.copy(liveAgent = v) } }
            // 1.2.0: TV setup that shows what it found, lets you pick the TV, and takes the code typed or said.
            val tvv by engine.tvView.collectAsState()
            var tvTyped by remember { mutableStateOf("") }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Text(if (tvv.busy) "Looking for your TV..." else "Find and pair my TV", color = J.cyan, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.plainClick {
                    if (!tvv.busy) scope.launch { engine.setupTv() }
                })
                if (s.tvAddress.isNotBlank() && !tvv.busy) {
                    Spacer(Modifier.width(18.dp))
                    Text("Forget this TV", color = J.text2, fontSize = 13.sp, modifier = Modifier.plainClick {
                        engine.settings.update { it.copy(tvAddress = "", tvCode = "", tvLink = "", tvGtvPin = "", tvSimpleIp = false, tvName = "") }
                    })
                }
            }
            if (tvv.line.isNotBlank()) Text(tvv.line, color = J.text3, fontSize = 12.sp)
            tvv.choices.forEachIndexed { i, c ->
                Text("${i + 1}. ${c.label} · ${c.host}" + if (c.sony || c.googleTv) "  (looks like your TV)" else "", color = J.cyan, fontSize = 13.sp,
                    modifier = Modifier.padding(top = 6.dp).plainClick { scope.launch { engine.setupTv(c.host) } })
            }
            if (tvv.waitingCode) {
                Field("Code on the TV", tvTyped, { tvTyped = it.uppercase().take(8) }, placeholder = "e.g. 4F2B9C")
                Text("Pair", color = J.cyan, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.plainClick {
                    val code = tvTyped; tvTyped = ""; scope.launch { engine.tvCodeTyped(code) }
                })
            }
            if (s.tvAddress.isNotBlank() && tvv.line.isBlank()) Text("TV: ${s.tvName.ifBlank { s.tvAddress }} · " + when {
                s.tvLink == "gtv" -> "Google TV link" + if (s.tvSimpleIp) " and Simple IP control" else ""
                s.tvSimpleIp -> "Simple IP control"
                s.tvLink == "rest" || s.tvCode.isNotBlank() -> "Sony web control"
                else -> "not set up yet"
            }, color = J.text3, fontSize = 12.sp)
            Text("On the TV first: Settings › Network and Internet › IP control › turn on Simple IP control, and set Remote start to On (Powered on by apps). The phone must be on the same Wi-Fi as the TV.", color = J.text3, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(8.dp))
            Text("Stronger brain: GPT-6.3 Astra", color = J.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text("Optional and paid by you per use: OpenAI's Astra sees a picture of the screen too. Needs an OpenAI API key (platform.openai.com › API keys), billed separately from a ChatGPT plan. Launch price \$8 per million tokens in and \$40 out, roughly 2 to 6 US cents a step. Without a key, the free brain does every job.", color = J.text3, fontSize = 12.sp)
            Field("OpenAI API key", s.openaiKey, { v -> engine.settings.update { it.copy(openaiKey = v.trim()) } }, secret = true, placeholder = "Paste key")
            if (s.openaiKey.isNotBlank()) {
                val uses = listOf("hard" to "Hard jobs", "always" to "Every job", "never" to "Never")
                Segmented(uses.map { it.second }, uses.indexOfFirst { it.first == s.astraUse }.coerceAtLeast(0)) { i -> engine.settings.update { it.copy(astraUse = uses[i].first) } }
                Text("Spent on Astra so far: about \$${"%.2f".format(s.astraSpentMicros / 1_000_000.0)} (worked out here; your OpenAI bill is the real figure).", color = J.text3, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }

        SectionTitle("Reminders, web and guide (0.9)")
        GlassCard {
            Text("Say \"remind me at 6 pm to call Ravi\" or \"remind me in 20 minutes to take the medicine\". It rings like an alarm, I say what it's for, and you tap Done or Snooze.", color = J.text3, fontSize = 12.sp)
            val reminders = remember(s.reminders) { com.jithish.jarvis.engine.ReminderAlarms.list() }
            if (reminders.isEmpty()) Text("No reminders set.", color = J.text2, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            reminders.take(8).forEach { r ->
                val at = java.time.Instant.ofEpochMilli(r.atMillis).atZone(java.time.ZoneId.systemDefault())
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(r.text, color = J.text, fontSize = 14.sp)
                        Text(com.jithish.jarvis.core.Reminders.spoken(at, java.time.ZonedDateTime.now()), color = J.text3, fontSize = 12.sp)
                    }
                    Text("Remove", color = J.amber, fontSize = 13.sp, modifier = Modifier.plainClick { com.jithish.jarvis.engine.ReminderAlarms.remove(context, r.id) })
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("Live web answers (news, scores, prices, anything recent) use your free Groq key from Brain settings.${if (s.keys["groq"].isNullOrBlank()) " No Groq key yet." else ""}", color = J.text3, fontSize = 12.sp)
            ToggleRow("Guide mode", "When you ask how to do something, I put a glowing ring around the next thing to tap instead of tapping it for you. Needs Screen access.", s.guideMode) { v -> engine.settings.update { it.copy(guideMode = v) } }
        }

        SectionTitle("The voice")
        GlassCard {
            val engines = VoiceEngine.entries
            Segmented(engines.map { it.label }, engines.indexOf(VoiceEngine.of(s.voiceEngine))) { i -> engine.settings.update { it.copy(voiceEngine = engines[i].id) } }
            Spacer(Modifier.height(8.dp))
            when (VoiceEngine.of(s.voiceEngine)) {
                VoiceEngine.PHONE -> Text("The phone's own voice. Works everywhere, sounds the most robotic.", color = J.text3, fontSize = 12.sp)
                VoiceEngine.NEURAL -> Text("A natural British voice that runs on the phone itself: free, private, works offline. Pick it in \"JARVIS's voice\" below (George is the default).", color = J.text3, fontSize = 12.sp)
                VoiceEngine.ELEVENLABS -> {
                    Text("Your ElevenLabs voice, streamed as it's made. The voice ID below is \"JARVIS (original)\", the voice you chose on Dec 21; it's in your ElevenLabs account. Paste an API key from that same account (elevenlabs.io › Developers › API keys). Uses your ElevenLabs credits.", color = J.text3, fontSize = 12.sp)
                    Field("ElevenLabs API key", s.elevenKey, { v -> engine.settings.update { it.copy(elevenKey = v.trim()) } }, secret = true, placeholder = "Paste key")
                    Field("Voice ID", s.elevenVoiceId, { v -> engine.settings.update { it.copy(elevenVoiceId = v.trim()) } }, placeholder = "e.g. a 20-letter ID from the voice's page")
                    Field("Model", s.elevenModel, { v -> engine.settings.update { it.copy(elevenModel = v.trim()) } }, placeholder = "eleven_flash_v2_5 (fastest)")
                }
                VoiceEngine.SERVER -> {
                    Text("Any speech server with the OpenAI-style /v1/audio/speech, for example Kokoro on the same computer as OpenJarvis. Home Wi-Fi or Tailscale addresses work without https.", color = J.text3, fontSize = 12.sp)
                    Field("Server address", s.voiceServer, { v -> engine.settings.update { it.copy(voiceServer = v.trim()) } }, placeholder = "192.168.1.20:8880")
                    Field("Voice name", s.voiceServerVoice, { v -> engine.settings.update { it.copy(voiceServerVoice = v.trim()) } }, placeholder = "bm_george")
                    Field("Key (if the server needs one)", s.voiceServerKey, { v -> engine.settings.update { it.copy(voiceServerKey = v.trim()) } }, secret = true)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Test the voice", color = J.cyan, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.plainClick { engine.testVoice() })
                Spacer(Modifier.width(14.dp))
                if (problem.isNotBlank()) Text("Last problem: $problem. I used the phone's voice instead.", color = J.amber, fontSize = 12.sp)
                else if (engine.cloudVoiceMs > 0) Text("First sound in ${engine.cloudVoiceMs} ms", color = J.text3, fontSize = 12.sp)
            }
        }

        SectionTitle("Brain · your OpenJarvis server")
        GlassCard {
            Text("Run OpenJarvis on your computer (\"jarvis serve --host 0.0.0.0\") and type its address here. JARVIS thinks with it first and falls back to the free cloud services when it's off. Use the home Wi-Fi address, or a Tailscale address to reach it from anywhere.", color = J.text3, fontSize = 12.sp)
            Field("Server address", ojAddress, { ojAddress = it }, placeholder = "192.168.1.20  or  my-pc.tail123.ts.net")
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text(if (testing) "Checking…" else "Test and connect", color = J.cyan, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.plainClick {
                        if (testing) return@plainClick
                        testing = true
                        scope.launch {
                            val (msg, models) = engine.testOpenJarvis(ojAddress)
                            ojResult = msg; ojModels = models; testing = false
                            if (models.isNotEmpty()) engine.useOpenJarvis(ojAddress, models.first())
                        }
                    })
                if (s.customFirst && s.customBaseUrl.isNotBlank()) {
                    Spacer(Modifier.width(16.dp))
                    Text("Stop using it", color = J.text2, fontSize = 13.sp, modifier = Modifier.plainClick { engine.settings.update { it.copy(customFirst = false) } })
                }
            }
            if (ojResult.isNotBlank()) Text(ojResult, color = if (ojModels.isNotEmpty()) J.ok else J.amber, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            if (ojModels.size > 1) {
                Text("Model", color = J.text2, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                ojModels.take(6).forEach { m ->
                    Text((if (s.customModel == m) "● " else "○ ") + m, color = if (s.customModel == m) J.text else J.text2, fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 3.dp).plainClick { engine.useOpenJarvis(ojAddress, m) })
                }
            }
            if (s.customFirst && s.customBaseUrl.isNotBlank()) Text("Using ${s.customBaseUrl} · ${s.customModel.ifBlank { "its default model" }}", color = J.text3, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
        }

        SectionTitle("Speaking up on its own")
        GlassCard {
            ToggleRow("Say who's calling", "\"Sir, Priya is calling.\" Not when the phone is on silent.", s.announceCalls) { v -> engine.settings.update { it.copy(announceCalls = v) } }
            ToggleRow("Say who messaged", "WhatsApp, Messages, Telegram, mail and similar: who it's from. Bank and payment apps and codes are never read out.", s.announceMessages) { v -> engine.settings.update { it.copy(announceMessages = v) } }
            ToggleRow("Read the message too", "Only while the phone is unlocked. On a locked phone I only say who it's from.", s.announceText) { v -> engine.settings.update { it.copy(announceText = v) } }
            key(tick) {
                val on = androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
                if ((s.announceCalls || s.announceMessages) && !on) PermissionRow("Notification access", "So I know when a call or message arrives.", false) {
                    context.open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
            }
        }

        SectionTitle("Across the whole phone")
        GlassCard {
            Text("With these on, you can say things like \"find my Kojiba invoice\", \"read my notes file\", or \"open WhatsApp and scroll to Ravi\". Anything that sends, pays or deletes still waits for your yes.", color = J.text3, fontSize = 12.sp)
            key(tick) {
                val files = Build.VERSION.SDK_INT >= 30 && android.os.Environment.isExternalStorageManager()
                PermissionRow("Files on this phone", "To find and read your documents and downloads. They stay on the phone.", files) {
                    if (Build.VERSION.SDK_INT >= 30) context.open(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")))
                }
                PermissionRow("Screen control", "To read the screen and tap, scroll and type in any app when you ask.", context.accessibilityOn()) {
                    context.open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
            }
        }
    }
}
