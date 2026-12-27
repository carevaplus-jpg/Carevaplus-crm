package com.jithish.jarvis.studio

import com.jithish.jarvis.persona.Actor
import com.jithish.jarvis.persona.Doing
import com.jithish.jarvis.persona.Lips
import com.jithish.jarvis.persona.Looks
import com.jithish.jarvis.persona.Stage3D
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RadialGradientPaint
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.File
import javax.sound.sampled.AudioSystem

fun wav(f: File): Pair<ShortArray, Int> { val a = AudioSystem.getAudioInputStream(f); val b = a.readAllBytes(); val s = ShortArray(b.size / 2) { ((b[it * 2 + 1].toInt() shl 8) or (b[it * 2].toInt() and 255)).toShort() }; return s to a.format.sampleRate.toInt() }

/** Writes a film from pictures and pieces of sound. */
class Reel(val out: File, val w: Int, val h: Int, val fps: Int = 30) {
    private val raw = File(out.path + ".silent.mp4"); private val p = ProcessBuilder("ffmpeg", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "bgr0", "-s", "${w}x$h", "-r", "$fps", "-i", "-", "-c:v", "libx264", "-preset", "veryfast", "-crf", "19", "-pix_fmt", "yuv420p", raw.path).redirectError(ProcessBuilder.Redirect.INHERIT).start()
    private val pipe = p.outputStream.buffered(1 shl 20); val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB); private val bytes = ByteArray(w * h * 4); val sound = FloatArray(24000 * 120); var frames = 0
    val now get() = frames * 1000L / fps
    fun put() { val d = (img.raster.dataBuffer as java.awt.image.DataBufferInt).data; for (i in d.indices) { val c = d[i]; bytes[i * 4] = c.toByte(); bytes[i * 4 + 1] = (c shr 8).toByte(); bytes[i * 4 + 2] = (c shr 16).toByte() }; pipe.write(bytes); frames++ }
    fun say(at: Long, s: ShortArray) { val from = (at * 24).toInt(); for (i in s.indices) sound[from + i] += s[i] / 32768f }
    fun done() { pipe.close(); p.waitFor(); val n = (now * 24).toInt(); val b = ByteArray(n * 2) { i -> val v = (sound[i / 2].coerceIn(-1f, 1f) * 32767).toInt(); (if (i % 2 == 0) v else v shr 8).toByte() }; val a = File(out.path + ".wav"); AudioSystem.write(javax.sound.sampled.AudioInputStream(b.inputStream(), javax.sound.sampled.AudioFormat(24000f, 16, 1, true, false), n.toLong()), javax.sound.sampled.AudioFileFormat.Type.WAVE, a)
        ProcessBuilder("ffmpeg", "-v", "error", "-y", "-i", raw.path, "-i", a.path, "-c:v", "copy", "-c:a", "aac", "-b:a", "128k", "-shortest", "-movflags", "+faststart", out.path).inheritIO().start().waitFor(); raw.delete(); a.delete(); println("film ${out.path}: ${now / 1000f} s") }
}

object Paint2 {
    private fun font(b: Boolean, s: Float) = Font(if (b) "Inter SemiBold" else "Inter", if (b) Font.BOLD else Font.PLAIN, 10).deriveFont(s)
    fun text(g: Graphics2D, t: String, x: Float, y: Float, s: Float, c: Color, bold: Boolean = false, mid: Boolean = true) { g.font = font(bold, s); g.color = c; val w = g.fontMetrics.stringWidth(t); g.drawString(t, if (mid) x - w / 2f else x, y) }
    /** A phone's home screen, plain, with made-up icons. */
    fun home(w: Int, h: Int, tint: Color): BufferedImage { val i = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB); val g = i.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.paint = GradientPaint(0f, 0f, Color(0x0d, 0x16, 0x2b), w * 0.4f, h.toFloat(), Color(0x05, 0x08, 0x12)); g.fillRect(0, 0, w, h)
        for ((x, y, r) in listOf(Triple(0.15f, 0.18f, 0.75f), Triple(0.95f, 0.75f, 0.8f))) { g.paint = RadialGradientPaint(w * x, h * y, w * r, floatArrayOf(0f, 1f), arrayOf(Color(tint.red, tint.green, tint.blue, 90), Color(tint.red, tint.green, tint.blue, 0))); g.fillRect(0, 0, w, h) }
        val cs = listOf(0x3DDC84, 0x4C8DFF, 0xFFB23E, 0xFF5C7A, 0x9B7BFF, 0x35C9D6, 0xF2F4F8, 0xFF8A3D); val s = w * 0.135f
        for (r in 0..1) for (c in 0..3) { val x = w * (0.125f + c * 0.25f) - s / 2; val y = h * 0.80f + r * w * 0.205f; val k = cs[(r * 4 + c) % 8]; g.color = Color((k shr 16) and 255, (k shr 8) and 255, k and 255, 215); g.fill(RoundRectangle2D.Float(x, y, s, s, s * 0.46f, s * 0.46f)); g.color = Color(255, 255, 255, 220); g.stroke = BasicStroke(s * 0.055f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.draw(Ellipse2D.Float(x + s * 0.32f, y + s * 0.32f, s * 0.36f, s * 0.36f)) }
        return i }
    fun best(g: Graphics2D) { g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR) }
}

