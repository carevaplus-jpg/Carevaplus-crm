package com.jithish.jarvis.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/*
 * 3.5.0: "play Naa Ready on the TV" starts that very title. What was asked for is turned into an
 * exact address (found by title, never guessed), the TV opens it, and JARVIS looks at which app
 * came to the front. Where an app takes no address, the TV's own assistant is asked, over the
 * same line, in its own way. TvPilot does the playing; this file knows titles and apps.
 */

/** What the owner wants to see on the TV. */
data class TvWish(
    val what: String, /** The app they named, "" when they didn't. */ val app: String = "",
    /** A channel or something on air now. */ val live: Boolean = false, /** A film or a series, which a video site rarely has whole. */ val film: Boolean = false,
    /** Who it's by and where it had got to, when it comes from the phone. */ val by: String = "", val atMs: Long = 0,
) {
    val onYouTube get() = app == "youtube" || app.isBlank() && !film

    companion object {
        /** In place of a title: whatever the phone is playing now. */
        const val PHONE = "@phone"

        private val live = Regex("""\blive\b|\bnews\b|நேரலை|லைவ்|செய்தி|நியூஸ்""", RegexOption.IGNORE_CASE)
        private val film = Regex("""\b(?:movie|film|padam|series|web ?series|season \d+|episode \d+|serial)\b|படம்|படத்த|திரைப்பட|சீரியல்""", RegexOption.IGNORE_CASE)
        private val clip = Regex("""\b(?:trailer|teaser|songs?|paa?tt?u|music|scenes?|comedy|interview|review|clips?|status|lyric\w*|bgm|theme|jukebox|glimpse|promo|highlights?|making|video)\b|பாட்டு|பாடல்|டிரெய்லர்|டீசர்|காமெடி""", RegexOption.IGNORE_CASE)

        /** From an order's value: "what", or "what|app". */
        fun of(value: String): TvWish {
            val what = value.substringBefore('|').trim(); val said = value.substringAfter('|', "").trim().lowercase()
            val station = Stations.of(what)
            val app = when { said.isNotBlank() -> Shelf.app(said); station != null -> station.app; else -> "" }
            return TvWish(what, app, live = station?.app == "youtube" || station == null && live.containsMatchIn(what), film = film.containsMatchIn(what) && !clip.containsMatchIn(what))
        }

        /** From what the phone is playing: the same thing, in the same app when a TV has it. */
        fun of(p: TvPhone): TvWish = Shelf.ofPhoneApp(p.app).let { app -> TvWish(p.title, app, by = p.by, atMs = if (p.app in Shelf.videos) p.atMs else 0) }
    }
}

/** What the phone is playing. */
data class TvPhone(val title: String, val by: String = "", /** The app's package. */ val app: String = "", val atMs: Long = 0)

/** A title that really exists: the address that opens it on a TV, and what it's called there. */
data class TvTitle(val link: String, val name: String, val by: String = "")

/** The line to the TV, for playing: it can open an address, listen to a voice and say which app is in front. */
interface TvStage : TvWay {
    /** Makes sure the line is open. */
    suspend fun reach(): TvDone
    suspend fun open(link: String): TvDone
    suspend fun speak(sound: ByteArray): TvDone
    fun hearsVoice(): Boolean
    /** The package of the app in front; null while the TV hasn't said. */
    fun front(): String?
}

/** Finds titles. Null means "not found", never a guess. */
interface TvTitles {
    suspend fun video(w: TvWish): TvTitle?
    /** The page of a film or series in one of the paid apps. */
    suspend fun page(w: TvWish): TvTitle?
    /** Why nothing could be looked up, for the owner; null when looking works. */
    val trouble: String?
}

// ---------------------------------------------------------------- channels

