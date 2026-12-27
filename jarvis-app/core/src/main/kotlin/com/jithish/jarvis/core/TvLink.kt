package com.jithish.jarvis.core

import kotlinx.serialization.Serializable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/*
 * 3.7.0: the command centre on the TV. A small JARVIS app on the TV shows what the phone sends it and
 * passes on what is said into the TV's remote. The two find each other on the home Wi-Fi, are paired once
 * with a code that the TV shows, and everything between them is locked. The TV keeps nothing but its key.
 */

// ---------- what's on the screen ----------

@Serializable data class BoardPart(val id: Int, val title: String, val state: String, val brain: String = "", val from: Long = 0, val to: Long = 0, val note: String = "")
@Serializable data class BoardJob(val id: Long, val title: String, val stage: String, val parts: List<BoardPart> = emptyList(), val line: String = "", val wakeAt: Long = 0, val end: Long = 0)
@Serializable data class BoardLane(val label: String, val busy: Int = 0, val rests: Long = 0)
@Serializable data class BoardCount(val name: String, val value: String)
/** A tile of counts: the front desk, or a business. */
@Serializable data class BoardTile(val id: String, val title: String, val line: String = "", val counts: List<BoardCount> = emptyList(), val live: Boolean = false)
@Serializable data class BoardNext(val time: String, val what: String)

/** Everything the TV shows, as it is at [at] by the phone's clock. */
@Serializable
data class TvBoard(
    val at: Long, val who: String = "", /** "calm", "listening", "thinking" or "speaking". */ val mood: String = "calm", val heard: String = "", val reply: String = "", val status: String = "",
    val jobs: List<BoardJob> = emptyList(), val lanes: List<BoardLane> = emptyList(), val tiles: List<BoardTile> = emptyList(), val next: List<BoardNext> = emptyList(), /** Something the owner has to answer on the phone. */ val asks: String = "",
) {
    companion object {
        /** A job as the TV gets it: how it goes, and not what came of it. With [names] off, not even what it is about. */
        fun job(m: Mission, n: Int, names: Boolean) = BoardJob(m.id, if (names) m.title.take(90) else "Job $n", m.stage.name, m.steps.take(16).mapIndexed { i, s -> BoardPart(s.id, if (names) s.title.take(70) else "Part ${i + 1}", s.state.name, s.brain.take(30), s.from, s.to) }, wakeAt = m.wakeAt, end = m.end)
        fun mission(j: BoardJob) = Mission(j.id, j.title, j.parts.map { p -> MissionStep(p.title, runCatching { StepState.valueOf(p.state) }.getOrDefault(StepState.Waiting), p.note, p.id, brain = p.brain, from = p.from, to = p.to) }, runCatching { MissionStage.valueOf(j.stage) }.getOrDefault(MissionStage.Working), wakeAt = j.wakeAt, end = j.end)
        fun lane(l: BoardLane) = LaneView(l.label, l.busy, l.rests, "", 0)
    }
}

/**
 * One message. From the phone: "board", "say" (speak [text]), "hush", "again" (open the remote's microphone once
 * more), "bye"; 4.0.0: "mouth" (how the character's mouth moves, from [n] thousandths of a second on), "sound" (JARVIS's
 * own voice, [n] samples a second). From the TV: "ask" (something said into the remote), "stop". Either way: "ping", "person".
 */
@Serializable data class TvMsg(val kind: String, val text: String = "", val board: TvBoard? = null, val person: com.jithish.jarvis.persona.TvPerson? = null, val data: String = "", val n: Long = 0)

// ---------- the lock ----------

class TvLinkProblem(val kind: String, message: String) : IOException(message)

