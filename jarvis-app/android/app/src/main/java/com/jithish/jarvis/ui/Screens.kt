package com.jithish.jarvis.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.jithish.jarvis.core.Providers
import com.jithish.jarvis.engine.Engine
import com.jithish.jarvis.engine.UiState
import com.jithish.jarvis.services.WakeScreen
import com.jithish.jarvis.core.VoicePacks
import com.jithish.jarvis.services.JarvisAccessibility
import com.jithish.jarvis.services.WakeService
import kotlinx.coroutines.launch

@Composable
private fun Header(title: String, sub: String = "", onBack: () -> Unit) = HoloTop(title, sub, onBack)

@Composable
internal fun SectionTitle(text: String) = HoloSection(text)

@Composable
internal fun Field(label: String, value: String, onChange: (String) -> Unit, secret: Boolean = false, placeholder: String = "") {
    var shown by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, color = J.text2, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
        Row(Modifier.fillMaxWidth().glass(RoundedCornerShape(14.dp)), verticalAlignment = Alignment.CenterVertically) {
            TextField(
                value, onChange, Modifier.weight(1f), singleLine = true,
                placeholder = { Text(placeholder, color = J.text3, fontSize = 14.sp) },
                visualTransformation = if (secret && !shown) PasswordVisualTransformation() else VisualTransformation.None,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    focusedTextColor = J.text, unfocusedTextColor = J.text, cursorColor = J.cyan,
                ),
            )
            if (secret && value.isNotEmpty()) {
                Text(if (shown) "Hide" else "Show", color = J.cyan, fontSize = 13.sp, modifier = Modifier.padding(end = 14.dp).plainClick { shown = !shown })
            }
        }
    }
}

@Composable
internal fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().plainClick { onChange(!checked) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = J.text, style = MaterialTheme.typography.titleMedium)
            if (subtitle.isNotBlank()) Text(subtitle, color = J.text2, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked, onChange, Modifier.semantics { contentDescription = title }, colors = SwitchDefaults.colors(checkedTrackColor = J.cyan, checkedThumbColor = Color.White, uncheckedTrackColor = Color.White.copy(alpha = 0.12f)))
    }
}

@Composable
internal fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    // Long lists of choices take two rows, so no name is cut on a narrow phone.
    val per = if (options.size > 4 || (options.size == 4 && options.sumOf { it.length } > 26)) (options.size + 1) / 2 else options.size
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(16.dp)).padding(4.dp)) {
        options.withIndex().chunked(per).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { (i, o) ->
                    Box(
                        Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
                            .then(if (i == selected) Modifier.background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(J.cyan, androidx.compose.ui.graphics.lerp(J.cyan, Color.White, 0.3f)))) else Modifier)
                            .springClick { onSelect(i) }.padding(horizontal = 6.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(o, color = if (i == selected) Color(0xFF00131C) else J.text2, fontSize = 13.5.sp, fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Medium, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 2) }
                }
                repeat(per - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
internal fun PermissionRow(title: String, why: String, granted: Boolean, onFix: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (granted) J.ok else J.amber))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = J.text, style = MaterialTheme.typography.titleMedium)
            Text(why, color = J.text2, style = MaterialTheme.typography.bodyMedium)
        }
        if (!granted) Text("Allow", color = J.cyan, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 10.dp).plainClick(onFix))
    }
}

internal fun Context.granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

internal fun Context.accessibilityOn(): Boolean {
    val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
    return enabled.contains(ComponentName(this, JarvisAccessibility::class.java).flattenToString(), ignoreCase = true) || JarvisAccessibility.instance != null
}

internal fun Context.open(intent: Intent) = runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

