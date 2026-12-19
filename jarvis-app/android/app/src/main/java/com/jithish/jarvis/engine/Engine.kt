package com.jithish.jarvis.engine

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.jithish.jarvis.actions.PhoneActions
import com.jithish.jarvis.core.Brain
import com.jithish.jarvis.core.BrainResult
import com.jithish.jarvis.core.Jarvis
import com.jithish.jarvis.core.MemoryStore
import com.jithish.jarvis.core.Msg
import com.jithish.jarvis.core.OkHttpTransport
import com.jithish.jarvis.core.Persona
import com.jithish.jarvis.core.PrivacyFilter
import com.jithish.jarvis.core.QuickCommands
import com.jithish.jarvis.core.SenseEvent
import com.jithish.jarvis.core.Turn
import com.jithish.jarvis.offline.OfflineBrainManager
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import com.jithish.jarvis.core.SentenceChunker
import com.jithish.jarvis.core.Speakable
import com.jithish.jarvis.core.Tools
import com.jithish.jarvis.data.SecureStore
import com.jithish.jarvis.data.SettingsRepo
import com.jithish.jarvis.services.JarvisAccessibility
import com.jithish.jarvis.ui.MainActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class Phase { Idle, Listening, Thinking, Speaking }

data class ChatLine(val id: Long, val fromUser: Boolean, val text: String, val note: String? = null)

data class Confirm(val title: String, val detail: String, val yesLabel: String, val answer: CompletableDeferred<Boolean>)

/** One-off things the screen should do: open the camera, scroll the conversation. */
sealed class UiEvent {
    data class OpenVision(val question: String, val auto: Boolean) : UiEvent()
    data class Scroll(val down: Boolean) : UiEvent()
}

data class UiState(
    val phase: Phase = Phase.Idle,
    val heard: String = "",
    val reply: String = "",
    val status: String = "",
    val level: Float = 0f,
    val lines: List<ChatLine> = emptyList(),
    val confirm: Confirm? = null,
    val notice: String? = null,
    /** The last hand or eye command, shown briefly on screen. */
    val sense: String = "",
)

/**
 * The heart of the app: listens, thinks, speaks and acts. Used by the screen, the wake-word
 * service and the quick settings tile alike, so there is one JARVIS whichever way you call it.
 */
