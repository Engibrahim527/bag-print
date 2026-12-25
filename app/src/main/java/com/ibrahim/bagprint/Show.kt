package com.ibrahim.bagprint

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** What the user keeps between designs. */
object Prefs {
    private fun p() = App.ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
    var press: String get() = p().getString("press", "") ?: ""; set(v) = p().edit().putString("press", v).apply()
    var pressPhone: String get() = p().getString("pressPhone", "") ?: ""; set(v) = p().edit().putString("pressPhone", v).apply()
    /** 0 follows the phone, 1 light, 2 dark. */
    var look: Int get() = p().getInt("look", 0); set(v) = p().edit().putInt("look", v).apply()
    var scene: Int get() = p().getInt("scene", 0); set(v) = p().edit().putInt("scene", v).apply()
}

/** The bag in three dimensions, turned with a finger. */
class Bag3DView(ctx: Context) : View(ctx) {
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "bag-view").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var bag: Bag3D? = null
    @Volatile var yaw = -1.5f; private set
    @Volatile var pitch = 0.1f; private set
    private var shown: Bitmap? = null; private var spare: Bitmap? = null
    private var busy = false; private var again = false; private var moving = false; private var gen = 0
    private var speed = 0f; private var closed = false
    private val pic = Paint(Paint.FILTER_BITMAP_FLAG)
    /** Told when a picture is on the screen. */
    var onShown: () -> Unit = {}

    fun show(d: Design, scene: Int, both: Boolean) {
        val copy = Design.fromJson(d.toJson()); val g = ++gen
        worker.execute { if (g == gen) { val b = try { Bag3D(copy, scene, both) } catch (t: Throwable) { null }; main.post { if (g == gen && b != null) { bag = b; request() } } } }
    }

    /** Turns gently to the front, as an opening. */
    fun intro() { speed = 0f; swing(System.nanoTime(), yaw, -0.38f) }
    private fun swing(t0: Long, a: Float, b: Float) {
        if (closed) return
        val t = ((System.nanoTime() - t0) / 1.3e9f).coerceIn(0f, 1f); val e = 1f - (1f - t) * (1f - t) * (1f - t)
        yaw = a + (b - a) * e; moving = t < 1f; request()
        if (t < 1f && speed == 0f) postOnAnimation { swing(t0, a, b) }
    }

    fun close() { closed = true; worker.shutdown() }

    private fun request() {
        if (width == 0 || height == 0 || bag == null || closed) return
        if (busy) { again = true; return }
        busy = true
        val fast = moving; val b = bag!!; val w = width; val h = height; val y = yaw; val p = pitch
        val out = spare?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); spare = null
        worker.execute {
            try { if (fast) b.picture(out, y, p, 1, 0.5f) else b.picture(out, y, p, 2, minOf(1f, 1100f / w)) } catch (_: Throwable) { }
            main.post {
                spare = shown; shown = out; busy = false; invalidate(); onShown()
                if (again) { again = false; request() } else if (fast != moving) request()
            }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { request() }
    override fun onDraw(c: Canvas) { shown?.let { c.drawBitmap(it, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), pic) } }

    private var lx = 0f; private var ly = 0f; private var vt: VelocityTracker? = null
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); lx = ev.x; ly = ev.y; speed = 1e-6f; moving = true; vt = VelocityTracker.obtain().apply { addMovement(ev) } }
            MotionEvent.ACTION_MOVE -> { vt?.addMovement(ev); val k = 3.4f / width.coerceAtLeast(1); yaw += (ev.x - lx) * k; pitch = (pitch + (ev.y - ly) * k * 0.4f).coerceIn(-0.12f, 0.5f); lx = ev.x; ly = ev.y; request() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { vt?.let { it.addMovement(ev); it.computeCurrentVelocity(1000); speed = (it.xVelocity * 3.4f / width.coerceAtLeast(1)).coerceIn(-9f, 9f); it.recycle() }; vt = null; coast(System.nanoTime()) }
        }
        return true
    }

    private fun coast(last: Long) {
        if (closed || vt != null) return
        val now = System.nanoTime(); val dt = ((now - last) / 1e9f).coerceAtMost(0.05f)
        yaw += speed * dt; speed *= Math.exp(-3.2 * dt).toFloat()
        if (abs(speed) < 0.12f) { speed = 0f; moving = false; request(); return }
        request(); postOnAnimation { coast(now) }
    }
}

