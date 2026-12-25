package com.ibrahim.bagprint

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.sqrt

object Images {
    private val cache = object : LruCache<String, Bitmap>(64 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun dir() = File(App.ctx.filesDir, "images").apply { mkdirs() }

    fun load(name: String): Bitmap? {
        if (name.isEmpty()) return null
        cache.get(name)?.let { return it }
        val f = File(dir(), name)
        if (!f.exists()) return null
        val b = BitmapFactory.decodeFile(f.absolutePath) ?: return null
        cache.put(name, b)
        return b
    }

    /** Reads an image the user picked, trims empty borders and keeps a copy. Returns its file name. */
    fun import(uri: Uri): String? {
        val cr = App.ctx.contentResolver
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        if (opts.outWidth <= 0) return null
        var sample = 1
        while (max(opts.outWidth, opts.outHeight) / sample > 3000) sample *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val src = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) } ?: return null
        val trimmed = trim(src)
        val name = UUID.randomUUID().toString().substring(0, 12) + ".png"
        File(dir(), name).outputStream().use { trimmed.compress(Bitmap.CompressFormat.PNG, 100, it) }
        cache.put(name, trimmed)
        return name
    }

    private fun isEmptyPx(c: Int): Boolean {
        val a = c ushr 24
        if (a < 12) return true
        val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
        return r > 245 && g > 245 && b > 245
    }

    private fun trim(b: Bitmap): Bitmap {
        val w = b.width; val h = b.height
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if (!isEmptyPx(px[row + x])) {
                    if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
                }
            }
        }
        if (x1 < 0) return b
        val pad = (max(x1 - x0, y1 - y0) * 0.01f).toInt() + 2
        x0 = (x0 - pad).coerceAtLeast(0); y0 = (y0 - pad).coerceAtLeast(0)
        x1 = (x1 + pad).coerceAtMost(w - 1); y1 = (y1 + pad).coerceAtMost(h - 1)
        if (x0 == 0 && y0 == 0 && x1 == w - 1 && y1 == h - 1) return b
        return Bitmap.createBitmap(b, x0, y0, x1 - x0 + 1, y1 - y0 + 1)
    }
}

/**
 * Turns a logo picture into a smooth black vector shape (like an auto-trace in Illustrator),
 * so that it stays sharp at any size in SVG and PDF.
 */
object Tracer {
    class Result(val data: String, val w: Float, val h: Float, val contours: Int)

