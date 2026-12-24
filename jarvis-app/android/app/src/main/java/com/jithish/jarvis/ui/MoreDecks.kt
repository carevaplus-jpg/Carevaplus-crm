package com.jithish.jarvis.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithish.jarvis.core.Fact
import com.jithish.jarvis.core.Lesson
import com.jithish.jarvis.core.TaughtJob

/*
 * 3.1.0: the pages for what the owner taught, the business in numbers and the waiting messages, as
 * plain pictures of what they're given. MoreUi.kt joins them to the real JARVIS.
 */

private val coral = Color(0xFFFF9B7A)
private val leaf = Color(0xFF6FE3A5)

/** Three bars, for the business. */
val BarsIcon: ImageVector by lazy { ImageVector.Builder("bars", 24.dp, 24.dp, 24f, 24f).apply { path(stroke = SolidColor(Color.White), strokeLineWidth = 2.6f, strokeLineCap = StrokeCap.Round) { moveTo(5.5f, 19f); verticalLineTo(13f); moveTo(12f, 19f); verticalLineTo(8.5f); moveTo(18.5f, 19f); verticalLineTo(4.5f) } }.build() }
/** A step, a step, a tick: what the owner showed. */
val ShownIcon: ImageVector by lazy { ImageVector.Builder("shown", 24.dp, 24.dp, 24f, 24f).apply { path(stroke = SolidColor(Color.White), strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round) { moveTo(4.5f, 6.5f); horizontalLineTo(12f); moveTo(4.5f, 12f); horizontalLineTo(10f); moveTo(4.5f, 17.5f); horizontalLineTo(8.5f); moveTo(12.5f, 15.5f); lineTo(15.2f, 18.4f); lineTo(20f, 11.5f) } }.build() }

@Composable
private fun Say(vararg lines: String, tint: Color) = ThreePanel { lines.forEachIndexed { i, l -> if (i > 0) Spacer(Modifier.height(9.dp)); Row { Box(Modifier.padding(top = 8.dp).size(5.dp).background(tint, CircleShape)); Spacer(Modifier.width(11.dp)); Text("\u201C$l\u201D", color = J.text, fontSize = 14.5.sp, lineHeight = 20.sp) } } }

// ---------- what the owner taught ----------

data class TaughtFace(val lessons: List<Lesson> = emptyList(), val jobs: List<TaughtJob> = emptyList(), val ways: List<Fact> = emptyList(), val fixes: Boolean = true, val said: String = "", val screen: Boolean = true)

class TaughtActs(
    val watch: (String) -> Unit, val run: (Long) -> Unit, val rename: (Long, String) -> Unit, val again: (Long) -> Unit, val dropStep: (Long, Int) -> Unit, val ask: (Long, Int, Boolean) -> Unit, val forgetJob: (Long) -> Unit,
    val edit: (Long, String) -> Unit, val forget: (Long) -> Unit, val way: (Long) -> Unit, val fixes: (Boolean) -> Unit, val screen: () -> Unit,
)

