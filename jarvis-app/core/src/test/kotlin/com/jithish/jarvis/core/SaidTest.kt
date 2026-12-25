package com.jithish.jarvis.core

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** 3.0.0: things people really say, understood on the phone with no brain. */
class SaidTest {
    @BeforeEach fun stop() { Orders.today = { LocalDateTime.of(2026, 12, 24, 9, 0) } }
    @AfterEach fun go() { Orders.today = { LocalDateTime.now() } }
    private fun said(s: String) = Orders.all(s)?.joinToString(" + ") { it.name + it.arguments }

    @Test fun `messages without a that`() {
        assertEquals("""send_message{"to":"Ravi","text":"I will be ten minutes late","app":""}""", said("text Ravi I will be ten minutes late"))
        assertEquals("""send_message{"to":"Ravi Kumar","text":"I'm running late","app":""}""", said("message Ravi Kumar I'm running late"))
        assertEquals("""send_message{"to":"Ravi","text":"I'm coming","app":"whatsapp"}""", said("message Ravi on WhatsApp that I'm coming"))
        assertEquals("""send_message{"to":"Ravi","text":"Call me","app":"sms"}""", said("sms Ravi call me"))
        assertNull(said("tell me a joke")); assertNull(said("text me the address")); assertNull(said("tell us what you can do"))
    }

    @Test fun `ringer, brightness and the like`() {
        assertEquals("""phone_switch{"what":"vibrate","on":true}""", said("put the phone on vibrate"))
        assertEquals("""phone_switch{"what":"silent","on":false}""", said("normal mode"))
        assertEquals("""phone_switch{"what":"brightness","level":30}""", said("set the brightness to 30 percent"))
        assertEquals("""phone_switch{"what":"brightness","on":false}""", said("reduce the brightness"))
        assertEquals("""phone_switch{"what":"brightness","on":true}""", said("brightness konjam jaasthi pannu"))
        assertEquals("read_notifications{}", said("read my notifications"))
        assertEquals("""play_music{"query":"Vaathi Coming on YouTube"}""", said("play Vaathi Coming on YouTube"))
        assertNull(said("why is the screen dim"))
    }

    @Test fun `the calendar`() {
        assertEquals("""calendar__create_event{"title":"Lunch with Ravi","start":"2026-12-25T13:00"}""", said("add lunch with Ravi to my calendar tomorrow at 1 pm"))
        assertEquals("""calendar__create_event{"title":"Meeting with Priya","start":"2026-12-25T15:00","end":"2026-12-25T16:00"}""", said("schedule a meeting with Priya on Friday from 3 to 4 pm"))
        assertEquals("""calendar__create_event{"title":"Dentist appointment","start":"2027-01-05T10:30"}""", said("add dentist appointment on 5 January at 10:30"))
        assertEquals("""calendar__create_event{"title":"Dinner with Amma","start":"2026-12-24T20:00"}""", said("put dinner with Amma in my calendar tonight at 8"))
        assertEquals("""calendar__list_events{"from":"2026-12-25T00:00","to":"2026-12-26T00:00"}""", said("what's on my calendar tomorrow"))
        assertEquals("""calendar__list_events{"from":"2026-12-24T09:00","to":"2026-12-31T00:00"}""", said("what's my schedule this week"))
        assertNull(said("add milk to my shopping list")); assertNull(said("add lunch to my calendar")); assertNull(said("create a poster for tomorrow at 5"))
    }

    @Test fun `later is that long from now, not the next whole minute`() {
        val now = LocalDateTime.of(2026, 12, 24, 4, 18, 30).atZone(ZoneId.of("Asia/Kolkata"))
        assertEquals(now.plusMinutes(1) to "Turn off the TV", Later.parse("turn off the TV in 1 minute", now))
        assertNull(Later.parse("create a poster for tomorrow at 5", now))
    }
}
