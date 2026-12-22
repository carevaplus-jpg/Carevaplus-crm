package com.jithish.jarvis.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** The things JARVIS can do on the phone, described for the model. */
object Tools {
    const val OPEN_APP = "open_app"
    const val CALL = "call_contact"
    const val MESSAGE = "send_message"
    const val ALARM = "set_alarm"
    const val TIMER = "set_timer"
    const val WEB = "web_search"
    const val NAVIGATE = "navigate"
    const val MUSIC = "play_music"
    const val TORCH = "flashlight"
    const val NOTIFICATIONS = "read_notifications"
    const val READ_SCREEN = "read_screen"
    const val TRANSLATE_SCREEN = "translate_screen"
    const val SCREEN_ACTION = "screen_action"
    const val REMEMBER = "remember"
    const val FORGET = "forget"
    const val DEVICE = "device_status"
    // 0.3.0
    const val BRIEFING = "status_briefing"
    const val WEATHER = "weather"
    const val CALENDAR = "calendar_today"
    const val MEDIA = "media_control"
    const val VOLUME = "set_volume"
    const val DND = "do_not_disturb"
    const val PHONE_CONTROL = "phone_control"
    // 0.7.0
    const val REMEMBER_PERSON = "remember_person"
    const val RECALL = "recall_memory"
    const val SCREEN_SENSE = "screen_sense"
    const val TV = "tv_control"
    const val PC = "pc_control"
    // 0.8.0
    const val FIND_FILES = "find_files"
    const val READ_FILE = "read_file"
    const val OPEN_FILE = "open_file"
    // 0.9.0
    const val REMINDER = "set_reminder"
    const val WEB_LOOKUP = "web_lookup"
    const val GUIDE = "guide_me"
    // 1.0.0
    const val LIVE = "do_on_phone"

    /** Words on a button that mean the tap sends, pays or deletes something. */
    private val riskyWords = listOf(
        "send", "pay", "buy", "order", "delete", "remove", "transfer", "confirm", "submit", "post",
        "publish", "share", "book", "subscribe", "install", "uninstall", "accept", "agree", "sign",
        "அனுப்பு", "பணம்", "நீக்கு",
    )

    /**
     * Calls and messages always wait for the owner's yes, and so does any screen tap whose
     * button text sounds like sending, paying or deleting.
     */
    fun needsConfirm(call: ToolCall): Boolean = when (call.name) {
        CALL, MESSAGE -> true
        PC -> call.str("action").orEmpty().lowercase() in PcLink.NEEDS_YES
        SCREEN_ACTION -> {
            val action = call.str("action").orEmpty()
            val target = call.str("text").orEmpty().lowercase()
            action == "tap" && (target.isBlank() || riskyWords.any { target.contains(it) }) || action == "type"
        }
        else -> false
    }

