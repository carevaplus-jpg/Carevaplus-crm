package com.jithish.jarvis.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithish.jarvis.persona.Looks
import com.jithish.jarvis.persona.Spot
import com.jithish.jarvis.persona.TvPerson

/*
 * 4.0.0: the page of JARVIS's character: who it is, where it stands on the phone and on the TV, how big, and
 * what it may do. The little screens stand for the real ones: what's dragged there moves there.
 */

data class PersonPage(
    val who: String = "future", val on: Boolean = true, val home: Boolean = true, val moves: Boolean = true, val spot: Spot = Spot(), /** Android lets it stand over other apps. */ val allowed: Boolean = true, val trouble: String = "", val ratio: Float = 0.45f,
    val tv: TvPerson = TvPerson(), val tvName: String = "", val tvPaired: Boolean = false, val tvLinked: Boolean = false, /** The TV's app is new enough. */ val tvFour: Boolean = false, val orb: Boolean = true,
)
class PersonActs(
    val who: (String) -> Unit = {}, val on: (Boolean) -> Unit = {}, val home: (Boolean) -> Unit = {}, val moves: (Boolean) -> Unit = {}, val spot: (Spot) -> Unit = {}, val allow: () -> Unit = {}, val act: (String) -> Unit = {}, val speak: () -> Unit = {}, val orb: (Boolean) -> Unit = {},
    val tvOn: (Boolean) -> Unit = {}, val tvSpot: (Spot) -> Unit = {}, val tvOver: (Boolean) -> Unit = {}, val tvRemote: () -> Unit = {}, val tvPage: () -> Unit = {}, val tvShow: () -> Unit = {},
)

private val glowRoom = Color(0xFF52D8FF)

