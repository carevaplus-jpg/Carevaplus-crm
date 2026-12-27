package com.jithish.jarvis.core

/**
 * Simple commands JARVIS can act on at once, without asking the cloud: open an app, call,
 * flashlight, alarms, timers and the time. Saves a round trip and works offline.
 */
object QuickCommands {
    sealed class Quick {
        data class Tool(val call: ToolCall) : Quick()
        data object Time : Quick()
        /** The owner wants JARVIS to look through the camera. [question] is what to ask about the picture. */
        data class Look(val question: String) : Quick()
        /** 0.7.0: the owner asks about what's on the phone's screen. [translateTo] is set for "translate this". */
        data class Screen(val question: String, val translateTo: String? = null) : Quick()
        /** 0.7.0: "what's this?": the screen when JARVIS was called over another app, the camera inside JARVIS. */
        data class ThisThing(val question: String) : Quick()
    }

    private val screen = Regex(
        """^(?:what(?:'s| is)\s+(?:on\s+)?(?:my|the|this)\s+screen|read\s+(?:my|the|this)\s+screen|explain\s+(?:this|my|the)\s+screen|what\s+(?:does|do)\s+(?:this|my\s+screen)\s+(?:say|mean)|summari[sz]e\s+(?:this|my\s+screen|the\s+screen)|is\s+this\s+(?:a\s+)?(?:scam|fake|real|safe|good\s+deal))\b.*$""",
        RegexOption.IGNORE_CASE,
    )
    private val translate = Regex("""^translate\s+(?:this|my\s+screen|the\s+screen|it)(?:\s+(?:in)?to\s+(\p{L}+))?$""", RegexOption.IGNORE_CASE)
    private val thisThing = Regex("""^(?:what(?:'s| is)\s+(?:this|that)|what\s+am\s+i\s+seeing|idhu\s+enna|ithu\s+enna|enna\s+idhu)$""", RegexOption.IGNORE_CASE)
    private val thisThingTamil = Regex("""^(இது\s+என்ன|என்ன\s+இது)\s*\??$""")
    private val tv = Regex("""^(?:turn|switch)\s+(on|off)\s+(?:the\s+|my\s+)?tv$|^(?:turn|switch)\s+(?:the\s+|my\s+)?tv\s+(on|off)$|^tv\s+(on|off|mute|unmute|volume\s+up|volume\s+down|pause|play|home)$|^(mute|unmute|pause|play)\s+(?:the\s+)?tv$""", RegexOption.IGNORE_CASE)
    private val pc = Regex("""^(lock|sleep)\s+(?:my\s+|the\s+)?(?:computer|pc|laptop)$|^(?:put\s+)?(?:my\s+|the\s+)?(?:computer|pc|laptop)\s+to\s+sleep$""", RegexOption.IGNORE_CASE)

    private val look = Regex(
        """^(?:can you\s+)?(?:what\s+(?:do|can)\s+you\s+see|what\s+am\s+i\s+(?:looking\s+at|holding)|look(?:\s+at)?\s+(?:this|that)|what\s+is\s+(?:this|that)\s+in\s+front\s+of\s+me|(?:read|translate)\s+this\s+(?:paper|page|label|board|sign|text)|scan\s+this)\b.*$""",
        RegexOption.IGNORE_CASE,
    )
    private val lookTamil = Regex("""(என்ன\s+தெரி|இதைப்\s*பார்)""")

