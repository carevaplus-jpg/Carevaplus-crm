package com.jithish.jarvis.studio

import com.jithish.jarvis.persona.Bone
import com.jithish.jarvis.persona.Look
import com.jithish.jarvis.persona.Looks
import com.jithish.jarvis.persona.Stuff
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** How much coarser than drawn up: small enough for a TV, and at its size on a screen no eye can tell. */
private val COARSE = System.getenv("COARSE")?.toFloat() ?: 1.55f

/** The three people, sculpted. Everything stands in one space: feet at 0, eyes about 2.33 up, z towards the viewer. */
class Sculptor(val look: Look) {
    private val out = Baked(); private val hy = look.head[1]; private val woman = look.id == "bright"; private val sx = look.shoulder[0]
    private fun Sdf.head() = Sdf { x, y, z -> d(x, y - hy, z) }
    private fun add(s: Sdf, lo: FloatArray, hi: FloatArray, cell: Float, stuff: Int, bone: Int, bone2: Int = bone, near: Sdf? = null, mirror: IntArray? = null, w: (Float, Float, Float) -> Float = { _, _, _ -> 0f }) =
        Mesher.add(Piece(s, lo, hi, cell * COARSE, stuff, bone, bone2, near, w, mirror != null, mirror), out)
    private fun v(a: Float, b: Float, c: Float) = floatArrayOf(a, b, c)
    /** How far forward the skin of [s] is at x, y. */
    private fun front(s: Sdf, x: Float, y: Float): Float { var z = 1.2f; repeat(80) { val d = s.d(x, y, z); if (d < 0.0005f) return z; z -= d * 0.8f }; return z }

    // ---- head ----
    private val jaw = if (woman) 0.375f else 0.405f
    private val skull = join(0.16f, egg(0f, 0.08f, -0.02f, 0.560f, 0.565f, 0.565f), egg(0f, -0.20f, 0.06f, jaw + 0.03f, 0.36f, 0.45f), egg(0.175f, -0.36f, 0.07f, if (woman) 0.15f else 0.195f, 0.17f, 0.25f).both(), egg(0f, -0.47f, 0.20f, if (woman) 0.15f else 0.20f, 0.150f, 0.225f))
    private val cheeks = egg(0.25f, -0.18f, 0.33f, 0.16f, 0.14f, 0.14f).both()
    private val nose = join(0.05f, egg(0f, -0.135f, 0.555f, 0.050f, 0.050f, 0.062f), rod(0f, 0.02f, 0.53f, 0f, -0.12f, 0.565f, 0.024f, 0.036f), egg(0.036f, -0.150f, 0.535f, 0.030f, 0.028f, 0.034f).both())
    private val ears = (join(0.03f, egg(0.558f, -0.06f, -0.03f, 0.060f, 0.135f, 0.095f).turned(0f, -14f, -8f, 0.558f, -0.06f, -0.03f), ball(0.535f, -0.17f, 0.0f, 0.045f)).cut(egg(0.618f, -0.045f, 0.005f, 0.030f, 0.085f, 0.055f), 0.03f)).both()
    private val faceShape = Sdf { x, y, z -> var d = smin(skull.d(x, y, z), cheeks.d(x, y, z), 0.24f); d = smin(d, nose.d(x, y, z), 0.055f)
        // shallow hollows for the eyes, so that the brow and the cheek stand out
        val e = egg(look.eye[0], look.eye[1], 0.66f, 0.17f, 0.15f, 0.16f).d(abs(x), y, z); d = smax(d, -e, 0.09f); smin(d, ears.d(x, y, z), 0.035f) }
    private val neck = rod(0f, 1.45f, -0.03f, 0f, 1.95f, -0.03f, if (woman) 0.125f else 0.15f)

    // ---- body ----
    private val flat = if (woman) 0.74f else 0.72f
    private fun squash(s: Sdf) = Sdf { x, y, z -> s.d(x, y, z / flat) * flat }
    private val torso: Sdf = when (look.id) {
        "bright" -> squash(join(0.16f, rod(0f, 1.36f, 0f, 0f, 1.42f, 0f, 0.265f, 0.25f), rod(0f, 1.12f, 0f, 0f, 1.2f, 0f, 0.235f, 0.235f), rod(0f, 0.70f, 0f, 0f, 1.02f, 0f, 0.375f, 0.265f), rod(-sx + 0.03f, 1.50f, 0f, sx - 0.03f, 1.50f, 0f, 0.105f)))
        else -> squash(join(0.18f, rod(0f, 1.30f, 0f, 0f, 1.40f, 0f, 0.315f, 0.325f), rod(0f, 0.93f, 0f, 0f, 1.12f, 0f, 0.325f, 0.285f), rod(-sx + 0.05f, 1.49f, 0f, sx - 0.05f, 1.49f, 0f, 0.13f)))
    }
    private val hem = if (woman) 0.52f else 0.80f
    private val coat = torso.keep(Sdf { _, y, _ -> hem - y }, 0.03f)

