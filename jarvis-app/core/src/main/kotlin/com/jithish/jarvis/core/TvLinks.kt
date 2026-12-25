package com.jithish.jarvis.core

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager

/*
 * 1.2.0: two more ways to reach a TV, for TVs (like newer Sony Google TVs) that have no Sony web
 * control. Both were written from published descriptions, not from a real TV:
 *  - Sony "Simple IP control" (pro-bravia.sony.net/remote-display-control/simple-ip-control):
 *    plain TCP on port 20060, fixed 24-byte messages, no pairing. Power, volume, mute, inputs, keys.
 *  - The Google TV / Android TV remote service ("Android TV Remote protocol v2", the one Google's
 *    phone app uses; described in the open-source androidtvremote2 project): TLS on 6467 to pair
 *    with a 6-character code shown on the TV, then TLS on 6466 for keys, power, volume and apps.
 */

// ---------------------------------------------------------------- Sony Simple IP control

object SimpleIp {
    const val PORT = 20060

    /** One 24-byte message: "*S", type, 4-letter command, 16 characters, newline. */
    fun frame(type: Char, command: String, param: String): ByteArray {
        require(command.length == 4 && param.length == 16)
        return "*S$type$command$param\n".toByteArray(Charsets.US_ASCII)
    }

    fun number(n: Long) = n.toString().padStart(16, '0')
    val ASK = "#".repeat(16)

    data class Answer(val type: Char, val command: String, val param: String) {
        val ok get() = param.all { it == '0' }
        val error get() = param.all { it == 'F' }
        val notFound get() = param.all { it == 'N' }
    }

    fun parse(line: String): Answer? {
        val l = line.trimEnd('\n', '\r')
        if (l.length != 23 || !l.startsWith("*S")) return null
        return Answer(l[2], l.substring(3, 7), l.substring(7, 23))
    }

    /** IR codes from Sony's Simple IP control page. */
    val ircc = mapOf(
        "display" to 5, "home" to 6, "options" to 7, "back" to 8, "return" to 8,
        "up" to 9, "down" to 10, "right" to 11, "left" to 12, "ok" to 13, "select" to 13, "enter" to 13, "confirm" to 13,
        "red" to 14, "green" to 15, "yellow" to 16, "blue" to 17,
        "1" to 18, "2" to 19, "3" to 20, "4" to 21, "5" to 22, "6" to 23, "7" to 24, "8" to 25, "9" to 26, "0" to 27,
        "volume_up" to 30, "louder" to 30, "volume_down" to 31, "quieter" to 31, "mute_toggle" to 32,
        "channel_up" to 33, "channel_down" to 34, "subtitles" to 35, "captions" to 35,
        "forward" to 77, "fast_forward" to 77, "play" to 78, "rewind" to 79,
        "previous" to 80, "stop" to 81, "next" to 82, "skip" to 82, "pause" to 84,
        "input" to 101, "source" to 101, "sleep" to 104, "picture_mode" to 110, "action_menu" to 129, "menu" to 129, "help" to 130,
    )
}

/** A TV reached with Sony's Simple IP control. [address] is "host" or "host:port". */
class SimpleIpTv(private val address: String, private val timeoutMs: Int = 3000) : TvEyes {
    override suspend fun looksOn(): Boolean? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { power() }
    override suspend fun level(): Int? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { volume() }
    override suspend fun card(): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { mac() }

    private val host = address.substringBefore(":").trim()
    private val port = address.substringAfter(":", "").toIntOrNull() ?: SimpleIp.PORT

    /** Sends one message and waits for the TV's answer to the same command (notices in between are skipped). */
    fun ask(type: Char, command: String, param: String): SimpleIp.Answer = Socket().use { s ->
        s.connect(InetSocketAddress(host, port), timeoutMs)
        s.soTimeout = timeoutMs
        s.getOutputStream().apply { write(SimpleIp.frame(type, command, param)); flush() }
        val input = s.getInputStream()
        repeat(8) {
            val line = readLine(input) ?: throw java.io.IOException("the TV closed the connection")
            val a = SimpleIp.parse(line) ?: return@repeat
            if (a.type == 'A' && a.command == command) return a
        }
        throw java.io.IOException("the TV didn't answer $command")
    }

    private fun readLine(input: InputStream): String? {
        val b = ByteArrayOutputStream()
        while (true) {
            val c = input.read()
            if (c < 0) return if (b.size() > 0) b.toString(Charsets.US_ASCII.name()) else null
            if (c == '\n'.code) return b.toString(Charsets.US_ASCII.name())
            b.write(c); if (b.size() > 64) return b.toString(Charsets.US_ASCII.name())
        }
    }

    /** True when the TV answers a power question: Simple IP control is on and reachable. */
    fun probe(): Boolean = runCatching { ask('E', "POWR", SimpleIp.ASK).type == 'A' }.getOrDefault(false)

    /** The TV's power right now; null when it doesn't answer. */
    fun power(): Boolean? = runCatching { ask('E', "POWR", SimpleIp.ASK).param.let { if (it.all { c -> c == 'F' }) null else it.endsWith("1") } }.getOrNull()

    fun volume(): Int? = runCatching { ask('E', "VOLU", SimpleIp.ASK).param.toIntOrNull() }.getOrNull()

