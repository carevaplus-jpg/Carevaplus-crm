package com.jithish.jarvis.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

import com.jithish.jarvis.core.DailyRoutine
import com.jithish.jarvis.core.Mission
import com.jithish.jarvis.core.MissionStage
import com.jithish.jarvis.core.StepState
import com.jithish.jarvis.core.StudioKind
import com.jithish.jarvis.core.StudioLook

/*
 * 2.0.0: the home deck, the 3D studio, missions and the reminder screen, as plain pictures of what
 * they are given. The files beside this one connect them to the real JARVIS.
 */

// ---------- home ----------

data class HomeLook(
    val mood: HoloMood, val level: Float, val tint: Color, val brain: String, val word: String, val caption: String, val hearing: Boolean, val clock: String, val day: String,
    val notice: String? = null, val hints: List<String> = emptyList(), val mission: Mission? = null, val file: String? = null,
)

@Composable
fun HomeDeck(
    v: HomeLook, inset: Modifier, left: List<DockItem>, right: List<DockItem>, onTalk: () -> Unit, onSettings: () -> Unit, onHint: (String) -> Unit, onMission: () -> Unit,
    onFile: () -> Unit = {}, onDismiss: () -> Unit = {}, dock: Boolean = true, touch: Modifier = Modifier, doors: List<DockItem> = emptyList(), extra: @Composable ColumnScope.() -> Unit = {},
) {
    val clock = frameClock(calm = v.mood == HoloMood.Calm); val model = remember { HoloModel(460, plates = true) }; val eye = remember { Eye() }; val pose = livePose(v.mood, v.level, v.tint)
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF020409)).then(touch)) {
        val tall = maxHeight; val wide = maxWidth; val short = tall < 660.dp
        val radius = min(wide.value * 0.205f, tall.value * (if (short) 0.095f else 0.112f)); val at = if (short) 0.32f else 0.355f
        Canvas(Modifier.fillMaxSize()) {
            val t = clock.value; val p = pose(); val c = Offset(size.width / 2, size.height * at); val r = radius.dp.toPx()
            roomLight(t, p.tint, 0.8f); holoFloor(t, p.tint, c, r * 1.12f, p.energy); holoCore(model, eye, t, p, c, r, detail = true)
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99020409), Color(0xD9020409)), size.height * 0.60f, size.height), Offset(0f, size.height * 0.60f), Size(size.width, size.height * 0.40f))
        }
        Column(Modifier.fillMaxSize().then(inset).padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("J.A.R.V.I.S.", color = J.text.copy(alpha = 0.9f), fontSize = if (wide < 350.dp) 13.sp else 15.sp, letterSpacing = if (wide < 350.dp) 2.5.sp else 4.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 3.dp)) {
                        val ok = v.brain != "NO BRAIN SET"
                        Box(Modifier.size(6.dp).background(if (ok) J.ok else J.amber, CircleShape)); Spacer(Modifier.width(6.dp))
                        Text(v.brain, color = J.text2, fontSize = 10.5.sp, letterSpacing = 1.2.sp, maxLines = 1, softWrap = false)
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(v.clock, color = J.text.copy(alpha = 0.9f), fontSize = 15.sp, fontWeight = FontWeight.Light, maxLines = 1, softWrap = false)
                    Text(v.day, color = J.text2, fontSize = 10.5.sp, maxLines = 1, softWrap = false)
                }
                if (dock) { Spacer(Modifier.width(12.dp)); HoloIconButton(JIcons.Tune, "Settings", onSettings) }
            }
            // The core is drawn in this space.
            Spacer(Modifier.height(tall * (if (short) 0.455f else 0.50f) - 30.dp))
            Text(v.word.uppercase(), color = v.tint, fontSize = 11.5.sp, letterSpacing = 3.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.height(18.dp))
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).padding(top = 6.dp), contentAlignment = Alignment.TopCenter) {
                val space = maxHeight
                val shown by animateFloatAsState(if (v.caption.isNotBlank()) 1f else 0f, tween(if (v.caption.isNotBlank()) 250 else 600), label = "caption")
                var last by remember { mutableStateOf("") }; if (v.caption.isNotBlank()) last = v.caption
                Text(if (v.hearing) "\u201C$last\u201D" else last, color = if (v.hearing) lerp(v.tint, Color.White, 0.6f) else J.text, fontSize = if (short || last.length > 90) 16.5.sp else 20.sp, lineHeight = if (short || last.length > 90) 22.sp else 27.sp, textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Light, modifier = Modifier.alpha(shown))
                if (shown < 0.05f && v.mood == HoloMood.Calm && v.hints.isNotEmpty() && space > 70.dp) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Tap to talk, or try", color = J.text2, fontSize = 13.sp)
                    Spacer(Modifier.height(10.dp))
                    v.hints.chunked(2).take(if (space < 126.dp) 1 else 2).forEach { pair -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) { pair.forEach { h -> HoloChip(h, tint = v.tint) { onHint(h) } } } }
                }
            }
            v.mission?.let { m -> MissionStrip(m, onMission); Spacer(Modifier.height(10.dp)) }
            v.file?.let { f -> Row(Modifier.fillMaxWidth().springClick(onFile).glass(RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(JIcons.Page, null, tint = J.cyan, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(10.dp)); Text(f, color = J.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); Text("Open", color = J.cyan, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                Spacer(Modifier.height(10.dp)) }
            v.notice?.let { n -> Row(Modifier.fillMaxWidth().glass(RoundedCornerShape(16.dp)).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(n, color = J.amber, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
                Box(Modifier.size(44.dp).springClick(onDismiss).semantics { contentDescription = "Dismiss" }, contentAlignment = Alignment.Center) { Text("\u00D7", color = J.text2, fontSize = 20.sp) } }
                Spacer(Modifier.height(10.dp)) }
            extra()
            // 3.1.0: a second row, where the screen is tall enough for both; the same pages are under Settings.
            if (dock && doors.isNotEmpty()) { (if (tall < 720.dp || v.caption.length > 70) listOf(doors.take(4)) else listOf(doors.take(4), doors.drop(4))).filter { it.isNotEmpty() }.forEach { row -> if (row.size <= 4) Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { row.forEach { d -> DoorTile(d, v.tint, Modifier.weight(1f)) } }
                // More than four slide sideways, with the next one peeping in.
                else androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 8.dp)) { val one = (maxWidth - 24.dp) / 4.35f; Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { row.forEach { d -> DoorTile(d, v.tint, Modifier.width(one)) } } } }; Spacer(Modifier.height(4.dp)) }
            if (dock) HoloDock(left, right, v.mood != HoloMood.Calm, v.tint, if (v.mood == HoloMood.Calm) JIcons.Mic else JIcons.Stop, onTalk)
            Spacer(Modifier.height(if (short) 8.dp else 14.dp))
        }
    }
}

