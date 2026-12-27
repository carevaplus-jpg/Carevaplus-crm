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
 * 2.0.0: the home screen: JARVIS's living core, and a dock to the 3D studio, missions, the camera and
 * the conversation. Tap anywhere to talk or to cut in, double-tap for the conversation, hold for Settings.
 */
@Composable
fun VoiceHome(engine: Engine, state: UiState, onChat: () -> Unit, onSettings: () -> Unit, onStudio: (() -> Unit)? = null, onMissions: () -> Unit = {}, onLook: () -> Unit = {}) {
    val context = LocalContext.current
    val voiceNow = engine.voiceLevel.collectAsState(); val micNow = engine.micLevel.collectAsState(); val mood by engine.mood.collectAsState(); val s by engine.settings.flow.collectAsState(); val packs by engine.voicePacks.state.collectAsState()
    val missions by engine.missions.list.collectAsState(); val file by engine.file.collectAsState()
    val talking by remember { androidx.compose.runtime.derivedStateOf { voiceNow.value > 0.015f } }
    val hears = androidx.compose.runtime.rememberUpdatedState(state.phase == Phase.Listening)
    val loud = remember { { if (voiceNow.value > 0.015f) voiceNow.value else if (hears.value) micNow.value else 0f } }
    val tap: () -> Unit = {
        when {
            state.confirm != null -> {}
            state.phase == Phase.Idle && !talking -> engine.talk()
            // Cut in: stop talking and listen straight away.
            else -> { engine.stopAll(); engine.startListening() }
        }
    }
    // 3.2.0: a touch that begins while JARVIS is speaking still counts when its voice stops half way through.
    val tapNow by androidx.compose.runtime.rememberUpdatedState(tap)
    val chatNow by androidx.compose.runtime.rememberUpdatedState(onChat)
    val settingsNow by androidx.compose.runtime.rememberUpdatedState(onSettings)
    // What shows under the core: the words being heard, then the answer, then nothing.
    var shownReply by remember { mutableStateOf("") }
    LaunchedEffect(state.reply, state.phase, talking) {
        if (state.reply.isNotBlank()) shownReply = state.reply
        if (state.phase == Phase.Idle && !talking) { delay(9000); shownReply = "" }
    }
    val holo = when { talking -> HoloMood.Speaking; state.phase == Phase.Listening -> HoloMood.Listening; state.phase == Phase.Thinking -> HoloMood.Thinking; state.phase == Phase.Speaking -> HoloMood.Speaking; else -> HoloMood.Calm }
    val now by androidx.compose.runtime.produceState(java.util.Date()) { while (true) { value = java.util.Date(); delay(10_000) } }
    val hearing = state.phase == Phase.Listening && state.heard.isNotBlank()
    val look = HomeLook(
        mood = holo, level = loud,
        tint = if (state.guarded) J.amber else moodTint(holo, androidx.compose.ui.graphics.lerp(J.cyan, Color(0xFF000000 or mood.accent.toLong()), 0.35f)),
        brain = brainLabel(s), caption = if (hearing) state.heard else shownReply, hearing = hearing,
        word = when { state.confirm != null -> ""; state.phase == Phase.Listening -> "Listening"; state.phase == Phase.Thinking -> state.status.ifBlank { "Thinking" }; talking -> ""; else -> state.status },
        clock = android.text.format.DateFormat.getTimeFormat(context).format(now), day = java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.ENGLISH).format(now),
        notice = state.notice, hints = if (onStudio == null) emptyList() else listOf("Turn on the TV", "Brief me", "Give me a big job", "What do you know about me?"),
        jobs = missions.filter { it.open && it.stage != com.jithish.jarvis.core.MissionStage.Paused }, file = if (onStudio == null) null else file?.name,
    )
    Box(Modifier.fillMaxSize().semantics { contentDescription = "JARVIS voice screen. Tap to talk." }) {
        HomeDeck(
            look, Modifier.safeDrawingPadding(),
            left = listOf(DockItem("3D studio", JIcons.Cube) { onStudio?.invoke() }, DockItem("Command", JIcons.Flag, "Command centre", onMissions)),
            right = listOf(DockItem("Look", JIcons.Eye, "Look with the camera", onLook), DockItem("Chat", JIcons.Chat, "Conversation", onChat)),
            onTalk = { if (holo == HoloMood.Calm) tap() else engine.stopAll() }, onSettings = onSettings,
            onHint = { h -> if (h == "Give me a big job") onMissions() else engine.submitTyped(h) }, onMission = onMissions,
            onFile = { file?.let { f -> com.jithish.jarvis.engine.Shelf.open(context, f); engine.made(null) } }, onDismiss = { engine.dismissNotice() }, dock = onStudio != null, doors = if (onStudio == null) emptyList() else homeDoors(engine) + moreDoors(engine),
            person = if (s.personOn && s.personHome && engine.person.trouble.isEmpty()) { m -> HomePerson(engine, m) } else null,
            touch = Modifier.pointerInput(Unit) {
                // 4.1.0: a tap is heard at once. Waiting to see whether a second one follows cost a third of a second every time; now a second one takes the first back.
                var last = 0L; detectTapGestures(onTap = { val now = android.os.SystemClock.uptimeMillis(); if (now - last < 320) { last = 0; engine.stopAll(); chatNow() } else { last = now; tapNow() } }, onLongPress = { settingsNow() })
             },
        ) {
            // 3.0.0: what was just learnt, and the way out when the voice check got it wrong.
            val learnt by engine.learnt.collectAsState()
            if (learnt.isNotBlank()) { HoloChip(learnt.take(60), tint = J.violet, icon = JIcons.You) { engine.show(com.jithish.jarvis.engine.UiEvent.Know) }; Spacer(Modifier.height(10.dp)) }
            if (state.guarded && !engine.sensors.locked()) { HoloChip("That was me", true, J.amber, JIcons.You) { engine.itsMe() }; Spacer(Modifier.height(10.dp)) }
            // The one thing worth asking for: JARVIS's own voice. It waits while an answer needs the room.
            if ((look.caption.isBlank() || look.file == null && look.jobs.isEmpty()) && VoiceEngine.of(s.voiceEngine) == VoiceEngine.NEURAL && engine.voicePacks.choice() == null) {
                VoiceDownloadPill(packs.downloadingId != null, packs.progress) {
                    engine.settings.update { it.copy(neuralVoice = VoicePacks.choiceId(VoicePacks.studio, VoicePacks.studio.speakers.first())) }
                    engine.voicePacks.download(VoicePacks.studio)
                }
                Spacer(Modifier.height(10.dp))
            }
        }
        state.confirm?.let { c -> ConfirmOverlay(c.title, c.detail, c.yesLabel, onYes = { engine.answerConfirm(true) }, onNo = { engine.answerConfirm(false) }) }
    }
}

