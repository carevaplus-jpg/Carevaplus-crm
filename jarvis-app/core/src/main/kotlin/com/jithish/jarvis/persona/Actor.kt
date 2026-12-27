package com.jithish.jarvis.persona

import java.util.concurrent.ConcurrentLinkedQueue

/**
 * The character on one screen: takes what JARVIS is doing, what was said and how the voice sounds, and turns it
 * into the acting that [Rig] shows. One of these runs wherever the character stands, on the phone and on the TV.
 * Any thread may tell it something; it happens with the next picture.
 */
class Actor(look: Look, val lips: LipTrack = LipTrack()) {
    @Volatile var rig = Rig(look); private set
    private var last = 0L; private var heardLast = ""; private var talked = 0L; private var doing = Doing.Calm; private val told = ConcurrentLinkedQueue<Actor.() -> Unit>()
    /** How loud the owner is while JARVIS listens, 0 to 1. */ @Volatile var ear = 0f
    /** While its own voice is heard here. */ @Volatile var speaking = false; private set

    fun on(what: Actor.() -> Unit) { told += what }
    /** Another of JARVIS's people takes over, and says hello. */
    fun wear(l: Look) = on { if (rig.look !== l) { val old = rig; rig = Rig(l).also { it.eyesOn = old.eyesOn; it.night = old.night; it.music = old.music; it.now(doing) }; rig.play("wave", 1.8f); rig.feel(Feeling.Happy, 2.4f) } }
    fun now(d: Doing) { if (d != doing) on { doing = d } }
    /** What the owner said; the face answers before the words do. */
    fun heard(text: String) = on { if (text.isNotBlank() && text != heardLast) { heardLast = text; val f = Heart.of(text, false); if (f != Feeling.Calm) rig.feel(f, 2.4f) } }
    /** A sentence as it begins to be heard. */
    private fun says(text: String) { val f = Heart.of(text, true); val g = Heart.gesture(text); val long = (0.9f + text.length * 0.062f).coerceIn(1.6f, 6f); if (f != Feeling.Calm) rig.feel(f, long); if (g.isNotEmpty()) rig.play(g, 1.7f) }

    /** While its picture rests: whether something has happened that it should move for. */
    @Synchronized fun stirs(now: Long): Boolean { while (true) (told.poll() ?: break)(this); return rig.lively || doing != Doing.Calm || rig.eyesOn != null || lips.at(now) != null }

    /** Moves everything on to [now] (thousandths of a second). True while it should be drawn often. */
    @Synchronized fun frame(now: Long): Boolean {
        while (true) (told.poll() ?: break)(this)
        val dt = if (last == 0L) 0.016f else ((now - last) / 1000f).coerceIn(0.001f, 0.1f); last = now
        lips.news(now).takeIf { it.isNotEmpty() }?.let(::says); val m = lips.at(now); if (m != null) talked = now; speaking = m != null
        // The voice decides when it is talking; between two sentences it doesn't fall back to standing about.
        val d = if (m != null || talked != 0L && now - talked < 420) Doing.Speaking else if (doing == Doing.Speaking) (if (now - talked < 1500) Doing.Speaking else Doing.Calm) else doing; rig.now(d)
        rig.open = m?.open ?: 0f; rig.wide = m?.wide ?: 0f; rig.round = m?.round ?: 0f; rig.level = if (m != null) m.loud else if (d == Doing.Listening) ear else 0f
        rig.step(dt); return rig.lively
    }
}
