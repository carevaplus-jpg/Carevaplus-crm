package com.jithish.jarvis.services

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 3.3.0: the small panel at the top of the screen while JARVIS works in other apps: what it's doing, what comes
 * next, Stop, and a key to type a word to it without stopping. When it needs a yes, it opens for the question.
 * It can be dragged out of the way, and it's how JARVIS notices the owner's hand on the screen.
 */
class LivePanel(private val eyes: JarvisAccessibility) {
    class Button(val label: String, val main: Boolean, val stop: Boolean = false, val click: () -> Unit)

    private val main = Handler(eyes.mainLooper)
    private val wm = eyes.getSystemService(WindowManager::class.java)
    private val dp = eyes.resources.displayMetrics.density
    private fun px(v: Float) = (v * dp).toInt()
    private var view: LinearLayout? = null; private var lp: WindowManager.LayoutParams? = null
    private var words: TextView? = null; private var after: TextView? = null; private var core: OrbView? = null
    private var side: LinearLayout? = null; private var under: LinearLayout? = null; private var box: LinearLayout? = null; private var field: EditText? = null
    private var restY = -1
    private var onWords: ((String) -> Unit)? = null; private var onWriting: (Boolean) -> Unit = {}
    val writing get() = box?.visibility == View.VISIBLE

