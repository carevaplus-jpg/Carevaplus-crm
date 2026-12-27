package com.jithish.jarvis.persona

/** The parts that move. L is the character's own left, on the viewer's right. */
object Bone {
    const val HIPS = 0; const val CHEST = 1; const val HEAD = 2; const val TUFT = 3; const val TAIL = 4
    const val ARM_L = 5; const val FORE_L = 6; const val ARM_R = 7; const val FORE_R = 8
    /** Four shapes of each hand; only one is there at a time. */
    const val OPEN_L = 9; const val FIST_L = 10; const val POINT_L = 11; const val THUMB_L = 12
    const val OPEN_R = 13; const val FIST_R = 14; const val POINT_R = 15; const val THUMB_R = 16
    const val LEG_L = 17; const val SHIN_L = 18; const val LEG_R = 19; const val SHIN_R = 20
    const val TAIL2 = 21; const val SKIRT = 22; const val COUNT = 24
}

/** What a part is made of; 9 to 11 are the colours of the eyes and the lips, which are painted on. */
object Stuff {
    const val FACE = 0; const val SKIN = 1; const val HAIR = 2; const val CLOTH = 3; const val CLOTH2 = 4; const val GOLD = 5; const val WHITE = 6; const val SHOE = 7; const val CORE = 8
    const val IRIS = 9; const val IRIS2 = 10; const val LIP = 11; const val CLOTH3 = 12; const val DARK = 13; const val LIGHT = 14; const val SOLE = 15
}

/** One of JARVIS's people: where the joints are, how the face is laid out, and the colours. All of them are our own invention. */
class Look(
    val id: String, val label: String, /** What it says of them on the page where one is picked. */ val about: String, val file: String,
    val shoulder: FloatArray, /** Eye: out, up, half width, half height. */ val eye: FloatArray, /** Up, half width. */ val mouth: FloatArray, val brow: Float,
    /** Lashes, thickness of the brows, colour of the lips, stubble. */ val face: FloatArray,
    /** For each stuff: red, green, blue (as on a screen), roughness, metal, clear coat, sheen, own light. */ val paint: Map<Int, FloatArray>, val glow: FloatArray, val glow2: FloatArray,
) {
    val hips = floatArrayOf(0f, 0.92f, 0f); val chest = floatArrayOf(0f, 1.12f, 0f); val neck = floatArrayOf(0f, 1.74f, -0.03f); val head = floatArrayOf(0f, 2.36f, 0f)
    val hip = floatArrayOf(0.155f, 0.86f, 0f); val thigh = 0.38f; val shin = 0.38f; val upper = 0.36f; val fore = 0.34f
}

object Looks {
    private fun c(rgb: Int, rough: Float, metal: Float = 0f, coat: Float = 0f, sheen: Float = 0f, light: Float = 0f) = floatArrayOf(((rgb shr 16) and 255) / 255f, ((rgb shr 8) and 255) / 255f, (rgb and 255) / 255f, rough, metal, coat, sheen, light)
    private val cyan = floatArrayOf(0.31f, 0.86f, 1f); private val amber = floatArrayOf(1f, 0.72f, 0.28f)

    val classic = Look("classic", "The gentleman", "Navy bandhgala with gold edges and a swept-back quiff", "classic.jvp",
        floatArrayOf(0.33f, 1.52f, -0.01f), floatArrayOf(0.225f, -0.03f, 0.130f, 0.120f), floatArrayOf(-0.325f, 0.120f), 0.195f, floatArrayOf(0.35f, 1.1f, 0.15f, 0f),
        mapOf(Stuff.FACE to c(0xBC8866, 0.48f), Stuff.SKIN to c(0xBC8866, 0.48f), Stuff.HAIR to c(0x1D1613, 0.42f, sheen = 0.5f), Stuff.CLOTH to c(0x1D3160, 0.72f, sheen = 0.6f), Stuff.CLOTH2 to c(0x2B2F3C, 0.78f, sheen = 0.4f),
            Stuff.GOLD to c(0xE3B04B, 0.28f, 1f), Stuff.WHITE to c(0xF2EFE8, 0.6f), Stuff.SHOE to c(0x5A3322, 0.3f, coat = 0.8f), Stuff.SOLE to c(0x1E1713, 0.7f), Stuff.CORE to c(0x6FE6FF, 0.2f, light = 1f),
            Stuff.IRIS to c(0x24110A, 0.2f), Stuff.IRIS2 to c(0x5E3219, 0.2f), Stuff.LIP to c(0xA85A48, 0.4f), Stuff.DARK to c(0x14100F, 0.6f)), cyan, amber)