/** A running mission, in one line on the home screen. */
@Composable
fun MissionStrip(m: Mission, onClick: () -> Unit) {
    val now = m.steps.firstOrNull { it.state == StepState.Working }?.title ?: missionWord(m.stage)
    Row(Modifier.fillMaxWidth().springClick(onClick).glass(RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        HoloRing(m.progress, J.violet, 34.dp, spinning = m.running); Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(m.goal, color = J.text, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(now, color = J.text2, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (m.steps.isNotEmpty()) Text("${m.done}/${m.steps.size}", color = J.violet, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun missionWord(s: MissionStage) = when (s) { MissionStage.Planning -> "Planning"; MissionStage.Working -> "Working"; MissionStage.Checking -> "Checking the work"; MissionStage.Done -> "Done"; MissionStage.Stopped -> "Stopped"; MissionStage.Failed -> "Couldn't start" }

/** 3.0.0: one small door on the home screen: its picture and one word, all four side by side. */
@Composable
private fun DoorTile(d: DockItem, tint: Color, modifier: Modifier) = Row(modifier.height(46.dp).springClick(d.onClick).clip(RoundedCornerShape(15.dp)).background(tint.copy(alpha = 0.09f)).border(1.dp, tint.copy(alpha = 0.34f), RoundedCornerShape(15.dp)).semantics { contentDescription = d.description }, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
    Icon(d.icon, null, tint = lerp(tint, Color.White, 0.5f), modifier = Modifier.size(16.dp)); Spacer(Modifier.width(5.dp))
    Text(d.label, color = J.text, fontSize = 12.sp, letterSpacing = 0.sp, maxLines = 1, softWrap = false)
}

// ---------- missions and routines ----------

@Composable
fun MissionDeck(
    missions: List<Mission>, routines: List<DailyRoutine>, inset: Modifier, onBack: () -> Unit, onStart: () -> Unit, onExample: (String) -> Unit, onStop: () -> Unit, onForget: (Long) -> Unit,
    onRoutine: (Long, Boolean) -> Unit, onRemoveRoutine: (Long) -> Unit, onAddRoutine: () -> Unit, laters: List<Triple<Long, String, String>> = emptyList(), onRemoveLater: (Long) -> Unit = {},
) {
    HoloRoom(J.violet) {
        Column(Modifier.fillMaxSize().then(inset).padding(horizontal = 18.dp).verticalScroll(rememberScrollState())) {
            HoloTop("Missions", "Big jobs, planned and checked", onBack, tint = J.violet)
            val live = missions.firstOrNull { it.running }
            if (live != null) MissionCard(live, onStop, null, first = true)
            else Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp)).padding(18.dp)) {
                Text("Give me a big job. I plan it, do it step by step and check it.", color = J.text, fontSize = 15.sp, lineHeight = 21.sp)
                Spacer(Modifier.height(14.dp)); HoloButton("Tell me the job", Modifier.fillMaxWidth(), J.violet, icon = JIcons.Mic, onClick = onStart)
                Spacer(Modifier.height(12.dp)); Text("Or try one of these", color = J.text2, fontSize = 12.5.sp); Spacer(Modifier.height(8.dp))
                for (e in listOf("Compare three phones under \u20B920,000 and save it as a PDF", "Plan my day from my calendar, the weather and my messages")) Text(e, color = lerp(J.violet, Color.White, 0.5f), fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.fillMaxWidth().springClick { onExample(e) }.padding(vertical = 9.dp))
            }
            val past = missions.filterNot { it.running }
            if (past.isNotEmpty()) { HoloSection("Finished", J.violet); past.forEachIndexed { i, m -> HoloRise(i) { MissionCard(m, null, { onForget(m.id) }, first = i == 0 && live == null) }; Spacer(Modifier.height(10.dp)) } }
            if (laters.isNotEmpty()) { HoloSection("Coming up", J.cyan); Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp)).padding(horizontal = 18.dp, vertical = 12.dp)) {
                laters.forEach { (id, at, ask) -> Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(at, color = J.cyan, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold); Text(ask, color = J.text, fontSize = 15.sp, lineHeight = 20.sp) }
                    Box(Modifier.size(44.dp).springClick { onRemoveLater(id) }.semantics { contentDescription = "Don't do: $ask" }, contentAlignment = Alignment.Center) { Text("\u00D7", color = J.text2, fontSize = 20.sp) }
                } } } }
            HoloSection("Daily routines", J.teal)
            Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp)).padding(horizontal = 18.dp, vertical = 12.dp)) {
                if (routines.isEmpty()) Text("Nothing yet. Say \u201Cevery morning at 8, tell me the weather and my day\u201D.", color = J.text2, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(vertical = 6.dp))
                routines.forEach { r -> Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).alpha(if (r.on) 1f else 0.5f)) { Text("${r.clock}  \u00B7  ${r.when_}", color = J.teal, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold); Text(r.ask, color = J.text, fontSize = 15.sp, lineHeight = 20.sp) }
                    HoloChip(if (r.on) "On" else "Off", r.on, J.teal) { onRoutine(r.id, !r.on) }
                    Box(Modifier.size(44.dp).springClick { onRemoveRoutine(r.id) }.semantics { contentDescription = "Remove routine ${r.ask}" }, contentAlignment = Alignment.Center) { Text("\u00D7", color = J.text2, fontSize = 20.sp) }
                } }
                Spacer(Modifier.height(6.dp)); HoloButton("Add a routine", Modifier.fillMaxWidth(), J.teal, filled = false, icon = JIcons.Mic, onClick = onAddRoutine); Spacer(Modifier.height(6.dp))
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun MissionCard(m: Mission, onStop: (() -> Unit)?, onForget: (() -> Unit)?, first: Boolean) {
    var open by remember(m.id) { mutableStateOf(first) }
    val tint = when (m.stage) { MissionStage.Done -> J.ok; MissionStage.Failed, MissionStage.Stopped -> J.amber; else -> J.violet }
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp), strong = m.running).plainClick { if (!m.running) open = !open }.padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HoloRing(m.progress, tint, if (m.running) 74.dp else 46.dp, spinning = m.running) { if (m.steps.isNotEmpty()) Text("${m.done}/${m.steps.size}", color = J.text, fontSize = if (m.running) 17.sp else 11.5.sp, fontWeight = FontWeight.Medium) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(missionWord(m.stage).uppercase(), color = tint, fontSize = 11.sp, letterSpacing = 2.sp, fontWeight = FontWeight.SemiBold)
                Text(m.goal, color = J.text, fontSize = 15.5.sp, lineHeight = 21.sp, maxLines = if (open) 8 else 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (open || m.running) {
            if (m.report.isNotBlank()) Text(m.report, color = J.text, fontSize = 15.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 14.dp))
            Spacer(Modifier.height(12.dp))
            m.steps.forEachIndexed { i, s -> HoloRise(i) { Row(Modifier.fillMaxWidth()) {
                val c = when (s.state) { StepState.Done -> J.ok; StepState.Working -> J.violet; StepState.Failed -> J.amber; StepState.Waiting -> J.text3 }
                Column(Modifier.width(26.dp).height(if (s.note.isNotBlank()) 58.dp else 38.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (s.state == StepState.Working) HoloRing(0.3f, c, 18.dp, spinning = true) else Box(Modifier.padding(4.dp).size(10.dp).border(1.5.dp, c, CircleShape).background(if (s.state == StepState.Done) c else Color.Transparent, CircleShape))
                    if (i < m.steps.lastIndex) Box(Modifier.width(1.5.dp).weight(1f).background(c.copy(alpha = 0.4f)))
                }
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(s.title, color = if (s.state == StepState.Waiting) J.text2 else J.text, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (s.note.isNotBlank()) Text(s.note, color = J.text2, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            } } }
            if (onStop != null) { Spacer(Modifier.height(12.dp)); HoloButton("Stop the mission", Modifier.fillMaxWidth(), J.amber, filled = false, onClick = onStop) }
            if (onForget != null) Text("Remove", color = J.text2, fontSize = 13.sp, modifier = Modifier.align(Alignment.End).springClick(onForget).padding(start = 20.dp, top = 12.dp, bottom = 4.dp))
        }
    }
}

// ---------- 3D studio ----------

data class StudioTile(val id: String, val name: String, val kind: StudioKind)

data class StudioFace(
    /** What it's working on, with 0..1, or null. */
    val busy: String? = null, val progress: Float = 0f, val problem: String? = null,
    val name: String = "", val kind: StudioKind? = null, val about: String = "", val look: StudioLook = StudioLook(),
    val solid: Boolean = true, val apart: Boolean = false, val walking: Boolean = false, val caption: String = "", val shelf: List<StudioTile> = emptyList(), val open: String = "", val listening: Boolean = false, val hands: Boolean = false,
)

class StudioActs(
    val pick: () -> Unit, val camera: () -> Unit, val sample: () -> Unit, val close: () -> Unit, val look: (StudioLook) -> Unit, val solid: (Boolean) -> Unit, val apart: (Boolean) -> Unit, val walk: (Boolean) -> Unit,
    val save: () -> Unit, val kind: (StudioKind) -> Unit, val open: (String) -> Unit, val remove: (String) -> Unit, val talk: () -> Unit, val step: (Float) -> Unit, val hands: () -> Unit, val retry: () -> Unit, val fresh: () -> Unit, val bench: () -> Unit,
)

/** The studio round the model; [stage] draws the model itself, filling the screen behind everything. */
@Composable
fun StudioDeck(f: StudioFace, a: StudioActs, inset: Modifier, thumb: @Composable (String, Modifier) -> Unit, stage: @Composable () -> Unit) {
    val clock = frameClock(calm = f.busy == null); val holo = Color(0xFF52FFC8)
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF02060A))) {
        val short = maxHeight < 660.dp; val showing = f.kind != null && f.busy == null && f.problem == null
        Canvas(Modifier.fillMaxSize()) { val c = Offset(size.width / 2, size.height * 0.42f); roomLight(clock.value, holo, 0.6f); if (!f.walking) holoFloor(clock.value, holo, c, size.width * 0.27f, if (f.busy != null) 0.8f else 0.2f) }
        if (showing) stage()
        Column(Modifier.fillMaxSize().then(inset).padding(horizontal = 18.dp)) {
            HoloTop(if (showing) f.name else "3D studio", if (showing) f.about else "Pictures into solid 3D", a.close, tint = holo) {
                if (showing) { HoloIconButton(JIcons.Share, "Save and share the 3D file", a.save); Spacer(Modifier.width(8.dp)); HoloIconButton(JIcons.Plus, "New 3D", a.fresh) }
            }
            when {
                f.busy != null -> StudioBusy(f, holo)
                f.problem != null -> StudioTrouble(f, a, holo)
                f.kind == null -> StudioDoor(f, a, thumb, holo, short)
                else -> {
                    Spacer(Modifier.weight(1f))
                    if (f.caption.isNotBlank()) Text(f.caption, color = J.text, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x99020409)).padding(horizontal = 14.dp, vertical = 8.dp))
                    Spacer(Modifier.height(10.dp)); StudioTools(f, a, holo); Spacer(Modifier.height(14.dp))
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.StudioBusy(f: StudioFace, holo: Color) {
    Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        val clock = frameClock(); val p by animateFloatAsState(f.progress, tween(500), label = "p")
        Canvas(Modifier.size(210.dp)) { cubeOfLight(clock.value, p, holo) }
        Spacer(Modifier.height(26.dp)); Text(f.busy.orEmpty(), color = J.text, fontSize = 20.sp, fontWeight = FontWeight.Light, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp)); Box(Modifier.width(210.dp).height(3.dp).background(Color.White.copy(alpha = 0.12f), CircleShape)) { Box(Modifier.fillMaxWidth(p.coerceIn(0.02f, 1f)).fillMaxHeight().background(holo, CircleShape)) }
        Spacer(Modifier.height(80.dp))
    }
}