    fun specs(screenAccess: Boolean, tv: Boolean = false, pc: Boolean = false): List<JsonObject> = buildList {
        add(fn(OPEN_APP, "Open an app on the phone by its name.", "name" to "App name, e.g. WhatsApp, YouTube, Camera"))
        add(fn(CALL, "Phone call a contact or number. The owner confirms first.", "who" to "Contact name or phone number"))
        add(fn(
            MESSAGE, "Prepare a message to a contact; the owner confirms, then taps Send in the messaging app.",
            "to" to "Contact name or phone number", "text" to "The message text, written as the owner",
            "app" to "sms or whatsapp",
            required = listOf("to", "text"),
        ))
        add(fn(
            ALARM, "Set an alarm.", "hour" to "Hour 0-23 (24-hour clock)", "minute" to "Minute 0-59", "label" to "Optional label",
            required = listOf("hour"), integers = setOf("hour", "minute"),
        ))
        add(fn(TIMER, "Start a countdown timer.", "seconds" to "Length in seconds", "label" to "Optional label",
            required = listOf("seconds"), integers = setOf("seconds")))
        add(fn(WEB, "Open a web search on the phone for the owner to see.", "query" to "What to search for"))
        add(fn(NAVIGATE, "Start map directions to a place.", "place" to "Place or address"))
        add(fn(MUSIC, "Play a song, artist or playlist.", "query" to "What to play"))
        add(fn(TORCH, "Turn the flashlight on or off.", "on" to "true to turn on, false to turn off",
            booleans = setOf("on")))
        add(fn(NOTIFICATIONS, "Read the owner's recent notifications (missed calls, messages, apps)."))
        add(fn(DEVICE, "Battery level, charging state and the time."))
        add(fn(BRIEFING, "Give the owner a spoken status briefing: time, weather, battery, today's calendar and waiting notifications. Use for 'status report', 'brief me', 'how's my day'. Reply with the briefing text as given."))
        add(fn(WEATHER, "Current weather and today's forecast where the owner is, or for a named place.",
            "place" to "Optional city or place; leave empty for where the owner is", required = emptyList()))
        add(fn(CALENDAR, "The owner's calendar events for today (or tomorrow).", "day" to "today or tomorrow", required = emptyList()))
        add(fn(MEDIA, "Control whatever music or video is playing.", "action" to "play, pause, next or previous"))
        add(fn(VOLUME, "Change the media volume.", "level" to "A percentage 0-100, or up, down, mute or unmute"))
        add(fn(DND, "Turn Do Not Disturb on or off.", "on" to "true for on, false for off", booleans = setOf("on")))
        add(fn(PHONE_CONTROL, "Phone controls: lock the screen, take a screenshot, or open the Wi-Fi, Bluetooth or internet panel.",
            "action" to "One of lock, screenshot, wifi, bluetooth, internet"))
        add(fn(REMEMBER, "Save a lasting fact about the owner that they told you, such as a preference, a person or a routine.",
            "fact" to "Short fact in the owner's words"))
        add(fn(FORGET, "Forget a saved fact when the owner asks.", "fact" to "The fact, or words from it"))
        add(fn(REMEMBER_PERSON, "Save or update a person in the owner's life when they tell you about someone: who they are to the owner, a short note, their birthday.",
            "name" to "The person's name as the owner says it", "relation" to "Who they are to the owner, e.g. sister, manager, friend",
            "note" to "A short note worth remembering", "birthday" to "Birthday if given, e.g. 4 March",
            required = listOf("name")))
        add(fn(RECALL, "Search what the owner told you in earlier conversations, and the people you know, when they ask what they said before or about someone.",
            "query" to "Words to look for"))
        if (tv) add(fn(TV, "Control the owner's Sony TV on the home Wi-Fi. If the TV isn't set up yet, calling this finds it on the Wi-Fi and pairs with it first (action setup does only that).",
            "action" to "One of on, off, volume, mute, unmute, home, back, up, down, left, right, ok, play, pause, next, previous, input, open_app, status, setup",
            "value" to "For volume: up, down or a number 0-100. For open_app: the app name, e.g. YouTube, Netflix",
            required = listOf("action")))
        if (pc) add(fn(PC, "Control the owner's Windows computer on the home Wi-Fi. Shutdown and restart are confirmed by the owner first.",
            "action" to "One of lock, sleep, shutdown, restart, cancel_shutdown, volume_up, volume_down, mute, play_pause, next, previous, open_url, open_app, search, show_desktop, screenshot, battery, say, find_files, open_file, type_text, clipboard, active_window",
            "value" to "For open_url: the web address. For open_app: the app name. For search: what to search. For say: words to show on the screen. For find_files: words from the file name. For open_file: the number from find_files. For type_text: the words to type into the window in front.",
            required = listOf("action")))
        add(fn(REMINDER, "Set a reminder that rings like an alarm at a time and is read out by JARVIS, e.g. \"remind me at 6 pm to call Ravi\". Give either when (local date and time, YYYY-MM-DDTHH:MM) or minutes_from_now.",
            "text" to "What to remind the owner about, in a few words", "when" to "Local date and time, e.g. 2026-12-22T18:30", "minutes_from_now" to "Minutes from now, for \"in 20 minutes\"",
            required = listOf("text"), integers = setOf("minutes_from_now")))
        add(fn(WEB_LOOKUP, "Look up live, current information on the web and get a short answer: news, scores, prices, weather elsewhere, opening hours, recent events, facts that change. Prefer this over guessing.",
            "question" to "What to find out, as a full question"))
        add(fn(FIND_FILES, "Find the owner's files on the phone (documents, downloads, photos) by words in their name. Returns a numbered list, newest first.",
            "query" to "Words from the file name, e.g. Kojiba invoice", "kind" to "Optional file type, e.g. pdf, jpg, xlsx",
            required = listOf("query")))
        add(fn(READ_FILE, "Read a file found with find_files so you can answer about it: text files are read directly; photos and PDFs (up to 3 pages) are read by the vision brain.",
            "name" to "The file name exactly as find_files gave it"))
        add(fn(OPEN_FILE, "Open a file found with find_files in its app on the phone.",
            "name" to "The file name exactly as find_files gave it"))
        if (screenAccess) {
            add(fn(SCREEN_SENSE, "Look at what's on the phone's screen right now (its text and a picture of it) to answer a question about it, like \"what's this?\" or \"is this a good deal?\".",
                "question" to "What the owner wants to know about the screen"))
            add(fn(READ_SCREEN, "Read the text on the phone's screen right now."))
            add(fn(LIVE, "Live mode: carry out a job on the phone yourself, step by step across apps, while the owner watches and talks. Use it for anything that takes several taps in apps, e.g. \"message Ravi on WhatsApp that I'm running late\", \"turn on the hotspot\", \"add milk to my shopping list in Keep\", \"find tomorrow's 7 am train on IRCTC\". It asks the owner before anything that sends, pays, buys, deletes or posts.",
                "job" to "The whole job in the owner's words, with every detail they gave", "hard" to "true for a long or tricky job that needs the stronger paid brain (Astra), if the owner set one up",
                required = listOf("job"), booleans = setOf("hard")))
            add(fn(GUIDE, "Guide mode: when the owner asks how to do something on the phone, point at the next thing to tap by highlighting it on screen with a short instruction, instead of doing it for them. Read the screen first to know what's there.",
                "target" to "The visible text of the button or item to tap next", "instruction" to "A short instruction to show, e.g. Tap Settings"))
            add(fn(TRANSLATE_SCREEN, "Get the screen's text so you can translate it; then answer with only the translation.",
                "language" to "Language to translate into, e.g. Tamil or English"))
            add(fn(
                SCREEN_ACTION,
                "Act on the current screen: back, home, recents, notifications, scroll_down, scroll_up, tap (a button or item by its text), type (into the focused box). Returns what the screen shows afterwards, so you can take the next step of a longer task the same way.",
                "action" to "One of back, home, recents, notifications, scroll_down, scroll_up, tap, type",
                "text" to "For tap: the visible text of the item. For type: the words to type.",
                required = listOf("action"),
            ))
        }
    }

    private fun fn(
        name: String,
        description: String,
        vararg params: Pair<String, String>,
        required: List<String>? = null,
        integers: Set<String> = emptySet(),
        booleans: Set<String> = emptySet(),
    ): JsonObject = buildJsonObject {
        put("type", "function")
        putJsonObject("function") {
            put("name", name)
            put("description", description)
            putJsonObject("parameters") {
                put("type", "object")
                putJsonObject("properties") {
                    params.forEach { (p, d) ->
                        putJsonObject(p) {
                            put("type", when (p) { in integers -> "integer"; in booleans -> "boolean"; else -> "string" })
                            put("description", d)
                        }
                    }
                }
                put("required", buildJsonArray {
                    (required ?: params.map { it.first }).forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
                })
            }
        }
    }
}
