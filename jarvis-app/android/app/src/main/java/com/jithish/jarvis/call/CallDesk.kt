package com.jithish.jarvis.call

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.CallLog
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.jithish.jarvis.JarvisApp
import com.jithish.jarvis.core.BrainResult
import com.jithish.jarvis.core.CallerNote
import com.jithish.jarvis.core.DeskBook
import com.jithish.jarvis.core.DeskBrain
import com.jithish.jarvis.core.DeskLine
import com.jithish.jarvis.core.DeskRead
import com.jithish.jarvis.core.DeskRules
import com.jithish.jarvis.core.DeskSay
import com.jithish.jarvis.core.DeskTalk
import com.jithish.jarvis.core.DeskTest
import com.jithish.jarvis.core.DeskTurn
import com.jithish.jarvis.core.DeskWord
import com.jithish.jarvis.core.DeskWords
import com.jithish.jarvis.core.Heard
import com.jithish.jarvis.core.JarvisJson
import com.jithish.jarvis.core.LineSound
import com.jithish.jarvis.core.LineWords
import com.jithish.jarvis.core.LineWay
import com.jithish.jarvis.core.Tongue
import com.jithish.jarvis.core.ToolCall
import com.jithish.jarvis.core.Tools
import com.jithish.jarvis.core.TurnEar
import com.jithish.jarvis.data.SecureStore
import com.jithish.jarvis.engine.Engine
import com.jithish.jarvis.services.JarvisAccessibility
import com.jithish.jarvis.ui.MainActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/** A call that JARVIS is on, for the page and the note. */
data class DeskLive(val number: String, val since: Long, val lines: List<DeskWord> = emptyList(), val stage: String = "Ringing", val hearing: Boolean = false)

/** How far the test call has come. */
data class TestRun(val step: DeskTest, val line: String, val way: Int = 0, val heard: String = "")

/**
 * 3.7.0: the front desk at work. When a customer's call has rung long enough for the owner, it picks up,
 * talks with the caller through [DeskTalk], keeps a note and sends the enquiry to the office. The sound of
 * a call is never kept; the words go to the owner's own Groq account to be written down.
 */
@SuppressLint("MissingPermission")
class CallDesk(private val e: Engine, private val context: Context, private val store: SecureStore, private val scope: CoroutineScope) {
    private val _rules = MutableStateFlow(store.get(RULES)?.let { runCatching { JarvisJson.decodeFromString(DeskRules.serializer(), it) }.getOrNull() } ?: DeskRules())
    val rules: StateFlow<DeskRules> = _rules.asStateFlow()
    private val _notes = MutableStateFlow(DeskBook.fromJson(store.get(NOTES)))
    val notes: StateFlow<List<CallerNote>> = _notes.asStateFlow()
    private val _live = MutableStateFlow<DeskLive?>(null)
    val live: StateFlow<DeskLive?> = _live.asStateFlow()
    private val _test = MutableStateFlow<TestRun?>(null)
    val test: StateFlow<TestRun?> = _test.asStateFlow()
    private val _way = MutableStateFlow(store.get(WAY)?.let { runCatching { JarvisJson.decodeFromString(LineWay.serializer(), it) }.getOrNull() })
    /** What the test call found, or null before one. */
    val way: StateFlow<LineWay?> = _way.asStateFlow()
    private val _voices = MutableStateFlow("")
    /** How ready the spoken lines are; empty when they are. */
    val voices: StateFlow<String> = _voices.asStateFlow()
    private val _office = MutableStateFlow("")
    /** What stands between the callers and the office's list, if anything. */
    val office: StateFlow<String> = _office.asStateFlow()

    /** For the emulator test: files in place of a line. */
    @Volatile var testLine: File? = null
    private var state = "IDLE"; private var number = ""; private var slot = -1; private var ringAt = 0L; private var busyBefore = false; private var ours = false
    @Volatile private var ring: Job? = null
    @Volatile private var talking: Job? = null
    @Volatile private var over = false; @Volatile private var taken = false
    private val telecom get() = context.getSystemService(TelecomManager::class.java)
    private val words = LineWords({ e.settings.value.keys["groq"].orEmpty() }, { e.webLookupBase.ifBlank { "https://api.groq.com/openai/v1" } })

