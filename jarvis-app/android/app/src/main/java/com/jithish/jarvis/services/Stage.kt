package com.jithish.jarvis.services

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.PowerManager
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import com.jithish.jarvis.core.Ink
import com.jithish.jarvis.core.InkMark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * 3.2.0: what the owner sees while JARVIS works in other apps: a purple light round the edge, a black
 * arrow that glides to what it's about to touch, and anything it writes or draws. One glass pane over
 * everything that never takes a touch, so the app under it and the Stop button always work.
 */

/**
 * A band of light round the edge of the screen. The glow is worked out once and kept as a small
 * picture; after that each frame only colours four thin strips, so it costs next to nothing.
 */
class EdgeBand(private val colors: IntArray) {
    private var mask: Bitmap? = null
    private var w = 0; private var h = 0; private var deep = 0f
    private var shader: SweepGradient? = null
    private val matrix = Matrix()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val src = Rect(); private val dst = RectF(); private val rim = RectF()

    private fun prepare(width: Int, height: Int, dp: Float) {
        if (mask != null && w == width && h == height) return
        w = width; h = height; deep = 58f * dp
        val mw = (width / SMALL).coerceAtLeast(8); val mh = (height / SMALL).coerceAtLeast(8); val px = IntArray(mw * mh); val s = dp / SMALL
        val r = CORNER * s; val reach = 58f * s
        for (y in 0 until mh) { val dy = max(0f, max(r - y, y - (mh - 1 - r))); val ey = min(y, mh - 1 - y).toFloat()
            var x = 0
            while (x < mw) {
                val ex = min(x, mw - 1 - x).toFloat()
                if (min(ex, ey) > reach + r) { x = max(x + 1, mw - 2 - (reach + r).toInt()); continue }
                val dx = max(0f, max(r - x, x - (mw - 1 - r)))
                // How far inside the rounded edge this point is, in dp.
                val d = (if (dx > 0f && dy > 0f) r - hypot(dx, dy) else min(ex, ey)) / s
                val a = if (d < 0f) 1f else 0.62f * exp(-d / 5.5f) + 0.42f * exp(-(d / 23f) * (d / 23f))
                px[y * mw + x] = (a.coerceIn(0f, 1f) * 255).toInt() shl 24
                x++
            }
        }
        mask = Bitmap.createBitmap(px, mw, mh, Bitmap.Config.ARGB_8888).let { b -> b.extractAlpha().also { b.recycle() } }
        shader = SweepGradient(width / 2f, height / 2f, colors, null)
        paint.shader = shader; line.shader = shader
    }

    /** [swell] 0 to 1: how far the light reaches in. */
    fun draw(c: Canvas, width: Int, height: Int, dp: Float, spin: Float, alpha: Float, swell: Float) {
        if (width < 8 || height < 8 || alpha <= 0f) return
        prepare(width, height, dp)
        val m = mask ?: return
        matrix.setRotate(spin, width / 2f, height / 2f); shader?.setLocalMatrix(matrix)
        paint.alpha = (alpha * 255).toInt().coerceIn(0, 255)
        val out = (1f - swell.coerceIn(0f, 1f)) * 15f * dp
        val sx = (width + 2 * out) / m.width; val sy = (height + 2 * out) / m.height
        val tx = (deep / SMALL).toInt().coerceIn(1, m.width / 2); val ty = (deep / SMALL).toInt().coerceIn(1, m.height / 2)
        fun strip(l: Int, t: Int, r: Int, b: Int) { src.set(l, t, r, b); dst.set(l * sx - out, t * sy - out, r * sx - out, b * sy - out); c.drawBitmap(m, src, dst, paint) }
        strip(0, 0, m.width, ty); strip(0, m.height - ty, m.width, m.height); strip(0, ty, tx, m.height - ty); strip(m.width - tx, ty, m.width, m.height - ty)
        // One crisp line right at the edge.
        line.alpha = paint.alpha; line.strokeWidth = 3.2f * dp
        rim.set(0f, 0f, width.toFloat(), height.toFloat()); c.drawRoundRect(rim, CORNER * dp, CORNER * dp, line)
    }

    private companion object { const val SMALL = 4; const val CORNER = 40f }
}

