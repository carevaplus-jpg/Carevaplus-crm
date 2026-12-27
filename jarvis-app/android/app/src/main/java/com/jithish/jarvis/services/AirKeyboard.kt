package com.jithish.jarvis.services

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.jithish.jarvis.core.AirBoard
import com.jithish.jarvis.core.AirKey
import com.jithish.jarvis.core.AirShow
import com.jithish.jarvis.core.AirTypist
import com.jithish.jarvis.core.AirWords
import com.jithish.jarvis.core.Glide
import com.jithish.jarvis.engine.Engine
import com.jithish.jarvis.senses.HandCam
import kotlin.math.max
import kotlin.math.min

/** Where the letters go. */
private interface Paper {
    /** What stands before the cursor, or null when that can't be known. */
    fun before(): String?
    fun add(s: String): Boolean
    fun back(n: Int = 1): Boolean
    fun enter(): Boolean
    val secret: Boolean get() = false
}

/** The box the owner is in, through Android's own way for keyboards. Works in every app, passwords included, and reads nothing but the words just before the cursor. */
@RequiresApi(33)
private class BoxPaper(private val eyes: JarvisAccessibility) : Paper {
    private val wire get() = eyes.inputMethod?.takeIf { it.currentInputStarted }?.currentInputConnection
    private val info: EditorInfo? get() = eyes.inputMethod?.currentInputEditorInfo
    val ready: Boolean get() = wire != null
    override val secret: Boolean get() = (info?.inputType ?: 0).let { t -> val v = t and InputType.TYPE_MASK_VARIATION; (t and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT && v in setOf(InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD) || (t and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_NUMBER && v == InputType.TYPE_NUMBER_VARIATION_PASSWORD }
    override fun before(): String? = if (secret) "" else wire?.getSurroundingText(48, 0, 0)?.let { it.text.subSequence(0, it.selectionStart.coerceIn(0, it.text.length)).toString() }
    override fun add(s: String): Boolean { (wire ?: return false).commitText(s, 1, null); return true }
    override fun back(n: Int): Boolean { val w = wire ?: return false; repeat(n) { w.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL)); w.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL)) }; return true }
    override fun enter(): Boolean {
        val w = wire ?: return false; val o = info?.imeOptions ?: 0; val a = o and EditorInfo.IME_MASK_ACTION
        if (o and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0 || a == EditorInfo.IME_ACTION_NONE || a == EditorInfo.IME_ACTION_UNSPECIFIED) w.commitText("\n", 1, null) else w.performEditorAction(a)
        return true
    }
}

/** The same on Android 12 and older: the box's whole text, set again with the letter in it. */
private class NodePaper(private val eyes: JarvisAccessibility) : Paper {
    private fun box() = eyes.rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable && !it.isPassword }
    val ready: Boolean get() = box() != null
    private fun words(n: AccessibilityNodeInfo) = if (n.isShowingHintText) "" else n.text?.toString().orEmpty()
    override fun before(): String? = box()?.let { n -> val t = words(n); t.take(n.textSelectionStart.takeIf { it in 0..t.length } ?: t.length) }
    private fun put(change: (String, Int, Int) -> Pair<String, Int>): Boolean {
        val n = box() ?: return false; val t = words(n); val a = n.textSelectionStart.takeIf { it in 0..t.length } ?: t.length; val b = n.textSelectionEnd.takeIf { it in a..t.length } ?: a
        val (now, at) = change(t, a, b)
        if (!n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, now) })) return false
        n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply { putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, at); putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, at) }); return true
    }
    override fun add(s: String) = put { t, a, b -> t.replaceRange(a, b, s) to a + s.length }
    override fun back(n: Int) = put { t, a, b -> if (a != b) t.removeRange(a, b) to a else max(0, a - n).let { f -> t.removeRange(f, a) to f } }
    override fun enter(): Boolean = box()?.let { n -> Build.VERSION.SDK_INT >= 30 && n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id) || add("\n") } ?: false
}

/** With nothing to type into, the words stay on the board and Enter hands them to JARVIS. */
private class OwnPaper(private val done: (String) -> Unit) : Paper {
    private val s = StringBuilder()
    override fun before() = s.toString()
    override fun add(s: String): Boolean { this.s.append(s); return true }
    override fun back(n: Int): Boolean { s.setLength(max(0, s.length - n)); return true }
    override fun enter(): Boolean { val t = s.toString().trim(); s.setLength(0); if (t.isNotEmpty()) done(t); return true }
}

