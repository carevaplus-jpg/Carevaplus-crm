package com.carevaplus.jarvis;

import android.content.Context;
import android.speech.tts.TextToSpeech;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Speaks with the phone's own text-to-speech: Tamil (India) or British English, else the default voice. */
public final class AndroidSpeaker implements Speaker, TextToSpeech.OnInitListener {
    private static final int MAX_CHARS = 3900;

    private static final long HANDOFF_TIMEOUT_MS = 2000;

    private volatile TextToSpeech tts;
    private boolean ready;
    private boolean failed;
    private String pendingText;
    private String pendingLang;

    private AndroidSpeaker() { }

    /**
     * Creates the speaker with its engine started on the main looper (some phones, Oppo among them, never
     * finish starting an engine that was created on a worker thread). Safe to call from any thread; from a
     * worker it waits up to 2 seconds for the main thread. If that wait runs out the engine still starts
     * later and say() queues the latest request until it is up.
     */
    public static AndroidSpeaker create(Context c) {
        final Context app = c.getApplicationContext();
        final AndroidSpeaker s = new AndroidSpeaker();
        if (Looper.myLooper() == Looper.getMainLooper()) {
            s.startEngine(app);
            return s;
        }
        final CountDownLatch started = new CountDownLatch(1);
        new Handler(Looper.getMainLooper()).post(() -> {
            try { s.startEngine(app); } finally { started.countDown(); }
        });
        try {
            if (!started.await(HANDOFF_TIMEOUT_MS, TimeUnit.MILLISECONDS)) Log.w("AndroidSpeaker", "main thread slow to start speech engine");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return s;
    }

    private void startEngine(Context app) {
        try {
            tts = new TextToSpeech(app, this);
        } catch (RuntimeException e) {
            Log.w("AndroidSpeaker", "could not create speech engine", e);
            fail(VoiceStatus.TTS_INIT_FAILED);
        }
    }

    private synchronized void fail(String reason) {
        failed = true;
        pendingText = null;
        pendingLang = null;
        VoiceStatus.get().report(reason);
    }

    @Override
    public synchronized void onInit(int status) {
        if (status != TextToSpeech.SUCCESS) {
            boolean none = true;
            try {
                java.util.List<TextToSpeech.EngineInfo> e = tts == null ? null : tts.getEngines();
                none = e == null || e.isEmpty();
            } catch (RuntimeException ignored) { }
            fail(none ? VoiceStatus.NO_TTS_ENGINE : VoiceStatus.TTS_INIT_FAILED);
            return;
        }
        ready = true;
        tts.setPitch(0.9f);
        tts.setSpeechRate(1.0f);
        if (pendingText != null) {
            String t = pendingText, l = pendingLang;
            pendingText = null;
            pendingLang = null;
            speakNow(t, l);
        }
    }

    @Override
    public synchronized void say(String text, String lang) {
        if (text == null || text.trim().isEmpty() || failed) return;
        if (!ready) {            // the engine is still starting: say the latest request once it is up
            pendingText = text;
            pendingLang = lang;
            return;
        }
        speakNow(text, lang);
    }

    private void speakNow(String text, String lang) {
        applyLanguage(lang);
        String t = text.replace("•", "").replace("☐", "").replace("☑", "");
        int r = tts.speak(t.length() > MAX_CHARS ? t.substring(0, MAX_CHARS) : t, TextToSpeech.QUEUE_FLUSH, null, "jarvis");
        if (r != TextToSpeech.SUCCESS) VoiceStatus.get().report(VoiceStatus.TTS_SPEAK_FAILED);
    }

    private void applyLanguage(String lang) {
        Locale wanted = Lang.TA.equals(lang) ? new Locale("ta", "IN") : Locale.UK;
        int r = tts.setLanguage(wanted);
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            Log.i("OfflineVoice", wanted.getLanguage() + " unavailable, using default");
            tts.setLanguage(Locale.getDefault());
        }
    }

    @Override
    public synchronized void stop() {
        pendingText = null;
        pendingLang = null;
        if (ready) tts.stop();
    }
}
