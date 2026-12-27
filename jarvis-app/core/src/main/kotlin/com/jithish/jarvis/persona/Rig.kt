package com.jithish.jarvis.persona

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** What JARVIS is doing. */
enum class Doing { Calm, Listening, Thinking, Speaking, Working }

/** What the character feels about what is going on. */
enum class Feeling { Calm, Happy, Excited, Love, Laugh, Proud, Curious, Surprised, Sad, Sorry, Worried, Firm, Sleepy, Dizzy }

/** Where a hand is, which way its fingers and its palm look, and its shape (0 open, 1 fist, 2 pointing, 3 thumb up). Given for the left; the right is its mirror. */
internal class Hand(val x: Float, val y: Float, val z: Float, val fx: Float, val fy: Float, val fz: Float, val px: Float, val py: Float, val pz: Float, val shape: Int = 0)

internal class Face(val brow: Float = 0f, val brow2: Float = brow, val tilt: Float = 0f, val squint: Float = 0f, val smile: Float = 0.35f, val open: Float = 0.93f, val pupil: Float = 1f, val blush: Float = 0f, val nod: Float = 0f, val lean: Float = 0f, val low: Float = 0f, val mouth: Float = 0f)

/**
 * Brings a character to life: it breathes, blinks, looks about, listens, thinks, talks with its hands, shows
 * what it feels, and swings when it's carried. Nothing here knows about phones or TVs, so all of it is tested on a computer.
 */
class Rig(val look: Look, seed: Int = 7) {
    private val dice = Random(seed)
    var doing = Doing.Calm; private set
    private var feeling = Feeling.Calm; private var feltFor = 0f; private var feelUntil = 0f
    /** The mouth as heard in the voice: open, wide, round; and how loud it is. */
    var open = 0f; var wide = 0f; var round = 0f; var level = 0f
    /** Something to look at, from the character: x right, y up, about -1 to 1; null: it looks where it likes. */
    var eyesOn: FloatArray? = null
    /** Being carried, and how fast (screens a second, x right, y up). */
    var carried = false; var pullX = 0f; var pullY = 0f
    /** Music is playing. */ var music = false
    /** The hour makes it drowsy. */ var night = false

    // What the drawing reads.
    val bones = Array(Bone.COUNT) { Mat() }; val face = FloatArray(16); val state = FloatArray(4); val glow = look.glow.copyOf(); val headAt = FloatArray(3)
    var time = 0f; private set; var x = 0f; private set
    var floorDark = 0.5f; private set; var floorLight = 0f; private set; var floorSize = 0.75f; private set; var ringSize = 1.25f; private set
    /** True while something moves that is worth drawing often. */
    val lively get() = doing != Doing.Calm || carried || feltFor > 0f || gesture > 0f || landed < 1.2f || abs(swing.speed) > 0.05f || music

    private val blinkL = Spring(1f, 9f); private val blinkR = Spring(1f, 9f); private var shut = 0f; private var nextBlink = 1.4f; private var twice = false
    private val gx = Spring(0f, 7f); private val gy = Spring(0f, 7f); private var lookX = 0f; private var lookY = 0f; private var nextLook = 1f
    private val hx = Spring(0f, 1.7f, 0.85f); private val hy = Spring(0f, 1.7f, 0.85f); private val hz = Spring(0f, 1.6f, 0.7f)
    private val f = Array(12) { Spring(0f, 4.5f, 0.85f) }
    private val sway = Spring(0f, 1.2f, 0.9f); private val bob = Spring(0f, 2.6f, 0.45f); private val lean = Spring(0f, 1.8f, 0.8f); private val twist = Spring(0f, 1.6f, 0.8f)
    private val swing = Spring(0f, 1.25f, 0.16f); private val lift = Spring(0f, 3f, 0.6f)
    private val tuftX = Spring(0f, 2.4f, 0.22f); private val tuftZ = Spring(0f, 2.4f, 0.22f); private val tailZ = Spring(0f, 1.5f, 0.2f); private val tail2 = Spring(0f, 1.7f, 0.16f)
    private val hands = Array(2) { Array(9) { Spring(0f, 2.9f, 0.78f) } }; private val shape = IntArray(2); private val wish = arrayOf(REST, REST); private var handsFast = 1f
    private var gesture = 0f; private var gestureFor = 0f; private var act = ""; private var beat = 0f; private var talkPose = 0; private var landed = 9f; private var lastHead = 0f; private var lastHeadZ = 0f; private var hop = 0f
    private val sRing = Array(3) { Spring(0f, 2.2f) }; private val loud = Spring(0f, 9f)

