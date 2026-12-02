package com.carevaplus.jarvis;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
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
    private Context app;
    private boolean ready;
    private volatile boolean failed;
    private volatile String failReason;
    private Integer earlyStatus;                 // onInit that ran inside the TextToSpeech constructor
    private final CountDownLatch initDone = new CountDownLatch(1);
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
        s.app = app;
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
            TextToSpeech t = new TextToSpeech(app, this);
            synchronized (this) {
                tts = t;
                if (earlyStatus != null) { int st = earlyStatus; earlyStatus = null; onInit(st); }
            }
        } catch (RuntimeException e) {
            Log.w("AndroidSpeaker", "could not create speech engine", e);
            fail(reasonForInitFailure());
        }
    }

    /** True once the engine could not start or speak; the owner of this speaker should discard it and create a new one. */
    public boolean isFailed() { return failed; }

    /** Why it failed (a VoiceStatus reason), or null. */
    public String failReason() { return failReason; }

    /**
     * Waits for the engine's start-up result.
     * @return true if the engine is up and usable; false if it failed or did not answer in time.
     */
    public boolean awaitReady(long timeoutMs) {
        try {
            initDone.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        synchronized (this) { return ready && !failed; }
    }

    /** Releases the engine. The speaker cannot be used afterwards. */
    public synchronized void shutdown() {
        failed = true;
        ready = false;
        pendingText = null;
        pendingLang = null;
        TextToSpeech t = tts;
        tts = null;
        if (t != null) { try { t.shutdown(); } catch (RuntimeException ignored) { } }
        initDone.countDown();
    }

    /** No engine installed at all, or one that is installed but did not start. Decided from the package manager. */
    private String reasonForInitFailure() {
        try {
            if (app != null) {
                PackageManager pm = app.getPackageManager();
                java.util.List<?> svc = pm.queryIntentServices(new Intent("android.intent.action.TTS_SERVICE"), 0);
                if (svc == null || svc.isEmpty()) return VoiceStatus.NO_TTS_ENGINE;
                return VoiceStatus.TTS_INIT_FAILED;
            }
        } catch (RuntimeException ignored) { }
        return VoiceStatus.TTS_INIT_FAILED;
    }

    private synchronized void fail(String reason) {
        failed = true;
        failReason = reason;
        initDone.countDown();
        pendingText = null;
        pendingLang = null;
        VoiceStatus.get().report(reason);
    }

    @Override
    public synchronized void onInit(int status) {
        if (failed) return;                         // shut down while starting
        if (tts == null) { earlyStatus = status; return; }   // called from inside the constructor: handled right after it
        if (status != TextToSpeech.SUCCESS) {
            fail(reasonForInitFailure());
            return;
        }
        ready = true;
        failReason = null;
        VoiceStatus.get().clear(VoiceStatus.NO_TTS_ENGINE);
        VoiceStatus.get().clear(VoiceStatus.TTS_INIT_FAILED);
        VoiceStatus.get().clear(VoiceStatus.TTS_SPEAK_FAILED);
        initDone.countDown();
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
        else VoiceStatus.get().clear(VoiceStatus.TTS_SPEAK_FAILED);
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
        if (ready && tts != null) tts.stop();
    }
}