    fun may(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    val permissions get() = listOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CALL_LOG, Manifest.permission.ANSWER_PHONE_CALLS, Manifest.permission.READ_CONTACTS).filterNot(::may)
    val hasKey get() = !e.settings.value.keys["groq"].isNullOrBlank()

    fun set(change: (DeskRules) -> DeskRules) { val was = _rules.value; _rules.update(change); store.put(RULES, JarvisJson.encodeToString(DeskRules.serializer(), _rules.value)); if (_rules.value.on && !was.on) { prepare(); Log.i(TAG, "switched on") } }

    /** What's still missing before the front desk can be switched on, in the order to do it; empty when nothing is. */
    fun missing(): List<String> = buildList {
        if (permissions.isNotEmpty()) add("permissions"); if (testLine == null && Helper.state(context) != HelperState.READY) add("helper"); if (!hasKey) add("key"); if (_way.value == null) add("test")
    }

    // ---------- the phone rings ----------

    private val others = HashMap<String, Long>()
    @Synchronized fun phone(to: String, from: String?, sim: Int) {
        // Somebody else rings while JARVIS is talking: the talk goes on, and they're noted as missed.
        if (talking != null && to != TelephonyManager.EXTRA_STATE_IDLE) { if (to == TelephonyManager.EXTRA_STATE_RINGING && !from.isNullOrBlank()) others.putIfAbsent(from, System.currentTimeMillis()); return }
        if (!from.isNullOrBlank()) number = from
        if (sim >= 0) slot = sim
        val now = System.currentTimeMillis()
        when (to) {
            TelephonyManager.EXTRA_STATE_RINGING -> { if (state != "RINGING") { busyBefore = state == "OFFHOOK"; ringAt = now; over = false; taken = false; ours = false; ring?.cancel(); ring = scope.launch(Dispatchers.Default) { ringing() } }; state = "RINGING" }
            TelephonyManager.EXTRA_STATE_OFFHOOK -> { if (state == "RINGING" && !ours) ring?.cancel(); state = "OFFHOOK" }
            else -> { val was = state; val rang = ringAt; val who = number; val at = slot; val mine = ours; state = "IDLE"; over = true
                if (was != "IDLE" && rang > 0) { ring?.cancel(); if (!mine) scope.launch(Dispatchers.Default) { missed(who, at, rang) } }
                if (others.isNotEmpty()) { val l = others.toMap(); others.clear(); scope.launch(Dispatchers.Default) { l.forEach { (n, t) -> missed(n, -1, t) } } }
                number = ""; slot = -1; ringAt = 0; ours = false }
        }
    }

    private suspend fun ringing() {
        // The number comes a moment after the first ring.
        var w = 0; while (number.isBlank() && w < 1_500) { delay(100); w += 100 }
        val who = number; val r = _rules.value; val t = _test.value
        val testing = t != null && t.step == DeskTest.WAITING && testNumber.isNotBlank() && DeskBook.last10(who).endsWith(testNumber.takeLast(6))
        if (!testing) {
            val why = r.skips(who, known(who), slot, java.time.LocalTime.now().hour) ?: if (busyBefore) "already in a call" else if (missing().isNotEmpty()) "not ready: ${missing().joinToString()}" else null
            if (why != null) { Log.i(TAG, "not mine: $why"); if (why.startsWith("not ready: helper")) helperGone(); return }
        }
        DeskService.start(context); _live.value = DeskLive(who, System.currentTimeMillis())
        try {
            if (!testing) launchReady()
            delay(if (testing) 3_000 else r.rings.coerceIn(3, 40) * 1000L)
            if (state != "RINGING") return
            ours = true
            if (!answer()) { ours = false; Log.w(TAG, "couldn't pick up"); return }
            talking = kotlinx.coroutines.currentCoroutineContext()[Job]
            if (testing) tryOut() else converse(who)
        } finally { withContext(NonCancellable) { _live.value = null; talking = null; DeskService.stop(context) } }
    }

    /** Everything is loaded while it still rings, so the caller hears "hello" at once. */
    private fun launchReady() = scope.launch(Dispatchers.IO) { runCatching { if (testLine == null) shellLine.connect(); for (t in listOf(Tongue.TAMIL, Tongue.ENGLISH)) for (l in DeskLine.entries) sound(l.text(t), t) } }

