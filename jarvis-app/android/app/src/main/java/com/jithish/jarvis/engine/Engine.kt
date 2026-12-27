package com.jithish.jarvis.engine

import com.jithish.jarvis.core.JobOrder
import com.jithish.jarvis.core.MissionTalk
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
import com.jithish.jarvis.core.Announcer
import com.jithish.jarvis.core.CloudVoices
import com.jithish.jarvis.core.Incoming
import com.jithish.jarvis.core.OpenJarvisLink
import com.jithish.jarvis.core.Providers
import com.jithish.jarvis.core.SpeechRequest
import com.jithish.jarvis.core.VoiceEngine
import com.jithish.jarvis.core.VoiceFirst
import com.jithish.jarvis.core.Homecoming
import com.jithish.jarvis.core.Lan
import com.jithish.jarvis.core.Workshop
import com.jithish.jarvis.core.WorkshopCommand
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
import com.jithish.jarvis.core.UpgradeShow
import com.jithish.jarvis.core.Butler
import com.jithish.jarvis.core.Briefing
import com.jithish.jarvis.core.HeadsUp
import com.jithish.jarvis.core.Watchman
import com.jithish.jarvis.core.Lookout
import com.jithish.jarvis.core.Proactive
import com.jithish.jarvis.core.Lang
import com.jithish.jarvis.core.LifeMemory
import com.jithish.jarvis.core.Mood
import com.jithish.jarvis.core.Motion
import com.jithish.jarvis.core.ToolCall
import com.jithish.jarvis.core.ToolRunner
import com.jithish.jarvis.core.VoiceCheck
import com.jithish.jarvis.core.VoiceGate
import com.jithish.jarvis.core.Habit
import com.jithish.jarvis.core.PcLink
import com.jithish.jarvis.core.Friend
import com.jithish.jarvis.services.FloatingOrb
import com.jithish.jarvis.services.FloatingPerson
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
import com.jithish.jarvis.services.attend
import kotlinx.coroutines.flow.first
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

/** What stands under the question when a job in the owner's apps asks for a yes. */
private const val LIVE_ASK = "JARVIS is working in your apps."

data class Confirm(val title: String, val detail: String, val yesLabel: String, val answer: CompletableDeferred<Boolean>)

/** One-off things the screen should do: open the camera, scroll the conversation. */
sealed class UiEvent {
    data class OpenVision(val question: String, val auto: Boolean) : UiEvent()
    data class Scroll(val down: Boolean) : UiEvent()
    /** 0.9.0: open or close the hologram workbench. */
    data class Workbench(val open: Boolean) : UiEvent()
    /** 1.3.0: open the upgrade chamber, on the real update or its preview. */
    data class Upgrade(val preview: Boolean) : UiEvent()
    /** 2.0.0: open the 3D studio or the missions page. */
    data object Studio : UiEvent()
    data object Missions : UiEvent()
    /** 3.7.0: the front desk and its callers. */
    data object Desk : UiEvent()
    /** 3.0.0: ask Android for a permission; open the TV page, or the page about the owner. */
    data class Permission(val name: String) : UiEvent()
    data object Tv : UiEvent()
    data object Know : UiEvent()
    data object Apps : UiEvent()
    data object CheckUp : UiEvent()
    /** 3.1.0: what the owner taught, the business, and who waits for an answer. */
    data object Taught : UiEvent()
    data object Business : UiEvent()
    data object Replies : UiEvent()
    // 3.2.0
    data object Interpret : UiEvent()
    data object Home : UiEvent()
    /** 4.0.0: the character's page. */
    data object Person : UiEvent()
    data object AirKeys : UiEvent()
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
    /** 0.7.0: someone other than the owner woke JARVIS, so private things are closed for now. */
    val guarded: Boolean = false,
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

    var memory: MemoryStore = MemoryStore.fromJson(store.get(MEMORY_KEY), store.get(GONE_KEY)); private set
    private val _memoryVersion = MutableStateFlow(0)
    val memoryVersion: StateFlow<Int> = _memoryVersion.asStateFlow()

    /** 3.2.0: with the owner's ChatGPT plan when they've signed in; it rests at the ceiling they set for a week. */
    val brain: Brain by lazy { Brain(com.jithish.jarvis.core.PlanTransport(OkHttpTransport(), { apps.plan }, api = { if (apps.planBase.isBlank()) com.jithish.jarvis.core.ChatGptPlan.API else "${apps.planBase}/v1" }, count = { apps.planUsed(it) }), { routes() }, planUnasked = { settings.value.planUnasked }).also { it.restore(store.get(BRAINS_KEY)) } }
    private fun set() = settings.value.brain().let { if (it.plan != null && apps.planFull()) it.copy(plan = null) else it }
    private fun routes() = testLanes.ifEmpty { set().routes() }
    /** For the emulator test: several stand-in brains with limits of their own. */
    @Volatile var testLanes: List<com.jithish.jarvis.core.Route> = emptyList()
    private val actions = PhoneActions(context, this)
    /** 3.4.0: the light and the arrow for everything done on the phone, shortcuts too. */
    val showcase = Showcase(context, this, scope)
    @Volatile private var askedAt = 0L
    /** How long the owner waited from their last word to the first thing they saw, or the first thing done. */
    fun firstMove(what: String) { val t = askedAt; if (t != 0L) { android.util.Log.i("JarvisLive", "$what ${android.os.SystemClock.elapsedRealtime() - t} ms after the words"); if (what != "shown") askedAt = 0L } }
    /** 3.2.0: every act is looked at afterwards, and put right or owned up to when it didn't take. */
    val proofs = com.jithish.jarvis.core.ProofBook()
    private val checked = com.jithish.jarvis.core.CheckedTools(actions, PhoneEyes(context, { n -> actions.appPackage(n) }, { job -> withContext(Dispatchers.Main) { if (JarvisAccessibility.instance != null && routes().isNotEmpty() && settings.value.liveAgent) startLive(job, false) else null } }), proofs, scope, tell = { line -> scope.launch(Dispatchers.Main) { tell(line) } })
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
    /** 0.7.0: people, past chats and routines, kept encrypted on the phone. */
    var life: LifeMemory = LifeMemory.fromJson(store.get(LIFE_KEY)); private set
    /** 0.7.0: Voice ID: who said "Hey Jarvis". */
    val voiceIds = VoiceIdManager(context, store)
    val voiceGate = VoiceGate()
    private val _mood = MutableStateFlow(Mood.at(java.time.ZonedDateTime.now()))
    /** 0.7.0: the mood of the hour (calm at night, brisk in the morning). */
    val mood: StateFlow<Mood> = _mood.asStateFlow()

