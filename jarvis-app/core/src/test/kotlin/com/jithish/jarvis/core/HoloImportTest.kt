package com.jithish.jarvis.core

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 1.1.0: pictures to holograms, air gestures and TV self-setup. */
class HoloImportTest {
    /** A white page with a dark rectangle (four walls) and one inner wall. */
    private fun plan(): GrayImage {
        val w = 80; val h = 60
        val v = FloatArray(w * h) { 1f }
        fun dark(x: Int, y: Int) { v[y * w + x] = 0.05f }
        for (x in 5..74) { dark(x, 5); dark(x, 54) }
        for (y in 5..54) { dark(5, y); dark(74, y); dark(40, y) }
        return GrayImage(w, h, v)
    }

    private fun photo(): GrayImage {
        val w = 64; val h = 48
        return GrayImage(w, h, FloatArray(w * h) { i -> ((i % w) / w.toFloat() * 0.6f + (i / w) / h.toFloat() * 0.4f) })
    }

    @Test fun floorPlanBecomesWalls() {
        val img = plan()
        assertTrue(Holo3D.looksLikePlan(img))
        val m = Holo3D.build(img, "auto")
        assertEquals(listOf("WALLS", "FLOOR"), m.parts.map { it.label })
        val walls = m.parts[0].edges
        assertTrue(walls.size in 48..4100, "walls ${walls.size}")
        // Walls stand up: some edges go straight up.
        assertTrue(walls.any { it.a.x == it.b.x && it.a.z == it.b.z && it.b.y > it.a.y })
        for (e in m.parts.flatMap { it.edges }) for (q in listOf(e.a, e.b)) assertTrue(kotlin.math.abs(q.x) <= 1.01f && kotlin.math.abs(q.z) <= 1.01f)
    }

    @Test fun photoBecomesRelief() {
        val img = photo()
        assertTrue(!Holo3D.looksLikePlan(img))
        val m = Holo3D.build(img, "auto", "Sunset")
        assertEquals("Sunset", m.name)
        val ys = m.parts[0].edges.map { it.a.y }
        assertTrue(ys.max() - ys.min() > 0.2f, "relief should have height")
        assertTrue(m.edgeCount < 5000)
    }

    @Test fun importByVoice() {
        assertEquals(WorkshopCommand.Import("plan"), WorkshopCommand.parse("make my floor as 3d", false))
        assertEquals(WorkshopCommand.Import("photo"), WorkshopCommand.parse("turn this photo into a hologram", false))
        assertEquals(WorkshopCommand.Import("auto"), WorkshopCommand.parse("convert it to 3D", true))
        assertEquals(WorkshopCommand.Open, WorkshopCommand.parse("open the workshop", false))
        assertTrue(WorkshopCommand.reply(WorkshopCommand.Import("plan"), Workshop.drone, "sir").contains("floor plan"))
    }

    private fun hand(x: Float, y: Float, pinched: Boolean) =
        HandPose(x, y, if (pinched) x + 0.01f else x + 0.1f, y, x, y + 0.2f, x, y + 0.05f)

    @Test fun airGestures() {
        val air = AirHands()
        assertEquals(listOf<AirMove>(AirMove.Grab), air.feed(listOf(hand(0.5f, 0.5f, true))))
        val turn = air.feed(listOf(hand(0.56f, 0.5f, true)))
        assertIs<AirMove.Turn>(turn.single()); assertTrue((turn.single() as AirMove.Turn).dx > 0.05f)
        assertTrue(air.feed(listOf(hand(0.56f, 0.5f, true))).isEmpty())
        // Two hands pinching and spreading: zoom in.
        air.feed(listOf(hand(0.4f, 0.5f, true), hand(0.6f, 0.5f, true)))
        val z = air.feed(listOf(hand(0.35f, 0.5f, true), hand(0.65f, 0.5f, true)))
        assertTrue((z.single() as AirMove.Zoom).factor > 1.1f)
        // Let go: released after a few frames with no pinch.
        assertTrue(air.feed(listOf(hand(0.5f, 0.5f, false))).isEmpty())
        air.feed(emptyList())
        assertEquals(listOf<AirMove>(AirMove.Release), air.feed(emptyList()))
    }

    @Test fun tvFindsAndPairsItself() = runBlocking {
        val reply = "HTTP/1.1 200 OK\r\nLOCATION: http://192.168.1.40:52323/dmr.xml\r\nSERVER: Linux/4.9 UPnP/1.0 Sony-BDP/2.0\r\nST: urn:schemas-sony-com:service:ScalarWebAPI:1\r\n\r\n"
        val found = TvSetup.parse(reply, "192.168.1.40")!!
        assertTrue(found.sony)
        val other = TvSetup.parse("HTTP/1.1 200 OK\r\nLOCATION: http://192.168.1.9/x.xml\r\nSERVER: Roku\r\n\r\n", "192.168.1.9")!!
        assertEquals("192.168.1.40", TvSetup.pick(listOf(other, found))?.host)
        assertNull(TvSetup.parse("HTTP/1.1 200 OK\r\n\r\n", "x"))
        assertEquals("1234", TvSetup.pinFrom("one two three four"))
        assertEquals("5678", TvSetup.pinFrom("5 6 7 8"))
        assertNull(TvSetup.pinFrom("twelve"))

        val tv = MockWebServer()
        tv.enqueue(MockResponse().setResponseCode(401))
        tv.enqueue(MockResponse().setBody("""{"result":[],"id":8}""").addHeader("Set-Cookie", "auth=abc123; Path=/sony/; Max-Age=1209600"))
        tv.start()
        val host = "${tv.hostName}:${tv.port}"
        assertEquals(TvSetup.Pairing.ShowsPin, TvSetup.pair(host, "JARVIS:1", null))
        assertEquals(TvSetup.Pairing.Paired("cookie:auth=abc123"), TvSetup.pair(host, "JARVIS:1", "1234"))
        tv.takeRequest()
        assertTrue(tv.takeRequest().getHeader("Authorization")!!.startsWith("Basic "))
        tv.shutdown()
    }
}
