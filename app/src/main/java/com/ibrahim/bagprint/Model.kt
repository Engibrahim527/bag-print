package com.ibrahim.bagprint

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Drawing operations of one element, in the element's own millimetre space (centred on 0,0). */
sealed class Op {
    class Fill(val path: Path, val color: Int) : Op()
    class Img(val bmp: Bitmap, val rect: RectF) : Op()
    class Placeholder(val rect: RectF, val label: String) : Op()
}

class Geo(val ops: List<Op>, val bounds: RectF)

abstract class Element(var id: String = newId()) {
    var cx = 100f
    var cy = 100f
    var rot = 0f
    var color = Color.BLACK
    var hidden = false
    /** Cut out of everything drawn before it, so the bag shows through (white text on a filled band). */
    var knockout = false

    @Transient private var geoCache: Geo? = null

    abstract val type: String
    abstract fun label(): String
    protected abstract fun build(): Geo
    abstract fun scaleBy(f: Float)
    protected abstract fun writeExtra(o: JSONObject)
    protected abstract fun readExtra(o: JSONObject)

    fun geo(): Geo = geoCache ?: build().also { geoCache = it }
    fun invalidate() { geoCache = null }

    fun matrix(): Matrix = Matrix().apply { setRotate(rot); postTranslate(cx, cy) }

    /** Bounding box on the page (millimetres), taking rotation into account. */
    fun pageBounds(): RectF {
        val r = RectF(geo().bounds)
        matrix().mapRect(r)
        return r
    }

    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("type", type); o.put("id", id); o.put("cx", cx.toDouble()); o.put("cy", cy.toDouble())
        o.put("rot", rot.toDouble()); o.put("color", color); o.put("hidden", hidden)
        if (knockout) o.put("ko", true)
        writeExtra(o)
        return o
    }

    fun copy(): Element {
        val e = fromJson(toJson())
        e.id = newId()
        return e
    }

    companion object {
        fun newId() = UUID.randomUUID().toString().substring(0, 8)

        fun fromJson(o: JSONObject): Element {
            val e: Element = when (o.optString("type")) {
                "text" -> TextEl()
                "logo" -> LogoEl()
                "line" -> LineEl()
                "frame" -> FrameEl()
                "qr" -> QrEl()
                "orn" -> OrnEl()
                "art" -> ArtEl()
                "pat" -> PatternEl()
                "badge" -> BadgeEl()
                else -> TextEl()
            }
            e.id = o.optString("id", newId())
            e.cx = o.optDouble("cx", 100.0).toFloat(); e.cy = o.optDouble("cy", 100.0).toFloat()
            e.rot = o.optDouble("rot", 0.0).toFloat(); e.color = o.optInt("color", Color.BLACK)
            e.hidden = o.optBoolean("hidden", false)
            e.knockout = o.optBoolean("ko", false)
            e.readExtra(o)
            return e
        }
    }
}

class TextEl : Element() {
    var text = "نص"
    var fontId = "tajawal_bold"
    var weight = 700
    var sizeMm = 8f
    var align = 1            // 0 right, 1 centre, 2 left
    var lineSpacing = 1.15f
    var letterSpacing = 0f   // em
    var boldMm = 0f          // extra outline thickness
    var icons = mutableListOf<String>()
    var iconSide = 0         // 0 right of text, 1 left of text
    var iconScale = 1f
    var iconGapScale = 0.18f   // space between icons, as a part of the icon size
    var iconFirstOnly = false // icons only beside the first line (e.g. the location pin of a two-line address)
    var name = ""
    var decoration = 0
    var warp = 0             // see TextArt.warps
    var warpAmount = 0.35f
    var kashida = 0          // joints lengthened when drawn; the text itself stays as typed
    var interlock = false    // words and lines set into each other

    override val type = "text"
    override fun label() = name.ifBlank { text.lineSequence().firstOrNull()?.take(14)?.ifBlank { "نص" } ?: "نص" }

    override fun scaleBy(f: Float) { sizeMm = (sizeMm * f).coerceIn(0.5f, 400f); boldMm *= f; invalidate() }

    override fun build(): Geo {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        Fonts.apply(paint, fontId, weight)
        paint.textSize = sizeMm
        if (letterSpacing != 0f) paint.letterSpacing = letterSpacing
        val fm = paint.fontMetrics
        val lines = TextArt.kashida(text, kashida).split('\n')
        val lineH = (fm.descent - fm.ascent) * lineSpacing
        val iconList = icons.mapNotNull { IconLib.byId(it) }
        val iconSize = sizeMm * 0.82f * iconScale
        val iconGap = iconSize * iconGapScale
        val iconsW = if (iconList.isEmpty()) 0f else iconList.size * iconSize + (iconList.size - 1) * iconGap
        val gap = if (iconList.isEmpty()) 0f else sizeMm * 0.3f

        class LineGeo(val path: Path, val adv: Float, val ink: RectF)
        val lg = lines.map { raw ->
            val s = if (raw.any { it in '\u0600'..'\u06FF' || it in '\u0750'..'\u077F' || it in '\uFB50'..'\uFEFF' }) "\u200F" + raw else raw
            val p = Path()
            if (s.isNotEmpty()) paint.getTextPath(s, 0, s.length, 0f, 0f, p)
            val adv = if (s.isNotEmpty()) paint.measureText(s) else 0f
            val ink = RectF(); p.computeBounds(ink, true)
            LineGeo(p, adv, ink)
        }
        val widths = lg.map { it.adv + (if (iconList.isEmpty()) 0f else gap + iconsW) }
        val blockW = widths.maxOrNull() ?: 0f
        val blockH = lineH * (lines.size - 1) + (fm.descent - fm.ascent)
        val left0 = -blockW / 2f
        val firstBaseline = -blockH / 2f - fm.ascent

        val all = Path()
        val m = Matrix()
        lg.forEachIndexed { i, l ->
            val w = widths[i]
            val x0 = left0 + when (align) { 0 -> blockW - w; 1 -> (blockW - w) / 2f; else -> 0f }
            val y = firstBaseline + i * lineH
            val textX: Float
            val iconX: Float
            if (iconSide == 0) { textX = x0; iconX = x0 + l.adv + gap } else { iconX = x0; textX = x0 + iconsW + gap }
            m.setTranslate(textX, y)
            all.addPath(l.path, m)
            if (iconList.isNotEmpty() && (l.adv > 0f || lines.size == 1) && (!iconFirstOnly || i == 0)) {
                val midY = if (l.ink.height() > 0) y + (l.ink.top + l.ink.bottom) / 2f else y + (fm.ascent + fm.descent) / 2f * 0.6f
                iconList.forEachIndexed { k, ic ->
                    val im = Matrix()
                    val s = iconSize / 24f
                    im.setScale(s, s)
                    im.postTranslate(iconX + k * (iconSize + iconGap), midY - iconSize / 2f)
                    ic.shape.toPath(im, all)
                }
            }
        }
        if (interlock && iconList.isEmpty() && text.isNotBlank()) {
            val tight = TextArt.interlock(paint, lines, sizeMm * 0.07f); val tb = TextArt.bounds(tight)
            all.reset(); all.addPath(tight, -tb.centerX(), -tb.centerY())
        }
        var outPath = all
        if (boldMm > 0.001f) {
            val sp = Paint(Paint.ANTI_ALIAS_FLAG)
            sp.style = Paint.Style.FILL_AND_STROKE
            sp.strokeWidth = boldMm * 2f
            sp.strokeJoin = Paint.Join.ROUND
            sp.strokeCap = Paint.Cap.ROUND
            val dst = Path()
            sp.getFillPath(all, dst)
            outPath = dst
        }
        outPath.fillType = Path.FillType.WINDING
        if (warp > 0) outPath = TextArt.warp(outPath, warp, warpAmount)
        if (decoration > 0) {
            val ink = RectF(); outPath.computeBounds(ink, true)
            if (!ink.isEmpty) outPath = Deco.decorateText(decoration, outPath, ink, sizeMm)
            // keep the fill rule the cut produced; forcing one here breaks the knocked-out letters
        }
        val b = RectF(); outPath.computeBounds(b, true)
        if (b.isEmpty) b.set(-sizeMm, -sizeMm / 2, sizeMm, sizeMm / 2)
        return Geo(listOf(Op.Fill(outPath, color)), b)
    }

