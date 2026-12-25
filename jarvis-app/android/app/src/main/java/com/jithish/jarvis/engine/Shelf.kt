package com.jithish.jarvis.engine

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.jithish.jarvis.core.Paper
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigDecimal

/** 2.0.0: files JARVIS makes: saved in the phone's Downloads, where the owner can find them, and opened or shared from here. */
object Shelf {
    data class Saved(val uri: Uri, val name: String, val mime: String, val bytes: Int)

    fun save(context: Context, name: String, mime: String, data: ByteArray): Saved {
        if (Build.VERSION.SDK_INT >= 29) {
            val r = context.contentResolver
            val v = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, name); put(MediaStore.Downloads.MIME_TYPE, mime); put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/JARVIS"); put(MediaStore.Downloads.IS_PENDING, 1) }
            val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: error("Downloads isn't available")
            try { (r.openOutputStream(uri) ?: error("no stream")).use { it.write(data) } } catch (e: Exception) { runCatching { r.delete(uri, null, null) }; throw e }
            r.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            val real = r.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: name
            return Saved(uri, real, mime, data.size)
        }
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        val f = File(dir, name).apply { writeBytes(data) }
        return Saved(FileProvider.getUriForFile(context, context.packageName + ".files", f), name, mime, data.size)
    }

    fun open(context: Context, s: Saved): Boolean = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(s.uri, s.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess || share(context, s)

    fun share(context: Context, saved: Saved): Boolean = runCatching {
        // A copy under its own name, so the app that gets it shows "My floor.glb" and not a number.
        val s = runCatching {
            val f = File(File(context.cacheDir, "share").apply { mkdirs() }, saved.name.replace('/', ' '))
            context.contentResolver.openInputStream(saved.uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
            saved.copy(uri = FileProvider.getUriForFile(context, context.packageName + ".files", f))
        }.getOrDefault(saved)
        val send = Intent(Intent.ACTION_SEND).setType(s.mime).putExtra(Intent.EXTRA_STREAM, s.uri).putExtra(Intent.EXTRA_TITLE, s.name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri(s.name, s.uri)
        context.startActivity(Intent.createChooser(send, s.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }.isSuccess
}

/** 2.0.0: draws a [Paper] onto A4 pages. */
object PdfMaker {
    /** Bold and italic marks a brain left in are taken out. */
    private fun plain(s: String) = s.replace(Regex("""\*\*(.+?)\*\*|__(.+?)__"""), "$1$2").trim()

    private const val W = 595; private const val H = 842; private const val M = 54f

    fun make(p: Paper): ByteArray {
        val doc = PdfDocument(); var number = 0; lateinit var page: PdfDocument.Page; var y = 0f
        val ink = 0xFF16202C.toInt(); val soft = 0xFF5B6B7D.toInt(); val accent = 0xFF0E7490.toInt(); val rule = 0xFFD5DDE6.toInt()
        fun text(size: Float, color: Int = ink, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color; typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL) }
        fun open() { number++; page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, number).create()); y = M }
        fun close() { val t = text(9f, soft); page.canvas.drawText("$number", W - M - t.measureText("$number"), H - 30f, t); doc.finishPage(page) }
        fun room(need: Float) { if (y + need > H - 60f) { close(); open() } }
        fun lay(s: String, paint: TextPaint, width: Float, align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL) = StaticLayout.Builder.obtain(s, 0, s.length, paint, width.toInt()).setAlignment(align).setLineSpacing(0f, 1.25f).build()
        fun block(s: String, paint: TextPaint, after: Float, indent: Float = 0f) {
            // Long text runs over pages a line at a time.
            val l = lay(s, paint, W - 2 * M - indent)
            for (i in 0 until l.lineCount) { val h = (l.getLineBottom(i) - l.getLineTop(i)).toFloat(); room(h); page.canvas.save(); page.canvas.translate(M + indent, y - l.getLineTop(i)); page.canvas.clipRect(0f, l.getLineTop(i).toFloat(), W.toFloat(), l.getLineBottom(i).toFloat()); l.draw(page.canvas); page.canvas.restore(); y += h }
            y += after
        }
        open()
        page.canvas.drawRect(0f, 0f, W.toFloat(), 8f, Paint().apply { color = accent })
        block(p.title, text(23f, ink, true), 6f)
        block(listOf(p.date, p.number.takeIf { it.isNotBlank() }?.let { "No. $it" }).filterNotNull().joinToString("   \u00B7   "), text(10.5f, soft), 14f)
        if (p.from.isNotBlank()) block("From: ${p.from}", text(11.5f), 2f)
        if (p.to.isNotBlank()) block("To: ${p.to}", text(11.5f), 2f)
        if (p.from.isNotBlank() || p.to.isNotBlank()) { y += 6f; page.canvas.drawLine(M, y, W - M, y, Paint().apply { color = rule; strokeWidth = 1f }); y += 14f }
        // 3.6.0: headings and lists, for the longer documents big jobs bring back.
        for (b in p.body) when {
            b.startsWith("# ") -> { y += 8f; room(70f); block(b.drop(2), text(15.5f, accent, true), 5f) }
            b.startsWith("## ") || b.startsWith("### ") -> { y += 2f; room(50f); block(b.trimStart('#', ' '), text(12.5f, ink, true), 4f) }
            b.startsWith("- ") || b.startsWith("* ") || b.startsWith("\u2022 ") -> { room(18f); page.canvas.drawCircle(M + 4f, y + 8f, 1.8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }); block(plain(b.drop(2)), text(11.5f), 4f, 14f) }
            else -> block(plain(b), text(11.5f), 8f)
        }
        if (p.rows.isNotEmpty()) {
            y += 6f; val right = W - M; val cQty = M + 275f; val cPrice = M + 385f; val head = text(10f, 0xFFFFFFFF.toInt(), true); val cell = text(11f)
            fun put(s: String, r: Float, paint: TextPaint, base: Float) = page.canvas.drawText(s, r - paint.measureText(s), base, paint)
            fun header() { page.canvas.drawRect(M, y, right, y + 22f, Paint().apply { color = accent }); page.canvas.drawText("Item", M + 8f, y + 15f, head); put("Qty", cQty, head, y + 15f); put("Price", cPrice, head, y + 15f); put("Amount", right - 8f, head, y + 15f); y += 22f }
            room(60f); header()
            for (r in p.rows) { val l = lay(r.name, cell, 215f); val h = maxOf(24f, l.height + 11f); if (y + h > H - 60f) { close(); open(); header() }
                page.canvas.save(); page.canvas.translate(M + 8f, y + 6f); l.draw(page.canvas); page.canvas.restore()
                put(r.qty.stripTrailingZeros().toPlainString(), cQty, cell, y + 16f); put(p.money(r.price), cPrice, cell, y + 16f); put(p.money(r.total), right - 8f, cell, y + 16f)
                y += h; page.canvas.drawLine(M, y, right, y, Paint().apply { color = rule; strokeWidth = 0.7f }) }
            y += 8f
            fun sum(label: String, v: String, big: Boolean = false) { room(24f); val t = text(if (big) 13.5f else 11f, if (big) accent else ink, big); put(label, cPrice, t, y + 14f); put(v, right - 8f, t, y + 14f); y += if (big) 24f else 18f }
            if (p.discount > BigDecimal.ZERO || p.taxPercent > BigDecimal.ZERO) sum("Subtotal", p.money(p.subtotal))
            if (p.discount > BigDecimal.ZERO) sum("Discount", "-" + p.money(p.discount))
            if (p.taxPercent > BigDecimal.ZERO) sum("Tax ${p.taxPercent.stripTrailingZeros().toPlainString()}%", p.money(p.tax))
            sum("Total", p.money(p.total), true); y += 10f
        }
        if (p.closing.isNotBlank()) { y += 6f; for (c in p.closing.split('\n')) block(c, text(11.5f), 4f) }
        close()
        return ByteArrayOutputStream().also { doc.writeTo(it); doc.close() }.toByteArray()
    }
}
