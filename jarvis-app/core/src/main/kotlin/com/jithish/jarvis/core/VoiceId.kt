package com.jithish.jarvis.core

import kotlinx.serialization.Serializable
import kotlin.math.sqrt

/**
 * 0.7.0: Voice ID. JARVIS learns the owner's voice from a few "Hey Jarvis" samples and then
 * checks each "Hey Jarvis" it hears. Only the voice's numeric fingerprint is kept, encrypted on
 * the phone; no recording is kept and nothing goes to the cloud.
 *
 * When the voice doesn't match (someone else said "Hey Jarvis"), JARVIS still answers general
 * questions but keeps private things to itself: messages, notifications, calendar, calls,
 * memory and the screen.
 */
@Serializable
data class VoiceProfile(
    /** The average fingerprint, length 1. */
    val centroid: List<Float>,
    /** Each sample's fingerprint, kept to judge how much the owner's own voice varies. */
    val samples: List<List<Float>>,
    val model: String,
    val createdAt: Long,
)

enum class VoiceCheck { Owner, NotOwner, Unknown }

object VoiceId {
    /** How many "Hey Jarvis" samples enrolment asks for. */
    const val SAMPLES = 5
    /** Shortest useful sample, in seconds of speech. */
    const val MIN_SECONDS = 0.6f

    /**
     * What another voice can't open on a locked phone: things that show or send what's private.
     * 3.0.0: never the TV, music, volume, lights, the computer's buttons or anything else harmless.
     */
    val privateTools = setOf(
        Tools.MESSAGE, Tools.CALL, Tools.NOTIFICATIONS, Tools.CALENDAR, Tools.READ_SCREEN, Tools.SCREEN_SENSE,
        Tools.RECALL, Tools.FORGET, Tools.FIND_FILES, Tools.READ_FILE, Tools.OPEN_FILE, Tools.LIVE, Tools.ABOUT_ME,
        Tools.TAUGHT, Tools.BUSINESS, Tools.WAITING,
    )

    fun normalize(v: FloatArray): FloatArray {
        var s = 0.0
        for (x in v) s += x * x
        val n = sqrt(s).toFloat()
        return if (n <= 1e-9f) v.copyOf() else FloatArray(v.size) { v[it] / n }
    }

    fun cosine(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0.0; var na = 0.0; var nb = 0.0
        for (i in a.indices) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
        if (na <= 0 || nb <= 0) return 0f
        return (dot / (sqrt(na) * sqrt(nb))).toFloat()
    }

    /** Builds the profile from enrolment samples. Returns null with fewer than 3 usable ones. */
    fun enroll(samples: List<FloatArray>, model: String, now: Long = System.currentTimeMillis()): VoiceProfile? {
        val good = samples.filter { it.isNotEmpty() }.map(::normalize)
        if (good.size < 3 || good.map { it.size }.distinct().size != 1) return null
        val dim = good[0].size
        val mean = FloatArray(dim) { i -> good.sumOf { it[i].toDouble() }.toFloat() / good.size }
        return VoiceProfile(normalize(mean).toList(), good.map { it.toList() }, model, now)
    }

    /**
     * How well the enrolment samples agree with each other (their lowest similarity to the
     * average). Low agreement means a noisy room or different speakers, so enrolment is redone.
     */
    fun consistency(p: VoiceProfile): Float {
        val c = p.centroid.toFloatArray()
        return p.samples.minOfOrNull { cosine(it.toFloatArray(), c) } ?: 0f
    }

    /**
     * The match threshold for this owner: a little below how their own samples score against
     * the average, but never looser than [floor] or stricter than [ceiling].
     */
    fun threshold(p: VoiceProfile, floor: Float = 0.5f, ceiling: Float = 0.66f): Float {
        val c = p.centroid.toFloatArray()
        val own = p.samples.map { cosine(it.toFloatArray(), c) }.sorted()
        if (own.isEmpty()) return floor
        return (own.first() - 0.10f).coerceIn(floor, ceiling)
    }

    const val UNSURE = 0.18f

