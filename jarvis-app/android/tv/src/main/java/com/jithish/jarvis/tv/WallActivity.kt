package com.jithish.jarvis.tv

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jithish.jarvis.core.TvBoard
import com.jithish.jarvis.core.TvMsg
import com.jithish.jarvis.ui.JarvisTheme
import com.jithish.jarvis.ui.WallDeck
import com.jithish.jarvis.ui.WallFace
import kotlinx.coroutines.delay

/** 3.7.0: the one screen of JARVIS on the TV. OK talks, OK held shows a new pairing code, Back closes. */
class WallActivity : ComponentActivity() {
    private var face by mutableStateOf(WallFace())
    private val main = Handler(Looper.getMainLooper())
    private lateinit var keys: WallKeys; private lateinit var link: WallLink; private lateinit var ear: WallEar; private lateinit var mouth: WallMouth
    /** The phone's clock against the TV's, so the bars grow right even when the TV's clock is off. */
    private var offset = 0L; private var heardAt = 0L; private var held = false; private var speaking = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        keys = WallKeys(this); face = face.copy(phone = keys.phone)
        mouth = WallMouth(this) { on -> main.post { speaking = on; face = face.copy(speaking = on) } }
        ear = WallEar(this, { t -> face = face.copy(hearing = t) }, { v -> face = face.copy(level = v) }, ::said) { why -> face = face.copy(listening = false, hearing = "", problem = why); if (why.isNotBlank()) later(why) }
        link = WallLink(this, keys, { m -> main.post { got(m) } }) { linked, code, problem -> main.post { face = face.copy(linked = linked, code = code, problem = problem, phone = keys.phone); wake() } }
        setContent {
            JarvisTheme {
                LaunchedEffect(Unit) { while (true) { val moving = face.linked && face.board?.jobs?.any { it.stage in setOf("Planning", "Working", "Checking") } == true; face = face.copy(now = System.currentTimeMillis() + offset, drift = ((SystemClock.elapsedRealtime() / 90_000) % 8).toInt()); wake(); delay(if (moving) 500 else 5_000) } }
                WallDeck(face)
            }
        }
    }

    override fun onStart() { super.onStart(); now = this; link.start() }
    override fun onStop() { super.onStop(); ear.stop(); mouth.hush(); link.stop(); face = face.copy(linked = false, listening = false) }
    override fun onDestroy() { super.onDestroy(); mouth.close() }

    /** The TV may sleep as usual once nothing is happening: no job at work, and nobody has spoken for half an hour. */
    private fun wake() { val on = face.code.isNotEmpty() || face.linked && (face.board?.jobs?.any { it.stage in setOf("Planning", "Working", "Checking") } == true || SystemClock.elapsedRealtime() - heardAt < 30 * 60_000L)
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }

    private fun got(m: TvMsg) {
        when (m.kind) {
            "board" -> m.board?.let { b: TvBoard -> offset = b.at - System.currentTimeMillis(); if (b.heard != face.board?.heard) heardAt = SystemClock.elapsedRealtime(); face = face.copy(board = b, now = b.at) }
            "say" -> { heardAt = SystemClock.elapsedRealtime(); mouth.say(m.text) }
            "hush" -> mouth.hush()
            // JARVIS has asked something back: listen again once it has been said.
            "again" -> { fun open() { if (speaking) main.postDelayed({ open() }, 250) else if (!ear.open) talk() }; main.postDelayed({ open() }, 400) }
        }
    }

    private fun later(line: String) = main.postDelayed({ if (face.problem == line) face = face.copy(problem = "") }, 6_000)
    private fun said(t: String) { heardAt = SystemClock.elapsedRealtime(); Log.i(WallLink.TAG, "said into the remote: ${t.length} letters"); face = face.copy(listening = false, hearing = "", level = 0f); if (link.linked) link.send(TvMsg("ask", t.take(500))) else "The phone is out of reach. Open JARVIS on it.".let { face = face.copy(problem = it); later(it) } }

    internal fun test(text: String) { if (text == "TALK") talk() else said(text) }

    private fun talk() {
        if (ear.open) { ear.stop(); face = face.copy(listening = false, hearing = ""); return }
        mouth.hush(); link.send(TvMsg("stop"))
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1); return }
        face = face.copy(listening = true, hearing = "", problem = "", level = 0f); ear.start()
    }
    override fun onRequestPermissionsResult(code: Int, p: Array<String>, r: IntArray) { super.onRequestPermissionsResult(code, p, r); if (r.firstOrNull() == PackageManager.PERMISSION_GRANTED) talk() else "Without the microphone, say \"Hey Jarvis\" to your phone; the answer shows here.".let { face = face.copy(problem = it); later(it) } }
    @Deprecated("Deprecated in Java") override fun onActivityResult(q: Int, r: Int, d: Intent?) { @Suppress("DEPRECATION") super.onActivityResult(q, r, d); if (q == WallEar.WINDOW) ear.result(r, d) }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                if (e.action == KeyEvent.ACTION_DOWN) { if (e.repeatCount == 0) held = false
                    // Held on the code: another code. On a TV that's already joined only a long hold (5 s) asks for one, since many hold the button while they talk.
                    else if (!held && if (face.code.isNotEmpty() || !face.linked) e.isLongPress || e.eventTime - e.downTime > 900 else e.eventTime - e.downTime > 5_000) { held = true; ear.stop(); face = face.copy(listening = false); link.fresh() } }
                else if (!held && face.code.isEmpty()) talk()
                return true
            }
            KeyEvent.KEYCODE_BACK -> if (e.action == KeyEvent.ACTION_UP) { if (ear.open || speaking) { ear.stop(); mouth.hush(); link.send(TvMsg("stop")); face = face.copy(listening = false); return true }; if (link.pairing() && keys.paired) { link.noPairing(); return true } }
        }
        return super.dispatchKeyEvent(e)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i) }
    companion object { @Volatile internal var now: WallActivity? = null }
}

/** For the emulator test, which has no remote with a microphone; only adb or the system (holders of DUMP) can send to it. */
class WallTestReceiver : android.content.BroadcastReceiver() { override fun onReceive(c: android.content.Context, i: Intent) { i.getStringExtra("said")?.let { WallActivity.now?.test(it) } } }
