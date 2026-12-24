package com.jithish.jarvis.services

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.jithish.jarvis.JarvisApp
import com.jithish.jarvis.senses.Senses
import com.jithish.jarvis.ui.MainActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 0.7.0: hand movements anywhere. While the screen is on, the front camera watches for a wave
 * (wake JARVIS) and a swipe (next or previous song). Everything is worked out on the phone; no
 * picture is kept or sent. It pauses when the screen goes off and while the JARVIS screen uses
 * the camera itself, and Android shows its camera dot the whole time it watches.
 */
class GestureWatchService : LifecycleService() {
    private var senses: Senses? = null
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { lifecycleScope.launch { refresh() } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) {
            JarvisApp.engine.settings.update { it.copy(handMotions = false) }
            stopSelf(); return START_NOT_STICKY
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { stopSelf(); return START_NOT_STICKY }
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(NOTE_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
            else startForeground(NOTE_ID, notification())
        } catch (e: Exception) {
            // Android only allows a camera service started while JARVIS is open; the app starts it again then.
            stopSelf(); return START_NOT_STICKY
        }
        if (!registered) {
            registered = true
            ContextCompat.registerReceiver(this, screen, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT) }, ContextCompat.RECEIVER_NOT_EXPORTED)
            lifecycleScope.launch { while (true) { refresh(); delay(1500) } }
        }
        return START_STICKY
    }

    private var registered = false

    /** Watches only while the screen is on and unlocked, and the JARVIS screen isn't using the camera. */
    private fun refresh() {
        val engine = JarvisApp.engine
        val interactive = getSystemService(PowerManager::class.java).isInteractive
        val want = engine.settings.value.handMotions && interactive && !engine.sensors.locked() && !engine.activityVisible && !engine.voiceScreenVisible && !engine.airKeys.open
        if (want && senses == null) {
            android.util.Log.i("JarvisHands", "watching for waves and swipes")
            senses = Senses(this, gestures = true, eyes = false, onEvent = {}, onReading = {},
                onMotion = { m -> ContextCompat.getMainExecutor(this).execute { engine.onMotion(m) } }, frameGapMs = 90)
                .also { it.start(this, null) { msg -> android.util.Log.w("JarvisHands", msg) } }
        } else if (!want && senses != null) {
            android.util.Log.i("JarvisHands", "paused")
            senses?.close(); senses = null
        }
        if (!engine.settings.value.handMotions) stopSelf()
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Hand movements", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        }
        val open = PendingIntent.getActivity(this, 11, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 12, Intent(this, GestureWatchService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(com.jithish.jarvis.R.drawable.ic_tile)
            .setContentTitle("Watching for a wave")
            .setContentText("Wave to wake JARVIS, swipe to change the song. Pictures stay on your phone.")
            .setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    override fun onDestroy() {
        senses?.close(); senses = null
        if (registered) runCatching { unregisterReceiver(screen) }
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "jarvis_hands"
        private const val NOTE_ID = 17
        private const val ACTION_STOP = "com.jithish.jarvis.STOP_HANDS"

        fun start(context: Context) { runCatching { ContextCompat.startForegroundService(context, Intent(context, GestureWatchService::class.java)) } }
        fun stop(context: Context) { context.stopService(Intent(context, GestureWatchService::class.java)) }
    }
}
