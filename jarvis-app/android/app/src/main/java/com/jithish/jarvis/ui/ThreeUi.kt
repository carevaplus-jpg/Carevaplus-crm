package com.jithish.jarvis.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.jithish.jarvis.core.Apps
import com.jithish.jarvis.core.Insight
import com.jithish.jarvis.core.LifeMemory
import com.jithish.jarvis.core.TvOrder
import com.jithish.jarvis.core.Way
import com.jithish.jarvis.engine.AppDock
import com.jithish.jarvis.engine.Engine
import com.jithish.jarvis.engine.Phase
import com.jithish.jarvis.engine.UiEvent
import com.jithish.jarvis.engine.UiState
import kotlinx.coroutines.launch

/** 3.0.0: the new pages, joined to the engine. */
@Composable
internal fun Page(engine: Engine, state: UiState, content: @Composable (Modifier) -> Unit) = Box(Modifier.fillMaxSize()) {
    content(Modifier.safeDrawingPadding().imePadding())
    // 3.1.0: what JARVIS says while a page is open can be read there too.
    val before = remember { if (state.phase == Phase.Idle) state.reply else "" }; var words by remember { mutableStateOf("") }
    LaunchedEffect(state.reply) { if (state.reply.isNotBlank() && state.reply != before) { words = state.reply; kotlinx.coroutines.delay(5000L + state.reply.length * 70L) }; words = "" }
    androidx.compose.animation.AnimatedVisibility(words.isNotBlank() && state.confirm == null, Modifier.align(androidx.compose.ui.Alignment.BottomCenter).safeDrawingPadding().padding(14.dp), enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically { it / 2 }, exit = androidx.compose.animation.fadeOut()) {
        Box(Modifier.background(Color(0xF7081420), RoundedCornerShape(22.dp))) { ThreePanel(strong = true) { androidx.compose.material3.Text(words.ifBlank { state.reply }, color = J.text, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 8, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().plainClick { words = "" }) } }
    }
    state.confirm?.let { c -> ConfirmOverlay(c.title, c.detail, c.yesLabel, onYes = { engine.answerConfirm(true) }, onNo = { engine.answerConfirm(false) }) }
}

@Composable
fun TvScreen(engine: Engine, state: UiState, onBack: () -> Unit) {
    val s by engine.settings.flow.collectAsState(); val v by engine.tv.view.collectAsState()
    var said by remember { mutableStateOf("") }; val context = LocalContext.current
    Page(engine, state) { inset ->
        TvDeck(
            TvFace(s.tvName, s.tvAddress.isNotBlank(), s.tvGtvPin.isNotBlank(), v.line, v.busy, v.waitingCode, v.choices, v.checks, v.checking, s.tvAddress, said, v.trail, s.appKeys[com.jithish.jarvis.engine.TvRoom.YOUTUBE].orEmpty(), v.key),
            TvActs(
                find = { engine.go { engine.tv.setUp() } }, test = { engine.go { engine.tv.test() } },
                pair = { engine.go { if (engine.tv.pair() == null) engine.tv.setUp() } }, code = { c -> engine.go { engine.tv.code(c) } },
                choose = { h -> engine.go { engine.tv.setUp(h) } }, press = { o: TvOrder -> engine.go { said = "…"; said = engine.tv.order(o) } },
                address = { at -> engine.go { engine.tv.setUp(at) } }, forget = { engine.tv.forget(); said = "" }, key = { k -> engine.go { engine.tv.youtubeKey(k) } }, page = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
            ), inset, onBack,
        ) {
            // 3.7.0: the command centre on the TV.
            val w by engine.wall.view.collectAsState()
            WallPanel(
                WallPanelFace(w.on, w.linked, w.tv, w.paired, w.line, w.busy, s.wallNames, s.wallTalk, s.wallTrust),
                WallPanelActs(
                    pair = { c -> engine.go { engine.wall.pair(c) } }, show = { engine.submitTyped("Put yourself on the TV") }, off = { engine.wall.stop() }, forget = { engine.wall.forget() },
                    names = { on -> engine.settings.update { it.copy(wallNames = on) } }, talk = { on -> engine.settings.update { it.copy(wallTalk = on) } }, trust = { on -> engine.settings.update { it.copy(wallTrust = on) } },
                ),
            )
        }
    }
}

