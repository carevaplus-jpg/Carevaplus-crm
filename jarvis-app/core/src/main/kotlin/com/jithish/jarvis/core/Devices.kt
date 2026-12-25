package com.jithish.jarvis.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * 0.7.0: JARVIS controls the owner's own devices on the home Wi-Fi. Only addresses on the
 * local network are ever contacted, and each device needs its own code set by the owner.
 */
object Lan {
    /** True for home-network addresses (10.x, 172.16-31.x, 192.168.x) and names ending .local. */
    fun isLocal(host: String): Boolean {
        val h = host.trim().lowercase()
        if (h.endsWith(".local")) return true
        val parts = h.split(".").mapNotNull { it.toIntOrNull() }
        if (parts.size != 4 || parts.any { it !in 0..255 } || h.split(".").size != 4) return false
        return parts[0] == 10 || (parts[0] == 172 && parts[1] in 16..31) || (parts[0] == 192 && parts[1] == 168)
    }

    /** "192.168.1.20" or "192.168.1.20:8765" into host and port; null when it isn't a home address. */
    fun parse(address: String, defaultPort: Int): Pair<String, Int>? {
        val a = address.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
        if (a.isEmpty() || a.contains("/") || a.contains("@")) return null
        val host = a.substringBefore(":")
        val port = if (a.contains(":")) a.substringAfter(":").toIntOrNull() ?: return null else defaultPort
        if (port !in 1..65535 || !isLocal(host)) return null
        return host to port
    }
}

/**
 * The owner's Sony Bravia / Google TV, through Sony's own "IP control" (Settings > Network >
 * Home network > IP control, with a pre-shared key). No app is needed on the TV.
 */
