package com.ibrahim.bagprint

import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RectF
import android.os.Build

/** A resolution-independent shape made of absolute M / L / C / Z commands. */
class VShape(val ops: ByteArray, val pts: FloatArray) {

    companion object {
        const val M: Byte = 0
        const val L: Byte = 1
        const val C: Byte = 2
        const val Z: Byte = 3

        /** Parses path data that uses absolute M, L, C, Z (and H, V, Q as a convenience). */
        fun parse(d: String): VShape {
            val b = Builder()
            var i = 0
            val n = d.length
            var cmd = 'M'
            var cx = 0f
            var cy = 0f
            fun skip() { while (i < n && (d[i] == ' ' || d[i] == ',' || d[i] == '\n' || d[i] == '\t')) i++ }
            fun num(): Float {
                skip()
                val s = i
                if (i < n && (d[i] == '-' || d[i] == '+')) i++
                var dot = false
                while (i < n) {
                    val c = d[i]
                    if (c in '0'..'9') i++
                    else if (c == '.' && !dot) { dot = true; i++ }
                    else if ((c == 'e' || c == 'E') && i + 1 < n) { i++; if (d[i] == '-' || d[i] == '+') i++ }
                    else break
                }
                return d.substring(s, i).toFloat()
            }
            while (true) {
                skip()
                if (i >= n) break
                val c = d[i]
                if (c.isLetter()) { cmd = c; i++ }
                when (cmd) {
                    'M' -> { cx = num(); cy = num(); b.move(cx, cy); cmd = 'L' }
                    'L' -> { cx = num(); cy = num(); b.line(cx, cy) }
                    'H' -> { cx = num(); b.line(cx, cy) }
                    'V' -> { cy = num(); b.line(cx, cy) }
                    'C' -> { val a = num(); val bb = num(); val c2 = num(); val dd = num(); cx = num(); cy = num(); b.cubic(a, bb, c2, dd, cx, cy) }
                    'Q' -> {
                        val qx = num(); val qy = num(); val ex = num(); val ey = num()
                        b.cubic(cx + 2f / 3f * (qx - cx), cy + 2f / 3f * (qy - cy), ex + 2f / 3f * (qx - ex), ey + 2f / 3f * (qy - ey), ex, ey)
                        cx = ex; cy = ey
                    }
                    'Z', 'z' -> b.close()
                    else -> { i++ }
                }
            }
            return b.build()
        }
    }

    class Builder {
        private val o = ArrayList<Byte>()
        private val p = ArrayList<Float>()
        fun move(x: Float, y: Float) { o.add(M); p.add(x); p.add(y) }
        fun line(x: Float, y: Float) { o.add(L); p.add(x); p.add(y) }
        fun cubic(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) { o.add(C); p.add(a); p.add(b); p.add(c); p.add(d); p.add(e); p.add(f) }
        fun close() { o.add(Z) }
        fun isEmpty() = o.isEmpty()
        fun build() = VShape(o.toByteArray(), p.toFloatArray())
    }

    fun toPath(m: Matrix? = null, into: Path = Path()): Path {
        var k = 0
        val tmp = FloatArray(6)
        for (op in ops) {
            when (op) {
                M, L -> {
                    tmp[0] = pts[k]; tmp[1] = pts[k + 1]; k += 2
                    m?.mapPoints(tmp, 0, tmp, 0, 1)
                    if (op == M) into.moveTo(tmp[0], tmp[1]) else into.lineTo(tmp[0], tmp[1])
                }
                C -> {
                    for (j in 0 until 6) tmp[j] = pts[k + j]
                    k += 6
                    m?.mapPoints(tmp, 0, tmp, 0, 3)
                    into.cubicTo(tmp[0], tmp[1], tmp[2], tmp[3], tmp[4], tmp[5])
                }
                Z -> into.close()
            }
        }
        return into
    }

    fun bounds(): RectF {
        if (pts.isEmpty()) return RectF()
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        var i = 0
        while (i < pts.size) {
            val x = pts[i]; val y = pts[i + 1]
            if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
            i += 2
        }
        return RectF(x0, y0, x1, y1)
    }

