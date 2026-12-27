package com.jithish.jarvis.core

import java.net.Socket
import kotlin.concurrent.thread

/** A stand-in phone: pairs with the TV app through the code on its screen, then shows it a made-up day. */
fun main(a: Array<String>) {
    val (host, port) = a[0].split(":"); val hold = a.getOrNull(2)?.toLongOrNull() ?: 12_000
    fun meet(code: String?, key: ByteArray?) = Socket(host, port.toInt()).let { s -> s.soTimeout = 120_000; TvShake.phone(s.getInputStream(), s.getOutputStream(), "phtest", "Test phone", code) { key } }
    val first = meet(a[1], null); println("driver: paired with ${first.name}"); first.pipe.send(TvMsg("bye")); Thread.sleep(1_500)
    val m = meet(null, first.keep); println("driver: met again")
    var turn = 0L; val words = "Two of the six parts are done, and three are being worked on right now."; val four = a.getOrNull(3) == "four"
    thread(isDaemon = true) { runCatching { while (true) { val x = m.pipe.next(); println("driver: from the TV: ${x.kind} ${x.person?.let { "at %.2f %.2f size %.2f over ${it.over} may ${it.may} turn ${it.turn}".format(java.util.Locale.ENGLISH, it.x, it.y, it.size) } ?: x.text}"); x.person?.let { turn = maxOf(turn, it.turn) } } } }
    fun p(i: Int, t: String, s: String, b: String = "", f: Int = 0, e: Int = 0, at: Long) = BoardPart(i, t, s, b, if (f > 0) at - f * 1000L else 0, if (e > 0) at - e * 1000L else 0)
    fun c(vararg x: Pair<String, String>) = x.map { BoardCount(it.first, it.second) }
    val tiles = listOf(BoardTile("desk", "Front desk", "", c("Callers today" to "6", "Talked with me" to "4", "New enquiries" to "3")), BoardTile("careva", "CarevaPlus", "", c("Duties today" to "14", "Patients in care" to "32", "On duty now" to "11 of 18", "Bills waiting" to "\u20B91,24,500")), BoardTile("kojiba", "Kojiba", "", c("Orders today" to "5", "To pack" to "2", "Orders so far" to "48", "Sales so far" to "\u20B96,192")))
    val lanes = listOf(BoardLane("Groq · openai/gpt-oss-120b", 1), BoardLane("Groq · qwen/qwen3.8-27b", 1), BoardLane("Groq · openai/gpt-oss-20b"), BoardLane("Gemini · gemini-3.8-flash", 1)); val t0 = System.currentTimeMillis()
    fun show(name: String, gate: java.io.File? = null, b: (Long) -> TvBoard) { println("driver: showing $name"); val end = System.currentTimeMillis() + hold; while (System.currentTimeMillis() < end || (gate != null && !gate.exists() && System.currentTimeMillis() < end + 200_000)) { m.pipe.send(TvMsg("board", board = b(System.currentTimeMillis()))); Thread.sleep(900) } }
    show("quiet", a.getOrNull(4)?.let { java.io.File(it) }) { at -> TvBoard(at, "sir", tiles = tiles, lanes = lanes.map { it.copy(busy = 0) }, next = listOf(BoardNext("Tomorrow, 8 AM", "Tell me the weather and my day"))) }
    // 4.0.0: the phone moves the character, and speaks, so its mouth moves on the TV; later the TV says something in the phone's voice.
    if (four) { m.pipe.send(TvMsg("person", person = com.jithish.jarvis.persona.TvPerson(over = true, x = 0.14f, y = 0.62f, size = 0.6f, turn = ++turn))); thread(isDaemon = true) { runCatching { repeat(maxOf(1, (hold / 7_000).toInt())) { m.pipe.send(TvMsg("mouth", words, data = com.jithish.jarvis.persona.LipTrack.pack(com.jithish.jarvis.persona.LipTrack.spell(words)), n = 150)); Thread.sleep(7_000) } } } }
    show("jobs") { at -> TvBoard(at, "sir", "speaking", "how is the launch going", "Two of the six parts are done, and three are being worked on right now.", tiles = tiles, lanes = lanes, jobs = listOf(BoardJob(t0, "Plan the shop launch", "Working", listOf(p(1, "Look up rival prices", "Done", "Groq 120b", 40, 25, at), p(2, "Write the launch timeline", "Done", "Groq 20b", 40, 28, at), p(3, "Write three posts", "Working", "Groq 27b", 24, at = at), p(4, "Make the budget", "Working", "Groq 120b", 20, at = at), p(5, "Write the shop notice", "Working", "Gemini flash", 18, at = at), p(6, "Put it all together", "Waiting", at = at))), BoardJob(t0 + 1, "Compare electric scooters", "Working", listOf(p(1, "Find five models", "Working", "Gemini flash", 12, at = at), p(2, "Compare them", "Waiting", at = at))))) }
    m.pipe.send(TvMsg("say", "Two of the six parts are done."))
    if (four) { m.pipe.send(TvMsg("move")); thread(isDaemon = true) { runCatching { Thread.sleep(9_000); repeat(6) { k -> val b = ByteArray(24_000); for (i in 0 until 12_000) { val v = (Math.sin(2 * Math.PI * (500 + 90 * k) * i / 24_000) * 9_000 * (0.5 + 0.5 * Math.sin(i / 900.0))).toInt(); b[2 * i] = v.toByte(); b[2 * i + 1] = (v shr 8).toByte() }; m.pipe.send(TvMsg("sound", if (k == 0) "Great news, all of it is ready!" else "", data = TvLock.b64(b), n = 24_000)) } } } }
    show("a call") { at -> TvBoard(at, "sir", tiles = tiles.map { if (it.id == "desk") it.copy(live = true) else it }, lanes = lanes.map { it.copy(busy = 0) }, asks = "I need your yes") }
    m.pipe.send(TvMsg("bye")); Thread.sleep(500); println("driver: done"); System.exit(0)
}
