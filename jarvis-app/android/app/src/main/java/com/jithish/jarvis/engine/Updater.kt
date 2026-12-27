package com.jithish.jarvis.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.jithish.jarvis.JarvisApp
import com.jithish.jarvis.core.SpeedMeter
import com.jithish.jarvis.core.UpdateInfo
import com.jithish.jarvis.core.Updates
import com.jithish.jarvis.core.UpgradeStage
import com.jithish.jarvis.core.UpgradeView
import com.jithish.jarvis.ui.MainActivity
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 0.6.0: JARVIS keeps itself up to date. It reads a small update file from the owner's own
 * GitHub repository, downloads a newer APK (on Wi-Fi by itself, on mobile data only when asked),
 * checks its SHA-256 fingerprint, and installs it with Android's own installer. Android also
 * checks that the new APK is signed with the same key, so only real JARVIS builds can install.
 */
class Updater(private val context: Context) {
    /**
     * [ready]: a checked APK is waiting to be installed. [confirm]: Android's own "Update?" screen,
     * kept so the owner can open it again with Install now. [failed]: the last try stopped, so the
     * button says Try again. 1.3.0: [stage] and the numbers are what the upgrade chamber draws.
     */
    data class State(
        val status: String = "", val available: UpdateInfo? = null, val progress: Float = -1f, val busy: Boolean = false,
        val ready: Boolean = false, val confirm: Intent? = null, val failed: Boolean = false,
        val stage: UpgradeStage = UpgradeStage.Idle, val stoppedAt: UpgradeStage? = null,
        val got: Long = 0, val total: Long = 0, val bytesPerSec: Long = 0,
    )

    /** What the upgrade chamber shows for [s]. */
    fun view(s: State): UpgradeView = UpgradeView(
        stage = s.stage, progress = s.progress.coerceIn(0f, 1f), from = installedName, to = s.available?.versionName ?: installedName,
        got = s.got, total = s.total, bytesPerSec = s.bytesPerSec, fingerprint = s.available?.sha256.orEmpty(),
        status = s.status, notes = s.available?.notes.orEmpty(), stoppedAt = s.stoppedAt,
    )

    val state = MutableStateFlow(State())
    private val lock = Mutex()

    /**
     * 1.2.0: the update runs in JARVIS's own long-lived scope, not the settings screen's. Before,
     * scrolling the Updates card off screen or leaving Settings cancelled the job after the
     * download, so it never installed and the card stayed on "Working on it" until a restart.
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var job: Job? = null
    @Volatile private var installStartedAt = 0L

    /** 1.3.0: true while the owner has JARVIS open on an update they started, so the short steps are shown long enough to see. */
    @Volatile private var watched = false

    /** Test hook: an update offered without the feed (emulator test only). */
    @Volatile var testInfo: UpdateInfo? = null

    /** Starts a check, or does nothing if one is already running. Safe to call from any screen. */
    fun start(auto: Boolean) {
        if (job?.isActive == true) return
        job = scope.launch { check(auto) }
    }

    /** 1.3.0: the one button: open Android's waiting install screen, or start (again). Never does nothing while idle. */
    fun act() {
        val s = state.value
        if (s.busy) return
        val confirm = s.confirm
        if (confirm != null && !s.failed && runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        start(auto = false)
    }

    val installedCode: Int get() = runCatching {
        val p = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) p.longVersionCode.toInt() else @Suppress("DEPRECATION") p.versionCode
    }.getOrDefault(0)

    val installedName: String get() = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""

    private fun apkFile(info: UpdateInfo) = File(File(context.cacheDir, "updates").apply { mkdirs() }, "JARVIS-${info.versionCode}.apk")

