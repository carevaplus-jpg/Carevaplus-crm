package com.jithish.jarvis.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithish.jarvis.core.Passed
import com.jithish.jarvis.core.Tongue
import com.jithish.jarvis.engine.Engine
import com.jithish.jarvis.engine.InterpretFace

/*
 * 3.2.0: the live interpreter's page. The phone lies between two people: each half faces its own
 * reader, in their own language, with one button to speak.
 */

private val lilac = Color(0xFFB08BFF)
private val sea = Color(0xFF5FE0D0)

val TalkIcon: ImageVector by lazy { ImageVector.Builder("talk", 24.dp, 24.dp, 24f, 24f).apply { path(stroke = SolidColor(Color.White), strokeLineWidth = 1.7f, strokeLineJoin = StrokeJoin.Round, strokeLineCap = StrokeCap.Round) {
    moveTo(3.5f, 5f); lineTo(14f, 5f); lineTo(14f, 12f); lineTo(8.5f, 12f); lineTo(5.5f, 14.8f); lineTo(5.5f, 12f); lineTo(3.5f, 12f); close(); moveTo(17f, 9.5f); lineTo(20.5f, 9.5f); lineTo(20.5f, 16.5f); lineTo(18.5f, 16.5f); lineTo(18.5f, 19.3f); lineTo(15.5f, 16.5f); lineTo(10.5f, 16.5f); lineTo(10.5f, 14.6f) } }.build() }

@Composable
fun InterpretScreen(engine: Engine, onBack: () -> Unit) {
    val f by engine.interpreter.face.collectAsState(); val view = LocalView.current; val room = engine.interpreter
    DisposableEffect(Unit) { room.open(); view.keepScreenOn = true; onDispose { view.keepScreenOn = false; room.close() } }
    HoloRoom(if (f.listening == Tongue.ENGLISH || f.speaking == Tongue.ENGLISH) sea else lilac) { InterpretDeck(f, Modifier.safeDrawingPadding(), room::tap, room::again, room::swap, { room.handsFree(!f.handsFree) }, onBack) }
}

@Composable
fun InterpretDeck(f: InterpretFace, inset: Modifier, tap: (Tongue) -> Unit, again: (Passed) -> Unit, swap: () -> Unit, hands: () -> Unit, onBack: () -> Unit) = Column(Modifier.fillMaxSize().then(inset).padding(horizontal = 14.dp)) {
    Side(f, f.near.other, Modifier.weight(1f).rotate(180f), tap, again)
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        HoloIconButton(JIcons.Back, "Back", onBack)
        Spacer(Modifier.weight(1f))
        HoloChip(if (f.handsFree) "Hands-free" else "Tap to talk", f.handsFree, lilac, onClick = hands); HoloChip("Turn round", tint = lilac, onClick = swap)
    }
    Side(f, f.near, Modifier.weight(1f), tap, again)
}

private fun word(t: Tongue, ta: String, en: String) = if (t == Tongue.TAMIL) ta else en

@Composable
private fun Side(f: InterpretFace, me: Tongue, m: Modifier, tap: (Tongue) -> Unit, again: (Passed) -> Unit) {
    val tint = if (me == Tongue.TAMIL) lilac else sea; val hot = f.listening == me || f.speaking == me
    val last = f.lines.lastOrNull { it.out.isNotBlank() }; val shape = RoundedCornerShape(28.dp)
    Column(m.fillMaxWidth().clip(shape).background(Brush.verticalGradient(listOf(tint.copy(alpha = if (hot) 0.20f else 0.09f), Color(0xCC060B16)))).border(if (hot) 1.6.dp else 1.dp, tint.copy(alpha = if (hot) 0.85f else 0.28f), shape).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Text(me.own, color = tint, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)); Text(when { f.speaking == me -> word(me, "பேசுகிறேன்", "Speaking"); f.listening == me -> word(me, "கேட்கிறேன்", "Listening"); f.working == me -> word(me, "மொழிபெயர்க்கிறேன்", "Translating"); else -> "" }, color = J.text2, fontSize = 13.sp) }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
            Spacer(Modifier.height(8.dp))
            val mine = if (f.listening == me || f.working == me) f.partial else ""
            if (mine.isNotBlank()) Text(mine, color = J.text, fontSize = 22.sp, lineHeight = 30.sp)
            else if (last == null) Text(word(me, "பட்டனைத் தொட்டு தமிழில் பேசுங்கள். நான் ஆங்கிலத்தில் சொல்கிறேன்.", "Tap the button and speak English. I'll say it in Tamil."), color = J.text2, fontSize = 17.sp, lineHeight = 25.sp)
            else {
                val heard = last.from != me; val big = if (heard) last.out else last.text
                Text(big, color = J.text, fontSize = when { big.length < 60 -> 27.sp; big.length < 160 -> 21.sp; else -> 17.sp }, lineHeight = when { big.length < 60 -> 36.sp; big.length < 160 -> 29.sp; else -> 24.sp }, fontWeight = FontWeight.Medium, modifier = Modifier.fillMaxWidth().plainClick { if (heard) again(last) })
                if (heard && last.check.isNotBlank()) Text(word(me, "எண்ணைச் சரிபார்க்கவும்: ", "Please check the number: ") + last.check, color = J.amber, fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp))
                if (heard) Text(word(me, "மீண்டும் கேட்க, வரியைத் தொடுங்கள்", "Tap the words to hear them again"), color = J.text3, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            }
            if (f.note.isNotBlank() && me == f.near) Text(f.note, color = J.amber, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 10.dp))
            Spacer(Modifier.height(8.dp))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val pulse by animateFloatAsState(if (f.listening == me) 1f + 0.16f * f.level else 1f, label = "mic")
            Box(Modifier.size(62.dp).scale(pulse).springClick { tap(me) }.clip(CircleShape).background(if (f.listening == me) tint else tint.copy(alpha = 0.18f)).border(1.4.dp, tint, CircleShape).semantics { contentDescription = if (me == Tongue.TAMIL) "Speak Tamil" else "Speak English" }, contentAlignment = Alignment.Center) { Icon(if (f.listening == me) JIcons.Stop else JIcons.Mic, null, tint = if (f.listening == me) Color(0xFF0A0F1C) else J.text, modifier = Modifier.size(26.dp)) }
            Spacer(Modifier.width(14.dp))
            Text(if (f.listening == me) word(me, "பேசுங்கள்", "Go ahead") else word(me, "தமிழில் பேச தொடுங்கள்", "Tap to speak English"), color = J.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
            if (me == f.near) Text("Heard by your online brain,\nnot kept here", color = J.text3, fontSize = 10.5.sp, lineHeight = 14.sp, textAlign = TextAlign.End)
        }
    }
}

val KeysIcon: ImageVector by lazy { ImageVector.Builder("keys", 24.dp, 24.dp, 24f, 24f).apply { path(stroke = SolidColor(Color.White), strokeLineWidth = 1.7f, strokeLineJoin = StrokeJoin.Round, strokeLineCap = StrokeCap.Round) {
    moveTo(4f, 8f); lineTo(20f, 8f); lineTo(21.5f, 18.5f); lineTo(2.5f, 18.5f); close(); moveTo(7f, 11.5f); lineTo(8f, 11.5f); moveTo(11.5f, 11.5f); lineTo(12.5f, 11.5f); moveTo(16f, 11.5f); lineTo(17f, 11.5f); moveTo(8f, 15.2f); lineTo(16f, 15.2f); moveTo(12f, 2.6f); lineTo(12f, 5f) } }.build() }