@Composable
fun AppsScreen(engine: Engine, state: UiState, onBack: () -> Unit) {
    val context = LocalContext.current; val s by engine.settings.flow.collectAsState(); val v by engine.apps.view.collectAsState(); val dock = engine.apps
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val plan by dock.planFace.collectAsState()
    val askCalendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++; dock.check("calendar") }
    fun allow() { if (dock.calendarAllowed()) dock.check("calendar") else askCalendar.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)) }
    val faces = remember(tick, s, v, plan) {
        Apps.all.map { c ->
            val st = v[c.id]; val way = dock.desk.way(c.id); val app = Way.APP in c.ways && dock.installed(c)
            val how = when (way) { Way.PHONE -> "This phone's calendar"; Way.PLAN -> "Using your ChatGPT plan · ${s.planName}"; Way.KEY -> "Connected with your key"; Way.SIGN_IN -> "Signed in"; Way.APP -> "Through the ${c.name} app, on your screen"; Way.HAND -> if (c.id == "figma") "I can open Figma for you" else "I open it with your words ready; you press send"; null -> if (Way.APP in c.ways || Way.HAND in c.ways) "The ${c.name} app isn't on this phone" else "" }
            val screenOff = way == Way.APP && com.jithish.jarvis.services.JarvisAccessibility.instance == null
            AppFace(
                c.id, c.name, c.can, ok = st?.check?.ok ?: if (screenOff) false else null, line = if (st?.busy == true) st.note else if (screenOff) "Needs Screen access: I work in the ${c.name} app itself" else st?.check?.line ?: (if (way == null && Way.APP in c.ways && Way.KEY !in c.ways && !app) "The ${c.name} app isn't on this phone yet" else ""), busy = st?.busy == true, how = if (way == null) "" else how,
                steps = c.steps, cost = c.cost, honest = c.honest, page = c.page,
                boxes = when { c.id == "canva" -> listOf("Client ID" to s.appKeys["canva"].orEmpty(), "Client secret" to s.appKeys["canva_secret"].orEmpty()); Way.KEY in c.ways -> listOf(c.keyName to dock.key(c.id)); else -> emptyList() },
                signIn = c.id == "canva" && way != Way.SIGN_IN && s.appKeys["canva"].orEmpty().isNotBlank() && s.appKeys["canva_secret"].orEmpty().isNotBlank(), allow = Way.PHONE in c.ways && !dock.calendarAllowed(), on = c.id !in s.appsOff,
                removable = way == Way.KEY || way == Way.SIGN_IN || way == Way.PLAN, tools = if (way == null) emptyList() else dock.desk.tools(c.id).map { it.name.replace('_', ' ') },
                uses = c.uses, keySteps = c.keySteps, out = if (way == Way.PLAN || way == Way.SIGN_IN) "Sign out" else "Remove",
                start = when { way == Way.PHONE || way == Way.PLAN || way == Way.SIGN_IN -> ""; c.id == "chatgpt" || c.id == "elevenlabs" || c.id == "calendar" -> c.start; c.id == "figma" -> if (way == Way.KEY) "" else c.start; (Way.APP in c.ways || Way.HAND in c.ways) && !app && !dock.installed(c) -> "Get the ${c.name} app"; way == Way.KEY -> ""; else -> c.start },
                plan = if (way != Way.PLAN) null else PlanUse(s.planModel, plan.models.map { it.slug to it.name }, plan.week.at(System.currentTimeMillis()).asks, s.planCap, s.planUnasked, plan.welcome),
            )
        } + dock.extras().map { e ->
            val st = v[e.id]; val t = dock.tools(e.id)
            AppFace(e.id, e.name, "A service you added.", st?.check?.ok ?: if (t.isEmpty()) false else null, if (st?.busy == true) st.note else st?.check?.line.orEmpty(), st?.busy == true, if (t.isEmpty()) "" else "Connected", boxes = listOf("Key" to dock.key(e.id)), signIn = dock.key(e.id).isBlank(), on = e.id !in s.appsOff, removable = true, tools = t.map { it.name.replace('_', ' ') })
        }
    }
    Page(engine, state) { inset ->
        AppsDeck(faces, v[AppDock.ADD]?.check?.line.orEmpty(), AppActs(
            box = { id, i, value -> dock.setKey(if (i == 1) "${id}_secret" else id, value) },
            check = { id -> if (id == "calendar") allow() else { if (dock.desk.way(id) == Way.APP && com.jithish.jarvis.services.JarvisAccessibility.instance == null) engine.needs("screen"); dock.check(id) } },
            signIn = { dock.signIn(it) }, allow = ::allow, page = { context.open(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }, switch = { id, on -> dock.switch(id, on) }, remove = { dock.remove(it) }, add = { n, at, k -> dock.add(n, at, k) },
            start = { id -> when (id) {
                "calendar" -> allow(); "chatgpt" -> dock.signInPlan(); "elevenlabs" -> dock.signIn(id); "figma" -> context.open(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.figma.com/settings")))
                else -> { val c = Apps.byId(id)!!; if (!dock.installed(c)) context.open(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${c.packages.first()}")))
                    else if (id == "claude") engine.go { dock.hand(c, "Say hello, and tell me one thing you're good at.", "") }
                    else if (com.jithish.jarvis.services.JarvisAccessibility.instance == null) engine.needs("screen")
                    else if (id == "gemini") engine.submitTyped("Ask Gemini for one good thing about today") else engine.go { dock.hand(c, "", "") } }
            } },
            model = dock::planPick, cap = { n -> engine.settings.update { it.copy(planCap = n) } }, unasked = { on -> engine.settings.update { it.copy(planUnasked = on) } }, seen = dock::planSeen,
        ), inset, onBack = onBack)
    }
}

@Composable
fun KnowScreen(engine: Engine, state: UiState, onBack: () -> Unit) {
    val version by engine.memoryVersion.collectAsState(); val s by engine.settings.flow.collectAsState()
    var asking by remember { mutableStateOf(false) }
    val face = remember(version, s.ownerName, s.learn, s.learnFromTalks) {
        KnowFace(s.ownerName, (if (s.ownerName.isBlank()) emptyList() else listOf(com.jithish.jarvis.core.Fact(-1, "Your name: ${s.ownerName}", 0, "about"))) + engine.memory.all, engine.life.people.sortedByDescending { it.mentions }, Insight.of(engine.memory, engine.life, java.time.ZonedDateTime.now()), engine.life.data.episodes.size, s.learn, s.learnFromTalks,
            engine.life.habits().map { it.key to "${it.label} around ${LifeMemory.hourWords(it.hour)}${if (it.weekdaysOnly) " on weekdays" else ""}" })
    }
    val hearing = if (asking && state.phase == Phase.Listening) state.heard.ifBlank { "I'm listening…" } else null
    Page(engine, state) { inset ->
        KnowDeck(face.copy(listening = hearing), KnowActs(
            edit = { id, t -> if (id == -1L) engine.settings.update { it.copy(ownerName = t.removePrefix("Your name:").trim().take(40)) } else engine.editFact(id, t) }, right = { engine.confirmFact(it) },
            forget = { id -> if (id == -1L) engine.settings.update { it.copy(ownerName = "") } else engine.forgetFact(id) }, person = { engine.forgetPerson(it) },
            tell = { if (engine.hasMicPermission()) { asking = true; engine.listenForText { h -> asking = false; engine.tellAboutMe(h) } } else engine.needs(Manifest.permission.RECORD_AUDIO) }, add = { engine.tellAboutMe(it) },
            learn = { on -> engine.settings.update { it.copy(learn = on) } }, talks = { on -> engine.settings.update { it.copy(learnFromTalks = on) } }, routine = { engine.muteRoutine(it) }, chats = { engine.forgetConversations() }, all = { engine.forgetEverything() },
        ), inset, onBack)
    }
}

@Composable
fun CheckScreen(engine: Engine, state: UiState, onBack: () -> Unit, onTv: () -> Unit, onSettings: () -> Unit, onDesk: () -> Unit = {}) {
    val context = LocalContext.current; val s by engine.settings.flow.collectAsState(); val scope = rememberCoroutineScope()
    val did by engine.proofs.view.collectAsState()
    var tick by remember { mutableIntStateOf(0) }; var brain by remember { mutableStateOf("") }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { got -> tick++
        // Android stops asking after two no's; then only its own page can turn it on.
        if (got.isNotEmpty() && got.values.none { it }) context.open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) }
    val list = remember(tick, s) { engine.checkUp().map { CheckFace(it.name, it.ok, it.line, it.fix, it.must) } }
    val pkg = Uri.parse("package:${context.packageName}")
    Page(engine, state) { inset ->
        CheckDeck(list, s.askPay, s.askErase, s.askReach, brain, inset, onBack, onFix = { f ->
            when (f) {
                "screen" -> com.jithish.jarvis.services.ScreenDoor.open(context); "notifications" -> context.open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); "overlay" -> context.open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg))
                "battery" -> context.open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)); "write" -> context.open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkg)); "brain" -> onSettings(); "tv" -> onTv(); "desk" -> onDesk()
                "calendar" -> ask.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)); else -> ask.launch(arrayOf(f))
            }
        }, onAsk = { w, on -> engine.settings.update { when (w) { "pay" -> it.copy(askPay = on); "erase" -> it.copy(askErase = on); else -> it.copy(askReach = on) } } },
            onBrain = { scope.launch { brain = "Asking…"; brain = engine.testBrain() } }, onAppInfo = { context.open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)) }, did = did)
    }
}

