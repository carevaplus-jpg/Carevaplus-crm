package com.jithish.jarvis.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.jithish.jarvis.JarvisApp
import com.jithish.jarvis.engine.Engine
import com.jithish.jarvis.engine.Phase
import com.jithish.jarvis.engine.UiEvent
import com.jithish.jarvis.engine.UiState
import androidx.compose.foundation.gestures.animateScrollBy
import com.jithish.jarvis.services.WakeService

class MainActivity : ComponentActivity() {
    private val engine: Engine get() = JarvisApp.engine
    private val listenRequest = mutableStateOf(0)
    private val workbenchRequest = mutableStateOf(0)
    private val upgradeRequest = mutableStateOf(0 to false)
    private val permissionRequest = mutableStateOf(0 to "")
    private val screenRequest = mutableStateOf<Pair<Int, Screen>>(0 to Screen.Home)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        handle(intent)
        if (savedInstanceState == null) window.decorView.viewTreeObserver.let { v -> v.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener { override fun onPreDraw(): Boolean { window.decorView.viewTreeObserver.removeOnPreDrawListener(this); android.util.Log.i("JarvisStart", "first picture ready ${android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()} ms after the process began"); return true } }) }
        setContent { JarvisTheme { JarvisRoot(engine, listenRequest.value, workbenchRequest.value, upgradeRequest.value, screenRequest.value, permissionRequest.value) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onStart() {
        super.onStart()
        engine.activityVisible = true
        // A microphone service may only start while the app is open, so (re)start it here.
        if (engine.settings.value.wakeEnabled && engine.hasMicPermission()) WakeService.start(this)
        // 0.7.0: the hand-movement watch can only start while JARVIS is open.
        engine.applyServices()
    }

    override fun onStop() {
        engine.activityVisible = false
        super.onStop()
    }

    private fun handle(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_UPDATE, false) == true) {
            intent.removeExtra(EXTRA_UPDATE)
            engine.updater.start(auto = false)
            upgradeRequest.value = (upgradeRequest.value.first + 1) to false
        }
        if (intent?.getBooleanExtra(EXTRA_UPGRADE_PREVIEW, false) == true) {
            intent.removeExtra(EXTRA_UPGRADE_PREVIEW)
            upgradeRequest.value = (upgradeRequest.value.first + 1) to true
        }
        if (intent?.getBooleanExtra(EXTRA_WORKBENCH, false) == true) {
            intent.removeExtra(EXTRA_WORKBENCH)
            workbenchRequest.value++
        }
        for ((extra, to) in listOf(EXTRA_STUDIO to Screen.Studio, EXTRA_MISSIONS to Screen.Missions, EXTRA_APPS to Screen.Apps, EXTRA_REPLIES to Screen.Replies, EXTRA_INTERPRET to Screen.Interpret)) if (intent?.getBooleanExtra(extra, false) == true) { intent.removeExtra(extra); screenRequest.value = (screenRequest.value.first + 1) to to }
        if (intent?.getBooleanExtra(EXTRA_EYES, false) == true) { intent.removeExtra(EXTRA_EYES); com.jithish.jarvis.services.ScreenDoor.open(this) }
        intent?.getStringExtra(EXTRA_PERMISSION)?.let { p -> intent.removeExtra(EXTRA_PERMISSION); permissionRequest.value = (permissionRequest.value.first + 1) to p }
        if (intent?.getBooleanExtra(EXTRA_LISTEN, false) == true || intent?.action == Intent.ACTION_ASSIST) {
            listenRequest.value++
        }
    }

    companion object { const val EXTRA_EYES = "eyes"; const val EXTRA_INTERPRET = "interpret"; const val EXTRA_LISTEN = "listen"; const val EXTRA_UPDATE = "update"; const val EXTRA_WORKBENCH = "workbench"; const val EXTRA_STUDIO = "studio"; const val EXTRA_MISSIONS = "missions"; const val EXTRA_UPGRADE_PREVIEW = "upgrade_preview"; const val EXTRA_APPS = "apps"; const val EXTRA_REPLIES = "replies"; const val EXTRA_PERMISSION = "permission" }
}

enum class Screen { Home, Chat, Settings, Memory, Vision, Hologram, Workbench, Studio, Missions, Tv, Apps, Know, CheckUp, Taught, Business, Replies, Interpret }

