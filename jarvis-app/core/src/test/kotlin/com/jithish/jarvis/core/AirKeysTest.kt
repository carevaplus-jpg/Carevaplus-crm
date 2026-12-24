package com.jithish.jarvis.core

import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.*

/** A made-up hand in front of a made-up camera: 30 pictures a second, a little shake, and presses as people make them. */
class AirKeysTest {
    private val r = Random(7)
    private fun hand(x: Float, y: Float, gap: Float = 0.9f, droop: Float = -0.95f, size: Float = 0.2f, shake: Float = 0.0022f): AirHand {
        fun n() = (r.nextFloat() - 0.5f) * 2 * shake
        // The knuckle stays; the tip drops with the finger.
        val base = y + 0.95f * size; val tip = base + droop * size
        return AirHand(x + n(), tip + n(), x - gap * size + n(), tip + n(), x + n(), base + n(), x + 0.02f, base + size * 0.9f, size)
    }
    private inner class Rig(val fps: Int = 30) {
        val out = StringBuilder(); var now = 1000L; var x = 0.37f; var y = 0.5f; val late = mutableListOf<Long>(); var began = 0L
        val t = AirTypist(press = { k, _ -> if (began > 0) { late += now - began; began = 0 }; when { k.types -> out.append(k.id); k.id == AirBoard.SPACE -> out.append(' '); k.id == AirBoard.BACK -> if (out.isNotEmpty()) out.setLength(out.length - 1) } })
        fun step(gap: Float = 0.9f, droop: Float = -0.95f) { now += 1000L / fps; t.feed(listOf(hand(x, y, gap, droop)), now) }
        fun go(id: String) {
            val k = t.keys.first { it.id == id }
            repeat(40) { val tx = t.zone.x + k.cx * t.zone.w; val ty = t.zone.y + k.cy * t.zone.h; val dx = tx - x; val dy = ty - y; val far = kotlin.math.hypot(dx, dy); val s = minOf(far, 0.05f); if (far > 0.0005f) { x += dx / far * s; y += dy / far * s }; step(); if (far < 0.004f) { step(); step(); return } }
        }
        fun tap() { began = now; for (d in listOf(-0.80f, -0.55f, -0.42f, -0.40f, -0.62f, -0.85f, -0.95f, -0.95f)) step(droop = d) }
        fun pinch(hold: Int = 2) { began = now; for (g in listOf(0.7f, 0.45f, 0.2f)) step(gap = g); repeat(hold) { step(gap = 0.18f) }; for (g in listOf(0.35f, 0.6f, 0.9f, 0.9f)) step(gap = g) }
    }

