package com.jithish.jarvis.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A colour picture as plain numbers (0xAARRGGBB), so the 3D studio can be tested on any computer. */
class ColorImage(val w: Int, val h: Int, val px: IntArray) {
    init { require(px.size == w * h) }
    fun at(x: Int, y: Int) = px[y.coerceIn(0, h - 1) * w + x.coerceIn(0, w - 1)]
    /** Brightness 0 to 1; see-through parts count as white paper. */
    fun light(i: Int): Float {
        val c = px[i]; val a = (c ushr 24) / 255f
        val v = ((c shr 16 and 255) * 0.299f + (c shr 8 and 255) * 0.587f + (c and 255) * 0.114f) / 255f
        return v * a + (1 - a)
    }
}

/** What a picture is turned into. */
enum class StudioKind(val word: String) { PHOTO("photo"), PLAN("floor plan"), SHAPE("logo") }

/** What the owner can change by talking or tapping. */
data class StudioLook(
    val walls: Float = 1f, val floors: Int = 1, val depth: Float = 1f,
    /** 0 means the picture's own or the usual colour. */
    val paint: Int = 0,
)

/**
 * A solid 3D model ready to draw: corners, where each sits on the picture, its colour, and the
 * triangles. [away] is where a corner moves when the model is taken apart.
 */
class Mesh3(
    val kind: StudioKind, val xyz: FloatArray, val uv: FloatArray, val color: IntArray, val away: FloatArray, val tri: IntArray,
    /** One number per triangle: lower ones are drawn first, whatever their distance. */
    val layer: ByteArray,
    /** True when every face has an outside, so faces pointing away can be left out. */
    val closed: Boolean,
    val rooms: Int = 0, val plan: PlanMap? = null,
) {
    val corners get() = xyz.size / 3
    val triangles get() = tri.size / 3
}

/** The walls of a floor plan as a grid, for walking about inside without going through them. */
class PlanMap(val cols: Int, val rows: Int, val wall: BooleanArray, val room: IntArray, val cell: Float, val wallHeight: Float) {
    val halfW get() = cols * cell / 2; val halfD get() = rows * cell / 2
    fun solid(x: Float, z: Float): Boolean {
        val c = ((x + halfW) / cell).toInt(); val r = ((z + halfD) / cell).toInt()
        return x > -halfW && z > -halfD && c in 0 until cols && r in 0 until rows && wall[r * cols + c]
    }
    private fun indoors(x: Float, z: Float): Boolean { val c = ((x + halfW) / cell).toInt(); val r = ((z + halfD) / cell).toInt(); return c in 0 until cols && r in 0 until rows && room[r * cols + c] > 0 }
    /** A good place to start walking, and which way to face: the biggest room's middle, looking down its longest view. */
    fun start(): FloatArray {
        val best = room.filter { it > 0 }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: return floatArrayOf(0f, halfD * 1.4f, 0f)
        val cells = room.indices.filter { room[it] == best }
        val mc = cells.map { it % cols }.average(); val mr = cells.map { it / cols }.average()
        // The nearest cell of that room to its middle, in case the room is L-shaped.
        val i = cells.minByOrNull { val dc = it % cols - mc; val dr = it / cols - mr; dc * dc + dr * dr }!!
        val x = -halfW + (i % cols + 0.5f) * cell; val z = -halfD + (i / cols + 0.5f) * cell
        val look = (0 until 24).map { it * PI.toFloat() / 12 }.maxByOrNull { a -> var d = 0f; while (d < 2.5f && indoors(x + sin(a) * d, z - cos(a) * d)) d += cell / 2; d } ?: 0f
        // A step back from that view, so the room is seen and not only its far wall.
        var back = 0f; while (back < 0.5f && !solid(x - sin(look) * (back + cell * 4), z + cos(look) * (back + cell * 4))) back += cell / 2
        return floatArrayOf(x - sin(look) * back, z + cos(look) * back, look)
    }
}

/** Either a model, or the reason there isn't one, in words the owner can act on. */
sealed class StudioResult {
    data class Ok(val mesh: Mesh3) : StudioResult()
    data class No(val why: String) : StudioResult()
}

/** 2.0.0: turns a picture into a solid 3D model: a photo by its depth, a floor plan by its walls, a logo by its shape. */
object Studio {
    // ---------- which kind ----------

    /** Guesses what the picture is, when the owner didn't say. */
    fun guess(given: ColorImage): StudioKind {
        val img = upright(flatten(given))
        val v = FloatArray(img.px.size) { img.light(it) }
        val light = v.count { it > 0.72f }.toFloat() / v.size
        val ink = ink(img).let { m -> m.count { it }.toFloat() / m.size }
        val colourful = img.px.count { c -> val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255; max(r, max(g, b)) - min(r, min(g, b)) > 60 && (c ushr 24) > 100 }.toFloat() / v.size
        val lines = lineShare(img)
        // A drawing on light paper whose ink is mostly long, thin, straight lines is a floor plan.
        if ((light > 0.45f || paper(img)) && ink in 0.008f..0.40f && colourful < 0.35f && !blobs(img)) {
            if (lines > 0.35f && walls(img)?.let { house(it, lines) } == true) return StudioKind.PLAN
        }
        val m = shapeMask(img) ?: return StudioKind.PHOTO
        val filled = m.count { it }.toFloat() / m.size
        return if (filled in 0.01f..0.75f && flatColours(img)) StudioKind.SHAPE else StudioKind.PHOTO
    }

    /** Walls that hang together around rooms, and not a row of letters. */
    private fun house(p: PlanMap, lines: Float): Boolean {
        val seen = BooleanArray(p.wall.size); val st = IntArray(p.wall.size); var big = 0; var all = 0
        for (s in p.wall.indices) if (p.wall[s] && !seen[s]) { var top = 0; var n = 0; st[top++] = s; seen[s] = true
            while (top > 0) { val i = st[--top]; n++; val c = i % p.cols; val r = i / p.cols
                for (dr in -1..1) for (dc in -1..1) { val x = c + dc; val y = r + dr; if (x in 0 until p.cols && y in 0 until p.rows) { val j = y * p.cols + x; if (p.wall[j] && !seen[j]) { seen[j] = true; st[top++] = j } } } }
            big = max(big, n); all += n }
        val floor = p.room.count { it > 0 }
        return big > all * 0.38f && floor > p.room.size * 0.40f && (lines > 0.55f || floor > p.room.size * 0.55f)
    }

    /** True when much of the ink is solid patches, as in a logo, rather than lines. */
    private fun blobs(img: ColorImage): Boolean {
        val m = ink(img).copyOf(); val solid = shapeMask(img) ?: m; val k = max(3, max(img.w, img.h) / 44)
        val w = img.w; val h = img.h; var n = 0; var thick = 0
        for (y in 0 until h step 2) for (x in 0 until w step 2) if (solid[y * w + x]) { n++
            if (x >= k && y >= k && x < w - k && y < h - k && solid[y * w + x - k] && solid[y * w + x + k] && solid[(y - k) * w + x] && solid[(y + k) * w + x]) thick++ }
        return n > 0 && thick > n * 0.30f
    }

    /** A sheet in poor light: apart from the ink, the brightness changes only slowly across it. */
    private fun paper(img: ColorImage): Boolean {
        val m = ink(img); var same = 0; var n = 0
        for (y in 2 until img.h - 2 step 3) for (x in 2 until img.w - 6 step 3) { val i = y * img.w + x; if (m[i] || m[i + 4]) continue; n++; if (abs(img.light(i) - img.light(i + 4)) < 0.06f) same++ }
        return n > 0 && same > n * 0.93f
    }

    /** Few different colours, as in a logo or drawing rather than a photo. */
    private fun flatColours(img: ColorImage): Boolean {
        val bins = HashMap<Int, Int>()
        for (c in img.px) { val k = (c shr 21 and 7 shl 6) or (c shr 13 and 7 shl 3) or (c shr 5 and 7); bins[k] = (bins[k] ?: 0) + 1 }
        val top = bins.values.sortedDescending().take(6).sum().toFloat() / img.px.size
        // Photos also have grain: neighbours that differ a little nearly everywhere.
        var same = 0; var n = 0
        for (y in 0 until img.h step 2) for (x in 0 until img.w - 1 step 2) { n++; val a = img.at(x, y); val b = img.at(x + 1, y); if (abs((a shr 8 and 255) - (b shr 8 and 255)) + abs((a shr 16 and 255) - (b shr 16 and 255)) < 5) same++ }
        return top > 0.80f && same.toFloat() / n > 0.80f
    }

