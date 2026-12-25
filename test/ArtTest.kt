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

/** Ornaments, drawings, name logos and lettering: contact sheets to look at, and checks that they stay valid. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ar-w360dp-h770dp-xhdpi")
class ArtTest {
    private val out = File(System.getenv("SHOTS") ?: "build/shots").apply { mkdirs() }
    private fun save(b: Bitmap, n: String) = File(out, "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    @Before fun init() { App.ctx = org.robolectric.RuntimeEnvironment.getApplication() }

    private fun sheet(els: List<Element>, cols: Int, cell: Int, n: String) {
        val rows = (els.size + cols - 1) / cols
        val b = Bitmap.createBitmap(cols * cell, rows * cell, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(Color.WHITE)
        els.forEachIndexed { i, e ->
            e.cx = 0f; e.cy = 0f
            val g = e.geo().bounds; assertTrue("$n $i empty", g.width() > 0.5f && g.height() > 0.5f && !g.width().isNaN())
            val data = PathToSvg.convert((e.geo().ops[0] as Op.Fill).path); assertFalse("$n $i NaN", data.contains("NaN"))
            val r = Element.fromJson(e.toJson()); assertEquals("$n $i reload", g.width(), r.geo().bounds.width(), 0.5f)
            val s = cell * 0.88f / maxOf(g.width(), g.height())
            c.save(); c.translate((i % cols + 0.5f) * cell, (i / cols + 0.5f) * cell); c.scale(s, s); c.translate(-g.centerX(), -g.centerY()); Renderer.drawElement(c, e, true); c.restore()
        }
        save(b, n)
    }

    @Test fun ornaments() = sheet(OrnEl.kinds.indices.map { OrnEl.make(it, Design().apply { widthMm = 200f; faceHMm = 250f }) }, 5, 380, "orn")
    @Test fun badges() = sheet(BadgeEl.styles.indices.map { k -> BadgeEl().apply { style = k; text = "بوتيك الأناقة"; sub = "أزياء نسائية ورجالية"; art = "dress"; fontId = listOf("lalezar", "elmessiri")[k % 2] } }, 5, 380, "badge")
    @Test fun arts() = sheet(ArtEl.styles.indices.map { k -> ArtEl().apply { style = k; arts = mutableListOf("cake") } } + ArtEl.styles.indices.map { k -> ArtEl().apply { style = k; filled = k % 2 == 0; arts = mutableListOf("spray-bottle", "flower-lotus", "drop") } } + ArtLib.all.map { a -> ArtEl().apply { arts = mutableListOf(a.id) } }, 12, 150, "art")
    @Test fun letters() {
        val l = TextArt.warps.indices.map { k -> TextEl().apply { text = "مطعم الذوق"; fontId = "lalezar"; warp = k; sizeMm = 20f } }
        val k = listOf(0, 1, 3, 6).map { n -> TextEl().apply { text = "أفران الخير"; fontId = "lalezar"; kashida = n; sizeMm = 20f } }
        val i = listOf(false, true).map { on -> TextEl().apply { text = "قصر\nالزهور والعطور"; fontId = "jomhuria"; interlock = on; sizeMm = 20f } }
        sheet(l + k + i, 5, 380, "letters")
        assertTrue(k[2].geo().bounds.width() > k[0].geo().bounds.width() * 1.03f)
        assertTrue(i[1].geo().bounds.height() < i[0].geo().bounds.height())
        assertEquals("محل", TextArt.kashida("محل", 0)); assertFalse(TextArt.kashida("بلا", 2).contains("لـ"))
    }
    @Test fun pattern() {
        val d = Templates.make(Templates.list[5], 20f, 25f, false)
        d.elements.removeAll { it is LogoEl }; d.elements.add(0, PatternEl().apply { source = 1; tileMm = 13f }); d.elements.add(1, OrnEl.make(1, d)); Layout.autoArrange(d); Layout.fitBackdrops(d)
        save(Exporter.thumbnail(d, 900), "pattern")
        val p = d.elements[0] as PatternEl; assertTrue(PathToSvg.convert((p.geo().ops[0] as Op.Fill).path).length > 5000)
        assertTrue(Exporter.buildSvg(d, ExportOptions(), 0).length > 10000)
        d.elements.add(BadgeEl().apply { style = 1; wMm = 60f; cx = 100f; cy = 205f })
        File(out, "art.pdf").outputStream().use { Exporter.writePdf(d, ExportOptions(a4 = false), it) }; File(out, "art.svg").writeText(Exporter.buildSvg(d, ExportOptions(), 0))
        Layout.splitFaces(d); assertEquals(2, d.pages.count { pg -> pg.any { it is PatternEl } }); Layout.mergeFaces(d); assertEquals(1, d.pages[0].count { it is PatternEl })
    }
}
