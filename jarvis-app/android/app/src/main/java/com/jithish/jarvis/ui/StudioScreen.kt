package com.jithish.jarvis.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Paint
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.jithish.jarvis.core.MeshCamera
import com.jithish.jarvis.core.StudioKind
import com.jithish.jarvis.core.StudioView
import com.jithish.jarvis.engine.Engine
import com.jithish.jarvis.engine.Phase
import com.jithish.jarvis.engine.Shelf
import com.jithish.jarvis.engine.Solid
import com.jithish.jarvis.engine.StudioState
import com.jithish.jarvis.engine.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

/** 2.0.0: the 3D studio, joined to the phone: the photo picker, the camera, fingers, air hands and the voice. */
@Composable
fun StudioScreen(engine: Engine, state: UiState, onBench: () -> Unit, onExit: () -> Unit) {
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    val s by engine.studio.state.collectAsState(); val view by engine.studioView.collectAsState()
    DisposableEffect(Unit) { engine.studioOpen = true; onDispose { engine.studioOpen = false } }
    var kind by rememberSaveable { mutableStateOf<String?>(null) }
    fun made(uri: Uri?) { if (uri != null) engine.studio.start(uri, kind?.let { StudioKind.valueOf(it) }) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { made(it) }
    // Phones without the photo picker open their file chooser instead.
    val files = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { made(it) }
    fun pick() { runCatching { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.onFailure { runCatching { files.launch("image/*") }.onFailure { engine.notice("This phone has no gallery app that can hand me a picture.") } } }
    val shot = remember { FileProvider.getUriForFile(context, context.packageName + ".files", File(context.cacheDir, "studio-shot.jpg")) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) made(shot) }
    fun shoot() { runCatching { camera.launch(shot) }.onFailure { engine.notice("I couldn't open the camera app.") } }
    val mayShoot = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) shoot() else engine.notice("I need the camera to take a photo. You can still choose one from your gallery.") }
    val granted = { ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED }
    val ask by engine.studioAsk.collectAsState()
    LaunchedEffect(ask) { ask?.let { a -> kind = a.kind?.name; engine.studioAsked(); if (a.pick) { engine.studio.clear(); pick() } } }

    // Hands in the air: the front camera watches for a pinch while this is on.
    val set by engine.settings.flow.collectAsState(); var hands by rememberSaveable { mutableStateOf(false) }; val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val mayWatch = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) hands = true else engine.notice("Air hands need the front camera.") }
    DisposableEffect(hands, set.gestures, s.solid != null) {
        val senses = if (hands && !set.gestures && s.solid != null) com.jithish.jarvis.senses.Senses(context, gestures = true, eyes = false, onEvent = {}, onReading = {}, onHands = { h -> engine.onAirHands(h) }).also { it.start(owner, null) { msg -> engine.notice(msg) } } else null
        onDispose { senses?.close() }
    }

    BackHandler { when { view.walking -> engine.studioWalk(false); s.solid != null || s.problem != null || s.busy != null -> engine.studio.clear(); else -> onExit() } }
    val n = s.note; val mesh = s.solid?.mesh; val k = n?.kind?.let { StudioKind.valueOf(it) }
    val talking = state.phase != Phase.Idle
    val face = StudioFace(
        busy = s.busy, progress = s.progress, problem = s.problem, name = n?.name.orEmpty(), kind = k.takeIf { s.solid != null || s.problem != null }, look = n?.look() ?: com.jithish.jarvis.core.StudioLook(),
        about = when { mesh == null -> ""; view.walking -> "Inside. Say \"come out\" to leave"; k == StudioKind.PLAN -> "Floor plan" + (if (mesh.rooms > 0) "  \u00B7  ${mesh.rooms} room${if (mesh.rooms == 1) "" else "s"}" else ""); else -> "${k!!.word.replaceFirstChar { it.uppercase() }}  \u00B7  ${"%,d".format(mesh.triangles)} faces" },
        solid = view.solid, apart = view.apart, walking = view.walking, shelf = s.shelf.map { StudioTile(it.id, it.name, StudioKind.valueOf(it.kind)) }, open = n?.id.orEmpty(), listening = talking, hands = hands || set.gestures,
        caption = state.notice ?: when { state.phase == Phase.Listening -> state.heard.ifBlank { "Listening" }; state.phase == Phase.Thinking -> state.status; else -> state.reply.takeLast(150) },
    )
    val acts = remember {
        StudioActs(
            pick = { kind = null; pick() }, camera = { kind = null; if (granted()) shoot() else mayShoot.launch(Manifest.permission.CAMERA) }, sample = { engine.studio.sample() }, close = { if (engine.studio.state.value.let { it.solid != null || it.problem != null || it.busy != null }) { engine.studioWalk(false); engine.studio.clear() } else onExit() },
            look = { engine.studio.change(it) }, solid = { engine.studioShow(solid = it) }, apart = { engine.studioShow(apart = it) }, walk = { engine.studioWalk(it) },
            save = { scope.launch { engine.studio.save()?.let { f -> engine.made(f); Shelf.share(context, f) } } }, kind = { engine.studio.readAs(it) }, open = { engine.studio.open(it) }, remove = { engine.studio.remove(it) },
            talk = { if (engine.state.value.phase == Phase.Idle) engine.talk() else engine.stopAll() }, step = { engine.studioStep(it) }, hands = { if (hands) hands = false else if (granted()) hands = true else mayWatch.launch(Manifest.permission.CAMERA) },
            retry = { engine.studio.retry() }, fresh = { engine.studioWalk(false); engine.studio.clear() }, bench = onBench,
        )
    }
    Box(Modifier.fillMaxSize().semantics { contentDescription = "3D studio" }) {
        StudioDeck(face, acts, Modifier.safeDrawingPadding(), { id, m -> Thumb(engine, id, m) }) { (if (view.walking) s.inside ?: s.solid else s.solid)?.let { ModelStage(engine, s, it, view.solid) } }
        state.confirm?.let { c -> ConfirmOverlay(c.title, c.detail, c.yesLabel, onYes = { engine.answerConfirm(true) }, onNo = { engine.answerConfirm(false) }) }
    }
}