    override fun writeExtra(o: JSONObject) {
        o.put("text", text); o.put("font", fontId); o.put("weight", weight); o.put("size", sizeMm.toDouble())
        o.put("align", align); o.put("ls", lineSpacing.toDouble()); o.put("lsp", letterSpacing.toDouble())
        o.put("bold", boldMm.toDouble()); o.put("icons", JSONArray(icons)); o.put("iconSide", iconSide); o.put("iconFirst", iconFirstOnly)
        o.put("iconScale", iconScale.toDouble()); o.put("name", name); o.put("deco", decoration)
        if (iconGapScale != 0.18f) o.put("igap", iconGapScale.toDouble())
        if (warp > 0) { o.put("warp", warp); o.put("warpk", warpAmount.toDouble()) }
        if (kashida > 0) o.put("kash", kashida)
        if (interlock) o.put("lock", true)
    }

    override fun readExtra(o: JSONObject) {
        text = o.optString("text", text); fontId = o.optString("font", fontId); weight = o.optInt("weight", weight)
        sizeMm = o.optDouble("size", 8.0).toFloat(); align = o.optInt("align", 1)
        lineSpacing = o.optDouble("ls", 1.15).toFloat(); letterSpacing = o.optDouble("lsp", 0.0).toFloat()
        boldMm = o.optDouble("bold", 0.0).toFloat()
        icons = mutableListOf<String>().apply { val a = o.optJSONArray("icons"); if (a != null) for (i in 0 until a.length()) add(a.getString(i)) }
        iconSide = o.optInt("iconSide", 0); iconScale = o.optDouble("iconScale", 1.0).toFloat(); name = o.optString("name", ""); decoration = o.optInt("deco", 0)
        iconFirstOnly = o.optBoolean("iconFirst", icons == listOf("location"))
        iconGapScale = o.optDouble("igap", 0.18).toFloat()
        warp = o.optInt("warp", 0); warpAmount = o.optDouble("warpk", 0.35).toFloat(); kashida = o.optInt("kash", 0); interlock = o.optBoolean("lock", false)
    }
}

class LogoEl : Element() {
    var widthMm = 80f
    var image = ""          // file name of the trimmed source image
    var vector = true       // trace to a black vector shape
    var threshold = 50      // 1..99
    var smooth = 1          // 0..3 blur passes before tracing
    var despeckle = 3       // remove dots smaller than this (pixels^2 * 4)
    var invert = false
    var traced: String = "" // traced vector data (VShape)
    var tracedW = 0f
    var tracedH = 0f
    var frame = 0
    var framePad = 0.08f
    var frameThickRel = 0.035f
    var frameText = ""
    var frameFont = "lalezar"

    override val type = "logo"
    override fun label() = "اللوكو"

    @Transient private var shapeCache: VShape? = null
    @Transient private var shapeKey: String? = null

    fun shape(): VShape? {
        if (traced.isEmpty()) return null
        if (shapeKey !== traced) { shapeCache = VShape.parse(traced); shapeKey = traced }
        return shapeCache
    }

    override fun scaleBy(f: Float) { widthMm = (widthMm * f).coerceIn(2f, 2000f); invalidate() }

    override fun build(): Geo {
        val g = buildLogo()
        if (frame == 0) return g
        val w = g.bounds.width(); val h = g.bounds.height()
        val t = (widthMm * frameThickRel).coerceAtLeast(0.2f)
        val fr = Deco.logoFrame(frame, w, h, framePad, t, frameText, frameFont) ?: return g
        val ops = ArrayList<Op>()
        val band = fr.band
        val outer = fr.bandOuter ?: band
        for (op in g.ops) {
            if (op is Op.Fill && outer != null) ops.add(Op.Fill(Deco.cut(op.path, outer), op.color))
            else ops.add(op)
        }
        ops.add(Op.Fill(fr.frame, color))
        if (band != null) ops.add(Op.Fill(band, color))
        val b = RectF(fr.bounds); b.union(g.bounds)
        return Geo(ops, b)
    }

    private fun buildLogo(): Geo {
        if (image.isNotEmpty()) {
            val sh = shape()
            if (vector && sh != null) {
                val b = sh.bounds()
                if (b.width() > 0f && b.height() > 0f) {
                    val s = widthMm / b.width()
                    val m = Matrix()
                    m.setTranslate(-b.centerX(), -b.centerY())
                    m.postScale(s, s)
                    val p = sh.toPath(m)
                    p.fillType = Path.FillType.EVEN_ODD
                    val h = b.height() * s
                    return Geo(listOf(Op.Fill(p, color)), RectF(-widthMm / 2, -h / 2, widthMm / 2, h / 2))
                }
            }
            val bmp = Images.load(image)
            if (bmp != null) {
                val h = widthMm * bmp.height / bmp.width.toFloat()
                val r = RectF(-widthMm / 2, -h / 2, widthMm / 2, h / 2)
                return Geo(listOf(Op.Img(bmp, r)), RectF(r))
            }
        }
        val h = widthMm * 0.6f
        val r = RectF(-widthMm / 2, -h / 2, widthMm / 2, h / 2)
        return Geo(listOf(Op.Placeholder(r, "اضغط لاختيار صورة اللوكو")), RectF(r))
    }

    override fun writeExtra(o: JSONObject) {
        o.put("w", widthMm.toDouble()); o.put("image", image); o.put("vector", vector); o.put("th", threshold)
        o.put("smooth", smooth); o.put("desp", despeckle); o.put("invert", invert); o.put("traced", traced)
        o.put("tw", tracedW.toDouble()); o.put("thh", tracedH.toDouble())
        o.put("frame", frame); o.put("fpad", framePad.toDouble()); o.put("fth", frameThickRel.toDouble()); o.put("ftext", frameText); o.put("ffont", frameFont)
    }

    override fun readExtra(o: JSONObject) {
        widthMm = o.optDouble("w", 80.0).toFloat(); image = o.optString("image", ""); vector = o.optBoolean("vector", true)
        threshold = o.optInt("th", 50); smooth = o.optInt("smooth", 1); despeckle = o.optInt("desp", 3)
        invert = o.optBoolean("invert", false); traced = o.optString("traced", "")
        tracedW = o.optDouble("tw", 0.0).toFloat(); tracedH = o.optDouble("thh", 0.0).toFloat()
        frame = o.optInt("frame", 0); framePad = o.optDouble("fpad", 0.08).toFloat(); frameThickRel = o.optDouble("fth", 0.035).toFloat()
        frameText = o.optString("ftext", ""); frameFont = o.optString("ffont", "lalezar")
    }
}

class LineEl : Element() {
    var lengthMm = 120f
    var thickMm = 0.8f
    var style = 0

    override val type = "line"
    override fun label() = "خط فاصل"

    companion object {
        val styles = listOf("خط عادي", "أطراف دائرية", "خط مزدوج", "متقطع", "منقط", "مدبّب الأطراف", "بزخرفة في الوسط", "بنقاط في الأطراف")
    }

    override fun scaleBy(f: Float) { lengthMm = (lengthMm * f).coerceIn(1f, 3000f); invalidate() }

    override fun build(): Geo {
        val p = Path()
        val L = lengthMm; val t = thickMm.coerceAtLeast(0.05f); val hl = L / 2; val ht = t / 2
        when (style) {
            1 -> Shapes.roundRect(p, -hl, -ht, hl, ht, ht)
            2 -> { Shapes.rect(p, -hl, -1.5f * t, hl, -0.5f * t); Shapes.rect(p, -hl, 0.5f * t, hl, 1.5f * t) }
            3 -> {
                val dash = t * 4f; val gap = t * 2.5f
                val n = ((L + gap) / (dash + gap)).toInt().coerceAtLeast(1)
                val used = n * dash + (n - 1) * gap
                var x = -used / 2
                repeat(n) { Shapes.rect(p, x, -ht, x + dash, ht); x += dash + gap }
            }
            4 -> {
                val d = t * 1.6f; val step = d * 2f
                val n = ((L - d) / step).toInt().coerceAtLeast(0) + 1
                val used = (n - 1) * step
                for (i in 0 until n) Shapes.ellipse(p, -used / 2 + i * step, 0f, d / 2, d / 2)
            }
            5 -> Shapes.poly(p, -hl, 0f, -hl + L * 0.1f, -ht, hl - L * 0.1f, -ht, hl, 0f, hl - L * 0.1f, ht, -hl + L * 0.1f, ht)
            6 -> {
                val dm = t * 3.5f; val g = t * 2f
                Shapes.rect(p, -hl, -ht, -dm - g, ht)
                Shapes.rect(p, dm + g, -ht, hl, ht)
                Shapes.poly(p, -dm, 0f, 0f, -dm, dm, 0f, 0f, dm)
            }
            7 -> {
                val r = t * 1.6f
                Shapes.rect(p, -hl + r * 2.4f, -ht, hl - r * 2.4f, ht)
                Shapes.ellipse(p, -hl + r, 0f, r, r)
                Shapes.ellipse(p, hl - r, 0f, r, r)
            }
            else -> Shapes.rect(p, -hl, -ht, hl, ht)
        }
        p.fillType = Path.FillType.WINDING
        val b = RectF(); p.computeBounds(b, true)
        return Geo(listOf(Op.Fill(p, color)), b)
    }

