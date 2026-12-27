package com.jithish.jarvis.studio

import com.jithish.jarvis.persona.Actor
import com.jithish.jarvis.persona.Doing
import com.jithish.jarvis.persona.Feeling
import com.jithish.jarvis.persona.Lips
import com.jithish.jarvis.persona.Looks
import com.jithish.jarvis.persona.Stage3D
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RadialGradientPaint
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** The film of 4.0: on the home screen, over another app, moved to the lap of a TV, and over a film there. [pages]: pictures of the app's own pages without the character. */
fun story(voices: File, pages: File, out: File) {
    val w = 720; val h = 1280; val cw = 576; val ch = 720; val d = Desk(cw, ch); val stage = Stage3D(d) { File(PEOPLE, it).readBytes() }; stage.ready(); val reel = Reel(out, w, h); val g = reel.img.createGraphics(); Paint2.best(g); val a = Actor(Looks.future)
    fun page(n: String, pw: Int, ph: Int): BufferedImage { val i = ImageIO.read(File(pages, "bg-$n.png")); val r = BufferedImage(pw, ph, BufferedImage.TYPE_INT_RGB); r.createGraphics().apply { Paint2.best(this); drawImage(i.getScaledInstance(pw, ph, java.awt.Image.SCALE_SMOOTH), 0, 0, null) }; return r }
    val homes = listOf("calm", "listen", "think", "speak").associateWith { page(it, w, h) }; val tw = 700; val th = 394; val tvs = listOf("tv", "tvmove", "tvleft").associateWith { page(it, tw, th) }; val app = chat(w, h); val film = scene(tw, th); val white = Color(0xF2, 0xF6, 0xFC); val soft = Color(0x9C, 0xAE, 0xC8)
    val v = (1..5).associateWith { wav(File(voices, "s$it.wav")) }; fun long(n: Int) = v[n]!!.first.size * 1000L / v[n]!!.second
    fun speak(n: Int, words: String) { reel.say(reel.now, v[n]!!.first); a.lips.put(reel.now, Lips.of(v[n]!!.first, v[n]!!.second), words) }
    /** Lays the character so that its box's middle is at x, y and it is [high] tall. */
    fun him(x: Float, y: Float, high: Float) { a.frame(reel.now + 1); stage.draw(a.rig, cw, ch); val ww = high * 0.8f; g.drawImage(picture(d), (x - ww / 2).toInt(), (y - high / 2).toInt(), ww.toInt(), high.toInt(), null) }
    var shown = "calm"; var before = "calm"; var since = 0L
    fun fade(top: BufferedImage, under: BufferedImage, k: Float, x: Int = 0, y: Int = 0) { g.composite = AlphaComposite.SrcOver; g.drawImage(under, x, y, null); if (k > 0f) { g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, k.coerceIn(0f, 1f)); g.drawImage(top, x, y, null); g.composite = AlphaComposite.SrcOver } }
    fun dark(k: Float) { if (k <= 0f) return; g.color = Color(3, 5, 10, (k.coerceIn(0f, 1f) * 255).toInt()); g.fillRect(0, 0, w, h) }

    // 1. On the home screen: asked, it listens, thinks and answers.
    val s1 = long(1); val e1 = 4_700 + s1 + 700; var t0 = reel.now; var said = false; a.on { rig.play("wave", 1.6f); rig.feel(Feeling.Happy, 1.8f) }
    while (reel.now - t0 < e1) { val t = reel.now - t0; val m = if (t < 1_700) "calm" else if (t < 3_700) "listen" else if (t < 4_700) "think" else "speak"; if (m != shown) { before = shown; shown = m; since = t }
        a.now(when (m) { "listen" -> Doing.Listening; "think" -> Doing.Thinking; else -> Doing.Calm }); a.ear = if (m == "listen") 0.5f + 0.4f * kotlin.math.sin(t / 45f) else 0f; if (!said && t >= 4_700) { said = true; speak(1, "Good morning! You have two meetings today. The first one is at ten.") }
        fade(homes[shown]!!, homes[before]!!, (t - since) / 260f); val tall = h / 1.75f; val short = tall < 660; val hi = h * (if (short) 0.34f else 0.375f); him(w / 2f, h * (if (short) 0.32f else 0.355f) + hi * 0.01f, hi); dark(1f - t / 350f); dark((t - e1 + 260) / 260f); reel.put() }

    // 2. Over another app: carried from one place to another, and praised.
    val s2 = long(2); val s3 = long(3); t0 = reel.now; a.now(Doing.Calm); var x = 540f; var y = 560f; var px = x; var py = y; var down = false; var told = 0; val praise = 3_300 + s2; val e2 = praise + 900 + s3 + 1_300
    while (reel.now - t0 < e2) { val t = reel.now - t0; val c = t / 1000f - 0.9f; val carry = c in 0f..2.1f
        val k1 = smooth(0f, 1.1f, c); val k2 = smooth(1.1f, 2.1f, c); if (c > 0f) { x = mix(mix(540f, 170f, k1), 330f, k2); y = mix(mix(560f, 760f, k1), 930f, k2) }
        if (carry) { a.rig.carried = true; a.rig.pullX = (x - px) * reel.fps / w; a.rig.pullY = -(y - py) * reel.fps / h; down = true } else if (down) { down = false; a.rig.pullX = 0f; a.rig.pullY = 0f; a.rig.land() }; px = x; py = y
        if (told == 0 && t >= 3_250) { told = 1; speak(2, "Put me down anywhere, over any app. I stay right there.") }; if (told == 1 && t >= praise) { told = 2; a.heard("you're the best, love you"); a.now(Doing.Calm) }; if (told == 2 && t >= praise + 900) { told = 3; speak(3, "Thank you! You made my day.") }
        g.drawImage(app, 0, 0, null); him(x, y, 400f); if (t >= praise - 100 && t < praise + 1_700) bubble(g, "\u201CYou're the best!\u201D", w / 2f, 640f, ((t - praise + 100) / 200f).coerceIn(0f, 1f) * ((praise + 1_700 - t) / 200f).coerceIn(0f, 1f))
        if (carry) finger(g, x + 10, y - 60); dark(1f - t / 260f); dark((t - e2 + 260) / 260f); reel.put() }

    // 3. On the TV: it talks there, and the remote's arrows walk it across.
    val s4 = long(4); val s5 = long(5); t0 = reel.now; val ty = 330; val tx = (w - tw) / 2; var tvX = 0.87f; var tvY = 0.70f; val size = 0.52f; told = 0; down = false; px = tvX; val walk = 600 + s4 + 150; val put = walk + 2_300; val over = put + 1_300; val e3 = over + 700 + s5 + 1_500; shown = "tv"; before = "tv"; since = 0
    while (reel.now - t0 < e3) { val t = reel.now - t0
        if (told == 0 && t >= 600) { told = 1; speak(4, "And here I am on the big screen. Press the arrows, and I walk over.") }; if (told == 1 && t >= over + 700) { told = 2; speak(5, "Enjoy the film! I am right here if you need me.") }
        val moving = t in walk..put; if (moving) { val k = (t - walk) / 2_300f; tvX = mix(0.87f, 0.12f, smooth(0.05f, 0.95f, k)); a.rig.carried = true; a.rig.pullX = -0.75f; down = true } else if (down) { down = false; a.rig.pullX = 0f; a.rig.land() }
        val m = if (t < walk) "tv" else if (t < put) "tvmove" else "tvleft"; if (m != shown) { before = shown; shown = m; since = t }
        g.paint = GradientPaint(0f, 0f, Color(0x1A, 0x1D, 0x26), 0f, h.toFloat(), Color(0x0B, 0x0C, 0x11)); g.fillRect(0, 0, w, h); g.paint = RadialGradientPaint(w / 2f, ty + th / 2f, 620f, floatArrayOf(0f, 1f), arrayOf(Color(60, 120, 190, 70), Color(60, 120, 190, 0))); g.fillRect(0, 0, w, h)
        g.color = Color(5, 5, 7); g.fill(RoundRectangle2D.Float(tx - 7f, ty - 7f, tw + 14f, th + 14f, 14f, 14f)); g.color = Color(28, 30, 36); g.fillRect(w / 2 - 90, ty + th + 7, 180, 16); g.fillRect(w / 2 - 170, ty + th + 23, 340, 6)
        if (t < over) fade(tvs[shown]!!, tvs[before]!!, (t - since) / 300f, tx, ty) else fade(film, tvs["tvleft"]!!, (t - over) / 400f, tx, ty)
        val clip = g.clip; g.clipRect(tx, ty, tw, th); val hi = th * size; him(tx + tw * tvX, ty + th * tvY, hi); g.clip = clip
        remote(g, w / 2f, 950f, moving); dark(1f - t / 260f); dark((t - e3 + 300) / 300f); reel.put() }

    // 4. The end.
    t0 = reel.now; a.on { rig.play("wave", 2f); rig.feel(Feeling.Happy, 2.6f) }; while (reel.now - t0 < 2_600) { val t = reel.now - t0; g.paint = RadialGradientPaint(w / 2f, 620f, 760f, floatArrayOf(0f, 1f), arrayOf(Color(0x17, 0x33, 0x5C), Color(0x05, 0x08, 0x12))); g.fillRect(0, 0, w, h); him(w / 2f, 600f, 700f); Paint2.text(g, "JARVIS 4.0", w / 2f, 1_050f, 52f, white, true); Paint2.text(g, "On your phone and on your TV", w / 2f, 1_096f, 24f, soft); dark(1f - t / 300f); reel.put() }
    reel.done()
}

