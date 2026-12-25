package com.jithish.jarvis.ui

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jithish.jarvis.engine.Engine
import com.jithish.jarvis.engine.Phase
import kotlinx.coroutines.delay
import java.io.ByteArrayOutputStream

/**
 * JARVIS's eyes: the back camera. Tap the shutter (or say "what do you see") and the photo
 * goes to the free vision model, which tells you what's there, reads labels and translates.
 */
@Composable
fun VisionScreen(engine: Engine, question: String, autoCapture: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val state by engine.state.collectAsState()
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; if (!it) engine.notice("JARVIS needs the camera to see. You can allow it in Android settings.") }
    LaunchedEffect(Unit) { engine.clearReply(); if (!allowed) ask.launch(Manifest.permission.CAMERA) }

    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(question) }

    val shoot: () -> Unit = shoot@{
        if (busy || !ready) return@shoot
        busy = true
        engine.sounds.play(com.jithish.jarvis.engine.Sounds.Cue.Listen)
        capture.takePicture(ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val uri = runCatching { toDataUri(image) }.getOrNull()
                image.close()
                busy = false
                if (uri != null) engine.see(asked, uri) else engine.notice("I couldn't read that photo. Try again.")
            }
            override fun onError(exception: ImageCaptureException) {
                busy = false
                engine.notice("The camera didn't take the photo: ${exception.message}")
            }
        })
    }
    LaunchedEffect(ready, autoCapture) { if (ready && autoCapture) { delay(1200); shoot() } }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (allowed) {
            AndroidView(factory = { ctx ->
                PreviewView(ctx).also { view ->
                    val future = ProcessCameraProvider.getInstance(ctx)
                    future.addListener({
                        runCatching {
                            val p = future.get()
                            val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                            p.unbindAll()
                            p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                            ready = true
                        }.onFailure { engine.notice("The camera isn't available: ${it.message}") }
                    }, ContextCompat.getMainExecutor(ctx))
                }
            }, modifier = Modifier.fillMaxSize())
            DisposableEffect(Unit) { onDispose { runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() } } }
        }
        // Dark edges so the words stay readable over a bright picture.
        Box(Modifier.fillMaxWidth().height(140.dp).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent))))
        Box(Modifier.fillMaxWidth().height(380.dp).align(Alignment.BottomCenter).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))))
        // HUD frame corners.
        val clock = frameClock(calm = !busy && state.status != "Looking"); val seeing = busy || state.status == "Looking"
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val t = clock.value; val w = size.width; val h = size.height; val c = androidx.compose.ui.geometry.Offset(w / 2, h * 0.40f); val r = w * 0.36f; val tint = if (seeing) J.violet else J.cyan
            // A viewfinder that locks on, a turning ring, and a band of light while it reads.
            brackets(tint, c, r / 2.42f, t)
            for (k in 0..2) drawArc(tint.copy(alpha = 0.5f), t * (if (seeing) 120f else 16f) + k * 120f, 40f, false, androidx.compose.ui.geometry.Offset(c.x - r * 0.72f, c.y - r * 0.72f), androidx.compose.ui.geometry.Size(r * 1.44f, r * 1.44f), style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
            drawCircle(tint.copy(alpha = 0.9f), 3.5f, c)
            if (seeing) { val y = c.y - r + 2 * r * (0.5f + 0.5f * kotlin.math.sin(t * 3f)); drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, tint.copy(alpha = 0.45f), Color.Transparent), y - 40f, y + 40f), androidx.compose.ui.geometry.Offset(c.x - r, y - 40f), androidx.compose.ui.geometry.Size(r * 2, 80f)) }
        }

        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack)
                Spacer(Modifier.width(12.dp))
                Text("JARVIS vision", color = J.text, letterSpacing = 1.2.sp, fontSize = 20.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Light)
            }
            Spacer(Modifier.weight(1f))
            val answer = when {
                busy -> "Taking the photo…"
                state.status == "Looking" -> "Looking…"
                state.reply.isNotBlank() && state.phase != Phase.Listening -> state.reply
                else -> "Point at something and tap the shutter. Ask a question first if you like."
            }
            Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).clip(RoundedCornerShape(22.dp)).background(Color.Black.copy(alpha = 0.55f))
                .glass(RoundedCornerShape(22.dp), strong = true).padding(16.dp).verticalScroll(rememberScrollState())) {
                if (asked.isNotBlank()) Text("\u201C$asked\u201D", color = J.text2, style = MaterialTheme.typography.bodyMedium)
                Text(answer, color = J.text, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.size(14.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Pill(if (asked.isBlank()) "Ask a question" else "Change question") {
                    engine.listenForText { heard -> asked = heard }
                }
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.size(76.dp).clip(CircleShape).background(if (busy) J.violet else Color.White)
                        .border(4.dp, J.cyan, CircleShape).semantics { contentDescription = "Take photo and ask" }.plainClick(shoot),
                )
                Spacer(Modifier.weight(1f))
                Text("Photos go to\nGroq to be read", color = J.text2, fontSize = 11.sp, textAlign = TextAlign.End)
            }
        }
    }
}

/** A JPEG data URI no bigger than 1024 px on the long side, turned the right way up. */
private fun toDataUri(image: ImageProxy): String {
    var bmp = image.toBitmap()
    val rot = image.imageInfo.rotationDegrees
    if (rot != 0) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot.toFloat()) }, true)
    val scale = 1024f / maxOf(bmp.width, bmp.height)
    if (scale < 1f) bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
    val out = ByteArrayOutputStream()
    bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
    return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
}