    private val open = Regex("""^(?:please\s+)?(?:open|launch|start)\s+(?:the\s+)?(.+?)(?:\s+app)?$""", RegexOption.IGNORE_CASE)
    private val call = Regex("""^(?:please\s+)?(?:call|ring|phone|dial)\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val torchWord = Regex("""\b(torch|flash ?light|flash)\b""", RegexOption.IGNORE_CASE)
    private val alarm = Regex(
        """^(?:please\s+)?(?:set\s+)?(?:an?\s+)?alarm\s+(?:for|at)\s+(\d{1,2})(?:[:.](\d{2}))?\s*(a\.?m\.?|p\.?m\.?)?(?:\s+(?:tomorrow|today))?$""",
        RegexOption.IGNORE_CASE,
    )
    private val timer = Regex(
        """^(?:please\s+)?(?:set\s+|start\s+)?(?:an?\s+)?timer\s+(?:for\s+)?(\d+)\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?)$""",
        RegexOption.IGNORE_CASE,
    )
    private val time = Regex("""^(?:(?:what(?:'s| is)\s+the\s+time|tell\s+me\s+(?:the\s+time|what\s+time\s+it\s+is)|what\s+time\s+is\s+it|time\s+(?:please|now)))\??$""", RegexOption.IGNORE_CASE)

    private val briefing = Regex(
        """^(?:(?:give me\s+)?(?:a\s+|the\s+|my\s+)?status(?:\s+report|\s+update)?|brief\s+me|(?:morning\s+)?briefing|how(?:'s| is)\s+my\s+day(?:\s+looking)?|what(?:'s| is)\s+(?:on\s+)?(?:my\s+day|today)|good\s+morning(?:\s+jarvis)?|daily\s+briefing)$""",
        RegexOption.IGNORE_CASE,
    )
    private val briefingTamil = Regex("""(இன்றைய\s+நிலை|நிலவரம்|இன்று\s+என்ன)""")
    private val weather = Regex(
        """^(?:what(?:'s| is)\s+the\s+)?(?:weather|temperature)(?:\s+(?:like|outside|now|today|please))*|(?:will|is)\s+it\s+(?:going\s+to\s+)?rain(?:ing)?(?:\s+today)?|how\s+(?:hot|cold)\s+is\s+it(?:\s+outside)?$""",
        RegexOption.IGNORE_CASE,
    )
    private val weatherTamil = Regex("""(வானிலை|மழை\s+வருமா)""")
    private val media = Regex("""^(?:(play|resume)(?:\s+(?:the\s+)?music)?|(pause|stop)(?:\s+(?:the\s+)?(?:music|song|video))?|(next|skip)(?:\s+(?:song|track))?|(previous|last|go\s+back)\s+(?:song|track))$""", RegexOption.IGNORE_CASE)
    private val volume = Regex("""^(?:turn\s+(?:the\s+)?)?(?:volume\s+(up|down)|(?:set\s+(?:the\s+)?)?volume\s+(?:to\s+)?(\d{1,3})\s*(?:%|percent)?|(mute|unmute)(?:\s+(?:the\s+)?(?:phone|volume|sound))?|(louder|quieter|softer))$""", RegexOption.IGNORE_CASE)
    private val lock = Regex("""^lock\s+(?:the\s+|my\s+)?(?:phone|screen)$""", RegexOption.IGNORE_CASE)
    private val screenshot = Regex("""^(?:take\s+)?(?:a\s+)?screen\s?shot$""", RegexOption.IGNORE_CASE)
    private val dnd = Regex("""^(?:turn\s+)?(?:do\s+not\s+disturb|dnd|silent\s+mode)\s+(on|off)$|^(?:turn\s+)(on|off)\s+(?:do\s+not\s+disturb|dnd|silent\s+mode)$""", RegexOption.IGNORE_CASE)

    /** Words that mean the sentence is more than a simple command. */
    private val notSimple = Regex("""\b(and|then|after|if|when|why|how|about|tell|say|ask|message|text)\b""", RegexOption.IGNORE_CASE)

    fun parse(input: String): Quick? {
        val text = input.trim().trimEnd('.', '!', '?').replace(Regex("""^(?:hey\s+)?jarvis[,\s]+""", RegexOption.IGNORE_CASE), "").trim()
        if (text.isEmpty()) return null
        if (time.matches(text)) return Quick.Time
        if (thisThing.matches(text) || thisThingTamil.matches(text)) return Quick.ThisThing(text)
        if (screen.matches(text)) return Quick.Screen(text)
        translate.matchEntire(text)?.let { m -> return Quick.Screen(text, m.groupValues[1].ifBlank { "English" }.replaceFirstChar { it.uppercase() }) }
        if (look.matches(text) || lookTamil.containsMatchIn(text)) return Quick.Look(text)
        tv.matchEntire(text)?.let { m ->
            val raw = (m.groupValues[1] + m.groupValues[2] + m.groupValues[3] + m.groupValues[4]).lowercase().replace(Regex("""\s+"""), " ")
            val (action, value) = when (raw) {
                "volume up" -> "volume" to "up"; "volume down" -> "volume" to "down"
                else -> raw to ""
            }
            return tool(Tools.TV, """{"action":${quote(action)},"value":${quote(value)}}""")
        }
        pc.matchEntire(text)?.let { m ->
            val action = if (m.groupValues[1].lowercase() == "lock") "lock" else "sleep"
            return tool(Tools.PC, """{"action":"$action"}""")
        }

        if (briefing.matches(text) || briefingTamil.containsMatchIn(text)) return tool(Tools.BRIEFING, "{}")
        if (weather.matches(text) || weatherTamil.containsMatchIn(text)) return tool(Tools.WEATHER, "{}")
        if (lock.matches(text)) return tool(Tools.PHONE_CONTROL, """{"action":"lock"}""")
        if (screenshot.matches(text)) return tool(Tools.PHONE_CONTROL, """{"action":"screenshot"}""")
        media.matchEntire(text)?.let { m ->
            val action = when {
                m.groupValues[1].isNotEmpty() -> "play"
                m.groupValues[2].isNotEmpty() -> "pause"
                m.groupValues[3].isNotEmpty() -> "next"
                else -> "previous"
            }
            return tool(Tools.MEDIA, """{"action":"$action"}""")
        }
        volume.matchEntire(text)?.let { m ->
            val level = when {
                m.groupValues[1].isNotEmpty() -> m.groupValues[1].lowercase()
                m.groupValues[2].isNotEmpty() -> m.groupValues[2].toInt().coerceIn(0, 100).toString()
                m.groupValues[3].isNotEmpty() -> m.groupValues[3].lowercase()
                m.groupValues[4].lowercase() == "louder" -> "up"
                else -> "down"
            }
            return tool(Tools.VOLUME, """{"level":"$level"}""")
        }
        dnd.matchEntire(text)?.let { m ->
            val on = (m.groupValues[1] + m.groupValues[2]).lowercase() == "on"
            return tool(Tools.DND, """{"on":$on}""")
        }
        torchWord.find(text)?.let {
            val lower = text.lowercase()
            val words = lower.split(Regex("""\s+"""))
            if (words.size <= 6) {
                val on = Regex("""\b(on|start)\b""").containsMatchIn(lower)
                val off = Regex("""\b(off|stop)\b""").containsMatchIn(lower)
                if (on != off) return tool(Tools.TORCH, """{"on":$on}""")
            }
        }
        alarm.matchEntire(text)?.let { m ->
            var hour = m.groupValues[1].toInt()
            val minute = m.groupValues[2].ifEmpty { "0" }.toInt()
            val ampm = m.groupValues[3].lowercase().replace(".", "")
            if (hour > 23 || minute > 59) return null
            if (ampm == "pm" && hour in 1..11) hour += 12
            if (ampm == "am" && hour == 12) hour = 0
            return tool(Tools.ALARM, """{"hour":$hour,"minute":$minute}""")
        }
        timer.matchEntire(text)?.let { m ->
            val n = m.groupValues[1].toLong()
            val unit = m.groupValues[2].lowercase()
            val seconds = when {
                unit.startsWith("h") -> n * 3600
                unit.startsWith("m") -> n * 60
                else -> n
            }
            if (seconds !in 1..86_400) return null
            return tool(Tools.TIMER, """{"seconds":$seconds}""")
        }
        open.matchEntire(text)?.groupValues?.get(1)?.trim()?.let { if (SettingsPages.of(it) != null) return tool(Tools.OPEN_APP, """{"name":${quote(it)}}""") }
        if (notSimple.containsMatchIn(text)) return null
        call.matchEntire(text)?.let { m ->
            val who = m.groupValues[1].trim()
            if (who.split(" ").size <= 4) return tool(Tools.CALL, """{"who":${quote(who)}}""")
        }
        open.matchEntire(text)?.let { m ->
            val name = m.groupValues[1].trim()
            if (name.split(" ").size <= 3 && !Regex("""(?:the |my )?notifications?(?: (?:panel|shade|bar))?""", RegexOption.IGNORE_CASE).matches(name) && !PlainWords.site(name)) return tool(Tools.OPEN_APP, """{"name":${quote(name)}}""")
        }
        return null
    }

    private fun tool(name: String, args: String) = Quick.Tool(ToolCall("quick_$name", name, args))

    private fun quote(s: String) = kotlinx.serialization.json.JsonPrimitive(s).toString()
}
