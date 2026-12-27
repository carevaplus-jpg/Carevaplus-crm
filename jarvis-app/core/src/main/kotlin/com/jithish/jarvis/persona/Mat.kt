package com.jithish.jarvis.persona

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A place and a turn in space: three rows of four (turn and size, then where). */
class Mat(val m: FloatArray = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f)) {
    fun set(o: Mat): Mat { System.arraycopy(o.m, 0, m, 0, 12); return this }
    fun one(): Mat { m.fill(0f); m[0] = 1f; m[5] = 1f; m[10] = 1f; return this }
    /** this = a, then b inside it. */
    fun mul(a: Mat, b: Mat): Mat { val x = a.m; val y = b.m
        for (r in 0..2) { val a0 = x[r * 4]; val a1 = x[r * 4 + 1]; val a2 = x[r * 4 + 2]; val a3 = x[r * 4 + 3]
            for (c in 0..3) T[r * 4 + c] = a0 * y[c] + a1 * y[4 + c] + a2 * y[8 + c] + if (c == 3) a3 else 0f }
        System.arraycopy(T, 0, m, 0, 12); return this }
    fun move(x: Float, y: Float, z: Float): Mat { for (r in 0..2) m[r * 4 + 3] += m[r * 4] * x + m[r * 4 + 1] * y + m[r * 4 + 2] * z; return this }
    fun size(x: Float, y: Float = x, z: Float = x): Mat { for (r in 0..2) { m[r * 4] *= x; m[r * 4 + 1] *= y; m[r * 4 + 2] *= z }; return this }
    /** Turns, in degrees: round y (look left and right), then x (nod), then z (lean). */
    fun turn(x: Float, y: Float, z: Float): Mat { if (y != 0f) axis(y, 0, 2, -1f); if (x != 0f) axis(x, 1, 2, 1f); if (z != 0f) axis(z, 0, 1, 1f); return this }
    private fun axis(deg: Float, a: Int, b: Int, sg: Float) { val q = deg * RAD * sg; val s = sin(q); val c = cos(q)
        for (r in 0..2) { val p = m[r * 4 + a]; val t = m[r * 4 + b]; m[r * 4 + a] = p * c + t * s; m[r * 4 + b] = t * c - p * s } }
    /** Its three directions, given as columns. */
    fun cols(x: FloatArray, y: FloatArray, z: FloatArray): Mat { for (r in 0..2) { m[r * 4] = x[r]; m[r * 4 + 1] = y[r]; m[r * 4 + 2] = z[r] }; return this }
    fun at(x: Float, y: Float, z: Float, out: FloatArray): FloatArray { for (r in 0..2) out[r] = m[r * 4] * x + m[r * 4 + 1] * y + m[r * 4 + 2] * z + m[r * 4 + 3]; return out }
    companion object { private val hold = ThreadLocal.withInitial { FloatArray(12) }; private val T: FloatArray get() = hold.get()!!; const val RAD = 0.017453293f }
}

/** Something that follows its goal like a weight on a spring: [f] swings a second, [z] how soon it calms (1 = no swinging back). */
class Spring(var v: Float = 0f, private val f: Float = 3f, private val z: Float = 1f) {
    var speed = 0f
    fun to(goal: Float, dt: Float, freq: Float = f, damp: Float = z): Float {
        var left = dt.coerceIn(0f, 0.1f); val w = 6.2831855f * freq
        while (left > 0f) { val h = minOf(left, 0.008f); speed += (w * w * (goal - v) - 2f * damp * w * speed) * h; v += speed * h; left -= h }
        return v
    }
    fun jump(x: Float) { v = x; speed = 0f }
    fun kick(s: Float) { speed += s }
}

internal fun norm(v: FloatArray): FloatArray { val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).coerceAtLeast(1e-6f); v[0] /= l; v[1] /= l; v[2] /= l; return v }
internal fun cross(a: FloatArray, b: FloatArray) = floatArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
internal fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
internal fun sat(t: Float) = t.coerceIn(0f, 1f)
internal fun ease(t: Float): Float { val x = sat(t); return x * x * (3f - 2f * x) }