/** Finished pictures of the bag for the client. */
object ClientCard {
    fun shopName(d: Design): String {
        val all = d.pages.flatten()
        return ((all.firstOrNull { it is TextEl && it.name == "اسم البراند" } as TextEl?)?.text ?: (all.firstOrNull { it is BadgeEl } as BadgeEl?)?.text ?: d.name).replace('\n', ' ').trim()
    }
    fun sizeText(d: Design) = "المقاس ${fmt(Mockup.bagW(d) / 10f)} × ${fmt(Mockup.bagH(d) / 10f)} سم"

    fun text(c: Canvas, s: String, font: String, weight: Int, cx: Float, cy: Float, maxW: Float, h: Float, col: Int) {
        if (s.isBlank()) return
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { Fonts.apply(this, font, weight); textSize = 100f }
        val a = TextArt.line(p, s); val b = TextArt.bounds(a); if (b.isEmpty) return
        // the same letter height whether or not the words have tails
        val k = minOf(h / 100f, maxW / b.width())
        val m = android.graphics.Matrix().apply { setTranslate(-b.centerX(), -b.centerY()); postScale(k, k); postTranslate(cx, cy) }
        a.transform(m); c.drawPath(a, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col })
    }

    /** The bag from two sides with the shop's name, the size and the print shop's name. 1080 × 1350. */
    fun make(d: Design, scene0: Int, both: Boolean, press: String, phone: String): Bitmap {
        val scene = if (scene0 == Bag3D.HAND) 0 else scene0
        val W = 1080; val H = 1350; val out = Backdrops.make(scene, W, H); val c = Canvas(out)
        val bag = Bag3D(d, scene, both, 1100); val l = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val dark = scene != 0; val ink = if (dark) Color.WHITE else 0xFF20303A.toInt()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        if (dark) { p.shader = LinearGradient(0f, 0f, 0f, 260f, 0x99000000.toInt(), 0, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, W.toFloat(), 260f, p); p.shader = null }
        for ((box, yaw) in listOf(RectF(0.52f, 0.2f, 0.985f, 0.835f) to 0.62f, RectF(0.03f, 0.18f, 0.64f, 0.86f) to -0.36f)) {
            val f = bag.draw(l, yaw, 0.09f, box, 2); bag.shadow(c, f.floorX, f.floorY, f.unit, yaw, if (scene == 1) 0.75f else 0.5f); c.drawBitmap(l, 0f, 0f, null)
        }
        l.recycle()
        text(c, shopName(d), "lalezar", 400, W / 2f, 98f, W * 0.86f, 104f, ink)
        val bar = RectF(0f, H - 118f, W.toFloat(), H.toFloat()); p.color = 0xF0163A37.toInt(); c.drawRect(bar, p); p.color = 0xFFFF8F00.toInt(); c.drawRect(0f, bar.top, W.toFloat(), bar.top + 5f, p)
        val foot = listOf(press.trim(), phone.trim()).filter { it.isNotEmpty() }.joinToString("  •  ")
        if (foot.isEmpty()) text(c, sizeText(d), "tajawal_bold", 700, W / 2f, bar.centerY() + 2f, W * 0.8f, 44f, Color.WHITE)
        else { text(c, foot, "tajawal_bold", 700, W * 0.67f, bar.centerY() + 2f, W * 0.58f, 44f, Color.WHITE); text(c, sizeText(d), "tajawal_bold", 700, W * 0.18f, bar.centerY() + 2f, W * 0.3f, 36f, 0xFFFFD699.toInt()) }
        return out
    }

    /** One picture of the bag as it stands in the preview. */
    fun single(d: Design, scene: Int, both: Boolean, yaw: Float, pitch: Float): Bitmap = Bitmap.createBitmap(1200, 1500, Bitmap.Config.ARGB_8888).also { Bag3D(d, scene, both, 1200).picture(it, yaw, pitch, 2) }
}

