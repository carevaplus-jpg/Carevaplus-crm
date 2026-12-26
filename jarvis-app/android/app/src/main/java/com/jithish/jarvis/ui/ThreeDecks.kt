package com.jithish.jarvis.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithish.jarvis.core.Fact
import com.jithish.jarvis.core.Insight
import com.jithish.jarvis.core.PersonNote
import com.jithish.jarvis.core.TvCheck
import com.jithish.jarvis.core.TvFound
import com.jithish.jarvis.core.TvNeed
import com.jithish.jarvis.core.TvOrder

/*
 * 3.0.0: the pages for the TV, the connected apps, what JARVIS knows and the check-up, as plain
 * pictures of what they're given. ThreeUi.kt joins them to the real JARVIS.
 */

private val tvGold = Color(0xFFFFB454)

@Composable
internal fun Deck(title: String, sub: String, tint: Color, inset: Modifier, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) = HoloRoom(tint) {
    Column(Modifier.fillMaxSize().then(inset).padding(horizontal = 18.dp).verticalScroll(rememberScrollState())) { HoloTop(title, sub, onBack, tint = tint); content(); Spacer(Modifier.height(44.dp)) }
}

@Composable
internal fun ThreePanel(strong: Boolean = false, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp), strong = strong).padding(16.dp), content = content)

/** A box to type in, with what it's for above it. */
@Composable
internal fun DeckField(label: String, value: String, onChange: (String) -> Unit, hint: String = "", secret: Boolean = false, tint: Color = J.cyan, big: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        if (label.isNotBlank()) Text(label, color = J.text2, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, bottom = 5.dp))
        Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xCC0A1624)).border(1.dp, tint.copy(alpha = 0.35f), RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), contentAlignment = if (big) Alignment.Center else Alignment.CenterStart) {
                if (value.isEmpty()) Text(hint, color = J.text3, fontSize = if (big) 24.sp else 15.sp, letterSpacing = if (big) 6.sp else 0.sp, maxLines = 1)
                BasicTextField(value, onChange, Modifier.fillMaxWidth().semantics { contentDescription = label.ifBlank { hint } }, singleLine = true, cursorBrush = SolidColor(tint), textStyle = TextStyle(color = J.text, fontSize = if (big) 24.sp else 15.sp, letterSpacing = if (big) 6.sp else 0.sp, textAlign = if (big) TextAlign.Center else TextAlign.Start),
                    visualTransformation = if (secret && !open) PasswordVisualTransformation() else VisualTransformation.None)
            }
            if (secret && value.isNotEmpty()) Text(if (open) "Hide" else "Show", color = tint, fontSize = 13.sp, modifier = Modifier.springClick { open = !open }.padding(start = 12.dp, top = 4.dp, bottom = 4.dp))
        }
    }
}

@Composable
internal fun DeckSwitch(title: String, sub: String, on: Boolean, tint: Color = J.cyan, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().plainClick { onChange(!on) }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, color = J.text, fontSize = 15.5.sp); if (sub.isNotBlank()) Text(sub, color = J.text2, fontSize = 12.5.sp, lineHeight = 17.sp) }
        Spacer(Modifier.width(12.dp)); HoloChip(if (on) "On" else "Off", on, tint) { onChange(!on) }
    }
}

// ---------- the TV ----------

data class TvFace(
    val name: String = "", val known: Boolean = false, val paired: Boolean = false, val line: String = "", val busy: Boolean = false, val waitingCode: Boolean = false,
    val choices: List<TvFound> = emptyList(), val checks: List<TvCheck> = emptyList(), val checking: Boolean = false, val address: String = "", val said: String = "",
    /** 3.5.0: how the last title went, and the YouTube key with what came of trying it. */ val trail: List<String> = emptyList(), val youtube: String = "", val youtubeLine: String = "",
)

class TvActs(val find: () -> Unit, val test: () -> Unit, val pair: () -> Unit, val code: (String) -> Unit, val choose: (String) -> Unit, val press: (TvOrder) -> Unit, val address: (String) -> Unit, val forget: () -> Unit, val key: (String) -> Unit = {}, val page: (String) -> Unit = {})