    /** The TV's network card number, kept so the TV can be woken when it's fully asleep. */
    fun mac(): String? = listOf("eth0", "wlan0").firstNotNullOfOrNull { card ->
        runCatching { ask('E', "MADR", card.padEnd(16, '#')).param.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }.takeIf { it.length == 12 && !it.all { c -> c == 'F' || c == 'f' } && it.any { c -> c != '0' } } }.getOrNull()
    }

    private fun control(command: String, param: String, said: String): TvDone {
        val a = ask('C', command, param)
        return when {
            a.error -> TvDone.Refused("The TV refused that.")
            a.notFound -> TvDone.Refused("The TV doesn't have that input.")
            else -> TvDone.Ok(said)
        }
    }

    private fun key(code: Int, said: String) = control("IRCC", SimpleIp.number(code.toLong()), said)

    suspend fun run(action: String, value: String = ""): String = act(action, value).say

    override suspend fun act(action: String, value: String): TvDone = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val a = action.trim().lowercase().replace(' ', '_')
        val v = value.trim().lowercase()
        runCatching {
            when (a) {
                "on", "power_on", "turn_on" -> control("POWR", SimpleIp.number(1), "Turning the TV on.")
                "off", "power_off", "turn_off", "standby" -> control("POWR", SimpleIp.number(0), "Turning the TV off.")
                "power", "toggle_power" -> control("TPOW", SimpleIp.ASK, "Done.")
                "mute" -> control("AMUT", SimpleIp.number(1), "TV muted.")
                "unmute" -> control("AMUT", SimpleIp.number(0), "TV sound back on.")
                "screen_off" -> control("PMUT", SimpleIp.number(1), "TV screen dark, sound still on.")
                "screen_on" -> control("PMUT", SimpleIp.number(0), "TV screen back on.")
                "volume" -> {
                    val now = volume()?.toLong()
                    val target = when {
                        v == "up" || v == "louder" -> (now ?: return@runCatching key(30, "TV volume up.")) + 3
                        v == "down" || v == "quieter" -> (now ?: return@runCatching key(31, "TV volume down.")) - 3
                        v.matches(Regex("""[+-]\d{1,3}""")) -> (now ?: 0) + v.toLong()
                        v.matches(Regex("""\d{1,3}""")) -> v.toLong()
                        else -> return@runCatching TvDone.Refused("What volume should the TV be?")
                    }.coerceIn(0, 100)
                    val r = control("VOLU", SimpleIp.number(target), "TV volume $target.")
                    // Sound through a soundbar can refuse a set level but still take the button.
                    if (r is TvDone.Refused && now != null && target != now) { val up = target > now; repeat(kotlin.math.abs(target - now).coerceAtMost(12).toInt()) { key(if (up) 30 else 31, "") }; TvDone.Ok("TV volume ${if (up) "up" else "down"}.") } else r
                }
                "input", "source", "hdmi" -> {
                    val n = Regex("""\d""").find(v)?.value?.toInt()
                    if (n == null && a != "hdmi") key(101, "Switching the TV's input.")
                    else control("INPT", "0000000100000" + (n ?: 1).toString().padStart(3, '0'), "Switching to HDMI ${n ?: 1}.")
                }
                "channel" -> {
                    val d = v.filter { it.isDigit() }.ifEmpty { return@runCatching TvDone.Refused("Which channel?") }
                    d.forEach { c -> key(SimpleIp.ircc.getValue("$c"), ""); Thread.sleep(150) }
                    key(13, "TV channel $d.")
                }
                "status" -> {
                    val on = ask('E', "POWR", SimpleIp.ASK).param.endsWith("1")
                    TvDone.Ok(if (!on) "The TV is off." else "The TV is on" + (volume()?.let { ", volume $it." } ?: "."))
                }
                "open_app", "app", "find", "type" -> TvDone.Cant("Opening apps needs the Google TV link. Say \"set up my TV\" and read me the code on the TV.")
                else -> {
                    val code = SimpleIp.ircc[a] ?: SimpleIp.ircc[v] ?: return@runCatching TvDone.Cant("I can't do \"$action\" on the TV yet.")
                    key(code, if (a == "home") "Going to the TV's home screen." else "Done on the TV.")
                }
            }
        }.getOrElse { e -> TvDone.NoAnswer(TvTalk.problem(host, e)) }
    }
}

/** What came of one order to the TV. */
sealed class TvDone {
    abstract val say: String
    data class Ok(override val say: String) : TvDone()
    /** The TV heard and said no. */
    data class Refused(override val say: String) : TvDone()
    /** This way in can't do that; another one might. */
    data class Cant(override val say: String) : TvDone()
    /** Nothing came back. */
    data class NoAnswer(override val say: String) : TvDone()
    /** The TV no longer knows JARVIS, or something else is answering at its address. */
    data class NotPaired(override val say: String) : TvDone()
}

object TvTalk {
    fun problem(host: String, e: Throwable): String = when (e) {
        is java.net.ConnectException -> "The TV at $host refused the connection. The setting may be off on the TV."
        is java.net.SocketTimeoutException, is java.net.NoRouteToHostException -> "I couldn't reach the TV at $host. Is it on, and is the phone on the same Wi-Fi?"
        else -> "The TV didn't answer properly (${e.message?.take(80)})."
    }
}

// ---------------------------------------------------------------- a tiny protobuf

/** Just enough protobuf for the Google TV remote: varints and length-delimited fields. */
class Pb {
    private val out = ByteArrayOutputStream()
    fun int(field: Int, v: Long) = apply { tag(field, 0); varint(out, v) }
    fun bool(field: Int, v: Boolean) = int(field, if (v) 1 else 0)
    fun bytes(field: Int, v: ByteArray) = apply { tag(field, 2); varint(out, v.size.toLong()); out.write(v) }
    fun str(field: Int, v: String) = bytes(field, v.toByteArray())
    fun msg(field: Int, m: Pb) = bytes(field, m.build())
    fun build(): ByteArray = out.toByteArray()
    private fun tag(field: Int, wire: Int) = varint(out, (field.toLong() shl 3) or wire.toLong())