/** A five-second video of the bag turning once. */
class TurnVideo(d: Design, private val scene: Int, both: Boolean, private val press: String) {
    companion object { const val W = 720; const val H = 1280; const val FPS = 25; const val FRAMES = 125

        /** ARGB pixels to YUV 4:2:0 (BT.709, limited range), into planes with any row and pixel step. */
        fun toYuv(px: IntArray, w: Int, h: Int, y: ByteBuffer, ys: Int, yp: Int, u: ByteBuffer, us: Int, up: Int, v: ByteBuffer, vs: Int, vp: Int) {
            val y0 = y.position(); val u0 = u.position(); val v0 = v.position()
            for (j in 0 until h) { var i = j * w; for (x in 0 until w) { val c = px[i++]; val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255; y.put(y0 + j * ys + x * yp, (16 + ((47 * r + 157 * g + 16 * b + 128) shr 8)).toByte()) } }
            for (j in 0 until h / 2) for (x in 0 until w / 2) {
                val i = j * 2 * w + x * 2; var r = 0; var g = 0; var b = 0
                for (k in intArrayOf(i, i + 1, i + w, i + w + 1)) { val c = px[k]; r += (c shr 16) and 255; g += (c shr 8) and 255; b += c and 255 }
                u.put(u0 + j * us + x * up, (128 + ((-26 * r - 86 * g + 112 * b) / 4 + 128 shr 8)).coerceIn(16, 240).toByte())
                v.put(v0 + j * vs + x * vp, (128 + ((112 * r - 102 * g - 10 * b) / 4 + 128 shr 8)).coerceIn(16, 240).toByte())
            }
        }
    }

    private val bag = Bag3D(d, scene, both, 1000)
    private val name = ClientCard.shopName(d)

    /** Frame [i]: one even turn, so the video also plays well in a loop. */
    fun frame(out: Bitmap, i: Int) {
        bag.picture(out, (-0.35 + 2 * PI * i / FRAMES).toFloat(), 0.1f + 0.04f * sin(2 * PI * i / FRAMES).toFloat(), 1, 1.4f)
        val c = Canvas(out); val p = Paint(Paint.ANTI_ALIAS_FLAG); val h = H * 0.17f
        p.shader = LinearGradient(0f, H - h, 0f, H.toFloat(), 0, 0xB0000000.toInt(), Shader.TileMode.CLAMP); c.drawRect(0f, H - h, W.toFloat(), H.toFloat(), p)
        ClientCard.text(c, name, "lalezar", 400, W / 2f, H - (if (press.isBlank()) 78f else 104f), W * 0.86f, 62f, Color.WHITE)
        ClientCard.text(c, press, "tajawal_bold", 700, W / 2f, H - 42f, W * 0.8f, 32f, 0xFFFFD699.toInt())
    }

    fun write(file: File, progress: (Int) -> Unit, stopped: () -> Boolean) {
        val fmt = MediaFormat.createVideoFormat("video/avc", W, H).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000); setInteger(MediaFormat.KEY_FRAME_RATE, FPS); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709); setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED); setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        }
        val codec = MediaCodec.createEncoderByType("video/avc")
        var mux: MediaMuxer? = null; var track = -1; var ok = false
        val pic = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888); val px = IntArray(W * H); val info = MediaCodec.BufferInfo()
        try {
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); codec.start()
            mux = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var sent = 0; var done = false; var idle = 0
            while (!done) {
                if (stopped()) throw InterruptedException("أُلغي")
                if (sent <= FRAMES) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        idle = 0; val pts = sent * 1_000_000L / FPS
                        if (sent == FRAMES) codec.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        else {
                            frame(pic, sent); pic.getPixels(px, 0, W, 0, 0, W, H)
                            val im = codec.getInputImage(i) ?: throw IllegalStateException("الهاتف لا يدعم صنع الفيديو بهذه الطريقة")
                            val (a, b, c) = im.planes
                            toYuv(px, W, H, a.buffer, a.rowStride, a.pixelStride, b.buffer, b.rowStride, b.pixelStride, c.buffer, c.rowStride, c.pixelStride)
                            codec.queueInputBuffer(i, 0, W * H * 3 / 2, pts, 0)
                        }
                        progress(sent * 100 / FRAMES); sent++
                    }
                }
                while (true) {
                    val o = codec.dequeueOutputBuffer(info, if (sent > FRAMES) 10_000 else 0)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = mux.addTrack(codec.outputFormat); mux.start(); continue }
                    if (o == MediaCodec.INFO_TRY_AGAIN_LATER) { if (++idle > 1500) throw IllegalStateException("توقف صنع الفيديو"); break }
                    if (o < 0) continue
                    idle = 0
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val buf = codec.getOutputBuffer(o)!!; buf.position(info.offset); buf.limit(info.offset + info.size); mux.writeSampleData(track, buf, info)
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { done = true; break }
                }
            }
            mux.stop(); ok = true
        } finally {
            try { codec.stop() } catch (_: Throwable) { }; codec.release()
            try { mux?.release() } catch (_: Throwable) { }; pic.recycle()
            if (!ok) file.delete()
        }
    }
}
