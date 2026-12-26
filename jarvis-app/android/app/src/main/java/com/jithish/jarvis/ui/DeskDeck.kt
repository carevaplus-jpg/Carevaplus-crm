package com.jithish.jarvis.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithish.jarvis.core.CallerNote
import com.jithish.jarvis.core.DeskRules
import com.jithish.jarvis.core.DeskTest
import com.jithish.jarvis.core.DeskWord
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * 3.7.0: the front desk's page: setting it up step by step, the test call, who called and what they
 * need. A plain picture of what it's given, like the other pages.
 */

private val leaf = Color(0xFF7BE3A4)

data class DeskTestFace(val step: DeskTest, val line: String, val heard: String = "")
data class DeskCallFace(val number: String, val stage: String, val lines: List<DeskWord> = emptyList())
data class DeskFace(
    val rules: DeskRules, /** What's left to do before it can be switched on: "permissions", "helper", "key", "test". */ val missing: List<String>, val helper: String = "", val voices: String = "", val office: String = "", val quiet: Boolean = true,
    val notes: List<CallerNote> = emptyList(), val test: DeskTestFace? = null, val live: DeskCallFace? = null, val now: Long = 0L, val eleven: Boolean = false, val screenAccess: Boolean = true,
)
class DeskActs(val rules: ((DeskRules) -> DeskRules) -> Unit, val fix: (String) -> Unit, val test: (String) -> Unit, val yes: (Boolean) -> Unit, val endTest: () -> Unit, val take: () -> Unit, val call: (CallerNote) -> Unit, val write: (CallerNote) -> Unit, val forget: (Long) -> Unit)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeskDeck(f: DeskFace, a: DeskActs, inset: Modifier, onBack: () -> Unit) = Deck("Front desk", if (f.missing.isNotEmpty()) "Not set up yet" else if (f.rules.on) "On: I talk to callers you miss" else "Switched off", leaf, inset, onBack) {
    f.live?.let { LiveCall(it, a); Spacer(Modifier.height(12.dp)) }
    f.test?.let { TestCall(it, a); Spacer(Modifier.height(12.dp)) }
    if (f.missing.isNotEmpty()) SetUp(f, a) else ThreePanel(strong = f.rules.on) {
        DeckSwitch("Talk to callers I miss", if (f.rules.on) "After ${f.rules.rings} seconds of ringing I pick up, in Tamil or English." else "Calls just ring now.", f.rules.on, leaf) { on -> a.rules { it.copy(on = on) } }
        Text("I say that I'm an AI assistant, note what they need and never promise a price or a treatment. What callers say is sent as sound to your own Groq account to be written down, and isn't kept as sound here.", color = J.text2, fontSize = 12.5.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp))
    }
    if (f.voices.isNotBlank()) Text(f.voices, color = J.amber, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(start = 4.dp, top = 10.dp))

    HoloSection("Callers", leaf)
    if (f.office.isNotBlank()) Text(f.office, color = J.amber, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
    if (f.notes.isEmpty()) ThreePanel { Text("Nobody yet. Everyone who calls and isn't answered is listed here, with what they need.", color = J.text2, fontSize = 14.sp, lineHeight = 20.sp) }
    var open by remember { mutableLongStateOf(0L) }
    f.notes.take(60).forEachIndexed { i, n -> HoloRise(i) { Caller(n, open == n.id, f.now, a) { open = if (open == n.id) 0L else n.id } }; Spacer(Modifier.height(10.dp)) }

    if (f.missing.isEmpty()) {
        HoloSection("How it works", leaf)
        ThreePanel {
            Choice("Ring for you first", listOf(10 to "10 s", 18 to "18 s", 25 to "25 s"), f.rules.rings) { v -> a.rules { it.copy(rings = v) } }
            Choice("Which SIM", listOf(-1 to "Both", 0 to "SIM 1", 1 to "SIM 2"), f.rules.sim) { v -> a.rules { it.copy(sim = v) } }
            if (f.rules.sim < 0) Text("Pick the CarevaPlus SIM if this phone has two. On both, I'd answer strangers who call your own number as CarevaPlus too.", color = J.amber, fontSize = 12.5.sp, lineHeight = 17.sp)
            Choice("When", listOf(0 to "Always", 1 to "9 to 9", 2 to "Nights"), when { f.rules.from == f.rules.to -> 0; f.rules.from < f.rules.to -> 1; else -> 2 }) { v -> a.rules { when (v) { 0 -> it.copy(from = 0, to = 0); 1 -> it.copy(from = 9, to = 21); else -> it.copy(from = 21, to = 9) } } }
            DeckSwitch("Also people in my contacts", "Off: family and friends just ring.", f.rules.contacts, leaf) { on -> a.rules { it.copy(contacts = on) } }
            DeckSwitch("Answer them on WhatsApp", if (f.screenAccess) "One message a day to each caller, sent when the phone is unlocked and free." else "Needs Screen access for JARVIS, under Check-up.", f.rules.reply, leaf) { on -> a.rules { it.copy(reply = on) } }
            if (f.rules.reply) { var ta by remember { mutableStateOf(f.rules.replyTa) }; var en by remember { mutableStateOf(f.rules.replyEn) }
                DeskText("In Tamil", ta) { ta = it }; DeskText("In English", en) { en = it }
                if (ta != f.rules.replyTa || en != f.rules.replyEn) HoloButton("Keep these words", Modifier.fillMaxWidth().padding(top = 6.dp), leaf) { a.rules { it.copy(replyTa = ta.trim().ifBlank { DeskRules.REPLY_TA }, replyEn = en.trim().ifBlank { DeskRules.REPLY_EN }) } } }
            if (f.eleven) DeckSwitch("Use my ElevenLabs voice", "Made once, about 4,000 letters of your ElevenLabs credit, then kept.", f.rules.ownVoice, leaf) { on -> a.rules { it.copy(ownVoice = on) } }
            if (!f.quiet) Text("This phone's microphone stays open while I talk, so callers may hear the room.", color = J.amber, fontSize = 12.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp))
        }
        if (f.test == null) { Spacer(Modifier.height(12.dp)); TestStart(a, "Make a test call again") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choice(title: String, of: List<Pair<Int, String>>, now: Int, pick: (Int) -> Unit) = Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
    Text(title, color = J.text, fontSize = 15.5.sp, modifier = Modifier.padding(bottom = 7.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { of.forEach { (v, l) -> HoloChip(l, v == now, leaf) { pick(v) } } }
}

@Composable
private fun DeskText(label: String, v: String, on: (String) -> Unit) = Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
    Text(label, color = J.text2, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, bottom = 5.dp))
    androidx.compose.foundation.text.BasicTextField(v, { on(it.take(600)) }, Modifier.fillMaxWidth().glass(androidx.compose.foundation.shape.RoundedCornerShape(14.dp)).padding(13.dp), textStyle = androidx.compose.ui.text.TextStyle(color = J.text, fontSize = 14.sp, lineHeight = 20.sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(leaf))
}

@Composable
private fun SetUp(f: DeskFace, a: DeskActs) = ThreePanel(strong = true) {
    Text("Four things, once", color = J.text, fontSize = 20.sp, fontWeight = FontWeight.Light)
    Text("Then I can talk to customers whose call nobody took, on your own SIM.", color = J.text2, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
    val first = f.missing.first()
    @Composable fun step(id: String, n: Int, title: String, line: String, button: String) = Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.Top) {
        val done = id !in f.missing; val here = id == first
        Box(Modifier.size(26.dp).background(if (done) leaf else if (here) leaf.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.08f), CircleShape), contentAlignment = Alignment.Center) { Text(if (done) "\u2713" else "$n", color = if (done) Color(0xFF02060C) else J.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) { Text(title, color = if (done) J.text2 else J.text, fontSize = 15.5.sp); if (here) { Text(line, color = J.text2, fontSize = 13.sp, lineHeight = 18.5.sp, modifier = Modifier.padding(top = 3.dp))
            if (id != "test") { Spacer(Modifier.height(10.dp)); HoloButton(button, Modifier.fillMaxWidth(), leaf) { a.fix(id) } } } }
    }
    step("permissions", 1, "Phone and call list", "So I know that a call comes in, from which number, and can pick it up.", "Allow")
    step("helper", 2, "The helper app, Shizuku", when (f.helper) {
        "OFF" -> "Shizuku is installed but not running. Open it and press Start under \u201CStart via Wireless debugging\u201D. After every restart of the phone it needs this again."
        "ASK" -> "Shizuku is running. Allow JARVIS to use it."
        else -> "Android lets no ordinary app speak in a call. This free, open app gives me that right. Get version 13.5.4, install it, then follow its own steps for Wireless debugging. On an OPPO, also switch on \u201CDisable permission monitoring\u201D in Developer options."
    }, when (f.helper) { "OFF" -> "Open Shizuku"; "ASK" -> "Allow"; else -> "Get Shizuku" })
    step("key", 3, "Your free Groq key", "It writes down what callers say.", "Open Settings")
    step("test", 4, "One test call", "From another phone. It shows whether this phone's maker lets me speak on a call.", "")
    if (first == "test" && f.test == null) { Spacer(Modifier.height(6.dp)); TestStart(a, "Start the test call") }
}

@Composable
private fun TestStart(a: DeskActs, label: String) { var from by remember { mutableStateOf("") }
    Column { DeckField("The number you'll call from", from, { v -> from = v.filter { it.isDigit() || it == '+' }.take(14) }, "98765 43210", tint = leaf); Spacer(Modifier.height(6.dp)); HoloButton(label, Modifier.fillMaxWidth(), leaf, filled = from.length >= 6) { a.test(from) } } }

@Composable
private fun TestCall(t: DeskTestFace, a: DeskActs) = ThreePanel(strong = true) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (t.step != DeskTest.DONE && t.step != DeskTest.FAILED) { HoloRing(0.35f, leaf, 26.dp, spinning = true); Spacer(Modifier.width(12.dp)) }
        Text(when (t.step) { DeskTest.DONE -> "The test call worked"; DeskTest.FAILED -> "The test call didn't work"; else -> "Test call" }, color = if (t.step == DeskTest.FAILED) J.amber else J.text, fontSize = 18.sp, fontWeight = FontWeight.Light)
    }
    Text(t.line, color = J.text, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 8.dp))
    if (t.heard.isNotBlank()) Text("I heard: \u201C${t.heard}\u201D", color = lerp(leaf, Color.White, 0.4f), fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
    Spacer(Modifier.height(12.dp))
    if (t.step == DeskTest.SPEAK || t.step == DeskTest.QUIET) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) { HoloButton("Yes, I hear you", Modifier.weight(1f), leaf) { a.yes(true) }; HoloButton("No", Modifier.weight(0.6f), leaf, filled = false) { a.yes(false) } }
    else HoloButton(if (t.step == DeskTest.DONE || t.step == DeskTest.FAILED) "Close" else "Cancel", Modifier.fillMaxWidth(), leaf, filled = false) { a.endTest() }
}