@Composable
fun JarvisRoot(engine: Engine, listenRequest: Int, workbenchRequest: Int = 0, upgradeRequest: Pair<Int, Boolean> = 0 to false, screenRequest: Pair<Int, Screen> = 0 to Screen.Home, permissionRequest: Pair<Int, String> = 0 to "") {
    val state by engine.state.collectAsState()
    var screen by rememberSaveable { mutableStateOf(Screen.Home) }
    val context = LocalContext.current

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) engine.talk() else engine.notice("JARVIS needs the microphone to hear you. You can allow it in Settings.")
    }
    val talk: () -> Unit = {
        if (engine.hasMicPermission()) engine.talk() else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
    LaunchedEffect(listenRequest) { if (listenRequest > 0) { screen = Screen.Home; talk() } }
    // 1.3.0: the upgrade chamber lies over whatever screen is open: the real update, its preview, or the new version waking.
    var upgrade by remember { mutableStateOf(UpgradeShown.None) }
    val arrival = remember { engine.takeArrival() }
    LaunchedEffect(Unit) { if (arrival != null && listenRequest == 0 && upgrade == UpgradeShown.None) { BootState.played = true; upgrade = UpgradeShown.Arrived } }
    LaunchedEffect(upgradeRequest) { if (upgradeRequest.first > 0) upgrade = if (upgradeRequest.second) UpgradeShown.Preview else UpgradeShown.Real }
    LaunchedEffect(listenRequest) { if (listenRequest > 0) upgrade = UpgradeShown.None }
    LaunchedEffect(screenRequest) { if (screenRequest.first > 0) screen = screenRequest.second }
    // 3.0.0: a permission JARVIS turned out to need for what was just asked. Only its own ones, whoever sent the intent.
    val needLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { got -> if (got.values.any { !it }) engine.notice("Without that I can't do it. You can allow it under Check-up.") }
    fun askFor(p: String) { if (p in setOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE, Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA, Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)) needLauncher.launch(if (p.endsWith("_CALENDAR")) arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR) else arrayOf(p)) }
    LaunchedEffect(permissionRequest) { if (permissionRequest.first > 0) askFor(permissionRequest.second) }
    LaunchedEffect(workbenchRequest) { if (workbenchRequest > 0) screen = Screen.Workbench }
    // 0.5.0: one tap on the home banner switches "Hey Jarvis" on, asking for the microphone if needed.
    val wakeMicLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { engine.settings.update { it.copy(wakeEnabled = true) }; WakeService.start(context) }
        else engine.notice("\"Hey Jarvis\" needs the microphone. You can allow it in Settings.")
    }
    val enableWake: () -> Unit = {
        if (engine.hasMicPermission()) { engine.settings.update { it.copy(wakeEnabled = true) }; WakeService.start(context) }
        else wakeMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    // Ask for notifications once on Android 13+, so the wake-word notice can show.
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    BackHandler(enabled = screen != Screen.Home) { screen = when (screen) { Screen.Memory -> Screen.Settings; Screen.Workbench -> Screen.Studio; else -> Screen.Home } }

    var visionQuestion by rememberSaveable { mutableStateOf("") }
    var visionAuto by remember { mutableStateOf(false) }
    val chatScroll = rememberScrollState()
    LaunchedEffect(Unit) {
        engine.events.collect { e ->
            when (e) {
                is UiEvent.OpenVision -> { visionQuestion = e.question; visionAuto = e.auto; screen = Screen.Vision }
                is UiEvent.Scroll -> chatScroll.animateScrollBy(if (e.down) 420f else -420f)
                is UiEvent.Upgrade -> upgrade = if (e.preview) UpgradeShown.Preview else UpgradeShown.Real
                UiEvent.Studio -> screen = Screen.Studio
                UiEvent.Missions -> screen = Screen.Missions
                is UiEvent.Permission -> askFor(e.name)
                UiEvent.Tv -> screen = Screen.Tv
                UiEvent.Apps -> screen = Screen.Apps
                UiEvent.Know -> screen = Screen.Know
                UiEvent.CheckUp -> screen = Screen.CheckUp
                UiEvent.Taught -> screen = Screen.Taught
                UiEvent.Business -> screen = Screen.Business
                UiEvent.Replies -> screen = Screen.Replies
                UiEvent.Interpret -> screen = Screen.Interpret
                UiEvent.Home -> screen = Screen.Home
                UiEvent.AirKeys -> engine.openAir()
                is UiEvent.Workbench -> screen = if (e.open) Screen.Workbench else Screen.Home
            }
        }
    }
    val settingsNow by engine.settings.flow.collectAsState()
    // Hands and eyes run only on the main screens, never on top of the camera screen.
    val sensesOn = (settingsNow.gestures || settingsNow.eyeControl) && screen in setOf(Screen.Home, Screen.Chat, Screen.Hologram, Screen.Workbench, Screen.Studio)

    val backdrop: @Composable (@Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) -> Unit = { inner ->
        // Full-screen pictures bring their own room.
        if (screen in setOf(Screen.Studio, Screen.Missions, Screen.Vision, Screen.Tv, Screen.Apps, Screen.Know, Screen.CheckUp, Screen.Taught, Screen.Business, Screen.Replies, Screen.Interpret) || (screen == Screen.Home && settingsNow.homeLook == "voice")) Box(Modifier.fillMaxSize().background(Color(0xFF020409)), content = inner)
        else HoloRoom(if (state.phase == Phase.Thinking) J.violet else J.cyan, content = inner)
    }
    backdrop {
        AnimatedContent(
            targetState = screen,
            transitionSpec = {
                (fadeIn(tween(320)) + scaleIn(tween(380), initialScale = 0.97f)) togetherWith
                    (fadeOut(tween(220)) + scaleOut(tween(260), targetScale = 1.02f))
            },
            label = "screen",
        ) { s ->
            when (s) {
                Screen.Home -> if (settingsNow.homeLook == "voice") {
                    VoiceHome(engine, state, onChat = { screen = Screen.Chat }, onSettings = { screen = Screen.Settings }, onStudio = { screen = Screen.Studio }, onMissions = { screen = Screen.Missions }, onLook = { visionQuestion = ""; visionAuto = false; screen = Screen.Vision })
                } else if (settingsNow.homeLook == "glass") {
                    GlassHome(engine, state, talk, onChat = { screen = Screen.Chat }, onSettings = { screen = Screen.Settings },
                        onVision = { visionQuestion = ""; visionAuto = false; screen = Screen.Vision }, onHologram = { screen = Screen.Hologram }, onEnableWake = enableWake)
                } else if (settingsNow.homeLook == "god") {
                    GodHome(engine, state, talk, onChat = { screen = Screen.Chat }, onSettings = { screen = Screen.Settings },
                        onVision = { visionQuestion = ""; visionAuto = false; screen = Screen.Vision }, onHologram = { screen = Screen.Hologram }, onEnableWake = enableWake)
                } else {
                    HomeScreen(engine, state, talk, onChat = { screen = Screen.Chat }, onSettings = { screen = Screen.Settings },
                        onVision = { visionQuestion = ""; visionAuto = false; screen = Screen.Vision }, onHologram = { screen = Screen.Hologram }, scroll = chatScroll)
                }
                Screen.Chat -> ChatScreen(engine, state, onBack = { screen = Screen.Home })
                Screen.Vision -> VisionScreen(engine, visionQuestion, visionAuto, onBack = { screen = Screen.Home })
                Screen.Hologram -> HologramMode(engine, state, onExit = { screen = Screen.Home }, talk = talk)
                Screen.Workbench -> Workbench(engine, state, onStudio = { engine.openStudio(true) }, onExit = { screen = Screen.Home })
                Screen.Studio -> StudioScreen(engine, state, onBench = { screen = Screen.Workbench }, onExit = { screen = Screen.Home })
                Screen.Missions -> MissionsScreen(engine, state, talk, onBack = { screen = Screen.Home })
                Screen.Settings -> SettingsScreen(engine, onBack = { screen = Screen.Home }, onMemory = { screen = Screen.Know })
                Screen.Tv -> TvScreen(engine, state, onBack = { screen = Screen.Home })
                Screen.Apps -> AppsScreen(engine, state, onBack = { screen = Screen.Home })
                Screen.Know -> KnowScreen(engine, state, onBack = { screen = Screen.Home })
                Screen.CheckUp -> CheckScreen(engine, state, onBack = { screen = Screen.Home }, onTv = { screen = Screen.Tv }, onSettings = { screen = Screen.Settings })
                Screen.Taught -> TaughtScreen(engine, state, onBack = { screen = Screen.Home })
                Screen.Business -> BusinessScreen(engine, state, onBack = { screen = Screen.Home })
                Screen.Replies -> RepliesScreen(engine, state, onBack = { screen = Screen.Home })
                Screen.Interpret -> InterpretScreen(engine, onBack = { screen = Screen.Home })
                Screen.Memory -> MemoryScreen(engine, onBack = { screen = Screen.Settings })
            }
        }
        val airUp by engine.airKeys.up.collectAsState()
        if (sensesOn && !airUp) SensesMirror(engine, settingsNow.gestures, settingsNow.eyeControl, settingsNow.showCameraMirror)
        // Start-up readout, once per launch, on the HUD look.
        var booting by remember { mutableStateOf(!BootState.played && settingsNow.homeLook in setOf("hud", "god")) }
        // 0.5.0: the Liquid Glass look opens with a face-scan style animation instead.
        var scanning by remember { mutableStateOf(!BootState.played && settingsNow.homeLook == "glass") }
        if (scanning) FaceScanIntro("Welcome back, ${settingsNow.addressAs.ifBlank { "sir" }}") { BootState.played = true; scanning = false }
        if (booting) {
            val tel = engine.telemetry.collectAsState().value
            BootSequence(
                listOf(
                    "VOICE INTERFACE" to "ONLINE",
                    "NEURAL VOICE" to (engine.voicePacks.choice()?.speaker?.label?.uppercase() ?: "PHONE VOICE"),
                    "CLOUD BRAIN" to (if (settingsNow.hasCloudKey) "READY" else "NO KEY"),
                    "PHONE BRAIN" to (if (settingsNow.offlineEnabled) "READY" else "OFF"),
                    "WAKE WORD" to (if (settingsNow.wakeEnabled) "ARMED" else "OFF"),
                    "HANDS AND EYES" to (if (settingsNow.gestures || settingsNow.eyeControl) "ON" else "OFF"),
                    "POWER" to (tel.batteryPct?.let { "$it%" } ?: "--"),
                    "ALL SYSTEMS" to "GO",
                ),
            ) { BootState.played = true; booting = false }
        }
        val upd by engine.updater.state.collectAsState()
        val working = upd.stage in setOf(com.jithish.jarvis.core.UpgradeStage.Download, com.jithish.jarvis.core.UpgradeStage.Verify, com.jithish.jarvis.core.UpgradeStage.Install, com.jithish.jarvis.core.UpgradeStage.Tap)
        if (working && upgrade == UpgradeShown.None && screen != Screen.Settings) {
            Box(Modifier.fillMaxSize().safeDrawingPadding().padding(top = 58.dp), contentAlignment = Alignment.TopCenter) {
                UpgradeChip(engine.updater.view(upd)) { upgrade = UpgradeShown.Real }
            }
        }
        AnimatedVisibility(upgrade != UpgradeShown.None, enter = fadeIn(tween(350)) + scaleIn(tween(450), initialScale = 1.06f), exit = fadeOut(tween(260)) + scaleOut(tween(300), targetScale = 1.04f)) {
            // Keeps drawing the same thing while it fades out.
            var last by remember { mutableStateOf(upgrade) }
            if (upgrade != UpgradeShown.None) last = upgrade
            UpgradeScreen(engine, last, arrival, onClose = { upgrade = UpgradeShown.None })
        }
        if (state.sense.isNotBlank()) {
            Box(Modifier.fillMaxSize().safeDrawingPadding().padding(top = 64.dp), contentAlignment = Alignment.TopCenter) {
                Pill(state.sense) {}
            }
        }
    }
}

