package com.jithish.jarvis.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.jithish.jarvis.core.LifeMemory
import com.jithish.jarvis.core.VoiceCheck
import com.jithish.jarvis.engine.Engine
import kotlinx.coroutines.launch

/** Where JARVIS PC Link can be downloaded on the computer. */
const val PC_LINK_URL = "https://raw.githubusercontent.com/carevaplus-jpg/Carevaplus-crm/jarvis-updates/jarvis/JARVIS-PC-Link.zip"

/** 0.7.0 settings: the orb, hands, moods, memory, language, screen sense, Voice ID and home devices. */
@Composable
fun AliveSettings(engine: Engine, onMemory: () -> Unit) {
    val context = LocalContext.current
    val s by engine.settings.flow.collectAsState()
    val mood by engine.mood.collectAsState()
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        tick++
        if (ok) { engine.settings.update { it.copy(handMotions = true) }; engine.applyServices() }
    }
    fun overlay() { if (!Settings.canDrawOverlays(context)) context.open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) }

    Column {
        SectionTitle("Alive and always on")
        GlassCard {
            ToggleRow("Always-there orb", "A small glowing orb floats over any app. Tap to talk, double-tap for \"what's this?\", drag to move, hold to hide it for an hour. Needs \"Display over other apps\".", s.floatingOrb) { v ->
                engine.settings.update { it.copy(floatingOrb = v) }; if (v) overlay()
            }
            key(tick) { if (s.floatingOrb && !Settings.canDrawOverlays(context)) PermissionRow("Display over other apps", "So the orb can float over your apps.", false) { overlay() } }
            ToggleRow("Moods through the day", "Brisk in the morning, warm in the evening, calm and softer at night. Now: ${mood.label}.", s.moods) { v -> engine.settings.update { it.copy(moods = v) } }
            ToggleRow("Wave and swipe", "With the screen on, wave at the front camera to wake me, swipe your hand left or right to change the song. Pictures stay on your phone; Android shows its camera dot while I watch.", s.handMotions) { v ->
                if (v && !context.granted(Manifest.permission.CAMERA)) askCamera.launch(Manifest.permission.CAMERA)
                else { engine.settings.update { it.copy(handMotions = v) }; engine.applyServices() }
            }
        }

        SectionTitle("Talking like a friend")
        GlassCard {
            Segmented(listOf("Friend", "Butler (film style)"), if (s.persona == "friend") 0 else 1) { i -> engine.settings.update { it.copy(persona = if (i == 0) "friend" else "butler") } }
            Field("Your name", s.ownerName, { v -> engine.settings.update { it.copy(ownerName = v.take(40)) } }, placeholder = "What should I call you?")
            ToggleRow("Answer in my mix", "Tamil when you speak Tamil, English for English, and Tanglish when you mix, switching when you do.", s.mirrorLanguage) { v -> engine.settings.update { it.copy(mirrorLanguage = v) } }
            ToggleRow("Hear Tamil and English together", "Follows a switch in the middle of a sentence. Works on Android 14 and newer when Google's speech service supports it.", s.listenBoth) { v -> engine.settings.update { it.copy(listenBoth = v) } }
        }

        SectionTitle("Memory")
        GlassCard {
            ToggleRow("Remember people and our chats", "People you tell me about, birthdays, and what we talked about, so you can ask \"what did I say about the plumber?\" days later. Kept encrypted on this phone. Private things are never kept.", s.lifeMemory) { v -> engine.settings.update { it.copy(lifeMemory = v) } }
            ToggleRow("Offer my routines", "When you do something at the same time most days, I offer it once at that time (\"You usually play music around now. Want me to?\").", s.routineOffers) { v -> engine.settings.update { it.copy(routineOffers = v) } }
            Spacer(Modifier.height(6.dp))
            BigButton("See what I remember", Modifier.fillMaxWidth(), filled = false) { onMemory() }
        }

        SectionTitle("Screen sense")
        GlassCard {
            Text("Ask \"Hey Jarvis, what's this?\" or double-tap the orb over any app, and I'll read and look at the screen and explain it, spot scams or translate it. I only look when you ask, and I never tap anything there without your yes.",
                color = J.text2, style = MaterialTheme.typography.bodyMedium)
            key(tick) {
                PermissionRow("Screen access", "Android's accessibility permission for JARVIS. Pictures of the screen need Android 11 or newer.", context.accessibilityOn()) {
                    context.open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
            }
        }

        SectionTitle("Voice ID")
        VoiceIdCard(engine)

        SectionTitle("Your devices")
        DevicesCard(engine)
    }
}

