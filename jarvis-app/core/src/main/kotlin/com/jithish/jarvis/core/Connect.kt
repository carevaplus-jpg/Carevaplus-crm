package com.jithish.jarvis.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/*
 * 3.0.0: the owner's other apps. Each one says honestly how JARVIS gets in: a key the owner makes,
 * a sign-in on the service's own page, the phone's own calendar, or working the app on the screen
 * as a person would. Keys and sign-ins stay encrypted on the phone.
 */

/** How JARVIS works in an app. */
enum class Way { PHONE, KEY, SIGN_IN, APP,
    /** 3.2.0: the owner's ChatGPT plan, by signing in on OpenAI's page. */ PLAN,
    /** 3.2.0: JARVIS opens the app with everything ready and the owner presses send, because the company doesn't let other apps work inside it. */ HAND }

data class AppCard(
    val id: String, val name: String,
    val ways: List<Way>,
    /** What JARVIS can do there, in one line. */
    val can: String,
    /** What the owner has to do, step by step; empty when nothing. */
    val steps: List<String> = emptyList(),
    val cost: String = "",
    /** Where the owner makes the key. */
    val page: String = "",
    val keyName: String = "Key",
    /** The app's packages on Android, likeliest first. */
    val packages: List<String> = emptyList(),
    val honest: String = "",
    /** 3.2.0: what the connection uses: a plan, a free account, or the app on this phone. */
    val uses: String = "",
    /** The words on its one button; empty when there's nothing to press. */
    val start: String = "",
    /** The way with a key, kept out of sight until asked for: steps, and what it costs. */
    val keySteps: List<String> = emptyList(),
)

/** Apps whose terms don't let JARVIS read, type or tap inside them. It may open them, and leaves the rest to the owner. */
object HandsOff {
    private val apps = mapOf("com.anthropic.claude" to "Claude", "com.openai.chatgpt" to "ChatGPT", "com.figma.mirror" to "Figma")
    fun name(pkg: String): String? = apps[pkg.trim()]
    fun why(name: String) = "$name doesn't let other apps work inside it, so that part is yours."
}

object Apps {
    const val CANVA_MCP = "https://api.canva.com/connect/v1/mcp"
    const val RETURN = "http://127.0.0.1:8917/jarvis"

    const val ELEVEN_MCP = "https://api.elevenlabs.io/v1/mcp"

    val all = listOf(
        AppCard("calendar", "Calendar", listOf(Way.PHONE), "Reads your days, adds, moves and removes events.", listOf("Tap Allow. That's all."), "Free", uses = "The calendar already on this phone", start = "Allow", honest = "Google, Samsung and Outlook calendars you've added to this phone all work."),
        AppCard("chatgpt", "ChatGPT", listOf(Way.PLAN, Way.HAND, Way.KEY), "Thinks for JARVIS, and answers when you say \u201cask ChatGPT\u201d.", listOf("Tap Continue with ChatGPT.", "Sign in on OpenAI's own page and allow JARVIS.", "You come back here by yourself."), "Nothing extra. It counts towards your plan's weekly use, and stops there: JARVIS never buys credits.",
            "https://platform.openai.com/api-keys", packages = listOf("com.openai.chatgpt"), honest = "Needs ChatGPT Plus or Pro. JARVIS can't see your chats, memories or password.", uses = "Your ChatGPT plan", start = "Continue with ChatGPT",
            keySteps = listOf("Only if you'd rather pay OpenAI for each use, apart from your plan.", "Make a key on the OpenAI page and paste it here.")),
        AppCard("claude", "Claude", listOf(Way.HAND, Way.KEY), "Opens Claude with your question ready. You press send and read the answer there.", listOf("Nothing, if the Claude app is on this phone and signed in."), "Nothing extra", "https://platform.claude.com/settings/keys", packages = listOf("com.anthropic.claude"),
            honest = "Claude lets only its own apps sign in with a plan, and doesn't let other apps type or tap in it. So the send button is yours.", uses = "Your Claude plan, in the Claude app", start = "Try it",
            keySteps = listOf("Only if you want the answer spoken here. A key is paid for each use, apart from your Claude plan.", "Make a key in the Claude Console and paste it here.")),
        AppCard("gemini", "Gemini", listOf(Way.KEY, Way.APP), "Asks Gemini for you in its app and brings back the answer.", listOf("Nothing, if the Gemini app is on this phone and signed in."), "Nothing extra", "https://aistudio.google.com/apikey", packages = listOf("com.google.android.apps.bard"),
            honest = "Google doesn't let other apps sign in with a Gemini plan yet, so JARVIS uses the app itself.", uses = "Your Gemini plan or free account, in the Gemini app", start = "Try it",
            keySteps = listOf("Free with daily limits, and also gives JARVIS another brain. On the free key Google may use what's sent to improve its products.", "In Google AI Studio, tap Create API key, copy it and paste it here.")),
        AppCard("figma", "Figma", listOf(Way.KEY, Way.HAND), "Reads your files, exports pictures of designs, reads and writes comments.", listOf("In Figma on the web, open your account menu, Settings, Security.", "Under Personal access tokens, tap Generate new token. Allow file content, file metadata, current user, and comments (read and write).", "Copy it and paste it here. Once is enough."), "Nothing extra. A free or view-only seat gets about 20 file reads a month.",
            "https://www.figma.com/settings", "Access token", listOf("com.figma.mirror"), honest = "Figma has no sign-in for a personal app like this, only this token. Without it, JARVIS just opens Figma for you.", uses = "The Figma account you have", start = "Open Figma's page"),
        AppCard("elevenlabs", "ElevenLabs", listOf(Way.KEY, Way.SIGN_IN), "Turns text into a voice recording saved on your phone, lists your voices, and says how many credits are left.", listOf("Tap Sign in.", "Sign in on ElevenLabs' own page and allow JARVIS."), "Nothing extra. Recordings use the credits you already get each month.", "https://elevenlabs.io/app/settings/api-keys",
            uses = "The credits in your ElevenLabs plan", start = "Continue with ElevenLabs", honest = "JARVIS's own speaking voice still needs a key, because the sign-in doesn't cover live speech.",
            keySteps = listOf("Only for JARVIS's own speaking voice.", "On elevenlabs.io, open API Keys, tap Create Key, and paste it here.")),
        AppCard("canva", "Canva", listOf(Way.SIGN_IN, Way.APP), "Finds your designs, makes and edits new ones, and exports them.", listOf("Nothing, if the Canva app is on this phone and signed in."), "Nothing extra", "https://www.canva.com/developers/apps", "Client ID and secret", listOf("com.canva.editor"), uses = "Your Canva account, in the Canva app", start = "Try it",
            keySteps = listOf("A direct line that doesn't need the screen. Free, but it takes a few minutes on a computer, and Canva may want to review it first.", "On the Canva developer page, tap Create an app and choose Anyone on Canva.", "Open Outside Canva, turn on Canva MCP, and add this redirect: $RETURN", "Generate a secret, then paste the client ID and the secret here and tap Sign in.")),
        AppCard("adobe", "Adobe", listOf(Way.APP), "Works in Adobe Express, Lightroom, Photoshop and Acrobat on your screen.", listOf("Nothing, once an Adobe app is on this phone and signed in."), "Nothing extra", packages = listOf("com.adobe.spark.post", "com.adobe.psmobile", "com.adobe.lrmobile", "com.adobe.photoshopmobile", "com.adobe.reader", "com.adobe.scan.android"), uses = "Your Adobe plan, in its apps", start = "Try it", honest = "Adobe opens its own sign-in only to partners it picked."),
    )

