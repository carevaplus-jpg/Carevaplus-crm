package com.jithish.jarvis.tv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.jithish.jarvis.core.Lang
import com.jithish.jarvis.core.Mix
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/** Listens through the remote's microphone, with the TV's own speech service. */
class WallEar(private val activity: Activity, private val part: (String) -> Unit, private val level: (Float) -> Unit, private val done: (String) -> Unit, private val fail: (String) -> Unit) {
    private var r: SpeechRecognizer? = null; var open = false; private set
    private fun ask() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN").putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, activity.packageName)
        .putExtra("android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES", arrayOf("ta-IN"))

    fun start() {
        stop()
        if (!SpeechRecognizer.isRecognitionAvailable(activity)) { window(); return }
        val s = SpeechRecognizer.createSpeechRecognizer(activity); r = s; open = true
        s.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) { level(((v + 2f) / 12f).coerceIn(0f, 1f)) }
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(t: Int, p: Bundle?) {}
            override fun onPartialResults(b: Bundle?) { b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let(part) }
            override fun onResults(b: Bundle?) { stop(); val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty(); if (t.isBlank()) fail("I didn't catch that. Press OK and try again.") else done(t) }
            override fun onError(e: Int) { stop(); Log.i(WallLink.TAG, "listening ended: $e")
                // Some TVs let other apps use the microphone only through their own listening window.
                if (e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS || e == SpeechRecognizer.ERROR_AUDIO || e == SpeechRecognizer.ERROR_CLIENT) window()
                else fail(when (e) { SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I didn't catch that. Press OK and try again."; SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER -> "The TV needs the internet to understand you."; else -> "The TV couldn't listen just now." }) }
        })
        runCatching { s.startListening(ask()) }.onFailure { stop(); window() }
    }

    private fun window() { runCatching { @Suppress("DEPRECATION") activity.startActivityForResult(ask(), WINDOW) }.onFailure { fail("This TV doesn't let me use its microphone. Say \"Hey Jarvis\" to your phone; the answer shows here.") } }
    fun result(code: Int, data: Intent?) { val t = if (code == Activity.RESULT_OK) data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty() else ""; if (t.isBlank()) fail("") else done(t) }
    fun stop() { open = false; r?.let { runCatching { it.cancel() }; runCatching { it.destroy() } }; r = null }
    companion object { const val WINDOW = 37 }
}

/** Speaks what the phone has JARVIS say, from the TV's own speakers. */
class WallMouth(context: Context, private val busy: (Boolean) -> Unit) {
    private var ready = false; private val count = AtomicInteger(); private val waiting = ArrayList<String>()
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { s -> made(s) }
    private fun made(s: Int) { ready = s == TextToSpeech.SUCCESS; Log.i(WallLink.TAG, "voice ${if (ready) "ready" else "missing"}")
        if (ready) { tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() { override fun onStart(i: String?) {}; override fun onDone(i: String?) = one(); @Deprecated("") override fun onError(i: String?) = one(); override fun onStop(i: String?, x: Boolean) = one() }); val l = waiting.toList(); waiting.clear(); l.forEach(::say) } }
    private fun one() { if (count.decrementAndGet() <= 0) { count.set(0); busy(false) } }
    fun say(text: String) {
        if (!ready) { if (waiting.size < 6) waiting += text; return }
        for ((_, p) in Mix.speechParts(text).ifEmpty { listOf(false to text) }) { if (p.isBlank()) continue
            val want = if (Lang.isTamil(p)) listOf(Locale("ta", "IN")) else listOf(Locale("en", "IN"), Locale.UK, Locale.US); val at = want.firstOrNull { tts.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE } ?: continue
            tts.language = at; count.incrementAndGet(); busy(true); if (tts.speak(p, TextToSpeech.QUEUE_ADD, null, "w${System.nanoTime()}") != TextToSpeech.SUCCESS) one() }
    }
    fun hush() { waiting.clear(); runCatching { tts.stop() }; count.set(0); busy(false) }
    fun close() { runCatching { tts.shutdown() } }
}