@Composable
fun TvDeck(f: TvFace, a: TvActs, inset: Modifier, onBack: () -> Unit, wall: @Composable () -> Unit = {}) = Deck("Your TV", if (!f.known) "Not set up yet" else f.name.ifBlank { "Set up" } + if (f.paired) "" else ", apps not paired yet", tvGold, inset, onBack) {
    var typed by remember(f.waitingCode) { mutableStateOf("") }
    if (f.waitingCode) {
        ThreePanel(strong = true) {
            Text("Look at the TV: it's showing a code", color = J.text, fontSize = 18.sp, fontWeight = FontWeight.Light)
            Text("Say it to me, or type it here. Only this once.", color = J.text2, fontSize = 13.5.sp, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
            DeckField("", typed, { v -> typed = v.uppercase().filter { it.isLetterOrDigit() }.take(6) }, "4F2B9C", tint = tvGold, big = true)
            Spacer(Modifier.height(6.dp)); HoloButton("Pair", Modifier.fillMaxWidth(), tvGold) { if (typed.length >= 4) a.code(typed) }
        }
        Spacer(Modifier.height(12.dp))
    }
    if (f.choices.isNotEmpty()) {
        ThreePanel(strong = true) { Text("Which one is yours?", color = J.text, fontSize = 17.sp); f.choices.forEach { c -> Spacer(Modifier.height(8.dp)); HoloButton(c.label, Modifier.fillMaxWidth(), tvGold, filled = false) { a.choose(c.host) } } }
        Spacer(Modifier.height(12.dp))
    }
    if (!f.known && !f.waitingCode && f.choices.isEmpty()) ThreePanel {
        Text("Let me find your TV", color = J.text, fontSize = 20.sp, fontWeight = FontWeight.Light)
        Text("Turn the TV on and keep this phone on the same Wi-Fi. On a Sony, first open Settings, Network and Internet, Local network setup, IP control, and turn on Simple IP control.", color = J.text2, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 6.dp, bottom = 14.dp))
        HoloButton(if (f.busy) "Looking…" else "Find my TV", Modifier.fillMaxWidth(), tvGold, icon = JIcons.Tv) { if (!f.busy) a.find() }
    }
    if (f.line.isNotBlank()) Row(Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (f.busy || f.checking) { HoloRing(0.35f, tvGold, 26.dp, spinning = true); Spacer(Modifier.width(10.dp)) }
        Text(f.line, color = lerp(tvGold, Color.White, 0.6f), fontSize = 14.5.sp, lineHeight = 20.sp)
    }
    if (!f.known) { if (f.line.isBlank()) Spacer(Modifier.height(12.dp)); wall() }
    if (f.known) {
        PlayOnTv(f, a); Spacer(Modifier.height(14.dp))
        Remote(f, a)
        Spacer(Modifier.height(14.dp)); HoloButton(if (f.checking) "Testing…" else "Test my TV", Modifier.fillMaxWidth(), tvGold, icon = JIcons.Pulse) { if (!f.checking) a.test() }
    }
    if (f.checks.isNotEmpty()) {
        HoloSection("The test", tvGold)
        ThreePanel { f.checks.forEachIndexed { i, c -> HoloRise(i) { CheckLine(c.name, c.line, when (c.how) { TvCheck.How.GOOD -> J.ok; TvCheck.How.FIXED -> J.cyan; TvCheck.How.WEAK -> tvGold; TvCheck.How.BAD -> J.danger },
            when (c.fix) { TvNeed.PAIR -> "Pair"; TvNeed.SETUP -> "Find it"; TvNeed.TURN_ON, TvNeed.WIFI -> "Try again"; TvNeed.NOTHING -> null }) { when (c.fix) { TvNeed.PAIR -> a.pair(); TvNeed.SETUP -> a.find(); else -> a.test() } } } } }
    }
    // Under the remote, which is what the page is opened for once the TV is known.
    if (f.known) { Spacer(Modifier.height(14.dp)); wall() }
    HoloSection("Or just say it", tvGold)
    ThreePanel { Text("\u201CTurn on the TV\u201D, \u201Cvolume 20 on the TV\u201D, \u201Copen YouTube on the TV\u201D, \u201Cplay Naa Ready on the TV\u201D, \u201Cplay Stranger Things on Netflix on the TV\u201D, \u201Cplay this on the TV\u201D for what\u2019s on the phone, then \u201Cpause\u201D, \u201Cnext\u201D, \u201Cagain\u201D, \u201CTV off in 20 minutes\u201D. Tamil works too: \u201C\u0b9f\u0bbf\u0bb5\u0bbf \u0b86\u0ba9\u0bcd \u0baa\u0ba3\u0bcd\u0ba3\u0bc1\u201D, \u201CTV la Leo paattu podu\u201D, \u201CTV sound konjam kammi pannu\u201D.", color = J.text2, fontSize = 14.sp, lineHeight = 21.sp) }
    HoloSection("Finding exact titles", tvGold)
    ThreePanel {
        var k by remember(f.youtube) { mutableStateOf(f.youtube) }
        Text("With a free YouTube key I find the right video in under a second. Without one I search the web first, which is slower. The key gives 100 searches a day and costs nothing.", color = J.text2, fontSize = 13.5.sp, lineHeight = 19.sp)
        Text("1. Open the Google page below and sign in.\n2. Press Enable for YouTube Data API v3.\n3. Under Credentials, press Create credentials, then API key, and copy it here.", color = J.text2, fontSize = 13.5.sp, lineHeight = 21.sp, modifier = Modifier.padding(vertical = 8.dp))
        DeckField("YouTube key", k, { k = it.trim() }, "AIza…", secret = true, tint = tvGold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState())) {
            HoloChip("Open the Google page", tint = tvGold) { a.page("https://console.cloud.google.com/apis/library/youtube.googleapis.com") }
            if (k.isNotBlank() || f.youtube.isNotBlank()) HoloChip(if (k.isBlank()) "Remove the key" else "Save and try it", true, tvGold) { a.key(k) }
        }
        if (f.youtubeLine.isNotBlank()) Text(f.youtubeLine, color = J.text, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 8.dp))
    }
    HoloSection("Set up by hand", tvGold)
    ThreePanel {
        var at by remember(f.address) { mutableStateOf(f.address) }
        Text("Only if I can't find it by myself. The address is on the TV under Settings, Network and Internet, Network status.", color = J.text2, fontSize = 13.sp, lineHeight = 18.sp)
        DeckField("TV address", at, { at = it.trim() }, "192.168.1.40", tint = tvGold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState())) {
            HoloChip("Use this address", tint = tvGold) { if (at.isNotBlank()) a.address(at) }
            if (f.known) { HoloChip("Find it again", tint = tvGold, onClick = a.find); HoloChip("Forget this TV", tint = J.danger, onClick = a.forget) }
        }
    }
}