/**
 * 3.2.0: the air keyboard. A board of light over the lower part of the screen, in any app. The front
 * camera follows the owner's fingers; it can be touched like any keyboard too.
 */
class AirKeyboard(private val context: Context, private val engine: Engine) {
    private val main = Handler(Looper.getMainLooper())
    private var board: AirBoardView? = null; private var home: WindowManager? = null; private var cam: HandCam? = null
    private var typist: AirTypist? = null
    private var words = AirWords()
    private val own = OwnPaper { t -> close(); engine.submit(t) }
    private var signs = false; private var shift = 1; private var line = ""; private var lastAct = 0L; private var show: AirShow? = null
    private val _up = kotlinx.coroutines.flow.MutableStateFlow(false)
    val up: kotlinx.coroutines.flow.StateFlow<Boolean> = _up
    var open: Boolean
        get() = _up.value
        private set(v) { _up.value = v }
    private val sound = context.getSystemService(AudioManager::class.java)

    fun open(): String {
        if (open) return "It's up already."
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { engine.needs(Manifest.permission.CAMERA); return "I need the camera to follow your fingers. Allow it, then ask me again." }
        val eyes = JarvisAccessibility.instance
        if (eyes == null && !Settings.canDrawOverlays(context)) { engine.needs("screen"); return "I need Screen access to put a keyboard over your apps. I've opened the page: turn on JARVIS there, then ask me again." }
        open = true; main.post { raise(eyes) }
        return "The air keyboard is up. Hold a finger up to the front camera, then tap the air or pinch to press."
    }

