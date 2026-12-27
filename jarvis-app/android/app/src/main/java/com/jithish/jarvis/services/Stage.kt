package com.jithish.jarvis.services

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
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
import android.view.animation.LinearInterpolator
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
    /** How strong it is while up: it steps back when the owner takes over. */
    var level = 1f; set(v) { field = v; if (target > 0f && !running) { running = true; last = 0L; Choreographer.getInstance().postFrameCallback(frame) } }
    private var strong = 1f
    val lagging get() = late > 22f
    private var shown = 0f; private var target = 0f; private var t = 0f; private var last = 0L; private var running = false; private var flash = 0f
    var gone: () -> Unit = {}
    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(n: Long) {
            if (!running) return
            // The job comes first: on a phone that's falling behind, the light takes fewer pictures and leaves the time to the app being opened.
            if (last != 0L) late += ((n - last - due) / 1e6f - 17f).coerceIn(0f, 150f).let { (it - late) * (if (it > late) 0.5f else 0.2f) }
            val dt = if (last == 0L) 0.033f else ((n - last) / 1e9f).coerceIn(0.001f, 0.25f); last = n
            t += dt; shown += (target - shown) * min(1f, dt * 7f); flash = max(0f, flash - dt * 1.6f); strong += (level - strong) * min(1f, dt * 6f)
            if (target == 0f && shown < 0.015f) { shown = 0f; running = false; visibility = GONE; gone(); return }
            invalidate()
            due = (if (shown > 0.97f && target == 1f && flash == 0f) 46_000_000L else 30_000_000L) + (late * 3f).toLong().coerceAtMost(200) * 1_000_000L
            // On a phone that can't keep up, the light holds still: a still light costs nothing, and the job gets the time.
            if (late > 60f && target == 1f && shown > 0.9f && flash == 0f) { shown = 1f; running = false; return }
            if (calm && flash == 0f && kotlin.math.abs(target - shown) < 0.01f && kotlin.math.abs(level - strong) < 0.02f) { running = false; return }
            Choreographer.getInstance().postFrameCallbackDelayed(this, (due / 1_000_000L - 12).coerceAtLeast(0))
        }
    }
    /** How far behind the phone is, in ms, and when the next picture is due after the last. */
    private var late = 0f; private var due = 30_000_000L
    fun show(on: Boolean) { target = if (on) 1f else 0f; if (on) { visibility = VISIBLE } else { flash = 0.6f }; if (!running) { running = true; last = 0L; Choreographer.getInstance().postFrameCallback(frame) } }
    val lit get() = target > 0f
    override fun onDetachedFromWindow() { running = false; super.onDetachedFromWindow() }
    override fun onDraw(c: Canvas) = band.draw(c, width, height, dp, t * 46f, strong * shown * (0.86f + 0.14f * sin(t * 2.1f)) + flash * shown * 0.2f, 0.62f + 0.22f * sin(t * 1.7f) + flash * 0.4f)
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

/** [over]: with no Screen access, the light and the arrow still show from the "Display over other apps" permission, for the shortcuts that don't need it. */
class Stage(private val eyes: Context, private val over: Boolean = false, private val pill: () -> Unit = {}) {
    private companion object { const val HALO = 74f }
    private val dp = eyes.resources.displayMetrics.density
    private val wm = eyes.getSystemService(WindowManager::class.java)
    private val main = Handler(eyes.mainLooper)
    private var pane: FrameLayout? = null
    private var light: EdgeLight? = null; private var arrow: Arrow? = null; private var ripple: Ripple? = null; private var glass: Glass? = null
    private var halo: Halo? = null; private var tail: Tail? = null; private var lock: Lock? = null; private var caption: Caption? = null
    private var hx = 0f; private var hy = 0f; private var flight: ValueAnimator? = null
    private val here = IntArray(2)
    private var x = 0f; private var y = 0f
    val lit: Boolean get() = light?.lit == true
    /** Where the arrow's tip is, while it can be seen. */
    val at: FloatArray? get() = if ((arrow?.alpha ?: 0f) > 0.5f) floatArrayOf(x, y) else null
    val written: Boolean get() = glass?.empty == false
    private var clears = 0L