@Composable
private fun LiveCall(c: DeskCallFace, a: DeskActs) = ThreePanel(strong = true) {
    Row(verticalAlignment = Alignment.CenterVertically) { HoloRing(0.35f, leaf, 30.dp, spinning = true); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text(c.number.ifBlank { "Hidden number" }, color = J.text, fontSize = 17.sp); Text(c.stage, color = leaf, fontSize = 13.sp) } }
    c.lines.takeLast(4).forEach { Said(it) }
    Spacer(Modifier.height(12.dp)); HoloButton("I'll take the call", Modifier.fillMaxWidth(), leaf, onClick = a.take)
}

@Composable
private fun Said(w: DeskWord) = Row(Modifier.fillMaxWidth().padding(top = 8.dp)) { Text(if (w.caller) "Caller" else "JARVIS", color = if (w.caller) leaf else J.cyan, fontSize = 11.5.sp, modifier = Modifier.width(54.dp).padding(top = 2.dp)); Text(w.text, color = if (w.caller) J.text else J.text2, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f)) }

private val clock = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH); private val date = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

@Composable
private fun Caller(n: CallerNote, open: Boolean, now: Long, a: DeskActs, toggle: () -> Unit) = Column(Modifier.fillMaxWidth().glass(androidx.compose.foundation.shape.RoundedCornerShape(20.dp), strong = !n.seen).plainClick(toggle).padding(15.dp)) {
    val z = Instant.ofEpochMilli(n.id).atZone(ZoneId.systemDefault()); val day = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
    Row(verticalAlignment = Alignment.CenterVertically) { if (!n.seen) { Box(Modifier.size(8.dp).background(if (n.urgent) J.danger else leaf, CircleShape)); Spacer(Modifier.width(9.dp)) }; Text(n.title, color = J.text, fontSize = 16.sp, modifier = Modifier.weight(1f)); Text(if (z.toLocalDate() == day) clock.format(z) else date.format(z), color = J.text2, fontSize = 12.sp) }
    Text(n.line, color = if (n.urgent) J.danger else J.text2, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 4.dp))
    val marks = listOfNotNull(when (n.crm) { "saved", "sent" -> "In the office's list"; "waits" -> "Waits for the office's list"; else -> null }, when (n.reply) { "sent" -> "Answered on WhatsApp"; "waits" -> "WhatsApp waits"; "not sent", "too late" -> "WhatsApp not sent"; else -> null }, when (n.end) { "taken over" -> "You took the call"; "failed" -> "I couldn't talk to them"; else -> null })
    if (marks.isNotEmpty()) Text(marks.joinToString("  \u00B7  "), color = J.text3, fontSize = 11.5.sp, modifier = Modifier.padding(top = 5.dp))
    if (open) {
        if (n.asked.isNotEmpty()) Text("Asked about ${n.asked.joinToString(", ")}", color = J.text2, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        n.talk.forEach { Said(it) }; if (n.why.isNotBlank()) Text(n.why, color = J.amber, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(12.dp)); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { if (n.number.isNotBlank()) { HoloChip("Call", true, leaf) { a.call(n) }; if (n.reply != "sent") HoloChip("WhatsApp", false, leaf) { a.write(n) } }; HoloChip("Forget", false, leaf) { a.forget(n.id) } }
    }
}