    fun toData(): String {
        val sb = StringBuilder()
        var k = 0
        fun n(v: Float) = SvgNum.f(v, 2)
        for (op in ops) {
            when (op) {
                M -> { sb.append('M').append(n(pts[k])).append(' ').append(n(pts[k + 1])); k += 2 }
                L -> { sb.append('L').append(n(pts[k])).append(' ').append(n(pts[k + 1])); k += 2 }
                C -> {
                    sb.append('C')
                    for (j in 0 until 6) { if (j > 0) sb.append(' '); sb.append(n(pts[k + j])) }
                    k += 6
                }
                Z -> sb.append('Z')
            }
        }
        return sb.toString()
    }
}

object SvgNum {
    fun f(v: Float, dec: Int = 3): String {
        if (v.isNaN() || v.isInfinite()) return "0"
        val s = String.format(java.util.Locale.US, "%.${dec}f", v)
        var e = s.length
        if (s.indexOf('.') >= 0) {
            while (e > 0 && s[e - 1] == '0') e--
            if (e > 0 && s[e - 1] == '.') e--
        }
        val r = s.substring(0, e)
        return if (r == "-0" || r.isEmpty()) "0" else r
    }
}

/** Walks an android Path segment by segment (used by the SVG and PDF writers). */
interface PathSink {
    fun move(x: Float, y: Float)
    fun line(x: Float, y: Float)
    fun cubic(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float)
    fun close()
}

object PathWalker {
    fun walk(path: Path, s: PathSink) {
        if (Build.VERSION.SDK_INT >= 34) {
            try { viaIterator(path, s); return } catch (_: Throwable) { }
        }
        viaApproximate(path, s)
    }

    private fun viaIterator(path: Path, s: PathSink) {
        val it = path.pathIterator
        var cx = 0f; var cy = 0f
        val buf = ArrayList<FloatArray>()
        // collect first so that a failure part-way falls back cleanly
        val verbs = ArrayList<Int>()
        val weights = ArrayList<Float>()
        while (it.hasNext()) {
            val seg = it.next()
            verbs.add(seg.verb); buf.add(seg.points.copyOf()); weights.add(seg.conicWeight)
        }
        for (k in verbs.indices) {
            val q = buf[k]
            when (verbs[k]) {
                android.graphics.PathIterator.VERB_MOVE -> { s.move(q[0], q[1]); cx = q[0]; cy = q[1] }
                android.graphics.PathIterator.VERB_LINE -> { s.line(q[2], q[3]); cx = q[2]; cy = q[3] }
                android.graphics.PathIterator.VERB_QUAD -> {
                    val x0 = q[0]; val y0 = q[1]; val qx = q[2]; val qy = q[3]; val x = q[4]; val y = q[5]
                    s.cubic(x0 + 2f / 3f * (qx - x0), y0 + 2f / 3f * (qy - y0), x + 2f / 3f * (qx - x), y + 2f / 3f * (qy - y), x, y)
                    cx = x; cy = y
                }
                android.graphics.PathIterator.VERB_CUBIC -> { s.cubic(q[2], q[3], q[4], q[5], q[6], q[7]); cx = q[6]; cy = q[7] }
                android.graphics.PathIterator.VERB_CONIC -> {
                    val w = weights[k]
                    val x0 = q[0]; val y0 = q[1]; val x1 = q[2]; val y1 = q[3]; val x2 = q[4]; val y2 = q[5]
                    val steps = 16
                    for (st in 1..steps) {
                        val t = st.toFloat() / steps
                        val a = (1 - t) * (1 - t); val b = 2 * w * t * (1 - t); val c = t * t
                        val den = a + b + c
                        s.line((a * x0 + b * x1 + c * x2) / den, (a * y0 + b * y1 + c * y2) / den)
                    }
                    cx = x2; cy = y2
                }
                android.graphics.PathIterator.VERB_CLOSE -> s.close()
                else -> {}
            }
        }
        if (cx.isNaN() || cy.isNaN()) return
    }

    private fun viaApproximate(path: Path, s: PathSink) {
        val a = path.approximate(0.003f)
        var i = 0
        var lastFrac = -1f
        var started = false
        while (i + 2 < a.size) {
            val fr = a[i]; val x = a[i + 1]; val y = a[i + 2]
            if (!started || fr == lastFrac) {
                if (started) s.close()
                s.move(x, y)
                started = true
            } else s.line(x, y)
            lastFrac = fr
            i += 3
        }
        if (started) s.close()
    }
}

