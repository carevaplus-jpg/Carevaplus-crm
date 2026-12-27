package com.jithish.jarvis.tv

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.ComposeView
import com.jithish.jarvis.core.TvMsg
import com.jithish.jarvis.persona.Spot
import com.jithish.jarvis.ui.JarvisTheme
import com.jithish.jarvis.ui.PersonaView
import com.jithish.jarvis.ui.WallDeck
import kotlinx.coroutines.delay

/** 3.7.0: the one screen of JARVIS on the TV. OK talks, the arrows move the character, OK held shows a new pairing code, Back closes. */
class WallActivity : ComponentActivity() {
    private val main = Handler(Looper.getMainLooper()); private lateinit var room: WallRoom; private lateinit var ear: WallEar; private lateinit var frame: FrameLayout; private var body: PersonaView? = null; private lateinit var walker: Walker
    private var held = false; private var offered = false
    private var face get() = room.face; set(v) { room.face = v }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); room = WallRoom.of(this); walker = Walker(room) { put(it, 110) }
        ear = WallEar(this, { t -> face = face.copy(hearing = t) }, { v -> face = face.copy(level = v); room.act() }, ::said) { why -> face = face.copy(listening = false, hearing = "", problem = why); room.act(); if (why.isNotBlank()) later(why) }
        frame = FrameLayout(this); frame.addView(ComposeView(this).apply { setContent {
            JarvisTheme {
                LaunchedEffect(Unit) { while (true) { val moving = face.linked && face.board?.jobs?.any { it.stage in setOf("Planning", "Working", "Checking") } == true; face = face.copy(now = System.currentTimeMillis() + room.offset, drift = ((SystemClock.elapsedRealtime() / 90_000) % 8).toInt()); changed(); delay(if (moving) 500 else 5_000) } }
                WallDeck(face)
            } } }, FrameLayout.LayoutParams(-1, -1))
        setContentView(frame)
    }

    override fun onStart() { super.onStart(); now = this; room.entered(this); frame.post { if (!walker.on) put(room.person.spot, 0) } }
    override fun onResume() { super.onResume(); room.allowed() }
    override fun onStop() { super.onStop(); ear.stop(); if (walker.on) walker.down(); face = face.copy(listening = false, ask = -1); room.act(); room.left(this) }

    /** Something changed: whether the screen may sleep, and where the character stands. */
    fun changed() {
        // The TV may sleep as usual once nothing is happening: no job at work, and nobody has spoken for half an hour.
        val on = face.code.isNotEmpty() || face.linked && (face.board?.jobs?.any { it.stage in setOf("Planning", "Working", "Checking") } == true || SystemClock.elapsedRealtime() - room.heardAt < 30 * 60_000L)
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val want = room.here && face.code.isEmpty() && face.board != null
        if (want && body == null) { val v = PersonaView(this, room.actor, slow = true) { why -> room.failed(why) }; body = v; frame.addView(v, FrameLayout.LayoutParams(10, 10)); frame.post { put(room.person.spot, 0) }; room.actor.on { rig.play("wave", 1.8f) } }
        else if (!want) body?.let { frame.removeView(it); body = null }
        // Once, after the TV and the phone are joined: may it stay when another app is opened?
        if (want && face.linked && !offered && !room.person.over && room.may() == "no" && !getPreferences(0).getBoolean("offered", false)) { offered = true; main.postDelayed({ if (face.linked && !face.listening && !walker.on) { getPreferences(0).edit().putBoolean("offered", true).apply(); askOver() } }, 9_000) }
    }

    private fun put(s: Spot, ms: Long) { val v = body ?: return; val w = frame.width; val h = frame.height; if (w == 0) return; val b = s.kept(w.toFloat() / h).box(w, h); val p = v.layoutParams as FrameLayout.LayoutParams; if (p.width != b[2] || p.height != b[3]) { p.width = b[2]; p.height = b[3]; v.layoutParams = p }
        if (ms == 0L) { v.animate().cancel(); v.x = b[0].toFloat(); v.y = b[1].toFloat() } else v.animate().x(b[0].toFloat()).y(b[1].toFloat()).setDuration(ms).start(); if (!walker.on) face = face.copy(person = s) }
    /** Told by the phone to stand somewhere: it walks there. */
    fun walk(s: Spot) { room.actor.on { rig.carried = true }; put(s, 620); main.postDelayed({ if (!walker.on) room.actor.on { rig.land() } }, 580) }
    fun pick() { walker.up() }

    // ---------- over other apps ----------

    /** Asks on the TV itself, with the remote: only the owner can open the door, on Android's own page. */
    fun askOver() { if (room.may() == "yes") return; ear.stop(); face = face.copy(listening = false, ask = 0, askLine = when (room.may()) { "never" -> "This TV has no page for \"Display over other apps\". There may be another way: under Accessibility, turn on \"JARVIS character\". Shall I open it?"; else -> "Shall I stay on the screen when you open another app? The TV asks you to allow it once: on the next page, turn JARVIS on, then press Back." }) }
    private fun openDoor() {
        val page = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")); val all = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION); val other = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        val went = (if (room.may() == "never") listOf(other, Intent(Settings.ACTION_SETTINGS)) else listOf(page, all, other)).any { runCatching { startActivity(it) }.isSuccess }; Log.i(WallLink.TAG, "door ${if (went) "opened" else "not there"}")
        room.change { it.copy(over = true) }; if (!went) { val t = "This TV doesn't let me open that page. The install steps show the way with a computer."; face = face.copy(problem = t); later(t) }
    }

    // ---------- talking ----------

    fun again() { if (!ear.open) talk() }
    private fun later(line: String) = main.postDelayed({ if (face.problem == line) face = face.copy(problem = "") }, 6_000)
    private fun said(t: String) { room.heardAt = SystemClock.elapsedRealtime(); Log.i(WallLink.TAG, "said into the remote: ${t.length} letters"); face = face.copy(listening = false, hearing = "", level = 0f); room.actor.heard(t); room.act(); if (room.link.linked) room.link.send(TvMsg("ask", t.take(500))) else "The phone is out of reach. Open JARVIS on it.".let { face = face.copy(problem = it); later(it) } }

    internal fun test(text: String) { if (text == "TALK") talk() else said(text) }

    private fun talk() {
        if (ear.open) { ear.stop(); face = face.copy(listening = false, hearing = ""); room.act(); return }
        room.mouth.hush(); room.lips.clear(); room.link.send(TvMsg("stop"))
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1); return }
        face = face.copy(listening = true, hearing = "", problem = "", level = 0f); room.act(); ear.start()
    }
    override fun onRequestPermissionsResult(code: Int, p: Array<String>, r: IntArray) { super.onRequestPermissionsResult(code, p, r); if (r.firstOrNull() == PackageManager.PERMISSION_GRANTED) talk() else "Without the microphone, say \"Hey Jarvis\" to your phone; the answer shows here.".let { face = face.copy(problem = it); later(it) } }
    @Deprecated("Deprecated in Java") override fun onActivityResult(q: Int, r: Int, d: Intent?) { @Suppress("DEPRECATION") super.onActivityResult(q, r, d); if (q == WallEar.WINDOW) ear.result(r, d) }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val ok = e.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || e.keyCode == KeyEvent.KEYCODE_ENTER || e.keyCode == KeyEvent.KEYCODE_BUTTON_A
        // A question on the screen: left and right choose, OK answers, Back means not now.
        if (face.ask >= 0) { if (e.action == KeyEvent.ACTION_UP) when { e.keyCode == KeyEvent.KEYCODE_DPAD_LEFT -> face = face.copy(ask = 0); e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT -> face = face.copy(ask = 1); ok -> { val yes = face.ask == 0; face = face.copy(ask = -1); if (yes) openDoor() }; e.keyCode == KeyEvent.KEYCODE_BACK -> face = face.copy(ask = -1) }; return true }
        if (body != null && !face.listening && walker.key(e)) return true
        when {
            ok -> {
                if (e.action == KeyEvent.ACTION_DOWN) { if (e.repeatCount == 0) held = false
                    // Held on the code: another code. On a TV that's already joined only a long hold (5 s) asks for one, since many hold the button while they talk.
                    else if (!held && if (face.code.isNotEmpty() || !face.linked) e.isLongPress || e.eventTime - e.downTime > 900 else e.eventTime - e.downTime > 5_000) { held = true; ear.stop(); face = face.copy(listening = false); room.link.fresh() } }
                else if (!held && face.code.isEmpty()) talk()
                return true
            }
            e.keyCode == KeyEvent.KEYCODE_BACK -> if (e.action == KeyEvent.ACTION_UP) { if (ear.open || room.speaking) { ear.stop(); room.mouth.hush(); room.lips.clear(); room.link.send(TvMsg("stop")); face = face.copy(listening = false); room.act(); return true }; if (room.link.pairing() && room.keys.paired) { room.link.noPairing(); return true } }
        }
        return super.dispatchKeyEvent(e)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i) }
    companion object { @Volatile internal var now: WallActivity? = null }
}

/** For the emulator test, which has no remote with a microphone; only adb or the system (holders of DUMP) can send to it. */
class WallTestReceiver : android.content.BroadcastReceiver() { override fun onReceive(c: android.content.Context, i: Intent) { i.getStringExtra("said")?.let { WallActivity.now?.test(it) } } }
