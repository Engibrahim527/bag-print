package com.ibrahim.bagprint

import android.graphics.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The bag in three dimensions: pictures to look at, and checks that turning it works. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ar-w360dp-h770dp-xhdpi")
class BagTest {
    private val out = File(System.getenv("SHOTS") ?: "build/shots").apply { mkdirs() }
    private fun save(b: Bitmap, n: String) = File(out, "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    @Before fun init() { App.ctx = org.robolectric.RuntimeEnvironment.getApplication() }
    private fun design(bag: Int = 0, color: Int = Color.WHITE) = Templates.make(Templates.list[5], 25f, 30f, false).apply {
        elements.removeAll { it is LogoEl || (it is TextEl && (it.name == "اسم البراند" || it.name == "الوصف")) }
        elements.add(0, BadgeEl().apply { text = "بوتيك الأناقة"; sub = "أزياء نسائية ورجالية"; art = "dress"; wMm = 150f; cy = 0f }); Layout.autoArrange(this); bagType = bag; bagColor = color
    }

    @Test fun scenes() {
        val b = Bitmap.createBitmap(5 * 480, 600 * 2, Bitmap.Config.ARGB_8888); val c = Canvas(b); val one = Bitmap.createBitmap(480, 600, Bitmap.Config.ARGB_8888)
        for (s in 0..4) { val bag = Bag3D(design(), s); for ((j, y) in listOf(-0.35f, 0.75f).withIndex()) { val t = System.nanoTime(); bag.picture(one, y, 0.1f, 2); println("scene $s ${(System.nanoTime() - t) / 1000000} ms"); c.drawBitmap(one, s * 480f, j * 600f, null) } }
        save(b, "scenes")
    }
    @Test fun types() {
        val b = Bitmap.createBitmap(4 * 480, 600 * 2, Bitmap.Config.ARGB_8888); val c = Canvas(b); val one = Bitmap.createBitmap(480, 600, Bitmap.Config.ARGB_8888)
        for (t in 0..3) { val d = design(t, listOf(0xFFF8BBD0, 0xFF1C1C1C, 0xFFC8A27A, 0xFF26A69A)[t].toInt()); if (t == 1) d.elements.forEach { it.color = 0xFFC9A227.toInt(); it.invalidate() }
            Bag3D(d, t % 2).picture(one, -0.4f, 0.1f, 2); c.drawBitmap(one, t * 480f, 0f, null); Bag3D(d, 4).picture(one, 0.4f, 0.08f, 2); c.drawBitmap(one, t * 480f, 600f, null) }
        save(b, "types")
    }
    @Test fun turning() {
        val bag = Bag3D(design(), 0, false); val l = Bitmap.createBitmap(300, 380, Bitmap.Config.ARGB_8888); val box = RectF(0.05f, 0.05f, 0.95f, 0.95f)
        fun dark(yaw: Float): Int { bag.draw(l, yaw, 0f, box, 1); val px = IntArray(300 * 380); l.getPixels(px, 0, 300, 0, 0, 300, 380); assertTrue(px.count { it ushr 24 > 0 } > 8000); return px.count { it ushr 24 > 128 && Color.green(it) < 60 } }
        val f = dark(0f); val back = dark(Math.PI.toFloat()); assertTrue("print on the front $f", f > 1500); assertTrue("plain back $back", back < f / 20)
    }
}
