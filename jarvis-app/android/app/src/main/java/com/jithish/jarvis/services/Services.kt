package com.jithish.jarvis.services

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.service.quicksettings.TileService
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.jithish.jarvis.JarvisApp
import com.jithish.jarvis.core.OpenWakeWord
import com.jithish.jarvis.core.WakeTrigger
import com.jithish.jarvis.engine.WakeDebug
import com.jithish.jarvis.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Listens for "Hey Jarvis" all day. The microphone audio never leaves the phone: the wake
 * model runs here, and only after it hears its name does JARVIS start a real conversation.
 */
class WakeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    /** 0.4.0: keeps the phone's processor awake enough to hear "Hey Jarvis" with the screen off. */
    private var wakeLock: PowerManager.WakeLock? = null

    private fun holdAwake(on: Boolean) {
        if (on && wakeLock?.isHeld != true) {
            wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:wake").apply {
                setReferenceCounted(false); runCatching { acquire() }
            }
        } else if (!on) {
            wakeLock?.let { if (it.isHeld) runCatching { it.release() } }; wakeLock = null
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            JarvisApp.engine.settings.update { it.copy(wakeEnabled = false) }
            stopSelf(); return START_NOT_STICKY
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stopSelf(); return START_NOT_STICKY
        }
        val notification = notification()
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(NOTE_ID, notification)
        } catch (e: Exception) {
            // Android refuses a microphone service started from the background; the app retries when opened.
            stopSelf(); return START_NOT_STICKY
        }
        if (loop?.isActive != true) loop = scope.launch { listenLoop() }
        WakeScreen.cancelRestartNote(this)
        return START_STICKY
    }

    private suspend fun listenLoop() {
        val engine = JarvisApp.engine
        val detector = runCatching {
            OpenWakeWord(asset("melspectrogram.onnx"), asset("embedding_model.onnx"), asset("hey_jarvis_v0.1.onnx"))
        }.getOrElse { e ->
            android.util.Log.e("JarvisWake", "wake word failed to start", e)
            engine.wakeDebug.value = WakeDebug(problem = "The wake word couldn't start: ${e.message}")
            withContext(Dispatchers.Main) { engine.notice("The wake word couldn't start: ${e.message}") }
            stopSelf(); return
        }
        engine.wakeDebug.value = WakeDebug(running = true, threshold = engine.settings.value.wakeThreshold)
        android.util.Log.i("JarvisWake", "listening for Hey Jarvis")
        var silent = 0L
        var peak = 0f
        var lastShown = 0L
        var record: AudioRecord? = null
        val buffer = ShortArray(OpenWakeWord.CHUNK)
        var trigger = WakeTrigger(engine.settings.value.wakeThreshold)
        var threshold = engine.settings.value.wakeThreshold
        try {
            while (scope.isActive) {
                holdAwake(engine.settings.value.screenOffWake)
                if (engine.wakePaused) {
                    record?.let { runCatching { it.stop() }; it.release() }; record = null
                    engine.wakeMicOpen = false
                    engine.wakeDebug.value = engine.wakeDebug.value.copy(micOpen = false, level = 0f)
                    detector.reset()
                    delay(250); continue
                }
                if (record == null) {
                    record = openMic() ?: run {
                        engine.wakeDebug.value = engine.wakeDebug.value.copy(micOpen = false, problem = "The microphone couldn't be opened. Another app may be using it.")
                        delay(2000); null
                    }
                    if (record == null) continue
                    engine.wakeDebug.value = engine.wakeDebug.value.copy(micOpen = true, problem = "")
                    engine.wakeMicOpen = true
                }
                val n = record.read(buffer, 0, buffer.size)
                if (n <= 0) { delay(50); continue }
                // While JARVIS is talking, hearing its name means "stop and listen", so ask for a surer match.
                val t = (engine.settings.value.wakeThreshold + if (engine.busyTalking) 0.15f else 0f).coerceAtMost(0.9f)
                if (t != threshold) { threshold = t; trigger = WakeTrigger(t) }
                // Loudness and silence, for the test screen and to spot a microphone held by another app.
                var sum = 0.0; var nonZero = false
                for (k in 0 until n) { val v = buffer[k].toInt(); sum += v.toDouble() * v; if (v != 0) nonZero = true }
                val rms = kotlin.math.sqrt(sum / n).toFloat()
                silent = if (nonZero) 0 else silent + n * 1000L / OpenWakeWord.SAMPLE_RATE
                val score = detector.process(buffer, n) ?: continue
                peak = maxOf(score, peak * 0.97f)
                val nowMs = android.os.SystemClock.elapsedRealtime()
                if (nowMs - lastShown > 120) {
                    lastShown = nowMs
                    engine.wakeDebug.value = engine.wakeDebug.value.copy(
                        running = true, micOpen = true, level = (rms / 3000f).coerceIn(0f, 1f), score = score, peak = peak, threshold = t, silentMs = silent,
                        problem = if (silent > 3000) "Your phone is giving JARVIS silence: another app may be holding the microphone." else "",
                    )
                }
                if (trigger.feed(score)) {
                    android.util.Log.i("JarvisWake", "heard Hey Jarvis (score $score)")
                    engine.wakeDebug.value = engine.wakeDebug.value.copy(heardAt = System.currentTimeMillis(), peak = maxOf(peak, score))
                    record.let { runCatching { it.stop() }; it.release() }; record = null
                    engine.wakeMicOpen = false
                    detector.reset()
                    withContext(Dispatchers.Main) { engine.onWake() }
                    delay(600)
                }
            }
        } finally {
            record?.let { runCatching { it.stop() }; it.release() }
            engine.wakeMicOpen = false
            engine.wakeDebug.value = engine.wakeDebug.value.copy(running = false, micOpen = false, level = 0f)
            detector.close()
        }
    }

    private fun openMic(): AudioRecord? {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return null
        val min = AudioRecord.getMinBufferSize(OpenWakeWord.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        return runCatching {
            @Suppress("MissingPermission")
            val r = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, OpenWakeWord.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, OpenWakeWord.CHUNK * 4),
            )
            if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); null } else {
                // Helps hear "Hey Jarvis" over JARVIS's own voice on phones that support it.
                if (android.media.audiofx.AcousticEchoCanceler.isAvailable()) runCatching { android.media.audiofx.AcousticEchoCanceler.create(r.audioSessionId)?.enabled = true }
                r.startRecording(); r
            }
        }.getOrNull()
    }

    private fun asset(name: String) = assets.open("wakeword/$name").use { it.readBytes() }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Hey Jarvis", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while JARVIS listens for its name"
                setShowBadge(false)
            })
        }
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, WakeService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(com.jithish.jarvis.R.drawable.ic_tile)
            .setContentTitle("Listening for \"Hey Jarvis\"")
            .setContentText("Works with the screen off. Sound stays on your phone until you say my name.")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        holdAwake(false)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "jarvis_wake"
        private const val NOTE_ID = 7
        private const val ACTION_STOP = "com.jithish.jarvis.STOP_WAKE"

        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, WakeService::class.java)) }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WakeService::class.java))
        }
    }
}