    fun build(img: ColorImage, kind: StudioKind, look: StudioLook = StudioLook(), depth: DepthMap? = null): StudioResult = when (kind) {
        StudioKind.PLAN -> plan(img, look)
        StudioKind.SHAPE -> shape(img, look)
        StudioKind.PHOTO -> if (empty(img)) StudioResult.No("That picture looks empty to me, one plain colour. Choose another one.") else StudioResult.Ok(photo(img, depth ?: DepthMap.guess(img), look))
    }

    // ---------- photo ----------

    private fun empty(img: ColorImage): Boolean {
        var lo = 2f; var hi = -1f; for (i in img.px.indices step 7) { val v = img.light(i); lo = min(lo, v); hi = max(hi, v) }
        return hi - lo < 0.03f
    }

    /** A photo stood up in 3D: near things come towards you. A dimmer copy behind fills what they hide. */
    fun photo(img: ColorImage, depth: DepthMap, look: StudioLook = StudioLook()): Mesh3 {
        val b = MeshBuilder()
        val aspect = img.h.toFloat() / img.w; val sx = if (aspect > 1) 1f / aspect else 1f; val sy = if (aspect > 1) 1f else aspect
        val cols = if (aspect > 1) (96 / aspect).toInt().coerceAtLeast(24) else 96; val rows = (cols * aspect).toInt().coerceIn(24, 128)
        val pop = 0.85f * look.depth
        backdrop(b, img, depth, max(16, cols / 2), max(16, rows / 2), sx, sy, pop)
        val first = b.corners; val z = FloatArray((cols + 1) * (rows + 1))
        for (r in 0..rows) for (c in 0..cols) {
            val u = c / cols.toFloat(); val v = r / rows.toFloat(); val d = depth.at(u, v); z[r * (cols + 1) + c] = d
            b.corner((u * 2 - 1) * sx, (1 - v * 2) * sy, (d - 0.45f) * pop, u, v, -1, 0f, 0f, (d - 0.3f) * 0.9f)
        }
        for (r in 0 until rows) for (c in 0 until cols) {
            val i = first + r * (cols + 1) + c; val j = r * (cols + 1) + c
            val a = z[j]; val e = z[j + 1]; val f = z[j + cols + 1]; val g = z[j + cols + 2]
            // Where a near thing meets the far background, the sheet is cut instead of stretched.
            if (max(max(a, e), max(f, g)) - min(min(a, e), min(f, g)) > 0.13f) continue
            b.tri(i, i + 1, i + cols + 2, 1); b.tri(i, i + cols + 2, i + cols + 1, 1)
        }
        return b.build(StudioKind.PHOTO, closed = false)
    }

    /** What lies behind the near things, guessed by letting the background's colours flow in under them. */
    private fun backdrop(b: MeshBuilder, img: ColorImage, depth: DepthMap, cols: Int, rows: Int, sx: Float, sy: Float, pop: Float) {
        val w = cols + 1; val h = rows + 1; val n = w * h; val f = FloatArray(n * 4); val known = BooleanArray(n)
        val d = FloatArray(n) { depth.at(it % w / cols.toFloat(), it / w / rows.toFloat()) }; val reach = max(2, cols / 7)
        for (i in 0 until n) {
            val x = i % w; val y = i / w; var low = d[i]
            for (yy in max(0, y - reach)..min(h - 1, y + reach)) for (xx in max(0, x - reach)..min(w - 1, x + reach)) low = min(low, d[yy * w + xx])
            known[i] = d[i] - low < 0.14f
            val px = x * (img.w - 1) / cols; val py = y * (img.h - 1) / rows; var rr = 0; var gg = 0; var bb = 0; var k = 0
            for (yy in -2..2) for (xx in -2..2) { val c = img.at(px + xx * 2, py + yy * 2); rr += c shr 16 and 255; gg += c shr 8 and 255; bb += c and 255; k++ }
            if (known[i]) { f[i * 4] = rr.toFloat() / k; f[i * 4 + 1] = gg.toFloat() / k; f[i * 4 + 2] = bb.toFloat() / k; f[i * 4 + 3] = d[i] }
        }
        // Fill inwards from what is known, a ring at a time.
        var left = known.count { !it }
        while (left > 0 && left < n) { val now = known.copyOf()
            for (i in 0 until n) if (!now[i]) { val x = i % w; val y = i / w; var k = 0; val q = FloatArray(4)
                for (yy in max(0, y - 1)..min(h - 1, y + 1)) for (xx in max(0, x - 1)..min(w - 1, x + 1)) { val j = yy * w + xx; if (now[j]) { k++; for (t in 0..3) q[t] += f[j * 4 + t] } }
                if (k > 0) { for (t in 0..3) f[i * 4 + t] = q[t] / k; known[i] = true; left-- } } }
        val first = b.corners
        for (i in 0 until n) { fun c(t: Int) = (f[i * 4 + t] * 0.82f).toInt().coerceIn(0, 255)
            b.corner((i % w * 2f / cols - 1) * sx, (1 - i / w * 2f / rows) * sy, (f[i * 4 + 3] - 0.45f) * pop - 0.05f, MeshBuilder.PLAIN, MeshBuilder.PLAIN, (0xFF shl 24) or (c(0) shl 16) or (c(1) shl 8) or c(2), 0f, 0f, -0.55f) }
        for (y in 0 until rows) for (x in 0 until cols) { val i = first + y * w + x; b.tri(i, i + 1, i + w + 1, 0); b.tri(i, i + w + 1, i + w, 0) }
    }

    // ---------- floor plan ----------