    fun byId(id: String) = all.firstOrNull { it.id == id }
}

/** One service the owner added by its address (any MCP server). */
@Serializable data class ExtraApp(val id: String, val name: String, val url: String)

/** One thing a connected app can do, as the brain sees it. */
data class AppTool(val app: String, val name: String, val description: String, val schema: JsonObject) {
    val full get() = "${app}__$name".take(64)
    fun spec(): JsonObject = buildJsonObject { put("type", "function"); putJsonObject("function") { put("name", full); put("description", description.take(300)); put("parameters", schema.ifEmpty { buildJsonObject { put("type", "object"); putJsonObject("properties") {} } }) } }
}

/** What a connector says about itself after a real check. */
data class AppCheck(val ok: Boolean, val line: String)

/** The services with a plain web API. Each call goes only to that service's own address. */
class AppApis(private val http: OkHttpClient = McpClient.client, private val base: Map<String, String> = emptyMap(), /** Keeps a file in the phone's Downloads and says its name. */ private val keep: suspend (name: String, mime: String, bytes: ByteArray) -> String = { n, _, _ -> n }) {
    private fun at(app: String) = base[app] ?: when (app) { "figma" -> "https://api.figma.com"; "elevenlabs" -> "https://api.elevenlabs.io"; "claude" -> "https://api.anthropic.com"; "chatgpt" -> "https://api.openai.com"; else -> "https://generativelanguage.googleapis.com" }

    private class Reply(val code: Int, val bytes: ByteArray, val type: String) { val text get() = bytes.decodeToString(); val json get() = McpClient.obj(text) }

    private suspend fun send(app: String, key: String, path: String, body: JsonObject? = null): Reply = withContext(Dispatchers.IO) {
        val r = Request.Builder().url(if (path.startsWith("http")) path else at(app) + path)
        // The key goes only to the service it belongs to.
        if (!path.startsWith("http")) when (app) { "figma" -> r.header("X-Figma-Token", key); "elevenlabs" -> r.header("xi-api-key", key); "claude" -> { r.header("x-api-key", key); r.header("anthropic-version", "2023-06-01") }; else -> r.header("Authorization", "Bearer $key") }
        if (body != null) r.post(body.toString().toRequestBody("application/json".toMediaType()))
        try { http.newCall(r.build()).execute().use { Reply(it.code, it.body?.bytes() ?: ByteArray(0), it.header("Content-Type").orEmpty()) } } catch (e: java.io.IOException) { throw McpProblem("${Apps.byId(app)?.name ?: app} couldn't be reached") }
    }

    private fun why(app: String, r: Reply): String {
        val n = Apps.byId(app)?.name ?: app
        val said = r.json?.let { o -> (o["error"] as? JsonObject)?.str("message") ?: o.str("err") ?: (o["detail"] as? JsonObject)?.str("message") ?: o.str("message") }.orEmpty().take(160)
        return when {
            said.contains("credit", true) || said.contains("quota", true) -> "The $n account is out of credit. ${said.trimEnd('.')}."
            r.code == 401 || r.code == 403 && app != "elevenlabs" -> "$n didn't accept the key${if (r.code == 403) ", or it isn't allowed to do that" else ""}. Make a new one and paste it in Connections."
            r.code == 429 -> "$n says its limit is used up for now."
            else -> "$n said no${if (said.isBlank()) " (${r.code})" else ": $said"}."
        }
    }

    /** A real question to the service, so "Connected" always means it works. */
    suspend fun check(app: String, key: String): AppCheck = try {
        val r = when (app) { "figma" -> send(app, key, "/v1/me"); "elevenlabs" -> send(app, key, "/v1/user/subscription"); "claude" -> send(app, key, "/v1/models?limit=1"); "chatgpt" -> send(app, key, "/v1/models"); else -> send(app, key, "/v1beta/openai/models") }
        if (r.code == 200) AppCheck(true, when (app) { "figma" -> "Connected as ${r.json?.str("handle") ?: "you"}."; "elevenlabs" -> credits(r.json); else -> "The key works." })
        // A restricted ElevenLabs key can still speak.
        else if (app == "elevenlabs" && r.code == 401 && "missing_permissions" in r.text) AppCheck(true, "The key works, but it can't show your credits.")
        else AppCheck(false, why(app, r))
    } catch (e: McpProblem) { AppCheck(false, e.message!! + ".") }