    init { for (s in 0..1) put(s, REST, true); f[4].jump(0.35f); f[5].jump(1f) }

    fun now(d: Doing) { if (d == doing) return; val was = doing; doing = d; nextLook = min(nextLook, time + 0.1f)
        if (d == Doing.Listening) { bob.kick(1.1f); beat = 0f }
        if (d == Doing.Speaking) { beat = 0f; talkPose = dice.nextInt(4) }
        if (was == Doing.Thinking && d == Doing.Speaking) { bob.kick(1.5f); f[0].kick(6f); f[1].kick(6f) } }

    /** Shows [what] for [seconds], then lets it go. */
    /** A blink with the next step. */ fun blink() { nextBlink = 0f; twice = false }
    /** Eyes open and nothing under way: a moment in which its picture may rest. */ val settled get() = !lively && shut < -0.45f
    fun feel(what: Feeling, seconds: Float = 3.2f) { if (what != feeling && what != Feeling.Calm) when (what) { Feeling.Surprised -> { bob.kick(3f); blinkL.jump(1.2f); blinkR.jump(1.2f) }; Feeling.Happy, Feeling.Excited, Feeling.Laugh -> bob.kick(2f); else -> {} }
        feeling = what; feltFor = seconds; feelUntil = time + seconds; if (what != Feeling.Calm) GESTURE[what]?.let { play(it, min(seconds, 2.6f)) } }
    /** A gesture by name: "wave", "thumb", "cheer", "heart", "shrug", "point", "hop", "clap", "bow", "no", "yes", "dance". */
    fun play(what: String, seconds: Float = 1.9f) { act = what; gesture = seconds; gestureFor = seconds; if (what == "hop" || what == "cheer") hop = 1f }
    /** Touched: it notices, and looks at you. */
    fun poke() { f[2].kick(3f); bob.kick(-3.2f); shut = 0.12f; play("wave", 1.5f); feel(Feeling.Happy, 2.2f) }
    /** Put down again: it lands and finds its feet. */
    fun land() { carried = false; landed = 0f; bob.kick(-4.5f); swing.kick(-swing.v * 3f); if (abs(swing.v) > 22f || abs(swing.speed) > 160f) feel(Feeling.Dizzy, 2.4f) }

    private fun put(s: Int, h: Hand, now: Boolean = false, dt: Float = 0f) {
        val g = floatArrayOf(h.x, h.y, h.z, h.fx, h.fy, h.fz, h.px, h.py, h.pz); for (i in 0..8) if (now) hands[s][i].jump(g[i]) else hands[s][i].to(g[i], dt, 2.9f * handsFast)
    }

