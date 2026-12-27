package com.jithish.jarvis.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GestureTest {
    @Test fun heldGestureFiresOnceThenNeedsAChange() {
        val g = GestureDebouncer(holdFrames = 3, cooldownMs = 1000)
        val out = (0 until 10).map { g.feed("Thumb_Up", 0.9f, it * 50L) }
        assertEquals(listOf(null, null, SenseEvent.Yes) + List(7) { null }, out)
        // Drop the hand, show it again after the cooldown: fires again.
        assertNull(g.feed(null, 0f, 2000))
        assertNull(g.feed("Thumb_Up", 0.9f, 2050)); assertNull(g.feed("Thumb_Up", 0.9f, 2100))
        assertEquals(SenseEvent.Yes, g.feed("Thumb_Up", 0.9f, 2150))
    }

    @Test fun weakOrUnknownGuessesAreIgnored() {
        val g = GestureDebouncer(holdFrames = 2)
        repeat(5) { assertNull(g.feed("Open_Palm", 0.3f, it * 50L)) }
        repeat(5) { assertNull(g.feed("Closed_Fist", 0.95f, 500 + it * 50L)) }
        // A flicker between two gestures never builds up.
        val flicker = (0 until 8).map { g.feed(if (it % 2 == 0) "Open_Palm" else "Victory", 0.9f, 1000 + it * 50L) }
        assertTrue(flicker.all { it == null })
        assertEquals(SenseEvent.Stop, GestureDebouncer.eventFor("Open_Palm"))
        assertEquals(SenseEvent.Talk, GestureDebouncer.eventFor("Pointing_Up"))
    }
}

class GazeTest {
    private fun eyes(up: Float = 0f, down: Float = 0f, blink: Float = 0f) = mapOf(
        "eyeLookUpLeft" to up, "eyeLookUpRight" to up, "eyeLookDownLeft" to down, "eyeLookDownRight" to down,
        "eyeBlinkLeft" to blink, "eyeBlinkRight" to blink,
    )

    @Test fun lookingDownScrollsAfterAHoldAndRepeats() {
        val g = GazeTracker(holdMs = 400, repeatMs = 600)
        val events = (0..30).mapNotNull { i -> g.feed(eyes(down = 0.8f), i * 100L)?.let { i * 100L to it } }
        assertEquals(SenseEvent.ScrollDown, events.first().second)
        assertEquals(400L, events.first().first)
        assertEquals(1000L, events[1].first)
        assertNull(g.feed(eyes(), 3200))
        assertNull(g.feed(eyes(up = 0.7f), 3300))
        assertEquals(SenseEvent.ScrollUp, g.feed(eyes(up = 0.7f), 3800))
    }

    @Test fun onlyALongBlinkStartsTalking() {
        val g = GazeTracker()
        // Normal blink: 200 ms.
        assertNull(g.feed(eyes(blink = 0.9f), 0)); assertNull(g.feed(eyes(blink = 0.9f), 200)); assertNull(g.feed(eyes(), 220))
        // Long blink: 1 second.
        var t = 1000L
        while (t <= 2000) { assertNull(g.feed(eyes(blink = 0.9f), t)); t += 100 }
        assertEquals(SenseEvent.Talk, g.feed(eyes(), 2050))
        // Eyes shut for 4 seconds (resting) doesn't count.
        t = 3000
        while (t <= 7000) { g.feed(eyes(blink = 0.9f), t); t += 100 }
        assertNull(g.feed(eyes(), 7050))
        // Losing the face resets everything.
        assertNull(g.feed(null, 8000))
    }
}

class HologramTest {
    @Test fun sphereIsEvenAndOnTheSurface() {
        val pts = Hologram3D.sphere(200)
        assertEquals(200, pts.size)
        pts.forEach { assertTrue(abs(it.x * it.x + it.y * it.y + it.z * it.z - 1f) < 1e-4f) }
        // Roughly half the points are on each side.
        val front = pts.count { it.z > 0 }
        assertTrue(front in 85..115, "front=$front")
    }

