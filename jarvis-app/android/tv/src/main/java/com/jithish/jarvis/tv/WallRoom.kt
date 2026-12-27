package com.jithish.jarvis.tv

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jithish.jarvis.core.JarvisJson
import com.jithish.jarvis.core.TvBoard
import com.jithish.jarvis.core.TvLock
import com.jithish.jarvis.core.TvMsg
import com.jithish.jarvis.persona.Actor
import com.jithish.jarvis.persona.Doing
import com.jithish.jarvis.persona.Feeling
import com.jithish.jarvis.persona.LipTrack
import com.jithish.jarvis.persona.Looks
import com.jithish.jarvis.persona.Spot
import com.jithish.jarvis.persona.TvPerson
import com.jithish.jarvis.ui.WallFace

/**
 * 4.0.0: what JARVIS on the TV knows and has, whichever part of it is showing: the line to the phone, the voice,
 * the command centre's face, and the character. It works while JARVIS's own screen is open or the character
 * stands over other apps, and rests otherwise.
 */
class WallRoom private constructor(private val app: Context) {
    private val main = Handler(Looper.getMainLooper()); private val prefs = app.getSharedPreferences("person", Context.MODE_PRIVATE)
    var face by mutableStateOf(WallFace())
    val keys = WallKeys(app); val lips = LipTrack()
    var person: TvPerson = prefs.getString("p", null)?.let { runCatching { JarvisJson.decodeFromString(TvPerson.serializer(), it) }.getOrNull() } ?: TvPerson(); private set
    val actor = Actor(Looks.of(person.who), lips)
    var speaking = false; private set; var heardAt = 0L; var offset = 0L; private set
    val mouth: WallMouth = WallMouth(app, lips) { on -> main.post { speaking = on; face = face.copy(speaking = on) } }
    val link: WallLink = WallLink(app, keys, { m -> main.post { got(m) } }) { linked, code, problem -> main.post { val was = face.linked; face = face.copy(linked = linked, code = code, problem = problem, phone = keys.phone); if (linked && !was) { heardAt = SystemClock.elapsedRealtime(); report(); link.send(TvMsg("deck", n = if (open != null) 1 else 0)) }; if (!linked) actor.now(Doing.Calm); open?.changed() } }
    /** The open screen, while there is one. */ var open: WallActivity? = null; private set
    private var serves = false; private var sleeps = false; @Volatile private var trouble = ""
    val over = OverWindow(app, this)
    init { face = face.copy(phone = keys.phone) }

    // ---------- coming and going ----------

    fun entered(a: WallActivity) { open = a; over.hide(); link.start(); link.send(TvMsg("deck", n = 1)); allowed() }
    fun left(a: WallActivity) { if (open === a) open = null; link.send(TvMsg("deck", n = 0)); if (wantsOver) { OverService.start(app); stand() } else if (!serves) rest() }
    private fun rest() { mouth.hush(); lips.clear(); link.stop(); face = face.copy(linked = false, listening = false) }
    fun serving(on: Boolean) { serves = on; if (on) { link.start(); stand() } else { over.hide(); if (open == null) rest() } }
    /** The TV was switched off, or on again. */
    fun asleep(on: Boolean) { sleeps = on; if (on) { over.hide(); if (open == null) rest() } else if (serves) { link.start(); stand() } }

    // ---------- the character ----------

