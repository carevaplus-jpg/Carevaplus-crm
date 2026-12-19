package com.jithish.jarvis.core

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A point in 3D, for drawing the hologram. */
data class P3(val x: Float, val y: Float, val z: Float)

/** Where a 3D point lands on the screen: [x],[y] from the centre, [scale] for size, [depth] 0 (back) to 1 (front). */
data class P2(val x: Float, val y: Float, val scale: Float, val depth: Float)

/** Small 3D maths for the hologram core, kept here so it can be tested without a phone. */
object Hologram3D {
    /** [n] points spread evenly over a sphere of radius 1 (a Fibonacci sphere). */
    fun sphere(n: Int): List<P3> {
        val golden = PI * (3 - sqrt(5.0))
        return List(n) { i ->
            val y = 1 - 2 * (i + 0.5) / n
            val r = sqrt(1 - y * y)
            val a = golden * i
            P3((cos(a) * r).toFloat(), y.toFloat(), (sin(a) * r).toFloat())
        }
    }

    /** A circle of [n] points of radius 1 in the x-z plane. */
    fun ring(n: Int): List<P3> = List(n) { i ->
        val a = 2 * PI * i / n
        P3(cos(a).toFloat(), 0f, sin(a).toFloat())
    }

    /** Turns [p] by [ax] around the x axis, then [ay] around the y axis, then [az] around z (radians). */
    fun rotate(p: P3, ax: Float, ay: Float, az: Float = 0f): P3 {
        val cx = cos(ax); val sx = sin(ax)
        val y1 = p.y * cx - p.z * sx; val z1 = p.y * sx + p.z * cx
        val cy = cos(ay); val sy = sin(ay)
        val x2 = p.x * cy + z1 * sy; val z2 = -p.x * sy + z1 * cy
        val cz = cos(az); val sz = sin(az)
        return P3(x2 * cz - y1 * sz, x2 * sz + y1 * cz, z2)
    }

    /** Perspective projection with the camera at distance [camera] (in sphere radii) looking at the origin. */
    fun project(p: P3, radiusPx: Float, camera: Float = 3.2f): P2 {
        val s = camera / (camera - p.z)
        return P2(p.x * radiusPx * s, -p.y * radiusPx * s, s, ((p.z + 1f) / 2f).coerceIn(0f, 1f))
    }

    /** Angle between two unit vectors, used by tests. */
    fun angle(a: P3, b: P3): Double = acos((a.x * b.x + a.y * b.y + a.z * b.z).toDouble().coerceIn(-1.0, 1.0))
}
