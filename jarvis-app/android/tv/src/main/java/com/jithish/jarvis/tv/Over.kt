package com.jithish.jarvis.tv

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.jithish.jarvis.persona.Actor
import com.jithish.jarvis.persona.Spot
import com.jithish.jarvis.ui.PersonaView

/*
 * 4.0.0: the character over other TV apps. A TV has no finger to drag with, so it's moved with the remote's
 * arrows, from the phone, or by telling it. Where the TV doesn't let it stand over other apps, it stays on JARVIS's own screen.
 */

/** Moves the character by the remote's arrows; one of these for its own screen and one for over other apps. */
class Walker(private val room: WallRoom, private val put: (Spot) -> Unit) {
    private val main = Handler(Looper.getMainLooper()); private var spot = Spot(); var on = false; private set; private var lastX = 0; private var lastY = 0
    private val still = Runnable { room.actor.on { rig.pullX = 0f; rig.pullY = 0f } }; private val tired = Runnable { down() }
    fun up() { if (!on) { on = true; spot = room.person.spot; room.actor.on { rig.carried = true }; room.moving(true); Log.i(WallLink.TAG, "picked up") }; main.removeCallbacks(tired); main.postDelayed(tired, 7_000) }
    /** One press, or one of many while the arrow is held. */
    fun step(x: Int, y: Int, repeat: Int) { up(); val far = if (repeat > 4) 0.034f else 0.020f; spot = spot.copy(x = spot.x + x * far, y = spot.y + y * far * 16 / 9).kept(16f / 9); put(spot); lastX = x; lastY = y; room.actor.on { rig.pullX = x * 0.7f; rig.pullY = -y * 0.7f }; main.removeCallbacks(still); main.postDelayed(still, 160) }
    fun size(up: Boolean) { up(); spot = spot.copy(size = spot.size * if (up) 1.1f else 0.91f).kept(16f / 9); put(spot) }
    fun down() { if (!on) return; on = false; main.removeCallbacks(tired); main.removeCallbacks(still); still.run(); room.actor.on { rig.land() }; room.moving(false); room.moved(spot); Log.i(WallLink.TAG, "put down at ${"%.2f, %.2f".format(java.util.Locale.ENGLISH, spot.x, spot.y)}") }
    /** True when the key was for the character. */
    fun key(e: KeyEvent): Boolean { val d = when (e.keyCode) { KeyEvent.KEYCODE_DPAD_LEFT -> -1 to 0; KeyEvent.KEYCODE_DPAD_RIGHT -> 1 to 0; KeyEvent.KEYCODE_DPAD_UP -> 0 to -1; KeyEvent.KEYCODE_DPAD_DOWN -> 0 to 1; else -> null }
        if (d != null) { if (e.action == KeyEvent.ACTION_DOWN) step(d.first, d.second, e.repeatCount); return true }
        if (!on) return false
        when (e.keyCode) { KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BACK -> if (e.action == KeyEvent.ACTION_UP) down(); KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> if (e.action == KeyEvent.ACTION_DOWN) size(true); KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> if (e.action == KeyEvent.ACTION_DOWN) size(false); else -> return false }
        return true }
}

/** The character's own window over whatever the TV shows. */
class OverWindow(private val app: Context, private val room: WallRoom) {
    private var view: PersonaView? = null; private var lp: WindowManager.LayoutParams? = null; private var wm: WindowManager? = null; private var slide: android.animation.ValueAnimator? = null
    val walker = Walker(room) { place(it, 110) }
    val shown get() = view != null

