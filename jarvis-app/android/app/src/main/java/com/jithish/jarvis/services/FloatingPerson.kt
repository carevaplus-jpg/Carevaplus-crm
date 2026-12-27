package com.jithish.jarvis.services

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.util.Log
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.TextView
import com.jithish.jarvis.persona.Actor
import com.jithish.jarvis.persona.Spot
import com.jithish.jarvis.ui.PersonaView
import kotlin.math.hypot

/**
 * 4.0.0: the character over other apps. It stands wherever it's put: drag it, and it hangs from the finger and
 * lands on its feet; two fingers make it bigger or smaller; one tap talks, two ask "what's this?"; dropped on
 * the cross at the bottom it goes away for an hour.
 */
object FloatingPerson {
    interface Acts { fun tap(); fun twice(); fun away(); fun moved(s: Spot); fun trouble(why: String) }

    private var view: PersonaView? = null; private var lp: WindowManager.LayoutParams? = null; private var cross: TextView? = null; private var actor: Actor? = null; private var wm: WindowManager? = null
    private var spot = Spot(); private var aside = false; private var slide: android.animation.ValueAnimator? = null
    val isShown get() = view != null
    fun allowed(c: Context) = Settings.canDrawOverlays(c)
    /** Where it stands now; null when it isn't there. */
    fun bounds(): android.graphics.Rect? { val p = lp ?: return null; if (view == null) return null; return android.graphics.Rect(p.x, p.y, p.x + p.width, p.y + p.height) }

    /** The whole screen, bars and all, as it is turned now. */
    private fun screen(c: Context): Pair<Int, Int> { val w = c.getSystemService(WindowManager::class.java); return if (android.os.Build.VERSION.SDK_INT >= 30) w.maximumWindowMetrics.bounds.let { it.width() to it.height() } else android.util.DisplayMetrics().also { @Suppress("DEPRECATION") w.defaultDisplay.getRealMetrics(it) }.let { it.widthPixels to it.heightPixels } }