    fun bake(): Baked { headParts(); bodyParts(); arms(); legs(); return out }

    private fun headParts() {
        val hair = hairAll().head(); val f = faceShape.head()
        add(join(0.05f, f, neck), v(-0.72f, 1.50f, -0.68f), v(0.72f, 3.02f, 0.72f), 0.0165f, Stuff.FACE, Bone.HEAD, Bone.CHEST, hair and coat) { _, y, _ -> smooth(1.76f, 1.58f, y) }
        hairParts(f)
    }

    // ---- hair ----
    private fun hairAll(): Sdf = when (look.id) { "bright" -> brightHair; "future" -> futureHair; else -> classicHair }
    private val cap = egg(0f, 0.065f, -0.055f, 0.635f, 0.635f, 0.625f)
    /** Short back and sides under a full top, swept up and over to one side. */
    private val classicHair: Sdf by lazy {
        val short = egg(0f, 0.05f, -0.045f, 0.612f, 0.615f, 0.605f).cut(egg(0f, -0.20f, 0.60f, 0.585f, 0.62f, 0.60f), 0.05f).keep(Sdf { x, y, z -> -(y + 0.33f - 0.30f * smooth(-0.35f, 0.10f, z)) }, 0.05f).cut(egg(0.62f, -0.10f, 0.03f, 0.13f, 0.19f, 0.14f).both(), 0.04f)
        val top = join(0.055f, egg(0.02f, 0.43f, -0.06f, 0.50f, 0.25f, 0.48f),
            lock(-0.34f, 0.40f, 0.36f, -0.10f, 0.86f, 0.52f, 0.38f, 0.66f, 0.28f, 0.10f, 0.17f, 0.045f), lock(-0.20f, 0.42f, 0.44f, 0.06f, 0.90f, 0.60f, 0.50f, 0.54f, 0.34f, 0.09f, 0.15f, 0.03f),
            lock(-0.38f, 0.36f, 0.24f, -0.22f, 0.86f, 0.30f, 0.26f, 0.76f, 0.12f, 0.10f, 0.17f, 0.05f), lock(-0.42f, 0.32f, 0.06f, -0.26f, 0.80f, 0.06f, 0.20f, 0.72f, -0.12f, 0.10f, 0.17f, 0.06f),
            lock(0.02f, 0.47f, 0.46f, 0.32f, 0.70f, 0.56f, 0.54f, 0.34f, 0.26f, 0.06f, 0.11f, 0.025f), lock(-0.40f, 0.28f, -0.14f, -0.20f, 0.74f, -0.24f, 0.16f, 0.60f, -0.40f, 0.10f, 0.17f, 0.07f), lock(0.30f, 0.50f, 0.20f, 0.52f, 0.52f, 0.10f, 0.56f, 0.26f, -0.02f, 0.10f, 0.12f, 0.05f))
        join(0.05f, short, top)
    }
    private val futureHair: Sdf by lazy {
        val short = egg(0f, 0.05f, -0.045f, 0.608f, 0.612f, 0.602f).cut(egg(0f, -0.20f, 0.60f, 0.585f, 0.60f, 0.60f), 0.05f).keep(Sdf { x, y, z -> -(y + 0.30f - 0.30f * smooth(-0.35f, 0.10f, z)) }, 0.05f).cut(egg(0.62f, -0.10f, 0.03f, 0.13f, 0.19f, 0.14f).both(), 0.04f)
        // A choppy fringe brushed forward and to one side, longer on top: flat, pointed ribbons in layers.
        val tufts = ArrayList<Sdf>().apply { add(egg(0f, 0.41f, -0.08f, 0.535f, 0.27f, 0.505f))
            fun t(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, cx: Float, cy: Float, cz: Float, r: Float = 0.15f) { add(Lock(floatArrayOf(ax, ay, az), floatArrayOf(bx, by, bz), floatArrayOf(cx, cy, cz), r * 0.8f, r * 1.25f, 0.010f, 1.8f)) }
            t(0.26f, 0.56f, 0.16f, 0.10f, 0.78f, 0.56f, -0.30f, 0.27f, 0.51f, 0.155f); t(0.34f, 0.52f, 0.14f, 0.36f, 0.72f, 0.52f, 0.02f, 0.29f, 0.585f, 0.145f); t(0.40f, 0.46f, 0.10f, 0.56f, 0.58f, 0.40f, 0.31f, 0.24f, 0.515f, 0.13f)
            t(0.16f, 0.60f, 0.12f, -0.22f, 0.80f, 0.42f, -0.52f, 0.22f, 0.34f, 0.155f); t(0.02f, 0.62f, 0.04f, -0.44f, 0.80f, 0.20f, -0.655f, 0.18f, 0.13f, 0.15f); t(0.30f, 0.50f, 0f, 0.62f, 0.66f, 0.16f, 0.62f, 0.13f, 0.21f, 0.14f)
            t(0.20f, 0.56f, -0.10f, 0.62f, 0.72f, -0.10f, 0.67f, 0.12f, -0.04f, 0.145f); t(-0.04f, 0.60f, -0.12f, -0.56f, 0.76f, -0.14f, -0.68f, 0.13f, -0.14f, 0.15f); t(0.10f, 0.62f, 0.10f, -0.06f, 0.96f, 0.30f, -0.34f, 0.80f, 0.36f, 0.12f); t(0.06f, 0.62f, -0.10f, 0.20f, 0.98f, -0.10f, 0.44f, 0.82f, -0.10f, 0.12f)
            t(0f, 0.56f, -0.2f, 0.34f, 0.62f, -0.58f, 0.42f, 0.06f, -0.60f, 0.16f); t(0f, 0.56f, -0.2f, -0.34f, 0.62f, -0.58f, -0.40f, 0.06f, -0.60f, 0.16f); t(0f, 0.56f, -0.2f, 0f, 0.66f, -0.72f, 0.02f, 0.0f, -0.68f, 0.17f) }
        val all = join(0.030f, short, *tufts.toTypedArray()); all
    }
    /** Parted at the side, drawn over the ears, into a braid over her left shoulder. */
    private val brightHair: Sdf by lazy {
        val mass = join(0.13f, egg(0f, 0.085f, -0.05f, 0.625f, 0.635f, 0.625f), egg(0f, -0.20f, -0.20f, 0.56f, 0.42f, 0.44f), egg(0.545f, -0.06f, 0.10f, 0.090f, 0.34f, 0.24f), egg(-0.545f, -0.06f, 0.10f, 0.090f, 0.34f, 0.24f), egg(0.18f, 0.44f, 0.28f, 0.36f, 0.20f, 0.30f), egg(-0.34f, 0.38f, 0.26f, 0.24f, 0.20f, 0.28f))
        // Combed from a parting on one side: broad waves with fine grooves in them, and a clean line where they part.
        val combed = Sdf { x, y, z -> val side = if (x > -0.15f) 1f else -1f; val far = abs(x + 0.15f); val k = z * 1f - far * 0.55f * side.coerceAtLeast(-0.4f) + y * 0.18f
            val fade = smooth(0.02f, 0.22f, far); val part = kotlin.math.exp(-far * far * 900f) * smooth(0.30f, 0.55f, y) * smooth(-0.25f, 0.1f, z)
            mass.d(x, y, z) + (kotlin.math.sin(k * 21f) * 0.0085f + kotlin.math.sin(k * 53f + 1f) * 0.0040f) * fade + part * 0.030f }
        combed.cut(join(0.10f, egg(0.0f, -0.27f, 0.62f, 0.475f, 0.62f, 0.66f), egg(0.10f, 0.10f, 0.72f, 0.34f, 0.26f, 0.40f)), 0.05f).keep(Sdf { _, y, z -> -(y + 0.50f - 0.12f * smooth(0.1f, -0.2f, z)) }, 0.10f)
    }
    private fun hairParts(f: Sdf) {
        val h = hairAll().head(); add(h, v(-0.86f, 1.62f, -0.92f), v(0.86f, 3.36f, 0.84f), 0.0185f, Stuff.HAIR, Bone.HEAD, Bone.TUFT, f and coat) { _, y, z -> smooth(2.72f, 3.05f, y) * 0.8f }
        when (look.id) {
            "bright" -> {
                // the braid: three strands wound into beads, down the front of her left shoulder
                val beads = ArrayList<Sdf>(); val n = 9; for (i in 0 until n) { val t = i / (n - 1f); val px = 0.30f + 0.10f * smooth(0f, 0.4f, t) - 0.05f * t; val py = 2.00f - t * 0.92f; val pz = -0.20f + 0.50f * smooth(0f, 0.38f, t); val r = 0.105f - 0.040f * t; val s = if (i % 2 == 0) 1f else -1f
                    beads += egg(px + s * r * 0.36f, py, pz, r * 0.86f, r * 0.98f, r * 0.80f).turned(0f, 0f, s * 34f, px + s * r * 0.36f, py, pz); beads += egg(px - s * r * 0.40f, py + 0.05f, pz, r * 0.74f, r * 0.9f, r * 0.72f).turned(0f, 0f, -s * 34f, px - s * r * 0.40f, py + 0.05f, pz) }
                add(join(0.022f, *beads.toTypedArray()), v(0.10f, 0.95f, -0.40f), v(0.60f, 2.16f, 0.50f), 0.0135f, Stuff.HAIR, Bone.TAIL, Bone.TAIL2, coat) { _, y, _ -> smooth(1.72f, 1.46f, y) }
                add(ring(0.352f, 1.035f, 0.30f, 0.046f, 0.046f, 0.022f).fat(0.004f), v(0.26f, 0.98f, 0.20f), v(0.45f, 1.09f, 0.40f), 0.009f, Stuff.GOLD, Bone.TAIL2)
                add(join(0.02f, lock(0.352f, 1.03f, 0.30f, 0.36f, 0.95f, 0.31f, 0.335f, 0.86f, 0.32f, 0.045f, 0.055f, 0.010f), lock(0.352f, 1.03f, 0.30f, 0.38f, 0.96f, 0.30f, 0.385f, 0.89f, 0.31f, 0.04f, 0.045f, 0.008f)), v(0.24f, 0.82f, 0.20f), v(0.47f, 1.09f, 0.42f), 0.011f, Stuff.HAIR, Bone.TAIL2)
                // small gold jhumka earrings and a tiny dot between the brows
                val ex = 0.535f; add(join(0.008f, ball(ex, -0.380f, 0.16f, 0.022f), ring(ex, -0.455f, 0.16f, 0.038f, 0.038f, 0.012f), egg(ex, -0.430f, 0.16f, 0.040f, 0.033f, 0.040f), ball(ex, -0.492f, 0.16f, 0.014f)).head(), v(0.46f, hy - 0.53f, 0.08f), v(0.61f, hy - 0.34f, 0.24f), 0.0065f, Stuff.GOLD, Bone.HEAD, mirror = intArrayOf(Bone.HEAD, Bone.HEAD))
                val bz = front(faceShape, 0f, 0.17f); add(egg(0f, 0.17f, bz, 0.017f, 0.017f, 0.008f).head(), v(-0.04f, hy + 0.13f, bz - 0.03f), v(0.04f, hy + 0.21f, bz + 0.03f), 0.005f, Stuff.LIP, Bone.HEAD)
            }
            "future" -> { // one glowing streak in the fringe, and the ear piece with its light
                add(Lock(floatArrayOf(0.30f, 0.60f, 0.20f), floatArrayOf(0.22f, 0.80f, 0.58f), floatArrayOf(-0.13f, 0.30f, 0.592f), 0.030f, 0.050f, 0.006f, 1.2f).head(), v(-0.22f, hy + 0.24f, 0.12f), v(0.42f, hy + 0.80f, 0.68f), 0.0095f, Stuff.LIGHT, Bone.HEAD, Bone.TUFT) { _, y, _ -> smooth(2.72f, 3.05f, y) * 0.8f }
                add(join(0.02f, egg(0.615f, -0.05f, -0.01f, 0.030f, 0.066f, 0.056f), rod(0.615f, -0.08f, 0.03f, 0.545f, -0.225f, 0.24f, 0.017f, 0.012f)).head(), v(0.51f, hy - 0.27f, -0.10f), v(0.69f, hy + 0.05f, 0.29f), 0.008f, Stuff.WHITE, Bone.HEAD, mirror = intArrayOf(Bone.HEAD, Bone.HEAD), near = f)
                add(ring(0f, 0f, 0f, 0.034f, 0.034f, 0.0075f).turned(0f, 0f, 90f).let { r -> Sdf { x, y, z -> r.d(x - 0.643f, y + 0.045f, z + 0.01f) } }.head(), v(0.61f, hy - 0.10f, -0.07f), v(0.68f, hy + 0.01f, 0.05f), 0.0055f, Stuff.LIGHT, Bone.HEAD, mirror = intArrayOf(Bone.HEAD, Bone.HEAD))
            }
        }
    }

