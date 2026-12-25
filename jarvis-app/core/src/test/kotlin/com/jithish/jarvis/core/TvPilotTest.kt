package com.jithish.jarvis.core

import kotlinx.coroutines.runBlocking
import java.net.ServerSocket
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TvPilotTest {
    /** A TV that lives at [at], and a phone that knows it. */
    private class Room(var at: String? = "10.0.0.5", var on: Boolean = true, var spot: TvSpot = TvSpot("10.0.0.5", "BRAVIA 4K", simpleIp = true, googlePin = "ab", mac = "001122AABBCC")) : TvHome {
        var paired = true; var wifi: String? = null; var stuck = false; var wakes = 0; var wakesTo: String? = null
        var level = 20; var sipOn = true; var others = listOf<TvFound>()
        val did = mutableListOf<String>()
        override fun spot() = spot
        override suspend fun save(spot: TvSpot) { this.spot = spot }
        override fun network() = wifi
        override suspend fun search() = listOfNotNull(at?.let { TvFound(it, "BRAVIA 4K, Sony", true, true) }) + others
        override suspend fun pause(ms: Long) {}
        private val gone = TvDone.NoAnswer("I couldn't reach the TV at ${spot.host}. Is it on, and is the phone on the same Wi-Fi?")
        override fun simpleIp(spot: TvSpot) = object : TvEyes {
            fun here() = spot.host == at && sipOn
            override suspend fun looksOn() = if (here()) on else null
            override suspend fun level() = if (here()) level else null
            override suspend fun card() = if (here()) "001122AABBCC" else null
            override suspend fun act(action: String, value: String): TvDone { if (!here()) return gone; did += "sip $action $value".trim(); if (action in TvPilot.googleOnly) return TvDone.Cant("Opening apps needs the Google TV link."); if (!stuck) { if (action == "on") on = true; if (action == "off") on = false }; return TvDone.Ok("Done $action.") }
        }
        override fun google(spot: TvSpot, typing: Boolean): TvWay? = if (spot.googlePin.isBlank()) null else TvWay { a, v -> if (spot.host != at) gone else if (!paired) TvDone.NotPaired("The TV has forgotten this phone.") else { did += "gtv $a $v".trim(); if (a == "off") { on = false }; TvDone.Ok("Opening $v on the TV.") } }
        override suspend fun googleState(spot: TvSpot) = if (spot.googlePin.isBlank()) null else if (spot.host != at) GoogleTvRemote.State.NoAnswer else if (paired) GoogleTvRemote.State.Ready else GoogleTvRemote.State.NotPaired
        override fun rest(spot: TvSpot): TvWay? = null
        override fun cast(spot: TvSpot) = TvWay { _, _ -> TvDone.Cant("no") }
        override suspend fun wake(spot: TvSpot) { wakes++; wakesTo?.let { at = it } }
    }

    @Test fun eachOrderTakesItsBestWay() = runBlocking {
        val room = Room(); val p = TvPilot(room)
        assertTrue(p.run(TvOrder("volume", "up")).ok); assertTrue(p.run(TvOrder("open_app", "youtube")).ok); assertTrue(p.run(TvOrder("pause")).ok); assertTrue(p.run(TvOrder("turn off")).ok)
        assertEquals(listOf("sip volume up", "gtv open_app youtube", "gtv pause", "sip off"), room.did)
        assertFalse(room.on); assertEquals("off", p.last?.action)
    }

    @Test fun aNewAddressIsFoundAndKept() = runBlocking {
        val room = Room(at = "10.0.0.77"); val r = TvPilot(room).run(TvOrder("mute"))
        assertTrue(r.ok, r.say); assertEquals("10.0.0.77", room.spot.address); assertEquals(listOf("sip mute"), room.did)
    }

    @Test fun anotherTvInTheHouseIsNotMistakenForIt() {
        val was = TvSpot("10.0.0.5", "Living room BRAVIA")
        val bed = TvFound("10.0.0.8", "Bedroom TV", false, true); val hall = TvFound("10.0.0.9", "Living room BRAVIA, Sony", true, true)
        assertEquals(hall, TvPilot.same(was, listOf(bed, hall)))
        assertNull(TvPilot.same(was.copy(name = ""), listOf(bed, bed.copy(host = "10.0.0.10"))))
        assertNull(TvPilot.same(was, listOf(TvFound("10.0.0.20", "Printer", false, false))))
    }

    @Test fun anAppOnATvInStandbyTurnsItOnFirst() = runBlocking {
        val room = Room(on = false); val r = TvPilot(room).run(TvOrder("youtube"))
        assertTrue(r.ok); assertEquals(listOf("sip on", "gtv open_app youtube"), room.did)
    }

    @Test fun aSleepingTvIsWoken() = runBlocking {
        val room = Room(at = null, on = false).apply { wakesTo = "10.0.0.5" }; val r = TvPilot(room).run(TvOrder("on"))
        assertTrue(r.ok, r.say); assertTrue(room.on); assertTrue(room.wakes >= 1)
        val dead = Room(at = null); val no = TvPilot(dead).run(TvOrder("on"))
        assertFalse(no.ok); assertTrue("Remote start" in no.say); assertEquals(TvNeed.TURN_ON, no.need)
        assertTrue(TvPilot(dead).run(TvOrder("off")).say.contains("off already"))
        assertFalse(TvPilot(dead).run(TvOrder("volume", "up")).say.contains("afraid"))
    }

    @Test fun aTvThatStaysOnIsNotCalledOff() = runBlocking {
        val room = Room().apply { stuck = true }; assertTrue(TvPilot(room).run(TvOrder("off")).ok) // the second way did it
        assertEquals(listOf("sip off", "gtv off"), room.did)
        val worse = Room().apply { stuck = true; paired = false }; val r = TvPilot(worse).run(TvOrder("off")); assertFalse(r.ok); assertTrue("stayed on" in r.say)
    }

    @Test fun missingPairingIsNamedAndTheRestStillWorks() = runBlocking {
        val room = Room().apply { spot = spot.copy(googlePin = "") }; val p = TvPilot(room)
        val r = p.run(TvOrder("open_app", "netflix")); assertFalse(r.ok); assertEquals(TvNeed.PAIR, r.need); assertTrue("code" in r.say)
        assertTrue(p.run(TvOrder("volume", "12")).ok); assertTrue(p.run(TvOrder("pause")).ok)
        room.spot = room.spot.copy(googlePin = "ab"); room.paired = false
        assertEquals(TvNeed.PAIR, p.run(TvOrder("find", "songs|youtube")).need)
        assertTrue(p.run(TvOrder("home")).ok) // Simple IP takes over
        assertEquals(TvNeed.SETUP, TvPilot(Room(spot = TvSpot())).run(TvOrder("on")).need)
        assertEquals("Turn Wi-Fi on.", TvPilot(Room().apply { wifi = "Turn Wi-Fi on." }).run(TvOrder("on")).say)
    }

    @Test fun theTestSaysWhatIsWrongAndFixesWhatItCan() = runBlocking {
        val good = TvPilot(Room()).check(); assertTrue(good.none { it.how == TvCheck.How.BAD }, "$good"); assertEquals("Everything between us and the TV works.", TvCheck.sum(good)); assertEquals(6, good.size)
        val room = Room(at = "10.0.0.30").apply { spot = spot.copy(simpleIp = false, mac = "") }
        val fixed = TvPilot(room).check(); assertEquals(TvCheck.How.FIXED, fixed[1].how); assertTrue(room.spot.simpleIp); assertEquals("001122AABBCC", room.spot.mac); assertTrue("new address" in TvCheck.sum(fixed))
        val unpaired = TvPilot(Room().apply { paired = false }).check(); assertTrue(unpaired.any { it.fix == TvNeed.PAIR }); assertTrue(TvCheck.sum(unpaired).startsWith("Power, volume and inputs work."))
        val none = TvPilot(Room(at = null)).check(); assertEquals(TvNeed.TURN_ON, none.last().fix)
        val sipOff = TvPilot(Room().apply { sipOn = false }).check(); assertTrue(sipOff.any { "Simple IP control" in it.line && it.how == TvCheck.How.WEAK })
    }

    @Test fun compoundOrdersStopAtTheFirstThatFails() = runBlocking {
        val room = Room(); val r = TvPilot(room).run(TvWords.parse("turn on the TV and open YouTube")!!); assertTrue(r.ok); assertEquals(2, room.did.size)
        val no = Room().apply { spot = spot.copy(googlePin = "") }; assertFalse(TvPilot(no).run(listOf(TvOrder("open_app", "youtube"), TvOrder("mute"))).ok); assertFalse("sip mute" in no.did)
    }

    @Test fun theModelsManyWordsMeanOneThing() {
        fun t(a: String, v: String = "") = TvPilot.tidy(TvOrder(a, v))
        assertEquals(TvOrder("volume", "up"), t("volume_up")); assertEquals(TvOrder("volume", "+5"), t("Volume Up", "5")); assertEquals(TvOrder("input", "hdmi 2"), t("hdmi2")); assertEquals(TvOrder("watch", "cooking|youtube"), t("youtube", "cooking")); assertEquals(TvOrder("on"), t("turn on")); assertEquals(TvOrder("open_app", "Hotstar"), t("launch app", "Hotstar"))
    }

    @Test fun wakingAndKnocking() = runBlocking {
        val p = WakeUp.packet("00:11:22:AA:BB:CC")!!; assertEquals(102, p.size); assertContentEquals(ByteArray(6) { -1 }, p.copyOf(6)); assertEquals(0xCC.toByte(), p.last()); assertNull(WakeUp.packet("nope"))
        ServerSocket(0).use { s -> assertEquals(mapOf("127.0.0.1" to setOf(s.localPort)), TvSweep.find(listOf("127.0.0.1"), listOf(s.localPort, 1))) }
        assertEquals(253, TvSweep.around("192.168.1.7").size); assertTrue(TvSweep.around("8.8.8.8").isEmpty())
    }
}
