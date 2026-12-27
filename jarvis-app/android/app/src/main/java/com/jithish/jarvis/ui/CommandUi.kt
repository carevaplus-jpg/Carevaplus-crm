package com.jithish.jarvis.ui

import android.os.PowerManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithish.jarvis.core.BizSite
import com.jithish.jarvis.core.DailyRoutines
import com.jithish.jarvis.core.Mission
import com.jithish.jarvis.core.MissionTalk
import com.jithish.jarvis.core.Reminders
import com.jithish.jarvis.core.TvOrder
import com.jithish.jarvis.engine.Engine
import com.jithish.jarvis.engine.LaterAlarms
import com.jithish.jarvis.engine.Phase
import com.jithish.jarvis.engine.RoutineAlarms
import com.jithish.jarvis.engine.Shelf
import com.jithish.jarvis.engine.UiState
import kotlinx.coroutines.delay

/** 3.6.0: the command centre, joined to the engine: the jobs, the brains, the TV, the business and what comes at its own time. */
@Composable
fun CommandScreen(engine: Engine, state: UiState, talk: () -> Unit, onTv: () -> Unit, onBusiness: () -> Unit, onDesk: () -> Unit = {}, onBack: () -> Unit) {
    val list by engine.missions.list.collectAsState(); val s by engine.settings.flow.collectAsState(); val context = LocalContext.current
    val tv by engine.tv.view.collectAsState(); val learner = engine.learner; val biz by learner.biz.collectAsState(); val version by learner.version.collectAsState()
    val callers by engine.desk.notes.collectAsState(); val deskRules by engine.desk.rules.collectAsState(); val onCall by engine.desk.live.collectAsState()
    val running = list.any { it.running }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }; var lanes by remember { mutableStateOf(engine.lanes()) }
    // The bars grow twice a second while something is at work; otherwise a look now and then is enough.
    LaunchedEffect(running, list) { while (true) { now = System.currentTimeMillis(); lanes = engine.lanes(); delay(if (running) 500 else 15_000) } }
    LaunchedEffect(Unit) { learner.ready().forEach { learner.refresh(it) } }
    val saving = remember { context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true }
    var asking by remember { mutableStateOf("") }; var said by remember { mutableStateOf("") }
    fun listen(ask: String, then: (String) -> Unit) { if (!engine.hasMicPermission()) { talk(); return }; asking = ask; engine.listenForText { h -> asking = ""; then(h) } }
    fun take(h: String) = engine.submitTyped(if (MissionTalk.start(h) != null || MissionTalk.parse(h, list) != null) h else "mission: $h")
    val shops = remember(biz, version) { val on = learner.ready(); BizSite.all.map { b -> val x = biz[b.id]; CommandBiz(b.id, b.name, b.id in on, x?.busy == true, x?.now.orEmpty(), if (x?.bad == true) x.line else "") } }
    val laters = remember(s.laters) { LaterAlarms.list().map { Triple(it.id, Reminders.spoken(java.time.Instant.ofEpochMilli(it.at).atZone(java.time.ZoneId.systemDefault()), java.time.ZonedDateTime.now()).replaceFirstChar { c -> c.uppercase() }, it.ask.replaceFirstChar { c -> c.uppercase() }) } }
    val routines = remember(s.dailyRoutines) { RoutineAlarms.list() }
    fun saved(m: Mission) = Shelf.Saved(android.net.Uri.parse(m.fileUri), m.file, "application/pdf", 0)
    Box(Modifier.fillMaxSize()) {
        CommandDeck(
            CommandFace(list, lanes, now, CommandTv(s.tvAddress.isNotBlank(), s.tvName, said.ifBlank { tv.line }, tv.busy), shops, routines, laters, saving, CommandDesk(deskRules.on, if (deskRules.on || callers.isNotEmpty()) com.jithish.jarvis.core.DeskBook.counts(callers, now) else emptyList(), onCall != null)),
            CommandActs(
                back = onBack, tell = { listen("Tell me the job") { take(it) } }, example = { take(it) },
                pause = { engine.missions.pause(it) }, resume = { engine.missions.resume(it) }, stop = { engine.missions.stop(it) }, change = { id, t -> engine.missions.change(id, t) }, sayChange = { id -> listen("What should change?") { engine.missions.change(id, it) } },
                screen = { id, part, ok -> engine.missions.screen(id, part, ok) }, forget = { engine.missions.forget(it) }, open = { Shelf.open(context, saved(it)) }, share = { Shelf.share(context, saved(it)) },
                tv = { o -> engine.go { said = "\u2026"; said = engine.tv.order(when (o) { "up", "down" -> TvOrder("volume", o); else -> TvOrder(o) }) } }, tvPage = onTv, bizPage = onBusiness, deskPage = onDesk,
                routine = { id, on -> RoutineAlarms.set(context, id, on) }, removeRoutine = { RoutineAlarms.remove(context, it) },
                addRoutine = { listen("Say when and what, like every day at 8, tell me the weather") { h -> if (DailyRoutines.parse(h, 1) != null) engine.submitTyped(h) else engine.notice("Say when and what, like \"every day at 8, tell me the weather\".") } },
                removeLater = { LaterAlarms.remove(context, it) },
            ), Modifier.safeDrawingPadding().imePadding(),
        )
        val line = if (state.phase == Phase.Listening && asking.isNotBlank()) state.heard.ifBlank { asking } else state.notice
        if (line != null) Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), contentAlignment = Alignment.BottomCenter) {
            Row(Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp), strong = true).plainClick { engine.dismissNotice() }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.phase == Phase.Listening) { HoloRing(engine.loudness(state), J.cyan, 34.dp, spinning = true); Spacer(Modifier.width(12.dp)) }
                Text(line, color = J.text, fontSize = 15.sp)
            }
        }
        state.confirm?.let { c -> ConfirmOverlay(c.title, c.detail, c.yesLabel, onYes = { engine.answerConfirm(true) }, onNo = { engine.answerConfirm(false) }) }
    }
}