    /**
     * A phone photo of a sheet of paper, straightened: finds the sheet's four corners and stretches it
     * flat. Gives the picture back untouched when there is no clear sheet in it.
     */
    fun flatten(img: ColorImage): ColorImage {
        val w = 96; val h = (96f * img.h / img.w).toInt().coerceIn(24, 220); val v = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) { var s = 0f; var n = 0; for (yy in y * img.h / h until max(y * img.h / h + 1, (y + 1) * img.h / h) step 2) for (xx in x * img.w / w until max(x * img.w / w + 1, (x + 1) * img.w / w) step 2) { s += img.light(min(yy, img.h - 1) * img.w + min(xx, img.w - 1)); n++ }; v[y * w + x] = s / n }
        // The brightness that best splits light from dark.
        val hist = IntArray(64); for (q in v) hist[(q * 63).toInt()]++
        var best = 0.0; var cut = 0; var n0 = 0; var s0 = 0.0; val all = hist.indices.sumOf { it.toDouble() * hist[it] }
        for (k in 0 until 63) { n0 += hist[k]; s0 += k.toDouble() * hist[k]; val n1 = v.size - n0; if (n0 == 0 || n1 == 0) continue; val d = s0 / n0 - (all - s0) / n1; val q = n0.toDouble() * n1 * d * d; if (q > best) { best = q; cut = k } }
        // The biggest light patch, with the ink on it counted in.
        val on = dilate(BooleanArray(v.size) { v[it] * 63 > cut + 0.5f }, w, h, 1); val seen = IntArray(v.size); val st = IntArray(v.size); var id = 0; var big = 0; var bigId = 0
        for (s in on.indices) if (on[s] && seen[s] == 0) { id++; var top = 0; var n = 0; st[top++] = s; seen[s] = id
            while (top > 0) { val i = st[--top]; n++; val x = i % w; val y = i / w; for (j in intArrayOf(if (x > 0) i - 1 else i, if (x < w - 1) i + 1 else i, if (y > 0) i - w else i, if (y < h - 1) i + w else i)) if (on[j] && seen[j] == 0) { seen[j] = id; st[top++] = j } }
            if (n > big) { big = n; bigId = id } }
        if (big < v.size * 0.15f) return img
        val c = Array(4) { floatArrayOf(0f, 0f, -Float.MAX_VALUE) }; var edge = 0
        for (i in seen.indices) if (seen[i] == bigId) { val x = (i % w).toFloat(); val y = (i / w).toFloat(); if (x == 0f || y == 0f || x == w - 1f || y == h - 1f) edge++
            for ((k, q) in floatArrayOf(-x - y, x - y, x + y, y - x).withIndex()) if (q > c[k][2]) { c[k][0] = x; c[k][1] = y; c[k][2] = q } }
        val area = abs((0..3).sumOf { k -> val a = c[k]; val b = c[(k + 1) % 4]; (a[0] * b[1] - b[0] * a[1]).toDouble() }) / 2
        // Not a sheet lying on something: the light part runs off the picture, or isn't four-sided.
        if (edge > (w + h) * 0.5f || area < v.size * 0.15f || big < area * 0.72f) return img
        val kx = img.w.toFloat() / w; val ky = img.h.toFloat() / h
        // Pull the corners in a little so no table shows round the rim.
        val mx = c.map { it[0] }.average().toFloat(); val my = c.map { it[1] }.average().toFloat()
        val q = Array(4) { k -> floatArrayOf((mx + (c[k][0] + 0.5f - mx) * 0.965f) * kx, (my + (c[k][1] + 0.5f - my) * 0.965f) * ky) }
        fun len(a: FloatArray, b: FloatArray) = sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]))
        var ow = max(len(q[0], q[1]), len(q[3], q[2])); var oh = max(len(q[0], q[3]), len(q[1], q[2])); val fit = max(img.w, img.h) / max(ow, oh); ow *= fit; oh *= fit
        val pw = ow.toInt().coerceAtLeast(16); val ph = oh.toInt().coerceAtLeast(16)
        // The perspective that takes a flat page to those four corners.
        val dx1 = q[1][0] - q[2][0]; val dx2 = q[3][0] - q[2][0]; val dy1 = q[1][1] - q[2][1]; val dy2 = q[3][1] - q[2][1]; val sx = q[0][0] - q[1][0] + q[2][0] - q[3][0]; val sy = q[0][1] - q[1][1] + q[2][1] - q[3][1]
        val den = dx1 * dy2 - dx2 * dy1; if (abs(den) < 1f) return img
        val g = (sx * dy2 - dx2 * sy) / den; val hh = (dx1 * sy - sx * dy1) / den
        val a = q[1][0] - q[0][0] + g * q[1][0]; val b = q[3][0] - q[0][0] + hh * q[3][0]; val d = q[1][1] - q[0][1] + g * q[1][1]; val e = q[3][1] - q[0][1] + hh * q[3][1]
        return ColorImage(pw, ph, IntArray(pw * ph) { i -> val u = (i % pw + 0.5f) / pw; val t = (i / pw + 0.5f) / ph; val z = g * u + hh * t + 1; img.at(((a * u + b * t + q[0][0]) / z).toInt(), ((d * u + e * t + q[0][1]) / z).toInt()) })
    }

    /** White lines on a dark sheet (a blueprint) read as dark lines on a light one. */
    private fun upright(img: ColorImage): ColorImage {
        var s = 0f; for (i in img.px.indices) s += img.light(i); if (s / img.px.size > 0.42f) return img
        val m = shapeMask(img) ?: return img; val n = m.count { it }; if (n > m.size * 0.45f) return img
        return ColorImage(img.w, img.h, IntArray(img.px.size) { i -> val g = ((1 - img.light(i)) * 255).toInt().coerceIn(0, 255); (0xFF shl 24) or (g shl 16) or (g shl 8) or g })
    }

    /** Ink on paper, judged against the paper around it, so a shaded phone photo of a plan still reads. */
    fun ink(img: ColorImage): BooleanArray {
        val w = img.w; val h = img.h; val sum = DoubleArray((w + 1) * (h + 1))
        for (y in 0 until h) { var row = 0.0; for (x in 0 until w) { row += img.light(y * w + x); sum[(y + 1) * (w + 1) + x + 1] = sum[y * (w + 1) + x + 1] + row } }
        val k = max(6, max(w, h) / 9)
        return BooleanArray(w * h) { i ->
            val x = i % w; val y = i / w
            val x0 = max(0, x - k); val x1 = min(w, x + k + 1); val y0 = max(0, y - k); val y1 = min(h, y + k + 1)
            val mean = (sum[y1 * (w + 1) + x1] - sum[y0 * (w + 1) + x1] - sum[y1 * (w + 1) + x0] + sum[y0 * (w + 1) + x0]) / ((x1 - x0) * (y1 - y0))
            val v = img.light(i)
            v < mean * 0.80 - 0.02 || (v < 0.22f && mean < 0.45)
        }
    }

    /** How much of the ink lies in long straight runs, 0 to 1. */
    fun lineShare(img: ColorImage): Float {
        val m = ink(img); val w = img.w; val h = img.h; val need = max(8, max(w, h) / 14); val on = BooleanArray(w * h)
        for (y in 0 until h) { var x = 0; while (x < w) { if (!m[y * w + x]) { x++; continue }; var e = x; while (e + 1 < w && m[y * w + e + 1]) e++; if (e - x + 1 >= need) for (q in x..e) on[y * w + q] = true; x = e + 1 } }
        for (x in 0 until w) { var y = 0; while (y < h) { if (!m[y * w + x]) { y++; continue }; var e = y; while (e + 1 < h && m[(e + 1) * w + x]) e++; if (e - y + 1 >= need) for (q in y..e) on[q * w + x] = true; y = e + 1 } }
        val total = m.count { it }; return if (total == 0) 0f else on.count { it }.toFloat() / total
    }

    /** The plan's walls as a grid, or null when there aren't any to raise. */
    fun walls(img: ColorImage): PlanMap? {
        val w = img.w; val h = img.h; var m = ink(img)
        // Words, arrows and furniture are small separate marks; walls join up across the page.
        val label = IntArray(w * h) { -1 }; val stack = IntArray(w * h); var id = 0; val keep = ArrayList<Boolean>(); val boxes = ArrayList<IntArray>()
        for (s in m.indices) if (m[s] && label[s] < 0) {
            var top = 0; stack[top++] = s; label[s] = id; var x0 = w; var x1 = 0; var y0 = h; var y1 = 0
            while (top > 0) { val i = stack[--top]; val x = i % w; val y = i / w; x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y)
                for (dy in -1..1) for (dx in -1..1) { val nx = x + dx; val ny = y + dy; if (nx in 0 until w && ny in 0 until h) { val j = ny * w + nx; if (m[j] && label[j] < 0) { label[j] = id; stack[top++] = j } } } }
            keep += max(x1 - x0, y1 - y0) >= max(w, h) * 0.13f; boxes += intArrayOf(x0, y0, x1, y1); id++
        }
        // A lone straight line outside the biggest drawing is a measurement, not a wall.
        boxes.maxByOrNull { (it[2] - it[0]).toLong() * (it[3] - it[1]) }?.let { b -> boxes.forEachIndexed { k, q ->
            val slim = min(q[2] - q[0], q[3] - q[1]) < max(w, h) * 0.03f; if (slim && (q[3] < b[1] || q[1] > b[3] || q[2] < b[0] || q[0] > b[2])) keep[k] = false } }
        m = BooleanArray(m.size) { m[it] && keep[label[it]] }
        val all = m.count { it }; if (all < w * h * 0.004f) return null
        // When walls are drawn thick, thin lines (measurements, door swings, furniture) are left out.
        val thick = open(m, w, h, 1); val t = thick.count { it }
        val core = m.indices.count { i -> val x = i % w; val y = i / w; m[i] && x > 0 && y > 0 && x < w - 1 && y < h - 1 && m[i - 1] && m[i + 1] && m[i - w] && m[i + w] }
        if (t > all * 0.45f && core > all * 0.48f) m = thick
        var x0 = w; var x1 = -1; var y0 = h; var y1 = -1
        for (i in m.indices) if (m[i]) { val x = i % w; val y = i / w; x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y) }
        if (x1 - x0 < w * 0.12f || y1 - y0 < h * 0.12f) return null
        val pw = x1 - x0 + 1; val ph = y1 - y0 + 1; val big = max(pw, ph); val scale = min(1f, 92f / big)
        val cols = max(8, (pw * scale).toInt()) + 2; val rows = max(8, (ph * scale).toInt()) + 2
        val g = BooleanArray(cols * rows)
        for (i in m.indices) if (m[i]) { val c = ((i % w - x0) * (cols - 2) / pw) + 1; val r = ((i / w - y0) * (rows - 2) / ph) + 1; g[r * cols + c] = true }
        // Walls have to run somewhere: a page with only scattered marks isn't a plan.
        val longest = longestRun(g, cols, rows); if (longest < max(cols, rows) * 0.18f) return null
        unswing(g, cols, rows)
        // The ground the house covers: places with a wall in at least three of the four directions.
        val arms = IntArray(cols * rows)
        for (r in 0 until rows) { var hit = false; for (c in 0 until cols) { val i = r * cols + c; if (g[i]) hit = true else if (hit) arms[i]++ }; hit = false; for (c in cols - 1 downTo 0) { val i = r * cols + c; if (g[i]) hit = true else if (hit) arms[i]++ } }
        for (c in 0 until cols) { var hit = false; for (r in 0 until rows) { val i = r * cols + c; if (g[i]) hit = true else if (hit) arms[i]++ }; hit = false; for (r in rows - 1 downTo 0) { val i = r * cols + c; if (g[i]) hit = true else if (hit) arms[i]++ } }
        val inside = BooleanArray(cols * rows) { !g[it] && arms[it] >= 3 }
        // Rooms: what is left of that ground with the doorways shut.
        val shut = dilate(g, cols, rows, max(1, max(cols, rows) / 18)); val room = IntArray(cols * rows); val st = IntArray(cols * rows); var n = 0
        fun fill(s: Int, open: (Int) -> Boolean): Int { var top = 0; var size = 0; st[top++] = s; room[s] = n
            while (top > 0) { val i = st[--top]; size++; val c = i % cols; val r = i / cols
                for (j in intArrayOf(if (c > 0) i - 1 else i, if (c < cols - 1) i + 1 else i, if (r > 0) i - cols else i, if (r < rows - 1) i + cols else i)) if (room[j] == 0 && open(j)) { room[j] = n; st[top++] = j } }
            return size }
        for (s in room.indices) if (inside[s] && !shut[s] && room[s] == 0) { n++; if (fill(s) { inside[it] && !shut[it] } < cols * rows * 0.004f) { for (j in room.indices) if (room[j] == n) room[j] = 0; n-- } }
        // Grow the rooms back to their walls, then take in any small room the shut doorways had closed over.
        repeat(max(cols, rows) / 18 + 3) { val was = room.copyOf(); for (i in room.indices) if (was[i] == 0 && inside[i]) { val c = i % cols; val r = i / cols
            val near = max(max(if (c > 0) was[i - 1] else 0, if (c < cols - 1) was[i + 1] else 0), max(if (r > 0) was[i - cols] else 0, if (r < rows - 1) was[i + cols] else 0)); if (near > 0) room[i] = near } }
        for (s in room.indices) if (inside[s] && room[s] == 0) { n++; if (fill(s) { inside[it] } < cols * rows * 0.004f) { for (j in room.indices) if (room[j] == n) room[j] = 0; n-- } }
        return PlanMap(cols, rows, g, room, 2f / max(cols, rows), 0.26f)
    }

    /** Takes out door swings: small curved bits between straight walls. */
    private fun unswing(g: BooleanArray, cols: Int, rows: Int) {
        val need = max(4, max(cols, rows) / 14); val straight = BooleanArray(g.size)
        for (r in 0 until rows) { var c = 0; while (c < cols) { var e = c; while (e < cols && g[r * cols + e]) e++; if (e - c >= need) for (q in c until e) straight[r * cols + q] = true; c = max(e, c + 1) } }
        for (c in 0 until cols) { var r = 0; while (r < rows) { var e = r; while (e < rows && g[e * cols + c]) e++; if (e - r >= need) for (q in r until e) straight[q * cols + c] = true; r = max(e, r + 1) } }
        if (straight.count { it } < g.count { it } * 0.87f) return
        val seen = BooleanArray(g.size); val st = IntArray(g.size)
        for (s in g.indices) if (g[s] && !straight[s] && !seen[s]) { var top = 0; st[top++] = s; seen[s] = true; val part = ArrayList<Int>(); var x0 = cols; var x1 = 0; var y0 = rows; var y1 = 0
            while (top > 0) { val i = st[--top]; part += i; val c = i % cols; val r = i / cols; x0 = min(x0, c); x1 = max(x1, c); y0 = min(y0, r); y1 = max(y1, r)
                for (dr in -1..1) for (dc in -1..1) if (c + dc in 0 until cols && r + dr in 0 until rows) { val j = (r + dr) * cols + c + dc; if (g[j] && !straight[j] && !seen[j]) { seen[j] = true; st[top++] = j } } }
            // A bump lying along a straight wall goes too.
            if (part.size < need * 2) for (i in part) { val c = i % cols; val r = i / cols
                fun st(x: Int, y: Int) = x in 0 until cols && y in 0 until rows && straight[y * cols + x]
                if (st(c, r - 1) != st(c, r + 1) || st(c - 1, r) != st(c + 1, r)) g[i] = false }
            if (min(x1 - x0, y1 - y0) >= 3 && max(x1 - x0, y1 - y0) < max(cols, rows) * 0.17f) for (i in part) g[i] = false }
    }

    private fun longestRun(g: BooleanArray, cols: Int, rows: Int): Int {
        var best = 0
        for (r in 0 until rows) { var n = 0; for (c in 0 until cols) { n = if (g[r * cols + c]) n + 1 else 0; best = max(best, n) } }
        for (c in 0 until cols) { var n = 0; for (r in 0 until rows) { n = if (g[r * cols + c]) n + 1 else 0; best = max(best, n) } }
        return best
    }
    private fun dilate(m: BooleanArray, w: Int, h: Int, k: Int) = BooleanArray(m.size) { i -> val x = i % w; val y = i / w; var on = false
        for (dy in -k..k) { for (dx in -k..k) if (x + dx in 0 until w && y + dy in 0 until h && m[(y + dy) * w + x + dx]) { on = true; break }; if (on) break }; on }
    private fun open(m: BooleanArray, w: Int, h: Int, k: Int): BooleanArray {
        val e = BooleanArray(m.size) { i -> val x = i % w; val y = i / w; var on = m[i]; if (on) for (dy in -k..k) for (dx in -k..k) if (x + dx !in 0 until w || y + dy !in 0 until h || !m[(y + dy) * w + x + dx]) on = false; on }
        val d = dilate(e, w, h, k); return BooleanArray(m.size) { d[it] && m[it] }
    }

    private val floors = longArrayOf(0xFF27506B, 0xFF2D5F55, 0xFF4B4777, 0xFF6A5136, 0xFF5B3F5E, 0xFF35617F, 0xFF4C6540, 0xFF6B4048).map { it.toInt() }

    fun plan(img: ColorImage, look: StudioLook = StudioLook()): StudioResult {
        val p = walls(upright(flatten(img))) ?: walls(upright(img)) ?: return StudioResult.No("I couldn't find walls in that picture. A straight, bright photo of the whole plan works best.")
        return StudioResult.Ok(raise(p, look))
    }

    /** Raises a plan's walls into solid blocks, one storey or several. */
    fun raise(p: PlanMap, look: StudioLook = StudioLook()): Mesh3 {
        val b = MeshBuilder(); val high = (p.wallHeight * look.walls).coerceIn(0.05f, 1.2f); val storeys = look.floors.coerceIn(1, 6)
        val blocks = rects(p.wall, p.cols, p.rows, 7) { true }
        val base = -high * storeys / 2 - 0.02f; val wall = if (look.paint != 0) look.paint else 0xFFDDEBF7.toInt()
        for (s in 0 until storeys) {
            val y0 = base + s * (high + 0.025f); val y1 = y0 + high; val lift = s * 0.42f
            val slab = (s * 2).toByte(); val up = (s * 2 + 1).toByte()
            // Room floors, each with its own colour.
            for (n in 0..p.rooms()) for ((c0, r0, c1, r1) in rects(BooleanArray(p.room.size) { p.room[it] == n && (n > 0) }, p.cols, p.rows, 6) { true }) {
                b.floorQuad(p, c0, r0, c1, r1, y0, floors[(n - 1) % floors.size], lift, slab.toInt())
            }
            for ((c0, r0, c1, r1) in blocks) b.block(p, c0, r0, c1, r1, y0, y1, wall, lift + 0.30f, up.toInt())
        }
        return b.build(StudioKind.PLAN, closed = true, rooms = p.rooms(), plan = PlanMap(p.cols, p.rows, p.wall, p.room, p.cell, high))
    }

    private fun PlanMap.rooms() = room.maxOrNull() ?: 0

    private data class Rect(val c0: Int, val r0: Int, val c1: Int, val r1: Int)

    /** Covers the marked cells with rectangles no longer than [longest] a side, so they sort well when drawn. */
    private fun rects(m: BooleanArray, cols: Int, rows: Int, longest: Int, ok: (Int) -> Boolean): List<Rect> {
        val used = BooleanArray(m.size); val out = ArrayList<Rect>()
        for (r in 0 until rows) for (c in 0 until cols) {
            val i = r * cols + c; if (!m[i] || used[i] || !ok(i)) continue
            var c1 = c; while (c1 + 1 < cols && c1 - c + 1 < longest && m[r * cols + c1 + 1] && !used[r * cols + c1 + 1]) c1++
            var r1 = r; grow@ while (r1 + 1 < rows && r1 - r + 1 < longest) { for (x in c..c1) if (!m[(r1 + 1) * cols + x] || used[(r1 + 1) * cols + x]) break@grow; r1++ }
            for (y in r..r1) for (x in c..c1) used[y * cols + x] = true
            out += Rect(c, r, c1, r1)
        }
        return out
    }

    // ---------- logo or drawing ----------

    /** The parts of the picture that aren't its plain background, or null when it has no plain background. */
    fun shapeMask(img: ColorImage): BooleanArray? {
        val w = img.w; val h = img.h
        val rim = ArrayList<Int>(); for (x in 0 until w) { rim += img.at(x, 0); rim += img.at(x, h - 1) }; for (y in 0 until h) { rim += img.at(0, y); rim += img.at(w - 1, y) }
        val clear = rim.count { (it ushr 24) < 40 } > rim.size * 0.6
        if (clear) return BooleanArray(w * h) { (img.px[it] ushr 24) > 110 }
        fun mid(s: Int) = rim.map { it shr s and 255 }.sorted()[rim.size / 2]
        val r = mid(16); val g = mid(8); val b = mid(0)
        fun far(c: Int) = abs((c shr 16 and 255) - r) + abs((c shr 8 and 255) - g) + abs((c and 255) - b)
        if (rim.count { far(it) < 60 } < rim.size * 0.82) return null
        return BooleanArray(w * h) { far(img.px[it]) > 78 }
    }

    /** The picture to paint a model with. A logo's colours are spread past its edge, so its background never shows as a rim. */
    fun paint(img: ColorImage, kind: StudioKind): ColorImage {
        if (kind != StudioKind.SHAPE) return img
        val m = shapeMask(img) ?: return img; val px = img.px.copyOf(); val w = img.w; val h = img.h
        // The very edge is already mixed with the background, so start one step inside.
        var on = BooleanArray(m.size) { i -> val x = i % w; val y = i / w; m[i] && (x == 0 || m[i - 1]) && (x == w - 1 || m[i + 1]) && (y == 0 || m[i - w]) && (y == h - 1 || m[i + w]) }
        repeat(8) { val was = on.copyOf(); for (i in px.indices) if (!was[i]) { val x = i % w; val y = i / w
            val j = if (x > 0 && was[i - 1]) i - 1 else if (x < w - 1 && was[i + 1]) i + 1 else if (y > 0 && was[i - w]) i - w else if (y < h - 1 && was[i + w]) i + w else continue; px[i] = px[j]; on[i] = true } }
        for (i in px.indices) px[i] = px[i] or (0xFF shl 24)
        return ColorImage(w, h, px)
    }

    /** A logo or drawing cut out and made thick. */
    fun shape(img: ColorImage, look: StudioLook = StudioLook()): StudioResult {
        val m = shapeMask(img) ?: return StudioResult.No("I couldn't tell the logo from its background. A logo on a plain background works best.")
        val n = m.count { it }; if (n < img.px.size * 0.004f) return StudioResult.No("That picture looks empty to me. Choose one with a clear shape on a plain background.")
        val aspect = img.h.toFloat() / img.w; val cols = min(150, img.w); val rows = (cols * aspect).toInt().coerceIn(8, 190)
        val hue = IntArray(cols * rows); val g = BooleanArray(cols * rows)
        for (i in g.indices) {
            val c = i % cols; val r = i / cols; var on = 0; var all = 0; var rr = 0; var gg = 0; var bb = 0
            for (y in r * img.h / rows until max(r * img.h / rows + 1, (r + 1) * img.h / rows)) for (x in c * img.w / cols until max(c * img.w / cols + 1, (c + 1) * img.w / cols)) { all++; if (m[y * img.w + x]) { on++; val q = img.at(x, y); rr += q shr 16 and 255; gg += q shr 8 and 255; bb += q and 255 } }
            g[i] = on * 2 >= all; if (on > 0) hue[i] = (0xFF shl 24) or (rr / on shl 16) or (gg / on shl 8) or (bb / on)
        }
        val b = MeshBuilder(); val sx = if (aspect > 1) 1f / aspect else 1f; val sy = if (aspect > 1) 1f else aspect
        val z1 = 0.13f * look.depth; val z0 = -z1
        fun x(c: Int) = (c * 2f / cols - 1) * sx
        val o = 0.12f / cols
        fun y(r: Int) = (1 - r * 2f / rows) * sy
        val tint = if (look.paint != 0) look.paint else -1
        for ((c0, r0, c1, r1) in rects(g, cols, rows, 6) { true }) {
            val u0 = c0 / cols.toFloat(); val u1 = (c1 + 1) / cols.toFloat(); val v0 = r0 / rows.toFloat(); val v1 = (r1 + 1) / rows.toFloat()
            b.quad(floatArrayOf(x(c0) - o, y(r1 + 1) - o, z1, x(c1 + 1) + o, y(r1 + 1) - o, z1, x(c1 + 1) + o, y(r0) + o, z1, x(c0) - o, y(r0) + o, z1), floatArrayOf(u0, v1, u1, v1, u1, v0, u0, v0), tint, 0f, 0f, 0.35f, 1)
            b.quad(floatArrayOf(x(c1 + 1) + o, y(r1 + 1) - o, z0, x(c0) - o, y(r1 + 1) - o, z0, x(c0) - o, y(r0) + o, z0, x(c1 + 1) + o, y(r0) + o, z0), floatArrayOf(u1, v1, u0, v1, u0, v0, u1, v0), shade(tint, 0.6f), 0f, 0f, -0.35f, 1)
        }
        fun on(c: Int, r: Int) = c in 0 until cols && r in 0 until rows && g[r * cols + c]
        for (r in 0 until rows) for (c in 0 until cols) if (on(c, r)) {
            val here = if (tint != -1) tint else hue[r * cols + c]
            fun side(q: FloatArray, k: Float) = b.quad(q, MeshBuilder.PLAIN4, shade(here, k), 0f, 0f, 0f, 1)
            if (!on(c - 1, r)) side(floatArrayOf(x(c), y(r + 1), z0, x(c), y(r + 1), z1, x(c), y(r), z1, x(c), y(r), z0), 0.55f)
            if (!on(c + 1, r)) side(floatArrayOf(x(c + 1), y(r + 1), z1, x(c + 1), y(r + 1), z0, x(c + 1), y(r), z0, x(c + 1), y(r), z1), 0.62f)
            if (!on(c, r - 1)) side(floatArrayOf(x(c), y(r), z1, x(c + 1), y(r), z1, x(c + 1), y(r), z0, x(c), y(r), z0), 0.80f)
            if (!on(c, r + 1)) side(floatArrayOf(x(c), y(r + 1), z0, x(c + 1), y(r + 1), z0, x(c + 1), y(r + 1), z1, x(c), y(r + 1), z1), 0.42f)
            if (b.corners > MeshBuilder.MOST - 64) return StudioResult.No("That drawing has too much fine detail to make solid. Try a simpler version of it.")
        }
        return StudioResult.Ok(b.build(StudioKind.SHAPE, closed = true))
    }

    fun shade(c: Int, k: Float): Int = (c and (0xFF shl 24)) or (((c shr 16 and 255) * k).toInt().coerceIn(0, 255) shl 16) or (((c shr 8 and 255) * k).toInt().coerceIn(0, 255) shl 8) or ((c and 255) * k).toInt().coerceIn(0, 255)

    /** A small house plan drawn in code, to try the studio without a picture. */
    fun samplePlan(): ColorImage {
        val w = 300; val h = 220; val px = IntArray(w * h) { 0xFFF7F8FA.toInt() }
        fun bar(x0: Int, y0: Int, x1: Int, y1: Int) { for (y in y0..y1) for (x in x0..x1) px[y * w + x] = 0xFF1C2430.toInt() }
        bar(20, 20, 280, 25); bar(20, 195, 130, 200); bar(158, 195, 280, 200); bar(20, 20, 25, 200); bar(275, 20, 280, 200)
        bar(120, 20, 125, 70); bar(120, 95, 125, 118); bar(20, 115, 60, 120); bar(84, 115, 180, 120); bar(204, 115, 280, 120); bar(195, 20, 200, 60); bar(195, 85, 200, 118); bar(190, 120, 195, 150); bar(190, 174, 195, 200)
        return ColorImage(w, h, px)
    }
}

