package com.jithish.jarvis.engine

import android.content.Context
import com.jithish.jarvis.core.Interpret
import com.jithish.jarvis.core.Interpreter
import com.jithish.jarvis.core.Passed
import com.jithish.jarvis.core.Tongue
import com.jithish.jarvis.core.TurnTaking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** How the interpreter's page looks right now. [near] is the owner's side, at the bottom. */
data class InterpretFace(
    val on: Boolean = false, val near: Tongue = Tongue.TAMIL, val handsFree: Boolean = true, val lines: List<Passed> = emptyList(),
    /** Whose turn it is, while the microphone is open. */
    val listening: Tongue? = null, val partial: String = "", val level: Float = 0f, val working: Tongue? = null, val speaking: Tongue? = null, val note: String = "",
)

/**
 * 3.2.0: two people, two languages, one phone. It hears one, says it in the other's language, and then
 * listens to the other. Nothing of the talk is kept: it's gone when the page closes.
 */
class InterpretRoom(context: Context, private val scope: CoroutineScope, private val engine: Engine, private val core: Interpreter) {
    private val _face = MutableStateFlow(InterpretFace())
    val face: StateFlow<InterpretFace> = _face.asStateFlow()
    private val ear = Listener(context)
    private var turn = TurnTaking(Tongue.TAMIL)
    private var job: Job? = null

    fun open() { if (_face.value.on) return; engine.stopAll(); _face.update { InterpretFace(on = true, near = it.near, handsFree = it.handsFree) }; android.util.Log.i(TAG, "open") }
    fun close() { if (!_face.value.on) return; job?.cancel(); ear.stop(); engine.quiet(); _face.update { InterpretFace(near = it.near, handsFree = it.handsFree) }; android.util.Log.i(TAG, "closed") }
    fun swap() = _face.update { it.copy(near = it.near.other) }
    fun handsFree(on: Boolean) { _face.update { it.copy(handsFree = on) }; turn = turn.copy(handsFree = on) }

    /** One tap starts that side's turn; a tap while it's listening ends it. */
    fun tap(side: Tongue) {
        val f = _face.value
        job?.cancel(); ear.stop(); engine.quiet()
        if (f.listening == side) { _face.update { it.copy(listening = null, partial = "", level = 0f) }; return }
        turn = TurnTaking(side, 0, f.handsFree); listen()
    }

    private fun listen() {
        val side = turn.side
        if (!engine.hasMicPermission()) { _face.update { it.copy(note = "I need the microphone for this. Allow it in Check-up.") }; return }
        job = scope.launch {
            // The wake word lets go of the microphone as soon as this page is open.
            var t = 0; while (engine.wakeMicOpen && t < 700) { delay(40); t += 40 }
            _face.update { it.copy(listening = side, partial = "", level = 0f, working = null, speaking = null, note = "") }
            ear.quickTurns = true
            ear.start(side.tag, engine.settings.value.preferOnDeviceListening, object : Listener.Callback {
                override fun onLevel(level: Float) { _face.update { it.copy(level = level) } }
                override fun onPartial(text: String) { _face.update { it.copy(partial = text) } }
                override fun onFinal(text: String) = heard(text, side)
                override fun onError(message: String, code: Int) {
                    val quiet = code == android.speech.SpeechRecognizer.ERROR_NO_MATCH || code == android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    val next = if (quiet) turn.silent() else null
                    if (next != null) { turn = next; listen() } else _face.update { it.copy(listening = null, partial = "", level = 0f, note = if (quiet) "" else message) }
                }
            })
        }
    }

    fun heard(text: String, side: Tongue) {
        if (Interpret.ended(text)) { engine.show(UiEvent.Home); return }
        job?.cancel()
        job = scope.launch {
            _face.update { it.copy(listening = null, partial = text, level = 0f, working = side, note = "") }
            val p = core.pass(text, side)
            _face.update { it.copy(lines = (it.lines + p).takeLast(40), working = null, partial = "", note = p.problem) }
            android.util.Log.i(TAG, if (p.out.isBlank()) "no translation: ${p.problem}" else "passed ${side.label} on")
            if (p.out.isBlank()) return@launch
            say(p)
            turn = TurnTaking(side, 0, _face.value.handsFree).passed()
            if (turn.handsFree && _face.value.on) listen()
        }
    }

    fun again(p: Passed) { job?.cancel(); ear.stop(); engine.quiet(); job = scope.launch { _face.update { it.copy(listening = null) }; say(p) } }

    private suspend fun say(p: Passed) {
        _face.update { it.copy(speaking = p.from.other) }
        val spoke = engine.sayOut(p.out)
        if (!spoke && p.from.other == Tongue.TAMIL) _face.update { it.copy(note = "This phone has no Tamil voice yet, so I only show it.") }
        delay(150); var t = 0; while (engine.talking && t < 45_000) { delay(80); t += 80 }
        _face.update { it.copy(speaking = null) }
        delay(250) // so the microphone doesn't catch the end of it
    }

    private companion object { const val TAG = "JarvisInterpret" }
}
