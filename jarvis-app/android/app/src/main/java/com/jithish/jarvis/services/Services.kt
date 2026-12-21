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
import com.jithish.jarvis.core.MicLevel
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
data class MicInput(val source: Int, val name: String, val echoCancel: Boolean)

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
        if (intent?.action == ACTION_RESTART) { loop?.cancel(); loop = null }
        // Opened again from the app: reopen the microphone now that Android allows it to hear.
        if (loop?.isActive == true) reopen = true else loop = scope.launch { listenLoop() }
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
        // 0.6.0: if one microphone input gives silence, JARVIS tries the next one, and remembers the one that works.
        var input = engine.settings.value.wakeMicInput.coerceIn(0, INPUTS.lastIndex)
        var triedThisRound = 0
        var heardSound = false
        var muted = false
        var others = 0
        var askedForTap = false
        // 0.7.0: the last two seconds of sound, so Voice ID can check who said "Hey Jarvis".
        val claps = com.jithish.jarvis.core.ClapDetector(OpenWakeWord.SAMPLE_RATE)
        val ring = ShortArray(OpenWakeWord.SAMPLE_RATE * 2)
        var ringPos = 0
        var ringFull = false
        fun clip(): ShortArray = if (!ringFull) ring.copyOf(ringPos) else ShortArray(ring.size) { ring[(ringPos + it) % ring.size] }
        fun close() {
            record?.let { runCatching { it.stop() }; it.release() }; record = null
            engine.wakeMicOpen = false
        }
        try {
            while (scope.isActive) {
                holdAwake(engine.settings.value.screenOffWake)
                if (engine.wakePaused) {
                    close()
                    engine.wakeDebug.value = engine.wakeDebug.value.copy(micOpen = false, level = 0f)
                    detector.reset()
                    delay(250); continue
                }
                if (reopen) { reopen = false; close(); silent = 0; triedThisRound = 0 }
                if (record == null) {
                    record = openMic(INPUTS[input]) ?: run {
                        engine.wakeDebug.value = engine.wakeDebug.value.copy(micOpen = false, input = INPUTS[input].name, problem = "The microphone couldn't be opened. Another app may be using it.")
                        input = (input + 1) % INPUTS.size
                        delay(1500); null
                    }
                    if (record == null) continue
                    android.util.Log.i("JarvisWake", "microphone open: ${INPUTS[input].name}")
                    heardSound = false
                    engine.wakeDebug.value = engine.wakeDebug.value.copy(micOpen = true, input = INPUTS[input].name)
                    engine.wakeMicOpen = true
                }
                val rec = record ?: continue
                val n = rec.read(buffer, 0, buffer.size)
                if (n <= 0) { delay(50); continue }
                for (k in 0 until n) { ring[ringPos] = buffer[k]; ringPos++; if (ringPos == ring.size) { ringPos = 0; ringFull = true } }
                // While JARVIS is talking, hearing its name means "stop and listen", so ask for a surer match.
                val t = (engine.settings.value.wakeThreshold + if (engine.busyTalking) 0.15f else 0f).coerceAtMost(0.9f)
                if (t != threshold) { threshold = t; trigger = WakeTrigger(t) }
                var sum = 0.0
                for (k in 0 until n) { val v = buffer[k].toDouble(); sum += v * v }
                val rms = kotlin.math.sqrt(sum / n).toFloat()
                if (MicLevel.isSilent(buffer, n)) {
                    silent += n * 1000L / OpenWakeWord.SAMPLE_RATE
                } else {
                    silent = 0
                    if (!heardSound) {
                        heardSound = true; triedThisRound = 0; askedForTap = false
                        if (engine.settings.value.wakeMicInput != input) { val i = input; engine.settings.update { it.copy(wakeMicInput = i) } }
                    }
                }
                if (silent > 2500) {
                    // Pure silence: Android is muting JARVIS or another input is needed. Look, then try the next input.
                    val (m, o) = micState(rec)
                    muted = m; others = o
                    android.util.Log.w("JarvisWake", "silence on ${INPUTS[input].name} (muted by Android: $m, other apps recording: $o)")
                    close(); silent = 0
                    input = (input + 1) % INPUTS.size
                    triedThisRound++
                    if (triedThisRound >= INPUTS.size) {
                        triedThisRound = 0
                        engine.wakeDebug.value = engine.wakeDebug.value.copy(
                            level = 0f, mutedByAndroid = muted, otherRecorders = others,
                            problem = when {
                                others > 0 -> "Another app is using the microphone, so your phone gives JARVIS silence. Close that app (a call or screen recorder, for example), then tap Fix microphone."
                                muted || !engine.activityVisible -> "Android is muting the microphone for JARVIS. Tap Fix microphone; if that doesn't help, check that Microphone access is on in your quick settings."
                                else -> "Every microphone input gives silence. Check that Microphone access is on in your quick settings and JARVIS has microphone permission."
                            },
                        )
                        // Android only lets an app switch the microphone back on while it's open, so ask for one tap.
                        if (!engine.activityVisible && !askedForTap) { askedForTap = true; WakeScreen.postRestartNote(this, fix = true) }
                        delay(if (engine.activityVisible) 1500 else 20_000)
                    }
                    continue
                }
                // 0.8.0: two quick claps wake JARVIS too.
                if (engine.settings.value.clapWake && claps.feed(buffer, n)) {
                    android.util.Log.i("JarvisClap", "heard a double clap")
                    close()
                    detector.reset(); claps.reset()
                    ringPos = 0; ringFull = false
                    withContext(Dispatchers.Main) { engine.onWake(null) }
                    delay(600)
                    continue
                }
                val score = detector.process(buffer, n) ?: continue
                peak = maxOf(score, peak * 0.97f)
                val nowMs = android.os.SystemClock.elapsedRealtime()
                if (nowMs - lastShown > 120) {
                    lastShown = nowMs
                    engine.wakeDebug.value = engine.wakeDebug.value.copy(
                        running = true, micOpen = true, level = MicLevel.meter(rms), score = score, peak = peak, threshold = t, silentMs = silent,
                        input = INPUTS[input].name, mutedByAndroid = false, otherRecorders = 0,
                        problem = if (heardSound) "" else engine.wakeDebug.value.problem,
                    )
                }
                if (trigger.feed(score)) {
                    android.util.Log.i("JarvisWake", "heard Hey Jarvis (score $score)")
                    engine.wakeDebug.value = engine.wakeDebug.value.copy(heardAt = System.currentTimeMillis(), peak = maxOf(peak, score))
                    close()
                    detector.reset()
                    val heard = clip()
                    ringPos = 0; ringFull = false
                    withContext(Dispatchers.Main) { engine.onWake(heard) }
                    delay(600)
                }
            }
        } finally {
            close()
            engine.wakeDebug.value = engine.wakeDebug.value.copy(running = false, micOpen = false, level = 0f)
            detector.close()
        }
    }

    /** Whether Android is muting our recording, and how many other recordings are running. */
    private fun micState(r: AudioRecord): Pair<Boolean, Int> = runCatching {
        val configs = getSystemService(android.media.AudioManager::class.java).activeRecordingConfigurations
        val ours = configs.firstOrNull { it.clientAudioSessionId == r.audioSessionId }
        val muted = Build.VERSION.SDK_INT >= 29 && ours?.isClientSilenced == true
        muted to configs.count { it.clientAudioSessionId != r.audioSessionId }
    }.getOrDefault(false to 0)

    private fun openMic(input: MicInput): AudioRecord? {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return null
        val min = AudioRecord.getMinBufferSize(OpenWakeWord.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        return runCatching {
            @Suppress("MissingPermission")
            val r = AudioRecord(
                input.source, OpenWakeWord.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, OpenWakeWord.CHUNK * 4),
            )
            if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); null } else {
                // Helps hear "Hey Jarvis" over JARVIS's own voice on phones that support it.
                if (input.echoCancel && android.media.audiofx.AcousticEchoCanceler.isAvailable()) runCatching { android.media.audiofx.AcousticEchoCanceler.create(r.audioSessionId)?.enabled = true }
                r.startRecording()
                if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) { r.release(); null } else r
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
        private const val ACTION_RESTART = "com.jithish.jarvis.RESTART_WAKE"
        @Volatile private var reopen = false

        /** The microphone inputs to try, in order. Some phones give silence on one and sound on another. */
        val INPUTS = buildList {
            add(MicInput(MediaRecorder.AudioSource.VOICE_RECOGNITION, "Voice recognition", true))
            add(MicInput(MediaRecorder.AudioSource.MIC, "Main microphone", false))
            add(MicInput(MediaRecorder.AudioSource.VOICE_RECOGNITION, "Voice recognition, plain", false))
            add(MicInput(MediaRecorder.AudioSource.CAMCORDER, "Camera microphone", false))
            add(MicInput(MediaRecorder.AudioSource.VOICE_COMMUNICATION, "Call microphone", false))
            add(MicInput(MediaRecorder.AudioSource.UNPROCESSED, "Raw microphone", false))
        }

        /** Restarts listening from scratch. Call it while the app is open, so Android lets JARVIS hear. */
        fun restart(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, WakeService::class.java).setAction(ACTION_RESTART)) }
        }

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
    fun postRestartNote(context: Context, fix: Boolean = false) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(RESTART_CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(RESTART_CHANNEL, "Turn listening back on", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val pi = PendingIntent.getActivity(context, 4, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(context, RESTART_CHANNEL)
            .setSmallIcon(com.jithish.jarvis.R.drawable.ic_tile)
            .setContentTitle("Tap to turn \"Hey Jarvis\" back on")
            .setContentText(if (fix) "Android muted the microphone for JARVIS. One tap lets it listen again."
                else "Your phone restarted. Android needs one tap before JARVIS can listen again.")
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
        if (intent.action != "com.jithish.jarvis.TEST_WAKE") return
        val e = JarvisApp.engine
        when {
            intent.getBooleanExtra("glow", false) -> e.demoGlow()
            // 0.7.0 test hooks: ask something as if spoken, tap the orb, or a hand movement.
            intent.hasExtra("ask") -> e.submit(intent.getStringExtra("ask").orEmpty())
            intent.getBooleanExtra("orbtap", false) -> e.wakeByHand(proof = true)
            // 0.8.0 test hook: a message arriving, to hear the announcement.
            // 0.9.0 test hooks: ring a reminder now; point live answers at a stand-in server.
            intent.hasExtra("ring") -> com.jithish.jarvis.engine.ReminderAlarms.list().lastOrNull()?.let { com.jithish.jarvis.engine.ReminderAlarms.ring(context, it.id) }
            intent.hasExtra("webbase") -> e.webLookupBase = intent.getStringExtra("webbase").orEmpty()
            intent.hasExtra("announce") -> e.onNotification(com.jithish.jarvis.core.Incoming("WhatsApp", "com.whatsapp", intent.getStringExtra("announce").orEmpty(), "Are you free at 6?"))
            intent.hasExtra("motion") -> runCatching { com.jithish.jarvis.core.Motion.valueOf(intent.getStringExtra("motion").orEmpty()) }.getOrNull()?.let(e::onMotion)
            else -> e.onWake()
        }
    }
}

/** After a restart or an update, reminds the owner to turn "Hey Jarvis" back on with one tap. */
class BootReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val a = intent.action
        if (a != Intent.ACTION_BOOT_COMPLETED && a != Intent.ACTION_MY_PACKAGE_REPLACED && a != "android.intent.action.QUICKBOOT_POWERON") return
        if (JarvisApp.engine.settings.value.wakeEnabled) WakeScreen.postRestartNote(context)
        // 0.9.0: reminders survive a restart or an update.
        runCatching { com.jithish.jarvis.engine.ReminderAlarms.rescheduleAll(context) }
    }
}