    /** What the TV says about standing over other apps: "yes", "no", or "never" where it has no page for that. */
    fun may(): String = when { Settings.canDrawOverlays(app) || OverDoor.now != null -> "yes"; Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${app.packageName}")).resolveActivity(app.packageManager) == null -> "never"; else -> "no" }
    val wantsOver get() = person.on && person.over && keys.paired && trouble.isEmpty() && may() == "yes"
    val why get() = "on ${person.on}, over ${person.over}, paired ${keys.paired}, allowed ${may()}, trouble '$trouble'"
    val here get() = person.on && trouble.isEmpty()
    /** Puts it where it belongs right now: over other apps, or on JARVIS's own screen, or nowhere. */
    private fun stand() { if (open == null && serves && !sleeps && wantsOver) over.show(person.spot) else over.hide(); face = face.copy(person = if (here) person.spot else null); open?.changed() }
    /** The owner has just allowed it, or taken it back. */
    fun allowed() { main.post { val m = may(); if (m != person.may) { keep(person.copy(may = m)); report() }; if (wantsOver && !serves) OverService.start(app) else if (!wantsOver && serves) OverService.stop(app); stand() } }
    private fun keep(p: TvPerson) { person = p; prefs.edit().putString("p", JarvisJson.encodeToString(TvPerson.serializer(), p)).apply() }
    private fun report() { link.send(TvMsg("person", person = person.copy(may = may()))) }
    fun change(f: (TvPerson) -> TvPerson) { keep(f(person).copy(turn = person.turn + 1)); report(); allowed() }
    fun moved(s: Spot) = change { it.at(s) }
    fun moving(on: Boolean) { face = face.copy(moving = on); if (!on) over.keys(false); person = person.copy(moving = on); if (on) report() }
    fun failed(why: String) { trouble = why.ifBlank { "can't draw" }; Log.w(WallLink.TAG, "no character on this TV: $trouble"); stand() }

    private fun got(m: TvMsg) {
        when (m.kind) {
            "board" -> m.board?.let { b: TvBoard -> offset = b.at - System.currentTimeMillis(); if (b.heard != face.board?.heard) { heardAt = SystemClock.elapsedRealtime(); actor.heard(b.heard) }; face = face.copy(board = b, now = b.at); act() }
            "say" -> { heardAt = SystemClock.elapsedRealtime(); mouth.say(m.text) }
            "sound" -> { heardAt = SystemClock.elapsedRealtime(); runCatching { mouth.play(TvLock.unb64(m.data), m.n.toInt(), m.text) } }
            // The phone is speaking: the mouth here moves with it. The way over the Wi-Fi takes a few thousandths.
            "mouth" -> if (m.n < 0) lips.clear() else lips.put(SystemClock.uptimeMillis() + (m.n - 12).coerceAtLeast(0), ArrayList(LipTrack.unpack(m.data)), m.text)
            "hush" -> { mouth.hush(); lips.clear() }
            // JARVIS has asked something back: listen again once it has been said.
            "again" -> { fun wait() { if (speaking) main.postDelayed({ wait() }, 250) else open?.again() }; main.postDelayed({ wait() }, 400) }
            "person" -> m.person?.let { p -> if (p.turn > person.turn) { val who = person.who; keep(p.copy(may = may(), moving = false)); if (p.who != who) actor.wear(Looks.of(p.who)); if (open != null) open?.walk(p.spot) else if (over.shown) over.place(p.spot, 620); allowed() } }
            "do" -> actor.on { rig.play(m.text, if (m.text == "dance") 7f else 2.2f); if (m.text == "heart") rig.feel(Feeling.Love, 2.4f) }
            "over" -> { if (may() == "yes") allowed() else open?.askOver() }
            "move" -> if (open != null) open?.pick() else over.keys(true)
        }
    }
    /** What JARVIS is doing, for the acting. */
    fun act() { val f = face; actor.now(if (f.listening) Doing.Listening else when (f.board?.mood) { "listening" -> Doing.Listening; "thinking" -> Doing.Thinking; "speaking" -> Doing.Speaking; else -> if (f.board?.jobs?.any { it.stage == "Working" } == true && f.board?.heard?.isNotBlank() == true && SystemClock.elapsedRealtime() - heardAt < 20_000) Doing.Working else Doing.Calm }); actor.ear = if (f.listening) f.level else 0f
        val hour = java.time.LocalTime.now().hour; actor.on { rig.night = hour >= 23 || hour < 6 } }

    companion object { @Volatile private var it: WallRoom? = null; fun of(c: Context): WallRoom = it ?: synchronized(this) { it ?: WallRoom(c.applicationContext).also { r -> it = r } } }
}