object TvLock {
    private val random = SecureRandom()
    /** No letters or digits that look alike on a TV across the room. */
    private const val LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    const val LENGTH = 8
    fun newCode(): String = String(CharArray(LENGTH) { LETTERS[random.nextInt(LETTERS.length)] })
    fun shown(code: String) = code.chunked(4).joinToString(" ")
    fun tidy(typed: String) = typed.uppercase().filter { it in LETTERS }.take(LENGTH)
    fun bytes(n: Int) = ByteArray(n).also { random.nextBytes(it) }
    fun b64(b: ByteArray): String = Base64.getEncoder().encodeToString(b)
    fun unb64(s: String): ByteArray = Base64.getDecoder().decode(s)
    fun mac(key: ByteArray, vararg parts: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); parts.forEach { update(it) }; doFinal() }
    fun same(a: ByteArray, b: ByteArray) = MessageDigest.isEqual(a, b)
    /** Slow on purpose, so that a code can't be guessed from what passed over the Wi-Fi. */
    fun fromCode(code: String, salt: ByteArray): ByteArray = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(code.toCharArray(), salt, 60_000, 256)).encoded
    fun pair() = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }.generateKeyPair()

    private val curve: ECParameterSpec by lazy { AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }.getParameterSpec(ECParameterSpec::class.java) }
    fun public(b: ByteArray): PublicKey {
        val k = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(b)) as ECPublicKey
        // Only a real point on the agreed curve; anything else could give the key away.
        val p = (curve.curve.field as java.security.spec.ECFieldFp).p; val x = k.w.affineX; val y = k.w.affineY
        if (k.params.curve != curve.curve || x.signum() < 0 || y.signum() < 0 || x >= p || y >= p || y.modPow(BigInteger.TWO, p) != (x.modPow(BigInteger.valueOf(3), p) + curve.curve.a * x + curve.curve.b).mod(p)) throw TvLinkProblem("bad", "Not a key.")
        return k
    }
    fun shared(mine: java.security.PrivateKey, theirs: PublicKey): ByteArray = KeyAgreement.getInstance("ECDH").run { init(mine); doPhase(theirs, true); generateSecret() }
}

/** The locked line between the two. Each side numbers what it sends, so nothing can be left out, changed or played again. */
class TvPipe internal constructor(private val ins: DataInputStream, private val out: DataOutputStream, sends: ByteArray, reads: ByteArray) {
    private val a = SecretKeySpec(sends.copyOf(16), "AES"); private val b = SecretKeySpec(reads.copyOf(16), "AES"); private var sent = 0L; private var got = 0L
    private fun nonce(n: Long) = ByteArray(12) { i -> if (i < 4) 0 else (n shr (8 * (11 - i))).toByte() }

    @Synchronized fun send(m: TvMsg) { val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, a, GCMParameterSpec(128, nonce(sent++))); val x = c.doFinal(JarvisJson.encodeToString(TvMsg.serializer(), m).toByteArray()); out.writeInt(x.size); out.write(x); out.flush() }
    /** Waits for the next one; throws when the line is gone or somebody meddled with it. */
    fun next(): TvMsg { val n = ins.readInt(); if (n !in 17..MOST) throw TvLinkProblem("bad", "Not from the other JARVIS."); val x = ByteArray(n); ins.readFully(x)
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, b, GCMParameterSpec(128, nonce(got++)))
        val t = try { c.doFinal(x) } catch (e: java.security.GeneralSecurityException) { throw TvLinkProblem("bad", "Not from the other JARVIS.") }
        return JarvisJson.decodeFromString(TvMsg.serializer(), String(t)) }
    companion object { private const val MOST = 512 * 1024 }
}

@Serializable private data class HelloPhone(val v: Int = 1, val id: String, val name: String, val pub: String, /** First time: with the code from the TV. */ val pair: Boolean)
@Serializable private data class HelloTv(val v: Int = 1, val id: String, val name: String, val pub: String, val salt: String, /** "", or why not: "unknown", "busy". */ val no: String = "")
@Serializable private data class LinkProof(val mac: String = "", val no: String = "")

/** The other side, once both have shown that they know the code or the key from last time. [keep] is that key after pairing. */
class TvMeeting(val pipe: TvPipe, val id: String, val name: String, val keep: ByteArray?)

object TvShake {
    const val SERVICE = "_jarvistv._tcp"
    private fun DataOutputStream.put(s: String) { val b = s.toByteArray(); writeShort(b.size); write(b); flush() }
    private fun DataInputStream.take(): String { val n = readUnsignedShort(); if (n > 4096) throw TvLinkProblem("bad", "Not a JARVIS."); val b = ByteArray(n); readFully(b); return String(b) }
    private fun <T> read(s: String, k: kotlinx.serialization.KSerializer<T>): T = runCatching { JarvisJson.decodeFromString(k, s) }.getOrElse { throw TvLinkProblem("bad", "Not a JARVIS.") }
    private fun master(secret: ByteArray, dh: ByteArray, a: String, b: String) = TvLock.mac(secret, dh, MessageDigest.getInstance("SHA-256").digest(a.toByteArray()), MessageDigest.getInstance("SHA-256").digest(b.toByteArray()))
    private fun key(m: ByteArray, w: String) = TvLock.mac(m, w.toByteArray())

