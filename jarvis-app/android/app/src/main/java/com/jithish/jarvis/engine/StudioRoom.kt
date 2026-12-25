package com.jithish.jarvis.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Shader
import android.net.Uri
import android.util.Log
import com.jithish.jarvis.core.ColorImage
import com.jithish.jarvis.core.DepthMap
import com.jithish.jarvis.core.JarvisJson
import com.jithish.jarvis.core.Mesh3
import com.jithish.jarvis.core.MeshBuilder
import com.jithish.jarvis.core.MeshFile
import com.jithish.jarvis.core.Studio
import com.jithish.jarvis.core.StudioKind
import com.jithish.jarvis.core.StudioLook
import com.jithish.jarvis.core.StudioResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.nio.FloatBuffer

/** A model with everything needed to draw it on the phone. */
class Solid(val mesh: Mesh3, picture: Bitmap?) {
    /** Where each corner points in [paint]: two numbers a corner. */
    val uv = FloatArray(mesh.corners * 2)
    val shader: Shader?
    /** The same colours turned into cyan light, for the hologram look. */
    val holo = IntArray(mesh.corners) { i -> val c = mesh.color[i]; val l = (((c shr 16 and 255) * 0.35f + (c shr 8 and 255) * 0.45f + (c and 255) * 0.2f) / 255f); val k = 0.25f + 0.75f * l
        (0xC8 shl 24) or ((70 * k).toInt() shl 16) or ((255 * k).toInt() shl 8) or (225 * k).toInt() }

