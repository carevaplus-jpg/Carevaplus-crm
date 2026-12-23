package com.jithish.jarvis.actions

import android.Manifest
import android.app.KeyguardManager
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.BatteryManager
import android.media.AudioManager
import android.view.KeyEvent
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.jithish.jarvis.core.ToolCall
import com.jithish.jarvis.core.ToolRunner
import com.jithish.jarvis.core.Tools
import com.jithish.jarvis.engine.Engine
import com.jithish.jarvis.services.JarvisAccessibility
import com.jithish.jarvis.services.NotificationReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Carries out JARVIS's tools on the phone. Every result is a short sentence. */
class PhoneActions(private val context: Context, private val engine: Engine) : ToolRunner {

    /** Things that show or change private data wait until the phone is unlocked. */
    private val needsUnlock = setOf(
        Tools.CALL, Tools.MESSAGE, Tools.NOTIFICATIONS, Tools.READ_SCREEN, Tools.TRANSLATE_SCREEN,
        Tools.SCREEN_ACTION, Tools.REMEMBER, Tools.FORGET, Tools.CALENDAR,
        Tools.REMEMBER_PERSON, Tools.RECALL, Tools.SCREEN_SENSE, Tools.PC,
        Tools.FIND_FILES, Tools.READ_FILE, Tools.OPEN_FILE, Tools.GUIDE, Tools.LIVE,
    )

    override suspend fun run(call: ToolCall): String {
        if (call.name in needsUnlock && isLocked()) return "Please unlock your phone first, then ask me again."
        return when (call.name) {
            Tools.OPEN_APP -> openApp(call.str("name").orEmpty())
            Tools.CALL -> callContact(call.str("who").orEmpty())
            Tools.MESSAGE -> message(call.str("to").orEmpty(), call.str("text").orEmpty(), call.str("app").orEmpty())
            Tools.ALARM -> alarm(call.int("hour") ?: return "What time should the alarm be?", call.int("minute") ?: 0, call.str("label"))
            Tools.TIMER -> timer(call.int("seconds") ?: return "How long should the timer be?", call.str("label"))
            Tools.WEB -> webSearch(call.str("query").orEmpty())
            Tools.NAVIGATE -> navigate(call.str("place").orEmpty())
            Tools.MUSIC -> music(call.str("query").orEmpty())
            Tools.TORCH -> torch(call.bool("on") ?: (call.str("on") == "true"))
            Tools.NOTIFICATIONS -> notifications()
            Tools.DEVICE -> deviceStatus()
            Tools.REMEMBER -> if (engine.remember(call.str("fact").orEmpty())) "Saved to memory." else "That was already in memory."
            Tools.FORGET -> engine.forget(call.str("fact").orEmpty()).let { if (it > 0) "Forgotten." else "I couldn't find that in memory." }
            Tools.READ_SCREEN -> screenText() ?: SCREEN_OFF
            Tools.TRANSLATE_SCREEN -> screenText()?.let { "Screen text to translate into ${call.str("language") ?: "English"}:\n$it" } ?: SCREEN_OFF
            Tools.SCREEN_ACTION -> screenAction(call)
            Tools.BRIEFING -> engine.briefingText(greet = false)
            Tools.WEATHER -> weather(call.str("place").orEmpty())
            Tools.CALENDAR -> calendar(call.str("day").orEmpty())
            Tools.MEDIA -> media(call.str("action").orEmpty())
            Tools.VOLUME -> volume(call.str("level").orEmpty())
            Tools.DND -> dnd(call.bool("on") ?: (call.str("on") == "true"))
            Tools.PHONE_CONTROL -> phoneControl(call.str("action").orEmpty())
            // 0.7.0
            Tools.REMEMBER_PERSON -> engine.rememberPerson(call.str("name").orEmpty(), call.str("relation").orEmpty(), call.str("note").orEmpty(), call.str("birthday").orEmpty())
            Tools.RECALL -> engine.recall(call.str("query").orEmpty())
            Tools.SCREEN_SENSE -> engine.describeScreen(call.str("question").orEmpty())
            Tools.TV -> engine.tvTool(call.str("action").orEmpty(), call.str("value").orEmpty())
            Tools.PC -> pcControl(call.str("action").orEmpty(), call.str("value").orEmpty())
            // 0.8.0
            Tools.FIND_FILES -> findFiles(call.str("query").orEmpty(), call.str("kind").orEmpty())
            Tools.READ_FILE -> readFile(call.str("name").orEmpty())
            Tools.OPEN_FILE -> openFile(call.str("name").orEmpty())
            // 0.9.0
            Tools.REMINDER -> engine.setReminder(call.str("text").orEmpty(), call.str("when").orEmpty(), call.int("minutes_from_now"))
            Tools.WEB_LOOKUP -> engine.webLookup(call.str("question").orEmpty())
            // 1.0.0
            Tools.LIVE -> engine.startLive(call.str("job").orEmpty(), call.bool("hard") ?: (call.str("hard") == "true"))
            Tools.GUIDE -> JarvisAccessibility.instance?.highlight(call.str("target").orEmpty(), call.str("instruction").orEmpty()) ?: SCREEN_OFF
            // 2.0.0
            Tools.MISSION -> engine.startMission(call.str("job").orEmpty())
            Tools.STUDIO -> withContext(Dispatchers.Main) { engine.openStudio(true, when (call.str("kind").orEmpty().lowercase().trim()) { "plan", "floor plan", "floor" -> com.jithish.jarvis.core.StudioKind.PLAN; "logo", "shape", "drawing" -> com.jithish.jarvis.core.StudioKind.SHAPE; "photo" -> com.jithish.jarvis.core.StudioKind.PHOTO; else -> null }); "The 3D studio is open and the owner is choosing a picture. Tell them to pick it and you'll build it." }
            Tools.ROUTINE -> engine.routineTool(call)
            Tools.PDF -> engine.makePdf(call)
            else -> "I can't do that yet."
        }
    }