@Composable
fun TaughtDeck(f: TaughtFace, a: TaughtActs, inset: Modifier, open: Long = -1, onBack: () -> Unit) = Deck("What you've taught me", "Yours to change or delete", coral, inset, onBack) {
    ThreePanel(strong = true) {
        var name by remember { mutableStateOf("") }
        Text("Show me a job once", color = J.text, fontSize = 20.sp, fontWeight = FontWeight.Light)
        Text("I watch while you do it by hand, then do it for you whenever you say its name.", color = J.text2, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
        if (!f.screen) { Text("I need Screen access to watch.", color = J.amber, fontSize = 13.5.sp); Spacer(Modifier.height(8.dp)); HoloButton("Turn it on", Modifier.fillMaxWidth(), coral, onClick = a.screen) }
        else { DeckField("What do you call it?", name, { name = it.take(80) }, "Pay the EB bill", tint = coral); Spacer(Modifier.height(6.dp)); HoloButton("Watch me", Modifier.fillMaxWidth(), coral, icon = JIcons.Eye) { a.watch(name.trim()); name = "" } }
        if (f.said.isNotBlank()) Text(f.said, color = lerp(coral, Color.White, 0.6f), fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 10.dp))
    }
    if (f.jobs.isNotEmpty()) {
        HoloSection("Jobs you showed me", coral)
        var shown by remember { mutableStateOf(open) }
        f.jobs.asReversed().forEachIndexed { i, j -> HoloRise(i) { JobCard(j, shown == j.id, a) { shown = if (shown == j.id) -1 else j.id } }; Spacer(Modifier.height(10.dp)) }
    }
    if (f.lessons.isNotEmpty()) { HoloSection("What you put right", coral); ThreePanel { f.lessons.asReversed().forEach { LessonLine(it, a) } } }
    if (f.ways.isNotEmpty()) { HoloSection("How you want things done", coral); ThreePanel { f.ways.asReversed().forEach { w -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(w.text, color = J.text, fontSize = 15.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f).padding(vertical = 7.dp)); Cross("Forget: ${w.text}") { a.way(w.id) } } } } }
    HoloSection("Say it like this", coral)
    Say("Watch me send the daily report", "No, I meant Ravi Shankar", "When I say good night, turn off the TV", "Next time, reply in Tamil", "What did you learn today?", tint = coral)
    HoloSection("Yours to decide", coral)
    ThreePanel {
        DeckSwitch("Learn when you put me right", "Only your own voice or typing teaches me, never a message or a page.", f.fixes, coral, a.fixes)
        Text("Passwords, PINs, one-time codes and card numbers are never kept from a job; I stop there and wait for you. Bank apps aren't watched at all. A job that pays or deletes still asks for your yes.", color = J.text2, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun JobCard(j: TaughtJob, open: Boolean, a: TaughtActs, onTap: () -> Unit) = ThreePanel(strong = open) {
    var naming by remember(j.id) { mutableStateOf(false) }; var name by remember(j.id, j.name) { mutableStateOf(j.name) }; var sure by remember(j.id) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().plainClick(onTap), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(j.name, color = J.text, fontSize = 17.sp, lineHeight = 22.sp)
            Text("${j.steps.size} step${if (j.steps.size == 1) "" else "s"}" + (if (j.used == 0) "" else ", done ${if (j.used == 1) "once" else "${j.used} times"}") + if (!j.worked) ". The last time I needed help." else "", color = if (j.worked) J.text2 else J.amber, fontSize = 13.sp, lineHeight = 17.sp)
        }
        HoloChip("Do it", true, coral) { a.run(j.id) }
    }
    AnimatedVisibility(open) { Column(Modifier.padding(top = 12.dp)) {
        j.steps.forEachIndexed { i, s -> Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${i + 1}", color = coral, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(24.dp))
            Text(s.line(), color = if (s.act == "owner") J.amber else J.text, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
            if (s.act == "type") { Spacer(Modifier.width(8.dp)); HoloChip(if (s.ask.isNotEmpty()) "Asks" else "Ask me", s.ask.isNotEmpty(), coral) { a.ask(j.id, i, s.ask.isEmpty()) } }
            if (j.steps.size > 1) Cross("Leave out step ${i + 1}") { a.dropStep(j.id, i) }
        } }
        if (naming) { DeckField("", name, { name = it.take(80) }, "Its name", tint = coral); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { HoloChip("Save", true, coral) { a.rename(j.id, name); naming = false }; HoloChip("Cancel", tint = J.text2) { name = j.name; naming = false } } }
        else Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { HoloChip("Rename", tint = coral) { naming = true }; HoloChip("Show me again", tint = coral) { a.again(j.id) }; HoloChip(if (sure) "Yes, forget it" else "Forget", sure, J.danger) { if (sure) a.forgetJob(j.id); sure = !sure } }
    } }
}

@Composable
private fun LessonLine(l: Lesson, a: TaughtActs) {
    var edit by remember(l.id) { mutableStateOf(false) }; var v by remember(l.id, l.to) { mutableStateOf(l.to) }
    if (edit) { DeckField("\u201C${l.from}\u201D means", v, { v = it.take(240) }, tint = coral); Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) { HoloChip("Save", true, coral) { a.edit(l.id, v); edit = false }; HoloChip("Cancel", tint = J.text2) { v = l.to; edit = false } }; return }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).plainClick { edit = true }.padding(vertical = 7.dp)) { Text(l.line(), color = J.text, fontSize = 15.sp, lineHeight = 20.sp); if (l.used > 0) Text("Used ${if (l.used == 1) "once" else "${l.used} times"}", color = J.text3, fontSize = 12.sp) }
        Cross("Forget: ${l.from}") { a.forget(l.id) }
    }
}

// ---------- the business ----------

data class BizFace(val id: String, val name: String, val what: String, val account: String, val on: Boolean, val busy: Boolean = false, val line: String = "", val bad: Boolean = false, val now: List<Pair<String, String>> = emptyList())

