package com.ibrahim.bagprint

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Path
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/**
 * A small PDF writer made for print files: every shape and every letter is written as a
 * vector outline (no fonts needed at the print shop), pages have exact millimetre sizes,
 * and TrimBox / BleedBox are set for the printer.
 */
object PdfWriter {
    private const val PT = 72f / 25.4f

    private class Obj(val id: Int, var data: ByteArray = ByteArray(0))

    const val A4W = 210f
    const val A4H = 297f
    private const val A4_MARGIN = 5f

    /**
     * Where the design page (pw × ph mm) goes on an A4 sheet: a landscape design is turned a quarter
     * turn so its top faces the left edge (as in the print shop's files), then scaled to fit and centred.
     * Returns PDF "cm" values in y-down millimetres.
     */
    fun a4Scale(pw: Float, ph: Float): Float {
        val rotate = pw > ph
        val cw = if (rotate) ph else pw; val ch = if (rotate) pw else ph
        return minOf((A4W - 2 * A4_MARGIN) / cw, (A4H - 2 * A4_MARGIN) / ch)
    }

    /** [fixed]: one scale for every page of a design, so the sheets of one face print at the same size. */
    fun a4Placement(pw: Float, ph: Float, fixed: Float? = null): FloatArray {
        val rotate = pw > ph
        val cw = if (rotate) ph else pw; val ch = if (rotate) pw else ph
        val s = fixed ?: minOf((A4W - 2 * A4_MARGIN) / cw, (A4H - 2 * A4_MARGIN) / ch)
        val tx = (A4W - cw * s) / 2f; val ty = (A4H - ch * s) / 2f
        return if (rotate) floatArrayOf(0f, s, -s, 0f, tx + s * ph, ty) else floatArrayOf(s, 0f, 0f, s, tx, ty)
    }

