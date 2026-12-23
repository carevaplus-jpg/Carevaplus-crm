package com.jithish.jarvis.ui

import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.jithish.jarvis.JarvisApp
import com.jithish.jarvis.engine.Engine
import com.jithish.jarvis.services.WakeScreen

/**
 * 0.4.0: the full-screen voice mode that lights the screen when you say "Hey Jarvis", even
 * when the phone is locked. Anything that needs the phone unlocked (opening apps, reading
 * messages) still asks you to unlock first.
 */
class VoiceActivity : ComponentActivity() {
    private val engine: Engine get() = JarvisApp.engine

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge(androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent {
            JarvisTheme {
                if (engine.settings.value.homeLook == "voice") VoiceLockScreen(engine, onClose = { close() }, onOpenApp = { openApp() })
                else if (engine.settings.value.homeLook == "glass") GlassVoiceScreen(engine, onClose = { close() }, onOpenApp = { openApp() })
                else VoiceScreen(engine, onClose = { close() }, onOpenApp = { openApp() })
            }
        }
    }

    override fun onStart() {
        super.onStart()
        current = this
        engine.voiceScreenVisible = true
        WakeScreen.cancel(this)
    }

    override fun onStop() {
        if (current === this) current = null
        engine.voiceScreenVisible = false
        super.onStop()
        // Leaving the voice mode (home button, screen off) ends it, so it never lingers over the lock screen.
        if (!isChangingConfigurations) finish()
    }

    private fun close() {
        engine.stopAll()
        finish()
    }

    /** Opens the full app, asking the phone to unlock first when it's locked. */
    private fun openApp() {
        val open = { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish() }
        val km = getSystemService(KeyguardManager::class.java)
        if (km.isKeyguardLocked) {
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() { open() }
            })
        } else open()
    }

    companion object {
        /** 0.7.0: lets screen sense step the voice mode aside before it looks at the screen underneath. */
        @Volatile var current: VoiceActivity? = null
    }
}