    override fun writeExtra(o: JSONObject) { o.put("len", lengthMm.toDouble()); o.put("thick", thickMm.toDouble()); o.put("style", style) }
    override fun readExtra(o: JSONObject) { lengthMm = o.optDouble("len", 120.0).toFloat(); thickMm = o.optDouble("thick", 0.8).toFloat(); style = o.optInt("style", 0) }
}

class FrameEl : Element() {
    var wMm = 150f
    var hMm = 100f
    var thickMm = 1f
    var shapeType = 0
    var radiusMm = 8f
    var filled = false

    override val type = "frame"
    override fun label() = if (filled) "شريط ممتلئ" else "إطار"

    companion object {
        val shapes = listOf("مستطيل", "مستطيل بزوايا دائرية", "دائرة / بيضوي", "إطار مزدوج", "دائرة مزدوجة", "موجة (حافة علوية منحنية)", "موجة مع خط فوقها", "خطوط عمودية", "قوس (باب)", "بطاقة بزوايا مقصوصة", "إطار ملكي بزخرفة الزوايا", "وسم معلّق بثقب", "درع", "ختم بحافة متموجة", "شمس (دائرة وأشعة)", "قرص ساعة", "مثلث", "تاج", "مسطرة", "ورقة", "خط متموج متقطع",
            "وصل بحافة مسننة", "شاشة موبايل", "فنجان", "مظلة دكان", "قطع مائل", "زجاجة عطر", "مشط", "برطمان", "تذكرة",
            "سداسي", "كفة ميزان", "دبوس موقع", "فيونكة", "معيّن", "شوكة", "سكين")
        /** Height of the wave at the top of shapes 5 and 6; content inside sits below this. */
        fun waveDepth(w: Float, h: Float) = minOf(h * 0.32f, w * 0.09f)
    }

    override fun scaleBy(f: Float) { wMm = (wMm * f).coerceIn(2f, 3000f); hMm = (hMm * f).coerceIn(2f, 3000f); invalidate() }