    fun trace(src: Bitmap, threshold: Int, smooth: Int, despeckle: Int, invert: Boolean): Result {
        // Work at up to 1400 px on the long side.
        val maxSide = 1400
        val scale = if (max(src.width, src.height) > maxSide) maxSide.toFloat() / max(src.width, src.height) else 1f
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).toInt().coerceAtLeast(1), (src.height * scale).toInt().coerceAtLeast(1), true) else src
        val w = bmp.width; val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        return traceCore(px, w, h, threshold, smooth, despeckle, invert)
    }

    fun traceCore(px: IntArray, w: Int, h: Int, threshold: Int, smooth: Int, despeckle: Int, invert: Boolean): Result {
        // Ink amount 0..1 on a padded grid.
        val W = w + 2; val H = h + 2
        var v = FloatArray(W * H)
        for (y in 0 until h) for (x in 0 until w) {
            val c = px[y * w + x]
            val a = (c ushr 24) / 255f
            val lum = (0.299f * ((c shr 16) and 255) + 0.587f * ((c shr 8) and 255) + 0.114f * (c and 255)) / 255f
            v[(y + 1) * W + x + 1] = if (!invert) (1f - (lum * a + (1f - a))) else (a * lum)
        }
        repeat(smooth.coerceIn(0, 4)) { v = blur(v, W, H) }

        val t = (threshold.coerceIn(1, 99)) / 100f
        val loops = march(v, W, H, t)

        val minArea = (despeckle * despeckle).toFloat() * 4f
        val b = VShape.Builder()
        var count = 0
        for (loop in loops) {
            if (loop.size < 6) continue
            if (abs(area(loop)) < minArea) continue
            val simp = simplifyClosed(loop, 0.45f)
            if (simp.size < 6) continue
            emitSmooth(b, simp)
            count++
        }
        return Result(b.build().toData(), w.toFloat(), h.toFloat(), count)
    }

    private fun blur(v: FloatArray, W: Int, H: Int): FloatArray {
        val o = FloatArray(v.size)
        for (y in 1 until H - 1) for (x in 1 until W - 1) {
            var s = 0f
            for (dy in -1..1) { val r = (y + dy) * W; s += v[r + x - 1] + v[r + x] * 2f + v[r + x + 1] }
            s += v[y * W + x] * 0f
            o[y * W + x] = s / 12f
        }
        return o
    }

    /** Marching squares: returns closed loops as flat [x0,y0,x1,y1,...] arrays (pixel units). */
    private fun march(v: FloatArray, W: Int, H: Int, t: Float): List<FloatArray> {
        val nE = W * H * 2
        val n1 = IntArray(nE) { -1 }
        val n2 = IntArray(nE) { -1 }
        fun hE(x: Int, y: Int) = (y * W + x) * 2
        fun vE(x: Int, y: Int) = (y * W + x) * 2 + 1
        fun link(a: Int, b: Int) {
            if (n1[a] == -1) n1[a] = b else n2[a] = b
            if (n1[b] == -1) n1[b] = a else n2[b] = a
        }
        for (y in 0 until H - 1) {
            val r0 = y * W; val r1 = (y + 1) * W
            for (x in 0 until W - 1) {
                val tl = v[r0 + x] >= t; val tr = v[r0 + x + 1] >= t
                val br = v[r1 + x + 1] >= t; val bl = v[r1 + x] >= t
                val c = (if (tl) 8 else 0) or (if (tr) 4 else 0) or (if (br) 2 else 0) or (if (bl) 1 else 0)
                if (c == 0 || c == 15) continue
                val top = hE(x, y); val bottom = hE(x, y + 1); val left = vE(x, y); val right = vE(x + 1, y)
                when (c) {
                    1, 14 -> link(left, bottom)
                    2, 13 -> link(bottom, right)
                    3, 12 -> link(left, right)
                    4, 11 -> link(top, right)
                    6, 9 -> link(top, bottom)
                    7, 8 -> link(left, top)
                    5, 10 -> {
                        val centre = (v[r0 + x] + v[r0 + x + 1] + v[r1 + x + 1] + v[r1 + x]) / 4f >= t
                        if ((c == 5) == centre) { link(left, top); link(bottom, right) } else { link(left, bottom); link(top, right) }
                    }
                }
            }
        }
        fun point(e: Int, out: FloatArray, k: Int) {
            val cell = e / 2
            val x = cell % W; val y = cell / W
            if (e % 2 == 0) {
                val a = v[y * W + x]; val b = v[y * W + x + 1]
                val f = if (b != a) ((t - a) / (b - a)).coerceIn(0f, 1f) else 0.5f
                out[k] = x + f - 0.5f; out[k + 1] = y - 0.5f
            } else {
                val a = v[y * W + x]; val b = v[(y + 1) * W + x]
                val f = if (b != a) ((t - a) / (b - a)).coerceIn(0f, 1f) else 0.5f
                out[k] = x - 0.5f; out[k + 1] = y + f - 0.5f
            }
        }
        val seen = BooleanArray(nE)
        val loops = ArrayList<FloatArray>()
        val buf = ArrayList<Float>()
        val tmp = FloatArray(2)
        for (s in 0 until nE) {
            if (seen[s] || n1[s] == -1) continue
            buf.clear()
            var prev = -1
            var cur = s
            var guard = 0
            while (true) {
                seen[cur] = true
                point(cur, tmp, 0); buf.add(tmp[0]); buf.add(tmp[1])
                val nx = if (n1[cur] != prev) n1[cur] else n2[cur]
                prev = cur; cur = nx
                if (cur == -1 || cur == s || seen[cur]) break
                if (++guard > 5_000_000) break
            }
            if (buf.size >= 6) loops.add(buf.toFloatArray())
        }
        return loops
    }

    private fun area(p: FloatArray): Float {
        var a = 0f
        val n = p.size / 2
        for (i in 0 until n) {
            val j = (i + 1) % n
            a += p[i * 2] * p[j * 2 + 1] - p[j * 2] * p[i * 2 + 1]
        }
        return a / 2f
    }

    /** Ramer–Douglas–Peucker on a closed loop. */
    private fun simplifyClosed(p: FloatArray, eps: Float): FloatArray {
        val n = p.size / 2
        // split at the point farthest from point 0
        var far = 0; var best = -1f
        for (i in 1 until n) { val dx = p[i * 2] - p[0]; val dy = p[i * 2 + 1] - p[1]; val d = dx * dx + dy * dy; if (d > best) { best = d; far = i } }
        val keep = BooleanArray(n)
        keep[0] = true; keep[far] = true
        rdp(p, 0, far, eps, keep)
        rdpWrap(p, far, n, eps, keep)
        val out = ArrayList<Float>()
        for (i in 0 until n) if (keep[i]) { out.add(p[i * 2]); out.add(p[i * 2 + 1]) }
        return out.toFloatArray()
    }

    private fun rdpWrap(p: FloatArray, a: Int, n: Int, eps: Float, keep: BooleanArray) {
        // segment from a to n (== 0) going through a+1..n-1
        val idx = IntArray(n - a + 1) { if (a + it == n) 0 else a + it }
        val stack = ArrayList<IntArray>()
        stack.add(intArrayOf(0, idx.size - 1))
        while (stack.isNotEmpty()) {
            val (s, e) = stack.removeAt(stack.size - 1).let { it[0] to it[1] }
            if (e <= s + 1) continue
            val ax = p[idx[s] * 2]; val ay = p[idx[s] * 2 + 1]; val bx = p[idx[e] * 2]; val by = p[idx[e] * 2 + 1]
            var md = -1f; var mi = -1
            for (k in s + 1 until e) { val d = segDist(p[idx[k] * 2], p[idx[k] * 2 + 1], ax, ay, bx, by); if (d > md) { md = d; mi = k } }
            if (md > eps) { keep[idx[mi]] = true; stack.add(intArrayOf(s, mi)); stack.add(intArrayOf(mi, e)) }
        }
    }

    private fun rdp(p: FloatArray, s0: Int, e0: Int, eps: Float, keep: BooleanArray) {
        val stack = ArrayList<IntArray>()
        stack.add(intArrayOf(s0, e0))
        while (stack.isNotEmpty()) {
            val se = stack.removeAt(stack.size - 1)
            val s = se[0]; val e = se[1]
            if (e <= s + 1) continue
            val ax = p[s * 2]; val ay = p[s * 2 + 1]; val bx = p[e * 2]; val by = p[e * 2 + 1]
            var md = -1f; var mi = -1
            for (k in s + 1 until e) { val d = segDist(p[k * 2], p[k * 2 + 1], ax, ay, bx, by); if (d > md) { md = d; mi = k } }
            if (md > eps) { keep[mi] = true; stack.add(intArrayOf(s, mi)); stack.add(intArrayOf(mi, e)) }
        }
    }

    private fun segDist(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax; val dy = by - ay
        val l2 = dx * dx + dy * dy
        if (l2 < 1e-9f) { val ex = px - ax; val ey = py - ay; return sqrt(ex * ex + ey * ey) }
        val t = (((px - ax) * dx + (py - ay) * dy) / l2).coerceIn(0f, 1f)
        val qx = ax + t * dx - px; val qy = ay + t * dy - py
        return sqrt(qx * qx + qy * qy)
    }

    /** Catmull–Rom smoothing into cubic curves, keeping sharp corners sharp. */
    private fun emitSmooth(b: VShape.Builder, p: FloatArray) {
        val n = p.size / 2
        fun x(i: Int) = p[((i % n + n) % n) * 2]
        fun y(i: Int) = p[((i % n + n) % n) * 2 + 1]
        val corner = BooleanArray(n)
        for (i in 0 until n) {
            val ax = x(i) - x(i - 1); val ay = y(i) - y(i - 1)
            val bx = x(i + 1) - x(i); val by = y(i + 1) - y(i)
            val la = sqrt(ax * ax + ay * ay); val lb = sqrt(bx * bx + by * by)
            if (la < 1e-4f || lb < 1e-4f) { corner[i] = true; continue }
            val cos = ((ax * bx + ay * by) / (la * lb)).coerceIn(-1f, 1f)
            corner[i] = acos(cos) > 1.05f // about 60 degrees
        }
        val tx = FloatArray(n); val ty = FloatArray(n)
        for (i in 0 until n) {
            if (corner[i]) continue
            tx[i] = (x(i + 1) - x(i - 1)) / 2f
            ty[i] = (y(i + 1) - y(i - 1)) / 2f
        }
        b.move(x(0), y(0))
        for (i in 0 until n) {
            val j = (i + 1) % n
            val segLen = sqrt((x(j) - x(i)).let { it * it } + (y(j) - y(i)).let { it * it })
            // limit tangents so curves do not overshoot on uneven spacing
            fun lim(tx0: Float, ty0: Float): Pair<Float, Float> {
                val l = sqrt(tx0 * tx0 + ty0 * ty0)
                return if (l > segLen * 1.5f && l > 0) Pair(tx0 / l * segLen * 1.5f, ty0 / l * segLen * 1.5f) else Pair(tx0, ty0)
            }
            val (t1x, t1y) = lim(tx[i], ty[i]); val (t2x, t2y) = lim(tx[j], ty[j])
            if (corner[i] && corner[j]) b.line(x(j), y(j))
            else b.cubic(x(i) + t1x / 3f, y(i) + t1y / 3f, x(j) - t2x / 3f, y(j) - t2y / 3f, x(j), y(j))
        }
        b.close()
    }
}
