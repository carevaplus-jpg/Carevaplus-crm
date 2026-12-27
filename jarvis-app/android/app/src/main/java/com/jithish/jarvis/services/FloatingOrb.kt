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
    /** A dark disc behind the light, so the orb reads on a white page too. */
    var backed = true

    private val density = resources.displayMetrics.density
    private var t = 0f
    private var smooth = 0f
    private var shown = 0f
    private var target = 1f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val dots = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheets = Array(4) { FloatArray(POINTS * 2) }
    private val count = IntArray(4)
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
            // 3.2.0: at rest it breathes for a few seconds and then stands still, with one breath now and then. A still picture costs nothing.
            if (phase == Phase.Idle && smooth < 0.01f && shown > 0.99f) { still += dt; if (still > 5f) { running = false; still = 0f; postDelayed(breathe, 14_000); return } } else still = 0f
            // It's always there over other apps, so it stays light: 30 pictures a second with the voice, 15 at rest.
            if (running) postOnAnimationDelayed({ if (running) Choreographer.getInstance().postFrameCallback(this) }, if (phase == Phase.Idle && smooth < 0.01f) 50 else 17)
        }
    }

    private var still = 0f
    private val breathe = Runnable { if (isShown) { still = 2.4f; start() } }
    /** Something changed: move again. */
    fun wake() { if (!running) { removeCallbacks(breathe); still = 0f; start() } }
    fun start() { if (!running) { running = true; lastFrame = 0L; Choreographer.getInstance().postFrameCallback(frame) } }
    fun stop() { running = false }
    /** For an orb that stands still: shows it whole, and turned a little further each time. */
    fun step() { shown = 1f; t += 0.35f; invalidate() }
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

        // 2.0.0: a small version of JARVIS's core: a glow that stays inside the view, a turning ball
        // of light points round a white-hot heart, two tilted orbits and a rim of light.
        val reach = minOf(minOf(w, h) / 2f, r * 1.9f)
        if (backed) {
            paint.color = Color.WHITE
            paint.shader = RadialGradient(cx, cy, r * 1.3f, intArrayOf(argb(alpha * 0.92f, 0x050B16), argb(alpha * 0.86f, 0x07101F), Color.TRANSPARENT), floatArrayOf(0f, 0.86f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, r * 1.3f, paint)
        }
        paint.color = Color.WHITE
        paint.shader = RadialGradient(cx, cy, reach, intArrayOf(argb(0.5f * alpha * (if (active) 1.3f else 1f), color), argb(0.13f * alpha, color), Color.TRANSPARENT),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, reach, paint)

        // Voice ripples while JARVIS speaks.
        if (phase == Phase.Speaking || smooth > 0.05f) {
            ring.shader = null
            for (k in 0 until 3) {
                val p = ((t * 0.9f + k / 3f) % 1f)
                ring.strokeWidth = 1.6f * density
                ring.color = argb((1f - p) * 0.55f * alpha * (0.4f + smooth), color)
                c.drawCircle(cx, cy, minOf(reach, r * (1.05f + p * 0.9f)), ring)
            }
        }

        val turn = t * when (phase) { Phase.Thinking -> 2.6f; Phase.Listening -> 1.2f; Phase.Speaking -> 0.9f; else -> 0.35f }
        val tilt = 0.42f
        // The points go to the screen in four sheets, far to near, so a picture takes four drawings and not ninety.
        count.fill(0)
        for (k in 0 until POINTS) {
            val yy = 1f - 2f * (k + 0.5f) / POINTS
            val rad = kotlin.math.sqrt(1f - yy * yy)
            val a = k * 2.399963f + turn
            val x = rad * cos(a); val z = rad * sin(a)
            val y2 = yy * cos(tilt) - z * sin(tilt); val near = (yy * sin(tilt) + z * cos(tilt) + 1f) / 2f
            val out = r * (0.92f + 0.10f * smooth * sin(a * 3f + t * 9f))
            val q = (near * 4).toInt().coerceIn(0, 3); val i = count[q]; count[q] = i + 2
            sheets[q][i] = cx + x * out; sheets[q][i + 1] = cy + y2 * out
        }
        dots.strokeCap = Paint.Cap.ROUND
        for (q in 0..3) {
            val near = 0.2f + 0.26f * q
            dots.color = argb(alpha * (0.18f + 0.82f * near * near), if (q == 3) lighter(color) else color)
            dots.strokeWidth = 2f * (0.5f + 0.95f * near) * density * (r / (24f * density)).coerceIn(0.6f, 1.4f)
            c.drawPoints(sheets[q], 0, count[q], dots)
        }

        // The heart.
        val heart = r * (0.50f + 0.18f * smooth + 0.03f * breath)
        paint.color = Color.WHITE
        paint.shader = RadialGradient(cx, cy, heart, intArrayOf(argb(alpha, 0xFFFFFF), argb(alpha * 0.95f, lighter(color)), argb(alpha * 0.5f, color), Color.TRANSPARENT),
            floatArrayOf(0f, 0.28f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, heart, paint)
        paint.shader = null

        // Two orbits, seen at an angle, and the rim; all faster while thinking.
        val spin = t * when (phase) { Phase.Thinking -> 380f; Phase.Listening -> 160f; else -> 40f }
        ring.shader = null
        for (k in 0..1) {
            c.save()
            c.rotate(if (k == 0) -24f + 6f * sin(t * 0.5f) else 38f, cx, cy)
            c.scale(1f, 0.32f, cx, cy)
            ring.strokeWidth = 1.5f * density
            ring.color = argb(alpha * 0.85f, if (k == 0) lighter(color) else accent)
            rect.set(cx - r * 1.12f, cy - r * 1.12f, cx + r * 1.12f, cy + r * 1.12f)
            c.drawArc(rect, spin * (if (k == 0) 1f else -0.7f), if (k == 0) 210f else 130f, false, ring)
            c.restore()
        }
        ring.strokeWidth = (if (active) 2.4f else 1.5f) * density
        val m = android.graphics.Matrix().apply { setRotate(spin, cx, cy) }
        ring.color = Color.WHITE
        ring.shader = SweepGradient(cx, cy, intArrayOf(Color.TRANSPARENT, argb(alpha, lighter(color)), argb(alpha, color), Color.TRANSPARENT), floatArrayOf(0f, 0.25f, 0.5f, 0.75f)).apply { setLocalMatrix(m) }
        rect.set(cx - r * 1.24f, cy - r * 1.24f, cx + r * 1.24f, cy + r * 1.24f)
        c.drawArc(rect, 0f, 360f, false, ring)
        ring.shader = null

        if (guarded) {
            ring.strokeWidth = 2f * density
            ring.color = argb(alpha * 0.9f, 0xFFB020)
            c.drawCircle(cx, cy, r * 1.32f, ring)
        }
    }

    /** Halfway to white. */
    private fun lighter(rgb: Int): Int {
        val r = (((rgb shr 16) and 0xFF) + 255) / 2; val g = (((rgb shr 8) and 0xFF) + 255) / 2; val b = ((rgb and 0xFF) + 255) / 2
        return (r shl 16) or (g shl 8) or b
    }

    private companion object { const val POINTS = 90 }
}

