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
    /** 3.2.0: writing and drawing over the screen. */
    const val INK = "mark_screen"
    // 1.0.0
    const val LIVE = "do_on_phone"
    // 2.0.0
    const val MISSION = "start_mission"
    const val STUDIO = "make_3d"
    const val ROUTINE = "daily_routine"
    const val PDF = "make_pdf"
    // 3.0.0
    const val PHONE_SWITCH = "phone_switch"
    const val LATER = "do_later"
    const val MORE = "more_tools"
    const val ABOUT_ME = "about_me"
    // 3.1.0
    const val TAUGHT = "run_taught_job"
    const val BUSINESS = "business_numbers"
    const val WAITING = "waiting_messages"
    /** What these say goes straight to the owner: business numbers and other people's messages aren't shown to a brain. */
    val DIRECT = setOf(BUSINESS, WAITING, TAUGHT)
    /** Tools of connected apps are named app__tool. */
    fun connected(name: String) = "__" in name

    /** Tools that only look something up, so several can run at the same time. */
    val LOOKUPS = setOf(NOTIFICATIONS, DEVICE, BRIEFING, WEATHER, CALENDAR, RECALL, FIND_FILES, READ_FILE, WEB_LOOKUP, ABOUT_ME)

    /** 3.0.0: only paying and deleting for good wait for a yes, unless the owner wants to be asked more often. */
    fun needsConfirm(call: ToolCall, rules: AskRules = AskRules()): Boolean = rules.asks(Consent.weigh(call))

    fun specs(screenAccess: Boolean, tv: Boolean = false, pc: Boolean = false, taught: List<String> = emptyList(), business: Boolean = false, waiting: Boolean = false): List<JsonObject> = buildList {
        add(fn(OPEN_APP, "Open an app on the phone by its name.", "name" to "App name, e.g. WhatsApp, YouTube, Camera"))
        add(fn(CALL, "Phone call a contact or number.", "who" to "Contact name or phone number"))
        add(fn(
            MESSAGE, "Send a WhatsApp message or SMS to a contact. It really sends. Write it as the owner would, in the language they used.",
            "to" to "Contact name or phone number", "text" to "The message text, written as the owner",
            "app" to "whatsapp or sms; leave empty for the owner's usual one",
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
        add(fn(PHONE_CONTROL, "Lock the screen or take a screenshot.", "action" to "lock or screenshot"))
        add(fn(PHONE_SWITCH, "Turn a phone setting on or off, or set the screen brightness.",
            "what" to "wifi, bluetooth, hotspot, mobile data, airplane mode, location, auto rotate, dark mode, battery saver, eye comfort, nfc, silent, vibrate or brightness", "on" to "true or false", "level" to "For brightness: 0-100",
            required = listOf("what"), booleans = setOf("on"), integers = setOf("level")))
        add(fn(LATER, "Do something once at a later time, by itself: any order at all, like turning the TV off or sending a message.",
            "ask" to "The order, as the owner would say it", "when" to "Local date and time, e.g. 2026-12-22T18:30", "minutes_from_now" to "Minutes from now",
            required = listOf("ask"), integers = setOf("minutes_from_now")))
        add(fn(ABOUT_ME, "What you know about the owner, to answer \"what do you know about me\" or \"analyse me\": their people, habits, likes and days."))
        add(fn(REMEMBER, "Save a lasting fact about the owner that they told you, such as a preference, a person or a routine.",
            "fact" to "Short fact in the owner's words"))
        add(fn(FORGET, "Forget a saved fact when the owner asks.", "fact" to "The fact, or words from it"))
        add(fn(REMEMBER_PERSON, "Save or update a person in the owner's life when they tell you about someone: who they are to the owner, a short note, their birthday.",
            "name" to "The person's name as the owner says it", "relation" to "Who they are to the owner, e.g. sister, manager, friend",
            "note" to "A short note worth remembering", "birthday" to "Birthday if given, e.g. 4 March",
            required = listOf("name")))
        add(fn(RECALL, "Search what the owner told you in earlier conversations, and the people you know, when they ask what they said before or about someone.",
            "query" to "Words to look for"))
        if (tv) add(fn(TV, "Control the owner's TV on the home Wi-Fi. You do control it: it finds, wakes and pairs with the TV by itself.",
            "action" to "on, off, volume, mute, unmute, watch (starts a title), open_app, find (only searches), type, input, channel, home, back, up, down, left, right, ok, play, pause, stop, next, previous, forward, rewind, options, subtitles, status, setup or test",
            "value" to "volume: up, down, +5, -5 or 0-100. open_app: the app. watch or find: the title as said, then |app if they named one; watch @phone plays on the TV what the phone is playing. type: the words. input: hdmi 1-4. channel: the number",
            required = listOf("action")))
        if (pc) add(fn(PC, "Control the owner's Windows computer on the home Wi-Fi.",
            "action" to "One of lock, sleep, shutdown, restart, cancel_shutdown, volume_up, volume_down, mute, play_pause, next, previous, open_url, open_app, search, show_desktop, screenshot, battery, say, find_files, open_file, type_text, clipboard, active_window",
            "value" to "For open_url: the web address. For open_app: the app name. For search: what to search. For say: words to show on the screen. For find_files: words from the file name. For open_file: the number from find_files. For type_text: the words to type into the window in front.",
            required = listOf("action")))
        add(fn(REMINDER, "Set a reminder that rings like an alarm at a time and is read out by JARVIS, e.g. \"remind me at 6 pm to call Ravi\". Give either when (local date and time, YYYY-MM-DDTHH:MM) or minutes_from_now.",
            "text" to "What to remind the owner about, in a few words", "when" to "Local date and time, e.g. 2026-12-22T18:30", "minutes_from_now" to "Minutes from now, for \"in 20 minutes\"",
            required = listOf("text"), integers = setOf("minutes_from_now")))
        add(fn(WEB_LOOKUP, "Look up live, current information on the web and get a short answer: news, scores, prices, weather elsewhere, opening hours, recent events, facts that change. Prefer this over guessing.",
            "question" to "What to find out, as a full question"))
        add(fn(FIND_FILES, "Find the owner's files on the phone (documents, downloads, photos) by words in their name. Returns a numbered list, newest first.",
            "query" to "Words from the file name, e.g. power bill", "kind" to "Optional file type, e.g. pdf, jpg, xlsx",
            required = listOf("query")))
        add(fn(READ_FILE, "Read a file found with find_files so you can answer about it: text files are read directly; photos and PDFs (up to 3 pages) are read by the vision brain.",
            "name" to "The file name exactly as find_files gave it"))
        add(fn(OPEN_FILE, "Open a file found with find_files in its app on the phone.",
            "name" to "The file name exactly as find_files gave it"))
        // 2.0.0
        add(fn(MISSION, "Start a mission: for a big job with three or more different parts (for example research, then compare, then write a PDF). It is planned, worked through step by step on its own screen and checked. Not for a single question or action.",
            "job" to "The whole job in the owner's words, with every detail they gave"))
        add(fn(STUDIO, "Open the 3D studio, which turns the owner's photo, floor plan or logo into a solid 3D model. Use it whenever they want a picture, house, floor, room, logo or design in 3D.",
            "kind" to "photo, plan, logo or auto", required = emptyList()))
        add(fn(ROUTINE, "Set, list or remove something JARVIS does by itself at the same time every day or on chosen days.",
            "action" to "add, list or remove", "time" to "For add: 24-hour time, e.g. 08:00", "days" to "For add: every day, weekdays, weekends, or day names", "ask" to "For add: what to do or say at that time, as an instruction. For remove: words from the routine",
            required = listOf("action")))
        add(fn(PDF, "Write a document and save it as a PDF in the phone's Downloads: a letter, notes, a quotation or an invoice. Sums are worked out for you; never add them up yourself. Use only facts and prices the owner gave.",
            "title" to "Title, e.g. Quotation for website", "kind" to "letter, notes, quotation or invoice", "to" to "Who it is for", "from" to "Who it is from, if the owner said", "text" to "The body text, paragraphs separated by new lines",
            "items" to "For a quotation or invoice: one item a line as: name | quantity | price each", "currency" to "Currency sign, default ₹", "tax_percent" to "Tax percent, only if the owner gave one", "discount" to "Discount amount, only if given", "closing" to "Closing line or terms", "number" to "Document number, only if given",
            required = listOf("title", "text")))
        // 3.1.0
        if (screenAccess && taught.isNotEmpty()) add(fn(TAUGHT, "Do a job the owner taught by showing it once. Use it when they ask for one of these, in any words: ${taught.takeLast(20).joinToString("; ") { it.take(60) }}.",
            "name" to "The job's name exactly as listed", "values" to "Only if they gave a new amount or text for it", required = listOf("name")))
        if (business) add(fn(BUSINESS, "The owner's own business in numbers: CarevaPlus duties, patients, staff, enquiries and bills; Kojiba orders, sales, packing and stock. The answer goes straight to the owner; you don't see it.",
            "question" to "What they want to know, in plain words with the day or period, e.g. Kojiba orders this week"))
        if (waiting) add(fn(WAITING, "Tells the owner who is still waiting for an answer from them, with replies ready to send. The answer goes straight to the owner; you don't see it."))
        if (screenAccess) {
            add(fn(SCREEN_SENSE, "Look at what's on the phone's screen right now (its text and a picture of it) to answer a question about it, like \"what's this?\" or \"is this a good deal?\".",
                "question" to "What the owner wants to know about the screen"))
            add(fn(READ_SCREEN, "Read the text on the phone's screen right now."))
            add(fn(LIVE, "Do any job on the phone yourself: you work the apps on the screen like a person, step by step, until it's done. Use it for everything no other tool covers. It can do anything the owner could do by hand in any app. It asks by itself before paying or deleting for good.",
                "job" to "The whole job in the owner's words, with every detail they gave", "hard" to "true for a long or tricky job",
                required = listOf("job"), booleans = setOf("hard")))
            add(fn(GUIDE, "Guide mode: when the owner asks how to do something on the phone, point at the next thing to tap by highlighting it on screen with a short instruction, instead of doing it for them. Read the screen first to know what's there.",
                "target" to "The visible text of the button or item to tap next", "instruction" to "A short instruction to show, e.g. Tap Settings"))
            add(fn(INK, "Write or draw over the phone's screen for the owner to see, like chalk on glass: a note, or a ring, arrow, underline, box or tick on something that's there. The app under it isn't touched. Not for typing into an app.",
                "what" to "write, circle, arrow, underline, box, tick or clear", "text" to "For write: the words. Otherwise an optional short label", "target" to "The visible words on the screen it's about; for write it may be left out", "where" to "For write: top, middle or bottom",
                required = listOf("what")))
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
