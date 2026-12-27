package com.jithish.jarvis.engine

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.jithish.jarvis.core.Lang
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Listening: Android's speech recognizer, on the phone when the phone supports it,
 * otherwise the phone's normal recognizer. Must be used on the main thread.
 */
class Listener(private val context: Context) {
    interface Callback {
        fun onReady() {}
        fun onLevel(level: Float) {}
        fun onPartial(text: String) {}
        fun onFinal(text: String)
        fun onError(message: String, code: Int)
    }

    private var recognizer: SpeechRecognizer? = null
    private var usingOnDevice = false
    /** Its messages don't wait for the picture that is being drawn, so the end of a sentence is noticed on time. */
    private val main = android.os.Handler.createAsync(context.mainLooper)
    /** Each listening has its number, so word from an earlier one is never taken for this one's. */
    private var seat = 0

    val available: Boolean get() = SpeechRecognizer.isRecognitionAvailable(context)

    /** 0.7.0: hear Tamil and English together and follow a switch mid-sentence (Android 14+ recognizers that support it). */
    var bothLanguages = false

    /** 0.8.0: shorter pauses before the question counts as finished, so answers start sooner. */
    var quickTurns = false

    /** 4.1.0: names and apps to listen out for, and whether a name is one this phone has. People's names only go to a listener that works on the phone itself (true). */
    var hints: (Boolean) -> ArrayList<String> = { ArrayList() }
    var knows: (String) -> Boolean = { false }