@Composable
fun SettingsScreen(engine: Engine, onBack: () -> Unit, onMemory: () -> Unit) {
    val context = LocalContext.current
    val s by engine.settings.flow.collectAsState()
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    var testResult by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        tick++
        if (ok && engine.settings.value.wakeEnabled) WakeService.start(context)
    }

    LazyColumn(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 18.dp),
        contentPadding = PaddingValues(bottom = 40.dp),
    ) {
        item { Header("Settings", "JARVIS ${engine.updater.installedName}", onBack) }

        // ---------- 3.0.0 and 3.1.0: the new pages ----------
        item { SectionTitle("What I can do") }
        item {
            GlassCard {
                @Composable fun door(title: String, sub: String, icon: androidx.compose.ui.graphics.vector.ImageVector, to: com.jithish.jarvis.engine.UiEvent) = Row(Modifier.fillMaxWidth().plainClick { engine.show(to) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, tint = J.cyan, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) { Text(title, color = J.text, style = MaterialTheme.typography.titleMedium); Text(sub, color = J.text2, style = MaterialTheme.typography.bodyMedium) }
                    Text("›", color = J.text2, fontSize = 22.sp)
                }
                door("What you've taught me", "Jobs you showed me, and what you put right.", ShownIcon, com.jithish.jarvis.engine.UiEvent.Taught)
                door("My business", "CarevaPlus and Kojiba in numbers, read only.", BarsIcon, com.jithish.jarvis.engine.UiEvent.Business)
                door("Replies", "Who still waits for your answer, with replies ready.", JIcons.Chat, com.jithish.jarvis.engine.UiEvent.Replies)
                door("Live translator", "Tamil and English, face to face, out loud.", TalkIcon, com.jithish.jarvis.engine.UiEvent.Interpret)
                door("Air keyboard", "Type on keys of light, in the air or by touch.", KeysIcon, com.jithish.jarvis.engine.UiEvent.AirKeys)
                door("Check-up", "What's in my way, and when I still ask you first.", JIcons.Pulse, com.jithish.jarvis.engine.UiEvent.CheckUp)
                door("Your TV", "The remote, the one-tap test and pairing.", JIcons.Tv, com.jithish.jarvis.engine.UiEvent.Tv)
                door("Connections", "Calendar, Gemini, Claude, ChatGPT, Figma, ElevenLabs, Canva, Adobe and more.", JIcons.Link, com.jithish.jarvis.engine.UiEvent.Apps)
                door("What I know about you", "See it, change it, delete it.", JIcons.You, com.jithish.jarvis.engine.UiEvent.Know)
            }
        }

        // ---------- 0.8.0: voice-first ----------
        item { VoiceFirstSettings(engine) }

        // ---------- JARVIS's voice (0.4.0) ----------
        item { SectionTitle("JARVIS's voice") }
        item { NeuralVoiceCard(engine) }

        // ---------- 0.6.0: proactive, glow and updates ----------
        item { SectionTitle("How JARVIS acts on its own") }
        item {
            GlassCard {
                Text("How proactive", color = J.text2, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Segmented(listOf("Quiet", "Normal", "Very proactive"), s.proactive.coerceIn(0, 2)) { i -> engine.settings.update { it.copy(proactive = i) } }
                Spacer(Modifier.height(6.dp))
                Text(when (s.proactive) {
                    0 -> "I only speak when you talk to me."
                    1 -> "I warn you about low battery and events starting in 10 minutes."
                    else -> "Also: your briefing when you first unlock in the morning, a look at tomorrow in the evening, a heads-up 30 minutes before events, rain warnings and a reminder to charge at night. Quiet when the phone is on silent."
                }, color = J.text3, fontSize = 12.sp)
                ToggleRow("Siri-style glow", "Colours flow round the screen edge over any app while I listen and talk. Needs \"Display over other apps\".", s.siriGlow) { v ->
                    engine.settings.update { it.copy(siriGlow = v) }
                    if (v && !android.provider.Settings.canDrawOverlays(context)) context.open(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${context.packageName}")))
                }
            }
        }
        item { SectionTitle("Updates") }
        item { UpdateCard(engine) }

        // ---------- Brain ----------
        item { SectionTitle("Brain · free cloud models") }
        item {
            GlassCard {
                Text(
                    "JARVIS thinks with open models on fast free services. Make a free key on each site and paste it here; Groq and Gemini need no card, Cerebras now asks for one. " +
                        "Keys stay encrypted on this phone. When one service's free limit runs out, JARVIS moves to the next.",
                    color = J.text2, style = MaterialTheme.typography.bodyMedium,
                )
                for (p in Providers.all.filter { it.id != Providers.CUSTOM.id }) {
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.label + if (p.id == "groq") "  · main" else "  · backup", color = J.text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Text("Get free key", color = J.cyan, fontSize = 13.sp, modifier = Modifier.plainClick { context.open(Intent(Intent.ACTION_VIEW, Uri.parse(p.keyPage))) })
                    }
                    Field("API key", s.keys[p.id].orEmpty(), { v -> engine.settings.update { it.copy(keys = it.keys + (p.id to v.trim())) } }, secret = true, placeholder = "Paste key")
                    Field(
                        "Models, best first", (s.models[p.id] ?: p.defaultModels).joinToString(", "),
                        { v -> engine.settings.update { it.copy(models = it.models + (p.id to v.split(",").map { m -> m.trim() }.filter { m -> m.isNotEmpty() })) } },
                    )
                }
                Spacer(Modifier.height(16.dp))
                BigButton(if (testing) "Testing…" else "Test my brain", Modifier.fillMaxWidth(), filled = true) {
                    if (!testing) scope.launch { testing = true; testResult = engine.testBrain(); testing = false }
                }
                if (testResult.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(testResult, color = J.text2, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        item { SectionTitle("Your own model (optional)") }
        item {
            GlassCard {
                Text(
                    "Run your own open model, for example on Modal's free monthly credit, and point JARVIS at it. " +
                        "It must offer an OpenAI-style address ending in /v1. Leave empty to skip.",
                    color = J.text2, style = MaterialTheme.typography.bodyMedium,
                )
                Field("Address", s.customBaseUrl, { v -> engine.settings.update { it.copy(customBaseUrl = v.trim()) } }, placeholder = "https://you--llm.modal.run/v1")
                Field("Model name", s.customModel, { v -> engine.settings.update { it.copy(customModel = v.trim()) } }, placeholder = "e.g. Qwen/Qwen3-8B")
                Field("Key (if it needs one)", s.keys[Providers.CUSTOM.id].orEmpty(), { v -> engine.settings.update { it.copy(keys = it.keys + (Providers.CUSTOM.id to v.trim())) } }, secret = true)
                ToggleRow("Ask my model first", "Otherwise it's used after the free services.", s.customFirst) { v -> engine.settings.update { it.copy(customFirst = v) } }
                ToggleRow("My model can see pictures", "Send camera photos to it too (it must be a vision model).", s.customVision) { v -> engine.settings.update { it.copy(customVision = v) } }
            }
        }

        // ---------- Offline brain ----------
        item { SectionTitle("Offline brain (optional)") }
        item { OfflineCard(engine) }

        // ---------- Personality ----------
        item { SectionTitle("Personality and briefings") }
        item {
            val calendarLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++; scope.launch { engine.refreshTelemetry() } }
            val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++; scope.launch { engine.refreshTelemetry(forceWeather = true) } }
            GlassCard {
                Text("Manner", color = J.text2, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Segmented(listOf("Butler (film style)", "Friend"), if (s.persona == "friend") 1 else 0) { i -> engine.settings.update { it.copy(persona = if (i == 1) "friend" else "butler") } }
                Field("Call me", s.addressAs, { v -> engine.settings.update { it.copy(addressAs = v.take(30)) } }, placeholder = "sir")
                Text("When I hear \"Hey Jarvis\"", color = J.text2, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Segmented(listOf("Say \"Yes, ${s.addressAs.ifBlank { "sir" }}?\"", "Just a chime"), if (s.wakeReply == "chime") 1 else 0) { i -> engine.settings.update { it.copy(wakeReply = if (i == 1) "chime" else "voice") } }
                ToggleRow("Interrupt me by name", "Say \"Hey Jarvis\" while I'm talking to stop me and ask something new.", s.bargeIn) { v -> engine.settings.update { it.copy(bargeIn = v) } }
                ToggleRow("Morning briefing", "The first time you talk to me each morning, I give the time, weather, battery and your day.", s.morningBriefing) { v -> engine.settings.update { it.copy(morningBriefing = v) } }
                ToggleRow("Heads-ups", "I speak up when the battery runs low or something on your calendar starts in 10 minutes. Quiet when the phone is on silent.", s.headsUps) { v -> engine.settings.update { it.copy(headsUps = v) } }
                Field("Weather place", s.weatherPlace, { v -> engine.settings.update { it.copy(weatherPlace = v) } }, placeholder = "Leave empty to use your location, or type a city")
                key(tick) {
                    PermissionRow("Calendar", "For briefings, the HUD agenda and event heads-ups.", context.granted(Manifest.permission.READ_CALENDAR)) {
                        calendarLauncher.launch(Manifest.permission.READ_CALENDAR)
                    }
                    if (s.weatherPlace.isBlank()) PermissionRow("Rough location", "For the weather where you are. Only the area is used, never sent anywhere but the free weather service.", context.granted(Manifest.permission.ACCESS_COARSE_LOCATION)) {
                        locationLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                    }
                }
                Spacer(Modifier.height(10.dp))
                BigButton("Hear a briefing now", Modifier.fillMaxWidth(), filled = false) { engine.briefing(greet = true) }
            }
        }

        // ---------- Look and senses ----------
        item { SectionTitle("Look, hands and eyes") }
        item {
            GlassCard {
                Text("Home screen", color = J.text2, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Segmented(listOf("Voice", "Glass", "God", "HUD", "Holo", "Orb"), when (s.homeLook) { "voice" -> 0; "god" -> 2; "hud" -> 3; "hologram" -> 4; "orb" -> 5; else -> 1 }) { i ->
                    engine.settings.update { it.copy(homeLook = when (i) { 0 -> "voice"; 2 -> "god"; 3 -> "hud"; 4 -> "hologram"; 5 -> "orb"; else -> "glass" }) }
                }
                Text("Voice is the new home: my living core with the dock to the 3D studio, missions, the camera and the conversation.", color = J.text3, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                ToggleRow("Hand gestures", "Thumbs up = yes, thumbs down = no, open palm = stop, point up = talk, victory sign = camera. Uses the front camera while JARVIS is open; nothing leaves the phone.", s.gestures) { v ->
                    engine.settings.update { it.copy(gestures = v) }
                    if (v && !context.granted(Manifest.permission.CAMERA)) askPermission.launch(Manifest.permission.CAMERA)
                }
                ToggleRow("Eye control", "Look up or down and hold to scroll. Close both eyes for about a second to talk. Works best in good light.", s.eyeControl) { v ->
                    engine.settings.update { it.copy(eyeControl = v) }
                    if (v && !context.granted(Manifest.permission.CAMERA)) askPermission.launch(Manifest.permission.CAMERA)
                }
                ToggleRow("Show the camera mirror", "A small round preview in the corner while hands or eyes are on.", s.showCameraMirror) { v -> engine.settings.update { it.copy(showCameraMirror = v) } }
                ToggleRow("Sounds and taps", "Soft chimes and vibrations when JARVIS wakes, answers or hears a gesture.", s.sounds) { v -> engine.settings.update { it.copy(sounds = v) } }
                Spacer(Modifier.height(6.dp))
                Text("Hands and eyes use extra battery, so they only run while the JARVIS screen is open.", color = J.text3, style = MaterialTheme.typography.bodyMedium)
            }
        }

        // ---------- Voice ----------
        item { SectionTitle("Voice") }
        item {
            GlassCard {
                Text("I listen in", color = J.text2, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Segmented(listOf("English (India)", "தமிழ்"), if (s.listenLanguage == "ta-IN") 1 else 0) { i ->
                    engine.settings.update { it.copy(listenLanguage = if (i == 1) "ta-IN" else "en-IN") }
                }
                ToggleRow("Speak my replies", "Turn off to read replies only.", s.speakReplies) { v -> engine.settings.update { it.copy(speakReplies = v) } }
                ToggleRow("Keep listening after a question", "When I ask you something, I listen for your answer.", s.followUpListening) { v -> engine.settings.update { it.copy(followUpListening = v) } }
                ToggleRow("Conversation mode", "Keep listening for a few seconds after every answer, so you can carry on without saying \"Hey Jarvis\" again.", s.conversationMode) { v -> engine.settings.update { it.copy(conversationMode = v) } }
                ToggleRow("British voice", "Use a British English phone voice when no English voice is picked below.", s.britishVoice) { v -> engine.settings.update { it.copy(britishVoice = v) } }
                ToggleRow("Listen on the phone when possible", "More private; falls back to Google's listener for languages your phone lacks.", s.preferOnDeviceListening) { v -> engine.settings.update { it.copy(preferOnDeviceListening = v) } }
                Spacer(Modifier.height(6.dp))
                Text("Speed  ${"%.1f".format(s.speechRate)}×", color = J.text2, fontSize = 12.sp)
                Slider(s.speechRate, { v -> engine.settings.update { it.copy(speechRate = (v * 10).toInt() / 10f) } }, valueRange = 0.6f..1.6f,
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = J.cyan))
                Text("Pitch  ${"%.2f".format(s.speechPitch)}", color = J.text2, fontSize = 12.sp)
                Slider(s.speechPitch, { v -> engine.settings.update { it.copy(speechPitch = (v * 20).toInt() / 20f) } }, valueRange = 0.7f..1.3f,
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = J.cyan))
                VoicePicker(engine, "English voice", "en", s.voiceEn) { name -> engine.settings.update { it.copy(voiceEn = name) } }
                VoicePicker(engine, "Tamil voice", "ta", s.voiceTa) { name -> engine.settings.update { it.copy(voiceTa = name) } }
            }
        }

        // ---------- Wake word ----------
        item { SectionTitle("Hey Jarvis") }
        item {
            GlassCard {
                ToggleRow("Listen for \"Hey Jarvis\"", "Works with the screen off. Android shows a notification and a green mic dot while it listens. Sound stays on the phone until you say my name.", s.wakeEnabled) { on ->
                    engine.settings.update { it.copy(wakeEnabled = on) }
                    if (on) {
                        if (context.granted(Manifest.permission.RECORD_AUDIO)) WakeService.start(context) else askMic.launch(Manifest.permission.RECORD_AUDIO)
                    } else WakeService.stop(context)
                }
                Text("Sensitivity", color = J.text2, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Segmented(listOf("Low", "Medium", "High"), s.wakeSensitivity) { i -> engine.settings.update { it.copy(wakeSensitivity = i) } }
                if (s.wakeEnabled) { Spacer(Modifier.height(12.dp)); WakeTestPanel(engine) }
                Spacer(Modifier.height(8.dp))
                ToggleRow("Listen with the screen off", "Keeps hearing \"Hey Jarvis\" while the phone is locked and dark. Uses a little more battery.", s.screenOffWake) { v -> engine.settings.update { it.copy(screenOffWake = v) } }
                ToggleRow("Light up the screen when I answer", "Shows the full-screen voice mode, even over the lock screen. Anything that opens apps or reads messages still waits for you to unlock.", s.wakeScreen) { v -> engine.settings.update { it.copy(wakeScreen = v) } }
                key(tick) {
                    if (android.os.Build.VERSION.SDK_INT >= 34) PermissionRow("Full-screen alerts", "Lets JARVIS light the locked screen when you call it.", WakeScreen.canUseFullScreen(context)) {
                        context.open(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + context.packageName)))
                    }
                    PermissionRow("Keep running", "So Android doesn't stop listening to save battery.",
                        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)) {
                        context.open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + context.packageName)))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Higher sensitivity hears you from further away but may wake by mistake. A switched-off phone can't listen; after it restarts, tap the JARVIS notification once and it listens again.",
                    color = J.text3, style = MaterialTheme.typography.bodyMedium)
            }
        }

        // ---------- Privacy ----------
        item { SectionTitle("Privacy") }
        item {
            GlassCard {
                ToggleRow("Keep private things on my phone", "Questions with passwords, codes, bank, card or Aadhaar numbers, or your own health or money are never sent to the cloud.", s.keepPrivateOnPhone) { v ->
                    engine.settings.update { it.copy(keepPrivateOnPhone = v) }
                }
                Field("More private words (comma-separated)", s.privateWords.joinToString(", "), { v ->
                    engine.settings.update { it.copy(privateWords = v.split(",").map { w -> w.trim() }.filter { w -> w.isNotEmpty() }) }
                }, placeholder = "e.g. client names, project code")
                Spacer(Modifier.height(8.dp))
                Text("I do what you ask without asking back. Paying and deleting for good wait for one quick yes; change that under Check-up. While the phone is locked, I won't read notifications or open your apps.",
                    color = J.text3, style = MaterialTheme.typography.bodyMedium)
            }
        }

        // ---------- Permissions ----------
        item { SectionTitle("What I can reach") }
        item {
            val refreshedAt = tick // re-read permission states after returning from Android settings
            if (refreshedAt < 0) return@item
            val pkgUri = Uri.parse("package:" + context.packageName)
            GlassCard {
                PermissionRow("Microphone", "To hear you.", context.granted(Manifest.permission.RECORD_AUDIO)) { askPermission.launch(Manifest.permission.RECORD_AUDIO) }
                PermissionRow("Contacts", "To call or message people by name.", context.granted(Manifest.permission.READ_CONTACTS)) { askPermission.launch(Manifest.permission.READ_CONTACTS) }
                PermissionRow("Phone calls", "To place a call as soon as you ask.", context.granted(Manifest.permission.CALL_PHONE)) { askPermission.launch(Manifest.permission.CALL_PHONE) }
                PermissionRow("Notification access", "To tell you what you missed.",
                    NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)) {
                    context.open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
                PermissionRow("Screen access", "To read, translate and act on your screen.", context.accessibilityOn()) {
                    com.jithish.jarvis.services.ScreenDoor.open(context)
                }
                PermissionRow("Display over other apps", "To pop up when you say \"Hey Jarvis\" and open apps for you.", Settings.canDrawOverlays(context)) {
                    context.open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri))
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "If Android says Notification access or Screen access is a \"restricted setting\": open App info for JARVIS, tap ⋮ at the top right, choose \"Allow restricted settings\", then try again. Android asks this for apps installed from a file.",
                    color = J.text3, style = MaterialTheme.typography.bodyMedium,
                )
                Text("Open App info", color = J.cyan, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp).plainClick {
                    context.open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri))
                })
            }
        }

        // ---------- You ----------
        item { SectionTitle("You") }
        item {
            GlassCard {
                Field("What should I call you?", s.ownerName, { v -> engine.settings.update { it.copy(ownerName = v) } }, placeholder = "Your name")
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth().plainClick(onMemory).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(JIcons.Brain, null, tint = J.cyan, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("What I remember about you", color = J.text, style = MaterialTheme.typography.titleMedium)
                        Text("See, edit or forget it. Stored encrypted on this phone.", color = J.text2, style = MaterialTheme.typography.bodyMedium)
                    }
                    Text("›", color = J.text2, fontSize = 22.sp)
                }
            }
        }

        // ---------- 0.7.0: alive and always on ----------
        item { AliveSettings(engine, onMemory) }

        item {
            Text(
                "JARVIS ${engine.updater.installedName} · personal use. Wake word by openWakeWord (models CC BY-NC-SA 4.0, non-commercial). Neural voices from the open Piper and Kokoro projects, and Voice ID from 3D-Speaker, run on the phone with sherpa-onnx. Cloud answers come from the services you add keys for.",
                color = J.text3, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 24.dp, start = 6.dp, end = 6.dp),
            )
        }
    }
}