    private fun credits(o: JsonObject?): String { val used = o?.str("character_count")?.toLongOrNull(); val all = o?.str("character_limit")?.toLongOrNull(); return if (used == null || all == null) "Connected." else "Connected: ${"%,d".format(java.util.Locale.ENGLISH, (all - used).coerceAtLeast(0))} of ${"%,d".format(java.util.Locale.ENGLISH, all)} credits left this month." }

    fun tools(app: String): List<AppTool> = when (app) {
        "figma" -> listOf(
            tool(app, "read_file", "Read a Figma file: its pages, frames and texts. Give the file's link.", "link" to "The Figma link", need = 1),
            tool(app, "export_picture", "Save a picture of a Figma design (or one frame of it) to the phone.", "link" to "The Figma link, with the frame selected if only one is wanted", "format" to "png, jpg, svg or pdf", need = 1),
            tool(app, "get_comments", "Read the comments on a Figma file.", "link" to "The Figma link", need = 1),
            tool(app, "post_comment", "Write a comment on a Figma file.", "link" to "The Figma link", "text" to "The comment", need = 2))
        "elevenlabs" -> listOf(
            tool(app, "create_recording", "Turn text into a spoken recording with ElevenLabs and save it as MP3 on the phone. Uses credits.", "text" to "What to say", "voice" to "A voice's name; empty for the owner's own JARVIS voice", need = 1),
            tool(app, "list_voices", "The owner's ElevenLabs voices."), tool(app, "get_credits", "How many ElevenLabs credits are left."))
        "claude", "chatgpt", "gemini" -> listOf(tool(app, "ask", "Ask ${Apps.byId(app)!!.name} something and get its answer. Use when the owner names ${Apps.byId(app)!!.name}.", "question" to "The whole question or text", need = 1))
        else -> emptyList()
    }

    private fun tool(app: String, name: String, about: String, vararg p: Pair<String, String>, need: Int = 0) = AppTool(app, name, about, buildJsonObject {
        put("type", "object"); putJsonObject("properties") { p.forEach { (n, d) -> putJsonObject(n) { put("type", "string"); put("description", d) } } }; put("required", buildJsonArray { p.take(need).forEach { add(JsonPrimitive(it.first)) } }) })

    suspend fun run(app: String, key: String, tool: String, a: JsonObject, voice: String = ""): String = try {
        when (app) {
            "figma" -> figma(key, tool, a); "elevenlabs" -> eleven(key, tool, a, voice)
            "claude" -> chat(app, key, "/v1/messages", buildJsonObject { put("model", CLAUDE); put("max_tokens", 1500); put("messages", ask(a)) }) { o -> (o["content"] as? JsonArray)?.objects()?.mapNotNull { it.str("text") }?.joinToString("\n") }
            "chatgpt" -> chat(app, key, "/v1/chat/completions", buildJsonObject { put("model", CHATGPT); put("messages", ask(a)) }, ::openAiText)
            "gemini" -> chat(app, key, "/v1beta/openai/chat/completions", buildJsonObject { put("model", Providers.GEMINI.defaultModels.first()); put("messages", ask(a)) }, ::openAiText)
            else -> "I don't know that app."
        }
    } catch (e: McpProblem) { "Failed: ${e.message}." }

    private fun ask(a: JsonObject) = buildJsonArray { add(buildJsonObject { put("role", "user"); put("content", a.str("question").orEmpty()) }) }
    private fun openAiText(o: JsonObject) = ((o["choices"] as? JsonArray)?.firstOrNull() as? JsonObject)?.let { (it["message"] as? JsonObject)?.str("content") }
    private suspend fun chat(app: String, key: String, path: String, body: JsonObject, text: (JsonObject) -> String?): String {
        val r = send(app, key, path, body)
        return if (r.code != 200) "Failed: ${why(app, r)}" else r.json?.let(text)?.takeIf { it.isNotBlank() }?.let { "${Apps.byId(app)!!.name} says: $it" } ?: "Failed: it gave an empty answer."
    }

