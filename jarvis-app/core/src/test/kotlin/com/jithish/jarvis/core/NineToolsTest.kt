package com.jithish.jarvis.core

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 0.9.0: ringing reminders and live web answers. */
class NineToolsTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = ZonedDateTime.of(2026, 12, 21, 21, 40, 0, 0, zone)

    @Test fun reminderTimes() {
        assertEquals(now.plusMinutes(10).withSecond(0), Reminders.whenFrom("in 10 minutes", null, now))
        assertEquals(now.plusHours(2), Reminders.whenFrom("in two hours", null, now))
        assertEquals(now.plusMinutes(30), Reminders.whenFrom("in half an hour", null, now))
        assertEquals(ZonedDateTime.of(2026, 12, 22, 18, 0, 0, 0, zone), Reminders.whenFrom("at 6 pm", null, now))
        assertEquals(ZonedDateTime.of(2026, 12, 22, 7, 30, 0, 0, zone), Reminders.whenFrom("tomorrow at 7:30 am", null, now))
        assertEquals(ZonedDateTime.of(2026, 12, 21, 22, 15, 0, 0, zone), Reminders.whenFrom("at 10:15 pm", null, now))
        assertEquals(ZonedDateTime.of(2026, 12, 22, 18, 30, 0, 0, zone), Reminders.whenFrom("2026-12-22T18:30", null, now))
        assertNull(Reminders.whenFrom("2026-12-20T18:30", null, now))
        assertEquals(now.plusMinutes(5), Reminders.whenFrom("", 5, now))
        assertNull(Reminders.whenFrom("some day", null, now))
    }

    @Test fun quickReminders() {
        val (at, what) = assertNotNull(Reminders.quick("Remind me in 20 minutes to call Ravi", now))
        assertEquals(now.plusMinutes(20), at)
        assertEquals("call Ravi", what)
        val (at2, what2) = assertNotNull(Reminders.quick("remind me to take the medicine at 9 pm", now))
        assertEquals(21, at2.hour); assertEquals(22, at2.dayOfMonth)
        assertEquals("take the medicine", what2)
        assertNull(Reminders.quick("what's the time", now))
        assertEquals("10:00 PM today", Reminders.spoken(now.withHour(22).withMinute(0), now))
        assertTrue(Reminders.spoken(now.plusDays(1), now).endsWith("tomorrow"))
    }

    @Test fun remindersSaveAndLoad() {
        val list = listOf(Reminder(1, 1000, "call \"Ravi\""), Reminder(2, 2000, "gym"))
        assertEquals(list, Reminders.fromJson(Reminders.toJson(list)))
        assertEquals(emptyList(), Reminders.fromJson("not json"))
        assertEquals(emptyList(), Reminders.fromJson(null))
    }

    @Test fun webLookupAsksGroqWithSearch() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"role":"assistant","content":"India won by 5 wickets. Source: ESPNcricinfo."}}]}"""))
        repeat(3) { server.enqueue(MockResponse().setResponseCode(429)) }
        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"role":"assistant","content":"From the spare."}}]}"""))
        server.start()
        val web = WebLookup("k", server.url("/v1").toString())
        assertEquals("India won by 5 wickets. Source: ESPNcricinfo.", web.ask("Who won today's match?", LocalDate.of(2026, 12, 21)))
        val req = server.takeRequest()
        assertEquals("/v1/chat/completions", req.path)
        assertEquals("Bearer k", req.getHeader("Authorization"))
        val body = JarvisJson.parseToJsonElement(req.body.readUtf8()) as JsonObject
        assertEquals(WebLookup.MODEL, (body["model"] as JsonPrimitive).content)
        assertEquals("browser_search", (((body["tools"] as JsonArray)[0] as JsonObject)["type"] as JsonPrimitive).content)
        assertTrue(web.ask("again").contains("limit")); repeat(2) { server.takeRequest() }
        // 3.6.0: the other model's own free limit is used when the first one's is gone, and jobs get longer answers.
        assertEquals("From the spare.", web.ask("once more", long = true))
        assertTrue(WebLookup.MODEL in server.takeRequest().body.readUtf8()); server.takeRequest().body.readUtf8().let { assertTrue(WebLookup.SPARE in it && "220 words" in it) }
        server.shutdown()
        assertEquals(WebLookup.NO_KEY, WebLookup("").ask("x"))
    }

    @Test fun newToolsAreOffered() {
        val names = Tools.specs(screenAccess = true).map { it.toString() }.joinToString()
        assertTrue(names.contains(Tools.REMINDER) && names.contains(Tools.WEB_LOOKUP) && names.contains(Tools.GUIDE), names.take(200))
        assertTrue("type_text" in PcLink.ACTIONS && "find_files" in PcLink.ACTIONS)
    }
}
