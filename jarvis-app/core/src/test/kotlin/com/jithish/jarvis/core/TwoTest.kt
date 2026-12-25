package com.jithish.jarvis.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import java.math.BigDecimal
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 2.0.0: the 3D studio, missions, brain switching, routines, documents and the kept conversation. */
class TwoTest {
    private fun img(w: Int, h: Int, f: (Int, Int) -> Int) = ColorImage(w, h, IntArray(w * h) { f(it % w, it / w) })
    private val white = 0xFFFFFFFF.toInt()

    // ---------- 3D studio ----------

    @Test fun planBecomesRoomsAndWalls() {
        val plan = Studio.samplePlan()
        assertEquals(StudioKind.PLAN, Studio.guess(plan))
        val m = assertIs<StudioResult.Ok>(Studio.build(plan, StudioKind.PLAN)).mesh
        assertTrue(m.rooms >= 3, "rooms ${m.rooms}")
        assertTrue(m.triangles in 200..6000)
        for (i in 0 until m.corners) assertTrue(abs(m.xyz[i * 3]) < 1.1f && abs(m.xyz[i * 3 + 2]) < 1.1f)
        val twice = assertIs<StudioResult.Ok>(Studio.build(plan, StudioKind.PLAN, StudioLook(floors = 2))).mesh
        assertEquals(m.triangles * 2, twice.triangles)
        val tall = assertIs<StudioResult.Ok>(Studio.build(plan, StudioKind.PLAN, StudioLook(walls = 2f))).mesh
        fun high(q: Mesh3) = (0 until q.corners).maxOf { q.xyz[it * 3 + 1] } - (0 until q.corners).minOf { q.xyz[it * 3 + 1] }
        assertTrue(high(tall) > high(m) * 1.8f)
        // Walking starts inside a room, not in a wall.
        val s = m.plan!!.start(); assertTrue(!m.plan!!.solid(s[0], s[1]))
    }

    @Test fun shadedPlanOnDarkTableStillReads() {
        val p = Studio.samplePlan()
        val shot = img(420, 320) { x, y ->
            val inside = x in 60 until 360 && y in 50 until 270
            val c = if (inside) p.at(x - 60, y - 50) else 0xFF3A2A20.toInt()
            Studio.shade(c, 0.85f - 0.4f * x / 420f)
        }
        assertEquals(StudioKind.PLAN, Studio.guess(shot))
        assertTrue(assertIs<StudioResult.Ok>(Studio.build(shot, StudioKind.PLAN)).mesh.rooms >= 2)
    }

    @Test fun logoIsCutOutAndPhotoStands() {
        val logo = img(200, 200) { x, y -> val d = (x - 100) * (x - 100) + (y - 100) * (y - 100); if (d in 2500..6400) 0xFF109060.toInt() else white }
        assertEquals(StudioKind.SHAPE, Studio.guess(logo))
        val m = assertIs<StudioResult.Ok>(Studio.build(logo, StudioKind.SHAPE)).mesh
        assertTrue(m.closed && m.triangles > 200)
        val photo = img(160, 120) { x, y -> val n = (x * 7919 + y * 104729) % 23; val v = (60 + x + n).coerceAtMost(255); (0xFF shl 24) or (v shl 16) or ((v * 2 / 3) shl 8) or (200 - y) }
        assertEquals(StudioKind.PHOTO, Studio.guess(photo))
        val near = DepthMap.from(FloatArray(64 * 64) { if (it % 64 in 20..40 && it / 64 > 20) 9f else 1f }, 64, 64)
        val pm = assertIs<StudioResult.Ok>(Studio.build(photo, StudioKind.PHOTO, depth = near)).mesh
        val z = (0 until pm.corners).map { pm.xyz[it * 3 + 2] }
        assertTrue(z.max() - z.min() > 0.5f)
        assertTrue(pm.corners < MeshBuilder.MOST)
    }

    @Test fun everyDeadEndHasAReason() {
        val blank = img(100, 100) { _, _ -> white }
        for (k in StudioKind.entries) assertTrue(assertIs<StudioResult.No>(Studio.build(blank, k)).why.length > 20)
        for (s in listOf(1 to 1, 3 to 200, 200 to 3, 17 to 17)) for (k in StudioKind.entries) { val p = img(s.first, s.second) { x, y -> if ((x + y) % 2 == 0) white else 0xFF000000.toInt() }; Studio.guess(p); Studio.build(p, k) }
    }