/** 2.0.0: the glass panel JARVIS uses over other apps: deep blue, lit from the top, with a rim of light. */
class HoloPanel(private val dp: Float, private val radius: Float, private val rim: Int = Color.rgb(82, 216, 255)) : android.graphics.drawable.Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val box = RectF()
    override fun onBoundsChange(b: android.graphics.Rect) {
        box.set(b.left + dp, b.top + dp, b.right - dp, b.bottom - dp)
        fill.shader = android.graphics.LinearGradient(box.left, box.top, box.right, box.bottom, intArrayOf(Color.argb(246, 18, 46, 74), Color.argb(246, 9, 20, 38), Color.argb(246, 5, 10, 22)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        line.strokeWidth = 1.4f * dp
        line.shader = android.graphics.LinearGradient(box.left, box.top, box.right, box.bottom, intArrayOf(rim, Color.argb(70, Color.red(rim), Color.green(rim), Color.blue(rim)), Color.argb(150, 139, 108, 255)), null, Shader.TileMode.CLAMP)
    }
    override fun draw(c: Canvas) { c.drawRoundRect(box, radius * dp, radius * dp, fill); c.drawRoundRect(box, radius * dp, radius * dp, line) }
    override fun setAlpha(alpha: Int) { fill.alpha = alpha; line.alpha = alpha }
    override fun setColorFilter(filter: android.graphics.ColorFilter?) { fill.colorFilter = filter; line.colorFilter = filter }
    @Deprecated("Android asks for it") override fun getOpacity() = PixelFormat.TRANSLUCENT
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
    fun bounds(): android.graphics.Rect? { val p = params ?: return null; if (view == null) return null; return android.graphics.Rect(p.x, p.y, p.x + p.width, p.y + p.height) }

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
        v.stop(); v.handler?.removeCallbacksAndMessages(null)
        runCatching { context.applicationContext.getSystemService(WindowManager::class.java).removeView(v) }
        view = null; params = null
        android.util.Log.i("JarvisOrb", "orb hidden")
    }

    fun update(phase: Phase, level: Float, color: Int, accent: Int, breaths: Float, guarded: Boolean) {
        val v = view ?: return
        if (phase != v.phase || level > 0.02f || guarded != v.guarded || color != v.color) v.wake()
        v.phase = phase; v.level = level; v.color = color; v.accent = accent; v.breathsPerMin = breaths; v.guarded = guarded
    }

    /** Keeps the orb out of a screenshot JARVIS takes for screen sense. */
    fun setVisibleForCapture(visible: Boolean) { view?.visibility = if (visible) View.VISIBLE else View.INVISIBLE }
}