    @Test fun typesByTapping() { val g = Rig(); repeat(12) { g.step() }; for (c in "hello world") { g.go(if (c == ' ') "space" else "$c"); g.tap() }; assertEquals("hello world", g.out.toString()) }
    @Test fun typesByPinching() { val g = Rig(); repeat(12) { g.step() }; for (c in "quick zebra") { g.go(if (c == ' ') "space" else "$c"); g.pinch() }; assertEquals("quick zebra", g.out.toString()) }
    @Test fun sameLetterTwice() { val g = Rig(); g.go("l"); g.tap(); g.tap(); g.pinch(); g.pinch(); assertEquals("llll", g.out.toString()) }
    @Test fun isQuick() { val g = Rig(); for (c in "sample") { g.go("$c"); g.tap(); g.go("$c"); g.pinch() }; assertTrue(g.late.max() <= 134, "slowest ${g.late.max()} ms after the finger starts, ${g.late}") }
    @Test fun worksAtSixtyPictures() { val g = Rig(60); g.go("k"); g.began = g.now; for (d in listOf(-0.9f, -0.8f, -0.68f, -0.55f, -0.46f, -0.42f, -0.41f, -0.5f, -0.62f, -0.75f, -0.9f, -0.95f)) g.step(droop = d); assertEquals("k", g.out.toString()); assertTrue(g.late.single() <= 110) }
    @Test fun movingAboutTypesNothing() { val g = Rig(); repeat(200) { i -> g.x = 0.37f + 0.18f * sin(i / 9f); g.y = 0.5f + 0.13f * sin(i / 5f); g.step(gap = 0.8f + 0.15f * sin(i / 7f), droop = -0.95f + 0.09f * sin(i / 6f)) }; assertEquals("", g.out.toString()) }
    @Test fun slowCurlTypesNothing() { val g = Rig(); g.go("g"); for (i in 0..40) g.step(droop = -0.95f + i * 0.012f); assertEquals("", g.out.toString()) }
    @Test fun holdingDeleteKeepsDeleting() { val g = Rig(); for (c in "sun") { g.go("$c"); g.tap() }; g.go("back"); g.pinch(hold = 26); assertEquals("", g.out.toString()) }
    @Test fun aHandAtTheEdgeOfThePictureStillReaches() { val g = Rig(); g.x = 0.12f; g.y = 0.75f; repeat(20) { g.step() }; g.go("p"); g.tap(); assertEquals("p", g.out.toString()) }
    /** A slow or uneven camera: the finger moves in its own time, whenever the pictures come. */
    private fun uneven(text: String, least: Int, most: Int, seed: Int): String {
        val g = Rig(); val q = Random(seed)
        fun step(droop: Float = -0.95f) { g.now += q.nextInt(least, most + 1); g.t.feed(listOf(hand(g.x, g.y, 0.9f, droop)), g.now) }
        fun place(id: String) { val k = g.t.keys.first { it.id == id }; g.x = g.t.zone.x + k.cx * g.t.zone.w; g.y = g.t.zone.y + k.cy * g.t.zone.h }
        repeat(12) { step() }
        for (c in text) {
            val id = if (c == ' ') "space" else "$c"; val x0 = g.x; val y0 = g.y; place(id); val x1 = g.x; val y1 = g.y
            val from = g.now; while (g.now - from < 320) { val p = ((g.now - from + 40) / 260f).coerceIn(0f, 1f); g.x = x0 + (x1 - x0) * p; g.y = y0 + (y1 - y0) * p; step() }
            repeat(3) { place(id); step() }
            val t0 = g.now; while (g.now - t0 < 330) { val t = (g.now - t0 + (least + most) / 2) / 1f; step(-0.95f + 0.55f * (if (t < 110) t / 110 else if (t < 160) 1f else (1f - (t - 160) / 120f).coerceAtLeast(0f))) }
        }
        return g.out.toString()
    }
    @Test fun typesWithASlowCamera() { var bad = 0; val said = mutableListOf<String>(); for (seed in 1..60) { val o = uneven("display size", 28, 95, seed); if (o != "display size") { bad++; said += o } }; for (seed in 1..30) { val o = uneven("display size", 60, 70, seed); if (o != "display size") { bad++; said += "15: $o" } }; assertTrue(bad <= 3, "$bad of 90: $said") }
    @Test fun twoHands() {
        val out = StringBuilder(); val t = AirTypist(press = { k, i -> out.append(k.id).append(i) }); var now = 0L
        fun at(id: String): Pair<Float, Float> { val k = AirBoard.letters.first { it.id == id }; return (t.zone.x + k.cx * t.zone.w) to (t.zone.y + k.cy * t.zone.h) }
        fun both(l: Float = -0.95f, rr: Float = -0.95f, flip: Boolean = false) { now += 33; val a = at("d"); val b = at("k"); val two = listOf(hand(a.first, a.second, droop = l), hand(b.first, b.second, droop = rr)); t.feed(if (flip) two.reversed() else two, now) }
        repeat(12) { both(flip = it % 3 == 1) }; for (d in listOf(-0.80f, -0.55f, -0.42f, -0.40f, -0.62f, -0.85f, -0.95f)) both(l = d, flip = true); for (d in listOf(-0.80f, -0.55f, -0.42f, -0.40f, -0.62f, -0.85f, -0.95f)) both(rr = d)
        assertEquals("d0k1", out.toString())
    }
    @Test fun steadyAndQuick() {
        val s = Steady(); var least = 9f; var most = -9f; for (i in 0..90) { val v = s.feed(0.5f + (r.nextFloat() - 0.5f) * 0.02f, i * 33L); if (i > 20) { least = minOf(least, v); most = maxOf(most, v) } }; assertTrue(most - least < 0.012f, "still hand moves ${most - least}")
        var v = 0f; for (i in 91..97) v = s.feed(0.5f + (i - 90) * 0.06f, i * 33L); assertTrue(0.92f - v < 0.075f, "lags ${0.92f - v}")
    }
    @Test fun keysAllReachable() { for (p in listOf(AirBoard.letters, AirBoard.signs)) for (k in p) assertEquals(k, AirBoard.near(p, k.cx, k.cy)); assertNull(AirBoard.near(AirBoard.letters, 0.5f, 1.4f)); val h = AirBoard.letters.first { it.id == "h" }; assertEquals("h", AirBoard.near(AirBoard.letters, h.x + h.w * 1.1f, h.cy, h)?.id); assertEquals("h", AirBoard.near(AirBoard.letters, h.x + h.w * 1.04f, h.cy, null) { if (it == 'h') 1f else 0f }?.id) }
    @Test fun offersWords() { val w = AirWords(listOf("Kojiba")); assertEquals("Display", w.offer("Dizpay").first()); assertEquals("tomorrow", w.offer("see you tonorow").first()); assertTrue(w.offer("Jithish").isEmpty()); assertTrue("tomorrow" in w.offer("see you tom")); assertEquals("Kojiba", w.offer("the Koj").first()); assertTrue("the" in w.offer("i saw teh")); assertTrue(w.next("than")('k') > 0.9f); assertTrue(w.capital("")); assertTrue(w.capital("Done. ")); assertFalse(w.capital("Done ")); assertTrue(w.offer("Hel").all { it[0] == 'H' }) }
    @Test fun words() { for (t in listOf("open the air keyboard", "Jarvis, air keyboard", "type in the air", "show digital keyboard", "air keyboard open pannu")) assertTrue(AirTalk.opens(t), t); for (t in listOf("close the keyboard", "hide air keyboard", "stop typing")) assertTrue(AirTalk.shuts(t), t); for (t in listOf("buy a keyboard", "what is an air keyboard", "open the air conditioner app")) assertFalse(AirTalk.opens(t), t) }
    @Test fun glides() { val g = Glide(); g.to(0f, 8f); var v = 0f; repeat(8) { v = g.to(1f, 8f) }; assertTrue(v > 0.94f && v <= 1f); assertTrue(abs(g.to(1f, 100f) - 1f) < 0.01f) }
    @Test fun theShowTypes() { val out = StringBuilder(); val t = AirTypist(press = { k, _ -> out.append(if (k.id == AirBoard.SPACE) " " else k.id) }); val show = AirShow(t, "hello sir"); var now = 0L; while (!show.over && now < 60_000) { now += 33; t.feed(listOf(show.next(now)), now) }; assertEquals("hello sir", out.toString()); assertTrue(now < 12_000, "took $now ms") }
    @Test fun findsTheHandModel() {
        val b = java.io.File("../android/app/src/main/assets/senses/gesture_recognizer.task").readBytes(); val r = Bundled.find(b, "hand_landmarker.task")!!
        assertEquals(7819105, r.last - r.first + 1); assertEquals("PK", String(b, r.first, 200).let { it.substring(it.indexOf("PK")).take(2) }); assertNull(Bundled.find(b, "nothing.task")); assertNull(Bundled.find(ByteArray(40), "x"))
    }
}
