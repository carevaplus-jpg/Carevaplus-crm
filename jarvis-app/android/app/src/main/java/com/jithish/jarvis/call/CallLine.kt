package com.jithish.jarvis.call

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.util.Log
import com.jithish.jarvis.core.LineSound
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.io.File

/** A phone line that JARVIS can hear and speak on. All of its sound is 16-bit, one channel. */
interface CallLine {
    val hearsAt: Int
    /** Null when it's open, else why not. */
    suspend fun open(hear: Int, speak: Int): String?
    /** The next 20 ms from the caller, waiting for it; null when the line is gone. */
    fun next(): ShortArray?
    /** Says it and waits until the caller has heard it, or until [hush]. */
    suspend fun say(s: ShortArray, rate: Int)
    fun hush()
    fun close()
    fun quiet(on: Boolean): Boolean = false
    fun hangUp(): Boolean = false
    fun answer(): Boolean = false
}

enum class HelperState { MISSING, OFF, ASK, READY }

/** The helper app Shizuku, seen from JARVIS's side. */
object Helper {
    const val APP = "moe.shizuku.privileged.api"
    fun installed(c: Context) = runCatching { c.packageManager.getPackageInfo(APP, 0) }.isSuccess
    fun state(c: Context): HelperState = when {
        runCatching { Shizuku.pingBinder() }.getOrDefault(false) -> if (runCatching { !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)) HelperState.READY else HelperState.ASK
        installed(c) -> HelperState.OFF
        else -> HelperState.MISSING
    }
    fun ask() { runCatching { Shizuku.requestPermission(3700) }.onFailure { Log.w("JarvisCall", "couldn't ask: ${it.message}") } }
    /** Opens the helper app, or the page it's downloaded from. */
    fun open(c: Context) { val i = c.packageManager.getLaunchIntentForPackage(APP) ?: Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/RikkaApps/Shizuku/releases/tag/v13.5.4")); runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
}

/** The real line, through the helper. */
class ShellLine(private val context: Context) : CallLine {
    @Volatile private var shell: ICallShell? = null
    private var speaksAt = 16_000
    override var hearsAt = 16_000; private set
    @Volatile private var stopped = 0
    private var link: ServiceConnection? = null
    private val args by lazy { Shizuku.UserServiceArgs(ComponentName(context.packageName, CallShellService::class.java.name)).daemon(false).processNameSuffix("call").debuggable(false).version(VERSION) }

    suspend fun connect(): ICallShell? {
        shell?.takeIf { it.asBinder().pingBinder() }?.let { return it }
        if (Helper.state(context) != HelperState.READY) return null
        val got = CompletableDeferred<ICallShell?>()
        val c = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) { val s = binder?.takeIf { it.pingBinder() }?.let { ICallShell.Stub.asInterface(it) }; shell = s; got.complete(s) }
            override fun onServiceDisconnected(name: ComponentName?) { shell = null }
        }
        link = c
        return withContext(Dispatchers.Main) { runCatching { Shizuku.bindUserService(args, c) }.onFailure { Log.w(TAG, "helper: ${it.message}"); got.complete(null) }; withTimeoutOrNull(8_000) { got.await() } }.also { if (it == null) Log.w(TAG, "the helper didn't start") }
    }

    override suspend fun open(hear: Int, speak: Int): String? = withContext(Dispatchers.IO) {
        val s = connect() ?: return@withContext "the helper isn't running"
        val r = runCatching { s.open(hear, speak) }.getOrElse { "no: ${it.message}" }
        if (r.startsWith("no")) r.removePrefix("no: ") else { hearsAt = r.substringBefore(',').toInt(); speaksAt = r.substringAfter(',').toInt(); null }
    }

    override fun next(): ShortArray? { val b = runCatching { shell?.hear() }.getOrNull() ?: return null; return if (b.isEmpty()) null else ShortArray(b.size / 2) { ((b[2 * it + 1].toInt() shl 8) or (b[2 * it].toInt() and 255)).toShort() } }

    override suspend fun say(s: ShortArray, rate: Int) = withContext(Dispatchers.IO) {
        val x = LineSound.to(s, rate, speaksAt); val mine = stopped; val step = speaksAt / 10; var at = 0; val h = shell ?: return@withContext
        while (at < x.size && stopped == mine) { val n = minOf(step, x.size - at); val b = ByteArray(n * 2); for (i in 0 until n) { val v = x[at + i].toInt(); b[2 * i] = v.toByte(); b[2 * i + 1] = (v shr 8).toByte() }
            if (runCatching { h.say(b) }.getOrDefault(-1) <= 0) return@withContext; at += n }
        var waited = 0; while (stopped == mine && waited < 2_000 && runCatching { h.left() }.getOrDefault(0) > 15) { delay(20); waited += 20 }
    }

    override fun hush() { stopped++; runCatching { shell?.hush() } }
    override fun close() { stopped++; runCatching { shell?.close() }; link?.let { l -> runCatching { Shizuku.unbindUserService(args, l, true) } }; link = null; shell = null }
    override fun quiet(on: Boolean) = runCatching { shell?.quiet(on) }.getOrNull() ?: false
    override fun hangUp() = runCatching { shell?.press(6) }.getOrNull() ?: false
    override fun answer() = runCatching { shell?.press(5) }.getOrNull() ?: false
    fun facts() = runCatching { shell?.facts() }.getOrNull().orEmpty()

    companion object { private const val TAG = "JarvisCall"; private const val VERSION = 1 }
}