/** A made-up notes app. */
private fun chat(w: Int, h: Int): BufferedImage { val i = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB); val g = i.createGraphics(); Paint2.best(g); g.color = Color(0xF5, 0xF6, 0xFA); g.fillRect(0, 0, w, h); val ink = Color(0x1C, 0x22, 0x30); Paint2.text(g, "9:02", 40f, 44f, 22f, ink, true, false); Paint2.text(g, "My notes", 40f, 130f, 44f, ink, true, false)
    val rows = listOf("Shopping" to "Rice, tomatoes, coffee, soap", "Weekend" to "Visit the hills if it doesn't rain", "Ideas" to "Paint the balcony, grow curry leaves", "Books" to "Two to give back on Friday", "Songs" to "The one from the train ride", "Garden" to "Water the jasmine in the evening"); val cs = listOf(0xFFE7B8, 0xCFE6FF, 0xD9F5D5, 0xFFD6DE, 0xE4DAFF, 0xD5F3F1)
    rows.forEachIndexed { k, (t, s) -> val y = 180f + k * 168f; val c = cs[k]; g.color = Color((c shr 16) and 255, (c shr 8) and 255, c and 255); g.fill(RoundRectangle2D.Float(32f, y, w - 64f, 146f, 36f, 36f)); Paint2.text(g, t, 64f, y + 58f, 28f, ink, true, false); Paint2.text(g, s, 64f, y + 98f, 22f, Color(0x4A, 0x52, 0x64), false, false) }; return i }