    val bright = Look("bright", "The bright one", "Teal kurta, marigold stole and a long braid", "bright.jvp",
        floatArrayOf(0.285f, 1.52f, -0.01f), floatArrayOf(0.220f, -0.045f, 0.138f, 0.134f), floatArrayOf(-0.325f, 0.108f), 0.200f, floatArrayOf(1.5f, 0.72f, 0.75f, 0f),
        mapOf(Stuff.FACE to c(0xC9967A, 0.46f), Stuff.SKIN to c(0xC9967A, 0.46f), Stuff.HAIR to c(0x2A1A14, 0.40f, sheen = 0.6f), Stuff.CLOTH to c(0x0E7C80, 0.7f, sheen = 0.6f), Stuff.CLOTH2 to c(0xF2EADA, 0.8f, sheen = 0.4f), Stuff.CLOTH3 to c(0xF29A22, 0.65f, sheen = 0.9f),
            Stuff.GOLD to c(0xE8B954, 0.26f, 1f), Stuff.WHITE to c(0xF2EFE8, 0.6f), Stuff.SHOE to c(0xB5762F, 0.4f, coat = 0.3f), Stuff.SOLE to c(0x3A2417, 0.7f), Stuff.CORE to c(0x6FE6FF, 0.2f, light = 1f),
            Stuff.IRIS to c(0x28130B, 0.2f), Stuff.IRIS2 to c(0x67381C, 0.2f), Stuff.LIP to c(0xC4504E, 0.35f), Stuff.DARK to c(0x14100F, 0.6f)), cyan, amber)

    val future = Look("future", "The futurist", "Tousled hair with a glowing streak, dark tech jacket with lines of light", "future.jvp",
        floatArrayOf(0.33f, 1.52f, -0.01f), floatArrayOf(0.225f, -0.03f, 0.132f, 0.116f), floatArrayOf(-0.325f, 0.118f), 0.190f, floatArrayOf(0.45f, 1.0f, 0.15f, 0f),
        mapOf(Stuff.FACE to c(0x946650, 0.46f), Stuff.SKIN to c(0x946650, 0.46f), Stuff.HAIR to c(0x1C2134, 0.38f, sheen = 0.6f), Stuff.CLOTH to c(0x1A1F2B, 0.55f, coat = 0.25f, sheen = 0.5f), Stuff.CLOTH2 to c(0x10141D, 0.7f, sheen = 0.4f), Stuff.CLOTH3 to c(0x3A4358, 0.6f, sheen = 0.5f),
            Stuff.GOLD to c(0xB9C6D6, 0.25f, 1f), Stuff.WHITE to c(0xE9EEF5, 0.35f, coat = 0.8f), Stuff.SHOE to c(0xE9EEF5, 0.35f, coat = 0.7f), Stuff.SOLE to c(0x7FEAFF, 0.4f, light = 0.8f), Stuff.CORE to c(0x6FE6FF, 0.2f, light = 1f), Stuff.LIGHT to c(0x59DEFF, 0.3f, light = 0.9f),
            Stuff.IRIS to c(0x24331C, 0.2f), Stuff.IRIS2 to c(0x5C7442, 0.2f), Stuff.LIP to c(0x8E4A3A, 0.4f), Stuff.DARK to c(0x14100F, 0.6f)), cyan, floatArrayOf(0.62f, 0.5f, 1f))

    val all = listOf(future, classic, bright)
    fun of(id: String) = all.firstOrNull { it.id == id } ?: future
}