class BraviaTv(
    private val address: String,
    private val psk: String,
    private val http: OkHttpClient = defaultClient,
) : TvWay {
    private val base: String? = Lan.parse(address, 80)?.let { (h, p) -> "http://$h:$p" }
    private var codes: Map<String, String>? = null

    val configured: Boolean get() = base != null && psk.isNotBlank()

    /** The same, saying what came of it instead of only a sentence. */
    override suspend fun act(action: String, value: String): TvDone {
        var failed: Throwable? = null
        val said = run(action, value) { failed = it }
        val e = failed
        return when {
            !configured -> TvDone.Cant(said)
            e is BraviaError && e.code == 403 -> TvDone.NotPaired(said)
            e is java.net.SocketTimeoutException || e is java.net.ConnectException || e is java.net.NoRouteToHostException -> TvDone.NoAnswer(said)
            e != null -> TvDone.Refused(said)
            said.startsWith("I can't") || said.startsWith("I couldn't find") || said.endsWith("?") -> TvDone.Cant(said)
            else -> TvDone.Ok(said)
        }
    }

    /** Runs one TV command and returns a short sentence for JARVIS to say. */
    suspend fun run(action: String, value: String = "", failed: (Throwable) -> Unit = {}): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (base == null) return@withContext "Your TV's address isn't set. Add it in Settings, under Your devices."
        if (psk.isBlank()) return@withContext "Your TV's code isn't set. Add it in Settings, under Your devices."
        val a = action.trim().lowercase()
        runCatching {
            when (a) {
                "on", "power_on", "turn_on" -> rpc("system", "setPowerStatus", buildJsonObject { put("status", true) }).let { "Turning the TV on." }
                "off", "power_off", "turn_off", "standby" -> rpc("system", "setPowerStatus", buildJsonObject { put("status", false) }).let { "Turning the TV off." }
                "volume" -> {
                    val v = value.trim().lowercase()
                    val vol = when {
                        v == "up" -> "+3"; v == "down" -> "-3"
                        v.matches(Regex("""[+-]?\d{1,3}""")) -> v
                        else -> return@runCatching "What volume should the TV be?"
                    }
                    rpc("audio", "setAudioVolume", buildJsonObject { put("target", "speaker"); put("volume", vol) }, version = "1.0")
                    "TV volume ${if (vol.startsWith("+") || vol.startsWith("-")) if (vol.startsWith("+")) "up" else "down" else "set to $vol"}."
                }
                "mute", "unmute" -> rpc("audio", "setAudioMute", buildJsonObject { put("status", a == "mute") }).let { if (a == "mute") "TV muted." else "TV sound back on." }
                "open_app", "app" -> openApp(value)
                "status" -> status()
                else -> {
                    val key = Bravia.keyFor(a) ?: return@runCatching "I can't do \"$action\" on the TV yet."
                    sendKey(key)
                    Bravia.said(key)
                }
            }
        }.getOrElse { e -> failed(e); problem(e) }
    }

    private fun problem(e: Throwable): String = when {
        e is BraviaError && e.code == 403 -> if (psk.startsWith("cookie:")) "The TV forgot our pairing. Say \"set up my TV\" and I'll pair again." else "The TV didn't accept the code. Check the pre-shared key in the TV's IP control settings."
        e is BraviaError && e.code == 40005 -> "The TV is in standby; say \"turn on the TV\" first."
        e is java.net.SocketTimeoutException || e is java.net.ConnectException || e is java.net.NoRouteToHostException ->
            "I can't reach the TV. Check it's on the same Wi-Fi and that IP control is turned on."
        else -> "The TV didn't answer properly (${e.message?.take(80)})."
    }

    private fun status(): String {
        val r = rpc("system", "getPowerStatus", null)
        val st = ((r.firstOrNull() as? JsonObject)?.get("status") as? JsonPrimitive)?.content
        return if (st == "active") "The TV is on." else "The TV is in standby."
    }

    private fun openApp(name: String): String {
        if (name.isBlank()) return "Which app should I open on the TV?"
        val list = rpc("appControl", "getApplicationList", null)
        val apps = (list.firstOrNull() as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { o ->
            val title = (o["title"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val uri = (o["uri"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            title to uri
        }
        val pick = Bravia.bestApp(name, apps) ?: return "I couldn't find $name on the TV."
        rpc("appControl", "setActiveApp", buildJsonObject { put("uri", pick.second) })
        return "Opening ${pick.first} on the TV."
    }

    private fun sendKey(name: String) {
        val code = remoteCodes()[name] ?: Bravia.fallbackCodes[name] ?: throw IllegalStateException("no code for $name")
        val body = """<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:X_SendIRCC xmlns:u="urn:schemas-sony-com:service:IRCC:1"><IRCCCode>$code</IRCCCode></u:X_SendIRCC></s:Body></s:Envelope>"""
        val req = Request.Builder().url("$base/sony/IRCC")
            .auth()
            .header("SOAPACTION", "\"urn:schemas-sony-com:service:IRCC:1#X_SendIRCC\"")
            .post(body.toRequestBody("text/xml; charset=UTF-8".toMediaType())).build()
        http.newCall(req).execute().use { if (!it.isSuccessful) throw BraviaError(it.code, "IRCC ${it.code}") }
    }

    /** The TV's own list of remote buttons, read once. */
    private fun remoteCodes(): Map<String, String> {
        codes?.let { return it }
        val r = runCatching { rpc("system", "getRemoteControllerInfo", null) }.getOrNull() ?: return emptyMap()
        val list = (r.getOrNull(1) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { o ->
            val n = (o["name"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val v = (o["value"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            n to v
        }.toMap()
        codes = list
        return list
    }

    private fun rpc(service: String, method: String, params: JsonObject?, version: String = "1.0"): JsonArray {
        val body = buildJsonObject {
            put("method", method); put("id", 1); put("version", version)
            put("params", buildJsonArray { if (params != null) add(params) })
        }.toString()
        val req = Request.Builder().url("$base/sony/$service").auth()
            .post(body.toRequestBody("application/json; charset=UTF-8".toMediaType())).build()
        http.newCall(req).execute().use { resp ->
            if (resp.code == 403) throw BraviaError(403, "forbidden")
            val text = resp.body?.string().orEmpty()
            val o = runCatching { JarvisJson.parseToJsonElement(text) as JsonObject }.getOrNull() ?: throw BraviaError(resp.code, "bad reply")
            (o["error"] as? JsonArray)?.let { err -> throw BraviaError((err.firstOrNull() as? JsonPrimitive)?.content?.toIntOrNull() ?: -1, (err.getOrNull(1) as? JsonPrimitive)?.content ?: "error") }
            return (o["result"] as? JsonArray) ?: JsonArray(emptyList())
        }
    }

    /** A pre-shared key, or (1.1.0) the cookie from PIN pairing, stored as "cookie:auth=...". */
    private fun Request.Builder.auth(): Request.Builder =
        if (psk.startsWith("cookie:")) header("Cookie", psk.removePrefix("cookie:")) else header("X-Auth-PSK", psk)

    class BraviaError(val code: Int, message: String) : Exception(message)

    companion object {
        val defaultClient: OkHttpClient = OkHttpClient.Builder().connectTimeout(3, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).build()
    }
}

object Bravia {
    /** Words the owner or the model may use, mapped to the TV's own button names. */
    fun keyFor(action: String): String? = when (action.replace(" ", "_")) {
        "home" -> "Home"
        "back", "return" -> "Return"
        "up" -> "Up"; "down" -> "Down"; "left" -> "Left"; "right" -> "Right"
        "ok", "select", "enter", "confirm" -> "Confirm"
        "play" -> "Play"; "pause" -> "Pause"; "stop" -> "Stop"
        "next", "skip", "forward", "fast_forward" -> "Flash+"
        "previous", "rewind", "replay" -> "Flash-"
        "volume_up", "louder" -> "VolumeUp"; "volume_down", "quieter" -> "VolumeDown"
        "channel_up" -> "ChannelUp"; "channel_down" -> "ChannelDown"
        "input", "source" -> "Input"
        "netflix" -> "Netflix"
        "youtube" -> "YouTube"
        "guide" -> "GGuide"
        "subtitles", "captions" -> "SubTitle"
        else -> null
    }

    fun said(key: String) = when (key) {
        "Home" -> "Going to the TV's home screen."
        "Return" -> "Back on the TV."
        "Confirm" -> "Selected."
        "Play" -> "Playing on the TV."; "Pause" -> "Paused the TV."
        "VolumeUp" -> "TV volume up."; "VolumeDown" -> "TV volume down."
        else -> "Done on the TV."
    }

    /** Codes that are the same on Sony TVs, used when the TV doesn't list its own. */
    val fallbackCodes = mapOf(
        "Home" to "AAAAAQAAAAEAAABgAw==",
        "Return" to "AAAAAgAAAJcAAAAjAw==",
        "Up" to "AAAAAQAAAAEAAAB0Aw==",
        "Down" to "AAAAAQAAAAEAAAB1Aw==",
        "Left" to "AAAAAQAAAAEAAAA0Aw==",
        "Right" to "AAAAAQAAAAEAAAAzAw==",
        "Confirm" to "AAAAAQAAAAEAAABlAw==",
        "VolumeUp" to "AAAAAQAAAAEAAAASAw==",
        "VolumeDown" to "AAAAAQAAAAEAAAATAw==",
        "Mute" to "AAAAAQAAAAEAAAAUAw==",
    )

    /** The TV app that best matches what the owner said. */
    fun bestApp(name: String, apps: List<Pair<String, String>>): Pair<String, String>? {
        val n = name.trim().lowercase()
        return apps.firstOrNull { it.first.lowercase() == n }
            ?: apps.firstOrNull { it.first.lowercase().startsWith(n) }
            ?: apps.firstOrNull { it.first.lowercase().contains(n) }
            ?: apps.firstOrNull { n.contains(it.first.lowercase()) && it.first.length >= 3 }
    }
}

/**
 * The owner's Windows computer, through the small "JARVIS PC Link" program they run on it
 * (jarvis-pc-link.ps1). It accepts only a fixed list of commands, and only with the code it
 * showed when it first started.
 */
class PcLink(
    private val address: String,
    private val code: String,
    private val http: OkHttpClient = BraviaTv.defaultClient,
) {
    private val base: String? = Lan.parse(address, DEFAULT_PORT)?.let { (h, p) -> "http://$h:$p" }

    val configured: Boolean get() = base != null && code.isNotBlank()

    suspend fun run(action: String, value: String = ""): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (base == null) return@withContext "Your computer's address isn't set. Add it in Settings, under Your devices."
        if (code.isBlank()) return@withContext "Your computer's code isn't set. Add it in Settings, under Your devices."
        val a = action.trim().lowercase().replace(" ", "_")
        if (a !in ACTIONS) return@withContext "I can't do \"$action\" on your computer yet."
        val body = buildJsonObject { put("action", a); put("value", value.take(500)) }.toString()
        runCatching {
            val req = Request.Builder().url("$base/jarvis").header("X-Jarvis-Code", code)
                .post(body.toRequestBody("application/json; charset=UTF-8".toMediaType())).build()
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val said = runCatching { ((JarvisJson.parseToJsonElement(text) as JsonObject)["say"] as? JsonPrimitive)?.content }.getOrNull()
                when {
                    resp.code == 401 -> "Your computer didn't accept the code. Check the code JARVIS PC Link shows."
                    !resp.isSuccessful -> said ?: "Your computer said no (${resp.code})."
                    else -> said ?: "Done on your computer."
                }
            }
        }.getOrElse { e ->
            if (e is java.net.SocketTimeoutException || e is java.net.ConnectException || e is java.net.NoRouteToHostException)
                "I can't reach your computer. Check JARVIS PC Link is running and the computer is on the same Wi-Fi."
            else "Your computer didn't answer properly (${e.message?.take(80)})."
        }
    }

    companion object {
        const val DEFAULT_PORT = 8765
        /** Everything PC Link can do. Shutting down and restarting ask the owner first, on the phone. */
        val ACTIONS = setOf(
            "ping", "lock", "sleep", "shutdown", "restart", "cancel_shutdown", "volume_up", "volume_down", "mute",
            "play_pause", "next", "previous", "open_url", "open_app", "search", "show_desktop", "screenshot", "battery", "say",
            // 0.9.0
            "find_files", "open_file", "type_text", "clipboard", "active_window",
        )
        val NEEDS_YES = setOf("shutdown", "restart")
    }
}
