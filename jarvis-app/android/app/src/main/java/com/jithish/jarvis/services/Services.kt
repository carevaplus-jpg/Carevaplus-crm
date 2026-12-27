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
            up = true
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
        val ear = com.jithish.jarvis.core.WakeEar(detector)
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
                    ear.reset()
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
                    ear.reset(); claps.reset()
                    ringPos = 0; ringFull = false
                    withContext(Dispatchers.Main) { engine.onWake(null) }
                    delay(600)
                    continue
                }
                val score = ear.process(buffer, n) ?: continue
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
                    ear.reset()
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
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, OpenWakeWord.CHUNK * 2 * 16), // over a second, so nothing is lost while the ear catches up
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
        up = false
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
        /** 4.0.1: Android lets JARVIS hear in the background, because this service is running. */
        @Volatile var up = false; private set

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
            // 1.0.0 test hooks: start a live job; point Astra at a stand-in server.
            intent.hasExtra("live") -> e.startLive(intent.getStringExtra("live").orEmpty(), intent.getBooleanExtra("hard", false), byWords = intent.getBooleanExtra("words", false))
            // 2.0.0 test hooks: which brain to use; run the first daily routine now; let go of the app's memory of the screen.
            intent.hasExtra("brain") -> e.useOpenJarvis(intent.getStringExtra("brain").orEmpty(), "qwen3:8b")
            // 3.6.0 test hook: several stand-in brains with limits of their own, or one; empty for the real ones.
            intent.hasExtra("lanes") -> { val n = intent.getIntExtra("n", 4); val base = intent.getStringExtra("lanes").orEmpty()
                if (base.isNotEmpty()) { e.webLookupBase = base; if (e.settings.value.keys["groq"].isNullOrBlank()) e.settings.update { it.copy(keys = it.keys + ("groq" to "stand-in")) } }
                e.testLanes = if (base.isEmpty()) emptyList() else listOf("groq" to "openai/gpt-oss-120b", "groq" to "qwen/qwen3.8-27b", "groq" to "openai/gpt-oss-20b", "gemini" to "gemini-3.8-flash").take(n).map { (p, m) -> com.jithish.jarvis.core.Route(p, "${com.jithish.jarvis.core.Providers.byId(p)!!.label} · $m", base, m, "stand-in") } }
            intent.hasExtra("routine") -> com.jithish.jarvis.engine.RoutineAlarms.list().firstOrNull()?.let { e.runRoutine(it) }
            intent.hasExtra("testplan") -> e.studio.sample()
            intent.hasExtra("tvsetup") -> { e.settings.update { it.copy(tvAddress = intent.getStringExtra("tvsetup").orEmpty(), tvCode = "", tvLink = "", tvGtvPin = "", tvSimpleIp = false) }
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch { e.tv.setUp() } }
            // 3.0.0: as if the router had given the TV another address since.
            intent.hasExtra("tvaddr") -> e.settings.update { it.copy(tvAddress = intent.getStringExtra("tvaddr").orEmpty()) }
            // 3.5.0: a stand-in for YouTube's search, and something for the phone to be playing.
            intent.hasExtra("ytbase") -> { e.tv.youtubeBase = intent.getStringExtra("ytbase").orEmpty(); e.settings.update { it.copy(appKeys = it.appKeys + (com.jithish.jarvis.engine.TvRoom.YOUTUBE to intent.getStringExtra("ytkey").orEmpty())) } }
            intent.hasExtra("phoneplays") -> PhonePlays.start(context, intent.getStringExtra("phoneplays").orEmpty())
            intent.hasExtra("tvdo") -> kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch { android.util.Log.i("JarvisTv", "tv said: " + e.tvTool(intent.getStringExtra("tvdo").orEmpty(), intent.getStringExtra("tvvalue").orEmpty())) }
            intent.hasExtra("updatetest") -> e.updater.testInfo = com.jithish.jarvis.core.UpdateInfo(99, "9.9.9-test", intent.getStringExtra("updatetest").orEmpty(),
                intent.getStringExtra("updatesha").orEmpty(), intent.getLongExtra("updatesize", 0L), "Test update")
            intent.hasExtra("session") -> if (intent.getBooleanExtra("session", true)) e.startLiveSession() else e.endLiveSession()
            intent.hasExtra("heard") -> e.submit(intent.getStringExtra("heard").orEmpty())
            intent.hasExtra("astrabase") -> { e.astraBase = intent.getStringExtra("astrabase").orEmpty(); e.settings.update { it.copy(openaiKey = "test-key") } }
            intent.hasExtra("ring") -> com.jithish.jarvis.engine.ReminderAlarms.list().lastOrNull()?.let { com.jithish.jarvis.engine.ReminderAlarms.ring(context, it.id) }
            intent.hasExtra("webbase") -> e.webLookupBase = intent.getStringExtra("webbase").orEmpty()
            intent.hasExtra("announce") -> e.onNotification(com.jithish.jarvis.core.Incoming("WhatsApp", "com.whatsapp", intent.getStringExtra("announce").orEmpty(), "Are you free at 6?"))
            // 3.1.0 test hooks: a message waiting since some minutes ago; the minute's look; a stand-in business server; every pattern read once by Android's own engine.
            intent.hasExtra("waits") -> { e.learner.came(intent.getStringExtra("waitspkg") ?: "com.whatsapp", intent.getStringExtra("waits").orEmpty(), intent.getStringExtra("text").orEmpty(), System.currentTimeMillis() - intent.getIntExtra("ago", 180) * 60_000L, false, false); kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch { e.learner.tick() } }
            intent.hasExtra("bizbase") -> { e.learner.bizBase = intent.getStringExtra("bizbase").orEmpty(); e.learner.connect(intent.getStringExtra("biz").orEmpty(), "owner@example.com", "stand-in") }
            intent.hasExtra("taughtdone") -> e.learner.finish(null)
            intent.hasExtra("patterns") -> android.util.Log.i("JarvisLearn", "patterns: " + com.jithish.jarvis.core.SelfCheck.patterns())
            // 3.2.0 test hooks: stand-ins for OpenAI's sign-in and ElevenLabs; the interpreter without a microphone; how much work JARVIS has done.
            intent.hasExtra("planbase") -> e.apps.planBase = intent.getStringExtra("planbase").orEmpty()
            intent.hasExtra("light") -> e.settings.update { it.copy(workLight = intent.getStringExtra("light") != "off") }
            intent.hasExtra("elevenbase") -> e.apps.elevenBase = intent.getStringExtra("elevenbase").orEmpty()
            // The air keyboard without a camera: a drawn hand types; and the hand reader on a picture from a file.
            intent.hasExtra("air") -> if (intent.getStringExtra("air") == "close") e.airKeys.close() else android.util.Log.i("JarvisAir", e.airKeys.open())
            intent.hasExtra("airtype") -> e.airKeys.demo(intent.getStringExtra("airtype").orEmpty())
            intent.hasExtra("airpic") -> kotlin.concurrent.thread { android.util.Log.i("JarvisAir", "picture: " + runCatching { com.jithish.jarvis.senses.HandCam.tryOn(context, java.io.File(context.getExternalFilesDir(null), intent.getStringExtra("airpic").orEmpty())) }.getOrElse { it.toString() }) }
            intent.hasExtra("kept") -> e.settings.value.let { k -> android.util.Log.i("JarvisStore", "kept: openai=${k.openaiKey.isNotBlank()} brain=${k.customBaseUrl.isNotBlank()} lessons=${e.learner.lessons.all.size} upgraded=${k.upgraded32}") }
            intent.hasExtra("say") -> e.interpreter.heard(intent.getStringExtra("say").orEmpty(), if (intent.getStringExtra("tongue") == "ta") com.jithish.jarvis.core.Tongue.TAMIL else com.jithish.jarvis.core.Tongue.ENGLISH)
            // 4.0.0 test hook: the character, or the orb in its place.
            // 4.1.0 test hook: a stand-in voice server, for timing the first sound.
            intent.hasExtra("voiceserver") -> e.settings.update { it.copy(voiceEngine = "server", voiceServer = intent.getStringExtra("voiceserver").orEmpty()) }
            // 4.0.1 test hooks: Android refuses the microphone so many times; something that needs a yes; the glow switched off.
            intent.hasExtra("deaf") -> { e.stopAll(); e.testDeaf = intent.getIntExtra("deaf", 0); e.wakeByHand(proof = true) }
            intent.hasExtra("yesno") -> kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch { android.util.Log.i("JarvisTalk", "answered: " + e.confirm(intent.getStringExtra("yesno").orEmpty(), "", "Delete")) }
            intent.hasExtra("glowon") -> e.settings.update { it.copy(siriGlow = intent.getBooleanExtra("glowon", true)) }
            intent.hasExtra("personon") -> e.settings.update { it.copy(personOn = intent.getBooleanExtra("personon", true)) }
            // 3.7.0 test hooks: the TV app on the same machine, its code, and something said into its remote.
            intent.hasExtra("wallpair") -> { e.wall.testHost = intent.getStringExtra("wallat").orEmpty(); e.go { android.util.Log.i("JarvisWall", "paired: " + e.wall.pair(intent.getStringExtra("wallpair").orEmpty())) } }
            intent.hasExtra("wallnames") -> e.settings.update { it.copy(wallNames = intent.getBooleanExtra("wallnames", true)) }
            intent.hasExtra("wallon") -> if (intent.getBooleanExtra("wallon", true)) e.wall.start() else e.wall.stop()
            // 3.7.0 test hooks: a line made of files, what the test call found, the switches, and the test call's buttons.
            intent.hasExtra("deskline") -> { e.desk.testLine = java.io.File(context.getExternalFilesDir(null), intent.getStringExtra("deskline").orEmpty()).takeIf { intent.getStringExtra("deskline") != "off" }; if (intent.getBooleanExtra("deskon", false)) { e.desk.pretend(); e.desk.set { it.copy(on = true, rings = intent.getIntExtra("rings", 4), reply = intent.getBooleanExtra("reply", false)) } }; android.util.Log.i("JarvisDesk", "missing: ${e.desk.missing()}") }
            intent.hasExtra("desktest") -> e.desk.startTest(intent.getStringExtra("desktest").orEmpty())
            intent.hasExtra("deskyes") -> e.desk.tell(intent.getStringExtra("deskyes") == "yes")
            intent.getBooleanExtra("desktake", false) -> e.desk.takeOver()
            intent.getBooleanExtra("deskfacts", false) -> e.go { if (com.jithish.jarvis.call.Helper.state(context) == com.jithish.jarvis.call.HelperState.ASK) com.jithish.jarvis.call.Helper.ask(); android.util.Log.i("JarvisDesk", "facts: " + e.desk.facts()) }
            intent.hasExtra("desksync") -> e.go { e.desk.sync() }
            intent.hasExtra("motion") -> runCatching { com.jithish.jarvis.core.Motion.valueOf(intent.getStringExtra("motion").orEmpty()) }.getOrNull()?.let(e::onMotion)
            else -> e.onWake()
        }
    }
}