@Composable
private fun VoiceIdCard(engine: Engine) {
    val s by engine.settings.flow.collectAsState()
    val v by engine.voiceIds.state.collectAsState()
    GlassCard {
        Text("I learn your voice from five \"Hey Jarvis\" samples. After that, when someone else says \"Hey Jarvis\", I still chat, but I keep your messages, notifications, calendar, memory and screen to myself. Only a fingerprint of your voice is kept, encrypted on this phone; no recording.",
            color = J.text2, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(10.dp))
        when {
            !v.modelReady -> {
                if (v.downloading) { Meter(v.progress, null, J.cyan); Spacer(Modifier.height(6.dp)); Text("Downloading the voice model… ${(v.progress * 100).toInt()}%", color = J.text2, fontSize = 13.sp) }
                else BigButton("Download Voice ID (30 MB)", Modifier.fillMaxWidth()) { engine.voiceIds.download() }
            }
            v.sample > 0 -> {
                Text("Sample ${v.sample} of 5", color = J.text, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Meter(v.level, null, if (v.recording) J.ok else J.text3)
                Spacer(Modifier.height(10.dp))
                BigButton("Stop", Modifier.fillMaxWidth(), filled = false) { engine.voiceIds.cancel() }
            }
            else -> {
                BigButton(if (v.enrolled) "Teach my voice again" else "Teach JARVIS my voice", Modifier.fillMaxWidth(), filled = !v.enrolled) { engine.voiceIds.enroll() }
                if (v.enrolled) {
                    ToggleRow("Only my voice opens private things", "After \"Hey Jarvis\", private things wait for your voice. Unlocking the phone or typing always works.", s.voiceId) { on -> engine.settings.update { it.copy(voiceId = on) } }
                    if (v.lastResult != VoiceCheck.Unknown) Text("Last \"Hey Jarvis\": ${if (v.lastResult == VoiceCheck.Owner) "you" else "someone else"} (match ${(v.lastScore * 100).toInt()}%, needs ${(v.threshold * 100).toInt()}%)", color = J.text3, fontSize = 12.sp)
                    Text("Delete my voice", color = J.danger, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp).plainClick { engine.voiceIds.forget(); engine.settings.update { it.copy(voiceId = false) } })
                }
            }
        }
        if (v.message.isNotBlank()) { Spacer(Modifier.height(8.dp)); Text(v.message, color = J.text2, fontSize = 13.sp) }
    }
}

@Composable
private fun DevicesCard(engine: Engine) {
    val context = LocalContext.current
    val s by engine.settings.flow.collectAsState()
    val scope = rememberCoroutineScope()
    var tvResult by remember { mutableStateOf("") }
    var pcResult by remember { mutableStateOf("") }
    GlassCard {
        Text("Sony TV", color = J.text, style = MaterialTheme.typography.titleMedium)
        Text("Easiest: Settings › Live agent › Find and pair my TV. On the TV: Settings › Network and Internet › IP control › turn on Simple IP control, and set Remote start to On (Powered on by apps). Older Sony TVs with an Authentication setting can use a pre-shared key instead: type the TV's address (Network and Internet › Network status) and the key here.",
            color = J.text2, fontSize = 13.sp)
        Field("TV address", s.tvAddress, { v -> engine.settings.update { it.copy(tvAddress = v.trim()) } }, placeholder = "e.g. 192.168.1.40")
        Field("TV code (pre-shared key)", s.tvCode, { v -> engine.settings.update { it.copy(tvCode = v.trim()) } }, secret = true)
        BigButton("Test the TV", Modifier.fillMaxWidth(), filled = false) { scope.launch { tvResult = "Checking…"; tvResult = engine.tvTool("status", "") } }
        if (tvResult.isNotBlank()) Text(tvResult, color = J.text2, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        Text("Then say \"turn on the TV\", \"open YouTube on the TV\", \"TV volume up\" or \"go home on the TV\". Home brings up your Aurora Home screen.", color = J.text3, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))

        Spacer(Modifier.height(18.dp))
        Text("Windows computer", color = J.text, style = MaterialTheme.typography.titleMedium)
        Text("On the computer, download JARVIS PC Link, unzip it and double-click Start JARVIS PC Link. It shows an address and a code to type here. It only does a fixed list of things (lock, sleep, volume, music, open a site or app), and shutting down always asks you on the phone first.",
            color = J.text2, fontSize = 13.sp)
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Share the download link", color = J.cyan, fontSize = 13.sp, modifier = Modifier.plainClick {
                context.open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, PC_LINK_URL), "Send the PC Link to your computer"))
            })
        }
        Field("Computer address", s.pcAddress, { v -> engine.settings.update { it.copy(pcAddress = v.trim()) } }, placeholder = "e.g. 192.168.1.25:8765")
        Field("Computer code", s.pcCode, { v -> engine.settings.update { it.copy(pcCode = v.trim()) } }, secret = true)
        BigButton("Test the computer", Modifier.fillMaxWidth(), filled = false) { scope.launch { pcResult = "Checking…"; pcResult = engine.pc().run("ping") } }
        if (pcResult.isNotBlank()) Text(pcResult, color = J.text2, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        Text("Both stay on your home Wi-Fi: JARVIS never sends these commands over the internet.", color = J.text3, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

/** 0.7.0: people, routines and past chats, on the Memory screen. */
@Composable
fun MemoryExtras(engine: Engine) {
    val version by engine.memoryVersion.collectAsState()
    val people = remember(version) { engine.life.people.sortedBy { it.name.lowercase() } }
    val routines = remember(version) { engine.life.habits() }
    val chats = remember(version) { engine.life.data.episodes.size }
    Column {
        SectionTitle("People")
        if (people.isEmpty()) GlassCard { Text("Nobody yet. Tell me about people, like \"Priya is my sister, her birthday is 4 March\".", color = J.text2) }
        people.forEach { p ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).glass(RoundedCornerShape(18.dp)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(LifeMemory.describe(p), color = J.text, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Icon(Icons.Filled.Delete, "Forget ${p.name}", tint = J.text2, modifier = Modifier.size(22.dp).plainClick { engine.forgetPerson(p.name) })
            }
        }
        SectionTitle("Routines I've noticed")
        if (routines.isEmpty()) GlassCard { Text("None yet. When you ask for the same thing around the same time on a few days, it shows up here.", color = J.text2) }
        routines.forEach { h ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).glass(RoundedCornerShape(18.dp)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(h.label.replaceFirstChar { it.uppercase() }, color = J.text, style = MaterialTheme.typography.bodyLarge)
                    Text("Around ${LifeMemory.hourWords(h.hour)}${if (h.weekdaysOnly) " on weekdays" else ""} · seen on ${h.days} days", color = J.text2, fontSize = 12.sp)
                }
                Text("Don't offer", color = J.text2, fontSize = 13.sp, modifier = Modifier.plainClick { engine.muteRoutine(h.key) })
            }
        }
        SectionTitle("Our conversations")
        GlassCard {
            Text(if (chats == 0) "Nothing kept yet." else "I remember $chats of our recent exchanges, so you can ask about them later. Private ones are never kept.", color = J.text2)
            if (chats > 0) Text("Forget our conversations", color = J.danger, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp).plainClick { engine.forgetConversations() })
        }
    }
}