    private suspend fun figma(key: String, tool: String, a: JsonObject): String {
        val link = a.str("link").orEmpty()
        val file = Regex("""figma\.com/(?:file|design|proto|board|slides)/([A-Za-z0-9]+)""").find(link)?.groupValues?.get(1) ?: link.trim().takeIf { it.matches(Regex("[A-Za-z0-9]{15,40}")) } ?: return "Which Figma file? I need its link: in Figma, tap Share and copy the link."
        val node = Regex("""node-id=([0-9]+)[-%:]?(?:3A)?([0-9]+)?""").find(link)?.let { it.groupValues[1] + ":" + it.groupValues[2] }
        return when (tool) {
            "read_file" -> { val r = send("figma", key, "/v1/files/$file?depth=3" + (node?.let { "&ids=$it" } ?: "")); if (r.code != 200) return "Failed: ${why("figma", r)}"
                val o = r.json!!; val out = StringBuilder("\"${o.str("name")}\", last changed ${o.str("lastModified")?.take(10)}.\n")
                fun walk(n: JsonObject, d: Int) { val type = n.str("type"); if (type != "DOCUMENT") out.append("  ".repeat(d)).append(type?.lowercase()).append(": ").append(n.str("name")).append(n.str("characters")?.let { " \"${it.take(120)}\"" }.orEmpty()).append('\n'); if (out.length < 5000) (n["children"] as? JsonArray)?.objects()?.forEach { walk(it, d + 1) } }
                (o["document"] as? JsonObject)?.let { walk(it, -1) }; out.toString() }
            "export_picture" -> { val f = a.str("format")?.lowercase()?.takeIf { it in setOf("png", "jpg", "svg", "pdf") } ?: "png"
                val id = node ?: run { val r = send("figma", key, "/v1/files/$file?depth=2"); if (r.code != 200) return "Failed: ${why("figma", r)}"; firstFrame(r.json) ?: return "That file has no frame to export." }
                val r = send("figma", key, "/v1/images/$file".let { p -> (at("figma") + p).toHttpUrl().newBuilder().addQueryParameter("ids", id).addQueryParameter("format", f).addQueryParameter("scale", if (f in setOf("svg", "pdf")) "1" else "2").build().let { u -> u.encodedPath + "?" + u.encodedQuery } })
                if (r.code != 200) return "Failed: ${why("figma", r)}"
                val url = ((r.json?.get("images") as? JsonObject)?.values?.firstOrNull() as? JsonPrimitive)?.contentOrNull ?: return "Failed: Figma couldn't draw that frame."
                val pic = send("figma", "", url); if (pic.code != 200) return "Failed: the picture couldn't be fetched."
                "Saved ${keep("Figma ${id.replace(':', '-')}.$f", when (f) { "jpg" -> "image/jpeg"; "svg" -> "image/svg+xml"; "pdf" -> "application/pdf"; else -> "image/png" }, pic.bytes)} in Downloads." }
            "get_comments" -> { val r = send("figma", key, "/v1/files/$file/comments"); if (r.code != 200) return "Failed: ${why("figma", r)}"
                val c = (r.json?.get("comments") as? JsonArray)?.objects().orEmpty().filter { it.str("resolved_at") == null }; if (c.isEmpty()) "No open comments." else c.take(20).joinToString("\n") { "${(it["user"] as? JsonObject)?.str("handle")}: ${it.str("message")?.take(200)}" } }
            "post_comment" -> { val r = send("figma", key, "/v1/files/$file/comments", buildJsonObject { put("message", a.str("text").orEmpty().ifBlank { return "What should the comment say?" }); if (node != null) putJsonObject("client_meta") { put("node_id", node); putJsonObject("node_offset") { put("x", 0); put("y", 0) } } }); if (r.code == 200) "Comment posted in Figma." else "Failed: ${why("figma", r)}" }
            else -> "I can't do that in Figma."
        }
    }
    private fun firstFrame(o: JsonObject?): String? = ((o?.get("document") as? JsonObject)?.get("children") as? JsonArray)?.objects()?.firstNotNullOfOrNull { p -> (p["children"] as? JsonArray)?.objects()?.firstOrNull { it.str("type") in setOf("FRAME", "SECTION", "COMPONENT") }?.str("id") }

    private suspend fun voices(key: String): List<Pair<String, String>> { val r = send("elevenlabs", key, "/v1/voices"); if (r.code != 200) throw McpProblem(why("elevenlabs", r).trimEnd('.')); return (r.json?.get("voices") as? JsonArray)?.objects().orEmpty().mapNotNull { (it.str("name") ?: return@mapNotNull null) to (it.str("voice_id") ?: return@mapNotNull null) } }
    private suspend fun eleven(key: String, tool: String, a: JsonObject, own: String): String = when (tool) {
        "get_credits" -> send("elevenlabs", key, "/v1/user/subscription").let { if (it.code == 200) credits(it.json) else "Failed: ${why("elevenlabs", it)}" }
        "list_voices" -> voices(key).let { v -> if (v.isEmpty()) "No voices yet." else v.joinToString { it.first } }
        "create_recording" -> { val text = a.str("text").orEmpty().trim(); val want = a.str("voice").orEmpty().trim()
            if (text.isEmpty()) "What should it say?" else {
                val id = if (want.isEmpty() && own.isNotBlank()) own else voices(key).let { v -> v.firstOrNull { it.first.contains(want, true) } ?: v.firstOrNull() }?.second
                if (id == null) "There's no voice in your ElevenLabs yet." else {
                    val r = send("elevenlabs", key, "/v1/text-to-speech/$id?output_format=mp3_44100_128", buildJsonObject { put("text", text.take(4500)); put("model_id", "eleven_multilingual_v2") })
                    if (r.code != 200) "Failed: ${why("elevenlabs", r)}" else "Saved ${keep(title(text) + ".mp3", "audio/mpeg", r.bytes)} in Downloads." } } }
        else -> "I can't do that in ElevenLabs."
    }

    /** Brings a finished recording over from ElevenLabs' own file store and saves it under its first words. */
    suspend fun fetch(url: String, text: String): String {
        val f = send("elevenlabs", "", url); if (f.code != 200) return "It's made, and it's in your ElevenLabs. I couldn't bring the file over."
        val end = Regex("""\.(mp3|wav|m4a|ogg)(?:\?|$)""", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)?.lowercase() ?: "mp3"
        return "Saved ${keep(title(text) + "." + end, when (end) { "wav" -> "audio/wav"; "m4a" -> "audio/mp4"; "ogg" -> "audio/ogg"; else -> "audio/mpeg" }, f.bytes)} in Downloads."
    }
    private fun title(text: String) = text.split(Regex("\\s+")).take(5).joinToString(" ").replace(Regex("""[^\p{L}\p{M}\p{N} ]"""), "").ifBlank { "Recording" }

    companion object { const val CLAUDE = "claude-haiku-5-5"; const val CHATGPT = "gpt-6-luna" }
}

