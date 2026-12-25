package com.jithish.jarvis.services

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.os.Build
import android.provider.Settings
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.jithish.jarvis.engine.Phase
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 0.6.0: a Siri-style glow over whatever is on screen while JARVIS listens, thinks and talks.
 * Bands of warm and cool colour flow round the screen edge and swell with your voice and
 * JARVIS's, with a small glass caption at the bottom. It's our own drawing, not Apple's, and it
 * never takes your taps: the app underneath keeps working.
 */
class SiriGlowView(context: Context) : View(context) {
    var phase: Phase = Phase.Idle
    var level = 0f
    var caption = ""
    /** 0 hidden to 1 fully shown; animated in and out. */
    private var shown = 0f
    private var target = 0f
    private var smooth = 0f
    private var t = 0f
    private val density = resources.displayMetrics.density

    private val colors = intArrayOf(
        Color.rgb(255, 138, 61), Color.rgb(255, 79, 163), Color.rgb(142, 91, 255),
        Color.rgb(61, 139, 255), Color.rgb(61, 224, 255), Color.rgb(255, 138, 61),
    )
    private val band = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillRim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * density; color = Color.argb(90, 255, 255, 255) }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 15f * density; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val matrix = Matrix()
    private val rect = RectF()
    // A frame-by-frame loop (not an animator), so it still moves when the phone's animations are turned off.
    private var running = false
    private val frame = object : android.view.Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            step()
            if (running) android.view.Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun show(on: Boolean) {
        if ((if (on) 1f else 0f) != target) android.util.Log.i("JarvisGlow", if (on) "show" else "hide")
        target = if (on) 1f else 0f
        if (on && !running) { running = true; visibility = VISIBLE; android.view.Choreographer.getInstance().postFrameCallback(frame) }
    }

    private fun step() {
        t += 1f / 60f
        shown += (target - shown) * 0.12f
        val lv = level.coerceIn(0f, 1f)
        smooth = if (lv > smooth) smooth + (lv - smooth) * 0.5f else smooth * 0.9f + lv * 0.1f
        if (target == 0f && shown < 0.01f) { shown = 0f; running = false; visibility = GONE } else visibility = VISIBLE
        invalidate()
    }

    override fun onDetachedFromWindow() { running = false; super.onDetachedFromWindow() }

    private var lastLog = 0L

    override fun onDraw(c: Canvas) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastLog > 1000) { lastLog = now; android.util.Log.i("JarvisGlow", "draw shown=$shown target=$target size=${width}x$height hw=${c.isHardwareAccelerated}") }
        if (shown <= 0f) return
        val w = width.toFloat(); val h = height.toFloat()
        val speed = when (phase) { Phase.Thinking -> 240f; Phase.Speaking -> 120f; else -> 80f }
        val spin = t * speed
        // A slow breathing even in silence, so it always looks alive.
        val breath = 0.5f + 0.5f * sin(t * 2.2f)
        val swell = 0.55f + smooth * 1.1f + breath * 0.15f
        val corner = 44f * density
        matrix.setRotate(spin, w / 2, h / 2)
        val shader = SweepGradient(w / 2, h / 2, colors, null).apply { setLocalMatrix(matrix) }
        band.shader = shader
        // Wide and faint to narrow and bright passes make a soft, glowing band.
        // 0.7.0: soft edges from many faint strokes instead of a blur filter, which some phones'
        // renderers skip, leaving the glow invisible.
        band.maskFilter = null
        for ((width, alpha) in listOf(54f to 0.07f, 44f to 0.09f, 34f to 0.12f, 26f to 0.16f, 18f to 0.24f, 11f to 0.42f, 6f to 0.7f, 3f to 1f)) {
            val sw = width * density * swell
            band.strokeWidth = sw
            band.alpha = (255 * alpha * shown).toInt().coerceIn(0, 255)
            rect.set(0f, 0f, w, h)
            c.drawRoundRect(rect, corner, corner, band)
        }
        // The caption: a small glass pill near the bottom.
        val line = caption.ifBlank { when (phase) { Phase.Listening -> "Listening"; Phase.Thinking -> "Thinking"; Phase.Speaking -> "JARVIS"; else -> "" } }
        if (line.isNotBlank()) {
            val maxW = w - 64f * density
            val shownText = TextUtils.ellipsize(line, text, maxW - 36f * density, TextUtils.TruncateAt.START).toString()
            val tw = min(maxW, text.measureText(shownText) + 36f * density)
            val ph = 44f * density
            val left = (w - tw) / 2; val top = h - ph - 72f * density
            rect.set(left, top, left + tw, top + ph)
            pill.color = Color.argb((170 * shown).toInt(), 18, 20, 30)
            c.drawRoundRect(rect, ph / 2, ph / 2, pill)
            c.drawRoundRect(rect, ph / 2, ph / 2, pillRim)
            text.alpha = (255 * shown).toInt()
            c.drawText(shownText, left + 18f * density, top + ph / 2 + text.textSize / 3, text)
        }
    }
}

/** Puts [SiriGlowView] over other apps, when the owner has allowed "Display over other apps". */
object SiriGlow {
    private var view: SiriGlowView? = null

    fun allowed(context: Context) = Settings.canDrawOverlays(context)

    fun update(context: Context, visible: Boolean, phase: Phase, level: Float, caption: String) {
        if (!visible) { view?.show(false); return }
        if (!allowed(context)) return
        val v = view ?: runCatching {
            val wm = context.getSystemService(WindowManager::class.java)
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                // Android 12+ blocks touches through mostly-opaque overlays; ours is see-through, and it says so.
                if (Build.VERSION.SDK_INT >= 31) alpha = 0.8f
                title = "JARVIS glow"
            }
            SiriGlowView(context.applicationContext).also { wm.addView(it, lp); view = it; android.util.Log.i("JarvisGlow", "glow window added") }
        }.onFailure { android.util.Log.w("JarvisGlow", "glow window failed", it) }.getOrNull() ?: return
        v.phase = phase; v.level = level; v.caption = caption
        v.show(true)
    }
}