@Composable
private fun VoicePicker(engine: Engine, label: String, lang: String, selected: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val voices = remember(open) { engine.voices().filter { it.locale.language == lang } }
    Row(Modifier.fillMaxWidth().plainClick { open = !open }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = J.text, style = MaterialTheme.typography.titleMedium)
            Text(selected.ifBlank { "Phone default" }, color = J.text2, style = MaterialTheme.typography.bodyMedium)
        }
        Text(if (open) "Close" else "Change", color = J.cyan, fontSize = 13.sp)
    }
    if (open) {
        if (voices.isEmpty()) Text("No ${if (lang == "ta") "Tamil" else "English"} voices installed. Install them in Android Settings › Text-to-speech.", color = J.text3, style = MaterialTheme.typography.bodyMedium)
        (listOf<android.speech.tts.Voice?>(null) + voices).forEach { v ->
            val name = v?.name.orEmpty()
            Row(Modifier.fillMaxWidth().plainClick {
                onPick(name)
                engine.previewVoice(if (lang == "ta") "வணக்கம், நான் ஜார்விஸ்." else "Hello, I'm JARVIS.")
            }.padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (name == selected) J.cyan else Color.Transparent))
                Spacer(Modifier.width(10.dp))
                Text(
                    if (v == null) "Phone default" else "${v.locale.displayName} · ${v.name}${if (v.isNetworkConnectionRequired) " (needs internet)" else ""}",
                    color = J.text, fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
fun MemoryScreen(engine: Engine, onBack: () -> Unit) {
    val version by engine.memoryVersion.collectAsState()
    val facts = remember(version) { engine.memory.all.reversed() }
    var confirmWipe by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 18.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
        item { Header("Memory", "Encrypted on this phone", onBack) }
        item {
            Text(
                "Things you told me to keep. I use them to help you better. They're encrypted on this phone, and only the ones a question needs are sent with it.",
                color = J.text2, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(6.dp, 4.dp, 6.dp, 14.dp),
            )
        }
        if (facts.isEmpty()) item {
            GlassCard { Text("Nothing yet. Tell me things like \"Remember I prefer Tamil in the mornings\".", color = J.text2) }
        }
        items(facts, key = { it.id }) { f ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).glass(RoundedCornerShape(18.dp)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(f.text, color = J.text, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Icon(Icons.Filled.Delete, "Forget", tint = J.text2, modifier = Modifier.size(22.dp).plainClick { engine.forgetFact(f.id) })
            }
        }
        item { MemoryExtras(engine) }
        if (facts.isNotEmpty()) item {
            Text("Forget everything", color = J.danger, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 18.dp, start = 6.dp).plainClick { confirmWipe = true })
        }
    }
    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text("Forget everything?") },
            text = { Text("This deletes every fact, person, routine and conversation I remember. It can't be undone.") },
            confirmButton = { TextButton({ engine.forgetEverything(); confirmWipe = false }) { Text("Forget all", color = J.danger) } },
            dismissButton = { TextButton({ confirmWipe = false }) { Text("Keep") } },
            containerColor = Color(0xFF111827),
        )
    }
}