/**
 * Screen access, only when the owner turns it on: reads the text on screen, and taps,
 * scrolls or types when asked. It never reads password boxes.
 */
class JarvisAccessibility : AccessibilityService() {
    private var bubble: TextView? = null

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 0.9.0: the guide ring goes once the screen changes (the owner tapped something).
        if (guide != null && event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) android.os.Handler(mainLooper).postDelayed({ removeGuide() }, 400)
    }
    override fun onInterrupt() {}
    override fun onUnbind(intent: Intent?): Boolean { instance = null; removeBubble(); removeGuide(); return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; removeBubble(); removeGuide(); super.onDestroy() }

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

    /**
     * 0.7.0: a picture of the screen for "what's this?", taken only when the owner asks. It goes
     * to JARVIS's vision brain with the question and isn't saved anywhere. Android 11+.
     */
    suspend fun capture(): android.graphics.Bitmap? {
        if (Build.VERSION.SDK_INT < 30) return null
        return kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            runCatching {
                takeScreenshot(android.view.Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                    override fun onSuccess(result: ScreenshotResult) {
                        val bmp = runCatching {
                            val hw = android.graphics.Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                            hw?.copy(android.graphics.Bitmap.Config.ARGB_8888, false).also { hw?.recycle() }
                        }.getOrNull()
                        runCatching { result.hardwareBuffer.close() }
                        if (cont.isActive) cont.resumeWith(Result.success(bmp))
                    }
                    override fun onFailure(errorCode: Int) {
                        android.util.Log.w("JarvisScreen", "screenshot failed: $errorCode")
                        if (cont.isActive) cont.resumeWith(Result.success(null))
                    }
                })
            }.onFailure { if (cont.isActive) cont.resumeWith(Result.success(null)) }
        }
    }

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

    // ---------- 0.9.0: guide mode ----------

    private var guide: android.view.View? = null

    /**
     * Guide mode: draws a glowing ring around the thing to tap, with a short instruction,
     * instead of tapping it. The ring goes when tapped or after 25 seconds.
     */
    fun highlight(target: String, instruction: String): String {
        val root = rootInActiveWindow ?: return "I can't see the screen right now."
        val matches = root.findAccessibilityNodeInfosByText(target).filter { it.isVisibleToUser }
        val node = matches.firstOrNull { it.text?.toString().equals(target, true) || it.contentDescription?.toString().equals(target, true) }
            ?: matches.firstOrNull() ?: return "I couldn't find \"$target\" on the screen."
        val box = android.graphics.Rect().also { node.getBoundsInScreen(it) }
        if (box.isEmpty) return "I couldn't find \"$target\" on the screen."
        val label = instruction.ifBlank { "Tap $target" }
        android.os.Handler(mainLooper).post {
            removeGuide()
            val wm = getSystemService(WindowManager::class.java)
            val dp = resources.displayMetrics.density
            val view = GuideRing(this, box, label, dp).apply { setOnClickListener { removeGuide() } }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.TOP or Gravity.START }
            runCatching { wm.addView(view, lp); guide = view }
            view.postDelayed({ if (guide === view) removeGuide() }, 25_000)
        }
        return "Showing it on screen: $label."
    }

    fun removeGuide() {
        guide?.let { v -> runCatching { getSystemService(WindowManager::class.java).removeView(v) } }
        guide = null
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
    /** Keys already announced, so an updated notification isn't announced twice. */
    private val announced = LinkedHashMap<String, Long>()

    /** 0.8.0: JARVIS says who's calling or who messaged (Settings decides which, and how much). */
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName == packageName) return
        val n = sbn.notification
        val isCall = n.category == Notification.CATEGORY_CALL
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if (sbn.isOngoing && !isCall) return
        // Only new things, not updates to old ones.
        val now = System.currentTimeMillis()
        if (now - sbn.postTime > 10_000) return
        val key = sbn.key + "|" + (n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.hashCode() ?: 0)
        if (announced.containsKey(key) || (isCall && announced.keys.any { it.startsWith(sbn.key + "|") && now - (announced[it] ?: 0) < 60_000 })) return
        announced[key] = now
        if (announced.size > 60) announced.keys.take(20).toList().forEach { announced.remove(it) }
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        val app = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrDefault(sbn.packageName)
        val incoming = com.jithish.jarvis.core.Incoming(app, sbn.packageName, title, if (isCall && text.isBlank()) "Incoming call" else text,
            category = if (isCall) "call" else n.category, ongoing = sbn.isOngoing && !isCall)
        android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { com.jithish.jarvis.JarvisApp.engine.onNotification(incoming) } }
    }

    /** App names of waiting notifications, newest first. */
    fun recentApps(limit: Int): List<String> {
        val pm = packageManager
        return runCatching { activeNotifications.orEmpty() }.getOrDefault(emptyArray())
            .filter { it.packageName != packageName && !it.isOngoing && (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 }
            .sortedByDescending { it.postTime }
            .take(limit)
            .map { sbn -> runCatching { pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrDefault(sbn.packageName) }
    }

    /** 0.8.0: missed calls and who messaged, for the welcome home. */
    fun whileAway(): Pair<Int, List<String>> {
        var missed = 0
        val who = mutableListOf<String>()
        runCatching { activeNotifications.orEmpty() }.getOrDefault(emptyArray())
            .filter { it.packageName != packageName && (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 }
            .sortedByDescending { it.postTime }
            .forEach { sbn ->
                val e = sbn.notification.extras
                val title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                val text = e.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
                if (title.contains("missed call", true) || text.contains("missed call", true)) { missed++; return@forEach }
                val n = com.jithish.jarvis.core.Incoming("", sbn.packageName, title, text, sbn.notification.category, sbn.isOngoing)
                if (com.jithish.jarvis.core.Announcer.line(n, "sir", readText = false, unlocked = false) != null && n.category != "call") who += title.take(30)
            }
        return missed to who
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


/** 0.9.0: the guide-mode ring: a pulsing cyan ring around a button, with its instruction. */
private class GuideRing(context: Context, private val box: android.graphics.Rect, private val label: String, private val dp: Float) : android.view.View(context) {
    private val ring = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; color = Color.rgb(82, 216, 255) }
    private val glow = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; color = Color.argb(90, 82, 216, 255) }
    private val card = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(235, 8, 14, 24) }
    private val text = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 16 * dp }
    private val start = System.currentTimeMillis()
    private val here = IntArray(2)

    override fun onDraw(c: android.graphics.Canvas) {
        getLocationOnScreen(here)
        val t = ((System.currentTimeMillis() - start) % 1400) / 1400f
        val r = android.graphics.RectF(box).apply { offset(-here[0].toFloat(), -here[1].toFloat()); inset(-8 * dp, -8 * dp) }
        val pulse = 6 * dp * kotlin.math.sin(t * Math.PI).toFloat()
        glow.strokeWidth = 10 * dp
        c.drawRoundRect(android.graphics.RectF(r).apply { inset(-pulse, -pulse) }, 18 * dp, 18 * dp, glow)
        ring.strokeWidth = 3 * dp
        c.drawRoundRect(r, 16 * dp, 16 * dp, ring)
        val w = text.measureText(label) + 32 * dp
        val h = 44 * dp
        val below = r.bottom + 16 * dp + h < height
        val top = if (below) r.bottom + 14 * dp else r.top - 14 * dp - h
        val left = (r.centerX() - w / 2).coerceIn(12 * dp, width - w - 12 * dp)
        c.drawRoundRect(android.graphics.RectF(left, top, left + w, top + h), 22 * dp, 22 * dp, card)
        c.drawRoundRect(android.graphics.RectF(left, top, left + w, top + h), 22 * dp, 22 * dp, ring.apply { strokeWidth = 1 * dp })
        c.drawText(label, left + 16 * dp, top + h / 2 + text.textSize / 3, text)
        postInvalidateOnAnimation()
    }
}
