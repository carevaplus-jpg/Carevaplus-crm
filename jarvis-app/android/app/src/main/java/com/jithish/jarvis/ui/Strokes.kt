package com.jithish.jarvis.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb

/**
 * 4.1.0: many small dots or lines, handed to the graphics chip a hundred at a time instead of one by one. Things that look
 * almost alike (as bright, as thick) share a [shelves] shelf. The core's thousand marks take some thirty calls, so it moves
 * at the screen's full rate and leaves time for everything else.
 */
internal class Strokes(private val shelves: Int, private val lines: Boolean) {
    private val pts = Array(shelves) { FloatArray(256) }; private val used = IntArray(shelves); private val wide = FloatArray(shelves); private val n = IntArray(shelves)
    private val pen = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeCap = android.graphics.Paint.Cap.ROUND }

    private fun room(k: Int, more: Int) { if (used[k] + more > pts[k].size) pts[k] = pts[k].copyOf(pts[k].size * 2) }
    /** [bright] 0 to 1 picks the shelf; [width] of all on one shelf is their middle. */
    fun dot(bright: Float, width: Float, x: Float, y: Float) { val k = (bright * shelves).toInt().coerceIn(0, shelves - 1); room(k, 2); val p = pts[k]; p[used[k]++] = x; p[used[k]++] = y; wide[k] += width; n[k]++ }
    fun line(bright: Float, width: Float, x0: Float, y0: Float, x1: Float, y1: Float) { val k = (bright * shelves).toInt().coerceIn(0, shelves - 1); room(k, 4); val p = pts[k]; p[used[k]++] = x0; p[used[k]++] = y0; p[used[k]++] = x1; p[used[k]++] = y1; wide[k] += width; n[k]++ }

    /** Draws all of it and starts afresh. [color] gives a shelf's colour from its middle brightness. */
    fun DrawScope.flush(color: (Float) -> Color) = drawIntoCanvas { c ->
        for (k in 0 until shelves) { if (n[k] == 0) continue
            pen.color = color((k + 0.5f) / shelves).toArgb(); pen.strokeWidth = wide[k] / n[k]
            if (lines) c.nativeCanvas.drawLines(pts[k], 0, used[k], pen) else c.nativeCanvas.drawPoints(pts[k], 0, used[k], pen)
            used[k] = 0; n[k] = 0; wide[k] = 0f }
    }
}