    private suspend fun answer(): Boolean {
        runCatching { @Suppress("DEPRECATION") telecom.acceptRingingCall() }.onFailure { Log.w(TAG, "pick up: ${it.message}") }
        if (picked(2_500)) return true
        if (testLine == null && shellLine.connect()?.let { shellLine.answer() } == true && picked(2_500)) return true
        // 4.1.0: a slow phone picks up a moment later. Giving up then would leave the caller on a line with nobody on it.
        return picked(3_500)
    }
    /** Whether the call has been picked up. The phone is asked itself: its word that the state changed can come seconds later. */
    private suspend fun picked(ms: Int): Boolean { var w = 0; while (w < ms) { if (offHook()) return true; if (over) return false; delay(50); w += 50 }; return offHook() }
    @Suppress("DEPRECATION") private fun offHook() = state == "OFFHOOK" || runCatching { context.getSystemService(TelephonyManager::class.java).callState == TelephonyManager.CALL_STATE_OFFHOOK }.getOrDefault(false)
    private suspend fun hangUp(line: CallLine?) { if (over) return; val ok = runCatching { @Suppress("DEPRECATION") telecom.endCall() }.getOrDefault(false); var w = 0; while (!over && w < 1_500) { delay(50); w += 50 }; if (!over) line?.hangUp(); Log.i(TAG, "hung up: $ok") }

