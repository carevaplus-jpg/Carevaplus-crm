package com.jithish.jarvis.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/*
 * 3.7.0: hearing a caller. A phone line is quiet, hissy and narrow, so this listens for a voice that stands
 * out of the line's own noise, waits for the end of what is said, and hands over that piece of sound.
 */

/** Cuts a caller's sound into the things they said. Feed it 20 ms at a time. */
class TurnEar(private val rate: Int, private val endMs: Int = 850, private val mostMs: Int = 18_000) {
    private var floor = 90.0; private var voiced = 0; private var still = 0; private var on = false
    private val before = ArrayDeque<ShortArray>(); private val said = ArrayList<ShortArray>(); private var ms = 0
    val speaking: Boolean get() = on
    /** Milliseconds since anything was said, for noticing that nobody speaks. */
    var quietMs = 0; private set
    var loudest = 0.0; private set

    fun reset() { on = false; voiced = 0; still = 0; said.clear(); before.clear(); ms = 0; quietMs = 0 }

    /** The whole of what was said, once it has ended. */
    fun feed(f: ShortArray, n: Int = f.size): ShortArray? {
        var e = 0.0; for (i in 0 until n) { val v = f[i].toDouble(); e += v * v }; val rms = sqrt(e / n.coerceAtLeast(1)); if (rms > loudest) loudest = rms
        val step = n * 1000 / rate; val loud = rms > maxOf(floor * 2.8, 170.0)
        // The line's own noise: followed down quickly and up slowly, and not at all while somebody speaks.
        floor = when { rms < floor -> floor * 0.90 + rms * 0.10; !on && !loud -> floor * 0.98 + rms * 0.02; !on -> minOf(floor * 1.004 + 0.02, 1500.0); else -> floor }.coerceAtLeast(12.0)
        val copy = f.copyOf(n)
        if (!on) {
            before.addLast(copy); while (before.size * step > 320) before.removeFirst()
            voiced = if (loud) voiced + step else maxOf(0, voiced - step); quietMs += step
            if (voiced >= 100) { on = true; said.clear(); said.addAll(before); before.clear(); ms = said.size * step; still = 0; quietMs = 0 }
            return null
        }
        said += copy; ms += step; still = if (loud) 0 else still + step
        // A short word gets a little longer to be followed by more.
        if (still < (if (ms - still < 700) endMs + 250 else endMs) && ms < mostMs) return null
        val keep = maxOf(1, said.size - maxOf(0, still - 200) / step.coerceAtLeast(1)); val out = ShortArray(said.take(keep).sumOf { it.size }); var at = 0; for (s in said.take(keep)) { s.copyInto(out, at); at += s.size }
        on = false; voiced = 0; still = 0; said.clear(); ms = 0; quietMs = 0
        return out
    }
}

object LineSound {
    fun wav(s: ShortArray, rate: Int): ByteArray { val b = ByteArrayOutputStream(44 + s.size * 2)
        fun i4(v: Int) { for (k in 0..3) b.write(v shr (8 * k) and 255) }
        fun i2(v: Int) { b.write(v and 255); b.write(v shr 8 and 255) }
        b.write("RIFF".toByteArray()); i4(36 + s.size * 2); b.write("WAVEfmt ".toByteArray()); i4(16); i2(1); i2(1); i4(rate); i4(rate * 2); i2(2); i2(16); b.write("data".toByteArray()); i4(s.size * 2); for (v in s) i2(v.toInt()); return b.toByteArray() }

    /** 16-bit sound from a WAV file as one channel, with its rate; null when it isn't one. */
    fun fromWav(w: ByteArray): Pair<ShortArray, Int>? {
        fun i2(p: Int) = (w[p].toInt() and 255) or (w[p + 1].toInt() shl 8)
        fun i4(p: Int) = (w[p].toInt() and 255) or (w[p + 1].toInt() and 255 shl 8) or (w[p + 2].toInt() and 255 shl 16) or (w[p + 3].toInt() shl 24)
        if (w.size < 44 || String(w, 0, 4, Charsets.ISO_8859_1) != "RIFF") return null
        var p = 12; var ch = 1; var rate = 0; var bits = 16
        while (p + 8 <= w.size) { val id = String(w, p, 4, Charsets.ISO_8859_1); val len = i4(p + 4).let { if (it < 0 || p + 8 + it > w.size) w.size - p - 8 else it }
            if (id == "fmt ") { ch = i2(p + 10); rate = i4(p + 12); bits = i2(p + 22) }
            if (id == "data") { if (bits != 16 || rate <= 0 || ch !in 1..2) return null; val n = len / 2 / ch; return ShortArray(n) { k -> if (ch == 1) i2(p + 8 + k * 2).toShort() else ((i2(p + 8 + k * 4).toShort() + i2(p + 10 + k * 4).toShort()) / 2).toShort() } to rate }
            p += 8 + len + (len and 1) }
        return null
    }

