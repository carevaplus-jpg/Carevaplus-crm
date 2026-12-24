package com.jithish.jarvis.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 3.0.0: TV commands the way people really say them, with no brain in between. */
class TvWordsTest {
    private fun said(s: String, recent: Boolean = false, last: TvOrder? = null) =
        TvWords.parse(s, recent, last)?.joinToString(" + ") { it.action + if (it.value.isBlank()) "" else ":" + it.value }

    private fun check(vararg pairs: Pair<String, String?>) {
        val wrong = pairs.mapNotNull { (s, want) -> val got = said(s); if (got == want) null else "\"$s\" -> $got, wanted $want" }
        assertEquals("", wrong.joinToString("\n"))
    }

    @Test fun english() = check(
        "turn on the TV" to "on", "Hey Jarvis, turn my TV on please" to "on", "switch off the tv" to "off", "TV off" to "off", "can you turn off the television" to "off", "Turn off Sony TV" to "off",
        "turn up the TV volume" to "volume:up", "increase the TV volume" to "volume:up", "make the TV louder" to "volume:up", "TV volume down" to "volume:down", "reduce the volume of the TV" to "volume:down",
        "turn the TV down a little" to "volume:down", "set the TV volume to 25" to "volume:25", "TV volume twenty" to "volume:20", "turn the TV volume up by 5" to "volume:+5", "TV volume 15 percent" to "volume:15",
        "mute the TV" to "mute", "unmute the TV" to "unmute", "pause the TV" to "pause", "play the TV" to "play", "resume the TV" to "play", "go back on the TV" to "back", "go home on the TV" to "home", "TV home" to "home",
        "open YouTube on the TV" to "open_app:youtube", "open netflix on my tv" to "open_app:netflix", "launch Prime Video on the television" to "open_app:prime video", "Netflix on TV" to "open_app:netflix", "start hotstar on tv" to "open_app:hotstar",
        "switch the TV to HDMI 2" to "input:hdmi 2", "change TV input to HDMI 1" to "input:hdmi 1", "TV channel 512" to "channel:512", "next channel on the TV" to "channel_up",
        "play Anirudh songs on the TV" to "find:Anirudh songs", "play AR Rahman songs on YouTube on the TV" to "find:AR Rahman songs", "search Vikram trailer on the TV" to "find:Vikram trailer", "play Dark on Netflix on the TV" to "find:Dark|netflix",
        "type hello world on the TV" to "type:hello world", "set up my TV" to "setup", "connect to my TV" to "setup", "control my TV" to "ready", "test my TV" to "test", "my TV is not working" to "test", "is the TV on" to "status",
        "select on the TV" to "ok", "TV left" to "left", "turn on subtitles on the TV" to "subtitles",
    )

    @Test fun tamilAndMixed() = check(
        "டிவி ஆன் பண்ணு" to "on", "டிவியை ஆன் பண்ணுங்க" to "on", "டிவியை ஆஃப் பண்ணு" to "off", "டிவி அணை" to "off", "டிவியை நிறுத்து" to "off", "டிவி போடு" to "on",
        "டிவி சத்தத்தை குறை" to "volume:down", "டிவி வால்யூம் கூட்டு" to "volume:up", "டிவி சவுண்ட் கம்மி பண்ணு" to "volume:down", "டிவி வால்யூம் 20 வை" to "volume:20", "டிவியில் யூடியூப் ஓபன் பண்ணு" to "open_app:youtube", "டிவில நெட்ஃபிளிக்ஸ் போடு" to "open_app:netflix",
        "tv on pannu" to "on", "TV off pannu da" to "off", "tv podu" to "on", "tv volume kammi pannu" to "volume:down", "tv sound konjam kootu" to "volume:up", "tv volume yethu" to "volume:up", "tv la youtube podu" to "open_app:youtube", "tvla netflix open pannu" to "open_app:netflix",
        "tv volume 15 vei" to "volume:15", "tv mute pannu" to "mute", "tv pause pannu" to "pause", "tv anai" to "off", "tv la vijay songs podu" to "find:vijay songs", "youtube la leo trailer podu tv la" to "find:leo trailer", "டிவி மியூட் பண்ணு" to "mute",
    )

    @Test fun severalAtOnce() = check(
        "turn on the TV and open Netflix" to "on + open_app:netflix", "switch on the TV, open YouTube and set the volume to 20" to "on + open_app:youtube + volume:20", "tv on pannu appuram youtube podu" to "on + open_app:youtube", "open YouTube on the TV and play Leo songs" to "open_app:youtube + find:Leo songs",
        "mute the TV and pause it" to "mute + pause", "turn on the TV and call Ravi" to null,
    )

    @Test fun talkingAboutATvIsNotACommand() = check(
        "how much does a Sony TV cost" to null, "which TV should I buy" to null, "remind me to turn off the TV at 10" to null, "turn off the TV in 20 minutes" to null, "why is the sky blue" to null, "turn on the torch" to null, "volume up" to null, "open YouTube" to null, "what's the weather" to null, "send Ravi a message that the TV is repaired" to null, "every day at 8 turn on the TV" to null, "tell me about TV serials" to null,
    )

    @Test fun afterATvCommandShortWordsStillMeanTheTv() {
        val up = TvOrder("volume", "up")
        for ((s, want) in listOf("louder" to "volume:up", "a bit more" to "volume:up", "innum konjam" to "volume:up", "volume 12" to "volume:12", "mute" to "mute", "pause" to "pause", "turn it off" to "off", "reduce it" to "volume:down", "கம்மி பண்ணு" to "volume:down", "open Netflix" to "open_app:netflix", "home" to "home", "next" to "next"))
            assertEquals(want, said(s, true, up), s)
        for (s in listOf("what's the time", "call Amma", "open WhatsApp", "how are you", "turn on the torch", "send a message to Ravi", "set an alarm for 6", "good night", "what's 20 times 4")) assertNull(said(s, true, up), s)
        assertEquals("down", said("down", true, TvOrder("down")))
    }
}