/** TV channels people ask for by name, and the app that has them on a TV. */
object Stations {
    data class Station(val name: String, val app: String)
    // News channels run a free live stream on YouTube; the entertainment ones are only in their own network's app.
    private val news = listOf("sun news", "puthiya thalaimurai", "polimer news", "thanthi tv", "news18 tamil nadu", "news 18 tamil nadu", "news7 tamil", "news 7 tamil", "jaya plus", "kalaignar seithigal", "kalaignar news", "raj news", "ndtv", "ndtv 24x7", "republic tv", "times now", "aaj tak", "india today", "dd news", "dd tamil", "bbc news", "cnn news18", "al jazeera")
    private val sun = listOf("sun tv", "ktv", "k tv", "sun music", "adithya tv", "adithya", "sun life", "chutti tv", "gemini tv", "surya tv", "udaya tv")
    private val star = listOf("vijay tv", "star vijay", "vijay super", "star sports", "star sports tamil", "asianet", "colors tamil", "star maa")
    private val zee = listOf("zee tamil", "zee thirai", "zee tv")
    private val all = news.map { Station(it, "youtube") } + sun.map { Station(it, "sun nxt") } + star.map { Station(it, "hotstar") } + zee.map { Station(it, "zee5") }
    /** Channels whose own name has "TV" in it, which isn't the owner's TV. */
    private val withTv = Regex("""\b(sun|thanthi|vijay|jaya|raj|adithya|chutti|gemini|surya|udaya|republic|zee|kalaignar|polimer|k)\s+tv\b""", RegexOption.IGNORE_CASE)
    /** A letter no TV order holds, so "Sun TV" doesn't read as the owner's TV while a sentence is taken apart. */
    private const val MARK = "ŧv"

    /** The station [what] names, with or without "live" and "channel" around it. */
    fun of(what: String): Station? {
        val n = what.lowercase().replace(Regex("""\b(?:live|channel|the|on air|now)\b"""), " ").replace(Regex("""\s+"""), " ").trim()
        return all.firstOrNull { it.name == n }
    }

    fun hide(text: String): String = text.replace(withTv) { it.groupValues[1] + " " + MARK }
    fun show(text: String): String = text.replace(MARK, "TV")
}

// ---------------------------------------------------------------- what each app takes

/** The apps on a TV: what they're called, and which addresses they really open. */
object Shelf {
    /** One name for each app, whatever it was called. JioCinema's films moved to JioHotstar. */
    fun app(said: String): String { val s = said.lowercase(); return when {
        "youtube music" in s -> "youtube music"; "youtube" in s -> "youtube"; "netflix" in s -> "netflix"; "prime" in s || "amazon" in s -> "prime video"
        "hotstar" in s || "disney" in s || Regex("""jio ?cinema""").containsMatchIn(s) -> "hotstar"; Regex("""sony ?liv""").containsMatchIn(s) -> "sonyliv"; Regex("""zee ?5""").containsMatchIn(s) -> "zee5"
        Regex("""sun ?nxt""").containsMatchIn(s) -> "sun nxt"; else -> s.trim() } }

    /** Phone apps that play videos a TV's YouTube has at the same place in the film. */
    val videos = setOf("com.google.android.youtube", "app.revanced.android.youtube")
    fun ofPhoneApp(pkg: String): String = when { "netflix" in pkg -> "netflix"; "amazon.avod" in pkg || "primevideo" in pkg -> "prime video"; "hotstar" in pkg -> "hotstar"; "sonyliv" in pkg -> "sonyliv"; "graymatrix" in pkg || "zee5" in pkg -> "zee5"; "sunnxt" in pkg -> "sun nxt"; else -> "youtube" }

    private val id = """[A-Za-z0-9_-]{11}"""
    private val video = Regex("""(?:youtube\.com/(?:watch\?(?:[^\s"')\]]*&)?v=|live/|shorts/)|youtu\.be/)($id)(?![A-Za-z0-9_-])""")
    /** Every YouTube video named in [text], in order. */
    fun videos(text: String): List<String> = video.findAll(text.replace("\\/", "/").replace("&amp;", "&")).map { it.groupValues[1] }.distinct().toList()

