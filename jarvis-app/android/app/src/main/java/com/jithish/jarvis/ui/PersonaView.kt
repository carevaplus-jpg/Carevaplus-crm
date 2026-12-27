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
class PersonaView(context: Context, private val actor: Actor, private val low: Float = -0.12f, private val seen: Float = 3.5f, private val slow: Boolean = false, /** Over other apps all day: after ten quiet seconds the picture rests, with a blink and a look about now and then, so it costs next to no battery. */ private val rests: Boolean = false, /** The graphics chip can't do it here. */ private val trouble: (String) -> Unit = {}) : TextureView(context), TextureView.SurfaceTextureListener {
    private val door = Object(); /** The thread that draws into one surface, for as long as Android keeps that surface. */ private class Turn { @Volatile var over = false; @Volatile var live = false }
    private var turn: Turn? = null; private var wide = 0; private var high = 0; @Volatile private var shown = true
    /** Fewer pictures while it only stands about, for a phone that is low on power. */ @Volatile var frugal = false
    /** Pictures drawn, and how long the last hundred took, for the tests. */ @Volatile var pictures = 0L; private set
    init { isOpaque = false; surfaceTextureListener = this }

    override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) { synchronized(door) { wide = w; high = h; turn?.over = true; val t = Turn(); turn = t; door.notifyAll(); begin(s, t) } }
    /** The page around the character comes first: its own drawing starts once the app has caught its breath. */
    private fun begin(s: SurfaceTexture, t: Turn) {
        var begun = false; val go = Runnable { if (!begun) { begun = true; if (!t.over) { t.live = true; thread(name = "jarvis-person") { live(s, t) } } } }
        val wait = if (plain && first) 4_000L else 0L; first = false
        if (wait > 0) postDelayed(go, wait) else { android.os.Looper.myQueue().addIdleHandler { go.run(); false }; postDelayed(go, 1_200) }
    }
    override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) { synchronized(door) { wide = w; high = h } }
    override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}
    // Never holds the app up, and never takes the picture's memory away from under a drawing that is still under way: the drawing thread gives it back itself, once it has let go of it.
    override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean { synchronized(door) { val t = turn; turn = null; if (t != null) { t.over = true; door.notifyAll() }; return t == null || !t.live } }
    override fun onVisibilityAggregated(v: Boolean) { super.onVisibilityAggregated(v); synchronized(door) { shown = v; door.notifyAll() } }

    private fun live(s: SurfaceTexture, turn: Turn) {
        var d: EGLDisplay = EGL14.EGL_NO_DISPLAY; var c: EGLContext = EGL14.EGL_NO_CONTEXT; var f: EGLSurface = EGL14.EGL_NO_SURFACE
        try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY)
            d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY); val v = IntArray(2); check(EGL14.eglInitialize(d, v, 0, v, 1)) { "no graphics" }
            // Smooth edges where the chip can; without them where it can't.
            fun config(samples: Int): EGLConfig? { val out = arrayOfNulls<EGLConfig>(1); val n = IntArray(1); EGL14.eglChooseConfig(d, intArrayOf(EGL14.EGL_RENDERABLE_TYPE, 0x40, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL14.EGL_SAMPLES, samples, EGL14.EGL_NONE), 0, out, 0, 1, n, 0); return if (n[0] > 0) out[0] else null }
            val g = (if (plain) null else config(4) ?: config(2)) ?: config(0) ?: error("no fitting picture")
            c = EGL14.eglCreateContext(d, g, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0); check(c != EGL14.EGL_NO_CONTEXT) { "no OpenGL ES 3" }
            f = EGL14.eglCreateWindowSurface(d, g, s, intArrayOf(EGL14.EGL_NONE), 0); check(f != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(d, f, f, c)) { "no surface" }
            val t0 = SystemClock.uptimeMillis(); val stage = Stage3D(PhoneGl()) { n -> context.assets.open("persona/$n").use { it.readBytes() } }; stage.ready()
            Log.i(TAG, "drawing with ${GLES30.glGetString(GLES30.GL_RENDERER)}, ready in ${SystemClock.uptimeMillis() - t0} ms")
            var spent = 0L; var count = 0; var since = SystemClock.uptimeMillis(); var fine = if (plain) 0.4f else 1f; var slowly = 0f; var drawn = 0; val size = IntArray(2); var asked = 0; var calm = SystemClock.uptimeMillis(); var until = calm + 10_000; var naps = 0
            while (true) {
                var w = 0; var h = 0
                synchronized(door) { while (!turn.over && !shown) door.wait(); if (turn.over) return; w = wide; h = high }; val w0 = w; val h0 = h
                // A weak graphics chip gets a coarser picture, which the screen stretches; and drawing never takes more than half of the time.
                if (asked != (w * fine).toInt() * 10_000 + (h * fine).toInt()) { asked = (w * fine).toInt() * 10_000 + (h * fine).toInt(); s.setDefaultBufferSize((w * fine).toInt().coerceAtLeast(16), (h * fine).toInt().coerceAtLeast(16)) }
                EGL14.eglQuerySurface(d, f, EGL14.EGL_WIDTH, size, 0); EGL14.eglQuerySurface(d, f, EGL14.EGL_HEIGHT, size, 1); if (size[0] > 0 && size[1] > 0) { w = size[0]; h = size[1] }
                val now = SystemClock.uptimeMillis(); val lively = actor.frame(now); stage.draw(actor.rig, w, h, low, seen)
                if (turn.over) return
                if (!EGL14.eglSwapBuffers(d, f)) { Log.i(TAG, "picture lost: ${EGL14.eglGetError()}"); return }
                pictures++; val took = SystemClock.uptimeMillis() - now; spent += took; count++; drawn++; slowly += (took - slowly) * 0.15f; if (drawn > 25 && slowly > 34f && fine > 0.55f && !plain) { fine -= 0.22f; drawn = 0; Log.i(TAG, "a slower chip: ${(fine * 100).toInt()}% as fine") }
                if (now - since > 5_000) { Log.i(TAG, "${count * 1000L / (now - since)} a second, ${spent / count} ms each, ${w}x$h, ${actor.rig.doing}${if (actor.speaking) ", speaking" else ""}"); since = now; spent = 0; count = 0 }
                // 4.1.0: sixty a second while something happens on a chip that does it with ease, thirty on others; standing about needs fewer.
                if (rests) { if (lively) { calm = now; until = now + 10_000; naps = 0 } else if (now > until && actor.rig.settled) {
                    val long = now - calm > 120_000; val end = SystemClock.uptimeMillis() + if (long) 20_000 else 5_000; var up = false
                    while (!turn.over && shown && wide == w0 && high == h0 && SystemClock.uptimeMillis() < end) { if (actor.stirs(SystemClock.uptimeMillis())) { up = true; break }; synchronized(door) { if (!turn.over) door.wait(if (long) 160L else 70L) } }
                    if (up || wide != w0 || high != h0) { until = SystemClock.uptimeMillis() + 10_000; naps = 0 } else { naps++; actor.on { rig.blink() }; until = SystemClock.uptimeMillis() + if (naps % 4 == 0 && !long) 3_000 else 550 }
                    continue
                } }
                val gap = (if (lively || naps % 4 != 0) (if (slow) 40L else if (lively && !frugal && drawn > 25 && slowly < 6f) 14L else 30L) else if (frugal) 125L else if (slow) 80L else 62L).coerceAtLeast((slowly * (if (plain) 4f else 2f)).toLong())
                val rest = gap - (SystemClock.uptimeMillis() - now); if (rest > 1) synchronized(door) { if (!turn.over) door.wait(rest) }
            }
        } catch (x: Throwable) { if (turn.over) Log.i(TAG, "stopped: ${x.message}") else { Log.w(TAG, "can't draw the character: ${x.message}"); post { trouble(x.message.orEmpty()) } } }
        finally { runCatching { EGL14.eglMakeCurrent(d, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT); if (f != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(d, f); if (c != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(d, c); EGL14.eglReleaseThread() }; synchronized(door) { if (turn.over) runCatching { s.release() } else turn.live = false } }
    }
    companion object { const val TAG = "JarvisPerson"
        /** No graphics chip at all, as on a test phone in a computer: a small picture without smoothing. */
        private val plain = android.os.Build.HARDWARE.let { it.contains("ranchu") || it.contains("goldfish") }
        private var first = true }
}
