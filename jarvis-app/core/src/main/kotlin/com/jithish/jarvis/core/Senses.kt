package com.jithish.jarvis.core

/** What the owner told JARVIS with a hand or their eyes. */
enum class SenseEvent { Yes, No, Stop, Talk, Look, ScrollUp, ScrollDown }

/**
 * Turns the camera's frame-by-frame hand guesses into deliberate commands. A gesture has to
 * be held for a few frames in a row to count, fires once, and can't fire again until the hand
 * changes or a short cooldown passes, so a waving hand doesn't trigger anything by accident.
 */
class GestureDebouncer(
    private val holdFrames: Int = 4,
    private val minScore: Float = 0.6f,
    private val cooldownMs: Long = 1500,
) {
    private var current: String? = null
    private var count = 0
    private var fired = false
    private var lastFireAt = Long.MIN_VALUE / 2

    fun feed(label: String?, score: Float, nowMs: Long): SenseEvent? {
        val clean = label?.takeIf { score >= minScore && it != "None" && eventFor(it) != null }
        if (clean != current) { current = clean; count = 0; fired = false }
        if (clean == null) return null
        count++
        if (fired || count < holdFrames || nowMs - lastFireAt < cooldownMs) return null
        fired = true
        lastFireAt = nowMs
        return eventFor(clean)
    }

    companion object {
        /** MediaPipe's built-in gesture names. */
        fun eventFor(label: String): SenseEvent? = when (label) {
            "Thumb_Up" -> SenseEvent.Yes
            "Thumb_Down" -> SenseEvent.No
            "Open_Palm" -> SenseEvent.Stop
            "Pointing_Up" -> SenseEvent.Talk
            "Victory" -> SenseEvent.Look
            else -> null
        }
    }
}

/**
 * Eye control from face blendshape scores (0 to 1): look up or down and hold it to scroll,
 * close both eyes for about a second to start talking. Ordinary blinks are far shorter
 * (0.1 to 0.4 s), so they never count.
 */
class GazeTracker(
    private val lookThreshold: Float = 0.5f,
    private val holdMs: Long = 450,
    private val repeatMs: Long = 700,
    private val blinkThreshold: Float = 0.55f,
    private val longBlinkMinMs: Long = 700,
    private val longBlinkMaxMs: Long = 2500,
) {
    private var lookDir: SenseEvent? = null
    private var lookSince = 0L
    private var lastScroll = 0L
    private var closedSince: Long? = null

    fun feed(scores: Map<String, Float>?, nowMs: Long): SenseEvent? {
        if (scores == null) { reset(); return null }
        fun avg(a: String, b: String) = ((scores[a] ?: 0f) + (scores[b] ?: 0f)) / 2f
        val blink = minOf(scores["eyeBlinkLeft"] ?: 0f, scores["eyeBlinkRight"] ?: 0f)

        // Long blink: both eyes closed, then opened again after 0.7 to 2.5 seconds.
        if (blink >= blinkThreshold) {
            if (closedSince == null) closedSince = nowMs
            lookDir = null
            return null
        }
        closedSince?.let { start ->
            closedSince = null
            val held = nowMs - start
            if (held in longBlinkMinMs..longBlinkMaxMs) return SenseEvent.Talk
        }
        if (blink > 0.35f) { lookDir = null; return null } // half-closed eyes read as looking down

        val up = avg("eyeLookUpLeft", "eyeLookUpRight")
        val down = avg("eyeLookDownLeft", "eyeLookDownRight")
        val dir = when {
            up >= lookThreshold && up > down -> SenseEvent.ScrollUp
            down >= lookThreshold && down > up -> SenseEvent.ScrollDown
            else -> null
        }
        if (dir != lookDir) { lookDir = dir; lookSince = nowMs; lastScroll = 0L; return null }
        if (dir == null) return null
        if (nowMs - lookSince < holdMs) return null
        if (lastScroll != 0L && nowMs - lastScroll < repeatMs) return null
        lastScroll = nowMs
        return dir
    }

    fun reset() { lookDir = null; closedSince = null; lastScroll = 0L }
}