    override fun build(): Geo {
        val p = Path()
        val hw = wMm / 2; val hh = hMm / 2; val t = thickMm.coerceAtLeast(0.05f)
        if (shapeType == 5 || shapeType == 6) {
            val a = waveDepth(wMm, hMm)
            val extra = if (shapeType == 6) t * 3.2f else 0f   // room for the thin wave above
            fun curve(path: Path, dy: Float, back: Boolean) {
                val y0 = -hh + extra + a * 0.95f + dy; val y1 = -hh + extra + a * 0.08f + dy
                val c1y = -hh + extra - a * 0.35f + dy; val c2y = -hh + extra + a * 1.25f + dy
                if (!back) { path.cubicTo(-hw * 0.25f, c1y, hw * 0.25f, c2y, hw, y1) } else { path.cubicTo(hw * 0.25f, c2y, -hw * 0.25f, c1y, -hw, y0) }
            }
            val y0 = -hh + extra + a * 0.95f
            if (filled) {
                p.moveTo(-hw, y0); curve(p, 0f, false); p.lineTo(hw, hh); p.lineTo(-hw, hh); p.close()
            } else {
                // outline only: a thick line along the wave
                p.moveTo(-hw, y0); curve(p, 0f, false); p.lineTo(hw, -hh + extra + a * 0.08f + t); curve(p, t, true); p.close()
            }
            if (shapeType == 6) {
                val d = -t * 2.2f
                p.moveTo(-hw, y0 + d - t); curve(p, d - t, false); p.lineTo(hw, -hh + extra + a * 0.08f + d); curve(p, d, true); p.close()
            }
            p.fillType = Path.FillType.WINDING
            val b = RectF(); p.computeBounds(b, true)
            return Geo(listOf(Op.Fill(p, color)), RectF(-hw, minOf(b.top, -hh), hw, hh))
        }
        if (shapeType == 10) {
            // a thin double frame whose inner line breaks at each corner for a diamond ornament
            val tt = t
            val c = (minOf(wMm, hMm) * 0.11f).coerceAtLeast(tt * 10f)
            val g = tt * 4f
            fun rectP(l: Float, tp: Float, r: Float, b: Float) = Path().apply { addRect(l, tp, r, b, Path.Direction.CW) }
            fun diff(a: Path, b: Path) = Path(a).also { if (!it.op(b, Path.Op.DIFFERENCE)) it.set(a) }
            var out = diff(rectP(-hw, -hh, hw, hh), rectP(-hw + tt, -hh + tt, hw - tt, hh - tt))
            var inner = diff(rectP(-hw + g, -hh + g, hw - g, hh - g), rectP(-hw + g + tt, -hh + g + tt, hw - g - tt, hh - g - tt))
            val cx0 = hw - g - c / 2f; val cy0 = hh - g - c / 2f
            for (sx in listOf(-1f, 1f)) for (sy in listOf(-1f, 1f)) {
                val x = sx * cx0; val y = sy * cy0
                inner = diff(inner, rectP(x - c / 2f - tt, y - c / 2f - tt, x + c / 2f + tt, y + c / 2f + tt))
                val r1 = c * 0.46f; val r2 = r1 - tt * 1.3f; val r3 = c * 0.16f
                val dia = Path().apply { moveTo(x, y - r1); lineTo(x + r1, y); lineTo(x, y + r1); lineTo(x - r1, y); close() }
                val hole = Path().apply { moveTo(x, y - r2); lineTo(x + r2, y); lineTo(x, y + r2); lineTo(x - r2, y); close() }
                val dot = Path().apply { moveTo(x, y - r3); lineTo(x + r3, y); lineTo(x, y + r3); lineTo(x - r3, y); close() }
                out = Deco.union(out, Deco.union(diff(dia, hole), dot))
            }
            out = Deco.union(out, inner)
            return Geo(listOf(Op.Fill(out, color)), RectF(-hw, -hh, hw, hh))
        }
        if (shapeType == 11) {
            // a hanging tag: a rounded card with a small hole near the top
            val rad = minOf(wMm, hMm) * 0.08f
            val hr = minOf(wMm, hMm) * 0.045f
            val hy = -hh + hr * 2.6f
            Shapes.roundRect(p, -hw, -hh, hw, hh, rad)
            if (!filled) Shapes.roundRect(p, -hw + t, -hh + t, hw - t, hh - t, (rad - t).coerceAtLeast(0f))
            if (!filled) Shapes.ellipse(p, 0f, hy, hr + t, hr + t)
            Shapes.ellipse(p, 0f, hy, hr, hr)
            p.fillType = Path.FillType.EVEN_ODD
            return Geo(listOf(Op.Fill(p, color)), RectF(-hw, -hh, hw, hh))
        }
        if (shapeType == 12) {
            // a shield: straight top, straight sides, curving to a point at the bottom
            fun shield(inset: Float) {
                val l = -hw + inset; val r = hw - inset; val tp = -hh + inset; val bt = hh - inset * 1.7f
                val hgt = bt - tp; val mid = (l + r) / 2f; val w0 = r - l
                p.moveTo(l, tp); p.lineTo(r, tp); p.lineTo(r, tp + hgt * 0.48f)
                p.cubicTo(r, tp + hgt * 0.8f, mid + w0 * 0.22f, bt - hgt * 0.06f, mid, bt)
                p.cubicTo(mid - w0 * 0.22f, bt - hgt * 0.06f, l, tp + hgt * 0.8f, l, tp + hgt * 0.48f)
                p.close()
            }
            shield(0f)
            if (!filled) { shield(t); shield(t * 2.2f); shield(t * 2.8f) }
            p.fillType = Path.FillType.EVEN_ODD
            return Geo(listOf(Op.Fill(p, color)), RectF(-hw, -hh, hw, hh))
        }
        if (shapeType == 13) {
            // a round badge with a scalloped edge (like a bakery seal)
            val n = 26
            fun scallop(rx: Float, ry: Float) {
                val steps = n * 10
                for (i in 0..steps) {
                    val a = (i.toDouble() / steps) * 2 * Math.PI
                    val k = 1f - 0.055f * (1f - kotlin.math.abs(kotlin.math.cos(a * n / 2)).toFloat())
                    val x = (rx * k * kotlin.math.cos(a)).toFloat(); val y = (ry * k * kotlin.math.sin(a)).toFloat()
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
            }
            scallop(hw, hh)
            if (!filled) {
                scallop(hw - t, hh - t)
                Shapes.ellipse(p, 0f, 0f, hw * 0.86f, hh * 0.86f)
                Shapes.ellipse(p, 0f, 0f, hw * 0.86f - t * 0.6f, hh * 0.86f - t * 0.6f)
            }
            p.fillType = Path.FillType.EVEN_ODD
            return Geo(listOf(Op.Fill(p, color)), RectF(-hw, -hh, hw, hh))
        }
        if (shapeType in 21..36) {
            fun diff(a: Path, b: Path) = Path(a).also { if (!it.op(b, Path.Op.DIFFERENCE)) it.set(a) }
            fun uni(a: Path, b: Path) = Deco.union(a, b)
            fun rectP(l: Float, tp: Float, r: Float, b: Float) = Path().apply { addRect(l, tp, r, b, Path.Direction.CW) }
            fun rrP(l: Float, tp: Float, r: Float, b: Float, rad: Float) = Path().apply { Shapes.roundRect(this, l, tp, r, b, rad.coerceAtMost(minOf(r - l, b - tp) / 2f).coerceAtLeast(0f)) }
            fun ovP(cx0: Float, cy0: Float, rx: Float, ry: Float) = Path().apply { Shapes.ellipse(this, cx0, cy0, rx.coerceAtLeast(0.01f), ry.coerceAtLeast(0.01f)) }
            fun polyP(vararg xy: Float) = Path().apply { moveTo(xy[0], xy[1]); var i = 2; while (i < xy.size) { lineTo(xy[i], xy[i + 1]); i += 2 }; close() }
            val ops = ArrayList<Path>()
            when (shapeType) {
                21 -> {
                    // a till receipt: a card whose bottom edge is cut in teeth
                    val n = 16; val tooth = wMm / n; val dep = tooth * 0.55f
                    fun rec(i: Float): Path {
                        val p0 = Path(); p0.moveTo(-hw + i, -hh + i); p0.lineTo(hw - i, -hh + i); p0.lineTo(hw - i, hh - dep - i)
                        for (k in n - 1 downTo 0) { val x0 = -hw + k * tooth; p0.lineTo((x0 + tooth / 2f).coerceIn(-hw + i, hw - i), hh - i * 1.6f); p0.lineTo((x0).coerceAtLeast(-hw + i), hh - dep - i) }
                        p0.close(); return p0
                    }
                    ops.add(if (filled) rec(0f) else diff(rec(0f), rec(t)))
                }
                22 -> {
                    // a phone screen: a rounded body with a small pill at the top
                    val rad = minOf(wMm, hMm) * 0.12f
                    ops.add(if (filled) rrP(-hw, -hh, hw, hh, rad) else diff(rrP(-hw, -hh, hw, hh, rad), rrP(-hw + t, -hh + t, hw - t, hh - t, rad - t)))
                    val pw = wMm * 0.22f; val ph = (t * 1.6f).coerceAtLeast(hMm * 0.012f)
                    ops.add(rrP(-pw / 2f, -hh + t + ph * 1.6f, pw / 2f, -hh + t + ph * 2.6f + ph, ph))
                }
                23 -> {
                    // a cup: a solid tapered body with a ring handle on the right
                    val bw = wMm * 0.8f; val l = -hw
                    ops.add(polyP(l, -hh, l + bw, -hh, l + bw * 0.89f, hh, l + bw * 0.11f, hh))
                    val hx = l + bw * 0.94f; val rx = wMm * 0.2f; val ry = hMm * 0.26f; val ht = maxOf(t * 2f, wMm * 0.04f)
                    ops.add(diff(ovP(hx, -hh * 0.15f, rx, ry), ovP(hx, -hh * 0.15f, rx - ht, ry - ht)))
                }
                24 -> {
                    // a shop awning: stripes ending in half circles, every other one solid
                    val n = 9; val sw = wMm / n; val r = sw / 2f
                    ops.add(rectP(-hw, -hh, hw, -hh + t * 2.5f))
                    for (k in 0 until n) {
                        val x0 = -hw + k * sw; val cxs = x0 + r
                        val body = uni(rectP(x0, -hh, x0 + sw, hh - r), ovP(cxs, hh - r, r, r))
                        if (k % 2 == 0) ops.add(body)
                        else ops.add(diff(body, uni(rectP(x0 + t, -hh, x0 + sw - t, hh - r), ovP(cxs, hh - r, r - t, r - t))))
                    }
                }
                25 -> {
                    // a diagonal cut: solid above a line from high on the right to low on the left
                    ops.add(polyP(-hw, -hh, hw, -hh, hw, -hh + hMm * 0.58f, -hw, hh))
                }
                26 -> {
                    // a perfume bottle: a solid cap, a neck and a rounded body
                    val capW = wMm * 0.42f; val capH = hMm * 0.15f
                    val neckW = wMm * 0.26f; val neckB = -hh + hMm * 0.25f
                    ops.add(rrP(-capW / 2f, -hh, capW / 2f, -hh + capH, capH * 0.18f))
                    ops.add(rectP(-neckW / 2f, -hh + capH, -neckW / 2f + t, neckB + t))
                    ops.add(rectP(neckW / 2f - t, -hh + capH, neckW / 2f, neckB + t))
                    val rad = wMm * 0.14f
                    val body = diff(rrP(-hw, neckB, hw, hh, rad), rrP(-hw + t, neckB + t, hw - t, hh - t, rad - t))
                    ops.add(diff(body, rectP(-neckW / 2f + t, neckB - 1f, neckW / 2f - t, neckB + t + 0.01f)))
                }
                27 -> {
                    // a comb: a solid rounded back with thin teeth hanging from it
                    val backH = hMm * 0.55f
                    ops.add(rrP(-hw, -hh, hw, -hh + backH, backH / 2f))
                    val n = 30; val span = wMm * 0.86f; val step = span / n; val tw = maxOf(step * 0.34f, t)
                    for (k in 0 until n) { val x = -span / 2f + step * (k + 0.5f); ops.add(rectP(x - tw / 2f, -hh + backH * 0.8f, x + tw / 2f, hh)) }
                }
                28 -> {
                    // a jar: a solid lid over a rounded body
                    val lidH = hMm * 0.11f; val gapH = hMm * 0.025f
                    ops.add(rrP(-hw * 0.84f, -hh, hw * 0.84f, -hh + lidH, lidH * 0.25f))
                    val top = -hh + lidH + gapH; val rad = wMm * 0.12f
                    ops.add(if (filled) rrP(-hw, top, hw, hh, rad) else diff(rrP(-hw, top, hw, hh, rad), rrP(-hw + t, top + t, hw - t, hh - t, rad - t)))
                }
                29 -> {
                    // a ticket with a dashed tear line and two bites; the stub is on the left (or at the bottom when tall)
                    val tall = hMm > wMm
                    val stub = radiusMm.coerceIn(minOf(wMm, hMm) * 0.1f, (if (tall) hMm else wMm) * 0.6f)
                    val br = minOf(wMm, hMm) * 0.05f
                    val outer = rectP(-hw, -hh, hw, hh); val inner = rectP(-hw + t, -hh + t, hw - t, hh - t)
                    var ring = diff(outer, inner)
                    val bites = if (tall) { val y = hh - stub; uni(ovP(-hw, y, br + t, br + t), ovP(hw, y, br + t, br + t)) } else { val x = -hw + stub; uni(ovP(x, -hh, br + t, br + t), ovP(x, hh, br + t, br + t)) }
                    val holes = if (tall) { val y = hh - stub; uni(ovP(-hw, y, br, br), ovP(hw, y, br, br)) } else { val x = -hw + stub; uni(ovP(x, -hh, br, br), ovP(x, hh, br, br)) }
                    ring = uni(diff(ring, bites), diff(bites, holes))
                    ring = diff(ring, holes)
                    // clip to the card
                    val clip = Path(ring); clip.op(outer, Path.Op.INTERSECT)
                    ops.add(clip)
                    val dash = br * 0.7f
                    if (tall) { val y = hh - stub; var x = -hw + br * 1.6f; while (x + dash < hw - br * 1.6f) { ops.add(rectP(x, y - t / 2f, x + dash, y + t / 2f)); x += dash * 2f } }
                    else { val x = -hw + stub; var y = -hh + br * 1.6f; while (y + dash < hh - br * 1.6f) { ops.add(rectP(x - t / 2f, y, x + t / 2f, y + dash)); y += dash * 2f } }
                }
                30 -> {
                    // a hexagon standing on a point
                    fun hex(k: Float): Path { val pts = FloatArray(12); for (i in 0 until 6) { val a = Math.toRadians(90.0 + 60.0 * i); pts[i * 2] = (hw * k * kotlin.math.cos(a)).toFloat(); pts[i * 2 + 1] = (hh * k * kotlin.math.sin(a)).toFloat() }; return polyP(*pts) }
                    ops.add(if (filled) hex(1f) else diff(hex(1f), hex(1f - t * 1.15f / minOf(hw, hh))))
                }
                31 -> {
                    // a scale pan: a bowl at the bottom, hung by two cords from a bar at the top
                    val bowlH = hMm * 0.22f
                    ops.add(Path().apply { moveTo(-hw, hh - bowlH); lineTo(hw, hh - bowlH); arcTo(RectF(-hw, hh - 2 * bowlH, hw, hh), 0f, 180f, false); close() })
                    ops.add(rectP(-hw, -hh, -hw + t, hh - bowlH)); ops.add(rectP(hw - t, -hh, hw, hh - bowlH)); ops.add(rectP(-hw, -hh, hw, -hh + t))
                }
                32 -> {
                    // a map pin with a round hole in its head
                    val r = hw; val cy0 = -hh + r
                    val head = ovP(0f, cy0, r, r)
                    val tail = polyP(-r * 0.62f, cy0 + r * 0.78f, r * 0.62f, cy0 + r * 0.78f, 0f, hh)
                    ops.add(diff(uni(head, tail), ovP(0f, cy0, r * 0.78f, r * 0.78f)))
                }
                33 -> {
                    // a gift bow: two loops, a knot and two tails
                    val lw = hw * 0.46f; val lh = hh * 0.42f; val ly = -hh * 0.28f; val th = maxOf(t * 2f, wMm * 0.05f)
                    for (sx in listOf(-1f, 1f)) {
                        val cxl = sx * (hw - lw)
                        ops.add(diff(ovP(cxl, ly, lw, lh), ovP(cxl, ly, lw - th, lh - th)))
                        ops.add(polyP(sx * hw * 0.1f, ly + hh * 0.15f, sx * hw * 0.5f, hh, sx * hw * 0.32f, hh, sx * hw * 0.02f, ly + hh * 0.2f))
                    }
                    ops.add(rrP(-hw * 0.16f, ly - hh * 0.2f, hw * 0.16f, ly + hh * 0.22f, hw * 0.06f))
                }
                34 -> ops.add(polyP(0f, -hh, hw, 0f, 0f, hh, -hw, 0f))
                35 -> {
                    // a fork
                    val tw = wMm * 0.14f; val tl = hMm * 0.2f
                    for (k in 0 until 4) { val x = -hw + k * (wMm - tw) / 3f; ops.add(rrP(x, -hh, x + tw, -hh + tl + tw, tw / 2f)) }
                    ops.add(rrP(-hw, -hh + tl, hw, -hh + tl + hMm * 0.08f, wMm * 0.25f))
                    ops.add(rrP(-wMm * 0.16f, -hh + tl + hMm * 0.06f, wMm * 0.16f, hh, wMm * 0.16f))
                }
                36 -> {
                    // a knife
                    ops.add(Path().apply { moveTo(-hw * 0.5f, -hh); cubicTo(hw * 1.1f, -hh + hMm * 0.05f, hw, -hh + hMm * 0.35f, hw * 0.4f, -hh + hMm * 0.45f); lineTo(-hw * 0.5f, -hh + hMm * 0.45f); close() })
                    ops.add(rrP(-hw * 0.5f, -hh + hMm * 0.44f, hw * 0.5f, hh, wMm * 0.3f))
                }
            }
            val out = ArrayList<Op>()
            for (pp in ops) out.add(Op.Fill(pp, color))
            return Geo(out, RectF(-hw, -hh, hw, hh))
        }
        if (shapeType in 14..20) {
            val R = minOf(hw, hh)
            fun bar(x0: Float, y0: Float, x1: Float, y1: Float, w: Float) {
                val dx = x1 - x0; val dy = y1 - y0; val l = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(0.001f)
                val nx = -dy / l * w / 2f; val ny = dx / l * w / 2f
                p.moveTo(x0 + nx, y0 + ny); p.lineTo(x1 + nx, y1 + ny); p.lineTo(x1 - nx, y1 - ny); p.lineTo(x0 - nx, y0 - ny); p.close()
            }
            when (shapeType) {
                14 -> {
                    // a ring with short rays around it
                    val r0 = R * 0.72f
                    Shapes.ellipse(p, 0f, 0f, r0, r0)
                    if (!filled) Shapes.ellipse(p, 0f, 0f, r0 - t, r0 - t)
                    p.fillType = Path.FillType.EVEN_ODD
                    val rays = Path()
                    for (i in 0 until 16) {
                        val a = i * Math.PI / 8; val c = kotlin.math.cos(a).toFloat(); val sn = kotlin.math.sin(a).toFloat()
                        val r1 = r0 * 1.1f; val r2 = if (i % 2 == 0) R * 0.98f else R * 0.9f
                        val dx = c; val dy = sn; val w = t * 1.7f
                        val nx = -dy * w / 2f; val ny = dx * w / 2f
                        rays.moveTo(c * r1 + nx, sn * r1 + ny); rays.lineTo(c * r2 + nx, sn * r2 + ny); rays.lineTo(c * r2 - nx, sn * r2 - ny); rays.lineTo(c * r1 - nx, sn * r1 - ny); rays.close()
                    }
                    return Geo(listOf(Op.Fill(p, color), Op.Fill(rays, color)), RectF(-hw, -hh, hw, hh))
                }
                15 -> {
                    // a clock dial: a ring with twelve ticks inside, longer at the quarters
                    Shapes.ellipse(p, 0f, 0f, R, R)
                    Shapes.ellipse(p, 0f, 0f, R - t, R - t)
                    p.fillType = Path.FillType.EVEN_ODD
                    val ticks = Path()
                    for (i in 0 until 12) {
                        val a = i * Math.PI / 6; val c = kotlin.math.cos(a).toFloat(); val sn = kotlin.math.sin(a).toFloat()
                        val big = i % 3 == 0
                        val r1 = R - t * 2.2f; val r2 = r1 - R * (if (big) 0.13f else 0.07f)
                        val w = if (big) t * 1.6f else t
                        val nx = -sn * w / 2f; val ny = c * w / 2f
                        ticks.moveTo(c * r1 + nx, sn * r1 + ny); ticks.lineTo(c * r2 + nx, sn * r2 + ny); ticks.lineTo(c * r2 - nx, sn * r2 - ny); ticks.lineTo(c * r1 - nx, sn * r1 - ny); ticks.close()
                    }
                    return Geo(listOf(Op.Fill(p, color), Op.Fill(ticks, color)), RectF(-hw, -hh, hw, hh))
                }
                16 -> {
                    // a triangle pointing up
                    val side = kotlin.math.sqrt(hw * hw + 4 * hh * hh)
                    val r = (wMm * hMm / 2f) / ((wMm + 2 * side) / 2f)
                    val iy = hh - r
                    fun tri(k: Float) { p.moveTo(0f, iy + (-hh - iy) * k); p.lineTo(hw * k, iy + (hh - iy) * k); p.lineTo(-hw * k, iy + (hh - iy) * k); p.close() }
                    tri(1f)
                    if (!filled) tri(((r - t) / r).coerceAtLeast(0.05f))
                }
                17 -> {
                    // a simple crown
                    fun crown(kx: Float, ky: Float, oy: Float) {
                        fun pt(x: Float, y: Float) = Pair(x * kx, oy + (y - oy) * ky)
                        val pts = listOf(pt(-hw, hh), pt(-hw, -hh * 0.55f), pt(-hw * 0.5f, hh * 0.1f), pt(0f, -hh), pt(hw * 0.5f, hh * 0.1f), pt(hw, -hh * 0.55f), pt(hw, hh))
                        p.moveTo(pts[0].first, pts[0].second); pts.drop(1).forEach { p.lineTo(it.first, it.second) }; p.close()
                    }
                    crown(1f, 1f, 0f)
                    if (!filled) crown((hw - t * 2.2f) / hw, (hh - t * 1.8f) / hh, hh * 0.25f)
                }
                18 -> {
                    // a ruler: a line down the right edge with ticks to the left
                    Shapes.rect(p, hw - t, -hh, hw, hh)
                    val step = (wMm * 0.45f).coerceAtLeast(t * 3f)
                    val n = (hMm / step).toInt()
                    val off = (hMm - n * step) / 2f
                    for (i in 0..n) {
                        val y = -hh + off + i * step
                        val len = if (i % 5 == 0) wMm else wMm * 0.5f
                        Shapes.rect(p, hw - len, y - t / 2f, hw, y + t / 2f)
                    }
                    p.fillType = Path.FillType.WINDING
                }
                19 -> {
                    // a leaf (a lens of two arcs)
                    fun leaf(kx: Float, ky: Float) {
                        val x = hw * kx; val y = hh * ky * 4f / 3f
                        p.moveTo(-x, 0f); p.cubicTo(-x * 0.5f, -y, x * 0.5f, -y, x, 0f); p.cubicTo(x * 0.5f, y, -x * 0.5f, y, -x, 0f); p.close()
                    }
                    leaf(1f, 1f)
                    if (!filled) leaf((hw - t * 3f) / hw, (hh - t) / hh)
                }
                20 -> {
                    // a wavy line broken into four pieces
                    val amp = (hh - t / 2f).coerceAtLeast(0f)
                    val segs = 4; val gapW = wMm * 0.04f
                    val segW = (wMm - gapW * (segs - 1)) / segs
                    for (sgi in 0 until segs) {
                        val x0 = -hw + sgi * (segW + gapW)
                        val n = 30
                        val top = ArrayList<Pair<Float, Float>>(); val bot = ArrayList<Pair<Float, Float>>()
                        for (i in 0..n) {
                            val x = x0 + segW * i / n
                            val y = amp * kotlin.math.sin((x + hw) / wMm * 4 * Math.PI).toFloat()
                            top.add(Pair(x, y - t / 2f)); bot.add(Pair(x, y + t / 2f))
                        }
                        p.moveTo(top[0].first, top[0].second); top.drop(1).forEach { p.lineTo(it.first, it.second) }
                        bot.reversed().forEach { p.lineTo(it.first, it.second) }; p.close()
                    }
                    p.fillType = Path.FillType.WINDING
                }
            }
            if (shapeType in 16..19 && shapeType != 18) p.fillType = Path.FillType.EVEN_ODD
            return Geo(listOf(Op.Fill(p, color)), RectF(-hw, -hh, hw, hh))
        }
        if (shapeType == 7) {
            // vertical stripes, as wide as the thickness, with equal gaps
            val sw = t.coerceAtLeast(0.3f)
            val n = ((wMm + sw) / (2 * sw)).toInt().coerceAtLeast(1)
            val used = n * 2 * sw - sw
            var x = -used / 2f
            repeat(n) { Shapes.rect(p, x, -hh, x + sw, hh); x += 2 * sw }
            p.fillType = Path.FillType.WINDING
            return Geo(listOf(Op.Fill(p, color)), RectF(-hw, -hh, hw, hh))
        }
        if (shapeType == 8 || shapeType == 9) {
            fun outline(inset: Float, path: Path) {
                val l = -hw + inset; val r = hw - inset; val tp = -hh + inset; val bt = hh - inset
                if (shapeType == 8) {
                    val rad = (r - l) / 2f
                    path.moveTo(l, bt); path.lineTo(l, tp + rad)
                    path.arcTo(RectF(l, tp, r, tp + 2 * rad), 180f, 180f, false)
                    path.lineTo(r, bt); path.close()
                } else {
                    val c = (radiusMm - inset * 0.6f).coerceIn(0f, minOf(r - l, bt - tp) / 2f)
                    path.moveTo(l + c, tp); path.lineTo(r - c, tp); path.lineTo(r, tp + c); path.lineTo(r, bt - c)
                    path.lineTo(r - c, bt); path.lineTo(l + c, bt); path.lineTo(l, bt - c); path.lineTo(l, tp + c); path.close()
                }
            }
            outline(0f, p)
            if (!filled) outline(t, p)
            p.fillType = Path.FillType.EVEN_ODD
            return Geo(listOf(Op.Fill(p, color)), RectF(-hw, -hh, hw, hh))
        }
        if (filled) {
            when (shapeType) {
                2, 4 -> Shapes.ellipse(p, 0f, 0f, hw, hh)
                1, 3 -> Shapes.roundRect(p, -hw, -hh, hw, hh, radiusMm.coerceAtMost(minOf(hw, hh)))
                else -> Shapes.rect(p, -hw, -hh, hw, hh)
            }
            p.fillType = Path.FillType.WINDING
            return Geo(listOf(Op.Fill(p, color)), RectF(-hw, -hh, hw, hh))
        }
        fun ring(inset: Float) {
            when (shapeType) {
                2, 4 -> {
                    Shapes.ellipse(p, 0f, 0f, hw - inset, hh - inset)
                    Shapes.ellipse(p, 0f, 0f, (hw - inset - t).coerceAtLeast(0.01f), (hh - inset - t).coerceAtLeast(0.01f), true)
                }
                1 -> {
                    Shapes.roundRect(p, -hw + inset, -hh + inset, hw - inset, hh - inset, (radiusMm - inset).coerceAtLeast(0f))
                    Shapes.roundRect(p, -hw + inset + t, -hh + inset + t, hw - inset - t, hh - inset - t, (radiusMm - inset - t).coerceAtLeast(0f))
                }
                else -> {
                    Shapes.rect(p, -hw + inset, -hh + inset, hw - inset, hh - inset)
                    Shapes.rect(p, -hw + inset + t, -hh + inset + t, hw - inset - t, hh - inset - t)
                }
            }
        }
        ring(0f)
        if (shapeType == 3 || shapeType == 4) ring(t * 2.5f)
        p.fillType = Path.FillType.EVEN_ODD
        return Geo(listOf(Op.Fill(p, color)), RectF(-hw, -hh, hw, hh))
    }

    override fun writeExtra(o: JSONObject) { o.put("w", wMm.toDouble()); o.put("h", hMm.toDouble()); o.put("thick", thickMm.toDouble()); o.put("shape", shapeType); o.put("rad", radiusMm.toDouble()); o.put("fill", filled) }
    override fun readExtra(o: JSONObject) { wMm = o.optDouble("w", 150.0).toFloat(); hMm = o.optDouble("h", 100.0).toFloat(); thickMm = o.optDouble("thick", 1.0).toFloat(); shapeType = o.optInt("shape", 0); radiusMm = o.optDouble("rad", 8.0).toFloat(); filled = o.optBoolean("fill", false) }
}

class QrEl : Element() {
    var content = "https://instagram.com/"
    var sizeMm = 30f
    var caption = "انستا"
    var captionFont = "tajawal_bold"
    var captionSize = 4f
    var rounded = false
    var quiet = 1

