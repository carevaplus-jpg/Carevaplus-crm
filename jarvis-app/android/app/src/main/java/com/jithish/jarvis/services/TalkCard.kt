package com.jithish.jarvis.services

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.jithish.jarvis.engine.Phase

/**
 * 4.0.1: the talk, on top of whatever app is open. It shows what was heard, the whole answer (it scrolls when it's
 * long), what JARVIS is doing, and the quick yes when one is needed. The owner can talk on, type, stop or close it
 * without ever leaving the app. It stands clear of the character, and takes only the touches that land on it.
 */
object TalkCard {
    interface Acts { fun talk(); fun stop(); fun send(text: String); fun answer(yes: Boolean); fun close() }

    /** [ask] and [yes] are set while something waits for a yes or a no. */
    data class Face(val phase: Phase, val heard: String, val answer: String, val status: String, val ask: String = "", val detail: String = "", val yes: String = "Yes")

    private var root: Box? = null; private var lp: WindowManager.LayoutParams? = null; private var wm: WindowManager? = null; private var host: Context? = null
    private var heard: TextView? = null; private var answer: TextView? = null; private var scroll: Tall? = null; private var status: TextView? = null
    private var row: LinearLayout? = null; private var line: LinearLayout? = null; private var field: EditText? = null
    private var acts: Acts? = null; private var face: Face? = null; private var clear: Rect? = null; private var kind = ""
    val isShown get() = root != null
    /** The owner has the line to type in open. */
    val writing get() = line?.visibility == View.VISIBLE

