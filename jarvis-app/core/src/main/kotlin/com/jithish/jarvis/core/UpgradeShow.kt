package com.jithish.jarvis.core

import kotlin.math.roundToInt

/** 1.3.0: where an update is, from looking for it to JARVIS coming back as the new version. */
enum class UpgradeStage { Idle, Scan, Download, Verify, Install, Tap, Online, Current, Failed }

/**
 * Everything the upgrade chamber draws. Numbers here are always real (bytes, speed, the file's own
 * fingerprint), except in a [preview], which says so on screen.
 */
data class UpgradeView(
    val stage: UpgradeStage = UpgradeStage.Idle,
    /** 0 to 1 within the stage. */
    val progress: Float = 0f,
    val from: String = "",
    val to: String = "",
    val got: Long = 0,
    val total: Long = 0,
    val bytesPerSec: Long = 0,
    val fingerprint: String = "",
    val status: String = "",
    val notes: String = "",
    /** The stage that stopped, when [stage] is Failed. */
    val stoppedAt: UpgradeStage? = null,
    val preview: Boolean = false,
)

/** The logic behind the upgrade chamber, kept away from Android so it can be tested on any computer. */
object UpgradeShow {
    /** The steps on the rail, in order. */
    val rail = listOf(UpgradeStage.Scan, UpgradeStage.Download, UpgradeStage.Verify, UpgradeStage.Install, UpgradeStage.Online)

    /** How far along the rail a stage is, as an index into [rail]; -1 before anything starts. */
    fun step(stage: UpgradeStage, stoppedAt: UpgradeStage? = null): Int = when (stage) {
        UpgradeStage.Idle -> -1
        UpgradeStage.Scan, UpgradeStage.Current -> 0
        UpgradeStage.Download -> 1
        UpgradeStage.Verify -> 2
        UpgradeStage.Install, UpgradeStage.Tap -> 3
        UpgradeStage.Online -> 4
        UpgradeStage.Failed -> if (stoppedAt == null || stoppedAt == UpgradeStage.Failed) 0 else step(stoppedAt)
    }

    fun title(stage: UpgradeStage): String = when (stage) {
        UpgradeStage.Idle -> "Standing by"
        UpgradeStage.Scan -> "Scanning"
        UpgradeStage.Download -> "Receiving"
        UpgradeStage.Verify -> "Verifying"
        UpgradeStage.Install -> "Installing"
        UpgradeStage.Tap -> "Ready"
        UpgradeStage.Online -> "Online"
        UpgradeStage.Current -> "Up to date"
        UpgradeStage.Failed -> "Stopped"
    }

    fun megabytes(bytes: Long): String {
        val tenths = (bytes / 100_000.0).roundToInt()
        return "${tenths / 10}.${tenths % 10}"
    }

    /** "3.4 MB/s", or blank until there's a real speed to show. */
    fun speed(bytesPerSec: Long): String = when {
        bytesPerSec <= 0 -> ""
        bytesPerSec < 1_000_000 -> "${bytesPerSec / 1000} KB/s"
        else -> "${megabytes(bytesPerSec)} MB/s"
    }

    /** "12 s left", from the bytes still to come and the current speed; blank when it can't be known. */
    fun left(got: Long, total: Long, bytesPerSec: Long): String {
        if (bytesPerSec <= 0 || total <= 0 || got >= total) return ""
        val s = ((total - got) / bytesPerSec).toInt() + 1
        return when { s < 60 -> "$s s left"; s < 3600 -> "${s / 60} min left"; else -> "over an hour left" }
    }

    /**
     * True on the first opening of a newer JARVIS. [lastSeen] is the version code that ran before, or
     * null for versions before 1.3.0, which didn't write it down; then the phone's own install times
     * tell an update from a first install.
     */
    fun justUpgraded(lastSeen: Int?, installed: Int, firstInstall: Long, lastUpdate: Long): Boolean =
        if (lastSeen != null) installed > lastSeen else lastUpdate > firstInstall

    enum class Voice { Update, Preview }

