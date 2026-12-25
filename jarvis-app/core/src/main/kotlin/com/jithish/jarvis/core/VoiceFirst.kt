package com.jithish.jarvis.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * 0.8.0: voice-first JARVIS. The pieces here are plain Kotlin so they can be tested on a
 * computer: the OpenJarvis server link, the plug-in voice engines, what JARVIS says when a
 * message or call comes in, and finding files by name.
 */

/** How JARVIS talks when voice is the main way in. All lines are original. */
object VoiceFirst {
    /** Extra system-prompt lines for voice-first replies: answer first, short, spoken. */
    fun promptLines(address: String): String {
        val a = address.ifBlank { "sir" }
        return buildString {
            appendLine("You are heard, not read. Lead with the answer in the first few words, then stop. Most replies are one sentence, two at most, under about 35 words, unless $a asks for detail.")
            appendLine("Never say you are an AI model, never explain your steps, never read out links, lists or symbols. Say numbers the way people say them.")
            appendLine("When you act, confirm in a few words once it's done (\"Done, $a.\", \"Opening it now.\"). When something fails, say what failed in one line and offer the next best step.")
            appendLine("Keep a calm, dry, quietly witty British composure. One understated remark is fine when the moment is light; never two.")
            appendLine("If a request is ambiguous, pick the sensible reading, do it, and say which in a few words rather than asking.")
        }.trim()
    }

    /** Short lines JARVIS can say the instant it's woken. Made into sound ahead of time, so they play with no delay. */
    fun quickLines(address: String): List<String> {
        val a = address.ifBlank { "sir" }
        return listOf("Yes, $a?", "$a?".replaceFirstChar { it.uppercase() }, "At your service, $a.", "Listening, $a.", "Go ahead, $a.", "Done, $a.", "One moment, $a.")
    }

    /** Silence lengths for the speech recognizer: shorter in quick turn-taking, so answers start sooner. */
    fun silenceMillis(quick: Boolean, shortAnswer: Boolean): Pair<Long, Long> = when {
        quick && shortAnswer -> 650L to 500L
        quick -> 900L to 700L
        shortAnswer -> 900L to 700L
        else -> 1400L to 1100L
    }
}

/**
 * The owner's OpenJarvis server (openjarvis.stanford.edu): `jarvis serve` gives an
 * OpenAI-style API at /v1. JARVIS uses it as its brain when it's reachable.
 */
object OpenJarvisLink {
    const val DEFAULT_PORT = 8000

    /**
     * Turns what the owner typed ("192.168.1.20", "192.168.1.20:8000", "https://jarvis.example.com")
     * into the API base ending in /v1, or null when it isn't an address JARVIS may use.
     * Plain http is only allowed inside the home network or a Tailscale network, so nothing
     * goes over the internet unencrypted.
     */
    fun baseUrl(typed: String): String? {
        var t = typed.trim().trimEnd('/')
        if (t.isEmpty() || t.contains(" ") || t.contains("@")) return null
        val https = t.startsWith("https://")
        val http = t.startsWith("http://")
        t = t.removePrefix("https://").removePrefix("http://")
        val hostPort = t.substringBefore("/")
        val path = t.substringAfter("/", "").trimEnd('/')
        val host = hostPort.substringBefore(":").lowercase()
        if (host.isEmpty()) return null
        val port = if (hostPort.contains(":")) hostPort.substringAfter(":").toIntOrNull() ?: return null else null
        if (port != null && port !in 1..65535) return null
        val private = isPrivate(host)
        val scheme = when {
            https -> "https"
            http -> if (private) "http" else return null
            private -> "http"
            else -> "https"
        }
        val p = port ?: if (scheme == "http") DEFAULT_PORT else null
        val base = "$scheme://$host" + (p?.let { ":$it" } ?: "")
        val withPath = if (path.isEmpty()) "$base/v1" else if (path.endsWith("v1")) "$base/$path" else "$base/$path/v1"
        return withPath
    }

    /** Home network, this phone, or a Tailscale network (100.64.0.0/10 or a *.ts.net name). */
    fun isPrivate(host: String): Boolean {
        val h = host.lowercase()
        if (Lan.isLocal(h) || h == "localhost" || h == "127.0.0.1" || h.endsWith(".ts.net")) return true
        val parts = h.split(".").mapNotNull { it.toIntOrNull() }
        return parts.size == 4 && parts[0] == 100 && parts[1] in 64..127
    }

