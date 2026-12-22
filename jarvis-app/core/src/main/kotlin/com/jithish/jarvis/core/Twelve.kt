package com.jithish.jarvis.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/*
 * 1.1.0: pictures into holograms, hands in the air, and a TV that sets itself up.
 */

/** A small grey picture: [w] x [h] values from 0 (black) to 1 (white), row by row. */
class GrayImage(val w: Int, val h: Int, val v: FloatArray) {
    init { require(v.size == w * h) }
    operator fun get(x: Int, y: Int) = v[y.coerceIn(0, h - 1) * w + x.coerceIn(0, w - 1)]
}

object Holo3D {
    private fun p(x: Float, y: Float, z: Float) = P3(x, y, z)

    /**
     * Does this look like a floor plan: a light page with thin dark lines? Used when the owner
     * didn't say which they meant.
     */
    fun looksLikePlan(img: GrayImage): Boolean {
        val dark = img.v.count { it < 0.35f }.toFloat() / img.v.size
        val light = img.v.count { it > 0.75f }.toFloat() / img.v.size
        return light > 0.55f && dark in 0.02f..0.30f
    }

    /**
     * A photo as a hologram relief: a glowing wire grid whose height follows the picture's
     * brightness, like a 3D scan of it. Fits in about -1..1 on every side.
     */
    fun relief(img: GrayImage, name: String = "Your picture", cols: Int = 40): Model {
        val aspect = img.h.toFloat() / img.w
        val rows = max(8, (cols * aspect).toInt()).coerceAtMost(56)
        val sx = 2f / cols
        val sz = 2f * aspect / rows
        val half = aspect
        fun height(c: Int, r: Int): Float {
            // Average a small patch so noise doesn't spike.
            val x0 = c * img.w / cols; val y0 = r * img.h / rows
            var s = 0f; var n = 0
            for (dy in 0..1) for (dx in 0..1) { s += img[x0 + dx, y0 + dy]; n++ }
            return (s / n) * 0.55f
        }
        val pt = Array(rows + 1) { r -> Array(cols + 1) { c -> p(-1f + c * sx, height(min(c, cols - 1), min(r, rows - 1)) - 0.2f, -half + r * sz) } }
        val lines = mutableListOf<Edge>()
        for (r in 0..rows) for (c in 0 until cols) lines += Edge(pt[r][c], pt[r][c + 1])
        val across = mutableListOf<Edge>()
        for (c in 0..cols) for (r in 0 until rows) across += Edge(pt[r][c], pt[r + 1][c])
        val frame = listOf(
            Edge(p(-1f, -0.25f, -half), p(1f, -0.25f, -half)), Edge(p(1f, -0.25f, -half), p(1f, -0.25f, half)),
            Edge(p(1f, -0.25f, half), p(-1f, -0.25f, half)), Edge(p(-1f, -0.25f, half), p(-1f, -0.25f, -half)),
        )
        return Model("picture-${System.nanoTime()}", name, listOf(
            Part("RIDGES", lines, p(0f, 0.6f, 0f)),
            Part("GRID", across, p(0f, 0.25f, 0f)),
            Part("BASE", frame, p(0f, -0.5f, 0f)),
        ))
    }