enum class UpgradeShown { None, Real, Preview, Arrived }

/** 1.3.0: the upgrade chamber with JARVIS behind it: the live update, a preview, or the new version waking. */
@Composable
fun UpgradeScreen(engine: Engine, shown: UpgradeShown, arrival: Engine.Arrival?, onClose: () -> Unit) {
    val u by engine.updater.state.collectAsState()
    var run by remember { mutableStateOf(0) }
    var ms by remember(shown, run) { mutableStateOf(0L) }
    if (shown == UpgradeShown.Preview) LaunchedEffect(run) {
        var t0 = 0L
        while (ms < com.jithish.jarvis.core.UpgradeShow.PREVIEW_MS) androidx.compose.runtime.withFrameMillis { if (t0 == 0L) t0 = it; ms = it - t0 }
    }
    val view = when (shown) {
        UpgradeShown.Preview -> com.jithish.jarvis.core.UpgradeShow.preview(ms, engine.updater.installedName)
        UpgradeShown.Arrived -> com.jithish.jarvis.core.UpgradeView(com.jithish.jarvis.core.UpgradeStage.Online, 1f, arrival?.from.orEmpty(), arrival?.to ?: engine.updater.installedName)
        else -> engine.updater.view(u)
    }
    val stage = view.stage
    // The screen stays on while the update works, and each step has its sound.
    val androidView = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(Unit) { androidView.keepScreenOn = true; onDispose { androidView.keepScreenOn = false } }
    LaunchedEffect(stage) {
        when (stage) {
            com.jithish.jarvis.core.UpgradeStage.Online -> {
                kotlinx.coroutines.delay(520); engine.upgradeCue(com.jithish.jarvis.engine.Sounds.Cue.Online)
                if (shown == UpgradeShown.Arrived) { kotlinx.coroutines.delay(1100); engine.sayArrival(view.to) }
            }
            com.jithish.jarvis.core.UpgradeStage.Failed -> engine.upgradeCue(com.jithish.jarvis.engine.Sounds.Cue.Error)
            com.jithish.jarvis.core.UpgradeStage.Idle, com.jithish.jarvis.core.UpgradeStage.Current -> {}
            else -> engine.upgradeCue(com.jithish.jarvis.engine.Sounds.Cue.Step)
        }
    }
    val action = when {
        stage == com.jithish.jarvis.core.UpgradeStage.Online -> if (shown == UpgradeShown.Preview) "Play again" else "Continue"
        shown == UpgradeShown.Preview || u.busy -> null
        u.failed -> "Try again"
        u.confirm != null || u.ready -> "Install now"
        else -> "Check for updates"
    }
    BackHandler { onClose() }
    // Nothing under the chamber can be tapped by accident.
    Box(Modifier.fillMaxSize().background(Color(0xFF020409)).plainClick {}) {
        UpgradeChamber(
            view, com.jithish.jarvis.core.WhatsNew.lines, action,
            onAction = {
                when {
                    stage == com.jithish.jarvis.core.UpgradeStage.Online && shown == UpgradeShown.Preview -> run++
                    stage == com.jithish.jarvis.core.UpgradeStage.Online -> onClose()
                    else -> engine.updater.act()
                }
            },
            onClose = onClose, inset = Modifier.safeDrawingPadding(),
            second = if (stage == com.jithish.jarvis.core.UpgradeStage.Online && shown == UpgradeShown.Preview) "Close" else null, onSecond = onClose,
        )
    }
}