/** How near each part of a photo is: 0 far, 1 near. */
class DepthMap(val w: Int, val h: Int, val v: FloatArray, val real: Boolean) {
    fun at(u: Float, t: Float): Float {
        val x = (u * w - 0.5f).coerceIn(0f, w - 1f); val y = (t * h - 0.5f).coerceIn(0f, h - 1f)
        val x0 = x.toInt(); val y0 = y.toInt(); val x1 = min(w - 1, x0 + 1); val y1 = min(h - 1, y0 + 1); val fx = x - x0; val fy = y - y0
        return (v[y0 * w + x0] * (1 - fx) + v[y0 * w + x1] * fx) * (1 - fy) + (v[y1 * w + x0] * (1 - fx) + v[y1 * w + x1] * fx) * fy
    }

    companion object {
        /** Evens out what the depth model gives into 0..1, ignoring its few wildest points. */
        fun from(raw: FloatArray, w: Int, h: Int): DepthMap {
            val s = raw.copyOf().also { it.sort() }; val lo = s[(s.size * 0.02f).toInt()]; val hi = s[(s.size * 0.98f).toInt().coerceAtMost(s.size - 1)]; val span = (hi - lo).takeIf { it > 1e-6f } ?: 1f
            return DepthMap(w, h, FloatArray(raw.size) { ((raw[it] - lo) / span).coerceIn(0f, 1f) }, true)
        }

        /** Without the depth model: lower and brighter things are taken to be nearer. Only a fallback. */
        fun guess(img: ColorImage): DepthMap {
            val w = 64; val h = 64
            val v = FloatArray(w * h) { i -> val x = i % w; val y = i / w; val l = img.light((y * img.h / h) * img.w + x * img.w / w); (0.55f * y / h + 0.45f * l).coerceIn(0f, 1f) }
            repeat(3) { val o = v.copyOf(); for (y in 1 until h - 1) for (x in 1 until w - 1) { var s = 0f; for (dy in -1..1) for (dx in -1..1) s += o[(y + dy) * w + x + dx]; v[y * w + x] = s / 9 } }
            return DepthMap(w, h, v, false)
        }
    }
}

