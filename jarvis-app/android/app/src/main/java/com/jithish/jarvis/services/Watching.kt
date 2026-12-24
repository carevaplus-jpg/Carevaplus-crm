package com.jithish.jarvis.services

import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import com.jithish.jarvis.core.Chats
import com.jithish.jarvis.core.Mark
import com.jithish.jarvis.core.Watcher

/*
 * 3.1.0: JARVIS's eyes while the owner shows it a job, and the small pill that says so. What it sees
 * goes straight into steps (core Watcher), which leaves out anything secret; no picture is taken and
 * nothing is kept of what else is on the screen.
 */

/**
 * The events JARVIS asks Android for. 3.2.0: "something on the screen changed" comes many times a second
 * from every app, so it's only asked for while JARVIS works, watches or has marked something. The rest
 * of the day JARVIS sleeps through it, which is easier on the battery.
 */
fun JarvisAccessibility.attend(watching: Boolean = this.watching, chats: Boolean = this.chats, working: Boolean = this.working) {
    this.watching = watching; this.chats = chats; this.working = working
    var want = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
    if (watching || working) want = want or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
    if (working) want = want or AccessibilityEvent.TYPE_VIEW_SCROLLED
    if (watching || chats) want = want or AccessibilityEvent.TYPE_VIEW_CLICKED
    if (watching) want = want or AccessibilityEvent.TYPE_VIEW_LONG_CLICKED or AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
    val wait = if (working) 40L else if (watching) 60L else 200L
    runCatching { val i = serviceInfo; if (i.eventTypes != want || i.notificationTimeout != wait) serviceInfo = i.apply { eventTypes = want; notificationTimeout = wait } }
}

/** Turns Android's events into what the core Watcher understands. */
class WatchHand(private val eyes: JarvisAccessibility, private val watcher: Watcher, private val fresh: (String) -> Unit, private val changed: () -> Unit) {
    private val main = Handler(eyes.mainLooper)
    private val look = Runnable { runCatching { see() } }
    @Volatile var over = false
    /** The screen as it stood before the next tap. */
    @Volatile private var seen: com.jithish.jarvis.core.ScreenView? = null

    fun event(e: AccessibilityEvent) {
        if (over) return
        val pkg = e.packageName?.toString().orEmpty()
        val was = watcher.count
        runCatching {
            when (e.eventType) {
                AccessibilityEvent.TYPE_VIEW_CLICKED, AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> {
                    val m = mark(e); watcher.tap(pkg, m, e.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED)
                    // Whether that turned a switch shows a moment later, and some pages are drawn anew for it.
                    val before = seen
                    if (before != null) for (ms in longArrayOf(700, 1700, 2800)) main.postDelayed({ if (!over) runCatching { com.jithish.jarvis.core.Finder.turned(m, before, eyes.snapshot(), eyes.resources.displayMetrics.heightPixels)?.let { on -> watcher.turned(pkg, m, on) } } }, ms)
                }
                AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                    val n = e.source; val secret = e.isPassword || n?.isPassword == true
                    // A password's own text is never even read here.
                    val text = if (secret) "x" else if (n?.isShowingHintText == true) "" else n?.text?.toString() ?: e.text.joinToString("")
                    // Only what the owner types: a box that fills itself isn't theirs.
                    if (n == null || n.isFocused || secret) watcher.type(pkg, mark(e), text, secret)
                }
                else -> { main.removeCallbacks(look); main.postDelayed(look, 380) }
            }
        }
        if (watcher.count != was) changed()
    }

    private fun see() {
        if (over) return
        val v = eyes.snapshot(); if (v.app.isBlank() || v.app == "JARVIS") return
        seen = v
        val was = watcher.count
        val app = runCatching { eyes.packageManager.let { it.getApplicationLabel(it.getApplicationInfo(v.app, 0)).toString() } }.getOrDefault(v.app)
        watcher.screen(v.app, app, v.nodes.filter { !it.editable && !it.password }.map { it.label })
        if (watcher.count != was) { watcher.justOpened()?.let { p -> if (begun.add(p)) { watcher.afresh(); fresh(p) } }; changed() }
    }
    private val begun = mutableSetOf<String>()

    private fun words(n: AccessibilityNodeInfo?): String = n?.let { (it.text ?: it.contentDescription)?.toString()?.trim() }.orEmpty()
    private fun inside(n: AccessibilityNodeInfo, depth: Int = 0): String {
        if (depth > 6) return ""
        for (i in 0 until n.childCount) { val c = n.getChild(i) ?: continue; if (c.isPassword) continue; words(c).takeIf { it.isNotEmpty() }?.let { return it }; inside(c, depth + 1).takeIf { it.isNotEmpty() }?.let { return it } }
        return ""
    }

    private fun mark(e: AccessibilityEvent): Mark {
        val n = e.source; val field = n?.isEditable == true || e.className?.contains("EditText") == true
        val label = if (field) (n?.hintText?.toString() ?: n?.labeledBy?.let(::words) ?: n?.contentDescription?.toString()).orEmpty()
            else words(n).ifEmpty { n?.let { inside(it) }.orEmpty() }.ifEmpty { e.contentDescription?.toString() ?: e.text.firstOrNull()?.toString().orEmpty() }
        val id = n?.viewIdResourceName.orEmpty(); val m = eyes.resources.displayMetrics; val r = Rect().also { n?.getBoundsInScreen(it) }
        val only = id.isNotEmpty() && runCatching { eyes.rootInActiveWindow?.findAccessibilityNodeInfosByViewId(id)?.count { it.isVisibleToUser } == 1 }.getOrDefault(false)
        val turns = n?.isCheckable == true
        return Mark(id, label.lineSequence().firstOrNull().orEmpty().trim().take(60), if (field) "field" else if (turns) "switch" else "", if (r.isEmpty) 0.5f else r.exactCenterX() / m.widthPixels, if (r.isEmpty) 0.5f else r.exactCenterY() / m.heightPixels, only)
    }
}