/** The full-screen hologram, with a pyramid mode for a plastic hologram pyramid on the phone. */
@Composable
fun HologramMode(engine: Engine, state: UiState, onExit: () -> Unit, talk: () -> Unit) {
    var pyramid by rememberSaveable { mutableStateOf(false) }
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    Box(Modifier.fillMaxSize().plainClick { if (state.phase == Phase.Idle) talk() else engine.stopAll() }) {
        HologramScreen(state.phase, state.level, pyramid, if (pyramid) "" else state.reply.takeLast(160))
        Row(Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(if (pyramid) "Single view" else "Pyramid view") { pyramid = !pyramid }
            Pill("Close") { onExit() }
        }
    }
}

@Composable
fun HomeScreen(
    engine: Engine, state: UiState, talk: () -> Unit, onChat: () -> Unit, onSettings: () -> Unit,
    onVision: () -> Unit = {}, onHologram: () -> Unit = {}, scroll: androidx.compose.foundation.ScrollState = rememberScrollState(),
) {
    val settings by engine.settings.flow.collectAsState()
    var typed by rememberSaveable { mutableStateOf("") }

    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 20.dp)) {
        // Top bar
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("J A R V I S", color = J.text, fontWeight = FontWeight.Medium, fontSize = 15.sp, letterSpacing = 3.sp)
            Spacer(Modifier.weight(1f))
            Pill(if (settings.listenLanguage == "ta-IN") "தமிழ்" else "EN") { engine.toggleListenLanguage() }
            Spacer(Modifier.width(8.dp))
            RoundButton(JIcons.Chat, "Conversation", onChat)
            Spacer(Modifier.width(8.dp))
            RoundButton(Icons.Filled.Settings, "Settings", onSettings)
        }

        // Status line
        val status = when {
            state.status.isNotBlank() -> state.status
            state.phase == Phase.Idle && settings.wakeEnabled -> "Say \"Hey Jarvis\" or tap the orb"
            state.phase == Phase.Idle -> "Tap the orb to talk"
            else -> ""
        }
        AnimatedContent(status, transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(200)) }, label = "status") { st ->
            Text(st.uppercase(), style = MaterialTheme.typography.labelSmall, color = J.text2,
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp), textAlign = TextAlign.Center)
        }

        // Orb
        Box(Modifier.fillMaxWidth().weight(1f, fill = true), contentAlignment = Alignment.Center) {
            val orbClick = Modifier.semantics { contentDescription = "JARVIS orb" }.plainClick { if (state.phase == Phase.Idle) talk() else engine.stopAll() }
            // 0.4.0: the core moves with JARVIS's real voice as well as yours.
            val voice by engine.voiceLevel.collectAsState()
            val lvl = maxOf(state.level, voice)
            when (settings.homeLook) {
                "orb" -> Orb(state.phase, lvl, orbClick, size = 290.dp)
                "hologram" -> HoloCore(state.phase, lvl, orbClick, size = 320.dp)
                else -> {
                    val tel by engine.telemetry.collectAsState()
                    HudHome(state.phase, lvl, tel, orbClick, coreSize = 300.dp)
                }
            }
        }

        // Captions
        Column(Modifier.fillMaxWidth().height(170.dp).verticalScroll(scroll), horizontalAlignment = Alignment.CenterHorizontally) {
            if (state.heard.isNotBlank()) {
                Text("\u201C${state.heard}\u201D", color = J.text2, fontStyle = FontStyle.Italic, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(10.dp))
            }
            AnimatedContent(state.reply.isNotBlank(), label = "reply") { has ->
                if (has) Text(state.reply, color = J.text, textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmall)
                else if (!settings.hasCloudKey) Text("Add a free Groq key in Settings to give me my cloud brain.", color = J.text2, textAlign = TextAlign.Center)
            }
        }

        // Notice
        AnimatedVisibility(state.notice != null, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).glass(RoundedCornerShape(18.dp)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(state.notice.orEmpty(), color = J.text, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Icon(Icons.Filled.Close, "Dismiss", tint = J.text2, modifier = Modifier.size(20.dp).plainClick { engine.dismissNotice() })
            }
        }

        // Camera and hologram, next to the input so the top bar fits narrow phones.
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(JIcons.Eye, "Camera vision", onVision)
            Spacer(Modifier.width(8.dp))
            Text("Look", color = J.text3, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text("Hologram", color = J.text3, fontSize = 12.sp)
            Spacer(Modifier.width(8.dp))
            RoundButton(JIcons.Cube, "Hologram", onHologram)
        }

        // Input
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp).glass(RoundedCornerShape(30.dp), strong = true).padding(start = 6.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            TextField(
                typed, { typed = it }, Modifier.weight(1f),
                placeholder = { Text("Ask JARVIS anything", color = J.text3) },
                singleLine = false, maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (typed.isNotBlank()) { engine.submitTyped(typed); typed = "" } }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    focusedTextColor = J.text, unfocusedTextColor = J.text, cursorColor = J.cyan,
                ),
            )
            val busy = state.phase != Phase.Idle
            val icon = when {
                typed.isNotBlank() -> Icons.AutoMirrored.Filled.Send
                busy -> JIcons.Stop
                else -> JIcons.Mic
            }
            Box(Modifier.size(46.dp).clip(CircleShape).background(if (typed.isNotBlank() || !busy) J.cyan else J.pink).plainClick {
                when {
                    typed.isNotBlank() -> { engine.submitTyped(typed); typed = "" }
                    busy -> engine.stopAll()
                    else -> talk()
                }
            }, contentAlignment = Alignment.Center) {
                val what = when { typed.isNotBlank() -> "Send"; busy -> "Stop"; else -> "Talk" }
                Icon(icon, what, tint = Color(0xFF00131C), modifier = Modifier.size(22.dp))
            }
        }
    }

    // Confirmation card for calls, messages and risky taps.
    state.confirm?.let { c -> ConfirmOverlay(c.title, c.detail, c.yesLabel, onYes = { engine.answerConfirm(true) }, onNo = { engine.answerConfirm(false) }) }
}

