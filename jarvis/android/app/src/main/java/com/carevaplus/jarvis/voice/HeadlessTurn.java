package com.carevaplus.jarvis.voice;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;

import com.carevaplus.jarvis.Assistant;
import com.carevaplus.jarvis.AssistantCore;
import com.carevaplus.jarvis.BrainFactory;
import com.carevaplus.jarvis.ChatStore;
import com.carevaplus.jarvis.Lang;
import com.carevaplus.jarvis.Phrases;
import com.carevaplus.jarvis.Speaker;
import com.carevaplus.jarvis.TvCommand;
import com.carevaplus.jarvis.tv.TvController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * One spoken question and answer with nobody looking at the screen (screen off or locked): recognise
 * the question, run it through AssistantCore (locked = the keyguard is up) and speak every reply.
 * Main thread only; done runs once when the turn is over.
 */
public final class HeadlessTurn implements RecognitionListener, AssistantCore.View, AssistantCore.Actions {
    private static final String TAG = "HeadlessTurn";
    private static final long SILENCE_MS = 8_000;
    static final long TURN_TIMEOUT_MS = 30_000;       // start() until a result arrives
    static final long ANSWER_TIMEOUT_MS = 90_000;

    private final Context app;
    private final Runnable done;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Speaker speaker;
    private final Runnable silence = () -> {
        Log.i(TAG, "nothing said");
        finish();
    };
    private final Runnable turnWatchdog = () -> {
        Log.w(TAG, "recognition did not finish");
        finish();
    };
    private final Runnable tooSlow = () -> {
        Log.w(TAG, "answer took too long");
        finish();
    };

    private SpeechRecognizer recognizer;
    private AssistantCore core;
    private boolean finished;
    private boolean locked;
    private boolean spoke;
    private boolean tvPending;
    private int spokenChars;
    private String lang = Lang.EN;
    private String lastNote;

    public HeadlessTurn(Context c, Runnable done) {
        this.app = c.getApplicationContext();
        this.done = done;
        this.speaker = Assistant.speaker(app);
    }

    /** The speech-input intent for the voice-language setting (also used by the chat screen's mic button). */
    public static Intent recognizerIntent(Context c) {
        return recognizerIntent(c, false);
    }

    /** True when this phone's speech screen closed at once with the language extras, so they are left out. */
    public static boolean plainSpeech(Context c) {
        return BrainFactory.prefs(c).getBoolean(com.carevaplus.jarvis.SttFallback.K_PLAIN, false);
    }

    /** @param plain true: leave out the language extras (the phone's own default language is used). */
    public static Intent recognizerIntent(Context c, boolean plain) {
        android.content.SharedPreferences p = BrainFactory.prefs(c);
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        if (plain || plainSpeech(c)) return i;
        Map<String, Object> extras = VoiceLang.extras(Build.VERSION.SDK_INT,
                p.getString(VoiceLang.K_SETTING, VoiceLang.AUTO), p.getString(VoiceLang.K_LAST, ""));
        for (Map.Entry<String, Object> e : extras.entrySet()) {
            Object v = e.getValue();
            if (v instanceof Boolean) i.putExtra(e.getKey(), (Boolean) v);
            else if (v instanceof ArrayList) {
                @SuppressWarnings("unchecked") ArrayList<String> list = (ArrayList<String>) v;
                i.putStringArrayListExtra(e.getKey(), list);
            } else i.putExtra(e.getKey(), String.valueOf(v));
        }
        return i;
    }

    /** Remembers the language of what was said, so "Auto" on phones without language detection follows it. */
    public static void rememberLanguage(Context c, String said) {
        BrainFactory.prefs(c).edit().putString(VoiceLang.K_LAST, Lang.detect(said)).apply();
    }

    // ------------------------------------------------------------------ turn

