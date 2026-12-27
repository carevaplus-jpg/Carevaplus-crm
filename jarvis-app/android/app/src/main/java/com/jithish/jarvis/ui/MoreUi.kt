package com.jithish.jarvis.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.jithish.jarvis.core.BizSite
import com.jithish.jarvis.core.FollowTalk
import com.jithish.jarvis.engine.Engine
import com.jithish.jarvis.engine.UiEvent
import com.jithish.jarvis.engine.UiState
import com.jithish.jarvis.services.JarvisAccessibility
import com.jithish.jarvis.services.NotificationReader
import com.jithish.jarvis.services.attend

/* 3.1.0: the three new pages, joined to the real JARVIS. */

@Composable
fun TaughtScreen(engine: Engine, state: UiState, onBack: () -> Unit) {
    val l = engine.learner; val v by l.version.collectAsState(); val m by engine.memoryVersion.collectAsState(); val s by engine.settings.flow.collectAsState()
    var tick by remember { mutableIntStateOf(0) }; var said by remember { mutableStateOf("") }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val face = remember(v, m, s.learnFixes, tick, said) { TaughtFace(l.lessons.all, l.jobs.all, engine.memory.all.filter { it.kind == "way" && it.source == "told" }, s.learnFixes, said, JarvisAccessibility.instance != null) }
    fun job(id: Long) = l.jobs.all.firstOrNull { it.id == id }
    Page(engine, state) { inset ->
        TaughtDeck(face, TaughtActs(
            watch = { n -> l.watchNow(n, 400) }, run = { id -> job(id)?.let { j -> val line = l.begin(j); if (line.endsWith("?")) engine.askAloud(line) else said = line } }, rename = { id, n -> if (!l.renameJob(id, n)) said = "That name means something else to me already." }, again = { id -> job(id)?.let { l.watchNow(it.name, 400) } },
            dropStep = l::dropStep, ask = l::askStep, forgetJob = l::forgetJob, edit = l::editLesson, forget = l::forgetLesson, way = { engine.forgetFact(it) }, fixes = { on -> engine.settings.update { it.copy(learnFixes = on) } }, screen = { engine.needs("screen") },
        ), inset, onBack = onBack)
    }
}

@Composable
fun BusinessScreen(engine: Engine, state: UiState, onBack: () -> Unit) {
    val l = engine.learner; val v by l.version.collectAsState(); val biz by l.biz.collectAsState()
    LaunchedEffect(Unit) { l.ready().forEach { l.refresh(it) } }
    val faces = remember(v, biz) { val on = l.ready(); BizSite.all.map { b -> val x = biz[b.id]; BizFace(b.id, b.name, b.what, b.account, b.id in on, x?.busy == true, x?.line.orEmpty(), x?.bad == true, x?.now.orEmpty()) } }
    Page(engine, state) { inset -> BusinessDeck(faces, BizActs(connect = { id, mail, word -> l.connect(id, mail, word) }, refresh = { l.refresh(it) }, off = { l.disconnect(it) }), inset, onBack) }
}

@Composable
fun RepliesScreen(engine: Engine, state: UiState, onBack: () -> Unit) {
    val context = LocalContext.current; val l = engine.learner; val v by l.version.collectAsState(); val s by engine.settings.flow.collectAsState()
    var tick by remember { mutableIntStateOf(0) }; var notes by remember { mutableStateOf(emptyMap<String, String>()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val open = remember(v, tick, s.followUps) { if (s.followUps) l.waiting.open() else emptyList() }
    LaunchedEffect(open.map { it.key to it.draft.isBlank() }) { open.filter { it.draft.isBlank() }.forEach { l.prepare(it.key) } }
    val faces = remember(open, notes) { val now = System.currentTimeMillis(); open.map { w -> ReplyFace(w.key, w.who, w.app, FollowTalk.ago(now - w.since) + if (w.opened) ", seen" else "", w.theirs.takeLast(3).map { it.text }, w.draft, w.by, notes[w.key].orEmpty()) } }
    Page(engine, state) { inset ->
        RepliesDeck(faces, s.followUps, s.followCloud, s.followMinutes, remember(v) { l.waiting.muted.toList() }, NotificationReader.instance != null, ReplyActs(
            edit = l::editDraft, send = { k -> notes = notes + (k to "Sending…"); l.sendFromPage(k) { line -> notes = notes + (k to line) } }, skip = l::skip, quiet = l::quiet,
            on = { on -> engine.settings.update { it.copy(followUps = on) }; JarvisAccessibility.instance?.attend(watching = false, chats = on) }, cloud = { on -> engine.settings.update { it.copy(followCloud = on) } }, wait = { n -> engine.settings.update { it.copy(followMinutes = n) } }, unmute = l::unmute,
            access = { runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
        ), inset, onBack)
    }
}

/** The second row of doors on the home screen. */
@Composable
internal fun moreDoors(engine: Engine): List<DockItem> {
    val v by engine.learner.version.collectAsState(); val s by engine.settings.flow.collectAsState()
    val n = remember(v, s.followUps) { if (s.followUps) engine.learner.waiting.open().size else 0 }
    return listOf(DockItem("Character", JIcons.You, "JARVIS's character") { engine.show(UiEvent.Person) }, DockItem("Air keys", KeysIcon, "Air keyboard") { engine.openAir() }, DockItem("Taught", ShownIcon, "What you've taught me") { engine.show(UiEvent.Taught) }, DockItem("Business", BarsIcon, "My business") { engine.show(UiEvent.Business) }, DockItem(if (n == 0) "Replies" else "Replies $n", JIcons.Chat, "Replies") { engine.show(UiEvent.Replies) }, DockItem("Translate", TalkIcon, "Live translator") { engine.show(UiEvent.Interpret) })
}