@Composable
private fun CheckLine(name: String, line: String, tint: Color, fix: String?, onFix: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(tint, CircleShape)); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) { Text(name, color = J.text, fontSize = 15.sp); Text(line, color = J.text2, fontSize = 13.sp, lineHeight = 18.sp) }
        if (fix != null) { Spacer(Modifier.width(10.dp)); HoloChip(fix, true, tint, onClick = onFix) }
    }
}

/** 3.5.0: a title typed instead of said, what the phone is playing, and how the last one went. */
@Composable
private fun PlayOnTv(f: TvFace, a: TvActs) = ThreePanel(strong = true) {
    var what by remember { mutableStateOf("") }; var how by remember { mutableStateOf(false) }
    DeckField("Play on the TV", what, { what = it }, "A song, film or channel", tint = tvGold)
    Row(Modifier.fillMaxWidth().padding(top = 4.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HoloChip("Play", what.isNotBlank(), tvGold) { if (what.isNotBlank()) a.press(TvOrder("watch", what.trim().replace(Regex("""\s+on\s+(netflix|prime video|prime|jio ?hotstar|hotstar|sony ?liv|zee ?5|sun ?nxt|youtube)$""", RegexOption.IGNORE_CASE), "|$1"))) }
        HoloChip("What\u2019s on my phone", tint = tvGold) { a.press(TvOrder("watch", com.jithish.jarvis.core.TvWish.PHONE)) }
        if (f.trail.isNotEmpty()) HoloChip(if (how) "Hide the steps" else "How it went", how, tvGold) { how = !how }
    }
    if (how) Column(Modifier.padding(top = 10.dp)) { f.trail.forEach { Text(it, color = J.text2, fontSize = 13.sp, lineHeight = 19.sp) } }
}

@Composable
private fun Remote(f: TvFace, a: TvActs) = ThreePanel(strong = true) {
    @Composable fun key(label: String, say: String, m: Modifier = Modifier, icon: ImageVector? = null, tint: Color = tvGold, order: TvOrder) = Box(m.height(52.dp).springClick { a.press(order) }.clip(RoundedCornerShape(16.dp)).background(Color(0xCC0A1624)).border(1.dp, tint.copy(alpha = 0.32f), RoundedCornerShape(16.dp)).semantics { contentDescription = say }, contentAlignment = Alignment.Center) {
        if (icon != null) Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp)) else Text(label, color = J.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
    }
    val gap = Arrangement.spacedBy(9.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = gap) { key("", "TV on", Modifier.weight(1f), JIcons.Power, J.ok, TvOrder("on")); key("Off", "TV off", Modifier.weight(1f), order = TvOrder("off")); key("Input", "Next input", Modifier.weight(1f), order = TvOrder("input", "next")); key("Mute", "Mute the TV", Modifier.weight(1f), order = TvOrder("mute")) }
    Spacer(Modifier.height(9.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = gap) {
        Column(Modifier.weight(1f), verticalArrangement = gap) { key("Vol +", "TV volume up", Modifier.fillMaxWidth(), order = TvOrder("volume", "up")); key("Vol \u2212", "TV volume down", Modifier.fillMaxWidth(), order = TvOrder("volume", "down")); key("Back", "TV back", Modifier.fillMaxWidth(), order = TvOrder("back")) }
        Column(Modifier.weight(2f), verticalArrangement = gap) {
            key("\u25B2", "Up", Modifier.fillMaxWidth(), order = TvOrder("up"))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = gap) { key("\u25C0", "Left", Modifier.weight(1f), order = TvOrder("left")); key("OK", "OK", Modifier.weight(1.2f), order = TvOrder("ok")); key("\u25B6", "Right", Modifier.weight(1f), order = TvOrder("right")) }
            key("\u25BC", "Down", Modifier.fillMaxWidth(), order = TvOrder("down"))
        }
        Column(Modifier.weight(1f), verticalArrangement = gap) { key("Home", "TV home", Modifier.fillMaxWidth(), order = TvOrder("home")); key("\u25B6 \u2016", "Play or pause", Modifier.fillMaxWidth(), order = TvOrder("play_pause")); key("Menu", "TV menu", Modifier.fillMaxWidth(), order = TvOrder("menu")) }
    }
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("YouTube", "Netflix", "Prime Video", "JioHotstar", "Spotify").forEach { n -> HoloChip(n, tint = tvGold) { a.press(TvOrder("open_app", n)) } } }
    if (f.said.isNotBlank()) Text(f.said, color = J.text2, fontSize = 13.5.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp))
}

