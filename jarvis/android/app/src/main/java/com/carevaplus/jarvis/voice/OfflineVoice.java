package com.carevaplus.jarvis.voice;

import android.content.Context;
import android.util.Log;

import com.carevaplus.jarvis.AndroidSpeaker;
import com.carevaplus.jarvis.Lang;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;

import java.io.File;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The voice that needs no internet or credits. English uses the downloaded Piper "alan" voice through
 * sherpa-onnx; if it is missing or cannot load, and for Tamil, the phone's own text-to-speech speaks.
 */
public final class OfflineVoice {
    private static final String TAG = "OfflineVoice";

    private final Context app;
    private final File dir;
    private final Object systemLock = new Object();
    private final Object engineLock = new Object();     // held while the model loads; stop() never takes it
    private volatile AndroidSpeaker system;
    private OfflineTts engine;
    private boolean engineFailed;
    private volatile PcmPlayer playing;
    private volatile Consumer<String> onSpoke = k -> { };

    /** Told "offline" when the downloaded voice starts playing, or "phone" when the phone's own voice is asked to speak. */
    public void setOnSpoke(Consumer<String> c) { onSpoke = c == null ? k -> { } : c; }

    public OfflineVoice(Context c) {
        app = c.getApplicationContext();
        dir = voiceDir(app);
    }

    public static File voiceDir(Context c) { return new File(c.getApplicationContext().getFilesDir(), "voice"); }

    /**
     * Speaks and returns when finished or stopped. With the sherpa voice it blocks while generating and
     * playing, so call it from a worker thread. {@code cancelled} is the caller's own token (checked
     * before each step), so an interrupt can never be lost between the caller's check and this call.
     */
    public void say(String text, String lang, BooleanSupplier cancelled) {
        String t = VoicePolicy.speakable(text);
        if (t.isEmpty() || cancelled.getAsBoolean()) return;
        if (!Lang.TA.equals(lang)) {
            OfflineTts tts = engine();
            if (cancelled.getAsBoolean()) return;
            if (tts != null && speakWithSherpa(tts, t, cancelled)) return;
        }
        if (cancelled.getAsBoolean()) return;
        systemSpeaker().say(t, lang);
        onSpoke.accept("phone");
    }

    /** Never waits for model loading. */
    public void stop() {
        PcmPlayer p = playing;
        if (p != null) p.stop();
        AndroidSpeaker s = system;
        if (s != null) s.stop();
    }

    private AndroidSpeaker systemSpeaker() {
        synchronized (systemLock) {
            if (system != null && system.isFailed()) {      // e.g. the owner has installed an engine since: start afresh
                system.shutdown();
                system = null;
            }
            if (system == null) system = AndroidSpeaker.create(app);
            return system;
        }
    }

    /** The phone-voice speaker (re-created if it had failed). Do not call from the main thread if you will wait on it. */
    public AndroidSpeaker phoneSpeaker() { return systemSpeaker(); }

    /** Throws the phone-voice speaker away so the next use starts a new engine. */
    public void resetPhoneSpeaker() {
        synchronized (systemLock) {
            if (system != null) system.shutdown();
            system = null;
        }
    }

    /** Loads the sherpa-onnx voice once. Any failure (files missing, native library missing) means "use the phone voice". */
    private OfflineTts engine() {
        synchronized (engineLock) { return loadEngine(); }
    }

    private OfflineTts loadEngine() {
        if (engine != null) return engine;
        if (engineFailed || !VoiceFiles.isReady(dir)) return null;
        try {
            OfflineTtsVitsModelConfig vits = new OfflineTtsVitsModelConfig();
            vits.setModel(new File(dir, VoiceFiles.MODEL).getPath());
            vits.setTokens(new File(dir, VoiceFiles.TOKENS).getPath());
            vits.setDataDir(new File(dir, VoiceFiles.DATA_DIR).getPath());
            OfflineTtsModelConfig model = new OfflineTtsModelConfig();
            model.setVits(vits);
            model.setNumThreads(2);
            model.setProvider("cpu");
            OfflineTtsConfig config = new OfflineTtsConfig();
            config.setModel(model);
            engine = new OfflineTts(null, config);
        } catch (Throwable t) {                // includes UnsatisfiedLinkError when the native library is absent
            Log.w(TAG, "sherpa voice unavailable, using the phone's voice", t);
            engineFailed = true;
            engine = null;
        }
        return engine;
    }

    private boolean speakWithSherpa(OfflineTts tts, String text, BooleanSupplier cancelled) {
        PcmPlayer player = new PcmPlayer(tts.sampleRate());
        playing = player;
        final boolean[] marked = {false};
        try {
            tts.generateWithCallback(text, 0, 1.0f, samples -> {
                if (cancelled.getAsBoolean()) return 0;
                if (!marked[0]) { marked[0] = true; onSpoke.accept("offline"); }
                player.write(samples);
                return cancelled.getAsBoolean() ? 0 : 1;
            });
            if (!cancelled.getAsBoolean()) player.finish();
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "sherpa speech failed", t);
            return player.hasAudio();          // already spoke part of it: do not repeat it with another voice
        } finally {
            player.stop();
            playing = null;
        }
    }
}