    fun watch(id: String, atMs: Long = 0) = "https://www.youtube.com/watch?v=$id" + if (atMs >= 20_000) "&t=${atMs / 1000}s" else ""

    /**
     * The title page in [text] that [app] opens on a TV; null when there's none. Each app claims only
     * one kind of address, so anything else would land in the TV's web browser or nowhere.
     */
    fun page(app: String, text: String): String? {
        val t = text.replace("\\/", "/").replace("&amp;", "&")
        fun first(r: String) = Regex(r, RegexOption.IGNORE_CASE).find(t)
        return when (app) {
            // Netflix goes to its front page unless the address says where it came from.
            "netflix" -> first("""netflix\.com/(?:[a-z]{2}(?:-[a-z]{2})?/)?(?:title|watch)/(\d{5,10})""")?.let { "https://www.netflix.com/title/${it.groupValues[1]}?source=30" }
            "hotstar" -> first("""hotstar\.com/([a-z]{2}(?:/[a-z]{2})?/(?:movies|shows|sports|tv|clips)/[a-z0-9%\-_/]*\d{6,}[a-z0-9%\-_/]*)""")?.let { "https://www.hotstar.com/${it.groupValues[1].trimEnd('/')}" }
            "prime video" -> first("""app\.primevideo\.com/detail\?(?:[^\s"')\]]*&)?gti=(amzn1\.dv\.gti\.[a-z0-9\-]+)""")?.let { "https://app.primevideo.com/detail?gti=${it.groupValues[1]}" }
            "sonyliv" -> first("""sonyliv\.com/((?:movies|shows|sports)/[a-z0-9\-_/]*\d{6,}[a-z0-9\-_/]*)""")?.let { "https://www.sonyliv.com/${it.groupValues[1].trimEnd('/')}" }
            "zee5" -> first("""zee5\.com/((?:[a-z]{2}/)?(?:movies|web-series|tv-shows|zee5originals)/details/[a-z0-9\-_/]+)""")?.let { "https://www.zee5.com/${it.groupValues[1].trimEnd('/')}" }
            "sun nxt" -> first("""sunnxt\.com/([a-z0-9\-_/]+/detail/\d+[a-z0-9\-_/]*)""")?.let { "https://www.sunnxt.com/${it.groupValues[1].trimEnd('/')}" }
            else -> null
        }
    }

    /**
     * Apps whose title page waits on a Play button that can be pressed without spending: everything there is in
     * the owner's own plan. Prime Video isn't one, because its first button can be Rent or Buy.
     */
    val pressPlay = setOf("netflix", "hotstar")

    /** What to say to the TV's own assistant. It knows no Tamil, so Tamil words go in English letters. */
    fun spoken(w: TvWish): String {
        val what = Translit.latin(w.what).replace(Regex("""["“”]"""), "").trim()
        return "Play $what" + if (w.app.isBlank()) "" else " on ${GoogleTvApps.niceName(w.app).replace("JioHotstar", "Jio Hotstar").replace("SonyLIV", "Sony Liv").replace("ZEE5", "Zee five").replace("Sun NXT", "Sun next")}"
    }
}

// ---------------------------------------------------------------- finding the title

/** Whether a title found is the one asked for. */
object SameTitle {
    private val small = setOf("the", "a", "an", "of", "on", "in", "by", "from", "and", "to", "for", "me", "song", "songs", "video", "movie", "film", "padam", "paattu", "pattu", "official", "full", "hd", "4k", "tamil", "trailer", "teaser", "live", "news", "play", "latest", "new", "best", "music", "series", "show", "channel")
    private fun keys(s: String, all: Boolean = false): Set<String> = s.lowercase().split(Regex("""[^\p{L}\p{M}\p{N}]+""")).filter { it.isNotBlank() && (all || Translit.latin(it) !in small) }.map { w -> if (w.all { it.isDigit() }) w else Translit.key(w) }.filter { it.isNotEmpty() }.toSet()