    override val type = "qr"
    override fun label() = "QR " + caption.ifBlank { "رمز" }

    override fun scaleBy(f: Float) { sizeMm = (sizeMm * f).coerceIn(5f, 1000f); captionSize = (captionSize * f).coerceIn(0.5f, 200f); invalidate() }

    override fun build(): Geo {
        val p = Path()
        val qr = try { io.nayuki.qrcodegen.QrCode.encodeText(content.ifBlank { " " }, io.nayuki.qrcodegen.QrCode.Ecc.MEDIUM) } catch (e: Throwable) { null }
        val half = sizeMm / 2
        if (qr != null) {
            val n = qr.size + quiet * 2
            val m = sizeMm / n
            val off = -half + quiet * m
            if (rounded) {
                for (y in 0 until qr.size) for (x in 0 until qr.size) if (qr.getModule(x, y))
                    Shapes.roundRect(p, off + x * m, off + y * m, off + (x + 1) * m, off + (y + 1) * m, m * 0.42f)
            } else {
                val rows = Path()
                for (y in 0 until qr.size) {
                    var x = 0
                    while (x < qr.size) {
                        if (qr.getModule(x, y)) {
                            val s = x
                            while (x < qr.size && qr.getModule(x, y)) x++
                            Shapes.rect(rows, off + s * m, off + y * m, off + x * m, off + (y + 1) * m)
                        } else x++
                    }
                }
                // one path with non-zero filling, so touching modules print as one solid area
                p.addPath(rows)
            }
        }
        var bottom = half
        if (caption.isNotBlank()) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            Fonts.apply(paint, captionFont, 700)
            paint.textSize = captionSize
            val s = "\u200F" + caption
            val tp = Path()
            paint.getTextPath(s, 0, s.length, 0f, 0f, tp)
            val b = RectF(); tp.computeBounds(b, true)
            val m = Matrix()
            m.setTranslate(-b.centerX(), half + captionSize * 0.35f - b.top)
            p.addPath(tp, m)
            bottom = half + captionSize * 0.35f + b.height()
        }
        p.fillType = Path.FillType.WINDING
        return Geo(listOf(Op.Fill(p, color)), RectF(-half, -half, half, bottom))
    }