/** The voice screen over the lock screen after "Hey Jarvis"; it closes itself once JARVIS has been quiet a while. */
@Composable
fun VoiceLockScreen(engine: Engine, onClose: () -> Unit, onOpenApp: () -> Unit) {
    val state by engine.state.collectAsState()
    val voiceNow = engine.voiceLevel.collectAsState()
    val talking by remember { androidx.compose.runtime.derivedStateOf { voiceNow.value > 0.015f } }
    LaunchedEffect(state.phase, talking, state.confirm) {
        if (state.phase == Phase.Idle && !talking && state.confirm == null) { delay(7000); onClose() }
    }
    VoiceHome(engine, state, onChat = onOpenApp, onSettings = onOpenApp)
}

/** How loud the owner is right now, for the older looks that lay it out. */
@Composable
internal fun Engine.loudness(state: UiState): Float { val m by micLevel.collectAsState(); return if (state.phase == Phase.Listening) m else state.level }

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
            ToggleRow("Voice screen", "My living core and the dock. Tap anywhere to talk or cut in, double-tap for the conversation, hold for Settings.", s.homeLook == "voice") { v ->
                engine.settings.update { it.copy(homeLook = if (v) "voice" else "glass") }
            }
            ToggleRow("Quick turn-taking", "I answer as soon as you pause, and start speaking after the first few words are ready.", s.quickTurns) { v -> engine.settings.update { it.copy(quickTurns = v) } }
            ToggleRow("Instant replies", "\"Yes, sir?\" and other short lines are made ahead of time, so they play with no delay.", s.instantAcks) { v -> engine.settings.update { it.copy(instantAcks = v) } }
            ToggleRow("Double clap to wake", "Clap twice, quickly, and I'm listening. Works while \"Hey Jarvis\" is on.", s.clapWake) { v -> engine.settings.update { it.copy(clapWake = v) } }
            ToggleRow("Welcome home", "When you get home (your TV, computer or OpenJarvis server answers on the Wi-Fi after you've been out), or when you say \"Daddy's home\": a greeting, missed calls and messages, and what's next.", s.homecoming) { v -> engine.settings.update { it.copy(homecoming = v) } }
            if (s.homecoming) ToggleRow("Switch the TV on when I get home", "Needs your Sony TV set up under Your devices.", s.homecomingTv) { v -> engine.settings.update { it.copy(homecomingTv = v) } }
            ToggleRow("Butler manner", "Calm, precise, dry British wit, \"sir\" now and then. Off: the friendly manner.", s.persona != "friend") { v -> engine.settings.update { it.copy(persona = if (v) "butler" else "friend") } }
        }

        SectionTitle("Live agent")
        GlassCard {
            Text("Ask for a job, like \"message Ravi on WhatsApp that I'm running late\" or \"turn on the hotspot\", and I do it in your apps step by step while you watch, saying what I'm doing. A small panel at the top shows each step with Stop, and you can type a word to me there; \"Hey Jarvis, stop\" works too. Touch the screen and it's yours: I wait, then go on from there. I ask once before paying or deleting for good (you can change that under Check-up), and I never type passwords. Needs Screen access.", color = J.text3, fontSize = 12.sp)
            ToggleRow("Live agent", "Let me carry out jobs in your apps.", s.liveAgent) { v -> engine.settings.update { it.copy(liveAgent = v) } }
            ToggleRow("Show me working", "A purple light round the screen and a black arrow that says what I'm doing, for everything I do on your phone: jobs in your apps, and quick things like opening an app, a switch or an alarm.", s.workLight) { v -> engine.settings.update { it.copy(workLight = v) } }
            Text("How quickly I work", color = J.text, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp, bottom = 6.dp))
            val paces = com.jithish.jarvis.core.Pace.entries
            Segmented(paces.map { it.word }, com.jithish.jarvis.core.Pace.of(s.pace).ordinal) { i -> engine.settings.update { it.copy(pace = paces[i].name.lowercase()) } }
            ToggleRow("A breath before I send", "A ring runs down for a moment before a message goes. Say \"wait\" or touch the screen and I hold it. I don't ask, and it goes by itself.", s.sendBreath) { v -> engine.settings.update { it.copy(sendBreath = v) } }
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

        SectionTitle("Reminders and web")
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
                    ToggleRow("Speak Tamil in this voice too", "One voice for both languages, and for sentences that mix them. Tamil then uses your ElevenLabs credits as well. Off: the phone's own Tamil voice, free.", s.elevenTamil) { v -> engine.settings.update { it.copy(elevenTamil = v) } }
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
            Text("With these on, you can say things like \"find my power bill\", \"read my notes file\", or \"open WhatsApp and scroll to Ravi\". Paying and deleting for good still wait for one quick yes.", color = J.text3, fontSize = 12.sp)
            key(tick) {
                val files = Build.VERSION.SDK_INT >= 30 && android.os.Environment.isExternalStorageManager()
                PermissionRow("Files on this phone", "To find and read your documents and downloads. They stay on the phone.", files) {
                    if (Build.VERSION.SDK_INT >= 30) context.open(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")))
                }
                PermissionRow("Screen control", "To read the screen and tap, scroll and type in any app when you ask.", context.accessibilityOn()) {
                    com.jithish.jarvis.services.ScreenDoor.open(context)
                }
            }
        }
    }
}