    private val update = Regex("""^(?:please\s+)?(?:(?:update|upgrade)\s+(?:yourself|jarvis|your\s*self|the\s+app)|(?:check|look)\s+for\s+(?:an?\s+|new\s+|any\s+)?(?:updates?|upgrades?|new\s+version)|(?:is\s+there|do\s+you\s+have)\s+(?:an?\s+|any\s+)?(?:new\s+)?(?:updates?|upgrades?|version))$""", RegexOption.IGNORE_CASE)
    private val preview = Regex("""^(?:please\s+)?(?:show|preview|play)\s+(?:me\s+)?(?:the\s+|your\s+)?(?:upgrade|update)\s*(?:screen|chamber|animation|show)?$""", RegexOption.IGNORE_CASE)
    private val name = Regex("""^(?:hey\s+)?jarvis[,\s]+""", RegexOption.IGNORE_CASE)

    fun voice(input: String): Voice? {
        val t = input.trim().trimEnd('.', '!', '?').replace(name, "").trim()
        return when { update.matches(t) -> Voice.Update; preview.matches(t) -> Voice.Preview; else -> null }
    }

    // ---------- the preview ----------

    private const val SCAN = 2_600L
    private const val DOWNLOAD = 6_800L
    private const val VERIFY = 2_800L
    private const val INSTALL = 2_600L
    const val PREVIEW_MS = SCAN + DOWNLOAD + VERIFY + INSTALL

    /** A made-up update [ms] after the preview began, ending on Online. Nothing is downloaded or installed. */
    fun preview(ms: Long, version: String, bytes: Long = 80_000_000): UpgradeView {
        val base = UpgradeView(from = version, to = version, total = bytes, preview = true,
            fingerprint = "3f9ac1d27be04458a6e1907cd35b82ff61c4de0977ab3e1284f05d6bc92a7e40")
        var t = ms.coerceAtLeast(0)
        if (t < SCAN) return base.copy(stage = UpgradeStage.Scan, progress = t / SCAN.toFloat(), status = "Looking for a newer me")
        t -= SCAN
        if (t < DOWNLOAD) {
            // Eases in and out, like a real connection picking up speed.
            val x = t / DOWNLOAD.toFloat(); val p = x * x * (3 - 2 * x)
            return base.copy(stage = UpgradeStage.Download, progress = p, got = (bytes * p).toLong(), bytesPerSec = (bytes * 6 * x * (1 - x) / (DOWNLOAD / 1000f)).toLong(), status = "Bringing the new version in")
        }
        t -= DOWNLOAD
        if (t < VERIFY) return base.copy(stage = UpgradeStage.Verify, progress = t / VERIFY.toFloat(), got = bytes, status = "Matching the file's fingerprint")
        t -= VERIFY
        if (t < INSTALL) return base.copy(stage = UpgradeStage.Install, progress = t / INSTALL.toFloat(), got = bytes, status = "Handing it to Android")
        return base.copy(stage = UpgradeStage.Online, progress = 1f, got = bytes, status = "")
    }
}

/** What the new version tells the owner as it wakes. Change these with every version. */
object WhatsNew {
    val lines = listOf(
        "I do what you say. One quick yes only for paying and deleting for good",
        "A new TV remote inside me, with a one-tap test that says what's wrong",
        "Your apps, connected: calendar, Gemini, Canva, Figma and more",
        "I get to know you, and you can see and change all of it",
    )
}

/** A steady reading of download speed: the average over about the last two seconds. */
class SpeedMeter(private val windowMs: Long = 2_000) {
    private val marks = ArrayDeque<Pair<Long, Long>>()

    /** Tells the meter that [bytes] had arrived by [nowMs]; returns bytes per second, or 0 until it knows. */
    fun mark(nowMs: Long, bytes: Long): Long {
        marks.addLast(nowMs to bytes)
        while (marks.size > 2 && nowMs - marks.first().first > windowMs) marks.removeFirst()
        val (t0, b0) = marks.first()
        val dt = nowMs - t0
        return if (dt < 300) 0 else (bytes - b0) * 1000 / dt
    }
}
