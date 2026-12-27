package com.jithish.ear

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import android.util.Log

/**
 * Stands in for the phone's speech recognizer, so two versions of JARVIS can be timed on the same sentence said the
 * same way. It "hears" the words in the setting jarvis_ear, one every 260 ms, gives them 220 ms after they're said, and
 * ends the turn the way a real one does: after the silence it was asked to wait for, or as soon as it's told to stop.
 */
class Ear : RecognitionService() {
    private val main = Handler(Looper.getMainLooper())
    private var turn = 0

    override fun onStartListening(intent: Intent, cb: Callback) {
        val my = ++turn; val words = Settings.Global.getString(contentResolver, "jarvis_ear").orEmpty().split(' ').filter { it.isNotBlank() }
        val silence = (intent.extras?.get(android.speech.RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS) as? Number)?.toLong() ?: 1500L
        Log.i("Ear", "start, silence $silence, ${words.size} words"); cb.readyForSpeech(Bundle())
        fun at(ms: Long, what: () -> Unit) = main.postDelayed({ if (my == turn) runCatching(what) }, ms)
        if (words.isEmpty()) { at(4_000) { cb.error(SpeechRecognizer.ERROR_SPEECH_TIMEOUT) }; return }
        val lead = 300L; val each = 260L; val end = lead + words.size * each
        at(lead) { cb.beginningOfSpeech() }
        for (t in 0L..(end + silence + 400) step 50) at(t) { cb.rmsChanged(if (t in lead..end) 7f + (t / 50 % 3) else -1f + (t / 50 % 2) * 0.4f) }
        for (i in words.indices) at(lead + (i + 1) * each + 220) { cb.partialResults(result(words.take(i + 1))) }
        at(end) { Log.i("Ear", "last word") }
        over = { cb.results(result(words)); Log.i("Ear", "results") }
        at(end + silence) { cb.endOfSpeech() }; at(end + silence + 180) { over?.invoke(); over = null }
        shown = words.size
    }
    private var over: (() -> Unit)? = null; private var shown = 0
    override fun onStopListening(cb: Callback) { Log.i("Ear", "stop"); val o = over ?: return; over = null; turn++; main.postDelayed({ runCatching(o) }, 120) }
    override fun onCancel(cb: Callback) { Log.i("Ear", "cancelled"); turn++; over = null }
    private fun result(w: List<String>) = Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(w.joinToString(" "))) }
}