/** A cube filling up with points of light, turning. */
internal fun DrawScope.cubeOfLight(t: Float, fill: Float, tint: Color) {
    val e = Eye(); e.set(0.5f, t * 0.7f, size.minDimension * 0.24f); val c = center
    val pts = Array(8) { k -> e.at(if (k and 1 == 0) -1f else 1f, if (k and 2 == 0) -1f else 1f, if (k and 4 == 0) -1f else 1f); Offset(c.x + e.x, c.y + e.y) }
    for (a in 0..7) for (b in intArrayOf(1, 2, 4)) if (a and b == 0) { drawLine(tint.copy(alpha = 0.16f), pts[a], pts[a or b], 9f, StrokeCap.Round); drawLine(tint.copy(alpha = 0.9f), pts[a], pts[a or b], 2.2f, StrokeCap.Round) }
    for (i in 0 until 260) { val h = rnd(i, 72); if (h > fill) continue; e.at(rnd(i, 71) * 1.8f - 0.9f, h * 1.8f - 0.9f, rnd(i, 73) * 1.8f - 0.9f); drawCircle(lerp(tint, Color.White, 0.5f).copy(alpha = 0.55f + 0.4f * sin(t * 4 + i)), 2.4f * e.s, Offset(c.x + e.x, c.y + e.y)) }
}

