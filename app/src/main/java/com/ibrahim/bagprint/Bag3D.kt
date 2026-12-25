package com.ibrahim.bagprint

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * A filled plastic bag in three dimensions, drawn in software so it looks the same on every phone, in pictures and in
 * the video. One unit is the bag's width; x is right, y is up, z is towards the viewer; the bag stands on y = 0.
 */
class Bag3D(d: Design, val scene: Int, val bothSides: Boolean = true, texW: Int = 1000) {
    companion object {
        val scenes = listOf("استوديو فاتح", "استوديو غامق", "محل", "طاولة خشب", "بيد شخص")
        const val HAND = 4
        private const val LOOP = 0.3f      // how far loop handles rise above the bag
        private val cores = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        private val pool = Executors.newFixedThreadPool(cores) { r -> Thread(r, "bag3d").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
        private const val HN = 256
        /** Creases of the film: a tiling height map, made once. */
        private val creases: FloatArray by lazy { makeCreases() }

        private fun makeCreases(): FloatArray {
            val h = FloatArray(HN * HN); val rnd = Random(11)
            // long soft folds, mostly upright, plus short sharp ones
            for (k in 0 until 46) {
                val sharp = k >= 16
                val a = (if (sharp) rnd.nextFloat() * 3.14f else 1.57f + (rnd.nextFloat() - 0.5f) * 1.1f)
                val px = rnd.nextFloat() * HN; val py = rnd.nextFloat() * HN
                val len = HN * (if (sharp) 0.08f + 0.14f * rnd.nextFloat() else 0.25f + 0.3f * rnd.nextFloat()); val wd = if (sharp) 6f + 5f * rnd.nextFloat() else 9f + 12f * rnd.nextFloat()
                val amp = (if (sharp) 0.3f else 1f) * (0.5f + rnd.nextFloat()) * (if (rnd.nextBoolean()) 1 else -1)
                val bend = (rnd.nextFloat() - 0.5f) * 0.012f
                val ca = cos(a); val sa = sin(a); val r = (len * 1.1f + wd * 3).toInt()
                for (dy in -r..r) for (dx in -r..r) {
                    val u = dx * ca + dy * sa; if (abs(u) > len) continue
                    val v = -dx * sa + dy * ca + bend * u * u; if (abs(v) > wd * 3) continue
                    val e = 1f - (u / len) * (u / len)
                    val i = Math.floorMod((py + dy).toInt(), HN) * HN + Math.floorMod((px + dx).toInt(), HN)
                    h[i] += amp * e * e * (Math.exp((-v * v / (wd * wd)).toDouble()).toFloat()) * wd * 0.12f
                }
            }
            return h
        }

        fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
        fun smooth(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
    }

    private class Tex(val w: Int, val h: Int, val px: IntArray)

    private val bagColor = d.bagColor or 0xFF000000.toInt()
    private val type = d.bagType
    private val hRel = Mockup.bagH(d) / Mockup.bagW(d)                       // body height
    private val upRel = if (type == 0) Mockup.handleH(d) / Mockup.bagW(d) else if (type == 1) 0.02f else 0f
    private val total = hRel + upRel
    private val front: Tex
    private val back: Tex
    private val meshes = ArrayList<Mesh>()

    init {
        fun face(printed: Boolean): Tex {
            val w = texW; val h = (texW * total).toInt()
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b)
            val mm = w / Mockup.bagW(d)
            c.scale(mm, mm); c.translate(0f, upRel * Mockup.bagW(d))
            val p = Mockup.bagPath(d)
            c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bagColor })
            if (printed) { c.save(); c.clipPath(p); Mockup.drawFace(c, d); c.restore() }
            val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h); b.recycle()
            val clear = bagColor and 0xFFFFFF
            for (i in px.indices) if ((px[i] ushr 24) < 200) px[i] = ((px[i] ushr 24) shl 24) or clear
            return Tex(w, h, px)
        }
        front = face(true); back = if (bothSides) front else face(false)
        buildBag(); if (type == 2) buildLoops(); if (scene == HAND) buildHand()
    }

    // ------------------------------------------------------------ geometry
    /** pos, normal, u direction, v direction (3 each) and u, v for every vertex. */
    private class Mesh(val n: Int, val tris: IntArray, val tex: Tex?, val mirror: Boolean, val color: Int, val skin: Boolean) {
        val p = FloatArray(n * 3); val nr = FloatArray(n * 3); val tu = FloatArray(n * 3); val tv = FloatArray(n * 3); val uv = FloatArray(n * 2)
    }

    private val grip get() = if (scene == HAND) 1f else 0f
    /** Where the hand holds the bag. */
    private val gripY get() = when (type) { 0 -> total - 0.06f; 1 -> hRel - 0.045f * hRel; 2 -> hRel + LOOP; else -> hRel - 0.02f }

    private fun point(u: Float, v: Float, side: Int, o: FloatArray, i: Int) {
        // u 0..1 across, v 0 bottom .. 1 top
        val y = v * total
        val x = u - 0.5f
        val flat = type == 3
        val depth = if (flat) 0.06f else 0.17f
        val across = (1f - abs(2 * u - 1).toDouble().pow(2.4)).coerceAtLeast(0.0).pow(0.62).toFloat()
        val bottom = sqrt((1f - (1f - min(y / (if (flat) 0.3f else 0.16f), 1f)).pow(2)).coerceAtLeast(0f))
        val body = min(y / hRel, 1f)
        val mouth = when (type) { 0 -> 0.62f; 2 -> 0.5f; else -> 0.16f }
        var full = bottom * mix(1f, mouth, smooth(0.42f, 1f, body))
        val up = if (upRel > 0f) ((y - hRel) / upRel).coerceIn(0f, 1f) else 0f
        if (type == 0) full *= mix(1f, if (grip > 0) 0.18f else 0.42f, smooth(0f, 1f, up))
        var z = side * depth * across * full
        // a filled bag draws its sides in a little
        var xx = x * (1f - 0.085f * bottom * (1f - 0.7f * smooth(0.5f, 1f, body)) * (if (flat) 0.4f else 1f))
        var yy = y - 0.012f * across * bottom * (1f - body)
        // a slightly uneven rim
        yy += 0.008f * sin(u * 9.3f + side) * smooth(0.9f, 1f, body)
        if (type == 0) {
            if (grip > 0) {
                // the two handles are pulled together into the hand
                val pull = smooth(0f, 0.92f, up) ; val below = smooth(0.62f, 1f, body) * (1f - up) * 0.1f
                val s = if (x < 0) -1f else 1f
                val mid = 0.39f * s; val strip = (x - mid)
                xx = mix(xx, s * 0.018f + strip * 0.42f, pull) * (1f - below)
                z += side * 0.004f * pull + s * 0.012f * pull
            } else { xx *= 1f - 0.1f * up * up; z += side * 0.0f - 0.02f * up * up }
        } else if (grip > 0) {
            val pull = smooth(0.7f, 1f, body); xx *= 1f - 0.12f * pull; z *= 1f - 0.65f * pull
        }
        o[i] = xx; o[i + 1] = yy; o[i + 2] = z
    }

    private fun buildBag() {
        val nu = 44; val nv = 72
        for (side in listOf(1, -1)) {
            val tris = IntArray(nu * nv * 6); var k = 0
            for (j in 0 until nv) for (i in 0 until nu) {
                val a = j * (nu + 1) + i; val b = a + 1; val c = a + nu + 1; val e = c + 1
                tris[k++] = a; tris[k++] = b; tris[k++] = e; tris[k++] = a; tris[k++] = e; tris[k++] = c
            }
            val m = Mesh((nu + 1) * (nv + 1), tris, if (side > 0) front else back, side < 0, bagColor, false)
            val q = FloatArray(12)
            for (j in 0..nv) for (i in 0..nu) {
                // finer steps near the side folds and the bottom
                val u = (0.5 - 0.5 * cos(PI * i / nu)).toFloat() * 0.6f + 0.4f * i / nu; val v = (j.toFloat() / nv).pow(1.25f)
                val n = j * (nu + 1) + i; val e = 0.004f
                point(u, v, side, m.p, n * 3)
                point(max(u - e, 0f), v, side, q, 0); point(min(u + e, 1f), v, side, q, 3); point(u, max(v - e, 0f), side, q, 6); point(u, min(v + e, 1f), side, q, 9)
                normalInto(m, n, q[3] - q[0], q[4] - q[1], q[5] - q[2], q[9] - q[6], q[10] - q[7], q[11] - q[8], side.toFloat())
                m.uv[n * 2] = u; m.uv[n * 2 + 1] = 1f - v
            }
            meshes.add(m)
        }
    }

    private fun normalInto(m: Mesh, n: Int, ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, s: Float) {
        val la = 1f / sqrt(ax * ax + ay * ay + az * az).coerceAtLeast(1e-9f); val lb = 1f / sqrt(bx * bx + by * by + bz * bz).coerceAtLeast(1e-9f)
        val i = n * 3
        m.tu[i] = ax * la; m.tu[i + 1] = ay * la; m.tu[i + 2] = az * la; m.tv[i] = bx * lb; m.tv[i + 1] = by * lb; m.tv[i + 2] = bz * lb
        var x = (ay * bz - az * by) * s; var y = (az * bx - ax * bz) * s; var z = (ax * by - ay * bx) * s
        val l = 1f / sqrt(x * x + y * y + z * z).coerceAtLeast(1e-9f); x *= l; y *= l; z *= l
        m.nr[i] = x; m.nr[i + 1] = y; m.nr[i + 2] = z
    }

    /** A tube along [path] (x,y,z triples) with radius [r] at each point; [flat] squeezes it into a strap. */
    private fun tube(path: List<FloatArray>, r: (Float) -> Float, color: Int, skin: Boolean, flat: Float = 1f, seg: Int = 14) {
        // smooth the points with a Catmull-Rom curve
        val pts = ArrayList<FloatArray>(); val sub = 7
        for (i in 0 until path.size - 1) for (k in 0 until sub) {
            val t = k / sub.toFloat(); val a = path[max(0, i - 1)]; val b = path[i]; val c = path[i + 1]; val e = path[min(path.size - 1, i + 2)]
            pts.add(FloatArray(3) { q -> 0.5f * (2 * b[q] + (c[q] - a[q]) * t + (2 * a[q] - 5 * b[q] + 4 * c[q] - e[q]) * t * t + (3 * b[q] - a[q] - 3 * c[q] + e[q]) * t * t * t) })
        }
        pts.add(path.last())
        val rows = pts.size; val cap = 4; val all = rows + cap * 2
        val tris = IntArray((all - 1) * seg * 6); var k = 0
        for (j in 0 until all - 1) for (i in 0 until seg) { val a = j * (seg + 1) + i; tris[k++] = a; tris[k++] = a + 1; tris[k++] = a + seg + 2; tris[k++] = a; tris[k++] = a + seg + 2; tris[k++] = a + seg + 1 }
        val m = Mesh(all * (seg + 1), tris, null, false, color, skin)
        var px = 0f; var py = 0f; var pz = 1f
        for (j in 0 until all) {
            val c = (j - cap).coerceIn(0, rows - 1); val a = pts[max(0, c - 1)]; val b = pts[min(rows - 1, c + 1)]
            var tx = b[0] - a[0]; var ty = b[1] - a[1]; var tz = b[2] - a[2]; val l = 1f / sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-9f); tx *= l; ty *= l; tz *= l
            val dt = px * tx + py * ty + pz * tz; px -= dt * tx; py -= dt * ty; pz -= dt * tz
            var pl = sqrt(px * px + py * py + pz * pz); if (pl < 1e-3f) { px = 1f; py = 0f; pz = 0f; val d2 = px * tx; px -= d2 * tx; py -= d2 * ty; pz -= d2 * tz; pl = sqrt(px * px + py * py + pz * pz) }
            px /= pl; py /= pl; pz /= pl
            val qx = ty * pz - tz * py; val qy = tz * px - tx * pz; val qz = tx * py - ty * px
            // round caps at both ends
            val end = when { j < cap -> -(1 - j / cap.toFloat()); j >= rows + cap -> (j - rows - cap + 1) / cap.toFloat(); else -> 0f }
            val rad = r(c / (rows - 1f)); val along = sin(end * PI / 2).toFloat() * rad; val k2 = cos(end * PI / 2).toFloat() * rad
            for (i in 0..seg) {
                val an = 2 * PI * i / seg; val ca = cos(an).toFloat(); val sa = sin(an).toFloat()
                val n = j * (seg + 1) + i; val o = n * 3
                m.p[o] = pts[c][0] + tx * along + (px * ca * flat + qx * sa) * k2; m.p[o + 1] = pts[c][1] + ty * along + (py * ca * flat + qy * sa) * k2; m.p[o + 2] = pts[c][2] + tz * along + (pz * ca * flat + qz * sa) * k2
                var nx = px * ca / flat + qx * sa + tx * end * 1.2f; var ny = py * ca / flat + qy * sa + ty * end * 1.2f; var nz = pz * ca / flat + qz * sa + tz * end * 1.2f
                val nl = 1f / sqrt(nx * nx + ny * ny + nz * nz); nx *= nl; ny *= nl; nz *= nl
                m.nr[o] = nx; m.nr[o + 1] = ny; m.nr[o + 2] = nz
            }
        }
        meshes.add(m)
    }

    private fun buildLoops() {
        val col = shade(bagColor, 0.86f)
        for (s in listOf(1f, -1f)) {
            val z = s * 0.055f; val top = hRel + LOOP
            val lean = if (grip > 0) 0f else s * 0.05f
            tube(listOf(floatArrayOf(-0.2f, hRel - 0.09f, z * 1.2f), floatArrayOf(-0.19f, hRel, z), floatArrayOf(-0.15f, top - 0.1f, z * 0.6f + lean), floatArrayOf(0f, top, z * 0.35f + lean), floatArrayOf(0.15f, top - 0.1f, z * 0.6f + lean), floatArrayOf(0.19f, hRel, z), floatArrayOf(0.2f, hRel - 0.09f, z * 1.2f)), { 0.022f }, col, false, 0.4f)
        }
    }

    private fun buildHand() {
        val g = gripY; val skin = 0xFFD9A57E.toInt(); val dark = 0xFFCB956C.toInt()
        // four fingers closed round the handles, seen from the front
        for (i in 0..3) {
            val x = -0.082f + i * 0.053f; val r = 0.0285f - 0.0025f * abs(i - 1.4f); val dy = -0.006f * (i - 1.4f) * (i - 1.4f)
            tube(listOf(floatArrayOf(x * 0.97f, g + 0.085f + dy, -0.035f), floatArrayOf(x, g + 0.075f + dy, 0.035f), floatArrayOf(x * 1.02f, g + 0.02f + dy, 0.072f), floatArrayOf(x * 1.02f, g - 0.038f + dy, 0.05f), floatArrayOf(x, g - 0.05f + dy, -0.005f)), { r }, if (i % 2 == 0) skin else skin, true)
        }
        // the back of the hand and the wrist, then a sleeve
        tube(listOf(floatArrayOf(0.0f, g + 0.015f, -0.055f), floatArrayOf(0.0f, g + 0.1f, -0.035f), floatArrayOf(0.004f, g + 0.2f, -0.03f)), { t -> mix(0.098f, 0.07f, t) }, skin, true, 0.62f, 22)
        tube(listOf(floatArrayOf(0.1f, g + 0.12f, -0.03f), floatArrayOf(0.118f, g + 0.06f, 0.02f), floatArrayOf(0.09f, g + 0.0f, 0.052f), floatArrayOf(0.055f, g - 0.03f, 0.075f)), { t -> mix(0.036f, 0.026f, t) }, dark, true)
        tube(listOf(floatArrayOf(0.003f, g + 0.16f, -0.032f), floatArrayOf(0.012f, g + 0.4f, -0.05f), floatArrayOf(0.02f, g + 0.6f, -0.06f)), { t -> mix(0.066f, 0.082f, t) }, skin, true, 0.85f, 22)
        tube(listOf(floatArrayOf(0.012f, g + 0.42f, -0.052f), floatArrayOf(0.02f, g + 0.7f, -0.06f), floatArrayOf(0.05f, g + 1.6f, -0.1f)), { t -> mix(0.112f, 0.17f, t) }, 0xFF2F3E4E.toInt(), true, 0.95f, 26)
    }

    private fun shade(c: Int, f: Float) = Color.rgb((Color.red(c) * f).toInt().coerceIn(0, 255), (Color.green(c) * f).toInt().coerceIn(0, 255), (Color.blue(c) * f).toInt().coerceIn(0, 255))

    // ------------------------------------------------------------ drawing
    /** What the camera shows: the bag's place on the picture, for the shadow under it. */
    class Frame(val floorX: Float, val floorY: Float, val unit: Float)

    private var zb = FloatArray(0); private var cb = IntArray(0)

    /**
     * Draws the bag into [out] (cleared first). [yaw] turns it, [pitch] tips the camera, both in radians. The bag fits
     * in [box] of the picture (fractions); [ss] draws finer and scales down.
     */
    @Synchronized fun draw(out: Bitmap, yaw: Float, pitch: Float, box: RectF, ss: Int = 1): Frame {
        val W = out.width * ss; val H = out.height * ss
        if (zb.size < W * H) { zb = FloatArray(W * H); cb = IntArray(W * H) }
        java.util.Arrays.fill(zb, 0, W * H, 0f); java.util.Arrays.fill(cb, 0, W * H, 0)
        val dist = 4.4f
        val topY = if (scene == HAND) gripY + 0.36f else if (type == 2) hRel + LOOP + 0.02f else total
        val cy0 = topY / 2f
        val unit = min(box.height() * H / (topY * 1.03f), box.width() * W / 1.13f)   // pixels per unit at the bag's centre
        val sx = box.centerX() * W; val sy = box.centerY() * H
        val cyaw = cos(yaw); val syaw = sin(yaw); val cp = cos(pitch); val sp = sin(pitch)
        val f = dist * unit
        // vertices in view space
        class V(val m: Mesh) { val x = FloatArray(m.n); val y = FloatArray(m.n); val w = FloatArray(m.n); val nr = FloatArray(m.n * 3); val tu = FloatArray(m.n * 3); val tv = FloatArray(m.n * 3); val pos = FloatArray(m.n * 3) }
        fun rot(a: FloatArray, i: Int, dy: Float, o: FloatArray) {
            val x = a[i]; val y = a[i + 1] - dy; val z = a[i + 2]
            val x1 = x * cyaw + z * syaw; val z1 = -x * syaw + z * cyaw
            o[i] = x1; o[i + 1] = y * cp - z1 * sp; o[i + 2] = y * sp + z1 * cp
        }
        val vs = meshes.map { m ->
            val v = V(m)
            for (n in 0 until m.n) {
                val i = n * 3
                rot(m.p, i, cy0, v.pos); rot(m.nr, i, 0f, v.nr); if (m.tex != null) { rot(m.tu, i, 0f, v.tu); rot(m.tv, i, 0f, v.tv) }
                val w = 1f / (dist - v.pos[i + 2]); v.w[n] = w; v.x[n] = sx + v.pos[i] * f * w; v.y[n] = sy - v.pos[i + 1] * f * w
            }
            v
        }
        val bands = cores * 3; val jobs = (0 until bands).map { b ->
            val y0 = H * b / bands; val y1 = H * (b + 1) / bands
            Callable { for (v in vs) raster(v.m, v.x, v.y, v.w, v.pos, v.nr, v.tu, v.tv, W, y0, y1, dist) }
        }
        pool.invokeAll(jobs).forEach { it.get() }
        if (ss == 1) out.setPixels(cb, 0, W, 0, 0, W, H)
        else {
            val w = out.width; val h = out.height; val line = IntArray(w * h); val n = ss * ss
            pool.invokeAll((0 until bands).map { b -> Callable {
                for (y in h * b / bands until h * (b + 1) / bands) for (x in 0 until w) {
                    var a = 0; var r = 0; var g = 0; var bl = 0
                    for (dy in 0 until ss) { var i = (y * ss + dy) * W + x * ss; for (dx in 0 until ss) { val c = cb[i++]; if (c != 0) { a++; r += (c shr 16) and 255; g += (c shr 8) and 255; bl += c and 255 } } }
                    line[y * w + x] = if (a == 0) 0 else ((a * 255 / n) shl 24) or ((r / a) shl 16) or ((g / a) shl 8) or (bl / a)
                }
            } }).forEach { it.get() }
            out.setPixels(line, 0, w, 0, 0, w, h)
        }
        val fw = f / dist
        return Frame(sx / ss, (sy + (cy0 * cp) * fw) / ss, unit / ss)
    }

    private val lx = -0.42f; private val ly = 0.55f; private val lz = 0.72f
    private val warm = scene == 2 || scene == 3

    private fun raster(m: Mesh, X: FloatArray, Y: FloatArray, W1: FloatArray, P: FloatArray, N: FloatArray, U: FloatArray, V: FloatArray, W: Int, yMin: Int, yMax: Int, dist: Float) {
        val tr = m.tris; val tex = m.tex; val h = creases
        // half vector between the light and the viewer
        val hl = sqrt(lx * lx + ly * ly + (lz + 1) * (lz + 1)); val hx = lx / hl; val hy = ly / hl; val hz = (lz + 1) / hl
        // a second window-like light on the right
        val kx = 0.62f; val ky = 0.25f; val kz0 = 0.745f; val kl = sqrt(kx * kx + ky * ky + (kz0 + 1) * (kz0 + 1)); val gx = kx / kl; val gy = ky / kl; val gz = (kz0 + 1) / kl
        val br = Color.red(m.color) / 255f; val bg = Color.green(m.color) / 255f; val bb = Color.blue(m.color) / 255f
        var t = 0
        while (t < tr.size) {
            val a = tr[t]; val b = tr[t + 1]; val c = tr[t + 2]; t += 3
            val x0 = X[a]; val y0 = Y[a]; val x1 = X[b]; val y1 = Y[b]; val x2 = X[c]; val y2 = Y[c]
            val ty = max(yMin, Math.ceil((min(y0, min(y1, y2)) - 0.5f).toDouble()).toInt()); val by = min(yMax - 1, Math.floor((max(y0, max(y1, y2)) - 0.5f).toDouble()).toInt())
            if (ty > by) continue
            val area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0); if (abs(area) < 1e-6f) continue
            val inv = 1f / area
            val lx0 = max(0, Math.ceil((min(x0, min(x1, x2)) - 0.5f).toDouble()).toInt()); val rx0 = min(W - 1, Math.floor((max(x0, max(x1, x2)) - 0.5f).toDouble()).toInt())
            val w0 = W1[a]; val w1 = W1[b]; val w2 = W1[c]
            val a3 = a * 3; val b3 = b * 3; val c3 = c * 3
            for (y in ty..by) {
                val py = y + 0.5f
                for (x in lx0..rx0) {
                    val px = x + 0.5f
                    val q1 = ((px - x0) * (y2 - y0) - (x2 - x0) * (py - y0)) * inv; val q2 = ((x1 - x0) * (py - y0) - (px - x0) * (y1 - y0)) * inv; val q0 = 1f - q1 - q2
                    if (q0 < -1e-4f || q1 < -1e-4f || q2 < -1e-4f) continue
                    val iw = q0 * w0 + q1 * w1 + q2 * w2; val zi = y * W + x
                    if (iw <= zb[zi]) continue
                    val k0 = q0 * w0 / iw; val k1 = q1 * w1 / iw; val k2 = 1f - k0 - k1
                    var r = br; var g = bg; var bl = bb
                    var nx = k0 * N[a3] + k1 * N[b3] + k2 * N[c3]; var ny = k0 * N[a3 + 1] + k1 * N[b3 + 1] + k2 * N[c3 + 1]; var nz = k0 * N[a3 + 2] + k1 * N[b3 + 2] + k2 * N[c3 + 2]
                    // direction to the eye
                    var ex = -(k0 * P[a3] + k1 * P[b3] + k2 * P[c3]); var ey = -(k0 * P[a3 + 1] + k1 * P[b3 + 1] + k2 * P[c3 + 1]); var ez = dist - (k0 * P[a3 + 2] + k1 * P[b3 + 2] + k2 * P[c3 + 2])
                    val el = 1f / sqrt(ex * ex + ey * ey + ez * ez); ex *= el; ey *= el; ez *= el
                    var dim = 1f
                    if (tex != null) {
                        val u = k0 * m.uv[a * 2] + k1 * m.uv[b * 2] + k2 * m.uv[c * 2]; val v = k0 * m.uv[a * 2 + 1] + k1 * m.uv[b * 2 + 1] + k2 * m.uv[c * 2 + 1]
                        val inside = nx * ex + ny * ey + nz * ez < 0f
                        val tx = (if (m.mirror) 1f - u else u) * tex.w - 0.5f; val tyy = v * tex.h - 0.5f
                        val ix = Math.floor(tx.toDouble()).toInt(); val iy = Math.floor(tyy.toDouble()).toInt(); val fx = tx - ix; val fy = tyy - iy
                        val xa = ix.coerceIn(0, tex.w - 1); val xb = (ix + 1).coerceIn(0, tex.w - 1); val ya = iy.coerceIn(0, tex.h - 1) * tex.w; val yb = (iy + 1).coerceIn(0, tex.h - 1) * tex.w
                        val c00 = tex.px[ya + xa]; val c10 = tex.px[ya + xb]; val c01 = tex.px[yb + xa]; val c11 = tex.px[yb + xb]
                        val m00 = (1 - fx) * (1 - fy); val m10 = fx * (1 - fy); val m01 = (1 - fx) * fy; val m11 = fx * fy
                        if ((c00 ushr 24) * m00 + (c10 ushr 24) * m10 + (c01 ushr 24) * m01 + (c11 ushr 24) * m11 < 128f) continue
                        if (inside) { nx = -nx; ny = -ny; nz = -nz; dim = 0.62f + 0.2f * smooth(0.25f, 0f, v) }
                        else {
                            r = (((c00 shr 16) and 255) * m00 + ((c10 shr 16) and 255) * m10 + ((c01 shr 16) and 255) * m01 + ((c11 shr 16) and 255) * m11) / 255f
                            g = (((c00 shr 8) and 255) * m00 + ((c10 shr 8) and 255) * m10 + ((c01 shr 8) and 255) * m01 + ((c11 shr 8) and 255) * m11) / 255f
                            bl = ((c00 and 255) * m00 + (c10 and 255) * m10 + (c01 and 255) * m01 + (c11 and 255) * m11) / 255f
                        }
                        // creases tip the surface; stronger near the mouth, the bottom and the handles
                        val hu = (u * 1.05f + (if (m.mirror) 0.37f else 0f)) * HN; val hv = v * total * 0.95f * HN
                        val iu = hu.toInt(); val iv = hv.toInt(); val fu = hu - iu; val fv = hv - iv
                        val u0 = iu and (HN - 1); val u1 = (iu + 1) and (HN - 1); val u2 = (iu + 2) and (HN - 1); val v0 = (iv and (HN - 1)) * HN; val v1 = ((iv + 1) and (HN - 1)) * HN; val v2 = ((iv + 2) and (HN - 1)) * HN
                        val h00 = h[v0 + u0]; val h10 = h[v0 + u1]; val h01 = h[v1 + u0]; val h11 = h[v1 + u1]
                        val du = (h10 - h00) * (1 - fu) * (1 - fv) + (h[v0 + u2] - h10) * fu * (1 - fv) + (h11 - h01) * (1 - fu) * fv + (h[v1 + u2] - h11) * fu * fv
                        val dv = (h01 - h00) * (1 - fv) * (1 - fu) + (h[v2 + u0] - h01) * fv * (1 - fu) + (h11 - h10) * (1 - fv) * fu + (h[v2 + u1] - h11) * fv * fu
                        val body = (1f - v) * total
                        val amp = 1.15f * (0.55f + 0.75f * smooth(0.62f, 1f, body / hRel) + 0.5f * smooth(0.28f, 0f, body))
                        val ax = du * amp; val ay = -dv * amp
                        nx -= ax * (k0 * U[a3] + k1 * U[b3] + k2 * U[c3]) + ay * (k0 * V[a3] + k1 * V[b3] + k2 * V[c3])
                        ny -= ax * (k0 * U[a3 + 1] + k1 * U[b3 + 1] + k2 * U[c3 + 1]) + ay * (k0 * V[a3 + 1] + k1 * V[b3 + 1] + k2 * V[c3 + 1])
                        nz -= ax * (k0 * U[a3 + 2] + k1 * U[b3 + 2] + k2 * U[c3 + 2]) + ay * (k0 * V[a3 + 2] + k1 * V[b3 + 2] + k2 * V[c3 + 2])
                        if (scene != HAND) dim *= 0.72f + 0.28f * smooth(0f, 0.22f, body)
                    }
                    val nl = 1f / sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f); nx *= nl; ny *= nl; nz *= nl
                    val dl = nx * lx + ny * ly + nz * lz
                    val wrap = max(0f, (dl + 0.35f) / 1.35f)
                    var li = 0.40f + 0.10f * ny + 0.60f * wrap + 0.10f * max(0f, nx * kx + ny * ky + nz * kz0)
                    li *= dim
                    var s1 = 0f
                    if (m.skin) li = 0.5f + 0.56f * wrap + 0.05f * ny
                    else {
                        val n1 = max(0f, nx * hx + ny * hy + nz * hz); val n2 = max(0f, nx * gx + ny * gy + nz * gz)
                        val p2 = n1 * n1; val p8 = p2 * p2 * p2 * p2; val p32 = p8 * p8 * p8 * p8; val g2 = n2 * n2; val g8 = g2 * g2 * g2 * g2; val g32 = g8 * g8 * g8 * g8
                        val fr = 1f - max(0f, nx * ex + ny * ey + nz * ez); val f4 = fr * fr * fr * fr
                        s1 = (0.30f * p32 * p32 + 0.09f * p8 + 0.20f * g32 * g32 * g32 + 0.10f * f4) * dim
                    }
                    var rr = r * li + s1; var gg = g * li + s1; var bb2 = bl * li + s1
                    if (warm) { rr *= 1.02f; bb2 *= 0.955f }
                    // keep highlights from burning out
                    rr = if (rr > 0.86f) 0.86f + (rr - 0.86f) * 0.45f else rr; gg = if (gg > 0.86f) 0.86f + (gg - 0.86f) * 0.45f else gg; bb2 = if (bb2 > 0.86f) 0.86f + (bb2 - 0.86f) * 0.45f else bb2
                    zb[zi] = iw
                    cb[zi] = 0xFF000000.toInt() or ((min(1f, rr) * 255f).toInt() shl 16) or ((min(1f, gg) * 255f).toInt() shl 8) or (min(1f, bb2) * 255f).toInt()
                }
            }
        }
    }

    // ------------------------------------------------------------ whole pictures
    private var bg: Bitmap? = null; private var layer: Bitmap? = null
    private val pic = Paint(Paint.FILTER_BITMAP_FLAG)
    private val boxFor get() = if (scene == HAND) RectF(0.1f, -0.02f, 0.9f, 0.965f) else RectF(0.1f, 0.075f, 0.9f, 0.885f)

    /** Draws the scene with the bag into [out]. [q] is the bag layer's size against the picture: under 1 while turning, for speed. */
    @Synchronized fun picture(out: Bitmap, yaw: Float, pitch: Float, ss: Int = 2, q: Float = 1f) {
        val w = out.width; val h = out.height; val c = Canvas(out)
        val b = bg?.takeIf { it.width == w && it.height == h } ?: Backdrops.make(scene, w, h).also { bg = it }
        c.drawBitmap(b, 0f, 0f, null)
        val lw = (w * q).toInt(); val lh = (h * q).toInt()
        val l = layer?.takeIf { it.width == lw && it.height == lh } ?: Bitmap.createBitmap(lw, lh, Bitmap.Config.ARGB_8888).also { layer = it }
        val f = draw(l, yaw, pitch, boxFor, ss)
        if (scene != HAND) shadow(c, f.floorX / q, f.floorY / q, f.unit / q, yaw, if (scene == 1) 0.75f else 0.5f)
        c.drawBitmap(l, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), pic)
    }

    /** A soft shadow under a standing bag, darkest where it touches the floor. */
    fun shadow(c: Canvas, x: Float, y: Float, unit: Float, yaw: Float, k: Float) {
        val half = 0.46f * abs(cos(yaw)) + 0.16f * abs(sin(yaw))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for ((sx, sy, a) in listOf(Triple(half * 1.75f, 0.17f, 0.42f), Triple(half * 1.16f, 0.05f, 0.95f))) {
            p.shader = RadialGradient(0f, 0f, 1f, intArrayOf(Color.argb((255 * k * a).toInt(), 0, 0, 0), Color.argb((130 * k * a).toInt(), 0, 0, 0), 0), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            c.save(); c.translate(x + unit * 0.05f * (if (sy > 0.1f) 1 else 0), y - unit * 0.012f); c.scale(unit * sx, unit * sy); c.drawCircle(0f, 0f, 1f, p); c.restore()
        }
    }
}