    /** The phone's side. [known] gives the key kept for a TV; [code] is what the owner typed, the first time. */
    fun phone(i: InputStream, o: OutputStream, id: String, name: String, code: String?, known: (String) -> ByteArray?): TvMeeting {
        val ins = DataInputStream(i.buffered()); val out = DataOutputStream(o.buffered()); val mine = TvLock.pair()
        val h = JarvisJson.encodeToString(HelloPhone.serializer(), HelloPhone(1, id, name.take(40), TvLock.b64(mine.public.encoded), code != null)); out.put(h)
        val t = ins.take(); val tv = read(t, HelloTv.serializer()); if (tv.no.isNotEmpty()) throw TvLinkProblem(tv.no, if (tv.no == "unknown") "The TV doesn't know this phone any more. Pair them once more." else "The TV isn't ready to pair. Open JARVIS on the TV.")
        val secret = if (code != null) TvLock.fromCode(TvLock.tidy(code), TvLock.unb64(tv.salt)) else known(tv.id) ?: throw TvLinkProblem("unknown", "I don't know this TV yet.")
        val m = master(secret, TvLock.shared(mine.private, TvLock.public(TvLock.unb64(tv.pub))), h, t)
        out.put(JarvisJson.encodeToString(LinkProof.serializer(), LinkProof(TvLock.b64(key(m, "phone")))))
        val p = read(ins.take(), LinkProof.serializer()); if (p.no.isNotEmpty()) throw TvLinkProblem("code", if (code != null) "That isn't the code on the TV." else "The TV didn't accept this phone. Pair them once more.")
        if (!TvLock.same(TvLock.unb64(p.mac), key(m, "tv"))) throw TvLinkProblem("bad", "That TV isn't yours.")
        return TvMeeting(TvPipe(ins, out, key(m, "to tv"), key(m, "to phone")), tv.id, tv.name, if (code != null) key(m, "keep") else null)
    }

    /** The TV's side. [code] is the one on its screen, or null when it isn't pairing. */
    fun tv(i: InputStream, o: OutputStream, id: String, name: String, code: () -> String?, known: (String) -> ByteArray?): TvMeeting {
        val ins = DataInputStream(i.buffered()); val out = DataOutputStream(o.buffered()); val mine = TvLock.pair(); val salt = TvLock.bytes(16)
        val h = ins.take(); val ph = read(h, HelloPhone.serializer()); val c = if (ph.pair) code() else null; val k = if (ph.pair) null else known(ph.id)
        val no = if (ph.pair && c == null) "busy" else if (!ph.pair && k == null) "unknown" else ""
        val t = JarvisJson.encodeToString(HelloTv.serializer(), HelloTv(1, id, name.take(40), TvLock.b64(mine.public.encoded), TvLock.b64(salt), no)); out.put(t); if (no.isNotEmpty()) throw TvLinkProblem(no, no)
        val secret = if (c != null) TvLock.fromCode(c, salt) else k!!; val m = master(secret, TvLock.shared(mine.private, TvLock.public(TvLock.unb64(ph.pub))), h, t)
        val p = read(ins.take(), LinkProof.serializer())
        if (!TvLock.same(runCatching { TvLock.unb64(p.mac) }.getOrDefault(ByteArray(0)), key(m, "phone"))) { out.put(JarvisJson.encodeToString(LinkProof.serializer(), LinkProof(no = "code"))); throw TvLinkProblem("code", "wrong code") }
        out.put(JarvisJson.encodeToString(LinkProof.serializer(), LinkProof(TvLock.b64(key(m, "tv")))))
        return TvMeeting(TvPipe(ins, out, key(m, "to phone"), key(m, "to tv")), ph.id, ph.name, if (c != null) key(m, "keep") else null)
    }
}

/** "Put JARVIS on the TV", "show the command centre on the TV", and taking it away. */
object TvWallTalk {
    private val show = Regex("""^(?:hey |ok )?(?:jarvis[, ]*)?(?:please )?(?:put|show|open|bring|throw)(?: up)? (?:yourself|jarvis|the command cent(?:re|er)|command cent(?:re|er)|your ?self|the dashboard|everything) (?:up )?on (?:the |my )?(?:tv|television|big screen)[ .!]*$|^(?:டிவில|டிவியில) (?:வா|காட்டு|ஜார்விஸ் காட்டு)[ .!]*$""", RegexOption.IGNORE_CASE)
    private val hide = Regex("""^(?:hey |ok )?(?:jarvis[, ]*)?(?:please )?(?:(?:take|get) (?:yourself|jarvis|the command cent(?:re|er)|the dashboard) off (?:the |my )?(?:tv|television|big screen)|(?:leave|get off) (?:the |my )?(?:tv|television|big screen)|(?:close|hide) (?:the )?(?:command cent(?:re|er)|dashboard) on (?:the |my )?tv)[ .!]*$""", RegexOption.IGNORE_CASE)
    fun parse(t: String): Boolean? = if (show.matches(t.trim())) true else if (hide.matches(t.trim())) false else null
}