    companion object {
        fun varint(o: OutputStream, value: Long) {
            var v = value
            while (true) {
                if (v and 0x7F.inv().toLong() == 0L) { o.write(v.toInt()); return }
                o.write(((v and 0x7F) or 0x80).toInt()); v = v ushr 7
            }
        }

        fun readVarint(i: InputStream): Long? {
            var shift = 0; var r = 0L
            while (shift < 64) {
                val b = i.read(); if (b < 0) return null
                r = r or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return r
                shift += 7
            }
            throw java.io.IOException("bad varint")
        }

        /** Parses a message into field number → values (Long for numbers, ByteArray for the rest). */
        fun parse(data: ByteArray): Map<Int, List<Any>> {
            val m = mutableMapOf<Int, MutableList<Any>>()
            val i = data.inputStream()
            while (true) {
                val key = readVarint(i) ?: break
                val field = (key ushr 3).toInt()
                when ((key and 7).toInt()) {
                    0 -> m.getOrPut(field) { mutableListOf() } += readVarint(i)!!
                    2 -> { val n = readVarint(i)!!.toInt(); val b = ByteArray(n); var got = 0; while (got < n) { val r = i.read(b, got, n - got); if (r < 0) throw java.io.IOException("short field"); got += r }; m.getOrPut(field) { mutableListOf() } += b }
                    5 -> { i.skip(4) }
                    1 -> { i.skip(8) }
                    else -> throw java.io.IOException("unknown wire type")
                }
            }
            return m
        }

        fun send(o: OutputStream, msg: ByteArray) { val b = ByteArrayOutputStream(); varint(b, msg.size.toLong()); b.write(msg); o.write(b.toByteArray()); o.flush() }

        fun receive(i: InputStream): ByteArray? {
            val n = readVarint(i)?.toInt() ?: return null
            if (n < 0 || n > 1_000_000) throw java.io.IOException("message too big")
            val b = ByteArray(n); var got = 0
            while (got < n) { val r = i.read(b, got, n - got); if (r < 0) return null; got += r }
            return b
        }
    }
}

private fun Map<Int, List<Any>>.num(f: Int): Long? = this[f]?.firstOrNull() as? Long
private fun Map<Int, List<Any>>.sub(f: Int): Map<Int, List<Any>>? = (this[f]?.firstOrNull() as? ByteArray)?.let(Pb::parse)
private fun Map<Int, List<Any>>.text(f: Int): String? = (this[f]?.firstOrNull() as? ByteArray)?.decodeToString()

// ---------------------------------------------------------------- our own certificate

/** JARVIS's own key and self-signed certificate for the Google TV link, kept in settings as base64. */
class TvIdentity(val key: PrivateKey, val cert: X509Certificate) {
    fun save(): String = Base64.getEncoder().encodeToString(key.encoded) + "." + Base64.getEncoder().encodeToString(cert.encoded)

    fun sslContext(trust: X509TrustManager): SSLContext {
        return SSLContext.getInstance("TLS").apply { init(arrayOf(Mine()), arrayOf(trust), SecureRandom()) }
    }

    /**
     * 3.5.0: always shows JARVIS's certificate. The usual key manager shows it only when the TV names
     * its issuer, and a TV that already knows another phone names just that one: then nothing was
     * shown, and the TV turned JARVIS away.
     */
    private inner class Mine : X509ExtendedKeyManager() {
        override fun getClientAliases(type: String?, issuers: Array<out Principal>?) = arrayOf("jarvis")
        override fun getServerAliases(type: String?, issuers: Array<out Principal>?) = arrayOf("jarvis")
        override fun chooseClientAlias(types: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = "jarvis"
        override fun chooseEngineClientAlias(types: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) = "jarvis"
        override fun chooseServerAlias(type: String?, issuers: Array<out Principal>?, socket: Socket?) = "jarvis".takeIf { type == null || "RSA" in type }
        override fun chooseEngineServerAlias(type: String?, issuers: Array<out Principal>?, engine: SSLEngine?) = "jarvis".takeIf { type == null || "RSA" in type }
        override fun getCertificateChain(alias: String?): Array<X509Certificate> = arrayOf(cert)
        override fun getPrivateKey(alias: String?): PrivateKey = key
    }

    /** Says what newer TVs look for in a phone's certificate. Ones made before 3.5.0 don't. */
    val full: Boolean get() = cert.basicConstraints >= 0

    companion object {
        fun load(saved: String): TvIdentity? = runCatching {
            val (k, c) = saved.split(".")
            val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(k)))
            val cert = CertificateFactory.getInstance("X.509").generateCertificate(Base64.getDecoder().decode(c).inputStream()) as X509Certificate
            TvIdentity(key, cert)
        }.getOrNull()

        /** A new RSA 2048 key with a self-signed certificate, built by hand (no extra libraries). */
        fun create(name: String = "JARVIS-%04X".format(SecureRandom().nextInt(0x10000))): TvIdentity {
            val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val alg = der(0x30, der(0x06, byteArrayOf(0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x0B)) + der(0x05, ByteArray(0)))
            val cn = der(0x30, der(0x31, der(0x30, der(0x06, byteArrayOf(0x55, 0x04, 0x03)) + der(0x0C, name.toByteArray()))))
            val fmt = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            val from = fmt.format(Date(System.currentTimeMillis() - 86_400_000L))
            val validity = der(0x30, der(0x17, from.toByteArray()) + der(0x17, "491231235959Z".toByteArray()))
            val serial = BigInteger(63, SecureRandom()).add(BigInteger.ONE).toByteArray()
            val tbs = der(0x30, der(0xA0, der(0x02, byteArrayOf(2))) + der(0x02, serial) + alg + cn + validity + cn + kp.public.encoded + extensions(name))
            val sig = Signature.getInstance("SHA256withRSA").apply { initSign(kp.private); update(tbs) }.sign()
            val certDer = der(0x30, tbs + alg + der(0x03, byteArrayOf(0) + sig))
            val cert = CertificateFactory.getInstance("X.509").generateCertificate(certDer.inputStream()) as X509Certificate
            return TvIdentity(kp.private, cert)
        }