    override fun writeExtra(o: JSONObject) {
        o.put("content", content); o.put("size", sizeMm.toDouble()); o.put("caption", caption); o.put("cfont", captionFont)
        o.put("csize", captionSize.toDouble()); o.put("rounded", rounded); o.put("quiet", quiet)
    }
    override fun readExtra(o: JSONObject) {
        content = o.optString("content", content); sizeMm = o.optDouble("size", 30.0).toFloat(); caption = o.optString("caption", "")
        captionFont = o.optString("cfont", captionFont); captionSize = o.optDouble("csize", 4.0).toFloat(); rounded = o.optBoolean("rounded", false); quiet = o.optInt("quiet", 1)
    }
}

class Design {
    var id = Element.newId()
    var name = "تصميم جديد"
    var widthMm = 200f
    /** Height of the whole bag face. With two pages, page 1 takes [split] of it (the top) and page 2 the rest (the bottom). */
    var faceHMm = 250f
    var split = DEFAULT_SPLIT
    fun share(i: Int) = if (pages.size > 1) (if (i == 0) split else 1f - split) else 1f
    fun pageH(i: Int) = faceHMm * share(i)
    /** Height of the current page. */
    var heightMm: Float
        get() = pageH(page)
        set(v) { faceHMm = v / share(page) }
    /** Runs [block] with [i] as the current page. */
    inline fun <T> onPage(i: Int, block: () -> T): T { val c = page; page = i.coerceIn(0, pages.size - 1); try { return block() } finally { page = c } }
    var bagColor = Color.WHITE      // preview only
    var marginMm = 10f
    var bagType = 0                 // see Mockup.bagTypes
    var mockHeader = true
    var mockLine1 = "يرجى مراجعة المعلومات بشكل جيد"
    var mockLine2 = "المطبعة غير مسؤولة عن الأخطاء بعد الطباعة"
    var updated = System.currentTimeMillis()
    var autoInfo = ""               // the details typed for automatic design (JSON), to make more designs later
    var autoSeed = 0
    /** One list of elements per face of the bag (1 or 2 faces). */
    val pages = arrayListOf(ArrayList<Element>())
    var page = 0
    val elements: ArrayList<Element> get() = pages[page.coerceIn(0, pages.size - 1)]