    fun write(d: Design, o: ExportOptions, out: OutputStream, faces: List<Int>? = null) {
        val marks = if (o.cropMarks) 10f else 0f
        val objs = ArrayList<Obj>()
        fun newObj(): Obj { val ob = Obj(objs.size + 1); objs.add(ob); return ob }
        val catalog = newObj()
        val pages = newObj()
        val info = newObj()
        val pageIds = ArrayList<Int>()

        for (pi in (faces ?: d.pages.indices.toList())) d.onPage(pi) {
            val (pw, ph) = Renderer.pageSizeMm(d, o, true)
            val sheetW = if (o.a4) A4W else pw
            val sheetH = if (o.a4) A4H else ph
            val page = newObj()
            val contents = newObj()
            pageIds.add(page.id)
            val images = LinkedHashMap<String, Int>()
            val cs = StringBuilder()
            // millimetres, y down
            cs.append(n(PT)).append(" 0 0 ").append(n(-PT)).append(" 0 ").append(n(sheetH * PT)).append(" cm\n")
            if (o.a4) { val a = a4Placement(pw, ph, if (d.pages.size > 1) minOf(1f, A4W / pw, A4H / ph) else null); cs.append(a.joinToString(" ") { n(it) }).append(" cm\n") }
            Renderer.bgColor(d, o)?.let { c ->
                cs.append(rgb(c)).append(" rg\n")
                cs.append(n(marks)).append(' ').append(n(marks)).append(' ').append(n(pw - 2 * marks)).append(' ').append(n(ph - 2 * marks)).append(" re f\n")
            }
            val pm = Renderer.pageMatrix(d, o, true)
            val els = d.pages[pi]
            Renderer.prepare(els)
            for ((ei, e) in els.withIndex()) {
                if (e.hidden || e.knockout) continue
                val knock = Renderer.knockAfter(els, ei)
                val m = Matrix(e.matrix()); m.postConcat(pm)
                for (op in e.geo().ops) {
                    when (op) {
                        is Op.Fill -> {
                            val p = Renderer.vectorPath(e, op.path, knock, pm)
                            val col = Renderer.outColor(op.color, o)
                            cs.append(rgb(col)).append(" rg\n")
                            val before = cs.length
                            appendPath(cs, p)
                            if (cs.length == before) continue
                            cs.append(if (p.fillType == Path.FillType.EVEN_ODD) "f*\n" else "f\n")
                        }
                        is Op.Img -> {
                            val src = if (o.mono) Renderer.monoBitmap(op.bmp) else op.bmp
                            val bmp = if (o.invert) invertBitmap(src) else src
                            val key = System.identityHashCode(src).toString() + (if (o.invert) "i" else "")
                            if (!images.containsKey(key)) images[key] = addImage(bmp, ::newObj).first
                            val im = Matrix()
                            im.setScale(op.rect.width(), -op.rect.height())
                            im.postTranslate(op.rect.left, op.rect.bottom)
                            im.postConcat(m)
                            val v = FloatArray(9); im.getValues(v)
                            cs.append("q ").append(n(v[0])).append(' ').append(n(v[3])).append(' ').append(n(v[1])).append(' ').append(n(v[4]))
                                .append(' ').append(n(v[2])).append(' ').append(n(v[5])).append(" cm /Im").append(imgIndexOf(images, key)).append(" Do Q\n")
                        }
                        is Op.Placeholder -> {}
                    }
                }
            }
            if (o.cropMarks) {
                cs.append("0 0 0 RG 0.1 w\n")
                val off = 10f + o.bleedMm
                val (tw, th) = Renderer.trimMm(d)
                val x0 = off; val y0 = off; val x1 = off + tw; val y1 = off + th
                val g = o.bleedMm + 1.5f; val len = 6f
                for ((x, sx) in listOf(x0 to -1f, x1 to 1f)) for ((y, sy) in listOf(y0 to -1f, y1 to 1f)) {
                    cs.append(n(x + sx * g)).append(' ').append(n(y)).append(" m ").append(n(x + sx * (g + len))).append(' ').append(n(y)).append(" l S\n")
                    cs.append(n(x)).append(' ').append(n(y + sy * g)).append(" m ").append(n(x)).append(' ').append(n(y + sy * (g + len))).append(" l S\n")
                }
            }
            val raw = cs.toString().toByteArray(Charsets.US_ASCII)
            val z = deflate(raw)
            contents.data = concat("<< /Length ${z.size} /Filter /FlateDecode >>\nstream\n".toByteArray(), z, "\nendstream".toByteArray())

            val trim = marks + o.bleedMm
            val xo = if (images.isEmpty()) "" else " /XObject << " + images.entries.mapIndexed { i, en -> "/Im${i + 1} ${en.value} 0 R" }.joinToString(" ") + " >>"
            val pwPt = sheetW * PT; val phPt = sheetH * PT
            val boxes = if (o.a4) "" else
                " /BleedBox [${n(marks * PT)} ${n(marks * PT)} ${n((pw - marks) * PT)} ${n((ph - marks) * PT)}]" +
                " /TrimBox [${n(trim * PT)} ${n(trim * PT)} ${n((pw - trim) * PT)} ${n((ph - trim) * PT)}]"
            page.data = ("<< /Type /Page /Parent ${pages.id} 0 R /MediaBox [0 0 ${n(pwPt)} ${n(phPt)}]" + boxes +
                " /Resources << /ProcSet [/PDF /ImageC]$xo >> /Contents ${contents.id} 0 R >>").toByteArray()
        }
        catalog.data = "<< /Type /Catalog /Pages ${pages.id} 0 R >>".toByteArray()
        pages.data = "<< /Type /Pages /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] /Count ${pageIds.size} >>".toByteArray()
        info.data = "<< /Title ${utf16(d.name)} /Producer ${utf16("مصمم طبعات الأكياس")} /Creator ${utf16("Bag Print Designer")} >>".toByteArray()

        // write the file
        val bos = CountingStream(out)
        bos.write("%PDF-1.4\n%\u00E2\u00E3\u00CF\u00D3\n".toByteArray(Charsets.ISO_8859_1))
        val offsets = LongArray(objs.size)
        for (ob in objs) {
            offsets[ob.id - 1] = bos.count
            bos.write("${ob.id} 0 obj\n".toByteArray()); bos.write(ob.data); bos.write("\nendobj\n".toByteArray())
        }
        val xref = bos.count
        val sb = StringBuilder()
        sb.append("xref\n0 ${objs.size + 1}\n0000000000 65535 f \n")
        for (off in offsets) sb.append(String.format(java.util.Locale.US, "%010d 00000 n \n", off))
        sb.append("trailer\n<< /Size ${objs.size + 1} /Root ${catalog.id} 0 R /Info ${info.id} 0 R >>\nstartxref\n$xref\n%%EOF\n")
        bos.write(sb.toString().toByteArray())
        bos.flush()
    }