    private class Box(c: Context, val back: () -> Boolean) : LinearLayout(c) {
        override fun dispatchKeyEvent(e: KeyEvent): Boolean = if (e.keyCode == KeyEvent.KEYCODE_BACK && e.action == KeyEvent.ACTION_UP && back()) true else super.dispatchKeyEvent(e)
    }
    /** As tall as its words, but never taller than [most]. */
    private class Tall(c: Context) : ScrollView(c) { var most = 0
        override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec(if (most > 0) most else Int.MAX_VALUE shr 2, MeasureSpec.AT_MOST)) }

    private fun screen(m: WindowManager): Pair<Int, Int> = if (Build.VERSION.SDK_INT >= 30) m.maximumWindowMetrics.bounds.let { it.width() to it.height() }
        else android.util.DisplayMetrics().also { @Suppress("DEPRECATION") m.defaultDisplay.getRealMetrics(it) }.let { it.widthPixels to it.heightPixels }

    private fun pill(c: Context, label: String, say: String, main: Boolean, stop: Boolean, click: () -> Unit) = TextView(c).apply {
        val dp = c.resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()
        text = label; contentDescription = say; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); gravity = Gravity.CENTER; minHeight = px(42f); minWidth = px(58f); setPadding(px(16f), px(8f), px(16f), px(8f))
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        background = GradientDrawable().apply { cornerRadius = 21 * dp; setColor(if (stop) Color.rgb(200, 60, 60) else if (main) Color.rgb(24, 120, 176) else Color.argb(52, 255, 255, 255)); if (!main && !stop) setStroke(px(1f), Color.argb(70, 255, 255, 255)) }
        setOnClickListener { click() }
    }

    /** Shows [f], clear of [avoid], the place the character stands in. */
    @SuppressLint("ClickableViewAccessibility")
    fun show(app: Context, f: Face, avoid: Rect?, a: Acts) {
        // JARVIS's own service may draw over every app, Android's Settings too; without it, the ordinary way.
        val eyes = JarvisAccessibility.instance; val on: Context = eyes ?: app.applicationContext
        if (eyes == null && !Settings.canDrawOverlays(app)) { hide(); return }
        if (host !== on) hide()
        acts = a
        if (root == null && !build(on, eyes != null)) return
        root?.let { if (it.visibility != View.VISIBLE) it.visibility = View.VISIBLE }
        if (f != face) { face = f; fill(f) }
        place(avoid)
    }

    private fun build(c: Context, own: Boolean): Boolean {
        val dp = c.resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()
        val m = c.getSystemService(WindowManager::class.java)
        val box = Box(c) { if (writing) { write(false); true } else false }.apply { orientation = LinearLayout.VERTICAL; setPadding(px(16f), px(14f), px(16f), px(12f)); background = HoloPanel(dp, 24f) }
        val h = TextView(c).apply { setTextColor(Color.argb(190, 190, 226, 246)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); maxLines = 2; ellipsize = TextUtils.TruncateAt.START; visibility = View.GONE; setPadding(0, 0, 0, px(5f)) }
        val t = TextView(c).apply { setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); setLineSpacing(0f, 1.12f) }
        val s = Tall(c).apply { isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(px(18f)); addView(t); visibility = View.GONE }
        val st = TextView(c).apply { setTextColor(Color.rgb(96, 212, 255)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); maxLines = 2; ellipsize = TextUtils.TruncateAt.END; visibility = View.GONE; setPadding(0, px(5f), 0, 0) }
        val w = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(9f), 0, 0); visibility = View.GONE }
        val e = EditText(c).apply { setTextColor(Color.WHITE); setHintTextColor(Color.argb(150, 190, 226, 246)); hint = "Type to JARVIS"; setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            background = GradientDrawable().apply { cornerRadius = 21 * dp; setColor(Color.argb(46, 255, 255, 255)) }; setPadding(px(15f), px(8f), px(15f), px(8f))
            setOnEditorActionListener { _, id, k -> if (id == EditorInfo.IME_ACTION_SEND || k?.keyCode == KeyEvent.KEYCODE_ENTER) { send(); true } else false } }
        w.addView(e, LinearLayout.LayoutParams(0, px(44f), 1f)); w.addView(pill(c, "Send", "Send to JARVIS", true, false) { send() }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, px(44f)).apply { leftMargin = px(8f) })
        val r = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END or Gravity.CENTER_VERTICAL; setPadding(0, px(10f), 0, 0) }
        for (v in listOf(h, s, st, w, r)) box.addView(v)
        val p = WindowManager.LayoutParams(minOf(screen(m).first - px(20f), px(440f)), WindowManager.LayoutParams.WRAP_CONTENT, if (own) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, QUIET, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = px(72f); title = "JARVIS answer"; softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
        }
        root = box; lp = p; wm = m; host = c; heard = h; answer = t; scroll = s; status = st; row = r; line = w; field = e; kind = ""; face = null
        return runCatching { m.addView(box, p); Log.i(TAG, "card up over the app"); true }.getOrElse { Log.w(TAG, "card refused: ${it.message}"); drop(); false }
    }

    private fun TextView.put(s: String) { if (text.toString() != s) text = s; val v = if (s.isBlank()) View.GONE else View.VISIBLE; if (visibility != v) visibility = v }

    private fun fill(f: Face) {
        val asks = f.ask.isNotEmpty()
        heard?.put(if (asks || f.heard.isBlank()) "" else if (f.phase == Phase.Listening) f.heard else "You: ${f.heard}")
        val words = (if (asks) f.ask + (if (f.detail.isNotBlank()) "\n${f.detail}" else "") else f.answer).replace("**", "").trim()
        answer?.put(words); scroll?.visibility = if (words.isBlank()) View.GONE else View.VISIBLE
        status?.put(f.status)
        // The same buttons stay where they are, so a press that's under way isn't lost when the words change.
        val busy = f.phase == Phase.Listening || f.phase == Phase.Thinking
        val now = if (asks) "ask ${f.yes}" else if (busy) "busy" else "rest"; val r = row ?: return; val c = host ?: return
        if (now == kind) return; kind = now; if (asks) write(false); r.removeAllViews()
        val dp = c.resources.displayMetrics.density
        val all = if (asks) listOf(pill(c, "No", "No", false, false) { acts?.answer(false) }, pill(c, f.yes, f.yes, true, false) { acts?.answer(true) })
            else listOf(pill(c, "Close", "Close JARVIS", false, false) { acts?.close() }, pill(c, "Aa", "Type to JARVIS", false, false) { write(!writing) },
                if (busy) pill(c, "Stop", "Stop JARVIS", false, true) { acts?.stop() } else pill(c, "Talk", "Talk to JARVIS", true, false) { acts?.talk() })
        all.forEachIndexed { i, b -> r.addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { if (i > 0) leftMargin = (8 * dp).toInt() }) }
        r.postDelayed({ val at = IntArray(2); Log.i(TAG, "buttons: " + (0 until r.childCount).joinToString(", ") { val b = r.getChildAt(it) as TextView; b.getLocationOnScreen(at); "${b.text} at ${at[0] + b.width / 2} ${at[1] + b.height / 2}" }) }, 500)
    }

    /** Above the character when it stands low, under it when it stands high; at the top while the keyboard is up. */
    private fun place(avoid: Rect?) {
        val p = lp ?: return; val v = root ?: return; val m = wm ?: return; val (w, h) = screen(m); val dp = v.resources.displayMetrics.density; val gap = (8 * dp).toInt(); val top = (44 * dp).toInt()
        if (avoid != null) clear = Rect(avoid) else if (!writing) clear = null
        val at = clear; val wide = minOf(w - (20 * dp).toInt(), (440 * dp).toInt())
        val (g, y) = when {
            writing -> Gravity.TOP to top
            at == null -> Gravity.BOTTOM to (72 * dp).toInt()
            at.centerY() > h * 0.45f && at.top > h * 0.34f -> Gravity.BOTTOM to (h - at.top + gap).coerceIn((56 * dp).toInt(), h / 2 + h / 6)
            at.bottom < h * 0.62f -> Gravity.TOP to maxOf(at.bottom + gap, top)
            else -> Gravity.TOP to top
        }
        val room = if (g == Gravity.BOTTOM) h - y - top else h - y - (72 * dp).toInt()
        scroll?.let { val most = minOf((h * 0.36f).toInt(), room - (150 * dp).toInt()).coerceAtLeast((64 * dp).toInt()); if (it.most != most) { it.most = most; it.requestLayout() } }
        val gg = g or Gravity.CENTER_HORIZONTAL
        if (p.gravity != gg || kotlin.math.abs(p.y - y) > 2 || p.width != wide) { p.gravity = gg; p.y = y; p.width = wide; runCatching { m.updateViewLayout(v, p) } }
    }

    private const val QUIET = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED

    /** Opens the line to type in. Only then does the card take the keyboard from the app behind it. */
    private fun write(on: Boolean) {
        val v = root ?: return; val p = lp ?: return; val l = line ?: return; if (on == writing) return
        l.visibility = if (on) View.VISIBLE else View.GONE; Log.i(TAG, "typing line ${if (on) "open" else "shut"}")
        p.flags = if (on) p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv() else p.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        runCatching { wm?.updateViewLayout(v, p) }; place(null)
        val keys = v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        if (on) { field?.requestFocus(); field?.postDelayed({ field?.let { keys.showSoftInput(it, 0) } }, 140) } else { keys.hideSoftInputFromWindow(v.windowToken, 0); field?.setText("") }
    }
    private fun send() { val t = field?.text?.toString()?.trim().orEmpty(); val v = root ?: return; write(false)
        // The app behind has the keyboard back before JARVIS looks at the screen.
        if (t.isNotEmpty()) v.postDelayed({ acts?.send(t) }, 220) }

    /** Lets a tap of JARVIS's own go through to what lies under the card. */
    fun through(on: Boolean) { val v = root ?: return; val p = lp ?: return; p.flags = if (on) p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv(); runCatching { wm?.updateViewLayout(v, p) } }
    fun covers(x: Float, y: Float): Boolean { val v = root ?: return false; if (v.visibility != View.VISIBLE) return false; val at = IntArray(2); v.getLocationOnScreen(at); return x >= at[0] && x <= at[0] + v.width && y >= at[1] && y <= at[1] + v.height }
    /** Keeps it out of a picture that JARVIS takes to think with. */
    fun visible(on: Boolean) { root?.visibility = if (on) View.VISIBLE else View.INVISIBLE }

    fun hide() { val v = root ?: return; if (writing) write(false); runCatching { wm?.removeView(v) }; drop(); Log.i(TAG, "card away") }
    private fun drop() { root = null; lp = null; wm = null; host = null; heard = null; answer = null; scroll = null; status = null; row = null; line = null; field = null; face = null; clear = null; kind = "" }

    const val TAG = "JarvisTalk"
}