/** Collects corners and triangles. */
class MeshBuilder {
    private var xyz = FloatArray(3 * 4096); private var uv = FloatArray(2 * 4096); private var col = IntArray(4096); private var aw = FloatArray(3 * 4096)
    private var t = IntArray(3 * 4096); private var ly = ByteArray(4096); private var nt = 0
    var corners = 0; private set

    fun corner(x: Float, y: Float, z: Float, u: Float, v: Float, c: Int, ax: Float, ay: Float, az: Float): Int {
        if (corners == col.size) { val n = corners * 2; xyz = xyz.copyOf(n * 3); uv = uv.copyOf(n * 2); col = col.copyOf(n); aw = aw.copyOf(n * 3) }
        val i = corners++
        xyz[i * 3] = x; xyz[i * 3 + 1] = y; xyz[i * 3 + 2] = z; uv[i * 2] = u; uv[i * 2 + 1] = v; col[i] = c; aw[i * 3] = ax; aw[i * 3 + 1] = ay; aw[i * 3 + 2] = az
        return i
    }
    fun tri(a: Int, b: Int, c: Int, layer: Int) {
        if (nt == ly.size) { t = t.copyOf(nt * 6); ly = ly.copyOf(nt * 2) }
        t[nt * 3] = a; t[nt * 3 + 1] = b; t[nt * 3 + 2] = c; ly[nt++] = layer.toByte()
    }
    /** Four corners, anticlockwise from outside. */
    fun quad(p: FloatArray, q: FloatArray, c: Int, ax: Float, ay: Float, az: Float, layer: Int) {
        val i = corners; for (k in 0..3) corner(p[k * 3], p[k * 3 + 1], p[k * 3 + 2], q[k * 2], q[k * 2 + 1], c, ax, ay, az)
        tri(i, i + 1, i + 2, layer); tri(i, i + 2, i + 3, layer)
    }
    fun floorQuad(p: PlanMap, c0: Int, r0: Int, c1: Int, r1: Int, y: Float, c: Int, lift: Float, layer: Int) {
        val o = 0.35f // a little under the walls, so no gap shows
        val x0 = -p.halfW + (c0 - o) * p.cell; val x1 = -p.halfW + (c1 + 1 + o) * p.cell; val z0 = -p.halfD + (r0 - o) * p.cell; val z1 = -p.halfD + (r1 + 1 + o) * p.cell
        quad(floatArrayOf(x0, y, z1, x1, y, z1, x1, y, z0, x0, y, z0), PLAIN4, c, 0f, lift, 0f, layer)
    }
    fun block(p: PlanMap, c0: Int, r0: Int, c1: Int, r1: Int, y0: Float, y1: Float, c: Int, lift: Float, layer: Int) {
        val x0 = -p.halfW + c0 * p.cell; val x1 = -p.halfW + (c1 + 1) * p.cell; val z0 = -p.halfD + r0 * p.cell; val z1 = -p.halfD + (r1 + 1) * p.cell
        fun wall(x: Int, y: Int) = x in 0 until p.cols && y in 0 until p.rows && p.wall[y * p.cols + x]
        quad(floatArrayOf(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0), PLAIN4, c, 0f, lift, 0f, layer)
        if ((c0..c1).any { !wall(it, r1 + 1) }) quad(floatArrayOf(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1), PLAIN4, Studio.shade(c, 0.74f), 0f, lift, 0f, layer)
        if ((c0..c1).any { !wall(it, r0 - 1) }) quad(floatArrayOf(x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0), PLAIN4, Studio.shade(c, 0.60f), 0f, lift, 0f, layer)
        if ((r0..r1).any { !wall(c1 + 1, it) }) quad(floatArrayOf(x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1), PLAIN4, Studio.shade(c, 0.52f), 0f, lift, 0f, layer)
        if ((r0..r1).any { !wall(c0 - 1, it) }) quad(floatArrayOf(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0), PLAIN4, Studio.shade(c, 0.46f), 0f, lift, 0f, layer)
    }
    fun build(kind: StudioKind, closed: Boolean, rooms: Int = 0, plan: PlanMap? = null) =
        Mesh3(kind, xyz.copyOf(corners * 3), uv.copyOf(corners * 2), col.copyOf(corners), aw.copyOf(corners * 3), t.copyOf(nt * 3), ly.copyOf(nt), closed, rooms, plan)