    /** How much of what was asked for is in [found], 0 to 1. Spelling and script don't matter. */
    fun share(asked: String, found: String): Double {
        val a = keys(asked).ifEmpty { keys(asked, true) }; if (a.isEmpty()) return 0.0
        // "NaaReady" is "Naa Ready" too.
        fun run(s: String) = Translit.latin(s).lowercase().filter { it.isLetterOrDigit() }
        if (run(asked).let { it.length >= 5 && it in run(found) }) return 1.0
        val f = keys(found, true)
        return a.count { it in f }.toDouble() / a.size
    }

    /** Enough of it to be the same: all of a short title, more than half of a long one. */
    fun fits(asked: String, found: String): Boolean = share(asked, found).let { s -> if (asked.trim().split(Regex("""\s+""")).size <= 2) s >= 0.99 else s >= 0.5 }
}

/**
 * Looks titles up. YouTube's own search is used when the owner has put in a key for it (free, 100
 * searches a day). Without one a web search finds the video's address, and YouTube is asked for
 * its real title before it's played, so a wrong or made-up address is never sent to the TV.
 */
class TitleFinder(
    private val youtubeKey: () -> String, private val webKey: () -> String, private val region: String = "IN",
    private val youtube: () -> String = { "https://youtube.googleapis.com" }, private val site: () -> String = { "https://www.youtube.com" }, private val web: () -> String = { "https://api.groq.com/openai/v1" },
    private val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).callTimeout(14, TimeUnit.SECONDS).build(),
) : TvTitles {
    @Volatile override var trouble: String? = null; private set
    /** The last few titles found, so asking again is instant and costs no search. */
    private val kept = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, Pair<Long, TvTitle>>(16, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Pair<Long, TvTitle>>) = size > 40 })

    override suspend fun video(w: TvWish): TvTitle? {
        val key = "v|${w.live}|${(w.what + " " + w.by).trim().lowercase()}"
        kept[key]?.takeIf { !w.live && System.currentTimeMillis() - it.first < 6 * 3600_000L }?.let { return it.second }
        trouble = null
        val found = withContext(Dispatchers.IO) { (if (youtubeKey().isNotBlank()) runCatching { asked(w) }.getOrElse { trouble = trouble ?: "YouTube's search didn't answer."; null } else null) ?: if (webKey().isNotBlank()) runCatching { searched(w) }.getOrNull() else null }
        if (found == null && trouble == null && youtubeKey().isBlank() && webKey().isBlank()) trouble = "I have no way to look titles up yet: add a free YouTube key on the TV page."
        return found?.also { kept[key] = System.currentTimeMillis() to it; trouble = null }
    }

    /** YouTube's own search. */
    private fun asked(w: TvWish): TvTitle? {
        fun look(live: Boolean): List<Hit> {
            val url = "${youtube().trimEnd('/')}/youtube/v3/search".toHttpUrl().newBuilder().addQueryParameter("part", "snippet").addQueryParameter("type", "video").addQueryParameter("maxResults", "8")
                .addQueryParameter("safeSearch", "moderate").addQueryParameter("regionCode", region).addQueryParameter("q", (w.what + " " + w.by).trim()).apply { if (live) addQueryParameter("eventType", "live") }.build()
            http.newCall(Request.Builder().url(url).header("X-Goog-Api-Key", youtubeKey()).build()).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) { trouble = when { "quota" in text.lowercase() -> "Today's 100 free YouTube searches are used up."; "accessNotConfigured" in text || "SERVICE_DISABLED" in text -> "The YouTube key works, but YouTube Data API v3 isn't switched on for it."; r.code in setOf(400, 401, 403) -> "YouTube didn't accept the key on the TV page."; else -> "YouTube's search didn't answer (${r.code})." }; return emptyList() }
                return hits(text)
            }
        }
        return pick(w, (if (w.live) look(true) else emptyList()).ifEmpty { if (trouble != null) emptyList() else look(false) })
    }

    internal data class Hit(val id: String, val title: String, val by: String, val soon: Boolean)

    internal fun hits(json: String): List<Hit> = ((JarvisJson.parseToJsonElement(json) as JsonObject)["items"] as? JsonArray).orEmpty().mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null; val s = o["snippet"] as? JsonObject ?: return@mapNotNull null
        fun JsonObject.t(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val id = (o["id"] as? JsonObject)?.t("videoId").orEmpty().ifBlank { return@mapNotNull null }
        Hit(id, unescape(s.t("title")), unescape(s.t("channelTitle")), s.t("liveBroadcastContent") == "upcoming")
    }

    /** YouTube's own order is the best guide; one is passed over only when a later one fits the words clearly better. */
    internal fun pick(w: TvWish, list: List<Hit>): TvTitle? {
        val on = list.filter { !it.soon }.ifEmpty { return null }
        val want = w.what; val best = on.maxOf { SameTitle.share(want, it.title + " " + it.by) }
        val h = on.firstOrNull { w.by.isNotBlank() && it.title.equals(want, true) && it.by.equals(w.by, true) } ?: on.first { SameTitle.share(want, it.title + " " + it.by) >= best - 0.34 }
        return TvTitle(Shelf.watch(h.id, w.atMs), h.title, h.by)
    }

    /** A web search for the address, checked with YouTube before it's believed. */
    private fun searched(w: TvWish): TvTitle? {
        val text = search("Find the YouTube video for: ${(w.what + " " + w.by).trim()}${if (w.live) " (the channel's live stream that is on now)" else ""}. Prefer the official upload. Answer with only up to three full youtube.com/watch addresses that you saw in the search, best first, one on each line. If you saw none, answer NONE.") ?: return null
        for (id in Shelf.videos(text).take(3)) {
            val about = about(id) ?: continue
            if (SameTitle.fits(w.what, about.first + " " + about.second)) return TvTitle(Shelf.watch(id, w.atMs), about.first, about.second)
        }
        return null
    }

    /** The video's own title and channel, from YouTube's public card for a link; null when there's no such video. */
    private fun about(id: String): Pair<String, String>? = runCatching {
        val url = "${site().trimEnd('/')}/oembed".toHttpUrl().newBuilder().addQueryParameter("url", Shelf.watch(id)).addQueryParameter("format", "json").build()
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) return null
            val o = JarvisJson.parseToJsonElement(r.body?.string().orEmpty()) as JsonObject
            fun t(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
            (t("title") to t("author_name")).takeIf { it.first.isNotBlank() }
        }
    }.getOrNull()

    override suspend fun page(w: TvWish): TvTitle? = withContext(Dispatchers.IO) {
        if (webKey().isBlank() || w.app.isBlank()) return@withContext null
        val key = "p|${w.app}|${w.what.lowercase()}"
        kept[key]?.takeIf { System.currentTimeMillis() - it.first < 24 * 3600_000L }?.let { return@withContext it.second }
        val nice = GoogleTvApps.niceName(w.app)
        val text = runCatching { search("Find the page of \"${w.what}\" on $nice in India. Answer with two lines: first the title exactly as $nice writes it, then the full address of its page on $nice that you saw in the search. If you didn't see one, answer NONE.") }.getOrNull() ?: return@withContext null
        val link = Shelf.page(w.app, text) ?: return@withContext null
        val name = text.lines().map { it.trim().trim('*', '"', '-', ' ') }.firstOrNull { it.isNotBlank() && "http" !in it && "." !in it.takeLast(5) }.orEmpty().removePrefix("Title:").trim()
        if (!SameTitle.fits(w.what, "$name $link")) return@withContext null
        TvTitle(link, name.ifBlank { w.what }).also { kept[key] = System.currentTimeMillis() to it }
    }

    private fun search(question: String): String? {
        val body = buildJsonObject {
            put("model", WebLookup.MODEL); put("messages", buildJsonArray { add(buildJsonObject { put("role", "user"); put("content", question) }) })
            put("tools", buildJsonArray { add(buildJsonObject { put("type", "browser_search") }) }); put("tool_choice", "required"); put("reasoning_effort", "low"); put("stream", false); put("max_completion_tokens", 700)
        }.toString()
        val req = Request.Builder().url(web().trimEnd('/') + "/chat/completions").header("Authorization", "Bearer ${webKey()}").post(body.toRequestBody("application/json".toMediaType())).build()
        return http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) { trouble = if (r.code == 429) "The free web search limit is used up for now." else "The web search didn't answer (${r.code})."; return null }
            val root = JarvisJson.parseToJsonElement(r.body?.string().orEmpty()) as JsonObject
            val msg = ((root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("message") as? JsonObject
            ThinkFilter.strip((msg?.get("content") as? JsonPrimitive)?.contentOrNull.orEmpty()).ifBlank { null }
        }
    }

    /** Whether YouTube takes the key, tried with one real search. */
    suspend fun tryKey(): String = withContext(Dispatchers.IO) {
        trouble = null
        val t = runCatching { asked(TvWish("A R Rahman")) }.getOrNull()
        trouble ?: if (t != null) "The YouTube key works." else "YouTube's search didn't answer. Try again in a minute."
    }

    companion object {
        internal fun unescape(s: String) = s.replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        /** A title short enough to say: without the tail of labels videos carry. */
        fun short(t: String): String = t.split(Regex("""\s*[|｜]\s*|\s+[-–]\s+(?=(?i:official|lyric|video|full|4k|hd))""")).first().replace(Regex("""\s*[(\[](?i:official|lyric|full|4k|hd|video)[^)\]]*[)\]]"""), "").trim().ifBlank { t }.let { if (it.length > 70) it.take(67).trimEnd() + "…" else it }
    }
}