        /** "This is its own authority" and the name once more, as Google's own remote apps write them. */
        private fun extensions(name: String): ByteArray {
            fun oid(last: Int) = der(0x06, byteArrayOf(0x55, 0x1D, last.toByte()))
            val authority = der(0x30, oid(19) + der(0x04, der(0x30, der(0x01, byteArrayOf(-1)) + der(0x02, byteArrayOf(0)))))
            val names = der(0x30, oid(17) + der(0x04, der(0x30, der(0x82, name.toByteArray()))))
            return der(0xA3, der(0x30, authority + names))
        }

        private fun der(tag: Int, body: ByteArray): ByteArray {
            val len = body.size
            val head = when {
                len < 0x80 -> byteArrayOf(len.toByte())
                len < 0x100 -> byteArrayOf(0x81.toByte(), len.toByte())
                len < 0x10000 -> byteArrayOf(0x82.toByte(), (len shr 8).toByte(), len.toByte())
                else -> byteArrayOf(0x83.toByte(), (len shr 16).toByte(), (len shr 8).toByte(), len.toByte())
            }
            return byteArrayOf(tag.toByte()) + head + body
        }
    }
}

/** Accepts the TV's own self-signed certificate; with [pin] set, only that exact certificate. */
class TvTrust(private val pin: String? = null) : X509TrustManager {
    var seen: X509Certificate? = null
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String?) {
        val c = chain.first(); seen = c
        if (pin != null && fingerprint(c) != pin) throw java.security.cert.CertificateException("the TV's identity changed")
    }
    override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()

    companion object {
        fun fingerprint(c: X509Certificate): String = MessageDigest.getInstance("SHA-256").digest(c.encoded).joinToString("") { "%02x".format(it) }
    }
}

// ---------------------------------------------------------------- Google TV remote: pairing

object GoogleTv {
    const val PAIR_PORT = 6467
    const val REMOTE_PORT = 6466
    /** Ping, keys, power, volume and app links. */
    const val FEATURES = 1L + 2 + 32 + 64 + 512
    /** Typing on the TV and seeing which app is open. Only asked for when needed: while it's on, some TVs hide their own keyboard. */
    const val IME = 4L
    /** 3.5.0: speaking to the TV's own assistant, as a remote with a microphone does. */
    const val VOICE = 8L
    /** The TV takes sound in pieces of exactly this size: 16-bit, one channel, 8000 a second. */
    const val PIECE = 20 * 1024
    const val SOUND = 16_000
    private const val OK = 200L

    fun outer(build: Pb.() -> Unit): ByteArray = Pb().int(1, 2).int(2, OK).apply(build).build()

    private fun unsigned(n: BigInteger): ByteArray = n.toByteArray().let { if (it.size > 1 && it[0] == 0.toByte()) it.copyOfRange(1, it.size) else it }

    /** The secret the TV expects: SHA-256 of both public keys and the code after its first two characters. */
    fun secret(client: RSAPublicKey, server: RSAPublicKey, code: String): ByteArray {
        val h = MessageDigest.getInstance("SHA-256")
        h.update(unsigned(client.modulus)); h.update(unsigned(client.publicExponent))
        h.update(unsigned(server.modulus)); h.update(unsigned(server.publicExponent))
        h.update(hex(code.substring(2)))
        return h.digest()
    }

    fun hex(s: String): ByteArray = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    /** A code read out or typed: "4 F 2 B 9 C", "four eff two bee nine see" or "4f2b9c" into "4F2B9C". */
    fun codeFrom(text: String): String? {
        val words = mapOf(
            "zero" to "0", "oh" to "0", "one" to "1", "two" to "2", "to" to "2", "too" to "2", "three" to "3", "four" to "4", "for" to "4",
            "five" to "5", "six" to "6", "seven" to "7", "eight" to "8", "nine" to "9",
            "a" to "A", "ay" to "A", "eh" to "A", "b" to "B", "bee" to "B", "be" to "B", "c" to "C", "see" to "C", "sea" to "C", "si" to "C",
            "d" to "D", "dee" to "D", "e" to "E", "ee" to "E", "f" to "F", "ef" to "F", "eff" to "F",
        )
        val parts = text.lowercase().replace(Regex("""^(the )?code( is)?\s*"""), "").split(Regex("""[^a-z0-9]+""")).filter { it.isNotBlank() }
        val joined = parts.joinToString("") { w -> words[w] ?: if (w.all { it.isDigit() || it in 'a'..'f' }) w.uppercase() else "?" }
        return joined.takeIf { it.length == 6 && it.all { c -> c.isDigit() || c in 'A'..'F' } }
    }

    sealed class Pairing {
        data object ShowsCode : Pairing()
        /** Paired: keep [serverPin], the TV certificate's fingerprint. */
        data class Paired(val serverPin: String) : Pairing()
        data class Failed(val reason: String) : Pairing()
    }
}

/**
 * One pairing with a Google TV. [start] makes the TV show a 6-character code and keeps the
 * connection open; [finish] sends the code's secret. The code must arrive within a few minutes.
 */
class GoogleTvPairing(private val host: String, private val id: TvIdentity, private val port: Int = GoogleTv.PAIR_PORT, private val clientName: String = "JARVIS") {
    private var socket: SSLSocket? = null
    private val trust = TvTrust()

    private fun next(): Map<Int, List<Any>> {
        val raw = Pb.receive(socket!!.inputStream) ?: throw java.io.IOException("the TV closed the pairing")
        val m = Pb.parse(raw)
        val status = m.num(2) ?: 200
        if (status != 200L) throw java.io.IOException(if (status == 402L) "the TV didn't accept that code" else "the TV answered $status")
        return m
    }