    fun step(dt0: Float) {
        val dt = dt0.coerceIn(0.0001f, 0.1f); time += dt; val t = time; landed += dt
        if (feltFor > 0f) { feltFor -= dt; if (feltFor <= 0f) feeling = Feeling.Calm }
        if (gesture > 0f) { gesture -= dt; if (gesture <= 0f) act = "" }
        level = sat(level); val l = loud.to(level, dt); beat += dt
        val drowsy = night && doing == Doing.Calm && feltFor <= 0f && !carried
        val m = FACES[feeling]!!.let { if (carried && feeling == Feeling.Calm) CARRIED else if (feeling == Feeling.Calm) when (doing) { Doing.Listening -> LISTEN; Doing.Thinking -> THINK; Doing.Working -> WORK; else -> if (drowsy) FACES[Feeling.Sleepy]!! else it } else it }

        // ---- eyes ----
        if (t > nextBlink) { shut = 0.09f; nextBlink = t + if (twice) 0.22f else (1.6f + dice.nextFloat() * 4.2f) * (if (doing == Doing.Listening) 1.3f else 1f); twice = !twice && dice.nextFloat() < 0.16f }
        shut -= dt; val lid = if (shut > 0f) 0f else 1f
        val wantOpen = m.open * lid; val wantOpenR = m.open * lid
        blinkL.to(wantOpen, dt, if (lid == 0f) 16f else 8f); blinkR.to(wantOpenR, dt, if (lid == 0f) 16f else 8f)
        if (t > nextLook) { nextLook = t + when (doing) { Doing.Listening -> 1.4f + dice.nextFloat() * 2.2f; Doing.Speaking -> 0.8f + dice.nextFloat() * 1.8f; Doing.Thinking -> 0.7f + dice.nextFloat() * 1.1f; else -> 1.2f + dice.nextFloat() * 3.4f }
            val away = dice.nextFloat() < when (doing) { Doing.Listening -> 0.12f; Doing.Speaking -> 0.32f; Doing.Thinking -> 1f; else -> 0.45f }
            if (doing == Doing.Thinking) { lookX = (if (dice.nextFloat() < 0.7f) 1f else -1f) * (0.45f + dice.nextFloat() * 0.4f); lookY = 0.55f + dice.nextFloat() * 0.35f }
            else if (away) { lookX = (dice.nextFloat() - 0.5f) * 1.7f; lookY = (dice.nextFloat() - 0.45f) * 0.9f } else { lookX = (dice.nextFloat() - 0.5f) * 0.10f; lookY = (dice.nextFloat() - 0.5f) * 0.08f } }
        val e = eyesOn; val tx = e?.get(0)?.coerceIn(-1.3f, 1.3f) ?: if (carried) pullX.coerceIn(-1f, 1f) * 0.4f else lookX; val ty = e?.get(1)?.coerceIn(-1.1f, 1.1f) ?: if (carried) 0.25f else lookY
        gx.to(tx, dt, 7f); gy.to(ty, dt, 7f)

        // ---- head and body ----
        val talk = if (doing == Doing.Speaking) 1f else 0f; val dance = if ((music || act == "dance") && doing == Doing.Calm && !carried && feeling == Feeling.Calm) 1f else 0f; val bt = t * 2f * PI.toFloat() * 1.85f
        val nodding = if (act == "yes") sin((gestureFor - gesture) * 11f) * 11f else if (act == "bow") 24f * sin(PI.toFloat() * sat((gestureFor - gesture) / gestureFor)) else 0f
        val shaking = if (act == "no") sin((gestureFor - gesture) * 10f) * 18f else if (feeling == Feeling.Dizzy) sin(t * 5f) * 9f else 0f
        hy.to(tx * 24f + shaking + talk * sin(t * 1.3f) * 4f, dt, if (act == "no") 4f else 1.7f)
        hx.to(-ty * 13f + m.nod + nodding + talk * (l * 7f - 2f) + dance * sin(bt) * 4f, dt, if (act == "yes" || talk > 0f) 4f else 1.7f)
        hz.to(m.lean + talk * sin(t * 0.9f + 1f) * 3.5f + dance * sin(bt / 2f) * 7f + sin(t * 0.37f) * 1.2f + (if (feeling == Feeling.Laugh) sin(t * 17f) * 2.2f else 0f), dt)
        val breath = sin(t * 2f * PI.toFloat() * (if (drowsy) 0.17f else 0.25f))
        sway.to(sin(t * 0.55f) * 0.022f + dance * sin(bt / 2f) * 0.07f, dt, if (dance > 0f) 3f else 1.2f); twist.to(tx * 7f + talk * sin(t * 1.1f) * 5f + dance * sin(bt / 2f) * 8f, dt)
        lean.to((when (doing) { Doing.Listening -> 5f; Doing.Working -> 3f; else -> 0f }) + (if (act == "bow") 22f * sin(PI.toFloat() * sat((gestureFor - gesture) / gestureFor)) else 0f) + m.low * 90f, dt)
        if (hop > 0f) { bob.kick(3.6f); hop = 0f }
        bob.to(-m.low - dance * abs(sin(bt / 2f)) * 0.03f + (if (feeling == Feeling.Laugh) abs(sin(t * 9f)) * 0.02f else 0f), dt)
        lift.to(if (carried) 0.10f else 0f, dt)
        swing.to(if (carried) (-pullX * 40f).coerceIn(-55f, 55f) else 0f, dt, if (carried) 1.25f else 1.5f, if (carried) 0.16f else 0.4f)
        val up = bob.v.coerceIn(-0.16f, 0.34f); val squash = if (up < 0f && !carried) 1f + up * 0.35f else 1f + up * 0.12f

        // ---- hands ----
        choose(t, l, talk, dance, bt); for (s in 0..1) put(s, wish[s], false, dt)

        // ---- the bones ----
        val root = Mat(); if (carried || abs(swing.v) > 0.3f) root.move(0f, 2.05f, 0f).turn(0f, 0f, swing.v * 0.62f).move(0f, -2.05f, 0f)
        root.move(0f, lift.v, 0f)
        val h = look.hips; val hips = bones[Bone.HIPS].set(root).move(sway.v, up + breath * 0.004f, 0f); hips.move(h[0], h[1], h[2]).turn(0f, twist.v * 0.35f, -sway.v * 40f).size(1f / sqrt(squash), squash, 1f / sqrt(squash)).move(-h[0], -h[1], -h[2])
        bones[Bone.SKIRT].set(hips)
        val c = look.chest; val chest = bones[Bone.CHEST].set(hips).move(c[0], c[1], c[2]).turn(lean.v, twist.v * 0.65f, sway.v * 55f + hz.v * 0.18f).size(1f + breath * 0.007f, 1f + breath * 0.004f, 1f + breath * 0.016f).move(-c[0], -c[1], -c[2])
        val n = look.neck; val head = bones[Bone.HEAD].set(chest).move(n[0], n[1] + breath * 0.004f, n[2]).turn(hx.v - lean.v * 0.7f, hy.v, hz.v - swing.v * 0.15f).move(-n[0], -n[1], -n[2])
        val hv = (hy.v - lastHead) / dt; val hzv = (hz.v + swing.v - lastHeadZ) / dt; lastHead = hy.v; lastHeadZ = hz.v + swing.v
        tuftZ.to((-hv * 0.020f - hzv * 0.05f).coerceIn(-9f, 9f), dt); tuftX.to((-bob.speed * 5f - hx.speed * 0.02f).coerceIn(-9f, 9f), dt)
        tailZ.to((-hv * 0.05f - hzv * 0.09f - sway.v * 60f).coerceIn(-26f, 26f), dt); tail2.to(tailZ.v * 1.3f, dt)
        bones[Bone.TUFT].set(head).move(0f, 2.70f, 0.05f).turn(tuftX.v, 0f, tuftZ.v).move(0f, -2.70f, -0.05f)
        bones[Bone.TAIL].set(head).move(0.30f, 2.0f, -0.18f).turn(-hx.v * 0.8f + tuftX.v, -hy.v * 0.75f, -hz.v * 0.8f + tailZ.v).move(-0.30f, -2.0f, 0.18f)
        bones[Bone.TAIL2].set(bones[Bone.TAIL]).move(0.36f, 1.60f, 0.10f).turn(tuftX.v * 1.5f, 0f, tail2.v).move(-0.36f, -1.60f, -0.10f)
        head.at(look.head[0], look.head[1], look.head[2], headAt)
        for (s in 0..1) arm(s, chest)
        for (s in 0..1) leg(s, hips, up, t)
        x = sway.v * 2f

        // ---- the face ----
        val laugh = if (feeling == Feeling.Laugh) 0.35f + 0.3f * abs(sin(t * 9f)) else 0f
        val goal = floatArrayOf(m.brow + l * 0.25f * talk, m.brow2 + l * 0.25f * talk, m.tilt, m.squint, m.smile * (1f - 0.35f * talk * sat(open * 2f)), m.pupil + (if (doing == Doing.Listening) 0.08f else 0f), m.blush, if (feeling == Feeling.Love) 1f else 0f)
        for (i in goal.indices) f[i].to(goal[i], dt, if (i == 2) 3.4f else 4.5f)
        face[0] = blinkL.v.coerceIn(0f, 1.25f); face[1] = blinkR.v.coerceIn(0f, 1.25f); face[2] = sat(f[3].v); face[3] = f[5].v.coerceIn(0.6f, 1.5f); face[4] = gx.v; face[5] = gy.v; face[6] = f[0].v; face[7] = f[1].v
        face[8] = f[2].v; face[9] = f[8].to(max(max(open, laugh), m.mouth), dt, 14f, 1f).coerceIn(0f, 1.1f); face[10] = f[9].to(wide, dt, 11f, 1f); face[11] = f[10].to(max(round, if (feeling == Feeling.Surprised) 0.75f else 0f), dt, 11f, 1f)
        face[12] = f[4].v; face[13] = f[6].let { sat(goal[6].let { g -> f[11].to(g, dt, 1.6f, 1f) }) }; face[14] = l; face[15] = sat(f[7].v - 0f)
        state[0] = sRing[0].to(if (doing == Doing.Listening) 1f else 0f, dt); state[1] = sRing[1].to(if (doing == Doing.Thinking || doing == Doing.Working) 1f else 0f, dt); state[2] = sRing[2].to(talk, dt); state[3] = l
        val air = sat(lift.v * 6f + max(up, 0f) * 2.2f); floorDark = 0.50f * (1f - 0.65f * air) * (if (carried) 0f else 1f); floorSize = 0.72f - 0.16f * air; floorLight = if (carried) 0f else 0.10f + 0.35f * state[0] + 0.25f * state[2] * l; ringSize = 1.20f + 0.03f * breath
    }

