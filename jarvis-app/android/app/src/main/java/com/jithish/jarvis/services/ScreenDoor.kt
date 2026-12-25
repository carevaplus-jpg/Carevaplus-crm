package com.jithish.jarvis.services

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast

/**
 * 3.3.0: the way to Screen access. Android 13 and newer hold it back for apps that were installed from a file, and
 * only show the switch that lets go of it, in App info, once the owner has been refused. So the first time JARVIS
 * opens the usual page, and after a refusal the one with that switch, saying where to tap. Turning it on stays theirs.
 */
object ScreenDoor {
    /** True while Android holds it back. When Android won't say, it counts as open. */
    fun blocked(c: Context): Boolean = Build.VERSION.SDK_INT >= 33 && runCatching {
        c.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow("android:access_restricted_settings", android.os.Process.myUid(), c.packageName)
    }.getOrDefault(AppOpsManager.MODE_ALLOWED).let { it != AppOpsManager.MODE_ALLOWED && it != AppOpsManager.MODE_DEFAULT }

    /** Switched on in Settings, yet not running: Android stopped it, and only off and on again brings it back. */
    fun stuck(c: Context): Boolean = JarvisAccessibility.instance == null && runCatching { Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty().contains(c.packageName + "/") }.getOrDefault(false)

    fun open(c: Context) {
        val kept = c.getSharedPreferences("screen_door", Context.MODE_PRIVATE)
        val refused = blocked(c) && kept.getBoolean("tried", false)
        if (blocked(c)) kept.edit().putBoolean("tried", true).apply()
        val to = if (refused) Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")) else Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        android.util.Log.i("JarvisNeeds", if (refused) "screen: app info first" else "screen: the usual page")
        runCatching { c.startActivity(to.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        if (refused) runCatching { Toast.makeText(c.applicationContext, "Tap the three dots at the top right, then Allow restricted settings. Then come back to JARVIS.", Toast.LENGTH_LONG).show() }
    }
}