    /**
     * A floor plan as a 3D model: the dark lines become walls standing up from the floor, so a
     * flat drawing turns into rooms you can walk around with your fingers.
     */
    fun floorPlan(img: GrayImage, name: String = "Your floor", cols: Int = 64, wallHeight: Float = 0.45f): Model {
        val aspect = img.h.toFloat() / img.w
        val rows = max(8, (cols * aspect).toInt()).coerceAtMost(96)
        val cw = 2f / cols
        val ch = 2f * aspect / rows
        val wall = Array(rows) { r -> BooleanArray(cols) { c ->
            val x0 = c * img.w / cols; val y0 = r * img.h / rows
            val x1 = max(x0 + 1, (c + 1) * img.w / cols); val y1 = max(y0 + 1, (r + 1) * img.h / rows)
            var darkest = 1f
            for (y in y0 until y1) for (x in x0 until x1) darkest = min(darkest, img[x, y])
            darkest < 0.4f
        } }
        val y0 = -0.35f
        val y1 = y0 + wallHeight
        val walls = mutableListOf<Edge>()
        // Horizontal runs of wall cells become long wall boxes; single cells left over join vertical runs.
        val used = Array(rows) { BooleanArray(cols) }
        fun boxEdges(x0: Float, z0: Float, x1: Float, z1: Float) {
            val bottom = listOf(p(x0, y0, z0), p(x1, y0, z0), p(x1, y0, z1), p(x0, y0, z1))
            val top = bottom.map { p(it.x, y1, it.z) }
            for (i in 0..3) { walls += Edge(top[i], top[(i + 1) % 4]); walls += Edge(bottom[i], bottom[(i + 1) % 4]) }
            for (i in 0..3) walls += Edge(bottom[i], top[i])
        }
        for (r in 0 until rows) {
            var c = 0
            while (c < cols) {
                if (!wall[r][c]) { c++; continue }
                var e = c
                while (e + 1 < cols && wall[r][e + 1]) e++
                if (e - c >= 2) {
                    for (k in c..e) used[r][k] = true
                    boxEdges(-1f + c * cw, -aspect + r * ch, -1f + (e + 1) * cw, -aspect + (r + 1) * ch)
                }
                c = e + 1
            }
        }
        for (c in 0 until cols) {
            var r = 0
            while (r < rows) {
                if (!wall[r][c] || used[r][c]) { r++; continue }
                var e = r
                while (e + 1 < rows && wall[e + 1][c] && !used[e + 1][c]) e++
                if (e - r >= 1) boxEdges(-1f + c * cw, -aspect + r * ch, -1f + (c + 1) * cw, -aspect + (e + 1) * ch)
                r = e + 1
            }
        }
        // Keep it light enough to draw smoothly: thin out if a busy drawing made too many walls.
        val kept = if (walls.size > 4000) walls.filterIndexed { i, _ -> i % (walls.size / 4000 + 1) == 0 } else walls
        val floor = mutableListOf<Edge>()
        val lines = 10
        for (i in 0..lines) {
            val x = -1f + 2f * i / lines; val z = -aspect + 2f * aspect * i / lines
            floor += Edge(p(x, y0, -aspect), p(x, y0, aspect))
            floor += Edge(p(-1f, y0, z), p(1f, y0, z))
        }
        return Model("floor-${System.nanoTime()}", name, listOf(
            Part("WALLS", kept, p(0f, 0.55f, 0f)),
            Part("FLOOR", floor, p(0f, -0.45f, 0f)),
        ))
    }

    /** Picks the right kind for the owner's words, or guesses from the picture. */
    fun build(img: GrayImage, kind: String, name: String? = null): Model = when {
        kind == "plan" || (kind == "auto" && looksLikePlan(img)) -> floorPlan(img, name ?: "Your floor")
        else -> relief(img, name ?: "Your picture")
    }
}

/** One hand from the camera: thumb tip, index tip, wrist and middle knuckle, 0..1 across the picture. */
data class HandPose(val thumbX: Float, val thumbY: Float, val indexX: Float, val indexY: Float, val wristX: Float, val wristY: Float, val knuckleX: Float, val knuckleY: Float) {
    /** Hand size, so a pinch is judged the same near or far from the camera. */
    val size: Float get() = hypot(knuckleX - wristX, knuckleY - wristY).coerceAtLeast(0.02f)
    val pinched: Boolean get() = hypot(thumbX - indexX, thumbY - indexY) / size < 0.35f
    val pinchX: Float get() = (thumbX + indexX) / 2
    val pinchY: Float get() = (thumbY + indexY) / 2
}

sealed class AirMove {
    /** One hand pinching and moving: turn the model. */
    data class Turn(val dx: Float, val dy: Float) : AirMove()
    /** Two hands pinching: pull apart to zoom in, together to zoom out. */
    data class Zoom(val factor: Float) : AirMove()
    data object Grab : AirMove()
    data object Release : AirMove()
}

/**
 * Air gestures: pinch the hologram with thumb and finger to grab it, move your hand to turn it,
 * pinch with both hands and spread them to zoom. Steady by design: small shakes are ignored.
 */
class AirHands {
    private var lastX = 0f; private var lastY = 0f
    private var lastSpread = 0f
    private var holding = 0
    private var misses = 0

    fun feed(hands: List<HandPose>): List<AirMove> {
        val pinching = hands.filter { it.pinched }
        val out = mutableListOf<AirMove>()
        when {
            pinching.size >= 2 -> {
                val a = pinching[0]; val b = pinching[1]
                val spread = hypot(a.pinchX - b.pinchX, a.pinchY - b.pinchY)
                if (holding == 2 && lastSpread > 0.02f) {
                    val f = spread / lastSpread
                    if (abs(f - 1f) > 0.01f) out += AirMove.Zoom(f.coerceIn(0.8f, 1.25f))
                } else if (holding == 0) out += AirMove.Grab
                lastSpread = spread; holding = 2; misses = 0
            }
            pinching.size == 1 -> {
                val h = pinching[0]
                if (holding == 1) {
                    val dx = h.pinchX - lastX; val dy = h.pinchY - lastY
                    if (abs(dx) > 0.004f || abs(dy) > 0.004f) out += AirMove.Turn(dx, dy)
                } else if (holding == 0) out += AirMove.Grab
                lastX = h.pinchX; lastY = h.pinchY; holding = 1; misses = 0
            }
            else -> if (holding != 0 && ++misses >= 3) { holding = 0; misses = 0; out += AirMove.Release }
        }
        return out
    }
}

