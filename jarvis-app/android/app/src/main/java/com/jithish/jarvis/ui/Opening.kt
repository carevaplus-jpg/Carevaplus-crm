package com.jithish.jarvis.ui

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent

/**
 * 4.1.0: the very first picture after JARVIS is opened comes in layers, one a frame: words, light, buttons, floor, core, character.
 * The graphics chip has to learn every kind of drawing the first time it sees it, and the whole app waits for a picture. All of them
 * in one picture held a slow phone up for eight seconds, long enough for Android to close the app; one at a time, a touch gets in
 * between. On an ordinary phone it's over in a tenth of a second.
 */
internal object Opening {
    const val LIGHT = 1; const val BUTTONS = 2; const val FLOOR = 3; const val CORE = 4; const val PERSON = 5
    var layer by mutableIntStateOf(0); private set
    private var under = false
    /** Not watched, so nothing is laid out again when it changes. */
    var over = false; private set

    /** Asked for by the home page when it's put up. It happens once for as long as the app is alive. */
    suspend fun come() {
        if (under || over) return
        under = true
        try { val from = System.nanoTime(); while (layer < PERSON) { withFrameNanos { }; layer++ }; over = true; Log.i("JarvisStart", "home put up in ${(System.nanoTime() - from) / 1_000_000} ms") } finally { under = false }
    }
}

/** Drawn from this layer of the first picture on; laid out, and there for a touch, all the while. */
internal fun Modifier.from(layer: Int): Modifier = if (Opening.over) this else drawWithContent { if (Opening.layer >= layer) drawContent() }