    private fun pill(b: Button) = TextView(eyes).apply {
        text = b.label; contentDescription = b.label; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); gravity = Gravity.CENTER; minHeight = px(40f); minWidth = px(56f); setPadding(px(15f), px(7f), px(15f), px(7f))
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        background = GradientDrawable().apply { cornerRadius = 20 * dp; setColor(if (b.stop) Color.rgb(200, 60, 60) else if (b.main) Color.rgb(126, 62, 232) else Color.argb(52, 255, 255, 255)); if (!b.main && !b.stop) setStroke(px(1f), Color.argb(90, 200, 180, 255)) }
        setOnClickListener { b.click() }
    }

    private fun build(): Boolean {
        if (view != null) return true
        val bar = LinearLayout(eyes).apply { orientation = LinearLayout.VERTICAL; setPadding(px(8f), px(6f), px(8f), px(6f)); background = HoloPanel(dp, 28f, Color.rgb(160, 96, 255)) }
        val top = LinearLayout(eyes).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val orb = OrbView(eyes).apply { phase = com.jithish.jarvis.engine.Phase.Thinking; backed = false }
        val texts = LinearLayout(eyes).apply { orientation = LinearLayout.VERTICAL }
        val t = TextView(eyes).apply { setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); maxLines = 2; ellipsize = TextUtils.TruncateAt.END; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
        val n = TextView(eyes).apply { setTextColor(Color.argb(170, 226, 214, 255)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); maxLines = 1; ellipsize = TextUtils.TruncateAt.END; visibility = View.GONE }
        texts.addView(t); texts.addView(n)
        val s = LinearLayout(eyes).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(orb, LinearLayout.LayoutParams(px(42f), px(42f)).apply { rightMargin = px(6f) }); top.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)); top.addView(s)
        val u = LinearLayout(eyes).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPadding(0, px(8f), 0, px(2f)); visibility = View.GONE }
        val w = LinearLayout(eyes).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(px(6f), px(6f), 0, px(2f)); visibility = View.GONE }
        val f = EditText(eyes).apply { setTextColor(Color.WHITE); setHintTextColor(Color.argb(140, 226, 214, 255)); hint = "Tell me what to change"; setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f); maxLines = 1; isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            background = GradientDrawable().apply { cornerRadius = 20 * dp; setColor(Color.argb(46, 255, 255, 255)) }; setPadding(px(14f), px(8f), px(14f), px(8f))
            setOnEditorActionListener { _, id, e -> if (id == EditorInfo.IME_ACTION_SEND || e?.keyCode == KeyEvent.KEYCODE_ENTER) { sendWords(); true } else false } }
        w.addView(f, LinearLayout.LayoutParams(0, px(42f), 1f)); w.addView(pill(Button("Send", true) { sendWords() }), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, px(42f)).apply { leftMargin = px(8f) })
        bar.addView(top); bar.addView(w); bar.addView(u)
        val m = eyes.resources.displayMetrics
        val inset = eyes.resources.getIdentifier("status_bar_height", "dimen", "android").let { if (it > 0) eyes.resources.getDimensionPixelSize(it) else px(28f) }
        val p = WindowManager.LayoutParams(minOf(m.widthPixels - px(20f), px(400f)), WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = if (restY >= 0) restY else inset + px(4f); title = "JARVIS panel" }
        // Dragged by its words, up or down, it stays where it's put.
        var y0 = 0; var dy = 0f
        bar.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_OUTSIDE -> eyes.handSeen(e)
                MotionEvent.ACTION_DOWN -> { y0 = p.y; dy = e.rawY }
                MotionEvent.ACTION_MOVE -> { p.y = (y0 + (e.rawY - dy).toInt()).coerceIn(0, m.heightPixels - v.height - px(16f)); restY = p.y; runCatching { wm.updateViewLayout(v, p) } }
            }
            true
        }
        if (runCatching { wm.addView(bar, p) }.isFailure) return false
        view = bar; lp = p; words = t; after = n; core = orb; side = s; under = u; box = w; field = f
        return true
    }

    /** One line and its buttons. A [question] gets its buttons in a row of their own. */
    fun show(text: String, question: Boolean, buttons: List<Button>, talk: ((String) -> Unit)? = null, writing: (Boolean) -> Unit = {}) = main.post {
        if (!build()) return@post
        words?.text = text; words?.maxLines = if (question) 5 else 2; core?.step(); onWords = talk; onWriting = writing
        if (question) { after?.visibility = View.GONE; write(false) }
        val into = if (question) under else side; val other = if (question) side else under
        if (other?.childCount != 0) other?.removeAllViews(); under?.visibility = if (question) View.VISIBLE else View.GONE
        val all = if (!question && talk != null) listOf(Button("Aa", false) { write(box?.visibility != View.VISIBLE) }) + buttons else buttons
        into?.let { r ->
            // The same buttons stay where they are, so a press that's under way isn't lost when the words change.
            if (r.childCount == all.size && all.indices.all { (r.getChildAt(it) as TextView).text == all[it].label }) { all.forEachIndexed { i, b -> r.getChildAt(i).setOnClickListener { b.click() } }; return@let }
            r.removeAllViews(); r.post { val at = IntArray(2); r.getChildAt(0)?.let { it.getLocationOnScreen(at); android.util.Log.i("JarvisLive", "panel: ${(it as? TextView)?.text} at ${at[0] + it.width / 2} ${at[1] + it.height / 2}") } }
            all.forEach { b -> r.addView(pill(b).apply { if (b.label == "Aa") contentDescription = "Type to JARVIS" }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = px(8f) }) }
        }
    }

    /** New words, with everything else as it is. */
    fun say(text: String) = main.post { words?.text = text; core?.step() }

    /** What comes after the step in hand. */
    fun next(text: String) = main.post { after?.let { it.text = if (text.isBlank()) "" else "then $text"; it.visibility = if (text.isBlank() || under?.visibility == View.VISIBLE) View.GONE else View.VISIBLE } }

    /** Opens the line to type in. Only then does the panel take the keyboard from the app behind it. */
    private fun write(on: Boolean) {
        val v = view ?: return; val p = lp ?: return; val b = box ?: return
        if (on == (b.visibility == View.VISIBLE)) return
        b.visibility = if (on) View.VISIBLE else View.GONE; onWriting(on); android.util.Log.i("JarvisLive", "typing line ${if (on) "open" else "shut"}")
        p.flags = if (on) p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv() or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL else p.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        runCatching { wm.updateViewLayout(v, p) }
        val keys = eyes.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        if (on) { field?.requestFocus(); field?.postDelayed({ field?.let { keys.showSoftInput(it, 0) } }, 120) } else { keys.hideSoftInputFromWindow(v.windowToken, 0); field?.setText("") }
    }
    private fun sendWords() { val t = field?.text?.toString()?.trim().orEmpty(); if (t.isNotEmpty()) onWords?.invoke(t); write(false) }

    /** Lets a tap of JARVIS's own go through to what lies under the panel. */
    fun through(on: Boolean) { val v = view ?: return; val p = lp ?: return; p.flags = if (on) p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv(); runCatching { wm.updateViewLayout(v, p) } }
    fun covers(x: Float, y: Float): Boolean { val v = view ?: return false; val at = IntArray(2); v.getLocationOnScreen(at); return x >= at[0] && x <= at[0] + v.width && y >= at[1] && y <= at[1] + v.height }
    fun visible(on: Boolean) { view?.visibility = if (on) View.VISIBLE else View.INVISIBLE }
    fun hide() = main.post { write(false); view?.let { v -> runCatching { wm.removeView(v) } }; view = null; lp = null; words = null; after = null; core = null; side = null; under = null; box = null; field = null }
}