@Composable
private fun Thumb(engine: Engine, id: String, modifier: Modifier) {
    val pic by produceState<Bitmap?>(null, id) { value = withContext(Dispatchers.IO) { engine.studio.thumb(id) } }
    Box(modifier.background(Color(0xFF12283A))) { pic?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
}

/** The model itself: built out of light when it first appears, turned with a finger, or walked through. */
@Composable
private fun ModelStage(engine: Engine, s: StudioState, solid: Solid, solidLook: Boolean) {
    val view by engine.studioView.collectAsState(); val bench by engine.workbench.collectAsState(); val voice by engine.voiceLevel.collectAsState()
    val mesh = solid.mesh; val cam = remember(mesh) { MeshCamera(mesh) }; val clock = frameClock()
    var yaw by remember(s.shows) { mutableFloatStateOf(if (mesh.plan != null) 0.6f else 0f) }; var pitch by remember(s.shows) { mutableFloatStateOf(if (mesh.plan != null) 0.75f else 0.08f) }; var pinch by remember(s.shows) { mutableFloatStateOf(1f) }
    var touched by remember(s.shows) { mutableFloatStateOf(-9f) }
    var born by remember(s.shows) { mutableFloatStateOf(-1f) }; LaunchedEffect(s.shows) { born = clock.value }
    val apart by animateFloatAsState(if (view.apart) 1f else 0f, spring(0.62f, Spring.StiffnessVeryLow), label = "apart"); val into by animateFloatAsState(if (solidLook) 0f else 1f, tween(450), label = "holo")
    // Walking glides from step to step.
    val wx by animateFloatAsState(view.x, tween(380), label = "x"); val wz by animateFloatAsState(view.z, tween(380), label = "z")
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }; val dots = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND } }
    val still = remember { arrayOfNulls<Any>(2) }
    Canvas(
        Modifier.fillMaxSize().semantics { contentDescription = "3D model ${s.note?.name}. Drag to turn it." }
            .pointerInput(view.walking) {
                detectTransformGestures { _, pan, zoom, _ ->
                    if (view.walking) engine.studioTurn(-pan.x * 0.0042f, -pan.y * 0.0030f)
                    else { touched = clock.value; yaw += pan.x * 0.0075f; pitch = (pitch + pan.y * 0.006f).coerceIn(-0.6f, 1.5f); pinch = (pinch * zoom).coerceIn(0.4f, 4f) }
                }
            }
            .pointerInput(view.walking) { detectTapGestures(onTap = { if (view.walking) engine.studioStep(1f) }, onDoubleTap = { if (!view.walking) engine.studioShow(apart = !engine.studioView.value.apart) }) },
    ) {
        val t = clock.value; val age = if (born < 0) 0f else (t - born); val gather = smooth(age / 1.5f); val fill = smooth((age - 1.1f) / 0.9f)
        // At rest it sways gently, so its depth shows.
        val sway = if (t - touched > 3f) sin((t - maxOf(touched, 0f)) * 0.45f) * (if (mesh.plan != null) 0.30f else 0.34f) else 0f
        val c = Offset(size.width / 2, size.height * 0.42f)
        val eye = if (view.walking) StudioView(walking = true, x = wx, z = wz, look = view.look, pitch = view.tilt)
            else StudioView(yaw + sway + bench.airYaw, (pitch + bench.airPitch).coerceIn(-0.7f, 1.55f), pinch * bench.airZoom * (if (mesh.plan != null) 0.92f else 1f), apart, gather)
        cam.aim(eye, size.width, if (view.walking) size.height else size.height * 0.80f, c.x, if (view.walking) size.height * 0.46f else c.y)
        val canvas = drawContext.canvas.nativeCanvas
        if (view.walking || fill > 0.01f) {
            fun faces(colors: IntArray, alpha: Float) { if (alpha <= 0.01f || cam.count == 0) return; paint.shader = solid.shader; paint.alpha = (255 * alpha).toInt().coerceIn(0, 255)
                val on = if (canvas.isHardwareAccelerated && android.os.Build.VERSION.SDK_INT < 29) null else canvas
                if (on != null) on.drawVertices(android.graphics.Canvas.VertexMode.TRIANGLES, cam.xy.size, cam.xy, 0, solid.uv, 0, colors, 0, cam.order, 0, cam.count, paint)
                else { // Android 9 can't do this on the graphics chip, so it's drawn small in memory first.
                    val k = 2; val w = (size.width / k).toInt(); val h = (size.height / k).toInt(); val b = (still[0] as? Bitmap)?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { still[0] = it }
                    b.eraseColor(0); val soft = android.graphics.Canvas(b); soft.scale(1f / k, 1f / k); soft.drawVertices(android.graphics.Canvas.VertexMode.TRIANGLES, cam.xy.size, cam.xy, 0, solid.uv, 0, colors, 0, cam.order, 0, cam.count, paint)
                    canvas.save(); canvas.scale(k.toFloat(), k.toFloat()); canvas.drawBitmap(b, 0f, 0f, null); canvas.restore() } }
            val f = if (view.walking) 1f else fill
            faces(mesh.color, f * (1 - into)); if (into > 0.01f) faces(solid.holo, f * into)
            if (into > 0.05f) { var y = (t * 26f) % 7f; while (y < size.height) { drawLine(Color(0xFF02060A).copy(alpha = 0.34f * into), Offset(0f, y), Offset(size.width, y), 2.2f); y += 7f } }
        }
        // The loose light it's built from.
        if (!view.walking && age < 2.2f) { dots.color = android.graphics.Color.argb((235 * (1 - smooth((age - 1.4f) / 0.7f)) * smooth(age / 0.25f)).toInt(), 120, 255, 218); dots.strokeWidth = 2.6f * density; val step = (cam.xy.size / 2 / 2600).coerceAtLeast(1) * 2
            var i = 0; while (i < cam.xy.size) { canvas.drawPoint(cam.xy[i], cam.xy[i + 1], dots); i += step } }
        if (!view.walking && (age in 0.9f..2.2f || voice > 0.05f)) { val q = if (age < 2.2f) (age - 0.9f) / 1.3f else (t * 0.6f) % 1f; val y = c.y + size.width * 0.42f * (1 - 2 * q)
            drawLine(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Transparent, Color(0xFF9CFFE6), Color.Transparent)), Offset(size.width * 0.08f, y), Offset(size.width * 0.92f, y), 2.4f) }
    }
}
