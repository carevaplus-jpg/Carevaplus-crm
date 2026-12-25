package com.jithish.jarvis.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithish.jarvis.engine.Phase

/** JARVIS's core on its own, turning in real 3D: the same core as every other screen since 2.0.0. */
@Composable
fun HoloCore(phase: Phase, level: Float, modifier: Modifier = Modifier, size: Dp = 300.dp) {
    val mood = when (phase) { Phase.Idle -> HoloMood.Calm; Phase.Listening -> HoloMood.Listening; Phase.Thinking -> HoloMood.Thinking; Phase.Speaking -> HoloMood.Speaking }
    LiveCore(mood, level, moodTint(mood), size, modifier)
}

/**
 * Full-screen hologram. In pyramid mode it draws four copies facing the middle, for the small
 * clear plastic pyramid you stand on the phone: the reflections float as a 3D JARVIS in the air.
 */
@Composable
fun HologramScreen(phase: Phase, level: Float, pyramid: Boolean, caption: String, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        if (!pyramid) {
            HoloCore(phase, level, size = minOf(maxWidth, maxHeight) * 0.95f)
            if (caption.isNotBlank()) Text(caption, color = J.text, fontSize = 18.sp, modifier = Modifier.align(Alignment.BottomCenter).padding(32.dp))
        } else {
            val cell = minOf(maxWidth, maxHeight) / 3f
            // Top, right, bottom, left; each copy has its "up" pointing away from the centre.
            listOf(0f to (0.dp to -cell), 90f to (cell to 0.dp), 180f to (0.dp to cell), 270f to (-cell to 0.dp)).forEach { (deg, off) ->
                Box(Modifier.offset(off.first, off.second).rotate(deg)) {
                    HoloCore(phase, level, size = cell)
                }
            }
        }
    }
}