/** What each app is called when the owner talks, to send only the right app's tools along. */
object AppPick {
    fun fits(id: String, name: String, text: String): Boolean {
        val t = text.lowercase()
        if (Regex("""(?<![\p{L}\p{M}])${Regex.escape(name.lowercase())}(?![\p{L}\p{M}])""").containsMatchIn(t)) return true
        return (words[id] ?: return false).containsMatchIn(t)
    }
    private val words = mapOf(
        "chatgpt" to Regex("""\bchat ?gpt\b|\bgpt\b|சாட்\s?ஜிபிடி"""), "claude" to Regex("""\bclaude\b|\bclaud\b|\bcloud ai\b|க்ளாட்"""), "gemini" to Regex("""\bgemini\b|\bjemini\b|ஜெமினி"""), "figma" to Regex("""\bfigma\b|figma\.com|ஃபிக்மா"""),
        "elevenlabs" to Regex("""\beleven ?labs?\b|\b11 ?labs\b|voice ?over|voice recording of|read (?:this|it) into (?:a|an) (?:audio|mp3)"""), "canva" to Regex("""\bcanva\b|\bcanvas app\b|கேன்வா|\b(?:make|design|create) (?:me )?(?:a |an )?(?:poster|flyer|banner|logo|invitation|presentation|story|reel cover|thumbnail)\b"""),
        "adobe" to Regex("""\badobe\b|\bphotoshop\b|\blightroom\b|\bacrobat\b|\badobe express\b"""), "calendar" to Regex("""\bcalend[ae]r\b|\bmeeting\b|\bappointment\b|\bevent\b|\bschedule\b|\bbusy\b|\bfree (?:at|on|today|tomorrow)\b|காலெண்டர்"""),
    )
    /** At most a few tools of each app go with a request, those whose words fit best first. */
    fun best(text: String, tools: List<AppTool>, max: Int = 8): List<AppTool> {
        if (tools.size <= max) return tools
        val w = Tokens.of(text).filter { it !in Tokens.stop }.toSet()
        return tools.sortedByDescending { t -> val n = t.name.lowercase().replace(Regex("[^a-z]+"), " "); w.count { it in n } * 3 + w.count { it in t.description.lowercase() } + if (Consent.looks(t.full)) 1 else 0 }.take(max)
    }
}

object ExtraApps {
    fun toJson(l: List<ExtraApp>) = JarvisJson.encodeToString(ListSerializer(ExtraApp.serializer()), l)
    fun fromJson(s: String?) = runCatching { JarvisJson.decodeFromString(ListSerializer(ExtraApp.serializer()), s ?: "[]") }.getOrDefault(emptyList())
    /** A short, safe id from the name the owner gave. */
    fun id(name: String, taken: Set<String>): String { val b = name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(18).ifBlank { "app" }; var i = b; var n = 2; while (i in taken) i = "$b${n++}"; return i }
}

/** An event in the phone's calendar. */
data class DayEvent(val id: Long, val title: String, val start: Long, val end: Long, val allDay: Boolean = false, val place: String = "", /** One day of a repeating event. */ val repeats: Boolean = false)

/** The phone's own side of the connections. */
interface AppPhone {
    fun installed(card: AppCard): Boolean
    /** Starts the live agent on a job; returns what to say. */
    suspend fun work(job: String): String
    fun calendarAllowed(): Boolean
    suspend fun events(from: Long, to: Long): List<DayEvent>
    suspend fun addEvent(title: String, start: Long, end: Long, place: String, note: String): Boolean
    /** Changes this event; of a repeating one, only this day. */
    suspend fun changeEvent(e: DayEvent, title: String?, start: Long?, end: Long?, place: String?): Boolean
    suspend fun removeEvent(e: DayEvent): Boolean
    fun zone(): java.time.ZoneId = java.time.ZoneId.systemDefault()
    /** 3.2.0: the ChatGPT plan: whether it may be used, a real check of it, and one question to it. */
    fun planReady(): Boolean = false
    suspend fun planCheck(): AppCheck = AppCheck(false, "Not signed in yet.")
    suspend fun planAsk(question: String): String = "Failed: ChatGPT isn't connected."
    /** Opens the app with [text] ready in it, or [link] open. */
    suspend fun hand(card: AppCard, text: String, link: String = ""): Handed = Handed.NO
}

/** How far a hand-over got: the words are in the app, only copied, or the app wouldn't open. */
enum class Handed { READY, COPIED, NO }

/** What's kept about the connections, encrypted on the phone. */
interface AppKeep {
    fun key(id: String): String
    fun tokens(id: String): Pass?
    fun save(id: String, t: Pass?)
    fun place(id: String): SignInPlace?
    fun extras(): List<ExtraApp>
    fun tools(id: String): List<AppTool>
    fun saveTools(id: String, t: List<AppTool>)
    fun off(id: String): Boolean
}

/** The desk every connected app reports to: which are in, what they can do, and doing it. */
class AppDesk(private val keep: AppKeep, private val phone: AppPhone, private val apis: AppApis, private val voice: () -> String = { "" }, private val http: OkHttpClient = McpClient.client, private val now: () -> Long = System::currentTimeMillis, /** For tests: a stand-in for a service. */ private val at: (String) -> String? = { null }) {
    private val signIn = SignIn(http, now)
    private val clients = java.util.concurrent.ConcurrentHashMap<String, McpClient>()

    fun url(id: String): String? = at(id) ?: if (id == "canva") Apps.CANVA_MCP else if (id == "elevenlabs") Apps.ELEVEN_MCP else keep.extras().firstOrNull { it.id == id }?.url
    fun name(id: String) = Apps.byId(id)?.name ?: keep.extras().firstOrNull { it.id == id }?.name ?: id

    /** How JARVIS gets into this app right now; null when it can't yet. */
    fun way(id: String): Way? {
        if (keep.off(id)) return null
        val c = Apps.byId(id) ?: return if (keep.tools(id).isNotEmpty()) Way.SIGN_IN else null
        return when {
            Way.PHONE in c.ways -> Way.PHONE.takeIf { phone.calendarAllowed() }
            Way.PLAN in c.ways && phone.planReady() -> Way.PLAN
            Way.SIGN_IN in c.ways && keep.tokens(id) != null && keep.tools(id).isNotEmpty() -> Way.SIGN_IN
            Way.KEY in c.ways && keep.key(id).isNotBlank() -> Way.KEY
            Way.APP in c.ways && phone.installed(c) -> Way.APP
            Way.HAND in c.ways && phone.installed(c) -> Way.HAND
            else -> null
        }
    }

    private fun client(id: String): McpClient? { val u = url(id) ?: return null; return clients.getOrPut(id) { McpClient(u, http) { fresh(id) } } }

