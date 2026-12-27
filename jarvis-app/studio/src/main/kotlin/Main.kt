package com.jithish.jarvis.studio

import com.jithish.jarvis.persona.Doing
import com.jithish.jarvis.persona.Feeling
import com.jithish.jarvis.persona.Looks
import com.jithish.jarvis.persona.Rig
import com.jithish.jarvis.persona.Stage3D
import java.awt.Color
import java.awt.GradientPaint
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

val PEOPLE = File("../people/persona")

fun picture(d: Desk): BufferedImage { val b = d.read(); val i = BufferedImage(d.w, d.h, BufferedImage.TYPE_INT_ARGB_PRE); val p = (i.raster.dataBuffer as java.awt.image.DataBufferInt).data
    for (y in 0 until d.h) for (x in 0 until d.w) { val o = ((d.h - 1 - y) * d.w + x) * 4; p[y * d.w + x] = ((b[o + 3].toInt() and 255) shl 24) or ((b[o].toInt() and 255) shl 16) or ((b[o + 1].toInt() and 255) shl 8) or (b[o + 2].toInt() and 255) }; return i }

fun main(a: Array<String>) {
    when (a.firstOrNull()) {
        "bake" -> for (l in Looks.all) { if (a.size > 1 && l.id !in a.drop(1)) continue; val t = System.currentTimeMillis(); Mesher.write(Sculptor(l).bake(), File(PEOPLE, l.file)); println("${l.id} in ${System.currentTimeMillis() - t} ms") }
        // The small stills for the page where one is picked.
        "stills" -> { val d = Desk(720, 900); val s = Stage3D(d) { File(PEOPLE, it).readBytes() }; s.ready(); for (l in Looks.all) { val r = Rig(l, 3); pose(r, "happy"); s.draw(r, d.w, d.h); val b = BufferedImage(288, 360, BufferedImage.TYPE_INT_ARGB); val g = b.createGraphics(); g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC); val half = BufferedImage(576, 720, BufferedImage.TYPE_INT_ARGB_PRE); half.createGraphics().apply { setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR); drawImage(picture(d), 0, 0, 576, 720, null) }; g.drawImage(half, 0, 0, 288, 360, null); ImageIO.write(b, "png", File(PEOPLE, "${l.id}.png")) } }
        // poses <folder> <who> <state,...>: single see-through pictures, to lay into pictures of the app's pages.
        "poses" -> { val d = Desk(720, 900); val s = Stage3D(d) { File(PEOPLE, it).readBytes() }; s.ready(); File(a[1]).mkdirs(); for (st in a[3].split(",")) { val r = Rig(Looks.of(a[2]), 3); pose(r, st); s.draw(r, d.w, d.h); val b = BufferedImage(d.w, d.h, BufferedImage.TYPE_INT_ARGB); b.createGraphics().drawImage(picture(d), 0, 0, null); ImageIO.write(b, "png", File(a[1], "$st.png")) } }
        // shots <file> <width of one> <who,who> <state,state,...>
        "shots" -> { val w = a[2].toInt(); val zoom = a.getOrNull(5); val h = if (zoom == "face") w else w * 5 / 4; val who = a[3].split(","); val how = a[4].split(","); val d = Desk(w, h); val s = Stage3D(d) { File(PEOPLE, it).readBytes() }; s.ready()
            val sheet = BufferedImage(w * how.size, h * who.size, BufferedImage.TYPE_INT_RGB); val g = sheet.createGraphics()
            who.forEachIndexed { r, id -> how.forEachIndexed { c, st -> val rig = Rig(Looks.of(id), 3); pose(rig, st)
                g.paint = GradientPaint(0f, (r * h).toFloat(), if (c % 2 == 0) Color(0x1b, 0x2a, 0x44) else Color(0xe8, 0xed, 0xf4), 0f, ((r + 1) * h).toFloat(), if (c % 2 == 0) Color(0x0a, 0x10, 0x1e) else Color(0xc9, 0xd4, 0xe3)); g.fillRect(c * w, r * h, w, h)
                if (zoom == "face") s.draw(rig, w, h, 1.62f, 1.62f) else s.draw(rig, w, h); g.drawImage(picture(d), c * w, r * h, null) } }
            ImageIO.write(sheet, "png", File(a[1])); println("saved ${a[1]}") }
    }
    if (a.firstOrNull() == "choose") choose(File(a[1]), File(a[2]), a[3])
    if (a.firstOrNull() == "story") story(File(a[1]), File(a[2]), File(a[3]))
    if (a.firstOrNull() == "trio") trio(File(a[1]))
    kotlin.system.exitProcess(0)
}

/** Lets [r] live through a little of [what], so a still shows it as it would be on the screen. */
fun pose(r: Rig, what: String) {
    val f = Feeling.entries.firstOrNull { it.name.equals(what, true) }; val d = Doing.entries.firstOrNull { it.name.equals(what, true) }
    if (f != null && f != Feeling.Calm) r.feel(f, 9f) else if (d != null) r.now(d) else when (what) { "carried" -> { r.carried = true; r.pullX = 0.5f }; "side" -> r.eyesOn = floatArrayOf(1.2f, 0f); "side2" -> r.eyesOn = floatArrayOf(-1.2f, 0.1f); "front" -> r.eyesOn = floatArrayOf(0f, 0f); else -> r.play(what, 9f) }
    if (what !in setOf("side", "side2", "calm", "thinking")) r.eyesOn = floatArrayOf(0f, 0f)
    for (i in 0 until 84) { if (what == "speaking") { r.level = 0.6f; r.open = 0.6f; r.wide = 0.3f }; r.step(1f / 60f) }
}
