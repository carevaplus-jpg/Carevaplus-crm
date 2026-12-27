package com.jithish.jarvis.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.jithish.jarvis.engine.Engine
import com.jithish.jarvis.engine.UiEvent
import com.jithish.jarvis.engine.UiState
import com.jithish.jarvis.persona.Feeling
import com.jithish.jarvis.services.FloatingPerson
import kotlinx.coroutines.delay

/** The character, alive, inside one of JARVIS's own screens. */
@Composable
fun LivePerson(engine: Engine, modifier: Modifier) = AndroidView({ c -> PersonaView(c, engine.person.actor) { why -> engine.person.failed(why) } }, modifier)

/** The same on the home screen: when JARVIS has only just been started, its own page is up and moving first, so it opens as quickly as before. */
@Composable
fun HomePerson(engine: Engine, modifier: Modifier) {
    var up by remember { mutableStateOf(opened) }
    LaunchedEffect(Unit) { if (!up) { repeat(6) { withFrameNanos { } }; delay(200); opened = true; up = true } }
    if (up) LivePerson(engine, modifier)
}
private var opened = false

/** A still picture of one of JARVIS's people. */
@Composable
fun PersonStill(id: String, modifier: Modifier) { val c = LocalContext.current; val b = remember(id) { runCatching { c.assets.open("persona/$id.png").use { BitmapFactory.decodeStream(it) }?.asImageBitmap() }.getOrNull() }; if (b != null) Image(b, null, modifier, contentScale = ContentScale.Fit) }

@Composable
fun PersonScreen(engine: Engine, state: UiState, onBack: () -> Unit) {
    val s by engine.settings.flow.collectAsState(); val w by engine.wall.view.collectAsState(); val context = LocalContext.current; var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val allowed = remember(tick, s.personOn) { FloatingPerson.allowed(context) }; val size = LocalConfiguration.current; val me = engine.person
    fun allow() { runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    Page(engine, state) { inset ->
        PersonDeck(
            PersonPage(s.personWho, s.personOn, s.personHome, s.personMoves, me.spot, allowed, me.trouble, size.screenWidthDp.toFloat() / size.screenHeightDp, s.tvPerson, w.tv, w.paired, w.linked, engine.wall.hasPerson, s.floatingOrb),
            PersonActs(
                who = me::wear, on = { on -> engine.settings.update { it.copy(personOn = on) }; if (on) { engine.orbBack(); if (!FloatingPerson.allowed(context)) allow() } }, home = { on -> engine.settings.update { it.copy(personHome = on) } }, moves = { on -> engine.settings.update { it.copy(personMoves = on) } },
                spot = me::put, allow = ::allow, act = { what -> me.actor.on { if (what == "poke") rig.poke() else { rig.play(what, if (what == "dance") 7f else 2.2f); if (what == "heart") rig.feel(Feeling.Love, 2.4f) } } }, speak = { engine.hello() }, orb = { on -> engine.settings.update { it.copy(floatingOrb = on) } },
                tvOn = { on -> engine.wall.person { it.copy(on = on) } }, tvSpot = { p -> engine.wall.person { it.at(p.kept(16f / 9)) } }, tvOver = { on -> if (on) engine.wall.askOver() else engine.wall.person { it.copy(over = false) } }, tvRemote = { engine.wall.moveByRemote() }, tvPage = { engine.show(UiEvent.Tv) }, tvShow = { engine.submitTyped("Put yourself on the TV") },
            ), inset, onBack, live = { m -> LivePerson(engine, m) }, still = { id, m -> PersonStill(id, m) },
        )
    }
}