    fun start(): GoogleTv.Pairing = runCatching {
        close()
        val s = id.sslContext(trust).socketFactory.createSocket() as SSLSocket
        s.connect(InetSocketAddress(host, port), 4000)
        s.soTimeout = 15_000
        s.startHandshake()
        socket = s
        val out = s.outputStream
        Pb.send(out, GoogleTv.outer { msg(10, Pb().str(1, "atvremote").str(2, clientName)) })
        if (next()[11] == null) throw java.io.IOException("the TV didn't start pairing")
        Pb.send(out, GoogleTv.outer { msg(20, Pb().msg(1, Pb().int(1, 3).int(2, 6)).int(3, 1)) })
        if (next()[20] == null) throw java.io.IOException("the TV sent no pairing options")
        Pb.send(out, GoogleTv.outer { msg(30, Pb().msg(1, Pb().int(1, 3).int(2, 6)).int(2, 1)) })
        if (next()[31] == null) throw java.io.IOException("the TV didn't show a code")
        s.soTimeout = 15_000
        GoogleTv.Pairing.ShowsCode
    }.getOrElse { e -> close(); GoogleTv.Pairing.Failed(reason(e)) }

    fun finish(code: String): GoogleTv.Pairing = runCatching {
        val s = socket ?: return GoogleTv.Pairing.Failed("the pairing timed out. Say \"set up my TV\" again")
        val c = code.uppercase()
        if (c.length != 6 || !c.all { it.isDigit() || it in 'A'..'F' }) return GoogleTv.Pairing.Failed("the code should be 6 letters and numbers, A to F and 0 to 9")
        val server = (s.session.peerCertificates.first() as X509Certificate)
        val secret = GoogleTv.secret(id.cert.publicKey as RSAPublicKey, server.publicKey as RSAPublicKey, c)
        if ((secret[0].toInt() and 0xFF) != c.substring(0, 2).toInt(16)) return GoogleTv.Pairing.Failed("that code doesn't match what the TV shows. Check it and say it again")
        Pb.send(s.outputStream, GoogleTv.outer { msg(40, Pb().bytes(1, secret)) })
        if (next()[41] == null) throw java.io.IOException("the TV didn't confirm the pairing")
        close()
        GoogleTv.Pairing.Paired(TvTrust.fingerprint(server))
    }.getOrElse { e -> close(); GoogleTv.Pairing.Failed(reason(e)) }

    val waiting get() = socket != null

    fun close() { runCatching { socket?.close() }; socket = null }

    private fun reason(e: Throwable) = when (e) {
        is java.net.ConnectException -> "the TV's Google TV remote service didn't answer at $host"
        is java.net.SocketTimeoutException -> "the TV took too long to answer"
        else -> e.message ?: "the pairing failed"
    }
}

// ---------------------------------------------------------------- Google TV remote: commands

/**
 * The Google TV remote link. 3.0.0: the line stays open for a few minutes after a command, so the
 * next one acts at once, and a dropped line is opened again without a word.
 */
class GoogleTvRemote(private val host: String, private val id: TvIdentity, private val serverPin: String?, private val port: Int = GoogleTv.REMOTE_PORT, private val typing: Boolean = false, private val idleMs: Long = if (typing) 2 * 60_000L else 4 * 60_000L) : TvStage {
    data class Info(val vendor: String, val model: String)
    enum class State { Ready, NotPaired, Stranger, NoAnswer }

    @Volatile var info: Info? = null; private set
    /** Level and highest level, once the TV has said. */
    @Volatile var volume: Pair<Int, Int>? = null; private set
    @Volatile var muted: Boolean? = null; private set
    @Volatile var isOn: Boolean? = null; private set
    /** The app in front on the TV (only when [typing] is on). */
    @Volatile var app: String? = null; private set
    /** Whether the TV's assistant can be spoken to over this line; null until the TV has said. */
    @Volatile var hears: Boolean? = null; private set
    @Volatile private var voice: java.util.concurrent.CompletableFuture<Long>? = null
    @Volatile private var voiceOver = false
    val alive: Boolean get() = line?.let { it.open && System.currentTimeMillis() - it.lastHeard < 16_000 } == true
    @Volatile private var ime = 0L
    @Volatile private var field = 0L

    private inner class Line(val s: SSLSocket) {
        @Volatile var open = true
        @Volatile var lastHeard = System.currentTimeMillis()
        @Volatile var greeted = false
        val ready = java.util.concurrent.CountDownLatch(1)
        fun send(m: ByteArray) = synchronized(this) { Pb.send(s.outputStream, m) }
        fun close() { open = false; ready.countDown(); runCatching { s.close() } }
        fun listen() = Thread {
            var supported = GoogleTv.FEATURES or GoogleTv.IME or GoogleTv.VOICE
            fun mine() = (GoogleTv.FEATURES or if (typing) GoogleTv.IME or GoogleTv.VOICE else 0L) and supported
            runCatching {
                while (open) {
                    val m = Pb.parse(Pb.receive(s.inputStream) ?: break); lastHeard = System.currentTimeMillis()
                    m.sub(1)?.let { cfg ->
                        greeted = true; cfg.num(1)?.let { if (it != 0L) supported = it }; hears = supported and GoogleTv.VOICE != 0L
                        cfg.sub(2)?.let { d -> info = Info(d.text(2).orEmpty(), d.text(1).orEmpty()) }
                        send(Pb().msg(1, Pb().int(1, mine()).msg(2, Pb().int(3, 1).str(4, "1").str(5, "atvremote").str(6, "1.0.0"))).build())
                    }
                    m.sub(2)?.let { send(Pb().msg(2, Pb().int(1, mine())).build()) }
                    m.sub(8)?.let { p -> send(Pb().msg(9, Pb().int(1, p.num(1) ?: 0)).build()); if (System.currentTimeMillis() - lastUsed > idleMs) open = false }
                    m.sub(20)?.let { k -> k.sub(1)?.let { a -> a.text(12)?.let { app = it }; a.num(1)?.let { ime = it } }; k.sub(2)?.num(1)?.let { field = it } }
                    m.sub(22)?.sub(2)?.num(1)?.let { field = it }
                    m.sub(30)?.let { v -> val id = v.num(1) ?: 0L; val w = voice; if (w != null && !w.isDone) w.complete(id) else voiceOver = true }
                    m.sub(32)?.let { voiceOver = true }
                    m.sub(40)?.let { st -> isOn = (st.num(1) ?: 0L) != 0L; ready.countDown() }
                    m.sub(50)?.let { v -> val max = (v.num(6) ?: 0).toInt(); if (max > 0) volume = (v.num(7) ?: 0).toInt() to max; muted = (v.num(8) ?: 0L) != 0L }
                }
            }
            close()
        }.apply { isDaemon = true; start() }
    }

