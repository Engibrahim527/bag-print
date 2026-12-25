package com.ibrahim.bagprint

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Runs the real screen without a phone and saves pictures of it in $SHOTS. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ar-w360dp-h770dp-xhdpi")
class ScreensTest {
    private val out = File(System.getenv("SHOTS") ?: "build/shots").apply { mkdirs() }
    private fun save(b: Bitmap, n: String) = File(out, "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    private fun shot(v: View, n: String) { val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); save(b, n) }
    private fun <T> field(o: Any, n: String): T { val f = o.javaClass.getDeclaredField(n); f.isAccessible = true; @Suppress("UNCHECKED_CAST") return f.get(o) as T }

    private fun logo(): String {
        val b = Bitmap.createBitmap(600, 330, Bitmap.Config.ARGB_8888); val c = Canvas(b); val p = Paint(1).apply { color = Color.BLACK }
        c.drawCircle(300f, 150f, 100f, p); c.drawOval(120f, 60f, 480f, 110f, p); c.drawRect(20f, 180f, 110f, 320f, p); c.drawPath(Path().apply { moveTo(480f, 320f); lineTo(580f, 320f); lineTo(530f, 170f); close() }, p)
        File(Images.dir(), "t.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return "t.png"
    }
    private fun info() = AutoDesign.Info().apply { name = "مجمع قصر السعادة"; desc = "البسة نسائية - حقائب - احذية"; phones = "07800000000"; address = "الناصرية حي الفداء قرب مسجد صاحب الزمان"; wCm = 20f; hCm = 25f; twoPages = true; logoImage = logo()
        val t = Tracer.trace(Images.load(logoImage)!!, 50, 1, 3, false)!!; logoTraced = t.data; logoTw = t.w; logoTh = t.h }

    @Test fun sheets() {
        App.ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val d = AutoDesign.printShop(info(), 0)
        assertEquals(2, d.pages.size)
        assertTrue(d.pages[0].any { it is LogoEl }); assertTrue(d.pages[1].any { (it as? TextEl)?.name == "الوصف" })
        for (i in 0..1) for (e in d.pages[i]) { val b = e.pageBounds(); assertTrue("${e.label()} outside sheet part $i: $b", b.left >= d.marginMm * 0.5f && b.right <= d.widthMm - d.marginMm * 0.5f && b.top >= d.marginMm * 0.5f && b.bottom <= d.pageH(i) - d.marginMm * 0.5f) }
        save(Exporter.sheets(d, 1000), "sheets"); save(Mockup.render(d, 0, 1000), "bag")
        for (s in 1..3) save(AutoDesign.thumbnail(AutoDesign.generate(info(), s), 420), "gallery$s")
        File(out, "sheets.pdf").outputStream().use { Exporter.writePdf(d, ExportOptions(a4 = false), it) }
        Storage.saveCurrent(d)

        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val dv: DesignView = field(a, "dv"); val root = a.window.decorView
        shot(root, "screen1")
        // dragging down the screen on the turned sheet moves the element down the screen, by the same distance
        val e = dv.design.pages[0].first { it is LogoEl }
        val m = android.graphics.Matrix(field<android.graphics.Matrix>(dv, "view"))
        fun at() = floatArrayOf(e.cx, e.cy).also { m.mapPoints(it) }
        val p0 = at(); val t = SystemClock.uptimeMillis()
        fun ev(k: Int, x: Float, y: Float, dt: Long) = MotionEvent.obtain(t, t + dt, k, x, y, 0).let { dv.onTouchEvent(it); it.recycle() }
        ev(0, p0[0], p0[1], 0); assertSame(e, dv.selected)
        ev(2, p0[0] + 5f, p0[1] + 30f, 30); ev(2, p0[0] + 10f, p0[1] + 70f, 60); ev(1, p0[0] + 10f, p0[1] + 70f, 90)
        val p1 = at()
        assertEquals(70f, p1[1] - p0[1], 1f)
        assertTrue(Math.abs(p1[0] - p0[0] - 10f) < 25f)   // may snap to the centre line
        dv.selected = null
        // a design left as version 3.1 made it: one button lays it out like the print shop's
        val old = Design.fromJson(d.toJson()); val ds = old.pages[1].first { (it as? TextEl)?.name == "الوصف" }; old.pages[1].remove(ds); old.pages[0].add(ds)
        Layout.likePrintShop(old); assertTrue(old.pages[1].any { (it as? TextEl)?.name == "الوصف" }); assertTrue(old.pages[0].none { (it as? TextEl)?.name == "الوصف" })
        dv.design.page = 1; dv.design.page = 1
        val r = MainActivity::class.java.getDeclaredMethod("refreshAll"); r.isAccessible = true; r.invoke(a)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        root.measure(View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY)); root.layout(0, 0, root.width, root.height)
        shot(root, "screen2")
        // one page is untouched
        val one = Templates.make(Templates.list[0], 20f, 25f, false); assertEquals(1, one.pages.size); save(Exporter.thumbnail(one, 600), "one")
    }

    @Test fun update() {
        val apk = ByteArray(300_000) { (it % 251).toByte() }
        val sha = java.security.MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
        var hash = sha
        val srv = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        fun serve(p: String, b: () -> ByteArray) { srv.createContext(p) { x -> val d = b(); x.sendResponseHeaders(200, d.size.toLong()); x.responseBody.use { it.write(d) } } }
        serve("/version.json") { "{\"code\":27,\"name\":\"3.4\",\"apk\":\"a.apk\",\"sha256\":\"$hash\"}".toByteArray() }
        serve("/a.apk") { apk }
        srv.start()
        try {
            Updater.bases = listOf("http://127.0.0.1:${srv.address.port}/missing/", "http://127.0.0.1:${srv.address.port}/")   // the first has nothing
            assertNull(Updater.check(27)); assertNull(Updater.check(28))
            val r = Updater.check(26)!!; assertEquals("3.4", r.name)
            val f = File.createTempFile("upd", ".apk"); var last = 0
            Updater.download(r, f) { last = it }; assertArrayEquals(apk, f.readBytes()); assertEquals(100, last)
            hash = "00" + sha.drop(2)
            try { Updater.download(Updater.check(26)!!, f) {}; fail("a damaged file was accepted") } catch (e: java.io.IOException) { }
            assertFalse(f.exists())
        } finally { srv.stop(0) }
    }
}