@Composable
fun ConfirmOverlay(title: String, detail: String, yes: String, onYes: () -> Unit, onNo: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color(0xB3020409)).plainClick {}, contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.fillMaxWidth().safeDrawingPadding().padding(16.dp).glass(RoundedCornerShape(26.dp), strong = true).padding(22.dp)) {
            Text("YOUR WORD FIRST", color = J.cyan, fontSize = 11.sp, letterSpacing = 3.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(title, color = J.text, style = MaterialTheme.typography.headlineSmall)
            if (detail.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(detail, color = J.text2, style = MaterialTheme.typography.bodyLarge)
            }
            Spacer(Modifier.height(6.dp))
            Text("You can also say yes or no.", color = J.text3, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BigButton("No", Modifier.weight(1f), filled = false, onClick = onNo)
                BigButton(yes, Modifier.weight(1f), filled = true, onClick = onYes)
            }
        }
    }
}

/** 2.0.0: missions and daily routines, joined to the engine. */
@Composable
fun MissionsScreen(engine: Engine, state: UiState, talk: () -> Unit, onBack: () -> Unit) {
    val list by engine.missions.list.collectAsState(); val s by engine.settings.flow.collectAsState(); val context = LocalContext.current
    val routines = remember(s.dailyRoutines) { com.jithish.jarvis.engine.RoutineAlarms.list() }
    var asking by remember { mutableStateOf(0) }
    fun listen(kind: Int, then: (String) -> Unit) { if (!engine.hasMicPermission()) { talk(); return }; asking = kind; engine.listenForText { h -> asking = 0; then(h) } }
    Box(Modifier.fillMaxSize()) {
        MissionDeck(list, routines, Modifier.safeDrawingPadding().imePadding(), onBack,
            onStart = { listen(1) { h -> engine.submitTyped("mission: $h") } }, onExample = { engine.submitTyped("mission: $it") }, onStop = { engine.missions.stop() }, onForget = { engine.missions.forget(it) },
            onRoutine = { id, on -> com.jithish.jarvis.engine.RoutineAlarms.set(context, id, on) }, onRemoveRoutine = { com.jithish.jarvis.engine.RoutineAlarms.remove(context, it) },
            onAddRoutine = { listen(2) { h -> if (com.jithish.jarvis.core.DailyRoutines.parse(h, 1) != null) engine.submitTyped(h) else engine.notice("Say when and what, like \"every day at 8, tell me the weather\".") } },
            laters = remember(s.laters) { com.jithish.jarvis.engine.LaterAlarms.list().map { Triple(it.id, com.jithish.jarvis.core.Reminders.spoken(java.time.Instant.ofEpochMilli(it.at).atZone(java.time.ZoneId.systemDefault()), java.time.ZonedDateTime.now()).replaceFirstChar { c -> c.uppercase() }, it.ask.replaceFirstChar { c -> c.uppercase() }) } },
            onRemoveLater = { com.jithish.jarvis.engine.LaterAlarms.remove(context, it) })
        val line = if (state.phase == Phase.Listening && asking > 0) state.heard.ifBlank { if (asking == 1) "Tell me the job" else "Say when and what, like every day at 8, tell me the weather" } else state.notice
        if (line != null) Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), contentAlignment = Alignment.BottomCenter) {
            Row(Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp), strong = true).plainClick { engine.dismissNotice() }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.phase == Phase.Listening) { HoloRing(state.level, J.violet, 34.dp, spinning = true); Spacer(Modifier.width(12.dp)) }
                Text(line, color = J.text, fontSize = 15.sp)
            }
        }
        state.confirm?.let { c -> ConfirmOverlay(c.title, c.detail, c.yesLabel, onYes = { engine.answerConfirm(true) }, onNo = { engine.answerConfirm(false) }) }
    }
}

@Composable
fun BigButton(label: String, modifier: Modifier = Modifier, filled: Boolean = true, color: Color = J.cyan, onClick: () -> Unit) = HoloButton(label, modifier, color, filled, onClick = onClick)

@Composable
fun Pill(label: String, onClick: () -> Unit) {
    Box(Modifier.springClick(onClick).glass(RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 9.dp)) {
        Text(label, color = J.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun RoundButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(Modifier.size(42.dp).springClick(onClick).glass(CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, description, tint = J.text, modifier = Modifier.size(20.dp))
    }
}