/** Who a chat is with, read from its title bar just as the owner presses Send in it. */
fun JarvisAccessibility.sentByHand(e: AccessibilityEvent): Pair<String, String>? {
    val pkg = e.packageName?.toString() ?: return null
    if (pkg !in Chats.apps) return null
    val n = e.source; val say = (n?.contentDescription ?: e.contentDescription ?: e.text.firstOrNull())?.toString()?.trim().orEmpty()
    if (!sendId.containsMatchIn(n?.viewIdResourceName.orEmpty()) && !sendWord.matches(say)) return null
    val top = resources.displayMetrics.heightPixels * 0.16; val nodes = snapshot().nodes
    val title = nodes.firstOrNull { Regex("""conversation_contact_name|conversation_title|contact_name|thread_title|header_title|toolbar_title|action_bar_title""").containsMatchIn(it.viewId) && it.label.isNotBlank() }
        ?: nodes.firstOrNull { it.top < top && it.text.length in 2..50 && !Regex("""online|typing|last seen|back|tap here""", RegexOption.IGNORE_CASE).containsMatchIn(it.text) } ?: return null
    return pkg to title.label
}

/**
 * The small pill at the top of the screen, over any app: "Watching you · 3 steps" with Done and an ×,
 * or how far a taught job has come. It can be dragged out of the way.
 */
class TopPill(private val eyes: JarvisAccessibility) {
    private var view: LinearLayout? = null
    private var words: TextView? = null
    private var row: LinearLayout? = null
    private val main = Handler(eyes.mainLooper)

    fun show(text: String, live: Boolean, vararg buttons: Pair<String, () -> Unit>) = main.post {
        val dp = eyes.resources.displayMetrics.density; fun px(v: Float) = (v * dp).toInt()
        if (view == null) {
            val wm = eyes.getSystemService(WindowManager::class.java)
            val bar = LinearLayout(eyes).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(px(14f), px(5f), px(6f), px(5f)); background = HoloPanel(dp, 24f, if (live) Color.rgb(255, 92, 92) else Color.rgb(82, 216, 255)) }
            val dot = View(eyes).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (live) Color.rgb(255, 82, 82) else Color.rgb(82, 216, 255)) } }
            bar.addView(dot, LinearLayout.LayoutParams(px(9f), px(9f)).apply { rightMargin = px(9f) })
            val t = TextView(eyes).apply { setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f); maxLines = 2; maxWidth = px(190f); ellipsize = android.text.TextUtils.TruncateAt.END; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
            bar.addView(t)
            val r = LinearLayout(eyes).apply { orientation = LinearLayout.HORIZONTAL; setPadding(px(8f), 0, 0, 0) }; bar.addView(r)
            val inset = eyes.resources.getIdentifier("status_bar_height", "dimen", "android").let { if (it > 0) eyes.resources.getDimensionPixelSize(it) else px(28f) }
            val lp = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = inset }
            // Dragging it by its words moves it off whatever it covers.
            var x0 = 0; var y0 = 0; var dx = 0f; var dy = 0f
            bar.setOnTouchListener { v, e ->
                when (e.actionMasked) { MotionEvent.ACTION_DOWN -> { x0 = lp.x; y0 = lp.y; dx = e.rawX; dy = e.rawY }; MotionEvent.ACTION_MOVE -> { lp.x = x0 + (e.rawX - dx).toInt(); lp.y = (y0 + (e.rawY - dy).toInt()).coerceAtLeast(0); runCatching { wm.updateViewLayout(v, lp) } } }
                true
            }
            if (runCatching { wm.addView(bar, lp) }.isFailure) return@post
            view = bar; words = t; row = r
        }
        words?.text = text; view?.contentDescription = text
        row?.let { r ->
            if (r.childCount == buttons.size && buttons.indices.all { (r.getChildAt(it) as TextView).text == buttons[it].first }) return@let
            r.removeAllViews()
            buttons.forEachIndexed { i, (label, click) -> r.addView(TextView(eyes).apply {
                this.text = label; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f); gravity = Gravity.CENTER; minWidth = px(40f); minHeight = px(36f); setPadding(px(12f), px(6f), px(12f), px(6f)); contentDescription = if (label == "×") "Cancel" else label
                background = GradientDrawable().apply { cornerRadius = 18 * dp; setColor(if (i == 0) Color.rgb(31, 168, 214) else Color.argb(60, 255, 255, 255)) }
                setOnClickListener { click() }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = px(6f) }) }
        }
    }

    fun hide() = main.post { view?.let { v -> runCatching { eyes.getSystemService(WindowManager::class.java).removeView(v) } }; view = null; words = null; row = null }
}