    /** To another rate, with everything a phone line can't carry taken off first when going down. */
    fun to(s: ShortArray, from: Int, want: Int): ShortArray {
        if (from == want || s.isEmpty()) return s
        var x = DoubleArray(s.size) { s[it].toDouble() }
        if (want < from) { val cut = 0.45 * want / from; val half = (4 * from / want).coerceIn(8, 48); val h = DoubleArray(half * 2 + 1) { k -> val n = k - half; val sinc = if (n == 0) 2 * cut else kotlin.math.sin(2 * Math.PI * cut * n) / (Math.PI * n); sinc * (0.54 + 0.46 * kotlin.math.cos(Math.PI * n / half)) }
            val g = h.sum(); val y = DoubleArray(x.size); for (i in x.indices) { var a = 0.0; for (k in h.indices) { val j = i + k - half; if (j in x.indices) a += x[j] * h[k] }
                y[i] = a / g }; x = y }
        val n = (s.size.toLong() * want / from).toInt(); val r = from.toDouble() / want
        return ShortArray(n) { i -> val p = i * r; val a = p.toInt().coerceAtMost(x.size - 1); val b = (a + 1).coerceAtMost(x.size - 1); (x[a] + (x[b] - x[a]) * (p - a)).toInt().coerceIn(-32768, 32767).toShort() }
    }

    /** Even loudness for the line, and no silence at either end. */
    fun ready(s: ShortArray, rate: Int, level: Double = 4200.0): ShortArray {
        if (s.isEmpty()) return s
        val a = s.indexOfFirst { kotlin.math.abs(it.toInt()) > 250 }; if (a < 0) return ShortArray(0); val b = s.indexOfLast { kotlin.math.abs(it.toInt()) > 250 }; val pad = rate / 25
        val t = s.copyOfRange((a - pad).coerceAtLeast(0), (b + pad).coerceAtMost(s.size)); val loud = t.filter { kotlin.math.abs(it.toInt()) > 300 }; if (loud.isEmpty()) return t
        val rms = sqrt(loud.sumOf { it.toDouble() * it } / loud.size); val g = (level / rms).coerceIn(0.2, 6.0)
        return ShortArray(t.size) { i -> val v = t[i] * g; (if (v > 26000) 26000 + (v - 26000) * 0.2 else if (v < -26000) -26000 + (v + 26000) * 0.2 else v).toInt().coerceIn(-32768, 32767).toShort() }
    }
}

sealed class Heard { data class Words(val text: String, val tongue: Tongue?) : Heard(); data object Nothing : Heard(); data class Trouble(val line: String) : Heard() }

/** Turns a caller's sound into words with the owner's own free Groq key. */
class LineWords(private val key: () -> String, private val base: () -> String = { "https://api.groq.com/openai/v1" }, private val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).build()) {
    suspend fun of(s: ShortArray, rate: Int, tongue: Tongue?): Heard = withContext(Dispatchers.IO) {
        if (key().isBlank()) return@withContext Heard.Trouble("no key")
        var last: Heard = Heard.Trouble("no answer")
        for (model in listOf("whisper-large-v3", "whisper-large-v3-turbo")) {
            val body = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("model", model).addFormDataPart("response_format", "verbose_json").addFormDataPart("temperature", "0")
                .addFormDataPart("prompt", if (tongue == Tongue.ENGLISH) HINT_EN else HINT_TA).apply { tongue?.let { addFormDataPart("language", if (it == Tongue.ENGLISH) "en" else "ta") } }
                .addFormDataPart("file", "line.wav", LineSound.wav(s, rate).toRequestBody("audio/wav".toMediaType())).build()
            last = try { http.newCall(Request.Builder().url("${base().trimEnd('/')}/audio/transcriptions").header("Authorization", "Bearer ${key()}").post(body).build()).execute().use { r -> val t = r.body?.string().orEmpty(); if (r.isSuccessful) read(t) else Heard.Trouble("${r.code}") } } catch (e: java.io.IOException) { Heard.Trouble("offline") }
            if (last !is Heard.Trouble) return@withContext last
        }
        last
    }

    companion object {
        private const val HINT_EN = "A caller to CarevaPlus home health care in Salem, Namakkal, Erode or Coimbatore."
        private const val HINT_TA = "CarevaPlus, சேலம், நாமக்கல், ஈரோடு, கோயம்புத்தூர். நர்ஸ், கேர்டேக்கர், பிசியோதெரபி வேணும்."
        // What the model writes when there was only noise.
        private val made = Regex("""^(?:thank(?:s| you)(?: (?:so|very) much)?(?: for watching)?|you|bye|\.+|please subscribe.*|subtitles? by.*|நன்றி வணக்கம்|பார்த்ததற்கு நன்றி|வணக்கம் நன்றி)[ .!]*$""", RegexOption.IGNORE_CASE)

        fun read(json: String): Heard = runCatching {
            val o = JarvisJson.parseToJsonElement(json) as JsonObject; val text = (o["text"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
            val seg = (o["segments"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }; fun n(s: JsonObject, k: String) = (s[k] as? JsonPrimitive)?.doubleOrNull ?: 0.0
            val noise = seg.isNotEmpty() && seg.all { n(it, "no_speech_prob") > 0.6 && n(it, "avg_logprob") < -0.7 }; val loop = seg.isNotEmpty() && seg.all { n(it, "compression_ratio") > 2.6 }
            if (text.isBlank() || noise || loop || made.matches(text) || text == HINT_EN || text == HINT_TA) Heard.Nothing else Heard.Words(text, DeskWords.tongue(text))
        }.getOrElse { Heard.Trouble("unreadable") }
    }
}