/**
 * The TV setting itself up: find a Sony TV on the Wi-Fi (SSDP), then pair with the 4-digit PIN
 * the TV shows on screen, so no pre-shared key has to be typed in.
 */
object TvSetup {
    const val SSDP_HOST = "239.255.255.250"
    const val SSDP_PORT = 1900
    val searchTargets = listOf("urn:schemas-sony-com:service:ScalarWebAPI:1", "urn:schemas-sony-com:service:IRCC:1", "urn:dial-multiscreen-org:service:dial:1")

    fun search(st: String) = "M-SEARCH * HTTP/1.1\r\nHOST: $SSDP_HOST:$SSDP_PORT\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\n\r\n"

    data class Found(val host: String, val location: String, val server: String, val sony: Boolean)

    /** Reads one SSDP answer. */
    fun parse(reply: String, from: String): Found? {
        val headers = reply.split("\r\n", "\n").mapNotNull { l -> l.indexOf(':').takeIf { it > 0 }?.let { l.substring(0, it).trim().lowercase() to l.substring(it + 1).trim() } }.toMap()
        val location = headers["location"] ?: return null
        val server = headers["server"].orEmpty()
        val st = headers["st"].orEmpty()
        val sony = st.contains("sony", true) || server.contains("sony", true) || server.contains("bravia", true)
        return Found(from, location, server, sony)
    }

    /** The best TV among answers: a Sony first, one per address. */
    fun pick(found: List<Found>): Found? = found.distinctBy { it.host }.sortedByDescending { it.sony }.firstOrNull()

    fun registerBody(clientId: String): JsonObject = buildJsonObject {
        put("method", "actRegister"); put("id", 8); put("version", "1.0")
        put("params", buildJsonArray {
            add(buildJsonObject { put("clientid", clientId); put("nickname", "JARVIS"); put("level", "private") })
            add(buildJsonArray { add(buildJsonObject { put("value", "yes"); put("function", "WOL") }) })
        })
    }

    sealed class Pairing {
        /** The TV now shows a PIN; ask the owner to read it out. */
        data object ShowsPin : Pairing()
        /** Paired: keep [auth] as the TV code (a cookie). */
        data class Paired(val auth: String) : Pairing()
        data class Failed(val reason: String) : Pairing()
    }

    /** Step 1 with no [pin]: the TV puts a PIN on screen. Step 2 with the PIN: paired. */
    suspend fun pair(host: String, clientId: String, pin: String?, http: OkHttpClient = BraviaTv.defaultClient): Pairing = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val b = Request.Builder().url("http://$host/sony/accessControl")
            .post(registerBody(clientId).toString().toRequestBody("application/json; charset=UTF-8".toMediaType()))
        if (pin != null) b.header("Authorization", okhttp3.Credentials.basic("", pin.filter { it.isDigit() }))
        runCatching {
            http.newCall(b.build()).execute().use { r ->
                val cookie = r.headers("Set-Cookie").map { it.substringBefore(';') }.firstOrNull { it.startsWith("auth=") }
                when {
                    cookie != null -> Pairing.Paired("cookie:$cookie")
                    r.code == 401 && pin == null -> Pairing.ShowsPin
                    r.code == 401 -> Pairing.Failed("the TV didn't accept that PIN")
                    r.isSuccessful && pin == null -> Pairing.ShowsPin
                    else -> Pairing.Failed("the TV answered ${r.code}")
                }
            }
        }.getOrElse { Pairing.Failed("I couldn't reach the TV at $host") }
    }

    /** "one two three four" or "1 2 3 4" into "1234". */
    fun pinFrom(text: String): String? {
        val words = mapOf("zero" to "0", "oh" to "0", "one" to "1", "two" to "2", "to" to "2", "too" to "2", "three" to "3", "four" to "4", "for" to "4", "five" to "5", "six" to "6", "seven" to "7", "eight" to "8", "nine" to "9")
        val digits = text.lowercase().split(Regex("""[^a-z0-9]+""")).joinToString("") { w -> words[w] ?: w.filter { it.isDigit() } }
        return digits.takeIf { it.length == 4 }
    }
}