@Composable
private fun ColumnScope.StudioTrouble(f: StudioFace, a: StudioActs, holo: Color) {
    Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp), strong = true).padding(20.dp)) {
            Text("That one didn't work", color = J.amber, fontSize = 18.sp, fontWeight = FontWeight.Medium); Spacer(Modifier.height(8.dp))
            Text(f.problem.orEmpty(), color = J.text, fontSize = 15.sp, lineHeight = 22.sp); Spacer(Modifier.height(18.dp))
            HoloButton("Choose another picture", Modifier.fillMaxWidth(), holo, icon = JIcons.Picture, onClick = a.pick); Spacer(Modifier.height(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HoloChip("Try again", tint = holo, onClick = a.retry); if (f.kind != null) StudioKind.entries.filter { it != f.kind }.forEach { k -> HoloChip("As a ${k.word}", tint = holo) { a.kind(k) } }
            }
        }
        Spacer(Modifier.height(60.dp))
    }
}

@Composable
private fun ColumnScope.StudioDoor(f: StudioFace, a: StudioActs, thumb: @Composable (String, Modifier) -> Unit, holo: Color, short: Boolean) {
    val clock = frameClock(calm = true)
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(if (short) 150.dp else 230.dp)) { cubeOfLight(clock.value, 0.62f + 0.2f * sin(clock.value * 0.5f), holo) }
        Text("Turn a picture into 3D", color = J.text, fontSize = 24.sp, fontWeight = FontWeight.Light); Spacer(Modifier.height(6.dp))
        Text("A photo, a floor plan or a logo. It works on the phone, with no internet.", color = J.text2, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 12.dp))
        Spacer(Modifier.height(20.dp)); HoloButton("Choose a picture", Modifier.fillMaxWidth(), holo, icon = JIcons.Picture, onClick = a.pick)
        Spacer(Modifier.height(10.dp)); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { HoloButton("Take a photo", Modifier.weight(1f), holo, filled = false, icon = JIcons.Eye, onClick = a.camera); HoloButton("Try a sample", Modifier.weight(1f), holo, filled = false, icon = JIcons.Cube, onClick = a.sample) }
        if (f.shelf.isNotEmpty()) {
            HoloSection("Your models", holo)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                f.shelf.forEach { s -> Column(Modifier.width(112.dp).springClick { a.open(s.id) }.glass(RoundedCornerShape(16.dp)).padding(7.dp)) {
                    thumb(s.id, Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(11.dp)))
                    Text(s.name, color = J.text, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, start = 3.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) { Text(s.kind.word, color = J.text2, fontSize = 11.sp, modifier = Modifier.weight(1f).padding(start = 3.dp)); Box(Modifier.size(32.dp).springClick { a.remove(s.id) }.semantics { contentDescription = "Remove ${s.name}" }, contentAlignment = Alignment.Center) { Text("\u00D7", color = J.text2, fontSize = 16.sp) } }
                } }
            }
        }
        Spacer(Modifier.height(18.dp)); HoloChip("Hologram workbench", tint = holo, onClick = a.bench)
        Spacer(Modifier.height(24.dp))
    }
}