    /** Runs each tool, keeping private ones from a voice that isn't the owner's, and noting routines. */
    private val toolRunner = ToolRunner { asked ->
        val s = settings.value
        // 3.1.0: with the names the owner has put right.
        val call = learner.mend(asked)
        if (asked.id != "desk" && voiceGate.shuts(call.name)) return@ToolRunner "That's private, so it can't be done from the TV's remote. Ask on the phone, or trust the TV on the TV page."
        if (voiceGate.blocks(call.name, s.voiceId && voiceIds.profile != null, sensors.locked())) {
            _state.update { it.copy(guarded = true) }
            return@ToolRunner "That didn't sound like you, and the phone is locked, so I've kept it. Unlock the phone and it's done; if it was you, tap \"That was me\" in JARVIS and I'll learn."
        }
        // 3.0.0: in a connected app too, only paying and deleting for good need one quick yes.
        if (Tools.connected(call.name) && apps.desk.way(call.name.substringBefore("__")) != null && Tools.needsConfirm(call, s.askRules)) {
            val what = "${call.name.substringAfter("__").replace('_', ' ')} in ${apps.desk.name(call.name.substringBefore("__"))}"
            if (!confirm("Should I go ahead: $what?", call.args().entries.joinToString(", ") { (k, v) -> "$k: ${v.toString().trim('"')}" }.take(200), "Yes")) return@ToolRunner "The owner said no to that. Leave it."
        }
        val out = checked.run(call)
        // 3.1.0: writing or calling back answers whoever was waiting.
        if ((call.name == Tools.MESSAGE && out.startsWith("Sent to")) || (call.name == Tools.CALL && !com.jithish.jarvis.core.ToolTalk.failed(out))) scope.launch { learner.answered(null, (call.str("to") ?: call.str("who")).orEmpty()) }
        if (asked.id != "desk" && s.lifeMemory && !com.jithish.jarvis.core.ToolTalk.failed(out)) life.habitFor(call)?.let { (key, label) -> life.noteHabit(key, label, call.name, call.arguments); saveLife() }
        out
    }

    private val jarvis = Jarvis(
        brain = brain,
        tools = toolRunner,
        memory = { memory },
        privacy = { PrivacyFilter(settings.value.privateWords) },
        offline = { offline },
        screenAccess = { JarvisAccessibility.instance != null },
        keepPrivateOnPhone = { settings.value.keepPrivateOnPhone },
        persona = { settings.value.let { Persona(ownerName = it.ownerName, butler = it.persona != "friend", address = it.addressAs.ifBlank { "sir" }, mirrorLanguage = it.mirrorLanguage, voiceFirst = it.homeLook == "voice") } },
        visionRoutes = { set().visionRoutes() },
        life = { if (settings.value.lifeMemory) life else null },
        mood = { if (settings.value.moods) Mood.at(java.time.ZonedDateTime.now()) else null },
        // 1.1.0: the TV tool is always offered; if the TV isn't set up, it sets itself up.
        devices = { settings.value.let { true to pcSet(it) } },
        // 3.0.0
        tvTalk = { tv.talk() },
        ask = { q -> ask(q) },
        connected = { text -> apps.desk.specs(text) },
        knows = { q -> listOfNotNull(learner.promptFor(q).takeIf { it.isNotBlank() }, apps.desk.names().takeIf { it.isNotEmpty() }?.let { "Apps connected to you: ${it.joinToString(", ")}." }).joinToString("\n") },
        // 3.1.0
        taught = { learner.jobs.names },
        more = { learner.ready().isNotEmpty() to settings.value.followUps },
    )

    private fun pcSet(s: com.jithish.jarvis.data.AppSettings) = s.pcAddress.isNotBlank() && s.pcCode.isNotBlank()

    /** 0.7.0: the owner's computer. */
    fun pc() = settings.value.let { PcLink(it.pcAddress, it.pcCode) }

    private val listener = Listener(context).also { l ->
        l.hints = { onPhone -> com.jithish.jarvis.core.Hearing.hints(if (onPhone) actions.people() else emptyList(), actions.appNames(), listOf("Jarvis", "CarevaPlus", "Kojiba")) }
        l.knows = { n -> actions.named(n) || actions.knowsPerson(n) }
    }
    /** 0.4.0: JARVIS's neural voices, downloaded on request. */
    val voicePacks = VoiceManager(context, settings)
    private val speaker = Speaker(
        context, { scope.launch { onSpeakingDone() } },
        neuralChoice = { if (settings.value.voiceEngine == VoiceEngine.PHONE.id) null else voicePacks.choice() },
        onSpeed = { voicePacks.setSpeed(it) },
        cloudRequest = { cloudVoice() },
        onCloudProblem = { why -> _voiceProblem.value = why },
        cloudTamil = { settings.value.let { it.elevenTamil && VoiceEngine.of(it.voiceEngine) == VoiceEngine.ELEVENLABS } },
    )
    /** 4.0.0: the character, and the mouths it reads from JARVIS's voice. */
    val lips get() = speaker.lips
    val saying get() = speaker.isSpeaking || ackSpeaking
    val person: PersonDesk by lazy { PersonDesk(this, context) }
    /** [text] as JARVIS's own voice for the TV's loudspeaker; false when only the TV's voice can say it. */
    fun voiceTo(text: String, out: (ShortArray, Int, String?) -> Unit, failed: (String) -> Unit) = speaker.sendTo(text, out, failed)
    /** The character says hello from its page, in the voice that's chosen. */
    fun hello() { stopAll(); configureVoice(); val t = "Hello! I'm JARVIS. Put me wherever you like, and tell me what you need."; _state.update { it.copy(reply = t) }; speaker.speak(t) }
    /** 0.8.0: the last thing that went wrong with a cloud voice, for Settings. */
    private val _voiceProblem = MutableStateFlow("")
    val voiceProblem: StateFlow<String> = _voiceProblem.asStateFlow()

    /** 0.8.0: the chosen cloud voice, as a request builder; null when the voice is on the phone. */
    private fun cloudVoice(): ((String) -> SpeechRequest?)? {
        val s = settings.value
        val m = if (s.moods) Mood.at(java.time.ZonedDateTime.now()) else null
        val speed = (s.speechRate * (m?.rate ?: 1f))
        val eleven: (String) -> SpeechRequest? = { t -> CloudVoices.eleven(t, s.elevenVoiceId, s.elevenKey, s.elevenModel, speed) }
        val server: (String) -> SpeechRequest? = { t -> CloudVoices.server(t, s.voiceServer, s.voiceServerVoice, s.voiceServerKey, speed = speed) }
        return when (VoiceEngine.of(s.voiceEngine)) {
            VoiceEngine.ELEVENLABS -> if (s.elevenKey.isBlank() || s.elevenVoiceId.isBlank()) null else eleven
            VoiceEngine.SERVER -> if (OpenJarvisLink.baseUrl(s.voiceServer) == null) null else server
            else -> null
        }
    }

    /** First-sound time of the cloud voice, in milliseconds, or -1. */
    val cloudVoiceMs: Long get() = speaker.cloudFirstSoundMs
    private val _voiceLevel = MutableStateFlow(0f)
    /** How loud JARVIS's voice is right now (0 to 1), so the HUD moves with the real sound. */
    val voiceLevel: StateFlow<Float> = _voiceLevel.asStateFlow()
    /** 4.1.0: how loud the owner is, twenty times a second. It's kept apart from [state], so a page isn't laid out anew for every breath. */
    private val _micLevel = MutableStateFlow(0f)
    val micLevel: StateFlow<Float> = _micLevel.asStateFlow()
    private val UiState.loud: Float get() = if (phase == Phase.Listening) _micLevel.value else level
    private var talk = com.jithish.jarvis.core.Talk.fromJson(store.get(TALK_KEY), System.currentTimeMillis())
    private var history = com.jithish.jarvis.core.Talk.history(talk).toMutableList()
    private fun forgetTalk() { talk = emptyList(); store.put(TALK_KEY, null) }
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
        if (st.phase == Phase.Listening || st.confirm != null || ackSpeaking || voiceIds.usingMic || interpreter.face.value.on) return true
        return st.phase != Phase.Idle && !settings.value.bargeIn
    }

    /** JARVIS is thinking or talking (the wake word then needs a surer match). */
    val busyTalking: Boolean get() = _state.value.phase == Phase.Thinking || _state.value.phase == Phase.Speaking

    /** Set by the wake-word service while it holds the microphone. */
    @Volatile var wakeMicOpen = false

    /** 0.5.0: live view of the wake word for Settings › Test "Hey Jarvis". */
    val wakeDebug = MutableStateFlow(WakeDebug())
    @Volatile private var ackSpeaking = false
    /** When the speech service last sent word, and the watch on it. */
    @Volatile private var earAt = 0L; private var earWatch: Job? = null
    private var quietListen = false

    @Volatile var activityVisible = false

    // ---------- Listening ----------

    fun hasMicPermission() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun startListening(quiet: Boolean = false) {
        if (!hasMicPermission()) { notice("I need microphone permission. Open Settings in JARVIS to allow it."); return }
        if (!listener.available) { notice("This phone has no speech recognizer. Install or update the Google app."); return }
        cancelTurn()
        speaker.stop()
        quietListen = quiet; earTries = 0; val turn = ++earTurn
        _state.update { it.copy(phase = Phase.Listening, heard = "", reply = if (quiet) it.reply else "", status = "Listening", level = 0f, notice = null) }
        // The wake word may still hold the microphone for a moment; it lets go as soon as it sees us listening.
        // 4.0.1: from behind another app, Android first has to be told that a talk is going on.
        if (wakeMicOpen || !mayHear()) scope.launch {
            var waited = 0
            while (wakeMicOpen && waited < 600) { delay(40); waited += 40 }
            ear()
            if (_state.value.phase == Phase.Listening && turn == earTurn) beginRecognizer()
        } else beginRecognizer()
    }

    private fun beginRecognizer() {
        openedEarly = false
        val s = settings.value
        listener.bothLanguages = s.listenBoth
        listener.quickTurns = s.quickTurns
        // 0.8.0: open the line to the brain while the owner is still talking.
        scope.launch(Dispatchers.IO) { runCatching { brain.warm() }; runCatching { speaker.warmLine() }; runCatching { actions.people() }; runCatching { actions.named("jarvis") } }
        val hears = object : Listener.Callback {
            override fun onReady() { earAt = android.os.SystemClock.elapsedRealtime(); android.util.Log.i("JarvisTalk", "hearing") }
            override fun onLevel(level: Float) { earAt = android.os.SystemClock.elapsedRealtime(); _micLevel.value = level }
            override fun onPartial(text: String) {
                earAt = android.os.SystemClock.elapsedRealtime()
                _state.update { it.copy(heard = text) }
                if (liveSessionOn && live == null) {
                    sessionBar()
                    // 3.3.0: "open YouTube and..." is enough to open YouTube, before the sentence is over.
                    if (!openedEarly && !settings.value.voiceId) com.jithish.jarvis.core.HeadStart.early(text, actions::named)?.let { app -> openedEarly = true; android.util.Log.i("JarvisLive", "early: $app")
                        scope.launch { actions.run(ToolCall("early", Tools.OPEN_APP, "{\"name\":" + kotlinx.serialization.json.JsonPrimitive(app).toString() + "}")) } }
                }
            }
            override fun onFinal(text: String) {
                sessionErrors = 0
                val sink = textSink
                textSink = null
                if (sink != null) { _state.update { it.copy(phase = Phase.Idle, status = "", level = 0f) }; sink(text) } else submit(text)
            }
            override fun onError(message: String, code: Int) {
                textSink = null
                // 4.0.1: Android didn't let JARVIS hear from behind the app that's open: ask for the microphone properly and
                // try once more, right here. The owner is never taken to another page for it.
                if (overTalk.value && !liveSessionOn && !activityVisible && !voiceScreenVisible && code in NO_EAR) {
                    android.util.Log.i("JarvisTalk", "no microphone (code $code), try ${earTries + 1}")
                    if (earTries++ == 0) {
                        val turn = earTurn
                        scope.launch { delay(if (code == android.speech.SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 400 else 60); ear(again = code != android.speech.SpeechRecognizer.ERROR_RECOGNIZER_BUSY)
                            if (_state.value.phase == Phase.Listening && turn == earTurn) beginRecognizer() }
                        return
                    }
                    _state.update { it.copy(phase = Phase.Idle, status = if (quietListen) "" else DEAF, level = 0f) }
                    return
                }
                // A follow-up that hears nothing just goes quiet; no need to say so.
                val silent = quietListen && (code == android.speech.SpeechRecognizer.ERROR_NO_MATCH || code == android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                if (liveSessionOn) { if (silent) sessionErrors = 0 else sessionErrors++ }
                _state.update { it.copy(phase = Phase.Idle, status = if (silent) "" else message, level = 0f) }
            }
        }
        if (testDeaf > 0) { testDeaf--; hears.onError("", android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS); return }
        listener.start(s.listenLanguage, s.preferOnDeviceListening, hears)
        // 4.0.1: while the phone's speech service is alive it sends word many times a second. When it has gone quiet altogether
        // it won't answer any more, so JARVIS stops waiting for it instead of listening for ever.
        earAt = android.os.SystemClock.elapsedRealtime(); earWatch?.cancel()
        earWatch = scope.launch {
            while (_state.value.phase == Phase.Listening) {
                delay(1_000)
                if (_state.value.phase == Phase.Listening && android.os.SystemClock.elapsedRealtime() - earAt > 12_000) {
                    android.util.Log.w("JarvisTalk", "the speech service went quiet"); listener.stop()
                    hears.onError("I didn't catch that.", android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT); break
                }
            }
        }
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

    /** Called by the wake-word service when it hears "Hey Jarvis". [clip] is the sound of it, for Voice ID. */
    fun onWake(clip: ShortArray? = null) {
        // 0.7.0: Voice ID checks who said it while JARVIS answers; private things wait for the result.
        val s0 = settings.value
        if (s0.voiceId && voiceIds.profile != null && clip != null) scope.launch(Dispatchers.Default) {
            val who = voiceIds.check(clip)
            voiceGate.onVoiceWake(who)
            _state.update { it.copy(guarded = voiceGate.strangerTalking) }
        }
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
        // 4.0.1: when the phone is unlocked, he answers over whatever is on screen.
        if (!activityVisible && !voiceScreenVisible && !stayOver()) showVoiceScreen()
        when {
            morningBriefingDue() -> { chime(); briefing(greet = true, listenAfter = true) }
            s.wakeReply == "voice" && s.speakReplies -> acknowledgeThenListen()
            else -> { chime(); scope.launch { delay(150); startListening() } }
        }
    }

    /** Says "Yes, sir?" (or similar), then listens. */
    private fun acknowledgeThenListen() {
        val s = settings.value
        configureVoice()
        sounds.enabled = s.sounds
        sounds.play(Sounds.Cue.Wake)
        val line = if (s.persona == "friend") Friend.wakeAck(s.ownerName, tamil = s.listenLanguage == "ta-IN")
            else Butler.wakeAck(s.addressAs, tamil = s.listenLanguage == "ta-IN")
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
            // 4.0.0: the character stays on the TV over other apps, so when the TV comes on while the phone is in hand, they join again.
            if (settings.value.tvPerson.let { it.on && it.over } && context.getSystemService(android.os.PowerManager::class.java).isInteractive) wall.look()
            // 3.0.0: now and then, look back over recent talks for lasting things.
            if (_state.value.phase == Phase.Idle && live == null) runCatching { withContext(Dispatchers.Default) { lookBack() } }
            // 0.6.0: look for a new JARVIS every few hours, and install it only while nothing is happening.
            runCatching {
                if (settings.value.autoUpdate && _state.value.phase == Phase.Idle && com.jithish.jarvis.core.Updates.due(System.currentTimeMillis(), updater.answered, updater.tried, Updater.EVERY_HOURS)) {
                    updater.start(auto = true)
                }
            }
            delay(if (activityVisible) 20_000 else 60_000)
        }
    }

    // ---------- 1.3.0: the upgrade chamber ----------

    /** Opens the chamber; the real one also starts looking for an update. Works from other apps too. */
    fun openUpgrade(preview: Boolean) {
        if (activityVisible) {
            _events.tryEmit(UiEvent.Upgrade(preview))
            if (!preview) updater.start(auto = false)
        } else runCatching {
            context.startActivity(Intent(context, MainActivity::class.java).putExtra(if (preview) MainActivity.EXTRA_UPGRADE_PREVIEW else MainActivity.EXTRA_UPDATE, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
    }

    /** Shows the chamber without starting anything. */
    fun openUpgradeScreen(preview: Boolean) { _events.tryEmit(UiEvent.Upgrade(preview)) }

    /** The version that has just taken over, once; null on every other opening. [from] is blank when it isn't known (before 1.3.0). */
    data class Arrival(val from: String, val to: String)

    fun takeArrival(): Arrival? = runCatching {
        val p = context.packageManager.getPackageInfo(context.packageName, 0)
        val code = updater.installedCode
        val seen = store.get(SEEN_CODE_KEY)?.toIntOrNull()
        val from = store.get(SEEN_NAME_KEY).orEmpty()
        val fresh = UpgradeShow.justUpgraded(seen, code, p.firstInstallTime, p.lastUpdateTime)
        if (seen != code) { store.put(SEEN_CODE_KEY, code.toString()); store.put(SEEN_NAME_KEY, updater.installedName) }
        if (!fresh) return null
        updater.clearNote()
        android.util.Log.i(Updater.TAG, "arrived: ${from.ifBlank { "?" }} -> ${updater.installedName}")
        Arrival(from, updater.installedName)
    }.getOrNull()

    /** Said as the new version wakes, unless the phone is on silent. */
    fun sayArrival(version: String) {
        if (settings.value.speakReplies) sayAnnouncement("Upgrade complete, ${settings.value.addressAs.ifBlank { "sir" }}. Version ${version.removeSuffix(".0")} is online.")
    }

    /** The chamber's sounds and taps, only while it's on screen. */
    fun upgradeCue(cue: Sounds.Cue) { sounds.enabled = settings.value.sounds; sounds.play(cue) }

    /** Remembers that the owner is watching this update, so JARVIS may come back by itself afterwards. */
    fun upgradeWatched() = store.put(WATCHED_KEY, System.currentTimeMillis().toString())

    /** Called once Android has swapped the app: comes back to the front if the owner was watching, else leaves a note. */
    fun afterUpgrade() {
        val at = store.get(WATCHED_KEY)?.toLongOrNull() ?: 0L
        store.put(WATCHED_KEY, "0")
        if (System.currentTimeMillis() - at < 10 * 60_000 && android.provider.Settings.canDrawOverlays(context))
            runCatching { context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        if (!settings.value.wakeEnabled) updater.note("JARVIS ${updater.installedName} is online", "Tap to see it wake up.", check = false)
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
            configureVoice()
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

    private fun postHeadsUp(text: String, page: String = "") = runCatching {
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        nm.createNotificationChannel(android.app.NotificationChannel("headsups", "Heads-ups", android.app.NotificationManager.IMPORTANCE_DEFAULT))
        val open = android.app.PendingIntent.getActivity(context, if (page.isEmpty()) 7 else 8, Intent(context, MainActivity::class.java).apply { if (page.isNotEmpty()) putExtra(page, true) }, android.app.PendingIntent.FLAG_IMMUTABLE)
        nm.notify(text.hashCode(), android.app.Notification.Builder(context, "headsups")
            .setSmallIcon(com.jithish.jarvis.R.drawable.ic_tile).setContentTitle("JARVIS").setContentText(text)
            .setContentIntent(open).setAutoCancel(true).build())
    }

    fun stopAll() {
        learner.stopJob()
        stopLive(quiet = true)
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

    /** Text the owner typed in the open app: the phone is unlocked in their hand, so it's them. */
    fun submitTyped(text: String) {
        voiceGate.onOwnerProof(); _state.update { it.copy(guarded = false) }
        submit(text)
    }

    fun submit(text: String) = submit(text, false)
    /** 3.1.0: the order a lesson or a correction stands for, on the owner's behalf. */
    fun submitAgain(text: String) = submit(text, true)

    private fun submit(text: String, again: Boolean, fromTv: Boolean = false, free: Boolean = true) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        // 3.7.0: where the answer is said, and how much the one who asked may have done.
        tvTurn = fromTv; speaker.away = if (fromTv) { t -> wall.speak(t) } else null; voiceGate.guest = !free
        com.jithish.jarvis.core.TvWallTalk.parse(clean)?.let { on -> listener.stop(); cancelTurn(); speaker.stop(); runTurn(clean) { onText, onStatus -> val t = if (on) { onStatus("Going to the TV"); wall.show() } else { wall.stop(); "I'm off the TV." }; onText(t); Turn(t, listOf(Msg.user(clean), Msg.assistant(t)), "phone", Tools.TV) }; return }
        // 4.0.0: "Stand in the corner", "get bigger", "wave": for the character, at once and without a brain.
        if (_state.value.confirm == null) com.jithish.jarvis.persona.PersonAsk.parse(clean, fromTv)?.let { a -> listener.stop(); cancelTurn(); speaker.stop(); onPhone(clean, "person") { person.heed(a) }; return }
        // 3.0.0: a yes or no, typed or said, answers the question on the screen and doesn't start something new.
        if (_state.value.confirm != null) { YesNo.parse(clean)?.let { answerConfirm(it); return }; answerConfirm(false) }
        listener.stop()
        cancelTurn()
        speaker.stop()
        lastSaid = clean; askedAt = android.os.SystemClock.elapsedRealtime(); saidAt = askedAt
        if (!free) { guestAsk(clean); return }
        // 3.1.0: corrections, taught jobs, the business and waiting messages.
        if (!tv.isCode(clean) && (live == null || learner.watching) && learner.heard(clean, again)) return
        // The TV's pairing code, read out while the TV waits for it.
        if (tv.isCode(clean)) {
            runTurn(clean) { onText, onStatus -> onStatus("Pairing with the TV"); val t = tv.code(clean); onText(t); Turn(t, listOf(Msg.user(clean), Msg.assistant(t)), "phone", Tools.TV) }
            return
        }
        // Picking the TV by number when several devices answered.
        tv.view.value.choices.takeIf { it.size > 1 }?.let { list ->
            val n = Regex("""^(?:the\s+)?(?:number\s+)?(\d|one|two|three|four|five|first|second|third|fourth|fifth)(?:\s+one)?$""", RegexOption.IGNORE_CASE).find(clean.trim().trimEnd('.'))?.groupValues?.get(1)?.lowercase()
            val i = when (n) { null -> null; "one", "first" -> 0; "two", "second" -> 1; "three", "third" -> 2; "four", "fourth" -> 3; "five", "fifth" -> 4; else -> n.toInt() - 1 }
            if (i != null && i in list.indices) {
                runTurn(clean) { onText, onStatus -> onStatus("Setting up the TV"); val t = tv.setUp(list[i].host); onText(t); Turn(t, listOf(Msg.user(clean), Msg.assistant(t)), "phone", Tools.TV) }
                return
            }
        }
        // 3.2.0: the job in hand has asked something, so this is the answer.
        asked?.let { w -> if (!Regex("""^(jarvis[, ]*)?(stop|cancel|stop it|that's enough|enough|abort|never ?mind)\b""", RegexOption.IGNORE_CASE).containsMatchIn(clean)) { _state.update { it.copy(phase = Phase.Idle, heard = clean, status = "") }; w.complete(clean); return } }
        // 1.1.0: reflexes act at once during a live session or job.
        if (reflex(clean)) return
        if (liveSessionOn) touchSession()
        // 1.0.0: while a live job runs, "stop" stops it and anything else is passed to it.
        live?.let { agent ->
            if (Regex("""^(jarvis[, ]*)?(stop|cancel|wait|stop it|that's enough|enough|abort|never ?mind)\b""", RegexOption.IGNORE_CASE).containsMatchIn(clean)) { stopLive(); return }
            agent.tell(clean)
            scope.launch { configureVoice(); speaker.speak("Noted, ${settings.value.addressAs.ifBlank { "sir" }}.") }
            return
        }
        // 3.2.0: "did that work?", writing on the screen, and the interpreter.
        if (com.jithish.jarvis.core.ProofBook.asked(clean)) proofs.last(System.currentTimeMillis())?.let { p -> onPhone(clean, "proof") { p.spoken() }; return }
        com.jithish.jarvis.core.InkTalk.parse(clean, JarvisAccessibility.instance?.stage?.written == true)?.let { o ->
            if (JarvisAccessibility.instance != null) { runTurn(clean) { onText, _ -> val t = ink(o); onText(t); Turn(t, listOf(Msg.user(clean), Msg.assistant(t)), "phone", Tools.INK, failed = com.jithish.jarvis.core.ToolTalk.failed(t)) }; return }
        }
        com.jithish.jarvis.core.AskApp.parse(clean)?.let { (id, q) ->
            val way = apps.desk.way(id)
            if (way == com.jithish.jarvis.core.Way.HAND || way == com.jithish.jarvis.core.Way.PLAN || way == null && routes().isEmpty()) {
                runTurn(clean) { onText, _ ->
                    val t = if (way == null) "I can't reach ${apps.desk.name(id)} yet: ${apps.desk.check(id).line.replaceFirstChar(Char::lowercase)}" else apps.desk.run(ToolCall("ask", "${id}__ask", kotlinx.serialization.json.buildJsonObject { put("question", kotlinx.serialization.json.JsonPrimitive(q)) }.toString()))
                    onText(t); Turn(t, listOf(Msg.user(clean), Msg.assistant(t)), "phone", "${id}__ask", failed = com.jithish.jarvis.core.ToolTalk.failed(t))
                }
                return
            }
        }
        if (com.jithish.jarvis.core.AirTalk.opens(clean)) { onPhone(clean, "air") { airKeys.open() }; return }
        if (airKeys.open && com.jithish.jarvis.core.AirTalk.shuts(clean)) { airKeys.close(); onPhone(clean, "air") { "Keyboard away." }; return }
        if (com.jithish.jarvis.core.Interpret.asked(clean)) { onPhone(clean, "interpret") { openInterpreter(); "Of course, ${settings.value.addressAs.ifBlank { "sir" }}. Tap your side and speak." }; return }
        // 3.0.0: "that was me" after a wrong voice match; what the owner says about themselves is picked up.
        if (_state.value.guarded && Regex("""^(?:hey jarvis[, ]*)?(?:(?:it'?s|that was|this is) me|naan ?than|நான்தான்)\b.{0,20}$""", RegexOption.IGNORE_CASE).containsMatchIn(clean) && !sensors.locked()) { onPhone(clean, "voice") { itsMe(); "My mistake, ${settings.value.addressAs.ifBlank { "sir" }}. I've learnt from it." }; return }
        if (com.jithish.jarvis.core.Orders.all(clean) == null) learnFrom(clean)
        // "What do you know about me", "analyse me": from what's kept on the phone, with the page beside it.
        if (com.jithish.jarvis.core.Insight.asks.containsMatchIn(clean)) {
            if (activityVisible) _events.tryEmit(UiEvent.Know)
            runTurn(clean) { onText, onStatus ->
                val plain = { com.jithish.jarvis.core.Insight.plain(memory, life, java.time.ZonedDateTime.now(), settings.value.addressAs.ifBlank { "sir" }) }
                if (!settings.value.hasCloudKey) plain().let { t -> onText(t); Turn(t, listOf(Msg.user(clean), Msg.assistant(t)), "phone", Tools.ABOUT_ME) }
                else { val said = StringBuilder(); val r = jarvis.handle(clean, emptyList(), { said.append(it); onText(it) }, onStatus, shown = Tools.ABOUT_ME to aboutMe()); if (r.failed && said.length < 200) plain().let { t -> onText(" $t"); r.copy(reply = t, failed = false) } else r }
            }
            return
        }
        // "Turn off the TV in 20 minutes": kept, and done by itself when the time comes.
        com.jithish.jarvis.core.Later.parse(clean, java.time.ZonedDateTime.now())?.let { (at, what) -> onPhone(clean, Tools.LATER) { LaterAlarms.add(context, at, what) }; return }
        // 2.0.0: the 3D studio, missions and daily routines are understood on the phone, with no brain needed.
        com.jithish.jarvis.core.StudioCommand.parse(clean, studioOpen && activityVisible)?.let { c -> onPhone(clean, "studio") { studioCommand(c) }; return }
        // 3.6.0: how a job is going, pausing, changing and stopping it, and starting several, all in plain words.
        MissionTalk.parse(clean, missions.list.value)?.let { o -> onPhone(clean, "mission") { if (activityVisible && (o == JobOrder.Show || o is JobOrder.Status || o is JobOrder.Which)) _events.tryEmit(UiEvent.Missions); if (o == JobOrder.Show && !activityVisible && missions.list.value.any { it.open }) MissionTalk.status(missions.list.value.filter { it.open }) else missions.heed(o) }; return }
        // 3.7.0: who called the front desk, and switching it on or off.
        if (com.jithish.jarvis.core.DeskBook.asked(clean)) { onPhone(clean, "desk") { if (activityVisible) _events.tryEmit(UiEvent.Desk); if (sensors.locked()) "Unlock the phone and I'll tell you who called." else com.jithish.jarvis.core.DeskBook.spoken(desk.notes.value, settings.value.addressAs.ifBlank { "sir" }, System.currentTimeMillis()) }; return }
        com.jithish.jarvis.core.DeskBook.switched(clean)?.let { on -> onPhone(clean, "desk") { val lacks = desk.missing()
            if (on && lacks.isNotEmpty()) { if (activityVisible) _events.tryEmit(UiEvent.Desk); "The front desk isn't set up yet. The page shows what's left to do." } else { desk.set { it.copy(on = on) }; if (on) "I'm at the front desk. If a customer's call isn't picked up, I'll talk to them." else "I've left the front desk. Calls just ring now." } }; return }
        com.jithish.jarvis.core.DailyRoutines.parse(clean, System.currentTimeMillis())?.let { d -> onPhone(clean, Tools.ROUTINE) { RoutineAlarms.add(context, d) }; return }
        MissionTalk.start(clean)?.let { jobs -> onPhone(clean, Tools.MISSION) { startMissions(jobs) }; return }
        // 0.9.0: the hologram workbench: "open the workshop", and inside it "take it apart", "zoom in", "next".
        WorkshopCommand.parse(clean, workbenchOpen && activityVisible)?.let { c ->
            runTurn(clean) { onText, _ ->
                val t = withContext(Dispatchers.Main) { workbenchCommand(c) }
                onText(t)
                Turn(t, listOf(Msg.user(clean), Msg.assistant(t)), "phone", "workbench")
            }
            return
        }
        // 1.3.0: "update yourself" and "show me the upgrade screen".
        UpgradeShow.voice(clean)?.let { v ->
            runTurn(clean) { onText, _ ->
                val preview = v == UpgradeShow.Voice.Preview
                withContext(Dispatchers.Main) { openUpgrade(preview) }
                val who = settings.value.addressAs.ifBlank { "sir" }
                val t = if (preview) "Here's how an upgrade looks, $who." else "Looking for a newer version, $who."
                onText(t)
                Turn(t, listOf(Msg.user(clean), Msg.assistant(t)), "phone", "upgrade")
            }
            return
        }
        // 0.9.0: "remind me in 10 minutes to call Ravi" is set on the phone, with no wait for the brain.
        if (clean.contains("remind me", true)) {
            val now = java.time.ZonedDateTime.now()
            com.jithish.jarvis.core.Reminders.quick(clean, now)?.let { (at, what) ->
                runTurn(clean) { onText, _ ->
                    val t = addReminder(at, what, now)
                    onText(t)
                    Turn(t, listOf(Msg.user(clean), Msg.assistant(t)), "phone", Tools.REMINDER)
                }
                return
            }
        }
        // 0.8.0: "Daddy's home" / "I'm home" gets the welcome home.
        if (settings.value.homecoming && Homecoming.isHomePhrase(clean) && clean.split(Regex("""\s+""")).size <= 5) {
            runTurn(clean) { onText, onStatus ->
                onStatus("Welcome home")
                val t = welcomeHomeText()
                onText(t)
                Turn(t, listOf(Msg.user(clean), Msg.assistant(t)), "phone")
            }
            return
        }
        // 0.7.0: a yes to a routine JARVIS just offered runs it.
        pendingHabit?.let { (h, at) ->
            pendingHabit = null
            if (System.currentTimeMillis() - at < 10 * 60_000 && clean.split(Regex("""\s+""")).size <= 4 && YesNo.parse(clean) == true && h.tool.isNotBlank()) {
                runTurn(clean) { onText, onStatus ->
                    onStatus("On it")
                    val out = toolRunner.run(ToolCall("habit", h.tool, h.args))
                    onText(out); Turn(out, listOf(Msg.user(clean), Msg.assistant(out)), "phone", h.tool)
                }
                return
            }
        }
        val quick = QuickCommands.parse(clean)
        val screenOn = JarvisAccessibility.instance != null
        if (quick is QuickCommands.Quick.Look || (quick is QuickCommands.Quick.ThisThing && (activityVisible || !screenOn && !overTalk.value))) {
            _state.update { it.copy(phase = Phase.Idle, heard = clean, reply = "", status = "", level = 0f) }
            // 4.0.1: Android gives the camera only to a page in front, so over another app its page is opened for it.
            if (!activityVisible && overTalk.value) scope.launch {
                runCatching { context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
                var t = 0; while (!activityVisible && t < 5_000) { delay(50); t += 50 }; delay(500); _events.tryEmit(UiEvent.OpenVision(clean, true))
            } else _events.tryEmit(UiEvent.OpenVision(clean, true))
            return
        }
        if (screenOn && (quick is QuickCommands.Quick.ThisThing || quick is QuickCommands.Quick.Screen)) {
            screenSense(clean, (quick as? QuickCommands.Quick.Screen)?.translateTo)
            return
        }
        // 3.4.0: a job inside an app goes straight to work; it needn't be talked over first.
        val s = settings.value
        if (screenOn && s.liveAgent && com.jithish.jarvis.core.Straight.job(clean, actions::named, over = !activityVisible, taken = ::taken) && !(s.keepPrivateOnPhone && PrivacyFilter(s.privateWords).reason(clean) != null) &&
            (s.hasCloudKey || com.jithish.jarvis.core.PlainWords.parse(clean, actions::named)?.rest == false)) {
            android.util.Log.i("JarvisLive", "straight: $clean")
            runTurn(clean) { onText, _ -> val t = withContext(Dispatchers.Main) { toolRunner.run(ToolCall("straight", Tools.LIVE, "{\"job\":" + kotlinx.serialization.json.JsonPrimitive(clean).toString() + "}")) }
                onText(t); Turn(t, listOf(Msg.user(clean), Msg.assistant(t)), "phone", Tools.LIVE, failed = com.jithish.jarvis.core.ToolTalk.failed(t)) }
            return
        }
        runTurn(clean) { onText, onStatus ->
            // The light is up from the first moment when there's something to do.
            val n = if (com.jithish.jarvis.core.Wants.done(clean) && com.jithish.jarvis.core.Wants.onPhone(clean) && com.jithish.jarvis.core.Reflex.parse(clean) == null) showcase.thinking() else -1
            try { jarvis.handle(clean, history.toList(), onText, onStatus) } finally { showcase.finish(n) }
        }
    }

    /** An app that has a better way in than its screen, or that JARVIS may only open. */
    private fun taken(app: String): Boolean {
        if (actions.appPackage(app)?.let(com.jithish.jarvis.core.HandsOff::name) != null) return true
        val card = com.jithish.jarvis.core.Apps.all.firstOrNull { it.name.equals(app, true) } ?: return false
        return apps.desk.way(card.id).let { it != null && it != com.jithish.jarvis.core.Way.APP }
    }

    /** A turn worked out on the phone, without the brain. */
    internal fun onPhone(clean: String, tool: String, work: () -> String) = runTurn(clean) { onText, _ ->
        val t = withContext(Dispatchers.Main) { work() }
        if (t.isNotBlank()) onText(t)
        Turn(t, listOf(Msg.user(clean), Msg.assistant(t)), "phone", tool)
    }

    /** Answers a question about a camera photo (a data: URI). */
    fun see(question: String, imageDataUri: String) {
        listener.stop(); cancelTurn(); speaker.stop()
        val q = question.ifBlank { "What do you see?" }
        runTurn(q) { onText, onStatus -> jarvis.see(q, imageDataUri, onText, onStatus) }
    }

    /** The owner's own last words: what a job in their apps is held against. */
    @Volatile private var lastSaid = ""

    internal fun runTurn(clean: String, listenAfter: Boolean = false, work: suspend (onText: (String) -> Unit, onStatus: (String) -> Unit) -> Turn) {
        addLine(true, clean)
        _state.update { it.copy(phase = Phase.Thinking, heard = clean, reply = "", status = "Thinking", level = 0f, notice = null) }
        val s = settings.value
        configureVoice()
        sounds.enabled = s.sounds
        learner.begins()
        turnJob = scope.launch {
            val chunker = SentenceChunker(eagerFirst = s.quickTurns)
            val live = StringBuilder()
            var spokeAny = false
            val asked = withContext(Dispatchers.Default) {
                work(
                    { piece ->
                        synchronized(live) { live.append(piece) }
                        _state.update { st -> st.copy(reply = synchronized(live) { live.toString() }, phase = if (st.phase == Phase.Thinking) Phase.Speaking else st.phase) }
                        if (s.speakReplies) chunker.push(piece).forEach { if (speaker.speak(Speakable.of(it))) spokeAny = true }
                    },
                    { status -> _state.update { it.copy(status = status) } },
                )
            }
            // 3.1.0: what a correction taught is said at the end of the answer.
            val more = learner.after(clean, asked)
            val turn = if (more.isBlank()) asked else asked.copy(reply = asked.reply + more)
            if (more.isNotBlank() && s.speakReplies) chunker.push(more).forEach { if (speaker.speak(Speakable.of(it))) spokeAny = true }
            if (s.speakReplies) chunker.flush()?.let { if (speaker.speak(Speakable.of(it))) spokeAny = true }
            history += turn.newMessages
            if (history.size > 40) history = history.takeLast(40).toMutableList()
            // 0.7.0: remember the exchange (never private ones), so it can be recalled days later.
            if (s.lifeMemory && !turn.failed && !turn.hush && turn.lastTool == null && clean != "Hey Jarvis" && clean != "Status report") {
                life.recordExchange(clean, turn.reply, private = PrivacyFilter(s.privateWords).reason(clean) != null)
                saveLife()
            }
            val from = if (turn.source == "phone") "on your phone" else turn.source
            // 2.0.0: the conversation is kept, encrypted, so a restart doesn't wipe it. Private exchanges never are.
            if (s.lifeMemory && !turn.failed && !turn.hush && clean != "Hey Jarvis" && turn.reply.isNotBlank() && PrivacyFilter(s.privateWords).reason(clean) == null) {
                talk = com.jithish.jarvis.core.Talk.add(talk, clean, turn.reply, from, System.currentTimeMillis()); val now = talk
                scope.launch(Dispatchers.IO) { store.put(TALK_KEY, com.jithish.jarvis.core.Talk.toJson(now)) }
            }
            addLine(false, turn.reply, from)
            _state.update { it.copy(reply = turn.reply, status = "") }
            if (turn.needs.isNotBlank()) needs(turn.needs)
            if (turn.lastTool == Tools.TRANSLATE_SCREEN) JarvisAccessibility.instance?.showBubble(turn.reply)
            if (turn.failed) sounds.play(Sounds.Cue.Error)
            // Conversation mode keeps listening after every answer, like talking to a person.
            // After a command that opens or changes something (an app, a call, the volume), it doesn't.
            val conversational = turn.lastTool == null || turn.lastTool in TALK_TOOLS
            followUp = s.followUpListening && !turn.failed &&
                (listenAfter || tv.waitingCode || turn.reply.trimEnd().endsWith("?") || (s.conversationMode && conversational))
            turnJob = null
            scope.launch(keeper) { val k = brain.keep(); if (k != kept) { kept = k; store.put(BRAINS_KEY, k) } }
            if (!spokeAny || !speaker.isSpeaking) onSpeakingDone()
        }
    }

    private fun onSpeakingDone() {
        if (_state.value.phase == Phase.Listening || _state.value.confirm != null) return
        if (turnJob?.isActive == true) return
        _state.update { it.copy(phase = Phase.Idle, level = 0f) }
        if (followUp) { followUp = false; if (tvTurn) wall.tell("again") else startListening(quiet = true) }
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
        _state.update { it.copy(confirm = null, status = if (turnJob?.isActive != true) "" else if (result) "Okay" else "Cancelled", phase = if (turnJob?.isActive == true) Phase.Thinking else Phase.Idle) }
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

    fun forgetEverything() { learner.forgetAll(); forgetTalk(); clearConversation(); memory.clear(); history.clear(); life.clear(); saveMemory(); saveLife() }

    private fun saveMemory() {
        store.put(MEMORY_KEY, memory.toJson()); store.put(GONE_KEY, memory.goneJson())
        _memoryVersion.value++
    }

    fun saveLife() {
        // 4.1.0: kept in the background; years of talk take a moment to write, and the screen shouldn't wait for it.
        val now = life.data; lifeSave?.cancel()
        lifeSave = scope.launch(keeper) { delay(150); store.put(LIFE_KEY, com.jithish.jarvis.core.LifeMemory(now).toJson()) }
        _memoryVersion.value++
    }
    private var lifeSave: Job? = null
    @Volatile private var kept = ""
    private val keeper = Dispatchers.IO.limitedParallelism(1)

    fun rememberPerson(name: String, relation: String, note: String, birthday: String): String {
        val p = life.rememberPerson(name, relation, note, birthday) ?: return "Whose name should I remember?"
        saveLife()
        return "Saved ${p.name}${if (p.relation.isNotBlank()) " (${p.relation})" else ""}."
    }

    fun forgetPerson(name: String) { life.forgetPerson(name); saveLife() }
    fun forgetConversations() { forgetTalk(); life.forgetConversations(); saveLife() }
    fun forgetRoutines() { life.clearRoutines(); saveLife() }
    fun muteRoutine(key: String) { life.muteHabit(key); saveLife() }

    /** What JARVIS remembers that matches [query]: facts, people and earlier conversations. */
    fun recall(query: String): String {
        val facts = memory.all.filter { f -> com.jithish.jarvis.core.Tokens.of(query).any { w -> w !in com.jithish.jarvis.core.Tokens.stop && f.text.lowercase().contains(w) } }
        val people = life.peopleIn(query) + life.people.filter { p -> com.jithish.jarvis.core.Tokens.of(query).any { p.note.lowercase().contains(it) && it.length > 3 } }
        val past = life.recall(query, limit = 5, skipNewerThanMs = 0)
        if (facts.isEmpty() && people.isEmpty() && past.isEmpty()) return "Nothing in memory matches that."
        val z = java.time.ZoneId.systemDefault()
        return buildString {
            facts.take(6).forEach { appendLine("Fact: ${it.text}") }
            people.distinctBy { it.name }.take(6).forEach { appendLine("Person: ${LifeMemory.describe(it)}") }
            past.forEach { e -> appendLine("On ${java.time.Instant.ofEpochMilli(e.at).atZone(z).toLocalDate()}: owner said \"${e.user}\"; you said \"${e.reply}\"") }
        }.trim()
    }

    // ---------- Helpers ----------

    fun clearConversation() {
        forgetTalk()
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
        configureVoice()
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

    // ---------- 4.0.1: a talk over the app that's open ----------

    /** A talk is going on over another app: the answer card is up, and stays until it has been quiet for a while. */
    private val overTalk = MutableStateFlow(false)
    @Volatile private var cardUntil = 0L
    /** Counts the times the owner was listened to, so a second try never lands in a later talk. */
    private var earTurn = 0
    private var earTries = 0; @Volatile private var saidAt = 0L
    /** For the emulator test: how many times Android is to refuse the microphone. */
    @Volatile var testDeaf = 0
    private val NO_EAR = setOf(android.speech.SpeechRecognizer.ERROR_AUDIO, android.speech.SpeechRecognizer.ERROR_CLIENT, android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, android.speech.SpeechRecognizer.ERROR_RECOGNIZER_BUSY, -1)
    private val DEAF = "Android isn't letting me hear just now. Tap Talk to try again, or Aa to type."

    /** The owner is in another app, with the phone open, and JARVIS may show itself there. */
    private fun canStayOver() = !activityVisible && !voiceScreenVisible && (com.jithish.jarvis.services.SiriGlow.allowed(context) || JarvisAccessibility.instance != null) && screenOn()

    /** Begins, or goes on with, a talk over the app that's open. False when only JARVIS's own screen can do it. */
    private fun stayOver(): Boolean {
        if (!canStayOver()) return false
        val now = android.os.SystemClock.elapsedRealtime(); if (!overTalk.value) android.util.Log.i("JarvisTalk", "over the app")
        cardUntil = now + 6_000; overTalk.value = true
        if (settings.value.siriGlow && com.jithish.jarvis.services.SiriGlow.allowed(context)) glowUntil = maxOf(glowUntil, now + 2500)
        return true
    }

    /** Android lets JARVIS hear now: it's in front, or one of its microphone services runs. */
    private fun mayHear() = activityVisible || voiceScreenVisible || sensors.locked() || com.jithish.jarvis.services.TalkService.up || com.jithish.jarvis.services.WakeService.up && !wakeDebug.value.mutedByAndroid

    /**
     * Makes sure Android lets JARVIS hear from behind another app. First quietly, which works while the character or
     * the orb is on the screen; when that's refused, or [again], through the see-through step.
     */
    private suspend fun ear(again: Boolean = false) {
        if (!again && mayHear()) return
        val talk = com.jithish.jarvis.services.TalkService
        if (!again) { talk.start(context); var t = 0; while (!talk.settled && t < 900) { delay(30); t += 30 }; if (talk.up) return }
        // Not in the middle of a job: that would put the see-through step in front of the app being worked in.
        if (!overTalk.value || live != null || !com.jithish.jarvis.services.SiriGlow.allowed(context)) return
        val was = doors; if (com.jithish.jarvis.services.TalkDoor.open(context)) { var t = 0; while (doors == was && t < 1_800) { delay(30); t += 30 }; delay(80) }
    }
    @Volatile private var doors = 0
    /** The see-through step has done its part. */
    fun doorDone() { doors++ }

    /** The owner answered Android's own question about [permission]. */
    fun allowed(permission: String, ok: Boolean) {
        stayOver()
        if (permission == Manifest.permission.RECORD_AUDIO) {
            if (ok) { if (settings.value.wakeEnabled) com.jithish.jarvis.services.WakeService.start(context); if (_state.value.phase == Phase.Idle) wakeByHand(proof = true) }
            else _state.update { it.copy(phase = Phase.Idle, heard = "", reply = "Without the microphone I can't hear you, but you can type to me here. To allow it, open JARVIS's App info in Android's Settings, then Permissions.", status = "") }
            return
        }
        // What was asked a moment ago is done now, without having to say it again. A call isn't: that's asked for anew.
        val fresh = lastSaid.isNotBlank() && android.os.SystemClock.elapsedRealtime() - saidAt < 90_000 && permission != Manifest.permission.CALL_PHONE && permission != Manifest.permission.CAMERA
        if (ok && fresh) submit(lastSaid) else tell(if (ok) "Thank you. Tell me again and I'll do it." else "Without that I can't do it. You can allow it under Check-up.")
    }

    /** The owner closes the card: JARVIS stops talking and listening. Big jobs go on. */
    fun closeTalk() {
        if (_state.value.phase != Phase.Idle || speaker.isSpeaking) stopAll()
        android.util.Log.i("JarvisTalk", "closed by the owner"); overTalk.value = false; glowUntil = 0
    }

    private val cardActs = object : com.jithish.jarvis.services.TalkCard.Acts {
        override fun talk() { if (_state.value.phase != Phase.Idle || speaker.isSpeaking) stopAll(); wakeByHand(proof = true) }
        override fun stop() = stopAll()
        override fun send(text: String) { stayOver(); submitTyped(text) }
        override fun answer(yes: Boolean) = answerConfirm(yes)
        override fun close() = closeTalk()
    }

    /** Keeps the answer card in step with JARVIS while a talk goes on over another app. */
    private fun talkLoop() = scope.launch {
        val card = com.jithish.jarvis.services.TalkCard; val talk = com.jithish.jarvis.services.TalkService
        while (true) {
            val st = _state.value; val now = android.os.SystemClock.elapsedRealtime(); val there = (overTalk.value || st.confirm != null) && canStayOver()
            val busy = st.phase != Phase.Idle || speaker.isSpeaking || ackSpeaking || turnJob?.isActive == true || live != null || learner.repeating || st.confirm != null || card.writing
            if (overTalk.value) {
                // A long answer stays long enough to be read.
                if (busy) cardUntil = maxOf(cardUntil, now + (7_000 + st.reply.length * 45L).coerceAtMost(40_000))
                if (!there || !busy && now > cardUntil) { overTalk.value = false; android.util.Log.i("JarvisTalk", if (there) "over: quiet for a while" else "over: another screen") }
            }
            if (talk.up && !overTalk.value && !busy && !liveSessionOn) talk.stop(context)
            // A job in the owner's apps has its own panel at the top, with its own yes.
            // One question stands in one place, and the card never lies over what JARVIS is about to press.
            val ask = st.confirm?.takeIf { !(live != null && it.detail == LIVE_ASK) && !(learner.repeating && it.detail.endsWith(Learner.SHOWN_ASK)) }
            val want = there && (ask != null || overTalk.value && live == null && !learner.repeating && !liveSessionOn) && !airKeys.open
            runCatching {
                if (capturing) card.visible(false)
                else if (want) card.show(context, com.jithish.jarvis.services.TalkCard.Face(st.phase, st.heard, listOf(st.reply, st.notice.orEmpty()).filter { it.isNotBlank() }.distinct().joinToString("\n"), when {
                    ask != null -> "Say yes or no, or tap"
                    st.phase == Phase.Listening -> "Listening"
                    st.phase == Phase.Thinking -> st.status.ifBlank { "Thinking" }
                    st.phase == Phase.Idle -> st.status.ifBlank { missions.list.value.filter { it.running }.let { l -> if (l.isEmpty()) "" else "At work on ${if (l.size == 1) l[0].title.take(48) else "${l.size} jobs"}: ${l.sumOf { it.done }} of ${l.sumOf { it.steps.size }} parts done" } }
                    else -> ""
                }, ask?.title.orEmpty(), ask?.detail.orEmpty(), ask?.yesLabel ?: "Yes"), if (FloatingPerson.isShown) FloatingPerson.bounds() else FloatingOrb.bounds(), cardActs)
                else card.hide()
            }.onFailure { android.util.Log.w("JarvisTalk", "card update failed", it) }
            if (overTalk.value || card.isShown || st.confirm != null) delay(90)
            else if (talk.up) delay(400)
            else withTimeoutOrNull(20_000) { kotlinx.coroutines.flow.combine(overTalk, _state) { o, x -> o || x.confirm != null }.first { it } }
        }
    }

    /** Keeps the glow up until this time, so it shows the moment JARVIS wakes and fades out gently. */
    @Volatile private var glowUntil = 0L

    /** For the emulator test: shows the glow over other apps for a few seconds. */
    fun demoGlow() { glowUntil = android.os.SystemClock.elapsedRealtime() + 6000 }

    /** 3.2.0: something is going on that needs a picture or a meter many times a second. Nothing ticks while this is false. */
    private val lively: Boolean get() = _state.value.phase != Phase.Idle || speaker.isSpeaking || ackSpeaking || android.os.SystemClock.elapsedRealtime() < glowUntil
    /** Waits, without waking the phone, until JARVIS has something to do; a slow look in between catches what isn't announced. */
    private suspend fun untilLively(slow: Long) { withTimeoutOrNull(slow) { kotlinx.coroutines.flow.merge(_state, speaker.busy).first { lively || it == true } } }

    /** Keeps the Siri-style glow over other apps in step with what JARVIS is doing. */
    private fun glowLoop() = scope.launch {
        var on = false
        while (true) {
            val st = _state.value
            val now = android.os.SystemClock.elapsedRealtime()
            val active = st.phase != Phase.Idle || speaker.isSpeaking || ackSpeaking
            if (active) glowUntil = maxOf(glowUntil, now + 1200)
            val busy = active || now < glowUntil
            val want = settings.value.siriGlow && busy && !activityVisible && !voiceScreenVisible && !capturing && !((live != null || showcase.on) && settings.value.workLight)
            if (want || on) {
                val level = if (speaker.isSpeaking) _voiceLevel.value else st.loud
                val caption = when (st.phase) {
                    Phase.Listening -> st.heard
                    Phase.Speaking -> st.reply.takeLast(80)
                    else -> ""
                }
                runCatching { com.jithish.jarvis.services.SiriGlow.update(context, want, st.phase, level, caption, wordless = com.jithish.jarvis.services.TalkCard.isShown) }
                    .onFailure { android.util.Log.w("JarvisGlow", "glow update failed", it) }
                on = want
            }
            if (on) delay(40) else if (busy) delay(120) else { delay(60); untilLively(20_000) }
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
            if (speaking || last > 0f) delay(33) else { delay(120); speaker.calm(); speaker.busy.first { it } }
        }
    }


    // ---------- 0.7.0: alive and always on ----------

    /** The voice settings, with the hour's mood applied (slower and softer at night). */
    private fun configureVoice() {
        val s = settings.value
        val m = if (s.moods) Mood.at(java.time.ZonedDateTime.now()) else null
        speaker.configure((s.speechRate * (m?.rate ?: 1f)).coerceIn(0.5f, 2f), s.voiceEn, s.voiceTa,
            (s.speechPitch * (m?.pitch ?: 1f)).coerceIn(0.5f, 2f), s.britishVoice, volume = m?.volume ?: 1f)
        // 0.8.0: the short replies are made into sound ahead of time, so they play at once.
        if (s.instantAcks && s.persona != "friend" && s.voiceEngine == VoiceEngine.NEURAL.id) speaker.prepare(VoiceFirst.quickLines(s.addressAs))
    }

    // ---------- 0.8.0: voice-first ----------

    /** Says a line to try the chosen voice. */
    fun testVoice() {
        configureVoice()
        speaker.stop()
        _voiceProblem.value = ""
        val a = settings.value.addressAs.ifBlank { "sir" }
        speaker.speak("Good evening, $a. Every system is running, and I'm ready when you are.")
    }

    /** Checks the owner's OpenJarvis server and lists its models; returns what to show. */
    suspend fun testOpenJarvis(typed: String): Pair<String, List<String>> = withContext(Dispatchers.IO) {
        val base = OpenJarvisLink.baseUrl(typed) ?: return@withContext "That address can't be used. Type the computer's home Wi-Fi address, like 192.168.1.20, or an https address." to emptyList()
        val client = okhttp3.OkHttpClient.Builder().connectTimeout(3, java.util.concurrent.TimeUnit.SECONDS).readTimeout(8, java.util.concurrent.TimeUnit.SECONDS).build()
        val key = settings.value.keys[Providers.CUSTOM.id].orEmpty()
        val req = okhttp3.Request.Builder().url("$base/models").apply { if (key.isNotBlank()) header("Authorization", "Bearer $key") }.build()
        runCatching {
            client.newCall(req).execute().use { r ->
                val models = if (r.isSuccessful) OpenJarvisLink.models(r.body?.string().orEmpty()) else emptyList()
                OpenJarvisLink.describe(r.code, models) to models
            }
        }.getOrElse { OpenJarvisLink.describe(-1, emptyList()) to emptyList() }
    }

    /** Makes the OpenJarvis server JARVIS's first brain, with the cloud services as back-up. */
    fun useOpenJarvis(typed: String, model: String) {
        val base = OpenJarvisLink.baseUrl(typed) ?: return
        settings.update { it.copy(customBaseUrl = base, customModel = model, customFirst = true) }
        brain.resetRests()
    }

    /** 0.8.0: the welcome home: greeting, what came in, what's next, and the TV on if wanted. */
    // ---------- 0.9.0: reminders, live web answers, reading photos and PDFs ----------

    /** The set_reminder tool: rings like an alarm at the time, and JARVIS says it. */
    fun setReminder(text: String, whenText: String, minutes: Int?): String {
        val zone = java.time.ZoneId.systemDefault()
        val now = java.time.ZonedDateTime.now(zone)
        val at = com.jithish.jarvis.core.Reminders.whenFrom(whenText, minutes, now)
            ?: return "When should I remind you? Say a time, like at 6 pm or in 20 minutes."
        return addReminder(at, text, now)
    }

    private fun addReminder(at: java.time.ZonedDateTime, text: String, now: java.time.ZonedDateTime): String {
        val what = text.trim().trimEnd('.').ifBlank { "your reminder" }
        ReminderAlarms.add(context, at.toInstant().toEpochMilli(), what)
        return "Reminder set for ${com.jithish.jarvis.core.Reminders.spoken(at, now)}: $what. It will ring like an alarm."
    }

    /** What JARVIS says when a reminder rings. */
    fun reminderLine(text: String): String {
        val who = settings.value.addressAs.ifBlank { "sir" }
        return "Pardon the interruption, $who. You asked me to remind you: $text."
    }

    /** Says a reminder even when JARVIS is busy or the phone is on silent: it's an alarm. */
    fun sayReminder(text: String) {
        android.util.Log.i("JarvisReminder", "ringing")
        scope.launch(Dispatchers.Main) {
            // A reminder speaks up, but a job on the screen goes on.
            if (_state.value.phase != Phase.Idle && !liveRunning) stopAll()
            configureVoice()
            _state.update { it.copy(reply = text) }
            speaker.speak(text)
        }
    }

    /** The web_lookup tool: a short, current answer from the web (needs a free Groq key). */
    suspend fun webLookup(question: String, long: Boolean = false): String {
        if (question.isBlank()) return "What should I look up?"
        val key = settings.value.keys["groq"].orEmpty()
        return com.jithish.jarvis.core.WebLookup(key, webLookupBase).ask(question, long = long)
    }

    /** For the emulator test: where live web answers go. */
    @Volatile var webLookupBase: String = "https://api.groq.com/openai/v1"

    /** read_file for photos and PDFs: the vision brain reads each picture. */
    suspend fun readPictures(name: String, pages: List<android.graphics.Bitmap>, pageCount: Int = pages.size): String {
        if (set().visionRoutes().isEmpty()) return "Reading photos and PDFs needs a brain that can see. Add a Gemini or Groq key in Settings."
        val parts = pages.mapIndexed { i, bmp ->
            val uri = jpegDataUri(bmp, 1600)
            val label = if (pages.size > 1) "Page ${i + 1} of $name" else name
            label to (runCatching { jarvis.readPicture("This is $label from my phone. Read it for me.", uri) }.getOrNull() ?: "I couldn't read this one.")
        }
        return buildString {
            append("Contents of $name")
            if (pageCount > pages.size) append(" (first ${pages.size} of $pageCount pages)")
            appendLine(":")
            parts.forEach { (label, text) -> if (parts.size > 1) appendLine("$label: $text") else appendLine(text) }
        }.trim()
    }

    // ---------- 1.0.0: the live agent ----------

    @Volatile private var live: com.jithish.jarvis.core.LiveAgent? = null
    private var liveJob: Job? = null
    val liveRunning: Boolean get() = live != null

    /** For the emulator test: where Astra requests go. */
    @Volatile var astraBase: String = "https://api.openai.com/v1"

    /**
     * The do_on_phone tool: starts a job that JARVIS carries out step by step in other apps,
     * narrating as it goes. Returns at once, so JARVIS can say it's on it.
     */
    fun startLive(job: String, hard: Boolean, /** Do what the words alone say how to do without a thought. */ byWords: Boolean = true): String {
        val s = settings.value
        val plain = if (byWords) com.jithish.jarvis.core.PlainWords.parse(job, actions::named) else null
        if (job.isBlank()) return "What should I do?"
        if (!s.liveAgent) return "Live mode is off. Turn it on in Settings, under Live agent."
        JarvisAccessibility.instance ?: run { needs("screen"); return if (com.jithish.jarvis.services.ScreenDoor.stuck(context)) "Android has my Screen access on, but it stopped it. On the page I've opened, turn JARVIS off and on again, then tell me once more."
            else "I need Screen access to work in your apps. I've opened the page: turn on JARVIS there, then tell me again." }
        stopLive(quiet = true)
        // 3.2.0: the plan the owner already has does the hard jobs; the key that's billed apart only when they chose it for every job.
        val mine = set(); val strong = mine.plan?.let { if (s.planDeep.isNotBlank()) com.jithish.jarvis.core.ChatGptPlan.route(s.planDeep, s.planDeepName.ifBlank { s.planDeep }) else it }
        val useAstra = s.openaiKey.isNotBlank() && (s.astraUse == "always" || (s.astraUse == "hard" && hard && strong == null))
        val astra = if (useAstra) com.jithish.jarvis.core.AstraPlanner(s.openaiKey, baseUrl = astraBase) else null
        val freeEyes = (if (hard && strong != null) listOf(strong) else emptyList()) + mine.visionRoutes()
        val planner = astra ?: com.jithish.jarvis.core.BrainPlanner(brain, { if (hard && strong != null) listOf(strong) + mine.routes() else emptyList() }) { freeEyes }
        if (astra == null && mine.routes().isEmpty() && plain?.rest != false) return "I need a brain first: continue with ChatGPT under Connections, or add a free Groq key in Settings."
        val who = s.addressAs.ifBlank { "sir" }
        // Always the current Screen access service: Android can restart it in the middle of a job.
        suspend fun currentEyes(): JarvisAccessibility {
            repeat(75) { i -> JarvisAccessibility.instance?.let { return it }; if (i == 4) android.util.Log.i("JarvisLive", "waiting for screen access to come back"); delay(200) }
            throw com.jithish.jarvis.core.AgentProblem("Screen access was switched off")
        }
        fun eyesNow() = JarvisAccessibility.instance
        fun bar(text: String) { eyesNow()?.showLiveBar(text, false, onStop = { stopLive() }, onYes = {}, onNo = {}, onTalk = if (liveSessionOn) ({ startListening(quiet = true) }) else null, onWords = { submitTyped(it) }, onWriting = { on -> if (on) live?.pause() else live?.resume() }) }
        // The app the owner named, unless it's the one in front already.
        val opener = (com.jithish.jarvis.core.HeadStart.app(lastSaid, actions::named) ?: com.jithish.jarvis.core.HeadStart.app(job, actions::named))
            ?.takeIf { name -> val front = eyesNow()?.frontApp(); front == null || com.jithish.jarvis.core.SettingsPages.of(name) != null || front != (if (name.equals("settings", true)) "com.android.settings" else actions.appPackage(name)) }
        /** How long it was between one step's end and the next one's start. */
        val gaps = mutableListOf<Long>(); var doneAt = 0L
        /** Looking (ms, times) and acting (ms), so a slow job can be told from a slow brain. */
        val spent = LongArray(3)
        // The last look, while nothing has been touched since: the check before "done" needn't read a still screen twice.
        var last: com.jithish.jarvis.core.ScreenView? = null; var lastEyes: JarvisAccessibility? = null; var lookedAt = 0L
        val agent = com.jithish.jarvis.core.LiveAgent(
            planner = planner,
            observe = { picture ->
                val from = android.os.SystemClock.elapsedRealtime(); val eyes = currentEyes(); val since = android.os.SystemClock.uptimeMillis()
                val still = last?.takeIf { !picture && lastEyes === eyes && eyes.sameSince(lookedAt) }
                var view = still ?: eyes.look()
                // Between screens the app window can be briefly empty: look again.
                repeat(15) { if (view.nodes.isEmpty() || view.app.isBlank()) { delay(100); view = currentEyes().look() } }
                // 1.1.0: when an app shows little text (a game, a map, a web page), look at a picture too.
                val wantPicture = picture || (astra == null && freeEyes.isNotEmpty() && view.nodes.count { it.label.isNotBlank() } < 4)
                if (still == null) { spent[0] += android.os.SystemClock.elapsedRealtime() - from; spent[1]++; lookedAt = since; android.util.Log.i("JarvisLive", "look: ${android.os.SystemClock.elapsedRealtime() - from} ms, ${view.nodes.size} things") }
                last = view.takeIf { it.nodes.isNotEmpty() }; lastEyes = eyes
                if (!wantPicture) view else {
                    capturing = true
                    val bmp = try { runCatching { eyes.capture() }.getOrNull() } finally { capturing = false }
                    // Nothing to read and no picture, or a black one: the app keeps its screen to itself.
                    val bare = view.nodes.none { it.label.isNotBlank() }; val shut = bare && android.os.Build.VERSION.SDK_INT >= 30 && (bmp == null || allBlack(bmp))
                    if (shut) android.util.Log.i("JarvisLive", "hidden: ${view.app}")
                    view.copy(image = bmp?.takeIf { !shut }?.let { jpegDataUri(it, 1024) }, hidden = shut)
                }
            },
            act = { step, view ->
                val from = android.os.SystemClock.elapsedRealtime(); last = null; firstMove("first step"); if (doneAt != 0L) gaps += from - doneAt
                if (settings.value.workLight) eyesNow()?.stage?.say(with(com.jithish.jarvis.core.StepWords) { step.beside(view) }, busy = step is com.jithish.jarvis.core.AgentStep.OpenApp || step is com.jithish.jarvis.core.AgentStep.Wait)
                when (step) {
                    is com.jithish.jarvis.core.AgentStep.OpenApp -> actions.run(ToolCall("live", Tools.OPEN_APP, "{\"name\":" + kotlinx.serialization.json.JsonPrimitive(step.name).toString() + "}")).also { currentEyes().arrive(if (step.name.equals("settings", true)) "com.android.settings" else actions.appPackage(step.name), front = astra == null) }
                    else -> currentEyes().agentAct(step, view, settle = astra != null)
                }.also { doneAt = android.os.SystemClock.elapsedRealtime(); spent[2] += doneAt - from }
            },
            confirm = { question ->
                eyesNow()?.showLiveBar(question, true, onStop = {}, onYes = { answerConfirm(true) }, onNo = { answerConfirm(false) })
                val yes = confirm(question, LIVE_ASK, "Yes")
                bar(if (yes) "Going ahead" else "Stopped")
                yes
            },
            narrate = { line ->
                scope.launch {
                    _state.update { it.copy(reply = line) }
                    val st = _state.value
                    // Never talk over the owner: while they're speaking, the update only goes on the bar.
                    if (st.phase == Phase.Listening && st.heard.isNotBlank()) return@launch
                    if (st.phase == Phase.Listening) { listener.stop(); _state.update { it.copy(phase = Phase.Idle, level = 0f) } }
                    if (!speaker.isSpeaking) { configureVoice(); speaker.speak(line) }
                }
            },
            onStep = { n, what -> android.util.Log.i("JarvisLive", "step $n: $what"); bar(what.replaceFirstChar { it.uppercase() }) },
            // 3.3.0: the app you named opens at once; several steps go on one thought; your hand comes first; a message gets a breath.
            opening = opener,
            breath = { settings.value.let { if (it.sendBreath) com.jithish.jarvis.core.Pace.of(it.pace).breathMs else 0L } },
            onBreath = { ms, on ->
                if (ms > 0) { bar("Sending. Say wait to hold it."); on?.let { eyesNow()?.pointAt(it) }; android.util.Log.i("JarvisLive", "breath $ms") }
                if (settings.value.workLight) eyesNow()?.stage?.breath(ms)
            },
            onHand = { on -> android.util.Log.i("JarvisLive", if (on) "yours" else "mine again"); if (on) bar("Yours. I'll go on when you let go."); if (settings.value.workLight) eyesNow()?.stage?.yours(on) },
            onNext = { t -> eyesNow()?.let { e -> e.panel.next(t); if (t.isEmpty() && settings.value.workLight) e.stage.say("Thinking", busy = true) } },
            plain = plain?.let { p -> com.jithish.jarvis.core.PlainJob(p) { name, pkg -> if (name.equals("settings", true)) pkg == "com.android.settings" else if (com.jithish.jarvis.core.SettingsPages.of(name) != null) null /* Which of its pages is in front can't be told from the app. */ else actions.appPackage(name)?.let { it == pkg } } },
            addressAs = who,
            maxSteps = s.liveMaxSteps.coerceIn(5, 90),
            pictures = astra != null,
            // 4.1.0: looks for the next thing itself, and goes on the moment it's there. A screen nothing has happened on isn't read again.
            clock = { android.os.SystemClock.uptimeMillis() }, moved = { eyesNow()?.movedAt ?: android.os.SystemClock.uptimeMillis() },
            glance = { val eyes = currentEyes(); val since = android.os.SystemClock.uptimeMillis(); last?.takeIf { lastEyes === eyes && eyes.sameSince(lookedAt) } ?: eyes.look().also { v -> spent[0] += android.os.SystemClock.uptimeMillis() - since; spent[1]++; lookedAt = since; last = v.takeIf { it.nodes.isNotEmpty() }; lastEyes = eyes } },
            // 3.0.0: one quick yes only for what the owner keeps it for; nothing a page says counts as their words.
            rules = s.askRules, owner = lastSaid.ifBlank { job },
            // 3.2.0: looks once more before it says "done", and asks in the middle of a job without dropping it.
            prove = true,
            wait = { q ->
                val answer = CompletableDeferred<String>(); asked = answer
                android.util.Log.i("JarvisLive", "asks: $q")
                eyesNow()?.showLiveBar(q, true, onStop = {}, onYes = { answer.complete("carry on") }, onNo = { stopLive() }, yesLabel = "Carry on", noLabel = "Stop")
                withContext(Dispatchers.Main) {
                    configureVoice(); _state.update { it.copy(reply = q, phase = Phase.Idle) }; speaker.speak(q)
                    var t = 0; while (speaker.isSpeaking && t < 12_000) { delay(100); t += 100 }
                    if (!answer.isCompleted && hasMicPermission() && !liveSessionOn) startListening(quiet = true)
                }
                val said = withTimeoutOrNull(4 * 60_000L) { answer.await() }
                if (asked === answer) asked = null
                if (said != null) bar("Going on")
                said
            },
        )
        live = agent; lingers++; jobFlag(true); showcase.handOver(); firstMove("shown")
        eyesNow()?.let { e -> scope.launch(Dispatchers.Main) { e.attend(working = true) }; if (s.workLight) e.stage.work(true) }
        bar("JARVIS · ${if (astra != null) "Astra" else "working"} · $job")
        android.util.Log.i("JarvisLive", "start${if (astra != null) " astra" else ""}: $job")
        liveJob = scope.launch {
            // Step out of JARVIS's own voice screen so the agent sees the owner's apps.
            val covered = withContext(Dispatchers.Main) { com.jithish.jarvis.ui.VoiceActivity.current?.let { it.finish(); true } ?: false }
            if (covered) delay(220)
            val outcome = runCatching { agent.run(job) }.getOrElse { if (it is kotlinx.coroutines.CancellationException) com.jithish.jarvis.core.AgentOutcome.Stopped(0) else { android.util.Log.w("JarvisLive", "the job broke off", it); com.jithish.jarvis.core.AgentOutcome.Failed("something went wrong", 0) } }
            astra?.let { a -> val spent = (a.dollars() * 1_000_000).toLong(); if (spent > 0) settings.update { it.copy(astraSpentMicros = it.astraSpentMicros + spent) } }
            val line = outcome.spoken(who); val mineStill = live === agent
            if (mineStill) { live = null; liveJob = null; asked = null; jobFlag(false) }
            lastLiveLog = agent.log
            // How it went stays on the screen for as long as it's said; a job that stopped early says why there, too.
            if (mineStill) { if (outcome is com.jithish.jarvis.core.AgentOutcome.Stopped) { rested(); if (!liveSessionOn) eyesNow()?.hideLiveBar() } else linger(outcome, line, job) }
            if (liveSessionOn) { touchSession(); if (mineStill) sessionBar() }
            android.util.Log.i("JarvisLive", "end: ${outcome::class.simpleName}: $line")
            android.util.Log.i("JarvisLive", "looked ${spent[1]} times in ${spent[0]} ms, acted for ${spent[2]} ms, ${agent.ahead} steps ahead, ${agent.byWords} by the words, ${agent.early} begun early, ${agent.shown} shown, between steps ${gaps.joinToString(" ")}")
            if (outcome !is com.jithish.jarvis.core.AgentOutcome.Stopped || !agent.stopped) {
                configureVoice(); _state.update { it.copy(reply = line, phase = Phase.Idle) }; speaker.speak(line)
            }
        }
        return if (astra != null) "On it, $who. This one goes to Astra." else "On it, $who."
    }

    // ---------- 3.4.0: the light stays from the first moment of a job to the last word about it ----------

    private var lingers = 0
    suspend fun whileTalking() { var t = 0; while (speaker.isSpeaking && t < 15_000) { delay(100); t += 100 } }
    private fun linger(outcome: com.jithish.jarvis.core.AgentOutcome, line: String, job: String) {
        val e = JarvisAccessibility.instance ?: return; val n = lingers; val ok = outcome is com.jithish.jarvis.core.AgentOutcome.Finished
        if (settings.value.workLight) { e.stage.say(if (ok) "Done" else "Stopped here"); e.stage.press() }
        if (!liveSessionOn) { fun close() { lingers++; rested(); e.hideLiveBar() }
            val x = com.jithish.jarvis.services.LivePanel.Button("Close", false) { close() }
            e.panel.next(""); e.panel.show(if (ok) "Done" else line, false, if (outcome is com.jithish.jarvis.core.AgentOutcome.Failed) listOf(com.jithish.jarvis.services.LivePanel.Button("Try again", true) { startLive(job, false) }, x) else listOf(x)) }
        scope.launch(Dispatchers.Main) { delay(if (ok) Showcase.HOLD else 7_000); whileTalking(); if (n == lingers && live == null) { if (!showcase.on) rested(); if (!liveSessionOn && !showcase.on) JarvisAccessibility.instance?.hideLiveBar() } }
    }

    /** Screen access is back after Android let go of it in the middle of a job: the light and the panel come back with it. */
    fun eyesBack(e: JarvisAccessibility) {
        if (live == null) return
        android.util.Log.i("JarvisLive", "screen access is back, going on")
        if (settings.value.workLight) { e.stage.work(true); e.stage.say("Going on", busy = true) }
        e.showLiveBar("Going on", false, onStop = { stopLive() }, onYes = {}, onNo = {}, onWords = { submitTyped(it) }, onWriting = { on -> if (on) live?.pause() else live?.resume() })
    }

    /** Kept while a job runs, so JARVIS can tell when Android closed it in the middle of one. Only the time, never the job. */
    private fun jobFlag(on: Boolean) { context.getSharedPreferences("live_job", Context.MODE_PRIVATE).edit().putLong("since", if (on) System.currentTimeMillis() else 0L).apply() }
    private fun closedMidJob() {
        val since = context.getSharedPreferences("live_job", Context.MODE_PRIVATE).getLong("since", 0L); if (since == 0L) return; jobFlag(false)
        if (System.currentTimeMillis() - since > 20 * 60_000L) return
        android.util.Log.i("JarvisLive", "closed in the middle of a job")
        postHeadsUp("Android closed me in the middle of a job. Under Check-up, let me run without battery limits, and then ask me again.")
    }

    /** 3.3.0: the owner's hand is on the screen while a job runs: JARVIS gives way at once. */
    fun handOnScreen() { live?.touched() }
    /** An app opened while the owner was still talking, once for each time they talk. */
    private var openedEarly = false

    /** What the job in hand is waiting for the owner to say. */
    @Volatile private var asked: CompletableDeferred<String>? = null
    /** The job is over: the light goes out, and JARVIS stops listening to every change on the screen. */
    private fun rested() { val e = JarvisAccessibility.instance ?: return; e.stage.work(false); scope.launch(Dispatchers.Main) { if (live == null && !e.stage.written) e.attend(working = false) } }

    // ---------- 1.1.0: live session, like Skydive on a Mac ----------

    /** True while JARVIS keeps listening and acting, with no wake word needed between requests. */
    @Volatile var liveSessionOn = false; private set
    private var sessionJob: Job? = null
    @Volatile private var sessionLastActivity = 0L
    @Volatile private var sessionErrors = 0
    private var lastLiveLog: List<String> = emptyList()

    private fun touchSession() { sessionLastActivity = System.currentTimeMillis() }

    private fun sessionBar() {
        val heard = _state.value.heard
        JarvisAccessibility.instance?.showLiveBar(
            if (live != null) "JARVIS · working" else "JARVIS Live · listening${if (heard.isNotBlank()) ": $heard" else ""}",
            false, onStop = { endLiveSession() }, onYes = {}, onNo = {}, stopLabel = "End", onTalk = { startListening(quiet = true) },
        )
    }

    fun toggleLiveSession() { if (liveSessionOn) endLiveSession() else startLiveSession() }

    /**
     * Starts a live session: JARVIS listens all the time, does jobs in your apps while you keep
     * talking, reacts to "stop", "hold on" and "go back" at once, and ends after 10 quiet minutes.
     */
    fun startLiveSession(): Boolean {
        if (!hasMicPermission()) { notice("Live sessions need the microphone. Open JARVIS and allow it."); return false }
        if (liveSessionOn) return true
        liveSessionOn = true
        sessionErrors = 0
        touchSession()
        android.util.Log.i("JarvisLive", "session start")
        sessionBar()
        scope.launch { configureVoice(); speaker.speak("Live, ${settings.value.addressAs.ifBlank { "sir" }}. I'm listening.") }
        sessionJob?.cancel()
        sessionJob = scope.launch {
            var idleSince = 0L
            while (liveSessionOn) {
                delay(300)
                if (live == null && System.currentTimeMillis() - sessionLastActivity > 10 * 60_000) { endLiveSession(); break }
                if (sessionErrors >= 6) { notice("I couldn't keep listening, so I ended the live session."); endLiveSession(quiet = true); break }
                val st = _state.value
                val free = st.phase == Phase.Idle && !speaker.isSpeaking && st.confirm == null && !wakeMicOpen && turnJob?.isActive != true
                if (!free) { idleSince = 0L; continue }
                if (idleSince == 0L) { idleSince = System.currentTimeMillis(); continue }
                if (System.currentTimeMillis() - idleSince < 500) continue
                idleSince = 0L
                startListening(quiet = true)
                if (live == null) sessionBar()
            }
        }
        return true
    }

    fun endLiveSession(quiet: Boolean = false) {
        if (!liveSessionOn) return
        liveSessionOn = false
        sessionJob?.cancel(); sessionJob = null
        stopLive(quiet = true)
        listener.stop()
        _state.update { it.copy(phase = Phase.Idle, level = 0f) }
        JarvisAccessibility.instance?.hideLiveBar()
        android.util.Log.i("JarvisLive", "session end")
        if (!quiet) scope.launch { configureVoice(); speaker.speak("Ending the live session, ${settings.value.addressAs.ifBlank { "sir" }}.") }
    }

    /** Reflexes: short commands handled on the phone at once, with no brain in the way. */
    private fun reflex(text: String): Boolean {
        val r = com.jithish.jarvis.core.Reflex.parse(text) ?: return false
        val agent = live
        if (!liveSessionOn && agent == null) return false
        val who = settings.value.addressAs.ifBlank { "sir" }
        touchSession()
        fun say(line: String) { scope.launch { configureVoice(); _state.update { it.copy(reply = line, phase = Phase.Idle) }; speaker.speak(line) } }
        android.util.Log.i("JarvisLive", "reflex ${r::class.simpleName}")
        when (r) {
            com.jithish.jarvis.core.Reflex.EndSession -> if (liveSessionOn) endLiveSession() else { stopLive(); }
            com.jithish.jarvis.core.Reflex.Stop -> if (agent != null) stopLive() else say("Standing by, $who.")
            com.jithish.jarvis.core.Reflex.Pause -> if (agent != null) { agent.pause(); say("Holding, $who.") } else say("Standing by, $who.")
            com.jithish.jarvis.core.Reflex.Resume -> if (agent != null) { agent.resume(); say("Carrying on.") } else say("Nothing to carry on with, $who.")
            com.jithish.jarvis.core.Reflex.Recap -> say(com.jithish.jarvis.core.Reflex.recap(agent?.log ?: lastLiveLog, who))
            is com.jithish.jarvis.core.Reflex.Speed -> { val now = com.jithish.jarvis.core.Pace.of(settings.value.pace); val to = if (r.up) now.quicker() else now.slower()
                settings.update { it.copy(pace = to.name.lowercase()) }; say(if (to == now) "That's as ${if (r.up) "fast" else "calm"} as I go, $who." else if (r.up) "Quicker, $who." else "Slower, $who.") }
            is com.jithish.jarvis.core.Reflex.Do -> {
                val eyes = JarvisAccessibility.instance ?: run { say("I need Screen access for that."); return true }
                scope.launch {
                    val view = withContext(Dispatchers.Main) { eyes.snapshot() }
                    eyes.agentAct(r.step, view)
                    agent?.tell("The owner just had me ${r.step.short()} myself; carry on from the new screen.")
                }
                _state.update { it.copy(reply = r.reply, phase = Phase.Idle) }
                sounds.play(Sounds.Cue.Yes)
            }
        }
        return true
    }

    /** Stops the live job at once (the Stop button, "stop", or a tap on the reactor). */
    fun stopLive(quiet: Boolean = false) {
        if (!quiet) learner.stopJob()
        val a = live ?: return
        a.stop()
        live = null; asked?.cancel(); asked = null; rested(); jobFlag(false)
        liveJob?.cancel(); liveJob = null
        _state.value.confirm?.answer?.complete(false)
        lastLiveLog = a.log
        if (liveSessionOn) sessionBar() else JarvisAccessibility.instance?.hideLiveBar()
        android.util.Log.i("JarvisLive", "stopped")
        if (!quiet) scope.launch { speaker.stop(); configureVoice(); speaker.speak("Stopped, ${settings.value.addressAs.ifBlank { "sir" }}.") }
    }

    suspend fun welcomeHomeText(): String {
        val s = settings.value
        settings.update { it.copy(lastWelcomeMs = System.currentTimeMillis(), lastAwayMs = 0) }
        val (missed, who) = com.jithish.jarvis.services.NotificationReader.instance?.whileAway() ?: (0 to emptyList())
        val now = java.time.ZonedDateTime.now()
        val fmt = java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH)
        val next = withContext(Dispatchers.IO) { sensors.events().orEmpty() }
            .filter { !it.allDay && it.startMillis > System.currentTimeMillis() }.minByOrNull { it.startMillis }
            ?.let { "${it.title} at ${fmt.format(java.time.Instant.ofEpochMilli(it.startMillis).atZone(now.zone))}" }
        var tvOn = false
        if (s.homecomingTv && tv.spot().known) tvOn = withTimeoutOrNull(12_000) { tv.quietOn() } == true
        return Homecoming.welcome(now.hour, s.addressAs, missed, who, next, tvOn)
    }

    /** True when the owner's TV, computer or OpenJarvis server answers on this network: then they're home. */
    private suspend fun atHome(): Boolean = withContext(Dispatchers.IO) {
        val s = settings.value
        val targets = buildList {
            Lan.parse(s.tvAddress, 80)?.let { add(it) }
            Lan.parse(s.pcAddress, PcLink.DEFAULT_PORT)?.let { add(it) }
            if (s.customFirst) s.customBaseUrl.substringAfter("://").substringBefore("/").let { hp ->
                val host = hp.substringBefore(":"); val port = hp.substringAfter(":", "").toIntOrNull() ?: OpenJarvisLink.DEFAULT_PORT
                if (Lan.isLocal(host)) add(host to port)
            }
        }
        targets.any { (h, p) -> runCatching { java.net.Socket().use { it.connect(java.net.InetSocketAddress(h, p), 1200) }; true }.getOrDefault(false) }
    }

    /** Watches Wi-Fi: leaving marks the time, coming back to the home network gives the welcome. */
    private fun homeWatch() {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java) ?: return
        // 4.1.0: from Wi-Fi to mobile data, or out of a lift: the brains are asked again at once, on a new line.
        runCatching { cm.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
            private var first = true
            override fun onAvailable(network: android.net.Network) { if (first) { first = false; return }; scope.launch(Dispatchers.IO) { brain.online() } }
            override fun onLost(network: android.net.Network) { first = false }
        }) }
        val req = android.net.NetworkRequest.Builder().addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI).build()
        runCatching {
            cm.registerNetworkCallback(req, object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onLost(network: android.net.Network) {
                    if (settings.value.lastAwayMs == 0L) settings.update { it.copy(lastAwayMs = System.currentTimeMillis()) }
                }
                override fun onAvailable(network: android.net.Network) {
                    scope.launch {
                        delay(4000)
                        val s = settings.value
                        if (!s.homecoming || !Homecoming.arrived(System.currentTimeMillis(), s.lastAwayMs, s.lastWelcomeMs)) return@launch
                        if (!atHome()) return@launch
                        android.util.Log.i("JarvisHome", "arrived home")
                        val st = _state.value
                        val audio = context.getSystemService(AudioManager::class.java)
                        val quiet = audio.ringerMode != AudioManager.RINGER_MODE_NORMAL || audio.mode != AudioManager.MODE_NORMAL
                        if (st.phase != Phase.Idle || st.confirm != null) return@launch
                        val text = welcomeHomeText()
                        if (quiet || !s.speakReplies) postHeadsUp(text) else { configureVoice(); _state.update { it.copy(reply = text) }; speaker.speak(text) }
                    }
                }
            })
        }
    }

    private val announceBuffer = mutableListOf<String>()
    private var announceJob: Job? = null

    /**
     * 0.8.0: a call or message arrived. JARVIS says who it's from, like a butler at the door,
     * when it's idle and the phone isn't on silent. Bank apps and codes are never read out.
     */
    fun onNotification(n: Incoming) {
        val s = settings.value
        val isCall = n.category == "call"
        if (isCall && !s.announceCalls) return
        if (!isCall && !s.announceMessages) return
        if (!s.speakReplies) return
        val unlocked = !sensors.locked()
        val line = Announcer.line(n, s.addressAs, s.announceText, unlocked) ?: return
        scope.launch {
            if (isCall) { sayAnnouncement(line); return@launch }
            announceBuffer += line
            announceJob?.cancel()
            announceJob = scope.launch {
                delay(1800)
                val text = Announcer.batch(announceBuffer.toList(), s.addressAs)
                announceBuffer.clear()
                if (text != null) sayAnnouncement(text)
            }
        }
    }

    private fun sayAnnouncement(text: String) {
        val st = _state.value
        val audio = context.getSystemService(AudioManager::class.java)
        val quietTime = audio.ringerMode != AudioManager.RINGER_MODE_NORMAL || audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION
        if (st.phase != Phase.Idle || st.confirm != null || quietTime) return
        android.util.Log.i("JarvisAnnounce", "announcing")
        configureVoice()
        _state.update { it.copy(reply = text) }
        speaker.speak(text)
    }

    /** A routine JARVIS offered a moment ago; a "yes" runs it. */
    private var pendingHabit: Pair<Habit, Long>? = null

    /** Hides JARVIS's own glow and orb for a moment, so they're not in a picture of the screen. */
    @Volatile private var capturing = false

    /**
     * "What's this?" about the screen: reads its text and, on Android 11+, takes a picture of it
     * for the vision brain. Only when the owner asks, and it never acts on what it sees.
     */
    fun screenSense(question: String, translateTo: String? = null) {
        val svc = JarvisAccessibility.instance
        if (svc == null) { runTurn(question) { onText, onStatus -> jarvis.handle(question, history.toList(), onText, onStatus) }; return }
        if (settings.value.voiceId && voiceIds.profile != null && voiceGate.strangerTalking) {
            runTurn(question) { onText, _ -> val t = "Your screen is private, so I'll only look when my owner asks."; onText(t); Turn(t, emptyList(), "phone", failed = true) }
            return
        }
        if (VoiceActivity.current == null) svc.frontApp()?.let(com.jithish.jarvis.core.HandsOff::name)?.let { n -> onPhone(question, "screen") { com.jithish.jarvis.core.HandsOff.why(n) }; return }
        listener.stop(); cancelTurn(); speaker.stop()
        val ask = when {
            translateTo != null -> "Translate what's on my screen into $translateTo. Give only the translation of the main text."
            QuickCommands.parse(question) is QuickCommands.Quick.ThisThing -> "What's this on my screen? Explain it briefly and tell me if anything needs my attention."
            else -> question
        }
        runTurn(question) { onText, onStatus ->
            onStatus("Looking at your screen")
            withContext(Dispatchers.Main) { VoiceActivity.current?.finish() }
            if (VoiceActivity.current != null) delay(450)
            val text = withContext(Dispatchers.Main) { svc.screenText() }.orEmpty()
            capturing = true
            withContext(Dispatchers.Main) { FloatingOrb.setVisibleForCapture(false); FloatingPerson.visible(false); com.jithish.jarvis.services.TalkCard.visible(false); com.jithish.jarvis.services.SiriGlow.update(context, false, Phase.Idle, 0f, "") }
            delay(300)
            val bmp = runCatching { svc.capture() }.getOrNull()
            capturing = false
            withContext(Dispatchers.Main) { FloatingOrb.setVisibleForCapture(true); FloatingPerson.visible(true); com.jithish.jarvis.services.TalkCard.visible(true) }
            val uri = bmp?.let { jpegDataUri(it) }
            val vision = settings.value.brain().visionRoutes().isNotEmpty()
            if (uri != null && vision) jarvis.see(ask, uri, onText, onStatus, screenText = text)
            else jarvis.handle(ask, emptyList(), onText, onStatus, shown = Tools.READ_SCREEN to text.take(5000))
        }
    }

    /** For the screen_sense tool: the screen's text, plus what the vision brain sees in a picture of it. */
    suspend fun describeScreen(question: String): String {
        val svc = JarvisAccessibility.instance ?: return "Screen access is off. Turn it on in Settings, under Screen sense."
        withContext(Dispatchers.Main) { svc.frontApp() }?.let(com.jithish.jarvis.core.HandsOff::name)?.let { return com.jithish.jarvis.core.HandsOff.why(it) }
        val text = withContext(Dispatchers.Main) { svc.screenText() }.orEmpty()
        capturing = true
        withContext(Dispatchers.Main) { FloatingOrb.setVisibleForCapture(false); FloatingPerson.visible(false); com.jithish.jarvis.services.TalkCard.visible(false) }
        delay(250)
        val bmp = runCatching { svc.capture() }.getOrNull()
        capturing = false
        withContext(Dispatchers.Main) { FloatingOrb.setVisibleForCapture(true); FloatingPerson.visible(true); com.jithish.jarvis.services.TalkCard.visible(true) }
        val seen = bmp?.let { jpegDataUri(it) }?.let { runCatching { jarvis.describe(question.ifBlank { "What's on this screen?" }, it) }.getOrNull() }
        return buildString {
            appendLine("Screen text:"); appendLine(text.take(5000))
            if (seen != null) { appendLine(); appendLine("What the screen shows: $seen") }
        }.trim()
    }

    private fun jpegDataUri(bmp: android.graphics.Bitmap, maxSide: Int = 1280): String {
        val scale = minOf(1f, maxSide.toFloat() / maxOf(bmp.width, bmp.height))
        val small = if (scale < 1f) android.graphics.Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
        val out = java.io.ByteArrayOutputStream()
        small.compress(android.graphics.Bitmap.CompressFormat.JPEG, 78, out)
        return "data:image/jpeg;base64," + android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
    }

    /** The orb or a wave woke JARVIS by hand: listen over whatever is on screen. */
    fun wakeByHand(proof: Boolean) {
        if (proof) { voiceGate.onOwnerProof(); _state.update { it.copy(guarded = false) } }
        val st = _state.value
        if (st.confirm != null) return
        if (st.phase != Phase.Idle) {
            // 4.0.1: he was still busy with something begun on another screen, and nothing shows here yet: the tap begins a talk here.
            val here = live != null || overTalk.value || activityVisible || voiceScreenVisible
            stopAll(); if (here) return
        }
        if (!activityVisible && !voiceScreenVisible) {
            if (!stayOver()) showVoiceScreen()
            // Only Android itself may ask for the microphone; its question comes up over the app that's open.
            else if (!hasMicPermission() && com.jithish.jarvis.services.TalkDoor.ask(context, Manifest.permission.RECORD_AUDIO)) return
        }
        chime()
        scope.launch { delay(150); startListening() }
    }

    /** 0.7.0: a wave wakes JARVIS; a swipe changes the song. */
    // ---------- 0.9.0: the hologram workbench ----------

    /** What the workbench shows; the screen animates towards it. */
    data class WorkbenchView(
        val modelId: String = "drone",
        val exploded: Boolean = false,
        val spin: Boolean = true,
        /** Extra turn asked for by voice, in degrees. */
        val turn: Float = 0f,
        val zoom: Float = 1f,
        /** Bumped on "reset" so the screen clears its own drag and pinch. */
        val resets: Int = 0,
        // 1.1.0: hands in the air
        val airYaw: Float = 0f,
        val airPitch: Float = 0f,
        val airZoom: Float = 1f,
        val grabbed: Boolean = false,
    )
    private val _workbench = MutableStateFlow(WorkbenchView())
    val workbench: StateFlow<WorkbenchView> = _workbench.asStateFlow()
    @Volatile var workbenchOpen = false

    // ---------- 3.0.0: the TV ----------

    /** Finds, wakes, pairs and works the TV (see TvRoom and core's TvPilot). */
    val tv = TvRoom(context, settings, who = { settings.value.addressAs.ifBlank { "sir" } }, sound = { t -> speaker.asSound(t) }, status = { line -> if (_state.value.phase == Phase.Thinking) _state.update { it.copy(status = line) } })

    init { tv.webBase = { webLookupBase } }

    suspend fun tvTool(action: String, value: String): String = tv.order(com.jithish.jarvis.core.TvOrder(action, value))

    // ---------- 3.0.0: the owner's other apps ----------

    val apps: AppDock by lazy { AppDock(context, store, settings, scope, made = { made(it) }, live = { job -> withContext(Dispatchers.Main) { startLive(job, false) } },
        ask = { q -> set().plan?.let { p -> (brain.complete(listOf(Msg.user(q)), emptyList(), {}, only = listOf(p)) as? BrainResult.Ok)?.let { "ChatGPT says: ${it.text}" } } ?: "Failed: your ChatGPT plan isn't answering just now." },
        notice = { line -> scope.launch(Dispatchers.Main) { if (activityVisible) notice(line) else postHeadsUp(line) } }) }

    // ---------- 3.0.0: what's missing, and the page to put it right ----------

    /** Opens the page where the owner can give JARVIS what it lacks: a permission's own question, or Screen access. */
    fun needs(what: String, open: Boolean = true) {
        android.util.Log.i("JarvisNeeds", what)
        if (!open) { notice("Screen access is off for JARVIS. Turn it on in Settings, under Check-up."); return }
        scope.launch(Dispatchers.Main) {
            if (what == "screen") {
                delay(700); com.jithish.jarvis.services.ScreenDoor.open(context)
                return@launch
            }
            if (activityVisible) _events.tryEmit(UiEvent.Permission(what))
            // 4.0.1: Android's own question comes up over the app that's open.
            else if (canStayOver() && com.jithish.jarvis.services.SiriGlow.allowed(context) && com.jithish.jarvis.services.TalkDoor.ask(context, what)) stayOver()
            else runCatching { context.startActivity(Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_PERMISSION, what).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
        }
    }

    /** Runs one quick yes for the few things that need it, whoever asks: the brain's tools, connected apps, a mission. */
    private suspend fun ask(question: String): Boolean = confirm(question, "", "Yes")

    // ---------- 3.0.0: orders for later ----------

    fun laterTool(ask: String, whenText: String, minutes: Int?): String {
        if (ask.isBlank()) return "What should I do then?"
        val now = java.time.ZonedDateTime.now()
        val at = com.jithish.jarvis.core.Reminders.whenFrom(whenText, minutes, now) ?: return "When should I do that? Say a time, like at 6 pm or in 20 minutes."
        return LaterAlarms.add(context, at, ask)
    }

    /** The time has come: do it, say what came of it, and keep it for the next unlock if the phone is locked. */
    fun runLater(o: LaterOrder) {
        android.util.Log.i("JarvisLater", "running: ${o.ask}")
        val awake = context.getSystemService(android.os.PowerManager::class.java).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "jarvis:later").apply { acquire(120_000) }
        scope.launch {
            try {
                val missed = System.currentTimeMillis() - o.at
                val text = if (o.at > 0 && missed > 60 * 60_000) "I couldn't do \"${o.ask}\" at its time, because the phone was off. Tell me if you still want it."
                    else { lastSaid = o.ask; withContext(Dispatchers.Default) { withTimeoutOrNull(90_000) { jarvis.handle(o.ask, emptyList(), {}, {}).reply } ?: "I couldn't finish \"${o.ask}\" in time." } }
                if (text.contains("unlock your phone", true)) { held += o; postHeadsUp("It's time for \"${o.ask}\". Unlock the phone and I'll do it."); return@launch }
                addLine(false, text, "kept for later"); postHeadsUp(text)
                val am = context.getSystemService(AudioManager::class.java)
                if (am.ringerMode == AudioManager.RINGER_MODE_NORMAL && am.mode == AudioManager.MODE_NORMAL) { var waited = 0; while ((_state.value.phase != Phase.Idle || speaker.isSpeaking) && waited < 30_000) { delay(500); waited += 500 }; tell(text) }
            } finally { runCatching { awake.release() } }
        }
    }

    /** Orders whose time came while the phone was locked. */
    private val held = java.util.concurrent.CopyOnWriteArrayList<LaterOrder>()
    private fun runHeld() { val l = held.toList(); held.clear(); l.filter { System.currentTimeMillis() - it.at < 3 * 3600_000 }.forEach { scope.launch { delay(1500); runLater(it.copy(at = System.currentTimeMillis())) } } }

    // ---------- 3.0.0: knowing the owner ----------

    /** What was just learnt, shown for a moment so the owner sees it and can put it right. */
    private val _learnt = MutableStateFlow("")
    val learnt: StateFlow<String> = _learnt.asStateFlow()

    private fun learnFrom(text: String) {
        val s = settings.value
        if (!s.learn || PrivacyFilter(s.privateWords).reason(text) != null) return
        val said = mutableListOf<String>()
        for (l in com.jithish.jarvis.core.Learn.from(text)) when (l) {
            is com.jithish.jarvis.core.Learnt.About -> { val was = memory.all.size; val f = memory.add(l.text, l.kind, "told", l.subject); if (f != null && (memory.all.size != was || f.savedAt > System.currentTimeMillis() - 2000)) said += f.text }
            is com.jithish.jarvis.core.Learnt.Person -> { life.rememberPerson(l.name, l.relation, "", l.birthday)?.let { said += LifeMemory.describe(it) } }
            is com.jithish.jarvis.core.Learnt.Name -> if (s.ownerName != l.name) { settings.update { it.copy(ownerName = l.name) }; said += "Your name: ${l.name}" }
        }
        // Asked for shorter or longer answers twice in a week: that's how they like them.
        val want = com.jithish.jarvis.core.Learn.length(text)
        if (want != 0) {
            val now = System.currentTimeMillis(); val hits = (store.get(LENGTH_KEY).orEmpty().split(',').mapNotNull { it.toLongOrNull() }.filter { now - kotlin.math.abs(it) < 7 * 24 * 3600_000L && (it > 0) == (want > 0) } + now * want)
            store.put(LENGTH_KEY, hits.joinToString(","))
            if (hits.size >= 2) memory.add(if (want < 0) "Likes short answers" else "Likes answers with detail", "way", "noticed", "length")?.let { if (it.savedAt > now - 2000) said += it.text }
        }
        if (said.isEmpty()) return
        saveMemory(); saveLife()
        android.util.Log.i("JarvisKnow", "learnt ${said.size}")
        val line = "Remembered: ${said.joinToString("; ")}"
        _learnt.value = line
        scope.launch { delay(6000); if (_learnt.value == line) _learnt.value = "" }
    }

    /** Looks back over recent talks for lasting things, now and then, when nothing else is going on. */
    private suspend fun lookBack() {
        val s = settings.value; val now = System.currentTimeMillis()
        if (!s.learn || !s.learnFromTalks || !s.lifeMemory || !s.hasCloudKey) return
        val last = store.get(LOOKBACK_KEY)?.toLongOrNull() ?: 0L
        val fresh = life.data.episodes.filter { it.at > last }
        if (fresh.size < 8 || now - last < 6 * 3600_000L) return
        store.put(LOOKBACK_KEY, now.toString())
        val r = brain.complete(listOf(Msg.system(com.jithish.jarvis.core.Distil.system(memory.all.map { it.text })), Msg.user(com.jithish.jarvis.core.Distil.talk(fresh))), emptyList(), {}, temperature = 0.2, unasked = true)
        val found = (r as? BrainResult.Ok)?.let { com.jithish.jarvis.core.Distil.parse(it.text) }.orEmpty()
        val was = memory.all.size
        withContext(Dispatchers.Main) { found.forEach { memory.add(it.text, it.kind, "noticed", it.subject) }; if (memory.all.size != was) saveMemory() }
        android.util.Log.i("JarvisKnow", "looked back: ${memory.all.size - was} new")
    }

    // ---------- 3.1.0: what the learner needs from here ----------

    val learner by lazy { Learner(this, context, store, scope) }
    // ---------- 3.2.0: writing on the screen, and the interpreter ----------

    /** Carries out an order for the glass, from the owner's words or the brain's tool. */
    suspend fun ink(o: com.jithish.jarvis.core.InkTalk.Order): String {
        val eyes = JarvisAccessibility.instance ?: return "Screen access is off, so I can't write on the screen."
        return when (o) {
            com.jithish.jarvis.core.InkTalk.Order.Wipe -> withContext(Dispatchers.Main) { eyes.wipeInk(); "All clear." }
            is com.jithish.jarvis.core.InkTalk.Order.Put -> { withContext(Dispatchers.Main) { VoiceActivity.current?.finish() }; if (o.ink.target.isNotBlank()) delay(350); runCatching { eyes.draw(o.ink) }.getOrElse { android.util.Log.w("JarvisStage", "drawing failed", it); "I couldn't draw that." } }
        }
    }

    /** 3.2.0: the keyboard in the air. */
    val airKeys by lazy { com.jithish.jarvis.services.AirKeyboard(context, this) }
    fun openAir() { val said = airKeys.open(); if (!airKeys.open) notice(said) }
    /** Names the owner has told JARVIS, so the keyboard can offer them. They stay on the phone. */
    internal fun airNames(): List<String> = memory.all.flatMap { it.text.split(Regex("[^\\p{L}']+")) }.filter { it.length > 2 && it[0].isUpperCase() }.distinct().take(300)
    internal fun screenOn() = context.getSystemService(android.os.PowerManager::class.java).isInteractive && !sensors.locked()

    val interpreter by lazy {
        InterpretRoom(context, scope, this, com.jithish.jarvis.core.Interpreter(brain = { system, text ->
            when (val r = brain.complete(listOf(Msg.system(system), Msg.user(text)), emptyList(), {}, temperature = 0.2)) {
                is BrainResult.Ok -> r.text
                is BrainResult.AllBusy -> { interpretWhy = "Every brain is busy for a moment. Try again shortly."; null }
                BrainResult.NoKeys -> { interpretWhy = "I need a brain to translate with. Under Connections, continue with ChatGPT, or add a free key in Settings."; null }
            }
        }, why = { interpretWhy }, private = { t -> if (settings.value.keepPrivateOnPhone) PrivacyFilter(settings.value.privateWords).reason(t) else null }))
    }
    @Volatile private var interpretWhy = ""
    fun openInterpreter() {
        if (activityVisible) _events.tryEmit(UiEvent.Interpret)
        else runCatching { context.startActivity(Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_INTERPRET, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
    }
    internal fun quiet() = speaker.stop()
    internal val talking: Boolean get() = speaker.isSpeaking
    /** Says it at once, whatever the other settings; false when there's no voice for it. */
    internal fun sayOut(text: String): Boolean { configureVoice(); return speaker.speak(text) }

    internal val idle: Boolean get() = _state.value.phase == Phase.Idle && _state.value.confirm == null && live == null && !speaker.isSpeaking
    internal suspend fun act(c: ToolCall): String = toolRunner.run(c)
    internal suspend fun think(text: String, onText: (String) -> Unit, onStatus: (String) -> Unit, ready: List<ToolCall>?) = jarvis.handle(text, history.toList(), onText, onStatus, ready = ready)
    internal fun isContact(name: String) = actions.isContact(name)
    internal fun isApp(name: String) = actions.isApp(name)
    internal suspend fun openPackage(pkg: String) = actions.openPackage(pkg)
    /** The owner's own words for a job JARVIS carries on by eye. */
    internal fun ownerAsked(words: String) { lastSaid = words }
    internal fun keepWay(text: String): Long? = memory.add(text, "way", "told")?.id.also { saveMemory() }
    /** Says a question nobody asked for yet, then listens for the answer. */
    internal fun askAloud(line: String) { stayOver(); tell(line); scope.launch { delay(400); var t = 0; while (speaker.isSpeaking && t < 12_000) { delay(150); t += 150 }; if (_state.value.phase == Phase.Idle && hasMicPermission()) startListening(quiet = true) } }
    /** Who still waits: [count] for the notification, which anyone may see; [aloud] with names only when the phone is open. */
    internal fun follow(count: String, aloud: String?) {
        if (aloud != null && activityVisible) notice(aloud) else postHeadsUp(count, MainActivity.EXTRA_REPLIES)
        val audio = context.getSystemService(AudioManager::class.java)
        if (aloud != null && settings.value.speakReplies && settings.value.headsUps && audio.ringerMode == AudioManager.RINGER_MODE_NORMAL && audio.mode == AudioManager.MODE_NORMAL && !audio.isMusicActive) tell(aloud)
    }

    /** Work started from a page that should finish even when the page is left. */
    fun go(work: suspend () -> Unit) { scope.launch { work() } }

    fun show(e: UiEvent) { _events.tryEmit(e) }

    /** Something the owner says or types about themselves on the page: always kept, in their words when no pattern fits. */
    fun tellAboutMe(text: String) {
        val t = text.trim(); if (t.length < 3) return
        val was = memory.all.size to life.people.size; val name = settings.value.ownerName
        learnFrom(t)
        if (was == memory.all.size to life.people.size && name == settings.value.ownerName) {
            val now = System.currentTimeMillis(); if (memory.add(t.replace(Regex("^(?:jarvis[, ]+)?(?:please )?remember (?:that )?", RegexOption.IGNORE_CASE), "").replaceFirstChar { it.uppercase() })?.let { it.savedAt >= now } == true) { _learnt.value = "Remembered" }
            saveMemory()
        }
    }

    fun aboutMe(): String = com.jithish.jarvis.core.Insight.spoken(memory, life, java.time.ZonedDateTime.now())
    fun editFact(id: Long, text: String) { memory.edit(id, text); saveMemory() }
    fun confirmFact(id: Long) { memory.confirm(id); saveMemory() }

    /** "That was me": the voice check got it wrong, so it learns, and everything is open again. Only on an unlocked phone. */
    fun itsMe() { if (sensors.locked()) return; voiceIds.itsMe(); voiceGate.onOwnerProof(); _state.update { it.copy(guarded = false) } }

    // ---------- 3.0.0: the check-up ----------

    /** One line of the check-up, with what puts it right. */
    data class Check(val name: String, val ok: Boolean, val line: String, /** "screen", "notifications", "overlay", "battery", "brain", "tv", "wake", or a permission's name. */ val fix: String, val must: Boolean = true)

    fun checkUp(): List<Check> {
        fun may(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
        val s = settings.value
        return listOf(
            Check("Hearing you", may(Manifest.permission.RECORD_AUDIO), if (may(Manifest.permission.RECORD_AUDIO)) "The microphone is mine to use." else "Without the microphone I can't hear you.", Manifest.permission.RECORD_AUDIO),
            Check("Thinking", s.hasCloudKey || s.offlineEnabled, if (s.hasCloudKey) "I have a brain in the cloud." else if (s.offlineEnabled) "I think on the phone only; a free cloud key makes me much quicker." else "I need one free key to think with.", "brain"),
            Check("Working in your apps", JarvisAccessibility.instance != null, if (JarvisAccessibility.instance != null) "I can see and work any app you ask me to." else "This is the big one: without Screen access I can't send messages or do jobs in your apps.", "screen"),
            Check("Seeing your notifications", com.jithish.jarvis.services.NotificationReader.instance != null, if (com.jithish.jarvis.services.NotificationReader.instance != null) "I can tell you who wrote, and answer them." else "Lets me tell you who wrote, and answer without opening anything.", "notifications"),
            Check("Contacts", may(Manifest.permission.READ_CONTACTS), if (may(Manifest.permission.READ_CONTACTS)) "I know who's who." else "So \"call Amma\" finds Amma.", Manifest.permission.READ_CONTACTS),
            Check("Calling", may(Manifest.permission.CALL_PHONE), if (may(Manifest.permission.CALL_PHONE)) "I dial by myself." else "So I can dial by myself.", Manifest.permission.CALL_PHONE),
            Check("Coming to the front", Settings.canDrawOverlays(context), if (Settings.canDrawOverlays(context)) "I can open apps for you from anywhere." else "So I can open apps for you while another app is on screen.", "overlay"),
            Check("Staying awake", context.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName), if (context.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)) "Android leaves me running." else "Android may stop me to save battery.", "battery"),
            Check("Phone settings", Settings.System.canWrite(context), if (Settings.System.canWrite(context)) "I can set the brightness and rotation." else "For the brightness and rotation.", "write", must = false),
            Check("Calendar", apps.calendarAllowed(), if (apps.calendarAllowed()) "I can read and write your calendar." else "To read your days and add events.", "calendar", must = false),
            // 3.7.0
            desk.missing().let { l -> Check("Front desk", l.isEmpty() && desk.rules.value.on, if (l.isEmpty()) (if (desk.rules.value.on) "I talk to customers whose call nobody took." else "Set up, and switched off.") else "Lets me talk to customers whose call nobody took.", "desk", must = false) },
            Check("Your TV", tv.spot().known && (s.tvSimpleIp || s.tvGtvPin.isNotBlank() || s.tvCode.isNotBlank()), if (tv.spot().known) s.tvName.ifBlank { "Set up." } else "Not set up yet.", "tv", must = false),
        )
    }

    // ---------- 2.0.0: 3D studio, missions, routines and documents ----------

    val studio = StudioRoom(context) { line -> scope.launch(Dispatchers.Main) { tell(line) } }
    @Volatile var studioOpen = false

    /** How the open model is looked at. */
    data class StudioPose(val solid: Boolean = true, val apart: Boolean = false, val walking: Boolean = false, val x: Float = 0f, val z: Float = 0f, val look: Float = 0f, val tilt: Float = 0f)
    data class StudioAsk(val pick: Boolean, val kind: com.jithish.jarvis.core.StudioKind?, val n: Long = System.nanoTime())
    private val _studioView = MutableStateFlow(StudioPose())
    val studioView: StateFlow<StudioPose> = _studioView.asStateFlow()
    private val _studioAsk = MutableStateFlow<StudioAsk?>(null)
    val studioAsk: StateFlow<StudioAsk?> = _studioAsk.asStateFlow()
    fun studioAsked() { _studioAsk.value = null }

    /** Opens the studio, from any app; with [pick] the owner's pictures open straight away. */
    fun openStudio(pick: Boolean, kind: com.jithish.jarvis.core.StudioKind? = null) {
        _studioView.value = StudioPose(); _studioAsk.value = StudioAsk(pick, kind)
        if (activityVisible) _events.tryEmit(UiEvent.Studio)
        else {
            val go = Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_STUDIO, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            runCatching { context.startActivity(go) }
            // Android can refuse to open a screen from the background without a word; then there's a note to tap.
            scope.launch {
                delay(2_500); if (_studioAsk.value == null) return@launch
                val nm = context.getSystemService(android.app.NotificationManager::class.java)
                nm.createNotificationChannel(android.app.NotificationChannel("jarvis_studio", "3D studio", android.app.NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) })
                val open = android.app.PendingIntent.getActivity(context, 13, go, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
                runCatching { nm.notify(1208, android.app.Notification.Builder(context, "jarvis_studio").setSmallIcon(android.R.drawable.ic_menu_gallery).setContentTitle("3D studio").setContentText("Tap to choose your picture").setContentIntent(open).setAutoCancel(true).build()) }
                android.util.Log.i("JarvisStudio", "opened by a note instead")
            }
        }
    }

    fun studioShow(solid: Boolean? = null, apart: Boolean? = null) = _studioView.update { it.copy(solid = solid ?: it.solid, apart = apart ?: it.apart) }

    fun studioWalk(on: Boolean): Boolean {
        val plan = studio.state.value.solid?.mesh?.plan
        if (!on) { _studioView.update { it.copy(walking = false) }; return true }
        val s = (plan ?: return false).start(); _studioView.update { it.copy(walking = true, apart = false, x = s[0], z = s[1], look = s[2], tilt = 0f) }
        return true
    }

    fun studioTurn(dx: Float, dy: Float) = _studioView.update { it.copy(look = it.look + dx, tilt = (it.tilt + dy).coerceIn(-0.5f, 0.5f)) }

    /** One step along the way you're facing; walls stop you, and you slide along them. */
    fun studioStep(way: Float) = _studioView.update { v ->
        val plan = studio.state.value.solid?.mesh?.plan ?: return@update v
        var x = v.x; var z = v.z; val dx = kotlin.math.sin(v.look) * way * 0.02f; val dz = -kotlin.math.cos(v.look) * way * 0.02f; val near = 0.045f
        fun free(a: Float, b: Float) = !plan.solid(a - near, b) && !plan.solid(a + near, b) && !plan.solid(a, b - near) && !plan.solid(a, b + near) && kotlin.math.abs(a) < 1.5f && kotlin.math.abs(b) < 1.5f
        repeat(9) { if (free(x + dx, z)) x += dx; if (free(x, z + dz)) z += dz }
        v.copy(x = x, z = z)
    }

    private fun studioCommand(c: com.jithish.jarvis.core.StudioCommand): String {
        val who = settings.value.addressAs.ifBlank { "sir" }; val open = studio.state.value
        return when (c) {
            is com.jithish.jarvis.core.StudioCommand.Make -> { openStudio(true, c.kind); "Of course, $who. Choose the picture${if (c.kind == com.jithish.jarvis.core.StudioKind.PLAN) " of your floor plan" else ""} and I'll build it." }
            com.jithish.jarvis.core.StudioCommand.Open -> { openStudio(false); "The 3D studio, $who." }
            is com.jithish.jarvis.core.StudioCommand.Change -> { val n = open.note; if (n == null || open.solid == null) "Open a model first, then I can change it." else { studio.change(c.look(n.look())); c.said } }
            is com.jithish.jarvis.core.StudioCommand.Walk -> if (studioWalk(c.on)) (if (c.on) "You're inside. Tap to walk, and drag to look around." else "Back outside.") else "I can only walk inside a floor plan. Open one first."
            is com.jithish.jarvis.core.StudioCommand.Apart -> { studioShow(apart = c.on); if (c.on) "Taking it apart." else "Back together." }
            is com.jithish.jarvis.core.StudioCommand.Hologram -> { studioShow(solid = !c.on); if (c.on) "As a hologram." else "Solid again." }
            com.jithish.jarvis.core.StudioCommand.Save -> { scope.launch { studio.save()?.let { f -> made(f); if (activityVisible) Shelf.share(context, f) else tell("Saved ${f.name} in Downloads.") } }; "Saving it as a 3D file." }
        }
    }

    /** Says a line that isn't an answer to anything, and shows it. */
    fun tell(line: String) {
        if (_state.value.phase != Phase.Idle && _state.value.phase != Phase.Speaking) { _state.update { it.copy(notice = line) }; return }
        configureVoice(); _state.update { it.copy(heard = "", reply = line, notice = null) }
        if (settings.value.speakReplies) speaker.speak(Speakable.of(line))
    }

    /** The last file JARVIS made, offered on the home screen until it's opened or put away. */
    private val _file = MutableStateFlow<Shelf.Saved?>(null)
    val file: StateFlow<Shelf.Saved?> = _file.asStateFlow()
    fun made(f: Shelf.Saved?) { _file.value = f }

    fun makePdf(call: ToolCall): String = runCatching {
        val p = com.jithish.jarvis.core.Paper.of(call, settings.value.ownerName, java.time.ZonedDateTime.now())
        if (p.body.isEmpty() && p.rows.isEmpty()) return "There was nothing to write in it yet. What should it say?"
        val f = Shelf.save(context, p.fileName + ".pdf", "application/pdf", PdfMaker.make(p)); made(f)
        android.util.Log.i("JarvisPdf", "made ${f.name}: ${f.bytes} bytes")
        "Saved \"${f.name}\" in the phone's Downloads, in the JARVIS folder." + if (p.rows.isNotEmpty()) " The total is ${p.money(p.total)}." else ""
    }.getOrElse { android.util.Log.w("JarvisPdf", "failed", it); "I couldn't save the PDF: ${it.message ?: it.javaClass.simpleName}." }

    private val runner by lazy {
        val lanes = com.jithish.jarvis.core.Lanes(brain, talking = { _state.value.phase == Phase.Thinking || live != null })
        com.jithish.jarvis.core.MissionRunner(brain, toolRunner, { Tools.specs(JarvisAccessibility.instance != null, true, pcSet(settings.value)) + apps.desk.specs(missionGoal) }, { q -> jarvis.systemPrompt(q) }, ask = { q -> ask(q) }, lanes = lanes)
    }
    /** 3.6.0: the brains and how busy each one is, for the command centre. */
    fun lanes() = runner.lanes.view()

    // ---------- 3.7.0: the front desk, which talks to customers whose call nobody took ----------

    val wall: TvWall by lazy { TvWall(this, context, store, scope) }
    /** The last thing asked came from the TV's remote. */
    @Volatile var tvTurn = false; private set

    /**
     * Something said into the TV's remote. Anyone in the room can do that, so unless the owner has trusted
     * the TV, it can run the TV, look things up and start and follow jobs, but not read, write or call.
     */
    fun askFromTv(text: String) {
        val clean = text.trim(); if (clean.isEmpty()) return
        val free = settings.value.wallTrust && !sensors.locked()
        if (_state.value.confirm != null && !free) { wall.speak("Please answer that on your phone."); return }
        android.util.Log.i("JarvisWall", "asked from the TV, ${if (free) "trusted" else "as a guest"}")
        submit(clean, false, fromTv = true, free = free)
    }
    fun hushTv() { wall.sayingUntil = 0; if (tvTurn) { cancelTurn(); speaker.stop(); _state.update { it.copy(phase = Phase.Idle, status = "") } } }

    /** What a guest at the TV may ask: the jobs, counts, and whatever needs nothing private. */
    private fun guestAsk(clean: String) {
        if (com.jithish.jarvis.core.DeskBook.asked(clean)) { onPhone(clean, "desk") { val c = com.jithish.jarvis.core.DeskBook.counts(desk.notes.value, System.currentTimeMillis()); "${c[0].second} callers today, and ${c[2].second} new enquiries. Who they are is on your phone." }; return }
        MissionTalk.parse(clean, missions.list.value)?.let { o -> onPhone(clean, "mission") { missions.heed(o) }; return }
        MissionTalk.start(clean)?.let { jobs -> onPhone(clean, Tools.MISSION) { startMissions(jobs) }; return }
        if (com.jithish.jarvis.core.Insight.asks.containsMatchIn(clean)) { onPhone(clean, "private") { "That's private, so I only say it on your phone." }; return }
        if (learner.counts(clean)) return
        runTurn(clean) { onText, onStatus -> jarvis.handle(clean, emptyList(), onText, onStatus) }
    }

    val desk: com.jithish.jarvis.call.CallDesk by lazy { com.jithish.jarvis.call.CallDesk(this, context, store, scope) }
    fun deskNotice(line: String) { postHeadsUp(line, MainActivity.EXTRA_DESK); _state.update { it.copy(notice = line) } }

    /** One sentence as sound for a phone line: in the owner's ElevenLabs voice when they chose that, else in the phone's. */
    suspend fun lineSound(text: String, tamil: Boolean, own: Boolean): Pair<ShortArray, Int>? {
        val s = settings.value
        if (own && s.elevenKey.isNotBlank() && s.elevenVoiceId.isNotBlank()) CloudVoices.eleven(text, s.elevenVoiceId, s.elevenKey, s.elevenModel, 1f)?.let { r ->
            withContext(Dispatchers.IO) { runCatching { lineHttp.newCall(okhttp3.Request.Builder().url(r.url).apply { r.headers.forEach { (k, v) -> header(k, v) } }.post(okhttp3.RequestBody.create(null, r.body.toString().toByteArray())).header("Content-Type", "application/json").build()).execute().use { a -> if (!a.isSuccessful) null else a.body?.bytes()?.let { b -> ShortArray(b.size / 2) { ((b[2 * it + 1].toInt() shl 8) or (b[2 * it].toInt() and 255)).toShort() } to r.sampleRate } } }.getOrNull() }?.takeIf { it.first.size > 2000 }?.let { return it }
        }
        return speaker.words(text, tamil)
    }
    private val lineHttp by lazy { okhttp3.OkHttpClient.Builder().readTimeout(30, java.util.concurrent.TimeUnit.SECONDS).build() }

    val missions: MissionDesk by lazy { MissionDesk(context, store, runner, ::missionPaper) { m ->
        scope.launch(Dispatchers.Main) {
            val asks = m.stage == com.jithish.jarvis.core.MissionStage.Asking
            val line = if (asks) MissionTalk.status(m) else m.report
            missionNote(m, line)
            if (m.fileUri.isNotBlank()) made(Shelf.Saved(android.net.Uri.parse(m.fileUri), m.file, "application/pdf", 0))
            // Waits for a gap, so it never talks over a conversation.
            var waited = 0; while ((_state.value.phase != Phase.Idle || speaker.isSpeaking || android.os.SystemClock.elapsedRealtime() < wall.sayingUntil) && waited < 60_000) { delay(500); waited += 500 }
            // One that was changed or let go on meanwhile isn't over any more.
            if (missions.find(m.id)?.stage != m.stage) return@launch
            val said = if (asks || m.name.isBlank()) line else "${m.name}: $line"
            addLine(false, said, "mission"); stayOver(); tell(said)
        }
    } }

    /** The finished work as a PDF in Downloads. */
    private fun missionPaper(m: com.jithish.jarvis.core.Mission): Shelf.Saved? {
        val now = java.time.ZonedDateTime.now()
        val p = com.jithish.jarvis.core.Paper("Report", m.title, "", "", m.result.lines().map { it.trim() }.filter { it.isNotEmpty() }, emptyList(), "", java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO, "", java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.ENGLISH).format(now), "")
        return Shelf.save(context, p.fileName + ".pdf", "application/pdf", PdfMaker.make(p)).also { android.util.Log.i("JarvisPdf", "made ${it.name}: ${it.bytes} bytes") }
    }

    @Volatile private var missionGoal = ""
    fun startMission(job: String): String = startMissions(listOf(job))
    fun startMissions(jobs: List<String>): String {
        val s = settings.value
        if (s.keepPrivateOnPhone) jobs.firstNotNullOfOrNull { PrivacyFilter(s.privateWords).reason(it) }?.let { return "That looks private (it $it), so I didn't send it to the cloud. Missions need my cloud brain." }
        if (routes().isEmpty()) return "I need a free Groq key before I can take on a big job. Add one in Settings."
        missionGoal = jobs.joinToString(". "); val said = missions.heed(JobOrder.Start(jobs)); if (activityVisible) _events.tryEmit(UiEvent.Missions); return said
    }

    private fun missionNote(m: com.jithish.jarvis.core.Mission, line: String) {
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        nm.createNotificationChannel(android.app.NotificationChannel("jarvis_missions", "Missions", android.app.NotificationManager.IMPORTANCE_DEFAULT).apply { setSound(null, null) })
        val open = android.app.PendingIntent.getActivity(context, 12, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_MISSIONS, true), android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        if (!activityVisible) runCatching { nm.notify((1_300_000 + m.id % 100_000).toInt(), android.app.Notification.Builder(context, "jarvis_missions").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(m.title).setContentText(line).setStyle(android.app.Notification.BigTextStyle().bigText(line)).setContentIntent(open).setAutoCancel(true).build()) }
    }

    fun routineTool(call: ToolCall): String {
        val all = RoutineAlarms.list()
        return when (call.str("action").orEmpty().lowercase().take(4)) {
            "list" -> if (all.isEmpty()) "There are no daily routines." else all.joinToString("; ") { "${it.when_} at ${it.clock}: ${it.ask}${if (it.on) "" else " (off)"}" }
            "remo", "dele" -> { val w = call.str("ask").orEmpty().lowercase().split(Regex("\\W+")).filter { it.length > 3 }; val hit = all.filter { r -> w.isNotEmpty() && w.any { r.ask.lowercase().contains(it) } }
                when (hit.size) { 0 -> "I couldn't find that routine."; 1 -> { RoutineAlarms.remove(context, hit[0].id); "Removed: ${hit[0].ask}." }; else -> "Which one? " + hit.joinToString("; ") { "${it.clock}: ${it.ask}" } } }
            else -> com.jithish.jarvis.core.DailyRoutines.parse("${call.str("days").orEmpty().ifBlank { "every day" }.let { d -> if (Regex("every|weekday|weekend", RegexOption.IGNORE_CASE).containsMatchIn(d)) d.replace(Regex("^(weekdays|weekends)", RegexOption.IGNORE_CASE), "on $1") else "every $d" }} at ${call.str("time").orEmpty()}, ${call.str("ask").orEmpty()}", System.currentTimeMillis())?.let { RoutineAlarms.add(context, it) } ?: "Tell me the time and what to do, like every day at 8, tell me the weather."
        }
    }

    /** A routine's time has come: do it, leave a note, and say it aloud unless the phone is on silent or in a call. */
    fun runRoutine(r: com.jithish.jarvis.core.DailyRoutine) {
        android.util.Log.i("JarvisRoutine", "running: ${r.ask}")
        val awake = context.getSystemService(android.os.PowerManager::class.java).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "jarvis:routine").apply { acquire(120_000) }
        scope.launch {
            try {
                val plain = Regex("""^remind me\s*(?:to|that|about)?\s*(.+)$""", RegexOption.IGNORE_CASE).find(r.ask)?.groupValues?.get(1)
                val text = if (plain != null) reminderLine(plain) else withContext(Dispatchers.Default) { withTimeoutOrNull(90_000) { jarvis.handle(r.ask, emptyList(), {}, {}).reply } ?: "I couldn't finish \"${r.ask}\" in time." }
                RoutineAlarms.note(context, r, text); addLine(false, text, "routine, ${r.clock}")
                val am = context.getSystemService(android.media.AudioManager::class.java)
                if (am.ringerMode == android.media.AudioManager.RINGER_MODE_NORMAL && am.mode == android.media.AudioManager.MODE_NORMAL) {
                    var waited = 0; while ((_state.value.phase != Phase.Idle || speaker.isSpeaking) && waited < 30_000) { delay(500); waited += 500 }
                    tell(text); var spoke = 0; while (spoke < 40_000 && (speaker.isSpeaking || spoke < 1500)) { delay(500); spoke += 500 }
                }
                android.util.Log.i("JarvisRoutine", "done: ${text.take(80)}")
            } finally { runCatching { awake.release() } }
        }
    }

    // ---------- 1.1.0: hands in the air ----------

    fun allModels(): List<com.jithish.jarvis.core.Model> = Workshop.all

    private val air = com.jithish.jarvis.core.AirHands()

    /** Hands from the camera: pinch to grab the hologram, move to turn it, two hands to zoom. */
    fun onAirHands(hands: List<com.jithish.jarvis.core.HandPose>) {
        if (!workbenchOpen && !studioOpen) return
        val moves = air.feed(hands)
        if (moves.isEmpty()) return
        scope.launch(Dispatchers.Main) {
            var v = _workbench.value
            for (m in moves) v = when (m) {
                com.jithish.jarvis.core.AirMove.Grab -> v.copy(grabbed = true, spin = false)
                com.jithish.jarvis.core.AirMove.Release -> v.copy(grabbed = false)
                is com.jithish.jarvis.core.AirMove.Turn -> v.copy(airYaw = v.airYaw + m.dx * 6f, airPitch = (v.airPitch + m.dy * 4f).coerceIn(-1.2f, 1.2f))
                is com.jithish.jarvis.core.AirMove.Zoom -> v.copy(airZoom = (v.airZoom * m.factor).coerceIn(0.4f, 3f))
            }
            _workbench.value = v
        }
    }

    fun workbenchCommand(c: WorkshopCommand): String {
        val v = _workbench.value
        val models = allModels()
        val i = models.indexOfFirst { it.id == v.modelId }.coerceAtLeast(0)
        _workbench.value = when (c) {
            WorkshopCommand.Open -> v
            WorkshopCommand.Close -> v
            WorkshopCommand.Explode -> v.copy(exploded = true)
            WorkshopCommand.Assemble -> v.copy(exploded = false)
            is WorkshopCommand.Show -> v.copy(modelId = c.model.id, exploded = false)
            WorkshopCommand.Next -> v.copy(modelId = models[(i + 1) % models.size].id, exploded = false)
            is WorkshopCommand.Spin -> v.copy(spin = c.on)
            is WorkshopCommand.Turn -> v.copy(turn = v.turn + c.degrees, spin = false)
            is WorkshopCommand.Zoom -> v.copy(zoom = (v.zoom * c.factor).coerceIn(0.5f, 2.6f))
            WorkshopCommand.Reset -> WorkbenchView(modelId = v.modelId, resets = v.resets + 1)
            is WorkshopCommand.Import -> v
        }
        // Said from another app or the lock screen: bring JARVIS to the front on the workbench.
        if ((c == WorkshopCommand.Open || c is WorkshopCommand.Show) && !activityVisible) runCatching {
            context.startActivity(Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_WORKBENCH, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        when (c) {
            is WorkshopCommand.Import -> openStudio(pick = true, kind = when (c.kind) { "plan" -> com.jithish.jarvis.core.StudioKind.PLAN; "photo" -> com.jithish.jarvis.core.StudioKind.PHOTO; else -> null })
            WorkshopCommand.Open, is WorkshopCommand.Show -> _events.tryEmit(UiEvent.Workbench(true))
            WorkshopCommand.Close -> _events.tryEmit(UiEvent.Workbench(false))
            else -> {}
        }
        val model = models.firstOrNull { it.id == _workbench.value.modelId } ?: models.first()
        return WorkshopCommand.reply(c, model, settings.value.addressAs)
    }

    fun onMotion(m: Motion) {
        if (studioOpen && activityVisible) {
            sounds.play(Sounds.Cue.Gesture)
            if (m == Motion.Wave) studioShow(apart = !studioView.value.apart) else studioShow(solid = !studioView.value.solid)
            return
        }
        // 0.9.0: in the workbench, a wave pulls the model apart or puts it back, a swipe changes the model.
        if (workbenchOpen && activityVisible) {
            sounds.play(Sounds.Cue.Gesture)
            when (m) {
                Motion.Wave -> workbenchCommand(if (_workbench.value.exploded) WorkshopCommand.Assemble else WorkshopCommand.Explode)
                Motion.SwipeLeft -> workbenchCommand(WorkshopCommand.Next)
                Motion.SwipeRight -> workbenchCommand(WorkshopCommand.Turn(90f))
            }
            return
        }
        val label = when (m) { Motion.Wave -> "Wave"; Motion.SwipeLeft -> "Next song"; Motion.SwipeRight -> "Previous song" }
        android.util.Log.i("JarvisHands", "motion: $label")
        _state.update { it.copy(sense = label) }
        sounds.enabled = settings.value.sounds
        when (m) {
            Motion.Wave -> if (_state.value.confirm != null) answerConfirm(false) else wakeByHand(proof = false)
            Motion.SwipeLeft, Motion.SwipeRight -> scope.launch {
                sounds.play(Sounds.Cue.Gesture)
                actions.run(ToolCall("hand", Tools.MEDIA, """{"action":"${if (m == Motion.SwipeLeft) "next" else "previous"}"}"""))
            }
        }
        scope.launch { delay(1400); _state.update { if (it.sense == label) it.copy(sense = "") else it } }
    }

    @Volatile private var orbHiddenUntil = 0L

    private val orbActions = object : FloatingOrb.Actions {
        override fun onTap() = wakeByHand(proof = true)
        override fun onDoubleTap() = whatsThis()
        override fun onHide() = orbAway()
        override fun onMoved(side: Int, height: Float) = settings.update { it.copy(orbSide = side, orbHeight = height) }
    }

    /** Two taps on the orb or the character: "what's this?" about the screen. */
    fun whatsThis() {
        if (_state.value.phase == Phase.Listening) stopAll()
        voiceGate.onOwnerProof(); _state.update { it.copy(guarded = false) }
        if (JarvisAccessibility.instance != null) screenSense("what's this")
        else if (!activityVisible && stayOver()) tell("I can't see this app yet, because my Screen access is off. Ask me \"what's on my screen\" and I'll take you to Android's switch for it.")
        else { notice("Turn on screen access in JARVIS Settings so I can see your screen."); wakeByHand(proof = true) }
    }
    fun orbAway() {
        orbHiddenUntil = android.os.SystemClock.elapsedRealtime() + 60 * 60_000L
        sounds.play(Sounds.Cue.No)
        postHeadsUp(if (person.wanted) "I'm out of the way for an hour. Say \"show yourself\" or \"Hey Jarvis\" any time." else "The orb is hidden for an hour. Say \"Hey Jarvis\" any time.")
    }
    fun orbBack() { orbHiddenUntil = 0 }

    /** Shows the character, or the orb, over other apps when it's wanted, and keeps it in step with JARVIS. */
    private fun orbLoop() = scope.launch {
        val power = context.getSystemService(android.os.PowerManager::class.java)
        while (true) {
            val s = settings.value
            val free = FloatingOrb.allowed(context) && !activityVisible && !voiceScreenVisible &&
                power.isInteractive && !sensors.locked() && android.os.SystemClock.elapsedRealtime() > orbHiddenUntil
            val want = s.floatingOrb && !person.wanted && free
            runCatching {
                val working = live != null || showcase.on
                // Just started: JARVIS may be on its way to its own screen, so the character waits a moment.
                val settled = android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime() > 3_000
                if (person.wanted && free && settled && !FloatingPerson.isShown) FloatingPerson.show(context, person.actor, person.spot, person.floating)
                else if (!(person.wanted && free) && FloatingPerson.isShown) FloatingPerson.hide()
                if (FloatingPerson.isShown) { if (!working) FloatingPerson.back(context); FloatingPerson.again(context) }
                if (s.personOn && (FloatingPerson.isShown || activityVisible || voiceScreenVisible)) person.tell(_state.value, working, JarvisAccessibility.instance?.cursorAt())
            }.onFailure { android.util.Log.w("JarvisPerson", "character update failed", it) }
            runCatching {
                if (want && !FloatingOrb.isShown) FloatingOrb.show(context, s.orbSide, s.orbHeight, orbActions)
                else if (!want && FloatingOrb.isShown) FloatingOrb.hide(context)
                if (FloatingOrb.isShown) {
                    val st = _state.value
                    val m = if (s.moods) _mood.value else Mood.Morning
                    val level = if (speaker.isSpeaking) _voiceLevel.value else st.loud
                    FloatingOrb.update(st.phase, level, m.color, m.accent, m.breathsPerMin, st.guarded)
                }
            }.onFailure { android.util.Log.w("JarvisOrb", "orb update failed", it) }
            // 3.2.0: at rest the orb needs telling only when something changes; a look every second keeps up with the screen and the lock.
            if ((FloatingOrb.isShown || s.personOn) && lively) delay(if (FloatingOrb.isShown) 40 else 60) else { delay(80); if (!power.isInteractive) untilLively(5_000) else untilLively(1_200) }
        }
    }

    /** Keeps the mood in step with the clock, and the proactive extras of 0.7. */
    private fun lifeLoop() = scope.launch {
        while (true) {
            runCatching { learner.tick() }
            runCatching {
                val now = java.time.ZonedDateTime.now()
                _mood.value = Mood.at(now)
                val s = settings.value
                if (s.headsUps && s.proactive >= Proactive.VERY && s.lifeMemory) {
                    // Birthdays of people JARVIS knows: once a day, from 8 am.
                    if (now.hour >= 8 && store.get(BDAY_KEY) != now.toLocalDate().toString()) {
                        store.put(BDAY_KEY, now.toLocalDate().toString())
                        life.birthdays(now.toLocalDate()).forEach { (p, inDays) ->
                            val who = if (p.relation.isNotBlank()) "${p.name} (${p.relation})" else p.name
                            headsUp(com.jithish.jarvis.core.HeadsUp("bday-${p.name}-${now.toLocalDate()}",
                                if (inDays == 0) "It's $who's birthday today. A call or a message would be lovely."
                                else "Heads-up: $who's birthday is tomorrow."))
                        }
                    }
                    // Routines JARVIS has noticed: offered once a day, at their usual hour.
                    if (s.routineOffers && _state.value.phase == Phase.Idle) life.habitDue(now)?.let { h ->
                        saveLife()
                        pendingHabit = h to System.currentTimeMillis()
                        val line = if (s.persona == "friend") "You usually ${h.label} around now. Want me to? Just say yes after \"Hey Jarvis\"."
                            else "You usually ${h.label} around this time, ${s.addressAs.ifBlank { "sir" }}. Shall I? Say \"Hey Jarvis, yes\"."
                        headsUp(com.jithish.jarvis.core.HeadsUp("habit-${h.key}-${now.toLocalDate()}", line))
                    }
                }
            }
            delay(60_000)
        }
    }

    /** A gentle note when the phone is in use well after midnight, at most once a night. Never spoken. */
    private fun nightNudge() {
        val s = settings.value
        if (!s.headsUps || s.proactive < Proactive.VERY || !s.moods) return
        val now = java.time.ZonedDateTime.now()
        if (now.hour !in 1..3) return
        val night = now.toLocalDate().toString()
        if (store.get(NIGHT_KEY) == night) return
        store.put(NIGHT_KEY, night)
        postHeadsUp(if (s.persona == "friend") "It's past ${now.hour} at night. I'm here if you need me, but your sleep matters too."
            else "It's past ${now.hour} in the morning, ${s.addressAs.ifBlank { "sir" }}. I'll be here; sleep might serve you better.")
    }

    /** Starts or stops the background services that 0.7 settings need. Call it while the app is open. */
    fun applyServices() {
        val s = settings.value
        val camera = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (s.handMotions && camera) com.jithish.jarvis.services.GestureWatchService.start(context)
        else com.jithish.jarvis.services.GestureWatchService.stop(context)
    }

    init {
        talk.forEach { addLine(it.user, it.text, it.note) }
        // Show the newest look (0.5 Liquid Glass) once after updating; they can switch back in Settings.
        if (!settings.value.lookUpgraded05) settings.update { it.copy(homeLook = "glass", lookUpgraded03 = true, lookUpgraded04 = true, lookUpgraded05 = true) }
        watch()
        voiceMeter()
        glowLoop()
        talkLoop()
        orbLoop()
        lifeLoop()
        // 0.7.0: friend manner, Tamil-English mixing and the always-there orb, once after updating.
        if (!settings.value.upgraded07) settings.update { it.copy(persona = "friend", mirrorLanguage = true, floatingOrb = true, upgraded07 = true) }
        // 0.8.0: voice-first JARVIS with the butler manner, once after updating; both can be switched back in Settings.
        homeWatch()
        if (!settings.value.upgraded08) settings.update { it.copy(homeLook = "voice", persona = "butler", quickTurns = true, upgraded08 = true) }
        // 2.0.0: the new home for everyone, once; the other looks are still in Settings.
        // 3.0.0: acting without asking is the new way of working; the one quick yes stays for paying and deleting.
        if (!settings.value.upgraded30) settings.update { it.copy(askPay = true, askErase = true, askReach = false, liveAgent = true, learn = true, upgraded30 = true) }
        if (!settings.value.upgraded20) settings.update { it.copy(homeLook = "voice", upgraded20 = true) }
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(context, object : android.content.BroadcastReceiver() {
                override fun onReceive(c: android.content.Context, i: Intent) {
                    if (i.action == Intent.ACTION_USER_PRESENT) {
                        // Unlocking proves it's the owner.
                        voiceGate.onOwnerProof(); _state.update { it.copy(guarded = false) }
                        runHeld()
                        nightNudge()
                        onUnlock()
                    }
                }
            }, android.content.IntentFilter(Intent.ACTION_USER_PRESENT), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        // 3.2.0: hard jobs get room to finish.
        if (!settings.value.upgraded32) settings.update { it.copy(liveMaxSteps = if (it.liveMaxSteps == 25) 45 else it.liveMaxSteps, upgraded32 = true) }
        closedMidJob()
        // 3.4.0: quick is the usual way now; it's one tap to slow down.
        if (!settings.value.upgraded34) settings.update { it.copy(pace = if (it.pace == "steady") "fast" else it.pace, upgraded34 = true) }
        scope.launch { delay(1500); speaker.warm() }
    }

    /** Android took Screen access away while JARVIS wasn't looking: say so once, with the way back, instead of quietly doing less. */
    fun eyesShut() = scope.launch {
        delay(8_000)
        if (JarvisAccessibility.instance != null || android.os.SystemClock.elapsedRealtime() - shutTold < 6 * 3_600_000L && shutTold != 0L) return@launch
        shutTold = android.os.SystemClock.elapsedRealtime(); android.util.Log.i("JarvisNeeds", "screen access went off")
        postHeadsUp("Android switched off my Screen access, so I can't press things in your apps. Tap to turn it back on.", MainActivity.EXTRA_EYES)
    }
    @Volatile private var shutTold = 0L

    private fun allBlack(b: android.graphics.Bitmap): Boolean { for (i in 1..9) for (k in 1..9) { val c = b.getPixel(b.width * i / 10, b.height * k / 10); if (android.graphics.Color.red(c) + android.graphics.Color.green(c) + android.graphics.Color.blue(c) > 24) return false }; return true }

    companion object {
        private const val MEMORY_KEY = "memory_v1"
        private const val LIFE_KEY = "life_v1"
        /** 4.1.0: how quick each brain is and which still rest: no words of the owner. */
        private const val BRAINS_KEY = "brains_v1"
        private const val GONE_KEY = "memory_gone_v1"
        private const val LENGTH_KEY = "answer_length_v1"
        private const val LOOKBACK_KEY = "looked_back_at"
        private const val TALK_KEY = "talk_v1"
        private const val BDAY_KEY = "last_birthday_day"
        private const val NIGHT_KEY = "last_night_nudge"
        private const val BRIEF_KEY = "last_briefing_day"
        private const val EVENING_KEY = "last_evening_day"
        private const val SEEN_CODE_KEY = "seen_version_code"
        private const val SEEN_NAME_KEY = "seen_version_name"
        private const val WATCHED_KEY = "update_watched_at"
        /** Tools after which a conversation naturally carries on. */
        private val TALK_TOOLS = setOf(
            Tools.BRIEFING, Tools.WEATHER, Tools.CALENDAR, Tools.DEVICE, Tools.NOTIFICATIONS,
            Tools.READ_SCREEN, Tools.TRANSLATE_SCREEN, Tools.REMEMBER, Tools.FORGET, Tools.TV, Tools.ABOUT_ME,
            "workbench", Tools.WEB_LOOKUP, Tools.READ_FILE,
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