class BizActs(val connect: (String, String, String) -> Unit, val refresh: (String) -> Unit, val off: (String) -> Unit)

@Composable
fun BusinessDeck(list: List<BizFace>, a: BizActs, inset: Modifier, onBack: () -> Unit) = Deck("My business", "Counts and totals, read only", leaf, inset, onBack) {
    list.forEachIndexed { i, b -> HoloRise(i) { BizCard(b, a) }; Spacer(Modifier.height(12.dp)) }
    HoloSection("Ask me", leaf)
    Say("How many duties today?", "Kojiba orders this week", "How many bills are pending?", "\u0b87\u0ba9\u0bcd\u0ba9\u0bc8\u0b95\u0bcd\u0b95\u0bc1 \u0b8e\u0ba4\u0bcd\u0ba4\u0ba9\u0bc8 \u0b86\u0bb0\u0bcd\u0b9f\u0bb0\u0bcd?", "How's my business?", tint = leaf)
    HoloSection("What stays private", leaf)
    ThreePanel { Text("I get numbers only: no patient, staff or customer names, no phone numbers, nothing medical. I work the answer out on this phone, so no outside brain sees it. I don't keep it in our talks, and I don't say it while the phone is locked.", color = J.text2, fontSize = 13.5.sp, lineHeight = 19.sp) }
}

@Composable
private fun BizCard(b: BizFace, a: BizActs) = ThreePanel(strong = true) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(b.name, color = J.text, fontSize = 20.sp, fontWeight = FontWeight.Light); Text(if (b.on) "Connected" else b.what, color = if (b.on) leaf else J.text2, fontSize = 13.sp, lineHeight = 17.sp) }
        if (b.busy) HoloRing(0.35f, leaf, 26.dp, spinning = true)
    }
    if (b.on) {
        if (b.now.isNotEmpty()) { Spacer(Modifier.height(14.dp)); b.now.chunked(2).forEach { row -> Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { row.forEach { (k, v) ->
            Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(Color(0x990A1624)).border(1.dp, leaf.copy(alpha = 0.22f), RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 11.dp).semantics(mergeDescendants = true) {}) { Text(v, color = J.text, fontSize = if (v.length > 8) 19.sp else 24.sp, fontWeight = FontWeight.Light, maxLines = 1, softWrap = false); Text(k, color = J.text2, fontSize = 12.sp, maxLines = 1) } } } } }
        if (b.line.isNotBlank()) Text(b.line, color = if (b.bad) J.amber else J.text2, fontSize = 13.5.sp, lineHeight = 18.sp, modifier = Modifier.padding(vertical = 8.dp))
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { HoloChip("Look again", true, leaf) { a.refresh(b.id) }; HoloChip("Disconnect", tint = J.danger) { a.off(b.id) } }
    } else {
        var mail by remember { mutableStateOf("") }; var word by remember { mutableStateOf("") }
        Spacer(Modifier.height(10.dp))
        Text("Sign in once with ${b.account}. Your password is used for this one sign-in and not kept; I get a key that can only read numbers.", color = J.text2, fontSize = 13.5.sp, lineHeight = 19.sp)
        DeckField("Email", mail, { mail = it.trim().take(120) }, "you@example.com", tint = leaf); DeckField("Password", word, { word = it.take(200) }, "", secret = true, tint = leaf)
        if (b.line.isNotBlank()) Text(b.line, color = if (b.bad) J.amber else J.text2, fontSize = 13.5.sp, lineHeight = 18.sp, modifier = Modifier.padding(vertical = 6.dp))
        Spacer(Modifier.height(6.dp)); HoloButton(if (b.busy) "Signing in…" else "Sign in", Modifier.fillMaxWidth(), leaf) { if (!b.busy && mail.contains('@') && word.isNotEmpty()) { a.connect(b.id, mail, word); word = "" } }
    }
}

// ---------- the waiting messages ----------

data class ReplyFace(val key: String, val who: String, val app: String, val ago: String, val said: List<String>, val draft: String, val by: String, val note: String = "")

class ReplyActs(val edit: (String, String) -> Unit, val send: (String) -> Unit, val skip: (String) -> Unit, val quiet: (String) -> Unit, val on: (Boolean) -> Unit, val cloud: (Boolean) -> Unit, val wait: (Int) -> Unit, val unmute: (String) -> Unit, val access: () -> Unit)

