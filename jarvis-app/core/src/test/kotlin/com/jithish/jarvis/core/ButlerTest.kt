package com.jithish.jarvis.core

import kotlinx.coroutines.test.runTest
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ButlerTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val morning = ZonedDateTime.of(2026, 12, 20, 7, 30, 0, 0, zone)

    @Test fun butlerPromptByDefault() {
        val j = Jarvis(Brain({ _, _, _ -> error("x") }, { emptyList() }), { "" }, { MemoryStore() }, { PrivacyFilter() })
        val p = j.systemPrompt()
        assertTrue(p.contains("butler"))
        assertTrue(p.contains("\"sir\""))
        assertFalse(Regex("I'm afraid").containsMatchIn(p.replace("never say \"I'm afraid\"", "")))
        val friend = Jarvis(Brain({ _, _, _ -> error("x") }, { emptyList() }), { "" }, { MemoryStore() }, { PrivacyFilter() },
            persona = { Persona(butler = false) }).systemPrompt()
        assertFalse(friend.contains("butler"))
        assertTrue(friend.contains("close friend"))
        val boss = Jarvis(Brain({ _, _, _ -> error("x") }, { emptyList() }), { "" }, { MemoryStore() }, { PrivacyFilter() },
            persona = { Persona(address = "boss") }).systemPrompt()
        assertTrue(boss.contains("\"boss\""))
    }

    @Test fun wakeAckAndGreeting() {
        assertTrue(Butler.wakeAck("sir", random = Random(1)).contains("ir"))
        assertEquals("Good morning, sir.", Butler.greeting(morning, "sir"))
        assertEquals("Good evening, boss.", Butler.greeting(morning.withHour(19), "boss"))
        assertTrue(Butler.greeting(morning, "sir", tamil = true).startsWith("காலை"))
    }

    @Test fun briefingReadsLikeAStatusReport() {
        val w = WeatherNow("Chennai", 24.4, 25.0, 1, 31.2, 23.0, 60, 9.0)
        val ev = listOf(
            EventInfo("Team call", morning.withHour(10).withMinute(0).toInstant().toEpochMilli()),
            EventInfo("Dentist", morning.withHour(17).withMinute(0).toInstant().toEpochMilli()),
            EventInfo("Old thing", morning.withHour(5).toInstant().toEpochMilli()),
        )
        val text = Briefing.compose(BriefingData(morning, 82, false, w, ev, listOf("WhatsApp", "WhatsApp", "Gmail"), "6:30 AM"), "sir")
        assertTrue(text.startsWith("Good morning, sir. It's 7:30 AM, Sunday 20 December."), text)
        assertTrue(text.contains("24 degrees and mostly clear in Chennai. A high of 31, low of 23."), text)
        assertTrue(text.contains("60 percent chance of rain"), text)
        assertTrue(text.contains("Battery at 82 percent."), text)
        assertTrue(text.contains("2 things on your calendar. First up, Team call at 10:00 AM, then Dentist at 5:00 PM."), text)
        assertFalse(text.contains("Old thing"))
        assertTrue(text.contains("3 notifications waiting, from WhatsApp and Gmail."), text)
        val empty = Briefing.compose(BriefingData(morning, greet = false), "sir")
        assertEquals("It's 7:30 AM, Sunday 20 December. Nothing on your calendar for the rest of today.", empty)
        val ta = Briefing.compose(BriefingData(morning, 50, true, w), "sir", tamil = true)
        assertTrue(ta.contains("பேட்டரி 50"), ta)
    }

    @Test fun weatherParsing() {
        val geo = """{"results":[{"name":"Chennai","latitude":13.08,"longitude":80.27,"country":"India"}]}"""
        assertEquals(Triple(13.08, 80.27, "Chennai"), Weather.parseGeocode(geo))
        assertNull(Weather.parseGeocode("""{"generationtime_ms":0.1}"""))
        val fc = """{"current":{"time":"2026-12-20T07:30","temperature_2m":24.4,"apparent_temperature":25.1,"weather_code":61,"wind_speed_10m":9.4},
            "daily":{"time":["2026-12-20"],"temperature_2m_max":[31.2],"temperature_2m_min":[23.0],"precipitation_probability_max":[70]}}"""
        val w = assertNotNull(Weather.parseForecast(fc, "Chennai"))
        assertEquals(61, w.code)
        assertEquals("rain", w.describe())
        assertEquals(70, w.rainChance)
        assertTrue(Weather.forecastUrl(13.0827, 80.2707).contains("latitude=13.083&longitude=80.271"))
        assertNull(Weather.parseForecast("not json", ""))
    }

    @Test fun watchmanSpeaksOnceAtEachLevel() {
        val w = Watchman()
        assertNull(w.battery(50, false))
        assertTrue(w.battery(20, false)!!.text.startsWith("Battery at 20 percent, sir"))
        assertNull(w.battery(19, false))
        assertEquals("battery-low-10", w.battery(9, false)!!.key)
        assertEquals("battery-low-5", w.battery(4, false)!!.key)
        assertNull(w.battery(3, false))
        assertNull(w.battery(4, true)) // plugged in
        // Opening JARVIS on a full, plugged-in phone says nothing.
        assertNull(Watchman().battery(100, true))
        assertEquals("Fully charged, sir.", w.battery(100, true)!!.text)
        assertNull(w.battery(100, true))
        assertNull(w.battery(80, false))
        // Charged since, so the low warning comes again.
        assertNotNull(w.battery(18, false))
        // A fast drop gives one warning, not three.
        val fast = Watchman()
        assertEquals("battery-low-5", fast.battery(5, false)!!.key)
        assertNull(fast.battery(4, false))
    }

    @Test fun watchmanEventHeadsUp() {
        val w = Watchman { "boss" }
        val now = morning.toInstant().toEpochMilli()
        val ev = listOf(EventInfo("Team call", now + 9 * 60_000, location = "Zoom"), EventInfo("Later", now + 3 * 3600_000))
        assertEquals("Team call at Zoom starts in 9 minutes, boss.", w.events(ev, now)!!.text)
        assertNull(w.events(ev, now + 60_000))
        assertNull(w.events(listOf(EventInfo("All day", now + 60_000, allDay = true)), now))
    }

    @Test fun newQuickCommands() {
        fun tool(s: String) = (QuickCommands.parse(s) as? QuickCommands.Quick.Tool)?.call
        assertEquals(Tools.BRIEFING, tool("Status report")?.name)
        assertEquals(Tools.BRIEFING, tool("Jarvis, brief me")?.name)
        assertEquals(Tools.BRIEFING, tool("how's my day looking?")?.name)
        assertEquals(Tools.BRIEFING, tool("good morning jarvis")?.name)
        assertEquals(Tools.WEATHER, tool("what's the weather like")?.name)
        assertEquals(Tools.WEATHER, tool("will it rain today?")?.name)
        assertNull(tool("what's the weather in London"))
        assertEquals("pause", tool("pause the music")?.str("action"))
        assertEquals("next", tool("next song")?.str("action"))
        assertEquals("play", tool("play")?.str("action"))
        assertNull(tool("play despacito"))
        assertEquals("up", tool("volume up")?.str("level"))
        assertEquals("40", tool("set volume to 40%")?.str("level"))
        assertEquals("mute", tool("mute")?.str("level"))
        assertEquals("lock", tool("lock the phone")?.str("action"))
        assertEquals("screenshot", tool("take a screenshot")?.str("action"))
        assertEquals(true, tool("turn on do not disturb")?.bool("on"))
        assertEquals(false, tool("dnd off")?.bool("on"))
        // Old ones still work.
        assertEquals(Tools.TORCH, tool("torch on")?.name)
    }

    @Test fun briefingRunsOnThePhone() = runTest {
        val ran = mutableListOf<String>()
        val j = Jarvis(Brain({ _, _, _ -> error("cloud must not be used") }, { emptyList() }), { c -> ran += c.name; "Good morning, sir. All quiet." },
            { MemoryStore() }, { PrivacyFilter() })
        val t = j.handle("status report", emptyList(), {})
        assertEquals("Good morning, sir. All quiet.", t.reply)
        assertEquals(listOf(Tools.BRIEFING), ran)
    }
}
