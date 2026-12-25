package com.ibrahim.bagprint

import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** Decorations for text and frames for logos. Everything is built as filled vector shapes. */
object Deco {
    val textStyles = listOf("بدون", "شريط (ربن)", "صندوق ممتلئ", "صندوق بإطار", "خطوط على الجانبين", "خط تحت النص", "شريط بزوايا مقصوصة")
    val logoFrames = listOf("بدون إطار", "دائرة", "دائرة مزدوجة", "مربع بزوايا دائرية", "مربع", "سداسي", "دائرة منقطة", "شعار بشريط (مثل الختم)", "نجمة مسننة (ختم)")

    /** Removes [cut] from [shape]. Falls back to the plain shape when the device cannot do it. */
    fun cut(shape: Path, cut: Path): Path {
        val r = Path(shape)
        // keep each path's own fill rule (a logo uses even-odd)
        val c = Path(cut)
        return try { if (r.op(c, Path.Op.DIFFERENCE)) r else shape } catch (_: Throwable) { shape }
    }

    fun union(a: Path, b: Path): Path {
        val r = Path(a)
        return try { if (r.op(b, Path.Op.UNION)) r else Path(a).apply { addPath(b) } } catch (_: Throwable) { Path(a).apply { addPath(b) } }
    }

    /** A ribbon banner around rectangle [r]: the band plus two folded tails. Returns band and tails separately. */
    fun ribbon(r: RectF, notched: Boolean = true): Pair<Path, Path> {
        val band = Path()
        Shapes.rect(band, r.left, r.top, r.right, r.bottom)
        val h = r.height()
        val tails = Path()
        val drop = h * 0.28f
        val tw = h * 0.95f
        val gap = h * 0.07f
        // left tail
        val lx = r.left - gap
        Shapes.poly(tails, lx, r.top + drop, lx - tw, r.top + drop, lx - tw + (if (notched) tw * 0.38f else 0f), (r.top + r.bottom) / 2 + drop, lx - tw, r.bottom + drop, lx, r.bottom + drop)
        // right tail
        val rx = r.right + gap
        Shapes.poly(tails, rx, r.top + drop, rx + tw, r.top + drop, rx + tw - (if (notched) tw * 0.38f else 0f), (r.top + r.bottom) / 2 + drop, rx + tw, r.bottom + drop, rx, r.bottom + drop)
        // small fold triangles joining band and tails
        Shapes.poly(tails, r.left, r.bottom, lx, r.bottom + drop, lx, r.bottom)
        Shapes.poly(tails, r.right, r.bottom, rx, r.bottom, rx, r.bottom + drop)
        return Pair(band, tails)
    }

    /** Decorates a text outline. Returns the new fill path. [b] is the text's ink box. */
    fun decorateText(style: Int, text: Path, b: RectF, size: Float): Path {
        val pad = size * 0.35f
        val stroke = max(size * 0.07f, 0.15f)
        val box = RectF(b.left - pad, b.top - pad * 0.7f, b.right + pad, b.bottom + pad * 0.7f)
        return when (style) {
            1 -> { val (band, tails) = ribbon(box); val p = cut(band, text); p.addPath(tails); p }
            2 -> { val s = Path(); Shapes.roundRect(s, box.left, box.top, box.right, box.bottom, box.height() * 0.28f); cut(s, text) }
            3 -> {
                val p = Path(text)
                Shapes.roundRect(p, box.left, box.top, box.right, box.bottom, box.height() * 0.25f)
                Shapes.roundRectRev(p, box.left + stroke, box.top + stroke, box.right - stroke, box.bottom - stroke, (box.height() * 0.25f - stroke).coerceAtLeast(0f))
                p
            }
            4 -> {
                val p = Path(text)
                val len = max(b.width() * 0.22f, size * 1.2f)
                val cy = b.centerY()
                val g = pad
                Shapes.rect(p, b.left - g - len, cy - stroke / 2, b.left - g, cy + stroke / 2)
                Shapes.rect(p, b.right + g, cy - stroke / 2, b.right + g + len, cy + stroke / 2)
                val d = stroke * 2.2f
                Shapes.poly(p, b.left - g - len - d * 2, cy, b.left - g - len - d, cy - d, b.left - g - len, cy, b.left - g - len - d, cy + d)
                Shapes.poly(p, b.right + g + len + d * 2, cy, b.right + g + len + d, cy - d, b.right + g + len, cy, b.right + g + len + d, cy + d)
                p
            }
            5 -> {
                val p = Path(text)
                val y = b.bottom + pad * 0.5f
                Shapes.rect(p, b.left, y, b.right, y + stroke)
                Shapes.rect(p, b.left + b.width() * 0.15f, y + stroke * 2.2f, b.right - b.width() * 0.15f, y + stroke * 2.9f)
                p
            }
            6 -> {
                val s = Path()
                val c = box.height() * 0.45f
                Shapes.poly(s, box.left, box.top, box.right, box.top, box.right + c, box.centerY(), box.right, box.bottom, box.left, box.bottom, box.left - c, box.centerY())
                cut(s, text)
            }
            else -> text
        }
    }

    class FrameResult(val frame: Path, val band: Path?, val bounds: RectF, val bandOuter: Path? = null)

