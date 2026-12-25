package com.ibrahim.bagprint

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Lettering effects: kashida, letters and words set into each other, and bending text along a shape. All stay vector. */
object TextArt {
    val warps = listOf("مستقيم", "قوس للأعلى", "قوس للأسفل", "دائرة", "موجة", "منتفخ من الوسط", "ضيّق من الوسط", "صاعد", "يكبر نحو اليسار")

    private const val NO_JOIN = "اأإآٱدذرزوؤةىء"
    private fun letter(c: Char) = c in '\u0621'..'\u064A' && c != 'ـ'
    private fun mark(c: Char) = c in '\u064B'..'\u0652' || c == '\u0670'

    /** Lengthens the longest-looking joint of each line's last word by [n] kashidas. The stored text is not changed. */
    fun kashida(s: String, n: Int): String {
        if (n <= 0) return s
        return s.split('\n').joinToString("\n") { line ->
            var best = -1; var score = -1
            for (i in 0 until line.length) {
                val c = line[i]
                if (!letter(c) || c in NO_JOIN) continue
                var a = i + 1
                while (a < line.length && mark(line[a])) a++
                val nx = line.getOrNull(a) ?: continue
                if (!letter(nx) || nx == 'ء' || (c == 'ل' && nx in "اأإآ")) continue
                var sc = when { c in "سشصض" -> 6; nx in "ةدذهرزوى" -> 5; nx in "اأإآ" -> 4; c in "بتثنيكم" -> 3; else -> 2 } * 100
                sc += i   // the later joint wins a tie
                val next = line.getOrNull(a + 1)
                if (next != null && letter(next) && nx in "ةى") sc -= 200
                if (sc > score) { score = sc; best = a }
            }
            if (best < 0) line else line.substring(0, best) + "ـ".repeat(n) + line.substring(best)
        }
    }

    fun isArabic(s: String) = s.any { it in '\u0600'..'\u06FF' || it in '\u0750'..'\u077F' || it in '\uFB50'..'\uFEFF' }

    /** One line as an outline, baseline on y = 0, centred on x = 0. */
    fun line(paint: Paint, raw: String): Path {
        val s = if (isArabic(raw)) "\u200F" + raw else raw
        val p = Path()
        if (raw.isNotBlank()) paint.getTextPath(s, 0, s.length, 0f, 0f, p)
        val b = bounds(p); p.offset(-b.centerX(), 0f)
        return p
    }

    fun bounds(p: Path) = RectF().also { p.computeBounds(it, true) }

    // ------------------------------------------------------------ letters set into each other
    private class Ink(val w: Int, val h: Int, val px: IntArray) { fun on(x: Int, y: Int) = (px[y * w + x] ushr 24) > 90 }