/** The purple light. It turns slowly, so 20 pictures a second do once it's up, and stands still on a phone that's saving battery. */
private class EdgeLight(context: Context) : View(context) {
    private val band = EdgeBand(intArrayOf(Color.rgb(139, 61, 255), Color.rgb(214, 92, 255), Color.rgb(104, 58, 255), Color.rgb(176, 122, 255), Color.rgb(88, 40, 230), Color.rgb(222, 140, 255), Color.rgb(139, 61, 255)))
    private val dp = resources.displayMetrics.density
    private val calm = context.getSystemService(PowerManager::class.java).isPowerSaveMode
    private var shown = 0f; private var target = 0f; private var t = 0f; private var last = 0L; private var running = false; private var flash = 0f
    var gone: () -> Unit = {}
    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(n: Long) {
            if (!running) return
            // The job comes first: on a phone that's falling behind, the light takes fewer pictures and leaves the time to the app being opened.
            if (last != 0L) late += ((n - last - due) / 1e6f - 17f).coerceIn(0f, 150f).let { (it - late) * (if (it > late) 0.5f else 0.2f) }
            val dt = if (last == 0L) 0.033f else ((n - last) / 1e9f).coerceIn(0.001f, 0.25f); last = n
            t += dt; shown += (target - shown) * min(1f, dt * 7f); flash = max(0f, flash - dt * 1.6f)
            if (target == 0f && shown < 0.015f) { shown = 0f; running = false; visibility = GONE; gone(); return }
            invalidate()
            due = (if (shown > 0.97f && target == 1f && flash == 0f) 46_000_000L else 30_000_000L) + (late * 3f).toLong().coerceAtMost(200) * 1_000_000L
            if (calm && flash == 0f && kotlin.math.abs(target - shown) < 0.01f) { running = false; return }
            Choreographer.getInstance().postFrameCallbackDelayed(this, (due / 1_000_000L - 12).coerceAtLeast(0))
        }
    }
    /** How far behind the phone is, in ms, and when the next picture is due after the last. */
    private var late = 0f; private var due = 30_000_000L
    fun show(on: Boolean) { target = if (on) 1f else 0f; if (on) { visibility = VISIBLE } else { flash = 0.6f }; if (!running) { running = true; last = 0L; Choreographer.getInstance().postFrameCallback(frame) } }
    val lit get() = target > 0f
    override fun onDetachedFromWindow() { running = false; super.onDetachedFromWindow() }
    override fun onDraw(c: Canvas) = band.draw(c, width, height, dp, t * 46f, shown * (0.86f + 0.14f * sin(t * 2.1f)) + flash * shown * 0.2f, 0.62f + 0.22f * sin(t * 1.7f) + flash * 0.4f)
}

/** JARVIS's own arrow: black with a white rim, so it shows on any page. Drawn once; only moved after that. */
private class Arrow(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density
    private val shape = Path().apply { moveTo(0f, 0f); lineTo(0.6f, 20.4f); lineTo(5.3f, 16.1f); lineTo(9.1f, 24.6f); lineTo(12.9f, 22.9f); lineTo(9.2f, 14.6f); lineTo(15.4f, 14.1f); close() }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE; strokeWidth = 3.4f; strokeJoin = Paint.Join.ROUND; setShadowLayer(3.2f, 0.6f, 1.7f, Color.argb(120, 0, 0, 0)) }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.FILL_AND_STROKE; strokeWidth = 0.9f; strokeJoin = Paint.Join.ROUND }
    init { setLayerType(LAYER_TYPE_HARDWARE, null) }
    override fun onDraw(c: Canvas) { c.translate(PAD * dp, PAD * dp); c.scale(dp * SIZE, dp * SIZE); c.drawPath(shape, rim); c.drawPath(shape, body) }
    companion object { const val PAD = 6f; const val SIZE = 1.18f; const val BOX = 44f }
}

/** The ring that spreads from a tap. */
private class Ripple(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(70, 150, 80, 255) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.6f * dp; color = Color.rgb(168, 96, 255) }
    init { setLayerType(LAYER_TYPE_HARDWARE, null); alpha = 0f }
    override fun onDraw(c: Canvas) { val r = width / 2f - 2 * dp; c.drawCircle(width / 2f, height / 2f, r, fill); c.drawCircle(width / 2f, height / 2f, r, line) }
}

