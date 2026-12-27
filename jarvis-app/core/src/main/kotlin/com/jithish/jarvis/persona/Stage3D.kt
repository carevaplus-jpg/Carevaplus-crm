package com.jithish.jarvis.persona

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.tan

/** Draws one character. Everything it needs comes from [Rig]; it keeps nothing but what's in the graphics chip. */
class Stage3D(private val gl: Gl, private val load: (String) -> ByteArray) {
    private var body = 0; private var sheet = 0; private val at = HashMap<String, Int>(); private val held = HashMap<String, IntArray>()
    private val cam = FloatArray(16); private val paint = FloatArray(64); private val make = FloatArray(64); private val four = FloatArray(16); private val bones = FloatArray(Bone.COUNT * 12); private val eight = FloatArray(8)

    /** (Re)builds what the graphics chip has lost, for instance after the window was away. */
    fun ready() { held.clear(); at.clear()
        body = gl.program(gl.shader(true, Shaders.BODY_V), gl.shader(false, Shaders.BODY_F)); sheet = gl.program(gl.shader(true, Shaders.SHEET_V), gl.shader(false, Shaders.SHEET_F)) }
    private fun p(prog: Int, n: String) = at.getOrPut("$prog$n") { gl.place(prog, n) }

    private fun mesh(l: Look): IntArray = held.getOrPut(l.file) {
        val b = ByteBuffer.wrap(load(l.file)).order(ByteOrder.LITTLE_ENDIAN); require(b.int == 0x3150564A) { "not a character" }; val n = b.int; val c = b.int; val from = b.position()
        val v = ByteBuffer.allocateDirect(n * 20).order(ByteOrder.nativeOrder()); val i = ByteBuffer.allocateDirect(c * 4).order(ByteOrder.nativeOrder())
        // The numbers inside are least-first, as on every phone and TV made for Android.
        v.put(b.array(), from, n * 20); i.put(b.array(), from + n * 20, c * 4); v.flip(); i.flip(); intArrayOf(gl.mesh(v, i), c) }

    /** The character [r] in a picture of [w] by [h]; [seen] is how much of its height the picture holds, from [low] up. */
    fun draw(r: Rig, w: Int, h: Int, low: Float = -0.12f, seen: Float = 3.5f) {
        val l = r.look; val m = mesh(l); val dist = 9.5f; val mid = low + seen / 2; val fov = 2 * kotlin.math.atan(seen / 2 / dist); val f = 1f / tan(fov / 2); val near = 4f; val far = 16f
        cam.fill(0f); cam[0] = f * h / w; cam[5] = f; cam[10] = (far + near) / (near - far); cam[11] = -1f; cam[14] = 2 * far * near / (near - far); cam[13] = -mid * f; cam[14] += -dist * cam[10]; cam[15] = dist
        gl.clear(w, h)
        val now = floatArrayOf(r.time, 0f, 0f, 1f); val glow = floatArrayOf(r.glow[0], r.glow[1], r.glow[2], 1f, l.glow2[0], l.glow2[1], l.glow2[2], 1f)
        // behind it: floor and rings
        gl.depth(false); gl.use(sheet); gl.matrix(p(sheet, "uCam"), cam); gl.set4(p(sheet, "uGlow"), glow, 2); gl.set4(p(sheet, "uNow"), now, 1); gl.set4(p(sheet, "uState"), r.state, 1)
        gl.set4(p(sheet, "uSpot"), floatArrayOf(r.x * 0.5f, 0f, 0f, r.floorSize), 1); gl.set4(p(sheet, "uKind"), floatArrayOf(0f, r.floorDark, r.floorLight, 0f), 1); gl.drawSheet()
        if (r.state[0] + r.state[1] > 0.02f) { gl.set4(p(sheet, "uSpot"), floatArrayOf(r.headAt[0], r.headAt[1], -0.75f, r.ringSize), 1); gl.set4(p(sheet, "uKind"), floatArrayOf(1f, 0f, 0f, 0f), 1); gl.drawSheet() }
        gl.depth(true); gl.use(body); gl.matrix(p(body, "uCam"), cam)
        for (b in 0 until Bone.COUNT) System.arraycopy(r.bones[b].m, 0, bones, b * 12, 12)
        gl.set4(p(body, "uBone"), bones, Bone.COUNT * 3); gl.set4(p(body, "uFace"), r.face, 4)
        four.fill(0f); System.arraycopy(l.head, 0, four, 0, 3); System.arraycopy(l.eye, 0, four, 4, 4); four[8] = l.mouth[0]; four[9] = l.mouth[1]; four[10] = l.brow; four[11] = l.face[0]; System.arraycopy(l.face, 1, four, 12, 3); gl.set4(p(body, "uGeo"), four, 4)
        paint.fill(0f); make.fill(0f); for ((k, c) in l.paint) { System.arraycopy(c, 0, paint, k * 4, 4); System.arraycopy(c, 4, make, k * 4, 4) }
        gl.set4(p(body, "uPaint"), paint, 16); gl.set4(p(body, "uMake"), make, 16); gl.set4(p(body, "uGlow"), glow, 2); gl.set4(p(body, "uNow"), now, 1); gl.set4(p(body, "uEye"), floatArrayOf(0f, mid, dist, 1f), 1)
        eight[0] = r.headAt[0]; eight[1] = r.headAt[1]; eight[2] = r.headAt[2]; eight[3] = 0.62f; gl.set4(p(body, "uOcc"), eight, 2)
        gl.drawMesh(m[0], m[1])
    }
}
