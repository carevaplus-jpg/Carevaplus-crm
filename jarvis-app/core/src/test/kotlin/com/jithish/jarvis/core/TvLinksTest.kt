package com.jithish.jarvis.core

import kotlinx.coroutines.runBlocking
import java.net.ServerSocket
import java.security.interfaces.RSAPublicKey
import java.security.cert.X509Certificate
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertIs

class TvLinksTest {
    /** A stand-in Sony TV speaking Simple IP control. */
    private class FakeSimpleIp {
        val server = ServerSocket(0)
        val got = java.util.concurrent.CopyOnWriteArrayList<String>()
        var volume = 20L
        init {
            thread(isDaemon = true) {
                while (true) {
                    val c = runCatching { server.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) {
                        c.use {
                            val buf = ByteArray(24); var n = 0
                            while (n < 24) { val r = c.getInputStream().read(buf, n, 24 - n); if (r < 0) return@thread; n += r }
                            val line = String(buf, Charsets.US_ASCII).trimEnd('\n'); got += line
                            val a = SimpleIp.parse(line)!!
                            val out = c.getOutputStream()
                            out.write(SimpleIp.frame('N', "AMUT", SimpleIp.number(0))) // a notice first, to be skipped
                            val reply = when {
                                a.type == 'E' && a.command == "POWR" -> SimpleIp.number(1)
                                a.type == 'E' && a.command == "VOLU" -> SimpleIp.number(volume)
                                a.command == "VOLU" -> { volume = a.param.toLong(); SimpleIp.number(0) }
                                a.command == "INPT" && a.param.endsWith("009") -> "N".repeat(16)
                                else -> SimpleIp.number(0)
                            }
                            out.write(SimpleIp.frame('A', a.command, reply)); out.flush()
                        }
                    }
                }
            }
        }
        val address get() = "127.0.0.1:${server.localPort}"
    }

    @Test fun simpleIpControlsTheTv() = runBlocking {
        val tv = FakeSimpleIp()
        val link = SimpleIpTv(tv.address)
        assertTrue(link.probe())
        assertEquals("TV volume 23.", link.run("volume", "up"))
        assertEquals(23, tv.volume)
        assertEquals("TV volume 10.", link.run("volume", "10"))
        assertEquals("Going to the TV's home screen.", link.run("home"))
        assertTrue(tv.got.contains("*SCIRCC0000000000000006"))
        assertEquals("Turning the TV off.", link.run("off"))
        assertTrue(tv.got.contains("*SCPOWR0000000000000000"))
        assertEquals("Switching to HDMI 2.", link.run("input", "hdmi 2"))
        assertTrue(tv.got.contains("*SCINPT0000000100000002"))
        assertEquals("The TV doesn't have that input.", link.run("input", "hdmi 9"))
        assertTrue(link.run("open_app", "YouTube").contains("Google TV link"))
        assertTrue(!SimpleIpTv("127.0.0.1:1").probe())
    }

    @Test fun ourCertificateIsValidAndKept() {
        val id = TvIdentity.create()
        id.cert.verify(id.cert.publicKey)
        id.cert.checkValidity()
        val again = TvIdentity.load(id.save())!!
        assertEquals(id.cert, again.cert)
        assertEquals((id.cert.publicKey as RSAPublicKey).modulus.bitLength(), 2048)
    }

    @Test fun codesReadOutOrTyped() {
        assertEquals("4F2B9C", GoogleTv.codeFrom("4f2b9c"))
        assertEquals("4F2B9C", GoogleTv.codeFrom("four eff two bee nine see"))
        assertEquals("A10E3D", GoogleTv.codeFrom("the code is A 1 0 E 3 D"))
        assertEquals(null, GoogleTv.codeFrom("turn on the TV"))
        assertEquals(null, GoogleTv.codeFrom("12345"))
    }

    @Test fun deviceDescriptionsSayWhichBoxIsTheTv() {
        val tv = TvIdentify.describe("<root><device><friendlyName>BRAVIA KD-55X75L</friendlyName><manufacturer>Sony Corporation</manufacturer><modelName>KD-55X75L</modelName></device></root>")
        assertTrue(tv.isSony); assertTrue(tv.isTv)
        assertEquals("BRAVIA KD-55X75L, Sony Corporation KD-55X75L", tv.label)
        val box = TvIdentify.describe("<root><device><friendlyName>Living room</friendlyName><manufacturer>Linux</manufacturer><modelName>Set-top</modelName></device></root>")
        assertTrue(!box.isSony)
    }

