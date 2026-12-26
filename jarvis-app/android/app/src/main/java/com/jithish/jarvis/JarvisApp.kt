package com.jithish.jarvis

import android.app.Application
import com.jithish.jarvis.engine.Engine

class JarvisApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val t = android.os.SystemClock.elapsedRealtime()
        engine = Engine(this)
        // 3.6.0: big jobs that were under way go on, whatever it was that woke JARVIS.
        kotlin.concurrent.thread { runCatching { engine.missions }; runCatching { engine.desk } }
        android.util.Log.i("JarvisStart", "process ${t - android.os.Process.getStartElapsedRealtime()} ms, engine ${android.os.SystemClock.elapsedRealtime() - t} ms")
    }

    companion object {
        /** One JARVIS for the whole app: screen, wake word and tile share it. */
        lateinit var engine: Engine
            private set
    }
}