    private fun choose(t: Float, l: Float, talk: Float, dance: Float, bt: Float) {
        handsFast = 1f; var a = REST; var b = REST
        if (carried) { val k = sin(t * 9f) * 0.05f; a = Hand(0.66f + k, 1.34f - k, 0.18f, 0.9f, -0.3f, 0.3f, 0f, -1f, 0.2f); b = Hand(0.66f - k, 1.34f + k, 0.18f, 0.9f, -0.3f, 0.3f, 0f, -1f, 0.2f) }
        else if (act.isNotEmpty() && act != "dance") { val g = gestureFor - gesture; handsFast = 1.25f
            when (act) {
                "wave" -> b = Hand(0.74f + sin(g * 12f) * 0.075f, 1.93f, 0.24f, 0.25f + sin(g * 12f) * 0.45f, 1f, 0f, 0f, 0f, 1f)
                "thumb" -> b = Hand(0.40f, 1.40f, 0.50f, -0.15f, 0.1f, 1f, -1f, 0f, 0f, 3)
                "cheer" -> { a = Hand(0.56f, 2.02f + sin(g * 13f) * 0.04f, 0.15f, 0.1f, 1f, 0f, -1f, 0f, 0.3f, 1); b = a }
                "heart" -> { a = Hand(0.10f, 1.36f, 0.44f, -0.75f, 0.55f, 0.1f, -0.1f, 0f, -1f); b = Hand(0.05f, 1.41f, 0.40f, -0.75f, 0.45f, 0.1f, -0.1f, 0f, -1f) }
                "shrug" -> { a = Hand(0.66f, 1.36f, 0.34f, 0.75f, 0.35f, 0.5f, 0f, 1f, 0.15f); b = a }
                "point" -> { val e = eyesOn; val left = (e?.get(0) ?: 1f) > 0f; val h = Hand(0.72f, 1.52f + 0.3f * (e?.get(1) ?: 0f), 0.34f, 1f, 0.6f * (e?.get(1) ?: 0f), 0.35f, 0f, -1f, 0.2f, 2); if (left) a = h else b = h }
                "clap" -> { val k = 0.09f + 0.13f * abs(sin(g * 9f)); a = Hand(k, 1.42f, 0.50f, -0.1f, 0.9f, 0.5f, -1f, 0f, 0f); b = a; handsFast = 2.2f }
                "chin" -> b = CHIN
                "cheeks" -> { a = Hand(0.36f, 1.98f, 0.40f, -0.1f, 1f, 0f, -0.5f, 0f, -0.9f); b = a }
                "bow" -> b = Hand(0.05f, 1.36f, 0.42f, -0.9f, 0.3f, 0.1f, 0f, 0f, -1f)
                "clasp" -> { a = Hand(0.10f, 1.16f, 0.40f, -0.75f, -0.25f, 0.3f, 0f, 0.2f, -1f); b = Hand(0.06f, 1.19f, 0.43f, -0.75f, -0.2f, 0.2f, 0f, 0.1f, -1f) }
            } }
        else when (doing) {
            Doing.Thinking -> { b = CHIN; a = Hand(-0.02f, 1.24f, 0.40f, -1f, 0.05f, 0.15f, 0f, -0.4f, -0.9f) }
            Doing.Working -> { val k = sin(t * 8f) * 0.03f; a = Hand(0.24f, 1.30f + k, 0.52f, -0.15f, 0.1f, 1f, 0f, -1f, 0f); b = Hand(0.24f, 1.30f - k, 0.52f, -0.15f, 0.1f, 1f, 0f, -1f, 0f) }
            Doing.Listening -> { a = CLASP; b = CLASP_R }
            Doing.Speaking -> { if (beat > 1.15f && l > 0.35f || beat > 2.8f) { beat = 0f; talkPose = (talkPose + 1 + dice.nextInt(3)) % 5 }; val k = l * 0.05f
                when (talkPose) { 0 -> a = TALK.off(k); 1 -> b = TALK.off(k); 2 -> { a = TALK.off(k); b = TALK.off(k) }; 3 -> { a = CLASP; b = Hand(0.34f, 1.48f + k, 0.52f, 0.0f, 0.75f, 0.6f, -0.6f, 0.1f, 0.7f, 2) }; else -> { a = CLASP; b = CLASP_R } } }
            else -> if (dance > 0f) { val k = sin(bt / 2f); a = Hand(0.48f, 1.28f + k * 0.07f, 0.34f, -0.1f, 0.3f, 1f, -1f, 0f, 0f, 1); b = Hand(0.48f, 1.28f - k * 0.07f, 0.34f, -0.1f, 0.3f, 1f, -1f, 0f, 0f, 1) }
                else if (feeling == Feeling.Calm && ((t / 11f).toInt() % 3) == 1) { a = CLASP; b = CLASP_R }
        }
        wish[0] = a; wish[1] = b; shape[0] = a.shape; shape[1] = b.shape
    }
    private fun Hand.off(k: Float) = Hand(x, y + k, z, fx, fy, fz, px, py, pz, shape)

