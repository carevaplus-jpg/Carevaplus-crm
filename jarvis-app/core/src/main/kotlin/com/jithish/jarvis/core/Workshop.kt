package com.jithish.jarvis.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 0.9.0: the hologram workbench. Original wireframe models made from code (a drone, a jet
 * engine, a robot arm, a globe and a power core), each in named parts that can be pulled apart
 * ("exploded") and put back, turned and zoomed by hand or by voice.
 */
data class Edge(val a: P3, val b: P3)

data class Part(val label: String, val edges: List<Edge>, /** Which way the part moves when exploded. */ val away: P3)

data class Model(val id: String, val name: String, val parts: List<Part>) {
    val edgeCount: Int get() = parts.sumOf { it.edges.size }
}

object Workshop {
    private fun p(x: Double, y: Double, z: Double) = P3(x.toFloat(), y.toFloat(), z.toFloat())
    private fun plus(a: P3, b: P3) = P3(a.x + b.x, a.y + b.y, a.z + b.z)
    private fun scale(a: P3, s: Float) = P3(a.x * s, a.y * s, a.z * s)

    /** A ring in the plane at height [y], as [n] edges. */
    fun ring(cx: Double, y: Double, cz: Double, r: Double, n: Int = 24, vertical: Boolean = false): List<Edge> = List(n) { i ->
        val a0 = 2 * PI * i / n; val a1 = 2 * PI * (i + 1) / n
        if (vertical) Edge(p(cx + r * cos(a0), y + r * sin(a0), cz), p(cx + r * cos(a1), y + r * sin(a1), cz))
        else Edge(p(cx + r * cos(a0), y, cz + r * sin(a0)), p(cx + r * cos(a1), y, cz + r * sin(a1)))
    }

    /** A box from its centre and half sizes. */
    fun box(cx: Double, cy: Double, cz: Double, hx: Double, hy: Double, hz: Double): List<Edge> {
        val c = listOf(-1, 1)
        val v = c.flatMap { x -> c.flatMap { y -> c.map { z -> p(cx + x * hx, cy + y * hy, cz + z * hz) } } }
        val out = mutableListOf<Edge>()
        for (i in v.indices) for (j in i + 1 until v.size) {
            val a = v[i]; val b = v[j]
            val diff = listOf(a.x != b.x, a.y != b.y, a.z != b.z).count { it }
            if (diff == 1) out += Edge(a, b)
        }
        return out
    }

    /** An upright cylinder: two rings and [ribs] side lines. */
    fun cylinder(cx: Double, y0: Double, y1: Double, cz: Double, r: Double, n: Int = 20, ribs: Int = 8): List<Edge> =
        ring(cx, y0, cz, r, n) + ring(cx, y1, cz, r, n) +
            List(ribs) { i -> val a = 2 * PI * i / ribs; Edge(p(cx + r * cos(a), y0, cz + r * sin(a)), p(cx + r * cos(a), y1, cz + r * sin(a))) }

    private fun line(a: P3, b: P3) = Edge(a, b)