    private fun unmetered(): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
    }.getOrDefault(false)

    /** Checks for a newer version. With [auto], downloads only on Wi-Fi and installs only when JARVIS is idle. Never leaves the card busy. */
    suspend fun check(auto: Boolean): String = lock.withLock {
        try {
            run(auto)
        } catch (e: CancellationException) {
            fail("The update was interrupted. Tap Try again.")
            throw e
        } catch (e: Throwable) {
            fail("The update stopped (${e.message ?: e.javaClass.simpleName}). Tap Try again.")
        }
    }

    private suspend fun run(auto: Boolean): String {
        watched = !auto && JarvisApp.engine.activityVisible
        state.value = state.value.copy(busy = true, failed = false, confirm = null, progress = -1f, stage = UpgradeStage.Scan, stoppedAt = null, status = "Checking for updates")
        val since = System.currentTimeMillis()
        val info = testInfo ?: withContext(Dispatchers.IO) { newest(auto) }
        if (watched) delay((1_800 - (System.currentTimeMillis() - since)).coerceAtLeast(0))
        if (info == null) return fail("I couldn't reach the update file. Tap Try again, or I'll try later.")
        if (testInfo == null && !Updates.isNewer(info, installedCode)) return done("You have the newest JARVIS, version $installedName.", null, stage = UpgradeStage.Current)
        state.value = state.value.copy(available = info)
        val file = apkFile(info)
        if (!(file.exists() && withContext(Dispatchers.IO) { verify(file, info) })) {
            file.delete()
            if (auto && !unmetered()) {
                note("JARVIS ${info.versionName} is ready", "Tap to download it (${info.sizeBytes / 1_000_000} MB) and update.")
                return done("Version ${info.versionName} is out. I'll download it on Wi-Fi, or tap Check for updates now.", info)
            }
            var problem = withContext(Dispatchers.IO) { download(info, file) }
            // 4.0.0: the same file by GitHub's other way, when the usual one is slow to answer or cut off on this network.
            if (problem != null) Updates.otherWay(info.apkUrl)?.let { u -> Log.i(TAG, "the usual way: $problem; trying the other"); problem = withContext(Dispatchers.IO) { download(info, file, u) } }
            if (problem != null) return fail("The download of ${info.versionName} didn't finish: $problem. Tap Try again.", info)
            // Read back from the phone's own storage, so what gets installed is what was checked.
            if (!withContext(Dispatchers.IO) { verify(file, info) }) { file.delete(); return fail("The saved file didn't match its fingerprint. Tap Try again.", info) }
        }
        state.value = state.value.copy(progress = 0f, stage = UpgradeStage.Install, ready = true, status = "Downloaded and checked. Handing ${info.versionName} to Android")
        if (watched) JarvisApp.engine.upgradeWatched()
        val problem = withContext(Dispatchers.IO) { install(file) }
        if (problem != null) return fail("Android wouldn't start the update: $problem. Tap Try again.", info, ready = true)
        installStartedAt = System.currentTimeMillis()
        val waiting = done("Installing JARVIS ${info.versionName}. When Android asks, tap Update.", info, ready = true, stage = UpgradeStage.Install, progress = 1f)
        // If Android says nothing (some phones hide or block the prompt), don't leave the card hanging.
        scope.launch {
            val started = installStartedAt
            delay(45_000)
            val s = state.value
            if (installStartedAt == started && !s.busy && s.confirm == null && !s.failed && s.status == waiting)
                done("Android hasn't shown the install screen. Tap Install now to try again.", info, ready = true, stage = UpgradeStage.Tap)
        }
        return waiting
    }

    private fun done(text: String, info: UpdateInfo? = state.value.available, ready: Boolean = false, stage: UpgradeStage = UpgradeStage.Idle, progress: Float = -1f): String {
        Log.i(TAG, text)
        state.value = State(status = text, available = info, ready = ready, stage = stage, progress = progress)
        return text
    }

    private fun fail(text: String, info: UpdateInfo? = state.value.available, ready: Boolean = false): String {
        Log.w(TAG, text)
        state.value = State(status = text, available = info, ready = ready, failed = true, stage = UpgradeStage.Failed, stoppedAt = state.value.stage, progress = state.value.progress)
        return text
    }

    /** Called by [UpdateReceiver] when Android wants the owner's tap. */
    fun needsTap(confirm: Intent, opened: Boolean) {
        Log.i(TAG, "confirm screen ${if (opened) "opened" else "waiting"}")
        state.value = state.value.copy(busy = false, ready = true, failed = false, confirm = confirm, stage = UpgradeStage.Tap, progress = -1f,
            status = if (opened) "Tap Update on Android's screen. If you missed it, tap Install now." else "Ready to install. Tap Install now, then Update.")
    }

    private fun read(url: String): UpdateInfo? = runCatching { get(url) }.onFailure { Log.i(TAG, "${URL(url).host} not reached: ${it.message}") }.getOrNull()?.let(Updates::parse)

    /** The usual address can be a few minutes behind, so a check the owner asks for looks at the source too. */
    private fun newest(auto: Boolean): UpdateInfo? {
        val usual = read(Updates.FEED)
        // 4.0.0: when the usual address isn't reached, the look by itself goes the other way too; before, it gave up for six hours.
        return (if (Updates.isNewer(usual, installedCode) || auto && usual != null) usual else Updates.newest(usual, read(Updates.FRESH))).also { seen(it) }
    }

    /** 4.0.0: when it last looked, when it last got an answer, and the newest it saw; kept, so the page can say it. */
    private val kept = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    val answered: Long get() = kept.getLong("answered", 0); val tried: Long get() = kept.getLong("tried", 0)
    private fun seen(i: UpdateInfo?) { val now = System.currentTimeMillis(); kept.edit().putLong("tried", now).apply { if (i != null) { putLong("answered", now); putInt("code", i.versionCode); putString("name", i.versionName) } }.apply() }
    fun line(): String = Updates.line(installedName, installedCode, kept.getString("name", null)?.let { UpdateInfo(kept.getInt("code", 0), it, "", "", 0, "") }, answered, tried, System.currentTimeMillis())

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        if (c.url.host == "api.github.com") c.setRequestProperty("Accept", "application/vnd.github.raw+json")
        c.connectTimeout = 10_000; c.readTimeout = 15_000; c.setRequestProperty("Cache-Control", "no-cache")
        return c.inputStream.use { it.readBytes().decodeToString() }.also { c.disconnect() }
    }

    private fun download(info: UpdateInfo, file: File, from: String = info.apkUrl): String? = runCatching<String?> {
        val part = File(file.path + ".part")
        var url = URL(from)
        var c: HttpURLConnection
        var hops = 0
        // GitHub sends release downloads on to its file servers; follow only https.
        while (true) {
            c = url.openConnection() as HttpURLConnection
            if (url.host == "api.github.com") c.setRequestProperty("Accept", "application/vnd.github.raw+json")
            c.instanceFollowRedirects = false; c.connectTimeout = 15_000; c.readTimeout = 30_000
            val code = c.responseCode
            if (code in 300..399 && hops++ < 5) {
                val next = URL(url, c.getHeaderField("Location")); c.disconnect()
                if (next.protocol != "https") return "the download link moved somewhere unsafe"
                url = next; continue
            }
            if (code != 200) return "the server answered $code"
            break
        }
        val total = c.contentLengthLong.takeIf { it > 0 } ?: info.sizeBytes
        val digest = MessageDigest.getInstance("SHA-256")
        val speed = SpeedMeter(); val t0 = System.currentTimeMillis()
        state.value = state.value.copy(stage = UpgradeStage.Download, progress = 0f, got = 0, total = total, bytesPerSec = 0, status = "Downloading ${info.versionName}")
        var shownAt = 0L
        c.inputStream.use { input ->
            part.outputStream().use { out ->
                val buf = ByteArray(64 * 1024); var got = 0L
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    out.write(buf, 0, n); digest.update(buf, 0, n); got += n
                    val now = System.currentTimeMillis()
                    if (total > 0 && (now - shownAt > 60 || got >= total)) {
                        shownAt = now
                        state.value = state.value.copy(progress = (got.toFloat() / total).coerceAtMost(1f), got = got, bytesPerSec = speed.mark(now - t0, got), status = "Downloading ${info.versionName}: ${got * 100 / total}%")
                    }
                }
            }
        }
        c.disconnect()
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        if (hex != info.sha256) { part.delete(); return "the file didn't match its fingerprint" }
        if (!part.renameTo(file)) return "the phone couldn't save it"
        null
    }.getOrElse { it.message ?: "the connection dropped" }

    /** Reads the saved file from end to end and compares its SHA-256 with the one in the update file. */
    private fun verify(file: File, info: UpdateInfo): Boolean = runCatching {
        val size = file.length().coerceAtLeast(1); val t0 = System.currentTimeMillis(); val pace = if (watched) 2_000L else 0L
        state.value = state.value.copy(stage = UpgradeStage.Verify, progress = 0f, got = size, total = size, bytesPerSec = 0, status = "Checking the file's fingerprint")
        val d = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { i ->
            val b = ByteArray(512 * 1024); var got = 0L
            while (true) {
                val n = i.read(b); if (n < 0) break
                d.update(b, 0, n); got += n
                val p = got.toFloat() / size
                // While the owner is watching, the check takes two seconds instead of a blink.
                val early = (pace * p).toLong() - (System.currentTimeMillis() - t0)
                if (early > 0) Thread.sleep(early)
                state.value = state.value.copy(progress = p.coerceAtMost(1f))
            }
        }
        val same = d.digest().joinToString("") { "%02x".format(it) } == info.sha256
        if (same && watched) Thread.sleep(500)
        same
    }.getOrDefault(false)

    /** Hands the APK to Android's installer. Returns what went wrong, or null. After the first update, Android 12 and newer can update JARVIS without asking. */
    private fun install(file: File): String? = runCatching<String?> {
        val installer = context.packageManager.packageInstaller
        // Old half-finished tries each hold a copy of the APK; clear them first.
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            if (Build.VERSION.SDK_INT >= 33) setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, file.length()).use { out ->
                    val size = file.length().coerceAtLeast(1); val t0 = System.currentTimeMillis(); val pace = if (watched) 1_600L else 0L
                    file.inputStream().use { i ->
                        val b = ByteArray(512 * 1024); var got = 0L
                        while (true) {
                            val n = i.read(b); if (n < 0) break
                            out.write(b, 0, n); got += n
                            val p = got.toFloat() / size; val early = (pace * p).toLong() - (System.currentTimeMillis() - t0)
                            if (early > 0) Thread.sleep(early)
                            state.value = state.value.copy(progress = p.coerceAtMost(1f))
                        }
                    }
                    session.fsync(out)
                }
                val result = Intent(context, UpdateReceiver::class.java).setPackage(context.packageName)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                session.commit(PendingIntent.getBroadcast(context, id, result, flags).intentSender)
            }
        } catch (e: Throwable) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
        null
    }.getOrElse { it.message ?: it.javaClass.simpleName }

    /** [check]: tapping the note also starts the update; otherwise it only opens JARVIS. */
    fun note(title: String, text: String, check: Boolean = true) = runCatching {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, "JARVIS updates", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 11, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_UPDATE, check)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(NOTE_ID, Notification.Builder(context, CHANNEL).setSmallIcon(com.jithish.jarvis.R.drawable.ic_tile)
            .setContentTitle(title).setContentText(text).setContentIntent(open).setAutoCancel(true).build())
    }

    fun clearNote() = runCatching { context.getSystemService(NotificationManager::class.java).cancel(NOTE_ID) }

    companion object {
        const val CHANNEL = "jarvis_updates"
        const val NOTE_ID = 12
        /** Hours between automatic checks. */
        const val EVERY_HOURS = 6L
        const val TAG = "JarvisUpdate"
    }
}