    private fun imgIndexOf(images: LinkedHashMap<String, Int>, key: String): Int = images.keys.indexOf(key) + 1

    private fun addImage(bmp: Bitmap, newObj: () -> Obj): Pair<Int, Int> {
        val w = bmp.width; val h = bmp.height
        val px = IntArray(w * h); bmp.getPixels(px, 0, w, 0, 0, w, h)
        val rgbBytes = ByteArray(w * h * 3); val alpha = ByteArray(w * h)
        var hasAlpha = false
        for (i in 0 until w * h) {
            val c = px[i]
            rgbBytes[i * 3] = (c shr 16).toByte(); rgbBytes[i * 3 + 1] = (c shr 8).toByte(); rgbBytes[i * 3 + 2] = c.toByte()
            val a = c ushr 24; alpha[i] = a.toByte(); if (a != 255) hasAlpha = true
        }
        var maskId = -1
        if (hasAlpha) {
            val mo = newObj()
            val z = deflate(alpha)
            mo.data = concat("<< /Type /XObject /Subtype /Image /Width $w /Height $h /ColorSpace /DeviceGray /BitsPerComponent 8 /Filter /FlateDecode /Length ${z.size} >>\nstream\n".toByteArray(), z, "\nendstream".toByteArray())
            maskId = mo.id
        }
        val io = newObj()
        val z = deflate(rgbBytes)
        val sm = if (maskId > 0) " /SMask $maskId 0 R" else ""
        io.data = concat("<< /Type /XObject /Subtype /Image /Width $w /Height $h /ColorSpace /DeviceRGB /BitsPerComponent 8 /Interpolate true$sm /Filter /FlateDecode /Length ${z.size} >>\nstream\n".toByteArray(), z, "\nendstream".toByteArray())
        return Pair(io.id, maskId)
    }

    private fun appendPath(cs: StringBuilder, p: Path) {
        PathWalker.walk(p, object : PathSink {
            override fun move(x: Float, y: Float) { cs.append(n(x)).append(' ').append(n(y)).append(" m\n") }
            override fun line(x: Float, y: Float) { cs.append(n(x)).append(' ').append(n(y)).append(" l\n") }
            override fun cubic(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) {
                cs.append(n(x1)).append(' ').append(n(y1)).append(' ').append(n(x2)).append(' ').append(n(y2)).append(' ').append(n(x)).append(' ').append(n(y)).append(" c\n")
            }
            override fun close() { cs.append("h\n") }
        })
    }

    private fun invertBitmap(b: Bitmap): Bitmap {
        val w = b.width; val h = b.height
        val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) px[i] = (px[i] and 0xFF000000.toInt()) or (px[i].inv() and 0x00FFFFFF)
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun n(v: Float) = SvgNum.f(v, 4)
    private fun rgb(c: Int) = "${n(Color.red(c) / 255f)} ${n(Color.green(c) / 255f)} ${n(Color.blue(c) / 255f)}"

    private fun utf16(s: String): String {
        val sb = StringBuilder("<FEFF")
        for (ch in s) sb.append(String.format("%04X", ch.code))
        return sb.append('>').toString()
    }

    private fun deflate(b: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        val d = Deflater(6)
        DeflaterOutputStream(bos, d).use { it.write(b) }
        d.end()
        return bos.toByteArray()
    }

    private fun concat(vararg parts: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream(); parts.forEach { bos.write(it) }; return bos.toByteArray()
    }

    private class CountingStream(val out: OutputStream) : OutputStream() {
        var count = 0L
        override fun write(b: Int) { out.write(b); count++ }
        override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); count += len }
        override fun flush() = out.flush()
    }
}
