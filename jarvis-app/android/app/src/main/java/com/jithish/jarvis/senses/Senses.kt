package com.jithish.jarvis.senses

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer
import com.jithish.jarvis.core.GazeTracker
import com.jithish.jarvis.core.GestureDebouncer
import com.jithish.jarvis.core.SenseEvent
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** What the front camera sees right now, for the little mirror on screen. */
data class SensesReading(val hand: String = "", val face: Boolean = false, val gaze: String = "")

/**
 * Hand gestures and eye control from the front camera, all worked out on the phone with
 * Google's MediaPipe models (nothing from the camera leaves the phone). Runs only while the
 * JARVIS screen is open and the owner has switched it on.
 */
class Senses(
    private val context: Context,
    private val gestures: Boolean,
    private val eyes: Boolean,
    private val onEvent: (SenseEvent) -> Unit,
    private val onReading: (SensesReading) -> Unit,
    /** 0.7.0: waves and swipes. Null when only hand shapes are wanted. */
    private val onMotion: ((com.jithish.jarvis.core.Motion) -> Unit)? = null,
    /** Frames between analyses, in ms: the background watch uses fewer to save battery. */
    private val frameGapMs: Long = 55,
    /** 1.1.0: both hands' thumb and finger, for pinching the hologram in the air. */
    private val onHands: ((List<com.jithish.jarvis.core.HandPose>) -> Unit)? = null,
) {
    private val motion = com.jithish.jarvis.core.MotionTracker()
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private var recognizer: GestureRecognizer? = null
    private var face: FaceLandmarker? = null
    private val gestureLogic = GestureDebouncer()
    private val gazeLogic = GazeTracker()
    private var frame = 0L
    private var lastFrameAt = 0L
    private var provider: ProcessCameraProvider? = null
    private var mine: Array<androidx.camera.core.UseCase> = emptyArray()
    @Volatile private var reading = SensesReading()
    @Volatile private var closed = false

    fun start(owner: LifecycleOwner, preview: PreviewView?, onError: (String) -> Unit) {
        executor.execute {
            try {
                if (gestures) recognizer = GestureRecognizer.createFromOptions(
                    context,
                    GestureRecognizer.GestureRecognizerOptions.builder()
                        .setBaseOptions(BaseOptions.builder().setModelAssetPath(GESTURE_MODEL).setDelegate(Delegate.CPU).build())
                        .setRunningMode(RunningMode.LIVE_STREAM)
                        .setNumHands(if (onHands != null) 2 else 1)
                        .setMinHandDetectionConfidence(0.55f)
                        .setResultListener { result, _ ->
                            val top = result.gestures().firstOrNull()?.firstOrNull()
                            val label = top?.categoryName()
                            update(reading.copy(hand = label?.takeIf { it != "None" }?.let(::friendly) ?: ""))
                            gestureLogic.feed(label, top?.score() ?: 0f, SystemClock.uptimeMillis())?.let(onEvent)
                            onHands?.let { cb ->
                                // Mirrored, so moving your hand right turns the model right.
                                cb(result.landmarks().mapNotNull { lm ->
                                    if (lm.size < 21) null else com.jithish.jarvis.core.HandPose(
                                        1f - lm[4].x(), lm[4].y(), 1f - lm[8].x(), lm[8].y(),
                                        1f - lm[0].x(), lm[0].y(), 1f - lm[9].x(), lm[9].y(),
                                    )
                                })
                            }
                            onMotion?.let { cb ->
                                // The palm's centre, mirrored so left and right are as the owner sees them.
                                val hand = result.landmarks().firstOrNull()
                                val pts = hand?.let { lm -> listOf(0, 5, 9, 13, 17).mapNotNull { lm.getOrNull(it) } }.orEmpty()
                                val x = if (pts.isEmpty()) null else 1f - pts.map { it.x() }.average().toFloat()
                                val y = if (pts.isEmpty()) null else pts.map { it.y() }.average().toFloat()
                                motion.feed(x, y, label == "Open_Palm", SystemClock.uptimeMillis())?.let(cb)
                            }
                        }
                        .setErrorListener { e -> Log.w(TAG, "gesture", e) }
                        .build(),
                )
                if (eyes) face = FaceLandmarker.createFromOptions(
                    context,
                    FaceLandmarker.FaceLandmarkerOptions.builder()
                        .setBaseOptions(BaseOptions.builder().setModelAssetPath(FACE_MODEL).setDelegate(Delegate.CPU).build())
                        .setRunningMode(RunningMode.LIVE_STREAM)
                        .setNumFaces(1)
                        .setOutputFaceBlendshapes(true)
                        .setResultListener { result, _ ->
                            val shapes = result.faceBlendshapes().orElse(null)?.firstOrNull()
                            val scores = shapes?.associate { it.categoryName() to it.score() }
                            val event = gazeLogic.feed(scores, SystemClock.uptimeMillis())
                            update(reading.copy(face = scores != null, gaze = when (event) {
                                SenseEvent.ScrollUp -> "looking up"; SenseEvent.ScrollDown -> "looking down"
                                SenseEvent.Talk -> "long blink"; else -> if (scores == null) "" else "watching"
                            }))
                            event?.let(onEvent)
                        }
                        .setErrorListener { e -> Log.w(TAG, "face", e) }
                        .build(),
                )
            } catch (e: Throwable) {
                Log.e(TAG, "start", e)
                onError("Hand and eye control couldn't start on this phone: ${e.message}")
                return@execute
            }
            ContextCompat.getMainExecutor(context).execute { bindCamera(owner, preview, onError) }
        }
    }

    private fun bindCamera(owner: LifecycleOwner, preview: PreviewView?, onError: (String) -> Unit) {
        if (closed) return
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val p = future.get(); provider = p
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
                        ResolutionStrategy(android.util.Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                analysis.setAnalyzer(executor) { image -> analyze(image) }
                val useCases = mutableListOf<androidx.camera.core.UseCase>(analysis)
                if (preview != null) useCases += Preview.Builder().build().also { it.surfaceProvider = preview.surfaceProvider }
                p.unbindAll(); mine = useCases.toTypedArray()
                p.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, *useCases.toTypedArray())
            } catch (e: Throwable) {
                Log.e(TAG, "camera", e)
                onError("The front camera isn't available right now.")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun analyze(image: ImageProxy) {
        image.use {
            if (closed) return
            val now = SystemClock.uptimeMillis()
            if (now - lastFrameAt < frameGapMs) return // about 18 frames a second is plenty
            lastFrameAt = now
            val bmp = it.toBitmap()
            val rotated = if (it.imageInfo.rotationDegrees == 0) bmp else
                Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(it.imageInfo.rotationDegrees.toFloat()) }, true)
            val mp = BitmapImageBuilder(rotated).build()
            frame++
            // With both on, take turns so each model runs at about half the frame rate.
            val doHand = recognizer != null && (face == null || frame % 2L == 0L)
            if (doHand) recognizer?.recognizeAsync(mp, now) else face?.detectAsync(mp, now)
        }
    }

    private fun update(r: SensesReading) { if (r != reading) { reading = r; onReading(r) } }

    fun close() {
        closed = true
        runCatching { provider?.unbind(*mine) } // only its own: the air keyboard may have the camera by now
        executor.execute {
            runCatching { recognizer?.close() }; runCatching { face?.close() }
            recognizer = null; face = null
        }
        executor.shutdown()
    }

    companion object {
        private const val TAG = "JarvisSenses"
        const val GESTURE_MODEL = "senses/gesture_recognizer.task"
        const val FACE_MODEL = "senses/face_landmarker.task"

        fun friendly(label: String) = when (label) {
            "Thumb_Up" -> "thumbs up · yes"
            "Thumb_Down" -> "thumbs down · no"
            "Open_Palm" -> "open palm · stop"
            "Pointing_Up" -> "pointing up · talk"
            "Victory" -> "victory · look"
            "Closed_Fist" -> "fist"
            "ILoveYou" -> "love you"
            else -> label
        }
    }
}