    companion object {
        /** A corner that takes its colour only, not the picture (the drawing code points it at white). */
        const val PLAIN = -1f
        val PLAIN4 = FloatArray(8) { PLAIN }
        /** Where a plain corner points inside the white strip under a [w] x [h] picture; never all at one spot, or some phones skip the face. */
        fun plainX(corner: Int) = if (corner % 4 == 0 || corner % 4 == 3) 1.5f else 6.5f
        fun plainY(corner: Int, h: Int) = h + (if (corner % 4 < 2) 3f else 5f)
        /** Phones draw at most this many corners in one go. */
        const val MOST = 60_000
    }
}

/** Where the owner is looking from: turning the model in the hand, or walking inside a plan. */
data class StudioView(
    val yaw: Float = 0.5f, val pitch: Float = 0.35f, val zoom: Float = 1f, val apart: Float = 0f,
    /** 0 to 1 as the model comes together out of loose light. */
    val build: Float = 1f,
    val walking: Boolean = false, val x: Float = 0f, val z: Float = 0f, val look: Float = 0f,
)

/** Works out where every triangle lands on the screen, and in which order to draw them. No garbage per frame. */
class MeshCamera(private val m: Mesh3) {
    /** Two numbers per corner. */
    val xy = FloatArray(m.corners * 2)
    /** The corners of each triangle to draw, farthest first. */
    val order = ShortArray(m.tri.size)
    var count = 0; private set
    private val depth = FloatArray(m.corners); private val key = IntArray(m.triangles); private val bucket = IntArray(BUCKETS + 1)

