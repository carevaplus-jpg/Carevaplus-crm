package com.jithish.jarvis.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class WallPanelFace(val on: Boolean, val linked: Boolean, val tv: String, val paired: Boolean, val line: String, val busy: Boolean, val names: Boolean, val talk: Boolean, val trust: Boolean)
class WallPanelActs(val pair: (String) -> Unit, val show: () -> Unit, val off: () -> Unit, val forget: () -> Unit, val names: (Boolean) -> Unit, val talk: (Boolean) -> Unit, val trust: (Boolean) -> Unit)

/** 3.7.0: the command centre on the TV, on the TV page. */
@Composable
fun WallPanel(f: WallPanelFace, a: WallPanelActs) {
    ThreePanel(strong = f.linked) {
        Text("JARVIS on the TV", color = J.text, fontSize = 20.sp, fontWeight = FontWeight.Light)
        if (!f.paired) {
            var code by remember { mutableStateOf("") }
            Text("Your jobs, callers and business in counts, across the whole screen, and you can talk to me with the TV's remote. Install JARVIS TV on the TV once, open it there and type its code here.", color = J.text2, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 5.dp, bottom = 8.dp))
            DeckField("Code on the TV", code, { v -> code = com.jithish.jarvis.core.TvLock.tidy(v) }, "K7QM4T2X", big = true)
            Spacer(Modifier.height(8.dp)); HoloButton(if (f.busy) "Joining\u2026" else "Join them", Modifier.fillMaxWidth(), filled = code.length == 8) { if (!f.busy) a.pair(code) }
        } else {
            Text(if (f.linked) "On ${f.tv} now." else if (f.on) "Waiting for ${f.tv}. Open JARVIS there." else "Joined to ${f.tv}.", color = if (f.linked) J.ok else J.text2, fontSize = 13.5.sp, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
            HoloButton(if (f.linked || f.on) "Take it off the TV" else "Show it on the TV", Modifier.fillMaxWidth(), icon = JIcons.Tv, filled = !f.on) { if (f.on) a.off() else a.show() }
            Spacer(Modifier.height(8.dp))
            DeckSwitch("Names of jobs", "Off: only \u201CJob 1\u201D and how far it is, for a room with visitors.", f.names, onChange = a.names)
            DeckSwitch("What I say to the phone", "Shows our talk on the TV too, not only what's said into the remote.", f.talk, onChange = a.talk)
            DeckSwitch("Trust the TV's remote with everything", if (f.trust) "Anyone holding the remote can have me send messages and call while this phone is unlocked." else "Off: from the remote I run the TV, look things up and handle jobs. No messages, calls or contacts.", f.trust, J.amber, a.trust)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) { HoloChip("Forget this TV", tint = J.danger, onClick = a.forget) }
        }
        if (f.line.isNotBlank()) Text(f.line, color = J.text, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 10.dp))
    }
    Spacer(Modifier.height(14.dp))
}
