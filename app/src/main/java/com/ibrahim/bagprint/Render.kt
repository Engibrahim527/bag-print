package com.ibrahim.bagprint

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

class ExportOptions(
    var dpi: Int = 600,
    var background: Int = 0,      // 0 transparent, 1 white, 2 bag colour
    var bleedMm: Float = 0f,
    var cropMarks: Boolean = false,
    var mirror: Boolean = false,
    var invert: Boolean = false,
    var a4: Boolean = true,       // PDF: place each face on an A4 sheet, like the print shop's own files
    var mono: Boolean = true,     // print files in black on white, whatever colours the design shows
)

object Renderer {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val invertFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
        -1f, 0f, 0f, 0f, 255f,
        0f, -1f, 0f, 0f, 255f,
        0f, 0f, -1f, 0f, 255f,
        0f, 0f, 0f, 1f, 0f)))

    fun invertColor(c: Int) = Color.argb(Color.alpha(c), 255 - Color.red(c), 255 - Color.green(c), 255 - Color.blue(c))

    /** Draws one element. The canvas must already be in page millimetres. */
    /** The colour an element's ink takes in an output file. */
    fun outColor(c: Int, o: ExportOptions): Int {
        val k = if (o.mono) Color.argb(Color.alpha(c), 0, 0, 0) else c
        return if (o.invert) invertColor(k) else k
    }

    private val monoCache = java.util.WeakHashMap<Bitmap, Bitmap>()
    /** A picture as black ink only: dark parts black, light parts clear. */
    fun monoBitmap(b: Bitmap): Bitmap = synchronized(monoCache) {
        monoCache[b] ?: run {
            val w = b.width; val h = b.height
            val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
            for (i in px.indices) {
                val c = px[i]
                val lum = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f
                val a = (Color.alpha(c) * (1f - lum)).toInt().coerceIn(0, 255)
                px[i] = Color.argb(a, 0, 0, 0)
            }
            Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).also { monoCache[b] = it }
        }
    }

    fun drawElement(canvas: Canvas, e: Element, export: Boolean, invert: Boolean = false, mono: Boolean = false) {
        if (e.hidden) return
        val g = e.geo()
        canvas.save()
        canvas.concat(e.matrix())
        val ko = if (e.knockout) dstOut else null
        fillPaint.xfermode = ko; bmpPaint.xfermode = ko
        for (op in g.ops) {
            when (op) {
                is Op.Fill -> {
                    fillPaint.style = Paint.Style.FILL
                    fillPaint.shader = null
                    val base = if (mono) Color.argb(Color.alpha(op.color), 0, 0, 0) else op.color
                    fillPaint.color = if (invert) invertColor(base) else base
                    canvas.drawPath(op.path, fillPaint)
                }
                is Op.Img -> {
                    bmpPaint.colorFilter = if (invert) invertFilter else null
                    canvas.drawBitmap(if (mono) monoBitmap(op.bmp) else op.bmp, null, op.rect, bmpPaint)
                    bmpPaint.colorFilter = null
                }
                is Op.Placeholder -> if (!export) drawPlaceholder(canvas, op)
            }
        }
        fillPaint.xfermode = null; bmpPaint.xfermode = null
        canvas.restore()
    }

    private val dstOut = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT)

    /** Lets the background pattern see the elements it must keep clear of. Call before reading geometry. */
    fun prepare(els: List<Element>) { for (e in els) if (e is PatternEl) e.prepare(els) }

    /** Draws a page's elements. Knocked-out elements cut through what is under them, so they draw inside a layer. */
    fun drawPage(canvas: Canvas, els: List<Element>, export: Boolean, invert: Boolean = false, mono: Boolean = false) {
        prepare(els)
        if (els.none { it.knockout && !it.hidden }) { for (e in els) drawElement(canvas, e, export, invert, mono); return }
        val sc = canvas.saveLayer(null, null)
        for (e in els) drawElement(canvas, e, export, invert, mono)
        canvas.restoreToCount(sc)
    }

    /** For vector output: the knocked-out shapes drawn after element [i], joined, in design millimetres. */
    fun knockAfter(els: List<Element>, i: Int): Path? {
        var acc: Path? = null
        for (j in i + 1 until els.size) {
            val k = els[j]
            if (!k.knockout || k.hidden) continue
            for (op in k.geo().ops) if (op is Op.Fill) {
                val p = Path(); op.path.transform(k.matrix(), p)
                acc = if (acc == null) p else Deco.union(acc, p)
            }
        }
        return acc
    }

    /** One filled shape of element [e] on the output page, with later knock-outs cut away. */
    fun vectorPath(e: Element, path: Path, knock: Path?, pm: Matrix): Path {
        var p = Path(); path.transform(e.matrix(), p)
        if (knock != null) {
            val a = RectF(); p.computeBounds(a, false); val b = RectF(); knock.computeBounds(b, false)
            if (RectF.intersects(a, b)) p = Deco.cut(p, knock)
        }
        val out = Path(); p.transform(pm, out)
        out.fillType = p.fillType
        return out
    }

    private val phPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private fun drawPlaceholder(c: Canvas, op: Op.Placeholder) {
        val r = op.rect
        phPaint.style = Paint.Style.FILL; phPaint.color = 0x22000000
        c.drawRect(r, phPaint)
        phPaint.style = Paint.Style.STROKE; phPaint.strokeWidth = r.width() / 150f; phPaint.color = 0xFF666666.toInt()
        phPaint.pathEffect = DashPathEffect(floatArrayOf(r.width() / 40f, r.width() / 60f), 0f)
        c.drawRect(r, phPaint)
        phPaint.pathEffect = null
        phPaint.style = Paint.Style.FILL; phPaint.color = 0xFF555555.toInt(); phPaint.textAlign = Paint.Align.CENTER
        phPaint.textSize = r.width() / 14f
        phPaint.typeface = Fonts.typeface(Fonts.get("tajawal_bold"))
        c.drawText("🖼 اللوكو", r.centerX(), r.centerY() - phPaint.textSize * 0.2f, phPaint)
        phPaint.textSize = r.width() / 22f
        c.drawText(op.label, r.centerX(), r.centerY() + phPaint.textSize * 1.4f, phPaint)
    }

    /**
     * The sheet each file is printed on. One page: the page itself. Two pages: every sheet has the bag's own size
     * (e.g. 20 × 25, upright), and its part of the design lies turned on it, centred, as in the print shop's files.
     */
    fun trimMm(d: Design): Pair<Float, Float> = if (d.pages.size > 1) Pair(minOf(d.widthMm, d.faceHMm), maxOf(d.widthMm, d.faceHMm)) else Pair(d.widthMm, d.heightMm)

    fun pageSizeMm(d: Design, o: ExportOptions, forPdf: Boolean): Pair<Float, Float> {
        val marks = if (forPdf && o.cropMarks) 10f else 0f
        val (tw, th) = trimMm(d)
        return Pair(tw + 2 * o.bleedMm + 2 * marks, th + 2 * o.bleedMm + 2 * marks)
    }

    /** Two pages: turns the current part a quarter so its top faces the sheet's left edge, centred on the sheet. */
    fun sheetMatrix(d: Design): Matrix {
        val (tw, th) = trimMm(d)
        val pw = d.widthMm; val ph = d.heightMm
        return Matrix().apply { setValues(floatArrayOf(0f, 1f, (tw - ph) / 2f, -1f, 0f, (th - pw) / 2f + pw, 0f, 0f, 1f)) }
    }

    /** Matrix from design millimetres to output page millimetres (bleed offset, mirror). */
    fun pageMatrix(d: Design, o: ExportOptions, forPdf: Boolean): Matrix {
        val marks = if (forPdf && o.cropMarks) 10f else 0f
        val off = o.bleedMm + marks
        val m = Matrix()
        if (o.mirror) { m.setScale(-1f, 1f); m.postTranslate(d.widthMm, 0f) }
        if (d.pages.size > 1) m.postConcat(sheetMatrix(d))
        m.postTranslate(off, off)
        return m
    }

    fun bgColor(d: Design, o: ExportOptions): Int? {
        val c = when (o.background) { 1 -> Color.WHITE; 2 -> if (o.mono) Color.WHITE else d.bagColor; else -> return null }
        return if (o.invert && o.background == 1) Color.BLACK else c
    }

    /** Draws the whole design for export. Canvas in output page millimetres. */
    fun drawForExport(canvas: Canvas, d: Design, o: ExportOptions, forPdf: Boolean, pageIndex: Int): Unit = d.onPage(pageIndex) {
        val (pw, ph) = pageSizeMm(d, o, forPdf)
        val marks = if (forPdf && o.cropMarks) 10f else 0f
        bgColor(d, o)?.let {
            fillPaint.color = it; fillPaint.style = Paint.Style.FILL
            canvas.drawRect(marks, marks, pw - marks, ph - marks, fillPaint)
        }
        canvas.save()
        canvas.concat(pageMatrix(d, o, forPdf))
        drawPage(canvas, d.pages[pageIndex], true, o.invert, o.mono)
        canvas.restore()
        if (forPdf && o.cropMarks) drawCropMarks(canvas, d, o)
    }

    private fun drawCropMarks(c: Canvas, d: Design, o: ExportOptions) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.BLACK; p.style = Paint.Style.STROKE; p.strokeWidth = 0.1f
        val off = 10f + o.bleedMm
        val (tw, th) = trimMm(d)
        val x0 = off; val y0 = off; val x1 = off + tw; val y1 = off + th
        val g = o.bleedMm + 1.5f; val len = 6f
        for ((x, sx) in listOf(x0 to -1f, x1 to 1f)) for ((y, sy) in listOf(y0 to -1f, y1 to 1f)) {
            c.drawLine(x + sx * g, y, x + sx * (g + len), y, p)
            c.drawLine(x, y + sy * g, x, y + sy * (g + len), p)
        }
    }
}