    /** The bag face this design prints on. With two pages, each page is one half of the same face (top, then bottom). */
    val faceW: Float get() = widthMm
    val faceH: Float get() = faceHMm

    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("v", 3); o.put("id", id); o.put("name", name); o.put("w", widthMm.toDouble()); o.put("h", heightMm.toDouble())
        o.put("fh", faceHMm.toDouble()); o.put("split", split.toDouble())
        o.put("bag", bagColor); o.put("margin", marginMm.toDouble()); o.put("updated", updated); o.put("page", page)
        o.put("bagType", bagType); o.put("mockHeader", mockHeader); o.put("mock1", mockLine1); o.put("mock2", mockLine2)
        o.put("auto", autoInfo); o.put("autoSeed", autoSeed)
        o.put("pages", JSONArray().apply { pages.forEach { pg -> put(JSONArray().apply { pg.forEach { put(it.toJson()) } }) } })
        return o
    }

    companion object {
        /** Page 1 takes three quarters of the face by default; page 2 the last quarter. */
        const val DEFAULT_SPLIT = 0.75f
        fun fromJson(o: JSONObject): Design {
            val d = Design()
            d.id = o.optString("id", d.id); d.name = o.optString("name", d.name)
            d.widthMm = o.optDouble("w", 200.0).toFloat(); d.heightMm = o.optDouble("h", 250.0).toFloat()
            d.bagColor = o.optInt("bag", Color.WHITE); d.marginMm = o.optDouble("margin", 10.0).toFloat()
            d.updated = o.optLong("updated", d.updated)
            val pa = o.optJSONArray("pages")
            if (pa != null && pa.length() > 0) {
                d.pages.clear()
                for (k in 0 until pa.length()) {
                    val a = pa.getJSONArray(k)
                    d.pages.add(ArrayList<Element>().apply { for (i in 0 until a.length()) add(Element.fromJson(a.getJSONObject(i))) })
                }
            } else {
                val a = o.optJSONArray("elements")
                if (a != null) for (i in 0 until a.length()) d.elements.add(Element.fromJson(a.getJSONObject(i)))
            }
            d.page = 0
            val v = o.optInt("v", 1)
            if (v >= 3) { d.faceHMm = o.optDouble("fh", d.faceHMm.toDouble()).toFloat(); d.split = o.optDouble("split", DEFAULT_SPLIT.toDouble()).toFloat() }
            else if (v == 2 && d.pages.size > 1) { d.faceHMm = o.optDouble("h", 125.0).toFloat() * 2f; d.split = 0.5f }
            d.page = o.optInt("page", 0).coerceIn(0, d.pages.size - 1)
            d.bagType = o.optInt("bagType", 0); d.mockHeader = o.optBoolean("mockHeader", true)
            d.mockLine1 = o.optString("mock1", d.mockLine1); d.mockLine2 = o.optString("mock2", d.mockLine2)
            d.autoInfo = o.optString("auto", ""); d.autoSeed = o.optInt("autoSeed", 0)
            // before version 2, two pages were two faces laid across; now they are the two halves of one face
            if (v < 2 && d.pages.size > 1) {
                // each old page was a whole landscape face: now they are the two parts of one landscape face
                val ow = d.widthMm; val oh = o.optDouble("h", 200.0).toFloat()
                d.widthMm = ow; d.faceHMm = oh * 2f; d.split = 0.5f
                Layout.resizeFace(d, minOf(ow, oh), maxOf(ow, oh))
            }
            // the face is the bag itself, upright; each sheet turns its part on paper of the bag's size
            if (d.pages.size > 1 && d.widthMm > d.faceHMm) Layout.resizeFace(d, d.faceHMm, d.widthMm)
            return d
        }

        /** The default layout: logo, brand name, a line, then address and phone numbers. */
        fun starter(wMm: Float = 200f, hMm: Float = 250f): Design {
            val d = Design()
            d.widthMm = wMm; d.heightMm = hMm
            d.elements.add(LogoEl().apply { widthMm = wMm * 0.45f })
            d.elements.add(TextEl().apply { text = "اسم البراند"; fontId = "lalezar"; sizeMm = wMm * 0.11f; name = "اسم البراند" })
            d.elements.add(TextEl().apply { text = "للمواد الغذائية والمنزلية"; fontId = "tajawal_bold"; sizeMm = wMm * 0.04f; name = "الوصف" })
            d.elements.add(LineEl().apply { lengthMm = wMm * 0.7f; thickMm = (wMm * 0.004f).coerceAtLeast(0.5f); style = 5 })
            d.elements.add(TextEl().apply { text = "07700000000"; fontId = "tajawal_bold"; sizeMm = wMm * 0.045f; icons = mutableListOf("whatsapp", "viber"); name = "رقم الهاتف" })
            d.elements.add(TextEl().apply { text = "بغداد - شارع ... - قرب ..."; fontId = "tajawal_bold"; sizeMm = wMm * 0.038f; icons = mutableListOf("location"); name = "العنوان" })
            Layout.autoArrange(d)
            return d
        }
    }
}

object Layout {
    /** Stacks the elements from top to bottom (in their current vertical order), centred, fitting the page. */
    /** Logo and brand name stay on face 1; everything else moves to face 2 (like the print shop's files). */
    fun splitFaces(d: Design) {
        val first = d.pages[0]
        // the background pattern and the page frame go on both sheets
        val back = first.filter { it.isBackdrop(d.widthMm) }; first.removeAll(back.toSet())
        val order = first.sortedBy { it.pageBounds().top }
        val keep = order.filter { it is LogoEl || it is BadgeEl || (it is TextEl && it.name == "اسم البراند") }.ifEmpty { order.take((order.size + 1) / 2) }
        val second = ArrayList<Element>(order.filter { it !in keep })
        likePrintShop(first, second)
        first.removeAll(second.toSet())
        while (d.pages.size > 1) d.pages.removeAt(d.pages.size - 1)
        d.pages.add(second)
        first.addAll(0, back); second.addAll(0, back.map { it.copy() })
        fitBackdrops(d)
    }

    /** Sheet 1: the shop name on top, the logo or picture under it. Sheet 2: the description in a rounded frame above the contacts. */
    fun likePrintShop(first: List<Element>, second: List<Element>) {
        val nm = first.firstOrNull { it is TextEl && it.name == "اسم البراند" }; val lg = first.firstOrNull { it is LogoEl }
        if (nm != null && lg != null && nm.pageBounds().centerY() > lg.pageBounds().centerY()) { nm.cy = lg.pageBounds().top - 1000f; nm.invalidate() }
        for (e in second) if (e is TextEl && e.name == "الوصف" && e.decoration == 0) { e.decoration = 3; e.invalidate() }
    }

