package com.ibrahim.bagprint

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.random.Random

/** Draws a preview picture of the design printed on a shopping bag, like a print shop's proof. */
object Mockup {
    val bagTypes = listOf("علاكة بيدين (تيشيرت)", "كيس بفتحة يد", "كيس بمقبض", "كيس مسطح بدون يد")

    /** The bag itself always stands upright: the short side is its width. */
    fun bagW(d: Design) = minOf(d.faceW, d.faceH)
    fun bagH(d: Design) = maxOf(d.faceW, d.faceH)

    /** Height of the handle part above the printable body, in mm. */
    fun handleH(d: Design) = when (d.bagType) { 0 -> bagW(d) * 0.36f; 2 -> bagW(d) * 0.34f; else -> 0f }

    /** Outline of the bag in mm, body from (0,0) to (W,H); handles go above y=0. */
    fun bagPath(d: Design): Path {
        val W = bagW(d); val H = bagH(d)
        val p = Path()
        when (d.bagType) {
            0 -> {
                val hh = handleH(d)
                val hw = W * 0.22f
                val r = W * 0.07f
                p.moveTo(0f, -hh)
                p.cubicTo(hw * 0.3f, -hh - W * 0.012f, hw * 0.7f, -hh + W * 0.01f, hw, -hh)
                p.lineTo(hw, -r)
                p.cubicTo(hw, -r * 0.45f, hw + r * 0.45f, 0f, hw + r, 0f)
                p.lineTo(W - hw - r, 0f)
                p.cubicTo(W - hw - r * 0.45f, 0f, W - hw, -r * 0.45f, W - hw, -r)
                p.lineTo(W - hw, -hh)
                p.cubicTo(W - hw * 0.7f, -hh + W * 0.01f, W - hw * 0.3f, -hh - W * 0.012f, W, -hh)
                p.lineTo(W, H); p.lineTo(0f, H); p.close()
            }
            1 -> {
                Shapes.rect(p, 0f, -W * 0.02f, W, H)
                val hw = W * 0.13f; val hy = H * 0.045f; val hh2 = H * 0.022f
                Shapes.roundRectRev(p, W / 2 - hw, hy - hh2, W / 2 + hw, hy + hh2, hh2)
            }
            else -> Shapes.rect(p, 0f, 0f, W, H)
        }
        p.fillType = Path.FillType.WINDING
        return p
    }

    /** Draws the print on the bag face. Canvas in bag millimetres. */
    fun drawFace(c: Canvas, d: Design) {
        val BW = bagW(d); val BH = bagH(d)
        if (d.pages.size > 1) {
            // two pages: page 1 is the top part of the face, page 2 the bottom part
            c.translate((BW - d.widthMm) / 2f, (BH - d.faceHMm) / 2f)
            for (pi in 0..1) {
                c.save()
                c.translate(0f, if (pi == 0) 0f else d.pageH(0))
                Renderer.drawPage(c, d.pages[pi], true)
                c.restore()
            }
        } else if (d.widthMm > d.heightMm) {
            // a landscape print sits across the upright bag, below the handle cut
            val top0 = if (d.bagType == 1) BH * 0.09f else BH * 0.04f
            val ds = minOf(BW * 0.94f / d.widthMm, (BH - top0) * 0.94f / d.heightMm)
            c.translate((BW - d.widthMm * ds) / 2f, top0 + (BH - top0 - d.heightMm * ds) / 2f)
            c.scale(ds, ds)
        }
        if (d.pages.size == 1) Renderer.drawPage(c, d.pages[0], true)
    }

    fun render(d: Design, face: Int, size: Int = 1400): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val S = size.toFloat()
        drawBackground(c, S)

        // fit the bag
        val hh = handleH(d)
        val top = if (d.mockHeader) S * 0.17f else S * 0.06f
        val bottom = S * 0.95f
        val BW = bagW(d); val BH = bagH(d)
        val totalH = BH + hh
        val scale = minOf((S * 0.78f) / BW, (bottom - top) / totalH)
        val bw = BW * scale
        val ox = (S - bw) / 2f
        val oy = top + (bottom - top - totalH * scale) / 2f + hh * scale

        val path = bagPath(d)
        val m = android.graphics.Matrix(); m.setScale(scale, scale); m.postTranslate(ox, oy)
        val screen = Path(); path.transform(m, screen)

        // shadow
        val sh = Paint(Paint.ANTI_ALIAS_FLAG)
        sh.color = 0x99000000.toInt()
        sh.maskFilter = BlurMaskFilter(S * 0.018f, BlurMaskFilter.Blur.NORMAL)
        c.save(); c.translate(S * 0.012f, S * 0.016f); c.drawPath(screen, sh); c.restore()