/** Converts any android Path (already in final coordinates) into SVG path data. */
object PathToSvg {
    fun convert(path: Path, dec: Int = 3): String {
        val sb = StringBuilder()
        fun n(v: Float) = SvgNum.f(v, dec)
        PathWalker.walk(path, object : PathSink {
            override fun move(x: Float, y: Float) { sb.append('M').append(n(x)).append(' ').append(n(y)) }
            override fun line(x: Float, y: Float) { sb.append('L').append(n(x)).append(' ').append(n(y)) }
            override fun cubic(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) {
                sb.append('C').append(n(x1)).append(' ').append(n(y1)).append(' ').append(n(x2)).append(' ').append(n(y2)).append(' ').append(n(x)).append(' ').append(n(y))
            }
            override fun close() { sb.append('Z') }
        })
        return sb.toString()
    }
}

/** Shape helpers built only from cubic curves (exact in SVG/PDF). */
object Shapes {
    private const val K = 0.5522848f

    fun ellipse(p: Path, cx: Float, cy: Float, rx: Float, ry: Float, ccw: Boolean = false) {
        val kx = rx * K; val ky = ry * K
        if (!ccw) {
            p.moveTo(cx + rx, cy)
            p.cubicTo(cx + rx, cy + ky, cx + kx, cy + ry, cx, cy + ry)
            p.cubicTo(cx - kx, cy + ry, cx - rx, cy + ky, cx - rx, cy)
            p.cubicTo(cx - rx, cy - ky, cx - kx, cy - ry, cx, cy - ry)
            p.cubicTo(cx + kx, cy - ry, cx + rx, cy - ky, cx + rx, cy)
        } else {
            p.moveTo(cx + rx, cy)
            p.cubicTo(cx + rx, cy - ky, cx + kx, cy - ry, cx, cy - ry)
            p.cubicTo(cx - kx, cy - ry, cx - rx, cy - ky, cx - rx, cy)
            p.cubicTo(cx - rx, cy + ky, cx - kx, cy + ry, cx, cy + ry)
            p.cubicTo(cx + kx, cy + ry, cx + rx, cy + ky, cx + rx, cy)
        }
        p.close()
    }

    fun roundRect(p: Path, l: Float, t: Float, r: Float, b: Float, rad0: Float) {
        val rad = minOf(rad0, (r - l) / 2f, (b - t) / 2f).coerceAtLeast(0f)
        if (rad <= 0.0001f) { p.moveTo(l, t); p.lineTo(r, t); p.lineTo(r, b); p.lineTo(l, b); p.close(); return }
        val k = rad * K
        p.moveTo(l + rad, t)
        p.lineTo(r - rad, t)
        p.cubicTo(r - rad + k, t, r, t + rad - k, r, t + rad)
        p.lineTo(r, b - rad)
        p.cubicTo(r, b - rad + k, r - rad + k, b, r - rad, b)
        p.lineTo(l + rad, b)
        p.cubicTo(l + rad - k, b, l, b - rad + k, l, b - rad)
        p.lineTo(l, t + rad)
        p.cubicTo(l, t + rad - k, l + rad - k, t, l + rad, t)
        p.close()
    }

    /** Same as roundRect but drawn the other way round, so it cuts a hole in a non-zero filled shape. */
    fun roundRectRev(p: Path, l: Float, t: Float, r: Float, b: Float, rad0: Float) {
        val rad = minOf(rad0, (r - l) / 2f, (b - t) / 2f).coerceAtLeast(0f)
        if (rad <= 0.0001f) { p.moveTo(l, t); p.lineTo(l, b); p.lineTo(r, b); p.lineTo(r, t); p.close(); return }
        val k = rad * K
        p.moveTo(l + rad, t)
        p.cubicTo(l + rad - k, t, l, t + rad - k, l, t + rad)
        p.lineTo(l, b - rad)
        p.cubicTo(l, b - rad + k, l + rad - k, b, l + rad, b)
        p.lineTo(r - rad, b)
        p.cubicTo(r - rad + k, b, r, b - rad + k, r, b - rad)
        p.lineTo(r, t + rad)
        p.cubicTo(r, t + rad - k, r - rad + k, t, r - rad, t)
        p.close()
    }

    fun rect(p: Path, l: Float, t: Float, r: Float, b: Float) { p.moveTo(l, t); p.lineTo(r, t); p.lineTo(r, b); p.lineTo(l, b); p.close() }

    fun poly(p: Path, vararg xy: Float) {
        p.moveTo(xy[0], xy[1])
        var i = 2
        while (i < xy.size) { p.lineTo(xy[i], xy[i + 1]); i += 2 }
        p.close()
    }
}