    private var line: Line? = null
    @Volatile private var lastUsed = 0L

    /** The open line, or a new one. The TV pings every few seconds, so a quiet line is a dead one. */
    private fun line(): Line = synchronized(this) {
        line?.takeIf { it.open && System.currentTimeMillis() - it.lastHeard < 16_000 }?.let { return it }
        line?.close()
        val s = id.sslContext(TvTrust(serverPin)).socketFactory.createSocket() as SSLSocket
        try { s.connect(InetSocketAddress(host, port), 3500); s.soTimeout = 20_000; s.tcpNoDelay = true; s.startHandshake() }
        catch (e: Exception) { runCatching { s.close() }; throw e }
        val l = Line(s); l.listen()
        l.ready.await(6, java.util.concurrent.TimeUnit.SECONDS)
        if (l.open && l.ready.count == 0L) { Thread.sleep(350); line = l; return l } // Some TVs drop what comes in the first moment.
        val told = l.greeted; l.close()
        // Hung up before a word: the TV has forgotten this phone.
        throw if (!told) NotPairedException() else java.io.IOException("the TV didn't get ready")
    }

    private class NotPairedException : java.io.IOException("the TV doesn't know this phone any more")

    private fun isStranger(e: Throwable?) = generateSequence(e) { it.cause }.any { it.message?.contains("identity changed") == true }

    private fun <T> session(work: (send: (ByteArray) -> Unit) -> T): T {
        lastUsed = System.currentTimeMillis()
        return try { val l = line(); work { l.send(it) } }
        catch (e: java.io.IOException) {
            if (e is NotPairedException || e is javax.net.ssl.SSLException || e is java.net.ConnectException || e is java.net.SocketTimeoutException || e is java.net.NoRouteToHostException) throw e
            // The line dropped under us: once more on a fresh one.
            synchronized(this) { line?.close(); line = null }
            val l = line(); work { l.send(it) }
        }
    }

    fun close() { synchronized(this) { line?.close(); line = null } }

    /** Whether the TV lets JARVIS in right now. */
    fun state(): State = runCatching { session { }; State.Ready }.getOrElse { stateOf(it) }

    private fun stateOf(e: Throwable): State = when {
        isStranger(e) -> State.Stranger
        e is NotPairedException || e is javax.net.ssl.SSLException -> State.NotPaired
        else -> State.NoAnswer
    }

    private fun keyMsg(code: Int) = Pb().msg(10, Pb().int(1, code.toLong()).int(2, 3)).build()

    fun press(code: Int, times: Int = 1) = session { send -> repeat(times) { send(keyMsg(code)); Thread.sleep(if (times > 1) 110 else 30) } }

    fun openLink(link: String) = session { send -> send(Pb().msg(90, Pb().str(1, link)).build()) }

    // ---------- 3.5.0: what playing something by name needs ----------

