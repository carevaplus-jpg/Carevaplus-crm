package com.jithish.jarvis.core

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 0.7.0: memory, language mixing, moods, voice ID, hand movements and home devices. */
class SevenTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(day: Int, hour: Int, min: Int = 0) = ZonedDateTime.of(2026, 12, day, hour, min, 0, 0, zone)

    // ---------- Memory ----------

    @Test fun peopleAreRememberedAndUpdated() {
        val m = LifeMemory(zone = { zone })
        m.rememberPerson("Priya", "sister", "lives in Chennai", "4 March")
        m.rememberPerson("priya", note = "loves filter coffee")
        assertEquals(1, m.people.size)
        val p = m.people[0]
        assertEquals("sister", p.relation)
        assertEquals("03-04", p.birthday)
        assertTrue(p.note.contains("Chennai") && p.note.contains("coffee"))
        assertEquals(listOf("Priya"), m.peopleIn("Remind me to call my sister").map { it.name })
        assertEquals(listOf("Priya"), m.peopleIn("what does Priya like?").map { it.name })
        assertTrue(m.forgetPerson("Priya")); assertTrue(m.people.isEmpty())
    }

    @Test fun birthdaysFromManyWritings() {
        assertEquals("03-04", LifeMemory.normalizeBirthday("March 4th"))
        assertEquals("03-04", LifeMemory.normalizeBirthday("4 mar"))
        assertEquals("03-04", LifeMemory.normalizeBirthday("4/3"))
        assertEquals("12-25", LifeMemory.normalizeBirthday("12-25"))
        assertEquals("", LifeMemory.normalizeBirthday("someday"))
        val m = LifeMemory(zone = { zone })
        m.rememberPerson("Amma", "mother", birthday = "21 December")
        assertEquals(1, m.birthdays(LocalDate.of(2026, 12, 20)).single().second)
        assertEquals(0, m.birthdays(LocalDate.of(2026, 12, 21)).single().second)
        assertTrue(m.birthdays(LocalDate.of(2026, 12, 23)).isEmpty())
    }

    @Test fun pastConversationsAreRecalledByMeaningfulWords() {
        var now = at(1, 10).toInstant().toEpochMilli()
        val m = LifeMemory(now = { now }, zone = { zone })
        m.recordExchange("The plumber Ravi is coming on Tuesday to fix the kitchen tap", "Noted, Tuesday for the kitchen tap.", private = false)
        now += 3_600_000
        m.recordExchange("Book a table for dinner with the team", "Which day suits the team?", private = false)
        now += 3_600_000
        m.recordExchange("my salary details", "kept private", private = true)
        now += 3_600_000
        m.recordExchange("time", "It's 3 pm.", private = false) // too short to keep
        assertEquals(2, m.data.episodes.size)
        val hits = m.recall("when is the plumber coming?")
        assertEquals(1, hits.size)
        assertTrue(hits[0].user.contains("plumber"))
        assertTrue(m.recall("what about the weather").isEmpty())
        assertTrue(m.promptBlock("plumber?").contains("kitchen tap"))
    }

    @Test fun routinesAreNoticedAndOfferedOncePerDay() {
        var now = at(14, 7, 5).toInstant().toEpochMilli()
        val m = LifeMemory(now = { now }, zone = { zone })
        for (d in 14..17) { now = at(d, 7, 10 + d).toInstant().toEpochMilli(); m.noteHabit("music:ilaiyaraaja", "play Ilaiyaraaja") }
        now = at(17, 20).toInstant().toEpochMilli(); m.noteHabit("open:youtube", "open YouTube")
        val h = m.habits().single()
        assertEquals(7, h.hour); assertEquals(4, h.days)
        now = at(18, 7, 2).toInstant().toEpochMilli()
        assertEquals("music:ilaiyaraaja", m.habitDue(at(18, 7, 2))?.key)
        assertNull(m.habitDue(at(18, 7, 30)), "only once a day")
        assertNull(m.habitDue(at(19, 9)), "not at another hour")
        m.muteHabit("music:ilaiyaraaja")
        assertTrue(m.habits().isEmpty())
        val back = LifeMemory.fromJson(m.toJson())
        assertEquals(m.data, back.data)
    }

    // ---------- Language ----------

    @Test fun talkModeFollowsTheOwner() {
        assertEquals(TalkMode.English, Mix.mode("What's the weather tomorrow?"))
        assertEquals(TalkMode.Tamil, Mix.mode("நாளை வானிலை எப்படி இருக்கும்?"))
        assertEquals(TalkMode.Tanglish, Mix.mode("seri da, naalaiku meeting irukka?"))
        assertEquals(TalkMode.Tanglish, Mix.mode("Enna plan for tonight?"))
        assertEquals(TalkMode.Tanglish, Mix.mode("நாளைக்கு meeting இருக்கா? check my calendar please"))
        assertEquals(TalkMode.English, Mix.mode("Call Anna about the report")) // a name, not Tamil
        assertTrue(Mix.replyHint(TalkMode.Tanglish, friend = true).contains("Never use Tamil script"))
    }

    @Test fun mixedRepliesAreSpokenInParts() {
        val parts = Mix.speechParts("சரி, நாளை காலை 9 மணிக்கு meeting இருக்கு. Don't forget the slides!")
        assertEquals(2, parts.size)
        assertTrue(parts[0].first && parts[0].second.contains("meeting"), "a short English word stays with the Tamil voice")
        assertFalse(parts[1].first)
        assertEquals(listOf(false to "Just English."), Mix.speechParts("Just English."))
    }

    @Test fun moodsThroughTheDay() {
        assertEquals(Mood.Dawn, Mood.at(at(20, 6)))
        assertEquals(Mood.Morning, Mood.at(at(20, 9)))
        assertEquals(Mood.Afternoon, Mood.at(at(20, 14)))
        assertEquals(Mood.Evening, Mood.at(at(20, 19)))
        assertEquals(Mood.Night, Mood.at(at(20, 23)))
        assertEquals(Mood.Night, Mood.at(at(20, 2)))
        assertTrue(Mood.Night.volume < Mood.Morning.volume && Mood.Night.rate < Mood.Morning.rate)
    }

    @Test fun promptUsesFriendMannerHintsAndMemory() {
        val life = LifeMemory(zone = { zone }).apply { rememberPerson("Karthik", "manager", "prefers mail over calls") }
        val j = Jarvis(Brain({ _, _, _ -> error("x") }, { emptyList() }), { "" }, { MemoryStore() }, { PrivacyFilter() },
            persona = { Persona(ownerName = "Jithish", butler = false) }, life = { life }, mood = { Mood.Night })
        val p = j.systemPrompt("Karthik ku enna sollanum? seri da")
        assertTrue(p.contains("close friend"))
        assertTrue(p.contains("Tamil-English") || p.contains("Tanglish"))
        assertTrue(p.contains("Karthik (manager)"))
        assertTrue(p.contains("late at night"))
        assertFalse(p.contains("Address the owner as"))
    }

    // ---------- Quick commands ----------

    @Test fun screenAndThisThing() {
        assertIs<QuickCommands.Quick.ThisThing>(QuickCommands.parse("Jarvis, what's this?"))
        assertIs<QuickCommands.Quick.ThisThing>(QuickCommands.parse("இது என்ன?"))
        assertIs<QuickCommands.Quick.ThisThing>(QuickCommands.parse("idhu enna"))
        assertIs<QuickCommands.Quick.Screen>(QuickCommands.parse("what's on my screen"))
        assertIs<QuickCommands.Quick.Screen>(QuickCommands.parse("is this a scam?"))
        val t = QuickCommands.parse("translate this to Tamil") as QuickCommands.Quick.Screen
        assertEquals("Tamil", t.translateTo)
        assertEquals("English", (QuickCommands.parse("translate this") as QuickCommands.Quick.Screen).translateTo)
        assertIs<QuickCommands.Quick.Look>(QuickCommands.parse("what do you see"))
    }

    @Test fun deviceQuickCommands() {
        val on = QuickCommands.parse("turn on the TV") as QuickCommands.Quick.Tool
        assertEquals(Tools.TV, on.call.name); assertEquals("on", on.call.str("action"))
        val vol = QuickCommands.parse("tv volume up") as QuickCommands.Quick.Tool
        assertEquals("volume", vol.call.str("action")); assertEquals("up", vol.call.str("value"))
        assertEquals("mute", (QuickCommands.parse("mute the tv") as QuickCommands.Quick.Tool).call.str("action"))
        val lock = QuickCommands.parse("lock my computer") as QuickCommands.Quick.Tool
        assertEquals(Tools.PC, lock.call.name); assertEquals("lock", lock.call.str("action"))
        assertEquals("sleep", (QuickCommands.parse("put the laptop to sleep") as QuickCommands.Quick.Tool).call.str("action"))
    }

    @Test fun deviceToolsOnlyWhenSetUpAndShutdownAsksFirst() {
        fun names(tv: Boolean, pc: Boolean) = Tools.specs(false, tv, pc).map { it.toString() }
        assertFalse(names(false, false).any { it.contains(Tools.TV) || it.contains(Tools.PC) })
        assertTrue(names(true, true).any { it.contains(Tools.TV) } && names(true, true).any { it.contains(Tools.PC) })
        assertTrue(Tools.needsConfirm(ToolCall("1", Tools.PC, """{"action":"shutdown"}""")))
        assertFalse(Tools.needsConfirm(ToolCall("1", Tools.PC, """{"action":"lock"}""")))
    }

    // ---------- Voice ID ----------

    private fun vec(vararg xs: Float) = floatArrayOf(*xs)

    @Test fun voiceIdEnrolsAndChecks() {
        val owner = listOf(vec(1f, 0.1f, 0f), vec(0.95f, 0.15f, 0.05f), vec(1f, 0.05f, 0.1f), vec(0.9f, 0.2f, 0f))
        val p = VoiceId.enroll(owner, "test")!!
        assertTrue(VoiceId.consistency(p) > 0.95f)
        assertEquals(VoiceCheck.Owner, VoiceId.check(p, vec(0.97f, 0.1f, 0.05f)))
        assertEquals(VoiceCheck.NotOwner, VoiceId.check(p, vec(0.1f, 1f, 0.2f)))
        assertEquals(VoiceCheck.Unknown, VoiceId.check(p, null))
        assertEquals(VoiceCheck.Unknown, VoiceId.check(p, vec(1f, 0f)))
        assertNull(VoiceId.enroll(owner.take(2), "test"), "needs at least three samples")
        val t = VoiceId.threshold(p)
        assertTrue(t in 0.5f..0.66f)
    }

    @Test fun voicedSecondsIgnoresSilence() {
        val rate = 16000
        val clip = ShortArray(rate * 2) { i -> if (i in rate / 2 until rate * 3 / 2) (8000 * kotlin.math.sin(i * 0.05)).toInt().toShort() else (i % 7 - 3).toShort() }
        val s = VoiceId.voicedSeconds(clip, rate)
        assertTrue(s in 0.8f..1.1f, "about one second of voice, got $s")
        assertEquals(0f, VoiceId.voicedSeconds(ShortArray(rate)))
    }

    @Test fun voiceGateKeepsPrivateThingsFromOthers() {
        var now = 0L
        val g = VoiceGate { now }
        g.onVoiceWake(VoiceCheck.NotOwner)
        assertTrue(g.blocks(Tools.NOTIFICATIONS, voiceIdOn = true))
        assertFalse(g.blocks(Tools.WEATHER, voiceIdOn = true))
        assertFalse(g.blocks(Tools.NOTIFICATIONS, voiceIdOn = false))
        g.onOwnerProof()
        assertFalse(g.blocks(Tools.NOTIFICATIONS, voiceIdOn = true))
        g.onVoiceWake(VoiceCheck.NotOwner)
        assertFalse(g.blocks(Tools.NOTIFICATIONS, voiceIdOn = true, locked = false), "an unlocked phone is the owner's")
        for (free in listOf(Tools.TV, Tools.PC, Tools.VOLUME, Tools.MUSIC, Tools.TORCH, Tools.OPEN_APP)) assertFalse(g.blocks(free, voiceIdOn = true), free)
        now += VoiceGate.WINDOW_MS + 1
        assertFalse(g.blocks(Tools.MESSAGE, voiceIdOn = true), "the stranger window ends")
    }

    // ---------- Hand movements ----------

    private fun play(t: MotionTracker, xs: List<Float?>, stepMs: Long = 50, open: Boolean = true): List<Motion> {
        var now = 1000L
        return xs.mapNotNull { x -> t.feed(x, if (x == null) null else 0.5f, open, now).also { now += stepMs } }
    }

    @Test fun waveIsOneWave() {
        val wave = (0 until 28).map { i -> 0.5f + 0.12f * kotlin.math.sin(i * 0.9).toFloat() }
        assertEquals(listOf(Motion.Wave), play(MotionTracker(), wave))
    }

    @Test fun swipesBothWays() {
        val right = (0..8).map { 0.2f + it * 0.07f } + listOf(0.8f, 0.8f, 0.8f, 0.8f, 0.8f, 0.8f, 0.8f)
        assertEquals(listOf(Motion.SwipeRight), play(MotionTracker(), right))
        val left = (0..8).map { 0.8f - it * 0.07f } + listOf<Float?>(null, null)
        assertEquals(listOf(Motion.SwipeLeft), play(MotionTracker(), left))
    }

    @Test fun slowDriftAndStillHandDoNothing() {
        assertTrue(play(MotionTracker(), (0..60).map { 0.2f + it * 0.005f }).isEmpty())
        assertTrue(play(MotionTracker(), List(60) { 0.5f }).isEmpty())
    }

    // ---------- Home devices ----------

    @Test fun onlyHomeAddresses() {
        assertTrue(Lan.isLocal("192.168.1.20")); assertTrue(Lan.isLocal("10.0.0.5")); assertTrue(Lan.isLocal("172.20.1.1"))
        assertTrue(Lan.isLocal("bravia.local"))
        assertFalse(Lan.isLocal("8.8.8.8")); assertFalse(Lan.isLocal("example.com")); assertFalse(Lan.isLocal("172.40.1.1"))
        assertEquals("192.168.1.20" to 8765, Lan.parse("192.168.1.20", 8765))
        assertEquals("192.168.1.20" to 90, Lan.parse("http://192.168.1.20:90/", 80))
        assertNull(Lan.parse("evil.com", 80)); assertNull(Lan.parse("192.168.1.2/x", 80))
    }

    @Test fun braviaSpeaksSonysIpControl() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"result":[],"id":1}"""))
            server.enqueue(MockResponse().setBody("""{"result":[[{"title":"YouTube","uri":"com.sony.dtv.yt"},{"title":"Netflix","uri":"com.sony.dtv.nf"}]],"id":1}"""))
            server.enqueue(MockResponse().setBody("""{"result":[],"id":1}"""))
            server.enqueue(MockResponse().setBody("""{"result":[{"bundled":true,"type":"IR_REMOTE_BUNDLE_TYPE_AEP_N"},[{"name":"Home","value":"CODEHOME"}]],"id":1}"""))
            server.enqueue(MockResponse().setBody("<ok/>"))
            server.enqueue(MockResponse().setResponseCode(403))
            // MockWebServer listens on 127.0.0.1, which isn't a home address, so test through a client that maps a home address to it.
            val client = okhttp3.OkHttpClient.Builder().dns(object : okhttp3.Dns { override fun lookup(hostname: String) = listOf(java.net.InetAddress.getByName(server.hostName)) }).build()
            val tv = BraviaTv("bravia.local:${server.port}", "1234", client)
            assertEquals("Turning the TV on.", tv.run("on"))
            val r1 = server.takeRequest()
            assertEquals("/sony/system", r1.path); assertEquals("1234", r1.getHeader("X-Auth-PSK"))
            assertTrue(r1.body.readUtf8().contains("\"setPowerStatus\""))
            assertEquals("Opening Netflix on the TV.", tv.run("open_app", "netflix"))
            server.takeRequest(); assertTrue(server.takeRequest().body.readUtf8().contains("com.sony.dtv.nf"))
            assertEquals("Going to the TV's home screen.", tv.run("home"))
            server.takeRequest(); val ircc = server.takeRequest()
            assertEquals("/sony/IRCC", ircc.path); assertTrue(ircc.body.readUtf8().contains("CODEHOME"))
            assertTrue(tv.run("off").contains("didn't accept the code"))
        }
    }

    @Test fun braviaNeedsAddressAndCode() = runBlocking {
        assertTrue(BraviaTv("", "1").run("on").contains("address isn't set"))
        assertTrue(BraviaTv("8.8.8.8", "1").run("on").contains("address isn't set"))
        assertTrue(BraviaTv("192.168.1.9", "").run("on").contains("code isn't set"))
    }

    @Test fun pcLinkSendsOnlyKnownCommandsWithItsCode() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"say":"Locked your computer."}"""))
            server.enqueue(MockResponse().setResponseCode(401).setBody("""{"say":"no"}"""))
            val client = okhttp3.OkHttpClient.Builder().dns(object : okhttp3.Dns { override fun lookup(hostname: String) = listOf(java.net.InetAddress.getByName(server.hostName)) }).build()
            val pc = PcLink("desk.local:${server.port}", "482913", client)
            assertEquals("Locked your computer.", pc.run("lock"))
            val r = server.takeRequest()
            assertEquals("/jarvis", r.path); assertEquals("482913", r.getHeader("X-Jarvis-Code"))
            assertTrue(r.body.readUtf8().contains("\"action\":\"lock\""))
            assertTrue(pc.run("volume up").contains("didn't accept the code"))
            assertTrue(pc.run("format_disk").contains("can't do"))
            assertEquals(2, server.requestCount)
        }
    }
}
