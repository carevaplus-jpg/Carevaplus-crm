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
        "play Anirudh songs on the TV" to "watch:Anirudh songs", "play AR Rahman songs on YouTube on the TV" to "watch:AR Rahman songs", "search Vikram trailer on the TV" to "find:Vikram trailer", "play Dark on Netflix on the TV" to "watch:Dark|netflix",
        "type hello world on the TV" to "type:hello world", "set up my TV" to "setup", "connect to my TV" to "setup", "control my TV" to "ready", "test my TV" to "test", "my TV is not working" to "test", "is the TV on" to "status",
        "select on the TV" to "ok", "TV left" to "left", "turn on subtitles on the TV" to "subtitles",
    )

    @Test fun tamilAndMixed() = check(
        "டிவி ஆன் பண்ணு" to "on", "டிவியை ஆன் பண்ணுங்க" to "on", "டிவியை ஆஃப் பண்ணு" to "off", "டிவி அணை" to "off", "டிவியை நிறுத்து" to "off", "டிவி போடு" to "on",
        "டிவி சத்தத்தை குறை" to "volume:down", "டிவி வால்யூம் கூட்டு" to "volume:up", "டிவி சவுண்ட் கம்மி பண்ணு" to "volume:down", "டிவி வால்யூம் 20 வை" to "volume:20", "டிவியில் யூடியூப் ஓபன் பண்ணு" to "open_app:youtube", "டிவில நெட்ஃபிளிக்ஸ் போடு" to "open_app:netflix",
        "tv on pannu" to "on", "TV off pannu da" to "off", "tv podu" to "on", "tv volume kammi pannu" to "volume:down", "tv sound konjam kootu" to "volume:up", "tv volume yethu" to "volume:up", "tv la youtube podu" to "open_app:youtube", "tvla netflix open pannu" to "open_app:netflix",
        "tv volume 15 vei" to "volume:15", "tv mute pannu" to "mute", "tv pause pannu" to "pause", "tv anai" to "off", "tv la vijay songs podu" to "watch:vijay songs", "youtube la leo trailer podu tv la" to "watch:leo trailer", "டிவி மியூட் பண்ணு" to "mute",
    )

    @Test fun severalAtOnce() = check(
        "turn on the TV and open Netflix" to "on + open_app:netflix", "switch on the TV, open YouTube and set the volume to 20" to "on + open_app:youtube + volume:20", "tv on pannu appuram youtube podu" to "on + open_app:youtube", "open YouTube on the TV and play Leo songs" to "open_app:youtube + watch:Leo songs",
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

    // ---------- 3.5.0: titles by name ----------

    @Test fun titlesByName() = check(
        "play Naa Ready song on the TV" to "watch:Naa Ready song", "Hey Jarvis, put on Leo trailer on my TV" to "watch:Leo trailer", "watch Vikram movie on the TV" to "watch:Vikram movie", "play Stranger Things on Netflix on the TV" to "watch:Stranger Things|netflix",
        "play Mirzapur on Prime Video on TV" to "watch:Mirzapur|prime video", "play Bigg Boss on Hotstar on the TV" to "watch:Bigg Boss|hotstar", "on the TV play Vaathi Coming" to "watch:Vaathi Coming", "play Tom and Jerry on the TV" to "watch:Tom and Jerry", "play Sun News live on the TV" to "watch:Sun News live",
        "search for biryani recipe on the TV" to "find:biryani recipe", "turn on the TV and play Naa Ready" to "on + watch:Naa Ready",
        "tv la naa ready paattu podu" to "watch:naa ready paattu", "டிவில லியோ பாட்டு போடு" to "watch:லியோ பாட்டு", "tv la leo padam podu" to "watch:leo padam", "netflix la dark podu tv la" to "watch:dark|netflix", "டிவியில் ரஜினி படம் போடு" to "watch:ரஜினி படம்",
    )

    @Test fun stationsWithTvInTheirName() = check(
        "play Sun TV on the TV" to "watch:Sun TV", "Sun TV podu" to "watch:Sun TV", "put on Vijay TV" to "watch:Vijay TV", "watch Thanthi TV" to "watch:Thanthi TV", "Sun News podu" to "watch:Sun News", "tv la Sun TV podu" to "watch:Sun TV", "play KTV on the TV" to "watch:KTV",
        "how old is Sun TV" to null, "turn off the TV" to "off",
    )

    @Test fun whatThePhoneIsPlayingGoesToTheTv() = check(
        "play it on the TV" to "watch:@phone", "play this on the TV" to "watch:@phone", "put this on the TV" to "watch:@phone", "send this video to the TV" to "watch:@phone", "continue this on my TV" to "watch:@phone", "play what's on my phone on the TV" to "watch:@phone", "cast it to the TV" to "watch:@phone", "play this song on the TV" to "watch:@phone",
        "idha tv la podu" to "watch:@phone", "இத டிவில போடு" to "watch:@phone", "play the TV" to "play", "skip the ad on the TV" to "ok", "pause the TV" to "pause",
    )

    @Test fun afterATitleTheNextWordsAreAboutIt() {
        val was = TvOrder("watch", "Naa Ready")
        for ((s, want) in listOf("play Hukum" to "watch:Hukum", "pause" to "pause", "pause it" to "pause", "continue" to "play", "next song" to "next", "next" to "next", "again" to "watch:Naa Ready", "play it again" to "watch:Naa Ready", "volume 15" to "volume:15", "louder" to "volume:up", "skip ad" to "ok", "stop it" to "stop", "go back" to "back", "rewind" to "rewind")) assertEquals(want, said(s, true, was), s)
        // The title is still remembered after a button was pressed.
        val paused = TvOrder("pause", title = "Naa Ready"); for ((s, want) in listOf("again" to "watch:Naa Ready", "next song" to "next", "play Hukum" to "watch:Hukum", "play" to "play")) assertEquals(want, said(s, true, paused), s)
        assertEquals("volume:up", said("again", true, TvOrder("volume", "up", "Naa Ready"))); assertNull(said("next song", true, TvOrder("volume", "up")))
        for (s in listOf("call Amma", "what's the time", "play chess with me on the computer and tell Ravi", "play Hukum on my phone", "play a game")) assertNull(said(s, true, was), s)
        // Long after, a song is the phone's again.
        assertNull(said("play Hukum")); assertNull(said("pause"))
    }
}