    public void start() {
        if (!SpeechRecognizer.isRecognitionAvailable(app)) {
            Log.w(TAG, "no speech recogniser on this phone");
            finish();
            return;
        }
        try {
            recognizer = SpeechRecognizer.createSpeechRecognizer(app);
            recognizer.setRecognitionListener(this);
            Intent i = recognizerIntent(app);
            i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.getPackageName());
            recognizer.startListening(i);
            main.postDelayed(silence, SILENCE_MS);
            main.postDelayed(turnWatchdog, TURN_TIMEOUT_MS);
        } catch (RuntimeException e) {
            Log.w(TAG, "speech recognition failed to start", e);
            finish();
        }
    }

    /** Characters spoken so far; the service waits out the speech before it listens again. */
    public int spokenChars() { return spokenChars; }

    /** Ends the turn early (listening switched off). */
    public void cancel() { finish(); }

    private void finish() {
        if (finished) return;
        finished = true;
        main.removeCallbacks(silence);
        main.removeCallbacks(turnWatchdog);
        main.removeCallbacks(tooSlow);
        releaseRecognizer();
        if (core != null) core.close();
        done.run();
    }

    private void releaseRecognizer() {
        if (recognizer == null) return;
        try {
            recognizer.cancel();
            recognizer.destroy();
        } catch (RuntimeException ignored) { }
        recognizer = null;
    }

    private void ask(String text) {
        rememberLanguage(app, text);
        lang = Lang.detect(text);
        KeyguardManager km = app.getSystemService(KeyguardManager.class);
        PowerManager pm = app.getSystemService(PowerManager.class);
        locked = km == null || pm == null || TurnPolicy.isLocked(km.isKeyguardLocked(), pm.isInteractive());
        Log.i(TAG, "question (" + lang + (locked ? ", locked" : "") + ")");
        core = Assistant.create(app, this, this);
        main.postDelayed(tooSlow, ANSWER_TIMEOUT_MS);
        core.submit(text, locked);
        settleLater();
    }

    /** Runs after the current main-thread work, so a reply spoken in the same step is seen first. */
    private void settleLater() { main.post(this::settle); }

    private void settle() {
        if (finished || core == null || core.isBusy() || tvPending) return;
        if (!spoke && lastNote != null) say(lastNote, Lang.detect(lastNote));   // e.g. a status or error note
        finish();
    }

    private void say(String text, String language) {
        spoke = true;
        spokenChars += text.length();
        Log.i(TAG, "reply (" + language + ", " + text.length() + " chars)");
        speaker.say(text, language);
    }

    // ------------------------------------------------------------------ RecognitionListener

    @Override public void onReadyForSpeech(Bundle params) { }
    @Override public void onBeginningOfSpeech() { main.removeCallbacks(silence); }
    @Override public void onRmsChanged(float rmsdB) { }
    @Override public void onBufferReceived(byte[] buffer) { }
    @Override public void onEndOfSpeech() { }
    @Override public void onPartialResults(Bundle partialResults) { }
    @Override public void onEvent(int eventType, Bundle params) { }

    @Override
    public void onError(int error) {
        Log.i(TAG, "speech recognition error " + error);
        finish();
    }

    @Override
    public void onResults(Bundle results) {
        if (finished) return;
        main.removeCallbacks(silence);
        main.removeCallbacks(turnWatchdog);
        List<String> said = results == null ? null : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        releaseRecognizer();                 // free the mic before answering
        String text = said == null || said.isEmpty() ? "" : said.get(0).trim();
        if (text.isEmpty()) { finish(); return; }
        ask(text);
    }

    // ------------------------------------------------------------------ AssistantCore.View

    @Override
    public void onMessage(ChatStore.Msg m) {
        if ("note".equals(m.role) || "error".equals(m.role)) lastNote = m.text;
    }

    @Override public void onPartial(String soFar) { }

    @Override
    public void onBusy(boolean busy) {
        if (!busy) settleLater();
    }

    /** Always spoken: nobody can read the screen. */
    @Override
    public void onSpeak(String text, String language) {
        if (finished) return;
        say(text, language);
        settleLater();
    }

    @Override
    public void onNeedsSetup() {
        say(Phrases.get("needs_setup", lang), lang);
        settleLater();
    }

    // ------------------------------------------------------------------ AssistantCore.Actions

    @Override
    public void tv(TvCommand c, String language, Consumer<String> spokenResult) {
        tvPending = true;
        TvController.get(app).run(c, language, result -> {      // delivered on the main thread
            tvPending = false;
            spokenResult.accept(result);
            settleLater();
        });
    }

    @Override public void vision(String camera, String question, String language) { cameraRefusal(language); }
    @Override public void liveCamera() { cameraRefusal(lang); }
    @Override public void handMode() { cameraRefusal(lang); }

    private void cameraRefusal(String language) {
        say(Phrases.get(locked ? "unlock" : "open_for_camera", language), language);
        settleLater();
    }
}
