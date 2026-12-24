package com.jithish.jarvis.engine

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.UiModeManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.res.Configuration
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import com.jithish.jarvis.core.Eyes
import com.jithish.jarvis.core.Seen
import com.jithish.jarvis.core.ToolCall
import com.jithish.jarvis.core.Tools
import com.jithish.jarvis.services.JarvisAccessibility
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 3.2.0: how JARVIS sees whether something really happened: from the phone's own state, never from
 * its own word for it. What the phone won't show is said to be unseen.
 */
class PhoneEyes(private val context: Context, private val appOf: (String) -> String?, private val hands: suspend (String) -> String?) : Eyes {
    private val audio get() = context.getSystemService(AudioManager::class.java)

    @Volatile private var torch: Boolean? = null
    private var watching = false
    /** Android tells the torch's state only to those who asked to hear of it. */
    private fun watchTorch() { if (watching) return; watching = true
        runCatching { context.getSystemService(CameraManager::class.java).registerTorchCallback(object : CameraManager.TorchCallback() { override fun onTorchModeChanged(id: String, on: Boolean) { torch = on } }, Handler(Looper.getMainLooper())) } }

    override fun before(c: ToolCall): Any? = when (c.name) { Tools.VOLUME -> audio.getStreamVolume(AudioManager.STREAM_MUSIC); Tools.ALARM -> next(); Tools.TORCH -> { watchTorch(); null }; Tools.PHONE_SWITCH -> brightness(); else -> null }

