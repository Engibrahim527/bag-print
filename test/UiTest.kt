package com.ibrahim.bagprint

import android.graphics.*
import android.os.Looper
import android.os.SystemClock
import android.view.*
import android.widget.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.nio.ByteBuffer
import java.time.Duration

/** The screens of version 4 in light and dark, «جمّله», the smart lines, the client picture and the video's frames. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ar-w360dp-h770dp-xhdpi")
class UiTest {
    private val out = File(System.getenv("SHOTS") ?: "build/shots").apply { mkdirs() }
    private fun save(b: Bitmap, n: String) = File(out, "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    private fun <T> field(o: Any, n: String): T { val f = o.javaClass.getDeclaredField(n); f.isAccessible = true; @Suppress("UNCHECKED_CAST") return f.get(o) as T }
    private fun call(o: Any, n: String, vararg a: Any?) { val m = o.javaClass.declaredMethods.first { it.name == n && it.parameterCount == a.size }; m.isAccessible = true; m.invoke(o, *a) }
    /** Lets background work and animations finish. */
    private fun settle(ms: Long = 1500) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(60)); Thread.sleep(40) } }
    private fun lay(v: View, w: Int, h: Int) { v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h) }
    private fun shot(v: View, n: String, w: Int = 720, h: Int = 1540) { lay(v, w, h); settle(500); lay(v, w, h); val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); save(b, n) }
    private fun dialog(n: String, h: Int = 1540, ms: Long = 1500) { val d = ShadowDialog.getLatestDialog(); lay(d.window!!.decorView, 720, h); settle(ms); shot(d.window!!.decorView, n, 720, h); d.dismiss(); settle(200) }
    private fun find(v: View, t: String): View? { if (v is TextView && v.text.toString().contains(t)) return v; if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), t)?.let { return it }; return null }

    @Before fun init() { App.ctx = org.robolectric.RuntimeEnvironment.getApplication(); Prefs.look = 1 }
    private fun boutique() = Templates.make(Templates.list[5], 25f, 30f, false).apply { elements.removeAll { it is LogoEl } }

    private fun screens(n: String) {
        Storage.saveCurrent(boutique())
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val root = a.window.decorView
        settle(300); shot(root, "$n-main")
        val dv: DesignView = field(a, "dv")
        call(a, "select", dv.design.elements.first { (it as? TextEl)?.name == "اسم البراند" }); settle(500); shot(root, "$n-text")
        call(a, "menuSheet"); dialog("$n-menu", 1100, 300)
        call(a, "addDialog"); dialog("$n-add", 1100, 300)
        call(a, "ornSheet"); dialog("$n-orn")
        call(a, "beautifySheet"); dialog("$n-beauty")
        // a name logo takes the place of the name and the description
        call(a, "badgeSheet"); val d = ShadowDialog.getLatestDialog(); lay(d.window!!.decorView, 720, 1540); settle(1800); shot(d.window!!.decorView, "$n-badges")
        (find(d.window!!.decorView, "ختم دائري")!!.parent as View).performClick(); settle(600)
        assertTrue(dv.design.elements.any { it is BadgeEl }); assertTrue(dv.design.elements.none { (it as? TextEl)?.name == "اسم البراند" || (it as? TextEl)?.name == "الوصف" })
        call(a, "patternTool"); settle(500); assertTrue(dv.design.elements[0] is PatternEl); shot(root, "$n-pattern")
        call(a, "doUndo"); call(a, "previewDialog"); dialog("$n-preview", 1540, 5000)
        call(a, "doUndo"); assertTrue("undo brings the name back", dv.design.elements.any { (it as? TextEl)?.name == "اسم البراند" })
        // «جمّله» accepted keeps every word
        val words = dv.design.elements.filterIsInstance<TextEl>().map { it.text }.toSet()
        call(a, "beautifySheet"); val bd = ShadowDialog.getLatestDialog(); settle(1200); find(bd.window!!.decorView, "اعتمد")!!.performClick(); settle(300)
        assertEquals(words, dv.design.elements.filterIsInstance<TextEl>().map { it.text }.toSet())
        assertEquals(Theme.dark, n == "dark")
    }
    @Test fun light() = screens("light")
    @Test fun dark() { Prefs.look = 2; screens("dark") }

    @Test fun beautify() {
        val b = Bitmap.createBitmap(6 * 330, 2 * 400, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(0xFFBBBBBB.toInt())
        val rnd = java.util.Random(4)
        for (k in 0..5) {
            val d = Templates.make(Templates.list[k], 20f, 25f, k == 5)
            d.pages.forEachIndexed { i, pg -> d.onPage(i) {
                if (k == 2) pg.add(QrEl().apply { sizeMm = 30f; cx = 50f; cy = 220f }); if (k == 2) pg.add(QrEl().apply { sizeMm = 20f; cx = 140f; cy = 222f })
                if (k == 3) pg.add(0, OrnEl.make(2, d)); if (k == 4) pg.add(BadgeEl().apply { cx = 60f; cy = 30f })
                pg.filter { !it.isBackdrop(d.widthMm) }.forEach { it.scaleBy(0.5f + rnd.nextFloat() * 0.9f); it.cx += rnd.nextFloat() * 60 - 30; it.cy += rnd.nextFloat() * 20 - 10; it.invalidate() } } }
            Layout.fitBackdrops(d)
            val t0 = AutoDesign.thumbnail(d, 380); c.drawBitmap(t0, k * 330f + 5, 5f, null)
            Beautify.run(d)
            val t1 = AutoDesign.thumbnail(d, 380); c.drawBitmap(t1, k * 330f + 5, 405f, null)
            for (i in d.pages.indices) d.onPage(i) {
                val area = Layout.freeArea(d); area.inset(-0.6f, -0.6f)
                val v = d.elements.filter { !it.hidden && !it.isBackdrop(d.widthMm) }
                for (e in v) assertTrue("design $k: ${e.label()} outside: ${e.pageBounds()} in $area", area.contains(e.pageBounds()))
                for (x in v) for (y in v) if (x !== y) { val p = RectF(x.pageBounds()); assertFalse("design $k: ${x.label()} over ${y.label()}", p.intersect(y.pageBounds()) && p.height() > 0.5f) }
            }
        }
        save(b, "beautify")
    }

    @Test fun guides() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val dv = DesignView(a); val d = Design().apply { widthMm = 200f; faceHMm = 250f }
        val fix = FrameEl().apply { filled = true; wMm = 60f; hMm = 20f; cx = 60f; cy = 60f }; val mov = FrameEl().apply { filled = true; wMm = 40f; hMm = 20f; cx = 120f; cy = 170f }
        d.elements.add(PatternEl().apply { cx = 100f; cy = 125f; wMm = 200f; hMm = 250f }); d.elements.add(fix); d.elements.add(mov); dv.design = d; lay(dv, 720, 900); dv.draw(Canvas(Bitmap.createBitmap(720, 900, Bitmap.Config.ARGB_8888)))
        val m = Matrix(field<Matrix>(dv, "view")); fun at(x: Float, y: Float) = floatArrayOf(x, y).also { m.mapPoints(it) }
        val t = SystemClock.uptimeMillis(); fun ev(k: Int, p: FloatArray, dt: Long) = MotionEvent.obtain(t, t + dt, k, p[0], p[1], 0).let { dv.onTouchEvent(it); it.recycle() }
        ev(0, at(120f, 170f), 0); assertSame(mov, dv.selected)
        ev(2, at(90f, 170f), 20); ev(2, at(51f, 140f), 40)           // left edge at 31, the other's at 30
        assertEquals("left edges meet", fix.pageBounds().left, mov.pageBounds().left, 0.05f); assertEquals(140f, mov.cy, 1f)
        val b = Bitmap.createBitmap(720, 900, Bitmap.Config.ARGB_8888); dv.draw(Canvas(b)); save(b, "guides")
        ev(2, at(101f, 124f), 60); assertEquals(100f, mov.cx, 0.05f); assertEquals(125f, mov.cy, 0.05f)
        ev(1, at(101f, 124f), 80); assertNull(field<Any?>(dv, "guideX"))
        ev(0, at(180f, 20f), 200); ev(1, at(180f, 20f), 220); assertNull("the pattern is not picked by touch", dv.selected)
    }

    @Test fun card() {
        val d = boutique(); val b = Bitmap.createBitmap(4 * 540, 675, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        for (s in 0..3) { val k = ClientCard.make(d.apply { bagColor = listOf(Color.WHITE, 0xFF1C1C1C.toInt(), 0xFFF8BBD0.toInt(), 0xFFC8A27A.toInt())[s]; if (s == 1) elements.forEach { it.color = 0xFFC9A227.toInt(); it.invalidate() } else elements.forEach { it.color = Color.BLACK; it.invalidate() } }, s, true, if (s == 3) "" else "مطبعة النور", if (s == 3) "" else "07700000000"); assertEquals(1080, k.width); assertEquals(1350, k.height); c.drawBitmap(k, null, RectF(s * 540f, 0f, s * 540f + 540, 675f), Paint(2)) }
        save(b, "card")
    }

    @Test fun video() {
        val v = TurnVideo(boutique(), 2, true, "مطبعة النور"); val f = Bitmap.createBitmap(TurnVideo.W, TurnVideo.H, Bitmap.Config.ARGB_8888)
        val b = Bitmap.createBitmap(5 * 360, 640, Bitmap.Config.ARGB_8888); val c = Canvas(b); val t = System.nanoTime()
        for (i in 0..4) { v.frame(f, i * 25); c.drawBitmap(f, null, RectF(i * 360f, 0f, i * 360f + 360, 640f), Paint(2)) }
        println("frame ${(System.nanoTime() - t) / 5_000_000} ms"); save(b, "video")
        // colours survive the trip to the encoder's planes, packed (NV12) or apart
        val w = 32; val h = 16; val cols = intArrayOf(Color.WHITE, Color.BLACK, 0xFFC0392B.toInt(), 0xFF2E86C1.toInt())
        val px = IntArray(w * h) { cols[(it % w) / 8] }
        for (packed in listOf(true, false)) {
            val y = ByteBuffer.allocate(40 * h); val uv = ByteBuffer.allocate(40 * h); val v2 = ByteBuffer.allocate(40 * h)
            val vb = if (packed) (uv.duplicate().also { it.position(1) } as ByteBuffer).slice() else v2; val s = if (packed) 2 else 1
            TurnVideo.toYuv(px, w, h, y, 40, 1, uv, 40, s, vb, 40, s)
            for (k in 0..3) {
                val x = k * 8 + 4; val yy = ((y.get(5 * 40 + x).toInt() and 255) - 16) * 1.1644f; val u = (uv.get(2 * 40 + x / 2 * s).toInt() and 255) - 128; val vv = (vb.get(2 * 40 + x / 2 * s).toInt() and 255) - 128
                assertEquals("r$k", Color.red(cols[k]).toFloat(), yy + 1.7927f * vv, 6f); assertEquals("g$k", Color.green(cols[k]).toFloat(), yy - 0.2132f * u - 0.5329f * vv, 6f); assertEquals("b$k", Color.blue(cols[k]).toFloat(), yy + 2.1124f * u, 6f)
            }
        }
    }
}