// ---------- the owner's other apps ----------

data class AppFace(
    val id: String, val name: String, val can: String, /** Null while nothing has been tried. */ val ok: Boolean?, val line: String, val busy: Boolean = false, val how: String = "",
    val steps: List<String> = emptyList(), val cost: String = "", val honest: String = "", val page: String = "", /** What to paste: label to what's there now. */ val boxes: List<Pair<String, String>> = emptyList(),
    val signIn: Boolean = false, val allow: Boolean = false, val on: Boolean = true, val removable: Boolean = false, val tools: List<String> = emptyList(),
    // 3.2.0
    /** What it runs on: a plan, a free account, the app on this phone. */
    val uses: String = "", /** The words on its one button; empty when there's nothing left to press. */ val start: String = "", /** The way with a key, folded away. */ val keySteps: List<String> = emptyList(), val plan: PlanUse? = null, val out: String = "Remove",
)

/** The ChatGPT plan on its card. */
data class PlanUse(val model: String, val models: List<Pair<String, String>>, val used: Int, val cap: Int, val unasked: Boolean, val welcome: Boolean = false)

class AppActs(val box: (String, Int, String) -> Unit, val check: (String) -> Unit, val signIn: (String) -> Unit, val allow: () -> Unit, val page: (String) -> Unit, val switch: (String, Boolean) -> Unit, val remove: (String) -> Unit, val add: (String, String, String) -> Unit,
    val start: (String) -> Unit = {}, val model: (String) -> Unit = {}, val cap: (Int) -> Unit = {}, val unasked: (Boolean) -> Unit = {}, val seen: () -> Unit = {})