    val drone: Model by lazy {
        val parts = mutableListOf<Part>()
        parts += Part("BODY", box(0.0, 0.0, 0.0, 0.32, 0.1, 0.22) + box(0.0, 0.14, 0.0, 0.18, 0.05, 0.12), p(0.0, 0.25, 0.0))
        parts += Part("CAMERA", ring(0.0, -0.18, 0.2, 0.08, 16, vertical = true) + ring(0.0, -0.18, 0.2, 0.04, 12, vertical = true) +
            listOf(line(p(0.0, -0.1, 0.18), p(0.0, -0.1, 0.0))), p(0.0, -0.6, 0.4))
        val corners = listOf(1.0 to 1.0, -1.0 to 1.0, 1.0 to -1.0, -1.0 to -1.0)
        corners.forEachIndexed { i, (sx, sz) ->
            val ex = 0.75 * sx; val ez = 0.6 * sz
            parts += Part("ARM ${i + 1}", listOf(line(p(0.25 * sx, 0.0, 0.15 * sz), p(ex, 0.03, ez)), line(p(0.25 * sx, -0.05, 0.15 * sz), p(ex, -0.02, ez))) +
                cylinder(ex, -0.06, 0.06, ez, 0.06, 12, 4), p(0.5 * sx, 0.0, 0.5 * sz))
            parts += Part("ROTOR ${i + 1}", ring(ex, 0.12, ez, 0.32, 28) + ring(ex, 0.12, ez, 0.05, 10) +
                listOf(line(p(ex - 0.3, 0.12, ez), p(ex + 0.3, 0.12, ez)), line(p(ex, 0.12, ez - 0.3), p(ex, 0.12, ez + 0.3))), p(0.6 * sx, 0.7, 0.6 * sz))
        }
        parts += Part("LEGS", listOf(
            line(p(-0.2, -0.1, 0.15), p(-0.3, -0.4, 0.2)), line(p(0.2, -0.1, 0.15), p(0.3, -0.4, 0.2)),
            line(p(-0.2, -0.1, -0.15), p(-0.3, -0.4, -0.2)), line(p(0.2, -0.1, -0.15), p(0.3, -0.4, -0.2)),
            line(p(-0.3, -0.4, 0.25), p(-0.3, -0.4, -0.25)), line(p(0.3, -0.4, 0.25), p(0.3, -0.4, -0.25)),
        ), p(0.0, -0.7, 0.0))
        Model("drone", "Quad drone", parts)
    }

    val engine: Model by lazy {
        val parts = mutableListOf<Part>()
        // A jet engine lying along x: intake fan, compressor rings, combustor, turbine, nozzle.
        fun xring(x: Double, r: Double, n: Int = 28) = List(n) { i ->
            val a0 = 2 * PI * i / n; val a1 = 2 * PI * (i + 1) / n
            Edge(p(x, r * cos(a0), r * sin(a0)), p(x, r * cos(a1), r * sin(a1)))
        }
        fun blades(x: Double, r: Double, count: Int, twist: Double) = List(count) { i ->
            val a = 2 * PI * i / count
            Edge(p(x, 0.06 * cos(a), 0.06 * sin(a)), p(x + 0.04, r * cos(a + twist), r * sin(a + twist)))
        }
        parts += Part("INTAKE FAN", xring(-0.9, 0.46) + xring(-0.9, 0.08, 12) + blades(-0.9, 0.44, 18, 0.25), p(-0.9, 0.0, 0.0))
        parts += Part("COMPRESSOR", (0 until 5).flatMap { k -> xring(-0.6 + k * 0.12, 0.38 - k * 0.04, 22) + blades(-0.6 + k * 0.12, 0.36 - k * 0.04, 12, 0.15) }, p(-0.4, 0.45, 0.0))
        parts += Part("COMBUSTOR", xring(0.05, 0.3) + xring(0.3, 0.3) + List(10) { i -> val a = 2 * PI * i / 10; Edge(p(0.05, 0.3 * cos(a), 0.3 * sin(a)), p(0.3, 0.3 * cos(a), 0.3 * sin(a))) }, p(0.1, -0.5, 0.0))
        parts += Part("TURBINE", xring(0.45, 0.32) + blades(0.45, 0.3, 16, -0.3) + xring(0.58, 0.3) + blades(0.58, 0.28, 16, -0.3), p(0.4, 0.4, 0.4))
        parts += Part("NOZZLE", xring(0.75, 0.28) + xring(1.05, 0.18) + List(8) { i -> val a = 2 * PI * i / 8; Edge(p(0.75, 0.28 * cos(a), 0.28 * sin(a)), p(1.05, 0.18 * cos(a), 0.18 * sin(a))) }, p(0.9, 0.0, 0.0))
        parts += Part("SHAFT", listOf(line(p(-0.95, 0.0, 0.0), p(1.0, 0.0, 0.0)), line(p(-0.95, 0.03, 0.0), p(1.0, 0.03, 0.0))), p(0.0, 0.0, -0.6))
        parts += Part("CASING", xring(-0.85, 0.5) + xring(0.7, 0.42) + List(12) { i -> val a = 2 * PI * i / 12; Edge(p(-0.85, 0.5 * cos(a), 0.5 * sin(a)), p(0.7, 0.42 * cos(a), 0.42 * sin(a))) }, p(0.0, 0.0, 0.9))
        Model("engine", "Jet engine", parts)
    }