/** The four doors above the dock. */
@Composable
internal fun homeDoors(engine: Engine): List<DockItem> {
    val s by engine.settings.flow.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val wrong = remember(tick, s) { engine.checkUp().count { it.must && !it.ok } }
    val calls by engine.desk.notes.collectAsState(); val at by engine.desk.rules.collectAsState(); val fresh = calls.count { !it.seen }
    // 3.7.0: the front desk takes the place of "You" once it's in use; "You" stays under Settings.
    if (at.on || fresh > 0) return listOf(DockItem("TV", JIcons.Tv, "Your TV") { engine.show(UiEvent.Tv) }, DockItem(if (fresh > 0) "$fresh new" else "Callers", JIcons.Chat, "Front desk") { engine.show(UiEvent.Desk) }, DockItem("Apps", JIcons.Link, "Connections") { engine.show(UiEvent.Apps) }, DockItem(if (wrong == 0) "Check-up" else "$wrong to fix", JIcons.Pulse, "Check-up") { engine.show(UiEvent.CheckUp) })
    return listOf(DockItem("TV", JIcons.Tv, "Your TV") { engine.show(UiEvent.Tv) }, DockItem("Apps", JIcons.Link, "Connections") { engine.show(UiEvent.Apps) }, DockItem("You", JIcons.You, "What I know about you") { engine.show(UiEvent.Know) }, DockItem(if (wrong == 0) "Check-up" else "$wrong to fix", JIcons.Pulse, "Check-up") { engine.show(UiEvent.CheckUp) })
}
