package com.carevaplus.jarvis;

import android.os.Handler;
import android.os.Looper;

import com.carevaplus.jarvis.voice.VoiceFiles;

import java.io.File;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The on-phone model download, shared by the chat and settings screens. */
final class ModelDownloads {
    interface Watcher { void onChange(); }

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static final ExecutorService VOICE_EXEC = Executors.newSingleThreadExecutor();   // not behind the 1.3 GB model
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final Set<Watcher> WATCHERS = new CopyOnWriteArraySet<>();
    private static ModelDownloader current;
    private static ModelDownloader currentVoice;

    static volatile boolean running;
    static volatile int percent;
    static volatile String status = "";
    static volatile String lastResult = "";   // message from the last finished download
    static volatile boolean lastOk;

    // The offline voice is a second, independent download (many small files into filesDir/voice/).
    static volatile boolean voiceRunning;
    static volatile int voicePercent;
    static volatile String voiceStatus = "";
    static volatile String voiceResult = "";
    static volatile boolean voiceOk;

    private ModelDownloads() {}

    static void watch(Watcher w) { WATCHERS.add(w); }
    static void unwatch(Watcher w) { WATCHERS.remove(w); }

    private static void changed() { UI.post(() -> { for (Watcher w : WATCHERS) w.onChange(); }); }

    static synchronized void start(File dest) {
        if (running) return;
        running = true;
        percent = 0;
        status = "Starting download…";
        lastResult = "";
        final ModelDownloader d = new ModelDownloader();
        current = d;
        changed();
        EXEC.execute(() -> {
            try {
                d.download(LocalBrain.MODEL_URL, dest, LocalBrain.MODEL_BYTES, (done, total) -> {
                    percent = (int) (done * 100 / total);
                    status = String.format(Locale.US, "Downloading %d%% (%d of %d MB)", percent, done / 1_000_000, total / 1_000_000);
                    changed();
                });
                lastOk = true;
                lastResult = "Download complete. Jarvis can now work on this phone without internet.";
            } catch (JarvisClient.JarvisException e) {
                lastOk = false;
                lastResult = e.getMessage();
            }
            running = false;
            current = null;
            changed();
        });
    }

    static synchronized void cancel() { if (current != null) current.cancel(); }

    /** Fetches every offline-voice file that is missing into dir; the voice counts as ready only when all are present. */
    static synchronized void startVoice(File dir) {
        if (voiceRunning) return;
        voiceRunning = true;
        voicePercent = 0;
        voiceStatus = "Starting download…";
        voiceResult = "";
        final ModelDownloader d = new ModelDownloader();
        currentVoice = d;
        changed();
        VOICE_EXEC.execute(() -> {
            try {
                long before = 0;
                for (int i = 0; i < VoiceFiles.PATHS.length; i++) {
                    File f = new File(dir, VoiceFiles.PATHS[i]);
                    long size = VoiceFiles.SIZES[i];
                    if (f.isFile() && f.length() == size) { before += size; continue; }
                    final long base = before;
                    d.download(VoiceFiles.url(VoiceFiles.PATHS[i]), f, size, VoiceFiles.SHA256[i], (done, total) -> {
                        long all = base + done;
                        voicePercent = (int) (all * 100 / VoiceFiles.TOTAL_BYTES);
                        voiceStatus = String.format(Locale.US, "Downloading voice %d%% (%d of %d MB)",
                                voicePercent, all / 1_000_000, VoiceFiles.TOTAL_BYTES / 1_000_000);
                        changed();
                    });
                    before += size;
                }
                voiceOk = VoiceFiles.isReady(dir);
                voiceResult = voiceOk ? "Offline voice downloaded." : "Some voice files are missing. Tap Download again.";
            } catch (JarvisClient.JarvisException e) {
                voiceOk = false;
                voiceResult = e.getMessage();
            }
            voiceRunning = false;
            currentVoice = null;
            changed();
        });
    }

    static synchronized void cancelVoice() { if (currentVoice != null) currentVoice.cancel(); }
}