    private val sh = FloatArray(3); private val el = FloatArray(3); private val ta = FloatArray(3)
    /** Finds the elbow for where the hand should be, and sets the three bones. */
    private fun arm(s: Int, chest: Mat) {
        val sg = if (s == 0) 1f else -1f; val q = hands[s]; val sx = look.shoulder[0] * sg; val sy = look.shoulder[1]; val sz = look.shoulder[2]; val a = look.upper; val b = look.fore
        // Keep the hand out of the body.
        var hx0 = q[0].v; val hy0 = q[1].v; var hz0 = q[2].v; if (hy0 < 1.62f) { val need = 0.36f * 0.36f; val r2 = hx0 * hx0 + hz0 * hz0 * 1.25f; if (r2 < need && hz0 > 0f) hz0 = sqrt((need - hx0 * hx0).coerceAtLeast(0f) / 1.25f) }
        ta[0] = hx0 * sg - sx; ta[1] = hy0 - sy; ta[2] = hz0 - sz; var d = sqrt(ta[0] * ta[0] + ta[1] * ta[1] + ta[2] * ta[2]).coerceAtLeast(0.05f); val dir = floatArrayOf(ta[0] / d, ta[1] / d, ta[2] / d); d = d.coerceIn(0.12f, a + b - 0.008f)
        val ca = ((a * a + d * d - b * b) / (2 * a * d)).coerceIn(-1f, 1f); val along = a * ca; val out = a * sqrt(1 - ca * ca)
        val pole = floatArrayOf(sg * 0.50f, -0.62f, -0.85f); val k = pole[0] * dir[0] + pole[1] * dir[1] + pole[2] * dir[2]; for (i in 0..2) pole[i] -= dir[i] * k; norm(pole)
        for (i in 0..2) { sh[i] = 0f; el[i] = dir[i] * along + pole[i] * out }
        val u = norm(floatArrayOf(el[0], el[1], el[2])); val fo = norm(floatArrayOf(dir[0] * d - el[0], dir[1] * d - el[1], dir[2] * d - el[2])); val plane = norm(cross(u, fo).also { if (abs(it[0]) + abs(it[1]) + abs(it[2]) < 1e-4f) { it[0] = 0f; it[1] = 0f; it[2] = 1f } })
        fun frame(x: FloatArray): Mat { val xs = floatArrayOf(x[0] * sg, x[1] * sg, x[2] * sg); val y = norm(cross(plane, xs)); return Mat().cols(xs, y, plane) }
        val up = frame(u); val lo = frame(fo); val ua = if (s == 0) Bone.ARM_L else Bone.ARM_R
        fun set(bone: Int, m: Mat, px: Float, py: Float, pz: Float, bx: Float) { m.m[3] = px; m.m[7] = py; m.m[11] = pz; m.move(-bx, -sy, -sz); bones[bone].mul(chest, m) }
        set(ua, up, sx, sy, sz, sx); val ex = sx + el[0]; val ey = sy + el[1]; val ez = sz + el[2]; set(ua + 1, lo, ex, ey, ez, sx + sg * a)
        // The hand: its own way of looking, though never bent further than a wrist bends.
        val fi = norm(floatArrayOf(q[3].v * sg, q[4].v, q[5].v)); val dot = fi[0] * fo[0] + fi[1] * fo[1] + fi[2] * fo[2]; val w = if (dot < 0.25f) (0.25f - dot) * 0.9f else 0f; for (i in 0..2) fi[i] = fi[i] + fo[i] * w; norm(fi)
        val xs = floatArrayOf(fi[0] * sg, fi[1] * sg, fi[2] * sg); val y = floatArrayOf(-q[6].v * sg, -q[7].v, -q[8].v); val kk = y[0] * xs[0] + y[1] * xs[1] + y[2] * xs[2]; for (i in 0..2) y[i] -= xs[i] * kk; norm(y)
        val hand = Mat().cols(xs, y, cross(xs, y)); val wx = ex + fo[0] * b; val wy = ey + fo[1] * b; val wz = ez + fo[2] * b; val first = if (s == 0) Bone.OPEN_L else Bone.OPEN_R
        for (i in 0..3) if (i == shape[s]) set(first + i, Mat().set(hand), wx, wy, wz, sx + sg * (a + b)) else bones[first + i].one().size(0f).move(0f, 0f, 0f).also { it.m[7] = 1f }
    }

