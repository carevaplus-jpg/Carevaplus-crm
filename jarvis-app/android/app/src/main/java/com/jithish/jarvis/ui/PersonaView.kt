package com.jithish.jarvis.ui

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.SystemClock
import android.util.Log
import android.view.TextureView
import com.jithish.jarvis.persona.Actor
import com.jithish.jarvis.persona.Gl
import com.jithish.jarvis.persona.Stage3D
import java.nio.ByteBuffer
import kotlin.concurrent.thread

/*
 * 4.0.0: the window the character lives in, on the phone and on the TV. It draws with the graphics chip on
 * a thread of its own, sees through everywhere the character isn't, and rests as soon as it can't be seen.
 */

/** The character's drawing calls on Android. */
internal class PhoneGl : Gl {
    override fun shader(vertex: Boolean, source: String): Int { val s = GLES30.glCreateShader(if (vertex) GLES30.GL_VERTEX_SHADER else GLES30.GL_FRAGMENT_SHADER); GLES30.glShaderSource(s, source); GLES30.glCompileShader(s); val ok = IntArray(1); GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0); check(ok[0] != 0) { "shader: ${GLES30.glGetShaderInfoLog(s)}" }; return s }
    override fun program(vertex: Int, fragment: Int): Int { val p = GLES30.glCreateProgram(); GLES30.glAttachShader(p, vertex); GLES30.glAttachShader(p, fragment); GLES30.glLinkProgram(p); val ok = IntArray(1); GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0); check(ok[0] != 0) { "program: ${GLES30.glGetProgramInfoLog(p)}" }; return p }
    override fun place(program: Int, name: String) = GLES30.glGetUniformLocation(program, name)
    override fun use(program: Int) = GLES30.glUseProgram(program)
    override fun set4(place: Int, v: FloatArray, count: Int) { if (place >= 0) GLES30.glUniform4fv(place, count, v, 0) }
    override fun matrix(place: Int, v: FloatArray) = GLES30.glUniformMatrix4fv(place, 1, false, v, 0)
    override fun mesh(points: ByteBuffer, corners: ByteBuffer): Int {
        val a = IntArray(1); val b = IntArray(2); GLES30.glGenVertexArrays(1, a, 0); GLES30.glGenBuffers(2, b, 0); GLES30.glBindVertexArray(a[0])
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, b[0]); GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, points.remaining(), points, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, b[1]); GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, corners.remaining(), corners, GLES30.GL_STATIC_DRAW)
        fun at(i: Int, kind: Int, from: Int) { GLES30.glEnableVertexAttribArray(i); GLES30.glVertexAttribPointer(i, 4, kind, true, 20, from) }
        at(0, GLES30.GL_SHORT, 0); at(1, GLES30.GL_BYTE, 8); at(2, GLES30.GL_UNSIGNED_BYTE, 12); at(3, GLES30.GL_UNSIGNED_BYTE, 16); GLES30.glBindVertexArray(0); return a[0]
    }
    override fun drawMesh(mesh: Int, corners: Int) { GLES30.glBindVertexArray(mesh); GLES30.glDrawElements(GLES30.GL_TRIANGLES, corners, GLES30.GL_UNSIGNED_INT, 0); GLES30.glBindVertexArray(0) }
    private val none by lazy { IntArray(1).also { GLES30.glGenVertexArrays(1, it, 0) }[0] }
    override fun drawSheet() { GLES30.glBindVertexArray(none); GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4); GLES30.glBindVertexArray(0) }
    override fun clear(width: Int, height: Int) { GLES30.glViewport(0, 0, width, height); GLES30.glClearColor(0f, 0f, 0f, 0f); GLES30.glDepthMask(true); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT); GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA) }
    override fun depth(on: Boolean) { if (on) { GLES30.glEnable(GLES30.GL_DEPTH_TEST); GLES30.glEnable(GLES30.GL_CULL_FACE) } else { GLES30.glDisable(GLES30.GL_DEPTH_TEST); GLES30.glDisable(GLES30.GL_CULL_FACE) } }
    override fun drop(program: Int) = GLES30.glDeleteProgram(program)
}