internal val paints = listOf(0, 0xFF4F8DF0.toInt(), 0xFFE2B65A.toInt(), 0xFF4CC07A.toInt(), 0xFFE4574F.toInt(), 0xFF9A78F0.toInt())

@Composable
private fun StudioTools(f: StudioFace, a: StudioActs, holo: Color) {
    val l = f.look
    if (f.walking) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HoloButton("Back", Modifier.weight(1f), holo, filled = false) { a.step(-1f) }; HoloButton("Walk", Modifier.weight(1.6f), holo) { a.step(1f) }; HoloButton("Leave", Modifier.weight(1.1f), holo, filled = false) { a.walk(false) }
        }
        Text("Drag to look around", color = J.text2, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)); return
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (f.kind == StudioKind.PLAN) {
            HoloChip("Walk inside", tint = holo, icon = JIcons.Eye) { a.walk(true) }
            HoloStepper("Walls", "", holo, { a.look(l.copy(walls = (l.walls * 0.8f).coerceAtLeast(0.3f))) }, { a.look(l.copy(walls = (l.walls * 1.25f).coerceAtMost(3f))) })
            HoloStepper("Floors", "${l.floors}", holo, { a.look(l.copy(floors = (l.floors - 1).coerceAtLeast(1))) }, { a.look(l.copy(floors = (l.floors + 1).coerceAtMost(6))) })
        } else HoloStepper("Depth", "", holo, { a.look(l.copy(depth = (l.depth * 0.8f).coerceAtLeast(0.2f))) }, { a.look(l.copy(depth = (l.depth * 1.25f).coerceAtMost(3f))) })
        HoloChip(if (f.solid) "Hologram" else "Solid", !f.solid, holo) { a.solid(!f.solid) }
        HoloChip("Take apart", f.apart, holo) { a.apart(!f.apart) }
        HoloChip("Air hands", f.hands, holo, JIcons.Hand, a.hands)
    }
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (f.kind != StudioKind.PHOTO) paints.forEach { p -> val on = p == l.paint
                Box(Modifier.size(38.dp).springClick { a.look(l.copy(paint = p)) }.border(if (on) 2.dp else 1.dp, if (on) Color.White else Color.White.copy(alpha = 0.25f), CircleShape).padding(5.dp).clip(CircleShape)
                    .background(if (p == 0) Brush.sweepGradient(listOf(J.cyan, J.violet, J.pink, J.amber, J.cyan)) else Brush.linearGradient(listOf(Color(p), Color(p)))).semantics { contentDescription = if (p == 0) "Its own colours" else "Paint colour" }) }
            else StudioKind.entries.filter { it != f.kind }.forEach { k -> HoloChip("Read as ${k.word}", tint = holo) { a.kind(k) } }
            if (f.kind != StudioKind.PHOTO) StudioKind.entries.filter { it != f.kind }.forEach { k -> HoloChip("Read as ${k.word}", tint = holo) { a.kind(k) } }
        }
        Spacer(Modifier.width(10.dp))
        HoloIconButton(if (f.listening) JIcons.Stop else JIcons.Mic, "Change it by talking", a.talk, lit = true)
    }
}

