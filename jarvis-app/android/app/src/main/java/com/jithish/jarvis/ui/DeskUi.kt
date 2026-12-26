package com.jithish.jarvis.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import com.jithish.jarvis.call.Helper
import com.jithish.jarvis.call.HelperState
import com.jithish.jarvis.engine.Engine
import com.jithish.jarvis.engine.UiState
import com.jithish.jarvis.services.JarvisAccessibility
import kotlinx.coroutines.delay

/** 3.7.0: the front desk's page, joined to the desk itself. */
@Composable
fun DeskScreen(engine: Engine, state: UiState, onSettings: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current; val desk = engine.desk; val s by engine.settings.flow.collectAsState()
    val rules by desk.rules.collectAsState(); val notes by desk.notes.collectAsState(); val live by desk.live.collectAsState(); val test by desk.test.collectAsState(); val way by desk.way.collectAsState(); val voices by desk.voices.collectAsState(); val office by desk.office.collectAsState()
    var tick by remember { mutableIntStateOf(0) }; var helper by remember { mutableStateOf(HelperState.MISSING) }; var missing by remember { mutableStateOf(desk.missing()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    // The helper app comes and goes by itself, so it's looked at while the page is open.
    LaunchedEffect(tick, way, s.keys) { while (true) { helper = Helper.state(context); missing = desk.missing(); delay(1_500) } }
    LaunchedEffect(tick) { engine.go { desk.sync() } }
    DisposableEffect(Unit) { onDispose { desk.seen() } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { got -> tick++; if (got.isNotEmpty() && got.values.none { it }) open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) }
    Page(engine, state) { inset ->
        DeskDeck(
            DeskFace(rules, missing, helper.name, voices, office, way?.quiet != false, notes, test?.let { DeskTestFace(it.step, it.line, it.heard) }, live?.let { DeskCallFace(it.number, it.stage, it.lines) }, System.currentTimeMillis(), s.elevenKey.isNotBlank() && s.elevenVoiceId.isNotBlank(), JarvisAccessibility.instance != null),
            DeskActs(
                rules = { c -> val own = rules.ownVoice; desk.set(c); if (desk.rules.value.ownVoice != own) desk.prepare() },
                fix = { w -> when (w) { "permissions" -> ask.launch(desk.permissions.toTypedArray()); "helper" -> if (helper == HelperState.ASK) Helper.ask() else Helper.open(context); "key" -> onSettings() } },
                test = { desk.startTest(it) }, yes = { desk.tell(it) }, endTest = { desk.stopTest() }, take = { desk.takeOver() },
                call = { n -> open(context, Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(n.callback.ifBlank { n.number })))) }, write = { desk.replyNow(it.id) }, forget = { desk.forget(it) },
            ), inset, onBack,
        )
    }
}

private fun open(c: android.content.Context, i: Intent) { runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