    private fun next() = context.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime
    private fun brightness() = runCatching { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) * 100 / 255 }.getOrNull()
    private fun wants(c: ToolCall) = c.str("on")?.lowercase() !in setOf("false", "off", "no")
    private fun flag(now: Boolean?, want: Boolean) = when (now) { null -> Seen.Cant; want -> Seen.Yes; else -> Seen.No("it's still ${if (now) "on" else "off"}") }
    private fun front(): String? = runCatching { JarvisAccessibility.instance?.frontApp() }.getOrNull()

    override suspend fun look(c: ToolCall, before: Any?): Seen = withContext(Dispatchers.Main) { runCatching { see(c, before) }.getOrDefault(Seen.Cant) }

    private fun see(c: ToolCall, before: Any?): Seen = when (c.name) {
        Tools.VOLUME -> { val a = audio; val s = AudioManager.STREAM_MUSIC; val now = a.getStreamVolume(s); val max = a.getStreamMaxVolume(s); val was = before as? Int ?: now; val word = c.str("level").orEmpty().lowercase().trim()
            val at = Seen.No("it's at ${now * 100 / max.coerceAtLeast(1)} percent")
            when (word) {
                "up", "louder" -> if (now > was || now == max) Seen.Yes else at
                "down", "quieter", "softer" -> if (now < was || now <= a.getStreamMinVolume(s)) Seen.Yes else at
                "mute" -> if (now == 0 || a.isStreamMute(s)) Seen.Yes else at
                "unmute" -> if (!a.isStreamMute(s)) Seen.Yes else Seen.No("it's still muted")
                else -> word.filter { it.isDigit() }.toIntOrNull()?.let { if (now == Math.round(it.coerceIn(0, 100) / 100f * max)) Seen.Yes else at } ?: Seen.Cant
            } }
        Tools.TORCH -> flag(torch, wants(c))
        Tools.DND -> flag(context.getSystemService(NotificationManager::class.java).currentInterruptionFilter.let { if (it == NotificationManager.INTERRUPTION_FILTER_UNKNOWN) null else it != NotificationManager.INTERRUPTION_FILTER_ALL }, wants(c))
        Tools.PHONE_SWITCH -> switch(c.str("what").orEmpty().lowercase().trim(), c, before as? Int)
        Tools.OPEN_APP -> { val want = appOf(c.str("name").orEmpty()); val f = front(); if (want == null || f == null) Seen.Cant else if (f == want) Seen.Yes else Seen.No("it isn't in front yet") }
        Tools.NAVIGATE -> front().let { f -> if (f == null) Seen.Cant else if ("maps" in f || "waze" in f || "mappls" in f || "navigation" in f) Seen.Yes else Seen.No("the map didn't open") }
        Tools.MUSIC -> if (audio.isMusicActive) Seen.Yes else Seen.No("nothing is playing yet")
        Tools.CALL -> if (audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION || front()?.let { "dialer" in it || "incallui" in it || "telecom" in it } == true) Seen.Yes else Seen.No("the call hasn't started")
        Tools.ALARM -> alarm(c)
        else -> Seen.Cant
    }

    private fun switch(w: String, c: ToolCall, was: Int?): Seen {
        val r = context.contentResolver; val want = wants(c)
        fun global(k: String) = Settings.Global.getInt(r, k, -1).let { if (it < 0) null else it > 0 }
        return when {
            "bright" in w -> { val now = brightness() ?: return Seen.Cant; val level = c.int("level"); if (if (level != null) kotlin.math.abs(now - level.coerceIn(2, 100)) <= 2 else was == null || (if (want) now > was || now >= 99 else now < was || now <= 3)) Seen.Yes else Seen.No("it's at $now percent") }
            w == "silent" || w == "vibrate" -> audio.ringerMode.let { m -> val good = if (!want) m == AudioManager.RINGER_MODE_NORMAL else if (w == "silent") m == AudioManager.RINGER_MODE_SILENT else m == AudioManager.RINGER_MODE_VIBRATE; if (good) Seen.Yes else Seen.No("the ringer hasn't changed") }
            "torch" in w || "flash" in w -> { watchTorch(); flag(torch, want) }
            "disturb" in w || w == "dnd" -> see(ToolCall(c.id, Tools.DND, c.arguments), null)
            "wifi" in w || "wi-fi" in w -> flag(@Suppress("DEPRECATION") context.applicationContext.getSystemService(WifiManager::class.java).isWifiEnabled, want)
            "bluetooth" in w -> flag(runCatching { context.getSystemService(BluetoothManager::class.java).adapter?.isEnabled }.getOrNull(), want)
            "airplane" in w || "flight" in w -> flag(global(Settings.Global.AIRPLANE_MODE_ON), want)
            "data" in w -> flag(global("mobile_data"), want)
            "location" in w || "gps" in w -> flag(context.getSystemService(LocationManager::class.java).isLocationEnabled, want)
            "rotat" in w -> flag(Settings.System.getInt(r, Settings.System.ACCELEROMETER_ROTATION, 0) == 1, want)
            "dark" in w -> flag((context.applicationContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES || context.getSystemService(UiModeManager::class.java).nightMode == UiModeManager.MODE_NIGHT_YES, want)
            "saver" in w || "saving" in w -> flag(context.getSystemService(PowerManager::class.java).isPowerSaveMode, want)
            "nfc" in w -> flag(android.nfc.NfcAdapter.getDefaultAdapter(context)?.isEnabled, want)
            else -> Seen.Cant
        }
    }

    /** The phone shows only its next alarm: when the new one comes later than that, it can't be seen from here. */
    private fun alarm(c: ToolCall): Seen {
        val h = c.int("hour") ?: return Seen.Cant; val m = c.int("minute") ?: 0; val now = java.time.ZonedDateTime.now()
        val want = now.withHour(h).withMinute(m).withSecond(0).withNano(0).let { if (it.isAfter(now)) it else it.plusDays(1) }.toInstant().toEpochMilli()
        val next = next() ?: return Seen.No("the clock shows no alarm")
        return if (kotlin.math.abs(next - want) < 60_000) Seen.Yes else if (next < want) Seen.Cant else Seen.No("the clock doesn't show it")
    }

    override suspend fun byHand(job: String): String? = hands(job)
}
