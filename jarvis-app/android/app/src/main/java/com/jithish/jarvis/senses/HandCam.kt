package com.jithish.jarvis.senses

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.SystemClock
import android.util.Log
import android.util.Range
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import com.jithish.jarvis.core.AirHand
import com.jithish.jarvis.core.Bundled
import java.nio.ByteBuffer
import java.util.concurrent.Executors

/**
 * 3.2.0: the front camera for the air keyboard. It only wants where the finger joints are, as often and
 * as fresh as the phone manages: no hand shapes, no picture on the screen, the camera's quickest rate,
 * and a new picture only once the last one is read, so nothing queues up. Pictures stay on the phone
 * and none is kept.
 */
class HandCam(private val context: Context, private val onHands: (List<AirHand>, Float, Long) -> Unit, private val onError: (String) -> Unit) : LifecycleOwner {
    private val life = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = life
    private val worker = Executors.newSingleThreadExecutor()
    private var one: HandLandmarker? = null
    /** With one hand in view a two-hand reader hunts for the other in every picture. So it's only asked now and then, until it finds two. */
    private var two: HandLandmarker? = null
    @Volatile private var pair = false; private var aloneSince = 0L
    private val frames = arrayOfNulls<Bitmap>(3); private var turn = 0
    @Volatile private var busy = false; private var busyAt = 0L; private var last = 0L; private var count = 0L
    @Volatile private var closed = false
    private var provider: ProcessCameraProvider? = null; private var analysis: ImageAnalysis? = null
    /** How long pictures took from the camera to a place on the board, for the check when it closes. */
    private val took = IntArray(120); private var tookN = 0

    fun start() {
        life.currentState = Lifecycle.State.STARTED
        worker.execute {
            try { val m = model(context); one = reader(m, 1); two = reader(m, 2) } catch (e: Throwable) { Log.e(TAG, "start", e); if (!closed) onError("Following your hand couldn't start on this phone."); return@execute }
            ContextCompat.getMainExecutor(context).execute { bind() }
        }
    }

    private fun reader(m: ByteBuffer, hands: Int) = HandLandmarker.createFromOptions(context, HandLandmarker.HandLandmarkerOptions.builder()
        .setBaseOptions(BaseOptions.builder().setModelAssetBuffer(m).setDelegate(Delegate.CPU).build())
        .setRunningMode(RunningMode.LIVE_STREAM).setNumHands(hands).setMinHandDetectionConfidence(0.5f).setMinHandPresenceConfidence(0.5f).setMinTrackingConfidence(0.45f)
        .setResultListener { r, image -> read(r, image.width.toFloat() / image.height, hands) }
        .setErrorListener { e -> busy = false; Log.w(TAG, "reader", e) }.build())