    /** One listening, from the first word to the last, with what's needed to try again. */
    private inner class Round(val language: String, var onDevice: Boolean, val callback: Callback, val shortAnswer: Boolean) {
        val id = ++seat; val from = now(); var tries = 0; var done = false; var asked = 0L
        val watch = com.jithish.jarvis.core.TurnWatch(quickTurns, shortAnswer)
        val live get() = id == seat && !done
        private fun now() = android.os.SystemClock.uptimeMillis()

        /** 4.1.0: JARVIS hears for itself when a sentence is whole, instead of sitting out the same silence every time. */
        private val tick = object : Runnable { override fun run() {
            if (!live) return
            val t = now()
            if (asked == 0L) { if (watch.over(t)) { asked = t; android.util.Log.i("JarvisTurn", "heard the end: ${com.jithish.jarvis.core.TurnEnd.sure(watch.words)}"); runCatching { recognizer?.stopListening() } } }
            // The listener has the same words as before and is slow to say so.
            else if (t - asked > 320) { finish(watch.words); return }
            main.postDelayed(this, 40)
        } }

        fun finish(text: String) { if (!live) return; done = true; main.removeCallbacks(tick); android.util.Log.i("JarvisTurn", "words in ${if (asked == 0L) "their own time" else "${maxOf(0, now() - asked)} ms"}"); if (asked != 0L) runCatching { recognizer?.cancel() }; callback.onFinal(text) }

        fun begin() {
            val r = recognizer?.takeIf { usingOnDevice == onDevice } ?: run { drop(); (if (onDevice && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else SpeechRecognizer.createSpeechRecognizer(context)).also { recognizer = it; usingOnDevice = onDevice } }
            main.removeCallbacks(rest)
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { if (live) callback.onReady() }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) { if (live) { val l = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f); watch.level(l, now()); callback.onLevel(l) } }
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { if (live && asked == 0L && watch.words.isNotEmpty()) asked = now() + 600 }
                override fun onError(error: Int) = trouble(error)
                override fun onResults(results: Bundle?) {
                    if (!live) return
                    val all = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    val text = if (all.size > 1) runCatching { com.jithish.jarvis.core.Hearing.pick(all, knows) }.getOrDefault(all[0]) else all.firstOrNull().orEmpty()
                    if (text.isNotBlank()) finish(text) else if (watch.words.isNotBlank()) finish(watch.words) else trouble(SpeechRecognizer.ERROR_NO_MATCH)
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    if (!live) return
                    partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { if (it.isNotBlank()) { watch.heard(it, now()); if (asked == 0L) callback.onPartial(it) } }
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            runCatching { r.startListening(intent(language, shortAnswer, onDevice)) }.onFailure { drop(); trouble(-1) }
            main.removeCallbacks(tick); main.postDelayed(tick, 200)
        }

        private fun again(after: Long, fresh: Boolean = true) { tries++; if (fresh) drop(); main.postDelayed({ if (live) begin() }, after) }

        private fun trouble(error: Int) {
            if (!live) return
            // It heard words and then lost its thread: the words are what counts.
            if (watch.words.isNotBlank() && error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) { finish(watch.words); return }
            val canOnDevice = Build.VERSION.SDK_INT >= 31 && !lacks(language) && runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
            when {
                // The phone's own recognizer may not have this language: try the normal one once.
                onDevice && (error == ERROR_LANGUAGE_NOT_SUPPORTED || error == ERROR_LANGUAGE_UNAVAILABLE || error == SpeechRecognizer.ERROR_CLIENT) -> { if (error != SpeechRecognizer.ERROR_CLIENT) without(language); onDevice = false; again(0); return }
                // No line to the listening service: this phone can listen by itself.
                !onDevice && canOnDevice && tries < 2 && (error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT || error == SpeechRecognizer.ERROR_SERVER) -> { onDevice = true; again(0); return }
                // Busy with the last one, or its service has just been restarted: a moment later it works.
                tries < 2 && now() - from < 2_500 && (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == ERROR_SERVER_DISCONNECTED || error == ERROR_TOO_MANY || error == SpeechRecognizer.ERROR_CLIENT && tries == 0) -> { again(if (tries == 0) 120 else 400); return }
            }
            done = true; main.removeCallbacks(tick); if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) drop()
            callback.onError(describe(error), error)
        }
    }

    /** 4.1.0: that this phone's own listener doesn't have a language is remembered for some days, instead of losing half a second to asking it at every turn. */
    private val own = context.getSharedPreferences("ear", Context.MODE_PRIVATE)
    private fun lacks(language: String) = own.getLong("lacks_$language", 0L).let { it != 0L && System.currentTimeMillis() - it in 0..4 * 86_400_000L }
    private fun without(language: String) { own.edit().putLong("lacks_$language", System.currentTimeMillis()).apply() }

    fun start(language: String, preferOnDevice: Boolean, callback: Callback, shortAnswer: Boolean = false) {
        stop()
        val onDevice = preferOnDevice && Build.VERSION.SDK_INT >= 31 && !lacks(language) &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
        Round(language, onDevice, callback, shortAnswer).begin()
    }

    private fun intent(language: String, shortAnswer: Boolean, onDevice: Boolean) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        if (Build.VERSION.SDK_INT >= 33) runCatching { hints(onDevice) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, it) }
        val (complete, possibly) = com.jithish.jarvis.core.TurnEnd.fallback(quickTurns, shortAnswer)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, complete)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, possibly)
        if (bothLanguages && Build.VERSION.SDK_INT >= 34) {
            val both = arrayListOf("en-IN", "ta-IN")
            putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
            putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES, both)
            putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH, RecognizerIntent.LANGUAGE_SWITCH_BALANCED)
            putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES, both)
        }
    }

    private fun drop() { recognizer?.let { r -> runCatching { r.cancel() }; runCatching { r.destroy() } }; recognizer = null }
    /** 4.1.0: the line to the listener stays open for a minute, so a follow-up is heard from its first word. */
    private val rest = Runnable { drop() }

    fun stop() {
        seat++; val r = recognizer ?: return
        if (runCatching { r.cancel() }.isFailure) drop() else { main.removeCallbacks(rest); main.postDelayed(rest, 60_000) }
    }

    private fun describe(code: Int) = when (code) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I didn't catch that."
        SpeechRecognizer.ERROR_AUDIO -> "The microphone isn't available right now."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "I need microphone permission."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER -> "Listening needs a connection right now."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "The phone's listener is busy. Try again."
        else -> "Listening stopped (code $code)."
    }

    companion object {
        private const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        private const val ERROR_LANGUAGE_UNAVAILABLE = 13
        private const val ERROR_TOO_MANY = 10
        private const val ERROR_SERVER_DISCONNECTED = 11
    }
}

/**
 * Speaking. English goes to JARVIS's neural voice when one is downloaded (0.4.0); Tamil, and
 * everything when no neural voice is chosen, uses the phone's own voices.
 */
