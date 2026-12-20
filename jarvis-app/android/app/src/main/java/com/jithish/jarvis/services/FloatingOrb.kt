package com.jithish.jarvis.services

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.Choreographer
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.jithish.jarvis.engine.Phase
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 0.7.0: the always-there orb. A small living orb that floats over other apps: it breathes
 * slowly when JARVIS is idle, brightens while it listens, spins while it thinks and ripples
 * with JARVIS's voice. Tap to talk, double-tap for "what's this?" about the screen, drag it
 * anywhere (it settles at the nearest edge), and hold it to hide it for an hour.
 */
class OrbView(context: Context) : View(context) {
    var phase: Phase = Phase.Idle
    var level = 0f
    var color = 0x4FD1FF
    var accent = 0xFFD36B
    var breathsPerMin = 12f
    /** True when someone other than the owner woke JARVIS: the orb shows an amber ring. */
    var guarded = false

    private val density = resources.displayMetrics.density
    private var t = 0f
    private var smooth = 0f
    private var shown = 0f
    private var target = 1f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val rect = RectF()
    private var running = false
    private var lastFrame = 0L
    private var lastLog = 0L
    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            val now = SystemClock.elapsedRealtime()
            val dt = if (lastFrame == 0L) 1f / 60f else ((now - lastFrame) / 1000f).coerceIn(0.001f, 0.1f)
            lastFrame = now
            t += dt
            shown += (target - shown) * minOf(1f, dt * 8f)
            val lv = level.coerceIn(0f, 1f)
            smooth = if (lv > smooth) smooth + (lv - smooth) * 0.5f else smooth * 0.88f + lv * 0.12f
            invalidate()
            // Idle, the orb only needs about 30 frames a second; it saves battery.
            if (running) {
                if (phase == Phase.Idle && smooth < 0.01f) postOnAnimationDelayed({ Choreographer.getInstance().postFrameCallback(this) }, 16)
                else Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    fun start() { if (!running) { running = true; lastFrame = 0L; Choreographer.getInstance().postFrameCallback(frame) } }
    fun stop() { running = false }
    fun fade(on: Boolean) { target = if (on) 1f else 0f }

    override fun onDetachedFromWindow() { running = false; super.onDetachedFromWindow() }

    private fun argb(a: Float, rgb: Int) = Color.argb((a.coerceIn(0f, 1f) * 255).toInt(), (rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF)

    override fun onDraw(c: Canvas) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastLog > 5000) { lastLog = now; android.util.Log.i("JarvisOrb", "draw phase=$phase size=${width}x$height hw=${c.isHardwareAccelerated}") }
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2; val cy = h / 2
        val base = minOf(w, h) * 0.30f
        val breath = sin(t * 2f * PI.toFloat() * breathsPerMin / 60f)
        val active = phase != Phase.Idle
        val r = base * (1f + 0.06f * breath + 0.22f * smooth + if (phase == Phase.Listening) 0.08f else 0f) * (0.6f + 0.4f * shown)
        val alpha = shown

        // Soft outer glow (drawn with a radial gradient, so it works on every phone's renderer).
        paint.shader = RadialGradient(cx, cy, r * 2.1f, intArrayOf(argb(0.42f * alpha * (if (active) 1.3f else 1f), color), argb(0.10f * alpha, accent), Color.TRANSPARENT),
            floatArrayOf(0.25f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r * 2.1f, paint)

        // Voice ripples while JARVIS speaks.
        if (phase == Phase.Speaking || smooth > 0.05f) {
            ring.shader = null
            for (k in 0 until 3) {
                val p = ((t * 0.9f + k / 3f) % 1f)
                ring.strokeWidth = 1.6f * density
                ring.color = argb((1f - p) * 0.55f * alpha * (0.4f + smooth), color)
                c.drawCircle(cx, cy, r * (1.05f + p * 0.9f), ring)
            }
        }

        // The core: a glassy sphere with a moving highlight.
        val hx = cx + r * 0.32f * cos(t * 0.7f); val hy = cy - r * 0.38f + r * 0.08f * sin(t * 0.9f)
        paint.shader = RadialGradient(hx, hy, r * 1.25f, intArrayOf(argb(alpha, 0xFFFFFF), argb(alpha, color), argb(alpha, darker(color)), argb(alpha * 0.9f, 0x0A0E1A)),
            floatArrayOf(0f, 0.28f, 0.75f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, paint)

        // A slow sweep of light round the rim, faster while thinking.
        val spin = t * when (phase) { Phase.Thinking -> 380f; Phase.Listening -> 160f; else -> 40f }
        ring.strokeWidth = (if (active) 3.2f else 2f) * density
        val m = android.graphics.Matrix().apply { setRotate(spin, cx, cy) }
        ring.shader = SweepGradient(cx, cy, intArrayOf(Color.TRANSPARENT, argb(alpha, accent), argb(alpha, color), Color.TRANSPARENT), floatArrayOf(0f, 0.25f, 0.5f, 0.75f)).apply { setLocalMatrix(m) }
        rect.set(cx - r * 1.18f, cy - r * 1.18f, cx + r * 1.18f, cy + r * 1.18f)
        c.drawArc(rect, 0f, 360f, false, ring)
        ring.shader = null

        if (guarded) {
            ring.strokeWidth = 2f * density
            ring.color = argb(alpha * 0.9f, 0xFFB020)
            c.drawCircle(cx, cy, r * 1.32f, ring)
        }
    }

    private fun darker(rgb: Int): Int {
        val r = ((rgb shr 16) and 0xFF) / 3; val g = ((rgb shr 8) and 0xFF) / 3; val b = (rgb and 0xFF) / 3
        return (r shl 16) or (g shl 8) or b
    }
}

/** Puts [OrbView] over other apps, when "Display over other apps" is allowed. */
object FloatingOrb {
    interface Actions {
        fun onTap()
        fun onDoubleTap()
        fun onHide()
        fun onMoved(side: Int, height: Float)
    }

    private var view: OrbView? = null
    private var params: WindowManager.LayoutParams? = null

    fun allowed(context: Context) = Settings.canDrawOverlays(context)

    val isShown: Boolean get() = view != null

    @SuppressLint("ClickableViewAccessibility")
    fun show(context: Context, side: Int, height: Float, actions: Actions): OrbView? {
        view?.let { return it }
        if (!allowed(context)) return null
        val app = context.applicationContext
        val wm = app.getSystemService(WindowManager::class.java)
        val dm = app.resources.displayMetrics
        val size = (76 * dm.density).toInt()
        val lp = WindowManager.LayoutParams(
            size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (side == 0) (-size * 0.18f).toInt() else (dm.widthPixels - size * 0.82f).toInt()
            y = (dm.heightPixels * height.coerceIn(0.08f, 0.9f)).toInt()
            title = "JARVIS orb"
        }
        val v = OrbView(app)
        v.contentDescription = "JARVIS. Tap to talk."
        val gestures = GestureDetector(app, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean { actions.onTap(); return true }
            override fun onDoubleTap(e: MotionEvent): Boolean { actions.onDoubleTap(); return true }
            override fun onLongPress(e: MotionEvent) { if (!dragging) actions.onHide() }
        })
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y; dragging = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (!dragging && abs(dx) + abs(dy) > 12 * dm.density) dragging = true
                    if (dragging) { lp.x = startX + dx.toInt(); lp.y = startY + dy.toInt(); runCatching { wm.updateViewLayout(v, lp) } }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                    val s = if (lp.x + size / 2 < dm.widthPixels / 2) 0 else 1
                    lp.x = if (s == 0) (-size * 0.18f).toInt() else (dm.widthPixels - size * 0.82f).toInt()
                    lp.y = lp.y.coerceIn((dm.heightPixels * 0.06f).toInt(), (dm.heightPixels * 0.9f).toInt())
                    runCatching { wm.updateViewLayout(v, lp) }
                    actions.onMoved(s, lp.y.toFloat() / dm.heightPixels)
                    dragging = false
                    return@setOnTouchListener true
                }
            }
            if (!dragging) gestures.onTouchEvent(e)
            true
        }
        return runCatching { wm.addView(v, lp); view = v; params = lp; v.start(); android.util.Log.i("JarvisOrb", "orb shown"); v }
            .onFailure { android.util.Log.w("JarvisOrb", "orb failed", it) }.getOrNull()
    }

    @Volatile private var dragging = false

    fun hide(context: Context) {
        val v = view ?: return
        v.stop()
        runCatching { context.applicationContext.getSystemService(WindowManager::class.java).removeView(v) }
        view = null; params = null
        android.util.Log.i("JarvisOrb", "orb hidden")
    }

    fun update(phase: Phase, level: Float, color: Int, accent: Int, breaths: Float, guarded: Boolean) {
        val v = view ?: return
        v.phase = phase; v.level = level; v.color = color; v.accent = accent; v.breathsPerMin = breaths; v.guarded = guarded
    }

    /** Keeps the orb out of a screenshot JARVIS takes for screen sense. */
    fun setVisibleForCapture(visible: Boolean) { view?.visibility = if (visible) View.VISIBLE else View.INVISIBLE }
}