// ---------- the reminder screen ----------

@Composable
fun RingDeck(text: String, clock: String, snooze: String, inset: Modifier, onDone: () -> Unit, onSnooze: () -> Unit) {
    val time = frameClock(); val model = remember { HoloModel(420, plates = true) }; val eye = remember { Eye() }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF020409))) {
        Canvas(Modifier.fillMaxSize()) {
            val t = time.value; val c = Offset(size.width / 2, size.height * 0.34f); val r = min(size.width * 0.20f, size.height * 0.11f); val beat = (0.5f + 0.5f * sin(t * 5.2f)) * (0.5f + 0.5f * sin(t * 1.3f))
            roomLight(t, J.amber, 0.8f); holoFloor(t, J.amber, c, r * 1.12f, 0.5f); holoCore(model, eye, t, HoloPose(1f, 0f, 0.5f, 0.6f, 0f, 0f, 0f, 0f, -1f, -1f, J.amber, 0.35f * beat, 0f, 0f, 1f), c, r, detail = true)
        }
        Column(Modifier.fillMaxSize().then(inset).padding(horizontal = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(18.dp)); Text("REMINDER", color = J.amber, fontSize = 12.5.sp, letterSpacing = 5.sp, fontWeight = FontWeight.SemiBold); Text(clock, color = J.text2, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.weight(1f))
            Text(text.replaceFirstChar { it.uppercase() }, color = J.text, fontSize = 27.sp, lineHeight = 35.sp, fontWeight = FontWeight.Light, textAlign = TextAlign.Center, maxLines = 5, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(40.dp)); HoloButton("Done", Modifier.fillMaxWidth(), J.amber, onClick = onDone); Spacer(Modifier.height(10.dp)); HoloButton(snooze, Modifier.fillMaxWidth(), J.amber, filled = false, onClick = onSnooze); Spacer(Modifier.height(24.dp))
        }
    }
}