@Composable
fun AppsDeck(apps: List<AppFace>, adding: String, a: AppActs, inset: Modifier, open: String = "", onBack: () -> Unit) = Deck("Connections", "${apps.count { it.ok == true || it.ok == null && it.how.isNotBlank() }} of ${apps.size} ready", J.teal, inset, onBack) {
    var shown by remember { mutableStateOf(open) }
    Text("One button each, using the plans and accounts you already have. Then just say it: \u201Cadd lunch with Ravi to my calendar at 1\u201D, \u201Cask ChatGPT for a caption\u201D, \u201Cmake a poster in Canva\u201D.", color = J.text2, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(4.dp, 4.dp, 4.dp, 14.dp))
    apps.forEachIndexed { i, x -> HoloRise(i) { AppCardView(x, shown == x.id, a) { shown = if (shown == x.id) "" else x.id } }; Spacer(Modifier.height(10.dp)) }
    HoloSection("Add another service", J.teal)
    ThreePanel {
        var name by remember { mutableStateOf("") }; var at by remember { mutableStateOf("") }; var key by remember { mutableStateOf("") }
        Text("Any service with an MCP address works, like the ones Claude and ChatGPT connect to. If it only lets in apps it has approved itself, I'll say so.", color = J.text2, fontSize = 13.5.sp, lineHeight = 19.sp)
        DeckField("Its name", name, { name = it.take(30) }, "Notion", tint = J.teal); DeckField("MCP address", at, { at = it.trim() }, "https://mcp.example.com/mcp", tint = J.teal); DeckField("Key, if it gave you one", key, { key = it.trim() }, "Leave empty to sign in", secret = true, tint = J.teal)
        Spacer(Modifier.height(8.dp)); HoloButton("Add it", Modifier.fillMaxWidth(), J.teal, filled = false, icon = JIcons.Plus) { if (at.isNotBlank()) { a.add(name, at, key); name = ""; at = ""; key = "" } }
        if (adding.isNotBlank()) Text(adding, color = J.amber, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun AppCardView(x: AppFace, open: Boolean, a: AppActs, onTap: () -> Unit) = ThreePanel(strong = open) {
    val tint = when { !x.on -> J.text3; x.ok == true -> J.ok; x.ok == false -> J.amber; x.how.isNotBlank() -> J.ok; else -> J.text3 }
    val ready = tint == J.ok
    Row(Modifier.fillMaxWidth().plainClick(onTap), verticalAlignment = Alignment.CenterVertically) {
        AppMark(x.name, tint); Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(x.name, color = J.text, fontSize = 17.sp)
            Text(if (x.busy) x.line.ifBlank { "Checking…" } else if (!x.on) "Switched off" else x.line.ifBlank { x.how.ifBlank { x.uses.ifBlank { "Not connected" } } }, color = if (x.ok == false && x.on) J.amber else J.text2, fontSize = 13.sp, lineHeight = 17.sp, maxLines = if (open) 6 else 2, overflow = TextOverflow.Ellipsis)
        }
        if (x.busy) HoloRing(0.35f, J.teal, 24.dp, spinning = true) else Text(if (open) "Close" else if (ready) "Open" else "Connect", color = J.teal, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
    }
    AnimatedVisibility(open) { Column(Modifier.padding(top = 14.dp)) {
        if (x.plan?.welcome == true) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(J.ok.copy(alpha = 0.12f)).border(1.dp, J.ok.copy(alpha = 0.45f), RoundedCornerShape(16.dp)).padding(14.dp)) {
                Text("You're using your ChatGPT plan", color = J.text, fontSize = 16.sp); Text("What JARVIS asks counts towards your plan's weekly use.", color = J.text2, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 3.dp, bottom = 9.dp)); HoloChip("Got it", true, J.ok, onClick = a.seen)
            }
            Spacer(Modifier.height(12.dp))
        }
        Text(x.can, color = J.text, fontSize = 14.5.sp, lineHeight = 20.sp)
        if (x.uses.isNotBlank()) Fact2("Uses", x.uses); if (x.cost.isNotBlank()) Fact2("Costs", x.cost)
        if (x.honest.isNotBlank()) Text(x.honest, color = J.text2, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp))
        val plain = x.keySteps.isEmpty()
        if (x.steps.isNotEmpty() && !ready) x.steps.forEachIndexed { i, s -> Row(Modifier.padding(top = 9.dp)) { if (x.steps.size > 1) Text("${i + 1}", color = J.teal, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(20.dp)); Text(s, color = J.text, fontSize = 14.sp, lineHeight = 19.sp) } }
        if (x.start.isNotBlank()) { Spacer(Modifier.height(13.dp)); HoloButton(x.start, Modifier.fillMaxWidth(), J.teal, filled = !ready) { if (!x.busy) a.start(x.id) } }
        if (x.start == "Continue with ChatGPT") Text("By continuing you accept OpenAI's terms for using your plan in other apps. The button opens OpenAI's page.", color = J.text3, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 7.dp))
        x.plan?.let { PlanPart(it, a) }
        if (plain) KeyBoxes(x, a)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (x.allow && x.start.isBlank()) HoloChip("Allow", true, J.teal, onClick = a.allow)
            if (x.signIn) HoloChip("Sign in", true, J.teal) { a.signIn(x.id) }
            HoloChip("Check it", tint = J.teal) { a.check(x.id) }
            HoloChip(if (x.on) "Switch off" else "Switch on", tint = J.text2) { a.switch(x.id, !x.on) }
            if (x.removable) HoloChip(x.out, tint = J.danger) { a.remove(x.id) }
        }
        if (!plain) {
            var more by remember(x.id) { mutableStateOf(false) }
            Text(if (more) "Hide advanced" else "Advanced: use a key instead", color = J.text3, fontSize = 13.sp, modifier = Modifier.plainClick { more = !more }.padding(top = 14.dp, bottom = 4.dp))
            AnimatedVisibility(more) { Column { x.keySteps.forEachIndexed { i, s -> Row(Modifier.padding(top = 8.dp)) { Text("${i + 1}", color = J.text3, fontSize = 13.sp, modifier = Modifier.width(18.dp)); Text(s, color = J.text2, fontSize = 13.sp, lineHeight = 18.sp) } }; KeyBoxes(x, a) } }
        }
        if (x.tools.isNotEmpty()) Text("Can do: ${x.tools.joinToString(", ")}", color = J.text3, fontSize = 12.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 10.dp), maxLines = 5, overflow = TextOverflow.Ellipsis)
    } }
}