/** What JARVIS writes and draws, stroke by stroke, like a marker on glass: purple with a white edge, readable on any page. */
private class Glass(context: Context) : View(context) {
    private class Item(val path: Path?, val text: StaticLayout?, val halo: StaticLayout?, val x: Float, val y: Float, val tied: Boolean) { var done = 0f; val len = path?.let { p -> var n = 0f; val m = PathMeasure(p, false); do n += m.length while (m.nextContour()); n } ?: 0f; val part = Path() }
    private val dp = resources.displayMetrics.density
    private val items = mutableListOf<Item>()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 5f * dp; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = INK }
    private val edge = Paint(ink).apply { strokeWidth = 9.5f * dp; color = Color.argb(235, 255, 255, 255) }
    val empty get() = items.isEmpty()

    /** Goes along [path] from start to end; [pen] hears where the tip is. */
    suspend fun draw(path: Path, tied: Boolean, pen: (Float, Float) -> Unit) { val i = Item(path, null, null, 0f, 0f, tied); items += i; val at = FloatArray(2); val m = PathMeasure()
        grow((260 + i.len / dp * 0.75f).toLong().coerceAtMost(1100)) { f -> i.done = f; var left = i.len * f; m.setPath(path, false); while (left > m.length && m.nextContour()) left -= m.length; m.getPosTan(min(left, m.length), at, null); pen(at[0], at[1]) } }

    suspend fun write(words: String, x: Float, y: Float, wide: Int, size: Float, tied: Boolean, pen: (Float, Float) -> Unit) {
        fun paint(halo: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size * dp; typeface = HAND; color = if (halo) Color.argb(240, 255, 255, 255) else INK; if (halo) { style = Paint.Style.FILL_AND_STROKE; strokeWidth = 5.5f * dp; strokeJoin = Paint.Join.ROUND } }
        fun set(p: TextPaint) = StaticLayout.Builder.obtain(words, 0, words.length, p, wide).setAlignment(if (tied) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_CENTER).setLineSpacing(2 * dp, 1f).setMaxLines(8).setEllipsize(android.text.TextUtils.TruncateAt.END).build()
        val t = set(paint(false)); val i = Item(null, t, set(paint(true)), x, y, tied); items += i
        val all = (0 until t.lineCount).sumOf { t.getLineWidth(it).toDouble() }.toFloat().coerceAtLeast(1f)
        grow((words.length * 42L).coerceIn(420, 2600)) { f -> i.done = f; var left = all * f; for (n in 0 until t.lineCount) { val w = t.getLineWidth(n); if (left <= w || n == t.lineCount - 1) { pen(x + t.getLineLeft(n) + min(left, w), y + t.getLineBottom(n) - size * dp * 0.3f + 3 * dp * sin(f * words.length * 2.1f)); break }; left -= w } }
    }

    fun height(words: String, wide: Int, size: Float): Int = StaticLayout.Builder.obtain(words, 0, words.length, TextPaint().apply { textSize = size * dp; typeface = HAND }, wide).setLineSpacing(2 * dp, 1f).setMaxLines(8).build().height

    private suspend fun grow(ms: Long, step: (Float) -> Unit) = play(ValueAnimator.ofFloat(0f, 1f).apply { duration = ms; interpolator = PathInterpolator(0.35f, 0f, 0.5f, 1f); addUpdateListener { step(it.animatedValue as Float); invalidate() } }, ms)

    /** [tied]: only what points at something on the page. */
    fun wipe(tied: Boolean) { if (tied) items.removeAll { it.tied } else items.clear(); invalidate() }

    override fun onDraw(c: Canvas) {
        for (i in items) {
            if (i.path != null) { val p = if (i.done >= 1f) i.path else i.part.apply { rewind(); val m = PathMeasure(i.path, false); var left = i.len * i.done; do { if (left <= 0f) break; m.getSegment(0f, min(left, m.length), this, true); left -= m.length } while (m.nextContour()) }; c.drawPath(p, edge); c.drawPath(p, ink) }
            else i.text?.let { t ->
                var left = (0 until t.lineCount).sumOf { t.getLineWidth(it).toDouble() }.toFloat() * i.done; c.save(); c.translate(i.x, i.y)
                for (layout in listOf(i.halo!!, t)) { var l = left; for (n in 0 until t.lineCount) { if (l <= 0f) break; val w = t.getLineWidth(n); c.save(); if (i.done < 1f) c.clipRect(t.getLineLeft(n) - 8 * dp, t.getLineTop(n) - 6 * dp, t.getLineLeft(n) + min(l, w) + (if (l >= w) 8 * dp else 0f), t.getLineBottom(n) + 6 * dp) else c.clipRect(-10 * dp, t.getLineTop(n) - 6 * dp, t.width + 10 * dp, t.getLineBottom(n) + 6 * dp); layout.draw(c); c.restore(); l -= w } }
                c.restore()
            }
        }
    }
    companion object { val INK = Color.rgb(124, 44, 232); private val HAND = Typeface.create("cursive", Typeface.BOLD) }
}