/** For the emulator test: the phone "playing" a song, as any music app says it does. */
internal object PhonePlays {
    private var session: android.media.session.MediaSession? = null
    fun start(context: Context, title: String) {
        session?.release()
        session = android.media.session.MediaSession(context.applicationContext, "test").apply {
            fun state(s: Int) = setPlaybackState(android.media.session.PlaybackState.Builder().setActions(android.media.session.PlaybackState.ACTION_PAUSE or android.media.session.PlaybackState.ACTION_PLAY).setState(s, 95_000, if (s == android.media.session.PlaybackState.STATE_PLAYING) 1f else 0f).build())
            setMetadata(android.media.MediaMetadata.Builder().putString(android.media.MediaMetadata.METADATA_KEY_TITLE, title).putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, "Sony Music South").build())
            setCallback(object : android.media.session.MediaSession.Callback() { override fun onPause() { state(android.media.session.PlaybackState.STATE_PAUSED); android.util.Log.i("JarvisTv", "the phone was paused") } })
            state(android.media.session.PlaybackState.STATE_PLAYING); isActive = true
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
        runCatching { com.jithish.jarvis.engine.RoutineAlarms.rescheduleAll(context) }
        runCatching { com.jithish.jarvis.engine.LaterAlarms.rescheduleAll(context) }
        // 3.6.0: big jobs go on where they were.
        runCatching { JarvisApp.engine.missions.wake() }
        // 1.3.0: the new version comes back by itself when the owner was watching the update.
        if (a == Intent.ACTION_MY_PACKAGE_REPLACED) JarvisApp.engine.afterUpgrade()
    }
}