    private fun open(): Boolean {
        if (pane != null) return true
        val p = object : FrameLayout(eyes) { override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) { super.onLayout(ch, l, t, r, b); getLocationOnScreen(here) } }
        p.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS; p.clipChildren = false
        val lp = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, if (over) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START; title = "JARVIS stage"
            layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
            // Android lets touches through to the app below only when what's over it is see-through enough.
            if (over) alpha = 0.78f
            com.jithish.jarvis.ui.Smooth.ask(eyes, this)
        }
        if (runCatching { wm.addView(p, lp) }.isFailure) return false
        val all = FrameLayout.LayoutParams.MATCH_PARENT
        glass = Glass(eyes).also { p.addView(it, all, all) }
        light = EdgeLight(eyes).also { it.visibility = View.GONE; it.gone = { tidy() }; p.addView(it, all, all) }
        tail = Tail(eyes).also { p.addView(it, all, all) }
        lock = Lock(eyes).also { p.addView(it, 1, 1) }
        halo = Halo(eyes).also { p.addView(it, (HALO * dp).toInt(), (HALO * dp).toInt()) }
        ripple = Ripple(eyes).also { p.addView(it, (54 * dp).toInt(), (54 * dp).toInt()) }
        caption = Caption(eyes).also { p.addView(it, (260 * dp).toInt(), (32 * dp).toInt()) }
        arrow = Arrow(eyes).also { it.alpha = 0f; p.addView(it, (Arrow.BOX * dp).toInt(), (Arrow.BOX * dp).toInt()) }
        val m = eyes.resources.displayMetrics; x = m.widthPixels * 0.62f; y = m.heightPixels * 0.6f; hx = x; hy = y
        pane = p
        return true
    }

    /** Takes the pane away as soon as there's nothing on it. */
    private fun tidy() { if (light?.lit == true || written || (arrow?.alpha ?: 0f) > 0.01f) return; close() }
    fun close() { pane?.let { v -> runCatching { wm.removeView(v) } }; still(); pane = null; light = null; arrow = null; ripple = null; glass = null; halo = null; tail = null; lock = null; caption = null }

    /** The purple light, on while JARVIS works. The arrow leaves with it. */
    fun work(on: Boolean) = main.post {
        if (on) { if (open()) { light?.level = 1f; light?.show(true) } }
        else if (pane != null) { light?.show(false); leave(260) }
        android.util.Log.i("JarvisStage", if (on) "light on" else "light off")
    }

    private fun leave(ms: Long) {
        still(); halo?.breathe(false); ripple?.countdown(0); tail?.clear()
        for (v in listOf(halo, lock, caption)) v?.animate()?.alpha(0f)?.setDuration(ms)?.start()
        arrow?.animate()?.alpha(0f)?.setDuration(ms)?.withEndAction { tidy() }?.start()
    }

    private fun place(v: View, px: Float, py: Float, off: Float) { v.translationX = px - here[0] - off; v.translationY = py - here[1] - off }

    /** Puts the arrow at a point, its light a little behind it and its words beside it, inside the screen. */
    private fun move(px: Float, py: Float, follow: Float = 1f) {
        val a = arrow ?: return; x = px; y = py; place(a, px, py, Arrow.PAD * dp)
        hx += (px + 5 * dp - hx) * follow; hy += (py + 9 * dp - hy) * follow; halo?.let { place(it, hx, hy, HALO / 2 * dp) }
        caption?.let { c -> val m = eyes.resources.displayMetrics; val w = pane?.width?.toFloat()?.takeIf { it > 0 } ?: m.widthPixels.toFloat(); val h = pane?.height?.toFloat()?.takeIf { it > 0 } ?: m.heightPixels.toFloat(); val lx = px - here[0]; val ly = py - here[1]
            val right = lx + 24 * dp; c.translationX = (if (right + c.wide < w - 8 * dp) right else lx - c.wide - 10 * dp).coerceIn(8 * dp, max(8 * dp, w - c.wide - 8 * dp)); c.translationY = (if (ly + 24 * dp + c.tall < h - 12 * dp) ly + 24 * dp else ly - c.tall - 14 * dp).coerceAtLeast(8 * dp) }
    }

    /** The light catches up once the arrow stands still. */
    private fun rest() { val h = halo ?: return; hx = x + 5 * dp; hy = y + 9 * dp; h.animate().translationX(hx - here[0] - HALO / 2 * dp).translationY(hy - here[1] - HALO / 2 * dp).setDuration(180).start() }
    private val resting = object : AnimatorListenerAdapter() { override fun onAnimationEnd(z: Animator) { if (flight === z) rest() } }

    /** Ends the way it's on, where it is. */
    private fun still() { val f = flight; flight = null; f?.cancel(); halo?.let { h -> if (h.alpha > 0f) { h.animate().cancel(); h.alpha = 1f } } }

    private fun appear() {
        val a = arrow ?: return; a.animate().cancel(); a.animate().startDelay = 0
        if (a.alpha < 0.05f) { a.typing = false; a.rotation = 0f; a.scaleX = 1f; a.scaleY = 1f; hx = x; hy = y; move(x, y) }
        a.alpha = 1f; halo?.let { if (it.alpha < 1f) it.animate().alpha(1f).setDuration(160).start() }
    }

    /** What JARVIS is doing, in a few words beside the arrow. [busy]: it's thinking, so its light breathes. */
    fun say(words: String, busy: Boolean = false) = main.post {
        if (light?.lit != true) return@post
        val c = caption ?: return@post; appear()
        val slow = light?.lagging == true; c.say(words, busy && !slow); halo?.breathe(busy && !slow); move(x, y); c.animate().cancel(); c.animate().alpha(1f).setDuration(120).start()
        if (busy) arrow?.typing = false
    }

    /** The owner's hand is on the screen: JARVIS steps back and waits. */
    fun yours(on: Boolean) = main.post {
        if (light?.lit != true) return@post
        light?.level = if (on) 0.6f else 1f
        if (on) { still(); halo?.breathe(false); lock?.alpha = 0f; ripple?.countdown(0); caption?.say("Yours. I'll go on", false); move(x, y); caption?.animate()?.alpha(1f)?.setDuration(120)?.start(); arrow?.animate()?.alpha(0.7f)?.setDuration(160)?.start() } else appear()
        android.util.Log.i("JarvisStage", if (on) "yours" else "back to work")
    }

    /** The breath before a message goes: a ring that runs down round the arrow's tip. */
    fun breath(ms: Long) = main.post {
        val r = ripple ?: return@post
        if (ms > 0) { appear(); place(r, x, y, 27 * dp); caption?.say("Sending. Say wait to hold it", false); move(x, y); android.util.Log.i("JarvisStage", "breath $ms ms") }
        r.countdown(ms)
    }

    /**
     * Glides to a place on the screen, on a slight bend like a hand would, leaning into the way and landing softly.
     * [box] is what's about to be touched: a frame closes round it. [travel] stretches or shortens the way there.
     */
    suspend fun glide(tx: Float, ty: Float, box: Rect? = null, typing: Boolean = false, travel: Float = 1f) = withContext(Dispatchers.Main) {
        if (!open()) return@withContext
        val a = arrow ?: return@withContext; appear(); still(); halo?.breathe(false)
        val x0 = x; val y0 = y; val dx = tx - x0; val dy = ty - y0; val way = hypot(dx, dy); val far = way / dp
        lock?.let { l -> l.animate().cancel(); l.animate().startDelay = 0; l.alpha = 0f }
        a.typing = false
        if (far > 3f) {
            // The bend: to the side the arrow would swing from, less for a short hop.
            val bend = min(way * 0.17f, 84 * dp); val cx = (x0 + tx) / 2 + dy / way * bend * (if (dx >= 0) 1 else -1); val cy = (y0 + ty) / 2 - kotlin.math.abs(dx) / way * bend
            val ms = ((165 + far * 0.34f) * travel).toLong().coerceIn(120, 800); val rich = light?.lagging != true
            var px = x0; var py = y0; var lean = 0f
            withTimeoutOrNull(ms + 400) { suspendCancellableCoroutine<Unit> { k ->
                flight = ValueAnimator.ofFloat(0f, 1f).apply { duration = ms; interpolator = PathInterpolator(0.34f, 0.02f, 0.14f, 1f)
                    addUpdateListener { val f = it.animatedValue as Float; val u = 1 - f; val nx = u * u * x0 + 2 * u * f * cx + f * f * tx; val ny = u * u * y0 + 2 * u * f * cy + f * f * ty
                        // Leaning: more the faster it goes, upright again by the time it lands.
                        lean += (((nx - px) / dp * 0.9f).coerceIn(-17f, 17f) - lean) * 0.45f; a.rotation = lean * min(1f, u * 3f); val quick = min(1f, hypot(nx - px, ny - py) / dp / 34f); a.scaleX = 1f - 0.08f * quick; a.scaleY = 1f + 0.06f * quick
                        px = nx; py = ny; move(nx, ny, 0.42f); if (rich) tail?.add(nx - here[0], ny - here[1])
                        // It has arrived for the eye before the last soft millimetres, and the tap needn't wait for those.
                        if (f > 0.94f && k.isActive) k.resume(Unit) }
                    addListener(object : AnimatorListenerAdapter() { override fun onAnimationEnd(z: Animator) { if (k.isActive) k.resume(Unit) } }); addListener(resting); start() }
                k.invokeOnCancellation { main.post { still() } } } }
            android.util.Log.i("JarvisStage", "arrow at ${tx.toInt()},${ty.toInt()} in $ms ms")
        } else android.util.Log.i("JarvisStage", "arrow at ${tx.toInt()},${ty.toInt()} in 0 ms")
        x = tx; y = ty
        if (typing) { a.typing = true; a.rotation = 0f }
        val m = eyes.resources.displayMetrics
        if (box != null && box.width() > 8 && box.height() in 9 until m.heightPixels / 3) lock?.let { l ->
            val q = (5 * dp).toInt(); l.layoutParams = FrameLayout.LayoutParams(box.width() + 2 * q, box.height() + 2 * q); l.translationX = (box.left - here[0] - q).toFloat(); l.translationY = (box.top - here[1] - q).toFloat()
            l.scaleX = 1.07f; l.scaleY = 1.12f; l.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(110).withEndAction { l.animate().alpha(0f).setStartDelay(260).setDuration(220).start() }.start()
        }
    }

    /** The press itself: the arrow dips and a ring spreads. It doesn't hold the tap up. */
    fun press(long: Boolean = false) = main.post {
        val a = arrow ?: return@post; val r = ripple ?: return@post
        a.animate().cancel(); a.animate().startDelay = 0; a.animate().scaleX(0.8f).scaleY(0.8f).rotation(0f).setDuration(70).withEndAction { a.animate().scaleX(1f).scaleY(1f).setStartDelay(if (long) 500 else 0).setDuration(170).start() }.start()
        r.countdown(0); place(r, x, y, 27 * dp); r.scaleX = 0.25f; r.scaleY = 0.25f; r.alpha = 1f
        r.animate().scaleX(1.25f).scaleY(1.25f).alpha(0f).setDuration(if (long) 800 else 420).start()
    }

    /** The text bar runs along the box as the words go in. */
    fun typed(letters: Int, right: Float) = main.post {
        val to = min(x + letters * 7.5f * dp, right - 12 * dp); if (to <= x) return@post; val from = x
        still(); flight = ValueAnimator.ofFloat(from, to).apply { duration = (120 + letters * 9L).coerceAtMost(460); interpolator = LinearInterpolator(); addUpdateListener { move(it.animatedValue as Float, y, 0.6f) }; addListener(resting); start() }
    }

    /** The arrow pulls the page the way a finger would, while it scrolls. */
    fun pull(down: Boolean, travel: Float) = main.post {
        if (!open()) return@post; appear(); halo?.breathe(false); val m = eyes.resources.displayMetrics; val mid = m.heightPixels * 0.55f; val sx = m.widthPixels * 0.78f; val d = 92 * dp * (if (down) 1 else -1)
        val x0 = x; val y0 = y; still()
        flight = ValueAnimator.ofFloat(0f, 1f).apply { duration = (430 * travel).toLong(); interpolator = LinearInterpolator()
            addUpdateListener { val f = it.animatedValue as Float
                if (f < 0.38f) { val e = PULL.getInterpolation(f / 0.38f); move(x0 + (sx - x0) * e, y0 + (mid + d - y0) * e, 0.5f) } else { val e = PULL.getInterpolation((f - 0.38f) / 0.62f); move(sx, mid + d - 2 * d * e, 0.4f); tail?.add(x - here[0], y - here[1]) } }; addListener(resting); start() }
    }
    private val PULL = PathInterpolator(0.3f, 0f, 0.2f, 1f)

    /** Hides everything for a moment, for a picture JARVIS takes to think with. */
    fun hidden(on: Boolean) { pane?.visibility = if (on) View.INVISIBLE else View.VISIBLE }

    // ---------- writing and drawing ----------

    suspend fun put(ink: Ink, box: Rect?) = withContext(Dispatchers.Main) {
        if (!open()) return@withContext
        val g = glass ?: return@withContext; val m = eyes.resources.displayMetrics; val w = m.widthPixels.toFloat(); val h = max(m.heightPixels, pane!!.height).toFloat()
        val was = light?.lit == true; val seat = ++clears
        fun pen(px: Float, py: Float) = move(px + here[0], py + here[1], 0.5f)
        caption?.animate()?.alpha(0f)?.setDuration(80)?.start()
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
        if (!was) { delay(350); if (light?.lit != true) leave(300) }
        // Nothing stays for ever if it's forgotten.
        main.postDelayed({ if (clears == seat && written) { wipe(); pill() } }, if (ink.mark == InkMark.WRITE) 5 * 60_000L else 60_000L)
    }

    /** [tied]: only what points at something on a page that has just changed. */
    fun wipe(tied: Boolean = false) { val g = glass ?: return; if (g.empty) return
        if (tied) { g.wipe(true); if (g.empty) { tidy(); pill() } }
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