class Speaker(
    context: Context,
    private val onIdle: () -> Unit,
    private val neuralChoice: () -> NeuralChoice? = { null },
    onSpeed: (String) -> Unit = {},
    /** 0.8.0: when a cloud voice is chosen, builds its request for a piece of text; null means no cloud voice. */
    private val cloudRequest: () -> ((String) -> com.jithish.jarvis.core.SpeechRequest?)? = { null },
    onCloudProblem: (String) -> Unit = {},
    /** 4.1.0: the cloud voice speaks Tamil too. */
    private val cloudTamil: () -> Boolean = { false },
) {
    /** 4.0.0: the mouths of what is being said, for the character. */
    val lips = com.jithish.jarvis.persona.LipTrack()
    private val neural = NeuralSpeaker(onUtteranceDone = { idleIfDone() }, fallback = { speakPhone(it) }, onSpeed = onSpeed, lips = lips)
    private val cloud = CloudSpeaker(onUtteranceDone = { idleIfDone() }, fallback = { speakLocal(it) }, onProblem = onCloudProblem, lips = lips)
    private val spoken = PhoneLips(lips)

    /** How long the cloud voice took to start, for Settings; -1 when not measured. */
    val cloudFirstSoundMs: Long get() = cloud.lastFirstSoundMs
    private val startedAt = android.os.SystemClock.elapsedRealtime()
    private var ready = false
    private val pending = AtomicInteger(0)
    private val counter = AtomicInteger(0)
    private var rate = 1.0f
    private var pitch = 1.0f
    private var voiceEn: String = ""
    private var voiceTa: String = ""
    private var british = false
    private var britishVoice: Voice? = null
    /** 0.7.0: loudness from the hour's mood, 0 to 1. */
    private var volume = 1f
    private val progress = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = spoken.start(utteranceId)
        override fun onBeginSynthesis(utteranceId: String?, rate: Int, format: Int, channels: Int) = spoken.begin(utteranceId, rate, format, channels)
        override fun onAudioAvailable(utteranceId: String?, audio: ByteArray?) = spoken.sound(utteranceId, audio)
        override fun onDone(utteranceId: String?) { if (utteranceId?.startsWith("file") == true) { files.remove(utteranceId)?.complete(true); return }; if (pending.decrementAndGet() <= 0) { pending.set(0); idleIfDone() } }
        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) { onError(utteranceId, -1) }
        override fun onError(utteranceId: String?, errorCode: Int) { if (utteranceId?.startsWith("file") == true) { files.remove(utteranceId)?.complete(false); return }; onDone(utteranceId) }
        override fun onStop(utteranceId: String?, interrupted: Boolean) { if (utteranceId?.startsWith("file") == true) { files.remove(utteranceId)?.complete(false); return }; pending.set(0); idleIfDone() }
    }

    /** 3.5.0: words being made into a file instead of being said aloud. */
    private val files = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.CompletableDeferred<Boolean>>()
    private val cache = context.applicationContext.cacheDir

    /** [text] in the phone's own English voice, silently, in the form a TV's assistant takes; null when the phone has no such voice. */
    suspend fun asSound(text: String): ByteArray? {
        if (!ready) return null
        val id = "file${counter.incrementAndGet()}"; val to = java.io.File(cache, "$id.wav"); val done = kotlinx.coroutines.CompletableDeferred<Boolean>(); files[id] = done
        return try {
            val at = listOf(Locale("en", "IN"), Locale.US, Locale.UK).firstOrNull { tts.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE } ?: return null
            tts.language = at; tts.setSpeechRate(0.95f); tts.setPitch(1f)
            if (tts.synthesizeToFile(text, Bundle(), to, id) != TextToSpeech.SUCCESS) return null
            if (kotlinx.coroutines.withTimeoutOrNull(5000) { done.await() } != true) return null
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.jithish.jarvis.core.TvSound.fromWav(to.readBytes()) }?.takeIf { it.size > 4000 }
        } catch (e: java.io.IOException) { null } finally { files.remove(id); to.delete() }
    }

    private val filing = kotlinx.coroutines.sync.Mutex()
    /** 3.7.0: [text] in the phone's own voice as sound with its rate, for a phone line; null when the phone has no voice for the language. */
    suspend fun words(text: String, tamil: Boolean): Pair<ShortArray, Int>? {
        var w = 0; while (!ready && w < 4_000) { kotlinx.coroutines.delay(100); w += 100 }; if (!ready) return null
        filing.lock(); val id = "file${counter.incrementAndGet()}"; val to = java.io.File(cache, "$id.wav"); val done = kotlinx.coroutines.CompletableDeferred<Boolean>(); files[id] = done
        return try {
            val at = (if (tamil) listOf(Locale("ta", "IN"), Locale("ta")) else listOf(Locale("en", "IN"), Locale.UK, Locale.US)).firstOrNull { tts.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE } ?: return null
            tts.language = at; (if (tamil) voiceTa else "").takeIf { it.isNotBlank() }?.let { n -> tts.voices?.firstOrNull { it.name == n }?.let { tts.voice = it } }; tts.setSpeechRate(1.0f); tts.setPitch(1f)
            if (tts.synthesizeToFile(text, Bundle(), to, id) != TextToSpeech.SUCCESS || kotlinx.coroutines.withTimeoutOrNull(15_000) { done.await() } != true) return null
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.jithish.jarvis.core.LineSound.fromWav(to.readBytes()) }?.takeIf { it.first.size > 2000 }
        } catch (e: java.io.IOException) { null } finally { files.remove(id); to.delete(); filing.unlock() }
    }

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status -> onInit(status) }

    private fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (ready) tts.setOnUtteranceProgressListener(progress)
    }

    val isSpeaking: Boolean get() = pending.get() > 0 || neural.isSpeaking || cloud.isSpeaking

    /** 3.2.0: turns true the moment something is to be said, so nobody has to keep asking. */
    private val _busy = kotlinx.coroutines.flow.MutableStateFlow(false)
    val busy: kotlinx.coroutines.flow.StateFlow<Boolean> get() = _busy

    /** Puts [busy] right if an engine went quiet without saying so. */
    fun calm() { if (!isSpeaking) _busy.value = false }

    private fun idleIfDone() { if (!isSpeaking) { _busy.value = false; onIdle() } }

    /** How loud JARVIS is right now, 0 to 1, for the HUD. The phone's own voice gives no level, so it's imitated. */
    fun level(): Float {
        if (cloud.isSpeaking) return cloud.level
        if (neural.isSpeaking) return neural.level
        if (pending.get() <= 0) return 0f
        val t = (android.os.SystemClock.elapsedRealtime() - startedAt) / 1000.0
        val v = 0.42 + 0.22 * kotlin.math.sin(t * 13.0) + 0.14 * kotlin.math.sin(t * 7.3 + 1.0) + 0.1 * kotlin.math.sin(t * 29.0)
        return v.toFloat().coerceIn(0f, 1f)
    }

    /** True when English replies will use a downloaded neural voice. */
    val neuralActive: Boolean get() = neuralChoice() != null

    /** Loads the neural voice in the background so the first answer starts quickly. */
    fun warm() { neuralChoice()?.let { neural.warm(it) } }

    /** 4.1.0: gets the voice ready while the owner is still talking: the line to a cloud voice is opened, or the phone's voice loaded. */
    fun warmLine() { val c = cloudRequest(); if (c != null) c("Yes.")?.let { cloud.warm(it) } else warm() }

    /** 0.8.0: makes short lines into sound ahead of time, so "Yes, sir?" plays the instant JARVIS wakes. */
    fun prepare(lines: List<String>) { neuralChoice()?.let { neural.prepare(lines, it, rate) } }

    fun configure(rate: Float, voiceEn: String, voiceTa: String, pitch: Float = 1.0f, british: Boolean = false, volume: Float = 1f) {
        this.rate = rate; this.voiceEn = voiceEn; this.voiceTa = voiceTa; this.pitch = pitch; this.british = british
        this.volume = volume.coerceIn(0.2f, 1f); neural.volume = this.volume; cloud.volume = this.volume
    }

    /**
     * A British English voice that works offline, preferring the deeper male voices that Google's
     * speech engine ships (any phone voice; never a copy of a real person's voice).
     */
    private fun pickBritish(): Voice? {
        britishVoice?.let { return it }
        val all = runCatching { tts.voices.orEmpty().toList() }.getOrDefault(emptyList()).filter { v ->
            v.locale.language == "en" && v.locale.country == "GB" && !v.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
        }
        val preferred = listOf("en-gb-x-rjs", "en-gb-x-gbd", "en-gb-x-gbb")
        val pick = preferred.firstNotNullOfOrNull { p -> all.firstOrNull { it.name.startsWith(p) && !it.isNetworkConnectionRequired } }
            ?: all.firstOrNull { !it.isNetworkConnectionRequired } ?: all.firstOrNull()
        britishVoice = pick
        return pick
    }

    /** Voices installed on the phone for English (India/other) and Tamil. */
    fun voices(): List<Voice> = if (!ready) emptyList() else runCatching {
        tts.voices.orEmpty().filter { v ->
            (v.locale.language == "en" || v.locale.language == "ta") && !v.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
        }.sortedWith(compareBy({ it.locale.language }, { it.isNetworkConnectionRequired }, { it.name }))
    }.getOrDefault(emptyList())

    /**
     * 4.0.0: [text] in JARVIS's own voice, handed to [out] piece by piece instead of to this phone's loudspeaker: the sound,
     * its rate, and with the first of each piece its words. False when only Android's own voice could say it; what couldn't be made goes to [failed].
     */
    fun sendTo(text: String, out: (ShortArray, Int, String?) -> Unit, failed: (String) -> Unit): Boolean {
        if (Lang.isTamil(text) && !(cloudTamil() && cloudRequest() != null)) return false
        cloudRequest()?.let { cloud.send(text, it, out, failed); return true }
        neuralChoice()?.let { neural.send(text, it, rate, out, failed); return true }
        return false
    }

    /** 3.7.0: while the TV has asked, the answer is said there instead of here. */
    @Volatile var away: ((String) -> Unit)? = null

    fun speak(text: String): Boolean {
        if (text.isBlank()) return false
        away?.let { it(text); return false }
        _busy.value = true
        return say(text).also { if (!it) _busy.value = isSpeaking }
    }

    private fun say(text: String): Boolean {
        // 0.7.0: a sentence mixing Tamil and English is spoken in parts, each by a voice that can say it.
        if (cloudTamil() && Lang.tamilShare(text) > 0) cloudRequest()?.let { cloud.speak(text, it); return true }
        val parts = com.jithish.jarvis.core.Mix.speechParts(text)
        if (parts.size > 1 && parts.any { it.first } && parts.any { !it.first }) {
            var any = false
            for ((_, part) in parts) if (speakPhone(part)) any = true
            return any
        }
        if (!Lang.isTamil(text)) {
            val req = cloudRequest()
            if (req != null) { cloud.speak(text, req); return true }
        }
        return speakLocal(text)
    }

    /** The voice on the phone: neural when downloaded, otherwise the phone's own. */
    private fun speakLocal(text: String): Boolean {
        if (!Lang.isTamil(text)) {
            val choice = neuralChoice()
            if (choice != null) { neural.speak(text, choice, rate); return true }
        }
        return speakPhone(text)
    }

    private fun speakPhone(text: String): Boolean {
        if (!ready || text.isBlank()) return false
        val tamil = Lang.isTamil(text)
        val wanted = if (tamil) voiceTa else voiceEn
        val voice = wanted.takeIf { it.isNotBlank() }?.let { name -> runCatching { tts.voices?.firstOrNull { it.name == name } }.getOrNull() }
            ?: if (!tamil && british) pickBritish() else null
        if (voice != null) tts.voice = voice else {
            val locale = if (tamil) Locale("ta", "IN") else Locale("en", "IN")
            if (tts.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) tts.language = locale else tts.language = Locale.US
        }
        tts.setSpeechRate(rate)
        tts.setPitch(pitch)
        pending.incrementAndGet()
        val params = android.os.Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume) }
        val id = "u${counter.incrementAndGet()}"; spoken.words(id, text)
        val result = tts.speak(text, TextToSpeech.QUEUE_ADD, params, id)
        if (result != TextToSpeech.SUCCESS) { if (pending.decrementAndGet() <= 0) { pending.set(0); idleIfDone() }; return false }
        return true
    }

    fun stop() {
        neural.stop()
        cloud.stop()
        pending.set(0); _busy.value = false; spoken.stop(); lips.clear()
        if (ready) runCatching { tts.stop() }
    }

    fun shutdown() = runCatching { tts.shutdown() }
}