    /** Model names from a GET /v1/models reply, the server's own pick first. */
    fun models(json: String): List<String> = runCatching {
        val root = JarvisJson.parseToJsonElement(json) as JsonObject
        (root["data"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.get("id")?.let { id -> (id as? JsonPrimitive)?.contentOrNull } }.orEmpty()
    }.getOrDefault(emptyList())

    /** What to tell the owner after a test. */
    fun describe(code: Int, models: List<String>): String = when {
        code == 200 && models.isNotEmpty() -> "Connected. Your server offers ${models.size} model${if (models.size == 1) "" else "s"}; JARVIS will use ${models.first()}."
        code == 200 -> "Connected, but the server listed no models. Run \"jarvis model pull\" on it."
        code == 401 || code == 403 -> "The server turned the key down. Check the key in this card."
        code == 404 -> "Something answered, but it isn't an OpenJarvis server. Check the port (usually 8000)."
        code == -1 -> "I couldn't reach it. Check the computer is on, \"jarvis serve --host 0.0.0.0\" is running, and the phone is on the same Wi-Fi."
        else -> "The server answered with error $code."
    }
}

/** Which voice JARVIS speaks with. */
enum class VoiceEngine(val id: String, val label: String) {
    PHONE("phone", "Phone voice"),
    NEURAL("neural", "On the phone"),
    ELEVENLABS("elevenlabs", "ElevenLabs"),
    SERVER("server", "My voice server");

    companion object {
        fun of(id: String) = entries.firstOrNull { it.id == id } ?: NEURAL
    }
}

/** One request for speech from a cloud voice: where it goes, its headers and body, and the sound it returns. */
data class SpeechRequest(val url: String, val headers: Map<String, String>, val body: JsonObject, val sampleRate: Int)

/**
 * Plug-in cloud voices. Both return raw 16-bit mono PCM, which JARVIS plays as it arrives, so
 * the first word is heard before the sentence has finished downloading.
 */
object CloudVoices {
    /** ElevenLabs' fastest model, made for live conversation. */
    const val ELEVEN_FAST_MODEL = "eleven_flash_v2_5"

    fun eleven(text: String, voiceId: String, key: String, model: String = ELEVEN_FAST_MODEL, speed: Float = 1f): SpeechRequest? {
        val id = voiceId.trim()
        if (id.isEmpty() || key.isBlank() || !id.all { it.isLetterOrDigit() }) return null
        return SpeechRequest(
            url = "https://api.elevenlabs.io/v1/text-to-speech/$id/stream?output_format=pcm_22050&optimize_streaming_latency=3",
            headers = mapOf("xi-api-key" to key.trim(), "Accept" to "audio/pcm"),
            body = buildJsonObject {
                put("text", text)
                put("model_id", model.ifBlank { ELEVEN_FAST_MODEL })
                putJsonObject("voice_settings") {
                    put("stability", 0.55); put("similarity_boost", 0.8); put("speed", speed.coerceIn(0.7f, 1.2f).toDouble())
                }
            },
            sampleRate = 22050,
        )
    }

    /**
     * Any OpenAI-style speech server (/v1/audio/speech), for example Kokoro-FastAPI or a voice the
     * owner runs next to OpenJarvis. Returns 24 kHz PCM.
     */
    fun server(text: String, baseTyped: String, voice: String, key: String, model: String = "tts-1", speed: Float = 1f): SpeechRequest? {
        val base = OpenJarvisLink.baseUrl(baseTyped) ?: return null
        return SpeechRequest(
            url = "$base/audio/speech",
            headers = buildMap { if (key.isNotBlank()) put("Authorization", "Bearer ${key.trim()}") },
            body = buildJsonObject {
                put("model", model.ifBlank { "tts-1" })
                put("voice", voice.ifBlank { "bm_george" })
                put("input", text)
                put("response_format", "pcm")
                put("speed", speed.coerceIn(0.7f, 1.5f).toDouble())
            },
            sampleRate = 24000,
        )
    }

    /** Plain words for a failed voice request. */
    fun problem(code: Int): String = when (code) {
        401 -> "the voice key was turned down"
        402, 429 -> "the voice service's limit is used up"
        404 -> "that voice wasn't found"
        -1 -> "the voice service couldn't be reached"
        else -> "the voice service answered with error $code"
    }
}

/** A notification as the phone shows it. */
data class Incoming(
    val app: String,
    val packageName: String,
    val title: String,
    val text: String,
    val category: String? = null,
    val ongoing: Boolean = false,
)

/**
 * 0.8.0: what JARVIS says out loud when something arrives, like a calm butler at the door.
 * Only calls and messages are announced, and on a locked phone only who it's from.
 */
object Announcer {
    private val messaging = setOf(
        "com.whatsapp", "com.whatsapp.w4b", "com.google.android.apps.messaging", "com.samsung.android.messaging",
        "org.telegram.messenger", "com.instagram.android", "com.google.android.gm", "com.microsoft.office.outlook",
        "com.facebook.orca", "com.Slack", "org.thoughtcrime.securesms",
    )
    private val dialers = setOf("com.google.android.dialer", "com.samsung.android.incallui", "com.android.incallui", "com.android.server.telecom")
    /** Bank and payment apps: never read out, whatever the setting. */
    private val financial = listOf("bank", "pay", "upi", "wallet", "paytm", "phonepe", "gpay", "card", "hdfc", "icici", "sbi", "axis", "kotak")
    private val codeLike = Regex("""\b\d{4,8}\b""")