/**
 * Screen access, only when the owner turns it on: reads the text on screen, and taps,
 * scrolls or types when asked. It never reads password boxes.
 */
class JarvisAccessibility : AccessibilityService() {
    private var bubble: TextView? = null
    // 3.2.0: what's being listened for, when the screen last changed, and the glass pane over other apps.
    internal var watching = false; internal var chats = false; internal var working = false
    @Volatile private var changedAt = 0L
    /** 4.1.0: when the screen last changed, by [android.os.SystemClock.uptimeMillis]. */
    val movedAt: Long get() = if (working) changedAt else android.os.SystemClock.uptimeMillis()
    /** Nothing on the screen has changed since [since], so what was read then still holds. */
    fun sameSince(since: Long) = working && changedAt < since
    val stage by lazy { Stage(this, pill = { inkPill(false) }) }

    override fun onServiceConnected() { instance = this; attend(watching = false, chats = JarvisApp.engine.settings.value.followUps, working = JarvisApp.engine.liveRunning); JarvisApp.engine.eyesBack(this) }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (working && event != null && event.packageName != packageName) changedAt = android.os.SystemClock.uptimeMillis()
        // A drawing points at something on the page, so it goes when the page does.
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || event?.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) if (event.packageName != packageName && stage.written) stage.wipe(tied = true)
        // 3.1.0: the owner is showing JARVIS a job, or just pressed Send in a chat.
        if (event != null) JarvisApp.engine.learner.let { l ->
            l.hand?.event(event)
            if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED && l.chatsOn) runCatching { sentByHand(event) }.getOrNull()?.let { (pkg, who) -> l.answered(pkg, who) }
        }
        // 0.9.0: the guide ring goes once the screen changes (the owner tapped something).
        if (guide != null && event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) android.os.Handler(mainLooper).postDelayed({ removeGuide() }, 400)
    }
    override fun onInterrupt() {}
    override fun onUnbind(intent: Intent?): Boolean { instance = null; JarvisApp.engine.eyesShut(); removeBubble(); removeGuide(); hideLiveBar(); stage.close(); return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; removeBubble(); removeGuide(); hideLiveBar(); stage.close(); super.onDestroy() }

    fun screenText(): String? {
        val root = rootInActiveWindow ?: return null
        com.jithish.jarvis.core.HandsOff.name(root.packageName?.toString().orEmpty())?.let { return "App: $it\n(${com.jithish.jarvis.core.HandsOff.why(it)})" }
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
        // 3.2.0: Android 14 can picture just the app's own window, so JARVIS's light and arrow needn't blink out for it.
        if (Build.VERSION.SDK_INT >= 34) appWindow()?.let { w -> shoot { ex, cb -> takeScreenshotOfWindow(w.id, ex, cb) }?.let { return it } }
        withContext(Dispatchers.Main) { stage.hidden(true); panel.visible(false); TalkCard.visible(false); FloatingOrb.setVisibleForCapture(false); FloatingPerson.visible(false) }
        delay(90)
        return try { shoot { ex, cb -> takeScreenshot(android.view.Display.DEFAULT_DISPLAY, ex, cb) } }
            finally { withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) { stage.hidden(false); panel.visible(true); TalkCard.visible(true); FloatingOrb.setVisibleForCapture(true); FloatingPerson.visible(true) } }
    }

    /** The app the owner sees: the top application window, never JARVIS's own bars and rings. */
    fun frontApp(): String? = (appRoot() ?: rootInActiveWindow)?.packageName?.toString()

    private fun appWindow() = windows.filter { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }.sortedByDescending { it.layer }.firstOrNull { it.root != null }
    /** The front app's own tree, asked for once: each ask goes to the other app and back. */
    private fun appRoot() = windows.filter { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }.sortedByDescending { it.layer }.firstNotNullOfOrNull { it.root }

    @androidx.annotation.RequiresApi(30)
    private suspend fun shoot(take: (java.util.concurrent.Executor, TakeScreenshotCallback) -> Unit): android.graphics.Bitmap? {
        return kotlinx.coroutines.withTimeoutOrNull(2 * LOST) { kotlinx.coroutines.suspendCancellableCoroutine<android.graphics.Bitmap?> { cont ->
            runCatching {
                take(mainExecutor, object : TakeScreenshotCallback {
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
        } }
    }

    fun scroll(down: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = findFirst(root) { it.isScrollable } ?: return false
        return target.performAction(if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
    }

    suspend fun tap(text: String): String {
        if (text.isBlank()) return "Which item should I tap?"
        val root = rootInActiveWindow ?: return "I can't see the screen right now."
        val matches = root.findAccessibilityNodeInfosByText(text).filter { it.isVisibleToUser }
        val node = matches.firstOrNull { it.text?.toString().equals(text, true) || it.contentDescription?.toString().equals(text, true) }
            ?: matches.firstOrNull() ?: return "I couldn't find \"$text\" on the screen."
        var clickable: AccessibilityNodeInfo? = node
        while (clickable != null && !clickable.isClickable) clickable = clickable.parent
        android.graphics.Rect().also { node.getBoundsInScreen(it) }.takeIf { !it.isEmpty && seen }?.let { r -> stage.work(true); stage.glide(r.exactCenterX(), r.exactCenterY()); stage.press(); android.os.Handler(mainLooper).postDelayed({ if (!JarvisApp.engine.liveRunning && !JarvisApp.engine.showcase.on) stage.work(false) }, com.jithish.jarvis.engine.Showcase.HOLD) }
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

    // ---------- 1.0.0: the live agent's eyes and hands ----------

    /** The nodes of the last look, by number, so the agent's "tap 7" finds the same thing. */
    @Volatile private var lastNodes: Map<Int, AccessibilityNodeInfo> = emptyMap()

    /** 3.2.0: reads the screen away from the thread that draws, so the light and the arrow never stutter for it. */
    suspend fun look(): com.jithish.jarvis.core.ScreenView = withContext(Dispatchers.Default) {
        // 4.1.0: a page can go away while it's being read. That's a moment with nothing on the screen, never the end of a job.
        try { snapshot() } catch (e: RuntimeException) { android.util.Log.w("JarvisLive", "the page went while it was read", e); try { snapshot(ahead = false) } catch (_: RuntimeException) { com.jithish.jarvis.core.ScreenView("", emptyList()) } }
    }

    /** One thing under another. Asked for with its whole branch first; when Android trips over that, by itself. */
    private fun child(n: AccessibilityNodeInfo, i: Int, ahead: Boolean): AccessibilityNodeInfo? =
        (if (ahead && Build.VERSION.SDK_INT >= 33) runCatching { n.getChild(i, AHEAD) }.getOrNull() else null) ?: runCatching { n.getChild(i) }.getOrNull()

    /** A numbered list of what's on screen now: visible items with text, or that can be tapped or typed in. */
    @Synchronized fun snapshot(/** Whether Android hands over whole branches at once. */ ahead: Boolean = Build.VERSION.SDK_INT >= 33): com.jithish.jarvis.core.ScreenView {
        // 4.1.0: Android hands the whole page over in a few big pieces, in the order it's read here, instead of one thing at a time.
        val root = (if (ahead) windows.filter { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }.sortedByDescending { it.layer }.firstNotNullOfOrNull { it.getRoot(AHEAD) } else appRoot()) ?: rootInActiveWindow ?: return com.jithish.jarvis.core.ScreenView("", emptyList()).also { lastNodes = emptyMap() }
        val out = mutableListOf<com.jithish.jarvis.core.UiNode>()
        val map = HashMap<Int, AccessibilityNodeInfo>()
        val r = android.graphics.Rect()
        val ownPkg = packageName; var wheel = false
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 45 || out.size >= 220) return
            if (!n.isVisibleToUser) return
            val text = n.text?.toString()?.trim().orEmpty()
            val desc = n.contentDescription?.toString()?.trim().orEmpty()
            val hint = if (n.isEditable) n.hintText?.toString()?.trim().orEmpty() else ""
            // A turning wheel: the page is still coming in. A bar that shows how far something is, or a slider, isn't one.
            if (!wheel && n.rangeInfo == null && n.className?.endsWith("ProgressBar") == true) { n.getBoundsInScreen(r); wheel = r.width() > 24 && r.height() > 24 && r.width() < r.height() * 3 }
            val useful = n.isClickable || n.isLongClickable || n.isEditable || n.isScrollable || n.isCheckable || text.isNotEmpty() || desc.isNotEmpty()
            if (useful) {
                n.getBoundsInScreen(r)
                if (r.width() > 2 && r.height() > 2) {
                    val id = out.size + 1
                    val kind = n.className?.toString()?.substringAfterLast('.')?.lowercase().orEmpty()
                        .replace("appcompat", "").replace("material", "").let { if (it.contains("button")) "button" else if (it.contains("edittext")) "field" else if (it.contains("switch") || it.contains("checkbox")) "switch" else "" }
                    out += com.jithish.jarvis.core.UiNode(
                        id = id, text = if (n.isPassword) "" else text.take(120), desc = (desc.ifEmpty { hint }).take(120), kind = kind,
                        left = r.left, top = r.top, right = r.right, bottom = r.bottom,
                        clickable = n.isClickable || n.isLongClickable, editable = n.isEditable, scrollable = n.isScrollable,
                        checked = if (n.isCheckable) n.isChecked else null, password = n.isPassword, viewId = n.viewIdResourceName.orEmpty(),
                    )
                    map[id] = n
                }
            }
            for (i in 0 until n.childCount) walk(child(n, i, ahead), depth + 1)
        }
        walk(root, 0)
        lastNodes = map
        val pkg = root.packageName?.toString().orEmpty()
        val keyboard = windows.any { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        return com.jithish.jarvis.core.ScreenView(if (pkg == ownPkg) "JARVIS" else pkg, out, keyboard, loading = wheel)
    }

    /** Carries out one of the agent's steps. Returns what happened, in a few words. [settle]: waits for the page after it, unless whoever asked looks for itself. */
    suspend fun agentAct(step: com.jithish.jarvis.core.AgentStep, view: com.jithish.jarvis.core.ScreenView, settle: Boolean = true): String {
        suspend fun settle(least: Long, most: Long) { if (settle) this.settle(least = least, most = most) }
        return when (step) {
            is com.jithish.jarvis.core.AgentStep.Tap -> pressNode(step.id, view, long = false, settle)
            is com.jithish.jarvis.core.AgentStep.LongPress -> pressNode(step.id, view, long = true, settle)
            is com.jithish.jarvis.core.AgentStep.TapAt -> pressAt(step, settle)
            is com.jithish.jarvis.core.AgentStep.Type -> {
                val node = step.id?.let { lastNodes[it] } ?: appRoot().let { r -> r?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findFirst(r) { it.isEditable && it.isVisibleToUser } }
                    ?: return "there's no text box"
                if (node.isPassword) return "that's a password box"
                val into = step.id?.let { view.node(it) }; into?.let { pointAt(it, typing = true) }
                node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, step.text) }
                val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                if (ok && seen && into != null) stage.typed(step.text.length, into.right.toFloat())
                if (ok && step.enter && Build.VERSION.SDK_INT >= 30) node.performAction(android.R.id.accessibilityActionImeEnter)
                settle(least = quick(120), most = 700)
                if (ok) "typed" else "the box didn't take the text"
            }
            is com.jithish.jarvis.core.AgentStep.Scroll -> {
                val target = step.id?.let { lastNodes[it] }?.takeIf { it.isScrollable } ?: findFirst(appRoot() ?: rootInActiveWindow) { it.isScrollable && it.isVisibleToUser }
                if (seen) stage.pull(step.down, pace.travel)
                val ok = target?.performAction(if (step.down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) == true
                if (!ok) swipe(step.down)
                settle(least = quick(200), most = 1100)
                "scrolled"
            }
            com.jithish.jarvis.core.AgentStep.Back -> { performGlobalAction(GLOBAL_ACTION_BACK); settle(least = quick(260), most = 1200); "went back" }
            com.jithish.jarvis.core.AgentStep.Home -> { performGlobalAction(GLOBAL_ACTION_HOME); settle(least = quick(260), most = 1200); "went home" }
            is com.jithish.jarvis.core.AgentStep.Wait -> { kotlinx.coroutines.delay(step.seconds * 1000L); "waited" }
            else -> "nothing to do"
        }
    }

    private suspend fun pressNode(id: Int, view: com.jithish.jarvis.core.ScreenView, long: Boolean, settle: Boolean): String {
        val info = view.node(id) ?: return "there's no item $id on this screen"
        if (stillPicture(view)) {
            // Chrome opened again shows a still picture of the page, and nothing on it works until the real one is in.
            val from = android.os.SystemClock.uptimeMillis(); android.util.Log.i("JarvisLive", "only a picture of the page yet")
            // The first two waits begin with a small push, which wakes the page. A slow phone gets the time it needs after that.
            var tries = 0
            while (stillPicture(look()) && android.os.SystemClock.uptimeMillis() - from < 40_000) { if (tries++ < 2) swipe(down = false); for (i in 0 until 16) { delay(400); if (!stillPicture(look())) break } }
            settle(least = 500, most = 2500)
            val now = look(); android.util.Log.i("JarvisLive", "${if (stillPicture(now)) "still a picture" else "the page is in"} after ${(android.os.SystemClock.uptimeMillis() - from) / 1000} s")
            // A press on a picture does nothing, so it isn't told as one that worked.
            if (stillPicture(now)) return "\"${info.label}\" didn't respond: the page hasn't come in yet"
            val same = now.nodes.firstOrNull { it.label.isNotBlank() && it.label == info.label && it.clickable == info.clickable } ?: now.nodes.firstOrNull { it.label.isNotBlank() && it.label == info.label }
            if (same != null && !stillPicture(now)) return pressNode(same.id, now, long, settle)
        }
        val node = lastNodes[id]
        pointAt(info); if (seen) stage.press(long)
        // Some phones report JARVIS's own press as a touch: for this moment it's known to be its own.
        mineFrom = android.os.SystemClock.uptimeMillis(); mineUntil = mineFrom + 250
        var target: AccessibilityNodeInfo? = node
        while (target != null && !(if (long) target.isLongClickable else target.isClickable)) target = target.parent
        val ok = target?.performAction(if (long) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK) == true ||
            gestureTap((info.left + info.right) / 2f, (info.top + info.bottom) / 2f, if (long) 700 else 60)
        if (settle) settle(least = quick(220), most = 1500)
        return if (ok) "${if (long) "held" else "tapped"} \"${info.label}\"" else "\"${info.label}\" didn't respond"
    }

    /** 3.4.0: a press by eye, on a page whose buttons can't be read. The picture was of the app's own window. */
    private suspend fun pressAt(s: com.jithish.jarvis.core.AgentStep.TapAt, settle: Boolean): String {
        val m = resources.displayMetrics; val box = android.graphics.Rect(0, 0, m.widthPixels, m.heightPixels)
        if (Build.VERSION.SDK_INT >= 34) appWindow()?.getBoundsInScreen(box) else if (Build.VERSION.SDK_INT >= 30) box.set(getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds)
        val x = box.left + box.width() * s.x / 1000f; val y = box.top + box.height() * s.y / 1000f
        if (seen) { stage.glide(x, y, null, false, pace.travel); stage.press() }
        val ok = gestureTap(x, y, 60)
        if (settle) settle(least = quick(260), most = 1800)
        return if (ok) "tapped \"${s.what.ifBlank { "there" }}\" by eye" else "that spot didn't respond"
    }

    /** Points at something found on the page, for the shortcuts that press by themselves. */
    suspend fun pointAt(n: AccessibilityNodeInfo) { if (!seen) return; val r = android.graphics.Rect().also { n.getBoundsInScreen(it) }; if (r.isEmpty) return; stage.work(true); stage.glide(r.exactCenterX(), r.top + r.height() * 0.6f, r, false, pace.travel); stage.press() }

    /** Waits for an app that's opening: until it's in front and its first page has stopped changing. */
    suspend fun arrive(pkg: String?, /** Only until it's in front; whoever asked looks at the page itself. */ front: Boolean = false) {
        if (front) { val from = android.os.SystemClock.uptimeMillis(); if (pkg != null) while (android.os.SystemClock.uptimeMillis() - from < 3_000 && frontApp() != pkg) delay(30) else delay(120); return }
        if (pkg == null) { settle(least = 220, most = 2200, quiet = 200); return }
        val from = android.os.SystemClock.uptimeMillis()
        while (android.os.SystemClock.uptimeMillis() - from < 3_000 && frontApp() != pkg) delay(40)
        val there = android.os.SystemClock.uptimeMillis()
        while (true) { val now = android.os.SystemClock.uptimeMillis(); if (now - there >= 1_400 || now - there >= 80 && now - changedAt >= 160) return; delay(30) }
    }

    /** Chrome says "Preview" beside the address while the page is only a picture of itself. */
    private fun stillPicture(v: com.jithish.jarvis.core.ScreenView) = v.app.startsWith("com.android.chrome") &&
        v.nodes.any { it.viewId.contains("verbose_status") && it.text.equals("Preview", true) }

    private suspend fun gestureTap(x: Float, y: Float, ms: Long): Boolean {
        mineFrom = android.os.SystemClock.uptimeMillis(); mineUntil = mineFrom + ms + 3_000; android.util.Log.i("JarvisLive", "by gesture")
        val covered = withContext(Dispatchers.Main) { panel.covers(x, y).also { if (it) panel.through(true) } }
        val under = withContext(Dispatchers.Main) { TalkCard.covers(x, y).also { if (it) TalkCard.through(true) } }
        if (withContext(Dispatchers.Main) { FloatingPerson.stepAside(this@JarvisAccessibility, x, y) } || covered || under) delay(60)
        return try { kotlinx.coroutines.withTimeoutOrNull(ms + LOST) { sendTap(x, y, ms) } ?: true.also { android.util.Log.i("JarvisLive", "tap: no word back") } } finally { mineUntil = android.os.SystemClock.uptimeMillis() + 60; if (covered || under) withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) { if (covered) panel.through(false); if (under) TalkCard.through(false) } }
    }

    private suspend fun sendTap(x: Float, y: Float, ms: Long): Boolean = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        val path = android.graphics.Path().apply { moveTo(x, y) }
        val g = android.accessibilityservice.GestureDescription.Builder().addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, ms)).build()
        val sent = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: android.accessibilityservice.GestureDescription?) { if (cont.isActive) cont.resumeWith(Result.success(true)) }
            override fun onCancelled(d: android.accessibilityservice.GestureDescription?) { cutIn(); if (cont.isActive) cont.resumeWith(Result.success(false)) }
        }, null)
        if (!sent && cont.isActive) cont.resumeWith(Result.success(false))
    }

    /** Where JARVIS's arrow is on the screen while it works, for the character's eyes. */
    fun cursorAt(): FloatArray? = stage.at

    suspend fun tapAt(x: Float, y: Float): Boolean = gestureTap(x, y, 60)

    private suspend fun swipe(down: Boolean) {
        mineFrom = android.os.SystemClock.uptimeMillis(); mineUntil = mineFrom + 3_000
        val m = resources.displayMetrics
        val x = m.widthPixels / 2f
        val (a, b) = if (down) m.heightPixels * 0.72f to m.heightPixels * 0.3f else m.heightPixels * 0.3f to m.heightPixels * 0.72f
        val under = withContext(Dispatchers.Main) { TalkCard.covers(x, a).also { if (it) TalkCard.through(true) } }
        if (withContext(Dispatchers.Main) { listOf(a, (a + b) / 2, b).any { FloatingPerson.stepAside(this@JarvisAccessibility, x, it) } } || under) delay(60)
        val path = android.graphics.Path().apply { moveTo(x, a); lineTo(x, b) }
        val word = try { kotlinx.coroutines.withTimeoutOrNull(350 + LOST) { kotlinx.coroutines.suspendCancellableCoroutine<Unit> { cont ->
            val sent = dispatchGesture(android.accessibilityservice.GestureDescription.Builder().addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 350)).build(),
                object : GestureResultCallback() {
                    override fun onCompleted(d: android.accessibilityservice.GestureDescription?) { if (cont.isActive) cont.resumeWith(Result.success(Unit)) }
                    override fun onCancelled(d: android.accessibilityservice.GestureDescription?) { cutIn(); if (cont.isActive) cont.resumeWith(Result.success(Unit)) }
                }, null)
            if (!sent && cont.isActive) cont.resumeWith(Result.success(Unit))
        } } } finally { if (under) withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) { TalkCard.through(false) } }
        if (word == null) android.util.Log.i("JarvisLive", "scroll: no word back")
        mineUntil = android.os.SystemClock.uptimeMillis() + 60
    }

    /** Shows the owner where JARVIS is about to touch: its arrow glides there. */
    suspend fun pointAt(n: com.jithish.jarvis.core.UiNode, typing: Boolean = false) { if (!seen) return
        val box = android.graphics.Rect(n.left, n.top, n.right, n.bottom); val dp = resources.displayMetrics.density
        // On a wide row, near its words; in a text box, at its start.
        val x = if (typing) n.left + minOf(22 * dp, box.width() / 3f) else if (box.width() > 260 * dp) n.left + box.width() * 0.34f else (n.left + n.right) / 2f
        stage.glide(x, if (typing) (n.top + n.bottom) / 2f else n.top + box.height() * 0.6f, box, typing, pace.travel) }
    private val pace: com.jithish.jarvis.core.Pace get() = com.jithish.jarvis.core.Pace.of(JarvisApp.engine.settings.value.pace)
    private fun quick(ms: Long) = if (pace == com.jithish.jarvis.core.Pace.FAST) ms * 6 / 10 else ms
    /** "Show me working", in Settings. */
    private val seen: Boolean get() = JarvisApp.engine.settings.value.workLight

    /**
     * 3.2.0: waits until the screen has stopped changing, and not a moment longer. A tap that changes
     * nothing is over in half a second; a page that loads gets its time, up to [most].
     */
    suspend fun settle(least: Long = 200, most: Long = 1500, quiet: Long = 170) {
        val from = android.os.SystemClock.uptimeMillis()
        if (!working) { delay((least + most) / 2); return }
        delay(least)
        while (true) {
            val now = android.os.SystemClock.uptimeMillis(); val heard = changedAt >= from
            if (now - from >= most || (if (heard) now - changedAt >= quiet else now - from >= 480)) return
            delay(35)
        }
    }

    // ---------- 3.2.0: writing on the screen ----------

    private var notePill: TopPill? = null
    /** The small pill that takes the writing away with one tap. */
    fun inkPill(on: Boolean) { if (on) (notePill ?: TopPill(this).also { notePill = it }).show("Written by JARVIS", false, "Clear" to { wipeInk() }) else { notePill?.hide(); notePill = null; if (!JarvisApp.engine.liveRunning) attend(working = false) } }
    fun wipeInk() { stage.wipe(); inkPill(false) }

    suspend fun draw(ink: com.jithish.jarvis.core.Ink): String {
        val at = if (ink.target.isBlank()) null else com.jithish.jarvis.core.InkTalk.find(look(), ink.target)
        if (at != null || ink.mark == com.jithish.jarvis.core.InkMark.WRITE && ink.target.isBlank()) {
            withContext(Dispatchers.Main) { attend(working = true) }
            stage.put(ink, at?.let { android.graphics.Rect(it.left, it.top, it.right, it.bottom) })
            withContext(Dispatchers.Main) { inkPill(true) }
        }
        return com.jithish.jarvis.core.InkTalk.said(ink, at != null)
    }

    // ---------- 1.0.0: the live bar; since 3.3.0 a panel at the top ----------

    val panel by lazy { LivePanel(this) }

    /** What JARVIS is doing in other apps, and Stop. When it needs a yes, the question with Yes and No. */
    fun showLiveBar(text: String, question: Boolean, onStop: () -> Unit, onYes: () -> Unit, onNo: () -> Unit, stopLabel: String = "Stop", onTalk: (() -> Unit)? = null, yesLabel: String = "Yes", noLabel: String = "No", onWords: ((String) -> Unit)? = null, onWriting: (Boolean) -> Unit = {}) {
        val b = if (question) listOf(LivePanel.Button(noLabel, false, click = onNo), LivePanel.Button(yesLabel, true, click = onYes))
            else listOfNotNull(onTalk?.let { LivePanel.Button("Talk", false, click = it) }, LivePanel.Button(stopLabel, false, stop = true, click = onStop))
        panel.show(text, question, b, onWords.takeIf { !question }, onWriting)
    }

    fun hideLiveBar() { panel.hide() }

    /** JARVIS's own taps and swipes until this moment aren't the owner's. */
    @Volatile private var mineUntil = 0L; @Volatile private var mineFrom = 0L
    /** Android drops JARVIS's gesture the moment a real finger touches the glass. */
    private fun cutIn() { mineUntil = 0L; JarvisApp.engine.handOnScreen() }
    /** A touch somewhere outside the panel. Android gives no place for touches in other apps, only for JARVIS's own windows. */
    fun handSeen(e: android.view.MotionEvent) {
        val own = e.rawX != 0f || e.rawY != 0f
        // When JARVIS presses a button, Android tells the windows around it as if it were a touch, but no finger, pen or mouse made it.
        // A gesture from an accessibility service is marked, and the time it was made settles the rest, however late it's heard of.
        val mine = e.getToolType(0) == android.view.MotionEvent.TOOL_TYPE_UNKNOWN || e.flags and MADE_BY_ACCESS != 0 || e.eventTime in mineFrom..mineUntil
        if (!own) android.util.Log.i("JarvisLive", "touch: ${if (mine) "mine" else "the owner's"}, flags ${e.flags}, tool ${e.getToolType(0)}, ${android.os.SystemClock.uptimeMillis() - e.eventTime} ms ago")
        if (own || mine) return
        JarvisApp.engine.handOnScreen()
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
                background = HoloPanel(dp, 22f)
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
        /** MotionEvent.FLAG_IS_ACCESSIBILITY_EVENT, which Android doesn't list for apps. */
        private const val MADE_BY_ACCESS = 0x800
        /** When Android restarts Screen access in the middle of a gesture, word that it's over never comes. JARVIS looks for itself then. */
        private const val LOST = 2_000L
        /** FLAG_PREFETCH_DESCENDANTS_DEPTH_FIRST, without breaking off half way (Android 13 and later). */
        private const val AHEAD = 0x8 or 0x20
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
        follow(sbn)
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

    /** 3.1.0: who wrote, for the messages still waiting for an answer. Also sees an answer given from the notification itself. */
    private fun follow(sbn: StatusBarNotification) = runCatching {
        if (sbn.packageName !in com.jithish.jarvis.core.Chats.apps || sbn.notification.category == Notification.CATEGORY_CALL) return@runCatching
        val x = sbn.notification.extras
        val group = Build.VERSION.SDK_INT >= 28 && x.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)
        val title = (x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) ?: x.getCharSequence(Notification.EXTRA_TITLE))?.toString()?.replace(Regex(""" \(\d+ (?:new )?messages?\)$"""), "").orEmpty()
        @Suppress("DEPRECATION") val lines = x.getParcelableArray(Notification.EXTRA_MESSAGES).orEmpty().mapNotNull { it as? Bundle }
        val last = lines.lastOrNull(); val mine = last != null && last.getCharSequence("sender").isNullOrEmpty() && (Build.VERSION.SDK_INT < 28 || last.get("sender_person") == null)
        val text = (last?.getCharSequence("text") ?: x.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        val at = last?.getLong("time")?.takeIf { it > 0 } ?: sbn.postTime
        android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { JarvisApp.engine.learner.came(sbn.packageName, title, text, at, group, mine) } }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: RankingMap?, reason: Int) {
        // The app took it away itself, or it was tapped: the owner has the chat open somewhere.
        if (sbn == null || reason != REASON_APP_CANCEL && reason != REASON_CLICK) return
        val title = sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { JarvisApp.engine.learner.gone(sbn.packageName, title) } }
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
        // 3.5.0: what the phone is playing, so it can go on on the TV. Android shows it to an app that may read notifications.
        private fun session(context: Context): android.media.session.MediaController? = runCatching {
            val all = context.getSystemService(android.media.session.MediaSessionManager::class.java).getActiveSessions(android.content.ComponentName(context, NotificationReader::class.java))
            fun state(c: android.media.session.MediaController) = c.playbackState?.state
            all.firstOrNull { state(it) == android.media.session.PlaybackState.STATE_PLAYING } ?: all.firstOrNull { state(it) in setOf(android.media.session.PlaybackState.STATE_PAUSED, android.media.session.PlaybackState.STATE_BUFFERING) }
        }.getOrNull()

        fun playing(context: Context): com.jithish.jarvis.core.TvPhone? {
            val c = session(context) ?: return null; val m = c.metadata ?: return null
            fun t(k: String) = m.getText(k)?.toString()?.trim().orEmpty()
            val title = t(android.media.MediaMetadata.METADATA_KEY_TITLE).ifBlank { t(android.media.MediaMetadata.METADATA_KEY_DISPLAY_TITLE) }.ifBlank { return null }
            val p = c.playbackState; val on = p?.state == android.media.session.PlaybackState.STATE_PLAYING
            val at = if (p == null) 0L else p.position + if (on && p.lastPositionUpdateTime > 0) android.os.SystemClock.elapsedRealtime() - p.lastPositionUpdateTime else 0L
            return com.jithish.jarvis.core.TvPhone(title, t(android.media.MediaMetadata.METADATA_KEY_ARTIST).ifBlank { t(android.media.MediaMetadata.METADATA_KEY_ALBUM_ARTIST) }, c.packageName, at.coerceAtLeast(0))
        }

        fun pausePlaying(context: Context) { session(context)?.takeIf { it.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING }?.transportControls?.pause() }

        @Volatile var instance: NotificationReader? = null
    }
}

/** Quick Settings tile: one tap from anywhere to talk. */
/** 1.1.0: a Quick Settings tile that starts or ends a live session: JARVIS listens while it works. */
class LiveTile : TileService() {
    override fun onStartListening() { refresh() }
    override fun onClick() {
        JarvisApp.engine.toggleLiveSession()
        refresh()
    }
    private fun refresh() {
        qsTile?.apply {
            state = if (JarvisApp.engine.liveSessionOn) android.service.quicksettings.Tile.STATE_ACTIVE else android.service.quicksettings.Tile.STATE_INACTIVE
            label = "JARVIS Live"
            updateTile()
        }
    }
}

class TalkTile : TileService() {
    override fun onClick() {
        // 4.0.1: with the phone open, he answers over the app that's there.
        val intent = if (!isLocked && android.provider.Settings.canDrawOverlays(this) && !JarvisApp.engine.activityVisible) TalkDoor.talk(this) else Intent(this, MainActivity::class.java)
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
        if (label.isBlank()) { postInvalidateOnAnimation(); return }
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