        // loop handle behind the bag
        if (d.bagType == 2) {
            val hp = Paint(Paint.ANTI_ALIAS_FLAG)
            hp.style = Paint.Style.STROKE; hp.strokeWidth = BW * 0.035f * scale; hp.strokeCap = Paint.Cap.ROUND
            hp.color = darker(d.bagColor, 0.82f)
            val hpath = Path()
            hpath.moveTo(ox + bw * 0.3f, oy + bw * 0.02f)
            hpath.cubicTo(ox + bw * 0.3f, oy - hh * scale * 1.25f, ox + bw * 0.7f, oy - hh * scale * 1.25f, ox + bw * 0.7f, oy + bw * 0.02f)
            c.drawPath(hpath, hp)
        }

        // bag body
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fill.color = d.bagColor
        c.drawPath(screen, fill)

        // the print, clipped to the bag
        c.save()
        c.clipPath(screen)
        c.translate(ox, oy)
        c.scale(scale, scale)
        drawFace(c, d)
        c.restore()

        // soft light and shade so it looks like plastic
        c.save(); c.clipPath(screen)
        val shade = Paint(Paint.ANTI_ALIAS_FLAG)
        shade.shader = LinearGradient(ox, 0f, ox + bw, 0f,
            intArrayOf(0x40000000, 0x00000000, 0x14FFFFFF, 0x00000000, 0x48000000),
            floatArrayOf(0f, 0.18f, 0.45f, 0.75f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, S, S, shade)
        val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
        gloss.shader = LinearGradient(0f, oy - hh * scale, 0f, oy + BH * scale,
            intArrayOf(0x22FFFFFF, 0x00FFFFFF, 0x1A000000), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, S, S, gloss)
        c.restore()

        if (d.mockHeader) drawHeader(c, S, d)
        return bmp
    }

    private fun darker(c: Int, f: Float) = Color.rgb((Color.red(c) * f).toInt(), (Color.green(c) * f).toInt(), (Color.blue(c) * f).toInt())

    private fun drawBackground(c: Canvas, S: Float) {
        c.drawColor(0xFF2E2E2E.toInt())
        val rnd = Random(7)
        val floorY = S * 0.87f
        val bh = S * 0.075f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        var y = 0f; var row = 0
        while (y < floorY) {
            var x = if (row % 2 == 0) -bh * 1.1f else 0f
            while (x < S) {
                val w = bh * (1.8f + rnd.nextFloat() * 0.9f)
                val g = 70 + rnd.nextInt(55)
                p.color = Color.rgb(g, g, g)
                c.drawRoundRect(RectF(x + bh * 0.06f, y + bh * 0.06f, x + w - bh * 0.06f, y + bh - bh * 0.06f), bh * 0.25f, bh * 0.25f, p)
                // a little texture
                p.color = Color.argb(40, 0, 0, 0)
                repeat(6) {
                    val sx = x + rnd.nextFloat() * w; val sy = y + rnd.nextFloat() * bh
                    c.drawCircle(sx, sy, bh * (0.05f + rnd.nextFloat() * 0.12f), p)
                }
                x += w
            }
            y += bh; row++
        }
        // darken the wall towards the edges
        val vig = Paint()
        vig.shader = android.graphics.RadialGradient(S / 2, S * 0.45f, S * 0.75f, intArrayOf(0x00000000, 0xAA000000.toInt()), floatArrayOf(0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, S, floorY, vig)
        // wooden floor
        val fl = Paint()
        fl.shader = LinearGradient(0f, floorY, 0f, S, 0xFF5A3A24.toInt(), 0xFF2B1A10.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, floorY, S, S, fl)
        val ln = Paint(Paint.ANTI_ALIAS_FLAG); ln.color = 0x55000000; ln.strokeWidth = S * 0.003f
        var lx = rnd.nextFloat() * S * 0.1f
        while (lx < S) { c.drawLine(lx, floorY, lx - S * 0.03f, S, ln); lx += S * (0.08f + rnd.nextFloat() * 0.06f) }
        c.drawLine(0f, floorY, S, floorY, ln)
    }

    private fun drawHeader(c: Canvas, S: Float, d: Design) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.typeface = Fonts.typeface(Fonts.get("tajawal_black"))
        p.textAlign = Paint.Align.RIGHT
        val x = S * 0.95f
        if (d.mockLine1.isNotBlank()) {
            p.textSize = S * 0.032f
            p.color = Color.WHITE
            c.drawText("\u200F" + d.mockLine1, x, S * 0.06f, p)
        }
        if (d.mockLine2.isNotBlank()) {
            p.textSize = S * 0.04f
            p.style = Paint.Style.STROKE; p.strokeWidth = S * 0.006f; p.color = Color.WHITE; p.strokeJoin = Paint.Join.ROUND
            c.drawText("\u200F" + d.mockLine2, x, S * 0.115f, p)
            p.style = Paint.Style.FILL; p.color = 0xFFE53935.toInt()
            c.drawText("\u200F" + d.mockLine2, x, S * 0.115f, p)
        }
    }
}