@Composable
fun PersonDeck(f: PersonPage, a: PersonActs, inset: Modifier, onBack: () -> Unit, /** The character itself, alive. */ live: @Composable (Modifier) -> Unit, /** A still of one of them. */ still: @Composable (String, Modifier) -> Unit) = Deck("My character", Looks.of(f.who).label, glowRoom, inset, onBack) {
    Box(Modifier.fillMaxWidth().height(300.dp), contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.size(250.dp).align(Alignment.Center).background(Brush.radialGradient(listOf(glowRoom.copy(alpha = 0.20f), Color.Transparent)), RoundedCornerShape(125.dp)))
        live(Modifier.size(width = 236.dp, height = 295.dp).pointerInput(Unit) { detectTapGestures { a.act("poke") } }.semantics { contentDescription = "JARVIS's character" })
    }
    if (f.trouble.isNotBlank()) Text("This phone's graphics can't draw me, so the orb stands in for me.", color = J.amber, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(vertical = 6.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HoloChip("Say something", true, glowRoom, JIcons.Mic) { a.speak() }; HoloChip("Wave", tint = glowRoom) { a.act("wave") }; HoloChip("Dance", tint = glowRoom) { a.act("dance") }; HoloChip("Thumbs up", tint = glowRoom) { a.act("thumb") }; HoloChip("Heart", tint = glowRoom) { a.act("heart") }; HoloChip("Hop", tint = glowRoom) { a.act("hop") }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Looks.all.forEach { l -> val on = l.id == f.who; val shape = RoundedCornerShape(20.dp)
            Column(Modifier.weight(1f).springClick { a.who(l.id) }.clip(shape).background(if (on) glowRoom.copy(alpha = 0.16f) else Color(0x990A1624)).border(if (on) 1.6.dp else 1.dp, glowRoom.copy(alpha = if (on) 0.9f else 0.22f), shape).padding(8.dp).semantics { contentDescription = l.label + if (on) ", chosen" else "" }, horizontalAlignment = Alignment.CenterHorizontally) {
                still(l.id, Modifier.fillMaxWidth().aspectRatio(1f)); Text(l.label, color = if (on) J.text else J.text2, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 4.dp)) } }
    }

    HoloSection("On this phone", glowRoom)
    ThreePanel(strong = f.on) {
        DeckSwitch("Over my other apps", if (f.on) "Drag me anywhere, pinch me bigger or smaller, tap me to talk, tap twice to ask what's on the screen. Drop me on the cross and I'm gone for an hour." else "Off: I'm only inside JARVIS.", f.on, onChange = a.on)
        if (f.on && !f.allowed) { Text("Android asks for one permission first: Display over other apps.", color = J.amber, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(bottom = 8.dp)); HoloButton("Allow it", Modifier.fillMaxWidth(), J.amber) { a.allow() } }
        if (f.on) Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            PlacePad(f.spot, f.ratio, Modifier.width(118.dp), a.spot) { still(f.who, it) }
            Column(Modifier.weight(1f)) { Text("Where I stand", color = J.text, fontSize = 15.sp); Text("Drag me on this small screen, or on the real one.", color = J.text2, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 3.dp, bottom = 12.dp))
                HoloStepper("Size", "${(f.spot.size * 100).toInt()}%", glowRoom, { a.spot(f.spot.copy(size = f.spot.size / 1.15f)) }, { a.spot(f.spot.copy(size = f.spot.size * 1.15f)) }) }
        }
        DeckSwitch("On the home screen", "I stand in the middle of the rings.", f.home, onChange = a.home)
        DeckSwitch("Dance when music starts", "A few seconds, then I let you listen.", f.moves, onChange = a.moves)
        if (!f.on) DeckSwitch("The orb instead", "The small glowing orb over other apps, as before.", f.orb, onChange = a.orb)
    }

    HoloSection("On the TV", glowRoom)
    ThreePanel(strong = f.tvLinked && f.tv.on) {
        if (!f.tvPaired) { Text("Install the new JARVIS TV on your TV and join it to this phone once. Then I can stand on the big screen too.", color = J.text2, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(bottom = 10.dp)); HoloButton("Join the TV", Modifier.fillMaxWidth(), icon = JIcons.Tv) { a.tvPage() } }
        else {
            Text(if (!f.tvLinked) "${f.tvName.ifBlank { "Your TV" }} isn't connected right now. What you change here shows once it is." else if (!f.tvFour) "${f.tvName} still has an older JARVIS. Install the new JARVIS TV there first." else "On ${f.tvName} now.", color = if (f.tvLinked && f.tvFour) J.ok else J.text2, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(bottom = 6.dp))
            if (!f.tvLinked) { HoloButton("Open JARVIS on the TV", Modifier.fillMaxWidth(), icon = JIcons.Tv, filled = false) { a.tvShow() }; Spacer(Modifier.height(6.dp)) }
            DeckSwitch("Show me on the TV", "I listen, think and talk there with you.", f.tv.on, onChange = a.tvOn)
            if (f.tv.on) {
                PlacePad(f.tv.spot, 16f / 9, Modifier.fillMaxWidth().padding(vertical = 8.dp), a.tvSpot) { still(f.who, it) }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HoloStepper("Size", "${(f.tv.size * 100).toInt()}%", glowRoom, { a.tvSpot(f.tv.spot.copy(size = f.tv.size / 1.15f)) }, { a.tvSpot(f.tv.spot.copy(size = f.tv.size * 1.15f)) })
                    if (f.tvLinked && f.tvFour) HoloChip(if (f.tv.moving) "Use the remote now" else "Move me with the remote", f.tv.moving, glowRoom) { a.tvRemote() } }
                DeckSwitch("Over other TV apps too", when { f.tv.over && f.tv.may == "yes" -> "I stay on the screen while you watch something else."; f.tv.over && f.tv.may == "never" -> "This TV has no page for that permission, so I stay on JARVIS's own screen. The install steps show the way round it with a computer."; f.tv.over && f.tv.may == "no" -> "The TV is showing its permission page. Turn JARVIS on there with the remote."; else -> "Off: I'm only on JARVIS's own screen there." }, f.tv.over, if (f.tv.over && f.tv.may != "yes") J.amber else J.cyan, a.tvOver)
            }
        }
    }

    HoloSection("Or just say it", glowRoom)
    ThreePanel { Text("\u201CStand in the top left corner\u201D, \u201Cget bigger\u201D, \u201Cwave\u201D, \u201Cdance\u201D, \u201Chide yourself\u201D, \u201Cshow yourself\u201D, \u201Cstand on the right on the TV\u201D, \u201Cchange to the gentleman\u201D. Tamil works too: \u201C\u0BAE\u0BC7\u0BB2 \u0B87\u0B9F\u0BA4\u0BC1 \u0BAA\u0B95\u0BCD\u0B95\u0BAE\u0BCD \u0BAA\u0BCB\u201D.", color = J.text2, fontSize = 14.sp, lineHeight = 21.sp) }
    Spacer(Modifier.height(20.dp))
}

/** A small screen with the character on it: drag it, or tap where it should stand. */
@Composable
fun PlacePad(spot: Spot, ratio: Float, modifier: Modifier, onMove: (Spot) -> Unit, still: @Composable (Modifier) -> Unit) = BoxWithConstraints(modifier.aspectRatio(ratio).clip(RoundedCornerShape(14.dp)).background(Brush.verticalGradient(listOf(Color(0xFF12283F), Color(0xFF070D18)))).border(1.dp, glowRoom.copy(alpha = 0.45f), RoundedCornerShape(14.dp))) {
    val w = maxWidth; val h = maxHeight; var held by remember { mutableStateOf<Spot?>(null) }; val s = held ?: spot; val now by rememberUpdatedState(spot); val move by rememberUpdatedState(onMove)
    Box(Modifier.matchParentSize().pointerInput(ratio) { detectTapGestures { p -> move(now.copy(x = p.x / size.width, y = p.y / size.height).kept(ratio)) } }
        .pointerInput(ratio) { detectDragGestures(onDragStart = { held = now }, onDragEnd = { held?.let(move); held = null }, onDragCancel = { held = null }) { c, by -> c.consume(); held = held?.let { it.copy(x = it.x + by.x / size.width, y = it.y + by.y / size.height).kept(ratio) } } }.semantics { contentDescription = "Where the character stands" })
    val high = (if (w < h) w else h) * s.size; val wide = high * Spot.WIDE
    still(Modifier.offset(w * s.x - wide / 2, h * s.y - high / 2).size(wide, high))
}