    val arm: Model by lazy {
        val parts = mutableListOf<Part>()
        parts += Part("BASE", cylinder(0.0, -0.8, -0.65, 0.0, 0.38, 24, 8) + cylinder(0.0, -0.65, -0.5, 0.0, 0.22, 20, 6), p(0.0, -0.6, 0.0))
        parts += Part("SHOULDER", ring(0.0, -0.4, 0.0, 0.14, 18, vertical = true) + box(0.0, -0.4, 0.0, 0.1, 0.12, 0.16), p(-0.4, -0.2, 0.0))
        parts += Part("UPPER ARM", box(0.18, -0.05, 0.0, 0.07, 0.38, 0.09).map { Edge(Hologram3D.rotate(it.a, 0f, 0f, -0.5f), Hologram3D.rotate(it.b, 0f, 0f, -0.5f)) }, p(-0.3, 0.3, 0.3))
        parts += Part("ELBOW", ring(0.36, 0.32, 0.0, 0.1, 16, vertical = true) + ring(0.36, 0.32, 0.0, 0.05, 10, vertical = true), p(0.0, 0.5, -0.3))
        parts += Part("FOREARM", box(0.62, 0.38, 0.0, 0.28, 0.05, 0.07), p(0.4, 0.4, 0.3))
        parts += Part("WRIST", ring(0.92, 0.38, 0.0, 0.07, 14, vertical = true) + ring(0.92, 0.38, 0.0, 0.07, 14), p(0.6, 0.2, -0.3))
        parts += Part("GRIPPER", listOf(
            line(p(0.98, 0.42, 0.0), p(1.15, 0.5, 0.0)), line(p(1.15, 0.5, 0.0), p(1.25, 0.44, 0.0)),
            line(p(0.98, 0.34, 0.0), p(1.15, 0.26, 0.0)), line(p(1.15, 0.26, 0.0), p(1.25, 0.32, 0.0)),
        ), p(0.8, 0.0, 0.0))
        Model("arm", "Robot arm", parts)
    }

    val globe: Model by lazy {
        val parts = mutableListOf<Part>()
        val lat = (-2..2).flatMap { k -> val y = k * 0.18; ring(0.0, y, 0.0, sqrt(0.36 - y * y).coerceAtLeast(0.05), 32) }
        val lon = (0 until 8).flatMap { k ->
            val a = PI * k / 8
            List(32) { i ->
                val t0 = 2 * PI * i / 32; val t1 = 2 * PI * (i + 1) / 32
                Edge(p(0.6 * cos(t0) * cos(a), 0.6 * sin(t0), 0.6 * cos(t0) * sin(a)), p(0.6 * cos(t1) * cos(a), 0.6 * sin(t1), 0.6 * cos(t1) * sin(a)))
            }
        }
        parts += Part("GLOBE", lat + lon, p(0.0, 0.0, 0.0))
        parts += Part("ORBIT", ring(0.0, 0.0, 0.0, 0.95, 48).map { Edge(Hologram3D.rotate(it.a, 0.4f, 0f), Hologram3D.rotate(it.b, 0.4f, 0f)) }, p(0.0, 0.5, 0.0))
        parts += Part("SATELLITE", box(0.95, 0.0, 0.0, 0.05, 0.05, 0.05) + box(0.95, 0.0, 0.0, 0.16, 0.005, 0.04), p(0.6, 0.6, 0.0))
        Model("globe", "Globe", parts)
    }

