package com.jithish.jarvis.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jithish.jarvis.engine.Engine
import com.jithish.jarvis.senses.Senses
import com.jithish.jarvis.senses.SensesReading

/**
 * Runs hand gestures and eye control while the JARVIS screen is open, with a small round
 * mirror in the corner so you can see the front camera is on and what it recognised.
 */
@Composable
fun SensesMirror(engine: Engine, gestures: Boolean, eyes: Boolean, showMirror: Boolean) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        allowed = ok
        if (!ok) engine.notice("Hand and eye control need the front camera. Allow the camera, or switch them off in Settings.")
    }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(Manifest.permission.CAMERA) }
    if (!allowed) return

    var reading by remember { mutableStateOf(SensesReading()) }
    val preview = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    DisposableEffect(gestures, eyes, showMirror) {
        val senses = Senses(context, gestures, eyes, onEvent = { engine.onSense(it) }, onReading = { reading = it },
            onMotion = if (engine.settings.value.handMotions) ({ m -> engine.onMotion(m) }) else null,
            onHands = if (gestures) ({ h -> engine.onAirHands(h) }) else null)
        senses.start(owner, if (showMirror) preview else null) { msg -> engine.notice(msg) }
        onDispose { senses.close() }
    }
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(top = 60.dp, end = 14.dp), contentAlignment = Alignment.TopEnd) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (showMirror) {
                AndroidView({ preview }, Modifier.size(64.dp).clip(CircleShape).border(1.5.dp, J.cyan.copy(alpha = 0.7f), CircleShape)
                    .semantics { contentDescription = "Front camera for hand and eye control" })
            }
            val label = reading.hand.ifBlank { reading.gaze }
            if (label.isNotBlank()) Text(label, color = J.text2, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}