@Composable
fun RepliesDeck(list: List<ReplyFace>, on: Boolean, cloud: Boolean, minutes: Int, quiet: List<String>, access: Boolean, a: ReplyActs, inset: Modifier, onBack: () -> Unit) = Deck("Replies", if (!on) "Switched off" else if (list.isEmpty()) "Nobody is waiting" else if (list.size == 1) "1 person is waiting" else "${list.size} people are waiting", J.cyan, inset, onBack) {
    if (on && !access) { ThreePanel(strong = true) { Text("I need to see your notifications to know who wrote.", color = J.text, fontSize = 16.sp, lineHeight = 22.sp); Spacer(Modifier.height(10.dp)); HoloButton("Turn it on", Modifier.fillMaxWidth(), onClick = a.access) }; Spacer(Modifier.height(12.dp)) }
    if (on && access && list.isEmpty()) ThreePanel { Text("All answered", color = J.text, fontSize = 19.sp, fontWeight = FontWeight.Light); Text("When someone asks you something and you haven't answered in ${wait(minutes)}, they'll be here with a reply ready.", color = J.text2, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 5.dp)) }
    list.forEachIndexed { i, r -> HoloRise(i) { ReplyCard(r, a) }; Spacer(Modifier.height(12.dp)) }
    HoloSection("Say it like this")
    Say("Who's waiting for my reply?", "Read them", "Send it", "No, say I'll come at six", "\u0baf\u0bbe\u0bb0\u0bc1\u0b95\u0bcd\u0b95\u0bc1 \u0b87\u0ba9\u0bcd\u0ba9\u0bc1\u0bae\u0bcd \u0bb0\u0bbf\u0baa\u0bcd\u0bb3\u0bc8 \u0baa\u0ba3\u0bcd\u0ba3\u0bb2?", tint = J.cyan)
    HoloSection("Yours to decide")
    ThreePanel {
        DeckSwitch("Notice who's waiting", "WhatsApp, SMS, Telegram, Instagram, Messenger and Signal. Groups, codes, banks and adverts are left out.", on, onChange = a.on)
        if (on) {
            DeckSwitch("Let my cloud brain write the replies", "It sees the message without names, numbers or links. Anything about health, patients or money stays on this phone and gets a plain reply.", cloud, onChange = a.cloud)
            Text("Tell me after", color = J.text2, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp)); Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(30, 60, 120, 240).forEach { m -> HoloChip(wait(m).replaceFirstChar(Char::uppercase), minutes == m) { a.wait(m) } } }
            if (quiet.isNotEmpty()) HoloChip("Mention everyone again (${quiet.size} left out)", tint = J.text2) { quiet.forEach(a.unmute) }
        }
        Text("Nothing is sent until you say so. These are kept on this phone for three days at most, and gone once you've answered.", color = J.text2, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp))
    }
}

private fun wait(m: Int) = when (m) { 30 -> "30 minutes"; 60 -> "an hour"; else -> "${m / 60} hours" }

@Composable
private fun ReplyCard(r: ReplyFace, a: ReplyActs) = ThreePanel(strong = true) {
    var v by remember(r.key, r.draft) { mutableStateOf(r.draft) }
    Row(verticalAlignment = Alignment.CenterVertically) { Text(r.who, color = J.text, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); Spacer(Modifier.width(10.dp)); Text("${r.app}, ${r.ago}", color = J.text3, fontSize = 12.sp, maxLines = 1) }
    r.said.forEach { Text(it, color = J.text2, fontSize = 14.5.sp, lineHeight = 20.sp, maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp)) }
    Spacer(Modifier.height(12.dp))
    Box(Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xCC0A1624)).border(1.dp, J.cyan.copy(alpha = 0.35f), RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
        if (v.isEmpty()) Text(if (r.draft.isEmpty()) "Getting a reply ready…" else "Your reply", color = J.text3, fontSize = 15.sp)
        BasicTextField(v, { v = it.take(600) }, Modifier.fillMaxWidth().semantics { contentDescription = "Reply to ${r.who}" }, cursorBrush = SolidColor(J.cyan), textStyle = TextStyle(color = J.text, fontSize = 15.sp, lineHeight = 21.sp))
    }
    if (r.note.isNotBlank()) Text(r.note, color = J.amber, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp))
    Row(Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { HoloChip("Send", true) { if (v.isNotBlank()) { if (v != r.draft) a.edit(r.key, v); a.send(r.key) } }; HoloChip("Skip", tint = J.text2) { a.skip(r.key) }; HoloChip("Don't mention them", tint = J.text2) { a.quiet(r.key) } }
}