    // ---------- 0.7.0: your computer ----------

    private suspend fun pcControl(action: String, value: String): String {
        val a = action.trim().lowercase().replace(" ", "_")
        if (a in com.jithish.jarvis.core.PcLink.NEEDS_YES) {
            val what = if (a == "shutdown") "shut down" else "restart"
            if (!engine.confirm("Should I $what your computer?", "Anything unsaved on it may be lost.", what.replaceFirstChar { it.uppercase() })) return "Okay, I'll leave your computer on."
        }
        return engine.pc().run(a, value)
    }

    // ---------- Apps ----------

    private suspend fun openApp(name: String): String {
        val wanted = name.trim()
        if (wanted.isEmpty()) return "Which app should I open?"
        val n = normalize(wanted)
        val special = when (n) {
            "camera" -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            "settings", "phone settings" -> Intent(Settings.ACTION_SETTINGS)
            "dialer", "phone", "dial pad", "dialpad" -> Intent(Intent.ACTION_DIAL)
            else -> null
        }
        if (special != null && launch(special)) return "Opening ${wanted.replaceFirstChar { it.uppercase() }}."
        val pm = context.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
            .filter { it.second != context.packageName }
        val best = apps.map { (label, pkg) -> Triple(label, pkg, score(n, normalize(label))) }
            .filter { it.third > 0 }.maxByOrNull { it.third }
            ?: return "I couldn't find an app called $wanted on your phone."
        val intent = pm.getLaunchIntentForPackage(best.second) ?: return "${best.first} can't be opened directly."
        return if (launch(intent)) "Opening ${best.first}." else "Android blocked opening ${best.first} from the background. Allow \"Display over other apps\" for JARVIS in Settings."
    }

    private fun score(wanted: String, label: String): Int = when {
        label == wanted -> 100
        label.startsWith(wanted) -> 80
        label.split(" ").any { it == wanted } -> 75
        label.contains(wanted) -> 60
        wanted.contains(label) && label.length >= 4 -> 50
        levenshtein(wanted, label) <= maxOf(1, wanted.length / 5) -> 45
        else -> 0
    }

    // ---------- Calls and messages ----------

    private data class Person(val name: String, val number: String)