    private fun raise(eyes: JarvisAccessibility?) {
        val c: Context = eyes ?: context; val wm = c.getSystemService(WindowManager::class.java); home = wm
        signs = false; shift = 1; line = ""; lastAct = SystemClock.uptimeMillis()
        words = AirWords(engine.airNames())
        val v = AirBoardView(c, touch = { k -> pressed(k, 2) }, turned = { r -> cam?.turned(r) }); board = v
        val lp = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, v.tall(), if (eyes != null) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.BOTTOM; title = "JARVIS air keyboard"; if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
            // As many pictures a second as the screen can show, while it's up.
            c.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(android.view.Display.DEFAULT_DISPLAY)?.let { d -> d.supportedModes.filter { it.physicalWidth == d.mode.physicalWidth && it.physicalHeight == d.mode.physicalHeight }.maxByOrNull { it.refreshRate }?.let { preferredDisplayModeId = it.modeId } }
        }
        if (runCatching { wm.addView(v, lp) }.isFailure) { open = false; board = null; engine.notice("The keyboard couldn't be shown here."); return }
        eyes?.let { e ->
            // The phone's own keyboard makes room, and Android lets JARVIS type like one.
            runCatching { e.softKeyboardController.setShowMode(AccessibilityService.SHOW_MODE_HIDDEN) }
            if (Build.VERSION.SDK_INT >= 33) runCatching { e.serviceInfo = e.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_INPUT_METHOD_EDITOR } }
        }
        FloatingOrb.setVisibleForCapture(false); FloatingPerson.visible(false) // it would sit on Close
        runCatching { sound?.loadSoundEffects() }
        hands(0.75f); start(); fresh(); main.postDelayed(::tick, 700)
        Log.i(TAG, "open")
    }

    private fun hands(wide: Float) { typist = AirTypist(wide, press = { k, hand -> main.post { pressed(k, hand) } }).also { t -> board?.typist = t; board?.wide = wide; keys(t) } }

    private fun start() {
        cam?.close(); board?.note = "Show the front camera a finger"
        cam = HandCam(context, onHands = { h, wide, at -> if (show == null) got(h, wide, at) }, onError = { m -> main.post { board?.note = "$m You can still touch the keys."; board?.wake() } }).also { it.start() }
    }

    private fun got(h: List<com.jithish.jarvis.core.AirHand>, wide: Float, at: Long) {
        if (kotlin.math.abs((board?.wide ?: wide) - wide) > 0.05f) main.post { hands(wide) }
        typist?.feed(h, at)
        if (h.isNotEmpty()) { lastAct = SystemClock.uptimeMillis(); board?.let { b -> b.note = ""; b.wake() } }
    }

    /** Looks after what changes without a key: another box, the page closing, nobody typing. */
    private fun tick() {
        if (!open) return
        val idle = SystemClock.uptimeMillis() - lastAct
        if (idle > 150_000 || !engine.screenOn()) { close(); return }
        if (idle > 900) fresh()
        main.postDelayed(::tick, if (idle > 5000) 1500 else 900)
    }

    private fun paper(): Paper {
        val e = JarvisAccessibility.instance ?: return own
        if (Build.VERSION.SDK_INT >= 33) BoxPaper(e).let { if (it.ready) return it }
        return NodePaper(e).let { if (it.ready) it else own }
    }

    /** Reads again what stands before the cursor, and offers words for it. */
    private fun fresh() { val p = paper(); line = p.before().orEmpty(); capital(); offer(p) }
    private fun capital() { if (shift < 2) shift = if (words.capital(line)) 1 else 0 }
    private fun offer(p: Paper) {
        val b = board ?: return; val t = typist ?: return
        val next = if (p.secret || signs) emptyList() else words.offer(line)
        b.words = AirBoard.words(next); t.likely = if (p.secret || signs) ({ 0f }) else words.next(line)
        b.text = if (p.secret) "•".repeat(min(hidden, 24)) else line; b.own = p === own; keys(t); b.wake()
    }
    private var hidden = 0
    private fun keys(t: AirTypist) { val b = board ?: return; b.page = if (signs) AirBoard.signs else AirBoard.letters; b.shift = shift; t.keys = b.words + b.page }

    private fun pressed(k: AirKey, hand: Int) {
        val b = board ?: return; lastAct = SystemClock.uptimeMillis(); b.flash(k.id)
        val p = paper(); if (p.secret.not()) hidden = 0
        val fx = when (k.id) { AirBoard.BACK -> AudioManager.FX_KEYPRESS_DELETE; AirBoard.SPACE -> AudioManager.FX_KEYPRESS_SPACEBAR; AirBoard.ENTER -> AudioManager.FX_KEYPRESS_RETURN; else -> AudioManager.FX_KEYPRESS_STANDARD }
        sound?.playSoundEffect(fx, 0.55f)
        fun put(s: String) { if (p.add(s)) { line = (line + s).takeLast(48); if (p.secret) hidden += s.length } else b.note = "This box won't take it" }
        when {
            k.id == AirBoard.CLOSE -> { close(); return }
            k.id == AirBoard.SHIFT -> { shift = when (shift) { 0 -> 1; 1 -> 2; else -> 0 }; offer(p); return }
            k.id == AirBoard.PAGE -> { signs = !signs; offer(p); return }
            k.id == AirBoard.BACK -> { p.back(); if (p.secret) hidden = max(0, hidden - 1); if (line.isNotEmpty()) line = line.dropLast(1) else line = p.before().orEmpty() }
            k.id == AirBoard.ENTER -> { p.enter(); line = "" }
            k.id == AirBoard.SPACE -> if (line.endsWith(" ") && line.trimEnd().lastOrNull()?.isLetterOrDigit() == true && !p.secret) { p.back(); line = line.dropLast(1); put(". ") } else put(" ")
            k.id.startsWith(AirBoard.WORD) -> { val pre = words.prefix(line); if (k.label.startsWith(pre)) put(k.label.drop(pre.length) + " ") else { if (pre.isNotEmpty()) p.back(pre.length); line = line.dropLast(pre.length); put(k.label + " ") } }
            else -> { put(if (shift > 0 && !signs) k.id.uppercase() else k.id); if (signs && k.id in "!?") signs = false }
        }
        capital(); offer(p)
        Log.i(TAG, "pressed by ${if (hand == 2) "touch" else "hand $hand"}") // never which key
    }

    /** Types something by itself with a drawn hand: how it's done, and a way to try it with no camera. */
    fun demo(text: String) = main.post {
        if (!open) return@post
        cam?.close(); cam = null; board?.note = ""; val t = typist ?: return@post; val s = AirShow(t, text); show = s
        // The drawn hand keeps its own time, as a camera does, whatever the screen is busy with.
        kotlin.concurrent.thread(name = "air-show") {
            var next = SystemClock.uptimeMillis()
            while (open && show === s && !s.over) {
                val now = SystemClock.uptimeMillis(); t.feed(listOf(s.next(now)), now); lastAct = now; main.post { board?.wake() }
                next = maxOf(next + 33, now + 8); Thread.sleep((next - SystemClock.uptimeMillis()).coerceAtLeast(1))
            }
            main.post { if (open && show === s) { show = null; Log.i(TAG, "shown: ${board?.pace()}"); start() } }
        }
    }

    fun close() = main.post {
        if (!open) return@post
        open = false; show = null; cam?.close(); cam = null; typist = null
        board?.let { v -> Log.i(TAG, "closed: ${v.pace()}"); runCatching { home?.removeView(v) } }; board = null; FloatingOrb.setVisibleForCapture(true); FloatingPerson.visible(true)
        JarvisAccessibility.instance?.let { e ->
            runCatching { e.softKeyboardController.setShowMode(AccessibilityService.SHOW_MODE_AUTO) }
            if (Build.VERSION.SDK_INT >= 33) runCatching { e.serviceInfo = e.serviceInfo.apply { flags = flags and AccessibilityServiceInfo.FLAG_INPUT_METHOD_EDITOR.inv() } }
        }
    }

    private companion object { const val TAG = "JarvisAir" }
}