    fun aim(v: StudioView, w: Float, h: Float, cx: Float = w / 2, cy: Float = h / 2) {
        val n = m.corners
        if (v.walking && m.plan != null) {
            val eye = -m.plan.wallHeight / 2 + m.plan.wallHeight * 0.60f; val c = cos(v.look); val s = sin(v.look); val f = max(w, h) * 0.62f; val cp = cos(v.pitch); val sp = sin(v.pitch)
            for (i in 0 until n) {
                val x = m.xyz[i * 3] - v.x; val y = m.xyz[i * 3 + 1] - eye; val z = m.xyz[i * 3 + 2] - v.z
                val rx = x * c + z * s; val rz0 = -x * s + z * c; val fwd0 = -rz0
                val fwd = fwd0 * cp + y * sp; val up = y * cp - fwd0 * sp
                depth[i] = -fwd; val k = f / max(fwd, NEAR)
                xy[i * 2] = cx + rx * k; xy[i * 2 + 1] = cy - up * k
            }
        } else {
            val cY = cos(v.yaw); val sY = sin(v.yaw); val cX = cos(v.pitch); val sX = sin(v.pitch); val r = min(w, h) * 0.40f * v.zoom; val b = 1 - v.build.coerceIn(0f, 1f); val loose = b * b * 1.6f
            for (i in 0 until n) {
                var x = m.xyz[i * 3] + m.away[i * 3] * v.apart; var y = m.xyz[i * 3 + 1] + m.away[i * 3 + 1] * v.apart; var z = m.xyz[i * 3 + 2] + m.away[i * 3 + 2] * v.apart
                if (loose > 0.0001f) { val k = i * 0.7548f; x += loose * sin(k * 12.9f); y += loose * (sin(k * 7.3f) * 0.8f - 0.4f); z += loose * cos(k * 9.1f) }
                val x1 = x * cY + z * sY; val z1 = -x * sY + z * cY; val y2 = y * cX - z1 * sX; val z2 = y * sX + z1 * cX
                val k = CAMERA / (CAMERA - z2).coerceAtLeast(0.4f)
                depth[i] = z2; xy[i * 2] = cx + x1 * r * k; xy[i * 2 + 1] = cy - y2 * r * k
            }
        }
        // Far to near, a layer at a time, by counting instead of sorting.
        bucket.fill(0); var used = 0; var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        for (d in depth) { if (d < lo) lo = d; if (d > hi) hi = d }
        val layers = (m.layer.maxOrNull() ?: 0) + 1; val per = BUCKETS / layers; val span = (hi - lo).coerceAtLeast(1e-5f)
        for (t in 0 until m.triangles) {
            val a = m.tri[t * 3]; val b = m.tri[t * 3 + 1]; val c = m.tri[t * 3 + 2]; key[t] = -1
            if (v.walking && (depth[a] > -NEAR || depth[b] > -NEAR || depth[c] > -NEAR)) continue
            if (m.closed) { val area = (xy[b * 2] - xy[a * 2]) * (xy[c * 2 + 1] - xy[a * 2 + 1]) - (xy[c * 2] - xy[a * 2]) * (xy[b * 2 + 1] - xy[a * 2 + 1]); if (area >= 0) continue }
            val q = (((depth[a] + depth[b] + depth[c]) / 3 - lo) / span * (per - 1)).toInt().coerceIn(0, per - 1)
            key[t] = m.layer[t] * per + q; bucket[key[t] + 1]++; used++
        }
        for (k in 1..BUCKETS) bucket[k] += bucket[k - 1]
        for (t in 0 until m.triangles) if (key[t] >= 0) { val o = bucket[key[t]]++ * 3; order[o] = m.tri[t * 3].toShort(); order[o + 1] = m.tri[t * 3 + 1].toShort(); order[o + 2] = m.tri[t * 3 + 2].toShort() }
        count = used * 3
    }

    companion object { private const val BUCKETS = 12_000; const val CAMERA = 4.4f; const val NEAR = 0.035f }
}

/** What the owner asks for in the studio, in words. Works without the brain. */
sealed class StudioCommand {
    data class Make(val kind: StudioKind?) : StudioCommand()
    data object Open : StudioCommand()
    data class Change(val look: (StudioLook) -> StudioLook, val said: String) : StudioCommand()
    data class Walk(val on: Boolean) : StudioCommand()
    data object Save : StudioCommand()
    data class Apart(val on: Boolean) : StudioCommand()
    data class Hologram(val on: Boolean) : StudioCommand()

    companion object {
        private val three = """(?:3\s*-?\s*d\b|three\s*-?\s*d(?:ee)?\b|3\s*dimension\w*|three\s*dimension\w*|holograms?\b|holo\b)"""
        private val pic = """(?:photos?|pictures?|images?|pics?|snaps?|selfies?|drawings?|sketch(?:es)?|plans?|floors?|rooms?|house|home|flat|layout|blueprint|office|building|logos?|design|this|it)"""
        private val verb = """(?:make|turn|convert|build|change|render|create|generate|design|do|show|see|give|get|want|need|import|transform|draw)"""
        private val make = listOf(
            Regex("""\b$verb\b.*\b$pic\b.*$three"""), Regex("""\b$verb\b.*$three.*\b(?:of|from|with|out of|using|for)\b.*\b$pic\b"""),
            Regex("""\b(?:photos?|pictures?|images?|pics?|2\s*-?\s*d|floors?|plans?|logos?)\b.*\b(?:to|into|as|in|2)\b\s*(?:a\s+)?$three"""),
            Regex("""\b(?:import|load|upload|add|open|choose|pick|select)\b.*\b(?:photo|picture|image|pic|plan|logo)\b"""),
            Regex("""^(?:my\s+)?(?:photo|picture|image|floor|plan|logo)\s+$three"""),
            // Tamil, and Tamil mixed with English: "இந்த படத்தை 3D ஆக்கு", "floor-ஐ 3D பண்ணு", "photo va 3d pannu"
            Regex("""(?:படத்தை|படம்|போட்டோ|தரை|வீட்டை|வீடு|பிளான்|மாடி|லோகோ).*$three"""), Regex("""$three.*(?:ஆக்கு|மாற்று|பண்ணு|செய்|pannu|panni|maathu|maatru|aakku)"""),
        )
        private val open = Regex("""\b(?:open|show|start|launch|go to)\b.*(?:$three\s*(?:studio|design\w*|model\w*|maker)|\bstudio\b)|^$three\s*(?:studio|design|maker)$""")
        private val colours = mapOf("red" to 0xFFE4574F, "blue" to 0xFF4F8DF0, "green" to 0xFF4CC07A, "yellow" to 0xFFF0C84B, "orange" to 0xFFF0924B, "white" to 0xFFF2F6FA, "black" to 0xFF2B303A, "gold" to 0xFFE2B65A, "golden" to 0xFFE2B65A, "pink" to 0xFFEF7FB0, "purple" to 0xFF9A78F0, "violet" to 0xFF9A78F0, "grey" to 0xFF9AA4B2, "gray" to 0xFF9AA4B2, "brown" to 0xFF9C6B4A, "cyan" to 0xFF52D8F0, "teal" to 0xFF35BFB0)

        fun parse(text: String, inStudio: Boolean): StudioCommand? {
            val t = text.lowercase().replace(Regex("""^(?:hey\s+)?jarvis[,\s]+"""), "").trim().trim(',', '.', '!', '?').trim(); if (t.isEmpty()) return null
            if (inStudio) edit(t)?.let { return it }
            if (make.any { it.containsMatchIn(t) }) return Make(when {
                Regex("""\b(?:logo|drawing|sketch|icon|symbol)""").containsMatchIn(t) || t.contains("லோகோ") -> StudioKind.SHAPE
                Regex("""\b(?:floors?|plan|rooms?|house|home|flat|layout|blueprint|office|building)\b""").containsMatchIn(t) || Regex("தரை|வீட்டை|வீடு|பிளான்|மாடி").containsMatchIn(t) -> StudioKind.PLAN
                Regex("""\b(?:selfies?|snaps?)\b""").containsMatchIn(t) -> StudioKind.PHOTO
                else -> null
            })
            return if (open.containsMatchIn(t)) Open else null
        }

        private fun edit(t: String): StudioCommand? {
            fun has(r: String) = Regex(r).containsMatchIn(t)
            val more = has("""\b(?:high(?:er)?|tall(?:er)?|raise|increase|bigger|more|deep(?:er)?|thick(?:er)?|up)\b"""); val less = has("""\b(?:low(?:er)?|short(?:er)?|reduce|decrease|smaller|less|flat(?:ter)?|thin(?:ner)?|down)\b""")
            if (has("""\b(?:walk|go|step|come|take me)\b.*\b(?:inside|in|through|around)\b|^(?:inside|walk)$""")) return Walk(true)
            if (has("""\b(?:come|go|step|get|take me)\b.*\b(?:out|outside|back)\b|\bstop walking\b|^outside$""")) return Walk(false)
            if (has("""\b(?:save|export|download|share|send)\b""") && !has("""\bmessage\b""")) return Save
            if (has("""\b(?:take|pull|break)\b.*\bapart\b|\bexplode\b""")) return Apart(true)
            if (has("""\bput\b.*\b(?:back|together)\b|\bassemble\b""")) return Apart(false)
            if (has("""\bsolid\b""")) return Hologram(false)
            if (has("""\bholograms?\b""") && !has("""\b(?:photo|picture|image|plan|logo)\b""")) return Hologram(true)
            if (has("""\bwalls?\b""") && (more || less)) return Change({ it.copy(walls = (it.walls * if (less) 0.72f else 1.4f).coerceIn(0.3f, 3f)) }, if (less) "Lower walls." else "Higher walls.")
            if (has("""\b(?:add|another|extra|one more|build)\b.*\b(?:floors?|storey|storeys|story|level)\b|\b(?:two|double)\b.*\b(?:floors|storeys|levels)\b""")) return Change({ it.copy(floors = (it.floors + 1).coerceAtMost(6)) }, "Another floor on top.")
            if (has("""\b(?:remove|delete|take off|less)\b.*\b(?:floor|storey|story|level)\b""")) return Change({ it.copy(floors = (it.floors - 1).coerceAtLeast(1)) }, "One floor fewer.")
            if (has("""\b(?:depth|deep|deeper|pop|thick|thicker|thin|thinner|flat|flatter|thickness)\b""")) return Change({ it.copy(depth = (it.depth * if (less) 0.7f else 1.4f).coerceIn(0.2f, 3f)) }, if (less) "Flatter." else "Deeper.")
            colours.entries.firstOrNull { has("\\b${it.key}\\b") && has("""\b(?:make|paint|colou?r|turn|change)\b""") }?.let { c -> return Change({ it.copy(paint = c.value.toInt()) }, "${c.key.replaceFirstChar { x -> x.uppercase() }} it is.") }
            if (has("""\b(?:original|normal|own|real)\b.*\bcolou?rs?\b|\bremove\b.*\bcolou?r""")) return Change({ it.copy(paint = 0) }, "Back to its own colours.")
            return null
        }
    }
}