    fun show(at: Spot) {
        if (view != null) { place(at, 500); return }
        val door = OverDoor.now; val by: Context = if (Settings.canDrawOverlays(app)) app else door ?: return; val m = by.getSystemService(WindowManager::class.java); val (w, h) = screen(m); val b = at.kept(w.toFloat() / h).box(w, h)
        val p = WindowManager.LayoutParams(b[2], b[3], b[0], b[1], if (by === app) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, FLAGS, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; title = "JARVIS character" }
        val v = PersonaView(app, room.actor, slow = true, rests = true) { why -> room.failed(why) }; v.isFocusable = true; v.isFocusableInTouchMode = true; v.contentDescription = "JARVIS's character"
        v.setOnKeyListener { _, _, e -> walker.key(e) }
        runCatching { m.addView(v, p); view = v; lp = p; wm = m; room.actor.on { rig.play("wave", 1.8f) }; Log.i(WallLink.TAG, "standing over other apps${if (by !== app) ", through the side door" else ""}") }.onFailure { Log.w(WallLink.TAG, "not over other apps: ${it.message}") }
    }
    private fun screen(m: WindowManager): Pair<Int, Int> = if (Build.VERSION.SDK_INT >= 30) m.maximumWindowMetrics.bounds.let { it.width() to it.height() } else android.util.DisplayMetrics().also { @Suppress("DEPRECATION") m.defaultDisplay.getRealMetrics(it) }.let { it.widthPixels to it.heightPixels }
    fun place(at: Spot, ms: Long) { val v = view ?: return; val p = lp ?: return; val m = wm ?: return; val (w, h) = screen(m); val b = at.kept(w.toFloat() / h).box(w, h); val f0 = intArrayOf(p.x, p.y, p.width, p.height); if (f0.contentEquals(b)) return; slide?.cancel()
        slide = android.animation.ValueAnimator.ofFloat(0f, 1f).apply { duration = ms; addUpdateListener { val f = it.animatedValue as Float; val at = { i: Int -> (f0[i] + (b[i] - f0[i]) * f).toInt() }; p.x = at(0); p.y = at(1); p.width = at(2); p.height = at(3); if (v.isAttachedToWindow) runCatching { m.updateViewLayout(v, p) } }; start() } }
    /** While it's being moved, the arrows go to it and not to the app below. */
    fun keys(on: Boolean) { val v = view ?: return; val p = lp ?: return; p.flags = if (on) FLAGS and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv() else FLAGS; runCatching { wm?.updateViewLayout(v, p) }; if (on) { v.requestFocus(); walker.up() } }
    fun hide() { val v = view ?: return; if (walker.on) walker.down(); slide?.cancel(); runCatching { wm?.removeView(v) }; view = null; lp = null; Log.i(WallLink.TAG, "gone from over other apps") }
    private companion object { /* Not FLAG_NOT_TOUCHABLE: Android draws such a window over other apps at no more than 80%, so one could see through him. A TV has no touch. */ const val FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED }
}

/** Keeps the character, and the line to the phone, while other apps are in front. */
class OverService : Service() {
    override fun onBind(i: Intent?) = null
    private val screen = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { WallRoom.of(c).asleep(i.action == Intent.ACTION_SCREEN_OFF) } }
    override fun onCreate() { super.onCreate(); registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) }) }
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        try { if (Build.VERSION.SDK_INT >= 34) startForeground(NOTE, note(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(NOTE, note()) } catch (x: Exception) { Log.w(WallLink.TAG, "can't stay on: ${x.message}"); stopSelf(); return START_NOT_STICKY }
        val r = WallRoom.of(this); r.serving(true); if (!r.wantsOver) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }; return START_STICKY
    }
    override fun onDestroy() { runCatching { unregisterReceiver(screen) }; WallRoom.of(this).serving(false); super.onDestroy() }
    private fun note(): Notification { getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("over", "JARVIS on the screen", NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null); setShowBadge(false) })
        return Notification.Builder(this, "over").setSmallIcon(R.drawable.icon).setOngoing(true).setContentTitle("JARVIS is on the screen").setContentText("Open JARVIS to move the character or send it away.").setContentIntent(PendingIntent.getActivity(this, 1, Intent(this, WallActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).build() }
    companion object { private const val NOTE = 40
        fun start(c: Context) { runCatching { c.startForegroundService(Intent(c, OverService::class.java)) }.onFailure { Log.w(WallLink.TAG, "service not allowed now: ${it.message}") } }
        fun stop(c: Context) { c.stopService(Intent(c, OverService::class.java)) } }
}

/** There again after the TV was unplugged. */
class BootReceiver : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { if (i.action != Intent.ACTION_BOOT_COMPLETED) return
    val r = WallRoom.of(c); Log.i(WallLink.TAG, "the TV was started: ${r.why}"); if (r.wantsOver) OverService.start(c) } }

/** The other way in, for a TV that has no page for "Display over other apps". It looks at nothing. */
class OverDoor : AccessibilityService() {
    override fun onServiceConnected() { now = this; Log.i(WallLink.TAG, "side door open"); WallRoom.of(this).allowed() }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onUnbind(i: Intent?): Boolean { now = null; WallRoom.of(this).allowed(); return super.onUnbind(i) }
    companion object { @Volatile var now: OverDoor? = null; private set }
}