/** The film to choose from: each of the three listens, thinks, talks, reacts and is carried across a phone's screen. */
fun choose(voices: File, out: File, only: String) {
    val w = 720; val h = 1280; val cw = 624; val ch = 780; val d = Desk(cw, ch); val stage = Stage3D(d) { File(PEOPLE, it).readBytes() }; stage.ready(); val reel = Reel(out, w, h); val g = reel.img.createGraphics(); Paint2.best(g)
    val tints = mapOf("classic" to Color(0x2C, 0x5C, 0xC8), "bright" to Color(0xE0, 0x7A, 0x2C), "future" to Color(0x7A, 0x4C, 0xE8)); val white = Color(0xF2, 0xF6, 0xFC); val soft = Color(0xA9, 0xB9, 0xD0)
    Looks.all.forEachIndexed { n, look -> if (look.id != only) return@forEachIndexed; val home = Paint2.home(w, h, tints[look.id]!!); val a = Actor(look); val one = wav(File(voices, "${look.id}1.wav")); val two = wav(File(voices, "${look.id}2.wav")); val t0 = reel.now
        val sayAt = 2500L; val say1 = one.first.size * 1000L / one.second; val drag = sayAt + say1 + 150; val say2At = drag + 2150; val end = say2At + two.first.size * 1000L / two.second + 1100
        reel.say(t0 + sayAt, one.first); reel.say(t0 + say2At, two.first); a.lips.put(t0 + sayAt, Lips.of(one.first, one.second), ""); var second = false; var hi = false
        var x = w / 2f; var y = 1010f; var px = x; var py = y; var size = 1f; val home1 = x to y; val away = w * 0.70f to 850f; val away2 = w * 0.5f to 985f; var down = false
        while (reel.now - t0 < end) { val t = reel.now - t0; val s = t / 1000f
            if (t in 60..99) a.rig.poke(); a.now(if (t in 1200..1799) Doing.Listening else if (t in 1800..2499) Doing.Thinking else Doing.Calm); a.ear = if (t in 1200..1799) 0.5f + 0.4f * kotlin.math.sin(s * 23f) else 0f
            if (!hi && t >= sayAt) { hi = true; a.rig.play("wave", 1.6f); a.rig.feel(com.jithish.jarvis.persona.Feeling.Happy, 1.6f) }
            if (!second && t >= say2At - 40) { second = true; a.lips.put(t0 + say2At, Lips.of(two.first, two.second), File(voices, "lines.txt").readLines().first { it.startsWith("${look.id}2|") }.substringAfterLast('|')) }
            // carried: up to the right, a swing to the left, and down in the middle
            val c = (t - drag) / 1000f; val carry = c in 0f..1.95f; val (gx, gy) = when { c < 0f -> home1; c < 0.75f -> { val k = smooth(0f, 0.75f, c); mix(home1.first, away.first, k) to mix(home1.second, away.second, k) }; c < 1.35f -> { val k = smooth(0.75f, 1.35f, c); mix(away.first, w * 0.29f, k) to mix(away.second, 880f, k) }; else -> { val k = smooth(1.35f, 1.95f, c); mix(w * 0.29f, away2.first, k) to mix(880f, away2.second, k) } }
            x = gx; y = gy; if (carry) { a.rig.carried = true; a.rig.pullX = (x - px) * reel.fps / w; a.rig.pullY = -(y - py) * reel.fps / h; down = true } else if (down) { down = false; a.rig.pullX = 0f; a.rig.land() }; px = x; py = y
            a.rig.eyesOn = if (carry || t < 1200) null else if (t in 1800..2499) null else floatArrayOf(0f, 0.02f)
            a.frame(reel.now + 1); stage.draw(a.rig, cw, ch, -0.14f, 3.55f)
            g.composite = AlphaComposite.SrcOver; g.drawImage(home, 0, 0, null); size = if (carry) 0.80f else 0.80f + 0.20f * (if (c < 0f) 1f else 0.6f); val dw = (cw * size).toInt(); val dh = (ch * size).toInt(); g.drawImage(picture(d), (x - dw / 2f).toInt(), (y - dh + 24).toInt(), dw, dh, null)
            Paint2.text(g, "${n + 1}. ${look.label}", w / 2f, 96f, 40f, white, true); Paint2.text(g, look.about, w / 2f, 134f, 20f, soft)
            val cap = when { t in 1200..1799 -> "Listening"; t in 1800..2499 -> "Thinking"; carry -> "Drag it anywhere"; else -> "" }; if (cap.isNotEmpty()) Paint2.text(g, cap, w / 2f, 186f, 24f, Color(0x6F, 0xDC, 0xFF))
            reel.put() } }
    reel.done()
}

/** The three side by side, with their numbers. */
fun trio(out: File) {
    val w = 1500; val h = 860; val cw = 620; val ch = 775; val d = Desk(cw, ch); val stage = Stage3D(d) { File(PEOPLE, it).readBytes() }; stage.ready(); val i = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB); val g = i.createGraphics(); Paint2.best(g); g.drawImage(Paint2.home(w, h * 2, Color(0x2C, 0x5C, 0xC8)), 0, 0, null)
    Looks.all.forEachIndexed { n, l -> val r = com.jithish.jarvis.persona.Rig(l, 3); pose(r, listOf("calm", "wave", "thumb")[n]); r.feel(com.jithish.jarvis.persona.Feeling.Happy, 3f); r.play(listOf("clasp", "wave", "thumb")[n], 3f); repeat(50) { r.eyesOn = floatArrayOf(0f, 0f); r.step(1 / 60f) }; stage.draw(r, cw, ch); val x = w * (n + 0.5f) / 3; g.drawImage(picture(d), (x - cw / 2f).toInt(), 6, null); Paint2.text(g, "${n + 1}. ${l.label}", x, 828f, 34f, Color.WHITE, true) }
    javax.imageio.ImageIO.write(i, "png", out)
}