    @Test fun cameraDrawsNearestLast() {
        val m = assertIs<StudioResult.Ok>(Studio.build(Studio.samplePlan(), StudioKind.PLAN)).mesh; val cam = MeshCamera(m)
        cam.aim(StudioView(), 800f, 1200f)
        assertTrue(cam.count > 100 && cam.count % 3 == 0)
        for (i in 0 until m.corners) assertTrue(cam.xy[i * 2] in -200f..1000f && cam.xy[i * 2 + 1] in 0f..1200f)
        val s = m.plan!!.start(); cam.aim(StudioView(walking = true, pitch = 0f, x = s[0], z = s[1], look = s[2]), 800f, 1200f)
        assertTrue(cam.count > 20)
    }

    @Test fun savedFileIsWholeAndReadable() {
        val m = assertIs<StudioResult.Ok>(Studio.build(Studio.samplePlan(), StudioKind.PLAN)).mesh
        val b = java.nio.ByteBuffer.wrap(MeshFile.glb(m, "My \"floor\"", ByteArray(33) { 7 }, "image/png", 220, 8, 300)).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x46546C67, b.getInt(0)); assertEquals(b.capacity(), b.getInt(8))
        val json = String(b.array(), 20, b.getInt(12)); JarvisJson.parseToJsonElement(json.trim()); assertTrue(json.contains("My  floor"))
        assertEquals(m.corners, MeshFile.obj(m).lines().count { it.startsWith("v ") })
    }

    @Test fun manyWaysToAskForThreeD() {
        fun kind(s: String) = assertIs<StudioCommand.Make>(assertNotNull(StudioCommand.parse(s, false), s), s).kind
        for (s in listOf("make my floor 3D", "Make my floor as 3d", "Jarvis, convert this floor plan to 3-D", "design my house in 3D", "create a 3D model of my house", "turn my room into three d", "என் வீட்டை 3D ஆக்கு", "make my floor a hologram")) assertEquals(StudioKind.PLAN, kind(s), s)
        for (s in listOf("turn this photo into 3D", "picture to 3D", "2d into 3d", "make this 3D", "convert picture to 3d design", "photo va 3d pannu", "இந்த படத்தை 3D ஆக்கு", "I want a 3d of this picture", "generate 3D from an image")) assertNull(kind(s), s)
        assertEquals(StudioKind.SHAPE, kind("make my logo 3D"))
        assertIs<StudioCommand.Open>(StudioCommand.parse("open the 3D studio", false))
        for (s in listOf("what's the weather", "call Ravi", "make a call to the office", "remind me to print the floor plan", "open photos", "show me the news", "play 3 songs")) assertNull(StudioCommand.parse(s, false), s)
    }

    @Test fun changesByTalking() {
        fun after(s: String, l: StudioLook = StudioLook()) = assertIs<StudioCommand.Change>(assertNotNull(StudioCommand.parse(s, true), s)).look(l)
        assertTrue(after("make the walls higher").walls > 1f); assertTrue(after("lower the walls").walls < 1f)
        assertEquals(2, after("add another floor").floors); assertEquals(1, after("remove a floor", StudioLook(floors = 2)).floors)
        assertEquals(0xFF4F8DF0.toInt(), after("paint it blue").paint); assertTrue(after("make it deeper").depth > 1f)
        assertEquals(StudioCommand.Walk(true), StudioCommand.parse("walk inside", true)); assertEquals(StudioCommand.Walk(false), StudioCommand.parse("come back outside", true))
        assertEquals(StudioCommand.Save, StudioCommand.parse("save it as a file", true)); assertNull(StudioCommand.parse("make the walls higher", false))
        assertNull(StudioCommand.parse("what time is it", true)); assertEquals(StudioCommand.Apart(true), StudioCommand.parse("take it apart", true)); assertEquals(StudioCommand.Hologram(true), StudioCommand.parse("show it as a hologram", true))
    }

    // ---------- the engine ----------

    private fun route(n: String) = Route("p$n", n, "https://$n", "k", n)

    @Test fun ownComputerGetsLonger() = runTest {
        val mine = route("mine").copy(baseUrl = "http://192.168.1.20:8000/v1"); val cloud = route("cloud"); var asked = false
        val brain = Brain({ r, _, _ -> if (r == cloud) asked = true else delay(9_000); TransportResult.Ok(r.providerId, emptyList(), "stop") }, { listOf(mine, cloud) }) { currentMs() }
        assertTrue(brain.complete(listOf(Msg.user("hi")), emptyList(), {}) is BrainResult.Ok); assertTrue(!asked)
    }

    @Test fun slowBrainIsOvertaken() = runTest {
        val slow = route("slow"); val fast = route("fast"); val said = StringBuilder(); var cancelled = false
        val brain = Brain({ r, _, onText -> if (r == slow) { try { delay(20_000) } catch (e: kotlinx.coroutines.CancellationException) { cancelled = true; throw e }; TransportResult.Ok("late", emptyList(), "stop") } else { delay(300); onText("Hel"); delay(100); onText("lo"); TransportResult.Ok("Hello", emptyList(), "stop") } }, { listOf(slow, fast) }) { testTimeSource.markNow().let { currentMs() } }
        val r = assertIs<BrainResult.Ok>(brain.complete(listOf(Msg.user("hi")), emptyList(), { said.append(it) }))
        assertEquals("fast", r.route.label); assertEquals("Hello", said.toString()); assertTrue(cancelled)
        assertTrue(testScheduler.currentTime < 4000, "took ${testScheduler.currentTime}")
        // The slow one isn't asked first again straight away.
        assertTrue(brain.status().first { it.first == slow }.second.startsWith("resting"))
    }
    private fun kotlinx.coroutines.test.TestScope.currentMs() = testScheduler.currentTime

    @Test fun quickBrainIsAskedAlone() = runTest {
        var asked = 0
        val brain = Brain({ _, _, onText -> asked++; delay(1500); onText("Yes"); delay(9000); TransportResult.Ok("Yes", emptyList(), "stop") }, { listOf(route("a"), route("b")) })
        assertEquals("a", assertIs<BrainResult.Ok>(brain.complete(listOf(Msg.user("hi")), emptyList(), {})).route.label); assertEquals(1, asked)
    }

    @Test fun bothFailingSaysSo() = runTest {
        val brain = Brain({ r, _, _ -> if (r.label == "a") delay(5000); TransportResult.Fail(500, "x") }, { listOf(route("a"), route("b")) }) { 0L }
        assertEquals(2, assertIs<BrainResult.AllBusy>(brain.complete(listOf(Msg.user("hi")), emptyList(), {})).reasons.size)
    }

    @Test fun missionPlansWorksAndChecks() = runTest {
        val ran = mutableListOf<String>(); var plans = 0; var checks = 0
        val brain = Brain({ _, body, _ ->
            val s = body.toString()
            when {
                s.contains("You plan jobs") -> { plans++; TransportResult.Ok("[\"Look up prices\", \"Write the PDF\"]", emptyList(), "stop") }
                s.contains("You check a finished job") -> { checks++; TransportResult.Ok(if (checks == 1) "{\"report\":\"Almost.\",\"missing\":[\"Set a reminder\"]}" else "{\"report\":\"The PDF is ready and I'll remind you.\",\"missing\":[]}", emptyList(), "stop") }
                s.contains("Part 1:") && !s.contains("tool_call_id") -> TransportResult.Ok("", listOf(ToolCall("1", Tools.WEB_LOOKUP, "{\"question\":\"prices\"}")), "tool_calls")
                s.contains("Part 1:") -> TransportResult.Ok("Prices run from 5 to 9.", emptyList(), "stop")
                s.contains("Part 2:") -> { assertTrue(s.contains("Prices run from 5 to 9")); TransportResult.Ok("FAILED: no room on the phone.", emptyList(), "stop") }
                else -> TransportResult.Ok("Reminder set.", emptyList(), "stop")
            }
        }, { listOf(route("a")) })
        val seen = mutableListOf<Mission>()
        val m = MissionRunner(brain, { c -> ran += c.name; "5 to 9" }, { Tools.specs(false) }, { "You are JARVIS." }).run("Compare prices, make a PDF and remind me", 1) { seen += it }
        assertEquals(MissionStage.Done, m.stage); assertEquals(listOf(StepState.Done, StepState.Failed, StepState.Done), m.steps.map { it.state })
        assertEquals("no room on the phone.", m.steps[1].note); assertEquals("The PDF is ready and I'll remind you.", m.report); assertEquals(listOf(Tools.WEB_LOOKUP), ran)
        assertTrue(seen.map { it.progress }.zipWithNext().count { (a, b) -> b < a - 0.35f } == 0)
        val back = MissionRunner.fromJson(MissionRunner.toJson(listOf(m, seen.first { it.stage == MissionStage.Working }))); assertEquals(m, back[0]); assertEquals(MissionStage.Working, back[1].stage)
        assertEquals("find a car and write a letter", MissionRunner.asked("Start a mission to find a car and write a letter")); assertEquals("plan my trip", MissionRunner.asked("Mission: plan my trip")); assertNull(MissionRunner.asked("what's my mission in life"))
        val none = MissionRunner(Brain({ _, _, _ -> error("") }, { emptyList() }), { "" }, { emptyList() }, { "" }).run("x y z", 2) {}
        assertEquals(MissionStage.Failed, none.stage); assertTrue(none.report.contains("key"))
    }

    @Test fun lookupsRunTogether() = runTest {
        var turn = 0
        val j = Jarvis(Brain({ _, _, _ -> if (turn++ == 0) TransportResult.Ok("", listOf(ToolCall("1", Tools.WEATHER, "{}"), ToolCall("2", Tools.CALENDAR, "{}")), "tool_calls") else TransportResult.Ok("Rain, and one meeting.", emptyList(), "stop") }, { listOf(route("a")) }),
            { delay(1000); "ok" }, { MemoryStore() }, { PrivacyFilter() })
        assertEquals("Rain, and one meeting.", j.handle("tell me the things I need for going out", emptyList(), {}).reply); assertTrue(testScheduler.currentTime < 1600, "${testScheduler.currentTime}")
    }

    @Test fun conversationComesBack() {
        var l = Talk.add(emptyList(), "hello", "Good evening, sir.", null, 1000); l = Talk.add(l, "who am I", "Jithish.", "Groq", 2000)
        val back = Talk.fromJson(Talk.toJson(l), 5000); assertEquals(l, back); assertEquals(listOf("user", "assistant", "user", "assistant"), Talk.history(back).map { it.role })
        assertTrue(Talk.fromJson(Talk.toJson(l), 9 * 86_400_000L).isEmpty()); assertTrue(Talk.fromJson("junk", 0).isEmpty())
    }

    // ---------- routines and documents ----------

    @Test fun routinesFromWords() {
        fun r(s: String) = assertNotNull(DailyRoutines.parse(s, 7), s)
        r("every morning at 8, tell me the weather and my day").let { assertEquals(listOf(8, 0), listOf(it.hour, it.minute)); assertTrue(it.days.isEmpty()); assertEquals("Tell me the weather and my day", it.ask) }
        r("Jarvis, every day at 7:30 pm remind me to walk").let { assertEquals(19, it.hour); assertEquals(30, it.minute) }
        r("every evening at 6 read my messages").let { assertEquals(18, it.hour) }
        r("on weekdays at 9 am tell me my calendar").let { assertEquals(setOf(1, 2, 3, 4, 5), it.days); assertEquals("Weekdays", it.when_) }
        r("every monday and friday at 10 am give me the news").let { assertEquals(setOf(1, 5), it.days); assertEquals("Give me the news", it.ask) }
        r("at 6 am every day play some music").let { assertEquals("Play some music", it.ask) }
        for (s in listOf("tell me the weather every time", "what do I do every day", "at 8 call Ravi", "every day")) assertNull(DailyRoutines.parse(s, 1), s)
        val z = ZoneId.of("Asia/Kolkata"); val wed = ZonedDateTime.of(2026, 12, 23, 20, 0, 0, 0, z)
        assertEquals("2026-12-24T08:00", r("every day at 8 am say hello").next(wed).toLocalDateTime().toString())
        assertEquals("2026-12-25T10:00", r("every monday and friday at 10 am give me the news").next(wed).toLocalDateTime().toString())
        val list = listOf(r("on weekdays at 9 am tell me my calendar")); assertEquals(list, DailyRoutines.fromJson(DailyRoutines.toJson(list)))
    }

    @Test fun quotationSumsAreRight() {
        val p = Paper.of(ToolCall("1", Tools.PDF, """{"title":"Quotation: website / app","kind":"quotation","text":"Dear sir,\n\nThank you.","items":"Website | 1 | 2,999\nApp | 2 | 15000.50\nnonsense","tax_percent":"18%","discount":"1000"}"""), "Me", ZonedDateTime.of(2026, 12, 23, 9, 0, 0, 0, ZoneId.of("Asia/Kolkata")))
        assertEquals(BigDecimal("33000.00"), p.subtotal); assertEquals(BigDecimal("5760.00"), p.tax); assertEquals(BigDecimal("37760.00"), p.total)
        assertEquals("₹37,760", p.money(p.total)); assertEquals("₹12,34,567.50", p.money(BigDecimal("1234567.5"))); assertEquals("Quotation website app", p.fileName); assertEquals(2, p.body.size); assertEquals("23 December 2026", p.date)
    }
}
