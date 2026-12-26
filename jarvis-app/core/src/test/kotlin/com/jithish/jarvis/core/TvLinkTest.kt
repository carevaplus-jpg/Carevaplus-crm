package com.jithish.jarvis.core

import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CompletableFuture
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TvLinkTest {
    /** Both sides over a real socket; gives what each came to. */
    private fun meet(typed: String?, shown: String?, phoneKey: ByteArray? = null, tvKey: ByteArray? = null, between: ((Socket) -> Socket)? = null): Pair<Result<TvMeeting>, Result<TvMeeting>> {
        val s = ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()); val tv = CompletableFuture<Result<TvMeeting>>()
        thread { val c = s.accept(); c.soTimeout = 4000; tv.complete(runCatching { TvShake.tv(c.getInputStream(), c.getOutputStream(), "tv1", "Living room TV", { shown }, { tvKey }) }) }
        val c = Socket(java.net.InetAddress.getLoopbackAddress(), s.localPort).also { it.soTimeout = 4000 }
        val p = runCatching { TvShake.phone(c.getInputStream(), c.getOutputStream(), "ph1", "My phone", typed, { phoneKey }) }; return p to tv.get()
    }

    @Test fun pairsWithTheCodeAndMeetsAgainWithoutIt() {
        val code = TvLock.newCode(); val (p, t) = meet(TvLock.shown(code).lowercase(), code); val a = p.getOrThrow(); val b = t.getOrThrow()
        assertEquals("Living room TV", a.name); assertEquals("ph1", b.id); assertContentEquals(a.keep, b.keep); assertEquals(32, a.keep!!.size)
        val board = TvBoard(5L, "sir", jobs = listOf(BoardJob(1, "Plan", "Working", listOf(BoardPart(1, "Look", "Working", "Groq 120b", 3))))); a.pipe.send(TvMsg("board", board = board)); assertEquals(board, b.pipe.next().board)
        b.pipe.send(TvMsg("ask", "volume up")); b.pipe.send(TvMsg("ask", "சத்தத்தை கூட்டு")); assertEquals("volume up", a.pipe.next().text); assertEquals("சத்தத்தை கூட்டு", a.pipe.next().text)
        val (p2, t2) = meet(null, null, a.keep, b.keep); assertNull(p2.getOrThrow().keep); t2.getOrThrow().pipe.send(TvMsg("ping")); assertEquals("ping", p2.getOrThrow().pipe.next().kind)
    }

    @Test fun aWrongCodeOrAStrangerGetsNothing() {
        val code = "ABCD2345"; val (p, t) = meet("ABCD2346", code); assertEquals("code", (p.exceptionOrNull() as TvLinkProblem).kind); assertEquals("code", (t.exceptionOrNull() as TvLinkProblem).kind)
        assertEquals("busy", (meet(code, null).first.exceptionOrNull() as TvLinkProblem).kind)
        assertEquals("unknown", (meet(null, null, ByteArray(32), null).first.exceptionOrNull() as TvLinkProblem).kind)
        assertEquals("code", (meet(null, null, ByteArray(32), ByteArray(32) { 1 }).first.exceptionOrNull() as TvLinkProblem).kind)
    }

    @Test fun nothingCanBeChangedOrPlayedAgain() {
        val k1 = TvLock.bytes(32); val k2 = TvLock.bytes(32); val o = java.io.ByteArrayOutputStream(); val none = java.io.DataInputStream(java.io.ByteArrayInputStream(ByteArray(0)))
        TvPipe(none, java.io.DataOutputStream(o), k1, k2).send(TvMsg("ask", "hello")); val x = o.toByteArray(); assertFalse(String(x, Charsets.ISO_8859_1).contains("hello"))
        fun reader(b: ByteArray) = TvPipe(java.io.DataInputStream(java.io.ByteArrayInputStream(b)), java.io.DataOutputStream(java.io.ByteArrayOutputStream()), k2, k1)
        assertEquals("hello", reader(x).next().text); val twice = reader(x + x); twice.next(); assertFailsWith<TvLinkProblem> { twice.next() }
        assertFailsWith<TvLinkProblem> { reader(x.copyOf().also { it[x.size - 1] = (it[x.size - 1] + 1).toByte() }).next() }
        assertFailsWith<TvLinkProblem> { reader(byteArrayOf(127, 0, 0, 0)).next() }
    }

    @Test fun codesAreEasyToReadAndHardToGuess() {
        assertEquals(200, List(200) { TvLock.newCode() }.toSet().size); assertTrue(List(50) { TvLock.newCode() }.all { c -> c.length == 8 && c.none { it in "01ILO" } }); assertEquals("AB2C3D4E", TvLock.tidy(" ab2c-3d4e "))
        assertNotEquals(TvLock.b64(TvLock.fromCode("ABCD2345", ByteArray(16))), TvLock.b64(TvLock.fromCode("ABCD2345", ByteArray(16) { 1 })))
        assertFailsWith<Exception> { TvLock.public(ByteArray(91)) }
    }

    @Test fun theTvGetsNoResultsAndNoNamesWhenAsked() {
        val m = Mission(7, "Plan Meena's care", listOf(MissionStep("Call Meena", StepState.Done, "She said yes", 1, result = "secret", brain = "Groq 20b", from = 1, to = 9)), MissionStage.Working, report = "secret report", result = "secret")
        val shown = JarvisJson.encodeToString(BoardJob.serializer(), TvBoard.job(m, 1, true)); assertFalse(shown.contains("secret")); assertFalse(shown.contains("She said"))
        val shut = JarvisJson.encodeToString(BoardJob.serializer(), TvBoard.job(m, 1, false)); assertFalse(shut.contains("Meena")); assertEquals("Job 1", TvBoard.mission(TvBoard.job(m, 1, false)).title)
        assertEquals(1, TvBoard.mission(TvBoard.job(m, 1, true)).done)
    }

    @Test fun hearsWhereToShowIt() {
        for (t in listOf("put yourself on the TV", "Jarvis, show the command centre on the TV", "show the command center on my TV.")) assertEquals(true, TvWallTalk.parse(t), t)
        for (t in listOf("take yourself off the TV", "get off the TV")) assertEquals(false, TvWallTalk.parse(t), t)
        for (t in listOf("show YouTube on the TV", "turn on the TV", "put the news on the TV", "open the command centre")) assertNull(TvWallTalk.parse(t), t)
    }
}