class Engine(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store = SecureStore(context)
    val settings = SettingsRepo(store)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    var memory: MemoryStore = MemoryStore.fromJson(store.get(MEMORY_KEY)); private set
    private val _memoryVersion = MutableStateFlow(0)
    val memoryVersion: StateFlow<Int> = _memoryVersion.asStateFlow()

    val brain = Brain(OkHttpTransport(), { settings.value.brain().routes() })
    private val actions = PhoneActions(context, this)
    val offline = OfflineBrainManager(context, settings)
    val sounds = Sounds(context)

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()
    private var textSink: ((String) -> Unit)? = null
    private val jarvis = Jarvis(
        brain = brain,
        tools = actions,
        memory = { memory },
        privacy = { PrivacyFilter(settings.value.privateWords) },
        offline = { offline },
        screenAccess = { JarvisAccessibility.instance != null },
        keepPrivateOnPhone = { settings.value.keepPrivateOnPhone },
        persona = { Persona(ownerName = settings.value.ownerName) },
        visionRoutes = { settings.value.brain().visionRoutes() },
    )

    private val listener = Listener(context)
    private val speaker = Speaker(context) { scope.launch { onSpeakingDone() } }
    private var history = mutableListOf<Msg>()
    private var turnJob: Job? = null
    private var lineId = 0L
    private var followUp = false

    /** True while JARVIS is using the microphone or speaking, so the wake word pauses. */
    val micBusy: Boolean get() = _state.value.phase != Phase.Idle || _state.value.confirm != null

    @Volatile var activityVisible = false

    // ---------- Listening ----------

    fun hasMicPermission() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun startListening() {
        if (!hasMicPermission()) { notice("I need microphone permission. Open Settings in JARVIS to allow it."); return }
        if (!listener.available) { notice("This phone has no speech recognizer. Install or update the Google app."); return }
        cancelTurn()
        speaker.stop()
        _state.update { it.copy(phase = Phase.Listening, heard = "", reply = "", status = "Listening", level = 0f, notice = null) }
        val s = settings.value
        listener.start(s.listenLanguage, s.preferOnDeviceListening, object : Listener.Callback {
            override fun onLevel(level: Float) { _state.update { it.copy(level = level) } }
            override fun onPartial(text: String) { _state.update { it.copy(heard = text) } }
            override fun onFinal(text: String) {
                val sink = textSink
                textSink = null
                if (sink != null) { _state.update { it.copy(phase = Phase.Idle, status = "", level = 0f) }; sink(text) } else submit(text)
            }
            override fun onError(message: String, code: Int) {
                textSink = null
                _state.update { it.copy(phase = Phase.Idle, status = message, level = 0f) }
            }
        })
    }

    /** Listens once and hands the words to [onText] instead of answering them (used by the camera screen). */
    fun listenForText(onText: (String) -> Unit) {
        startListening()
        if (_state.value.phase == Phase.Listening) textSink = onText
    }

    // ---------- Hands and eyes ----------

    fun onSense(event: SenseEvent) {
        scope.launch {
            sounds.play(Sounds.Cue.Gesture)
            val label = when (event) {
                SenseEvent.Yes -> "Thumbs up"; SenseEvent.No -> "Thumbs down"; SenseEvent.Stop -> "Stop"
                SenseEvent.Talk -> "Listening"; SenseEvent.Look -> "Opening the camera"
                SenseEvent.ScrollUp -> "Scrolling up"; SenseEvent.ScrollDown -> "Scrolling down"
            }
            _state.update { it.copy(sense = label) }
            val confirm = _state.value.confirm
            when (event) {
                // A thumb only answers a question that's on screen right now.
                SenseEvent.Yes -> if (confirm != null) answerConfirm(true)
                SenseEvent.No -> if (confirm != null) answerConfirm(false)
                SenseEvent.Stop -> if (confirm != null) answerConfirm(false) else stopAll()
                SenseEvent.Talk -> if (_state.value.phase == Phase.Idle && confirm == null) startListening()
                SenseEvent.Look -> if (confirm == null) _events.tryEmit(UiEvent.OpenVision("", false))
                SenseEvent.ScrollUp -> _events.tryEmit(UiEvent.Scroll(false))
                SenseEvent.ScrollDown -> _events.tryEmit(UiEvent.Scroll(true))
            }
            delay(1400)
            _state.update { if (it.sense == label) it.copy(sense = "") else it }
        }
    }

    /** Called by the wake-word service when it hears "Hey Jarvis". */
    fun onWake() {
        if (micBusy) return
        chime()
        // Show JARVIS over other apps when Android allows it; otherwise it answers by voice only.
        if (!activityVisible && Settings.canDrawOverlays(context)) {
            runCatching {
                context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
        }
        scope.launch { delay(150); startListening() }
    }

    fun stopAll() {
        textSink = null
        offline.stop()
        listener.stop()
        speaker.stop()
        cancelTurn()
        _state.value.confirm?.answer?.complete(false)
        _state.update { it.copy(phase = Phase.Idle, status = "", level = 0f, confirm = null) }
    }

    fun toggleListenLanguage() = settings.update { it.copy(listenLanguage = if (it.listenLanguage == "ta-IN") "en-IN" else "ta-IN") }

    // ---------- Thinking ----------

    fun submit(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        listener.stop()
        cancelTurn()
        speaker.stop()
        if (QuickCommands.parse(clean) is QuickCommands.Quick.Look) {
            _state.update { it.copy(phase = Phase.Idle, heard = clean, reply = "", status = "", level = 0f) }
            _events.tryEmit(UiEvent.OpenVision(clean, true))
            return
        }
        runTurn(clean) { onText, onStatus -> jarvis.handle(clean, history.toList(), onText, onStatus) }
    }

    /** Answers a question about a camera photo (a data: URI). */
    fun see(question: String, imageDataUri: String) {
        listener.stop(); cancelTurn(); speaker.stop()
        val q = question.ifBlank { "What do you see?" }
        runTurn(q) { onText, onStatus -> jarvis.see(q, imageDataUri, onText, onStatus) }
    }

    private fun runTurn(clean: String, work: suspend (onText: (String) -> Unit, onStatus: (String) -> Unit) -> Turn) {
        addLine(true, clean)
        _state.update { it.copy(phase = Phase.Thinking, heard = clean, reply = "", status = "Thinking", level = 0f, notice = null) }
        val s = settings.value
        speaker.configure(s.speechRate, s.voiceEn, s.voiceTa, s.speechPitch)
        sounds.enabled = s.sounds
        turnJob = scope.launch {
            val chunker = SentenceChunker()
            val live = StringBuilder()
            var spokeAny = false
            val turn = withContext(Dispatchers.Default) {
                work(
                    { piece ->
                        synchronized(live) { live.append(piece) }
                        _state.update { st -> st.copy(reply = synchronized(live) { live.toString() }, phase = if (st.phase == Phase.Thinking) Phase.Speaking else st.phase) }
                        if (s.speakReplies) chunker.push(piece).forEach { if (speaker.speak(Speakable.of(it))) spokeAny = true }
                    },
                    { status -> _state.update { it.copy(status = status) } },
                )
            }
            if (s.speakReplies) chunker.flush()?.let { if (speaker.speak(Speakable.of(it))) spokeAny = true }
            history += turn.newMessages
            if (history.size > 40) history = history.takeLast(40).toMutableList()
            addLine(false, turn.reply, if (turn.source == "phone") "on your phone" else turn.source)
            _state.update { it.copy(reply = turn.reply, status = "") }
            if (turn.lastTool == Tools.TRANSLATE_SCREEN) JarvisAccessibility.instance?.showBubble(turn.reply)
            if (turn.failed) sounds.play(Sounds.Cue.Error)
            followUp = s.followUpListening && turn.reply.trimEnd().endsWith("?") && !turn.failed
            turnJob = null
            if (!spokeAny || !speaker.isSpeaking) onSpeakingDone()
        }
    }

    private fun onSpeakingDone() {
        if (_state.value.phase == Phase.Listening || _state.value.confirm != null) return
        if (turnJob?.isActive == true) return
        _state.update { it.copy(phase = Phase.Idle, level = 0f) }
        if (followUp) { followUp = false; startListening() }
    }

    private fun cancelTurn() {
        turnJob?.cancel(); turnJob = null
        followUp = false
    }

    /** A quick check that a key works, for the Settings screen. */
    suspend fun testBrain(): String {
        brain.resetRests()
        val r = brain.complete(listOf(Msg.system("Reply with one short friendly sentence."), Msg.user("Say hello to me.")), emptyList(), {})
        return when (r) {
            is BrainResult.Ok -> "Working: ${r.route.label} said \"${r.text.take(80)}\""
            is BrainResult.AllBusy -> "Not working yet: " + r.reasons.joinToString("; ")
            BrainResult.NoKeys -> "Add a key first."
        }
    }

    // ---------- Confirmations ----------

    /**
     * Asks the owner before a call, message or risky tap: shows a card, says the question,
     * and accepts a spoken yes or no as well as the buttons. No answer in 20 seconds means no.
     */
    suspend fun confirm(title: String, detail: String, yesLabel: String): Boolean = withContext(Dispatchers.Main) {
        val answer = CompletableDeferred<Boolean>()
        _state.update { it.copy(confirm = Confirm(title, detail, yesLabel, answer), status = "Waiting for your yes") }
        speaker.stop()
        if (settings.value.speakReplies) speaker.speak(Speakable.of(title))
        // Listen for a spoken answer once the question has been said.
        launch {
            var waited = 0
            while (speaker.isSpeaking && waited < 4000) { delay(100); waited += 100 }
            if (!answer.isCompleted && hasMicPermission()) listenForYesNo(answer)
        }
        val result = withTimeoutOrNull(20_000) { answer.await() } ?: false
        listener.stop()
        _state.update { it.copy(confirm = null, status = if (result) "Okay" else "Cancelled", phase = Phase.Thinking) }
        result
    }

    fun answerConfirm(yes: Boolean) {
        val c = _state.value.confirm ?: return
        if (c.answer.complete(yes)) sounds.play(if (yes) Sounds.Cue.Yes else Sounds.Cue.No)
    }

    private fun listenForYesNo(answer: CompletableDeferred<Boolean>) {
        val s = settings.value
        listener.start(s.listenLanguage, s.preferOnDeviceListening, object : Listener.Callback {
            override fun onFinal(text: String) {
                when (YesNo.parse(text)) {
                    true -> answerConfirm(true)
                    false -> answerConfirm(false)
                    null -> if (!answer.isCompleted) _state.update { it.copy(status = "Tap Yes or No") }
                }
            }
            override fun onError(message: String, code: Int) {
                if (!answer.isCompleted) _state.update { it.copy(status = "Tap Yes or No") }
            }
        }, shortAnswer = true)
    }

    // ---------- Memory ----------

    fun remember(fact: String): Boolean {
        val saved = memory.add(fact) != null
        saveMemory(); return saved
    }

    fun forget(words: String): Int = memory.forget(words).also { saveMemory() }

    fun forgetFact(id: Long) { memory.remove(id); saveMemory() }

    fun forgetEverything() { memory.clear(); history.clear(); saveMemory() }

    private fun saveMemory() {
        store.put(MEMORY_KEY, memory.toJson())
        _memoryVersion.value++
    }

    // ---------- Helpers ----------

    fun clearConversation() {
        history.clear()
        _state.update { it.copy(lines = emptyList(), reply = "", heard = "") }
    }

    fun clearReply() = _state.update { it.copy(reply = "", heard = "") }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    fun notice(text: String) = _state.update { it.copy(notice = text) }

    fun voices() = speaker.voices()

    fun previewVoice(text: String) {
        val s = settings.value
        speaker.configure(s.speechRate, s.voiceEn, s.voiceTa, s.speechPitch)
        speaker.stop(); speaker.speak(text)
    }

    private fun addLine(fromUser: Boolean, text: String, note: String? = null) {
        _state.update { st -> st.copy(lines = (st.lines + ChatLine(++lineId, fromUser, text, note)).takeLast(120)) }
    }

    private fun chime() {
        sounds.enabled = settings.value.sounds
        sounds.play(Sounds.Cue.Wake)
    }

    companion object { private const val MEMORY_KEY = "memory_v1" }
}

/** Understands a spoken yes or no, in English or Tamil. */
object YesNo {
    private val yes = listOf("yes", "yeah", "yep", "yup", "ok", "okay", "sure", "do it", "go ahead", "call", "send", "confirm",
        "ஆமா", "ஆம்", "சரி", "செய்", "aama", "seri", "sari")
    private val no = listOf("no", "nope", "don't", "do not", "cancel", "stop", "wait", "not now", "வேண்டாம்", "இல்லை", "venam", "vendam", "illa")

    fun parse(text: String): Boolean? {
        val t = " " + text.lowercase().replace(Regex("""[^\p{L}\p{M}\p{N} ']"""), " ") + " "
        val saysNo = no.any { t.contains(" $it ") || (it.any { c -> c in '\u0B80'..'\u0BFF' } && t.contains(it)) }
        if (saysNo) return false
        val saysYes = yes.any { t.contains(" $it ") || (it.any { c -> c in '\u0B80'..'\u0BFF' } && t.contains(it)) }
        return if (saysYes) true else null
    }
}