object Exporter {
    private const val PT_PER_MM = 72f / 25.4f

    /** File name the print shop uses: "<name> <w>ب<h>", e.g. "مأكولات السوري 25ب30". */
    fun printName(d: Design): String {
        val n = d.name.trim().ifEmpty { "تصميم" }.replace(Regex("[\\\\/:*?\"<>|\\n]"), " ").replace(Regex("\\s+"), " ").trim().take(40)
        val w = SvgNum.f(minOf(d.faceW, d.faceH) / 10f, 1); val h = SvgNum.f(maxOf(d.faceW, d.faceH) / 10f, 1)
        return "$n ${w}ب$h"
    }

    fun safeName(d: Design): String {
        val n = d.name.trim().ifEmpty { "design" }.replace(Regex("[\\\\/:*?\"<>|\\n]"), "_").take(40)
        val w = SvgNum.f(d.widthMm / 10f, 1); val h = SvgNum.f(d.heightMm / 10f, 1)
        return "${n}_${w}x${h}"
    }

    fun pngPixels(d: Design, o: ExportOptions): Pair<Int, Int> {
        val (pw, ph) = Renderer.pageSizeMm(d, o, false)
        return Pair(Math.round(pw / 25.4f * o.dpi), Math.round(ph / 25.4f * o.dpi))
    }

