package com.jithish.jarvis.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** 4.1.0: a page of the phone's Settings is opened by its own door. */
class SettingsPagesTest {
    private val apps = setOf("settings", "youtube", "whatsapp", "gmail")
    private fun isApp(n: String) = n.lowercase() in apps || SettingsPages.of(n) != null

    @Test fun `a page is known by the ways people name it`() {
        for ((said, page) in listOf(
            "the Display settings" to "Display settings", "display and brightness settings" to "Display settings", "battery page in settings" to "Battery settings", "my phone's wi-fi settings" to "Wi-Fi settings",
            "WiFi settings page" to "Wi-Fi settings", "settings for sound" to "Sound settings", "date and time settings" to "Date and time settings", "about phone" to "About phone", "the developer options" to "Developer options",
            "டிஸ்ப்ளே செட்டிங்ஸ்" to "Display settings", "பேட்டரி செட்டிங்ஸ்" to "Battery settings", "app settings" to "App settings", "mobile data settings" to "Data usage",
        )) assertEquals(page, SettingsPages.of(said)?.name, said)
        // An app's own settings, JARVIS's own, and plain words are none of these.
        for (t in listOf("display", "settings", "WhatsApp settings", "YouTube settings", "voice settings", "memory settings", "battery", "Jarvis settings", "the camera", "location of Ravi", "")) assertNull(SettingsPages.of(t), t)
    }

    @Test fun `one order opens it with no job at all`() {
        for ((said, name) in listOf("open the display settings" to "display settings", "open date and time settings" to "date and time settings", "display settings open pannu" to "display settings", "open the wifi settings" to "wifi settings")) {
            val q = Orders.one(said) as QuickCommands.Quick.Tool; assertEquals(Tools.OPEN_APP, q.call.name, said); assertEquals(name, q.call.str("name").orEmpty().removePrefix("the ").lowercase(), said)
            assertFalse(Straight.job(said, ::isApp), said)
        }
        // Said in Tamil, the names come through by their sound.
        val miss = mutableListOf<String>()
        for ((word, page) in listOf("பேட்டரி" to "Battery settings", "டிஸ்ப்ளே" to "Display settings", "வைஃபை" to "Wi-Fi settings", "வைபை" to "Wi-Fi settings", "சவுண்ட்" to "Sound settings", "புளூடூத்" to "Bluetooth settings", "ப்ளூடூத்" to "Bluetooth settings",
            "ஸ்டோரேஜ்" to "Storage settings", "நெட்வொர்க்" to "Network settings", "ஹாட்ஸ்பாட்" to "Hotspot settings", "லொகேஷன்" to "Location settings", "நோட்டிபிகேஷன்" to "Notification settings", "கீபோர்டு" to "Keyboard settings", "டேட்டா" to "Data usage")) {
            val name = (Orders.one("$word செட்டிங்ஸ் ஓபன் பண்ணு") as? QuickCommands.Quick.Tool)?.call?.str("name").orEmpty(); if (SettingsPages.of(name)?.name != page) miss += "$word=$name"
        }
        assertEquals(emptyList<String>(), miss)
    }

    @Test fun `a longer job starts on the page, not in front of Settings`() {
        assertEquals("Display settings", HeadStart.app("open the Screen timeout page in the Display settings", ::isApp))
        assertEquals(Plain(listOf(Wish.Open("Display settings"), Wish.Press("Screen timeout")), false), PlainWords.parse("open the Screen timeout page in the Display settings", ::isApp))
        assertEquals(Plain(listOf(Wish.Open("Display settings"), Wish.Flip("Adaptive brightness", false)), false), PlainWords.parse("open the Display settings and turn off Adaptive brightness", ::isApp))
        assertEquals(Plain(listOf(Wish.Open("Settings"), Wish.Press("Google")), false), PlainWords.parse("open the Google settings", ::isApp))
    }
}
