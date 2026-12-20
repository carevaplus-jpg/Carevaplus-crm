package com.jithish.jarvis.core

/** 0.7.0: hand movements, as opposed to the hand shapes [GestureDebouncer] reads. */
enum class Motion { Wave, SwipeLeft, SwipeRight }

/**
 * Reads hand movements from where the palm is in each camera frame (0 to 1 across and down the
 * picture, as the owner sees it in a mirror):
 *  - a wave is an open hand moving side to side at least three times within 1.6 seconds,
 *  - a swipe is one quick, mostly level sweep across a third of the picture within 0.6 s.
 * After any movement there's a short rest, so one wave never counts twice and a wave is never
 * read as two swipes.
 */
class MotionTracker(
    private val swipeDistance: Float = 0.33f,
    private val swipeMaxMs: Long = 600,
    private val waveTurns: Int = 3,
    private val waveWindowMs: Long = 1600,
    private val waveMinSwing: Float = 0.06f,
    private val restMs: Long = 1200,
    private val confirmMs: Long = 250,
) {
    private data class P(val x: Float, val y: Float, val t: Long, val open: Boolean)

    private val track = ArrayDeque<P>()
    private var restUntil = Long.MIN_VALUE
    private var lastSeen = Long.MIN_VALUE

    /** A swipe that waits a moment, to be sure the hand doesn't swing back into a wave. */
    private var pending: Pair<Motion, Long>? = null
    private var pendingX = 0f

    /** Feeds one frame. [x] and [y] are null when no hand is seen. Returns a movement once, when it's complete. */
    fun feed(x: Float?, y: Float?, openPalm: Boolean, nowMs: Long): Motion? {
        if (x == null || y == null) {
            // A hand that leaves the picture ends the movement (a swipe often does).
            val m = if (nowMs < restUntil) null else pending?.first ?: checkSwipe()
            if (m != null) { rest(nowMs); return m }
            if (nowMs - lastSeen > 300) { track.clear(); pending = null }
            return null
        }
        lastSeen = nowMs
        track.addLast(P(x, y, nowMs, openPalm))
        while (track.isNotEmpty() && nowMs - track.first().t > waveWindowMs) track.removeFirst()
        if (nowMs < restUntil) return null
        checkWave()?.let { rest(nowMs); return it }
        pending?.let { (m, since) ->
            val back = if (m == Motion.SwipeRight) pendingX - x else x - pendingX
            if (back >= waveMinSwing) { pending = null; return null } // swinging back: a wave is starting
            if (m == Motion.SwipeRight) pendingX = maxOf(pendingX, x) else pendingX = minOf(pendingX, x)
            if (nowMs - since >= confirmMs) { rest(nowMs); return m }
            return null
        }
        checkSwipe()?.let { pending = it to nowMs; pendingX = x }
        return null
    }

    private fun rest(nowMs: Long) { restUntil = nowMs + restMs; track.clear(); pending = null }

    private fun checkWave(): Motion? {
        if (track.size < 6) return null
        if (track.count { it.open } < track.size * 0.6) return null
        // Count changes of direction, ignoring wobbles smaller than a minimum swing.
        var turns = 0
        var dir = 0
        var anchor = track.first().x
        for (p in track) {
            val d = p.x - anchor
            if (dir >= 0 && d <= -waveMinSwing) { if (dir == 1) turns++; dir = -1; anchor = p.x }
            else if (dir <= 0 && d >= waveMinSwing) { if (dir == -1) turns++; dir = 1; anchor = p.x }
            else if ((dir == 1 && p.x > anchor) || (dir == -1 && p.x < anchor)) anchor = p.x
        }
        val ys = track.map { it.y }
        val level = (ys.maxOrNull() ?: 0f) - (ys.minOrNull() ?: 0f) < 0.35f
        return if (turns >= waveTurns - 1 && level) Motion.Wave else null
    }

    private fun checkSwipe(): Motion? {
        if (track.size < 3) return null
        val last = track.last()
        // Look back over the last [swipeMaxMs] for the start of a sweep.
        val window = track.filter { last.t - it.t <= swipeMaxMs }
        if (window.size < 3) return null
        val first = window.first()
        val dx = last.x - first.x
        val dy = last.y - first.y
        if (kotlin.math.abs(dx) < swipeDistance || kotlin.math.abs(dy) > kotlin.math.abs(dx) * 0.6f) return null
        // It must be one sweep, not a wave: the hand keeps going the same way.
        val steps = window.zipWithNext { a, b -> b.x - a.x }
        val against = steps.filter { if (dx > 0) it < -0.03f else it > 0.03f }.sumOf { kotlin.math.abs(it).toDouble() }
        if (against > kotlin.math.abs(dx) * 0.25) return null
        return if (dx > 0) Motion.SwipeRight else Motion.SwipeLeft
    }

    fun reset() { track.clear(); pending = null }
}