    // ---------- PDF (vector) ----------
    fun writePdf(d: Design, o: ExportOptions, out: OutputStream, faces: List<Int>? = null) = PdfWriter.write(d, o, out, faces)

    // ---------- SVG (vector) ----------
    fun buildSvg(d: Design, o: ExportOptions, pageIndex: Int): String = d.onPage(pageIndex) {
        val (pw, ph) = Renderer.pageSizeMm(d, o, false)
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" version=\"1.1\" ")
        sb.append("width=\"").append(SvgNum.f(pw)).append("mm\" height=\"").append(SvgNum.f(ph)).append("mm\" ")
        sb.append("viewBox=\"0 0 ").append(SvgNum.f(pw)).append(' ').append(SvgNum.f(ph)).append("\">\n")
        sb.append("<title>").append(xml(d.name)).append("</title>\n")
        Renderer.bgColor(d, o)?.let { sb.append("<rect x=\"0\" y=\"0\" width=\"${SvgNum.f(pw)}\" height=\"${SvgNum.f(ph)}\" fill=\"${hex(it)}\"/>\n") }
        val pm = Renderer.pageMatrix(d, o, false)
        val els = d.pages[pageIndex]
        Renderer.prepare(els)
        for ((ei, e) in els.withIndex()) {
            if (e.hidden || e.knockout) continue
            val knock = Renderer.knockAfter(els, ei)
            val m = Matrix(e.matrix()); m.postConcat(pm)
            sb.append("<g id=\"").append(xml(e.label())).append("\">\n")
            for (op in e.geo().ops) {
                when (op) {
                    is Op.Fill -> {
                        val p = Renderer.vectorPath(e, op.path, knock, pm)
                        val data = PathToSvg.convert(p, 3)
                        if (data.isEmpty()) continue
                        val col = Renderer.outColor(op.color, o)
                        sb.append("<path fill=\"").append(hex(col)).append('"')
                        if (Color.alpha(col) < 255) sb.append(" fill-opacity=\"").append(SvgNum.f(Color.alpha(col) / 255f)).append('"')
                        sb.append(" fill-rule=\"").append(if (p.fillType == Path.FillType.EVEN_ODD) "evenodd" else "nonzero").append("\" d=\"").append(data).append("\"/>\n")
                    }
                    is Op.Img -> {
                        val src = if (o.mono) Renderer.monoBitmap(op.bmp) else op.bmp
                        val bmp = if (o.invert) invertBitmap(src) else src
                        val bos = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.PNG, 100, bos)
                        val b64 = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
                        val v = FloatArray(9); m.getValues(v)
                        sb.append("<image x=\"${SvgNum.f(op.rect.left)}\" y=\"${SvgNum.f(op.rect.top)}\" width=\"${SvgNum.f(op.rect.width())}\" height=\"${SvgNum.f(op.rect.height())}\" preserveAspectRatio=\"none\" ")
                        sb.append("transform=\"matrix(${SvgNum.f(v[0], 6)} ${SvgNum.f(v[3], 6)} ${SvgNum.f(v[1], 6)} ${SvgNum.f(v[4], 6)} ${SvgNum.f(v[2], 4)} ${SvgNum.f(v[5], 4)})\" ")
                        sb.append("xlink:href=\"data:image/png;base64,").append(b64).append("\" href=\"data:image/png;base64,").append(b64).append("\"/>\n")
                    }
                    is Op.Placeholder -> {}
                }
            }
            sb.append("</g>\n")
        }
        sb.append("</svg>\n")
        return sb.toString()
    }

    private fun invertBitmap(b: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(); p.colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)))
        c.drawBitmap(b, 0f, 0f, p)
        return out
    }

    private fun hex(c: Int) = String.format("#%02X%02X%02X", Color.red(c), Color.green(c), Color.blue(c))
    private fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    // ---------- PNG (high resolution, written in strips so large sizes fit in memory) ----------
    fun writePng(d: Design, o: ExportOptions, pageIndex: Int, out: OutputStream, progress: (Float) -> Unit = {}): Unit = d.onPage(pageIndex) {
        val (pw, ph) = Renderer.pageSizeMm(d, o, false)
        val (W, H) = pngPixels(d, o)
        val pxPerMm = W / pw
        val stripH = (4_000_000 / W).coerceIn(16, 1024)
        val strip = Bitmap.createBitmap(W, stripH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(strip)
        val row = IntArray(W)
        val rowBytes = ByteArray(1 + W * 4)

        val dos = DataOutputStream(out)
        dos.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A))
        chunk(dos, "IHDR", ByteArrayOutputStream().also { b -> DataOutputStream(b).apply { writeInt(W); writeInt(H); writeByte(8); writeByte(6); writeByte(0); writeByte(0); writeByte(0) } }.toByteArray())
        val ppm = Math.round(o.dpi / 0.0254)
        chunk(dos, "pHYs", ByteArrayOutputStream().also { b -> DataOutputStream(b).apply { writeInt(ppm.toInt()); writeInt(ppm.toInt()); writeByte(1) } }.toByteArray())
        val idat = IdatStream(dos)
        val def = Deflater(6)
        val z = DeflaterOutputStream(idat, def, 1 shl 16)
        var y0 = 0
        while (y0 < H) {
            val h = minOf(stripH, H - y0)
            strip.eraseColor(Color.TRANSPARENT)
            canvas.save()
            canvas.translate(0f, -y0.toFloat())
            canvas.scale(pxPerMm, pxPerMm)
            Renderer.drawForExport(canvas, d, o, false, pageIndex)
            canvas.restore()
            for (r in 0 until h) {
                strip.getPixels(row, 0, W, 0, r, W, 1)
                rowBytes[0] = 0
                var k = 1
                for (x in 0 until W) {
                    val c = row[x]
                    rowBytes[k] = (c shr 16).toByte(); rowBytes[k + 1] = (c shr 8).toByte(); rowBytes[k + 2] = c.toByte(); rowBytes[k + 3] = (c ushr 24).toByte()
                    k += 4
                }
                z.write(rowBytes)
            }
            y0 += h
            progress(y0.toFloat() / H)
        }
        z.finish(); def.end()
        idat.flushChunk()
        chunk(dos, "IEND", ByteArray(0))
        dos.flush()
        strip.recycle()
    }

    private fun chunk(out: DataOutputStream, type: String, data: ByteArray, len: Int = data.size) {
        out.writeInt(len)
        val t = type.toByteArray(Charsets.US_ASCII)
        out.write(t); out.write(data, 0, len)
        val crc = CRC32(); crc.update(t); crc.update(data, 0, len)
        out.writeInt(crc.value.toInt())
    }

    private class IdatStream(val out: DataOutputStream) : OutputStream() {
        val buf = ByteArray(1 shl 18); var n = 0
        override fun write(b: Int) { if (n == buf.size) flushChunk(); buf[n++] = b.toByte() }
        override fun write(b: ByteArray, off: Int, len: Int) {
            var o = off; var l = len
            while (l > 0) { if (n == buf.size) flushChunk(); val c = minOf(l, buf.size - n); System.arraycopy(b, o, buf, n, c); n += c; o += c; l -= c }
        }
        fun flushChunk() { if (n > 0) { chunk(out, "IDAT", buf, n); n = 0 } }
    }

    /** Small preview image for the saved-designs list. */
    fun thumbnail(d: Design, maxPx: Int): Bitmap = d.onPage(0) {
        if (d.pages.size > 1) return sheets(d, maxPx, 1)
        val s = maxPx / maxOf(d.widthMm, d.heightMm)
        val b = Bitmap.createBitmap((d.widthMm * s).toInt().coerceAtLeast(1), (d.heightMm * s).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(d.bagColor)
        c.scale(s, s)
        Renderer.drawPage(c, d.pages[0], true)
        return b
    }

    /** The first [count] sheets of a two-page design as they print, side by side (sheet 1 on the right). */
    fun sheets(d: Design, maxPx: Int, count: Int = d.pages.size): Bitmap {
        val (tw, th) = Renderer.trimMm(d)
        val gap = if (count > 1) tw * 0.05f else 0f
        val totalW = tw * count + gap * (count - 1)
        val s = maxPx / maxOf(totalW, th)
        val b = Bitmap.createBitmap((totalW * s).toInt().coerceAtLeast(1), (th * s).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        if (count > 1) c.drawColor(0xFF90A4AE.toInt())
        val bg = Paint().apply { color = d.bagColor }
        c.scale(s, s)
        for (pi in 0 until count) d.onPage(pi) {
            c.save()
            c.translate((count - 1 - pi) * (tw + gap), 0f)
            c.drawRect(0f, 0f, tw, th, bg)
            c.concat(Renderer.sheetMatrix(d))
            Renderer.drawPage(c, d.pages[pi], true)
            c.restore()
        }
        return b
    }

    @Suppress("unused")
    private fun rectOf(r: RectF) = r
}
