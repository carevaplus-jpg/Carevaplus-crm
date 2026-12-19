package com.jithish.jarvis.core

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Runs one tool on the phone and returns a short result for the model (or for the owner). */
fun interface ToolRunner {
    suspend fun run(call: ToolCall): String
}

/** A small model on the phone, used when the cloud can't be used. Optional. */
interface OfflineBrain {
    val ready: Boolean
    suspend fun reply(system: String, history: List<Msg>, user: String, onText: (String) -> Unit): String
}

data class Turn(
    val reply: String,
    /** The conversation messages to keep for the next turn (user, assistant and tool steps). */
    val newMessages: List<Msg>,
    val source: String,
    val lastTool: String? = null,
    val failed: Boolean = false,
)

data class Persona(
    val ownerName: String = "",
    val assistantName: String = "JARVIS",
    val replyStyle: String = "warm, short and a little playful, like a close friend who is also brilliant",
    /** The film-style butler manner (default) instead of the friendly one. */
    val butler: Boolean = true,
    /** How JARVIS addresses the owner, e.g. "sir". */
    val address: String = "sir",
)

/**
 * The conversation loop: quick commands first, privacy check, then the cloud brain with
 * phone tools, and the offline brain when the cloud can't help.
 */
class Jarvis(
    private val brain: Brain,
    private val tools: ToolRunner,
    private val memory: () -> MemoryStore,
    private val privacy: () -> PrivacyFilter,
    private val offline: () -> OfflineBrain? = { null },
    private val screenAccess: () -> Boolean = { false },
    private val keepPrivateOnPhone: () -> Boolean = { true },
    private val persona: () -> Persona = { Persona() },
    private val clock: () -> ZonedDateTime = { ZonedDateTime.now() },
    private val visionRoutes: () -> List<Route> = { emptyList() },
) {
    /**
     * Answers a question about a photo from the camera. Pictures can't be checked for private
     * words, so this only runs when the owner asked JARVIS to look.
     */
    suspend fun see(
        question: String,
        imageDataUri: String,
        onText: (String) -> Unit,
        onStatus: (String) -> Unit = {},
    ): Turn {
        val ask = question.trim().ifBlank { "What do you see?" }
        val routes = visionRoutes()
        val tamil = Lang.isTamil(ask)
        if (routes.isEmpty()) {
            val reply = if (tamil) "படங்களைப் பார்க்க Groq இலவச key தேவை. அமைப்புகளில் சேர்க்கவும்."
                else "I need a free Groq key to see through the camera. Add one in Settings."
            onText(reply)
            return Turn(reply, listOf(Msg.user(ask), Msg.assistant(reply)), "phone", failed = true)
        }
        onStatus("Looking")
        val system = systemPrompt() + "\n\nThe owner just showed you a photo from their phone camera. " +
            "Describe or answer about what is actually in it, in one to three spoken sentences. " +
            "If there is text, read the important part; translate it if they asked. If you are not sure what something is, say so."
        val think = ThinkFilter()
        val r = brain.complete(
            listOf(Msg.system(system), Msg("user", ask, images = listOf(imageDataUri))), emptyList(),
            { piece -> think.push(piece).takeIf { it.isNotEmpty() }?.let(onText) }, temperature = 0.4, only = routes,
        )
        val reply = when (r) {
            is BrainResult.Ok -> ThinkFilter.strip(r.text).ifBlank { "I couldn't make that out. Try again with more light." }
            is BrainResult.AllBusy -> if (tamil) "படம் பார்க்கும் இலவச வரம்பு இப்போது முடிந்தது. சிறிது நேரத்தில் மீண்டும் முயற்சிக்கவும்."
                else "My free vision limit is used up for now. Try again in a little while."
            BrainResult.NoKeys -> "I need a free Groq key to see through the camera."
        }
        if (r !is BrainResult.Ok || r.text.isBlank()) onText(reply)
        // The photo itself isn't kept in the conversation, only what was said about it.
        return Turn(reply, listOf(Msg.user("[showed a photo] $ask"), Msg.assistant(reply)),
            (r as? BrainResult.Ok)?.route?.label ?: "phone", failed = r !is BrainResult.Ok)
    }

    suspend fun handle(
        userText: String,
        history: List<Msg>,
        onText: (String) -> Unit,
        onStatus: (String) -> Unit = {},
    ): Turn {
        val text = userText.trim()
        val user = Msg.user(text)

        // 1. Instant commands, no cloud needed.
        when (val q = QuickCommands.parse(text)) {
            is QuickCommands.Quick.Time -> {
                val now = clock()
                val reply = if (Lang.isTamil(text)) "இப்போது நேரம் ${timeFmt.format(now)}." else "It's ${timeFmt.format(now)}."
                onText(reply)
                return Turn(reply, listOf(user, Msg.assistant(reply)), "phone")
            }
            is QuickCommands.Quick.Tool -> {
                onStatus(statusFor(q.call))
                val result = tools.run(q.call)
                onText(result)
                return Turn(result, listOf(user, Msg.assistant(result)), "phone", q.call.name)
            }
            is QuickCommands.Quick.Look -> {
                // The app opens the camera for this; reaching here means it couldn't.
                val reply = "Open the camera with the eye button and I'll take a look."
                onText(reply)
                return Turn(reply, listOf(user, Msg.assistant(reply)), "phone")
            }
            null -> Unit
        }

        val system = systemPrompt()

        // 2. Private things stay on the phone.
        val privateReason = if (keepPrivateOnPhone()) privacy().reason(text) else null
        if (privateReason != null) {
            val local = offline()
            if (local != null && local.ready) {
                onStatus("Thinking on your phone")
                val reply = ThinkFilter.strip(local.reply(system, history.filter { it.role != "tool" && it.toolCalls.isEmpty() }.takeLast(8), text, onText))
                return Turn(reply, listOf(user, Msg.assistant(reply)), "phone")
            }
            val reply = if (Lang.isTamil(text))
                "இது தனிப்பட்ட விஷயம் போல் தெரிகிறது, அதனால் இதை இணையத்திற்கு அனுப்பவில்லை. இதற்கு போனில் இயங்கும் மாடலை அமைப்புகளில் இயக்கலாம்."
            else
                "That looks private (it $privateReason), so I kept it on your phone and didn't send it to the cloud. You can turn on the offline brain in Settings for private questions."
            onText(reply)
            return Turn(reply, listOf(user, Msg.assistant(reply)), "phone", failed = true)
        }

        // 3. The cloud brain, with phone tools.
        val messages = mutableListOf(Msg.system(system))
        messages += trimHistory(history)
        messages += user
        val newMessages = mutableListOf(user)
        val specs = Tools.specs(screenAccess())
        var lastTool: String? = null
        var source = "cloud"
        repeat(MAX_STEPS) { step ->
            onStatus(if (step == 0) "Thinking" else "Working on it")
            val think = ThinkFilter()
            val result = brain.complete(messages, specs, { piece ->
                val clean = think.push(piece)
                if (clean.isNotEmpty()) onText(clean)
            })
            when (result) {
                is BrainResult.Ok -> {
                    source = result.route.label
                    val calls = result.toolCalls
                    val said = ThinkFilter.strip(result.text)
                    if (calls.isEmpty()) {
                        val reply = said.ifBlank { "Done." }
                        if (said.isBlank()) onText(reply)
                        newMessages += Msg.assistant(reply)
                        return Turn(reply, newMessages, source, lastTool)
                    }
                    val assistant = Msg("assistant", said.ifBlank { null }, calls)
                    messages += assistant; newMessages += assistant
                    for (c in calls) {
                        onStatus(statusFor(c))
                        lastTool = c.name
                        val out = runCatching { tools.run(c) }.getOrElse { "Failed: ${it.message}" }
                        val toolMsg = Msg("tool", out.take(6000), toolCallId = c.id)
                        messages += toolMsg; newMessages += toolMsg
                    }
                }
                BrainResult.NoKeys -> return fallbackOffline(system, history, text, user, onText, onStatus, noKeys = true)
                is BrainResult.AllBusy -> return fallbackOffline(system, history, text, user, onText, onStatus, readyAt = result.readyAtMillis)
            }
        }
        val reply = "I did those steps. Tell me if you want anything else."
        onText(reply)
        newMessages += Msg.assistant(reply)
        return Turn(reply, newMessages, source, lastTool)
    }

    private suspend fun fallbackOffline(
        system: String, history: List<Msg>, text: String, user: Msg,
        onText: (String) -> Unit, onStatus: (String) -> Unit,
        noKeys: Boolean = false, readyAt: Long = 0,
    ): Turn {
        val local = offline()
        if (local != null && local.ready) {
            onStatus(if (noKeys) "Thinking on your phone" else "Free limits are used up, thinking on your phone")
            val reply = ThinkFilter.strip(local.reply(system, history.filter { it.role != "tool" && it.toolCalls.isEmpty() }.takeLast(8), text, onText))
            return Turn(reply, listOf(user, Msg.assistant(reply)), "phone")
        }
        val reply = when {
            noKeys -> "I need a free key before I can think in the cloud. Open Settings, tap Get free key next to Groq, and paste it in."
            else -> {
                val mins = ((readyAt - System.currentTimeMillis()) / 60_000).coerceAtLeast(1)
                val wait = if (mins >= 90) "about ${(mins + 30) / 60} hours" else "about $mins minutes"
                "My free cloud limits are used up right now. The first one frees up in $wait. Simple phone commands still work."
            }
        }
        onText(reply)
        return Turn(reply, listOf(user, Msg.assistant(reply)), "phone", failed = true)
    }

    fun systemPrompt(): String {
        val p = persona()
        val now = clock()
        val facts = memory().promptBlock()
        return buildString {
            appendLine("You are ${p.assistantName}, a personal AI assistant living on ${if (p.ownerName.isBlank()) "the owner's" else p.ownerName + "'s"} Android phone.")
            if (p.butler) appendLine(Butler.promptLines(p.address))
            else appendLine("Personality: ${p.replyStyle}. Talk like a friend, not a manual.")
            appendLine("Your replies are spoken aloud, so keep them short: usually one to three sentences. No Markdown, no lists unless asked, no emoji.")
            appendLine("Language: reply in the language the owner used. If they write Tamil, reply in Tamil script. If they mix Tamil and English (Tanglish), reply in simple English with a light Tamil touch.")
            appendLine("Now: ${fullFmt.format(now)}.")
            appendLine("You can act on the phone with the tools given. Use a tool when the owner asks you to do something; don't pretend you did it.")
            appendLine("Calls and messages are always confirmed by the owner on screen before anything happens. Never type passwords, codes or card numbers, and never try to pay or buy.")
            appendLine("When the owner shares a lasting fact about themselves (a preference, a person, a routine), save it with the remember tool. Don't save passing details.")
            appendLine("If you don't know something recent, say so plainly; you can open a web search for them.")
            appendLine("For a status report or \"how's my day\", call status_briefing and say its text. For weather questions, call weather rather than guessing.")
            if (facts.isNotBlank()) {
                appendLine()
                appendLine("What the owner has told you before:")
                appendLine(facts)
            }
        }.trim()
    }

    private fun trimHistory(history: List<Msg>): List<Msg> {
        // Keep the last few turns, and never start in the middle of a tool exchange.
        var list = history.takeLast(MAX_HISTORY)
        while (list.isNotEmpty() && list.first().role != "user") list = list.drop(1)
        return list
    }

    private fun statusFor(c: ToolCall): String = when (c.name) {
        Tools.OPEN_APP -> "Opening ${c.str("name").orEmpty()}"
        Tools.CALL -> "Calling ${c.str("who").orEmpty()}"
        Tools.MESSAGE -> "Writing to ${c.str("to").orEmpty()}"
        Tools.ALARM -> "Setting the alarm"
        Tools.TIMER -> "Starting the timer"
        Tools.WEB -> "Searching"
        Tools.NAVIGATE -> "Opening directions"
        Tools.MUSIC -> "Finding music"
        Tools.TORCH -> "Flashlight"
        Tools.NOTIFICATIONS -> "Reading your notifications"
        Tools.READ_SCREEN, Tools.TRANSLATE_SCREEN -> "Reading your screen"
        Tools.SCREEN_ACTION -> "Working on your screen"
        Tools.REMEMBER -> "Remembering that"
        Tools.FORGET -> "Forgetting that"
        Tools.BRIEFING -> "Preparing your briefing"
        Tools.WEATHER -> "Checking the weather"
        Tools.CALENDAR -> "Checking your calendar"
        Tools.MEDIA -> "Media"
        Tools.VOLUME -> "Volume"
        Tools.DND -> "Do not disturb"
        Tools.PHONE_CONTROL -> "On it"
        else -> "Working on it"
    }

    companion object {
        const val MAX_STEPS = 5
        const val MAX_HISTORY = 16
        private val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
        private val fullFmt = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, h:mm a", Locale.ENGLISH)
    }
}