@Composable
fun ChatScreen(engine: Engine, state: UiState, onBack: () -> Unit) {
    val list = rememberLazyListState()
    var typed by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val busy = state.phase == com.jithish.jarvis.engine.Phase.Thinking
    LaunchedEffect(state.lines.size, busy) { if (state.lines.isNotEmpty()) list.animateScrollToItem(state.lines.size) }
    val send = { if (typed.isNotBlank()) { engine.submitTyped(typed); typed = "" } }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 18.dp)) {
        HoloTop("Conversation", "Kept a week, on this phone only", onBack) {
            if (state.lines.isNotEmpty()) Text("Clear", color = J.cyan, modifier = Modifier.plainClick { engine.clearConversation() }.padding(12.dp))
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 10.dp)) {
            if (state.lines.isEmpty()) item { Text("Nothing yet. Say something, or type below.", color = J.text2) }
            items(state.lines, key = { it.id }) { line ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (line.fromUser) Arrangement.End else Arrangement.Start) {
                    val shape = if (line.fromUser) RoundedCornerShape(20.dp, 20.dp, 5.dp, 20.dp) else RoundedCornerShape(20.dp, 20.dp, 20.dp, 5.dp)
                    Column(
                        Modifier.widthIn(max = 300.dp)
                            .then(if (line.fromUser) Modifier.clip(shape).background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF1C6E9C), Color(0xFF17446F)))) else Modifier.glass(shape))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(line.text, color = J.text, style = MaterialTheme.typography.bodyLarge)
                        line.note?.let { Text(it, color = J.text3, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp)) }
                    }
                }
            }
            if (busy) item { Row(verticalAlignment = Alignment.CenterVertically) { HoloRing(0.35f, J.violet, 30.dp, spinning = true); Spacer(Modifier.width(10.dp)); Text(state.status.ifBlank { "Thinking" }, color = J.text2, fontSize = 14.sp) } }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp, top = 6.dp).glass(RoundedCornerShape(26.dp), strong = true).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(typed, { typed = it }, Modifier.weight(1f), placeholder = { Text("Type to JARVIS", color = J.text2) }, maxLines = 4,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send), keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { send() }),
                colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, focusedTextColor = J.text, unfocusedTextColor = J.text, cursorColor = J.cyan))
            HoloIconButton(if (typed.isNotBlank()) JIcons.Send else if (state.phase == com.jithish.jarvis.engine.Phase.Idle) JIcons.Mic else JIcons.Stop, if (typed.isNotBlank()) "Send" else if (state.phase == com.jithish.jarvis.engine.Phase.Idle) "Talk" else "Stop",
                { if (typed.isNotBlank()) send() else if (state.phase == com.jithish.jarvis.engine.Phase.Idle) engine.talk() else engine.stopAll() }, lit = true)
        }
    }
    state.confirm?.let { c -> ConfirmOverlay(c.title, c.detail, c.yesLabel, onYes = { engine.answerConfirm(true) }, onNo = { engine.answerConfirm(false) }) }
}