    private fun leg(s: Int, hips: Mat, up: Float, t: Float) {
        val sg = if (s == 0) 1f else -1f; val p = look.hip; val a = look.thigh; val b = look.shin; val at = hips.at(p[0] * sg, p[1], p[2], FloatArray(3))
        // Where the foot is: on the floor, or hanging while it's carried.
        val foot = if (carried || lift.v > 0.03f) { val k = swing.speed * 0.0016f; val c = hips.at(p[0] * sg * 1.1f, p[1] - 0.72f, 0.05f, FloatArray(3)); c[0] += k.coerceIn(-0.25f, 0.25f) + sin(t * 7f + s * 2.2f) * 0.045f; c[2] += sin(t * 7f + s * 3.1f) * 0.11f; c[1] += abs(sin(t * 3.5f + s * 1.6f)) * 0.05f; c }
            else floatArrayOf(p[0] * sg * 1.06f, p[1] - a - b + max(up - 0.02f, 0f) * 0.9f, 0f)
        val dx = foot[0] - at[0]; val dy = foot[1] - at[1]; val dz = foot[2] - at[2]; val dl = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.05f); val dir = floatArrayOf(dx / dl, dy / dl, dz / dl); val d = dl.coerceIn(0.2f, a + b - 0.002f)
        val ca = ((a * a + d * d - b * b) / (2 * a * d)).coerceIn(-1f, 1f); val out = a * sqrt(1 - ca * ca); val pole = floatArrayOf(sg * 0.18f, 0f, 1f); val k = pole[0] * dir[0] + pole[1] * dir[1] + pole[2] * dir[2]; for (i in 0..2) pole[i] -= dir[i] * k; norm(pole)
        val kn = FloatArray(3) { dir[it] * a * ca + pole[it] * out }; val u = norm(kn.copyOf()); val lo = norm(FloatArray(3) { dir[it] * d - kn[it] })
        fun frame(v: FloatArray, px: Float, py: Float, pz: Float, bx: Float, by: Float): Mat { val y = floatArrayOf(-v[0], -v[1], -v[2]); val x = norm(cross(y, floatArrayOf(0f, 0f, 1f))); val m = Mat().cols(x, y, cross(x, y)); m.m[3] = px; m.m[7] = py; m.m[11] = pz; return m.move(-bx, -by, 0f) }
        val f0 = if (s == 0) Bone.LEG_L else Bone.LEG_R; bones[f0].set(frame(u, at[0], at[1], at[2], p[0] * sg, p[1])); bones[f0 + 1].set(frame(lo, at[0] + kn[0], at[1] + kn[1], at[2] + kn[2], p[0] * sg, p[1] - a))
    }

    companion object {
        internal val REST = Hand(0.45f, 0.90f, 0.12f, -0.05f, -1f, 0.22f, -1f, 0f, -0.15f)
        internal val TALK = Hand(0.50f, 1.26f, 0.44f, 0.35f, 0.35f, 0.85f, -0.25f, 0.85f, 0.25f)
        internal val CLASP = Hand(0.10f, 1.10f, 0.38f, -0.85f, -0.30f, 0.15f, 0f, 0.1f, -1f); internal val CLASP_R = Hand(0.05f, 1.13f, 0.43f, -0.85f, -0.25f, 0.1f, 0f, 0.1f, -1f)
        internal val CHIN = Hand(0.10f, 1.66f, 0.50f, -0.35f, 0.9f, -0.05f, -0.4f, 0f, -0.9f, 1)
        private val LISTEN = Face(0.30f, 0.30f, 0.04f, 0f, 0.42f, 1.08f, 1.12f, lean = 6f, nod = -1f); private val THINK = Face(0.55f, 0.05f, -0.10f, 0.12f, 0.12f, 0.98f, lean = -6f, nod = -3f); private val WORK = Face(-0.05f, -0.05f, -0.22f, 0.10f, 0.30f, 0.95f, nod = 4f); private val CARRIED = Face(0.75f, 0.75f, 0.15f, 0f, 0.55f, 1.18f, 0.85f, mouth = 0.45f)
        internal val FACES = mapOf(
            Feeling.Calm to Face(), Feeling.Happy to Face(0.35f, smile = 1f, squint = 0.55f, blush = 0.45f, mouth = 0.28f, lean = 4f), Feeling.Excited to Face(0.80f, smile = 1.05f, squint = 0.15f, open = 1.12f, pupil = 1.2f, blush = 0.4f, mouth = 0.5f),
            Feeling.Love to Face(0.4f, tilt = 0.1f, smile = 0.95f, squint = 0.2f, open = 1.05f, pupil = 1.2f, blush = 1f, lean = 6f), Feeling.Laugh to Face(0.45f, smile = 1.1f, squint = 1f, open = 0f, blush = 0.5f, mouth = 0.4f, nod = -6f), Feeling.Proud to Face(0.25f, smile = 0.75f, squint = 0.5f, nod = -6f),
            Feeling.Curious to Face(0.85f, 0.15f, 0.05f, smile = 0.3f, open = 1.1f, pupil = 1.1f, lean = 11f), Feeling.Surprised to Face(1.15f, smile = 0.05f, open = 1.22f, pupil = 0.8f, mouth = 0.5f, nod = -5f),
            Feeling.Sad to Face(0.10f, tilt = 0.75f, smile = -0.75f, open = 0.80f, pupil = 1.15f, nod = 9f, low = 0.02f), Feeling.Sorry to Face(0.35f, tilt = 0.62f, smile = -0.25f, open = 0.92f, pupil = 1.1f, nod = 7f, lean = 5f, low = 0.01f), Feeling.Worried to Face(0.35f, tilt = 0.55f, smile = -0.40f, open = 1.05f, pupil = 0.9f),
            Feeling.Firm to Face(-0.35f, tilt = -0.55f, smile = -0.05f, open = 0.88f, pupil = 0.9f), Feeling.Sleepy to Face(-0.10f, tilt = 0.12f, smile = 0.25f, open = 0.34f, nod = 8f, lean = 6f), Feeling.Dizzy to Face(0.5f, 0.1f, 0.3f, smile = 0.1f, squint = 0.1f, open = 0.8f, pupil = 0.65f, mouth = 0.2f),
        )
        internal val GESTURE = mapOf(Feeling.Happy to "", Feeling.Excited to "cheer", Feeling.Love to "heart", Feeling.Proud to "thumb", Feeling.Surprised to "cheeks", Feeling.Sad to "clasp", Feeling.Sorry to "bow", Feeling.Worried to "clasp", Feeling.Curious to "chin", Feeling.Laugh to "").filterValues { it.isNotEmpty() }
    }
}
