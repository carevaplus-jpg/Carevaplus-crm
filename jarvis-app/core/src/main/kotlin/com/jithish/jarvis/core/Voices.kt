package com.jithish.jarvis.core

/**
 * 0.4.0: JARVIS's own voice. Natural-sounding neural voices that run on the phone itself
 * (sherpa-onnx), downloaded only when the owner taps Download. All are open-licensed voices
 * made from volunteers' recordings; none copies a real actor.
 */
enum class VoiceKind { PIPER, KOKORO }

data class VoiceSpeaker(val id: String, val label: String, val sid: Int)

data class VoicePack(
    val id: String,
    val label: String,
    val about: String,
    val kind: VoiceKind,
    val url: String,
    val bytes: Long,
    /** The folder the download unpacks into. */
    val folder: String,
    val modelFile: String,
    val lexicon: String = "",
    val speakers: List<VoiceSpeaker>,
    /** Loudness boost so every voice plays at about the same volume. */
    val gain: Float = 1f,
) {
    val sizeLabel: String get() = "${(bytes + 500_000) / 1_000_000} MB"
}

object VoicePacks {
    private const val BASE = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/"

    val alan = VoicePack(
        id = "alan",
        label = "Alan, British",
        about = "Calm British man. Starts talking instantly on any phone.",
        kind = VoiceKind.PIPER,
        url = BASE + "vits-piper-en_GB-alan-medium.tar.bz2",
        bytes = 67_220_121,
        folder = "vits-piper-en_GB-alan-medium",
        modelFile = "en_GB-alan-medium.onnx",
        speakers = listOf(VoiceSpeaker("alan", "Alan", 0)),
    )

    val studio = VoicePack(
        id = "studio",
        label = "Studio voices, British",
        about = "The most human-sounding voices: four British men. Needs a quicker phone.",
        kind = VoiceKind.KOKORO,
        url = BASE + "kokoro-int8-multi-lang-v1_0.tar.bz2",
        bytes = 132_353_410,
        folder = "kokoro-int8-multi-lang-v1_0",
        modelFile = "model.int8.onnx",
        lexicon = "lexicon-gb-en.txt",
        speakers = listOf(
            VoiceSpeaker("george", "George", 26),
            VoiceSpeaker("lewis", "Lewis", 27),
            VoiceSpeaker("daniel", "Daniel", 24),
            VoiceSpeaker("fable", "Fable", 25),
        ),
        gain = 1.7f,
    )

    val all = listOf(alan, studio)

    fun byId(id: String): VoicePack? = all.firstOrNull { it.id == id }

    /** A saved choice looks like "studio/george"; a bare pack id picks its first speaker. */
    fun resolve(choice: String): Pair<VoicePack, VoiceSpeaker>? {
        val (packId, speakerId) = choice.split('/', limit = 2).let { it[0] to it.getOrNull(1) }
        val pack = byId(packId) ?: return null
        val speaker = pack.speakers.firstOrNull { it.id == speakerId } ?: pack.speakers.first()
        return pack to speaker
    }

    fun choiceId(pack: VoicePack, speaker: VoiceSpeaker) = "${pack.id}/${speaker.id}"
}

/** Turns up quiet audio without harsh clipping: soft-limits anything above [knee]. */
fun softLimit(v: Float, knee: Float = 0.8f): Float {
    val a = kotlin.math.abs(v)
    if (a <= knee) return v
    val over = (a - knee) / (1f - knee)
    val shaped = knee + (1f - knee) * kotlin.math.tanh(over)
    return if (v < 0) -shaped else shaped
}