    init {
        val sheet = picture ?: Bitmap.createBitmap(8, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(-1) }
        val h = sheet.height - STRIP; val w = sheet.width
        for (i in 0 until mesh.corners) {
            if (mesh.uv[i * 2] < 0) { uv[i * 2] = MeshBuilder.plainX(i); uv[i * 2 + 1] = MeshBuilder.plainY(i, h) }
            else { uv[i * 2] = mesh.uv[i * 2] * w; uv[i * 2 + 1] = mesh.uv[i * 2 + 1] * (h - 1) }
        }
        shader = BitmapShader(sheet, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }

    companion object { const val STRIP = 8 }
}

@Serializable
data class StudioNote(val id: String, val name: String, val kind: String, val walls: Float = 1f, val floors: Int = 1, val depth: Float = 1f, val paint: Int = 0) {
    fun look() = StudioLook(walls, floors, depth, paint)
}

data class StudioState(
    val busy: String? = null, val progress: Float = 0f, val problem: String? = null, val note: StudioNote? = null, val solid: Solid? = null,
    /** The ground floor alone, for walking about in a plan that has more floors. */
    val inside: Solid? = null,
    /** Goes up each time another model comes on stage, so it is shown being built. */
    val shows: Int = 0, val shelf: List<StudioNote> = emptyList(),
)

/**
 * 2.0.0: turns the owner's pictures into 3D on the phone itself. The work runs here and not in a
 * screen, so leaving the studio never loses it, and every way it can end is a model or a reason.
 */
class StudioRoom(private val context: Context, private val say: (String) -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(StudioState())
    val state: StateFlow<StudioState> = _state.asStateFlow()
    private val home = File(context.filesDir, "studio").apply { mkdirs() }
    private var job: Job? = null
    private var last: Pair<Uri, StudioKind?>? = null

    /** What the open model was made from, so changing it takes no reading again. */
    private class Source(val image: ColorImage, val picture: Bitmap?, val depth: DepthMap?)
    private var source: Source? = null

    init { scope.launch { runCatching { shelf() } } }

    // ---------- making ----------

    fun start(uri: Uri, kind: StudioKind?) {
        last = uri to kind
        run("Opening your picture") {
            step("Opening your picture", 0.08f)
            val full = open(uri)
            make(full, kind, null)
        }
    }

    fun retry() { last?.let { (u, k) -> start(u, k) } ?: clear() }

    /** The built-in plan, for a first try without a picture. */
    fun sample() = run("Drawing a sample house") {
        val p = Studio.samplePlan()
        make(Bitmap.createBitmap(p.px, p.w, p.h, Bitmap.Config.ARGB_8888), StudioKind.PLAN, "Sample house")
    }

    /** Reads the same picture as something else: the owner knows best what it is. */
    fun readAs(kind: StudioKind) {
        val s = source; val n = _state.value.note
        if (s?.picture == null) { last?.let { start(it.first, kind) }; return }
        run("Building it as a ${kind.word}") { make(s.picture, kind, null, n?.id, s.depth) }
    }

    private suspend fun make(full: Bitmap, asked: StudioKind?, name: String?, keep: String? = null, knownDepth: DepthMap? = null) {
        val small = scaled(full, 480); val image = pixels(small)
        step("Looking at what it is", 0.24f)
        val kind = asked ?: Studio.guess(image)
        val depth = if (kind != StudioKind.PHOTO) knownDepth else knownDepth ?: run { step("Finding what's near and far", 0.42f); depthOf(full) }
        step(when (kind) { StudioKind.PLAN -> "Raising the walls"; StudioKind.SHAPE -> "Cutting it out"; StudioKind.PHOTO -> "Building it in 3D" }, 0.74f)
        source = Source(image, full, depth)
        when (val r = Studio.build(image, kind, StudioLook(), depth)) {
            is StudioResult.No -> fail(r.why, StudioNote("", "", kind.name))
            is StudioResult.Ok -> {
                step("Painting it", 0.92f)
                val id = keep?.takeIf { it.isNotBlank() } ?: System.currentTimeMillis().toString()
                val note = StudioNote(id, name ?: nameFor(kind), kind.name)
                val solid = Solid(r.mesh, sheet(image, full, kind))
                runCatching { store(note, full, depth) }.onFailure { Log.w(TAG, "not kept", it) }
                show(note, solid)
                val m = r.mesh
                Log.i(TAG, "built ${kind.name}: ${m.corners} corners, ${m.triangles} faces, ${m.rooms} rooms${if (kind == StudioKind.PHOTO) ", depth ${if (depth?.real == true) "read" else "guessed"}" else ""}")
                say(when (kind) {
                    StudioKind.PLAN -> "Here's your floor in 3D${if (m.rooms > 1) ", with ${m.rooms} rooms" else ""}. Say \"walk inside\", or \"add another floor\"."
                    StudioKind.SHAPE -> "Here it is, solid and in 3D. Drag to turn it, or tell me a colour."
                    StudioKind.PHOTO -> if (depth?.real == true) "Here's your photo in 3D. Drag to look round it." else "Here's your photo in 3D. I had to guess its depth, so it's flatter than usual."
                })
            }
        }
    }

    private fun nameFor(kind: StudioKind): String {
        val base = when (kind) { StudioKind.PLAN -> "My floor"; StudioKind.SHAPE -> "My logo"; StudioKind.PHOTO -> "My photo" }
        val taken = _state.value.shelf.map { it.name }.toSet(); if (base !in taken) return base
        return (2..99).map { "$base $it" }.first { it !in taken }
    }

    private fun show(note: StudioNote, solid: Solid, inside: Solid? = null) = _state.update { s -> s.copy(busy = null, problem = null, note = note, solid = solid, inside = inside, shows = s.shows + 1, shelf = (listOf(note) + s.shelf.filter { it.id != note.id }).take(KEEP)) }

    /** Runs one job at a time; whatever goes wrong becomes words on the screen. */
    private fun run(first: String, work: suspend () -> Unit) {
        job?.cancel()
        _state.update { it.copy(busy = first, progress = 0.04f, problem = null, solid = null, note = null) }
        job = scope.launch {
            try { work() } catch (e: CancellationException) {
                if (e is kotlinx.coroutines.TimeoutCancellationException) fail("Your picture took too long to open. If it's stored online, open it once in your gallery so it downloads, then try again.", null) else throw e
            } catch (e: Throwable) { Log.w(TAG, "failed", e); fail(reason(e), null) }
        }
    }

    private fun reason(e: Throwable): String = when (e) {
        is SecurityException -> "Android didn't let me open that picture. Choose it again from the picker."
        is FileNotFoundException -> "That picture isn't on the phone any more, or it's stored online and couldn't be downloaded. Choose another one."
        is Unreadable -> e.message!!
        is OutOfMemoryError -> "The phone ran out of memory for that one. Close a few apps and try again."
        else -> "I couldn't turn that picture into 3D (${e.javaClass.simpleName}). Try again, or choose another one."
    }

    private fun fail(why: String, note: StudioNote?) {
        Log.i(TAG, "no model: $why")
        _state.update { it.copy(busy = null, problem = why, solid = null, note = note) }
        say(why)
    }

    /** You walk on the ground floor, so the floors above are left out while you are inside. */
    private fun ground(image: ColorImage, kind: StudioKind, look: StudioLook): Solid? =
        if (kind != StudioKind.PLAN || look.floors < 2) null else (Studio.build(image, kind, StudioLook(look.walls, 1, look.depth, look.paint), null) as? StudioResult.Ok)?.let { Solid(it.mesh, null) }

    private fun step(what: String, at: Float) = _state.update { it.copy(busy = what, progress = at) }

    // ---------- changing ----------

    fun change(look: StudioLook) {
        val n = _state.value.note ?: return; val s = source ?: return
        val kind = StudioKind.valueOf(n.kind); val next = n.copy(walls = look.walls, floors = look.floors, depth = look.depth, paint = look.paint)
        _state.update { it.copy(note = next, shelf = it.shelf.map { q -> if (q.id == next.id) next else q }) }
        job?.cancel()
        job = scope.launch {
            val r = Studio.build(s.image, kind, look, s.depth) as? StudioResult.Ok ?: return@launch
            val solid = Solid(r.mesh, sheet(s.image, s.picture, kind)); val inside = ground(s.image, kind, look)
            _state.update { if (it.note?.id == next.id) it.copy(solid = solid, inside = inside) else it }
            Log.i(TAG, "changed: walls ${look.walls} floors ${look.floors} depth ${look.depth} paint ${Integer.toHexString(look.paint)}")
            runCatching { File(File(home, next.id), "note.json").writeText(JarvisJson.encodeToString(StudioNote.serializer(), next)) }
        }
    }

    /** Back to the studio's front page. */
    fun clear() { job?.cancel(); source = null; _state.update { it.copy(busy = null, problem = null, note = null, solid = null) } }

    // ---------- the shelf ----------

    private fun store(n: StudioNote, full: Bitmap, depth: DepthMap?) {
        val dir = File(home, n.id).apply { mkdirs() }
        File(dir, "picture.png").outputStream().use { scaled(full, 1024).compress(if (full.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 90, it) }
        depth?.let { d -> File(dir, "depth").writeBytes(byteArrayOf(d.w.toByte(), if (d.real) 1 else 0) + ByteArray(d.v.size) { (d.v[it] * 255).toInt().toByte() }) }
        File(dir, "note.json").writeText(JarvisJson.encodeToString(StudioNote.serializer(), n))
        // Only the newest few are kept.
        home.listFiles { f -> f.isDirectory }?.sortedByDescending { it.name }?.drop(KEEP)?.forEach { old -> old.listFiles()?.forEach { it.delete() }; old.delete() }
    }

    private fun shelf() {
        val list = home.listFiles { f -> f.isDirectory }.orEmpty().sortedByDescending { it.name }.mapNotNull { d -> runCatching { JarvisJson.decodeFromString(StudioNote.serializer(), File(d, "note.json").readText()) }.getOrNull() }
        _state.update { it.copy(shelf = list.take(KEEP)) }
    }

    fun open(id: String) = run("Opening it again") {
        val n = _state.value.shelf.first { it.id == id }; val dir = File(home, id); val kind = StudioKind.valueOf(n.kind)
        val full = BitmapFactory.decodeFile(File(dir, "picture.png").path)?.copy(Bitmap.Config.ARGB_8888, false) ?: throw FileNotFoundException()
        val depth = File(dir, "depth").takeIf { it.exists() }?.readBytes()?.let { b -> val side = Math.sqrt((b.size - 2).toDouble()).toInt(); DepthMap(side, side, FloatArray(side * side) { (b[it + 2].toInt() and 255) / 255f }, b[1].toInt() == 1) }
        val image = pixels(scaled(full, 480)); source = Source(image, full, depth); step("Building it in 3D", 0.6f)
        when (val r = Studio.build(image, kind, n.look(), depth)) { is StudioResult.Ok -> show(n, Solid(r.mesh, sheet(image, full, kind)), ground(image, kind, n.look())); is StudioResult.No -> fail(r.why, n) }
    }

    fun remove(id: String) {
        val dir = File(home, id); if (dir.parentFile != home) return
        dir.listFiles()?.forEach { it.delete() }; dir.delete()
        _state.update { it.copy(shelf = it.shelf.filterNot { n -> n.id == id }) }
    }

    fun thumb(id: String): Bitmap? = runCatching { BitmapFactory.decodeFile(File(File(home, id), "picture.png").path, BitmapFactory.Options().apply { inSampleSize = 4 }) }.getOrNull()

    // ---------- saving ----------

    /** Writes the open model as a GLB file in Downloads; returns it, or null with the reason said. */
    suspend fun save(): Shelf.Saved? = withContext(Dispatchers.Default) {
        val n = _state.value.note; val s = _state.value.solid; val src = source
        if (n == null || s == null || src == null) { say("Open a model first, then I can save it."); return@withContext null }
        runCatching {
            val pic = sheet(src.image, src.picture, StudioKind.valueOf(n.kind)) ?: Bitmap.createBitmap(8, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(-1) }
            val bytes = ByteArrayOutputStream().also { pic.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            Shelf.save(context, "${n.name}.glb", "model/gltf-binary", MeshFile.glb(s.mesh, n.name, bytes, "image/png", pic.height - Solid.STRIP, Solid.STRIP, pic.width))
        }.onFailure { Log.w(TAG, "save", it); say("I couldn't save the file. The phone may be out of space.") }.onSuccess { Log.i(TAG, "saved ${it.name}: ${it.bytes} bytes") }.getOrNull()
    }

    // ---------- pictures ----------

    private class Unreadable(why: String) : Exception(why)

    /** Copies the picture in first, so one kept online is fetched whole, then opens it the right way up. */
    private suspend fun open(uri: Uri): Bitmap {
        val file = File(context.cacheDir, "studio-in")
        withTimeout(45_000) { runInterruptible(Dispatchers.IO) { (context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()).use { i -> file.outputStream().use { i.copyTo(it) } } } }
        if (file.length() < 24) throw Unreadable("That picture came through empty. Choose another one.")
        val bmp = runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { d, info, _ ->
                val k = 1024f / maxOf(info.size.width, info.size.height); if (k < 1f) d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; d.isMutableRequired = false
            }
        }.getOrElse {
            Log.w(TAG, "decoder", it)
            // An older way in, for files the first one turns down.
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(file.path, o)
            o.inSampleSize = (maxOf(o.outWidth, o.outHeight) / 1024).coerceAtLeast(1); o.inJustDecodeBounds = false; BitmapFactory.decodeFile(file.path, o)
        } ?: throw Unreadable("That file isn't a picture I can read. Choose a photo, a screenshot or a scan.")
        if (bmp.width < 24 || bmp.height < 24) throw Unreadable("That picture is too small to work from. Choose a bigger one.")
        return if (bmp.config == Bitmap.Config.ARGB_8888) bmp else bmp.copy(Bitmap.Config.ARGB_8888, false)
    }

    private fun scaled(b: Bitmap, most: Int): Bitmap { val k = most.toFloat() / maxOf(b.width, b.height); return if (k >= 1f) b else Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true) }
    private fun pixels(b: Bitmap) = IntArray(b.width * b.height).let { px -> b.getPixels(px, 0, b.width, 0, 0, b.width, b.height); ColorImage(b.width, b.height, px) }

    /** The picture to paint the model with, and under it a white strip for faces that are one plain colour. */
    private fun sheet(small: ColorImage, full: Bitmap?, kind: StudioKind): Bitmap? {
        if (kind == StudioKind.PLAN || full == null) return null
        val from = if (kind == StudioKind.SHAPE) Studio.paint(small, kind).let { Bitmap.createBitmap(it.px, it.w, it.h, Bitmap.Config.ARGB_8888) } else full
        val out = Bitmap.createBitmap(from.width, from.height + Solid.STRIP, Bitmap.Config.ARGB_8888); out.eraseColor(-1)
        Canvas(out).drawBitmap(from, Matrix(), null); return out
    }

    // ---------- depth ----------

    /** Reads how near each part is, with a small open model (MiDaS v2.1) that is part of the app. */
    private fun depthOf(full: Bitmap): DepthMap? = runCatching {
        val t0 = System.nanoTime(); val side = 256; val b = Bitmap.createScaledBitmap(full, side, side, true); val px = IntArray(side * side); b.getPixels(px, 0, side, 0, 0, side, side)
        val data = FloatArray(3 * side * side)
        for (i in px.indices) { val c = px[i]; data[i] = ((c shr 16 and 255) / 255f - 0.485f) / 0.229f; data[side * side + i] = ((c shr 8 and 255) / 255f - 0.456f) / 0.224f; data[2 * side * side + i] = ((c and 255) / 255f - 0.406f) / 0.225f }
        val env = OrtEnvironment.getEnvironment(); val model = context.assets.open("studio/depth.onnx").use { it.readBytes() }
        OrtSession.SessionOptions().use { opt ->
            opt.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
            env.createSession(model, opt).use { s -> OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, side.toLong(), side.toLong())).use { t -> s.run(mapOf(s.inputNames.first() to t)).use { r ->
                val out = FloatArray(side * side); (r[0] as OnnxTensor).floatBuffer.get(out); Log.i(TAG, "depth read in ${(System.nanoTime() - t0) / 1_000_000} ms"); DepthMap.from(out, side, side)
            } } }
        }
    }.onFailure { Log.w(TAG, "depth", it) }.getOrNull()

    companion object { const val TAG = "JarvisStudio"; private const val KEEP = 16 }
}