@Composable
private fun Fact2(name: String, value: String) = Row(Modifier.padding(top = 8.dp)) { Text(name, color = J.teal, fontSize = 13.sp, modifier = Modifier.width(48.dp)); Text(value, color = J.text2, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f)) }

@Composable
private fun KeyBoxes(x: AppFace, a: AppActs) {
    if (x.page.isNotBlank() && x.boxes.isNotEmpty()) { Spacer(Modifier.height(10.dp)); HoloChip("Open the page", tint = J.teal, icon = JIcons.Share) { a.page(x.page) } }
    x.boxes.forEachIndexed { i, (label, value) -> var v by remember(x.id, label) { mutableStateOf(value) }; DeckField(label, v, { v = it.trim(); a.box(x.id, i, v) }, "Paste it here", secret = true, tint = J.teal) }
}

@Composable
private fun PlanPart(p: PlanUse, a: AppActs) = Column(Modifier.padding(top = 12.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(8.dp).background(J.ok, CircleShape)); Spacer(Modifier.width(8.dp)); Text("Using ChatGPT plan", color = J.text, fontSize = 14.sp, modifier = Modifier.weight(1f)); HoloChip("Manage usage", tint = J.teal, icon = JIcons.Share) { a.page(com.jithish.jarvis.core.ChatGptPlan.USAGE) } }
    Text("${p.used} ${if (p.used == 1) "request" else "requests"} from JARVIS this week" + if (p.cap > 0) ", of ${p.cap} you allow" else "", color = J.text2, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
    if (p.models.size > 1) { Text("Model for talking", color = J.text2, fontSize = 12.sp, modifier = Modifier.padding(top = 11.dp, bottom = 6.dp)); Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { p.models.forEach { (slug, name) -> HoloChip(name, slug == p.model, J.teal) { a.model(slug) } } } }
    Text("Most requests a week", color = J.text2, fontSize = 12.sp, modifier = Modifier.padding(top = 11.dp, bottom = 6.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(200, 500, 1500, 0).forEach { n -> HoloChip(if (n == 0) "No limit" else "$n", n == p.cap, J.teal) { a.cap(n) } } }
    DeckSwitch("Things I start by myself", "Off: your plan is used only when you ask for something.", p.unasked, J.teal, a.unasked)
}

/** The app's first letter in a lit tile; the services' own logos aren't JARVIS's to draw. */
@Composable
private fun AppMark(name: String, tint: Color) = Box(Modifier.size(44.dp).clip(RoundedCornerShape(13.dp)).background(tint.copy(alpha = 0.14f)).border(1.dp, tint.copy(alpha = 0.6f), RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) { Text(name.take(1).uppercase(), color = lerp(tint, Color.White, 0.55f), fontSize = 20.sp, fontWeight = FontWeight.Light) }

// ---------- what JARVIS knows ----------

data class KnowFace(val name: String, val facts: List<Fact> = emptyList(), val people: List<PersonNote> = emptyList(), val seen: List<Insight.Line> = emptyList(), val chats: Int = 0, val learn: Boolean = true, val talks: Boolean = true, val routines: List<Pair<String, String>> = emptyList(), val listening: String? = null)

class KnowActs(val edit: (Long, String) -> Unit, val right: (Long) -> Unit, val forget: (Long) -> Unit, val person: (String) -> Unit, val tell: () -> Unit, val add: (String) -> Unit, val learn: (Boolean) -> Unit, val talks: (Boolean) -> Unit, val routine: (String) -> Unit, val chats: () -> Unit, val all: () -> Unit)

@Composable
fun KnowDeck(f: KnowFace, a: KnowActs, inset: Modifier, onBack: () -> Unit) = Deck("What I know about you", "Encrypted, on this phone only", J.violet, inset, onBack) {
    ThreePanel(strong = true) {
        Text(f.listening ?: if (f.facts.isEmpty() && f.people.isEmpty()) "I'm only getting to know you" else "Tell me more, or put me right", color = J.text, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Light)
        Text("Say who matters to you, what you like, how you want things done. I pick it up as we talk, too.", color = J.text2, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 5.dp, bottom = 12.dp))
        HoloButton("Tell me something", Modifier.fillMaxWidth(), J.violet, icon = JIcons.Mic, onClick = a.tell)
        var typed by remember { mutableStateOf("") }
        DeckField("", typed, { typed = it.take(200) }, "Or type it, like: I like filter coffee", tint = J.violet)
        if (typed.isNotBlank()) HoloChip("Keep it", true, J.violet) { a.add(typed); typed = "" }
    }
    val groups = listOf("way" to "How you like things done", "about" to "About you", "like" to "What you like", "habit" to "Your habits", "fact" to "Also good to know")
    for ((kind, title) in groups) {
        val l = f.facts.filter { (if (groups.any { g -> g.first == it.kind }) it.kind else "fact") == kind }; if (l.isEmpty()) continue
        HoloSection(title, J.violet); ThreePanel { l.asReversed().forEach { FactLine(it, a) } }
    }
    if (f.people.isNotEmpty()) { HoloSection("Your people", J.violet); ThreePanel { f.people.forEach { p -> Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        AppMark(p.name, J.violet); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) { Text(p.name, color = J.text, fontSize = 15.5.sp); listOf(p.relation, p.note, p.birthday.takeIf { it.isNotBlank() }?.let { "birthday ${monthDay(it)}" }.orEmpty()).filter { it.isNotBlank() }.joinToString(", ").takeIf { it.isNotBlank() }?.let { Text(it, color = J.text2, fontSize = 13.sp, lineHeight = 17.sp) } }
        Cross("Forget ${p.name}") { a.person(p.name) } } } } }
    if (f.seen.isNotEmpty()) { HoloSection("What I've noticed", J.violet); ThreePanel { f.seen.forEach { l -> Column(Modifier.padding(vertical = 6.dp)) { Text(l.title, color = lerp(J.violet, Color.White, 0.5f), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold); Text(l.text, color = J.text, fontSize = 15.sp, lineHeight = 20.sp) } } } }
    if (f.routines.isNotEmpty()) { HoloSection("Routines I offer you", J.violet); ThreePanel { f.routines.forEach { (key, words) -> Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) { Text(words, color = J.text, fontSize = 15.sp, modifier = Modifier.weight(1f)); Cross("Don't offer: $words") { a.routine(key) } } } } }
    HoloSection("Yours to decide", J.violet)
    ThreePanel {
        DeckSwitch("Learn as we talk", "I keep lasting things you say about yourself. Never health, money, faith or politics.", f.learn, J.violet, a.learn)
        if (f.learn) DeckSwitch("Look back over our talks", "Now and then my cloud brain reads our recent talks for more. It marks what it isn't sure of.", f.talks, J.violet, a.talks)
        Text(if (f.chats == 0) "No past talks are kept." else "I remember ${f.chats} of our recent exchanges. Private ones are never kept.", color = J.text2, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp, bottom = 10.dp))
        var sure by remember { mutableStateOf(false) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) { if (f.chats > 0) HoloChip("Forget our talks", tint = J.danger, onClick = a.chats); HoloChip(if (sure) "Yes, forget everything" else "Forget everything", sure, J.danger) { if (sure) a.all(); sure = !sure } }
    }
}