/**
 * 0.4.0: lights the screen for JARVIS when Android won't let an app open itself from the
 * background: a full-screen notification that opens the voice mode, even over the lock screen.
 */
object WakeScreen {
    private const val CHANNEL = "jarvis_wake_screen"
    private const val NOTE_ID = 8
    private const val RESTART_CHANNEL = "jarvis_restart"
    private const val RESTART_ID = 9

    fun canUseFullScreen(context: Context): Boolean =
        Build.VERSION.SDK_INT < 34 || context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    fun post(context: Context, intent: Intent) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "JARVIS answering", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Lights the screen when you say \"Hey Jarvis\""
                setSound(null, null)
                enableVibration(false)
            })
        }
        val pi = PendingIntent.getActivity(context, 3, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(com.jithish.jarvis.R.drawable.ic_tile)
            .setContentTitle("JARVIS")
            .setContentText("Listening")
            .setCategory(Notification.CATEGORY_CALL)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setTimeoutAfter(20_000)
            .build()
        runCatching { nm.notify(NOTE_ID, n) }
    }

    fun cancel(context: Context) = runCatching { context.getSystemService(NotificationManager::class.java).cancel(NOTE_ID) }

    /** After a restart Android won't let an app switch the microphone on by itself, so this asks for one tap. */
    fun postRestartNote(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(RESTART_CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(RESTART_CHANNEL, "Turn listening back on", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val pi = PendingIntent.getActivity(context, 4, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(context, RESTART_CHANNEL)
            .setSmallIcon(com.jithish.jarvis.R.drawable.ic_tile)
            .setContentTitle("Tap to turn \"Hey Jarvis\" back on")
            .setContentText("Your phone restarted. Android needs one tap before JARVIS can listen again.")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(RESTART_ID, n) }
    }

    fun cancelRestartNote(context: Context) = runCatching { context.getSystemService(NotificationManager::class.java).cancel(RESTART_ID) }
}

/**
 * For the automated emulator test only: acts as if "Hey Jarvis" was heard. It only accepts
 * broadcasts from senders holding the DUMP permission, which ordinary apps can't get
 * (only the system and a computer connected with adb), so nothing else can trigger it.
 */
class WakeTestReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == "com.jithish.jarvis.TEST_WAKE") JarvisApp.engine.onWake()
    }
}

/** After a restart or an update, reminds the owner to turn "Hey Jarvis" back on with one tap. */
class BootReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val a = intent.action
        if (a != Intent.ACTION_BOOT_COMPLETED && a != Intent.ACTION_MY_PACKAGE_REPLACED && a != "android.intent.action.QUICKBOOT_POWERON") return
        if (JarvisApp.engine.settings.value.wakeEnabled) WakeScreen.postRestartNote(context)
    }
}

/**
 * Screen access, only when the owner turns it on: reads the text on screen, and taps,
 * scrolls or types when asked. It never reads password boxes.
 */
class JarvisAccessibility : AccessibilityService() {
    private var bubble: TextView? = null

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onUnbind(intent: Intent?): Boolean { instance = null; removeBubble(); return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; removeBubble(); super.onDestroy() }