    private fun known(n: String): Boolean = n.isNotBlank() && may(Manifest.permission.READ_CONTACTS) && runCatching {
        context.contentResolver.query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(n)), arrayOf(ContactsContract.PhoneLookup._ID), null, null, null)?.use { it.moveToFirst() } == true }.getOrDefault(false)

    /** A call that nobody took: noted, so the caller isn't lost. The phone's own call list says how it ended. */
    private suspend fun missed(who: String, sim: Int, rang: Long) {
        val r = _rules.value; if (r.skips(who, known(who), sim, java.time.LocalTime.now().hour) != null) return
        delay(1_500)
        val how = if (!may(Manifest.permission.READ_CALL_LOG)) null else runCatching { context.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.TYPE, CallLog.Calls.NUMBER), "${CallLog.Calls.DATE} > ?", arrayOf("${rang - 5_000}"), "${CallLog.Calls.DATE} DESC")
            ?.use { c -> var t: Int? = null; while (t == null && c.moveToNext()) if (DeskBook.last10(c.getString(1).orEmpty()) == DeskBook.last10(who)) t = c.getInt(0); t } }.getOrNull()
        if (how != CallLog.Calls.MISSED_TYPE) return
        keep(CallerNote(rang, who, end = "missed"))
    }

    // ---------- the talk ----------

    private val shellLine by lazy { ShellLine(context) }
    private fun line(): CallLine = testLine?.let { TestLine(it) } ?: shellLine

    private suspend fun converse(who: String) {
        val id = System.currentTimeMillis(); val w = _way.value ?: LineWay(); val line = line(); var hearWay = w.hear
        val last = _notes.value.firstOrNull { it.number.isNotBlank() && DeskBook.last10(it.number) == DeskBook.last10(who) && it.spoke }
        val talk = DeskTalk(id, who, last?.let { if (it.tongue == "en") Tongue.ENGLISH else Tongue.TAMIL })
        var end = "talked"; var why = ""
        fun show(stage: String, hearing: Boolean = false) = _live.update { DeskLive(who, id, talk.words, stage, hearing) }
        try {
            show("Talking"); delay(600)
            line.open(w.hear, w.speak)?.let { why = it; end = "failed"; Log.w(TAG, "line: $it"); return }
            if (w.quiet) line.quiet(true)
            var turn = talk.open(); show("Talking")
            while (true) {
                speak(line, turn); if (over || taken || turn.ends) break
                if (System.currentTimeMillis() - id > DeskTalk.LONGEST_MS) { speak(line, DeskTurn(listOf(DeskSay(DeskLine.DONE, talk.speaks)), true)); break }
                show("Listening", true)
                val said = listen(line)
                if (over || taken) break
                if (said is Said.Dead) { val next = CallWay.hears.getOrNull(CallWay.hears.indexOf(hearWay) + 1); if (next == null || line.open(next, w.speak) != null) { end = "failed"; why = "I couldn't hear the caller."; speak(line, DeskTurn(listOf(DeskSay(DeskLine.BYE, talk.speaks)), true)); break }; hearWay = next; turn = DeskTurn(listOf(DeskSay(DeskLine.THERE, talk.speaks))); continue }
                show("Thinking")
                turn = if (said is Said.Sound) understood(talk, said, line.hearsAt) else talk.silence()
                show("Talking")
            }
            if (taken) end = "taken over" else if (over) end = "hung up" else if (end == "talked" && talk.words.none { it.caller }) end = "silent"
        } catch (x: kotlinx.coroutines.CancellationException) { if (taken) end = "taken over" else if (over) end = "hung up"; throw x }
        catch (x: Throwable) { end = "failed"; why = x.message.orEmpty(); Log.w(TAG, "the talk broke off", x) }
        finally { withContext(NonCancellable) {
            line.close(); if (!taken) hangUp(line)
            keep(talk.note(end).copy(why = why)); Log.i(TAG, "call over: $end, ${talk.words.count { it.caller }} answers")
        } }
    }

    private suspend fun speak(line: CallLine, t: DeskTurn) { for (s in t.say) { if (over || taken) return; // A phone without a Tamil voice still answers, in English.
        (sound(s.text, s.tongue) ?: sound(s.line.en, Tongue.ENGLISH))?.let { line.say(it, RATE) } } }

    private sealed class Said { class Sound(val s: ShortArray) : Said(); data object Nothing : Said(); data object Dead : Said() }

    /** Waits for the caller to say something, and for them to finish. */
    private suspend fun listen(line: CallLine, patience: Int = 7_000): Said = withContext(Dispatchers.IO) {
        val ear = TurnEar(line.hearsAt); var waited = 0; var live = false
        while (isActive && !over && !taken) {
            val f = line.next() ?: return@withContext Said.Nothing
            if (!live) live = f.any { it.toInt() != 0 }; waited += 20
            // A living line always hisses a little: nothing but zeros means that this way of hearing doesn't work here.
            if (!live && waited >= 4_000) return@withContext Said.Dead
            ear.feed(f)?.let { return@withContext Said.Sound(it) }
            if (!ear.speaking && ear.quietMs >= patience) return@withContext Said.Nothing
        }
        Said.Nothing
    }

    private suspend fun understood(talk: DeskTalk, s: Said.Sound, rate: Int): DeskTurn {
        val t0 = SystemClock.elapsedRealtime()
        val h = words.of(LineSound.to(s.s, rate, 16_000), 16_000, talk.hears)
        val t1 = SystemClock.elapsedRealtime()
        if (h !is Heard.Words) { Log.i(TAG, "no words: ${if (h is Heard.Trouble) h.line else "noise"}, ${t1 - t0} ms"); return talk.muffled() }
        val smart = if (DeskWords.hollow(h.text)) null else sorted(talk.question, h.text)
        Log.i(TAG, "heard in ${t1 - t0} ms, sorted in ${SystemClock.elapsedRealtime() - t1} ms${if (smart == null) " on the phone alone" else ""}")
        return talk.hear(h.text, smart)
    }

    private suspend fun sorted(q: DeskLine, text: String): DeskRead? = withTimeoutOrNull(2_800) { (runCatching { e.brain.complete(DeskBrain.ask(q, text), emptyList(), {}, temperature = 0.0, unasked = true) }.getOrNull() as? BrainResult.Ok)?.let { DeskBrain.read(it.text) } }

    /** The owner takes the call: JARVIS goes quiet and leaves the line to them. */
    fun takeOver() { if (_live.value == null) return; taken = true; ring?.cancel(); Log.i(TAG, "taken over") }

    // ---------- its voice on the phone ----------

    private val made = java.util.concurrent.ConcurrentHashMap<String, ShortArray>(); private val making = Mutex()
    private val shelf get() = File(context.filesDir, "desk").apply { mkdirs() }

    /** One line as sound for the phone line: made once, then kept. */
    private suspend fun sound(text: String, t: Tongue): ShortArray? {
        val own = _rules.value.ownVoice; val key = "${if (own) e.settings.value.elevenVoiceId.take(12) else "phone"}-${if (t == Tongue.ENGLISH) "en" else "ta"}-${Integer.toHexString(text.hashCode())}"
        made[key]?.let { return it }
        return making.withLock {
            made[key]?.let { return it }
            val f = File(shelf, "$key.wav")
            val s = withContext(Dispatchers.IO) { runCatching { f.takeIf { it.exists() }?.let { LineSound.fromWav(it.readBytes())?.first } }.getOrNull() } ?: run {
                val (raw, rate) = e.lineSound(text, t == Tongue.TAMIL, own) ?: return null
                LineSound.ready(LineSound.to(raw, rate, RATE), RATE).also { x -> if (x.isNotEmpty()) withContext(Dispatchers.IO) { runCatching { f.writeBytes(LineSound.wav(x, RATE)) } } }
            }
            s.takeIf { it.isNotEmpty() }?.also { made[key] = it }
        }
    }

    /** Makes every line ahead of time. */
    fun prepare() = scope.launch(Dispatchers.Default) {
        val all = listOf(Tongue.TAMIL, Tongue.ENGLISH).flatMap { t -> DeskLine.entries.map { it.text(t) to t } + DeskTest.said.map { it.text(t) to t } }; var bad = 0
        all.forEachIndexed { i, (text, t) -> _voices.value = "Making my voice ready: ${i + 1} of ${all.size}"; if (sound(text, t) == null) bad++ }
        _voices.value = when { bad == 0 -> ""; bad >= all.size -> "I couldn't make my voice for the line. Check the phone's text-to-speech."; else -> "The phone has no Tamil voice yet. Add it under Settings, Text-to-speech, Google, Install voice data." }
        Log.i(TAG, "lines ready: ${all.size - bad} of ${all.size}")
    }

    /** What the helper finds on this phone, tried without a call; for the test and for finding faults. */
    suspend fun facts(): String { val st = Helper.state(context); if (st != HelperState.READY) return "helper: $st"; val s = shellLine.connect() ?: return "helper: didn't start"
        val f = withContext(Dispatchers.IO) { runCatching { s.facts() }.getOrElse { it.message } }; val ways = CallWay.speaks.map { w -> "$w=${shellLine.open(if (w >= 2) CallWay.HEAR_REDIRECT else CallWay.HEAR_CALLER, w) ?: "open"}" }; val live = shellLine.next()?.size ?: -1; shellLine.close(); return "helper: ready, $f, ways $ways, a piece of $live" }

    /** For the emulator test: as if the test call had been made. */
    fun pretend() { if (_way.value == null) _way.value = LineWay(at = 1) }

    // ---------- the test call ----------

    private var testNumber = ""; private var reply: CompletableDeferred<Boolean>? = null
    fun startTest(from: String) { testNumber = from.filter { it.isDigit() }; _test.value = if (testNumber.length < 6) TestRun(DeskTest.FAILED, "Type the number you'll call from.") else TestRun(DeskTest.WAITING, "Now call this phone from that number. I'll pick up after one ring or two."); prepare() }
    fun stopTest() { if (_live.value != null) scope.launch { ring?.cancelAndJoin(); hangUp(null) }; _test.value = null; testNumber = "" }
    fun tell(yes: Boolean) { reply?.complete(yes) }

    private suspend fun yes(line: CallLine, step: DeskTest, words: DeskTest.Words, show: String, way: Int): Boolean? {
        val r = CompletableDeferred<Boolean>(); reply = r; _test.value = TestRun(step, show, way)
        // Says it again every few seconds until the owner has pressed one of the two buttons.
        repeat(10) {
            for (t in listOf(Tongue.ENGLISH, Tongue.TAMIL)) { if (r.isCompleted) return r.await(); if (over) return null; sound(words.text(t), t)?.let { line.say(it, RATE) } }
            withTimeoutOrNull(2_500) { r.await() }?.let { return it }; if (over) return null
        }
        return null
    }

    private suspend fun tryOut() {
        val line = line(); var good = -1; var hear = CallWay.HEAR_CALLER; var unanswered = false
        try {
            _live.update { it?.copy(stage = "Test call") }; delay(700)
            for ((i, s) in CallWay.speaks.withIndex()) {
                val no = line.open(if (s >= CallWay.SPEAK_REDIRECT) CallWay.HEAR_REDIRECT else hear, s); if (no != null) { Log.i(TAG, "test: way $s: $no"); continue }
                val a = yes(line, DeskTest.SPEAK, DeskTest.HELLO, "Do you hear me in the other phone? This is way ${i + 1} of ${CallWay.speaks.size}.", i); if (a == null) { unanswered = true; break }
                line.hush(); Log.i(TAG, "test: way $s ${if (a) "is heard" else "isn't heard"}"); if (a) { good = s; break }
            }
            if (over) { _test.value = TestRun(DeskTest.FAILED, "The call ended before I was done. Try once more."); return }
            if (unanswered) { _test.value = TestRun(DeskTest.FAILED, "Nobody pressed Yes or No here, so I stopped. Try once more, with this phone beside you."); return }
            if (good < 0) { _test.value = TestRun(DeskTest.FAILED, "None of my ways to speak reaches the other phone. This phone's maker has closed them, so I can't talk to callers here. I can still note missed calls and answer them on WhatsApp."); return }
            if (good >= CallWay.SPEAK_REDIRECT) hear = CallWay.HEAR_REDIRECT
            // With the phone's own microphone shut, a caller doesn't hear the room.
            val quiet = line.quiet(true) && yes(line, DeskTest.QUIET, DeskTest.STILL, "I've shut this phone's microphone, so callers don't hear the room. Do you still hear me?", good) == true
            if (!quiet) line.quiet(false)
            _test.value = TestRun(DeskTest.HEAR, "Now say something into the other phone, like your town.", good)
            var heard = ""; var tries = 0
            while (heard.isBlank() && tries < 5 && !over) {
                val t = if (tries % 2 == 0) Tongue.ENGLISH else Tongue.TAMIL; sound(DeskTest.ASK.text(t), t)?.let { line.say(it, RATE) }
                when (val s = listen(line, 9_000)) {
                    is Said.Sound -> when (val h = words.of(LineSound.to(s.s, line.hearsAt, 16_000), 16_000, null)) { is Heard.Words -> heard = h.text; is Heard.Trouble -> { _test.value = TestRun(DeskTest.HEAR, if (h.line == "no key") "I need your free Groq key to understand callers." else "I hear you, but I can't reach Groq just now (${h.line}).", good); tries++ }; else -> tries++ }
                    Said.Dead -> { hear = CallWay.hears.getOrNull(CallWay.hears.indexOf(hear) + 1) ?: break; if (line.open(hear, good) != null) break; if (quiet) line.quiet(true) }
                    Said.Nothing -> tries++
                }
            }
            if (heard.isBlank()) { _test.value = TestRun(DeskTest.FAILED, if (over) "The call ended before I was done. Try once more." else "You hear me, but I can't hear you on this phone's line. I can still note missed calls and answer them on WhatsApp."); return }
            val w = LineWay(hear, good, quiet, System.currentTimeMillis()); _way.value = w; store.put(WAY, JarvisJson.encodeToString(LineWay.serializer(), w))
            _test.value = TestRun(DeskTest.DONE, "It works. I can talk to callers on this phone." + if (quiet) "" else " This phone's microphone stays open while I talk, so callers may hear the room.", good, heard)
            sound(DeskTest.THANKS.text(Tongue.ENGLISH), Tongue.ENGLISH)?.let { line.say(it, RATE) }
        } finally { withContext(NonCancellable) { line.close(); hangUp(line); reply = null; testNumber = "" } }
    }

    // ---------- what's kept, and who hears of it ----------

    private fun save() { store.put(NOTES, DeskBook.toJson(_notes.value)) }
    private fun change(id: Long, f: (CallerNote) -> CallerNote) { _notes.update { l -> l.map { if (it.id == id) f(it) else it } }; save() }
    fun seen() { if (_notes.value.any { !it.seen }) { _notes.update { l -> l.map { it.copy(seen = true) } }; save() } }
    fun forget(id: Long) { _notes.update { l -> l.filterNot { it.id == id } }; save() }
    fun find(id: Long) = _notes.value.firstOrNull { it.id == id }

    private fun keep(n: CallerNote) {
        val r = _rules.value; val today = java.time.LocalDate.now(); val zone = java.time.ZoneId.systemDefault()
        // One answer on WhatsApp a day is enough for somebody who rings five times.
        val told = _notes.value.any { it.reply in setOf("sent", "waits") && DeskBook.last10(it.number) == DeskBook.last10(n.number) && java.time.Instant.ofEpochMilli(it.id).atZone(zone).toLocalDate() == today }
        val x = n.copy(crm = if (n.forCrm) "waits" else "", reply = if (!r.reply || told || n.end == "taken over" || n.number.filter(Char::isDigit).length < 10) "skipped" else "waits")
        _notes.update { listOf(x) + it }; save(); show(x); Log.i(TAG, "noted: ${n.end}, ${n.want.ifBlank { "nothing said" }}, office ${x.crm.ifBlank { "no" }}, reply ${x.reply}")
        scope.launch(Dispatchers.IO) { sync() }
        scope.launch(Dispatchers.Default) { delay(2_500); replies() }
    }

    private fun show(n: CallerNote) = runCatching {
        val nm = context.getSystemService(NotificationManager::class.java); nm.createNotificationChannel(NotificationChannel("front_desk", "Callers", NotificationManager.IMPORTANCE_HIGH))
        fun note(title: String, text: String) = Notification.Builder(context, "front_desk").setSmallIcon(com.jithish.jarvis.R.drawable.ic_tile).setContentTitle(title).setContentText(text).setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(context, 37, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_DESK, true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        // On the lock screen: that somebody called, not who or why.
        nm.notify((3_700_000 + n.id % 100_000).toInt(), note(if (n.urgent) "May be urgent: ${n.title}" else n.title, n.line).setStyle(Notification.BigTextStyle().bigText(n.line)).setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(note("Front desk", if (n.urgent) "A caller, may be urgent" else "A new caller").build()).build())
    }

    private fun helperGone() = runCatching {
        val today = java.time.LocalDate.now().toString(); if (store.get(GONE) == today) return@runCatching; store.put(GONE, today)
        e.deskNotice("I couldn't pick up a customer's call: the helper app Shizuku has stopped, as it does after a restart. Open it and press Start.")
    }

    private val syncing = Mutex()
    /** Sends what waits to the office's list. Nothing is lost when it can't: it stays here and goes later. */
    suspend fun sync(): Unit = syncing.withLock {
        val t = System.currentTimeMillis()
        // An office phone that was saving at the same moment can push the new one out, so each is sent a second time a few minutes later. The list takes the same one only once.
        for (n in _notes.value.filter { it.crm == "waits" || it.crm == "sent" && t - it.crmAt > 170_000 }.sortedBy { it.id }) {
            val r = e.learner.enquiry(n.lead())
            Log.i(TAG, "office list: $r")
            when (r) { "saved" -> { _office.value = ""; val again = n.crm == "sent"; change(n.id) { it.copy(crm = if (again) "saved" else "sent", crmAt = System.currentTimeMillis()) }; if (!again) scope.launch(Dispatchers.IO) { delay(180_000); sync() } }
                "closed" -> { _office.value = "The office's list isn't open to me yet, so new callers stay here."; return@withLock }
                "sign in" -> { _office.value = "Sign in to CarevaPlus under My business, and I'll put new callers in the office's list."; return@withLock }
                else -> { _office.value = "I can't reach the office's list just now. I'll try again."; return@withLock } }
        }
        if (_notes.value.none { it.crm == "waits" }) _office.value = ""
    }

    private val sending = Mutex()
    /** The WhatsApp answers that wait. They go when the phone is unlocked and nobody is in the middle of something, or when the owner says so. */
    suspend fun replies(now: Boolean = false) {
        if (!sending.tryLock()) return
        try {
            for (n in _notes.value.filter { it.reply == "waits" }.sortedBy { it.id }) {
                if (System.currentTimeMillis() - n.id > 12 * 3_600_000L && !now) { change(n.id) { it.copy(reply = "too late") }; continue }
                if (_live.value != null || state != "IDLE" || JarvisAccessibility.instance == null || e.sensors.locked() || !now && !free()) return
                val said = e.act(ToolCall("desk", Tools.MESSAGE, buildJsonObject { put("to", n.number); put("text", _rules.value.replyFor(n)); put("app", "whatsapp") }.toString()))
                change(n.id) { it.copy(reply = if (said.startsWith("Sent")) "sent" else "not sent") }; Log.i(TAG, "answer on WhatsApp: ${said.startsWith("Sent")}"); delay(1_200)
            }
        } finally { sending.unlock() }
    }
    fun replyNow(id: Long) = scope.launch(Dispatchers.Default) { change(id) { it.copy(reply = "waits") }; replies(true) }

    /** The home screen or JARVIS is in front, so opening WhatsApp for a moment disturbs nothing. */
    private fun free(): Boolean { val f = JarvisAccessibility.instance?.frontApp() ?: return false; if (f == context.packageName) return !e.micBusy
        return f == context.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName }

    init {
        // Unlocking the phone is the moment for whatever waited.
        ContextCompat.registerReceiver(context, object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { if (_notes.value.any { it.reply == "waits" || it.crm == "waits" || it.crm == "sent" }) scope.launch(Dispatchers.Default) { delay(3_000); launch { sync() }; replies() } } }, IntentFilter(Intent.ACTION_USER_PRESENT), ContextCompat.RECEIVER_EXPORTED)
    }

    companion object { const val TAG = "JarvisDesk"; const val RATE = 16_000; private const val RULES = "desk_rules"; private const val NOTES = "desk_notes"; private const val WAY = "desk_way"; private const val GONE = "desk_gone" }
}