/** The places the bag is shown in, painted with soft focus. */
object Backdrops {
    fun make(scene: Int, w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        val W = w.toFloat(); val H = h.toFloat(); val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        fun grad(top: Float, bot: Float, vararg cs: Int) { p.shader = LinearGradient(0f, top, 0f, bot, cs, null, Shader.TileMode.CLAMP); c.drawRect(0f, top, W, bot, p); p.shader = null }
        fun glow(x: Float, y: Float, r: Float, col: Int) { p.shader = RadialGradient(x, y, r, col, col and 0xFFFFFF, Shader.TileMode.CLAMP); c.drawCircle(x, y, r, p); p.shader = null }
        when (scene) {
            0 -> { grad(0f, H, 0xFFC9D3D6.toInt(), 0xFFDDE4E6.toInt(), 0xFFD3DBDD.toInt()); grad(H * 0.8f, H, 0x00B9C4C8, 0xFFB4C0C4.toInt()); glow(W * 0.42f, H * 0.4f, W * 0.8f, 0x99FFFFFF.toInt()) }
            1 -> { grad(0f, H, 0xFF14181C.toInt(), 0xFF2A3138.toInt(), 0xFF15191D.toInt()); glow(W * 0.5f, H * 0.42f, W * 0.85f, 0x77687C8C); grad(H * 0.84f, H, 0x00000000, 0x66000000) }
            2 -> { blurred(c, W, H, 26) { q, a, z -> shop(q, a, z) }; counter(c, W, H, 0xFF8A5B3A.toInt(), 0xFF5C3822.toInt()) }
            3 -> { blurred(c, W, H, 20) { q, a, z -> window(q, a, z) }; counter(c, W, H, 0xFFB98556.toInt(), 0xFF7C5232.toInt()) }
            else -> { blurred(c, W, H, 22) { q, a, z -> street(q, a, z) } }
        }
        p.shader = RadialGradient(W / 2, H * 0.46f, H * 0.72f, intArrayOf(0, if (scene == 0) 0x1E000000 else 0x55000000), floatArrayOf(0.5f, 1f), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, W, H, p)
        return b
    }