/** Saves a model as one file that 3D software opens: GLB (with its picture and colours) or OBJ (shape only). */
object MeshFile {
    /** [picture] is a PNG or JPEG of the painted picture with a white strip of [strip] rows under its [h] rows. */
    fun glb(m: Mesh3, name: String, picture: ByteArray, mime: String, h: Int, strip: Int, w: Int): ByteArray {
        val pos = buf(m.corners * 12); val uv = buf(m.corners * 8); val col = buf(m.corners * 4); val idx = buf(m.tri.size * 4)
        val lo = FloatArray(3) { Float.MAX_VALUE }; val hi = FloatArray(3) { -Float.MAX_VALUE }
        for (i in m.xyz.indices) { pos.putFloat(m.xyz[i]); lo[i % 3] = min(lo[i % 3], m.xyz[i]); hi[i % 3] = max(hi[i % 3], m.xyz[i]) }
        for (i in 0 until m.corners) {
            if (m.uv[i * 2] < 0) { uv.putFloat(MeshBuilder.plainX(i) / w); uv.putFloat(MeshBuilder.plainY(i, h) / (h + strip)) }
            else { uv.putFloat(m.uv[i * 2]); uv.putFloat(m.uv[i * 2 + 1] * (h - 1) / (h + strip)) }
            val c = m.color[i]; for (s in intArrayOf(16, 8, 0)) { val v = (c shr s and 255) / 255.0; col.put((Math.pow(v, 2.2) * 255).toInt().toByte()) }; col.put(-1)
        }
        for (t in m.tri) idx.putInt(t)
        val parts = listOf(pos.array(), uv.array(), col.array(), idx.array(), picture); val at = IntArray(parts.size); var n = 0
        for ((i, p) in parts.withIndex()) { at[i] = n; n += (p.size + 3) / 4 * 4 }
        fun f(a: FloatArray) = a.joinToString(",", "[", "]")
        val clean = name.replace(Regex("""[^\p{L}\p{N} _.-]"""), " ").trim().ifBlank { "JARVIS model" }
        val json = """{"asset":{"version":"2.0","generator":"JARVIS 3D studio"},"extensionsUsed":["KHR_materials_unlit"],"scene":0,"scenes":[{"nodes":[0]}],"nodes":[{"mesh":0,"name":"$clean"}],""" +
            """"meshes":[{"name":"$clean","primitives":[{"attributes":{"POSITION":0,"TEXCOORD_0":1,"COLOR_0":2},"indices":3,"material":0}]}],""" +
            """"materials":[{"doubleSided":true,"pbrMetallicRoughness":{"baseColorTexture":{"index":0},"metallicFactor":0,"roughnessFactor":1},"extensions":{"KHR_materials_unlit":{}}}],""" +
            """"textures":[{"source":0,"sampler":0}],"samplers":[{"magFilter":9729,"minFilter":9729,"wrapS":33071,"wrapT":33071}],"images":[{"bufferView":4,"mimeType":"$mime"}],""" +
            """"accessors":[{"bufferView":0,"componentType":5126,"count":${m.corners},"type":"VEC3","min":${f(lo)},"max":${f(hi)}},{"bufferView":1,"componentType":5126,"count":${m.corners},"type":"VEC2"},""" +
            """{"bufferView":2,"componentType":5121,"normalized":true,"count":${m.corners},"type":"VEC4"},{"bufferView":3,"componentType":5125,"count":${m.tri.size},"type":"SCALAR"}],""" +
            """"bufferViews":[""" + parts.indices.joinToString(",") { i -> """{"buffer":0,"byteOffset":${at[i]},"byteLength":${parts[i].size}${if (i < 3) ",\"target\":34962" else if (i == 3) ",\"target\":34963" else ""}}""" } + """],"buffers":[{"byteLength":$n}]}"""
        val j = json.toByteArray().let { it + ByteArray((4 - it.size % 4) % 4) { 0x20 } }
        val out = buf(12 + 8 + j.size + 8 + n)
        out.putInt(0x46546C67); out.putInt(2); out.putInt(out.capacity()); out.putInt(j.size); out.putInt(0x4E4F534A); out.put(j); out.putInt(n); out.putInt(0x004E4942)
        for (p in parts) { out.put(p); repeat((4 - p.size % 4) % 4) { out.put(0) } }
        return out.array()
    }

    fun obj(m: Mesh3): String = buildString(m.corners * 40) {
        append("# Made by JARVIS\n")
        for (i in 0 until m.corners) { append("v ").append(m.xyz[i * 3]).append(' ').append(m.xyz[i * 3 + 1]).append(' ').append(m.xyz[i * 3 + 2]); val c = m.color[i]; for (s in intArrayOf(16, 8, 0)) append(' ').append(((c shr s and 255) / 255f)); append('\n') }
        for (t in 0 until m.triangles) append("f ").append(m.tri[t * 3] + 1).append(' ').append(m.tri[t * 3 + 1] + 1).append(' ').append(m.tri[t * 3 + 2] + 1).append('\n')
    }

    private fun buf(n: Int) = java.nio.ByteBuffer.allocate(n).order(java.nio.ByteOrder.LITTLE_ENDIAN)
}