/** A made-up film: hills in the evening. */
private fun scene(w: Int, h: Int): BufferedImage { val i = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB); val g = i.createGraphics(); Paint2.best(g); g.paint = GradientPaint(0f, 0f, Color(0x2B, 0x2A, 0x5E), 0f, h * 0.7f, Color(0xF6, 0x9A, 0x5B)); g.fillRect(0, 0, w, h); g.paint = RadialGradientPaint(w * 0.62f, h * 0.55f, 150f, floatArrayOf(0f, 0.25f, 1f), arrayOf(Color(255, 244, 214), Color(255, 220, 150, 200), Color(255, 190, 110, 0))); g.fillRect(0, 0, w, h)
    for ((k, c) in listOf(Color(0x7A, 0x4A, 0x62), Color(0x4A, 0x31, 0x50), Color(0x22, 0x1B, 0x33)).withIndex()) { val p = java.awt.geom.Path2D.Float(); p.moveTo(0f, h.toFloat()); for (x in 0..w step 6) p.lineTo(x.toFloat(), h * (0.60f + 0.13f * k) - (34 - 6 * k) * kotlin.math.sin(x * (0.010 + 0.004 * k) + k * 2.1).toFloat() - 10 * kotlin.math.sin(x * 0.031 + k).toFloat()); p.lineTo(w.toFloat(), h.toFloat()); p.closePath(); g.color = c; g.fill(p) }
    g.color = Color.BLACK; g.fillRect(0, 0, w, 30); g.fillRect(0, h - 30, w, 30); return i }
private fun bubble(g: Graphics2D, t: String, x: Float, y: Float, k: Float) { if (k <= 0f) return; g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, k); g.color = Color(0x12, 0x1C, 0x2E); g.fill(RoundRectangle2D.Float(x - 190, y - 42, 380f, 68f, 68f, 68f)); Paint2.text(g, t, x, y + 2, 28f, Color.WHITE, true); g.composite = AlphaComposite.SrcOver }
private fun finger(g: Graphics2D, x: Float, y: Float) { g.color = Color(255, 255, 255, 120); g.fillOval((x - 30).toInt(), (y - 30).toInt(), 60, 60); g.color = Color(40, 60, 90, 150); g.stroke = BasicStroke(3f); g.drawOval((x - 30).toInt(), (y - 30).toInt(), 60, 60) }
/** The remote's ring of arrows, the left one pressed while the character walks left. */
private fun remote(g: Graphics2D, x: Float, y: Float, pressed: Boolean) { g.color = Color(0x15, 0x17, 0x1D); g.fill(RoundRectangle2D.Float(x - 110, y - 130, 220f, 420f, 90f, 90f)); g.color = Color(0x26, 0x2A, 0x33); g.fillOval((x - 88).toInt(), (y - 88).toInt(), 176, 176); g.color = Color(0x15, 0x17, 0x1D); g.fillOval((x - 34).toInt(), (y - 34).toInt(), 68, 68)
    fun tri(a: Double, on: Boolean) { val p = java.awt.geom.Path2D.Double(); val cx = x + 62 * kotlin.math.cos(a); val cy = y + 62 * kotlin.math.sin(a); for (k in 0..2) { val b = a + k * 2 * Math.PI / 3; val qx = cx + 13 * kotlin.math.cos(b); val qy = cy + 13 * kotlin.math.sin(b); if (k == 0) p.moveTo(qx, qy) else p.lineTo(qx, qy) }; p.closePath(); g.color = if (on) Color(0x5F, 0xE0, 0xFF) else Color(0x8A, 0x93, 0xA6); g.fill(p) }
    tri(0.0, false); tri(Math.PI / 2, false); tri(Math.PI, pressed); tri(-Math.PI / 2, false); Paint2.text(g, "OK", x, y + 8, 20f, Color(0xC9, 0xD2, 0xE2), true); g.color = Color(0x26, 0x2A, 0x33); for (r in 0..1) for (c in 0..1) g.fillOval((x - 60 + c * 72).toInt(), (y + 120 + r * 72).toInt(), 48, 48) }
