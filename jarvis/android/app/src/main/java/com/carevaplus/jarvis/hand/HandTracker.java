package com.carevaplus.jarvis.hand;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.Size;

import androidx.activity.ComponentActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.core.content.ContextCompat;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.core.Delegate;
import com.google.mediapipe.tasks.vision.core.ImageProcessingOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Front camera + MediaPipe hand landmarks. Emits one mirrored {@link HandFrame} per camera frame on the main
 * thread ({@code null} when no hand is seen). If MediaPipe cannot load, {@link #isAvailable()} is false and
 * nothing is ever emitted; the caller falls back to touch.
 */
public final class HandTracker {
    private static final String TAG = "HandTracker";
    private static final String MODEL = "hand_landmarker.task";

    private final ComponentActivity activity;
    private final Consumer<HandFrame> out;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService analysisExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "jarvis-hand"); t.setDaemon(true); return t;
    });

    private HandLandmarker landmarker;     // created on the analysis thread, guarded by lock
    private boolean loadFailed;
    private final Object lock = new Object();
    private ProcessCameraProvider provider;
    private ImageAnalysis analysis;
    private volatile boolean running;
    private volatile boolean closed;
    private Bitmap bitmap;                 // analysis thread only

    public HandTracker(ComponentActivity a, Consumer<HandFrame> out) {
        this.activity = a;
        this.out = out;
    }

    /** Called on the main thread if MediaPipe could not load. */
    public volatile Runnable onUnavailable;
    /** Called on the main thread once the camera is actually bound and frames will flow. */
    public volatile Runnable onStarted;

    private volatile long lastResultMs;
    private long landmarkerCreatedMs;      // under lock
    private boolean usingGpu;              // under lock
    private boolean cpuFallbackDone;       // under lock
    private static final long GPU_SILENCE_MS = 3000;

    /** Current display rotation; Activity.getDisplay() is API 30+, so use the window manager (minSdk 26). */
    @SuppressWarnings("deprecation")
    public static int displayRotation(android.app.Activity a) {
        android.view.Display d = a.getWindowManager().getDefaultDisplay();
        return d != null ? d.getRotation() : android.view.Surface.ROTATION_0;
    }

    /** Keeps the analysis rotation in step with the display (the activity handles its own rotation changes). */
    public void setTargetRotation(int rotation) {
        ImageAnalysis a = analysis;
        if (a != null) a.setTargetRotation(rotation);
    }

    public void start() {
        if (running || closed) return;
        running = true;
        final ListenableFuture<ProcessCameraProvider> f = ProcessCameraProvider.getInstance(activity);
        f.addListener(() -> {
            try {
                if (!running) return;
                provider = f.get();
                bind();
            } catch (Exception e) {
                Log.w(TAG, "camera failed", e);
                fail();
            }
        }, ContextCompat.getMainExecutor(activity));
    }

    public void stop() {
        if (!running) return;
        running = false;
        if (analysis != null) analysis.clearAnalyzer();
        // Only our own use case: the provider is process-wide and another screen may have bound its camera.
        if (provider != null && analysis != null) {
            try { provider.unbind(analysis); } catch (RuntimeException e) { Log.w(TAG, "unbind", e); }
        }
        analysis = null;
        Log.i(TAG, "stopped");
    }

    /** Stops and releases MediaPipe. The tracker cannot be started again. */
    public void close() {
        closed = true;
        onUnavailable = null;
        onStarted = null;
        stop();
        analysisExecutor.execute(() -> {
            synchronized (lock) {
                if (landmarker != null) { try { landmarker.close(); } catch (RuntimeException ignored) { } landmarker = null; }
            }
        });
        analysisExecutor.shutdown();
    }

    private void bind() {
        if (provider == null || !running || activity.isDestroyed()) return;
        if (analysis != null) { try { provider.unbind(analysis); } catch (RuntimeException ignored) { } }
        analysis = new ImageAnalysis.Builder()
                .setTargetResolution(new Size(640, 480))
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setTargetRotation(displayRotation(activity))
                .build();
        analysis.setAnalyzer(analysisExecutor, this::analyze);
        try {
            provider.bindToLifecycle(activity, CameraSelector.DEFAULT_FRONT_CAMERA, analysis);
            main.post(() -> { Runnable r = onStarted; if (r != null && running) r.run(); });
        } catch (Exception e) {
            Log.w(TAG, "bind failed", e);
            fail();
        }
    }

    private void fail() {
        running = false;
        main.post(() -> { Runnable r = onUnavailable; if (r != null) r.run(); });
    }

    private HandLandmarker landmarker() {
        synchronized (lock) {
            if (landmarker != null && usingGpu && !cpuFallbackDone
                    && SystemClock.uptimeMillis() - Math.max(lastResultMs, landmarkerCreatedMs) > GPU_SILENCE_MS) {
                Log.w(TAG, "GPU landmarker silent for 3 s, rebuilding on CPU");
                cpuFallbackDone = true;
                try { landmarker.close(); } catch (RuntimeException ignored) { }
                landmarker = null;
                usingGpu = false;
                return buildCpu();
            }
            if (landmarker != null || loadFailed) return landmarker;
            try {
                landmarker = create(Delegate.GPU);
                usingGpu = true;
                landmarkerCreatedMs = SystemClock.uptimeMillis();
            } catch (Throwable gpu) {
                Log.w(TAG, "GPU delegate failed, using CPU", gpu);
                buildCpu();
            }
            return landmarker;
        }
    }

    /** Under lock. */
    private HandLandmarker buildCpu() {
        try {
            landmarker = create(Delegate.CPU);
            usingGpu = false;
            landmarkerCreatedMs = SystemClock.uptimeMillis();
        } catch (Throwable cpu) {
            Log.e(TAG, "MediaPipe unavailable", cpu);
            loadFailed = true;
            main.post(() -> { Runnable r = onUnavailable; if (r != null) r.run(); });
        }
        return landmarker;
    }

    private HandLandmarker create(Delegate delegate) {
        BaseOptions base = BaseOptions.builder().setModelAssetPath(MODEL).setDelegate(delegate).build();
        HandLandmarker.HandLandmarkerOptions o = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(base)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumHands(1)
                .setMinHandDetectionConfidence(0.5f)
                .setMinHandPresenceConfidence(0.5f)
                .setMinTrackingConfidence(0.5f)
                .setResultListener(this::onResult)
                .setErrorListener(e -> Log.w(TAG, "mediapipe error", e))
                .build();
        return HandLandmarker.createFromOptions(activity.getApplicationContext(), o);
    }

    private java.nio.ByteBuffer packed;

    /** Analysis thread. The ImageProxy is closed exactly once, in finally. */
    private void analyze(ImageProxy image) {
        try {
            if (!running || closed) return;
            HandLandmarker lm = landmarker();
            if (lm == null) return;
            int w = image.getWidth(), h = image.getHeight();
            if (bitmap == null || bitmap.getWidth() != w || bitmap.getHeight() != h) {
                bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            }
            ImageProxy.PlaneProxy plane = image.getPlanes()[0];
            java.nio.ByteBuffer src = plane.getBuffer();
            src.rewind();
            int rowStride = plane.getRowStride();
            if (rowStride == w * 4) {
                bitmap.copyPixelsFromBuffer(src);
            } else {
                // padded rows: copy the w*4 useful bytes of each row
                if (packed == null || packed.capacity() != w * h * 4) packed = java.nio.ByteBuffer.allocateDirect(w * h * 4);
                packed.clear();
                byte[] row = new byte[w * 4];
                for (int y = 0; y < h; y++) {
                    src.position(y * rowStride);
                    src.get(row, 0, Math.min(row.length, src.remaining()));
                    packed.put(row);
                }
                packed.rewind();
                bitmap.copyPixelsFromBuffer(packed);
            }
            MPImage mp = new BitmapImageBuilder(bitmap).build();
            ImageProcessingOptions opts = ImageProcessingOptions.builder()
                    .setRotationDegrees(image.getImageInfo().getRotationDegrees()).build();
            lm.detectAsync(mp, opts, SystemClock.uptimeMillis());
        } catch (Throwable t) {
            Log.w(TAG, "frame failed", t);
        } finally {
            image.close();
        }
    }

    /** MediaPipe thread: copy, then hop to the main thread. */
    private void onResult(HandLandmarkerResult r, MPImage input) {
        lastResultMs = SystemClock.uptimeMillis();
        HandFrame frame = null;
        if (r != null && !r.landmarks().isEmpty()) {
            List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark> pts = r.landmarks().get(0);
            if (pts.size() >= 21) {
                float[] x = new float[21], y = new float[21];
                for (int i = 0; i < 21; i++) {
                    x[i] = 1f - pts.get(i).x();     // the front camera is a mirror
                    y[i] = pts.get(i).y();
                }
                frame = new HandFrame(x, y, r.timestampMs());
            }
        }
        final HandFrame f = frame;
        main.post(() -> { if (running) out.accept(f); });
    }
}
