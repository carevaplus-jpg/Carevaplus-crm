package com.jithish.jarvis.studio

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A solid, given by how far any point is from its skin (less than nothing inside). */
fun interface Sdf { fun d(x: Float, y: Float, z: Float): Float }

fun len(x: Float, y: Float) = sqrt(x * x + y * y)
fun len(x: Float, y: Float, z: Float) = sqrt(x * x + y * y + z * z)
fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
fun sat(t: Float) = t.coerceIn(0f, 1f)
fun smooth(a: Float, b: Float, x: Float): Float { val t = sat((x - a) / (b - a)); return t * t * (3 - 2 * t) }
fun smin(a: Float, b: Float, k: Float): Float { if (k <= 0f) return min(a, b); val h = max(k - abs(a - b), 0f) / k; return min(a, b) - h * h * k * 0.25f }
fun smax(a: Float, b: Float, k: Float) = -smin(-a, -b, k)

fun ball(cx: Float, cy: Float, cz: Float, r: Float) = Sdf { x, y, z -> len(x - cx, y - cy, z - cz) - r }
fun egg(cx: Float, cy: Float, cz: Float, rx: Float, ry: Float, rz: Float) = Sdf { x, y, z ->
    val px = x - cx; val py = y - cy; val pz = z - cz
    val k0 = len(px / rx, py / ry, pz / rz); val k1 = len(px / (rx * rx), py / (ry * ry), pz / (rz * rz))
    if (k1 < 1e-6f) -min(rx, min(ry, rz)) else k0 * (k0 - 1f) / k1
}
/** A rod from a to b that may get thinner. */
fun rod(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, ra: Float, rb: Float = ra) = Sdf { x, y, z ->
    val dx = bx - ax; val dy = by - ay; val dz = bz - az
    val t = sat(((x - ax) * dx + (y - ay) * dy + (z - az) * dz) / (dx * dx + dy * dy + dz * dz))
    len(x - ax - dx * t, y - ay - dy * t, z - az - dz * t) - mix(ra, rb, t)
}
fun box(cx: Float, cy: Float, cz: Float, hx: Float, hy: Float, hz: Float, r: Float) = Sdf { x, y, z ->
    val qx = abs(x - cx) - hx + r; val qy = abs(y - cy) - hy + r; val qz = abs(z - cz) - hz + r
    len(max(qx, 0f), max(qy, 0f), max(qz, 0f)) + min(max(qx, max(qy, qz)), 0f) - r
}
/** A ring lying flat (round y), squeezed to rx by rz. */
fun ring(cx: Float, cy: Float, cz: Float, rx: Float, rz: Float, r: Float) = Sdf { x, y, z ->
    val px = (x - cx) / rx; val pz = (z - cz) / rz; val l = len(px, pz); val s = if (l < 1e-5f) min(rx, rz) else { val ux = px / l * rx; val uz = pz / l * rz; len(ux, uz) }
    len((l - 1f) * s, y - cy) - r
}
/** A curved lock, from a over b to c, wide at the root and thin at the tip; [flat] presses it along z. */
class Lock(val a: FloatArray, val b: FloatArray, val c: FloatArray, val r0: Float, val r1: Float, val r2: Float, val flat: Float = 1f) : Sdf {
    private val n = if (flat == 1f) 20 else 44
    private val p = Array(n + 1) { i -> val t = i / n.toFloat(); FloatArray(3) { k -> (1 - t) * (1 - t) * a[k] + 2 * t * (1 - t) * b[k] + t * t * c[k] } }
    private val r = FloatArray(n + 1) { i -> val t = i / n.toFloat(); (1 - t) * (1 - t) * r0 + 2 * t * (1 - t) * r1 + t * t * r2 }
    override fun d(x: Float, y: Float, z: Float): Float {
        var best = 1e9f
        for (i in 0 until n) { val s = p[i]; val e = p[i + 1]; val dx = e[0] - s[0]; val dy = e[1] - s[1]; val dz = e[2] - s[2]
            val t = sat(((x - s[0]) * dx + (y - s[1]) * dy + (z - s[2]) * dz) / (dx * dx + dy * dy + dz * dz + 1e-9f))
            val cx = s[0] + dx * t; val cy = s[1] + dy * t; val cz = s[2] + dz * t; val ox = x - cx; val oy = y - cy; val oz = z - cz; val rr = mix(r[i], r[i + 1], t)
            if (flat == 1f) best = min(best, len(ox, oy, oz) - rr)
            else { val h = len(cx, cy, cz) + 1e-5f; val a = (ox * cx + oy * cy + oz * cz) / h; val l2 = ox * ox + oy * oy + oz * oz; best = min(best, (sqrt((l2 - a * a).coerceAtLeast(0f) + a * a * flat * flat) - rr) / flat) } }
        return best
    }
}
fun lock(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, cx: Float, cy: Float, cz: Float, r0: Float, r1: Float, r2: Float) = Lock(floatArrayOf(ax, ay, az), floatArrayOf(bx, by, bz), floatArrayOf(cx, cy, cz), r0, r1, r2)
fun join(k: Float, vararg s: Sdf) = Sdf { x, y, z -> var d = s[0].d(x, y, z); for (i in 1 until s.size) d = smin(d, s[i].d(x, y, z), k); d }
infix fun Sdf.and(o: Sdf) = Sdf { x, y, z -> min(d(x, y, z), o.d(x, y, z)) }
fun Sdf.cut(o: Sdf, k: Float = 0.02f) = Sdf { x, y, z -> smax(d(x, y, z), -o.d(x, y, z), k) }
fun Sdf.keep(o: Sdf, k: Float = 0.02f) = Sdf { x, y, z -> smax(d(x, y, z), o.d(x, y, z), k) }
fun Sdf.fat(r: Float) = Sdf { x, y, z -> d(x, y, z) - r }
fun Sdf.both() = Sdf { x, y, z -> d(abs(x), y, z) }
/** Turned by degrees round x, then y, then z, about a point. */
fun Sdf.turned(rx: Float, ry: Float, rz: Float, cx: Float = 0f, cy: Float = 0f, cz: Float = 0f): Sdf {
    val a = Math.toRadians(-rx.toDouble()); val b = Math.toRadians(-ry.toDouble()); val c = Math.toRadians(-rz.toDouble())
    val sa = sin(a).toFloat(); val ca = cos(a).toFloat(); val sb = sin(b).toFloat(); val cb = cos(b).toFloat(); val sc = sin(c).toFloat(); val cc = cos(c).toFloat()
    return Sdf { x0, y0, z0 -> var x = x0 - cx; var y = y0 - cy; var z = z0 - cz
        var t = x * cc - y * sc; y = x * sc + y * cc; x = t
        t = x * cb + z * sb; z = -x * sb + z * cb; x = t
        t = y * ca - z * sa; z = y * sa + z * ca; y = t
        d(x + cx, y + cy, z + cz) }
}