    private fun ink(p: Path, box: RectF, s: Float): Ink {
        val w = (box.width() * s).toInt().coerceIn(1, 900); val h = (box.height() * s).toInt().coerceIn(1, 900)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b); c.scale(s, s); c.translate(-box.left, -box.top)
        c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK })
        val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h); b.recycle()
        return Ink(w, h, px)
    }

    /** Moves the words of a line together until their ink is [gap] apart, so a tail can slide under the next word. */
    private fun closeWords(paint: Paint, raw: String, gap: Float): Path {
        val words = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size < 2 || !isArabic(raw)) return line(paint, raw)
        val out = Path(line(paint, words[0]))
        for (k in 1 until words.size) {
            val p = line(paint, words[k])
            val a = bounds(out); val b = bounds(p)
            val s = 160f / maxOf(a.height(), b.height(), 0.01f)
            val top = minOf(a.top, b.top) - gap; val bot = maxOf(a.bottom, b.bottom) + gap
            val ia = ink(out, RectF(a.left, top, a.right, bot), s); val ib = ink(p, RectF(b.left, top, b.right, bot), s)
            val h = minOf(ia.h, ib.h); val g = (gap * s).toInt().coerceAtLeast(1)
            val la = IntArray(h) { y -> var x = 0; while (x < ia.w && !ia.on(x, y)) x++; x }          // free space at the left of what is there
            val rb = IntArray(h) { y -> var x = 0; while (x < ib.w && !ib.on(ib.w - 1 - x, y)) x++; x } // free space at the right of the new word
            var free = Int.MAX_VALUE
            for (y in 0 until h) for (d in -g..g) { val y2 = y + d; if (y2 in 0 until h && la[y] < ia.w && rb[y2] < ib.w) free = minOf(free, la[y] + rb[y2]) }
            // never tuck a word in by more than a quarter of its width, so it still reads in order
            val tuck = if (free == Int.MAX_VALUE) 0f else (free / s).coerceAtMost(b.width() * 0.25f)
            p.offset(a.left - gap - b.right + tuck, 0f)
            out.addPath(p)
        }
        val b = bounds(out); out.offset(-b.centerX(), 0f)
        return out
    }

    /** Lines stacked as close as their ink allows. */
    fun interlock(paint: Paint, lines: List<String>, gap: Float): Path {
        val out = Path()
        for (raw in lines) {
            if (raw.isBlank()) continue
            val p = closeWords(paint, raw, gap)
            if (out.isEmpty) { out.addPath(p); continue }
            val a = bounds(out); val b = bounds(p)
            val l = minOf(a.left, b.left) - gap; val r = maxOf(a.right, b.right) + gap
            val s = 260f / (r - l)
            val ia = ink(out, RectF(l, a.top, r, a.bottom), s); val ib = ink(p, RectF(l, b.top, r, b.bottom), s)
            val w = minOf(ia.w, ib.w); val g = (gap * s).toInt().coerceAtLeast(1)
            val ba = IntArray(w) { x -> var y = 0; while (y < ia.h && !ia.on(x, ia.h - 1 - y)) y++; y }
            val tb = IntArray(w) { x -> var y = 0; while (y < ib.h && !ib.on(x, y)) y++; y }
            var free = Int.MAX_VALUE
            for (x in 0 until w) for (d in -g..g) { val x2 = x + d; if (x2 in 0 until w && ba[x] < ia.h && tb[x2] < ib.h) free = minOf(free, ba[x] + tb[x2]) }
            val tuck = if (free == Int.MAX_VALUE) 0f else (free / s).coerceAtMost(minOf(a.height(), b.height()) * 0.45f)
            p.offset(0f, a.bottom + gap - b.top - tuck)
            out.addPath(p)
        }
        return out
    }

    // ------------------------------------------------------------ bending
    /** Rewrites [p] with every point moved by [f]; long pieces are cut up first so straight strokes bend too. */
    fun map(p: Path, step: Float, f: (Float, Float) -> Pair<Float, Float>): Path {
        val out = Path()
        var cx = 0f; var cy = 0f; var sx = 0f; var sy = 0f
        fun piece(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
            val len = hyp(x1 - cx, y1 - cy) + hyp(x2 - x1, y2 - y1) + hyp(x3 - x2, y3 - y2)
            val n = Math.ceil((len / step).toDouble()).toInt().coerceIn(1, 60)
            val x0 = cx; val y0 = cy
            fun at(t: Float): FloatArray {
                val u = 1 - t
                val a = u * u * u; val b = 3 * u * u * t; val c = 3 * u * t * t; val d = t * t * t
                return floatArrayOf(a * x0 + b * x1 + c * x2 + d * x3, a * y0 + b * y1 + c * y2 + d * y3,
                    3 * u * u * (x1 - x0) + 6 * u * t * (x2 - x1) + 3 * t * t * (x3 - x2), 3 * u * u * (y1 - y0) + 6 * u * t * (y2 - y1) + 3 * t * t * (y3 - y2))
            }
            val h = 1f / n / 3f
            var q = at(0f)
            for (i in 1..n) {
                val r = at(i.toFloat() / n)
                val a = f(q[0] + q[2] * h, q[1] + q[3] * h); val b = f(r[0] - r[2] * h, r[1] - r[3] * h); val e = f(r[0], r[1])
                out.cubicTo(a.first, a.second, b.first, b.second, e.first, e.second)
                q = r
            }
            cx = x3; cy = y3
        }
        PathWalker.walk(p, object : PathSink {
            override fun move(x: Float, y: Float) { val a = f(x, y); out.moveTo(a.first, a.second); cx = x; cy = y; sx = x; sy = y }
            override fun line(x: Float, y: Float) { val x0 = cx; val y0 = cy; piece(x0 + (x - x0) / 3, y0 + (y - y0) / 3, x0 + (x - x0) * 2 / 3, y0 + (y - y0) * 2 / 3, x, y) }
            override fun cubic(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) = piece(x1, y1, x2, y2, x, y)
            override fun close() { if (hyp(cx - sx, cy - sy) > step * 0.05f) line(sx, sy); out.close(); cx = sx; cy = sy }
        })
        out.fillType = p.fillType
        return out
    }

    private fun hyp(a: Float, b: Float) = sqrt(a * a + b * b)

    /** Bends an outline. [k] is 0..1, how strongly. The result is centred on 0,0. */
    fun warp(p: Path, mode: Int, k: Float): Path {
        val b = bounds(p)
        if (mode <= 0 || b.isEmpty) return p
        val w = b.width(); val h = b.height()
        val out = when (mode) {
            1 -> arc(p, b, (0.35f + k * 2.4f), true)
            2 -> arc(p, b, (0.35f + k * 2.4f), false)
            3 -> arc(p, b, (PI * (1.35 + 0.5 * k)).toFloat(), true)
            else -> map(p, w / 40f) { x, y ->
                val u = (x - b.left) / w
                val m = 1f - (2 * u - 1) * (2 * u - 1)     // 1 in the middle, 0 at the ends
                when (mode) {
                    4 -> Pair(x, y - h * (0.15f + 0.55f * k) * sin(2 * PI * u).toFloat())
                    5 -> Pair(x, b.centerY() + (y - b.centerY()) * (1f + (0.25f + 1.1f * k) * m))
                    6 -> Pair(x, b.centerY() + (y - b.centerY()) * (1f + (0.25f + 1.1f * k) * (1f - m)))
                    7 -> Pair(x, y + (x - b.centerX()) * (0.06f + 0.3f * k))
                    else -> Pair(x, b.centerY() + (y - b.centerY()) * (1f + (0.3f + 1.2f * k) * (1f - u)))
                }
            }
        }
        val o = bounds(out); out.offset(-o.centerX(), -o.centerY())
        return out
    }

    /** Wraps an outline around a circle, spanning [angle] radians. */
    private fun arc(p: Path, b: RectF, angle: Float, up: Boolean): Path = onCircle(p, b, b.width() / angle, up)

    /** Puts an outline on a circle of radius [r] centred on 0,0: above it reading outwards, or below it reading inwards. */
    fun onCircle(p: Path, b: RectF, r: Float, up: Boolean): Path = map(p, b.width() / 40f) { x, y ->
        val a = (x - b.centerX()) / r
        if (up) { val q = r + (b.bottom - y); Pair(q * sin(a), -q * cos(a)) } else { val q = r + (y - b.top); Pair(q * sin(a), q * cos(a)) }
    }
}