/** Text shaped for a neural voice: symbols said as words, and long sentences cut so speech starts sooner. */
object VoiceText {
    private val emoji = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{FE0F}\\x{200D}]")

    fun clean(text: String): String = Speakable.of(text)
        .replace(emoji, "")
        .replace(Regex("""(\d)\s*°\s*C\b"""), "$1 degrees")
        .replace(Regex("""(\d)\s*°"""), "$1 degrees")
        .replace(Regex("""₹\s*([\d,]+(?:\.\d+)?)"""), "$1 rupees")
        .replace(Regex("""\$\s*([\d,]+(?:\.\d+)?)"""), "$1 dollars")
        .replace(Regex("""(\d)\s*%"""), "$1 percent")
        .replace(" & ", " and ")
        .replace(Regex("""(\d),(\d{3})"""), "$1$2")
        .replace(Regex("""\s+"""), " ")
        .trim()

    /**
     * Splits one sentence into pieces of at most [max] characters at commas, semicolons or dashes,
     * so a long answer starts playing after the first short piece is ready.
     */
    fun pieces(sentence: String, max: Int = 140): List<String> {
        val s = sentence.trim()
        if (s.length <= max) return listOf(s).filter { it.isNotEmpty() }
        val out = mutableListOf<String>()
        var rest = s
        while (rest.length > max) {
            val window = rest.substring(0, max)
            val cut = listOf(", ", "; ", ": ", " - ", " — ").mapNotNull { sep -> window.lastIndexOf(sep).takeIf { it > 20 }?.let { it + sep.trimEnd().length } }.maxOrNull()
                ?: window.lastIndexOf(' ').takeIf { it > 20 }
                ?: max
            out += rest.substring(0, cut).trim()
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) out += rest
        return out
    }

    private val joints = Regex(""" (?=(?:and|but|because|so|which|who|that|when|while|if|with|for|from|to|in|on|at|by|then|or) )""", RegexOption.IGNORE_CASE)

    /**
     * 4.1.0: [sentence] in pieces for a voice made on the phone. [ratio] is how long this phone takes to make a second of speech.
     * The first piece is as short as it must be for the voice to start in about a third of a second, and each one after it is as
     * long as can be made while the one before is still being said. A quick phone, or a short sentence, gets it whole.
     */
    fun paced(sentence: String, ratio: Float, max: Int = 140): List<String> {
        val s = sentence.trim(); if (s.isEmpty()) return emptyList()
        if (ratio <= 0f || s.length * CHAR_MS * ratio <= 420) return pieces(s, max)
        val out = mutableListOf<String>(); var rest = s; var size = (340 / (CHAR_MS * ratio)).toInt().coerceIn(26, max)
        while (rest.length > size + 14) {
            // A little past the size is fine when it's the end of a phrase; a cut in the middle of one is heard.
            val w = rest.substring(0, minOf(rest.length, size + size / 3))
            val cut = listOf(", ", "; ", ": ", " - ", " — ").mapNotNull { sep -> w.lastIndexOf(sep).takeIf { it >= 14 }?.let { it + sep.trimEnd().length } }.maxOrNull()
                ?: joints.findAll(w).map { it.range.first }.lastOrNull { it >= 16 }
                ?: rest.substring(0, size).lastIndexOf(' ').takeIf { it >= 14 } ?: break
            out += rest.substring(0, cut).trim(); rest = rest.substring(cut).trim()
            size = minOf(max, (out.last().length * 0.85 / ratio.coerceAtLeast(0.2f)).toInt()).coerceAtLeast(26)
        }
        if (rest.length > max) out += pieces(rest, max) else if (rest.isNotEmpty()) out += rest
        return out
    }
    /** About how long one letter takes to say. */
    private const val CHAR_MS = 66
}

/**
 * Keeps track of how fast this phone makes speech: the time spent making audio divided by the
 * length of the audio. Under 1.0 means it talks without pauses.
 */
class VoiceSpeed {
    private var made = 0L
    private var heard = 0L

    fun add(generateMillis: Long, audioMillis: Long) {
        if (audioMillis <= 0) return
        made += generateMillis; heard += audioMillis
        // Weigh recent sentences more, so a one-off slow start doesn't stick.
        if (heard > 120_000) { made /= 2; heard /= 2 }
    }

    val samples: Boolean get() = heard > 0
    val ratio: Float get() = if (heard == 0L) 0f else made.toFloat() / heard

    fun verdict(): String = when {
        !samples -> "Not measured yet"
        ratio < 0.5f -> "Fast on this phone"
        ratio < 1.0f -> "Keeps up on this phone"
        else -> "Slow on this phone: Alan will answer quicker"
    }
}