    /** Frame around a logo of size w×h centred on 0,0. */
    fun logoFrame(style: Int, w: Float, h: Float, padRel: Float, t: Float, bandText: String, bandFont: String): FrameResult? {
        if (style == 0) return null
        val pad = max(w, h) * padRel
        val p = Path()
        var band: Path? = null
        var outer: Path? = null
        val bounds = RectF()
        fun ring(rx: Float, ry: Float, th: Float) {
            Shapes.ellipse(p, 0f, 0f, rx, ry)
            Shapes.ellipse(p, 0f, 0f, (rx - th).coerceAtLeast(0.01f), (ry - th).coerceAtLeast(0.01f), true)
        }
        when (style) {
            1, 7 -> { val r = max(w, h) / 2 + pad + t; ring(r, r, t); bounds.set(-r, -r, r, r) }
            2 -> { val r = max(w, h) / 2 + pad + t * 2.5f; ring(r, r, t); ring(r - t * 1.9f, r - t * 1.9f, t * 0.45f); bounds.set(-r, -r, r, r) }
            3, 4 -> {
                val hw = w / 2 + pad + t; val hh = h / 2 + pad + t
                val rad = if (style == 3) max(hw, hh) * 0.22f else 0f
                Shapes.roundRect(p, -hw, -hh, hw, hh, rad)
                Shapes.roundRectRev(p, -hw + t, -hh + t, hw - t, hh - t, (rad - t).coerceAtLeast(0f))
                bounds.set(-hw, -hh, hw, hh)
            }
            5 -> {
                val r = max(w, h) / 2 / cos(Math.PI / 6).toFloat() + pad + t
                val outer = FloatArray(12); val inner = FloatArray(12)
                for (i in 0 until 6) {
                    val a = Math.PI / 3 * i - Math.PI / 2
                    outer[i * 2] = (r * cos(a)).toFloat(); outer[i * 2 + 1] = (r * sin(a)).toFloat()
                    val ri = r - t / cos(Math.PI / 6).toFloat()
                    inner[i * 2] = (ri * cos(a)).toFloat(); inner[i * 2 + 1] = (ri * sin(a)).toFloat()
                }
                Shapes.poly(p, *outer)
                // inner in reverse order to make a hole
                val rev = FloatArray(12); for (i in 0 until 6) { rev[i * 2] = inner[(5 - i) * 2]; rev[i * 2 + 1] = inner[(5 - i) * 2 + 1] }
                Shapes.poly(p, *rev)
                bounds.set(-r, -r, r, r)
            }
            6 -> {
                val r = max(w, h) / 2 + pad + t
                ring(r, r, t * 0.6f)
                val rd = r + t * 1.6f
                val n = ((2 * Math.PI * rd) / (t * 2.6f)).toInt().coerceIn(12, 120)
                for (i in 0 until n) {
                    val a = 2 * Math.PI * i / n
                    Shapes.ellipse(p, (rd * cos(a)).toFloat(), (rd * sin(a)).toFloat(), t * 0.55f, t * 0.55f)
                }
                val rb = rd + t * 0.6f
                bounds.set(-rb, -rb, rb, rb)
            }
            8 -> {
                val r = max(w, h) / 2 + pad + t
                val teeth = 28
                val ro = r + t * 2.2f
                val pts = FloatArray(teeth * 4)
                for (i in 0 until teeth * 2) {
                    val a = Math.PI * i / teeth - Math.PI / 2
                    val rr = if (i % 2 == 0) ro else ro - t * 1.6f
                    pts[i * 2] = (rr * cos(a)).toFloat(); pts[i * 2 + 1] = (rr * sin(a)).toFloat()
                }
                Shapes.poly(p, *pts)
                Shapes.ellipse(p, 0f, 0f, r, r, true)
                ring(r - t * 0.9f, r - t * 0.9f, t * 0.4f)
                bounds.set(-ro, -ro, ro, ro)
            }
        }
        p.fillType = Path.FillType.WINDING
        if (style == 7) {
            val r = bounds.right
            val bh = r * 0.36f
            val by = r * 0.6f
            val rect = RectF(-r * 1.05f, by - bh / 2, r * 1.05f, by + bh / 2)
            val (b, tails) = ribbon(rect)
            var bandPath = b
            if (bandText.isNotBlank()) {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                Fonts.apply(paint, bandFont, 800)
                paint.textSize = bh * 0.62f
                val s = "\u200F" + bandText
                val tp = Path(); paint.getTextPath(s, 0, s.length, 0f, 0f, tp)
                val tb = RectF(); tp.computeBounds(tb, true)
                val maxW = rect.width() * 0.9f
                val sc = if (tb.width() > maxW) maxW / tb.width() else 1f
                val m = Matrix(); m.setTranslate(-tb.centerX(), -tb.centerY()); m.postScale(sc, sc); m.postTranslate(0f, rect.centerY())
                tp.transform(m)
                bandPath = cut(b, tp)
            }
            bandPath.addPath(tails)
            band = bandPath
            outer = Path(b).apply { addPath(tails) }
            val tb = RectF(); tails.computeBounds(tb, true)
            bounds.union(tb)
        }
        return FrameResult(p, band, bounds, outer)
    }

    @Suppress("unused") private fun hyp(a: Float, b: Float) = sqrt(a * a + b * b)
}