    /**
     * What to say, or null to stay quiet. [readText] says the message itself too (the owner's
     * choice, only when the phone is unlocked). One-time codes are never read out.
     */
    fun line(n: Incoming, address: String, readText: Boolean, unlocked: Boolean): String? {
        val a = address.ifBlank { "sir" }
        val pkg = n.packageName.lowercase()
        if (financial.any { pkg.contains(it) }) return null
        val who = n.title.trim().take(40)
        if (n.category == "call" || pkg in dialers) {
            if (!n.text.contains("incoming", true) && !n.text.contains("calling", true) && n.category != "call") return null
            return if (who.isBlank()) "$a, a call is coming in.".cap() else "$a, $who is calling.".cap()
        }
        if (pkg !in messaging || n.ongoing || who.isBlank()) return null
        // Group summaries like "5 new messages" say nothing useful.
        if (Regex("""^\d+ (new )?messages?$""", RegexOption.IGNORE_CASE).matches(n.text.trim())) return null
        val head = "$a, a ${n.app} from $who.".cap()
        val body = n.text.trim()
        if (!readText || !unlocked || body.isBlank() || codeLike.containsMatchIn(body) || body.contains("otp", true) || body.contains("code", true)) return head
        return "$head They say: ${body.take(160)}"
    }

    private fun String.cap() = replaceFirstChar { it.uppercase() }

    /** Several at once become one line, so JARVIS doesn't talk over itself. */
    fun batch(lines: List<String>, address: String): String? = when (lines.size) {
        0 -> null
        1 -> lines.first()
        else -> "${address.ifBlank { "sir" }.replaceFirstChar { it.uppercase() }}, ${lines.size} new messages. The latest: ${lines.last().substringAfter(", ").replaceFirstChar { it.lowercase() }}"
    }
}

/** One file on the phone. */
data class PhoneFile(val name: String, val path: String, val sizeBytes: Long, val modifiedMillis: Long, val mime: String)

/** 0.8.0: finding the owner's files by what they call them. */
object FileFinder {
    private val textTypes = setOf("txt", "md", "csv", "json", "xml", "html", "htm", "log", "kt", "java", "py", "js", "ts", "yaml", "yml", "ini", "srt")

    fun words(q: String) = q.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 && it !in Tokens.stop && it !in setOf("file", "files", "my", "the", "document", "doc", "pdf", "find", "open", "show") }

    /** Best matches first: more matching words, then newer. */
    fun rank(files: List<PhoneFile>, query: String, kind: String = "", limit: Int = 8): List<PhoneFile> {
        val ws = words(query)
        val ext = kind.lowercase().trim().removePrefix(".")
        return files.asSequence()
            .filter { ext.isEmpty() || it.name.lowercase().endsWith(".$ext") || it.mime.contains(ext) }
            .map { f -> f to ws.count { w -> f.name.lowercase().contains(w) } }
            .filter { (_, hits) -> ws.isEmpty() || hits > 0 }
            .sortedWith(compareByDescending<Pair<PhoneFile, Int>> { it.second }.thenByDescending { it.first.modifiedMillis })
            .map { it.first }.take(limit).toList()
    }

    fun isText(name: String) = name.substringAfterLast('.', "").lowercase() in textTypes

    /** A short spoken list. */
    fun describe(found: List<PhoneFile>, now: Long = System.currentTimeMillis()): String {
        if (found.isEmpty()) return "No file matched."
        fun age(f: PhoneFile): String {
            val days = ((now - f.modifiedMillis) / 86_400_000L).coerceAtLeast(0)
            return when (days) { 0L -> "today"; 1L -> "yesterday"; in 2..13 -> "$days days ago"; else -> "${days / 7} weeks ago" }
        }
        return found.take(5).mapIndexed { i, f -> "${i + 1}. ${f.name} (${age(f)})" }.joinToString("; ")
    }
}
