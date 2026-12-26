package com.jithish.jarvis.tv

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import com.jithish.jarvis.core.TvLinkProblem
import com.jithish.jarvis.core.TvLock
import com.jithish.jarvis.core.TvMeeting
import com.jithish.jarvis.core.TvMsg
import com.jithish.jarvis.core.TvShake
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.concurrent.thread

/** What the TV keeps: its own name for itself and the key of each phone it was paired with, locked with the TV's own key store. */
class WallKeys(context: Context) {
    private val prefs = context.getSharedPreferences("wall", Context.MODE_PRIVATE)
    val id: String = prefs.getString("id", null) ?: ("tv" + Base64.encodeToString(TvLock.bytes(9), Base64.NO_WRAP or Base64.URL_SAFE)).also { prefs.edit().putString("id", it).apply() }
    val phone: String get() = prefs.getString("name", "").orEmpty()
    val paired: Boolean get() = prefs.all.keys.any { it.startsWith("k_") }
    private fun lock(): SecretKey = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.let { s -> (s.getKey("wall", null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(KeyGenParameterSpec.Builder("wall", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()) }.generateKey() }
    fun key(phone: String): ByteArray? = runCatching { val b = Base64.decode(prefs.getString("k_$phone", null) ?: return null, Base64.NO_WRAP); Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, lock(), GCMParameterSpec(128, b, 0, 12)); doFinal(b, 12, b.size - 12) } }.getOrNull()
    /** One phone at a time: pairing another lets the first one go. */
    fun keep(phone: String, name: String, key: ByteArray) { val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, lock()) }; val b = c.iv + c.doFinal(key)
        prefs.edit().apply { prefs.all.keys.filter { it.startsWith("k_") }.forEach { remove(it) } }.putString("k_$phone", Base64.encodeToString(b, Base64.NO_WRAP)).putString("name", name.take(40)).apply() }
}

/** Waits for the phone on the home Wi-Fi, and keeps the line to it while this screen is open. */
class WallLink(private val context: Context, private val keys: WallKeys, private val on: (TvMsg) -> Unit, private val state: (linked: Boolean, code: String, problem: String) -> Unit) {
    @Volatile private var server: ServerSocket? = null; @Volatile private var meeting: TvMeeting? = null; @Volatile private var socket: Socket? = null
    @Volatile private var code = ""; private var wrong = 0; private var nsd: NsdManager.RegistrationListener? = null
    private val name: String get() = Settings.Global.getString(context.contentResolver, "device_name")?.takeIf { it.isNotBlank() } ?: Build.MODEL

    fun start() {
        if (server != null) return
        val s = runCatching { ServerSocket(PORT) }.getOrElse { ServerSocket(0) }; server = s; if (!keys.paired) fresh() else tell("")
        announce(s.localPort); Log.i(TAG, "waiting on ${s.localPort}, ${if (keys.paired) "paired" else "not paired"}")
        thread(name = "wall-door") { while (!s.isClosed) { val c = try { s.accept() } catch (e: java.io.IOException) { break }; thread(name = "wall-line") { serve(c) } } }
    }

    private fun tell(problem: String) = state(meeting != null, if (code.isEmpty()) "" else TvLock.shown(code), problem)
    /** A new code on the screen, for the first phone or another one. */
    fun fresh() { code = TvLock.newCode(); wrong = 0; Log.i(TAG, "a code is showing"); tell("") }
    fun pairing() = code.isNotEmpty()
    fun noPairing() { if (keys.paired) { code = ""; tell("") } }

    private fun serve(c: Socket) {
        try {
            c.tcpNoDelay = true; c.soTimeout = 12_000
            val m = TvShake.tv(c.getInputStream(), c.getOutputStream(), keys.id, name, { code.ifEmpty { null } }) { keys.key(it) }
            m.keep?.let { keys.keep(m.id, m.name, it) }; code = ""
            // The newest line counts: the phone may have come back on another one.
            val before = synchronized(this) { val s = socket; socket = c; meeting = m; s }; runCatching { before?.close() }; tell(""); Log.i(TAG, "joined to the phone${if (m.keep != null) ", newly paired" else ""}")
            // The phone says something at least every fifteen seconds.
            c.soTimeout = 40_000
            while (true) { val x = m.pipe.next(); if (x.kind == "bye") break; if (x.kind == "ping") m.pipe.send(TvMsg("ping")) else on(x) }
        } catch (e: TvLinkProblem) { Log.i(TAG, "turned away: ${e.kind}")
            if (e.kind == "code" && code.isNotEmpty()) { wrong++; if (wrong >= 3) { fresh(); tell("That was the wrong code three times, so here's a new one.") } else tell("That wasn't the code. Try once more.") }
        } catch (e: Exception) { Log.i(TAG, "line ended: ${e.javaClass.simpleName}") }
        finally { runCatching { c.close() }; if (synchronized(this) { (socket === c).also { if (it) { socket = null; meeting = null } } }) tell("") }
    }

    fun send(m: TvMsg) { val x = meeting ?: return; thread { runCatching { x.pipe.send(m) }.onFailure { runCatching { socket?.close() } } } }
    val linked get() = meeting != null

    private fun announce(port: Int) = runCatching {
        val i = NsdServiceInfo().apply { serviceName = "JARVIS on ${name.take(30)}"; serviceType = TvShake.SERVICE; setPort(port); setAttribute("id", keys.id) }
        val l = object : NsdManager.RegistrationListener { override fun onRegistrationFailed(s: NsdServiceInfo?, e: Int) { Log.w(TAG, "not announced: $e") }; override fun onUnregistrationFailed(s: NsdServiceInfo?, e: Int) {}; override fun onServiceRegistered(s: NsdServiceInfo?) { Log.i(TAG, "announced") }; override fun onServiceUnregistered(s: NsdServiceInfo?) {} }
        nsd = l; context.getSystemService(NsdManager::class.java).registerService(i, NsdManager.PROTOCOL_DNS_SD, l)
    }

    fun stop() {
        nsd?.let { l -> runCatching { context.getSystemService(NsdManager::class.java).unregisterService(l) } }; nsd = null
        val m = meeting; val c = socket; meeting = null; thread { runCatching { m?.pipe?.send(TvMsg("bye")) }; runCatching { c?.close() } }; runCatching { server?.close() }; server = null
    }
    companion object { const val TAG = "JarvisWall"; const val PORT = 47370 }
}