/**
 * For the emulator, which has no phone line with sound in it: the caller's words come from files, one after
 * each thing JARVIS says, and what JARVIS says is kept in one file.
 */
class TestLine(private val dir: File) : CallLine {
    override val hearsAt = 16_000
    private val turns = ArrayDeque<ShortArray>(); private var now = ShortArray(0); private var at = 0; private val said = ArrayList<ShortArray>(); @Volatile private var open = false; @Volatile private var stopped = 0; private var speaking = false; private var dead = false
    override suspend fun open(hear: Int, speak: Int): String? {
        // As on a phone where only the second way to speak works, and the first way to hear is dead.
        dead = File(dir, "deaf").exists() && hear == 0; if (dead) { open = true; turns.clear(); return null }
        turns.clear(); dir.listFiles().orEmpty().filter { it.name.endsWith(".wav") && it.name.startsWith("in") }.sortedBy { it.name }.forEach { f -> LineSound.fromWav(f.readBytes())?.let { (s, r) -> turns += LineSound.to(s, r, 16_000) } }
        open = true; Log.i("JarvisCall", "test line open: ${turns.size} things to hear, ways $hear and $speak"); return null
    }
    override fun next(): ShortArray? { Thread.sleep(20); if (!open) return null
        val f = ShortArray(320); if (dead) return f
        synchronized(this) { if (!speaking && at < now.size) { val n = minOf(320, now.size - at); now.copyInto(f, 0, at, at + n); at += n } }
        for (i in f.indices) f[i] = (f[i] + (Math.random() * 24 - 12).toInt()).coerceIn(-32768, 32767).toShort(); return f }
    override suspend fun say(s: ShortArray, rate: Int) { val mine = stopped; synchronized(this) { speaking = true }; val x = LineSound.to(s, rate, 16_000); said += x; said += ShortArray(4_800)
        // Three times as quick as a real line, to keep the test short.
        var ms = x.size / 48; while (ms > 0 && stopped == mine) { delay(50); ms -= 50 }
        synchronized(this) { speaking = false; if (at >= now.size) { now = ShortArray(6_400) + (turns.removeFirstOrNull() ?: ShortArray(0)); at = 0 } } }
    override fun hush() { stopped++ }
    override fun close() { if (!open) return; open = false; stopped++; runCatching { val all = ShortArray(said.sumOf { it.size }); var p = 0; for (s in said) { s.copyInto(all, p); p += s.size }; File(dir, "said.wav").writeBytes(LineSound.wav(all, 16_000)) } }
}
