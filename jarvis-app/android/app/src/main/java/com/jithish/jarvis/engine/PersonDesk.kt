package com.jithish.jarvis.engine

import android.content.Context
import android.media.AudioManager
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.jithish.jarvis.persona.Actor
import com.jithish.jarvis.persona.Doing
import com.jithish.jarvis.persona.Feeling
import com.jithish.jarvis.persona.Looks
import com.jithish.jarvis.persona.PersonAsk
import com.jithish.jarvis.persona.Spot
import com.jithish.jarvis.persona.TvPerson
import com.jithish.jarvis.services.FloatingPerson
import com.jithish.jarvis.services.JarvisAccessibility

/**
 * 4.0.0: JARVIS's character on the phone. One actor plays on the home screen and over other apps, whichever is
 * in front; this tells it what JARVIS is doing, what was said, and what goes on with the phone.
 */
class PersonDesk(private val e: Engine, private val context: Context) {
    val actor = Actor(Looks.of(e.settings.value.personWho), e.lips)
    /** Why it can't be drawn on this phone; then the orb stands in for it. */ @Volatile var trouble = ""; private set
    private val audio = context.getSystemService(AudioManager::class.java); private val power = context.getSystemService(PowerManager::class.java); private val battery = context.getSystemService(BatteryManager::class.java)
    private var phase = Phase.Idle; private var looked = 0L; private var charging: Boolean? = null; private var warned = false; private var playing = 0L; private var danced = false

    fun failed(why: String) { trouble = why.ifBlank { "it can't be drawn" }; Log.w("JarvisPerson", "the orb stands in: $trouble") }
    /** Whether it should stand over other apps, by the owner's choice. */
    val wanted get() = e.settings.value.personOn && trouble.isEmpty()

    /** What JARVIS is doing right now, for the acting. Called often while something goes on, and once a second or so at rest. */
    fun tell(st: UiState, working: Boolean, cursor: FloatArray?) {
        actor.now(when (st.phase) { Phase.Listening -> Doing.Listening; Phase.Thinking -> if (working) Doing.Working else Doing.Thinking; Phase.Speaking -> Doing.Speaking; else -> if (working) Doing.Working else Doing.Calm })
        actor.ear = if (st.phase == Phase.Listening) st.level else 0f
        if (st.phase == Phase.Thinking && phase != Phase.Thinking && st.heard.isNotBlank()) actor.heard(st.heard)
        phase = st.phase; if (FloatingPerson.isShown) FloatingPerson.look(cursor)
        val now = SystemClock.elapsedRealtime(); if (now - looked > 3_000) { looked = now; around(now) }
    }

    /** Small things it notices: music, the hour, the charger, an empty battery. */
    private fun around(now: Long) {
        val hour = java.time.LocalTime.now().hour; val music = e.settings.value.personMoves && phase == Phase.Idle && !e.saying && audio.isMusicActive && audio.mode == AudioManager.MODE_NORMAL
        if (!music) { playing = 0; danced = false } else if (playing == 0L) playing = now
        // It dances to what has just begun, and then lets you watch or work in peace.
        val dance = music && now - playing in 1_500..16_000 && !danced; if (music && now - playing > 16_000) danced = true
        actor.on { rig.night = hour >= 23 || hour < 6; rig.music = dance }
        val plug = battery.isCharging; val pct = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (charging == false && plug) actor.on { rig.feel(Feeling.Happy, 2.6f); rig.play("thumb", 1.8f) }; charging = plug
        if (pct in 1..12 && !plug && !warned) { warned = true; actor.on { rig.feel(Feeling.Worried, 4f) } } else if (pct > 20 || plug) warned = false
        FloatingPerson.frugal(power.isPowerSaveMode || pct in 1..15 && !plug)
    }

    val floating = object : FloatingPerson.Acts {
        override fun tap() = e.wakeByHand(proof = true)
        override fun twice() = e.whatsThis()
        override fun away() = e.orbAway()
        override fun moved(s: Spot) = e.settings.update { it.copy(personX = s.x, personY = s.y, personSize = s.size) }
        override fun trouble(why: String) { failed(why); FloatingPerson.hide() }
    }
    val spot get() = e.settings.value.let { Spot(it.personX, it.personY, it.personSize) }
    private fun ratio() = context.resources.displayMetrics.let { it.widthPixels.toFloat() / it.heightPixels }

    fun put(s: Spot) { val k = s.kept(ratio()); e.settings.update { it.copy(personX = k.x, personY = k.y, personSize = k.size) }; FloatingPerson.go(context, k) }
    fun wear(id: String) { e.settings.update { it.copy(personWho = id) }; e.wall.person { it.copy(who = id) }; actor.wear(Looks.of(id)) }

    /** Heeds [a] and gives JARVIS's answer. */
    fun heed(a: PersonAsk): String {
        if (a.tv) return e.wall.heed(a)
        val s = e.settings.value
        return when (a) {
            is PersonAsk.Show -> { e.settings.update { it.copy(personOn = a.on) }; if (a.on) { e.orbBack(); if (!FloatingPerson.allowed(context)) "I'm here in the app. To stand over your other apps, I need Display over other apps: it's on my character page." else "Here I am." } else "I'll step out. Say show yourself when you want me back." }
            is PersonAsk.Go -> { put(spot.at(a.across, a.down, ratio())); if (!s.personOn) "I'll stand there once you have me show myself." else "Right here." }
            is PersonAsk.Size -> { put(spot.copy(size = spot.size * if (a.bigger) 1.3f else 0.77f)); if (a.bigger) "Bigger it is." else "Smaller it is." }
            is PersonAsk.Be -> { wear(a.who); "Nice to meet you like this." }
            is PersonAsk.Do -> { actor.on { rig.play(a.what, if (a.what == "dance") 7f else 2.2f); if (a.what in setOf("dance", "cheer", "clap")) rig.feel(Feeling.Happy, 0.4f) }; if (a.what == "dance") "Watch this." else "" }
        }
    }
}
