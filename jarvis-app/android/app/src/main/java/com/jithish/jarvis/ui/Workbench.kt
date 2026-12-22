package com.jithish.jarvis.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithish.jarvis.core.Hologram3D
import kotlinx.coroutines.launch
import com.jithish.jarvis.core.P3
import com.jithish.jarvis.core.Workshop
import com.jithish.jarvis.core.WorkshopCommand
import com.jithish.jarvis.engine.Engine
import com.jithish.jarvis.engine.Phase
import com.jithish.jarvis.engine.UiState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private val Holo = Color(0xFF52FFC8)
private val HoloBlue = Color(0xFF4FD8FF)

/**
 * 0.9.0: the hologram workbench, in the spirit of a film workshop (our own drawing): a glowing
 * projector table with a turning disc, and a wireframe model floating in its light. Drag to
 * turn it, pinch to zoom, double-tap to pull it apart, tap to talk ("take it apart", "next",
 * "zoom in", "show the jet engine").
 */
@Composable
fun Workbench(engine: Engine, state: UiState, onExit: () -> Unit) {
    val view by engine.workbench.collectAsState()
    val voice by engine.voiceLevel.collectAsState()
    DisposableEffect(Unit) { engine.workbenchOpen = true; onDispose { engine.workbenchOpen = false } }
    val model = remember(view.modelId) { engine.allModels().let { all -> all.firstOrNull { it.id == view.modelId } ?: all.first() } }
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // 1.1.0: pick a photo to turn into a hologram.
    var importKind by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("auto") }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { engine.importPicture(uri, importKind) }
    }
    val ask by engine.importAsk.collectAsState()
    LaunchedEffect(ask) {
        ask?.let { k -> importKind = k; engine.importAsked(); picker.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    }
    // 1.1.0: hands in the air. When hand control is off in Settings, the HANDS chip starts the camera here.
    val s by engine.settings.flow.collectAsState()
    var hands by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val camAsk = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) hands = true else engine.notice("Air gestures need the front camera.")
    }
    DisposableEffect(hands, s.gestures) {
        val senses = if (hands && !s.gestures) com.jithish.jarvis.senses.Senses(context, gestures = true, eyes = false, onEvent = {}, onReading = {},
            onHands = { h -> engine.onAirHands(h) }).also { it.start(owner, null) { msg -> engine.notice(msg) } } else null
        onDispose { senses?.close() }
    }
    val airOn = hands || s.gestures
    val explode by animateFloatAsState(if (view.exploded) 1f else 0f, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessVeryLow), label = "explode")
    val zoomAsked by animateFloatAsState(view.zoom, tween(600), label = "zoom")
    val turnAsked by animateFloatAsState(view.turn, tween(900), label = "turn")
    // Appear: the model draws itself up out of the table each time it changes.
    val appear by animateFloatAsState(1f, tween(900), label = "appear")
    var build by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(view.modelId) {
        build = 0f
        val start = System.nanoTime()
        while (build < 1f) { kotlinx.coroutines.delay(16); build = ((System.nanoTime() - start) / 900_000_000f).coerceAtMost(1f) }
    }
    var yaw by remember { mutableFloatStateOf(0.5f) }
    var pitch by remember { mutableFloatStateOf(0.32f) }
    var pinch by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(view.resets) { yaw = 0.5f; pitch = 0.32f; pinch = 1f }
    val t = rememberInfiniteTransition(label = "bench")
    val clock by t.animateFloat(0f, 1000f, infiniteRepeatable(tween(1_000_000, easing = LinearEasing)), label = "clock")
    var spinAngle by remember { mutableFloatStateOf(0f) }
    var lastClock by remember { mutableFloatStateOf(0f) }
    // Turning on its own, slowly, unless asked to hold still.
    LaunchedEffect(clock) {
        val dt = (clock - lastClock).coerceIn(0f, 0.1f)
        lastClock = clock
        if (view.spin) spinAngle += dt * 0.35f
    }

    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF05070C), Color(0xFF0A1118), Color(0xFF050608))))
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    yaw += pan.x * 0.008f
                    pitch = (pitch + pan.y * 0.006f).coerceIn(-0.9f, 1.2f)
                    pinch = (pinch * zoom).coerceIn(0.5f, 2.6f)
                }
            }
            .pointerInput(view.exploded) {
                detectTapGestures(
                    onTap = { if (state.phase == Phase.Idle) engine.talk() else { engine.stopAll(); engine.startListening() } },
                    onDoubleTap = { engine.workbenchCommand(if (view.exploded) WorkshopCommand.Assemble else WorkshopCommand.Explode) },
                )
            }
            .semantics { contentDescription = "Hologram workbench" },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            val tableY = h * 0.80f
            val discRx = w * 0.40f; val discRy = discRx * 0.22f
            drawTable(w, h, tableY, discRx, discRy, clock, voice)
            // The beam of light from the disc up to the model.
            val beam = Path().apply {
                moveTo(w / 2 - discRx * 0.55f, tableY); lineTo(w / 2 + discRx * 0.55f, tableY)
                lineTo(w / 2 + discRx * 1.05f, h * 0.12f); lineTo(w / 2 - discRx * 1.05f, h * 0.12f); close()
            }
            drawPath(beam, Brush.verticalGradient(listOf(Color.Transparent, HoloBlue.copy(alpha = 0.05f), Holo.copy(alpha = 0.10f)), startY = h * 0.12f, endY = tableY))

            // The model.
            val r = min(w, h) * 0.30f * zoomAsked * pinch * appear * view.airZoom
            val c = Offset(w / 2, h * 0.45f + sin(clock * 1.1f) * 6f)
            val ay = yaw + view.airYaw + spinAngle + turnAsked * (PI / 180f).toFloat()
            val pitch = (pitch + view.airPitch).coerceIn(-1.2f, 1.4f)
            val paths = Array(3) { Path() }
            val reveal = build
            for (part in model.parts) {
                for ((k, e) in part.edges.withIndex()) {
                    // Draws itself in, edge by edge, bottom up.
                    if (reveal < 1f && (k.toFloat() / part.edges.size) > reveal * 1.2f) continue
                    val ea = Workshop.placed(part, e, explode)
                    val a = Hologram3D.rotate(ea.a, pitch, ay); val b = Hologram3D.rotate(ea.b, pitch, ay)
                    val pa = Hologram3D.project(a, r); val pb = Hologram3D.project(b, r)
                    val depth = ((pa.depth + pb.depth) / 2f)
                    val bucket = when { depth < 0.4f -> 0; depth < 0.62f -> 1; else -> 2 }
                    paths[bucket].moveTo(c.x + pa.x, c.y + pa.y); paths[bucket].lineTo(c.x + pb.x, c.y + pb.y)
                }
            }
            val glow = 1f + voice * 0.8f + (if (view.grabbed) 0.9f else 0f)
            for (i in 0..2) {
                val alpha = 0.35f + i * 0.3f
                drawPath(paths[i], Holo.copy(alpha = 0.10f * alpha * glow), style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round), blendMode = BlendMode.Plus)
                drawPath(paths[i], Holo.copy(alpha = alpha), style = Stroke(width = (0.9f + i * 0.45f).dp.toPx(), cap = StrokeCap.Round), blendMode = BlendMode.Plus)
            }
            // A scan line that sweeps up through the model now and then.
            val scan = (clock * 0.25f) % 1f
            if (scan < 0.5f) {
                val y = c.y + r * 1.2f - scan * 2f * r * 2.4f
                drawLine(Brush.horizontalGradient(listOf(Color.Transparent, HoloBlue.copy(alpha = 0.55f), Color.Transparent), startX = c.x - r * 1.5f, endX = c.x + r * 1.5f),
                    Offset(c.x - r * 1.5f, y), Offset(c.x + r * 1.5f, y), strokeWidth = 1.5.dp.toPx())
            }
            // Part labels once it's apart.
            if (explode > 0.35f) {
                val paint = android.graphics.Paint().apply {
                    isAntiAlias = true; textSize = 10.sp.toPx(); color = Holo.copy(alpha = ((explode - 0.35f) / 0.65f).coerceIn(0f, 1f)).toArgb()
                    letterSpacing = 0.12f; typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
                }
                for (part in model.parts) {
                    val q = Hologram3D.project(Hologram3D.rotate(Workshop.centre(part, explode), pitch, ay), r)
                    val px = c.x + q.x; val py = c.y + q.y
                    val lx = px + (if (q.x >= 0) 28f else -28f).dp.toPx(); val ly = py - 18.dp.toPx()
                    drawLine(Holo.copy(alpha = 0.6f * explode), Offset(px, py), Offset(lx, ly), strokeWidth = 1.dp.toPx())
                    drawCircle(Holo.copy(alpha = 0.9f * explode), 2.5.dp.toPx(), Offset(px, py))
                    paint.textAlign = if (q.x >= 0) android.graphics.Paint.Align.LEFT else android.graphics.Paint.Align.RIGHT
                    drawContext.canvas.nativeCanvas.drawText(part.label, lx + (if (q.x >= 0) 4f else -4f), ly - 3f, paint)
                }
            }
        }

        // Readouts.
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("WORKBENCH", color = Holo.copy(alpha = 0.7f), fontSize = 11.sp, letterSpacing = 4.sp)
                    Text(model.name.uppercase(), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Light, letterSpacing = 2.sp)
                    Text("${model.parts.size} PARTS · ${model.edgeCount} LINES · ${if (explode > 0.5f) "APART" else "ASSEMBLED"}", color = Holo.copy(alpha = 0.6f), fontSize = 10.sp, letterSpacing = 1.5.sp)
                }
                Box(Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f)).springClick(onExit), contentAlignment = Alignment.Center) {
                    Text("×", color = Color.White, fontSize = 22.sp)
                }
            }
            Spacer(Modifier.weight(1f))
            val caption = if (state.phase == Phase.Listening && state.heard.isNotBlank()) "\u201C${state.heard}\u201D" else state.reply
            if (caption.isNotBlank()) Text(caption.takeLast(140), color = Color.White.copy(alpha = 0.85f), fontSize = 15.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("IMPORT", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Holo).springClick {
                        importKind = "auto"; picker.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }.padding(horizontal = 12.dp, vertical = 7.dp))
                Text(if (airOn) "HANDS ON" else "HANDS", color = if (airOn) Color.Black else Holo, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(if (airOn) Holo else Holo.copy(alpha = 0.10f)).springClick {
                        if (s.gestures) engine.notice("Air gestures are on: pinch in the air to grab, two hands to zoom.")
                        else if (hands) hands = false
                        else if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) hands = true
                        else camAsk.launch(android.Manifest.permission.CAMERA)
                    }.padding(horizontal = 12.dp, vertical = 7.dp))
                for (m in engine.allModels()) {
                    val on = m.id == model.id
                    Text(m.name, color = if (on) Color.Black else Holo, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(if (on) Holo else Holo.copy(alpha = 0.10f))
                            .springClick { engine.workbenchCommand(WorkshopCommand.Show(m)) }.padding(horizontal = 12.dp, vertical = 7.dp))
                }
            }
            Text(
                when {
                    state.phase == Phase.Listening -> "LISTENING"
                    view.grabbed -> "GRABBED · move your hand to turn · two hands to zoom"
                    airOn -> "Pinch in the air to grab · two hands to zoom · or say \"make my floor 3D\""
                    else -> "Drag to turn · pinch to zoom · double-tap to pull apart · IMPORT turns a photo into 3D"
                },
                color = J.text3, fontSize = 10.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            )
        }
        state.confirm?.let { cf -> ConfirmOverlay(cf.title, cf.detail, cf.yesLabel, onYes = { engine.answerConfirm(true) }, onNo = { engine.answerConfirm(false) }) }
    }
}