/** The board. Keys are drawn once and kept; each frame only adds the lights, the hand and the words. */
@SuppressLint("ViewConstructor")
class AirBoardView(context: Context, private val touch: (AirKey) -> Unit, private val turned: (Int) -> Unit) : View(context) {
    private val dp = resources.displayMetrics.density
    @Volatile var typist: AirTypist? = null
    @Volatile var note = ""
    var wide = 0.75f; var words: List<AirKey> = AirBoard.words(emptyList()); var page: List<AirKey> = AirBoard.letters; var shift = 1; var text = ""; var own = false
    private val foot = resources.getIdentifier("navigation_bar_height", "dimen", "android").let { if (it > 0) resources.getDimensionPixelSize(it) else (24 * dp).toInt() }
    private val strip = 40 * dp; private val gap = 2.6f * dp
    fun tall(): Int { val h = resources.displayMetrics.heightPixels; return (strip + min(5 * 53 * dp, h * 0.44f) + 10 * dp + foot).toInt() }

    private val lit = HashMap<String, Float>(); private val flash = HashMap<String, Float>(); private val spots = Array(2) { Glide(22f) to Glide(22f) }; private val seen = FloatArray(2)
    /** The still parts, one picture for each page and each state of Shift. */
    private val drawn = LinkedHashMap<String, Bitmap>(); private var frameAt = 0L; private var awakeUntil = 0L
    private val gaps = IntArray(600); private var gapN = 0
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG); private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.1f * dp }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val bone = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 2.2f * dp }
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG); private val r = RectF()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO; contentDescription = "Air keyboard" }

    /** Something to show: draws every frame for a moment, then rests until the next. */
    fun wake() { awakeUntil = SystemClock.uptimeMillis() + 420; postInvalidateOnAnimation() }
    fun flash(id: String) { flash[id] = 1f; wake() }
    /** How even the drawing was. */
    fun pace(): String { val a = gaps.take(min(gapN, gaps.size)).sorted(); return if (a.size < 8) "too short to say" else "frames ${a.size}, middle ${a[a.size / 2]} ms, slow end ${a[a.size * 95 / 100]} ms" }

    private fun place(k: AirKey): RectF { val w = width - 12 * dp; val h = height - strip - foot - 10 * dp; r.set(6 * dp + k.x * w + gap, strip + k.y * h + gap, 6 * dp + (k.x + k.w) * w - gap, strip + (k.y + k.h) * h - gap); return r }
    private fun px(x: Float) = 6 * dp + x * (width - 12 * dp)
    private fun py(y: Float) = strip + y * (height - strip - foot - 10 * dp)

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { drawn.clear(); display?.rotation?.let(turned); wake() }

    private fun base(): Bitmap? {
        if (width == 0 || height == 0) return null
        val want = "$width×$height ${page === AirBoard.signs} $shift"
        drawn[want]?.let { return it }
        val b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        // A shader is as see-through as the paint that holds it, and the last thing drawn may have left that faint.
        fill.color = Color.BLACK; edge.color = Color.BLACK
        fill.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), intArrayOf(Color.argb(226, 14, 10, 30), Color.argb(238, 5, 7, 16)), null, Shader.TileMode.CLAMP)
        c.drawRoundRect(0f, 0f, width.toFloat(), height + 40 * dp, 26 * dp, 26 * dp, fill); fill.shader = null
        edge.shader = LinearGradient(0f, 0f, width.toFloat(), 0f, intArrayOf(Color.argb(20, 176, 139, 255), Color.argb(230, 176, 139, 255), Color.argb(20, 95, 224, 208)), null, Shader.TileMode.CLAMP)
        c.drawRoundRect(-dp, 0.6f * dp, width + dp, height + 40 * dp, 26 * dp, 26 * dp, edge); edge.shader = null
        for (k in page) {
            val q = place(k); fill.color = if (k.types) Color.argb(40, 190, 176, 255) else Color.argb(26, 95, 224, 208); c.drawRoundRect(q, 9 * dp, 9 * dp, fill)
            edge.color = Color.argb(52, 200, 186, 255); c.drawRoundRect(q, 9 * dp, 9 * dp, edge)
            ink.textAlign = Paint.Align.CENTER; ink.color = Color.argb(240, 255, 255, 255); ink.textSize = (if (k.types) 21f else 13f) * dp
            val t = if (k.types && k.id[0].isLetter()) (if (shift > 0) k.id.uppercase() else k.id) else if (k.id == AirBoard.SHIFT && shift == 2) "CAPS" else k.label
            c.drawText(t, q.centerX(), q.centerY() - (ink.descent() + ink.ascent()) / 2, ink)
        }
        if (drawn.size > 5) drawn.clear(); drawn[want] = b; return b
    }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis(); val dt = if (frameAt == 0L || now - frameAt > 300) 8f else (now - frameAt).toFloat().also { gaps[gapN++ % gaps.size] = it.toInt() }; frameAt = now
        c.drawBitmap(base() ?: return, 0f, 0f, null)
        val t = typist
        // The words so far, and how to begin while there are none.
        ink.textAlign = Paint.Align.LEFT; ink.textSize = 16 * dp; val room = width - 34 * dp
        val say = text.ifEmpty { note.ifEmpty { if (own) "Type a message for JARVIS, then Enter" else "" } }; ink.color = if (text.isEmpty()) Color.argb(150, 214, 205, 255) else Color.WHITE
        val flat = say.replace('\n', ' '); val from = flat.length - ink.breakText(flat, false, room, null); val shown = flat.substring(from.coerceAtLeast(0)); val ty = strip * 0.62f - (ink.descent() + ink.ascent()) / 2
        c.drawText(shown, 17 * dp, ty, ink); if (text.isNotEmpty()) { fill.color = Color.rgb(176, 139, 255); val x = 19 * dp + ink.measureText(shown); c.drawRoundRect(x, ty - 14 * dp, x + 2 * dp, ty + 3 * dp, dp, dp, fill) }
        ink.textAlign = Paint.Align.CENTER
        for (k in words) if (k.label.isNotBlank()) { val q = place(k); if (k.id != AirBoard.CLOSE) { fill.color = Color.argb(20, 255, 255, 255); c.drawRoundRect(q, 9 * dp, 9 * dp, fill) }; ink.color = if (k.id == AirBoard.CLOSE) Color.argb(190, 214, 205, 255) else Color.WHITE; ink.textSize = (if (k.id == AirBoard.CLOSE) 12.5f else 15.5f) * dp
            val lab = if (ink.measureText(k.label) > q.width() - 8 * dp) k.label.take(ink.breakText(k.label, true, q.width() - 16 * dp, null)) + "…" else k.label; c.drawText(lab, q.centerX(), q.centerY() - (ink.descent() + ink.ascent()) / 2, ink) }
        // Lights under the fingers come up at once and go slowly, so the eye can follow.
        val under = HashSet<String>(); t?.hands?.forEach { h -> if (h != null && now - h.finger.seenAt < 260) h.key?.let { under += it.id } }
        var alive = under.isNotEmpty()
        for (k in page + words) {
            val g = lit[k.id] ?: 0f; val to = if (k.id in under) 1f else 0f; val n = g + (to - g) * (1f - kotlin.math.exp(-dt / (if (to > g) 24f else 95f))); if (n > 0.01f) { lit[k.id] = n; alive = true } else lit.remove(k.id)
            val f = ((flash[k.id] ?: 0f) - dt / 210f).coerceAtLeast(0f); if (f > 0f) { flash[k.id] = f; alive = true } else flash.remove(k.id)
            if (n > 0.01f || f > 0f) { val q = place(k); val up = 2.5f * dp * n - 1.5f * dp * f; q.inset(-up, -up)
                fill.color = Color.argb((70 * n + 150 * f).toInt().coerceAtMost(220), 176, 139, 255); c.drawRoundRect(q, 10 * dp, 10 * dp, fill)
                edge.color = Color.argb((210 * max(n, f)).toInt(), 226, 212, 255); c.drawRoundRect(q, 10 * dp, 10 * dp, edge)
                if (k.types) { ink.color = Color.WHITE; ink.textSize = (21f + 5f * n) * dp; c.drawText(if (shift > 0) k.id.uppercase() else k.id, q.centerX(), q.centerY() - (ink.descent() + ink.ascent()) / 2, ink) } }
        }
        t?.hands?.forEachIndexed { i, h ->
            val on = h != null && now - h.finger.seenAt < 200
            seen[i] += ((if (on) 1f else 0f) - seen[i]) * (1f - kotlin.math.exp(-dt / 70f)); if (seen[i] < 0.02f) { spots[i].first.off(); spots[i].second.off(); return@forEachIndexed }
            alive = true; if (h == null) return@forEachIndexed
            val (fx, fy) = h.finger.at(now, lag = 0); val sx = px(spots[i].first.to(fx, dt)); val sy = py(spots[i].second.to(fy, dt)); val a = seen[i]
            hand(c, t, h, a, sx, sy)
            val hold = if (h.finger.pinching) 1f else 0f; val rad = (15f - 5f * hold) * dp
            halo.color = Color.BLACK; halo.shader = RadialGradient(sx, sy, rad * 2.1f, Color.argb((150 * a).toInt(), 176, 139, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP); c.drawCircle(sx, sy, rad * 2.1f, halo)
            fill.color = Color.argb((235 * a).toInt(), 255, 255, 255); c.drawCircle(sx, sy, (4.6f + 2.2f * hold) * dp, fill); edge.color = Color.argb((230 * a).toInt(), 214, 196, 255); c.drawCircle(sx, sy, rad, edge)
        }
        if (alive || now < awakeUntil) postInvalidateOnAnimation() else frameAt = 0L
    }

    /** The hand itself, faint, with its fingertip held to the light so the two never drift apart. */
    private fun hand(c: Canvas, t: AirTypist, h: AirTypist.Hand, a: Float, sx: Float, sy: Float) {
        val j = h.joints; if (j.size < 42) return
        fun x(i: Int) = px(t.zone.boardX(j[i * 2]))
        fun y(i: Int) = py(t.zone.boardY(j[i * 2 + 1]))
        val ox = sx - x(8); val oy = sy - y(8); bone.color = Color.argb((74 * a).toInt(), 190, 170, 255)
        c.save(); c.clipRect(0f, strip, width.toFloat(), height.toFloat())
        for ((p, q) in LINKS) c.drawLine(x(p) + ox, y(p) + oy, x(q) + ox, y(q) + oy, bone)
        c.restore()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) { MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> { val i = e.actionIndex; val bx = (e.getX(i) - 6 * dp) / (width - 12 * dp); val by = (e.getY(i) - strip) / (height - strip - foot - 10 * dp); AirBoard.near(words + page, bx, by)?.let { k -> touch(k); if (k.id == AirBoard.BACK) postDelayed(again, 430) } }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(again) }
        return true
    }
    private val again = object : Runnable { override fun run() { (page.firstOrNull { it.id == AirBoard.BACK } ?: return).let(touch); postDelayed(this, 70) } }
    override fun onDetachedFromWindow() { removeCallbacks(again); super.onDetachedFromWindow() }

    private companion object { val LINKS = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 4, 0 to 5, 5 to 6, 6 to 7, 7 to 8, 5 to 9, 9 to 10, 10 to 11, 11 to 12, 9 to 13, 13 to 14, 14 to 15, 15 to 16, 13 to 17, 0 to 17, 17 to 18, 18 to 19, 19 to 20) }
}