    /** Lays an existing two-page design out like the print shop's files: a description left on sheet 1 moves to sheet 2. */
    fun likePrintShop(d: Design) {
        if (d.pages.size < 2) return
        val desc = d.pages[0].filter { it is TextEl && it.name == "الوصف" }
        d.pages[0].removeAll(desc.toSet())
        desc.forEach { it.cy = -1000f; it.invalidate() }
        d.pages[1].addAll(0, desc)
        likePrintShop(d.pages[0], d.pages[1])
        arrangeAll(d)
    }

    /** Puts face 2 back under face 1 on a single face. */
    fun mergeFaces(d: Design) {
        if (d.pages.size < 2) return
        val first = d.pages[0]
        val bottom = d.pageH(0)
        for (pi in 1 until d.pages.size) for (e in d.pages[pi]) { if (e.isBackdrop(d.widthMm) && first.any { it.javaClass == e.javaClass && it.isBackdrop(d.widthMm) }) continue; e.cy += bottom; first.add(e) }
        while (d.pages.size > 1) d.pages.removeAt(d.pages.size - 1)
        d.page = 0
        fitBackdrops(d)
    }

    /** Patterns cover their page; ornament frames go around it. */
    fun fitBackdrops(d: Design) = d.pages.forEachIndexed { i, pg ->
        for (e in pg) {
            val h = d.pageH(i)
            if (e is PatternEl) { e.wMm = d.widthMm; e.hMm = h; e.rot = 0f }
            else if (e is OrnEl && e.isBackdrop(d.widthMm)) { val m = d.marginMm * 0.6f; e.wMm = d.widthMm - 2 * m; e.hMm = h - 2 * m; e.rot = 0f }
            else continue
            e.cx = d.widthMm / 2; e.cy = h / 2; e.invalidate()
        }
    }

    /** The free area inside the page's frame, if it has one. */
    fun freeArea(d: Design): RectF {
        val a = RectF(d.marginMm, d.marginMm, d.widthMm - d.marginMm, d.heightMm - d.marginMm)
        for (e in d.elements) if (!e.hidden && e !is PatternEl && e.isBackdrop(d.widthMm)) {
            val b = e.pageBounds(); val s = minOf(b.width(), b.height())
            b.inset(s * (if (e is OrnEl) 0.105f else 0.04f), s * (if (e is OrnEl) 0.105f else 0.04f))
            if (e is OrnEl && e.kind == 2) b.top += b.height() * 0.2f
            if (!a.intersect(b)) a.set(b)
        }
        return a
    }

    /** New face width and height; every page keeps its share of the face, its elements scaled about its centre. */
    fun resizeFace(d: Design, wMm: Float, faceHMm: Float) {
        val ow = d.widthMm; val ofh = d.faceHMm
        d.pages.forEachIndexed { i, pg ->
            val oh = ofh * d.share(i); val nh = faceHMm * d.share(i)
            val f = minOf(wMm / ow, nh / oh)
            pg.forEach { e ->
                e.scaleBy(f)
                e.cx = wMm / 2 + (e.cx - ow / 2) * f
                e.cy = nh / 2 + (e.cy - oh / 2) * f
                e.invalidate()
            }
        }
        d.widthMm = wMm; d.faceHMm = faceHMm
        d.marginMm = d.marginMm.coerceAtMost(minOf(wMm, d.pageH(0), d.pageH(d.pages.size - 1)) / 4f)
        fitBackdrops(d)
    }

    /** Changes how much of the face page 1 takes, keeping each page's elements in place relative to its centre. */
    fun setSplit(d: Design, newSplit: Float) {
        if (d.pages.size < 2) { d.split = newSplit; return }
        val old = (0..1).map { d.pageH(it) }
        d.split = newSplit.coerceIn(0.2f, 0.85f)
        for (i in 0..1) {
            val oh = old[i]; val nh = d.pageH(i)
            val f = minOf(1f, nh / oh)
            for (e in d.pages[i]) { e.scaleBy(f); e.cy = nh / 2 + (e.cy - oh / 2) * f; e.cx = d.widthMm / 2 + (e.cx - d.widthMm / 2) * f; e.invalidate() }
        }
        fitBackdrops(d)
    }

    /** Arranges every face (autoArrange works on the current face). Two sheets are filled, like the print shop's files. */
    fun arrangeAll(d: Design) {
        val cur = d.page
        for (i in d.pages.indices) { d.page = i; if (d.pages.size > 1) fillPage(d) else autoArrange(d) }
        d.page = cur
    }

    /**
     * Fills the current sheet like the print shop's files: every item stacked in its order, as wide as the sheet allows,
     * then all shrunk together until they fit its height. A two-word shop name is tried on two lines too, and the
     * bigger result is kept.
     */
    fun fillPage(d: Design) {
        val page = d.elements
        val brand = page.firstOrNull { it is TextEl && it.name == "اسم البراند" && !it.hidden } as TextEl?
        if (brand != null && !brand.text.contains('\n')) {
            val words = brand.text.trim().split(Regex("\\s+"))
            if (words.size >= 2) {
                val one = page.map { it.copy() }
                val oneSize = fillOnce(d, one)
                val two = page.map { it.copy() }
                (two[page.indexOf(brand)] as TextEl).apply { text = words[0] + "\n" + words.drop(1).joinToString(" "); lineSpacing = minOf(lineSpacing, 0.85f); invalidate() }
                val twoSize = fillOnce(d, two)
                val i = page.indexOf(brand)
                val best = if (twoSize > oneSize * 1.08f) two else one
                page.clear(); page.addAll(best)
                if (best === one) (page[i] as TextEl).invalidate()
                return
            }
        }
        fillOnce(d, page)
    }

    /** Lays out [els] on the current sheet; returns the brand name's final size (0 if none). */
    private fun fillOnce(d: Design, els: List<Element>): Float {
        val items = els.filter { !it.hidden && !it.isBackdrop(d.widthMm) }.sortedBy { it.pageBounds().centerY() }
        if (items.isEmpty()) return 0f
        // the print shop's sheets go almost to the edge
        d.marginMm = minOf(d.marginMm, 4f)
        val area = freeArea(d)
        val availW = area.width(); val availH = area.height()
        for (e in items) {
            e.invalidate()
            when (e) {
                is LineEl -> { e.lengthMm = availW * 0.8f; e.rot = 0f }
                is QrEl -> {}
                else -> { val w = e.pageBounds().width(); if (w > 0f) { e.scaleBy(availW * 0.96f / w) } }
            }
            e.invalidate()
        }
        val gap = availH * 0.035f
        fun total() = items.sumOf { it.pageBounds().height().toDouble() }.toFloat() + gap * (items.size - 1)
        val content = total() - gap * (items.size - 1)
        if (total() > availH && content > 0f) {
            val f = ((availH - gap * (items.size - 1)) / content).coerceAtMost(1f)
            for (e in items) if (e !is LineEl) { e.scaleBy(f); e.invalidate() }
            for (e in items) if (e is LineEl) { e.lengthMm = minOf(e.lengthMm, availW * 0.8f); e.invalidate() }
        }
        var y = area.centerY() - total() / 2f
        for (e in items) {
            val b = e.pageBounds()
            e.cy += y - b.top; e.cx += d.widthMm / 2f - b.centerX(); e.invalidate()
            y += b.height() + gap
        }
        return (items.firstOrNull { it is TextEl && it.name == "اسم البراند" } as TextEl?)?.sizeMm ?: 0f
    }

    fun autoArrange(d: Design) {
        val els = d.elements.filter { !it.hidden && !it.isBackdrop(d.widthMm) }.sortedBy { it.cy }
        if (els.isEmpty()) return
        val area = freeArea(d)
        val avail = area.height()
        val availW = area.width()
        // Shrink anything wider than the safe area.
        for (e in els) {
            val w = e.pageBounds().width()
            if (w > availW && w > 0) { e.scaleBy(availW / w); e.invalidate() }
        }
        var gap = d.heightMm * 0.025f
        var total = els.sumOf { it.pageBounds().height().toDouble() }.toFloat() + gap * (els.size - 1)
        if (total > avail && total > 0) {
            val f = (avail - gap * (els.size - 1)) / (total - gap * (els.size - 1))
            if (f > 0) els.forEach { it.scaleBy(f); it.invalidate() }
            total = els.sumOf { it.pageBounds().height().toDouble() }.toFloat() + gap * (els.size - 1)
        }
        var y = area.centerY() - total / 2f
        for (e in els) {
            val b = e.pageBounds()
            val offY = b.centerY() - e.cy
            val offX = b.centerX() - e.cx
            e.cy = y + b.height() / 2f - offY
            e.cx = d.widthMm / 2f - offX
            y += b.height() + gap
        }
    }
}