/** Runs an animation and waits for it, but never longer than it should take: some phones have animations switched off. */
private suspend fun play(a: Animator, ms: Long) { withTimeoutOrNull(ms + 400) { suspendCancellableCoroutine<Unit> { k -> a.addListener(object : AnimatorListenerAdapter() { override fun onAnimationEnd(x: Animator) { if (k.isActive) k.resume(Unit) } }); k.invokeOnCancellation { a.cancel() }; a.start() } } ?: a.end() }

class Stage(private val eyes: JarvisAccessibility) {
    private val dp = eyes.resources.displayMetrics.density
    private val wm = eyes.getSystemService(WindowManager::class.java)
    private val main = Handler(eyes.mainLooper)
    private var pane: FrameLayout? = null
    private var light: EdgeLight? = null; private var arrow: Arrow? = null; private var ripple: Ripple? = null; private var glass: Glass? = null
    private val here = IntArray(2)
    private var x = 0f; private var y = 0f
    val written: Boolean get() = glass?.empty == false
    private var clears = 0L

    private fun open(): Boolean {
        if (pane != null) return true
        val p = object : FrameLayout(eyes) { override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) { super.onLayout(ch, l, t, r, b); getLocationOnScreen(here) } }
        p.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS; p.clipChildren = false
        val lp = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START; title = "JARVIS stage"
            layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
        }
        if (runCatching { wm.addView(p, lp) }.isFailure) return false
        val all = FrameLayout.LayoutParams.MATCH_PARENT
        glass = Glass(eyes).also { p.addView(it, all, all) }
        light = EdgeLight(eyes).also { it.visibility = View.GONE; it.gone = { tidy() }; p.addView(it, all, all) }
        ripple = Ripple(eyes).also { p.addView(it, (54 * dp).toInt(), (54 * dp).toInt()) }
        arrow = Arrow(eyes).also { it.alpha = 0f; p.addView(it, (Arrow.BOX * dp).toInt(), (Arrow.BOX * dp).toInt()) }
        val m = eyes.resources.displayMetrics; x = m.widthPixels * 0.62f; y = m.heightPixels * 0.6f
        pane = p
        return true
    }

    /** Takes the pane away as soon as there's nothing on it. */
    private fun tidy() { if (light?.lit == true || written || (arrow?.alpha ?: 0f) > 0.01f) return; close() }
    fun close() { pane?.let { v -> runCatching { wm.removeView(v) } }; pane = null; light = null; arrow = null; ripple = null; glass = null }

    /** The purple light, on while JARVIS works. The arrow leaves with it. */
    fun work(on: Boolean) = main.post {
        if (on) { if (open()) light?.show(true) } else if (pane != null) { light?.show(false); arrow?.animate()?.alpha(0f)?.setDuration(260)?.withEndAction { tidy() }?.start() }
        android.util.Log.i("JarvisStage", if (on) "light on" else "light off")
    }

    private fun place(v: View, px: Float, py: Float, off: Float) { v.translationX = px - here[0] - off; v.translationY = py - here[1] - off }

    /** Glides to a place on the screen: quick over a long way, unhurried over a short one, and never in a dead straight line. */
    suspend fun glide(tx: Float, ty: Float) = withContext(Dispatchers.Main) {
        if (!open()) return@withContext
        val a = arrow ?: return@withContext; val off = Arrow.PAD * dp
        if (a.alpha < 0.05f) { place(a, x, y, off); a.scaleX = 1f; a.scaleY = 1f }
        a.animate().cancel(); a.alpha = 1f
        val far = hypot(tx - x, ty - y) / dp
        val ms = (190 + far * 0.36f).toLong().coerceIn(200, 440)
        play(AnimatorSet().apply { playTogether(
            ObjectAnimator.ofFloat(a, View.TRANSLATION_X, tx - here[0] - off).apply { interpolator = PathInterpolator(0.30f, 0.05f, 0.12f, 1f) },
            ObjectAnimator.ofFloat(a, View.TRANSLATION_Y, ty - here[1] - off).apply { interpolator = PathInterpolator(0.42f, 0f, 0.16f, 1f) }); duration = ms }, ms)
        x = tx; y = ty
        android.util.Log.i("JarvisStage", "arrow at ${tx.toInt()},${ty.toInt()} in $ms ms")
    }

    /** The press itself: the arrow dips and a ring spreads. It doesn't hold the tap up. */
    fun press(long: Boolean = false) = main.post {
        val a = arrow ?: return@post; val r = ripple ?: return@post
        a.pivotX = Arrow.PAD * dp; a.pivotY = Arrow.PAD * dp
        a.animate().scaleX(0.82f).scaleY(0.82f).setDuration(80).withEndAction { a.animate().scaleX(1f).scaleY(1f).setStartDelay(if (long) 500 else 0).setDuration(160).withEndAction(null).start() }.start()
        place(r, x, y, 27 * dp); r.animate().cancel(); r.scaleX = 0.25f; r.scaleY = 0.25f; r.alpha = 1f
        r.animate().scaleX(1.25f).scaleY(1.25f).alpha(0f).setDuration(if (long) 800 else 420).start()
    }

    /** Hides everything for a moment, for a picture JARVIS takes to think with. */
    fun hidden(on: Boolean) { pane?.visibility = if (on) View.INVISIBLE else View.VISIBLE }

    // ---------- writing and drawing ----------

    suspend fun put(ink: Ink, box: Rect?) = withContext(Dispatchers.Main) {
        if (!open()) return@withContext
        val g = glass ?: return@withContext; val m = eyes.resources.displayMetrics; val w = m.widthPixels.toFloat(); val h = max(m.heightPixels, pane!!.height).toFloat()
        val was = light?.lit == true; val seat = ++clears
        fun pen(px: Float, py: Float) { arrow?.let { a -> x = px + here[0]; y = py + here[1]; place(a, x, y, Arrow.PAD * dp) } }
        val b = box?.let { RectF(it).apply { offset(-here[0].toFloat(), -here[1].toFloat()) } }
        if (ink.mark == InkMark.WRITE || b == null) {
            val wide = (w - 56 * dp).toInt(); val size = when { ink.text.length < 24 -> 40f; ink.text.length < 70 -> 31f; else -> 24f }; val tall = g.height(ink.text, wide, size)
            val top = when { b != null -> if (b.bottom + tall + 30 * dp < h * 0.86f) b.bottom + 14 * dp else (b.top - tall - 14 * dp).coerceAtLeast(60 * dp); ink.where == "top" -> 92 * dp; ink.where == "bottom" -> h * 0.89f - tall; else -> (h - tall) * 0.42f }
            glide(28 * dp + here[0], top + size * dp + here[1]); g.write(ink.text, 28 * dp, top, wide, size, false, ::pen)
        } else {
            val path = when (ink.mark) { InkMark.CIRCLE -> ring(b, w); InkMark.BOX -> frame(b); InkMark.UNDERLINE -> under(b); InkMark.TICK -> tick(b, w); else -> dart(b, w, h) }
            val s = FloatArray(2); PathMeasure(path, false).getPosTan(0f, s, null); glide(s[0] + here[0], s[1] + here[1]); g.draw(path, true, ::pen)
            if (ink.text.isNotBlank()) { val wide = (w * 0.6f).toInt(); val size = 24f; val tall = g.height(ink.text, wide, size); val left = (if (ink.mark == InkMark.ARROW) s[0] - wide / 3f else b.left).coerceIn(14 * dp, w - wide - 14 * dp)
                val top = if (ink.mark == InkMark.ARROW) { if (s[1] > b.centerY()) s[1] + 6 * dp else s[1] - tall - 8 * dp } else if (b.bottom + tall + 26 * dp < h * 0.9f) b.bottom + 20 * dp else b.top - tall - 20 * dp
                g.write(ink.text, left, top, wide, size, true, ::pen) }
        }
        android.util.Log.i("JarvisStage", "drew ${ink.mark.name.lowercase()}")
        if (!was) { delay(350); if (light?.lit != true) arrow?.animate()?.alpha(0f)?.setDuration(300)?.start() }
        // Nothing stays for ever if it's forgotten.
        main.postDelayed({ if (clears == seat && written) { wipe(); eyes.inkPill(false) } }, if (ink.mark == InkMark.WRITE) 5 * 60_000L else 60_000L)
    }

    /** [tied]: only what points at something on a page that has just changed. */
    fun wipe(tied: Boolean = false) { val g = glass ?: return; if (g.empty) return
        if (tied) { g.wipe(true); if (g.empty) { tidy(); eyes.inkPill(false) } }
        else { clears++; g.animate().alpha(0f).setDuration(200).withEndAction { g.wipe(false); g.alpha = 1f; tidy() }.start(); android.util.Log.i("JarvisStage", "wiped") } }

    /** A ring drawn by hand: not quite round, and its end runs past its start. */
    private fun ring(b: RectF, w: Float): Path { val cx = b.centerX(); val cy = b.centerY(); val rx = min(b.width() / 2 + 16 * dp, w / 2 - 7 * dp).coerceAtLeast(24 * dp); val ry = b.height() / 2 + 13 * dp
        return Path().apply { for (i in 0..56) { val f = i / 56f; val a = Math.toRadians(-118.0 + 392.0 * f); val k = 1f + 0.035f * sin(f * 7f) + 0.05f * f; val px = (cx + rx * k * cos(a).toFloat()).coerceIn(4 * dp, w - 4 * dp); val py = cy + ry * k * sin(a).toFloat(); if (i == 0) moveTo(px, py) else lineTo(px, py) } } }
    private fun frame(b: RectF) = Path().apply { val q = 9 * dp; moveTo(b.left - q, b.top - q + 2 * dp); lineTo(b.right + q, b.top - q); lineTo(b.right + q + dp, b.bottom + q); lineTo(b.left - q + dp, b.bottom + q + dp); lineTo(b.left - q - dp, b.top - q - 3 * dp) }
    private fun under(b: RectF) = Path().apply { val y0 = b.bottom + 5 * dp; moveTo(b.left - 3 * dp, y0 + 1 * dp); cubicTo(b.left + b.width() * 0.3f, y0 - 3 * dp, b.left + b.width() * 0.65f, y0 + 4 * dp, b.right + 5 * dp, y0 - 1 * dp) }
    private fun tick(b: RectF, w: Float) = Path().apply { val s = 13 * dp; val cx = if (b.right + 40 * dp < w) b.right + 22 * dp else b.left.coerceAtLeast(30 * dp); val cy = b.centerY(); moveTo(cx - s, cy); lineTo(cx - s * 0.25f, cy + s * 0.8f); lineTo(cx + s * 1.25f, cy - s * 1.1f) }
    /** From the roomier side, with a slight bend, to just short of its target. */
    private fun dart(b: RectF, w: Float, h: Float) = Path().apply {
        val down = b.centerY() > h * 0.45f; val tipX = b.centerX().coerceIn(30 * dp, w - 30 * dp); val tipY = if (down) b.top - 9 * dp else b.bottom + 9 * dp; val side = if (tipX > w / 2) -1 else 1
        val sx = (tipX + side * 92 * dp).coerceIn(30 * dp, w - 30 * dp); val sy = tipY + (if (down) -1 else 1) * 132 * dp; val mx = tipX + side * 8 * dp; val my = tipY + (if (down) -1 else 1) * 78 * dp
        moveTo(sx, sy); quadTo(mx, my, tipX, tipY); val a = kotlin.math.atan2(tipY - my, tipX - mx); val l = 23 * dp
        for (k in listOf(-1, 1)) { moveTo(tipX - l * cos(a + k * 0.52f), tipY - l * sin(a + k * 0.52f)); lineTo(tipX, tipY) }
    }
}
