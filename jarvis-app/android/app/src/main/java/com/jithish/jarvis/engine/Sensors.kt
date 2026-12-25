package com.jithish.jarvis.engine

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.jithish.jarvis.core.BriefingData
import com.jithish.jarvis.core.EventInfo
import com.jithish.jarvis.core.Weather
import com.jithish.jarvis.core.WeatherNow
import com.jithish.jarvis.services.NotificationReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** What the HUD shows around the core. Anything unknown is null and simply not drawn. */
data class Telemetry(
    val batteryPct: Int? = null,
    val charging: Boolean = false,
    val weather: WeatherNow? = null,
    val nextEvent: EventInfo? = null,
    val eventsToday: Int = 0,
    val unread: Int = 0,
    val online: Boolean = true,
    val calendarAllowed: Boolean = false,
    val weatherProblem: String = "",
)

/**
 * Reads the phone's own state for briefings, heads-ups and the HUD: battery, calendar,
 * notifications, alarms and the weather (from Open-Meteo, free and keyless).
 */
class Sensors(private val context: Context) {
    private val http = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()
    private var cachedWeather: WeatherNow? = null
    private var cachedFor = ""
    private var cachedAt = 0L
    var lastWeatherProblem = ""; private set

    fun battery(): Pair<Int, Boolean> {
        // The sticky battery broadcast is what the status bar uses, so it always matches what you see.
        val i = context.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        if (i != null) {
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            if (level >= 0) return Math.round(level * 100f / scale) to
                (plugged != 0 && (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL))
        }
        val bm = context.getSystemService(BatteryManager::class.java)
        return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) to bm.isCharging
    }

    fun locked() = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    fun calendarAllowed() = granted(Manifest.permission.READ_CALENDAR)

    /** Events for today (dayOffset 0) or tomorrow (1), from every visible calendar. Null without permission. */
    fun events(dayOffset: Long = 0): List<EventInfo>? {
        if (!calendarAllowed()) return null
        val start = ZonedDateTime.now().toLocalDate().plusDays(dayOffset).atStartOfDay(ZonedDateTime.now().zone)
        val begin = start.toInstant().toEpochMilli()
        val end = start.plusDays(1).toInstant().toEpochMilli()
        val projection = arrayOf(
            CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.EVENT_LOCATION, CalendarContract.Instances.VISIBLE,
        )
        return runCatching {
            CalendarContract.Instances.query(context.contentResolver, projection, begin, end)?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        if (c.getInt(4) == 0) continue
                        add(EventInfo(c.getString(0).orEmpty().ifBlank { "An event" }, c.getLong(1), c.getInt(2) == 1, c.getString(3).orEmpty()))
                    }
                }.sortedBy { it.startMillis }
            } ?: emptyList()
        }.getOrDefault(emptyList())
    }

    /** App names of waiting notifications, newest first; empty without notification access. */
    fun unreadApps(): List<String> = NotificationReader.instance?.recentApps(30).orEmpty()

    fun nextAlarm(): String? {
        val next = context.getSystemService(AlarmManager::class.java)?.nextAlarmClock ?: return null
        val at = java.time.Instant.ofEpochMilli(next.triggerTime).atZone(ZonedDateTime.now().zone)
        val now = ZonedDateTime.now()
        if (at.isAfter(now.plusHours(36))) return null
        val t = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH).format(at)
        return if (at.toLocalDate() == now.toLocalDate()) "at $t today" else "at $t tomorrow"
    }

    fun online(): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }.getOrDefault(false)

    /**
     * The weather for [place] (a city name), or for where the phone is when [place] is blank.
     * Cached for 30 minutes so the HUD and briefings don't ask the web every time.
     */
    suspend fun weather(place: String, force: Boolean = false): WeatherNow? = withContext(Dispatchers.IO) {
        val key = place.trim().lowercase()
        if (!force && cachedWeather != null && key == cachedFor && System.currentTimeMillis() - cachedAt < 30 * 60_000) return@withContext cachedWeather
        val spot: Triple<Double, Double, String> = if (key.isNotEmpty()) {
            get(Weather.geocodeUrl(place))?.let { Weather.parseGeocode(it) }
                ?: run { lastWeatherProblem = "I couldn't find a place called $place."; return@withContext null }
        } else {
            val loc = location() ?: run {
                lastWeatherProblem = if (!granted(Manifest.permission.ACCESS_COARSE_LOCATION))
                    "I need your rough location for the weather, or a city in Settings, under Personality."
                else "I couldn't get your location just now."
                return@withContext null
            }
            Triple(loc.latitude, loc.longitude, cityName(loc))
        }
        val w = get(Weather.forecastUrl(spot.first, spot.second))?.let { Weather.parseForecast(it, spot.third) }
        if (w == null) { lastWeatherProblem = "The weather service didn't answer. Check your connection."; return@withContext cachedWeather }
        lastWeatherProblem = ""
        cachedWeather = w; cachedFor = key; cachedAt = System.currentTimeMillis()
        w
    }

    fun cached(): WeatherNow? = cachedWeather

    suspend fun briefingData(place: String, greet: Boolean): BriefingData {
        val (pct, charging) = battery()
        val hide = locked()
        // Don't keep a spoken briefing waiting on the weather: use what's fresh, or skip it this time.
        val w = withTimeoutOrNull(3500) { runCatching { weather(place) }.getOrNull() } ?: cachedWeather
        return BriefingData(
            now = ZonedDateTime.now(),
            batteryPct = pct, charging = charging, weather = w,
            // Calendar titles and notifications stay quiet while the phone is locked.
            events = if (hide) emptyList() else events().orEmpty(),
            unreadFrom = if (hide) emptyList() else unreadApps(),
            nextAlarm = nextAlarm(), greet = greet,
        )
    }

    fun snapshot(): Telemetry {
        val (pct, charging) = battery()
        val events = if (locked()) emptyList() else events().orEmpty()
        val now = System.currentTimeMillis()
        val upcoming = events.filter { it.allDay || it.startMillis >= now - 10 * 60_000 }
        return Telemetry(
            batteryPct = pct, charging = charging, weather = cachedWeather,
            nextEvent = upcoming.firstOrNull { !it.allDay } ?: upcoming.firstOrNull(),
            eventsToday = upcoming.size, unread = unreadApps().size, online = online(),
            calendarAllowed = calendarAllowed(), weatherProblem = lastWeatherProblem,
        )
    }

    // ---------- Helpers ----------

    private fun get(url: String): String? = runCatching {
        http.newCall(Request.Builder().url(url).header("User-Agent", "JARVIS-Android").build()).execute().use { r ->
            if (r.isSuccessful) r.body?.string() else null
        }
    }.getOrNull()

    @SuppressLint("MissingPermission")
    private suspend fun location(): Location? {
        if (!granted(Manifest.permission.ACCESS_COARSE_LOCATION)) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val known = runCatching { lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time } }.getOrNull()
        if (known != null && System.currentTimeMillis() - known.time < 6 * 3600_000) return known
        if (Build.VERSION.SDK_INT >= 30) {
            val providers = runCatching { lm.getProviders(true) }.getOrDefault(emptyList())
            val provider = listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).firstOrNull { it in providers }
            if (provider != null) {
                val fresh = withTimeoutOrNull(if (provider == LocationManager.GPS_PROVIDER) 10_000 else 6_000) {
                    suspendCancellableCoroutine<Location?> { cont ->
                        val signal = android.os.CancellationSignal()
                        cont.invokeOnCancellation { signal.cancel() }
                        runCatching { lm.getCurrentLocation(provider, signal, context.mainExecutor) { cont.resume(it) } }
                            .onFailure { cont.resume(null) }
                    }
                }
                if (fresh != null) return fresh
            }
        }
        return known
    }

    private fun cityName(loc: Location): String = runCatching {
        @Suppress("DEPRECATION")
        Geocoder(context, Locale.ENGLISH).getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()?.let { it.locality ?: it.subAdminArea ?: it.adminArea }
    }.getOrNull().orEmpty()

    private fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
}