/** Shows [actor]. [low] and [seen]: how much of its height the picture holds, from the floor up; [slow]: fewer pictures a second for a weaker screen. */
class PersonaView(context: Context, private val actor: Actor, private val low: Float = -0.12f, private val seen: Float = 3.5f, private val slow: Boolean = false, /** The graphics chip can't do it here. */ private val trouble: (String) -> Unit = {}) : TextureView(context), TextureView.SurfaceTextureListener {
    private val door = Object(); private var surface: SurfaceTexture? = null; private var wide = 0; private var high = 0; private var going = false; @Volatile private var shown = true
    /** Fewer pictures while it only stands about, for a phone that is low on power. */ @Volatile var frugal = false
    /** Pictures drawn, and how long the last hundred took, for the tests. */ @Volatile var pictures = 0L; private set
    init { isOpaque = false; surfaceTextureListener = this }

    override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) { synchronized(door) { surface = s; wide = w; high = h; if (!going) { going = true; thread(name = "jarvis-person") { live(s) } }; door.notifyAll() } }
    override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) { synchronized(door) { wide = w; high = h } }
    override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}
    override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean { synchronized(door) { surface = null; door.notifyAll(); val from = SystemClock.uptimeMillis(); while (going && SystemClock.uptimeMillis() - from < 1500) door.wait(200) }; return true }
    override fun onVisibilityAggregated(v: Boolean) { super.onVisibilityAggregated(v); synchronized(door) { shown = v; door.notifyAll() } }

    private fun live(s: SurfaceTexture) {
        var d: EGLDisplay = EGL14.EGL_NO_DISPLAY; var c: EGLContext = EGL14.EGL_NO_CONTEXT; var f: EGLSurface = EGL14.EGL_NO_SURFACE
        try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY)
            d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY); val v = IntArray(2); check(EGL14.eglInitialize(d, v, 0, v, 1)) { "no graphics" }
            // Smooth edges where the chip can; without them where it can't.
            fun config(samples: Int): EGLConfig? { val out = arrayOfNulls<EGLConfig>(1); val n = IntArray(1); EGL14.eglChooseConfig(d, intArrayOf(EGL14.EGL_RENDERABLE_TYPE, 0x40, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL14.EGL_SAMPLES, samples, EGL14.EGL_NONE), 0, out, 0, 1, n, 0); return if (n[0] > 0) out[0] else null }
            val g = config(4) ?: config(2) ?: config(0) ?: error("no fitting picture")
            c = EGL14.eglCreateContext(d, g, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0); check(c != EGL14.EGL_NO_CONTEXT) { "no OpenGL ES 3" }
            f = EGL14.eglCreateWindowSurface(d, g, s, intArrayOf(EGL14.EGL_NONE), 0); check(f != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(d, f, f, c)) { "no surface" }
            val t0 = SystemClock.uptimeMillis(); val stage = Stage3D(PhoneGl()) { n -> context.assets.open("persona/$n").use { it.readBytes() } }; stage.ready()
            Log.i(TAG, "drawing with ${GLES30.glGetString(GLES30.GL_RENDERER)}, ready in ${SystemClock.uptimeMillis() - t0} ms")
            var spent = 0L; var count = 0; var since = SystemClock.uptimeMillis()
            while (true) {
                var w = 0; var h = 0
                synchronized(door) { while (surface != null && !shown) door.wait(); if (surface == null) return; w = wide; h = high }
                val now = SystemClock.uptimeMillis(); val lively = actor.frame(now); stage.draw(actor.rig, w, h, low, seen)
                if (!EGL14.eglSwapBuffers(d, f)) { Log.i(TAG, "picture lost: ${EGL14.eglGetError()}"); return }
                pictures++; val took = SystemClock.uptimeMillis() - now; spent += took; count++
                if (now - since > 5_000) { Log.i(TAG, "${count * 1000L / (now - since)} a second, ${spent / count} ms each, ${w}x$h, ${actor.rig.doing}${if (actor.speaking) ", speaking" else ""}"); since = now; spent = 0; count = 0 }
                // Thirty a second while something happens; standing about needs fewer.
                val gap = if (lively) (if (slow) 40L else 30L) else if (frugal) 125L else if (slow) 80L else 62L
                val rest = gap - (SystemClock.uptimeMillis() - now); if (rest > 1) synchronized(door) { if (surface != null) door.wait(rest) }
            }
        } catch (x: Throwable) { Log.w(TAG, "can't draw the character: ${x.message}"); post { trouble(x.message.orEmpty()) } }
        finally { runCatching { EGL14.eglMakeCurrent(d, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT); if (f != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(d, f); if (c != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(d, c); EGL14.eglReleaseThread() }; synchronized(door) { going = false; door.notifyAll() } }
    }
    companion object { const val TAG = "JarvisPerson" }
}