@Composable
private fun OfflineCard(engine: Engine) {
    val s by engine.settings.flow.collectAsState()
    val st by engine.offline.state.collectAsState()
    val ram = remember { engine.offline.phoneRamGb() }
    GlassCard {
        Text(
            "A small open model that runs on this phone with no internet. JARVIS only uses it when the free cloud limits are used up, " +
                "when there's no internet, or for questions that look private. It is much less clever than the cloud brain. Nothing is downloaded until you tap Download.",
            color = J.text2, style = MaterialTheme.typography.bodyMedium,
        )
        if (!com.jithish.jarvis.offline.LlamaNative.available) {
            Spacer(Modifier.height(8.dp)); Text("This phone can't run the offline brain.", color = J.danger)
        }
        for (m in com.jithish.jarvis.core.OfflineModels.all) {
            Spacer(Modifier.height(14.dp))
            val have = m.id in st.downloaded
            val chosen = s.offlineModel == m.id
            Text(m.label + if (chosen && have) "  · in use" else "", color = J.text, style = MaterialTheme.typography.titleMedium)
            Text("${"%.1f".format(m.bytes / 1e9)} GB · ${m.note}" + if (m.id == "qwen2.5-1.5b" && ram < 5.5) " Your phone has ${"%.0f".format(ram)} GB RAM, so the small one is safer." else "",
                color = J.text2, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                when {
                    st.downloadingId == m.id -> {
                        Text("Downloading ${(st.progress * 100).toInt()}%", color = J.cyan, modifier = Modifier.weight(1f))
                        Text("Pause", color = J.text, modifier = Modifier.plainClick { engine.offline.cancelDownload() })
                    }
                    have -> {
                        if (!chosen) Text("Use this", color = J.cyan, modifier = Modifier.plainClick { engine.settings.update { it.copy(offlineModel = m.id) } })
                        Spacer(Modifier.weight(1f))
                        Text("Delete", color = J.danger, modifier = Modifier.plainClick { engine.offline.delete(m) })
                    }
                    else -> Text("Download", color = J.cyan, modifier = Modifier.plainClick { engine.offline.download(m) }.semantics { contentDescription = "Download ${m.label}" })
                }
            }
        }
        if (st.message.isNotBlank()) { Spacer(Modifier.height(10.dp)); Text(st.message, color = J.text2, fontSize = 13.sp) }
        Spacer(Modifier.height(6.dp))
        ToggleRow("Use the offline brain", "When on, JARVIS answers from the phone model if the cloud can't.", s.offlineEnabled) { v -> engine.settings.update { it.copy(offlineEnabled = v) } }
        Text("Downloads come from Qwen's own page on Hugging Face. Use Wi-Fi: the small model is about 0.5 GB.", color = J.text3, style = MaterialTheme.typography.bodyMedium)
    }
}