    val core: Model by lazy {
        val parts = mutableListOf<Part>()
        parts += Part("HOUSING", ring(0.0, 0.0, 0.0, 0.7, 40, vertical = true) + ring(0.0, 0.0, 0.12, 0.7, 40, vertical = true) +
            List(16) { i -> val a = 2 * PI * i / 16; Edge(p(0.7 * cos(a), 0.7 * sin(a), 0.0), p(0.7 * cos(a), 0.7 * sin(a), 0.12)) }, p(0.0, 0.0, -0.6))
        parts += Part("COILS", List(10) { i ->
            val a = 2 * PI * i / 10
            ring(0.0, 0.0, 0.0, 0.08, 10, vertical = true).map { e ->
                fun place(q: P3) = Hologram3D.rotate(P3(q.x + 0.5f, q.y, q.z + 0.06f), 0f, 0f, a.toFloat())
                Edge(place(e.a), place(e.b))
            }
        }.flatten(), p(0.0, 0.0, 0.4))
        parts += Part("CORE", ring(0.0, 0.0, 0.06, 0.22, 24, vertical = true) + ring(0.0, 0.0, 0.06, 0.12, 18, vertical = true) +
            List(6) { i -> val a = 2 * PI * i / 6; Edge(p(0.12 * cos(a), 0.12 * sin(a), 0.06), p(0.22 * cos(a), 0.22 * sin(a), 0.06)) }, p(0.0, 0.0, 0.8))
        parts += Part("SPOKES", List(10) { i -> val a = 2 * PI * i / 10 + PI / 10; Edge(p(0.24 * cos(a), 0.24 * sin(a), 0.06), p(0.66 * cos(a), 0.66 * sin(a), 0.06)) }, p(0.0, 0.0, 0.2))
        Model("core", "Power core", parts)
    }

    val all: List<Model> get() = listOf(drone, engine, arm, globe, core)

    fun byWord(text: String): Model? {
        val t = text.lowercase()
        return when {
            "drone" in t || "quad" in t -> drone
            "engine" in t || "jet" in t || "turbine" in t -> engine
            "arm" in t || "robot" in t -> arm
            "globe" in t || "earth" in t || "world" in t || "planet" in t -> globe
            "core" in t || "reactor" in t || "power" in t -> core
            else -> null
        }
    }

    /** A part's edge moved outwards by [explode] (0 = together, 1 = fully apart). */
    fun placed(part: Part, e: Edge, explode: Float): Edge {
        if (explode <= 0f) return e
        val d = scale(part.away, explode * 0.9f)
        return Edge(plus(e.a, d), plus(e.b, d))
    }

    /** The middle of a part, for its label. */
    fun centre(part: Part, explode: Float): P3 {
        var x = 0f; var y = 0f; var z = 0f; var n = 0
        for (e in part.edges) { x += e.a.x + e.b.x; y += e.a.y + e.b.y; z += e.a.z + e.b.z; n += 2 }
        val c = if (n == 0) P3(0f, 0f, 0f) else P3(x / n, y / n, z / n)
        return plus(c, scale(part.away, explode * 0.9f))
    }
}

/** What the owner can say to the workbench. */
sealed class WorkshopCommand {
    data object Open : WorkshopCommand()
    data object Close : WorkshopCommand()
    data object Explode : WorkshopCommand()
    data object Assemble : WorkshopCommand()
    data class Show(val model: Model) : WorkshopCommand()
    data object Next : WorkshopCommand()
    data class Spin(val on: Boolean) : WorkshopCommand()
    data class Turn(val degrees: Float) : WorkshopCommand()
    data class Zoom(val factor: Float) : WorkshopCommand()
    data object Reset : WorkshopCommand()
    /** 1.1.0: turn a picture into a hologram; [kind] is "plan", "photo" or "auto". */
    data class Import(val kind: String) : WorkshopCommand()