    override fun front(): String? = app
    override fun hearsVoice(): Boolean = typing && hears == true
    override suspend fun reach(): TvDone = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { session { }; TvDone.Ok("") as TvDone }.getOrElse { said(it) } }
    override suspend fun open(link: String): TvDone = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { openLink(link); TvDone.Ok("") as TvDone }.getOrElse { said(it) } }

    /** Presses the assistant's button and gives it [sound] (16-bit, one channel, 8000 a second), as if it were said into a remote. */
    override suspend fun speak(sound: ByteArray): TvDone = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            session { }
            if (!hearsVoice()) return@runCatching TvDone.Cant("This TV doesn't let me speak to its assistant.")
            val wait = java.util.concurrent.CompletableFuture<Long>(); voice = wait; voiceOver = false
            press(84)
            val id = runCatching { wait.get(3, java.util.concurrent.TimeUnit.SECONDS) }.getOrNull() ?: return@runCatching TvDone.Cant("The TV's assistant didn't start listening.")
            session { send -> send(Pb().msg(30, Pb().int(1, id)).build()) }
            // A little quiet at the end tells the assistant that the sentence is over.
            val all = sound + ByteArray(GoogleTv.SOUND)
            var at = 0
            while (at < all.size && !voiceOver) {
                val piece = all.copyOfRange(at, minOf(at + GoogleTv.PIECE, all.size)).copyOf(GoogleTv.PIECE); at += GoogleTv.PIECE
                session { send -> send(Pb().msg(31, Pb().int(1, id).bytes(2, piece)).build()) }
                // At the pace of speech, less a little, so the TV never waits for more.
                Thread.sleep(GoogleTv.PIECE * 1000L / GoogleTv.SOUND / 2)
            }
            session { send -> send(Pb().msg(32, Pb().int(1, id)).build()) }
            TvDone.Ok("") as TvDone
        }.getOrElse { said(it) }.also { voice = null }
    }

    /** What went wrong, for the owner. */
    private fun said(e: Throwable): TvDone = when (stateOf(e)) {
        State.Stranger -> TvDone.NotPaired("The TV's identity changed, so I stopped. Say \"set up my TV\" to pair again.")
        State.NotPaired -> TvDone.NotPaired("The TV has forgotten this phone, so it needs pairing again. Say \"set up my TV\" and read me the code on its screen.")
        else -> TvDone.NoAnswer(TvTalk.problem(host, e))
    }

    /** Types into the box that's open on the TV. Needs [typing]. */
    fun typeText(text: String) = session { send ->
        var waited = 0; while (field == 0L && waited < 1500) { Thread.sleep(100); waited += 100 }
        val n = text.length.toLong()
        send(Pb().msg(21, Pb().int(1, ime).int(2, field).msg(3, Pb().int(1, 1).msg(2, Pb().int(1, n).int(2, n).str(3, text)))).build())
    }

    suspend fun run(action: String, value: String = ""): String = act(action, value).say

    override suspend fun act(action: String, value: String): TvDone = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val a = action.trim().lowercase().replace(' ', '_')
        val v = value.trim().lowercase()
        runCatching {
            when (a) {
                "on", "power_on", "turn_on", "off", "power_off", "turn_off", "standby", "power" -> {
                    // The remote only has a power button, so look at whether the TV is on before pressing it.
                    val wantOn = when { a == "power" -> null; a.contains("off") || a == "standby" -> false; else -> true }
                    session { send ->
                        if (wantOn != null && isOn == wantOn) TvDone.Ok(if (wantOn) "The TV is already on." else "The TV is already off.")
                        else { send(keyMsg(26)); TvDone.Ok(if (wantOn == false) "Turning the TV off." else "Turning the TV on.") }
                    }
                }
                // The mute button flips, so it's pressed only when it has to.
                "mute", "unmute" -> session { send -> if (muted != (a == "mute")) send(keyMsg(164)); TvDone.Ok(if (a == "mute") "TV muted." else "TV sound back on.") }
                "volume" -> when {
                    v == "up" || v == "louder" -> { press(24, 3); TvDone.Ok("TV volume up.") }
                    v == "down" || v == "quieter" -> { press(25, 3); TvDone.Ok("TV volume down.") }
                    v.matches(Regex("""[+-]\d{1,2}""")) -> { val n = v.toInt(); press(if (n > 0) 24 else 25, kotlin.math.abs(n)); TvDone.Ok("TV volume ${if (n > 0) "up" else "down"} by ${kotlin.math.abs(n)}.") }
                    v.matches(Regex("""\d{1,3}""")) -> session { send ->
                        val now = volume
                        if (now == null) TvDone.Cant("I can't read the TV's volume, so say louder or quieter.") else {
                            val target = v.toInt().coerceIn(0, now.second); val diff = target - now.first
                            repeat(kotlin.math.abs(diff).coerceAtMost(60)) { send(keyMsg(if (diff > 0) 24 else 25)); Thread.sleep(110) }
                            TvDone.Ok("TV volume $target.")
                        }
                    }
                    else -> TvDone.Refused("What volume should the TV be?")
                }
                "open_app", "app" -> { val links = GoogleTvApps.linksFor(v.ifBlank { a }); if (links.isEmpty()) TvDone.Cant("I don't know how to open \"$value\" on the TV yet.") else { openLink(links[0]); TvDone.Ok("Opening ${value.ifBlank { "it" }} on the TV.") } }
                "find" -> { val (what, where) = value.split("|").let { it[0].trim() to it.getOrElse(1) { "" }.trim().lowercase() }
                    val link = GoogleTvApps.searchLink(what, where) ?: return@runCatching TvDone.Cant("I can't search in $where on the TV yet.")
                    openLink(link); TvDone.Ok("Looking for $what in ${GoogleTvApps.niceName(where.ifBlank { "youtube" })} on the TV.") }
                "netflix", "youtube", "prime", "hotstar", "spotify" -> { openLink(GoogleTvApps.linkFor(a)!!); TvDone.Ok("Opening ${a.replaceFirstChar { it.uppercase() }} on the TV.") }
                "type" -> if (!typing) TvDone.Cant("I can't type on this TV.") else { typeText(value); Thread.sleep(300); TvDone.Ok("Typed it on the TV.") }
                "channel" -> { val d = v.filter { it.isDigit() }.ifEmpty { return@runCatching TvDone.Refused("Which channel?") }
                    session { send -> d.forEach { c -> send(keyMsg(GoogleTvApps.keys.getValue("$c"))); Thread.sleep(180) }; send(keyMsg(23)) }; TvDone.Ok("TV channel $d.") }
                "input" -> if (v.isBlank()) { press(178); TvDone.Ok("Switching the TV's input.") } else { press(242 + ((Regex("""\d""").find(v)?.value?.toInt() ?: 1) - 1).coerceIn(0, 3)); TvDone.Ok("Switching to HDMI ${Regex("""\d""").find(v)?.value ?: 1}.") }
                "status" -> session { _ -> TvDone.Ok(when { isOn == false -> "The TV is off."; else -> "The TV is on" + (volume?.let { (l, _) -> ", volume $l." } ?: ".") }) }
                else -> {
                    val code = GoogleTvApps.keys[a] ?: GoogleTvApps.keys[v] ?: return@runCatching TvDone.Cant("I can't do \"$action\" on the TV yet.")
                    press(code); TvDone.Ok(if (a == "home") "Going to the TV's home screen." else "Done on the TV.")
                }
            }
        }.getOrElse { said(it) }
    }
}

object GoogleTvApps {
    /** Android key codes the remote protocol uses. */
    val keys = mapOf(
        "home" to 3, "back" to 4, "return" to 4, "up" to 19, "down" to 20, "left" to 21, "right" to 22,
        "ok" to 23, "select" to 23, "enter" to 23, "confirm" to 23, "volume_up" to 24, "louder" to 24, "volume_down" to 25, "quieter" to 25,
        "menu" to 82, "search" to 84, "play" to 126, "pause" to 127, "play_pause" to 85, "stop" to 86, "next" to 87, "skip" to 87,
        "previous" to 88, "rewind" to 89, "forward" to 90, "fast_forward" to 90, "channel_up" to 166, "channel_down" to 167,
        "settings" to 176, "options" to 176, "input" to 178, "source" to 178, "subtitles" to 175, "wake" to 224, "sleep" to 223,
        "0" to 7, "1" to 8, "2" to 9, "3" to 10, "4" to 11, "5" to 12, "6" to 13, "7" to 14, "8" to 15, "9" to 16,
    )

    /** What people call an app, the web link that opens it, and its package on Google TV. */
    private data class App(val names: List<String>, val link: String?, val pkg: String, val nice: String)
    private val apps = listOf(
        App(listOf("youtube music"), null, "com.google.android.youtube.tvmusic", "YouTube Music"), App(listOf("youtube kids"), null, "com.google.android.youtube.tvkids", "YouTube Kids"),
        App(listOf("youtube"), "https://www.youtube.com", "com.google.android.youtube.tv", "YouTube"), App(listOf("netflix"), "https://www.netflix.com/title", "com.netflix.ninja", "Netflix"),
        App(listOf("prime video", "prime", "amazon"), "https://app.primevideo.com", "com.amazon.amazonvideo.livingroom", "Prime Video"), App(listOf("hotstar", "disney"), "https://www.hotstar.com", "in.startv.hotstar", "JioHotstar"),
        App(listOf("spotify"), "spotify://", "com.spotify.tv.android", "Spotify"), App(listOf("sonyliv", "sony liv"), "https://www.sonyliv.com", "com.sonyliv", "SonyLIV"), App(listOf("zee5", "zee 5"), "https://www.zee5.com", "com.graymatrix.did", "ZEE5"),
        App(listOf("sun nxt", "sunnxt"), "https://www.sunnxt.com", "com.suntv.sunnxt", "Sun NXT"), App(listOf("jiocinema", "jio cinema"), "https://www.jiocinema.com", "com.jio.media.stb.ondemand", "JioCinema"),
        App(listOf("apple tv"), "https://tv.apple.com", "com.apple.atve.androidtv.appletv", "Apple TV"), App(listOf("plex"), "plex://", "com.plexapp.android", "Plex"), App(listOf("kodi"), null, "org.xbmc.kodi", "Kodi"), App(listOf("vlc"), null, "org.videolan.vlc", "VLC"),
        App(listOf("twitch"), "twitch://home", "tv.twitch.android.app", "Twitch"), App(listOf("play store"), null, "com.android.vending", "Play Store"),
    )

    private fun find(name: String) = name.lowercase().trim().let { n -> apps.firstOrNull { a -> a.names.any { it in n } } }

    /** Ways to open an app on Google TV, the likeliest first; an app's package name also works. */
    fun linksFor(name: String): List<String> {
        val n = name.lowercase().trim()
        find(n)?.let { return listOfNotNull(it.link, "market://launch?id=${it.pkg}") }
        return if (n.matches(Regex("""[a-z][a-z0-9_]*(\.[a-z0-9_]+)+"""))) listOf("market://launch?id=$n") else emptyList()
    }

    fun linkFor(name: String): String? = linksFor(name).firstOrNull()
    fun packageOf(name: String): String? = find(name)?.pkg
    fun niceName(name: String): String = find(name)?.nice ?: name

    /** What people call the app with this package. */
    fun nameOf(pkg: String): String? = apps.firstOrNull { it.pkg == pkg }?.nice

    fun searchLink(what: String, where: String): String? {
        val q = java.net.URLEncoder.encode(what, "UTF-8")
        return when { where.isBlank() || "youtube" in where -> "https://www.youtube.com/results?search_query=$q"; "netflix" in where -> "https://www.netflix.com/search?q=$q"
            "prime" in where || "amazon" in where -> "https://app.primevideo.com/search?phrase=$q"; "hotstar" in where || "disney" in where -> "https://www.hotstar.com/in/search?q=$q"; "spotify" in where -> "spotify:search:$q"; else -> null }
    }
}

// ---------------------------------------------------------------- which box is the TV

object TvIdentify {
    data class About(val maker: String, val model: String, val name: String) {
        val label get() = listOf(name, listOf(maker, model).filter { it.isNotBlank() }.joinToString(" ")).filter { it.isNotBlank() }.distinct().joinToString(", ").ifBlank { "Unknown device" }
        val isTv get() = Regex("""sony|bravia|tv|television""", RegexOption.IGNORE_CASE).containsMatchIn("$maker $model $name")
        val isSony get() = Regex("""sony|bravia""", RegexOption.IGNORE_CASE).containsMatchIn("$maker $model $name")
    }

    /** Reads the maker, model and name from a UPnP device description (the SSDP LOCATION page). */
    fun describe(xml: String): About {
        fun tag(t: String) = Regex("<$t>([^<]*)</$t>", RegexOption.IGNORE_CASE).find(xml)?.groupValues?.get(1)?.trim().orEmpty()
            .replace("&amp;", "&").replace("&apos;", "'").replace("&quot;", "\"")
        return About(tag("manufacturer"), tag("modelName"), tag("friendlyName"))
    }
}