    fun screenText(): String? {
        val root = rootInActiveWindow ?: return null
        val lines = LinkedHashSet<String>()
        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 40 || lines.size > 400) return
            if (!node.isPassword) {
                node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { lines += it }
                if (node.text.isNullOrBlank()) node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() && it.length > 1 }?.let { lines += it }
            }
            for (i in 0 until node.childCount) walk(node.getChild(i), depth + 1)
        }
        walk(root, 0)
        val app = root.packageName?.toString().orEmpty()
        return ("App: $app\n" + lines.joinToString("\n")).take(6000)
    }

    fun global(action: String): Boolean = performGlobalAction(
        when (action) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            else -> GLOBAL_ACTION_NOTIFICATIONS
        },
    )

    fun lockScreen(): Boolean = performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)

    fun screenshot(): Boolean = performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)

    fun scroll(down: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = findFirst(root) { it.isScrollable } ?: return false
        return target.performAction(if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
    }

    fun tap(text: String): String {
        if (text.isBlank()) return "Which item should I tap?"
        val root = rootInActiveWindow ?: return "I can't see the screen right now."
        val matches = root.findAccessibilityNodeInfosByText(text).filter { it.isVisibleToUser }
        val node = matches.firstOrNull { it.text?.toString().equals(text, true) || it.contentDescription?.toString().equals(text, true) }
            ?: matches.firstOrNull() ?: return "I couldn't find \"$text\" on the screen."
        var clickable: AccessibilityNodeInfo? = node
        while (clickable != null && !clickable.isClickable) clickable = clickable.parent
        return if (clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) "Tapped $text." else "\"$text\" can't be tapped."
    }

    fun type(text: String): String {
        val root = rootInActiveWindow ?: return "I can't see the screen right now."
        val box = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findFirst(root) { it.isEditable && it.isVisibleToUser }
            ?: return "There's no text box to type in."
        if (box.isPassword) return "That's a password box, so I won't type in it."
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        return if (box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) "Typed it." else "That box didn't accept the text."
    }

    private fun findFirst(node: AccessibilityNodeInfo?, depth: Int = 0, test: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (node == null || depth > 40) return null
        if (test(node)) return node
        for (i in 0 until node.childCount) findFirst(node.getChild(i), depth + 1, test)?.let { return it }
        return null
    }

    /** A floating card at the top of the screen with JARVIS's translation. Tap it to close. */
    fun showBubble(text: String) {
        android.os.Handler(mainLooper).post {
            removeBubble()
            val wm = getSystemService(WindowManager::class.java)
            val dp = resources.displayMetrics.density
            val view = TextView(this).apply {
                setText(text)
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setLineSpacing(0f, 1.15f)
                setPadding((18 * dp).toInt(), (14 * dp).toInt(), (18 * dp).toInt(), (14 * dp).toInt())
                background = GradientDrawable().apply {
                    cornerRadius = 22 * dp
                    setColor(Color.argb(235, 12, 16, 28))
                    setStroke((1 * dp).toInt(), Color.argb(120, 79, 209, 255))
                }
                maxLines = 14
                setOnClickListener { removeBubble() }
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP
                x = 0; y = (48 * dp).toInt()
                horizontalMargin = 0.03f
            }
            runCatching { wm.addView(view, lp); bubble = view }
            view.postDelayed({ if (bubble === view) removeBubble() }, 30_000)
        }
    }

    private fun removeBubble() {
        bubble?.let { v -> runCatching { getSystemService(WindowManager::class.java).removeView(v) } }
        bubble = null
    }

    companion object {
        @Volatile var instance: JarvisAccessibility? = null
    }
}

/** Notification access, only when the owner turns it on, so JARVIS can read out what you missed. */
class NotificationReader : NotificationListenerService() {
    override fun onListenerConnected() { instance = this }
    override fun onListenerDisconnected() { instance = null }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onNotificationPosted(sbn: StatusBarNotification?) {}

    /** App names of waiting notifications, newest first. */
    fun recentApps(limit: Int): List<String> {
        val pm = packageManager
        return runCatching { activeNotifications.orEmpty() }.getOrDefault(emptyArray())
            .filter { it.packageName != packageName && !it.isOngoing && (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 }
            .sortedByDescending { it.postTime }
            .take(limit)
            .map { sbn -> runCatching { pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrDefault(sbn.packageName) }
    }

    fun recent(limit: Int): List<String> {
        val pm = packageManager
        return runCatching { activeNotifications.orEmpty() }.getOrDefault(emptyArray())
            .filter { it.packageName != packageName && !it.isOngoing && (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 }
            .sortedByDescending { it.postTime }
            .mapNotNull { sbn ->
                val extras = sbn.notification.extras
                val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
                if (title.isBlank() && text.isBlank()) return@mapNotNull null
                val app = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrDefault(sbn.packageName)
                "$app – $title: ${text.take(200)}"
            }
            .take(limit)
    }

    companion object {
        @Volatile var instance: NotificationReader? = null
    }
}

/** Quick Settings tile: one tap from anywhere to talk. */
class TalkTile : TileService() {
    override fun onClick() {
        val intent = Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_LISTEN, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 3, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