    /** The sign-in's key, renewed when it's about to run out. A renewal key works only once, so one renewal at a time. */
    private val renew = kotlinx.coroutines.sync.Mutex()
    private suspend fun fresh(id: String, force: Boolean = false): String? {
        val t = keep.tokens(id) ?: return keep.key(id).ifBlank { null }
        if (!force && !t.stale(now()) || t.refresh.isBlank()) return t.access
        renew.lock(); try {
            val latest = keep.tokens(id) ?: return null
            if (latest.access != t.access) return latest.access
            val p = keep.place(id) ?: return t.access
            return signIn.refresh(p, latest).also { keep.save(id, it) }.access
        } finally { renew.unlock() }
    }

    fun forget(id: String) { clients.remove(id); keep.save(id, null); keep.saveTools(id, emptyList()) }

    /** Asks the app something real, and learns what it can do. */
    suspend fun check(id: String): AppCheck {
        val c = Apps.byId(id)
        if (c != null) {
            if (Way.PHONE in c.ways) return if (phone.calendarAllowed()) AppCheck(true, "Connected to this phone's calendar.") else AppCheck(false, "Tap Allow so I can use the calendar.")
            if (Way.PLAN in c.ways && phone.planReady()) return phone.planCheck()
            if (Way.KEY in c.ways && keep.key(id).isNotBlank() && keep.tokens(id) == null) return apis.check(id, keep.key(id))
        }
        if (url(id) != null && (c == null || keep.tokens(id) != null)) return try {
            val got = client(id)!!.tools().map { AppTool(id, it.name, (if (it.destructive == true && !Consent.looks("x__${it.name}")) "(deletes) " else "") + it.description, it.schema) }
            if (id == "elevenlabs") { val mine = got.filter { it.name in ELEVEN }; keep.saveTools(id, mine); return if ("creative_generate_speech" in mine.map { it.name }) AppCheck(true, "Signed in. Recordings use your plan's credits.") else AppCheck(false, "ElevenLabs let me in, but not to make recordings. Sign in again and allow Text to Speech.") }
            keep.saveTools(id, got)
            if (got.isEmpty()) AppCheck(false, "${name(id)} let me in, but offers nothing I can use.") else AppCheck(true, "Connected. ${got.size} things I can do there.")
        } catch (e: McpProblem) { AppCheck(false, "${name(id)} isn't connected: ${e.message}.") }
        if (c != null && Way.APP in c.ways) return if (phone.installed(c)) AppCheck(true, "I work in the ${c.name} app on your screen.") else AppCheck(false, "The ${c.name} app isn't on this phone.")
        if (c != null && Way.HAND in c.ways) return if (phone.installed(c)) AppCheck(true, if (id == "figma") "I can open Figma for you." else "I open ${c.name} with your question ready; you press send.") else AppCheck(false, "The ${c.name} app isn't on this phone.")
        return AppCheck(false, "Not connected yet.")
    }

    /** The tools of one app, as things stand. */
    fun tools(id: String): List<AppTool> = when (way(id)) {
        Way.PHONE -> CALENDAR
        Way.KEY -> apis.tools(id)
        Way.PLAN -> apis.tools(id)
        Way.HAND -> listOf(if (id == "figma") AppTool(id, "open_file", "Open Figma, or one Figma file by its link, for the owner to work in.", props("link" to "The Figma link, if they gave one", need = 0))
            else AppTool(id, "ask", "Open ${name(id)} with the owner's question already written in it. The owner presses send and reads the answer there; you don't get it. Use only when the owner names ${name(id)}.", oneText("question", "The whole question or text")))
        Way.SIGN_IN -> if (id == "elevenlabs") apis.tools(id) else keep.tools(id)
        Way.APP -> Apps.byId(id)!!.let { c -> listOf(if (id in chats) apis.tools(id).first() else AppTool(id, "use_app", "Do a job in the ${c.name} app on the owner's phone, working its screen. Can make, change and export things there.", oneText("job", "The whole job, with every detail the owner gave"))) }
        null -> emptyList()
    }

    private val ids get() = Apps.all.map { it.id } + keep.extras().map { it.id }

    /** What to send along with this request: only the apps it's about. */
    fun specs(text: String): List<JsonObject> = ids.filter { AppPick.fits(it, name(it), text) }.take(3).flatMap { AppPick.best(text, tools(it)) }.map { it.spec() }

    /** Connected apps, for the brain to know of. */
    fun names(): List<String> = ids.filter { way(it) != null }.map(::name)

    suspend fun run(call: ToolCall): String {
        val id = call.name.substringBefore("__"); val tool = call.name.substringAfter("__"); val a = call.args()
        return when (way(id)) {
            null -> "Failed: ${name(id)} isn't connected yet. The owner can connect it under Connections in JARVIS."
            Way.PHONE -> calendar(tool, a)
            Way.KEY -> apis.run(id, keep.key(id), tool, a, voice())
            Way.PLAN -> phone.planAsk(a.str("question").orEmpty())
            Way.HAND -> hand(Apps.byId(id)!!, a)
            Way.APP -> phone.work(if (id in chats) "Open the ${name(id)} app, start a new chat, type this and send it: \"${a.str("question").orEmpty()}\". Wait until the answer is complete, read it (scroll if needed), then finish with the answer itself in a few sentences as the summary." else "In the ${name(id)} app (${Apps.byId(id)!!.packages.first()}): ${a.str("job").orEmpty()}")
            Way.SIGN_IN -> if (id == "elevenlabs") try { eleven(tool, a) } catch (e: McpProblem) { "Failed: ElevenLabs: ${e.message}." } else {
                val full = keep.tools(id).firstOrNull { it.full == call.name }?.name ?: tool
                try { client(id)!!.call(full, a) } catch (e: McpProblem) {
                    if (e.code == 401) try { fresh(id, force = true); client(id)!!.call(full, a) } catch (e2: McpProblem) { "Failed: the sign-in to ${name(id)} has run out. The owner has to sign in again under Connections." }
                    else "Failed: ${name(id)}: ${e.message}."
                }
            }
        }
    }

