package com.jithish.jarvis.ui

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.PowerManager
import android.view.Display
import android.view.WindowManager

/** 4.1.0: many phones show an app at 60 pictures a second until it asks for more. JARVIS asks for the most this screen can do, unless the phone is saving battery. */
object Smooth {
    fun ask(c: Context, p: WindowManager.LayoutParams) {
        runCatching {
            if (c.getSystemService(PowerManager::class.java).isPowerSaveMode) { p.preferredDisplayModeId = 0; return }
            val d = c.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return; val now = d.mode
            val best = d.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.maxByOrNull { it.refreshRate } ?: return
            if (best.refreshRate > 61f) p.preferredDisplayModeId = best.modeId
        }
    }
}