    @SuppressLint("ClickableViewAccessibility")
    fun show(context: Context, who: Actor, at: Spot, acts: Acts): Boolean {
        if (view != null) return true; if (!allowed(context)) return false
        val app = context.applicationContext; val m = app.getSystemService(WindowManager::class.java); wm = m; val dp = app.resources.displayMetrics.density
        val p = WindowManager.LayoutParams(10, 10, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, FLAGS, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; title = "JARVIS character"
            if (android.os.Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        val v = PersonaView(app, who, rests = true) { why -> acts.trouble(why) }; v.contentDescription = "JARVIS. Tap to talk, drag to move."
        var carrying = false; var sizing = false; var downX = 0f; var downY = 0f; var fromX = 0; var fromY = 0; var lastX = 0f; var lastY = 0f; var lastT = 0L; var over = false
        fun settle() { val (w, h) = screen(app); spot = Spot((p.x + p.width / 2f) / w, (p.y + p.height / 2f) / h, spot.size).kept(w.toFloat() / h); slideTo(app, spot); acts.moved(spot) }
        val taps = GestureDetector(app, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            // 4.1.0: a tap is answered at once; a second one right after takes it back and asks "what's this?" instead.
            override fun onSingleTapUp(e: MotionEvent): Boolean { who.on { rig.poke() }; acts.tap(); return true }
            override fun onDoubleTap(e: MotionEvent): Boolean { acts.twice(); return true }
        })
        val pinch = ScaleGestureDetector(app, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(d: ScaleGestureDetector): Boolean { sizing = true; return true }
            override fun onScale(d: ScaleGestureDetector): Boolean { spot = spot.copy(size = (spot.size * d.scaleFactor).coerceIn(Spot.LEAST, Spot.MOST)); place(app); return true }
        }).apply { isQuickScaleEnabled = false }
        v.setOnTouchListener { _, e ->
            pinch.onTouchEvent(e); if (!sizing) taps.onTouchEvent(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { slide?.cancel(); downX = e.rawX; downY = e.rawY; fromX = p.x; fromY = p.y; carrying = false; sizing = false; over = false; lastX = e.rawX; lastY = e.rawY; lastT = e.eventTime }
                MotionEvent.ACTION_MOVE -> if (!sizing && e.pointerCount == 1) {
                    if (!carrying && hypot(e.rawX - downX, e.rawY - downY) > 10 * dp) { carrying = true; downX = e.rawX; downY = e.rawY; who.on { rig.carried = true }; bin(app, true) }
                    if (carrying) { p.x = fromX + (e.rawX - downX).toInt(); p.y = fromY + (e.rawY - downY).toInt(); runCatching { m.updateViewLayout(v, p) }
                        val dt = (e.eventTime - lastT).coerceAtLeast(1) / 1000f; val (w, h) = screen(app); val vx = (e.rawX - lastX) / dt / w; val vy = -(e.rawY - lastY) / dt / h; who.on { rig.pullX += (vx - rig.pullX) * 0.4f; rig.pullY += (vy - rig.pullY) * 0.4f }; lastX = e.rawX; lastY = e.rawY; lastT = e.eventTime
                        val on = e.rawY > h - 150 * dp && kotlin.math.abs(e.rawX - w / 2f) < 74 * dp; if (on != over) { over = on; cross?.animate()?.scaleX(if (on) 1.35f else 1f)?.scaleY(if (on) 1.35f else 1f)?.setDuration(120)?.start(); if (on) v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) } }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (carrying) { who.on { rig.pullX = 0f; rig.pullY = 0f; rig.land() }; bin(app, false); if (over) acts.away() else settle(); Log.i(TAG, "put down at ${"%.2f".format(java.util.Locale.ENGLISH, spot.x)}, ${"%.2f".format(java.util.Locale.ENGLISH, spot.y)}") } else if (sizing) { settle(); Log.i(TAG, "size ${spot.size}") }; carrying = false }
            }
            true
        }
        spot = at; actor = who; lp = p; view = v; place(app, add = false)
        return runCatching { m.addView(v, p); Log.i(TAG, "standing over other apps"); true }.getOrElse { Log.w(TAG, "couldn't stand over other apps: ${it.message}"); view = null; lp = null; false }
    }

    private const val FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
    private fun place(c: Context, add: Boolean = true) { val p = lp ?: return; val v = view ?: return; val (w, h) = screen(c); val b = spot.kept(w.toFloat() / h).box(w, h); p.x = b[0]; p.y = b[1]; p.width = b[2]; p.height = b[3]; if (add && v.isAttachedToWindow) runCatching { wm?.updateViewLayout(v, p) } }

    /** Walks over to [to], with a small swing at the end. */
    private fun slideTo(c: Context, to: Spot, ms: Long = 260) { val p = lp ?: return; val v = view ?: return; val (w, h) = screen(c); val b = to.kept(w.toFloat() / h).box(w, h); val x0 = p.x; val y0 = p.y; val w0 = p.width; val h0 = p.height; slide?.cancel()
        if (x0 == b[0] && y0 == b[1] && w0 == b[2] && h0 == b[3]) return
        slide = android.animation.ValueAnimator.ofFloat(0f, 1f).apply { duration = ms; interpolator = OvershootInterpolator(0.8f); addUpdateListener { val f = it.animatedValue as Float; p.x = (x0 + (b[0] - x0) * f).toInt(); p.y = (y0 + (b[1] - y0) * f).toInt(); p.width = (w0 + (b[2] - w0) * f).toInt().coerceAtLeast(20); p.height = (h0 + (b[3] - h0) * f).toInt().coerceAtLeast(20); if (v.isAttachedToWindow) runCatching { wm?.updateViewLayout(v, p) } }; start() } }

    /** Told to stand somewhere: it goes there by itself. */
    fun go(c: Context, to: Spot) { spot = to; if (aside || view == null) return; val a = actor; a?.on { rig.carried = true }; slideTo(c.applicationContext, to, 620); view?.postDelayed({ a?.on { rig.land() } }, 560) }
    /** The screen was turned, or it stands wrongly after something else: back to its place. */
    fun again(c: Context) { val v = view ?: return; val p = lp ?: return; if (aside || slide?.isRunning == true || v.isPressed) return; val (w, h) = screen(c); val b = spot.kept(w.toFloat() / h).box(w, h); if (turned != w * 10_000L + h) { turned = w * 10_000L + h; p.x = b[0]; p.y = b[1]; p.width = b[2]; p.height = b[3]; runCatching { wm?.updateViewLayout(v, p) } } }
    private var turned = 0L

    /** JARVIS is about to touch the app at [x], [y] and the character stands there: it steps to the other side until [back]. True when it had to. */
    fun stepAside(c: Context, x: Float, y: Float): Boolean { val p = lp ?: return false; val v = view ?: return false; if (v.visibility != View.VISIBLE) return false; val near = 14 * c.resources.displayMetrics.density
        if (x < p.x - near || x > p.x + p.width + near || y < p.y - near || y > p.y + p.height + near) return false
        val (w, _) = screen(c); slide?.cancel(); aside = true; p.x = if (x > w / 2f) (-p.width * 0.1f).toInt() else (w - p.width * 0.9f).toInt(); if (x > p.x - near && x < p.x + p.width + near) p.y = if (y > p.height * 1.6f) (y - p.height * 1.5f).toInt() else (y + p.height * 0.4f).toInt()
        runCatching { wm?.updateViewLayout(v, p) }; actor?.on { rig.play("hop", 0.9f) }; Log.i(TAG, "stepped aside"); return true }
    fun back(c: Context) { if (!aside) return; aside = false; slideTo(c.applicationContext, spot, 420) }

    /** Looks at a place on the screen, for instance at JARVIS's cursor at work; null: looks where it likes. */
    fun look(at: FloatArray?) { val p = lp ?: return; actor?.on { rig.eyesOn = at?.let { floatArrayOf(((it[0] - p.x - p.width / 2f) / (p.width * 1.6f)).coerceIn(-1.2f, 1.2f), (-(it[1] - p.y - p.height * 0.32f) / (p.height * 1.3f)).coerceIn(-1f, 1f)) } } }
    fun frugal(on: Boolean) { view?.frugal = on }

    fun hide() { val v = view ?: return; slide?.cancel(); bin(v.context, false); runCatching { wm?.removeView(v) }; view = null; lp = null; aside = false; turned = 0; actor?.on { rig.carried = false; rig.eyesOn = null }; Log.i(TAG, "gone from over other apps") }
    /** Keeps it out of a picture that JARVIS takes to think with. */
    fun visible(on: Boolean) { view?.visibility = if (on) View.VISIBLE else View.INVISIBLE }

    /** The cross at the bottom while it's being carried. */
    private fun bin(c: Context, on: Boolean) {
        val m = wm ?: return; val dp = c.resources.displayMetrics.density
        if (!on) { cross?.let { x -> cross = null; x.animate().alpha(0f).setDuration(140).withEndAction { runCatching { m.removeView(x.parent as View) } }.start() }; return }
        if (cross != null) return; val s = (64 * dp).toInt()
        val t = TextView(c).apply { text = "\u00D7"; textSize = 30f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(200, 12, 18, 30)); setStroke((1.5f * dp).toInt(), Color.argb(160, 255, 255, 255)) }; alpha = 0f; contentDescription = "Drop here to hide JARVIS" }
        val p = WindowManager.LayoutParams((s * 1.5f).toInt(), (s * 1.5f).toInt(), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, FLAGS or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = (46 * dp).toInt(); title = "JARVIS cross" }
        // Drawn smaller than its window, so it can grow when the character is held over it.
        val box = android.widget.FrameLayout(c).apply { addView(t, android.widget.FrameLayout.LayoutParams(s, s, Gravity.CENTER)) }
        runCatching { m.addView(box, p); cross = t; t.animate().alpha(1f).setDuration(140).start() }
    }
    private const val TAG = PersonaView.TAG
}
