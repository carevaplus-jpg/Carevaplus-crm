package com.jithish.jarvis.core

import java.net.Socket
import kotlin.concurrent.thread

/** A stand-in phone: pairs with the TV app through the code on its screen, then shows it a made-up day. */
fun main(a: Array<String>) {
    val (host, port) = a[0].split(":"); val hold = a.getOrNull(2)?.toLongOrNull() ?: 12_000
    fun meet(code: String?, key: ByteArray?) = Socket(host, port.toInt()).let { s -> s.soTimeout = 120_000; TvShake.phone(s.getInputStream(), s.getOutputStream(), "phtest", "Test phone", code) { key } }
    val first = meet(a[1], null); println("driver: paired with ${first.name}"); first.pipe.send(TvMsg("bye")); Thread.sleep(1_500)
    val m = meet(null, first.keep); println("driver: met again")
    thread(isDaemon = true) { runCatching { while (true) { val x = m.pipe.next(); println("driver: from the TV: ${x.kind} ${x.text}") } } }
    fun p(i: Int, t: String, s: String, b: String = "", f: Int = 0, e: Int = 0, at: Long) = BoardPart(i, t, s, b, if (f > 0) at - f * 1000L else 0, if (e > 0) at - e * 1000L else 0)
    fun c(vararg x: Pair<String, String>) = x.map { BoardCount(it.first, it.second) }
    val tiles = listOf(BoardTile("desk", "Front desk", "", c("Callers today" to "6", "Talked with me" to "4", "New enquiries" to "3")), BoardTile("careva", "CarevaPlus", "", c("Duties today" to "14", "Patients in care" to "32", "On duty now" to "11 of 18", "Bills waiting" to "\u20B91,24,500")), BoardTile("kojiba", "Kojiba", "", c("Orders today" to "5", "To pack" to "2", "Orders so far" to "48", "Sales so far" to "\u20B96,192")))
    val lanes = listOf(BoardLane("Groq · openai/gpt-oss-120b", 1), BoardLane("Groq · qwen/qwen3.8-27b", 1), BoardLane("Groq · openai/gpt-oss-20b"), BoardLane("Gemini · gemini-3.8-flash", 1)); val t0 = System.currentTimeMillis()
    fun show(name: String, b: (Long) -> TvBoard) { println("driver: showing $name"); val end = System.currentTimeMillis() + hold; while (System.currentTimeMillis() < end) { m.pipe.send(TvMsg("board", board = b(System.currentTimeMillis()))); Thread.sleep(900) } }
    show("quiet") { at -> TvBoard(at, "sir", tiles = tiles, lanes = lanes.map { it.copy(busy = 0) }, next = listOf(BoardNext("Tomorrow, 8 AM", "Tell me the weather and my day"))) }
    show("jobs") { at -> TvBoard(at, "sir", "speaking", "how is the launch going", "Two of the six parts are done, and three are being worked on right now.", tiles = tiles, lanes = lanes, jobs = listOf(BoardJob(t0, "Plan the shop launch", "Working", listOf(p(1, "Look up rival prices", "Done", "Groq 120b", 40, 25, at), p(2, "Write the launch timeline", "Done", "Groq 20b", 40, 28, at), p(3, "Write three posts", "Working", "Groq 27b", 24, at = at), p(4, "Make the budget", "Working", "Groq 120b", 20, at = at), p(5, "Write the shop notice", "Working", "Gemini flash", 18, at = at), p(6, "Put it all together", "Waiting", at = at))), BoardJob(t0 + 1, "Compare electric scooters", "Working", listOf(p(1, "Find five models", "Working", "Gemini flash", 12, at = at), p(2, "Compare them", "Waiting", at = at))))) }
    m.pipe.send(TvMsg("say", "Two of the six parts are done.")); show("a call") { at -> TvBoard(at, "sir", tiles = tiles.map { if (it.id == "desk") it.copy(live = true) else it }, lanes = lanes.map { it.copy(busy = 0) }, asks = "I need your yes") }
    m.pipe.send(TvMsg("bye")); Thread.sleep(500); println("driver: done"); System.exit(0)
}