    private fun read(r: HandLandmarkerResult, wide: Float, asked: Int) {
        busy = false; if (closed) return
        val hands = hands(r, wide); val now = SystemClock.uptimeMillis()
        if (asked == 2) { if (hands.size == 2) { pair = true; aloneSince = 0 } else if (pair) { if (aloneSince == 0L) aloneSince = now else if (now - aloneSince > 900) pair = false } }
        took[tookN++ % took.size] = (now - r.timestampMs()).toInt()
        onHands(hands, wide, r.timestampMs())
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun bind() {
        if (closed) return
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (closed) return@addListener
            try {
                val p = future.get(); provider = p
                val b = ImageAnalysis.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(android.util.Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                rate()?.let { r -> Camera2Interop.Extender(b).setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, r); Log.i(TAG, "camera rate $r") }
                val a = b.build(); analysis = a; a.setAnalyzer(worker) { image -> look(image) }
                p.unbindAll(); p.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, a); life.currentState = Lifecycle.State.RESUMED
                Log.i(TAG, "watching")
            } catch (e: Throwable) { Log.e(TAG, "camera", e); onError("The front camera isn't free right now.") }
        }, ContextCompat.getMainExecutor(context))
    }

    /** The quickest rate the front camera offers that can still slow down in the dark, or else a steady 30. */
    private fun rate(): Range<Int>? = runCatching {
        val m = context.getSystemService(CameraManager::class.java)
        val id = m.cameraIdList.firstOrNull { m.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT } ?: return null
        val all = m.getCameraCharacteristics(id).get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.toList().orEmpty()
        all.filter { it.upper in 45..60 && it.lower <= 30 }.maxByOrNull { it.upper * 100 + it.lower } ?: all.filter { it.upper == 30 }.maxByOrNull { it.lower }
    }.getOrNull()

    /** The phone was turned. */
    fun turned(rotation: Int) { analysis?.targetRotation = rotation }

    private fun look(image: ImageProxy) { image.use { read(it) } }
    private fun read(it: ImageProxy) {
        val now = SystemClock.uptimeMillis()
        // A reader that never answered is given up on after a while.
        if (closed || busy && now - busyAt < 700) return
        val stamp = maxOf(taken(it.imageInfo.timestamp, now), last + 1)
        val src = it.toBitmap(); val deg = it.imageInfo.rotationDegrees; val side = deg == 90 || deg == 270
        val w = if (side) src.height else src.width; val h = if (side) src.width else src.height
        turn = (turn + 1) % frames.size
        val to = frames[turn]?.takeIf { f -> f.width == w && f.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { f -> frames[turn] = f }
        Canvas(to).drawBitmap(src, Matrix().apply { postTranslate(-src.width / 2f, -src.height / 2f); postRotate(deg.toFloat()); postTranslate(w / 2f, h / 2f) }, plain)
        last = stamp; busy = true; busyAt = now; count++
        try { (if (pair || count % 7 == 0L) two else one)?.detectAsync(BitmapImageBuilder(to).build(), stamp) } catch (e: Throwable) { busy = false; Log.w(TAG, "look", e) }
    }

    /** When the camera took it, on the clock everything else here uses; cameras count in one of two ways. */
    private fun taken(ns: Long, now: Long): Long {
        val up = ns / 1_000_000; if (now - up in 0..250) return up
        val boot = SystemClock.elapsedRealtime() - up; return if (boot in 0..250) now - boot else now
    }

    fun close() {
        if (closed) return; closed = true
        life.currentState = Lifecycle.State.DESTROYED
        analysis?.let { a -> runCatching { provider?.unbind(a) } }
        if (tookN > 0) Log.i(TAG, "closed after $tookN pictures; camera to finger ${took.take(minOf(tookN, took.size)).sorted().let { it[it.size / 2] }} ms in the middle")
        worker.execute { runCatching { one?.close() }; runCatching { two?.close() } }; worker.shutdown()
    }

    companion object {
        private const val TAG = "JarvisAir"
        private val plain = Paint().apply { isFilterBitmap = false }

        fun hands(r: HandLandmarkerResult, wide: Float) = r.landmarks().filter { it.size >= 21 }.map { lm -> AirHand.of(wide) { i -> lm[i].x() to lm[i].y() } }

        /** The hand reader is already in the app, inside the model for hand shapes. */
        fun model(c: Context): ByteBuffer {
            val all = c.assets.open(Senses.GESTURE_MODEL).use { it.readBytes() }; val at = Bundled.find(all, "hand_landmarker.task") ?: error("no hand model")
            return ByteBuffer.allocateDirect(at.last - at.first + 1).put(all, at.first, at.last - at.first + 1).apply { rewind() }
        }

        /** For the test phone: reads one picture from a file and says what it saw. */
        fun tryOn(c: Context, file: java.io.File): String {
            val pic = android.graphics.BitmapFactory.decodeFile(file.path)?.copy(Bitmap.Config.ARGB_8888, false) ?: return "no picture"
            val r = HandLandmarker.createFromOptions(c, HandLandmarker.HandLandmarkerOptions.builder().setBaseOptions(BaseOptions.builder().setModelAssetBuffer(model(c)).build()).setRunningMode(RunningMode.VIDEO).setNumHands(1).build())
            val ms = LongArray(12); var seen = 0; var h: AirHand? = null
            for (i in ms.indices) { val a = SystemClock.elapsedRealtime(); val got = hands(r.detectForVideo(BitmapImageBuilder(pic).build(), 1000L + i * 33), pic.width.toFloat() / pic.height); ms[i] = SystemClock.elapsedRealtime() - a; seen = maxOf(seen, got.size); h = got.firstOrNull() ?: h }
            r.close(); return "hands $seen, first ${ms[0]} ms, then ${ms.drop(2).sorted()[5]} ms, tip ${h?.let { "%.2f,%.2f gap %.2f droop %.2f".format(java.util.Locale.US, it.tipX, it.tipY, it.gap, it.droop) }}"
        }
    }
}
