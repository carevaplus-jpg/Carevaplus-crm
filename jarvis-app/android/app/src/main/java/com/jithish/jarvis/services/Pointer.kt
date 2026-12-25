package com.jithish.jarvis.services

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/*
 * 3.3.0: JARVIS's own cursor. A black arrow with a white rim that leans into its way, trails a little light,
 * turns into a text bar over a box it types in, and says beside it what it's doing. Each part is drawn once
 * and then only moved, so a phone hardly notices it.
 */

/** The arrow, or the text bar while it types. The tip is the middle it turns round. */
internal class Arrow(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density
    private val arrow = Path().apply { moveTo(0f, 0f); lineTo(0.6f, 20.4f); lineTo(5.3f, 16.1f); lineTo(9.1f, 24.6f); lineTo(12.9f, 22.9f); lineTo(9.2f, 14.6f); lineTo(15.4f, 14.1f); close() }
    private val bar = Path().apply { moveTo(-4f, -11f); quadTo(-0.6f, -11f, 0f, -8.4f); quadTo(0.6f, -11f, 4f, -11f); moveTo(0f, -8.4f); lineTo(0f, 8.4f); moveTo(-4f, 11f); quadTo(-0.6f, 11f, 0f, 8.4f); quadTo(0.6f, 11f, 4f, 11f) }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE; strokeWidth = 3.4f; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND; setShadowLayer(3.2f, 0.6f, 1.7f, Color.argb(120, 0, 0, 0)) }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.FILL_AND_STROKE; strokeWidth = 0.9f; strokeJoin = Paint.Join.ROUND }
    private val thin = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 2f; strokeCap = Paint.Cap.ROUND }
    var typing = false; set(v) { if (field != v) { field = v; invalidate() } }
    init { setLayerType(LAYER_TYPE_HARDWARE, null); pivotX = PAD * dp; pivotY = PAD * dp }
    override fun onDraw(c: Canvas) {
        c.translate(PAD * dp, PAD * dp); c.scale(dp * SIZE, dp * SIZE)
        if (typing) { rim.strokeWidth = 5f; c.drawPath(bar, rim); c.drawPath(bar, thin) } else { rim.strokeWidth = 3.4f; c.drawPath(arrow, rim); c.drawPath(arrow, body) }
    }
    companion object { const val PAD = 18f; const val SIZE = 1.18f; const val BOX = 58f }
}

/** The soft light under the arrow. It breathes while JARVIS thinks. */
internal class Halo(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var breath: ObjectAnimator? = null
    init { setLayerType(LAYER_TYPE_HARDWARE, null); alpha = 0f }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { paint.shader = RadialGradient(w / 2f, h / 2f, w / 2f, intArrayOf(Color.argb(150, 160, 84, 255), Color.argb(64, 140, 62, 255), Color.TRANSPARENT), floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP) }
    override fun onDraw(c: Canvas) = c.drawCircle(width / 2f, height / 2f, width / 2f, paint)
    fun breathe(on: Boolean) {
        if (on == (breath != null)) return
        breath?.cancel(); breath = null
        if (on) breath = ObjectAnimator.ofPropertyValuesHolder(this, android.animation.PropertyValuesHolder.ofFloat(SCALE_X, 0.72f, 1.18f), android.animation.PropertyValuesHolder.ofFloat(SCALE_Y, 0.72f, 1.18f)).apply { duration = 760; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE; interpolator = android.view.animation.AccelerateDecelerateInterpolator(); start() }
        else animate().scaleX(0.8f).scaleY(0.8f).setDuration(160).start()
    }
    override fun onDetachedFromWindow() { breath?.cancel(); breath = null; super.onDetachedFromWindow() }
}

/** The light the arrow leaves behind for a tenth of a second, thin at its end. */
internal class Tail(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density
    private val xs = FloatArray(MOST); private val ys = FloatArray(MOST); private val at = LongArray(MOST); private var n = 0
    private val shape = Path(); private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(128, 158, 84, 255) }
    fun add(x: Float, y: Float) { if (n == MOST) { System.arraycopy(xs, 1, xs, 0, n - 1); System.arraycopy(ys, 1, ys, 0, n - 1); System.arraycopy(at, 1, at, 0, n - 1); n-- }; xs[n] = x; ys[n] = y; at[n] = SystemClock.uptimeMillis(); n++; invalidate() }
    fun clear() { if (n > 0) { n = 0; invalidate() } }
    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis(); var from = 0; while (from < n && now - at[from] > LIFE) from++
        if (n - from < 2) { if (n > 0 && from >= n - 1) n = 0; return }
        shape.rewind(); val back = n - 1; val count = back - from
        // Down one side and back up the other, wide at the arrow and nothing at the end.
        fun side(i: Int, s: Int): Pair<Float, Float> { val a = max(from, i - 1); val b = min(back, i + 1); val dx = xs[b] - xs[a]; val dy = ys[b] - ys[a]; val l = hypot(dx, dy).coerceAtLeast(0.001f); val w = 5.5f * dp * (i - from) / count * s; return xs[i] - dy / l * w to ys[i] + dx / l * w }
        shape.moveTo(xs[from], ys[from])
        for (i in from + 1..back) side(i, 1).let { shape.lineTo(it.first, it.second) }
        for (i in back downTo from + 1) side(i, -1).let { shape.lineTo(it.first, it.second) }
        shape.close(); c.drawPath(shape, paint)
        postInvalidateOnAnimation()
    }
    private companion object { const val MOST = 14; const val LIFE = 130L }
}

