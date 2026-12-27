package com.jithish.jarvis.persona

import java.nio.ByteBuffer

/** The few drawing calls a character needs. The phone, the TV and the studio computer each bring their own; the drawing itself is the same code. */
interface Gl {
    fun shader(vertex: Boolean, source: String): Int
    fun program(vertex: Int, fragment: Int): Int
    fun place(program: Int, name: String): Int
    fun use(program: Int)
    fun set4(place: Int, v: FloatArray, count: Int)
    fun matrix(place: Int, v: FloatArray)
    /** A mesh in the graphics chip: points of [stride] bytes and whole-number corners; gives the thing to draw. */
    fun mesh(points: ByteBuffer, corners: ByteBuffer): Int
    fun drawMesh(mesh: Int, corners: Int)
    /** Four corners made in the shader itself. */
    fun drawSheet()
    fun clear(width: Int, height: Int)
    fun depth(on: Boolean)
    fun drop(program: Int)
}