    companion object {
        private val importWords = Regex("""\b(make|turn|convert|build|change|render)\b.*\b(3d|3 d|three d|three-d|hologram|holo)\b|\b(import|load|add)\b.*\b(photo|picture|image|plan)\b""", RegexOption.IGNORE_CASE)
        private val openWords = Regex("""\b(open|show|start|launch)\b.*\b(workshop|workbench|lab|hologram table|holo table|3d)\b|^(workshop|workbench)$""", RegexOption.IGNORE_CASE)

        /** Reads a spoken command; [inWorkshop] allows short ones like "explode" or "zoom in". */
        fun parse(text: String, inWorkshop: Boolean): WorkshopCommand? {
            val t = text.lowercase().replace("jarvis", "").trim().trim(',', '.', '!', '?').trim()
            if (t.isEmpty()) return null
            importWords.find(t)?.let { _ ->
                val kind = when {
                    Regex("""\b(floor|plan|room|house|home|flat|layout|blueprint|office)\b""").containsMatchIn(t) -> "plan"
                    Regex("""\b(photo|picture|image|pic)\b""").containsMatchIn(t) -> "photo"
                    else -> "auto"
                }
                return Import(kind)
            }
            if (!inWorkshop) return if (openWords.containsMatchIn(t)) {
                Workshop.byWord(t)?.let { Show(it) } ?: Open
            } else null
            return when {
                Regex("""\b(close|exit|leave)\b""").containsMatchIn(t) -> Close
                Regex("""\b(explode|pull (it )?apart|take (it )?apart|break (it )?(down|apart)|blow it up|separate)\b""").containsMatchIn(t) -> Explode
                Regex("""\b(assemble|put (it )?(back|together)|reassemble|collapse|close it up|combine)\b""").containsMatchIn(t) -> Assemble
                Regex("""\b(next|another|switch)\b""").containsMatchIn(t) && Workshop.byWord(t) == null -> Next
                Regex("""\b(stop|freeze|hold)\b.*\b(spin|spinning|turning|rotating)\b|^(stop|freeze|hold it)$""").containsMatchIn(t) -> Spin(false)
                Regex("""\b(spin|rotate|turn)\b""").containsMatchIn(t) && Regex("""\bleft\b""").containsMatchIn(t) -> Turn(-45f)
                Regex("""\b(spin|rotate|turn)\b""").containsMatchIn(t) && Regex("""\bright\b""").containsMatchIn(t) -> Turn(45f)
                Regex("""\b(spin|rotate|turn)\b""").containsMatchIn(t) -> Spin(true)
                Regex("""\bzoom in|closer|bigger|enlarge\b""").containsMatchIn(t) -> Zoom(1.35f)
                Regex("""\bzoom out|further|smaller|shrink\b""").containsMatchIn(t) -> Zoom(1 / 1.35f)
                Regex("""\breset|centre|center\b""").containsMatchIn(t) -> Reset
                else -> Workshop.byWord(t)?.let { Show(it) }
            }
        }

        /** JARVIS's short spoken reply, in its own words. */
        fun reply(c: WorkshopCommand, model: Model, address: String): String {
            val a = address.ifBlank { "sir" }
            return when (c) {
                Open -> "Workbench up, $a. This is the ${model.name.lowercase()}."
                Close -> "Closing the workbench."
                Explode -> "Taking the ${model.name.lowercase()} apart: ${model.parts.size} parts."
                Assemble -> "Putting it back together."
                is Show -> "Bringing up the ${c.model.name.lowercase()}."
                Next -> "Next model."
                is Spin -> if (c.on) "Spinning it." else "Holding still."
                is Turn -> "Turning it."
                is Zoom -> if (c.factor > 1) "Closer." else "Pulling back."
                Reset -> "Back to the start."
                is Import -> when (c.kind) {
                    "plan" -> "Choose the picture of your floor plan, $a, and I'll raise the walls."
                    else -> "Choose a picture, $a, and I'll build it in 3D."
                }
            }
        }
    }
}