/** The frame that closes round what's about to be touched. */
internal class Lock(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.4f * dp; color = Color.rgb(150, 74, 255) }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4.8f * dp; color = Color.argb(170, 255, 255, 255) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(30, 150, 74, 255) }
    private val r = RectF()
    init { alpha = 0f }
    override fun onDraw(c: Canvas) { val q = 3 * dp; r.set(q, q, width - q, height - q); val k = min(14 * dp, height / 2f); c.drawRoundRect(r, k, k, fill); c.drawRoundRect(r, k, k, edge); c.drawRoundRect(r, k, k, line) }
}

/** The ring that spreads from a tap, and the one that runs down before a message goes. */
internal class Ripple(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(70, 150, 80, 255) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.6f * dp; color = Color.rgb(168, 96, 255); strokeCap = Paint.Cap.ROUND }
    private val pale = Paint(line).apply { color = Color.argb(200, 255, 255, 255); strokeWidth = 5f * dp }
    private var left = 0f; private var down: ValueAnimator? = null
    init { alpha = 0f }
    fun countdown(ms: Long) {
        down?.cancel(); down = null; animate().cancel()
        if (ms <= 0) { left = 0f; alpha = 0f; return }
        scaleX = 1f; scaleY = 1f; alpha = 1f
        down = ValueAnimator.ofFloat(1f, 0f).apply { duration = ms; interpolator = LinearInterpolator(); addUpdateListener { left = it.animatedValue as Float; invalidate() }; start() }
    }
    val counting get() = down != null
    override fun onDraw(c: Canvas) {
        val r = width / 2f - 4 * dp
        if (left > 0f) { c.drawCircle(width / 2f, height / 2f, r, fill); c.drawCircle(width / 2f, height / 2f, r, pale); c.drawArc(4 * dp, 4 * dp, width - 4 * dp, height - 4 * dp, -90f, 360f * left, false, line) }
        else { c.drawCircle(width / 2f, height / 2f, r, fill); c.drawCircle(width / 2f, height / 2f, r, line) }
    }
    override fun onDetachedFromWindow() { down?.cancel(); super.onDetachedFromWindow() }
}

/** The few words beside the arrow. With [busy], three dots that take turns. */
internal class Caption(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density
    private val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(236, 14, 12, 20) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * dp; color = Color.argb(150, 178, 120, 255) }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 13f * dp; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(200, 160, 255) }
    private val r = RectF(); private var from = 0L
    var words = ""; private set
    private var busy = false; private var shown = 0f
    var wide = 0f; private set
    val tall = 30f * dp
    init { alpha = 0f }
    fun say(text: String, busy: Boolean) {
        if (text == words && busy == this.busy) return
        val t = if (ink.measureText(text) <= 210 * dp) text else text.take(ink.breakText(text, true, 200 * dp, null)).trim() + "…"
        if (busy && !this.busy) from = SystemClock.uptimeMillis()
        words = t; this.busy = busy; val to = ink.measureText(t) + (if (busy) 46 else 24) * dp
        // The pill stretches to its new words instead of jumping.
        if (alpha < 0.05f || wide == 0f) wide = to else ValueAnimator.ofFloat(wide, to).apply { duration = 140; interpolator = DecelerateInterpolator(); addUpdateListener { wide = it.animatedValue as Float; invalidate() } }.start()
        shown = 0f; ValueAnimator.ofFloat(0f, 1f).apply { duration = 130; addUpdateListener { shown = it.animatedValue as Float; invalidate() } }.start()
        contentDescription = t; invalidate()
    }
    override fun onDraw(c: Canvas) {
        if (words.isEmpty()) return
        r.set(dp, dp, wide - dp, tall - dp); c.drawRoundRect(r, tall / 2, tall / 2, back); c.drawRoundRect(r, tall / 2, tall / 2, line)
        ink.alpha = (shown * 255).toInt(); c.save(); c.clipRect(r); c.drawText(words, 12 * dp, tall / 2 + 4.6f * dp, ink); c.restore()
        if (busy) { val s = (SystemClock.uptimeMillis() - from) / 180f; val x0 = wide - 27 * dp
            for (i in 0..2) { val k = ((s - i * 0.8f) % 5f).let { if (it in 0f..2f) 1f - kotlin.math.abs(it - 1f) else 0f }; dot.alpha = (90 + 165 * k).toInt(); c.drawCircle(x0 + i * 7 * dp, tall / 2 - 1.6f * dp * k, 2.1f * dp, dot) }
            postInvalidateDelayed(50) }
    }
}