/** The phone rings, is picked up, or is put down. */
class PhoneReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val s = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        @Suppress("DEPRECATION") val n = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
        val sub = intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", intent.getIntExtra("subscription", -1))
        val slot = intent.getIntExtra("android.telephony.extra.SLOT_INDEX", intent.getIntExtra("slot", intent.getIntExtra("phone", -1))).let { if (it >= 0) it else if (sub >= 0 && Build.VERSION.SDK_INT >= 29) android.telephony.SubscriptionManager.getSlotIndex(sub) else -1 }
        JarvisApp.engine.desk.phone(s, n, if (slot in 0..3) slot else -1)
    }
}

/** Keeps JARVIS awake for the length of a call, with a note that has a button to take the call. */
class DeskService : android.app.Service() {
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val desk = JarvisApp.engine.desk; if (intent?.action == TAKE) desk.takeOver()
        try { if (Build.VERSION.SDK_INT >= 34) startForeground(NOTE, note(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(NOTE, note()); up = true } catch (x: Exception) { Log.w(CallDesk.TAG, "without its own service: ${x.message}"); stopSelf() }
        if (desk.live.value == null && intent?.action != START || stopped > started) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
        return START_NOT_STICKY
    }
    override fun onDestroy() { up = false; super.onDestroy() }
    private fun note(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("desk_call", "Talking to a caller", NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null) })
        val take = PendingIntent.getService(this, 38, Intent(this, DeskService::class.java).setAction(TAKE), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "desk_call").setSmallIcon(com.jithish.jarvis.R.drawable.ic_tile).setOngoing(true).setContentTitle("JARVIS is at the front desk").setContentText("It answers if you don't.").setContentIntent(PendingIntent.getActivity(this, 39, Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_DESK, true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .addAction(Notification.Action.Builder(null, "I'll take it", take).build()).build()
    }
    companion object {
        private const val NOTE = 1237; private const val TAKE = "take"; private const val START = "start"
        @Volatile private var up = false; @Volatile private var started = 0L; @Volatile private var stopped = 0L
        fun start(c: Context) { started = SystemClock.elapsedRealtime(); runCatching { c.startForegroundService(Intent(c, DeskService::class.java).setAction(START)) }.onFailure { Log.w(CallDesk.TAG, "service not allowed now: ${it.message}") } }
        fun stop(c: Context) { stopped = SystemClock.elapsedRealtime(); if (up) c.stopService(Intent(c, DeskService::class.java)) }
    }
}