    /** Paints small, then enlarges twice: a cheap, smooth lens blur. */
    private fun blurred(c: Canvas, W: Float, H: Float, div: Int, paint: (Canvas, Float, Float) -> Unit) {
        val f = Paint(Paint.FILTER_BITMAP_FLAG)
        val w1 = (W / 3).toInt(); val h1 = (H / 3).toInt(); val a = Bitmap.createBitmap(w1, h1, Bitmap.Config.ARGB_8888); paint(Canvas(a), w1.toFloat(), h1.toFloat())
        var cur = a
        // halve step by step so every pixel counts, then come back up the same way
        val sizes = ArrayList<Pair<Int, Int>>(); var w = w1; var h = h1
        while (w > W / div && w > 8) { w /= 2; h /= 2; sizes.add(Pair(w, h)) }
        for ((x, y) in sizes + sizes.dropLast(1).asReversed()) { val n = Bitmap.createBitmap(x, y, Bitmap.Config.ARGB_8888); Canvas(n).drawBitmap(cur, null, RectF(0f, 0f, x.toFloat(), y.toFloat()), f); cur.recycle(); cur = n }
        c.drawBitmap(cur, null, RectF(0f, 0f, W, H), f); cur.recycle()
    }

    private fun shop(c: Canvas, W: Float, H: Float) {
        val r = Random(5); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(0xFF6B4E3A.toInt())
        val cols = intArrayOf(0xFFC94F3D.toInt(), 0xFFE0A63A.toInt(), 0xFF4F8A6B.toInt(), 0xFFE9DCC3.toInt(), 0xFF3F6C93.toInt(), 0xFFB87452.toInt(), 0xFFF3EAD8.toInt(), 0xFF7E3B4A.toInt())
        for (row in 0..5) {
            val y = H * (0.04f + row * 0.155f); val sh = H * 0.155f
            p.color = 0xFF4A3324.toInt(); c.drawRect(0f, y, W, y + sh, p); p.color = 0x55FFD9A0; c.drawRect(0f, y, W, y + sh * 0.16f, p)
            var x = 0f; while (x < W) { val w = W * (0.035f + 0.05f * r.nextFloat()); p.color = cols[r.nextInt(cols.size)]; val hh = sh * (0.45f + 0.4f * r.nextFloat()); c.drawRoundRect(RectF(x, y + sh * 0.94f - hh, x + w * 0.88f, y + sh * 0.94f), w * 0.15f, w * 0.15f, p); x += w }
            p.color = 0xFFB98A5E.toInt(); c.drawRect(0f, y + sh * 0.94f, W, y + sh, p)
        }
        for (i in 0..3) { val x = W * (0.12f + i * 0.255f); p.shader = RadialGradient(x, H * 0.05f, W * 0.2f, 0xFFFFE9BD.toInt(), 0x00FFE9BD, Shader.TileMode.CLAMP); c.drawCircle(x, H * 0.05f, W * 0.2f, p); p.shader = null }
    }