    /** A stand-in Google TV: pairing on one port, the remote on another. */
    private class FakeGoogleTv {
        val me = TvIdentity.create("BRAVIA")
        private val trustAll = TvTrust()
        private val ctx = me.sslContext(trustAll)
        val pairServer = (ctx.serverSocketFactory.createServerSocket(0) as SSLServerSocket).apply { needClientAuth = true }
        val remoteServer = (ctx.serverSocketFactory.createServerSocket(0) as SSLServerSocket).apply { needClientAuth = true }
        @Volatile var code: String? = null
        val keys = java.util.concurrent.CopyOnWriteArrayList<Long>()
        val links = java.util.concurrent.CopyOnWriteArrayList<String>()
        @Volatile var clientSaidHello = false
        @Volatile var hangUpAfterOne = false
        @Volatile var lines = 0
        val typed = java.util.concurrent.CopyOnWriteArrayList<String>()

        init {
            thread(isDaemon = true) {
                while (true) {
                    val s = runCatching { pairServer.accept() as SSLSocket }.getOrNull() ?: break
                    thread(isDaemon = true) { runCatching { pair(s) } }
                }
            }
            thread(isDaemon = true) {
                while (true) {
                    val s = runCatching { remoteServer.accept() as SSLSocket }.getOrNull() ?: break
                    thread(isDaemon = true) { runCatching { remote(s) } }
                }
            }
        }

        private fun pair(s: SSLSocket) = s.use {
            s.startHandshake()
            val i = s.inputStream; val o = s.outputStream
            val req = Pb.parse(Pb.receive(i)!!)
            val pr = Pb.parse(req[10]!!.first() as ByteArray)
            check(String(pr[1]!!.first() as ByteArray) == "atvremote")
            Pb.send(o, GoogleTv.outer { msg(11, Pb().str(1, "BRAVIA")) })
            check(Pb.parse(Pb.receive(i)!!)[20] != null)
            Pb.send(o, GoogleTv.outer { msg(20, Pb().msg(1, Pb().int(1, 3).int(2, 6)).int(3, 1)) })
            check(Pb.parse(Pb.receive(i)!!)[30] != null)
            // The TV now "shows" a code whose first byte matches the secret.
            val client = (s.session.peerCertificates.first() as X509Certificate).publicKey as RSAPublicKey
            val suffix = "3E7A"
            val first = GoogleTv.secret(client, me.cert.publicKey as RSAPublicKey, "00$suffix")[0].toInt() and 0xFF
            code = "%02X".format(first) + suffix
            Pb.send(o, GoogleTv.outer { msg(31, Pb()) })
            val secretMsg = Pb.parse(Pb.receive(i)!!)
            val got = Pb.parse(secretMsg[40]!!.first() as ByteArray)[1]!!.first() as ByteArray
            val want = GoogleTv.secret(client, me.cert.publicKey as RSAPublicKey, code!!)
            if (got.contentEquals(want)) Pb.send(o, GoogleTv.outer { msg(41, Pb().bytes(1, want)) })
            else Pb.send(o, Pb().int(1, 2).int(2, 402).build())
        }

