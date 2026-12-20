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
import com.jithish.jarvis.core.Butler
import com.jithish.jarvis.core.Briefing
import com.jithish.jarvis.core.HeadsUp
import com.jithish.jarvis.core.Watchman
import com.jithish.jarvis.core.Lookout
import com.jithish.jarvis.core.Proactive
import com.jithish.jarvis.core.Lang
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
import com.jithish.jarvis.ui.VoiceActivity
import com.jithish.jarvis.services.WakeScreen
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

/** What the wake word is doing right now, so the owner can see whether it hears them. */
data class WakeDebug(
    val running: Boolean = false,
    val micOpen: Boolean = false,
    /** Microphone loudness, 0 to 1. */
    val level: Float = 0f,
    /** The newest "Hey Jarvis" match score and the recent best. */
    val score: Float = 0f,
    val peak: Float = 0f,
    val threshold: Float = 0.5f,
    /** How long the microphone has given pure silence (another app may be holding it). */
    val silentMs: Long = 0,
    val heardAt: Long = 0,
    val problem: String = "",
    /** 0.6.0: which microphone input is open, whether Android is muting it, and how many other apps record. */
    val input: String = "",
    val mutedByAndroid: Boolean = false,
    val otherRecorders: Int = 0,
)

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
    val sensors = Sensors(context)
    private val _telemetry = MutableStateFlow(Telemetry())
    val telemetry: StateFlow<Telemetry> = _telemetry.asStateFlow()
    private val watchman = Watchman { settings.value.addressAs }
    private val lookout = Lookout { settings.value.addressAs }
    /** 0.6.0: keeps JARVIS up to date. */
    val updater = Updater(context)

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
        persona = { settings.value.let { Persona(ownerName = it.ownerName, butler = it.persona != "friend", address = it.addressAs.ifBlank { "sir" }) } },
        visionRoutes = { settings.value.brain().visionRoutes() },
    )

    private val listener = Listener(context)
    /** 0.4.0: JARVIS's neural voices, downloaded on request. */
    val voicePacks = VoiceManager(context, settings)
    private val speaker = Speaker(context, { scope.launch { onSpeakingDone() } }, { voicePacks.choice() }, { voicePacks.setSpeed(it) })
    private val _voiceLevel = MutableStateFlow(0f)
    /** How loud JARVIS's voice is right now (0 to 1), so the HUD moves with the real sound. */
    val voiceLevel: StateFlow<Float> = _voiceLevel.asStateFlow()
    private var history = mutableListOf<Msg>()
    private var turnJob: Job? = null
    private var lineId = 0L
    private var followUp = false

    /** True while JARVIS is using the microphone or speaking, so the wake word pauses. */
    val micBusy: Boolean get() = _state.value.phase != Phase.Idle || _state.value.confirm != null

    /**
     * When the wake word should stop listening: while JARVIS listens itself or waits for a yes,
     * and while it talks unless "interrupt by saying Hey Jarvis" is on.
     */
    val wakePaused: Boolean get() {
        val st = _state.value
        if (st.phase == Phase.Listening || st.confirm != null || ackSpeaking) return true
        return st.phase != Phase.Idle && !settings.value.bargeIn
    }

    /** JARVIS is thinking or talking (the wake word then needs a surer match). */
    val busyTalking: Boolean get() = _state.value.phase == Phase.Thinking || _state.value.phase == Phase.Speaking

    /** Set by the wake-word service while it holds the microphone. */
    @Volatile var wakeMicOpen = false

    /** 0.5.0: live view of the wake word for Settings › Test "Hey Jarvis". */
    val wakeDebug = MutableStateFlow(WakeDebug())
    @Volatile private var ackSpeaking = false
    private var quietListen = false

    @Volatile var activityVisible = false

    // ---------- Listening ----------

    fun hasMicPermission() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun startListening(quiet: Boolean = false) {
        if (!hasMicPermission()) { notice("I need microphone permission. Open Settings in JARVIS to allow it."); return }
        if (!listener.available) { notice("This phone has no speech recognizer. Install or update the Google app."); return }
        cancelTurn()
        speaker.stop()
        quietListen = quiet
        _state.update { it.copy(phase = Phase.Listening, heard = "", reply = if (quiet) it.reply else "", status = "Listening", level = 0f, notice = null) }
        // The wake word may still hold the microphone for a moment; it lets go as soon as it sees us listening.
        if (wakeMicOpen) scope.launch {
            var waited = 0
            while (wakeMicOpen && waited < 600) { delay(40); waited += 40 }
            if (_state.value.phase == Phase.Listening) beginRecognizer()
        } else beginRecognizer()
    }

    private fun beginRecognizer() {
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
                // If Android won't let JARVIS listen from behind another app, open the voice screen and try again.
                if (glowWake && !activityVisible && !voiceScreenVisible && code in listOf(
                        android.speech.SpeechRecognizer.ERROR_AUDIO, android.speech.SpeechRecognizer.ERROR_CLIENT,
                        android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, -1)) {
                    glowWake = false
                    showVoiceScreen()
                    scope.launch { delay(700); startListening() }
                    return
                }
                // A follow-up that hears nothing just goes quiet; no need to say so.
                val silent = quietListen && (code == android.speech.SpeechRecognizer.ERROR_NO_MATCH || code == android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                _state.update { it.copy(phase = Phase.Idle, status = if (silent) "" else message, level = 0f) }
            }
        })
    }

    /** What the talk button and the orb do: the morning briefing first if it's due, otherwise listen. */
    fun talk() {
        if (morningBriefingDue()) briefing(greet = true, listenAfter = true) else startListening()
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
        val st = _state.value
        if (st.phase == Phase.Listening || st.confirm != null || ackSpeaking) return
        if (st.phase != Phase.Idle) {
            if (!settings.value.bargeIn) return
            // Interrupted mid-answer: stop talking and listen.
            offline.stop(); speaker.stop(); cancelTurn()
            _state.update { it.copy(phase = Phase.Idle, status = "") }
        }
        // Light the screen and show the voice mode, even over the lock screen, when Android allows it;
        // otherwise JARVIS answers by voice alone.
        val s = settings.value
        if (!activityVisible && !voiceScreenVisible) {
            // 0.6.0: when the phone is unlocked, answer over whatever is on screen with the Siri-style glow.
            if (s.siriGlow && com.jithish.jarvis.services.SiriGlow.allowed(context) && !sensors.locked()) {
                glowWake = true; glowUntil = android.os.SystemClock.elapsedRealtime() + 2500
            }
            else showVoiceScreen()
        }
        when {
            morningBriefingDue() -> { chime(); briefing(greet = true, listenAfter = true) }
            s.wakeReply == "voice" && s.speakReplies -> acknowledgeThenListen()
            else -> { chime(); scope.launch { delay(150); startListening() } }
        }
    }

    /** Says "Yes, sir?" (or similar), then listens. */
    private fun acknowledgeThenListen() {
        val s = settings.value
        speaker.configure(s.speechRate, s.voiceEn, s.voiceTa, s.speechPitch, s.britishVoice)
        sounds.enabled = s.sounds
        sounds.play(Sounds.Cue.Wake)
        val line = Butler.wakeAck(s.addressAs, tamil = s.listenLanguage == "ta-IN")
        _state.update { it.copy(reply = line, heard = "", status = "") }
        ackSpeaking = true
        scope.launch {
            val spoke = speaker.speak(line)
            var waited = 0
            while (spoke && speaker.isSpeaking && waited < 2500) { delay(50); waited += 50 }
            ackSpeaking = false
            startListening()
        }
    }

    // ---------- Briefings and heads-ups ----------

    private fun morningBriefingDue(): Boolean {
        val s = settings.value
        if (!s.morningBriefing) return false
        val now = java.time.ZonedDateTime.now()
        if (now.hour !in 4..11) return false
        return store.get(BRIEF_KEY) != now.toLocalDate().toString()
    }

    /** Speaks a status briefing, made on the phone (no cloud needed). */
    fun briefing(greet: Boolean, listenAfter: Boolean = false) {
        store.put(BRIEF_KEY, java.time.LocalDate.now().toString())
        listener.stop(); cancelTurn(); speaker.stop()
        runTurn(if (greet) "Hey Jarvis" else "Status report", listenAfter = listenAfter) { onText, onStatus ->
            onStatus("Preparing your briefing")
            val text = briefingText(greet)
            onText(text)
            Turn(text, listOf(Msg.user("status report"), Msg.assistant(text)), "phone")
        }
    }

    suspend fun briefingText(greet: Boolean = true): String {
        val s = settings.value
        val data = sensors.briefingData(s.weatherPlace, greet)
        refreshTelemetry()
        return Briefing.compose(data, s.addressAs, tamil = s.listenLanguage == "ta-IN")
    }

    /** Keeps the HUD readouts fresh and gives heads-ups. Runs while the app's process is alive. */
    private fun watch() = scope.launch {
        var weatherAt = 0L
        while (true) {
            runCatching {
                val s = settings.value
                val snap = withContext(Dispatchers.IO) { sensors.snapshot() }
                _telemetry.value = snap
                if ((activityVisible || weatherAt == 0L) && System.currentTimeMillis() - weatherAt > 30 * 60_000) {
                    weatherAt = System.currentTimeMillis()
                    sensors.weather(s.weatherPlace)
                    _telemetry.value = sensors.snapshot()
                }
                if (s.headsUps && s.proactive > Proactive.OFF) {
                    snap.batteryPct?.let { watchman.battery(it, snap.charging) }?.let(::headsUp)
                    val events = withContext(Dispatchers.IO) { sensors.events().orEmpty() }
                    watchman.events(events, System.currentTimeMillis(), hideTitle = sensors.locked())?.let(::headsUp)
                    // 0.6.0: very proactive extras.
                    if (s.proactive >= Proactive.VERY) {
                        val now = java.time.ZonedDateTime.now()
                        lookout.eventSoon(events, System.currentTimeMillis(), hideTitle = sensors.locked())?.let(::headsUp)
                        lookout.rain(sensors.cached(), now)?.let(::headsUp)
                        lookout.bedtimeCharge(snap.batteryPct, snap.charging, now)?.let(::headsUp)
                    }
                }
            }
            // 0.6.0: look for a new JARVIS every few hours, and install it only while nothing is happening.
            runCatching {
                val last = store.get(UPDATE_KEY)?.toLongOrNull() ?: 0L
                if (settings.value.autoUpdate && _state.value.phase == Phase.Idle && System.currentTimeMillis() - last > Updater.EVERY_HOURS * 3600_000) {
                    store.put(UPDATE_KEY, System.currentTimeMillis().toString())
                    updater.check(auto = true)
                }
            }
            delay(if (activityVisible) 20_000 else 60_000)
        }
    }

    suspend fun refreshTelemetry(forceWeather: Boolean = false) {
        if (forceWeather) sensors.weather(settings.value.weatherPlace, force = true)
        _telemetry.value = withContext(Dispatchers.IO) { sensors.snapshot() }
    }

    /** Speaks up on its own, but only when it won't interrupt anything and the phone isn't on silent. */
    private fun headsUp(h: HeadsUp) {
        val s = settings.value
        val audio = context.getSystemService(AudioManager::class.java)
        val quietTime = audio.ringerMode != AudioManager.RINGER_MODE_NORMAL || audio.mode != AudioManager.MODE_NORMAL
        if (activityVisible) notice(h.text) else postHeadsUp(h.text)
        if (_state.value.phase == Phase.Idle && _state.value.confirm == null && !quietTime && s.speakReplies) {
            speaker.configure(s.speechRate, s.voiceEn, s.voiceTa, s.speechPitch, s.britishVoice)
            sounds.enabled = s.sounds
            sounds.play(Sounds.Cue.Gesture)
            speaker.speak(h.text)
        }
    }

    /**
     * 0.6.0: the first unlock of the morning gets the briefing, and the first unlock of the
     * evening a look at tomorrow. Spoken when the phone isn't on silent, otherwise shown as a note.
     */
    private fun onUnlock() {
        val s = settings.value
        if (s.proactive < Proactive.VERY || !s.headsUps) return
        val now = java.time.ZonedDateTime.now()
        val kind = Proactive.onUnlock(now, store.get(BRIEF_KEY), store.get(EVENING_KEY)) ?: return
        if (kind == "morning" && !s.morningBriefing) return
        val st = _state.value
        if (st.phase != Phase.Idle || st.confirm != null) return
        val audio = context.getSystemService(AudioManager::class.java)
        val quietTime = audio.ringerMode != AudioManager.RINGER_MODE_NORMAL || audio.mode != AudioManager.MODE_NORMAL || audio.isMusicActive
        scope.launch {
            delay(900)
            if (kind == "morning") {
                if (quietTime || !s.speakReplies) {
                    store.put(BRIEF_KEY, now.toLocalDate().toString())
                    postHeadsUp(briefingText(greet = true))
                } else briefing(greet = true)
            } else {
                store.put(EVENING_KEY, now.toLocalDate().toString())
                val tomorrow = withContext(Dispatchers.IO) { sensors.events(1).orEmpty() }
                val text = Proactive.eveningPreview(now, if (sensors.locked()) tomorrow.map { it.copy(title = "an event", location = "") } else tomorrow,
                    null, s.addressAs, tamil = s.listenLanguage == "ta-IN")
                headsUp(com.jithish.jarvis.core.HeadsUp("evening-${now.toLocalDate()}", text))
            }
        }
    }

    private fun postHeadsUp(text: String) = runCatching {
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        nm.createNotificationChannel(android.app.NotificationChannel("headsups", "Heads-ups", android.app.NotificationManager.IMPORTANCE_DEFAULT))
        val open = android.app.PendingIntent.getActivity(context, 7, Intent(context, MainActivity::class.java), android.app.PendingIntent.FLAG_IMMUTABLE)
        nm.notify(text.hashCode(), android.app.Notification.Builder(context, "headsups")
            .setSmallIcon(com.jithish.jarvis.R.drawable.ic_tile).setContentTitle("JARVIS").setContentText(text)
            .setContentIntent(open).setAutoCancel(true).build())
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

    private fun runTurn(clean: String, listenAfter: Boolean = false, work: suspend (onText: (String) -> Unit, onStatus: (String) -> Unit) -> Turn) {
        addLine(true, clean)
        _state.update { it.copy(phase = Phase.Thinking, heard = clean, reply = "", status = "Thinking", level = 0f, notice = null) }
        val s = settings.value
        speaker.configure(s.speechRate, s.voiceEn, s.voiceTa, s.speechPitch, s.britishVoice)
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
            // Conversation mode keeps listening after every answer, like talking to a person.
            // After a command that opens or changes something (an app, a call, the volume), it doesn't.
            val conversational = turn.lastTool == null || turn.lastTool in TALK_TOOLS
            followUp = s.followUpListening && !turn.failed &&
                (listenAfter || turn.reply.trimEnd().endsWith("?") || (s.conversationMode && conversational))
            turnJob = null
            if (!spokeAny || !speaker.isSpeaking) onSpeakingDone()
        }
    }

    private fun onSpeakingDone() {
        if (_state.value.phase == Phase.Listening || _state.value.confirm != null) return
        if (turnJob?.isActive == true) return
        _state.update { it.copy(phase = Phase.Idle, level = 0f) }
        if (followUp) { followUp = false; startListening(quiet = true) }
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

    /** Says a line with the voice chosen now, for the voice picker. */
    fun previewVoice(text: String) {
        val s = settings.value
        speaker.configure(s.speechRate, s.voiceEn, s.voiceTa, s.speechPitch, s.britishVoice)
        speaker.stop(); speaker.speak(text)
    }

    private fun addLine(fromUser: Boolean, text: String, note: String? = null) {
        _state.update { st -> st.copy(lines = (st.lines + ChatLine(++lineId, fromUser, text, note)).takeLast(120)) }
    }

    private fun chime() {
        sounds.enabled = settings.value.sounds
        sounds.play(Sounds.Cue.Wake)
    }

    /** True while the full-screen voice mode (VoiceActivity) is on screen. */
    @Volatile var voiceScreenVisible = false

    /**
     * Opens the voice mode from the background: straight away when JARVIS may draw over other apps
     * or its accessibility helper is on, else through a full-screen notification.
     */
    fun showVoiceScreen() {
        if (!settings.value.wakeScreen) {
            if (Settings.canDrawOverlays(context)) runCatching {
                context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
            return
        }
        val intent = Intent(context, VoiceActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val direct = Settings.canDrawOverlays(context) || JarvisAccessibility.instance != null
        if (direct && runCatching { context.startActivity(intent) }.isSuccess) return
        WakeScreen.post(context, intent)
    }

    /** 0.6.0: true while JARVIS answers over another app with the Siri-style glow instead of its own screen. */
    @Volatile private var glowWake = false
    /** Keeps the glow up until this time, so it shows the moment JARVIS wakes and fades out gently. */
    @Volatile private var glowUntil = 0L

    /** For the emulator test: shows the glow over other apps for a few seconds. */
    fun demoGlow() { glowUntil = android.os.SystemClock.elapsedRealtime() + 6000 }

    /** Keeps the Siri-style glow over other apps in step with what JARVIS is doing. */
    private fun glowLoop() = scope.launch {
        var on = false
        while (true) {
            val st = _state.value
            val now = android.os.SystemClock.elapsedRealtime()
            val active = st.phase != Phase.Idle || speaker.isSpeaking || ackSpeaking
            if (active) glowUntil = maxOf(glowUntil, now + 1200)
            val busy = active || now < glowUntil
            val want = settings.value.siriGlow && busy && !activityVisible && !voiceScreenVisible
            if (want || on) {
                val level = if (speaker.isSpeaking) _voiceLevel.value else st.level
                val caption = when (st.phase) {
                    Phase.Listening -> st.heard
                    Phase.Speaking -> st.reply.takeLast(80)
                    else -> ""
                }
                runCatching { com.jithish.jarvis.services.SiriGlow.update(context, want, st.phase, level, caption) }
                    .onFailure { android.util.Log.w("JarvisGlow", "glow update failed", it) }
                on = want
            }
            if (!busy) glowWake = false
            delay(if (on) 40 else 200)
        }
    }

    private fun voiceMeter() = scope.launch {
        var last = 0f
        while (true) {
            val speaking = speaker.isSpeaking
            val v = if (speaking) speaker.level() else 0f
            var smooth = if (v > last) v else last * 0.82f + v * 0.18f
            // Once JARVIS stops talking, fall all the way to zero so the screen shows it's done.
            if (!speaking && smooth < 0.02f) smooth = 0f
            if (kotlin.math.abs(smooth - last) > 0.004f || (smooth == 0f && last != 0f)) { _voiceLevel.value = smooth; last = smooth }
            delay(if (speaker.isSpeaking) 33 else 120)
        }
    }

    init {
        // Show the newest look (0.5 Liquid Glass) once after updating; they can switch back in Settings.
        if (!settings.value.lookUpgraded05) settings.update { it.copy(homeLook = "glass", lookUpgraded03 = true, lookUpgraded04 = true, lookUpgraded05 = true) }
        watch()
        voiceMeter()
        glowLoop()
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(context, object : android.content.BroadcastReceiver() {
                override fun onReceive(c: android.content.Context, i: Intent) { if (i.action == Intent.ACTION_USER_PRESENT) onUnlock() }
            }, android.content.IntentFilter(Intent.ACTION_USER_PRESENT), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        scope.launch { delay(1500); speaker.warm() }
    }

    companion object {
        private const val MEMORY_KEY = "memory_v1"
        private const val BRIEF_KEY = "last_briefing_day"
        private const val EVENING_KEY = "last_evening_day"
        private const val UPDATE_KEY = "last_update_check"
        /** Tools after which a conversation naturally carries on. */
        private val TALK_TOOLS = setOf(
            Tools.BRIEFING, Tools.WEATHER, Tools.CALENDAR, Tools.DEVICE, Tools.NOTIFICATIONS,
            Tools.READ_SCREEN, Tools.TRANSLATE_SCREEN, Tools.REMEMBER, Tools.FORGET,
        )
    }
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