    /** Learns from a clip the owner says was them, so the same mistake isn't made twice. */
    fun learn(p: VoiceProfile, embedding: FloatArray): VoiceProfile {
        if (embedding.size != p.centroid.size) return p
        val all = (p.samples.map { it.toFloatArray() } + normalize(embedding)).takeLast(12)
        return enroll(all, p.model, p.createdAt) ?: p
    }

    fun score(p: VoiceProfile, embedding: FloatArray): Float = cosine(p.centroid.toFloatArray(), embedding)

    fun check(p: VoiceProfile?, embedding: FloatArray?, strictness: Float = 0f): VoiceCheck {
        if (p == null || embedding == null || embedding.size != p.centroid.size) return VoiceCheck.Unknown
        val s = score(p, embedding); val pass = threshold(p) + strictness
        // 3.0.0: a cold, a noisy room or a far-off phone lowers the score. Only a clearly different voice is a stranger.
        return if (s >= pass) VoiceCheck.Owner else if (s < pass - UNSURE) VoiceCheck.NotOwner else VoiceCheck.Unknown
    }

    /** Seconds of sound above the noise floor in a 16 kHz clip, to reject near-silent samples. */
    fun voicedSeconds(samples: ShortArray, rate: Int = 16000): Float {
        if (samples.isEmpty()) return 0f
        val frame = rate / 50 // 20 ms
        val energies = ArrayList<Double>()
        var i = 0
        while (i + frame <= samples.size) {
            var s = 0.0
            for (k in i until i + frame) { val v = samples[k].toDouble(); s += v * v }
            energies += sqrt(s / frame); i += frame
        }
        if (energies.isEmpty()) return 0f
        val sorted = energies.sorted()
        val floor = sorted[sorted.size / 10]
        val loud = maxOf(floor * 3.0, 300.0)
        return energies.count { it > loud } * 0.02f
    }

    fun toFloats(pcm: ShortArray, n: Int = pcm.size): FloatArray = FloatArray(n) { pcm[it] / 32768f }
}

/**
 * Remembers whose voice woke JARVIS, for the conversation that follows: a voice wake that
 * matched the owner opens private things for two minutes; a voice that didn't match closes
 * them until the owner unlocks the phone or speaks again.
 */
class VoiceGate(private val now: () -> Long = System::currentTimeMillis) {
    private var verifiedUntil = 0L
    private var strangerUntil = 0L

    fun onVoiceWake(result: VoiceCheck) {
        when (result) {
            VoiceCheck.Owner -> { verifiedUntil = now() + WINDOW_MS; strangerUntil = 0 }
            VoiceCheck.NotOwner -> { strangerUntil = now() + WINDOW_MS; verifiedUntil = 0 }
            VoiceCheck.Unknown -> Unit
        }
    }

    /** Typing in the unlocked app, or unlocking the phone, proves it's the owner. */
    fun onOwnerProof() { strangerUntil = 0; verifiedUntil = now() + WINDOW_MS }

    val strangerTalking: Boolean get() = now() < strangerUntil
    val ownerVerified: Boolean get() = now() < verifiedUntil

    /**
     * True when [tool] must wait because a clearly different voice woke JARVIS on a locked phone.
     * 3.0.0: an unlocked phone is open to whoever holds it anyway, so there nothing is refused.
     */
    fun blocks(tool: String, voiceIdOn: Boolean, locked: Boolean = true): Boolean = voiceIdOn && locked && strangerTalking && (tool in VoiceId.privateTools || Tools.connected(tool))

    /** 3.7.0: the one asking spoke into the TV's remote, which anyone in the room can pick up. */
    @Volatile var guest = false
    fun shuts(tool: String): Boolean = guest && (tool in VoiceId.privateTools || tool in guestShut || Tools.connected(tool))
    private val guestShut = setOf(Tools.REMEMBER, Tools.REMEMBER_PERSON, Tools.PC, Tools.TRANSLATE_SCREEN, Tools.SCREEN_ACTION, Tools.LATER, Tools.ROUTINE, Tools.INK, Tools.GUIDE)

    companion object { const val WINDOW_MS = 2 * 60_000L }
}