        private fun remote(s: SSLSocket) = s.use {
            s.startHandshake(); lines++
            val i = s.inputStream; val o = s.outputStream
            Pb.send(o, Pb().msg(1, Pb().int(1, 1023).msg(2, Pb().str(1, "BRAVIA 4K").str(2, "Sony"))).build())
            val cfg = Pb.parse(Pb.receive(i)!!)
            check(cfg[1] != null); clientSaidHello = true
            Pb.send(o, Pb().msg(2, Pb().int(1, GoogleTv.FEATURES)).build())
            check(Pb.parse(Pb.receive(i)!!)[2] != null)
            Pb.send(o, Pb().msg(8, Pb().int(1, 7)).build())
            check(Pb.parse(Pb.receive(i)!!)[9] != null)
            Pb.send(o, Pb().msg(40, Pb().bool(1, true)).build())
            Pb.send(o, Pb().msg(50, Pb().int(6, 100).int(7, 10)).build())
            Pb.send(o, Pb().msg(20, Pb().msg(1, Pb().int(1, 4).str(12, "com.google.android.youtube.tv")).msg(2, Pb().int(1, 9))).build())
            while (true) {
                val m = Pb.parse(Pb.receive(i) ?: break)
                (m[21]?.first() as? ByteArray)?.let { b -> val e = Pb.parse(Pb.parse(Pb.parse(b)[3]!!.first() as ByteArray)[2]!!.first() as ByteArray); typed += "${Pb.parse(b)[1]!!.first()}/${Pb.parse(b)[2]!!.first()} ${String(e[3]!!.first() as ByteArray)}" }
                if (hangUpAfterOne) { (m[10]?.first() as? ByteArray)?.let { keys += Pb.parse(it)[1]!!.first() as Long }; break }
                (m[10]?.first() as? ByteArray)?.let { keys += Pb.parse(it)[1]!!.first() as Long }
                (m[90]?.first() as? ByteArray)?.let { links += String(Pb.parse(it)[1]!!.first() as ByteArray) }
            }
        }
    }

    @Test fun googleTvPairsWithTheCodeAndTakesCommands() = runBlocking {
        val tv = FakeGoogleTv()
        val id = TvIdentity.create()
        val p = GoogleTvPairing("127.0.0.1", id, tv.pairServer.localPort)
        assertEquals(GoogleTv.Pairing.ShowsCode, p.start())
        val code = tv.code!!
        val paired = p.finish(code.lowercase())
        assertIs<GoogleTv.Pairing.Paired>(paired)
        assertEquals(TvTrust.fingerprint(tv.me.cert), paired.serverPin)

        val remote = GoogleTvRemote("127.0.0.1", id, paired.serverPin, tv.remoteServer.localPort)
        assertEquals("Going to the TV's home screen.", remote.run("home"))
        assertEquals("Opening YouTube on the TV.", remote.run("open_app", "YouTube"))
        assertEquals("TV volume 15.", remote.run("volume", "15"))
        assertEquals("Sony", remote.info?.vendor)
        Thread.sleep(300)
        assertEquals(listOf(3L, 24L, 24L, 24L, 24L, 24L), tv.keys.toList())
        assertEquals(listOf("https://www.youtube.com"), tv.links.toList())

        // A different box answering at the same address is refused.
        val stranger = GoogleTvRemote("127.0.0.1", id, "00".repeat(32), tv.remoteServer.localPort)
        assertTrue(stranger.run("home").contains("identity changed"))
    }

    @Test fun theLineStaysOpenComesBackAndTypes() = runBlocking {
        val tv = FakeGoogleTv(); val id = TvIdentity.create()
        val r = GoogleTvRemote("127.0.0.1", id, null, tv.remoteServer.localPort, typing = true)
        assertEquals(GoogleTvRemote.State.Ready, r.state()); r.run("home"); r.run("back"); Thread.sleep(200)
        assertEquals(1, tv.lines); assertEquals("com.google.android.youtube.tv", r.app)
        assertEquals("Typed it on the TV.", r.run("type", "வணக்கம் songs")); Thread.sleep(200); assertEquals(listOf("4/9 வணக்கம் songs"), tv.typed.toList())
        r.close(); tv.hangUpAfterOne = true; tv.keys.clear()
        r.run("up"); Thread.sleep(400); r.run("down"); Thread.sleep(200)
        assertEquals(listOf(19L, 20L), tv.keys.toList()); assertEquals(3, tv.lines)
        assertEquals(GoogleTvRemote.State.NoAnswer, GoogleTvRemote("127.0.0.1", id, null, 1).state())
    }

    @Test fun aWrongCodeIsCaughtBeforeSending() {
        val tv = FakeGoogleTv()
        val p = GoogleTvPairing("127.0.0.1", TvIdentity.create(), tv.pairServer.localPort)
        assertEquals(GoogleTv.Pairing.ShowsCode, p.start())
        val code = tv.code!!
        val wrong = (if (code[0] == '0') "1" else "0") + code.substring(1)
        val r = p.finish(wrong)
        assertIs<GoogleTv.Pairing.Failed>(r)
        assertTrue(r.reason.contains("doesn't match"))
        assertIs<GoogleTv.Pairing.Failed>(GoogleTvPairing("127.0.0.1", TvIdentity.create(), 1).start())
    }
}