/** Hears back from Android's installer. When Android wants a tap, it opens the confirm screen, keeps it for Install now, and leaves a note. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val engine = JarvisApp.engine
        val u = engine.updater
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        Log.i(Updater.TAG, "installer answered $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()}")
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else intent.getParcelableExtra(Intent.EXTRA_INTENT))
                if (confirm == null) {
                    u.state.value = u.state.value.copy(busy = false, failed = true, ready = true, stage = UpgradeStage.Failed, stoppedAt = UpgradeStage.Install, status = "Android didn't send its install screen. Tap Try again.")
                    return
                }
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val opened = engine.activityVisible && runCatching { context.startActivity(confirm) }.isSuccess
                u.needsTap(confirm, opened)
                if (!opened) u.note("A new JARVIS is ready to install", "Tap, then tap Install now and Update.")
            }
            PackageInstaller.STATUS_SUCCESS -> u.state.value = Updater.State(status = "Updated.", stage = UpgradeStage.Online)
            PackageInstaller.STATUS_FAILURE_ABORTED -> u.state.value = u.state.value.copy(busy = false, progress = -1f, confirm = null, failed = true, ready = true, stage = UpgradeStage.Failed, stoppedAt = UpgradeStage.Install,
                status = "Android's install screen was closed, so nothing changed. Tap Try again when you're ready.")
            else -> u.state.value = u.state.value.copy(busy = false, progress = -1f, confirm = null, failed = true, ready = true, stage = UpgradeStage.Failed, stoppedAt = UpgradeStage.Install,
                status = "The update didn't install: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Android stopped it"}. Tap Try again.")
        }
    }
}