    // ---- clothes ----
    private fun bodyParts() {
        val headNear = join(0.05f, faceShape.head(), neck); val weight = { _: Float, y: Float, _: Float -> smooth(1.22f, 1.02f, y) }
        val inside = coat.cut(Sdf { x, y, z -> max(torso.d(x, y, z) + 0.035f, y - hem - 0.10f) }, 0.01f) // hollow at the hem
        add(inside, v(-0.52f, hem - 0.06f, -0.42f), v(0.52f, 1.72f, 0.42f), 0.0155f, Stuff.CLOTH, Bone.CHEST, Bone.HIPS, headNear, w = weight)
        fun band(y0: Float, half: Float, r: Float, thick: Float, zf: Float = 1.02f) = Sdf { x, y, z -> val q = len(x, (z + 0.03f) * zf) - r - (y - y0) * -0.10f; len(max(abs(q) - 0.004f, 0f), max(abs(y - y0) - half, 0f)) - thick }
        fun line(x0: Float, w: Float, lo: Float, hi: Float, up: Float) = torso.fat(up).cut(torso.fat(-0.02f), 0.002f).keep(Sdf { x, y, z -> max(max(abs(x - x0) - w, 0.02f - z), max(lo - y, y - hi)) }, 0.004f)
        when (look.id) {
            "classic" -> {
                val collar = band(1.655f, 0.055f, 0.185f, 0.020f).cut(Sdf { x, y, z -> max(abs(x) - 0.012f - (y - 1.60f) * 0.30f, 0.05f - z) }, 0.012f); add(collar, v(-0.27f, 1.56f, -0.30f), v(0.27f, 1.76f, 0.24f), 0.0105f, Stuff.CLOTH, Bone.CHEST, near = headNear and coat)
                add(band(1.722f, 0.0f, 0.180f, 0.0125f).cut(Sdf { x, _, z -> max(abs(x) - 0.052f, 0.05f - z) }, 0.008f), v(-0.27f, 1.69f, -0.30f), v(0.27f, 1.76f, 0.24f), 0.0072f, Stuff.GOLD, Bone.CHEST, near = headNear)
                add(line(0f, 0.0065f, hem + 0.01f, 1.585f, 0.0075f), v(-0.04f, hem - 0.02f, 0.05f), v(0.04f, 1.64f, 0.36f), 0.0062f, Stuff.GOLD, Bone.CHEST, Bone.HIPS, w = weight)
                for (y in listOf(0.98f, 1.14f, 1.30f, 1.46f)) { val z = front(torso, 0.052f, y); add(egg(0.052f, y, z, 0.021f, 0.021f, 0.013f), v(0.02f, y - 0.03f, z - 0.03f), v(0.085f, y + 0.03f, z + 0.03f), 0.006f, Stuff.GOLD, Bone.CHEST, Bone.HIPS, w = weight) }
                // a white pocket square
                val pz = front(torso, 0.185f, 1.375f); add(join(0.012f, egg(0.165f, 1.39f, pz, 0.030f, 0.038f, 0.010f).turned(0f, 0f, 24f, 0.165f, 1.39f, pz), egg(0.205f, 1.385f, pz - 0.004f, 0.028f, 0.034f, 0.010f).turned(0f, 0f, -20f, 0.205f, 1.385f, pz)).keep(Sdf { _, y, _ -> 1.365f - y }, 0.004f), v(0.11f, 1.33f, pz - 0.05f), v(0.26f, 1.45f, pz + 0.04f), 0.0065f, Stuff.WHITE, Bone.CHEST)
                core(-0.155f, 1.40f, 0.040f)
            }
            "bright" -> {
                add(band(1.625f, 0.018f, 0.158f, 0.016f), v(-0.24f, 1.56f, -0.27f), v(0.24f, 1.68f, 0.20f), 0.009f, Stuff.GOLD, Bone.CHEST, near = headNear)
                add(line(0f, 0.050f, 1.10f, 1.59f, 0.007f), v(-0.09f, 1.06f, 0.03f), v(0.09f, 1.64f, 0.34f), 0.009f, Stuff.CLOTH2, Bone.CHEST, near = headNear); for (y in listOf(1.20f, 1.31f, 1.42f)) { val z = front(torso, 0f, y) + 0.008f; add(ball(0f, y, z, 0.015f), v(-0.03f, y - 0.03f, z - 0.03f), v(0.03f, y + 0.03f, z + 0.03f), 0.0055f, Stuff.GOLD, Bone.CHEST) }
                add(torso.fat(0.010f).cut(torso.fat(-0.02f), 0.002f).keep(Sdf { _, y, _ -> abs(y - hem - 0.045f) - 0.030f }, 0.006f), v(-0.52f, hem - 0.03f, -0.42f), v(0.52f, hem + 0.12f, 0.42f), 0.011f, Stuff.GOLD, Bone.HIPS)
                // the stole: over the right shoulder, down the front and the back, pinned at the waist on the left
                val path = Sdf { x, y, z -> val d = (x + 0.255f) * 0.62f + (y - 1.50f) * 0.78f - 0.0f; val along = max(abs((x + 0.14f) * 0.78f - (y - 1.36f) * -0.62f), 0f); abs((x - (-0.245f + (1.52f - y) * 0.62f)) * 0.85f) - 0.085f }
                val folds = Sdf { x, y, z -> val k = (x - (-0.245f + (1.52f - y) * 0.62f)); kotlin.math.sin(k * 75f) * 0.0045f }
                val stole = Sdf { x, y, z -> smax(abs(torso.d(x, y, z) - 0.020f + folds.d(x, y, z)) - 0.011f, max(path.d(x, y, z), 0.93f - y), 0.012f) }
                add(stole, v(-0.46f, 0.88f, -0.40f), v(0.40f, 1.70f, 0.40f), 0.0125f, Stuff.CLOTH3, Bone.CHEST, Bone.HIPS, headNear and coat, w = weight)
                core(-0.165f, 1.395f, 0.034f, 0.035f)
            }
            else -> {
                val collar = band(1.645f, 0.065f, 0.195f, 0.026f, 0.95f).cut(Sdf { x, y, z -> max(abs(x) - 0.030f - (y - 1.58f) * 0.55f, 0.05f - z) }, 0.015f); add(collar, v(-0.29f, 1.54f, -0.32f), v(0.29f, 1.77f, 0.27f), 0.0115f, Stuff.CLOTH3, Bone.CHEST, near = headNear and coat)
                add(band(1.655f, 0.0f, 0.222f, 0.0085f, 0.95f).cut(Sdf { x, _, z -> max(abs(x) - 0.085f, 0.05f - z) }, 0.008f), v(-0.29f, 1.63f, -0.33f), v(0.29f, 1.68f, 0.28f), 0.0065f, Stuff.LIGHT, Bone.CHEST)
                // panels over the shoulders, and lines of light running down from them
                val yoke = Sdf { x, y, z -> smax(torso.d(x, y, z) - 0.019f, 1.405f + abs(x) * 0.28f - y, 0.012f) }; add(yoke, v(-0.46f, 1.36f, -0.36f), v(0.46f, 1.70f, 0.36f), 0.0125f, Stuff.CLOTH3, Bone.CHEST, near = headNear)
                val lines = Sdf { x, y, z -> val a = abs(x); val p = if (y > 1.24f) abs(a - 0.175f) else abs(a - 0.175f + (1.24f - y) * 0.45f); smax(torso.d(x, y, z) - 0.0075f, max(max(p - 0.0062f, max(1.06f - y, y - 1.440f)), 0.02f - z), 0.003f) }
                add(lines, v(-0.24f, 1.03f, 0.05f), v(0.24f, 1.47f, 0.36f), 0.0062f, Stuff.LIGHT, Bone.CHEST)
                add(line(0f, 0.006f, hem + 0.02f, 1.57f, 0.006f), v(-0.03f, hem, 0.05f), v(0.03f, 1.62f, 0.36f), 0.0065f, Stuff.GOLD, Bone.CHEST, Bone.HIPS, w = weight)
                add(torso.fat(0.012f).cut(torso.fat(-0.02f), 0.002f).keep(Sdf { _, y, _ -> abs(y - hem - 0.05f) - 0.034f }, 0.008f), v(-0.44f, hem - 0.03f, -0.36f), v(0.44f, hem + 0.12f, 0.36f), 0.0115f, Stuff.CLOTH3, Bone.HIPS)
                core(0f, 1.33f, 0.050f)
            }
        }
    }
    /** JARVIS's light, worn on the chest. */
    private fun core(x: Float, y: Float, r: Float, off: Float = 0f) {
        val z = front(torso, x, y) + off; val yaw = Math.toDegrees(kotlin.math.atan2((torso.d(x + 0.01f, y, z) - torso.d(x - 0.01f, y, z)).toDouble(), (torso.d(x, y, z + 0.01f) - torso.d(x, y, z - 0.01f)).toDouble())).toFloat()
        val p = r + 0.03f; add(egg(x, y, z + 0.004f, r, r, r * 0.42f).turned(0f, yaw, 0f, x, y, z), v(x - p, y - p, z - p), v(x + p, y + p, z + p), 0.0068f, Stuff.CORE, Bone.CHEST)
        add(ring(0f, 0f, 0f, r * 1.16f, r * 1.16f, r * 0.26f).turned(90f, 0f, 0f).turned(0f, yaw, 0f).let { q -> Sdf { a, b, c -> q.d(a - x, b - y, c - z - 0.004f) } }, v(x - p * 1.3f, y - p * 1.3f, z - p * 1.2f), v(x + p * 1.3f, y + p * 1.3f, z + p * 1.2f), 0.0062f, Stuff.GOLD, Bone.CHEST)
    }