/** One piece of a character: its shape, the box it lies in, what it's made of and which bones move it. */
class Piece(val shape: Sdf, val lo: FloatArray, val hi: FloatArray, val cell: Float, val stuff: Int, val bone: Int, val bone2: Int = bone,
            /** What shades it from close by; null: only itself. */ val near: Sdf? = null, val weight: (Float, Float, Float) -> Float = { _, _, _ -> 0f }, val mirror: Boolean = false, val bones2: IntArray? = null)

/** What the baked file holds. */
class Baked { val v = ArrayList<FloatArray>(); val idx = ArrayList<Int>() }

object Mesher {
    fun add(p: Piece, out: Baked) {
        val nx = ((p.hi[0] - p.lo[0]) / p.cell).toInt() + 2; val ny = ((p.hi[1] - p.lo[1]) / p.cell).toInt() + 2; val nz = ((p.hi[2] - p.lo[2]) / p.cell).toInt() + 2
        val f = FloatArray(nx * ny * nz)
        java.util.stream.IntStream.range(0, nz).parallel().forEach { k -> for (j in 0 until ny) for (i in 0 until nx) f[(k * ny + j) * nx + i] = p.shape.d(p.lo[0] + i * p.cell, p.lo[1] + j * p.cell, p.lo[2] + k * p.cell) }
        fun at(i: Int, j: Int, k: Int) = f[(k * ny + j) * nx + i]
        val id = IntArray(nx * ny * nz) { -1 }; val pts = ArrayList<FloatArray>()
        for (k in 0 until nz - 1) for (j in 0 until ny - 1) for (i in 0 until nx - 1) {
            var m = 0; for (c in 0..7) if (at(i + (c and 1), j + ((c shr 1) and 1), k + ((c shr 2) and 1)) < 0) m = m or (1 shl c)
            if (m == 0 || m == 255) continue
            var sx = 0f; var sy = 0f; var sz = 0f; var n = 0
            for (a in 0..7) for (ax in 0..2) { val b = a or (1 shl ax); if (b == a) continue; if (((m shr a) and 1) == ((m shr b) and 1)) continue
                val da = at(i + (a and 1), j + ((a shr 1) and 1), k + ((a shr 2) and 1)); val db = at(i + (b and 1), j + ((b shr 1) and 1), k + ((b shr 2) and 1)); val t = da / (da - db)
                sx += (a and 1) + if (ax == 0) t else 0f; sy += ((a shr 1) and 1) + if (ax == 1) t else 0f; sz += ((a shr 2) and 1) + if (ax == 2) t else 0f; n++ }
            id[(k * ny + j) * nx + i] = pts.size; pts += floatArrayOf(p.lo[0] + (i + sx / n) * p.cell, p.lo[1] + (j + sy / n) * p.cell, p.lo[2] + (k + sz / n) * p.cell)
        }
        val base = out.v.size; val e = 0.004f; val near = p.near
        val made = arrayOfNulls<FloatArray>(pts.size)
        java.util.stream.IntStream.range(0, pts.size).parallel().forEach { q -> val v = pts[q]; val s = p.shape
            fun grad(x: Float, y: Float, z: Float): FloatArray { val gx = s.d(x + e, y, z) - s.d(x - e, y, z); val gy = s.d(x, y + e, z) - s.d(x, y - e, z); val gz = s.d(x, y, z + e) - s.d(x, y, z - e); val l = len(gx, gy, gz).coerceAtLeast(1e-6f); return floatArrayOf(gx / l, gy / l, gz / l) }
            repeat(2) { val g = grad(v[0], v[1], v[2]); val d = s.d(v[0], v[1], v[2]).coerceIn(-p.cell, p.cell) * 0.9f; v[0] -= g[0] * d; v[1] -= g[1] * d; v[2] -= g[2] * d }
            val n = grad(v[0], v[1], v[2])
            // How much open air a point sees: rays over the half ball, near and far.
            val all = if (near == null) s else Sdf { x, y, z -> min(s.d(x, y, z), near.d(x, y, z)) }
            var open = 0f; var sum = 0f
            for (r in RAYS) { val c = r[0] * n[0] + r[1] * n[1] + r[2] * n[2]; if (c < 0.12f) continue; var o = 1f; for (h in STEPS) o = min(o, sat((all.d(v[0] + n[0] * 0.01f + r[0] * h, v[1] + n[1] * 0.01f + r[1] * h, v[2] + n[2] * 0.01f + r[2] * h) + 0.01f) / (h * 0.55f))); open += o * c; sum += c }
            made[q] = floatArrayOf(v[0], v[1], v[2], n[0], n[1], n[2], open / sum, p.weight(v[0], v[1], v[2])) }
        val sides = if (p.mirror) listOf(1f, -1f) else listOf(1f)
        val quads = ArrayList<IntArray>()
        for (k in 1 until nz - 1) for (j in 1 until ny - 1) for (i in 1 until nx - 1) { val s = at(i, j, k) < 0
            fun c(a: Int, b: Int, d: Int) = id[(d * ny + b) * nx + a]
            if (s != (at(i + 1, j, k) < 0)) quads += intArrayOf(c(i, j - 1, k - 1), c(i, j, k - 1), c(i, j, k), c(i, j - 1, k), if (s) 1 else 0)
            if (s != (at(i, j + 1, k) < 0)) quads += intArrayOf(c(i - 1, j, k - 1), c(i - 1, j, k), c(i, j, k), c(i, j, k - 1), if (s) 1 else 0)
            if (s != (at(i, j, k + 1) < 0)) quads += intArrayOf(c(i - 1, j - 1, k), c(i, j - 1, k), c(i, j, k), c(i - 1, j, k), if (s) 1 else 0) }
        sides.forEachIndexed { si, sg -> val b0 = out.v.size
            for (m in made) { m!!; val bs = if (si == 1 && p.bones2 != null) p.bones2 else intArrayOf(p.bone, p.bone2)
                out.v += floatArrayOf(m[0] * sg, m[1], m[2], m[3] * sg, m[4], m[5], m[6], p.stuff.toFloat(), bs[0].toFloat(), bs[1].toFloat(), m[7]) }
            for (q in quads) { if (q.take(4).any { it < 0 }) continue; val fl = (q[4] == 1) == (sg > 0)
                if (fl) { out.idx += b0 + q[0]; out.idx += b0 + q[1]; out.idx += b0 + q[2]; out.idx += b0 + q[0]; out.idx += b0 + q[2]; out.idx += b0 + q[3] }
                else { out.idx += b0 + q[0]; out.idx += b0 + q[2]; out.idx += b0 + q[1]; out.idx += b0 + q[0]; out.idx += b0 + q[3]; out.idx += b0 + q[2] } } }
        check(base <= out.v.size)
    }
    private val STEPS = floatArrayOf(0.04f, 0.1f, 0.2f, 0.36f)
    private val RAYS = Array(64) { i -> val y = 1f - 2f * (i + 0.5f) / 64; val r = sqrt(1 - y * y); val a = i * 2.399963f; floatArrayOf(r * cos(a), y, r * sin(a)) }

    /** The file: "JVP1", counts, then 20 bytes a point and four a corner. */
    fun write(b: Baked, to: java.io.File) {
        val n = b.v.size; val buf = java.nio.ByteBuffer.allocate(12 + n * 20 + b.idx.size * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        buf.put("JVP1".toByteArray()); buf.putInt(n); buf.putInt(b.idx.size)
        for (v in b.v) { for (k in 0..2) buf.putShort((v[k] / 4f * 32767f).toInt().coerceIn(-32767, 32767).toShort()); buf.putShort(0)
            for (k in 3..5) buf.put((v[k] * 127f).toInt().toByte()); buf.put(0)
            buf.put((sat(v[6]) * 255).toInt().toByte()); buf.put(v[7].toInt().toByte()); buf.put(v[8].toInt().toByte()); buf.put(v[9].toInt().toByte())
            buf.put((sat(v[10]) * 255).toInt().toByte()); buf.put(0); buf.put(0); buf.put(0) }
        for (i in b.idx) buf.putInt(i)
        to.parentFile.mkdirs(); to.writeBytes(buf.array())
        println("${to.name}: $n points, ${b.idx.size / 3} triangles, ${buf.capacity() / 1024} KB")
    }
}
