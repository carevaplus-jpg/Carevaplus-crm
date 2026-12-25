package com.jithish.jarvis.core

import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProactiveTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(h: Int, m: Int = 0) = ZonedDateTime.of(2026, 12, 20, h, m, 0, 0, zone)

    @Test fun unlockGivesMorningThenEveningOncePerDay() {
        assertEquals("morning", Proactive.onUnlock(at(7), null, null))
        assertNull(Proactive.onUnlock(at(8), "2026-12-20", null))
        assertNull(Proactive.onUnlock(at(14), null, null))
        assertEquals("evening", Proactive.onUnlock(at(20), "2026-12-20", "2026-12-19"))
        assertNull(Proactive.onUnlock(at(21), "2026-12-20", "2026-12-20"))
        assertNull(Proactive.onUnlock(at(2), null, null))
    }

    @Test fun eveningPreviewNamesFirstEvent() {
        val nine = at(9).plusDays(1).toInstant().toEpochMilli()
        val text = Proactive.eveningPreview(at(20), listOf(EventInfo("Team call", nine), EventInfo("Lunch", nine + 3 * 3600_000)), null, "sir")
        assertTrue(text.contains("2 things") && text.contains("Team call at 9:00 AM"), text)
        assertTrue(Proactive.eveningPreview(at(20), emptyList(), null, "sir").contains("clear"))
    }

    @Test fun lookoutSaysEachOnce() {
        val l = Lookout()
        val now = at(10).toInstant().toEpochMilli()
        val ev = listOf(EventInfo("Dentist", now + 30 * 60_000))
        assertNotNull(l.eventSoon(ev, now))
        assertNull(l.eventSoon(ev, now + 60_000))
        val wet = WeatherNow("Chennai", 28.0, null, 61, 30.0, 25.0, 80, 10.0)
        assertNotNull(l.rain(wet, at(8)))
        assertNull(l.rain(wet, at(9)))
        assertNull(l.rain(wet.copy(rainChance = 20), at(8)))
        assertNotNull(l.bedtimeCharge(25, false, at(22, 30)))
        assertNull(l.bedtimeCharge(25, false, at(23)))
        assertNull(Lookout().bedtimeCharge(25, true, at(22)))
    }

    @Test fun updateFileIsCheckedCarefully() {
        val good = """{"versionCode":6,"versionName":"0.6.0","apk":"https://github.com/carevaplus-jpg/Carevaplus-crm/releases/download/jarvis-v0.6.0/JARVIS-0.6.0.apk","sha256":"${"a".repeat(64)}","size":123,"notes":"Mic fix"}"""
        val info = Updates.parse(good)
        assertNotNull(info); assertEquals(6, info.versionCode)
        assertTrue(Updates.isNewer(info, 5)); assertFalse(Updates.isNewer(info, 6))
        assertNull(Updates.parse(good.replace("github.com/carevaplus-jpg", "evil.example.com/carevaplus-jpg")))
        assertNull(Updates.parse(good.replace("https://", "http://")))
        assertNull(Updates.parse(good.replace("carevaplus-jpg/Carevaplus-crm", "someone/else")))
        assertNull(Updates.parse(good.replace("a".repeat(64), "xyz")))
        assertNull(Updates.parse("not json"))
    }

    @Test fun micMeterAndSilence() {
        assertEquals(0f, MicLevel.meter(0f))
        assertTrue(MicLevel.meter(150f) > 0.2f, "quiet speech should still show")
        assertTrue(MicLevel.meter(3000f) > 0.9f)
        assertTrue(MicLevel.isSilent(ShortArray(1280), 1280))
        assertTrue(MicLevel.isSilent(ShortArray(1280) { 1 }, 1280))
        assertFalse(MicLevel.isSilent(ShortArray(1280) { (it % 40 - 20).toShort() }, 1280))
    }
}