    // ---- arms and hands, stretched out sideways ----
    private fun arms() {
        val y = look.shoulder[1]; val z = look.shoulder[2]; val a = look.upper; val w = sx + a + look.fore; val k = if (woman) 0.86f else 1f; val both = intArrayOf(Bone.ARM_R, Bone.FORE_R)
        val sleeveEnd = if (woman) sx + a + 0.12f else w - 0.055f; val el = { x: Float, _: Float, _: Float -> smooth(sx + a - 0.085f, sx + a + 0.085f, x) }
        val sleeve = join(0.05f, rod(sx, y, z, sx + a, y, z, 0.118f * k, 0.098f * k), rod(sx + a, y, z, sleeveEnd, y, z, 0.098f * k, (if (woman) 0.100f else 0.090f) * k)).keep(Sdf { x, _, _ -> x - sleeveEnd }, 0.02f)
        add(sleeve, v(sx - 0.14f, y - 0.14f, z - 0.14f), v(sleeveEnd + 0.03f, y + 0.14f, z + 0.14f), 0.0135f, Stuff.CLOTH, Bone.ARM_L, Bone.FORE_L, mirror = both, w = el)
        fun cuff(x: Float, r: Float, t: Float, s: Int, c: Float = 0.0095f) = add(ring(0f, 0f, 0f, r, r, t).turned(0f, 0f, 90f).let { q -> Sdf { px, py, pz -> q.d(px - x, py - y, pz - z) } }, v(x - 0.06f, y - r - 0.05f, z - r - 0.05f), v(x + 0.06f, y + r + 0.05f, z + r + 0.05f), c, s, Bone.FORE_L, mirror = intArrayOf(Bone.FORE_R, Bone.FORE_R))
        when (look.id) { "bright" -> { cuff(sleeveEnd, 0.088f, 0.017f, Stuff.GOLD); cuff(w - 0.075f, 0.062f, 0.0095f, Stuff.GOLD, 0.007f); cuff(w - 0.050f, 0.060f, 0.0085f, Stuff.CLOTH3, 0.007f)
                add(rod(sleeveEnd - 0.05f, y, z, w + 0.03f, y, z, 0.066f, 0.050f), v(sleeveEnd - 0.12f, y - 0.09f, z - 0.09f), v(w + 0.10f, y + 0.09f, z + 0.09f), 0.012f, Stuff.SKIN, Bone.FORE_L, mirror = intArrayOf(Bone.FORE_R, Bone.FORE_R)) }
            "classic" -> { cuff(sleeveEnd - 0.012f, 0.086f, 0.0105f, Stuff.GOLD, 0.0075f); cuff(sleeveEnd + 0.012f, 0.068f, 0.020f, Stuff.WHITE) }
            else -> { cuff(sleeveEnd - 0.02f, 0.082f, 0.019f, Stuff.CLOTH3); cuff(sleeveEnd - 0.055f, 0.0905f, 0.0062f, Stuff.LIGHT, 0.0062f) } }
        // the hands, a little large, so they can be read across a room
        val h = if (woman) 1.02f else 1.16f; fun at(s: Sdf) = Sdf { px, py, pz -> s.d((px - w) / h, (py - y) / h, (pz - z) / h) * h }
        val wrist = rod(-0.07f, 0f, 0f, 0.05f, 0f, 0f, 0.046f, 0.044f); val zs = floatArrayOf(-0.056f, -0.019f, 0.019f, 0.056f); val ln = floatArrayOf(0.092f, 0.122f, 0.128f, 0.112f); val fr = if (woman) 0.0205f else 0.0235f
        val open = join(0.030f, wrist, egg(0.088f, -0.002f, 0f, 0.078f, 0.036f, 0.074f), join(0.012f, *Array(4) { i -> join(0.006f, rod(0.135f, 0f, zs[i], 0.135f + ln[i] * 0.55f, 0.002f, zs[i] * 1.12f, fr, fr), rod(0.135f + ln[i] * 0.55f, 0.002f, zs[i] * 1.12f, 0.135f + ln[i], -0.012f, zs[i] * 1.14f, fr, fr * 0.86f)) }), join(0.01f, rod(0.055f, -0.006f, 0.045f, 0.100f, -0.012f, 0.102f, 0.030f, 0.025f), rod(0.100f, -0.012f, 0.102f, 0.150f, -0.014f, 0.128f, 0.025f, 0.021f)))
        val curled = join(0.012f, *Array(4) { i -> join(0.008f, rod(0.120f, 0.012f, zs[i] * 0.94f, 0.168f, -0.020f, zs[i] * 0.94f, fr * 1.12f), rod(0.168f, -0.020f, zs[i] * 0.94f, 0.118f, -0.060f, zs[i] * 0.90f, fr * 1.06f)) })
        val ball = join(0.028f, wrist, egg(0.090f, -0.010f, 0f, 0.074f, 0.044f, 0.072f)); val fist = join(0.016f, ball, curled, join(0.01f, rod(0.062f, -0.02f, 0.055f, 0.110f, -0.050f, 0.090f, 0.029f, 0.026f), rod(0.110f, -0.050f, 0.090f, 0.160f, -0.052f, 0.052f, 0.026f, 0.022f)))
        val pointing = join(0.016f, ball, join(0.012f, *Array(3) { i -> join(0.008f, rod(0.120f, 0.012f, zs[i] * 0.94f, 0.168f, -0.020f, zs[i] * 0.94f, fr * 1.12f), rod(0.168f, -0.020f, zs[i] * 0.94f, 0.118f, -0.060f, zs[i] * 0.90f, fr * 1.06f)) }), rod(0.125f, 0.004f, 0.054f, 0.262f, 0.004f, 0.060f, fr * 1.02f, fr * 0.86f), join(0.01f, rod(0.062f, -0.02f, 0.055f, 0.105f, -0.052f, 0.080f, 0.029f, 0.025f), rod(0.105f, -0.052f, 0.080f, 0.150f, -0.052f, 0.030f, 0.025f, 0.021f)))
        val up = join(0.016f, ball, curled, join(0.01f, rod(0.070f, -0.012f, 0.045f, 0.080f, -0.020f, 0.115f, 0.032f, 0.027f), rod(0.080f, -0.020f, 0.115f, 0.066f, -0.020f, 0.182f, 0.027f, 0.022f)))
        listOf(open to Bone.OPEN_L, fist to Bone.FIST_L, pointing to Bone.POINT_L, up to Bone.THUMB_L).forEach { (s, b) -> add(at(s), v(w - 0.14f, y - 0.14f, z - 0.17f), v(w + 0.36f, y + 0.11f, z + 0.25f), 0.0098f, Stuff.SKIN, b, mirror = intArrayOf(b + 4, b + 4)) }
    }

