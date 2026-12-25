package com.ibrahim.bagprint

import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Arabic and Islamic ornaments built from geometry: filled vector shapes only, ready for one-colour printing. */
object Orn {
    fun stroke(p: Path, w: Float, round: Boolean = false): Path {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = w
            strokeJoin = if (round) Paint.Join.ROUND else Paint.Join.MITER; strokeCap = if (round) Paint.Cap.ROUND else Paint.Cap.BUTT
        }
        val o = Path(); paint.getFillPath(p, o); return o
    }

    fun ring(cx: Float, cy: Float, r: Float, t: Float) = Path().apply { Shapes.ellipse(this, cx, cy, r, r); Shapes.ellipse(this, cx, cy, (r - t).coerceAtLeast(0.01f), (r - t).coerceAtLeast(0.01f), true) }
    fun disc(cx: Float, cy: Float, r: Float) = Path().apply { Shapes.ellipse(this, cx, cy, r, r) }

    /** The eight-pointed star (khatam): two squares, one turned. */
    fun star8(cx: Float, cy: Float, r: Float, turn: Double = 0.0): Path = starN(cx, cy, r, r * 0.7654f, 8, turn)

    fun starN(cx: Float, cy: Float, r: Float, inner: Float, n: Int, turn: Double = 0.0) = Path().apply {
        for (i in 0 until n * 2) {
            val a = PI * i / n - PI / 2 + turn; val q = if (i % 2 == 0) r else inner
            val x = cx + (q * cos(a)).toFloat(); val y = cy + (q * sin(a)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }

    /** A star drawn as an outline with a small solid star inside. */
    fun starLine(cx: Float, cy: Float, r: Float, t: Float): Path = Path().apply {
        addPath(stroke(star8(cx, cy, r - t * 0.6f), t)); addPath(star8(cx, cy, r * 0.42f))
    }

    /** A leaf from (x,y) pointing along [a], [len] long. */
    fun leaf(x: Float, y: Float, a: Float, len: Float, fat: Float = 0.36f): Path {
        val p = Path(); p.moveTo(0f, 0f); p.cubicTo(len * 0.25f, -len * fat, len * 0.7f, -len * fat * 0.9f, len, 0f); p.cubicTo(len * 0.7f, len * fat * 0.35f, len * 0.25f, len * fat * 0.45f, 0f, 0f); p.close()
        p.transform(Matrix().apply { setRotate(Math.toDegrees(a.toDouble()).toFloat()); postTranslate(x, y) })
        return p
    }

    /** A curl with leaves: starts at 0,0 along +x, bends up and winds into a spiral. About [s] wide. */
    fun scroll(s: Float, t: Float): Path {
        val out = Path()
        val pts = ArrayList<FloatArray>()
        // a gentle stem, then a tightening spiral
        val turns = 2.55 * PI; val r0 = s * 0.3f
        val cx = s * 0.66f; val cy = -r0 * 0.98f
        for (i in 0..18) { val u = i / 18f; pts.add(floatArrayOf(cx * u, -s * 0.05f * sin(PI * u).toFloat())) }
        for (i in 1..70) { val u = i / 70f; val a = PI / 2 - turns * u; val r = r0 * exp(-1.75f * u); pts.add(floatArrayOf(cx + (r * cos(a)).toFloat(), cy + (r * sin(a)).toFloat())) }
        val l = ArrayList<FloatArray>(); val rr = ArrayList<FloatArray>()
        for (i in pts.indices) {
            val a = pts[maxOf(0, i - 1)]; val b = pts[minOf(pts.size - 1, i + 1)]
            val dx = b[0] - a[0]; val dy = b[1] - a[1]; val d = sqrt(dx * dx + dy * dy).coerceAtLeast(1e-5f)
            val u = i / (pts.size - 1f); val w = t * (0.55f + 0.75f * sin(PI * u).toFloat())
            l.add(floatArrayOf(pts[i][0] - dy / d * w, pts[i][1] + dx / d * w)); rr.add(floatArrayOf(pts[i][0] + dy / d * w, pts[i][1] - dx / d * w))
        }
        out.moveTo(l[0][0], l[0][1]); for (q in l) out.lineTo(q[0], q[1]); for (q in rr.asReversed()) out.lineTo(q[0], q[1]); out.close()
        val e = pts.last(); out.addPath(disc(e[0], e[1], t * 2.1f))
        // leaves on the outer side of the curl
        for ((idx, len) in listOf(9 to 0.2f, 20 to 0.27f, 31 to 0.25f, 42 to 0.2f, 53 to 0.14f)) {
            val a = pts[idx]; val b = pts[idx + 1]
            val dir = Math.atan2((b[1] - a[1]).toDouble(), (b[0] - a[0]).toDouble()).toFloat()
            out.addPath(leaf(a[0], a[1], dir + 0.75f, s * len, 0.34f))
        }
        out.addPath(leaf(pts[12][0], pts[12][1], -0.9f, s * 0.17f, 0.34f))
        return out
    }

    /** A corner ornament filling the square 0..s in both directions, its corner at 0,0. */
    fun corner(s: Float, t: Float): Path {
        val c = scroll(s * 0.8f, t); val out = Path()
        // the curl winds towards the inside of the page (down), then its mirror across the diagonal
        val m = Matrix().apply { setScale(1f, -1f); postTranslate(s * 0.14f, s * 0.1f) }
        out.addPath(c, m)
        m.postConcat(Matrix().apply { setValues(floatArrayOf(0f, 1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)) })
        out.addPath(c, m)
        out.addPath(star8(s * 0.1f, s * 0.1f, s * 0.085f))
        out.addPath(leaf(s * 0.17f, s * 0.17f, (PI / 4).toFloat(), s * 0.3f, 0.26f)); 
        return out
    }

    /** Copies [p] (drawn at the top left corner) to the four corners of a box centred on 0,0. */
    fun four(p: Path, hw: Float, hh: Float): Path {
        val o = Path()
        for (sx in listOf(1f, -1f)) for (sy in listOf(1f, -1f)) o.addPath(p, Matrix().apply { setScale(sx, sy); postTranslate(-hw * sx, -hh * sy) })
        return o
    }

    fun frameLine(hw: Float, hh: Float, t: Float) = Path().apply { Shapes.rect(this, -hw, -hh, hw, hh); Shapes.roundRectRev(this, -hw + t, -hh + t, hw - t, hh - t, 0f) }

    /** A round Islamic rosette: a star polygon of crossing lines with rings and petals. */
    fun rosette(r: Float, t: Float): Path {
        val o = Path()
        o.addPath(ring(0f, 0f, r, t)); o.addPath(ring(0f, 0f, r - t * 2f, t * 0.6f))
        val n = 12; val q = r - t * 3.2f
        for (skip in listOf(5, 4)) {
            val net = Path(); val rr = if (skip == 5) q else q * 0.74f
            for (i in 0 until n) { val a = 2 * PI * i / n; val b = 2 * PI * (i + skip) / n; net.moveTo((rr * cos(a)).toFloat(), (rr * sin(a)).toFloat()); net.lineTo((rr * cos(b)).toFloat(), (rr * sin(b)).toFloat()) }
            o.addPath(stroke(net, t * (if (skip == 5) 0.85f else 0.5f)))
        }
        for (i in 0 until n) { val a = 2 * PI * (i + 0.5) / n; o.addPath(disc((q * 0.93f * cos(a)).toFloat(), (q * 0.93f * sin(a)).toFloat(), q * 0.045f)) }
        o.addPath(starN(0f, 0f, q * 0.2f, q * 0.12f, 12))
        return o
    }

    /** Pointed arch outline from the bottom left, over the top, to the bottom right. */
    fun arch(hw: Float, hh: Float) = Path().apply {
        val sp = (-hh + hw * 1.15f).coerceAtMost(hh * 0.2f)
        moveTo(-hw, hh); lineTo(-hw, sp)
        cubicTo(-hw, sp - (sp + hh) * 0.42f, -hw * 0.5f, -hh + (sp + hh) * 0.2f, 0f, -hh)
        cubicTo(hw * 0.5f, -hh + (sp + hh) * 0.2f, hw, sp - (sp + hh) * 0.42f, hw, sp)
        lineTo(hw, hh); close()
    }

    /** Two leafy branches around a circle of radius [r], open at the top. */
    fun wreath(r: Float, t: Float): Path {
        val o = Path()
        for (sx in listOf(1f, -1f)) {
            val stem = Path()
            for (i in 0..40) { val a = PI / 2 - (i / 40.0) * PI * 0.86; val x = sx * (r * cos(a)).toFloat(); val y = (r * sin(a)).toFloat(); if (i == 0) stem.moveTo(x, y) else stem.lineTo(x, y) }
            o.addPath(stroke(stem, t * 0.7f, true))
            for (i in 1..11) {
                val u = i / 11.5; val a = PI / 2 - u * PI * 0.88
                val x = (r * cos(a)).toFloat(); val y = (r * sin(a)).toFloat(); val dir = (a - PI / 2).toFloat()
                val len = r * (0.3f - 0.012f * i)
                for (side in listOf(0.62f, -0.62f)) {
                    val l = leaf(x, y, dir + side, len, if (side > 0) 0.32f else -0.32f)
                    if (sx < 0) l.transform(Matrix().apply { setScale(-1f, 1f) })
                    o.addPath(l)
                }
            }
        }
        return o
    }

    /** The star between two curls. */
    fun divider(w: Float, t: Float): Path {
        val o = Path(); val s = w * 0.2f
        val c = scroll(s, t)
        for (sx in listOf(1f, -1f)) {
            o.addPath(c, Matrix().apply { setScale(sx, 1f); postTranslate(sx * s * 0.42f, s * 0.2f) })
            val x0 = s * 1.5f; val l = w / 2 - x0
            val ln = Path(); Shapes.poly(ln, x0, s * 0.2f, x0 + l * 0.04f, s * 0.2f - t * 0.7f, x0 + l, s * 0.2f, x0 + l * 0.04f, s * 0.2f + t * 0.7f)
            o.addPath(ln, Matrix().apply { setScale(sx, 1f) })
        }
        o.addPath(starLine(0f, s * 0.08f, s * 0.3f, t))
        return o
    }

    fun row(w: Float, step: Float, f: (Float) -> Path): Path { val n = maxOf(1, Math.round(w / step)); val st = w / n; val o = Path(); for (i in 0 until n) o.addPath(f(-w / 2 + st * (i + 0.5f))); return o }

    /** Rough height of the drawn text or art inside [p]. */
    fun fit(p: Path, cx: Float, cy: Float, w: Float, h: Float): Path {
        val b = TextArt.bounds(p); if (b.isEmpty) return p
        val s = minOf(w / b.width(), h / b.height())
        return Path().also { p.transform(Matrix().apply { setTranslate(-b.centerX(), -b.centerY()); postScale(s, s); postTranslate(cx, cy) }, it) }
    }
}

/** Page backgrounds and page frames: kept out of the stacking order and never moved by the automatic layout. */
fun Element.isBackdrop(pageW: Float): Boolean = this is PatternEl || (this is OrnEl && kind in OrnEl.FRAMES && wMm >= pageW * 0.6f) || (this is FrameEl && !filled && wMm >= pageW * 0.6f)

class OrnEl : Element() {
    var kind = 0
    var wMm = 160f
    var hMm = 200f
    var thickMm = 0.8f

    override val type = "orn"
    override fun label() = "زخرفة"

    companion object {
        val kinds = listOf("إطار بزوايا نباتية", "إطار نجوم ثمانية", "إطار محراب", "إطار معيّنات", "زوايا نباتية", "زوايا نجمية", "شمسة إسلامية", "نجمة ثمانية",
            "فاصل نباتي", "فاصل نجوم", "شريط نجوم ممتلئ", "شريط مشربية", "إكليل ورق", "شمسة مزدوجة")
        /** Kinds that go around the whole page. */
        val FRAMES = setOf(0, 1, 2, 3, 4, 5)
        private val ROUND = setOf(6, 7, 12, 13)

        /** A new ornament with a fitting size for a page. */
        fun make(k: Int, d: Design) = OrnEl().apply {
            kind = k
            val s = minOf(d.widthMm, d.heightMm); val m = d.marginMm * 0.6f
            thickMm = (s * 0.0045f).coerceAtLeast(0.4f)
            when (k) {
                in FRAMES -> { wMm = d.widthMm - 2 * m; hMm = d.heightMm - 2 * m }
                in ROUND -> { wMm = s * 0.45f; hMm = wMm }
                8 -> { wMm = d.widthMm * 0.7f; hMm = wMm * 0.13f }
                9 -> { wMm = d.widthMm * 0.7f; hMm = wMm * 0.06f }
                else -> { wMm = d.widthMm - 2 * d.marginMm; hMm = s * 0.075f }
            }
        }
    }

    override fun scaleBy(f: Float) { wMm = (wMm * f).coerceIn(3f, 3000f); hMm = (hMm * f).coerceIn(2f, 3000f); thickMm = (thickMm * f).coerceIn(0.15f, 20f); invalidate() }

    override fun build(): Geo {
        val hw = wMm / 2; val hh = hMm / 2; val t = thickMm.coerceAtLeast(0.1f); val s = minOf(wMm, hMm)
        val p = Path()
        when (kind) {
            0 -> {
                val c = s * 0.24f; val g = c * 0.1f
                // two lines that stop where the corners begin
                for ((ins, th) in listOf(g - t / 2 to t, g + t * 2.4f to t * 0.55f)) for (sg in listOf(-1f, 1f)) {
                    fun box(x0: Float, y0: Float, x1: Float, y1: Float) = Shapes.rect(p, minOf(x0, x1), minOf(y0, y1), maxOf(x0, x1), maxOf(y0, y1))
                    val e = c * 0.98f
                    box(-hw + e, sg * (hh - ins), hw - e, sg * (hh - ins - th)); box(sg * (hw - ins), -hh + e, sg * (hw - ins - th), hh - e)
                }
                p.addPath(Orn.four(Orn.corner(c, t * 0.8f), hw, hh))
            }
            1 -> {
                val bw = s * 0.075f
                p.addPath(Orn.frameLine(hw, hh, t)); p.addPath(Orn.frameLine(hw - bw - t, hh - bw - t, t * 0.7f))
                val off = t + bw / 2; val r = bw * 0.38f
                fun side(len: Float, at: (Float) -> Pair<Float, Float>) { val n = maxOf(2, Math.round(len / (bw * 1.12f))); for (i in 0 until n) { val (x, y) = at(-len / 2 + len * i / n); p.addPath(Orn.starLine(x, y, r, t * 0.45f)); val (x2, y2) = at(-len / 2 + len * (i + 0.5f) / n); p.addPath(Orn.starN(x2, y2, bw * 0.13f, bw * 0.05f, 4)) } }
                val lw = wMm - 2 * off; val lh = hMm - 2 * off
                side(lw) { Pair(it, -hh + off) }; side(lw) { Pair(-it, hh - off) }; side(lh) { Pair(hw - off, it) }; side(lh) { Pair(-hw + off, -it) }
            }
            2 -> {
                p.addPath(Orn.frameLine(hw, hh, t))
                val g = t * 3f
                val a = Orn.arch(hw - g - t, hh - g - t)
                p.addPath(Orn.stroke(a, t)); p.addPath(Orn.stroke(Orn.arch(hw - g - t * 3.4f, hh - g - t * 3.6f), t * 0.5f))
                // the spandrels above the arch
                val c = minOf(hw * 0.62f, hh * 0.4f)
                val cor = Orn.corner(c * 0.62f, t * 0.6f)
                for (sx in listOf(1f, -1f)) p.addPath(cor, Matrix().apply { setScale(sx, 1f); postTranslate(-sx * (hw - g * 1.6f), -hh + g * 1.6f) })
            }
            3 -> {
                val bw = s * 0.06f
                p.addPath(Orn.frameLine(hw, hh, t)); p.addPath(Orn.frameLine(hw - bw - t, hh - bw - t, t))
                val off = t + bw / 2
                fun side(len: Float, vert: Boolean, at: (Float) -> Pair<Float, Float>) {
                    val n = maxOf(2, Math.round(len / (bw * 1.25f)))
                    for (i in 0 until n) {
                        val (x, y) = at(-len / 2 + len * (i + 0.5f) / n); val a = len / n * 0.46f; val b = bw * 0.36f
                        val rx = if (vert) b else a; val ry = if (vert) a else b
                        val dia = Path(); Shapes.poly(dia, x, y - ry, x + rx, y, x, y + ry, x - rx, y)
                        p.addPath(Orn.stroke(dia, t * 0.5f)); Shapes.poly(p, x, y - ry * 0.42f, x + rx * 0.42f, y, x, y + ry * 0.42f, x - rx * 0.42f, y)
                    }
                }
                val lw = wMm - 2 * (t + bw); val lh = hMm - 2 * (t + bw)
                side(lw, false) { Pair(it, -hh + off) }; side(lw, false) { Pair(it, hh - off) }; side(lh, true) { Pair(hw - off, it) }; side(lh, true) { Pair(-hw + off, it) }
                for (sx in listOf(-1f, 1f)) for (sy in listOf(-1f, 1f)) p.addPath(Orn.star8(sx * (hw - off), sy * (hh - off), bw * 0.42f))
            }
            4 -> p.addPath(Orn.four(Orn.corner(s * 0.3f, t), hw, hh))
            5 -> {
                val c = s * 0.26f; val q = Path()
                for ((o, th) in listOf(0f to t, t * 2.6f to t * 0.55f)) { Shapes.rect(q, c * 0.34f, o, c, o + th); Shapes.rect(q, o, c * 0.34f, o + th, c) }
                q.addPath(Orn.starLine(c * 0.16f, c * 0.16f, c * 0.17f, t * 0.8f))
                for (i in 1..3) { val k = c * (0.16f + 0.13f * i); q.addPath(Orn.star8(k + c * 0.04f, k + c * 0.04f, c * (0.055f - 0.011f * i))) }
                p.addPath(Orn.four(q, hw, hh))
            }
            6 -> p.addPath(Orn.rosette(s / 2, t))
            7 -> { p.addPath(Orn.stroke(Orn.star8(0f, 0f, s / 2 - t), t)); p.addPath(Orn.stroke(Orn.star8(0f, 0f, s / 2 - t * 3.6f), t * 0.5f)); p.addPath(Orn.starLine(0f, 0f, s * 0.24f, t * 0.7f)) }
            8 -> p.addPath(Orn.divider(wMm, t * 0.9f))
            9 -> {
                val r = hh
                p.addPath(Orn.starLine(0f, 0f, r, t * 0.7f))
                for (sx in listOf(-1f, 1f)) { p.addPath(Orn.star8(sx * r * 2.1f, 0f, r * 0.5f)); p.addPath(Orn.star8(sx * r * 3.3f, 0f, r * 0.28f)); val x0 = sx * r * 4f; Shapes.poly(p, x0, -t / 2, sx * hw, 0f, x0, t / 2) }
            }
            10 -> {
                val band = Path(); Shapes.rect(band, -hw, -hh, hw, hh)
                val holes = Orn.row(wMm - hMm * 0.3f, hMm * 0.95f) { x -> Path().apply { addPath(Orn.stroke(Orn.star8(x, 0f, hh * 0.66f), t * 0.8f)); addPath(Orn.star8(x, 0f, hh * 0.3f)) } }
                holes.addPath(Orn.row(wMm - hMm * 0.3f - hMm * 0.95f, hMm * 0.95f) { x -> Orn.starN(x, 0f, hh * 0.17f, hh * 0.07f, 4) })
                p.set(Deco.cut(band, holes))
            }
            11 -> {
                Shapes.rect(p, -hw, -hh, hw, -hh + t); Shapes.rect(p, -hw, hh - t, hw, hh)
                val net = Path(); val st = (hMm - 2 * t) / 2; val n = maxOf(1, Math.round(wMm / st)); val dx = wMm / n; val y0 = -hh + t; val y1 = hh - t
                for (i in 0 until n) { val x = -hw + i * dx; net.moveTo(x, y0); net.lineTo(x + dx, y1); net.moveTo(x + dx, y0); net.lineTo(x, y1) }
                p.addPath(Orn.stroke(net, t * 0.7f))
                for (i in 0 until n) p.addPath(Orn.star8(-hw + (i + 0.5f) * dx, 0f, st * 0.24f))
                for (i in 1 until n) p.addPath(Orn.disc(-hw + i * dx, 0f, st * 0.12f))
            }
            12 -> p.addPath(Orn.wreath(s * 0.42f, t))
            else -> {
                p.addPath(Orn.rosette(s * 0.37f, t * 0.8f))
                for (i in 0 until 24) { val a = 2 * PI * i / 24; val r = s * 0.385f; p.addPath(Orn.leaf((r * cos(a)).toFloat(), (r * sin(a)).toFloat(), a.toFloat(), s * (if (i % 2 == 0) 0.11f else 0.07f), 0.3f)) }
            }
        }
        // knocked-out shapes keep the rule their cut produced
        if (kind != 10) p.fillType = Path.FillType.WINDING
        val b = TextArt.bounds(p); if (kind in FRAMES) b.set(-hw, -hh, hw, hh)
        return Geo(listOf(Op.Fill(p, color)), b)
    }

    override fun writeExtra(o: JSONObject) { o.put("kind", kind); o.put("w", wMm.toDouble()); o.put("h", hMm.toDouble()); o.put("thick", thickMm.toDouble()) }
    override fun readExtra(o: JSONObject) { kind = o.optInt("kind", 0); wMm = o.optDouble("w", 160.0).toFloat(); hMm = o.optDouble("h", 200.0).toFloat(); thickMm = o.optDouble("thick", 0.8).toFloat() }
}

/** A ready drawing (dress, cake, perfume...), alone or inside a small composition. */
class ArtEl : Element() {
    var arts = mutableListOf("dress")
    var style = 0
    var filled = false
    var wMm = 60f

    override val type = "art"
    override fun label() = ArtLib.byId(arts.firstOrNull() ?: "")?.label ?: "رسمة"

    companion object { val styles = listOf("الرسمة وحدها", "داخل دائرة", "داخل إكليل", "دائرة ممتلئة", "بين نجوم وخطوط", "داخل شمسة") }

    override fun scaleBy(f: Float) { wMm = (wMm * f).coerceIn(3f, 2000f); invalidate() }

    private fun art(id: String, cx: Float, cy: Float, s: Float, solid: Boolean): Path {
        val a = ArtLib.byId(id) ?: ArtLib.all[0]
        val p = a.shape(solid).toPath(Matrix().apply { setTranslate(-12f, -12f); postScale(s / 24f, s / 24f); postTranslate(cx, cy) })
        p.fillType = Path.FillType.WINDING
        return p
    }

    override fun build(): Geo {
        val r = wMm / 2; val t = (wMm * 0.014f).coerceAtLeast(0.25f)
        val ids = arts.ifEmpty { mutableListOf("dress") }
        var p = Path()
        /** One to three drawings side by side inside a box [w] wide. */
        fun put(w: Float, cy: Float = 0f, solid: Boolean = filled) {
            if (ids.size == 1) p.addPath(art(ids[0], 0f, cy, w, solid))
            else { val n = minOf(3, ids.size); val s = w / n * 1.05f; for (i in 0 until n) p.addPath(art(ids[i], (i - (n - 1) / 2f) * -w / n, cy, s, solid)) }
        }
        when (style) {
            1 -> { put(r * 1.25f); p.addPath(Orn.ring(0f, 0f, r, t)); p.addPath(Orn.ring(0f, 0f, r - t * 2.4f, t * 0.55f)) }
            2 -> { put(r * 1.05f, -r * 0.04f); p.addPath(Orn.wreath(r * 0.82f, t * 0.9f)) }
            3 -> { val a = Path(); val k = p; p = a; put(r * 1.25f, 0f, true); val ink = p; p = k; p.set(Deco.cut(Orn.disc(0f, 0f, r), ink)); p.addPath(Orn.ring(0f, 0f, r + t * 2.6f, t * 0.8f)) }
            4 -> {
                val h = r * (if (ids.size > 1) 0.95f else 0.62f); put(h)
                for (sx in listOf(-1f, 1f)) { val x = h * 0.5f + r * 0.1f; p.addPath(Orn.star8(sx * (x + r * 0.03f), 0f, r * 0.045f)); Shapes.poly(p, sx * (x + r * 0.1f), -t * 0.6f, sx * r, 0f, sx * (x + r * 0.1f), t * 0.6f) }
            }
            5 -> { put(r * 0.95f); for (i in 0 until 24) { val a = 2 * PI * i / 24; val q = r * 0.78f; p.addPath(Orn.leaf((q * cos(a)).toFloat(), (q * sin(a)).toFloat(), a.toFloat(), r * (if (i % 2 == 0) 0.2f else 0.13f), 0.3f)) }; p.addPath(Orn.ring(0f, 0f, r * 0.74f, t)) }
            else -> put(wMm)
        }
        val b = TextArt.bounds(p); if (b.isEmpty) b.set(-r, -r, r, r)
        return Geo(listOf(Op.Fill(p, color)), b)
    }

    override fun writeExtra(o: JSONObject) { o.put("arts", JSONArray(arts)); o.put("style", style); o.put("fill", filled); o.put("w", wMm.toDouble()) }
    override fun readExtra(o: JSONObject) {
        arts = mutableListOf<String>().apply { o.optJSONArray("arts")?.let { a -> for (i in 0 until a.length()) add(a.getString(i)) } }; if (arts.isEmpty()) arts.add("dress")
        style = o.optInt("style", 0); filled = o.optBoolean("fill", false); wMm = o.optDouble("w", 60.0).toFloat()
    }
}

/** A light repeat over the whole page: the shop's logo or small drawings. It leaves room around the other elements. */
class PatternEl : Element() {
    var source = 0                 // 0 logo, 1 drawings, 2 stars
    var arts = mutableListOf("dress", "handbag", "high-heel")
    var tileMm = 12f
    var gap = 0.9f                 // space between drawings, as a part of their size
    var angle = -20f
    var wMm = 200f
    var hMm = 250f

    override val type = "pat"
    override fun label() = "نقشة الخلفية"

    companion object { val sources = listOf("اللوكو", "رسومات", "نجوم") }

    private var avoid: List<RectF> = emptyList()
    private var logo: VShape? = null
    private var key = ""

    /** Looks at the page's other elements: which logo to repeat and what to keep clear of. */
    fun prepare(els: List<Element>) {
        val l = els.firstOrNull { it is LogoEl && it.traced.isNotEmpty() } as LogoEl?
        val boxes = els.filter { it !== this && !it.hidden && !it.knockout && !it.isBackdrop(wMm) }.map { it.pageBounds() }
        val edges = els.filter { it !== this && !it.hidden && it !is PatternEl && it.isBackdrop(wMm) }.map { it.pageBounds() }
        val k = boxes.joinToString { it.toShortString() } + edges.joinToString { it.toShortString() } + System.identityHashCode(l?.shape())
        if (k == key) return
        key = k; logo = l?.shape(); avoid = boxes; inside = edges.firstOrNull(); invalidate()
    }
    private var inside: RectF? = null

    override fun scaleBy(f: Float) { tileMm = (tileMm * f).coerceIn(3f, 120f); invalidate() }

    override fun build(): Geo {
        val out = Path()
        val lg = if (source == 0) logo else null
        val kinds: List<Path> = when {
            lg != null -> listOf(Orn.fit(lg.toPath().apply { fillType = Path.FillType.EVEN_ODD }, 0f, 0f, tileMm, tileMm))
            source == 1 -> arts.mapNotNull { ArtLib.byId(it) }.map { Orn.fit(it.lineShape.toPath(), 0f, 0f, tileMm, tileMm) }
            else -> listOf(Orn.starLine(0f, 0f, tileMm / 2, tileMm * 0.05f), Orn.starN(0f, 0f, tileMm * 0.18f, tileMm * 0.07f, 4))
        }
        if (kinds.isNotEmpty()) {
            val st = tileMm * (1f + gap); val rowH = st * 0.87f
            val nx = (wMm / st).toInt() + 2; val ny = (hMm / rowH).toInt() + 2
            val area = RectF(inside ?: RectF(cx - wMm / 2, cy - hMm / 2, cx + wMm / 2, cy + hMm / 2)); val pad = if (inside != null) minOf(wMm, hMm) * 0.09f else 2f; area.inset(pad, pad)
            val half = tileMm * 0.62f; val clear = tileMm * 0.12f
            for (j in -ny / 2..ny / 2) for (i in -nx / 2..nx / 2) {
                val x = (i + (if (Math.floorMod(j, 2) == 1) 0.5f else 0f)) * st; val y = j * rowH
                val box = RectF(cx + x - half, cy + y - half, cx + x + half, cy + y + half)
                if (!area.contains(box)) continue
                box.inset(-clear, -clear)
                if (avoid.any { RectF.intersects(it, box) }) continue
                val k = kinds[Math.floorMod(i + j * 2, kinds.size)]
                out.addPath(k, Matrix().apply { setRotate(angle); postTranslate(x, y) })
            }
        }
        out.fillType = if (lg != null) Path.FillType.EVEN_ODD else Path.FillType.WINDING
        return Geo(listOf(Op.Fill(out, color)), RectF(-wMm / 2, -hMm / 2, wMm / 2, hMm / 2))
    }

    override fun writeExtra(o: JSONObject) { o.put("src", source); o.put("arts", JSONArray(arts)); o.put("tile", tileMm.toDouble()); o.put("gap", gap.toDouble()); o.put("ang", angle.toDouble()); o.put("w", wMm.toDouble()); o.put("h", hMm.toDouble()) }
    override fun readExtra(o: JSONObject) {
        source = o.optInt("src", 0); arts = mutableListOf<String>().apply { o.optJSONArray("arts")?.let { a -> for (i in 0 until a.length()) add(a.getString(i)) } }
        tileMm = o.optDouble("tile", 12.0).toFloat(); gap = o.optDouble("gap", 0.9).toFloat(); angle = o.optDouble("ang", -20.0).toFloat(); wMm = o.optDouble("w", 200.0).toFloat(); hMm = o.optDouble("h", 250.0).toFloat()
    }
}

/** The shop's name drawn as a logo: a seal, an arch, a badge and so on. */
class BadgeEl : Element() {
    var text = "اسم المحل"
    var sub = ""
    var fontId = "lalezar"
    var weight = 800
    var style = 0
    var art = "star-four"
    var kashida = 0
    var wMm = 110f

    override val type = "badge"
    override fun label() = "الاسم بشكل شعار"

    companion object {
        val styles = listOf("ختم دائري", "ختم ممتلئ", "قوس فوق الرسمة", "تركيب متداخل", "شعار بشريط", "داخل شمسة", "داخل محراب", "كلمة منتفخة", "نجمة ثمانية", "سطر فاخر")
    }

    override fun scaleBy(f: Float) { wMm = (wMm * f).coerceIn(5f, 2000f); invalidate() }

    private fun paint(font: String, w: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { Fonts.apply(this, font, w); textSize = 100f }
    private fun words() = TextArt.kashida(text.replace('\n', ' ').trim().ifEmpty { "اسم" }, kashida).split(Regex("\\s+"))

    /** The name on one, two or three lines, whichever fills a box of the given shape best. */
    private fun block(w: Float, h: Float, cx: Float = 0f, cy: Float = 0f, tight: Boolean = true): Path {
        val ws = words(); val pt = paint(fontId, weight)
        var best: Path? = null; var bestS = 0f
        for (n in 1..minOf(3, ws.size)) {
            // split so the lines are as even as possible
            val lines = split(ws, n)
            val p = if (tight) TextArt.interlock(pt, lines, 7f) else { val o = Path(); lines.forEachIndexed { i, s -> o.addPath(TextArt.line(pt, s), 0f, i * 110f) }; o }
            val b = TextArt.bounds(p); if (b.isEmpty) continue
            val s = minOf(w / b.width(), h / b.height()); if (s > bestS * 1.05f) { bestS = s; best = p }
        }
        return Orn.fit(best ?: Path(), cx, cy, w, h)
    }

    private fun split(ws: List<String>, n: Int): List<String> {
        if (n == 1) return listOf(ws.joinToString(" "))
        var best: List<String> = listOf(ws.joinToString(" ")); var bl = Int.MAX_VALUE
        fun go(from: Int, left: Int, acc: List<String>) {
            if (left == 1) { val r = acc + ws.drop(from).joinToString(" "); val m = r.maxOf { it.length }; if (m < bl) { bl = m; best = r }; return }
            for (e in from + 1..ws.size - left + 1) go(e, left - 1, acc + ws.subList(from, e).joinToString(" "))
        }
        go(0, n, emptyList()); return best
    }

    private fun small(s: String, w: Float, h: Float, cx: Float, cy: Float) = if (s.isBlank()) Path() else Orn.fit(TextArt.line(paint("tajawal_bold", 700), s.replace('\n', ' ')), cx, cy, w, h)

    /** Text around a circle of radius [r]; it keeps height [h] unless it would take more than [maxA] radians. */
    private fun around(s: String, font: String, r: Float, h: Float, up: Boolean, maxA: Float): Path {
        if (s.isBlank()) return Path()
        val p = TextArt.line(paint(font, weight), s.replace('\n', ' ')); val b = TextArt.bounds(p); if (b.isEmpty) return p
        val k = minOf(h / b.height(), maxA * r / b.width())
        val q = Path(); p.transform(Matrix().apply { setScale(k, k) }, q)
        val qb = TextArt.bounds(q); val lift = (h - qb.height()) / 2f
        return TextArt.onCircle(q, qb, r + lift, up)
    }

    private fun artAt(cx: Float, cy: Float, s: Float, solid: Boolean = true): Path {
        val a = ArtLib.byId(art) ?: return Path()
        return a.shape(solid).toPath(Matrix().apply { setTranslate(-12f, -12f); postScale(s / 24f, s / 24f); postTranslate(cx, cy) }).apply { fillType = Path.FillType.WINDING }
    }

    override fun build(): Geo {
        val r = wMm / 2; val t = wMm * 0.012f; val full = TextArt.kashida(text.replace('\n', ' ').trim(), kashida)
        var p = Path()
        when (style) {
            0, 1 -> {
                // name across the top of the ring, what it sells across the bottom, the drawing in the middle
                val band = r * 0.4f; val ri = r - band - t * 2.4f
                val ink = Path()
                ink.addPath(around(full, fontId, ri + band * 0.16f, band * 0.74f, true, 3.6f))
                val under = around(sub, "tajawal_bold", ri + band * 0.3f, band * 0.4f, false, 2.3f)
                ink.addPath(under)
                if (sub.isBlank()) for (i in -2..2) { val a = PI / 2 + i * 0.22; ink.addPath(Orn.star8(((ri + band / 2) * cos(a)).toFloat(), ((ri + band / 2) * sin(a)).toFloat(), band * (if (i == 0) 0.2f else 0.12f))) }
                else for (sx in listOf(-1f, 1f)) { val a = 0.42; ink.addPath(Orn.star8(sx * ((ri + band / 2) * cos(a)).toFloat(), ((ri + band / 2) * sin(a)).toFloat(), band * 0.15f)) }
                if (style == 0) {
                    p.addPath(ink); p.addPath(Orn.ring(0f, 0f, r, t * 1.3f)); p.addPath(Orn.ring(0f, 0f, r - t * 2.1f, t * 0.5f)); p.addPath(Orn.ring(0f, 0f, ri, t * 0.7f))
                    p.addPath(artAt(0f, 0f, ri * 1.3f))
                } else {
                    val edge = Orn.starN(0f, 0f, r, r * 0.965f, 40)
                    val hole = Path(ink); hole.addPath(Orn.disc(0f, 0f, ri))
                    p.set(Deco.cut(edge, hole)); p = Deco.union(p, Orn.ring(0f, 0f, ri - t * 1.6f, t * 0.6f)); p = Deco.union(p, artAt(0f, 0f, ri * 1.25f))
                }
            }
            2 -> {
                val a = TextArt.line(paint(fontId, weight), full); val w = TextArt.warp(a, 1, 0.34f)
                val nm = Orn.fit(w, 0f, 0f, wMm, wMm * 0.75f); val b = TextArt.bounds(nm); p.addPath(nm)
                val s = wMm * 0.32f; val y = b.bottom + s * 0.14f
                p.addPath(artAt(0f, y, s))
                val sb = small(sub, wMm * 0.62f, wMm * 0.075f, 0f, y + s * 0.5f + wMm * 0.085f); p.addPath(sb)
                for (sx in listOf(-1f, 1f)) { val x0 = sx * s * 0.62f; val x1 = x0 + sx * t * 3.2f; Shapes.poly(p, x1, y + s * 0.24f - t * 0.5f, sx * r * 0.92f, y + s * 0.24f, x1, y + s * 0.24f + t * 0.5f); p.addPath(Orn.star8(x0, y + s * 0.24f, t * 2f)) }
            }
            3 -> {
                val nm = block(wMm, wMm * 0.8f); p.addPath(nm)
                if (sub.isNotBlank()) { val b = TextArt.bounds(nm); val h = wMm * 0.075f; val y = b.bottom + h * 1.25f; val s = small(sub, wMm * 0.66f, h, 0f, y); val sb = TextArt.bounds(s); p.addPath(s)
                    for (sx in listOf(-1f, 1f)) { val x0 = sx * (sb.width() / 2 + t * 3); if (r - Math.abs(x0) > t * 4) Shapes.rect(p, minOf(x0, sx * r), y - t * 0.4f, maxOf(x0, sx * r), y + t * 0.4f) } }
            }
            4 -> {
                // a drawing in a ring with the name on a ribbon across it
                val rr = r * 0.62f; val bh = r * 0.44f; val y = rr * 0.55f
                val rect = RectF(-r * 0.78f, y - bh / 2, r * 0.78f, y + bh / 2)
                val (bandP, tails) = Deco.ribbon(rect)
                val body = Path(); body.addPath(Orn.ring(0f, 0f, rr, t * 1.4f)); body.addPath(Orn.ring(0f, 0f, rr - t * 2.3f, t * 0.5f)); body.addPath(artAt(0f, -rr * 0.3f, rr * 0.95f))
                val gapR = Path(); Shapes.rect(gapR, rect.left - t, rect.top - t, rect.right + t, rect.bottom + t); 
                p.set(Deco.cut(body, gapR))
                val nm = Orn.fit(TextArt.line(paint(fontId, weight), full), 0f, y, rect.width() * 0.9f, bh * 0.74f)
                p.addPath(Deco.cut(bandP, nm)); p.addPath(tails)
                p.addPath(small(sub, wMm * 0.6f, wMm * 0.065f, 0f, rect.bottom + bh * 0.28f + wMm * 0.075f))
            }
            5 -> {
                p.addPath(block(r * 1.2f, r * 0.78f, 0f, if (sub.isBlank()) 0f else -r * 0.08f)); p.addPath(small(sub, r * 0.95f, r * 0.12f, 0f, r * 0.45f))
                p.addPath(Orn.ring(0f, 0f, r * 0.8f, t)); p.addPath(Orn.ring(0f, 0f, r * 0.8f - t * 2.2f, t * 0.45f))
                for (i in 0 until 32) { val a = 2 * PI * i / 32; p.addPath(Orn.leaf((r * 0.82f * cos(a)).toFloat(), (r * 0.82f * sin(a)).toFloat(), a.toFloat(), r * (if (i % 2 == 0) 0.18f else 0.11f), 0.3f)) }
            }
            6 -> {
                val hh = r * 1.12f; val hw = r * 0.86f
                p.addPath(Orn.stroke(Orn.arch(hw, hh), t * 1.3f)); p.addPath(Orn.stroke(Orn.arch(hw - t * 2.6f, hh - t * 3.4f), t * 0.5f))
                p.addPath(artAt(0f, -hh * 0.42f, hw * 0.5f)); p.addPath(block(hw * 1.55f, hh * 0.62f, 0f, hh * 0.2f)); p.addPath(small(sub, hw * 1.4f, hh * 0.105f, 0f, hh * 0.73f))
            }
            7 -> {
                val a = TextArt.warp(TextArt.line(paint(fontId, weight), full), 5, 0.35f); val nm = Orn.fit(a, 0f, 0f, wMm, wMm * 0.6f); p.addPath(nm)
                val b = TextArt.bounds(nm)
                p.addPath(Orn.divider(wMm * 0.62f, t * 0.55f), 0f, b.bottom + wMm * 0.045f); p.addPath(small(sub, wMm * 0.7f, wMm * 0.07f, 0f, b.bottom + wMm * 0.15f))
            }
            8 -> {
                p.addPath(Orn.stroke(Orn.star8(0f, 0f, r - t), t * 1.3f)); p.addPath(Orn.stroke(Orn.star8(0f, 0f, r - t * 4.2f), t * 0.5f))
                p.addPath(block(r * 1.22f, r * 0.7f, 0f, if (sub.isBlank()) 0f else -r * 0.07f)); p.addPath(small(sub, r * 0.95f, r * 0.12f, 0f, r * 0.47f))
            }
            else -> {
                val nm = Orn.fit(TextArt.line(paint(fontId, weight), full), 0f, 0f, wMm, wMm * 0.5f); p.addPath(nm); val b = TextArt.bounds(nm)
                val s = wMm * 0.14f; p.addPath(artAt(0f, b.top - s * 0.75f, s, false))
                for (sx in listOf(-1f, 1f)) { val y = b.top - s * 0.75f; Shapes.poly(p, sx * s * 0.75f, y - t * 0.4f, sx * r * 0.8f, y, sx * s * 0.75f, y + t * 0.4f) }
                val sb = small(sub, wMm * 0.8f, wMm * 0.065f, 0f, b.bottom + wMm * 0.085f); p.addPath(sb)
            }
        }
        val b = TextArt.bounds(p); if (b.isEmpty) b.set(-r, -r, r, r)
        // centred, so it turns and scales about its middle
        val q = Path(p); q.offset(-b.centerX(), -b.centerY()); q.fillType = p.fillType
        return Geo(listOf(Op.Fill(q, color)), RectF(-b.width() / 2, -b.height() / 2, b.width() / 2, b.height() / 2))
    }

    override fun writeExtra(o: JSONObject) { o.put("text", text); o.put("sub", sub); o.put("font", fontId); o.put("weight", weight); o.put("style", style); o.put("art", art); o.put("kash", kashida); o.put("w", wMm.toDouble()) }
    override fun readExtra(o: JSONObject) { text = o.optString("text", text); sub = o.optString("sub", ""); fontId = o.optString("font", fontId); weight = o.optInt("weight", 800); style = o.optInt("style", 0); art = o.optString("art", art); kashida = o.optInt("kash", 0); wMm = o.optDouble("w", 110.0).toFloat() }
}