    /** Opens the app with everything ready. The last press is the owner's. */
    private suspend fun hand(c: AppCard, a: JsonObject): String {
        val text = a.str("question").orEmpty().trim(); val link = a.str("link").orEmpty().trim()
        if (c.id != "figma" && text.isBlank()) return "What should I ask ${c.name}?"
        val safe = link.takeIf { Regex("""^https://(?:www\.)?figma\.com/\S+$""").matches(it) }.orEmpty()
        return when (phone.hand(c, text, safe)) {
            Handed.READY -> if (c.id == "figma") "Figma is open." else "${c.name} is open with it ready. Press send there."
            Handed.COPIED -> "${c.name} is open and your words are copied. Paste them there and press send."
            Handed.NO -> "Failed: ${c.name} didn't open."
        }
    }

    // ---------- ElevenLabs with the owner's own sign-in ----------

    private suspend fun called(tool: String, a: JsonObject): JsonObject {
        val t = try { client("elevenlabs")!!.call(tool, a) } catch (e: McpProblem) { if (e.code != 401) throw e; try { fresh("elevenlabs", force = true) } catch (x: McpProblem) { throw McpProblem("the sign-in has run out. Sign in again under Connections") }; client("elevenlabs")!!.call(tool, a) }
        if (t.startsWith("Failed:")) throw McpProblem(t.removePrefix("Failed:").trim().trimEnd('.').take(200))
        return McpClient.obj(t) ?: McpClient.obj(t.substring(t.indexOf('{').coerceAtLeast(0))) ?: throw McpProblem("its answer made no sense")
    }
    private fun dig(o: JsonObject, key: String): kotlinx.serialization.json.JsonElement? = o[key] ?: o.values.firstNotNullOfOrNull { v -> (v as? JsonObject)?.let { dig(it, key) } ?: (v as? JsonArray)?.objects()?.firstNotNullOfOrNull { dig(it, key) } }
    private fun links(e: kotlinx.serialization.json.JsonElement?): List<String> = when (e) { is JsonObject -> e.values.flatMap(::links); is JsonArray -> e.flatMap(::links); is JsonPrimitive -> listOfNotNull(e.contentOrNull?.takeIf { it.startsWith("https://") }); else -> emptyList() }