    @Test fun rotationKeepsLengthAndProjectionPutsFrontNearer() {
        val p = P3(0.3f, 0.5f, 0.81f)
        val r = Hologram3D.rotate(p, 0.7f, 1.3f, 0.2f)
        assertTrue(abs((r.x * r.x + r.y * r.y + r.z * r.z) - (p.x * p.x + p.y * p.y + p.z * p.z)) < 1e-4f)
        val near = Hologram3D.project(P3(0f, 0f, 1f), 100f)
        val far = Hologram3D.project(P3(0f, 0f, -1f), 100f)
        assertTrue(near.scale > 1f && far.scale < 1f && near.depth == 1f && far.depth == 0f)
        val top = Hologram3D.project(P3(0f, 1f, 0f), 100f)
        assertTrue(top.y < 0f, "up on screen is negative y")
        assertEquals(64, Hologram3D.ring(64).size)
    }
}

class VisionTest {
    @Test fun imageMessagesUseContentParts() {
        val json = Msg("user", "what is this", images = listOf("data:image/jpeg;base64,AAAA")).toJson()
        val parts = json["content"] as JsonArray
        assertEquals("text", (parts[0] as JsonObject)["type"]!!.jsonPrimitive.content)
        assertEquals("image_url", (parts[1] as JsonObject)["type"]!!.jsonPrimitive.content)
        // Plain messages are unchanged.
        assertEquals("hi", Msg.user("hi").toJson()["content"]!!.jsonPrimitive.content)
    }

    @Test fun visionRoutesOnlyUseModelsThatSee() {
        val s = BrainSettings(keys = mapOf("groq" to "k1", "cerebras" to "k2"))
        val v = s.visionRoutes()
        assertEquals(listOf("qwen/qwen3.8-27b", "qwen-3.8-27b"), v.map { it.model })
        assertTrue(BrainSettings(keys = mapOf("nvidia" to "k")).visionRoutes().isEmpty())
        val withOwn = BrainSettings(keys = mapOf("groq" to "k"), customBaseUrl = "https://me.modal.run/v1", customModel = "qwen-vl", customVision = true, customFirst = true)
        assertEquals("custom", withOwn.visionRoutes().first().providerId)
    }

    @Test fun lookCommands() {
        for (s in listOf("What do you see?", "Hey Jarvis, what am I looking at", "look at this", "read this label", "இதைப் பார்")) {
            assertIs<QuickCommands.Quick.Look>(QuickCommands.parse(s), s)
        }
        assertNull(QuickCommands.parse("what do you think about cricket")?.let { it as? QuickCommands.Quick.Look })
    }

    @Test fun seeSendsThePhotoToAVisionModel() = runTest {
        var sentModel = ""
        var sentBody: JsonObject? = null
        val transport = ChatTransport { route, body, onText ->
            sentModel = route.model; sentBody = body
            onText("A cup of filter coffee."); TransportResult.Ok("A cup of filter coffee.", emptyList(), "stop")
        }
        val settings = BrainSettings(keys = mapOf("groq" to "k"))
        val brain = Brain(transport, { settings.routes() })
        val j = Jarvis(brain, { "x" }, { MemoryStore() }, { PrivacyFilter() }, visionRoutes = { settings.visionRoutes() })
        val heard = StringBuilder()
        val turn = j.see("what is this", "data:image/jpeg;base64,AAAA", { heard.append(it) })
        assertEquals("qwen/qwen3.8-27b", sentModel)
        assertEquals("A cup of filter coffee.", turn.reply)
        assertEquals("A cup of filter coffee.", heard.toString())
        assertTrue(sentBody.toString().contains("image_url"))
        // What's kept for later turns has no photo in it.
        assertTrue(turn.newMessages.none { it.images.isNotEmpty() })

        val noKey = Jarvis(Brain(transport, { emptyList() }), { "x" }, { MemoryStore() }, { PrivacyFilter() })
        assertTrue(noKey.see("", "data:x", {}).failed)
    }
}

class OfflineModelsTest {
    @Test fun catalogue() {
        assertTrue(OfflineModels.all.all { it.url.startsWith("https://huggingface.co/Qwen/") && it.url.endsWith(it.file) })
        assertEquals(OfflineModels.SMALL, OfflineModels.byId("qwen2.5-0.5b"))
        val short = OfflineModels.shortSystem("You are JARVIS.\nUse a tool when asked.\nBe kind.")
        assertTrue("tool" !in short.lines().first() && short.contains("offline"))
    }
}
