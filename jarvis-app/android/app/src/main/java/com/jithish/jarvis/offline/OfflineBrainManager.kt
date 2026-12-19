package com.jithish.jarvis.offline

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs
import com.jithish.jarvis.core.LocalModel
import com.jithish.jarvis.core.Msg
import com.jithish.jarvis.core.OfflineBrain
import com.jithish.jarvis.core.OfflineModels
import com.jithish.jarvis.data.SettingsRepo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class OfflineState(
    val downloadingId: String? = null,
    val progress: Float = 0f,
    val downloaded: Set<String> = emptySet(),
    val loaded: String? = null,
    val message: String = "",
)

/**
 * The optional brain on the phone itself. Nothing is downloaded until the owner taps Download,
 * and it only answers when the cloud can't (limits used up, no internet) or for private questions.
 */
class OfflineBrainManager(private val context: Context, private val settings: SettingsRepo) : OfflineBrain {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // One thread owns the model: llama.cpp contexts must not be used from two threads at once.
    private val llmThread = Executors.newSingleThreadExecutor { r -> Thread(r, "jarvis-llm").apply { priority = Thread.MAX_PRIORITY - 1 } }.asCoroutineDispatcher()
    private val dir = File(context.filesDir, "models").apply { mkdirs() }
    private val http = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    private val _state = MutableStateFlow(OfflineState(downloaded = scanDownloaded()))
    val state: StateFlow<OfflineState> = _state.asStateFlow()

    private var handle = 0L
    private var handleModel: String? = null
    private var downloadJob: Job? = null
    private var unloadJob: Job? = null

    fun file(m: LocalModel) = File(dir, m.file)
    private fun scanDownloaded() = OfflineModels.all.filter { File(dir, it.file).length() == it.bytes }.map { it.id }.toSet()

    private val chosen: LocalModel? get() = OfflineModels.byId(settings.value.offlineModel)

    override val ready: Boolean
        get() = settings.value.offlineEnabled && LlamaNative.available && chosen?.let { it.id in _state.value.downloaded } == true

    /** Total RAM in GB, to warn before a model too big for the phone. */
    fun phoneRamGb(): Double {
        val mi = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
        return mi.totalMem / 1_073_741_824.0
    }

    fun download(m: LocalModel) {
        if (downloadJob?.isActive == true) return
        downloadJob = scope.launch {
            val target = file(m)
            val part = File(dir, m.file + ".part")
            val free = StatFs(dir.path).availableBytes
            val need = m.bytes - part.length()
            if (free < need + 200_000_000L) {
                _state.update { it.copy(message = "Not enough free space: ${m.label} needs ${gb(need)} and the phone has ${gb(free)} free.") }
                return@launch
            }
            _state.update { it.copy(downloadingId = m.id, progress = part.length().toFloat() / m.bytes, message = "") }
            try {
                var have = part.length()
                val req = Request.Builder().url(m.url).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("the download site answered ${resp.code}")
                    if (resp.code != 206) have = 0 // server ignored the resume; start over
                    val body = resp.body ?: error("empty download")
                    FileOutputStream(part, have > 0).use { out ->
                        val buf = ByteArray(256 * 1024)
                        val input = body.byteStream()
                        var lastShown = 0L
                        while (isActive) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            have += n
                            if (have - lastShown > 2_000_000) {
                                lastShown = have
                                _state.update { it.copy(progress = have.toFloat() / m.bytes) }
                            }
                        }
                    }
                }
                if (part.length() != m.bytes) error("the file came out the wrong size (${part.length()} of ${m.bytes} bytes); tap Download to resume")
                part.renameTo(target)
                _state.update { it.copy(downloadingId = null, progress = 1f, downloaded = scanDownloaded(), message = "${m.label} is ready.") }
                if (settings.value.offlineModel.isBlank()) settings.update { it.copy(offlineModel = m.id) }
            } catch (e: Exception) {
                _state.update { it.copy(downloadingId = null, message = "Download stopped: ${e.message}. Tap Download to continue where it left off.") }
            }
        }
    }

    fun cancelDownload() { downloadJob?.cancel(); _state.update { it.copy(downloadingId = null, message = "Download paused.") } }

    fun delete(m: LocalModel) {
        scope.launch(llmThread) {
            if (handleModel == m.id) unloadNow()
            file(m).delete(); File(dir, m.file + ".part").delete()
            _state.update { it.copy(downloaded = scanDownloaded(), message = "${m.label} deleted.") }
        }
    }

    override suspend fun reply(system: String, history: List<Msg>, user: String, onText: (String) -> Unit): String = withContext(llmThread) {
        val m = chosen ?: return@withContext "No phone model is chosen yet."
        unloadJob?.cancel()
        if (handle == 0L || handleModel != m.id) {
            unloadNow()
            val err = arrayOfNulls<String>(1)
            val h = LlamaNative.load(file(m).path, 2048, 0, err)
            if (h == 0L) return@withContext "My phone brain couldn't start: ${err[0] ?: "unknown problem"}."
            handle = h; handleModel = m.id
            _state.update { it.copy(loaded = m.id) }
        }
        val chat = buildList {
            add("system" to OfflineModels.shortSystem(system))
            history.filter { (it.role == "user" || it.role == "assistant") && !it.content.isNullOrBlank() }.takeLast(6)
                .forEach { add(it.role to it.content!!.take(600)) }
            add("user" to user.take(800))
        }
        val err = arrayOfNulls<String>(1)
        val out = LlamaNative.generate(
            handle, chat.map { it.first }.toTypedArray(), chat.map { it.second }.toTypedArray(), 220, 0.6f,
            { bytes -> onText(String(bytes, Charsets.UTF_8)); true }, err,
        )
        // Free the memory if JARVIS isn't asked anything offline for a while.
        unloadJob = scope.launch { delay(5 * 60_000L); withContext(llmThread) { unloadNow() } }
        val text = String(out, Charsets.UTF_8).trim()
        if (text.isEmpty() && err[0] != null) "My phone brain had a problem: ${err[0]}." else text
    }

    fun stop() { if (handle != 0L) LlamaNative.stop(handle) }

    private fun unloadNow() {
        if (handle != 0L) { LlamaNative.free(handle); handle = 0L; handleModel = null; _state.update { it.copy(loaded = null) } }
    }

    private fun gb(b: Long) = String.format(java.util.Locale.ENGLISH, "%.1f GB", b / 1_000_000_000.0)
}