/** The projector table: a glowing surface and a turning disc of rings and ticks. */
private fun DrawScope.drawTable(w: Float, h: Float, y: Float, rx: Float, ry: Float, clock: Float, voice: Float) {
    // The lit table top, in perspective.
    val top = Path().apply {
        moveTo(w * 0.04f, y + ry * 2.1f); lineTo(w * 0.96f, y + ry * 2.1f); lineTo(w * 0.84f, y - ry * 1.3f); lineTo(w * 0.16f, y - ry * 1.3f); close()
    }
    drawPath(top, Brush.verticalGradient(listOf(Color(0xFFBFEFFF).copy(alpha = 0.10f), Color(0xFFE6FAFF).copy(alpha = 0.22f)), startY = y - ry * 1.3f, endY = y + ry * 2.1f))
    drawPath(top, HoloBlue.copy(alpha = 0.35f), style = Stroke(width = 1.dp.toPx()))
    val c = Offset(w / 2, y)
    // Glow under the disc.
    scale(1f, ry / rx, c) {
        drawCircle(Brush.radialGradient(listOf(HoloBlue.copy(alpha = 0.45f + voice * 0.3f), Color.Transparent), c, rx * 1.1f), rx * 1.1f, c)
    }
    // Rings, flattened into ellipses.
    val rings = listOf(1f to 3.5f, 0.86f to 1.2f, 0.72f to 6f, 0.52f to 1.5f, 0.34f to 2.5f)
    for ((k, ring) in rings.withIndex()) {
        val (f, width) = ring
        drawOval(HoloBlue.copy(alpha = 0.55f + 0.1f * k), topLeft = Offset(c.x - rx * f, c.y - ry * f), size = Size(rx * 2 * f, ry * 2 * f), style = Stroke(width = width.dp.toPx()))
    }
    // Turning segments and ticks on the disc.
    scale(1f, ry / rx, c) {
        rotate(clock * 18f, c) {
            for (i in 0 until 6) drawArc(Color.White.copy(alpha = 0.55f), i * 60f, 34f, false, Offset(c.x - rx * 0.93f, c.y - rx * 0.93f), Size(rx * 1.86f, rx * 1.86f), style = Stroke(width = 2.dp.toPx()))
        }
        rotate(-clock * 30f, c) {
            for (i in 0 until 72) {
                val a = i * 5f * (PI / 180f).toFloat()
                val r0 = rx * 0.58f; val r1 = rx * (if (i % 6 == 0) 0.66f else 0.62f)
                drawLine(Color.White.copy(alpha = 0.45f), Offset(c.x + r0 * cos(a), c.y + r0 * sin(a)), Offset(c.x + r1 * cos(a), c.y + r1 * sin(a)), strokeWidth = 1.2.dp.toPx())
            }
        }
    }
    // A small panel on the table, like a projected readout.
    val px = w * 0.70f; val py = y - ry * 0.9f
    drawRect(HoloBlue.copy(alpha = 0.18f), Offset(px, py), Size(w * 0.12f, ry * 0.7f))
    drawRect(HoloBlue.copy(alpha = 0.6f), Offset(px, py), Size(w * 0.12f, ry * 0.7f), style = Stroke(width = 1.dp.toPx()))
    for (i in 0..2) drawCircle(Color.White.copy(alpha = 0.7f), 2.dp.toPx(), Offset(px + w * 0.025f + i * w * 0.035f, py + ry * 0.5f))
}