/** 0.4.0: download and pick JARVIS's neural voice. Nothing downloads until you tap Download. */
@Composable
private fun NeuralVoiceCard(engine: Engine) {
    val s by engine.settings.flow.collectAsState()
    val st by engine.voicePacks.state.collectAsState()
    val current = VoicePacks.resolve(s.neuralVoice)?.takeIf { it.first.id in st.installed }
    GlassCard {
        Text(
            if (current != null) "Speaking as ${current.second.label}" else "Speaking with the phone's own voice",
            color = J.text, style = MaterialTheme.typography.titleMedium,
        )
        Text(
            "Natural voices that run on this phone, with no internet and no limits. Tamil replies keep the phone's Tamil voice.",
            color = J.text2, style = MaterialTheme.typography.bodyMedium,
        )
        for (p in VoicePacks.all) {
            Spacer(Modifier.height(14.dp))
            val have = p.id in st.installed
            Text(p.label, color = J.text, style = MaterialTheme.typography.titleMedium)
            Text("${p.sizeLabel} · ${p.about}", color = J.text2, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            when {
                st.downloadingId == p.id -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (st.unpacking) "Unpacking..." else "Downloading ${(st.progress * 100).toInt()}%", color = J.cyan, modifier = Modifier.weight(1f))
                    if (!st.unpacking) Text("Pause", color = J.text, modifier = Modifier.plainClick { engine.voicePacks.cancel() })
                }
                have -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        for (sp in p.speakers) {
                            val id = VoicePacks.choiceId(p, sp)
                            val on = current?.first?.id == p.id && current.second.id == sp.id
                            Box(
                                Modifier.clip(RoundedCornerShape(16.dp)).background(if (on) J.cyan else J.glassStrong)
                                    .semantics { contentDescription = "Voice ${sp.label}" }
                                    .plainClick {
                                        engine.settings.update { it.copy(neuralVoice = id) }
                                        engine.previewVoice("Good evening, ${s.addressAs.ifBlank { "sir" }}. All systems are online, and I'm at your service.")
                                    }.padding(horizontal = 14.dp, vertical = 8.dp),
                            ) { Text(sp.label, color = if (on) Color(0xFF00131C) else J.text, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Delete", color = J.danger, fontSize = 13.sp, modifier = Modifier.plainClick { engine.voicePacks.delete(p) })
                }
                else -> Text("Download ${p.sizeLabel}", color = J.cyan, modifier = Modifier.plainClick { engine.voicePacks.download(p) }.semantics { contentDescription = "Download ${p.label}" })
            }
        }
        if (st.message.isNotBlank()) { Spacer(Modifier.height(10.dp)); Text(st.message, color = J.text2, fontSize = 13.sp) }
        if (current != null) {
            Spacer(Modifier.height(10.dp))
            Text("Speed: ${st.speed}", color = J.text2, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BigButton("Hear it", Modifier.weight(1f), filled = true) {
                    engine.previewVoice("Good evening, ${s.addressAs.ifBlank { "sir" }}. It's a clear night, your battery is fine, and nothing needs you right now.")
                }
                BigButton("Phone voice", Modifier.weight(1f), filled = false) { engine.settings.update { it.copy(neuralVoice = "") } }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Downloads come from the sherpa-onnx project's page on GitHub. Use Wi-Fi.", color = J.text3, style = MaterialTheme.typography.bodyMedium)
    }
}


/**
 * 0.5.0: shows live whether the wake word is running, whether the microphone gets sound, and how
 * close what it hears comes to "Hey Jarvis", so a problem can be seen instead of guessed.
 */
@Composable
private fun WakeTestPanel(engine: Engine) {
    val d by engine.wakeDebug.collectAsState()
    val context = LocalContext.current
    val heardRecently = d.heardAt > 0 && System.currentTimeMillis() - d.heardAt < 4000
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(14.dp)) {
        Text("Test \"Hey Jarvis\"", color = J.text, style = MaterialTheme.typography.titleMedium)
        Text(
            when {
                !d.running -> "Not listening right now."
                !d.micOpen -> "Paused while I listen or talk."
                heardRecently -> "Heard you!"
                else -> "Listening. Say \"Hey Jarvis\" and watch the second bar."
            },
            color = if (heardRecently) J.ok else J.text2, fontSize = 13.sp,
        )
        Spacer(Modifier.height(10.dp))
        Text("Microphone", color = J.text3, fontSize = 11.sp)
        Meter(d.level, null, J.cyan)
        Spacer(Modifier.height(8.dp))
        Text("Match with \"Hey Jarvis\"  ${(d.peak * 100).toInt()}%", color = J.text3, fontSize = 11.sp)
        Meter(d.peak, d.threshold, if (d.peak >= d.threshold) J.ok else J.amber)
        if (d.input.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text("Microphone input: ${d.input}" + if (d.otherRecorders > 0) "  •  ${d.otherRecorders} other app${if (d.otherRecorders == 1) "" else "s"} recording" else "", color = J.text3, fontSize = 11.sp)
        }
        if (d.problem.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(d.problem, color = J.danger, fontSize = 13.sp)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Text(if (d.running) "Fix microphone" else "Start listening", color = J.cyan, fontSize = 14.sp,
                modifier = Modifier.plainClick { if (d.running) WakeService.restart(context) else WakeService.start(context) })
            Text("Microphone permission", color = J.cyan, fontSize = 14.sp, modifier = Modifier.plainClick {
                runCatching {
                    context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${context.packageName}")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            })
        }
    }
}

/** 1.3.0: the way into the upgrade chamber, with the core in miniature showing where an update is. */
@Composable
private fun UpdateCard(engine: Engine) {
    val s by engine.settings.flow.collectAsState()
    val u by engine.updater.state.collectAsState()
    val context = LocalContext.current
    val view = remember(u) { engine.updater.view(u).let { if (it.stage == com.jithish.jarvis.core.UpgradeStage.Idle) it.copy(stage = com.jithish.jarvis.core.UpgradeStage.Current) else it } }
    GlassCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            UpgradeCoreMini(view, 92.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("JARVIS ${engine.updater.installedName}", color = J.text, style = MaterialTheme.typography.titleMedium)
                Text(u.status.ifBlank { "I look for a new version every few hours, download it on Wi-Fi and install it while I'm idle." }, color = J.text2, fontSize = 13.sp)
                // 4.0.0: always says which version is here, which is the newest, and when it last looked.
                Text(remember(u) { engine.updater.line() }, color = J.text2, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
        u.available?.notes?.takeIf { it.isNotBlank() && u.available!!.versionCode > engine.updater.installedCode }?.let {
            Spacer(Modifier.height(6.dp)); Text("New in ${u.available!!.versionName}: $it", color = J.text2, fontSize = 12.sp)
        }
        ToggleRow("Update by itself", "The first update asks you to tap Update once. After that, newer Android phones let me update quietly.", s.autoUpdate) { v -> engine.settings.update { it.copy(autoUpdate = v) } }
        if (android.os.Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            Text("Allow updates", color = J.cyan, fontSize = 14.sp, modifier = Modifier.plainClick {
                context.open(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:${context.packageName}")))
            }.padding(vertical = 10.dp))
        }
        // The button always says what a tap does next, and the work runs outside this screen.
        val label = when {
            u.busy -> "Watch the upgrade"
            u.failed -> "Try again"
            u.confirm != null || u.ready -> "Install now"
            else -> "Check for updates now"
        }
        Spacer(Modifier.height(8.dp))
        BigButton(label, Modifier.fillMaxWidth()) { engine.openUpgradeScreen(preview = false); engine.updater.act() }
        Text("Preview the upgrade screen", color = J.cyan, fontSize = 14.sp, modifier = Modifier.plainClick { engine.openUpgradeScreen(preview = true) }.padding(top = 14.dp, bottom = 6.dp))
    }
}

@Composable
internal fun Meter(value: Float, mark: Float?, color: Color) {
    Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(Color.White.copy(alpha = 0.08f))) {
        Box(Modifier.fillMaxWidth(value.coerceIn(0f, 1f)).height(10.dp).clip(RoundedCornerShape(5.dp)).background(color))
        if (mark != null) Box(Modifier.fillMaxWidth(mark.coerceIn(0f, 1f)).height(10.dp)) {
            Box(Modifier.align(Alignment.CenterEnd).width(2.dp).height(10.dp).background(Color.White))
        }
    }
}