private fun monthDay(md: String) = runCatching { java.time.MonthDay.parse("--$md").format(java.time.format.DateTimeFormatter.ofPattern("d MMMM", java.util.Locale.ENGLISH)) }.getOrDefault(md)

@Composable
internal fun Cross(what: String, onClick: () -> Unit) = Box(Modifier.size(42.dp).springClick(onClick).semantics { contentDescription = what }, contentAlignment = Alignment.Center) { Text("\u00D7", color = J.text2, fontSize = 20.sp) }

@Composable
private fun FactLine(x: Fact, a: KnowActs) {
    var edit by remember(x.id) { mutableStateOf(false) }; var v by remember(x.id, x.text) { mutableStateOf(x.text) }
    if (edit) { DeckField("", v, { v = it.take(240) }, tint = J.violet); Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) { HoloChip("Save", true, J.violet) { a.edit(x.id, v); edit = false }; HoloChip("Cancel", tint = J.text2) { v = x.text; edit = false } }; return }
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).plainClick { edit = true }.padding(vertical = 6.dp)) { Text(x.text, color = J.text, fontSize = 15.5.sp, lineHeight = 20.sp); if (x.source == "noticed") Text("I worked this out. Is it right?", color = J.amber, fontSize = 12.5.sp) }
        if (x.source == "noticed") HoloChip("Yes", tint = J.ok) { a.right(x.id) }
        Cross("Forget: ${x.text}") { a.forget(x.id) }
    }
}