    private suspend fun callContact(who: String): String {
        val person = resolve(who) ?: return contactProblem(who)
        if (!engine.confirm("Should I call ${person.name}?", person.number, "Call")) return "Okay, I won't call ${person.name}."
        val canCall = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val intent = Intent(if (canCall) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(person.number)))
        return if (launch(intent)) (if (canCall) "Calling ${person.name}." else "I've opened the dialer for ${person.name}; tap call.") else "I couldn't start the call."
    }

    private suspend fun message(to: String, text: String, app: String): String {
        if (text.isBlank()) return "What should the message say?"
        val person = resolve(to) ?: return contactProblem(to)
        val whatsapp = app.contains("whats", true)
        val where = if (whatsapp) "on WhatsApp" else "by SMS"
        if (!engine.confirm("Send this to ${person.name} $where?", text, "Open to send")) return "Okay, I won't send it."
        val intent = if (whatsapp) {
            val digits = person.number.filter { it.isDigit() }.let { if (it.length == 10) "91$it" else it.removePrefix("00") }
            Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits?text=" + URLEncoder.encode(text, "UTF-8")))
        } else {
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(person.number))).putExtra("sms_body", text)
        }
        return if (launch(intent)) "It's ready ${if (whatsapp) "in WhatsApp" else "in Messages"}; tap Send to send it." else "I couldn't open the messaging app."
    }

    private var lastContactProblem = ""

    private fun contactProblem(who: String) = lastContactProblem.ifBlank { "I couldn't find $who in your contacts." }

    private fun resolve(who: String): Person? {
        lastContactProblem = ""
        val raw = who.trim()
        val digits = raw.filter { it.isDigit() || it == '+' }
        if (digits.count { it.isDigit() } >= 6 && digits.length >= raw.replace(" ", "").length - 2) return Person(raw, digits)
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            lastContactProblem = "I need contacts permission to find $who. Allow it in JARVIS Settings, or tell me the number."
            return null
        }
        val wanted = normalize(raw)
        val found = mutableListOf<Pair<Person, Int>>()
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(0) ?: continue
                val number = c.getString(1) ?: continue
                val s = score(wanted, normalize(name))
                if (s > 0) found += Person(name, number) to s
            }
        }
        if (found.isEmpty()) return null
        val top = found.maxOf { it.second }
        val best = found.filter { it.second == top }.map { it.first }.distinctBy { it.name }
        if (best.size > 1) {
            lastContactProblem = "I found ${best.size} contacts: ${best.take(4).joinToString(", ") { it.name }}. Which one?"
            return null
        }
        return found.filter { it.second == top }.first().first
    }

    // ---------- Clock, search, maps, music, torch ----------

    private suspend fun alarm(hour: Int, minute: Int, label: String?): String {
        if (hour !in 0..23 || minute !in 0..59) return "That time doesn't look right."
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour).putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .apply { if (!label.isNullOrBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label) }
        val shown = SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date(0, 0, 1, hour, minute))
        return if (launch(intent)) "Alarm set for $shown." else "I couldn't reach your clock app."
    }

    private suspend fun timer(seconds: Int, label: String?): String {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .apply { if (!label.isNullOrBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label) }
        val words = when {
            seconds % 3600 == 0 -> "${seconds / 3600} hour" + if (seconds / 3600 == 1) "" else "s"
            seconds % 60 == 0 -> "${seconds / 60} minute" + if (seconds / 60 == 1) "" else "s"
            else -> "$seconds seconds"
        }
        return if (launch(intent)) "Timer started for $words." else "I couldn't reach your clock app."
    }

    private suspend fun webSearch(query: String): String {
        if (query.isBlank()) return "What should I search for?"
        val ok = launch(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query)) ||
            launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + URLEncoder.encode(query, "UTF-8"))))
        return if (ok) "I've opened a search for $query." else "I couldn't open a browser."
    }

    private suspend fun navigate(place: String): String {
        if (place.isBlank()) return "Where to?"
        val ok = launch(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(place)))) ||
            launch(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(place))))
        return if (ok) "Starting directions to $place." else "I couldn't open maps."
    }

    private suspend fun music(query: String): String {
        if (query.isBlank()) return "What should I play?"
        val ok = launch(Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).putExtra(SearchManager.QUERY, query)) ||
            launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + URLEncoder.encode(query, "UTF-8"))))
        return if (ok) "Playing $query." else "I couldn't find a music app."
    }

    private fun torch(on: Boolean): String = runCatching {
        val cm = context.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            ?: return "This phone has no flashlight I can use."
        cm.setTorchMode(id, on)
        if (on) "Flashlight on." else "Flashlight off."
    }.getOrElse { "The flashlight is busy, maybe the camera is open." }

    // ---------- Phone state ----------

    private fun notifications(): String {
        val reader = NotificationReader.instance
            ?: return "I can't see notifications yet. Turn on Notification access for JARVIS in Settings."
        val items = reader.recent(15)
        if (items.isEmpty()) return "No notifications right now."
        return "Recent notifications, newest first:\n" + items.joinToString("\n")
    }

    private fun deviceStatus(): String {
        val bm = context.getSystemService(BatteryManager::class.java)
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charging = bm.isCharging
        val time = SimpleDateFormat("EEEE d MMMM, h:mm a", Locale.ENGLISH).format(Date())
        return "Battery $level%${if (charging) ", charging" else ""}. It's $time."
    }

    // ---------- 0.3.0: briefings, weather, calendar, media and phone controls ----------

    private suspend fun weather(place: String): String {
        val s = engine.settings.value
        val w = engine.sensors.weather(place.ifBlank { s.weatherPlace }) ?: return engine.sensors.lastWeatherProblem.ifBlank { "The weather isn't available right now." }
        engine.refreshTelemetry()
        return com.jithish.jarvis.core.Weather.sentence(w, tamil = s.listenLanguage == "ta-IN")
    }

    private fun calendar(day: String): String {
        val tomorrow = day.lowercase().contains("tomorrow")
        val events = engine.sensors.events(if (tomorrow) 1 else 0)
            ?: return "I can't see your calendar yet. Allow Calendar in JARVIS Settings, under Personality."
        val whenWord = if (tomorrow) "tomorrow" else "today"
        if (events.isEmpty()) return "Nothing on your calendar $whenWord."
        val fmt = SimpleDateFormat("h:mm a", Locale.ENGLISH)
        return "Calendar $whenWord:\n" + events.take(12).joinToString("\n") { e ->
            (if (e.allDay) "All day" else fmt.format(Date(e.startMillis))) + " – " + e.title + (if (e.location.isNotBlank()) " (${e.location})" else "")
        }
    }

    private fun media(action: String): String {
        val audio = context.getSystemService(AudioManager::class.java)
        val key = when (action.lowercase()) {
            "play", "resume" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause", "stop" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "next", "skip" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "back" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> return "I can play, pause, skip or go back."
        }
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        return when (key) {
            KeyEvent.KEYCODE_MEDIA_PLAY -> "Playing."
            KeyEvent.KEYCODE_MEDIA_PAUSE -> "Paused."
            KeyEvent.KEYCODE_MEDIA_NEXT -> "Next track."
            else -> "Previous track."
        }
    }

    private fun volume(level: String): String = runCatching {
        val audio = context.getSystemService(AudioManager::class.java)
        val stream = AudioManager.STREAM_MUSIC
        val max = audio.getStreamMaxVolume(stream)
        when (level.lowercase().trim()) {
            "up", "louder" -> audio.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            "down", "quieter", "softer" -> audio.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            "mute" -> audio.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
            "unmute" -> audio.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
            else -> {
                val pct = level.filter { it.isDigit() }.toIntOrNull()?.coerceIn(0, 100) ?: return "Say a level from 0 to 100, or up or down."
                audio.setStreamVolume(stream, Math.round(pct / 100f * max), AudioManager.FLAG_SHOW_UI)
            }
        }
        val now = Math.round(audio.getStreamVolume(stream) * 100f / max.coerceAtLeast(1))
        if (level.lowercase() == "mute") "Muted." else "Volume at $now percent."
    }.getOrElse { "The phone wouldn't let me change the volume." }

    private suspend fun dnd(on: Boolean): String {
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) {
            launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            return "I need Do Not Disturb access first. I've opened the page: turn it on for JARVIS, then ask me again."
        }
        nm.setInterruptionFilter(if (on) android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY else android.app.NotificationManager.INTERRUPTION_FILTER_ALL)
        return if (on) "Do Not Disturb is on. Only priority calls and messages will come through." else "Do Not Disturb is off."
    }

    private suspend fun phoneControl(action: String): String {
        val a = action.lowercase()
        return when (a) {
            "lock", "screenshot" -> {
                val service = JarvisAccessibility.instance ?: return SCREEN_OFF
                withContext(Dispatchers.Main) {
                    if (a == "lock") { if (service.lockScreen()) "Locked." else "The phone wouldn't lock." }
                    else { if (service.screenshot()) "Screenshot taken." else "The screenshot didn't work." }
                }
            }
            "wifi" -> if (launch(Intent(if (android.os.Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS))) "Here's Wi-Fi." else "I couldn't open Wi-Fi settings."
            "internet" -> if (launch(Intent(if (android.os.Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIRELESS_SETTINGS))) "Here's your connection panel." else "I couldn't open that."
            "bluetooth" -> if (launch(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))) "Here's Bluetooth." else "I couldn't open Bluetooth settings."
            else -> "I can lock the phone, take a screenshot, or open Wi-Fi, Bluetooth or internet settings."
        }
    }

    // ---------- Screen ----------

    private suspend fun screenText(): String? = withContext(Dispatchers.Main) { JarvisAccessibility.instance?.screenText() }

    private suspend fun screenAction(call: ToolCall): String {
        val service = JarvisAccessibility.instance ?: return SCREEN_OFF
        val action = call.str("action").orEmpty().lowercase()
        val text = call.str("text").orEmpty()
        // 0.9.0: in guide mode JARVIS points at the button instead of tapping it.
        if (action == "tap" && engine.settings.value.guideMode) return withContext(Dispatchers.Main) { service.highlight(text, "Tap $text") }
        if (Tools.needsConfirm(call)) {
            val question = if (action == "type") "Should I type this into the box on screen?" else "Should I tap \"$text\" on the screen?"
            if (!engine.confirm(question, if (action == "type") text else "This may send or change something.", "Yes")) return "Okay, I didn't touch it."
        }
        val result = withContext(Dispatchers.Main) {
            when (action) {
                "back", "home", "recents", "notifications" -> if (service.global(action)) "Done." else "That didn't work."
                "scroll_down", "scroll_up" -> if (service.scroll(action == "scroll_down")) "Scrolled." else "There's nothing to scroll here."
                "tap" -> service.tap(text)
                "type" -> service.type(text)
                else -> "I don't know that screen action."
            }
        }
        // 0.8.0: say what the screen shows now, so a longer task can go on step by step.
        kotlinx.coroutines.delay(700)
        val now = withContext(Dispatchers.Main) { service.screenText() }.orEmpty().take(1500)
        return if (now.isBlank()) result else "$result\nScreen now:\n$now"
    }

    // ---------- 0.8.0: the owner's files ----------

    private var lastFound: List<com.jithish.jarvis.core.PhoneFile> = emptyList()

    private fun allFilesAllowed(): Boolean =
        android.os.Build.VERSION.SDK_INT >= 30 && android.os.Environment.isExternalStorageManager()

    /** Every file in the usual folders (with "All files" access), or the photos and media the phone lists. */
    private fun listFiles(): List<com.jithish.jarvis.core.PhoneFile> {
        val out = mutableListOf<com.jithish.jarvis.core.PhoneFile>()
        if (allFilesAllowed()) {
            val root = android.os.Environment.getExternalStorageDirectory()
            val dirs = listOf("Download", "Documents", "DCIM", "Pictures", "Movies", "Music", "Recordings", "WhatsApp/Media", "Android/media/com.whatsapp/WhatsApp/Media")
            for (d in dirs) {
                java.io.File(root, d).walkTopDown().maxDepth(4).onEnter { !it.name.startsWith(".") }.filter { it.isFile && !it.name.startsWith(".") }.take(4000).forEach { f ->
                    val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()).orEmpty()
                    out += com.jithish.jarvis.core.PhoneFile(f.name, f.absolutePath, f.length(), f.lastModified(), mime)
                }
            }
        } else {
            val uri = android.provider.MediaStore.Files.getContentUri("external")
            val cols = arrayOf(android.provider.MediaStore.MediaColumns._ID, android.provider.MediaStore.MediaColumns.DISPLAY_NAME,
                android.provider.MediaStore.MediaColumns.SIZE, android.provider.MediaStore.MediaColumns.DATE_MODIFIED, android.provider.MediaStore.MediaColumns.MIME_TYPE)
            runCatching {
                context.contentResolver.query(uri, cols, null, null, android.provider.MediaStore.MediaColumns.DATE_MODIFIED + " DESC")?.use { c ->
                    while (c.moveToNext() && out.size < 4000) {
                        val id = c.getLong(0)
                        out += com.jithish.jarvis.core.PhoneFile(c.getString(1).orEmpty(), android.content.ContentUris.withAppendedId(uri, id).toString(),
                            c.getLong(2), c.getLong(3) * 1000, c.getString(4).orEmpty())
                    }
                }
            }
        }
        return out
    }

    private suspend fun findFiles(query: String, kind: String): String = withContext(Dispatchers.IO) {
        val files = listFiles()
        if (files.isEmpty()) return@withContext if (allFilesAllowed()) "I found no files." else
            "I can't see your files yet. Turn on \"Files on this phone\" in JARVIS Settings, then ask again."
        val found = com.jithish.jarvis.core.FileFinder.rank(files, query, kind)
        lastFound = found
        val note = if (!allFilesAllowed()) " (Only photos and media are visible until \"Files on this phone\" is on in Settings.)" else ""
        com.jithish.jarvis.core.FileFinder.describe(found) + note
    }

    private fun foundByName(name: String) = lastFound.firstOrNull { it.name.equals(name.trim(), true) }
        ?: lastFound.firstOrNull { it.name.contains(name.trim(), true) }

    private suspend fun readFile(name: String): String = withContext(Dispatchers.IO) {
        val f = foundByName(name) ?: return@withContext "Find the file first, so I know which one you mean."
        val ext = f.name.substringAfterLast('.', "").lowercase()
        // 0.9.0: photos and PDFs go to the vision brain.
        if (ext in setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "bmp", "gif") || f.mime.startsWith("image/")) {
            val bmp = loadBitmap(f.path) ?: return@withContext "I couldn't open the picture ${f.name}."
            return@withContext engine.readPictures(f.name, listOf(bmp))
        }
        if (ext == "pdf" || f.mime == "application/pdf") {
            val pages = pdfPages(f.path) ?: return@withContext "I couldn't open the PDF ${f.name}. It may be locked with a password."
            return@withContext engine.readPictures(f.name, pages.first, pages.second)
        }
        if (!com.jithish.jarvis.core.FileFinder.isText(f.name)) return@withContext "${f.name} isn't a text file, photo or PDF, so I can't read it out, but I can open it for you."
        val text = runCatching {
            if (f.path.startsWith("content://")) context.contentResolver.openInputStream(android.net.Uri.parse(f.path))?.use { it.readBytes().decodeToString() }
            else java.io.File(f.path).readText()
        }.getOrNull() ?: return@withContext "I couldn't open ${f.name}."
        "Contents of ${f.name}:\n" + text.take(6000)
    }

    private fun openFd(path: String): android.os.ParcelFileDescriptor? = runCatching {
        if (path.startsWith("content://")) context.contentResolver.openFileDescriptor(android.net.Uri.parse(path), "r")
        else android.os.ParcelFileDescriptor.open(java.io.File(path), android.os.ParcelFileDescriptor.MODE_READ_ONLY)
    }.getOrNull()

    /** A picture, shrunk to about 1600 px so it's quick to send. */
    private fun loadBitmap(path: String): android.graphics.Bitmap? = openFd(path)?.use { pfd ->
        val fd = pfd.fileDescriptor
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFileDescriptor(fd, null, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) sample *= 2
        android.os.ParcelFileDescriptor.dup(fd).use { again ->
            android.graphics.BitmapFactory.decodeFileDescriptor(again.fileDescriptor, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }

    /** The first pages of a PDF as pictures (up to 3), and the page count. */
    private fun pdfPages(path: String): Pair<List<android.graphics.Bitmap>, Int>? = runCatching {
        openFd(path)?.use { pfd ->
            android.graphics.pdf.PdfRenderer(pfd).use { pdf ->
                val pages = (0 until minOf(3, pdf.pageCount)).map { i ->
                    pdf.openPage(i).use { page ->
                        val scale = 1400f / maxOf(page.width, page.height)
                        val bmp = android.graphics.Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        page.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }
                pages to pdf.pageCount
            }
        }
    }.getOrNull()

    private suspend fun openFile(name: String): String {
        val f = foundByName(name) ?: return "Find the file first, so I know which one you mean."
        val uri = if (f.path.startsWith("content://")) android.net.Uri.parse(f.path)
            else androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", java.io.File(f.path))
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, f.mime.ifBlank { "*/*" }).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return if (launch(intent)) "Opening ${f.name}." else "No app on the phone can open ${f.name}."
    }

    // ---------- Helpers ----------

    private fun isLocked() = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    private suspend fun launch(intent: Intent): Boolean = withContext(Dispatchers.Main) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            false
        }
    }

    companion object {
        private const val SCREEN_OFF = "I can't see the screen yet. Turn on Screen access for JARVIS in Settings (Accessibility)."

        fun normalize(s: String) = s.lowercase(Locale.ROOT).replace(Regex("""[^\p{L}\p{M}\p{N} ]"""), " ").replace(Regex("""\s+"""), " ").trim()

        fun levenshtein(a: String, b: String): Int {
            if (a == b) return 0
            val dp = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                var prev = dp[0]; dp[0] = i
                for (j in 1..b.length) {
                    val tmp = dp[j]
                    dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                    prev = tmp
                }
            }
            return dp[b.length]
        }
    }
}