/**
 * 0.7.0: a quiet line under the orb that changes every few seconds when JARVIS is idle: the
 * hint to say "Hey Jarvis", a greeting for the hour, what's next today and the weather.
 */
@Composable
fun IdleTicker(engine: Engine, hint: String) {
    val s by engine.settings.flow.collectAsState()
    val tel by engine.telemetry.collectAsState()
    val mood by engine.mood.collectAsState()
    val lines = remember(s.ownerName, s.persona, mood, tel.nextEvent, tel.weather, tel.eventsToday, hint) {
        buildList {
            add(hint)
            val name = s.ownerName.ifBlank { if (s.persona == "friend") "" else s.addressAs.ifBlank { "sir" } }
            val hello = when (mood) {
                com.jithish.jarvis.core.Mood.Dawn, com.jithish.jarvis.core.Mood.Morning -> "Good morning"
                com.jithish.jarvis.core.Mood.Afternoon -> "Good afternoon"
                com.jithish.jarvis.core.Mood.Evening -> "Good evening"
                com.jithish.jarvis.core.Mood.Night -> "It's late"
            }
            add(if (name.isBlank()) "$hello." else "$hello, $name.")
            tel.nextEvent?.let { e ->
                val at = if (e.allDay) "today" else java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH)
                    .format(java.time.Instant.ofEpochMilli(e.startMillis).atZone(java.time.ZoneId.systemDefault()))
                add("Next: ${e.title.take(40)} · $at")
            }
            tel.weather?.let { add("${Math.round(it.tempC)}° and ${it.describe().lowercase()}${it.rainChance?.takeIf { r -> r >= 50 }?.let { r -> " · rain $r%" } ?: ""}") }
            if (mood == com.jithish.jarvis.core.Mood.Night) add("I'll keep my voice down.")
        }
    }
    var i by remember { mutableIntStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(lines) { while (true) { kotlinx.coroutines.delay(5200); i = (i + 1) % lines.size } }
    androidx.compose.animation.AnimatedContent(lines[i % lines.size], transitionSpec = {
        (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(500)) + androidx.compose.animation.slideInVertically { it / 3 }) togetherWith
            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(350))
    }, label = "idleTicker") { line ->
        Text(line, color = Color.White.copy(alpha = 0.6f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}