    private suspend fun eleven(tool: String, a: JsonObject): String = when (tool) {
        "get_credits" -> called("account_get_usage", buildJsonObject {}).let { o -> val used = (dig(o, "character_count") as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.toLong(); val all = (dig(o, "character_limit") as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.toLong()
            if (used == null || all == null) "Connected, but ElevenLabs didn't say how many credits are left." else "${"%,d".format(java.util.Locale.ENGLISH, (all - used).coerceAtLeast(0))} of ${"%,d".format(java.util.Locale.ENGLISH, all)} credits left this month." }
        "list_voices" -> elevenVoices("").let { v -> if (v.isEmpty()) "No voices yet." else v.joinToString { it.first } }
        "create_recording" -> record(a.str("text").orEmpty().trim(), a.str("voice").orEmpty().trim())
        else -> "I can't do that in ElevenLabs."
    }
    private suspend fun elevenVoices(search: String): List<Pair<String, String>> = (called("creative_list_voices", buildJsonObject { put("page_size", 30); if (search.isNotBlank()) put("search", search) })["voices"] as? JsonArray)?.objects().orEmpty().mapNotNull { (it.str("name") ?: return@mapNotNull null) to (it.str("voice_id") ?: return@mapNotNull null) }

    /** Asked for once, waited for, and saved. It's never asked for twice: each one takes credits. */
    private suspend fun record(text: String, want: String): String {
        if (text.isEmpty()) return "What should it say?"
        val id = voice().takeIf { want.isEmpty() && it.isNotBlank() } ?: elevenVoices(want).let { v -> v.firstOrNull { it.first.contains(want, true) } ?: v.firstOrNull() }?.second ?: return "There's no voice in your ElevenLabs yet."
        var o = called("creative_generate_speech", buildJsonObject { put("prompt", text.take(4500)); put("voice_id", id); put("model_id", "eleven_multilingual_v2"); put("generations_count", 1) })
        val flow = (dig(o, "flow_id") as? JsonPrimitive)?.contentOrNull; val sessions = dig(o, "session_ids") as? JsonArray
        val until = now() + 120_000
        while ((dig(o, "all_completed") as? JsonPrimitive)?.contentOrNull != "true") {
            if ((dig(o, "has_failures") as? JsonPrimitive)?.contentOrNull == "true") return "Failed: ElevenLabs couldn't make that recording."
            if (flow == null || sessions == null || now() > until) return "It's still being made. You'll find it in your ElevenLabs when it's done."
            kotlinx.coroutines.delay(pollMs ?: (((dig(o, "poll_after_seconds") as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() ?: 3.0) * 1000).toLong().coerceIn(1000, 15_000))
            o = called("creative_get_flow_run_status", buildJsonObject { put("flow_id", flow); put("session_ids", sessions) })
        }
        val all = links(dig(o, "generation_links")) + links(o)
        val url = all.firstOrNull { Regex("""\.(?:mp3|wav|m4a|ogg)(?:\?|$)""", RegexOption.IGNORE_CASE).containsMatchIn(it) } ?: return "It's made, and it's in your ElevenLabs. I couldn't bring the file over."
        return apis.fetch(url, text)
    }

    /** For tests: how long to wait between looks. */
    var pollMs: Long? = null

    // ---------- the phone's calendar ----------

    private fun time(s: String?): Long? = s?.trim()?.let { t -> runCatching { java.time.LocalDateTime.parse(t.replace(' ', 'T').take(16)).atZone(phone.zone()).toInstant().toEpochMilli() }.getOrNull() ?: runCatching { java.time.LocalDate.parse(t.take(10)).atStartOfDay(phone.zone()).toInstant().toEpochMilli() }.getOrNull() }
    private fun said(e: DayEvent): String { val z = java.time.Instant.ofEpochMilli(e.start).atZone(phone.zone()); return e.title + ", " + z.format(java.time.format.DateTimeFormatter.ofPattern(if (e.allDay) "EEE d MMM" else "EEE d MMM h:mm a", java.util.Locale.ENGLISH)) + (if (e.allDay) " (all day)" else "") + if (e.place.isNotBlank()) " at ${e.place}" else "" }

    private suspend fun calendar(tool: String, a: JsonObject): String {
        val day = 24 * 3600_000L
        when (tool) {
            "list_events" -> { val from = time(a.str("from")) ?: now(); val to = (time(a.str("to")) ?: (from + 7 * day)).let { if (it <= from) from + day else it }
                val l = phone.events(from, to).sortedBy { it.start }; return if (l.isEmpty()) "Nothing on the calendar then." else l.take(30).joinToString("\n", transform = ::said) }
            "create_event" -> { val title = a.str("title").orEmpty().trim().ifBlank { return "What is the event called?" }; val start = time(a.str("start")) ?: return "When is it?"
                val end = time(a.str("end"))?.takeIf { it > start } ?: (start + (a.str("minutes")?.toDoubleOrNull()?.toLong() ?: 60) * 60_000)
                val clash = phone.events(start, end).filter { !it.allDay }
                if (!phone.addEvent(title, start, end, a.str("place").orEmpty(), a.str("note").orEmpty())) return "Failed: the calendar didn't take it. There may be no calendar account on this phone."
                // Look, rather than trust.
                val there = phone.events(start - 1, end + 1).any { it.title == title && it.start == start }
                return if (!there) "Failed: I added it, but it isn't showing in the calendar." else "Added: ${said(DayEvent(0, title, start, end, false, a.str("place").orEmpty()))}." + if (clash.isEmpty()) "" else " It overlaps ${clash.first().title}." }
            "update_event", "delete_event" -> {
                val words = Tokens.of(a.str("event").orEmpty()).filter { it !in Tokens.stop }; val on = time(a.str("day"))
                val pool = phone.events(on ?: (now() - day), (on ?: (now() + 60 * day)) + day).sortedBy { it.start }
                val hit = pool.filter { e -> words.isEmpty() || Tokens.of(e.title).let { t -> words.count { it in t } * 2 >= words.size } }
                val one = when { hit.isEmpty() -> return "Failed: I couldn't find that event."; hit.map { it.title to it.start }.distinct().size > 1 && (words.isEmpty() || hit.map { it.title }.distinct().size > 1 || tool == "delete_event") -> return "Which one? " + hit.take(5).joinToString("; ", transform = ::said); else -> hit.first() }
                if (tool == "delete_event") return if (phone.removeEvent(one)) "Removed ${said(one)}." + (if (one.repeats) " Only that day; the other days stay." else "") else "Failed: that calendar doesn't let me remove it."
                val start = time(a.str("start")); val end = time(a.str("end")) ?: start?.let { it + (one.end - one.start) }
                return if (phone.changeEvent(one, a.str("title")?.ifBlank { null }, start, end, a.str("place")?.ifBlank { null })) "Changed: ${said(one.copy(title = a.str("title")?.ifBlank { null } ?: one.title, start = start ?: one.start, place = a.str("place") ?: one.place))}." else "Failed: that calendar doesn't let me change it."
            }
            else -> return "I can't do that in the calendar."
        }
    }

    companion object {
        private val chats = setOf("gemini")
        private val ELEVEN = setOf("creative_generate_speech", "creative_list_voices", "creative_get_flow_run_status", "account_get_usage")
        private fun props(vararg p: Pair<String, String>, need: Int) = buildJsonObject { put("type", "object"); putJsonObject("properties") { p.forEach { (n, d) -> putJsonObject(n) { put("type", "string"); put("description", d) } } }; put("required", buildJsonArray { p.take(need).forEach { add(JsonPrimitive(it.first)) } }) }
        private fun oneText(n: String, d: String) = props(n to d, need = 1)
        private const val T = "local, like 2026-12-22T18:30"
        val CALENDAR = listOf(
            AppTool("calendar", "list_events", "The owner's calendar between two times.", props("from" to "Start, $T", "to" to "End, $T", need = 0)),
            AppTool("calendar", "create_event", "Add an event to the owner's calendar.", props("title" to "What it is", "start" to "Start, $T", "end" to "End, $T (default one hour)", "place" to "Where", "note" to "Notes", need = 2)),
            AppTool("calendar", "update_event", "Move or change an event in the owner's calendar.", props("event" to "Words from its title", "day" to "The day it's on now, like 2026-12-22", "start" to "New start, $T", "end" to "New end", "title" to "New title", "place" to "New place", need = 1)),
            AppTool("calendar", "delete_event", "Remove an event from the owner's calendar.", props("event" to "Words from its title", "day" to "The day it's on, like 2026-12-22", need = 1)))
    }
}

/** 3.2.0: "ask Claude to write a poem": straight to that app with the owner's own words, no brain needed to pass them on. */
object AskApp {
    private val ask = Regex("""^(?:(?:hey )?jarvis[,.!]?\s*)?(?:please |can you |could you )?ask (claude|gemini|chat ?gpt) (?:(to|about|for|if|whether) )?(.{3,1500}?)[\s.]*$""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    fun parse(text: String): Pair<String, String>? {
        val m = ask.matchEntire(text.trim()) ?: return null; val q = m.groupValues[3].trim(); val id = m.groupValues[1].lowercase().replace(" ", "")
        val whole = when (m.groupValues[2].lowercase()) { "about" -> "Tell me about $q"; "for" -> "Give me $q"; "if", "whether" -> "Is it true that $q?"; else -> q.replaceFirstChar { it.uppercase() } }
        return id to whole
    }
}
