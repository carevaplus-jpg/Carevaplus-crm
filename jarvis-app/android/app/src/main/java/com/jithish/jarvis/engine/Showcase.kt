package com.jithish.jarvis.engine

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import com.jithish.jarvis.core.ShowSpot
import com.jithish.jarvis.core.Showing
import com.jithish.jarvis.core.ToolCall
import com.jithish.jarvis.core.Tools
import com.jithish.jarvis.services.JarvisAccessibility
import com.jithish.jarvis.services.LivePanel
import com.jithish.jarvis.services.Stage
import com.jithish.jarvis.services.attend
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 3.4.0: the light, the arrow and the panel for everything JARVIS does on the phone, not only for the jobs it works
 * by hand. A shortcut (opening an app, a switch, an alarm) isn't held up for it: the show runs beside the work.
 * With Screen access off, the light and the arrow still come up from the "Display over other apps" permission.
 */
class Showcase(private val context: Context, private val e: Engine, private val scope: CoroutineScope) {
    private val spare by lazy { Stage(context, over = true) }
    private var seat = 0; private var open = 0
    /** The light is up for a shortcut. */
    @Volatile var on = false; private set
    private var used: Stage? = null

    private fun stage(): Stage? = JarvisAccessibility.instance?.stage ?: if (Settings.canDrawOverlays(context)) spare else null
    private fun awake() = context.getSystemService(PowerManager::class.java).isInteractive && !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private fun may() = e.settings.value.workLight && !e.liveRunning && !e.learner.repeating && awake()

    /** Shows [c] while [work] does it, and how it went. */
    suspend fun around(c: ToolCall, work: suspend () -> String): String {
        val s = Showing.of(c)?.takeIf { may() } ?: return work()
        val n = begin(s.doing)
        // A press has its own place to go to; the rest has none until its page is there.
        if (c.name != Tools.SCREEN_ACTION) scope.launch(Dispatchers.Main) { point(s.at) }
        var end = ""
        try { return work().also { end = Showing.end(s, it) } } finally { finish(n, end) }
    }

    /** From the owner's last word until the brain has made up its mind. */
    fun thinking(): Int = if (may() && !e.activityVisible && !e.voiceScreenVisible) begin("Thinking") else -1

    private fun begin(words: String): Int {
        val st = stage() ?: return -1
        used?.takeIf { it !== st }?.work(false); used = st; on = true
        val n: Int; synchronized(this) { n = ++seat; open++ }
        e.firstMove("shown")
        st.work(true); st.say(words, busy = true)
        JarvisAccessibility.instance?.let { eyes ->
            scope.launch(Dispatchers.Main) { eyes.attend(working = true) }
            if (!e.liveSessionOn && !e.activityVisible) eyes.panel.show(words, false, listOf(LivePanel.Button("Stop", false, stop = true) { e.stopAll(); down() }))
        }
        return n
    }

    private suspend fun point(at: ShowSpot) {
        val m = context.resources.displayMetrics; val (x, y) = when (at) { ShowSpot.MIDDLE -> 0.5f to 0.46f; ShowSpot.TOP -> 0.66f to 0.24f; ShowSpot.LOW -> 0.56f to 0.78f }
        used?.glide(m.widthPixels * x, m.heightPixels * y, travel = com.jithish.jarvis.core.Pace.of(e.settings.value.pace).travel)
    }

    fun finish(n: Int, end: String = "") {
        if (n < 0) return
        val last: Int; synchronized(this) { open = maxOf(0, open - 1); last = seat }
        if (end.isNotEmpty() && !e.liveRunning) { used?.say(end); used?.press(); JarvisAccessibility.instance?.let { if (!e.liveSessionOn && !e.activityVisible) it.panel.say(end) } }
        // It stays until the owner has seen, and heard, how it went; the next step takes it over without a blink.
        scope.launch(Dispatchers.Main) { delay(if (end.isEmpty() && last == n) 250 else HOLD); if (end.isNotEmpty() || last != n) e.whileTalking(); if (synchronized(this@Showcase) { open == 0 && seat == last }) down() }
    }

    private fun down() {
        if (!on) return
        on = false; synchronized(this) { open = 0 }
        if (e.liveRunning || e.learner.repeating) return
        used?.work(false)
        JarvisAccessibility.instance?.let { eyes -> if (!e.liveSessionOn) eyes.hideLiveBar(); scope.launch(Dispatchers.Main) { if (!e.liveRunning && !eyes.stage.written) eyes.attend(working = false) } }
    }

    companion object { /** How long what was done stays in view, at the least. */ const val HOLD = 2_400L }

    /** A job by hand takes the light over. */
    fun handOver() { on = false; synchronized(this) { open = 0; seat++ }; used?.takeIf { it !== JarvisAccessibility.instance?.stage }?.work(false) }
}
