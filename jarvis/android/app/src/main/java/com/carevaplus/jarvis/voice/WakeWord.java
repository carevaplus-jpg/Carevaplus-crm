package com.carevaplus.jarvis.voice;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.k2fsa.sherpa.onnx.FeatureConfig;
import com.k2fsa.sherpa.onnx.KeywordSpotter;
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig;
import com.k2fsa.sherpa.onnx.OnlineModelConfig;
import com.k2fsa.sherpa.onnx.OnlineStream;
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig;

/**
 * Listens for "Hey Jarvis" on the phone with the bundled sherpa-onnx keyword spotter (assets/kws).
 * Audio is read in small chunks, handed to the spotter and overwritten by the next chunk: it is never
 * stored and never sent anywhere. Callbacks run on the main thread.
 */
public final class WakeWord {
    private static final String TAG = "WakeWord";
    private static final int RATE = 16000;
    private static final int CHUNK = RATE / 10;                  // 100 ms
    private static final int SILENCED_CHECK_CHUNKS = 10;         // check about once a second

    private static final String DIR = "kws/";
    private static final String SUFFIX = "-epoch-12-avg-2-chunk-16-left-64";

    private static final Object engineLock = new Object();
    private static KeywordSpotter spotter;                       // loaded once per process
    private static volatile boolean engineFailed;

    private final Context app;
    private final Runnable onWake;
    private final Runnable onMicLost;
    private final Handler main = new Handler(Looper.getMainLooper());

    private AudioRecord record;
    private OnlineStream stream;
    private Thread loop;
    private volatile boolean running;

    public WakeWord(Context c, Runnable onWake) { this(c, onWake, null); }

    /** @param onMicLost called when another app takes the microphone while listening (may be null) */
    public WakeWord(Context c, Runnable onWake, Runnable onMicLost) {
        this.app = c.getApplicationContext();
        this.onWake = onWake;
        this.onMicLost = onMicLost;
    }

    /** True once loading the wake-word engine (native library or model) has failed on this phone. */
    public static boolean unavailable() { return engineFailed; }

    /**
     * Opens the microphone and starts listening.
     * @throws IllegalStateException "mic_busy" when the microphone can't be opened, "wake_unavailable" when
     *         the wake-word engine can't load, "no_permission" without the microphone permission
     */
    public synchronized void start() {
        if (running) return;
        if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw new IllegalStateException("no_permission");
        }
        KeywordSpotter kws = engine(app);
        if (kws == null) throw new IllegalStateException("wake_unavailable");

        AudioRecord r = openMic();
        OnlineStream s;
        try {
            s = kws.createStream("");
        } catch (Throwable t) {
            Log.w(TAG, "keyword stream failed", t);
            r.release();
            engineFailed = true;
            throw new IllegalStateException("wake_unavailable");
        }
        record = r;
        stream = s;
        running = true;
        loop = new Thread(() -> listen(kws, r, s), "jarvis-wake");
        loop.start();
    }

    /** Stops listening and releases the microphone. Safe to call at any time. */
    public synchronized void stop() {
        running = false;
        AudioRecord r = record;
        record = null;
        if (r != null) {
            try { r.stop(); } catch (IllegalStateException ignored) { }   // also unblocks a pending read
        }
        boolean finished = true;
        if (loop != null) {
            try { loop.join(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            finished = !loop.isAlive();
            loop = null;
        }
        if (r != null) r.release();
        if (stream != null && finished) stream.release();   // never free it under a decode still running
        stream = null;
    }

    /** RECORD_AUDIO is checked by ListenService before it starts; a revoked permission lands in the SecurityException catch below. */
    @android.annotation.SuppressLint("MissingPermission")
    private static AudioRecord openMic() {
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord r = null;
        try {
            r = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, CHUNK * 2 * 4));
            if (r.getState() != AudioRecord.STATE_INITIALIZED) throw new IllegalStateException("not initialised");
            r.startRecording();
            if (r.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) throw new IllegalStateException("not recording");
            return r;
        } catch (RuntimeException e) {                  // IllegalArgument/IllegalState/SecurityException
            Log.w(TAG, "microphone unavailable", e);
            if (r != null) r.release();
            throw new IllegalStateException("mic_busy");
        }
    }

    private void listen(KeywordSpotter kws, AudioRecord r, OnlineStream s) {
        short[] pcm = new short[CHUNK];
        float[] samples = new float[CHUNK];
        int chunks = 0;
        boolean lost = false;
        try {
            while (running) {
                int n = r.read(pcm, 0, pcm.length);
                if (!running) break;
                if (n < 0) { lost = true; break; }
                if (n == 0) continue;
                float[] in = n == CHUNK ? samples : new float[n];
                for (int i = 0; i < n; i++) in[i] = pcm[i] / 32768f;
                s.acceptWaveform(in, RATE);
                boolean heard = false;
                while (kws.isReady(s)) {
                    kws.decode(s);
                    if (!kws.getResult(s).getKeyword().isEmpty()) {
                        kws.reset(s);
                        heard = true;
                        break;
                    }
                }
                if (heard) {
                    running = false;
                    main.post(onWake);
                    return;
                }
                if (++chunks % SILENCED_CHECK_CHUNKS == 0 && silenced(r)) { lost = true; break; }
            }
        } catch (Throwable t) {
            Log.w(TAG, "listening stopped", t);
            lost = running;
        }
        if (lost && running) {
            running = false;
            if (onMicLost != null) main.post(onMicLost);
        }
    }

    /** Android 10+ keeps a background recording open but feeds it silence while a call or another app has the mic. */
    private static boolean silenced(AudioRecord r) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false;
        try {
            AudioRecordingConfiguration c = r.getActiveRecordingConfiguration();
            return c != null && c.isClientSilenced();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Loads the keyword spotter once. Any failure (native library or model) means no wake word on this phone. */
    private static KeywordSpotter engine(Context app) {
        synchronized (engineLock) {
            if (spotter != null) return spotter;
            if (engineFailed) return null;
            try {
                OnlineTransducerModelConfig t = new OnlineTransducerModelConfig();
                t.setEncoder(DIR + "encoder" + SUFFIX + ".int8.onnx");
                t.setDecoder(DIR + "decoder" + SUFFIX + ".onnx");
                t.setJoiner(DIR + "joiner" + SUFFIX + ".int8.onnx");
                OnlineModelConfig model = new OnlineModelConfig();
                model.setTransducer(t);
                model.setTokens(DIR + "tokens.txt");
                model.setModelType("zipformer2");
                model.setNumThreads(1);
                model.setProvider("cpu");
                FeatureConfig feat = new FeatureConfig();
                feat.setSampleRate(RATE);
                feat.setFeatureDim(80);
                KeywordSpotterConfig config = new KeywordSpotterConfig();
                config.setFeatConfig(feat);
                config.setModelConfig(model);
                config.setKeywordsFile(DIR + "keywords.txt");
                spotter = new KeywordSpotter(app.getAssets(), config);
            } catch (Throwable t) {           // includes UnsatisfiedLinkError when the native library is absent
                Log.w(TAG, "wake-word engine unavailable", t);
                engineFailed = true;
                spotter = null;
            }
            return spotter;
        }
    }
}
