package com.jithish.jarvis.services

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import androidx.core.content.ContextCompat
import com.jithish.jarvis.JarvisApp

/**
 * 4.0.1: tells Android that JARVIS is in a talk with the owner, so it may hear from behind another app. It runs only
 * while the talk is on, records nothing itself, and lets go as soon as the talk is over.
 */
class TalkService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CLOSE) { JarvisApp.engine.closeTalk(); stopSelf(); return START_NOT_STICKY }
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(NOTE, note())
            up = true; Log.i(TalkCard.TAG, "may hear from behind another app")
        } catch (e: Exception) { up = false; Log.w(TalkCard.TAG, "not from here: ${e.message}"); stopSelf() }
        settled = true
        return START_NOT_STICKY
    }

    override fun onDestroy() { up = false; super.onDestroy() }

    private fun note(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "Talking over an app", NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null); setShowBadge(false) })
        val close = PendingIntent.getService(this, 21, Intent(this, TalkService::class.java).setAction(CLOSE), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL).setSmallIcon(com.jithish.jarvis.R.drawable.ic_tile).setContentTitle("Talking with JARVIS").setContentText("I'm here over your app. Tap to close.")
            .setOngoing(true).setContentIntent(close).build()
    }

    companion object {
        private const val NOTE = 1401; private const val CHANNEL = "jarvis_talk"; private const val CLOSE = "close"
        @Volatile var up = false; private set
        /** Android has said yes or no to the last [start]. */
        @Volatile var settled = false; private set

        fun start(c: Context) { settled = false
            if (ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { settled = true; return }
            runCatching { ContextCompat.startForegroundService(c, Intent(c, TalkService::class.java)) }.onFailure { settled = true; Log.w(TalkCard.TAG, "not allowed now: ${it.message}") } }
        fun stop(c: Context) { if (up) runCatching { c.stopService(Intent(c, TalkService::class.java)) } }
    }
}

/**
 * 4.0.1: a see-through step in front of the app that's open, for the two things Android gives only to an app that is
 * in front: the microphone, and its own question for a permission. It shows nothing itself, passes touches on, and is
 * gone again at once, so the owner never leaves the app they're in.
 */
class TalkDoor : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private var asking = ""; private var begun = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); still()
        asking = intent.getStringExtra(ASK).orEmpty()
        if (asking.isEmpty()) window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        // Turned on its side while Android asks: the question is still up, so it isn't asked twice.
        if (b != null) { begun = true; if (asking.isEmpty()) close() }
    }

    override fun onResume() {
        super.onResume(); if (begun) return; begun = true
        if (asking.isNotEmpty()) {
            if (asking !in MAY) { close(); return }
            Log.i(TalkCard.TAG, "Android asks: ${asking.substringAfterLast('.')}")
            requestPermissions(if (asking.endsWith("_CALENDAR")) arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR) else arrayOf(asking), 1); return
        }
        TalkService.start(this); val from = android.os.SystemClock.elapsedRealtime()
        main.post(object : Runnable { override fun run() {
            if (!TalkService.settled && android.os.SystemClock.elapsedRealtime() - from < 1_200) { main.postDelayed(this, 30); return }
            Log.i(TalkCard.TAG, "door: ${if (TalkService.up) "microphone allowed" else "no microphone"}")
            if (intent.getBooleanExtra(TALK, false)) JarvisApp.engine.wakeByHand(proof = true)
            close()
        } })
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, got: IntArray) {
        if (code != 1) return
        val ok = got.isNotEmpty() && got.all { it == PackageManager.PERMISSION_GRANTED }; Log.i(TalkCard.TAG, "answer: ${if (ok) "allowed" else "not allowed"}")
        // While this is still in front, the microphone may be opened for the talk that follows.
        if (ok && asking == Manifest.permission.RECORD_AUDIO) TalkService.start(this)
        main.postDelayed({ JarvisApp.engine.allowed(asking, ok); close() }, if (ok && asking == Manifest.permission.RECORD_AUDIO) 350 else 0)
    }

    private fun close() { finish(); still(); if (asking.isEmpty()) JarvisApp.engine.doorDone() }
    @Suppress("DEPRECATION") private fun still() = overridePendingTransition(0, 0)

    companion object {
        private const val ASK = "ask"; private const val TALK = "talk"
        private val MAY = setOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE, Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA, Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        private fun to(c: Context) = Intent(c, TalkDoor::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)

        fun open(c: Context): Boolean = runCatching { c.startActivity(to(c)) }.onFailure { Log.w(TalkCard.TAG, "door shut: ${it.message}") }.isSuccess
        /** Lets Android ask for [permission] over the app that's open. */
        fun ask(c: Context, permission: String): Boolean = permission in MAY && runCatching { c.startActivity(to(c).putExtra(ASK, permission)) }.isSuccess
        /** For the tile in quick settings: opens the ear and starts to listen. */
        fun talk(c: Context): Intent = to(c).putExtra(TALK, true)
    }
}
