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

/**
 * The voice that needs no internet or credits. English uses the downloaded Piper "alan" voice through
 * sherpa-onnx; if it is missing or cannot load, and for Tamil, the phone's own text-to-speech speaks.
 */
public final class OfflineVoice {
    private static final String TAG = "OfflineVoice";

    private final Context app;
    private final File dir;
    private AndroidSpeaker system;
    private OfflineTts engine;
    private boolean engineFailed;
    private volatile PcmPlayer playing;
    private volatile boolean stopRequested;

    public OfflineVoice(Context c) {
        app = c.getApplicationContext();
        dir = voiceDir(app);
    }

    public static File voiceDir(Context c) { return new File(c.getApplicationContext().getFilesDir(), "voice"); }

    /**
     * Speaks and returns when finished or stopped. With the sherpa voice it blocks while generating and
     * playing, so call it from a worker thread.
     */
    public void say(String text, String lang) {
        String t = VoicePolicy.speakable(text);
        if (t.isEmpty()) return;
        stopRequested = false;
        if (!Lang.TA.equals(lang)) {
            OfflineTts tts = engine();
            if (tts != null && speakWithSherpa(tts, t)) return;
        }
        systemSpeaker().say(t, lang);
    }

    public void stop() {
        stopRequested = true;
        PcmPlayer p = playing;
        if (p != null) p.stop();
        synchronized (this) { if (system != null) system.stop(); }
    }

    private synchronized AndroidSpeaker systemSpeaker() {
        if (system == null) system = new AndroidSpeaker(app);
        return system;
    }

    /** Loads the sherpa-onnx voice once. Any failure (files missing, native library missing) means "use the phone voice". */
    private synchronized OfflineTts engine() {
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

    private boolean speakWithSherpa(OfflineTts tts, String text) {
        PcmPlayer player = new PcmPlayer(tts.sampleRate());
        playing = player;
        try {
            tts.generateWithCallback(text, 0, 1.0f, samples -> {
                if (stopRequested) return 0;
                player.write(samples);
                return stopRequested ? 0 : 1;
            });
            if (!stopRequested) player.finish();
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