    private fun window(c: Canvas, W: Float, H: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(0xFFCFC2B0.toInt())
        p.shader = LinearGradient(0f, 0f, W, 0f, 0xFFE8DDCC.toInt(), 0xFFA99A86.toInt(), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, W, H, p); p.shader = null
        p.color = 0xFFFBF8EF.toInt(); for (i in 0..1) for (j in 0..2) c.drawRect(W * (0.03f + i * 0.22f), H * (0.05f + j * 0.2f), W * (0.22f + i * 0.22f), H * (0.23f + j * 0.2f), p)
        p.color = 0xFF6F9160.toInt(); val r = Random(3); for (i in 0..26) c.drawOval(RectF(W * (0.72f + r.nextFloat() * 0.24f), H * (0.28f + r.nextFloat() * 0.3f), W * (0.8f + r.nextFloat() * 0.24f), H * (0.36f + r.nextFloat() * 0.3f)), p)
        p.color = 0xFFF1E8DA.toInt(); c.drawRoundRect(RectF(W * 0.78f, H * 0.58f, W * 0.97f, H * 0.78f), W * 0.02f, W * 0.02f, p)
    }

    private fun street(c: Canvas, W: Float, H: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG); val r = Random(9)
        p.shader = LinearGradient(0f, 0f, 0f, H, intArrayOf(0xFF8FA6B5.toInt(), 0xFFB9B5A6.toInt(), 0xFF7A7468.toInt(), 0xFF5B564D.toInt()), null, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, W, H, p); p.shader = null
        val cols = intArrayOf(0xFF8C6B4F.toInt(), 0xFFA98A66.toInt(), 0xFF6D7F86.toInt(), 0xFFBFA27C.toInt())
        for (i in 0..5) { p.color = cols[i % 4]; val x = W * (i * 0.18f - 0.05f); val t = H * (0.08f + 0.16f * r.nextFloat()); c.drawRect(x, t, x + W * 0.19f, H * 0.68f, p); p.color = 0xFFFFE2A8.toInt(); for (k in 0..3) if (r.nextFloat() > 0.35f) c.drawRect(x + W * 0.04f, t + H * (0.05f + k * 0.12f), x + W * 0.14f, t + H * (0.11f + k * 0.12f), p) }
        val awn = intArrayOf(0xFFB5483A.toInt(), 0xFF3E7468.toInt(), 0xFFD9A441.toInt()); for (i in 0..2) { p.color = awn[i]; c.drawRect(W * (i * 0.36f - 0.04f), H * 0.5f, W * (i * 0.36f + 0.26f), H * 0.56f, p) }
        for (i in 0..11) { p.color = intArrayOf(0x99FFE7B0.toInt(), 0x88FFC777.toInt(), 0x77FFFFFF)[i % 3]; c.drawCircle(W * r.nextFloat(), H * (0.2f + 0.45f * r.nextFloat()), W * (0.012f + 0.022f * r.nextFloat()), p) }
    }

    /** A wooden surface in front, with grain running away from the viewer. */
    private fun counter(c: Canvas, W: Float, H: Float, light: Int, dark: Int) {
        val y0 = H * 0.79f; val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, y0, 0f, H, intArrayOf(dark, light, dark), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP); c.drawRect(0f, y0, W, H, p); p.shader = null
        val r = Random(21); c.save(); c.clipRect(0f, y0, W, H); p.style = Paint.Style.STROKE
        for (i in 0..150) {
            val y = y0 + (H - y0) * r.nextFloat().pow(1.4f); val k = (y - y0) / (H - y0)
            p.color = if (r.nextInt(3) == 0) Color.argb(26, 255, 230, 200) else Color.argb(24 + r.nextInt(34), 40, 20, 8); p.strokeWidth = H * (0.0006f + 0.0022f * k * r.nextFloat())
            val g = Path(); g.moveTo(-W * 0.05f, y); g.cubicTo(W * 0.3f, y + H * 0.006f * (r.nextFloat() - 0.5f), W * 0.7f, y + H * 0.012f * (r.nextFloat() - 0.5f), W * 1.05f, y + H * 0.004f * (r.nextFloat() - 0.5f)); c.drawPath(g, p)
        }
        p.style = Paint.Style.FILL; c.restore()
        p.shader = LinearGradient(0f, y0 - H * 0.004f, 0f, y0 + H * 0.02f, 0x55000000, 0, Shader.TileMode.CLAMP); c.drawRect(0f, y0 - H * 0.004f, W, y0 + H * 0.02f, p)
    }
}
