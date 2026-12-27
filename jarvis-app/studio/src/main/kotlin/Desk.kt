package com.jithish.jarvis.studio

import com.jithish.jarvis.persona.Gl
import org.lwjgl.egl.EGL
import org.lwjgl.egl.EGL14.*
import org.lwjgl.opengles.GLES
import org.lwjgl.opengles.GLES30.*
import org.lwjgl.system.Configuration
import org.lwjgl.system.MemoryStack
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The same drawing calls on a computer without a screen, through Mesa. Pictures are drawn [over] times as fine and four times smoothed. */
class Desk(val w: Int, val h: Int) : Gl {
    private var fbo = 0; private var plain = 0
    init {
        Configuration.OPENGLES_LIBRARY_NAME.set("libGLESv2.so.2"); Configuration.EGL_LIBRARY_NAME.set("libEGL.so.1"); Configuration.OPENGLES_EXPLICIT_INIT.set(true)
        MemoryStack.stackPush().use { s ->
            val d = eglGetDisplay(EGL_DEFAULT_DISPLAY); check(eglInitialize(d, s.mallocInt(1), s.mallocInt(1))) { "no EGL" }; EGL.createDisplayCapabilities(d); eglBindAPI(EGL_OPENGL_ES_API)
            val c = s.mallocPointer(1); check(eglChooseConfig(d, s.ints(EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE, 0x40, EGL_RED_SIZE, 8, EGL_NONE), c, s.mallocInt(1)))
            val x = eglCreateContext(d, c[0], 0L, s.ints(0x3098, 3, EGL_NONE)); val p = eglCreatePbufferSurface(d, c[0], s.ints(EGL_WIDTH, 16, EGL_HEIGHT, 16, EGL_NONE)); check(eglMakeCurrent(d, p, p, x)) { "no GL" } }
        GLES.create(); GLES.createCapabilities(); println("drawing with ${glGetString(GL_RENDERER)}")
        fbo = glGenFramebuffers(); glBindFramebuffer(GL_FRAMEBUFFER, fbo); val c = glGenRenderbuffers(); glBindRenderbuffer(GL_RENDERBUFFER, c); glRenderbufferStorageMultisample(GL_RENDERBUFFER, 4, GL_RGBA8, w, h); glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, c)
        val z = glGenRenderbuffers(); glBindRenderbuffer(GL_RENDERBUFFER, z); glRenderbufferStorageMultisample(GL_RENDERBUFFER, 4, GL_DEPTH_COMPONENT24, w, h); glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, z)
        plain = glGenFramebuffers(); glBindFramebuffer(GL_FRAMEBUFFER, plain); val o = glGenRenderbuffers(); glBindRenderbuffer(GL_RENDERBUFFER, o); glRenderbufferStorage(GL_RENDERBUFFER, GL_RGBA8, w, h); glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, o)
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
    }
    private val px: ByteBuffer = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
    /** The picture as it stands: premultiplied red, green, blue, see-through, bottom row first. */
    fun read(): ByteBuffer { glBindFramebuffer(GL_READ_FRAMEBUFFER, fbo); glBindFramebuffer(GL_DRAW_FRAMEBUFFER, plain); glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GL_COLOR_BUFFER_BIT, GL_NEAREST); glBindFramebuffer(GL_FRAMEBUFFER, plain); px.clear(); glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, px); glBindFramebuffer(GL_FRAMEBUFFER, fbo); return px }

    override fun shader(vertex: Boolean, source: String): Int { val s = glCreateShader(if (vertex) GL_VERTEX_SHADER else GL_FRAGMENT_SHADER); glShaderSource(s, source); glCompileShader(s); check(glGetShaderi(s, GL_COMPILE_STATUS) != 0) { glGetShaderInfoLog(s) }; return s }
    override fun program(vertex: Int, fragment: Int): Int { val p = glCreateProgram(); glAttachShader(p, vertex); glAttachShader(p, fragment); glLinkProgram(p); check(glGetProgrami(p, GL_LINK_STATUS) != 0) { glGetProgramInfoLog(p) }; return p }
    override fun place(program: Int, name: String) = glGetUniformLocation(program, name)
    override fun use(program: Int) = glUseProgram(program)
    override fun set4(place: Int, v: FloatArray, count: Int) { if (place >= 0) glUniform4fv(place, if (v.size == count * 4) v else v.copyOf(count * 4)) }
    override fun matrix(place: Int, v: FloatArray) = glUniformMatrix4fv(place, false, v)
    override fun mesh(points: ByteBuffer, corners: ByteBuffer): Int { val a = glGenVertexArrays(); glBindVertexArray(a); glBindBuffer(GL_ARRAY_BUFFER, glGenBuffers()); glBufferData(GL_ARRAY_BUFFER, points, GL_STATIC_DRAW); glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, glGenBuffers()); glBufferData(GL_ELEMENT_ARRAY_BUFFER, corners, GL_STATIC_DRAW)
        glEnableVertexAttribArray(0); glVertexAttribPointer(0, 4, GL_SHORT, true, 20, 0L); glEnableVertexAttribArray(1); glVertexAttribPointer(1, 4, GL_BYTE, true, 20, 8L); glEnableVertexAttribArray(2); glVertexAttribPointer(2, 4, GL_UNSIGNED_BYTE, true, 20, 12L); glEnableVertexAttribArray(3); glVertexAttribPointer(3, 4, GL_UNSIGNED_BYTE, true, 20, 16L); glBindVertexArray(0); return a }
    override fun drawMesh(mesh: Int, corners: Int) { glBindVertexArray(mesh); glDrawElements(GL_TRIANGLES, corners, GL_UNSIGNED_INT, 0L); glBindVertexArray(0) }
    private val none by lazy { glGenVertexArrays() }
    override fun drawSheet() { glBindVertexArray(none); glDrawArrays(GL_TRIANGLE_STRIP, 0, 4) }
    override fun clear(width: Int, height: Int) { glViewport(0, 0, width, height); glClearColor(0f, 0f, 0f, 0f); glDepthMask(true); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT); glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA) }
    override fun depth(on: Boolean) { if (on) { glEnable(GL_DEPTH_TEST); glEnable(GL_CULL_FACE) } else { glDisable(GL_DEPTH_TEST); glDisable(GL_CULL_FACE) } }
    override fun drop(program: Int) = glDeleteProgram(program)
}