/** Turns sound at any rate into what the TV's assistant takes: 16-bit, one channel, 8000 a second. */
object TvSound {
    /** Reads a WAV file and makes it 8000 a second; null when it isn't one. */
    fun fromWav(b: ByteArray): ByteArray? {
        if (b.size < 44 || String(b, 0, 4, Charsets.US_ASCII) != "RIFF" || String(b, 8, 4, Charsets.US_ASCII) != "WAVE") return null
        fun i16(p: Int) = (b[p].toInt() and 0xFF) or (b[p + 1].toInt() shl 8)
        fun i32(p: Int) = (i16(p) and 0xFFFF) or (i16(p + 2) shl 16)
        var at = 12; var rate = 0; var channels = 1; var bits = 16
        while (at + 8 <= b.size) {
            val name = String(b, at, 4, Charsets.US_ASCII); val n = i32(at + 4)
            if (name == "fmt ") { channels = i16(at + 10); rate = i32(at + 12); bits = i16(at + 22) }
            // Some voices write the length only at the end, or never: then it's all that's left.
            if (name == "data") { if (rate <= 0 || bits != 16 || channels < 1) return null; val end = if (n <= 0 || at + 8L + n > b.size) b.size else at + 8 + n; return down(b, at + 8, end, rate, channels) }
            if (n < 0) return null
            at += 8 + n + (n and 1)
        }
        return null
    }

    private fun down(b: ByteArray, from: Int, to: Int, rate: Int, channels: Int): ByteArray {
        val frame = 2 * channels; val n = (to - from) / frame
        fun s(i: Int) = ((b[from + i * frame].toInt() and 0xFF) or (b[from + i * frame + 1].toInt() shl 8)).toShort().toInt()
        val out = (n.toLong() * 8000 / rate).toInt(); val r = ByteArray(out * 2); val step = rate / 8000.0
        for (k in 0 until out) {
            // The mean of the samples one new one stands for, so high sounds don't fold into hiss.
            val a = (k * step).toInt(); val z = maxOf(a + 1, ((k + 1) * step).toInt()).coerceAtMost(n)
            var sum = 0L; for (i in a until z) sum += s(i)
            val v = (sum / (z - a).coerceAtLeast(1)).toInt(); r[k * 2] = v.toByte(); r[k * 2 + 1] = (v shr 8).toByte()
        }
        return r
    }
}
