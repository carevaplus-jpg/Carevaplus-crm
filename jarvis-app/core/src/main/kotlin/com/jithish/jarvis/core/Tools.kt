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
        SCREEN_ACTION -> {
            val action = call.str("action").orEmpty()
            val target = call.str("text").orEmpty().lowercase()
            action == "tap" && (target.isBlank() || riskyWords.any { target.contains(it) }) || action == "type"
        }
        else -> false
    }

    fun specs(screenAccess: Boolean): List<JsonObject> = buildList {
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
        if (screenAccess) {
            add(fn(READ_SCREEN, "Read the text on the phone's screen right now."))
            add(fn(TRANSLATE_SCREEN, "Get the screen's text so you can translate it; then answer with only the translation.",
                "language" to "Language to translate into, e.g. Tamil or English"))
            add(fn(
                SCREEN_ACTION,
                "Act on the current screen: back, home, recents, notifications, scroll_down, scroll_up, tap (a button or item by its text), type (into the focused box).",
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