    private fun legs() {
        val x = look.hip[0]; val kn = look.hip[1] - look.thigh; val both = intArrayOf(Bone.LEG_R, Bone.SHIN_R); val slim = when (look.id) { "bright" -> 0.80f; "future" -> 0.90f; else -> 0.96f }
        val bend = { _: Float, y: Float, _: Float -> smooth(kn + 0.08f, kn - 0.08f, y) }
        val leg = join(0.05f, rod(x, 0.93f, 0f, x, kn, 0.005f, 0.150f * slim, 0.108f * slim), rod(x, kn, 0.005f, x, 0.15f, -0.01f, 0.108f * slim, (if (woman) 0.066f else 0.094f))).keep(Sdf { _, y, _ -> 0.125f - y }, 0.015f)
        add(leg, v(x - 0.20f, 0.09f, -0.20f), v(x + 0.20f, 1.12f, 0.20f), 0.0145f, Stuff.CLOTH2, Bone.LEG_L, Bone.SHIN_L, coat, both, bend)
        val foot = join(0.05f, egg(x + 0.012f, 0.075f, 0.105f, 0.090f, 0.070f, 0.135f), egg(x, 0.095f, -0.02f, 0.080f, 0.085f, 0.095f), rod(x, 0.10f, -0.02f, x, 0.165f, -0.01f, 0.074f, 0.070f)).keep(Sdf { _, y, _ -> 0.028f - y }, 0.012f); val low = intArrayOf(Bone.SHIN_R, Bone.SHIN_R)
        val top = if (woman) foot.cut(egg(x, 0.150f, 0.035f, 0.060f, 0.060f, 0.10f), 0.02f) else foot
        add(top, v(x - 0.13f, 0f, -0.15f), v(x + 0.14f, 0.26f, 0.28f), 0.0105f, Stuff.SHOE, Bone.SHIN_L, near = leg, mirror = low)
        if (woman) add(rod(x, 0.06f, -0.015f, x, 0.20f, -0.01f, 0.058f, 0.058f), v(x - 0.1f, 0f, -0.1f), v(x + 0.1f, 0.28f, 0.1f), 0.012f, Stuff.SKIN, Bone.SHIN_L, near = foot, mirror = low)
        val sole = Sdf { px, py, pz -> val o = join(0.05f, egg(x + 0.012f, 0.03f, 0.105f, 0.098f, 0.07f, 0.142f), egg(x, 0.03f, -0.02f, 0.088f, 0.07f, 0.102f)).d(px, 0.03f, pz); len(max(o + 0.010f, 0f), max(abs(py - 0.018f) - 0.006f, 0f)) - 0.012f }
        add(sole, v(x - 0.13f, -0.02f, -0.16f), v(x + 0.14f, 0.06f, 0.28f), 0.0095f, Stuff.SOLE, Bone.SHIN_L, mirror = low)
    }
}