// ---------- the check-up ----------

data class CheckFace(val name: String, val ok: Boolean, val line: String, val fix: String, val must: Boolean)

@Composable
fun CheckDeck(list: List<CheckFace>, pay: Boolean, erase: Boolean, reach: Boolean, brain: String, inset: Modifier, onBack: () -> Unit, onFix: (String) -> Unit, onAsk: (String, Boolean) -> Unit, onBrain: () -> Unit, onAppInfo: () -> Unit, did: List<com.jithish.jarvis.core.Proof> = emptyList()) = Deck("Check-up", "What I can do, and what's in the way", J.cyan, inset, onBack) {
    val must = list.filter { it.must }; val good = must.count { it.ok }; val all = good == must.size
    ThreePanel(strong = true) { Row(verticalAlignment = Alignment.CenterVertically) {
        HoloRing(good / must.size.coerceAtLeast(1).toFloat(), if (all) J.ok else J.amber, 78.dp, spinning = false) { Text("$good/${must.size}", color = J.text, fontSize = 17.sp) }
        Spacer(Modifier.width(16.dp)); Text(if (all) "Everything I need is on. Ask me for anything." else must.first { !it.ok }.line, color = J.text, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.weight(1f))
    } }
    Spacer(Modifier.height(12.dp))
    ThreePanel { list.sortedBy { it.ok }.forEach { c -> CheckLine(c.name, c.line, if (c.ok) J.ok else if (c.must) J.danger else tvGold, if (c.ok) null else "Fix") { onFix(c.fix) } } }
    if (did.isNotEmpty()) {
        HoloSection("What I did, and checked")
        ThreePanel { did.take(6).forEach { d -> CheckLine(d.what, when (d.how) { com.jithish.jarvis.core.Checked.YES -> "Done. I looked, and it took."; com.jithish.jarvis.core.Checked.FIXED -> "Done, after ${d.note.ifBlank { "a second try" }}."; com.jithish.jarvis.core.Checked.NO -> "Not done: ${d.note.ifBlank { "it didn't take" }}."; else -> "Done, but the phone gives me no way to see it." }, when (d.how) { com.jithish.jarvis.core.Checked.YES -> J.ok; com.jithish.jarvis.core.Checked.FIXED -> J.cyan; com.jithish.jarvis.core.Checked.NO -> J.danger; else -> J.text3 }, null) {} } }
    }
    HoloSection("When I still ask you first")
    ThreePanel {
        Text("Everything you ask for, I just do. These are the exceptions, one quick yes each.", color = J.text2, fontSize = 13.5.sp, lineHeight = 19.sp)
        DeckSwitch("Paying", "Orders, bookings, recharges, transfers.", pay) { onAsk("pay", it) }
        DeckSwitch("Deleting for good", "Things that can't be brought back.", erase) { onAsk("erase", it) }
        DeckSwitch("Sending and calling", "Off: messages go and calls ring as soon as you say so.", reach) { onAsk("reach", it) }
        Text("Passwords, card numbers and one-time codes stay yours to type, always. What I read on a screen or in a message never starts anything; only your own words do.", color = J.text3, fontSize = 12.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp))
    }
    HoloSection("Test my brain")
    ThreePanel { HoloButton("Ask it something", Modifier.fillMaxWidth(), filled = false, icon = JIcons.Pulse, onClick = onBrain); if (brain.isNotBlank()) Text(brain, color = J.text2, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 10.dp)) }
    HoloSection("If Android says \u201Crestricted setting\u201D")
    ThreePanel { Text("Open App info, tap the three dots at the top right, choose \u201CAllow restricted settings\u201D, then come back and tap Fix again. Android asks this once for apps installed from a file.", color = J.text2, fontSize = 13.5.sp, lineHeight = 19.sp); Spacer(Modifier.height(10.dp)); HoloChip("Open App info", onClick = onAppInfo) }
}
