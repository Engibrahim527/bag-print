package com.ibrahim.bagprint

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import org.json.JSONObject
import kotlin.random.Random

/**
 * Makes finished bag designs from the shop's details, so no design skill is needed.
 *
 * Rules it follows:
 * - Visual order: logo and shop name first and largest, then the description, then a divider,
 *   then phone numbers and address, then QR codes. Everything sits on one centre line with
 *   equal gaps inside the safe margin, so nothing overlaps.
 * - Flexo printing on film (FTA "FIRST" guidance, kept on the safe side for bags): one solid ink,
 *   no gradients or fine tints, no text smaller than [MIN_TEXT_MM], no line thinner than
 *   [MIN_LINE_MM], QR codes at least [MIN_QR_MM] wide.
 * - One page stands upright; two pages lie across, page 1 for logo and name, page 2 for the rest.
 */
object AutoDesign {
    const val MIN_TEXT_MM = 3f      // body text em size (about 2 mm capitals)
    const val MIN_NAME_MM = 6f
    const val MIN_LINE_MM = 0.5f
    const val MIN_QR_MM = 22f

    class Info {
        var typeIndex = 0
        var name = ""
        var english = ""
        var desc = ""
        var phones = ""
        var address = ""
        var instagram = ""
        var tiktok = ""
        var logoImage = ""
        var logoTraced = ""
        var logoTw = 0f
        var logoTh = 0f
        var wCm = 25f
        var hCm = 30f
        var twoPages = false
        var split = Design.DEFAULT_SPLIT
        var bagType = 0
        var bagColor = Color.WHITE

        fun toJson() = JSONObject().apply {
            put("type", typeIndex); put("name", name); put("en", english); put("desc", desc); put("phones", phones); put("address", address)
            put("insta", instagram); put("tiktok", tiktok); put("logo", logoImage); put("traced", logoTraced)
            put("tw", logoTw.toDouble()); put("th", logoTh.toDouble()); put("w", wCm.toDouble()); put("h", hCm.toDouble())
            put("two", twoPages); put("split", split.toDouble()); put("bagType", bagType); put("bag", bagColor)
        }

        companion object {
            fun fromJson(o: JSONObject) = Info().apply {
                typeIndex = o.optInt("type", 0); name = o.optString("name", ""); english = o.optString("en", ""); desc = o.optString("desc", "")
                phones = o.optString("phones", ""); address = o.optString("address", "")
                instagram = o.optString("insta", ""); tiktok = o.optString("tiktok", "")
                logoImage = o.optString("logo", ""); logoTraced = o.optString("traced", "")
                logoTw = o.optDouble("tw", 0.0).toFloat(); logoTh = o.optDouble("th", 0.0).toFloat()
                wCm = o.optDouble("w", 25.0).toFloat(); hCm = o.optDouble("h", 30.0).toFloat()
                twoPages = o.optBoolean("two", false); split = o.optDouble("split", Design.DEFAULT_SPLIT.toDouble()).toFloat(); bagType = o.optInt("bagType", 0); bagColor = o.optInt("bag", Color.WHITE)
            }
        }
    }

    /** Shop-name fonts that suit each shop type (same order as Templates.list). */
    private val nameFonts = listOf(
        listOf("lalezar", "cairo", "tajawal_black", "changa", "almarai_xbold", "rakkas", "jomhuria", "reemkufi"),
        listOf("lalezar", "rakkas", "jomhuria", "lemonada", "changa", "blaka", "cairo", "arefruqaa"),
        listOf("arefruqaa", "elmessiri", "amiri_bold", "mirza", "qahiri", "katibeh", "marhey", "lalezar"),
        listOf("jomhuria", "lalezar", "rakkas", "lemonada", "arefruqaa", "katibeh", "cairo", "changa"),
        listOf("lalezar", "changa", "lemonada", "cairo", "jomhuria", "tajawal_black", "rakkas", "almarai_xbold"),
        listOf("elmessiri", "amiri_bold", "mirza", "reemkufi", "qahiri", "marhey", "arefruqaa", "cairo"),
        listOf("marhey", "elmessiri", "mirza", "amiri_bold", "lemonada", "arefruqaa", "qahiri", "reemkufi"),
        listOf("reemkufi", "kufam", "qahiri", "rakkas", "changa", "blaka", "lalezar", "tajawal_black"),
        listOf("changa", "kufam", "notokufi", "reemkufi", "tajawal_black", "almarai_xbold", "cairo", "handjet"),
        listOf("arefruqaa", "amiri_bold", "katibeh", "qahiri", "jomhuria", "rakkas", "mirza", "lalezar"),
    )
    private val bodyFonts = listOf("tajawal_bold", "almarai_bold", "tajawal_bold", "plex")
    private val luxFonts = listOf("elmessiri", "reemkufi", "amiri_bold", "mirza", "arefruqaa")
    private val latinFonts = listOf("readex", "cairo", "mada", "kufam")
    /** The small word above a big name, per shop type (blank: none). */
    private val kickers = listOf("", "مطعم", "كافيه", "أفران", "علوة", "بوتيك", "", "صالون", "", "عطارة")

    /** The design styles, in gallery order. */
    val styles = listOf("شريط سفلي", "كبسولات", "QR جانبي", "بسيط وفخم", "اسم ضخم", "إطار وشريط",
        "نقشة رموز المحل", "ختم دائري", "شكراً لزيارتكم", "زخرفة تراثية", "شعار من رمز المحل",
        "خطوط عمودية وختم", "نقشة كاملة وبطاقة", "كتابة تحريرية", "قوس", "بطاقة بزوايا مقصوصة", "الإطار الملكي",
        "إطاران سميك ورفيع", "النافذة المقلوبة", "النجوم والشريط", "الشبكة", "البيضاوي", "الوسم المعلّق",
        "الأقواس المتداخلة", "الكتلة الطازجة", "الواجهة الصحفية", "اللافتة السوقية", "الدرع", "النقشة الجانبية",
        "الختم المتموج", "الهرم",
        "الشمس", "الدرج المتعرج", "الطبقات المتدرجة", "قرص الساعة", "صناديق متجاورة", "المثلث", "الأفق المفتوح",
        "التاج", "المسطرة", "الورقة", "الموجة المتقطعة",
        "وصل الكاشير", "شاشة الموبايل", "الفنجان", "مظلة الدكان", "القطع المائل", "زجاجة العطر", "المشط", "برطمان العطار",
        "التذكرة", "فوهة التنور", "خلية النحل", "ميزان العلوة", "قائمة الطعام", "دبوس الموقع", "شريط الهدية")
    const val LAYOUTS = 57
    /** Styles that put their own decoration on each page (frames, rules, patterns). */
    private val DECOR = setOf(6, 9, 12, 16, 17, 20, 25, 28, 39, 42, 43, 45, 47, 49, 50, 54, 56)

    /** Picture symbols for each shop type (same order as Templates.list); the first is the main one. */
    val typeIcons = listOf(
        listOf("shopping_cart", "store"),
        listOf("restaurant", "kebab_dining", "lunch_dining", "local_pizza"),
        listOf("local_cafe", "cake", "icecream"),
        listOf("bakery_dining", "cake"),
        listOf("local_florist", "shopping_cart"),
        listOf("checkroom", "diamond", "star"),
        listOf("spa", "face_retouching_natural", "favorite"),
        listOf("content_cut", "star"),
        listOf("phone_iphone", "build"),
        listOf("emoji_food_beverage", "local_florist"),
    )
    private val thanksFonts = listOf("arefruqaa", "mirza", "marhey", "elmessiri")

    private class Row(val els: List<Element>, val hero: Boolean = false, val gapBefore: Float = 1f, val widthCap: Float = 1f, val maxGrow: Float = 3f)

    private fun bb(e: Element) = e.pageBounds()
    private fun moveCentre(e: Element, x: Float, y: Float) { val b = bb(e); e.cx += x - b.centerX(); e.cy += y - b.centerY(); e.invalidate() }
    private fun fitW(e: Element, w: Float) { e.invalidate(); val bw = bb(e).width(); if (bw > w && bw > 0f) { e.scaleBy(w / bw); e.invalidate() } }
    private fun rowW(r: Row, hgap: Float) = r.els.sumOf { bb(it).width().toDouble() }.toFloat() + hgap * (r.els.size - 1)
    private fun rowH(r: Row) = r.els.maxOf { bb(it).height() }
    private fun scaleRow(r: Row, f: Float) { r.els.forEach { it.scaleBy(f); it.invalidate() } }

    private fun minimums(e: Element) {
        when (e) {
            is TextEl -> { val min = if (e.name == "اسم البراند") MIN_NAME_MM else MIN_TEXT_MM; if (e.sizeMm < min) { e.sizeMm = min; e.invalidate() } }
            is LineEl -> if (e.thickMm < MIN_LINE_MM) { e.thickMm = MIN_LINE_MM; e.invalidate() }
            is QrEl -> { if (e.sizeMm < MIN_QR_MM) { e.sizeMm = MIN_QR_MM; e.invalidate() }; if (e.captionSize < MIN_TEXT_MM) { e.captionSize = MIN_TEXT_MM; e.invalidate() } }
            else -> {}
        }
    }

    /**
     * Fits [rows] into [zone] and adds them to [page]: every row fits the width, hero rows shrink first when
     * there is too little height and grow to fill when there is room, never below the printing minimums.
     * [valign]: -1 top, 0 centre, 1 bottom. Returns the box the rows took.
     */
    private fun stackIn(page: MutableList<Element>, rows: List<Row>, zone: RectF, gap: Float, valign: Int = 0, fill: Float = 0.94f): RectF {
        if (rows.isEmpty()) return RectF(zone.centerX(), zone.centerY(), zone.centerX(), zone.centerY())
        val hgap = zone.width() * 0.07f
        rows.forEach { r -> r.els.forEach { it.invalidate() }; val w = rowW(r, hgap); val cap = zone.width() * r.widthCap; if (w > cap) scaleRow(r, cap / w) }
        fun gaps(g: Float) = rows.drop(1).sumOf { (g * it.gapBefore).toDouble() }.toFloat()
        fun total(g: Float) = rows.sumOf { rowH(it).toDouble() }.toFloat() + gaps(g)
        var g = gap
        var tot = total(g)
        if (tot > zone.height()) {
            val heroH = rows.filter { it.hero }.sumOf { rowH(it).toDouble() }.toFloat()
            if (heroH > 0f) {
                val f = ((heroH - (tot - zone.height())) / heroH).coerceIn(0.4f, 1f)
                rows.filter { it.hero }.forEach { scaleRow(it, f) }
                tot = total(g)
            }
            if (tot > zone.height()) { g *= 0.6f; tot = total(g) }
            if (tot > zone.height()) {
                val content = tot - gaps(g)
                val f = ((zone.height() - gaps(g)) / content).coerceAtMost(1f)
                rows.forEach { scaleRow(it, f) }
            }
        } else {
            // grow the hero rows into the free height; a row that reaches its limit leaves the rest to the others
            val grown = HashMap<Row, Float>()
            repeat(4) {
                val open = rows.filter { it.hero && (grown[it] ?: 1f) < it.maxGrow - 0.01f && rowW(it, hgap) < zone.width() * it.widthCap * 0.99f }
                val heroH = open.sumOf { rowH(it).toDouble() }.toFloat()
                val room = zone.height() * fill - total(g)
                if (heroH <= 0f || room <= 0.5f) return@repeat
                val want = 1f + room / heroH
                for (r in open) {
                    val wl = zone.width() * r.widthCap / rowW(r, hgap)
                    val f = minOf(want, wl, r.maxGrow / (grown[r] ?: 1f))
                    if (f > 1.005f) { scaleRow(r, f); grown[r] = (grown[r] ?: 1f) * f }
                }
            }
        }
        rows.forEach { r -> r.els.forEach { minimums(it) } }
        tot = total(g)
        var y = when { valign < 0 -> zone.top; valign > 0 -> zone.bottom - tot; else -> zone.top + (zone.height() - tot) / 2f }
        val top = y
        var maxW = 0f
        rows.forEachIndexed { i, r ->
            if (i > 0) y += g * r.gapBefore
            val h = rowH(r)
            val w = rowW(r, hgap); maxW = maxOf(maxW, w)
            var x = zone.centerX() - w / 2f
            for (e in r.els) {
                val b = bb(e)
                e.cx += (x + b.width() / 2f) - b.centerX(); e.cy += (y + h / 2f) - b.centerY(); e.invalidate()
                x += b.width() + hgap
                page.add(e)
            }
            y += h
        }
        return RectF(zone.centerX() - maxW / 2f, top, zone.centerX() + maxW / 2f, y)
    }

    fun generate(info: Info, seed: Int): Design {
        val rnd = Random(seed * 7919 + 13)
        val t = Templates.list[info.typeIndex.coerceIn(0, Templates.list.size - 1)]
        val a = minOf(info.wCm, info.hCm) * 10f; val b = maxOf(info.wCm, info.hCm) * 10f
        val d = Design()
        d.name = info.name.ifBlank { t.brand }
        // two pages: the top and bottom halves of one face, each laid across
        // two pages: the whole design lies across (long side as its width); page 1 is its top part, page 2 the rest
        val fw = a; val fh = b
        d.widthMm = fw; d.faceHMm = fh; d.split = info.split.coerceIn(0.2f, 0.85f)
        val h0 = if (info.twoPages) fh * d.split else fh
        // two sheets are filled almost to the edge, like the print shop's files
        d.marginMm = if (info.twoPages) (minOf(fw, h0) * 0.03f).coerceIn(3f, 8f) else (minOf(fw, h0) * 0.07f).coerceIn(5f, 18f)
        d.bagType = info.bagType; d.bagColor = info.bagColor
        d.autoInfo = info.toJson().toString(); d.autoSeed = seed

        val layout = Math.floorMod(seed, LAYOUTS)
        val round = Math.floorDiv(seed, LAYOUTS)
        val typeFonts = nameFonts[info.typeIndex.coerceIn(0, nameFonts.size - 1)]
        val nameFont = if (layout == 16) listOf("reemkufi", "elmessiri", "amiri_bold")[Math.floorMod(round, 3)] else if (layout == 3 || layout == 9 || layout == 14 || layout == 17 || layout == 27 || layout == 38) luxFonts[Math.floorMod(round + info.typeIndex, luxFonts.size)]
            else typeFonts[Math.floorMod(round * 3 + layout, typeFonts.size)]
        val body = bodyFonts[rnd.nextInt(bodyFonts.size)]
        val latin = latinFonts[rnd.nextInt(latinFonts.size)]
        val phoneIcons = listOf(listOf("whatsapp", "viber"), listOf("call"), listOf("whatsapp"), listOf("mobile"))[rnd.nextInt(4)]
        val hasLogo = info.logoImage.isNotEmpty()
        val name = info.name.ifBlank { t.brand }
        val phoneLines = info.phones.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val S0 = if (info.twoPages) minOf(fw, maxOf(h0, fh * 0.5f)) * 1.1f else minOf(a, b)   // sizes follow the page
        val infoT = (S0 * 0.026f).coerceAtLeast(MIN_TEXT_MM)

        // a name like «مطعم الرومانسية» reads best as a small first word over a big main name
        val words = name.trim().split(Regex("\\s+"))
        val splitName = words.size >= 2 && (words[0] in kickers || (words[0].length <= 5 && words.drop(1).joinToString(" ").length >= words[0].length))
        val useSplit = splitName && (!hasLogo || layout == 4)
        val mainName = if (splitName) words.drop(1).joinToString(" ") else name
        val firstWord = if (splitName) words[0] else ""
        // ---------- element makers (every one stays an ordinary, editable element) ----------
        fun logo(w: Float) = LogoEl().apply {
            image = info.logoImage; traced = info.logoTraced; tracedW = info.logoTw; tracedH = info.logoTh
            vector = info.logoTraced.isNotEmpty(); widthMm = w; frameFont = nameFont
        }
        fun nameEl(size: Float, font: String = nameFont, full: Boolean = false) = TextEl().apply { text = if (full || !useSplit) name else mainName; fontId = font; weight = 800; sizeMm = size; this.name = "اسم البراند" }
        fun englishEl(size: Float) = info.english.trim().takeIf { it.isNotEmpty() }?.let {
            TextEl().apply { text = it.uppercase(); fontId = latin; weight = 600; sizeMm = size; letterSpacing = 0.28f; this.name = "الاسم بالإنجليزي" }
        }
        fun descEl(size: Float, deco: Int = 0) = info.desc.trim().takeIf { it.isNotEmpty() }?.let {
            TextEl().apply { text = it; fontId = body; sizeMm = size; decoration = deco; this.name = "الوصف" }
        }
        fun phonesEl(size: Float, oneLine: Boolean, knock: Boolean = false, alignRight: Boolean = false) = phoneLines.takeIf { it.isNotEmpty() }?.let {
            TextEl().apply {
                text = if (oneLine) it.joinToString("    ") else it.joinToString("\n"); fontId = body; sizeMm = size
                icons = phoneIcons.toMutableList(); iconSide = 1; iconFirstOnly = oneLine; knockout = knock
                if (alignRight) align = 0
                this.name = "أرقام الهاتف"
            }
        }
        fun addressEl(size: Float, knock: Boolean = false, alignRight: Boolean = false, deco: Int = 0) = info.address.trim().takeIf { it.isNotEmpty() }?.let {
            TextEl().apply {
                text = it.lines().map { l -> l.trim() }.filter { l -> l.isNotEmpty() }.joinToString("\n"); fontId = body; sizeMm = size
                icons = mutableListOf("location"); iconFirstOnly = true; knockout = knock; decoration = deco
                if (alignRight) align = 0
                this.name = "العنوان"
            }
        }
        fun qrs(size: Float): List<Element> {
            val out = ArrayList<Element>()
            val qs = size.coerceAtLeast(MIN_QR_MM)
            val cap = (qs * 0.15f).coerceAtLeast(MIN_TEXT_MM)
            if (info.instagram.isNotBlank()) out.add(QrEl().apply { content = info.instagram.trim(); caption = "انستغرام"; sizeMm = qs; captionSize = cap; captionFont = body })
            if (info.tiktok.isNotBlank()) out.add(QrEl().apply { content = info.tiktok.trim(); caption = "تيك توك"; sizeMm = qs; captionSize = cap; captionFont = body; rounded = true })
            return out
        }
        fun line(len: Float, style: Int) = LineEl().apply { lengthMm = len; thickMm = (S0 * 0.004f).coerceAtLeast(MIN_LINE_MM); this.style = style }
        fun kickerEl(size: Float): TextEl? {
            val k = if (splitName) firstWord else kickers.getOrElse(info.typeIndex) { "" }
            if (k.isEmpty() || (!splitName && name.startsWith(k))) return null
            return TextEl().apply { text = k; fontId = if (splitName) nameFont else body; weight = 700; sizeMm = size; decoration = 4; this.name = "كلمة فوق الاسم" }
        }
        val typeIc = typeIcons[info.typeIndex.coerceIn(0, typeIcons.size - 1)]
        /** A picture symbol (or a row of them) as an ordinary text element with icons and no words. */
        fun iconEl(ids: List<String>, size: Float, knock: Boolean = false) = TextEl().apply {
            text = ""; icons = ids.toMutableList(); sizeMm = size; knockout = knock; this.name = "رمز المحل"
        }
        /** A row of the shop's symbols, as wide as [w]. */
        fun motifStrip(w: Float): TextEl {
            val n = if (w > S0 * 1.2f) 13 else 9
            val ids = (0 until n).map { typeIc[it % typeIc.size] }
            val size = w / (1.18f * n) / 0.82f
            return iconEl(ids, size).also { fitW(it, w) }
        }
        /** The name block: logo, kicker, name, English name. */
        fun heroRows(logoW: Float, nameSize: Float, kicker: Boolean, nameCap: Float, nameGrow: Float = 3f, logoGrow: Float = 1.6f): List<Row> {
            val rows = ArrayList<Row>()
            if (hasLogo) rows.add(Row(listOf(logo(logoW)), hero = true, maxGrow = logoGrow, widthCap = 0.6f))
            val k = kicker || useSplit
            if (k) kickerEl(nameSize * 0.32f)?.let { rows.add(Row(listOf(it), hero = useSplit, maxGrow = 1.8f, widthCap = 0.5f, gapBefore = 1f)) }
            rows.add(Row(listOf(nameEl(nameSize)), hero = true, widthCap = nameCap, maxGrow = nameGrow, gapBefore = if (k) 0.4f else 1f))
            englishEl(nameSize * 0.22f)?.let { rows.add(Row(listOf(it), gapBefore = 0.45f, widthCap = 0.75f)) }
            return rows
        }

        /** A filled band with contact lines knocked out of it, as wide as [w], its bottom at [bottom]. */
        fun band(page: MutableList<Element>, cx: Float, w: Float, bottom: Float, shape: Int, scale: Float, withAddress: Boolean = true): RectF {
            val content = ArrayList<Element>()
            phonesEl(infoT * scale, oneLine = phoneLines.size <= 3, knock = true)?.let { content.add(it) }
            if (withAddress) addressEl(infoT * 0.88f * scale, knock = true)?.let { content.add(it) }
            if (content.isEmpty()) return RectF(cx, bottom, cx, bottom)
            val pad = infoT * 0.9f * scale
            val inner = w * 0.9f
            content.forEach { fitW(it, inner); minimums(it) }
            val gap = infoT * 0.45f * scale
            val ch = content.sumOf { bb(it).height().toDouble() }.toFloat() + gap * (content.size - 1)
            val bandEl = FrameEl().apply { filled = true; shapeType = shape; wMm = w; thickMm = (S0 * 0.005f).coerceAtLeast(MIN_LINE_MM) }
            var h = ch + 2 * pad
            if (shape == 5 || shape == 6) repeat(4) { h = ch + 2 * pad + FrameEl.waveDepth(w, h) * 0.95f + (if (shape == 6) bandEl.thickMm * 3.2f else 0f) }
            bandEl.hMm = h
            if (shape == 9) bandEl.radiusMm = h * 0.28f
            bandEl.cx = cx; bandEl.cy = bottom - h / 2f; bandEl.invalidate()
            page.add(bandEl)
            var y = bottom - pad - ch
            for (e in content) { val bh = bb(e).height(); moveCentre(e, cx, y + bh / 2f); y += bh + gap; page.add(e) }
            return bb(bandEl)
        }

        val W = d.widthMm; var H = h0; val m = d.marginMm
        var safe = RectF(m, m, W - m, H - m)
        val gap = minOf(W, H) * 0.035f
        val ruleT = (S0 * 0.004f).coerceAtLeast(MIN_LINE_MM)
        var stubRect: RectF? = null      // the ticket's stub (style 50)
        var giftTop: RectF? = null       // the corner above the gift ribbon (style 56)
        fun shapeEl(shape: Int, w: Float, h: Float, fill: Boolean = false, thick: Float = ruleT) = FrameEl().apply { shapeType = shape; wMm = w; hMm = h; filled = fill; thickMm = thick.coerceAtLeast(MIN_LINE_MM) }
        /** A thin filled bar used as a rule (horizontal when [vertical] is false). */
        fun rule(x0: Float, y0: Float, x1: Float, y1: Float) = FrameEl().apply {
            filled = true; shapeType = 0; wMm = (x1 - x0).coerceAtLeast(MIN_LINE_MM); hMm = (y1 - y0).coerceAtLeast(MIN_LINE_MM)
            cx = (x0 + x1) / 2f; cy = (y0 + y1) / 2f
        }
        /** An outline box (rounded when [round]) of [r] grown by [pad]. */
        fun boxAround(r: RectF, pad: Float, round: Boolean = false) = FrameEl().apply {
            shapeType = if (round) 1 else 0; wMm = r.width() + 2 * pad; hMm = r.height() + 2 * pad; radiusMm = S0 * 0.025f
            thickMm = ruleT; cx = r.centerX(); cy = r.centerY()
        }
        /** The name block inside an outline [shape]; the description (single page) under it. */
        fun inShape(page: MutableList<Element>, zone: RectF, shape: Int, aspect: Float, wFrac: Float, thick: Float, inner: (RectF) -> RectF, extra: ((RectF) -> Unit)? = null) {
            val desc = if (!info.twoPages) descEl(infoT * 1.2f) else null
            desc?.let { fitW(it, zone.width() * 0.9f); minimums(it) }
            val dh = desc?.let { bb(it).height() + gap } ?: 0f
            var w = zone.width() * wFrac; var h = w * aspect
            val availH = zone.height() - dh
            if (h > availH) { h = availH; w = h / aspect }
            val fr = FrameEl().apply { shapeType = shape; wMm = w; hMm = h; thickMm = thick.coerceAtLeast(MIN_LINE_MM); radiusMm = w * 0.08f }
            val top = zone.top + (zone.height() - h - dh) / 2f
            moveCentre(fr, zone.centerX(), top + h / 2f); page.add(fr)
            extra?.invoke(bb(fr))
            val ib = inner(bb(fr))
            val D = minOf(ib.width(), ib.height())
            val rows = ArrayList<Row>()
            rows.add(Row(listOf(if (hasLogo) logo(ib.width() * 0.5f) else iconEl(listOf(typeIc[0]), D * 0.15f)), hero = hasLogo, maxGrow = 1.3f, widthCap = 0.6f))
            if (useSplit) kickerEl(D * 0.1f)?.let { rows.add(Row(listOf(it), widthCap = 0.7f, gapBefore = 0.6f)) }
            rows.add(Row(listOf(nameEl(D * 0.18f)), hero = true, widthCap = 1f, maxGrow = 2.6f, gapBefore = 0.4f))
            englishEl(D * 0.045f)?.let { rows.add(Row(listOf(it), gapBefore = 0.4f, widthCap = 0.85f)) }
            stackIn(page, rows, ib, D * 0.045f, 0, fill = 0.92f)
            desc?.let { moveCentre(it, zone.centerX(), top + h + gap + bb(it).height() / 2f); page.add(it) }
        }

        // ---------- the styles ----------
        fun pageHero(page: MutableList<Element>, zone: RectF) {
            when (layout) {
                3 -> {
                    val rows = ArrayList<Row>()
                    if (hasLogo) rows.add(Row(listOf(logo(S0 * 0.3f)), hero = true, maxGrow = 1.3f, widthCap = 0.45f))
                    if (useSplit) kickerEl(S0 * 0.035f)?.let { rows.add(Row(listOf(it), widthCap = 0.5f)) }
                    rows.add(Row(listOf(nameEl(S0 * 0.1f)), hero = true, widthCap = 0.66f, maxGrow = 1.6f, gapBefore = if (useSplit) 0.4f else 1f))
                    englishEl(S0 * 0.026f)?.let { rows.add(Row(listOf(it), gapBefore = 0.4f, widthCap = 0.6f)) }
                    if (!info.twoPages) descEl(infoT * 1.05f, 4)?.let { rows.add(Row(listOf(it), widthCap = 0.8f)) }
                    stackIn(page, rows, zone, gap, 0, fill = 0.7f)
                }
                4 -> {
                    val rows = ArrayList<Row>()
                    if (hasLogo) rows.add(Row(listOf(logo(S0 * 0.22f)), hero = true, maxGrow = 1.25f, widthCap = 0.4f))
                    kickerEl(S0 * 0.05f)?.let { rows.add(Row(listOf(it), widthCap = 0.7f)) }
                    rows.add(Row(listOf(nameEl(S0 * 0.2f)), hero = true, widthCap = 0.94f, maxGrow = 4f, gapBefore = 0.5f))
                    englishEl(S0 * 0.04f)?.let { rows.add(Row(listOf(it), gapBefore = 0.4f, widthCap = 0.85f)) }
                    if (!info.twoPages) descEl(infoT * 1.25f)?.let { rows.add(Row(listOf(it), widthCap = 0.9f)) }
                    stackIn(page, rows, zone, gap, 0, fill = 0.96f)
                }
                16 -> {
                    val rows = ArrayList<Row>()
                    if (hasLogo) rows.add(Row(listOf(logo(S0 * 0.5f)), hero = true, maxGrow = 1.3f, widthCap = 0.62f))
                    else rows.add(Row(listOf(iconEl(listOf(typeIc[0]), S0 * 0.1f)), widthCap = 0.3f))
                    if (useSplit) kickerEl(S0 * 0.045f)?.let { rows.add(Row(listOf(it), widthCap = 0.5f)) }
                    rows.add(Row(listOf(nameEl(S0 * 0.11f)), hero = true, widthCap = 0.72f, maxGrow = 2f, gapBefore = if (useSplit) 0.4f else 0.8f))
                    englishEl(S0 * 0.032f)?.let { rows.add(Row(listOf(it), gapBefore = 0.35f, widthCap = 0.6f)) }
                    if (!info.twoPages) descEl(infoT * 1.1f)?.let { rows.add(Row(listOf(it), widthCap = 0.8f, gapBefore = 0.9f)) }
                    stackIn(page, rows, zone, gap, 0, fill = 0.9f)
                }
                17, 28 -> {
                    val rows = ArrayList(heroRows(S0 * 0.38f, S0 * 0.12f, kicker = false, nameCap = 0.8f))
                    rows.add(Row(listOf(line(zone.width() * 0.45f, if (layout == 17) 0 else 5)), gapBefore = 0.8f))
                    if (!info.twoPages) descEl(infoT * 1.15f)?.let { rows.add(Row(listOf(it), widthCap = 0.88f, gapBefore = 0.8f)) }
                    stackIn(page, rows, zone, gap, 0, fill = 0.92f)
                }
                18 -> {
                    // a solid block at the top with the name cut out of it
                    val desc = if (!info.twoPages) descEl(infoT * 1.2f) else null
                    val below = hasLogo || desc != null
                    val bh = if (below) zone.height() * 0.5f else zone.height()
                    val block = FrameEl().apply { filled = true; shapeType = 0; wMm = zone.width(); hMm = bh; cx = zone.centerX(); cy = zone.top + bh / 2f }
                    page.add(block)
                    val pad = minOf(zone.width(), bh) * 0.1f
                    val rows = ArrayList<Row>()
                    if (!hasLogo) rows.add(Row(listOf(iconEl(listOf(typeIc[0]), bh * 0.16f, knock = true)), widthCap = 0.3f))
                    if (useSplit) kickerEl(bh * 0.12f)?.apply { knockout = true; decoration = 0 }?.let { rows.add(Row(listOf(it), widthCap = 0.6f)) }
                    rows.add(Row(listOf(nameEl(bh * 0.25f).apply { knockout = true }), hero = true, widthCap = 0.94f, maxGrow = 2.5f, gapBefore = 0.5f))
                    englishEl(bh * 0.06f)?.apply { knockout = true }?.let { rows.add(Row(listOf(it), gapBefore = 0.4f, widthCap = 0.8f)) }
                    stackIn(page, rows, RectF(zone.left + pad, zone.top + pad, zone.right - pad, zone.top + bh - pad), bh * 0.05f, 0, fill = 0.9f)
                    if (below) {
                        val r2 = ArrayList<Row>()
                        if (hasLogo) r2.add(Row(listOf(logo(S0 * 0.3f)), hero = true, maxGrow = 1.4f, widthCap = 0.5f))
                        desc?.let { r2.add(Row(listOf(it), widthCap = 0.9f)) }
                        stackIn(page, r2, RectF(zone.left, zone.top + bh + gap, zone.right, zone.bottom), gap, 0, fill = 0.9f)
                    }
                }
                19 -> {
                    val rows = ArrayList<Row>()
                    rows.add(Row(listOf(iconEl(listOf("star", "star", "star"), S0 * 0.045f)), widthCap = 0.3f))
                    rows.addAll(heroRows(S0 * 0.36f, S0 * 0.13f, kicker = false, nameCap = 0.84f).mapIndexed { i, r -> if (i == 0) Row(r.els, r.hero, 0.6f, r.widthCap, r.maxGrow) else r })
                    if (!info.twoPages) descEl(infoT * 1.15f, 4)?.let { rows.add(Row(listOf(it), widthCap = 0.88f)) }
                    stackIn(page, rows, zone, gap, 0, fill = 0.92f)
                }
                20 -> {
                    val desc = if (!info.twoPages) descEl(infoT * 1.15f) else null
                    var z = zone
                    if (desc != null) {
                        fitW(desc, zone.width() * 0.9f); minimums(desc)
                        val dh = bb(desc).height()
                        moveCentre(desc, zone.centerX(), zone.bottom - dh / 2f); page.add(desc)
                        val ry = zone.bottom - dh - gap * 0.9f
                        page.add(rule(m, ry - ruleT, W - m, ry))
                        z = RectF(zone.left, zone.top, zone.right, ry - ruleT - gap * 0.9f)
                    }
                    stackIn(page, heroRows(S0 * 0.38f, S0 * 0.13f, kicker = false, nameCap = 0.86f), z, gap, 0, fill = 0.92f)
                }
                21 -> inShape(page, zone, 2, 0.68f, 0.94f, S0 * 0.007f, { b -> RectF(b.centerX() - b.width() * 0.33f, b.centerY() - b.height() * 0.33f, b.centerX() + b.width() * 0.33f, b.centerY() + b.height() * 0.33f) })
                22 -> inShape(page, zone, 11, 0.9f, 0.86f, S0 * 0.006f, { b -> val hole = minOf(b.width(), b.height()) * 0.045f * 4.4f; RectF(b.left + b.width() * 0.1f, b.top + hole, b.right - b.width() * 0.1f, b.bottom - b.height() * 0.08f) })
                23 -> inShape(page, zone, 8, 1.3f, 0.66f, S0 * 0.006f, { b -> RectF(b.left + b.width() * 0.17f, b.top + b.width() * 0.3f, b.right - b.width() * 0.17f, b.bottom - b.width() * 0.1f) }) { b ->
                    val inArch = FrameEl().apply { shapeType = 8; wMm = b.width() * 0.88f; hMm = b.height() - b.width() * 0.06f; thickMm = (S0 * 0.003f).coerceAtLeast(MIN_LINE_MM) }
                    moveCentre(inArch, b.centerX(), b.bottom - inArch.hMm / 2f); page.add(inArch)
                }
                24 -> inShape(page, zone, 1, 0.72f, 0.92f, S0 * 0.009f, { b -> RectF(b.left + b.width() * 0.08f, b.top + b.width() * 0.07f, b.right - b.width() * 0.08f, b.bottom - b.width() * 0.07f) })
                27 -> inShape(page, zone, 12, 1.12f, 0.7f, S0 * 0.007f, { b -> RectF(b.left + b.width() * 0.16f, b.top + b.height() * 0.1f, b.right - b.width() * 0.16f, b.top + b.height() * 0.66f) })
                29 -> inShape(page, zone, 13, 1f, 0.86f, S0 * 0.006f, { b -> val r = b.width() / 2f * 0.6f; RectF(b.centerX() - r * 1.1f, b.centerY() - r, b.centerX() + r * 1.1f, b.centerY() + r) })
                25 -> stackIn(page, heroRows(S0 * 0.38f, S0 * 0.14f, kicker = true, nameCap = 0.9f), zone, gap, 0, fill = 0.94f)
                26 -> {
                    // a market sign: the logo (or symbol) beside a very wide name
                    val rows = ArrayList<Row>()
                    val mark = if (hasLogo) logo(S0 * 0.22f) else iconEl(listOf(typeIc[0]), S0 * 0.1f)
                    rows.add(Row(listOf(nameEl(S0 * 0.16f, full = true), mark), hero = true, widthCap = 0.98f, maxGrow = 3f))
                    englishEl(S0 * 0.035f)?.let { rows.add(Row(listOf(it), gapBefore = 0.4f, widthCap = 0.8f)) }
                    if (!info.twoPages) descEl(infoT * 1.3f)?.let { rows.add(Row(listOf(it), widthCap = 0.95f)) }
                    stackIn(page, rows, zone, gap, 0, fill = 0.94f)
                }
                30 -> {
                    // a pyramid: each line narrower than the one above it... upside down: small logo, wide name, narrower lines
                    val rows = ArrayList<Row>()
                    if (hasLogo) rows.add(Row(listOf(logo(S0 * 0.26f)), hero = true, maxGrow = 1.3f, widthCap = 0.36f))
                    else rows.add(Row(listOf(iconEl(listOf(typeIc[0]), S0 * 0.08f)), widthCap = 0.25f))
                    if (useSplit) kickerEl(S0 * 0.045f)?.let { rows.add(Row(listOf(it), widthCap = 0.4f)) }
                    rows.add(Row(listOf(nameEl(S0 * 0.15f)), hero = true, widthCap = 0.94f, maxGrow = 3f, gapBefore = if (useSplit) 0.4f else 1f))
                    englishEl(S0 * 0.032f)?.let { rows.add(Row(listOf(it), gapBefore = 0.4f, widthCap = 0.7f)) }
                    if (!info.twoPages) descEl(infoT * 1.1f)?.let { rows.add(Row(listOf(it), widthCap = 0.6f)) }
                    rows.add(Row(listOf(line(zone.width() * 0.35f, 2)), gapBefore = 0.8f))
                    stackIn(page, rows, zone, gap, 0, fill = 0.92f)
                }
                31 -> inShape(page, zone, 14, 1f, 0.84f, S0 * 0.006f, { b -> val r = b.width() / 2f * 0.72f * 0.76f; RectF(b.centerX() - r, b.centerY() - r, b.centerX() + r, b.centerY() + r) })
                34 -> inShape(page, zone, 15, 1f, 0.84f, S0 * 0.007f, { b -> val r = b.width() / 2f * 0.62f; RectF(b.centerX() - r * 1.05f, b.centerY() - r, b.centerX() + r * 1.05f, b.centerY() + r) })
                40 -> inShape(page, zone, 19, 0.56f, 0.98f, S0 * 0.006f, { b -> RectF(b.centerX() - b.width() * 0.28f, b.centerY() - b.height() * 0.32f, b.centerX() + b.width() * 0.28f, b.centerY() + b.height() * 0.32f) })
                32 -> {
                    // a zigzag: the logo at the top right, the name lower on the left, joined by a stepped rule
                    val mark = if (hasLogo) logo(S0 * 0.32f) else iconEl(listOf(typeIc[0]), S0 * 0.12f)
                    fitW(mark, zone.width() * 0.4f); minimums(mark)
                    val nameRows = ArrayList<Element>()
                    if (useSplit) kickerEl(S0 * 0.045f)?.apply { decoration = 0; align = 2 }?.let { nameRows.add(it) }
                    nameRows.add(nameEl(S0 * 0.13f).apply { align = 2 })
                    englishEl(S0 * 0.03f)?.apply { align = 2 }?.let { nameRows.add(it) }
                    val desc = if (!info.twoPages) descEl(infoT * 1.15f)?.apply { align = 2 } else null
                    desc?.let { nameRows.add(it) }
                    nameRows.forEach { fitW(it, zone.width() * 0.72f); minimums(it) }
                    val ng = gap * 0.45f
                    fun blockH() = nameRows.sumOf { bb(it).height().toDouble() }.toFloat() + ng * (nameRows.size - 1)
                    val mh = bb(mark).height()
                    val avail = zone.height() - mh - gap * 3f
                    // grow the name to use the room, keeping inside the width
                    val nm = nameRows.first { it is TextEl && it.name == "اسم البراند" }
                    run {
                        val f = minOf(zone.width() * 0.72f / bb(nm).width(), 1f + (avail - blockH()) / bb(nm).height(), 2.5f)
                        if (f > 1.01f) { nm.scaleBy(f); nm.invalidate() }
                        if (blockH() > avail) { val k = (avail / blockH()).coerceAtLeast(0.4f); nameRows.forEach { it.scaleBy(k); it.invalidate(); minimums(it) } }
                    }
                    val total = mh + gap * 3f + blockH()
                    var y = zone.top + (zone.height() - total) / 2f
                    val mb = bb(mark); moveCentre(mark, zone.right - mb.width() / 2f, y + mh / 2f); page.add(mark)
                    val mx = zone.right - mb.width() / 2f
                    y += mh + gap * 3f
                    val nameTop = y
                    var maxW = 0f
                    for (e in nameRows) { val b0 = bb(e); moveCentre(e, zone.left + b0.width() / 2f, y + b0.height() / 2f); y += b0.height() + ng; page.add(e); maxW = maxOf(maxW, b0.width()) }
                    // the step: down from the logo, then left towards the name
                    val sy = nameTop + bb(nameRows[0]).height() / 2f
                    val x0 = zone.left + maxW + gap * 0.8f
                    if (mx - x0 > gap) {
                        page.add(rule(mx - ruleT / 2f, mb.bottom + gap * 0.5f, mx + ruleT / 2f, sy + ruleT / 2f))
                        page.add(rule(x0, sy - ruleT / 2f, mx + ruleT / 2f, sy + ruleT / 2f))
                    }
                }
                33 -> {
                    // stepped layers: a narrow box with the logo over a wider box with the name
                    val desc = if (!info.twoPages) descEl(infoT * 1.15f) else null
                    val h1 = zone.height() * 0.42f
                    val pad = S0 * 0.03f
                    val r1 = RectF(zone.centerX() - zone.width() * 0.25f, zone.top, zone.centerX() + zone.width() * 0.25f, zone.top + h1)
                    val r2 = RectF(zone.centerX() - zone.width() * 0.38f, r1.bottom, zone.centerX() + zone.width() * 0.38f, zone.bottom)
                    page.add(boxAround(r1, 0f)); page.add(boxAround(r2, 0f))
                    val inner1 = RectF(r1.left + pad, r1.top + pad, r1.right - pad, r1.bottom - pad)
                    stackIn(page, listOf(Row(listOf(if (hasLogo) logo(inner1.width() * 0.6f) else iconEl(listOf(typeIc[0]), inner1.height() * 0.45f)), hero = true, maxGrow = 1.5f)), inner1, gap, 0, fill = 0.9f)
                    val rows = ArrayList<Row>()
                    if (useSplit) kickerEl(S0 * 0.045f)?.let { rows.add(Row(listOf(it), widthCap = 0.6f)) }
                    rows.add(Row(listOf(nameEl(S0 * 0.12f)), hero = true, widthCap = 0.96f, maxGrow = 2.5f, gapBefore = 0.4f))
                    englishEl(S0 * 0.03f)?.let { rows.add(Row(listOf(it), gapBefore = 0.4f, widthCap = 0.8f)) }
                    desc?.let { rows.add(Row(listOf(it), widthCap = 0.96f)) }
                    stackIn(page, rows, RectF(r2.left + pad, r2.top + pad, r2.right - pad, r2.bottom - pad), gap * 0.8f, 0, fill = 0.9f)
                }
                35 -> {
                    // boxes side by side: the name in a wide box, the logo in a narrow one
                    val desc = if (!info.twoPages) descEl(infoT * 1.1f) else null
                    val g2 = zone.width() * 0.03f
                    val wL = zone.width() * 0.34f
                    val bh = minOf(zone.height(), zone.width() * (if (desc != null) 0.62f else 0.5f))
                    val bt = zone.top + (zone.height() - bh) / 2f
                    val rLogo = RectF(zone.right - wL, bt, zone.right, bt + bh)
                    val rName = RectF(zone.left, bt, zone.right - wL - g2, bt + bh)
                    val pad = S0 * 0.025f
                    page.add(boxAround(rLogo, 0f, true)); page.add(boxAround(rName, 0f, true))
                    val il = RectF(rLogo.left + pad, rLogo.top + pad, rLogo.right - pad, rLogo.bottom - pad)
                    stackIn(page, listOf(Row(listOf(if (hasLogo) logo(il.width()) else iconEl(listOf(typeIc[0]), il.width() * 0.6f / 0.82f)), hero = true, maxGrow = 1.2f, widthCap = 1f)), il, gap, 0, fill = 0.9f)
                    val rows = ArrayList<Row>()
                    if (useSplit) kickerEl(S0 * 0.04f)?.let { rows.add(Row(listOf(it), widthCap = 0.6f)) }
                    rows.add(Row(listOf(nameEl(S0 * 0.1f)), hero = true, widthCap = 1f, maxGrow = 2.5f, gapBefore = 0.4f))
                    englishEl(S0 * 0.026f)?.let { rows.add(Row(listOf(it), gapBefore = 0.4f, widthCap = 0.85f)) }
                    desc?.let { rows.add(Row(listOf(it), widthCap = 1f)) }
                    stackIn(page, rows, RectF(rName.left + pad, rName.top + pad, rName.right - pad, rName.bottom - pad), gap * 0.7f, 0, fill = 0.9f)
                }
                36 -> {
                    // a triangle with the logo (or symbol) in it, the name under it
                    val rows = ArrayList<Row>()
                    val tw = S0 * 0.42f
                    val tri = FrameEl().apply { shapeType = 16; wMm = tw; hMm = tw * 0.87f; thickMm = (S0 * 0.007f).coerceAtLeast(MIN_LINE_MM) }
                    rows.add(Row(listOf(tri), hero = true, maxGrow = 1.4f, widthCap = 0.55f))
                    if (useSplit) kickerEl(S0 * 0.045f)?.let { rows.add(Row(listOf(it), widthCap = 0.5f)) }
                    rows.add(Row(listOf(nameEl(S0 * 0.13f)), hero = true, widthCap = 0.88f, maxGrow = 2.5f, gapBefore = if (useSplit) 0.4f else 1f))
                    englishEl(S0 * 0.03f)?.let { rows.add(Row(listOf(it), gapBefore = 0.4f, widthCap = 0.7f)) }
                    if (!info.twoPages) descEl(infoT * 1.1f)?.let { rows.add(Row(listOf(it), widthCap = 0.88f)) }
                    stackIn(page, rows, zone, gap, 0, fill = 0.9f)
                    val tb = bb(tri)
                    val inner = if (hasLogo) logo(tb.width() * 0.42f) else iconEl(listOf(typeIc[0]), tb.width() * 0.3f / 0.82f)
                    fitW(inner, tb.width() * 0.42f)
                    if (bb(inner).height() > tb.height() * 0.42f) { inner.scaleBy(tb.height() * 0.42f / bb(inner).height()); inner.invalidate() }
                    moveCentre(inner, tb.centerX(), tb.top + tb.height() * 0.64f)
                    page.add(inner)
                }
                37 -> {
                    val rows = ArrayList(heroRows(S0 * 0.34f, S0 * 0.12f, kicker = false, nameCap = 0.8f))
                    if (!info.twoPages) descEl(infoT * 1.1f)?.let { rows.add(Row(listOf(it), widthCap = 0.85f)) }
                    stackIn(page, rows, zone, gap, -1, fill = 0.75f)
                }
                38 -> {
                    val rows = ArrayList<Row>()
                    if (hasLogo) rows.add(Row(listOf(logo(S0 * 0.34f)), hero = true, maxGrow = 1.4f, widthCap = 0.5f))
                    rows.add(Row(listOf(FrameEl().apply { shapeType = 17; filled = !hasLogo; wMm = S0 * 0.16f; hMm = S0 * 0.1f; thickMm = (S0 * 0.005f).coerceAtLeast(MIN_LINE_MM) }), widthCap = 0.3f, gapBefore = 0.7f))
                    if (useSplit) kickerEl(S0 * 0.045f)?.let { rows.add(Row(listOf(it), widthCap = 0.5f)) }
                    rows.add(Row(listOf(nameEl(S0 * 0.12f)), hero = true, widthCap = 0.82f, maxGrow = 2.2f, gapBefore = if (useSplit) 0.5f else 1.1f))
                    englishEl(S0 * 0.03f)?.let { rows.add(Row(listOf(it), gapBefore = 0.4f, widthCap = 0.7f)) }
                    if (!info.twoPages) descEl(infoT * 1.1f, 4)?.let { rows.add(Row(listOf(it), widthCap = 0.85f)) }
                    stackIn(page, rows, zone, gap, 0, fill = 0.9f)
                }
                39, 41, 42, 45, 47, 50, 51, 54, 56 -> {
                    if (layout == 56) giftTop?.let { gt ->
                        val mark = if (hasLogo) logo(gt.width() * 0.6f) else iconEl(listOf(typeIc[0]), gt.height() * 0.4f)
                        stackIn(page, listOf(Row(listOf(mark), hero = true, maxGrow = 1.5f, widthCap = 0.8f)), gt, gap, 0, fill = 0.8f)
                    }
                    if (layout == 50 && info.twoPages) stubRect?.let { sr ->
                        val pad = minOf(sr.width(), sr.height()) * 0.15f
                        stackIn(page, listOf(Row(listOf(iconEl(listOf(typeIc[0]), minOf(sr.width(), sr.height()) * 0.4f)), hero = true, maxGrow = 1.5f)), RectF(sr.left + pad, sr.top + pad, sr.right - pad, sr.bottom - pad), gap, 0, fill = 0.7f)
                    }
                    val rows = ArrayList<Row>()
                    if (layout == 56) {
                        if (useSplit) kickerEl(S0 * 0.045f)?.let { rows.add(Row(listOf(it), widthCap = 0.6f)) }
                        rows.add(Row(listOf(nameEl(S0 * 0.12f)), hero = true, widthCap = 0.96f, maxGrow = 2.5f, gapBefore = 0.4f))
                        englishEl(S0 * 0.03f)?.let { rows.add(Row(listOf(it), gapBefore = 0.4f, widthCap = 0.8f)) }
                    } else rows.addAll(heroRows(S0 * 0.38f, S0 * 0.13f, kicker = false, nameCap = 0.84f))
                    if (!info.twoPages) descEl(infoT * 1.15f)?.let { rows.add(Row(listOf(it), widthCap = 0.92f)) }
                    stackIn(page, rows, zone, gap, 0, fill = 0.92f)
                }
                43 -> {
                    // a phone screen: the logo as an app icon in a rounded box, then the name
                    val rows = ArrayList<Row>()
                    val mark = if (hasLogo) logo(S0 * 0.24f) else iconEl(listOf(typeIc[0]), S0 * 0.1f)
                    rows.add(Row(listOf(mark), hero = true, maxGrow = 1.4f, widthCap = 0.42f))
                    if (useSplit) kickerEl(S0 * 0.04f)?.let { rows.add(Row(listOf(it), widthCap = 0.6f, gapBefore = 1.4f)) }
                    rows.add(Row(listOf(nameEl(S0 * 0.11f)), hero = true, widthCap = 0.94f, maxGrow = 2.5f, gapBefore = if (useSplit) 0.4f else 1.4f))
                    englishEl(S0 * 0.028f)?.let { rows.add(Row(listOf(it), gapBefore = 0.4f, widthCap = 0.8f)) }
                    if (!info.twoPages) descEl(infoT * 1.1f)?.let { rows.add(Row(listOf(it), widthCap = 0.94f)) }
                    stackIn(page, rows, zone, gap, 0, fill = 0.9f)
                    val mb = bb(mark); val pad = minOf(mb.width(), mb.height()) * 0.14f
                    page.add(page.indexOf(mark), boxAround(mb, pad, true).apply { radiusMm = (mb.height() + 2 * pad) * 0.22f; thickMm = ruleT * 1.2f })
                }
                44 -> {
                    // a cup: the logo above it, the name cut out of its body, a saucer under it
                    val desc = if (!info.twoPages) descEl(infoT * 1.15f) else null
                    val logoH = if (hasLogo) zone.height() * 0.3f else zone.height() * 0.16f
                    val mark = if (hasLogo) logo(S0 * 0.3f) else iconEl(listOf(typeIc[0]), S0 * 0.1f)
                    if (bb(mark).height() > logoH) { mark.scaleBy(logoH / bb(mark).height()); mark.invalidate() }
                    minimums(mark)
                    val mh = bb(mark).height()
                    val cupTop = zone.top + mh + gap * 1.2f
                    val saucerH = (S0 * 0.012f).coerceAtLeast(1f)
                    var cw = zone.width() * 0.86f
                    var ch = cw * 0.62f
                    val availCup = zone.bottom - cupTop - saucerH - gap * 0.5f
                    if (ch > availCup) { ch = availCup; cw = ch / 0.62f }
                    val bw = cw * 0.8f
                    val body = RectF(zone.centerX() - bw / 2f, cupTop, zone.centerX() + bw / 2f, cupTop + ch)
                    val cup = shapeEl(23, cw, ch, true).apply { cx = body.left + cw / 2f; cy = body.centerY() }
                    moveCentre(mark, zone.centerX(), zone.top + mh / 2f); page.add(mark)
                    for (sx in listOf(-1f, 1f)) {
                        val st = shapeEl(20, mh * 0.8f, mh * 0.08f, thick = (S0 * 0.004f)).apply { rot = 90f }
                        moveCentre(st, zone.centerX() + sx * (bb(mark).width() / 2f + gap * 0.8f), zone.top + mh / 2f); page.add(st)
                    }
                    page.add(cup)
                    page.add(rule(zone.centerX() - bw * 0.6f, body.bottom + gap * 0.25f, zone.centerX() + bw * 0.6f, body.bottom + gap * 0.25f + saucerH))
                    val rows = ArrayList<Row>()
                    if (useSplit) kickerEl(ch * 0.1f)?.apply { knockout = true; decoration = 0 }?.let { rows.add(Row(listOf(it), widthCap = 0.7f)) }
                    rows.add(Row(listOf(nameEl(ch * 0.26f).apply { knockout = true }), hero = true, widthCap = 1f, maxGrow = 2f, gapBefore = 0.4f))
                    englishEl(ch * 0.06f)?.apply { knockout = true }?.let { rows.add(Row(listOf(it), gapBefore = 0.4f, widthCap = 0.8f)) }
                    desc?.apply { knockout = true }?.let { rows.add(Row(listOf(it), widthCap = 1f, gapBefore = 0.7f)) }
                    stackIn(page, rows, RectF(body.left + bw * 0.17f, body.top + ch * 0.1f, body.right - bw * 0.17f, body.bottom - ch * 0.1f), ch * 0.05f, 0, fill = 0.92f)
                }
                46 -> {
                    // a diagonal cut: solid above a slanted line, the name cut out of it on the right
                    val desc = if (!info.twoPages) descEl(infoT * 1.15f) else null
                    val bh = zone.height() * (if (hasLogo || desc != null) 0.62f else 0.9f)
                    val cut = shapeEl(25, zone.width(), bh, true).apply { cx = zone.centerX(); cy = zone.top + bh / 2f }
                    page.add(cut)
                    val pad = zone.width() * 0.05f
                    val nz = RectF(zone.left + zone.width() * 0.3f, zone.top + pad, zone.right - pad, zone.top + bh * 0.5f)
                    val els = ArrayList<Element>()
                    if (useSplit) kickerEl(nz.height() * 0.16f)?.apply { knockout = true; decoration = 0; align = 0 }?.let { els.add(it) }
                    els.add(nameEl(nz.height() * 0.5f).apply { knockout = true; align = 0 })
                    englishEl(nz.height() * 0.11f)?.apply { knockout = true; align = 0 }?.let { els.add(it) }
                    els.forEach { fitW(it, nz.width()); minimums(it) }
                    val eg = nz.height() * 0.05f
                    var th = els.sumOf { bb(it).height().toDouble() }.toFloat() + eg * (els.size - 1)
                    if (th > nz.height()) { val k = nz.height() / th; els.forEach { it.scaleBy(k); it.invalidate(); minimums(it) }; th = els.sumOf { bb(it).height().toDouble() }.toFloat() + eg * (els.size - 1) }
                    var y = nz.top + (nz.height() - th) / 2f
                    for (e in els) { val b0 = bb(e); moveCentre(e, nz.right - b0.width() / 2f, y + b0.height() / 2f); y += b0.height() + eg; page.add(e) }
                    val rows = ArrayList<Row>()
                    if (hasLogo) rows.add(Row(listOf(logo(S0 * 0.26f)), hero = true, maxGrow = 1.3f, widthCap = 0.55f))
                    desc?.let { rows.add(Row(listOf(it), widthCap = 1f)) }
                    if (rows.isNotEmpty()) stackIn(page, rows, RectF(zone.left, zone.top + bh + gap * 0.6f, zone.right, zone.bottom), gap * 0.7f, 0, fill = 0.9f)
                }
                48 -> {
                    // a comb: the name cut out of its solid back, the teeth under it
                    val rows0 = ArrayList<Row>()
                    val cw = zone.width() * 0.96f
                    val comb = shapeEl(27, cw, cw * 0.3f, true)
                    if (hasLogo) rows0.add(Row(listOf(logo(S0 * 0.26f)), hero = true, maxGrow = 1.3f, widthCap = 0.45f))
                    rows0.add(Row(listOf(comb), hero = true, maxGrow = 1.2f, widthCap = 1f, gapBefore = 1.2f))
                    englishEl(S0 * 0.03f)?.let { rows0.add(Row(listOf(it), gapBefore = 0.8f, widthCap = 0.7f)) }
                    if (!info.twoPages) descEl(infoT * 1.15f)?.let { rows0.add(Row(listOf(it), widthCap = 0.92f)) }
                    stackIn(page, rows0, zone, gap, 0, fill = 0.9f)
                    val cb = bb(comb)
                    val back = RectF(cb.left + cb.height() * 0.35f, cb.top + cb.height() * 0.07f, cb.right - cb.height() * 0.35f, cb.top + cb.height() * 0.48f)
                    stackIn(page, listOf(Row(listOf(nameEl(back.height() * 0.7f, full = true).apply { knockout = true }), hero = true, widthCap = 1f, maxGrow = 2f)), back, 0f, 0, fill = 0.95f)
                }
                49 -> {
                    // a spice jar: the logo, then a solid label with the name cut out of it
                    val rows = ArrayList<Row>()
                    rows.add(Row(listOf(if (hasLogo) logo(S0 * 0.28f) else iconEl(listOf(typeIc[0]), S0 * 0.1f)), hero = true, maxGrow = 1.3f, widthCap = 0.5f))
                    val lw = zone.width()
                    val label = shapeEl(0, lw, lw * 0.34f, true)
                    rows.add(Row(listOf(label), hero = true, maxGrow = 1.25f, widthCap = 1f, gapBefore = 1.2f))
                    if (!info.twoPages) descEl(infoT * 1.1f)?.let { rows.add(Row(listOf(it), widthCap = 0.92f, gapBefore = 1.2f)) }
                    stackIn(page, rows, zone, gap, 0, fill = 0.9f)
                    val lb = bb(label)
                    val pad = lb.height() * 0.12f
                    val inR = ArrayList<Row>()
                    if (useSplit) kickerEl(lb.height() * 0.12f)?.apply { knockout = true; decoration = 0 }?.let { inR.add(Row(listOf(it), widthCap = 0.6f)) }
                    inR.add(Row(listOf(nameEl(lb.height() * 0.42f).apply { knockout = true }), hero = true, widthCap = 0.9f, maxGrow = 2f, gapBefore = 0.4f))
                    englishEl(lb.height() * 0.09f)?.apply { knockout = true }?.let { inR.add(Row(listOf(it), gapBefore = 0.35f, widthCap = 0.7f)) }
                    stackIn(page, inR, RectF(lb.left + pad * 2f, lb.top + pad, lb.right - pad * 2f, lb.bottom - pad), lb.height() * 0.05f, 0, fill = 0.95f)
                }
                52 -> {
                    // a solid hexagon with the name cut out of it, the logo above it
                    val rows = ArrayList<Row>()
                    if (hasLogo) rows.add(Row(listOf(logo(S0 * 0.26f)), hero = true, maxGrow = 1.3f, widthCap = 0.45f))
                    val hw0 = zone.width() * 0.72f
                    val hex = shapeEl(30, hw0, hw0 * 1.06f, true)
                    rows.add(Row(listOf(hex), hero = true, maxGrow = 1.3f, widthCap = 0.8f))
                    stackIn(page, rows, zone, gap, 0, fill = 0.94f)
                    val hb = bb(hex)
                    val inner = RectF(hb.centerX() - hb.width() * 0.34f, hb.centerY() - hb.height() * 0.27f, hb.centerX() + hb.width() * 0.34f, hb.centerY() + hb.height() * 0.27f)
                    val inR = ArrayList<Row>()
                    if (!hasLogo) inR.add(Row(listOf(iconEl(listOf(typeIc[0]), inner.height() * 0.2f, knock = true)), widthCap = 0.4f))
                    if (useSplit) kickerEl(inner.height() * 0.1f)?.apply { knockout = true; decoration = 0 }?.let { inR.add(Row(listOf(it), widthCap = 0.7f)) }
                    inR.add(Row(listOf(nameEl(inner.height() * 0.28f).apply { knockout = true }), hero = true, widthCap = 1f, maxGrow = 2f, gapBefore = 0.4f))
                    englishEl(inner.height() * 0.07f)?.apply { knockout = true }?.let { inR.add(Row(listOf(it), gapBefore = 0.35f, widthCap = 0.8f)) }
                    if (!info.twoPages) descEl(infoT * 1.05f)?.apply { knockout = true }?.let { inR.add(Row(listOf(it), widthCap = 1f, gapBefore = 0.6f)) }
                    stackIn(page, inR, inner, inner.height() * 0.05f, 0, fill = 0.95f)
                }
                53 -> {
                    // a market scale: the logo, a beam with a pan at each end (a QR code on each), the name on the base
                    val q = qrs(S0 * 0.2f); q.forEach { minimums(it) }
                    val qs = q.maxOfOrNull { bb(it).height() } ?: 0f
                    val qw = q.maxOfOrNull { bb(it).width() } ?: S0 * 0.18f
                    val pw = qw * 1.3f
                    val beamT = (S0 * 0.01f).coerceAtLeast(1f)
                    val baseH0 = S0 * 0.14f
                    val mark = if (hasLogo) logo(S0 * 0.26f) else iconEl(listOf(typeIc[0]), S0 * 0.09f)
                    minimums(mark)
                    val panH = (if (q.isNotEmpty()) qs * 1.15f else pw * 0.4f) / 0.78f
                    var mh = bb(mark).height()
                    val need = mh + gap + beamT + gap * 0.6f + panH + gap + baseH0
                    if (need > zone.height()) { val over = need - zone.height(); val k = ((mh - over) / mh).coerceAtLeast(0.3f); mark.scaleBy(k); mark.invalidate(); minimums(mark); mh = bb(mark).height() }
                    val total = minOf(zone.height(), mh + gap + beamT + gap * 0.6f + panH + gap + baseH0)
                    val y0 = zone.top + (zone.height() - total) / 2f
                    var y = y0
                    moveCentre(mark, zone.centerX(), y + mh / 2f); page.add(mark); y += mh + gap
                    val bw = minOf(zone.width() * 0.86f, zone.width() - pw * 0.2f)
                    val beamY = y
                    page.add(rule(zone.centerX() - bw / 2f, beamY, zone.centerX() + bw / 2f, beamY + beamT))
                    y += beamT + gap * 0.6f
                    val baseTop = y0 + total - baseH0
                    page.add(rule(zone.centerX() - beamT, beamY, zone.centerX() + beamT, baseTop))
                    for ((i, sx) in listOf(1f, -1f).withIndex()) {
                        val px = zone.centerX() + sx * (bw / 2f - pw / 2f)
                        page.add(rule(px - ruleT / 2f, beamY + beamT, px + ruleT / 2f, y))
                        page.add(shapeEl(31, pw, panH, thick = ruleT * 1.2f).apply { cx = px; cy = y + panH / 2f })
                        q.getOrNull(i)?.let { e -> moveCentre(e, px, y + panH * 0.76f - bb(e).height() / 2f); page.add(e) }
                    }
                    val bwid = zone.width() * 0.88f
                    page.add(FrameEl().apply { filled = true; shapeType = 1; radiusMm = baseH0 * 0.12f; wMm = bwid; hMm = baseH0; cx = zone.centerX(); cy = baseTop + baseH0 / 2f })
                    val pad = baseH0 * 0.14f
                    val inR = ArrayList<Row>()
                    inR.add(Row(listOf(nameEl(baseH0 * 0.55f, full = true).apply { knockout = true }), hero = true, widthCap = 1f, maxGrow = 2f))
                    englishEl(baseH0 * 0.11f)?.apply { knockout = true }?.let { inR.add(Row(listOf(it), gapBefore = 0.3f, widthCap = 0.7f)) }
                    stackIn(page, inR, RectF(zone.centerX() - bwid / 2f + pad * 2f, baseTop + pad, zone.centerX() + bwid / 2f - pad * 2f, baseTop + baseH0 - pad), baseH0 * 0.04f, 0, fill = 0.95f)
                }
                55 -> {
                    // a map pin with the logo in its head, streets drawn behind its point
                    val rows = ArrayList<Row>()
                    val pw0 = S0 * 0.4f
                    val pin = shapeEl(32, pw0, pw0 * 1.3f, true)
                    rows.add(Row(listOf(pin), hero = true, maxGrow = 1.4f, widthCap = 0.6f))
                    if (useSplit) kickerEl(S0 * 0.045f)?.let { rows.add(Row(listOf(it), widthCap = 0.5f, gapBefore = 1.4f)) }
                    rows.add(Row(listOf(nameEl(S0 * 0.13f)), hero = true, widthCap = 0.86f, maxGrow = 2.2f, gapBefore = if (useSplit) 0.4f else 1.4f))
                    englishEl(S0 * 0.03f)?.let { rows.add(Row(listOf(it), gapBefore = 0.4f, widthCap = 0.7f)) }
                    if (!info.twoPages) descEl(infoT * 1.1f)?.let { rows.add(Row(listOf(it), widthCap = 0.88f)) }
                    stackIn(page, rows, zone, gap, 0, fill = 0.9f)
                    val pb = bb(pin); val r = pb.width() / 2f
                    val hole = RectF(pb.centerX() - r * 0.78f, pb.top + r - r * 0.78f, pb.centerX() + r * 0.78f, pb.top + r + r * 0.78f)
                    val mark = if (hasLogo) logo(hole.width() * 0.72f) else iconEl(listOf(typeIc[0]), hole.width() * 0.5f / 0.82f)
                    fitW(mark, hole.width() * 0.72f)
                    if (bb(mark).height() > hole.height() * 0.72f) { mark.scaleBy(hole.height() * 0.72f / bb(mark).height()); mark.invalidate() }
                    moveCentre(mark, hole.centerX(), hole.centerY()); page.add(mark)
                    val idx = page.indexOf(pin)
                    val sy = pb.bottom - pb.height() * 0.1f
                    val sw = zone.width() * 0.8f
                    page.add(idx, rule(zone.centerX() - sw / 2f, sy - ruleT * 3f, zone.centerX() + sw / 2f, sy - ruleT * 2f))
                    page.add(idx, rule(zone.centerX() - sw / 2f, sy, zone.centerX() + sw / 2f, sy + ruleT))
                }
                11 -> {
                    // a panel of vertical stripes with a clear circle cut out of it, holding the logo or symbol and the name
                    val desc = if (!info.twoPages) descEl(infoT * 1.2f) else null
                    desc?.let { fitW(it, zone.width() * 0.9f); minimums(it) }
                    val dh = desc?.let { bb(it).height() + gap } ?: 0f
                    val ph = minOf(zone.height() - dh, zone.width() * 1.1f)
                    val panel = FrameEl().apply { shapeType = 7; wMm = zone.width(); hMm = ph; thickMm = (zone.width() * 0.018f).coerceAtLeast(1.2f) }
                    val top = zone.top + (zone.height() - ph - dh) / 2f
                    moveCentre(panel, zone.centerX(), top + ph / 2f); page.add(panel)
                    val D = minOf(ph * 0.86f, zone.width() * 0.78f)
                    val hole = FrameEl().apply { filled = true; shapeType = 2; wMm = D; hMm = D; knockout = true }
                    moveCentre(hole, zone.centerX(), top + ph / 2f); page.add(hole)
                    val ring = FrameEl().apply { shapeType = 2; wMm = D * 0.9f; hMm = D * 0.9f; thickMm = (S0 * 0.005f).coerceAtLeast(MIN_LINE_MM) }
                    moveCentre(ring, zone.centerX(), top + ph / 2f); page.add(ring)
                    val r = D * 0.9f / 2f * 0.68f
                    val rows = ArrayList<Row>()
                    rows.add(Row(listOf(if (hasLogo) logo(D * 0.32f) else iconEl(listOf(typeIc[0]), D * 0.16f)), hero = true, maxGrow = 1.3f, widthCap = 0.6f))
                    if (useSplit) kickerEl(D * 0.07f)?.let { rows.add(Row(listOf(it), widthCap = 0.7f, gapBefore = 0.6f)) }
                    rows.add(Row(listOf(nameEl(D * 0.12f)), hero = true, widthCap = 1f, maxGrow = 2f, gapBefore = 0.4f))
                    englishEl(D * 0.035f)?.let { rows.add(Row(listOf(it), gapBefore = 0.4f, widthCap = 0.8f)) }
                    stackIn(page, rows, RectF(zone.centerX() - r * 1.15f, top + ph / 2f - r, zone.centerX() + r * 1.15f, top + ph / 2f + r), D * 0.035f, 0, fill = 0.92f)
                    desc?.let { moveCentre(it, zone.centerX(), top + ph + gap + bb(it).height() / 2f); page.add(it) }
                }
                13 -> {
                    // editorial: the name stacked large and set to the right, everything aligned to the right edge
                    val nameLines = name.trim().split(Regex("\\s+"))
                    val big = TextEl().apply { text = nameLines.joinToString("\n"); fontId = nameFont; weight = 800; sizeMm = S0 * 0.2f; align = 0; lineSpacing = 0.95f; this.name = "اسم البراند" }
                    fitW(big, zone.width() * 0.96f)
                    val others = listOfNotNull(englishEl(S0 * 0.032f)?.apply { align = 0 }, if (!info.twoPages) descEl(infoT * 1.2f)?.apply { align = 0 } else null)
                    others.forEach { fitW(it, zone.width()); minimums(it) }
                    val logoE = if (hasLogo) logo(S0 * 0.24f) else iconEl(listOf(typeIc[0]), S0 * 0.09f)
                    minimums(logoE)
                    val restH = others.sumOf { (bb(it).height() + gap * 0.5f).toDouble() }.toFloat() + bb(logoE).height() + gap
                    val avail = zone.height() - restH - gap * 0.6f
                    if (bb(big).height() > avail) { big.scaleBy(avail / bb(big).height()); big.invalidate() }
                    else { val f = minOf(avail / bb(big).height(), zone.width() * 0.96f / bb(big).width(), 2f); if (f > 1.01f) { big.scaleBy(f); big.invalidate() } }
                    minimums(big)
                    var y = zone.top
                    fun right(e: Element) { val b0 = bb(e); moveCentre(e, zone.right - b0.width() / 2f, y + b0.height() / 2f); page.add(e); y += b0.height() }
                    right(logoE); y += gap
                    right(big); y += gap * 0.6f
                    for (e in others) { right(e); y += gap * 0.5f }
                }
                14 -> {
                    // an arch (like a doorway) holding the logo or the shop's symbol, with a quiet name under it
                    val rows = ArrayList<Row>()
                    val aw = S0 * 0.4f
                    val arch = FrameEl().apply { shapeType = 8; wMm = aw; hMm = aw * 1.3f; filled = !hasLogo; thickMm = (S0 * 0.006f).coerceAtLeast(MIN_LINE_MM) }
                    rows.add(Row(listOf(arch), hero = true, maxGrow = 1.5f, widthCap = 0.55f))
                    if (useSplit) kickerEl(S0 * 0.045f)?.let { rows.add(Row(listOf(it), widthCap = 0.5f)) }
                    rows.add(Row(listOf(nameEl(S0 * 0.1f)), hero = true, widthCap = 0.7f, maxGrow = 1.6f, gapBefore = if (useSplit) 0.4f else 1f))
                    englishEl(S0 * 0.028f)?.let { rows.add(Row(listOf(it), gapBefore = 0.4f, widthCap = 0.7f)) }
                    if (!info.twoPages) descEl(infoT * 1.05f)?.let { rows.add(Row(listOf(it), widthCap = 0.85f)) }
                    stackIn(page, rows, zone, gap, 0, fill = 0.88f)
                    val ab = bb(arch)
                    val inner = if (hasLogo) logo(ab.width() * 0.7f) else iconEl(listOf(typeIc[0]), ab.width() * 0.55f / 0.82f, knock = true)
                    fitW(inner, ab.width() * 0.72f)
                    moveCentre(inner, ab.centerX(), ab.top + ab.height() * 0.56f)
                    page.add(inner)
                }
                15 -> {
                    // the name inside a label with cut corners, the logo above it
                    val rows = ArrayList<Row>()
                    if (hasLogo) rows.add(Row(listOf(logo(S0 * 0.34f)), hero = true, maxGrow = 1.4f, widthCap = 0.5f))
                    val tw = zone.width() * 0.9f
                    val tag = FrameEl().apply { shapeType = 9; wMm = tw; hMm = tw * 0.42f; radiusMm = tw * 0.07f; thickMm = (S0 * 0.007f).coerceAtLeast(MIN_LINE_MM) }
                    rows.add(Row(listOf(tag), hero = true, maxGrow = 1.25f, widthCap = 0.95f))
                    if (!info.twoPages) descEl(infoT * 1.2f)?.let { rows.add(Row(listOf(it), widthCap = 0.9f)) }
                    stackIn(page, rows, zone, gap, 0, fill = 0.9f)
                    val tb = bb(tag)
                    val inRows = ArrayList<Row>()
                    if (useSplit) kickerEl(tb.height() * 0.12f)?.let { inRows.add(Row(listOf(it), widthCap = 0.6f)) }
                    inRows.add(Row(listOf(nameEl(tb.height() * 0.4f)), hero = true, widthCap = 0.9f, maxGrow = 2f, gapBefore = 0.4f))
                    englishEl(tb.height() * 0.09f)?.let { inRows.add(Row(listOf(it), gapBefore = 0.35f, widthCap = 0.7f)) }
                    val pad = tb.height() * 0.13f
                    stackIn(page, inRows, RectF(tb.left + pad * 1.4f, tb.top + pad, tb.right - pad * 1.4f, tb.bottom - pad), tb.height() * 0.05f, 0, fill = 0.95f)
                }
                7 -> {
                    // a round stamp: double circle with the symbol (or logo), name and English name inside
                    val desc = if (!info.twoPages) descEl(infoT * 1.2f) else null
                    desc?.let { fitW(it, zone.width() * 0.9f); minimums(it) }
                    val dh = desc?.let { bb(it).height() + gap } ?: 0f
                    val D = minOf(zone.width() * 0.86f, zone.height() - dh)
                    val ring = FrameEl().apply { shapeType = 4; wMm = D; hMm = D; thickMm = (S0 * 0.006f).coerceAtLeast(MIN_LINE_MM) }
                    val top = zone.top + (zone.height() - D - dh) / 2f
                    moveCentre(ring, zone.centerX(), top + D / 2f)
                    page.add(ring)
                    val r = D / 2f * 0.66f
                    val rows = ArrayList<Row>()
                    rows.add(Row(listOf(if (hasLogo) logo(D * 0.3f) else iconEl(listOf(typeIc[0]), D * 0.16f)), hero = true, maxGrow = 1.3f, widthCap = 0.5f))
                    if (useSplit) kickerEl(D * 0.075f)?.let { rows.add(Row(listOf(it), widthCap = 0.7f, gapBefore = 0.6f)) }
                    rows.add(Row(listOf(nameEl(D * 0.12f)), hero = true, widthCap = 1f, maxGrow = 2f, gapBefore = 0.4f))
                    englishEl(D * 0.035f)?.let { rows.add(Row(listOf(it), gapBefore = 0.4f, widthCap = 0.8f)) }
                    stackIn(page, rows, RectF(zone.centerX() - r * 1.15f, top + D / 2f - r, zone.centerX() + r * 1.15f, top + D / 2f + r), D * 0.04f, 0, fill = 0.92f)
                    desc?.let { moveCentre(it, zone.centerX(), top + D + gap + bb(it).height() / 2f); page.add(it) }
                }
                8 -> {
                    val rows = ArrayList<Row>()
                    rows.add(Row(listOf(TextEl().apply {
                        text = "شكراً لزيارتكم"; fontId = thanksFonts[Math.floorMod(round + info.typeIndex, thanksFonts.size)]; weight = 700
                        sizeMm = S0 * 0.06f; decoration = 4; this.name = "عبارة شكر"
                    }), widthCap = 0.7f))
                    rows.addAll(heroRows(S0 * 0.38f, S0 * 0.13f, kicker = false, nameCap = 0.84f).mapIndexed { i, r -> if (i == 0) Row(r.els, r.hero, 1.4f, r.widthCap, r.maxGrow) else r })
                    if (!info.twoPages) descEl(infoT * 1.2f)?.let { rows.add(Row(listOf(it), widthCap = 0.9f)) }
                    stackIn(page, rows, zone, gap, 0, fill = 0.94f)
                }
                9 -> {
                    val rows = ArrayList<Row>()
                    if (hasLogo) rows.add(Row(listOf(logo(S0 * 0.34f)), hero = true, maxGrow = 1.4f, widthCap = 0.5f))
                    if (useSplit) kickerEl(S0 * 0.055f)?.let { rows.add(Row(listOf(it), widthCap = 0.5f)) }
                    rows.add(Row(listOf(nameEl(S0 * 0.12f)), hero = true, widthCap = 0.8f, maxGrow = 2.2f, gapBefore = if (useSplit) 0.4f else 1f))
                    englishEl(S0 * 0.03f)?.let { rows.add(Row(listOf(it), gapBefore = 0.4f, widthCap = 0.7f)) }
                    rows.add(Row(listOf(line(zone.width() * 0.6f, 6)), gapBefore = 0.7f))
                    if (!info.twoPages) descEl(infoT * 1.15f)?.let { rows.add(Row(listOf(it), widthCap = 0.85f, gapBefore = 0.7f)) }
                    stackIn(page, rows, zone, gap, 0, fill = 0.9f)
                }
                10 -> {
                    // without a logo, a filled circle with the shop's symbol cut out of it stands in for one
                    val rows = ArrayList<Row>()
                    var disc: FrameEl? = null
                    if (hasLogo) rows.add(Row(listOf(logo(S0 * 0.4f)), hero = true, maxGrow = 1.5f, widthCap = 0.6f))
                    else { disc = FrameEl().apply { filled = true; shapeType = 2; wMm = S0 * 0.3f; hMm = S0 * 0.3f }; rows.add(Row(listOf(disc), hero = true, maxGrow = 1.5f, widthCap = 0.45f)) }
                    if (useSplit && hasLogo) kickerEl(S0 * 0.04f)?.let { rows.add(Row(listOf(it), widthCap = 0.5f)) }
                    rows.add(Row(listOf(nameEl(S0 * 0.13f, full = !hasLogo)), hero = true, widthCap = 0.88f, maxGrow = 3f))
                    englishEl(S0 * 0.03f)?.let { rows.add(Row(listOf(it), gapBefore = 0.4f, widthCap = 0.75f)) }
                    if (!info.twoPages) descEl(infoT * 1.2f, 3)?.let { rows.add(Row(listOf(it), widthCap = 0.9f)) }
                    stackIn(page, rows, zone, gap, 0, fill = 0.94f)
                    disc?.let { c ->
                        val ic = iconEl(listOf(typeIc[0]), c.wMm * 0.62f / 0.82f, knock = true)
                        val b0 = bb(c)
                        moveCentre(ic, b0.centerX(), b0.centerY())
                        page.add(ic)
                    }
                }
                else -> {
                    val rows = ArrayList(heroRows(S0 * 0.42f, S0 * 0.13f, kicker = false, nameCap = 0.86f))
                    if (!info.twoPages) descEl(infoT * 1.2f, if (layout == 1) 3 else 0)?.let { rows.add(Row(listOf(it), widthCap = 0.9f)) }
                    stackIn(page, rows, zone, gap, 0, fill = 0.94f)
                }
            }
        }

        /** Builds the contact part in [zone] (aligned to its bottom); returns its top edge. */
        fun pageInfo(page: MutableList<Element>, zone: RectF, big: Float): Float {
            val T = infoT * big
            when (layout) {
                0 -> {
                    val shape = listOf(5, 6)[rnd.nextInt(2)]
                    val r = band(page, zone.centerX(), zone.width(), zone.bottom, shape, big)
                    val q = qrs(S0 * 0.17f * big)
                    var top = r.top
                    if (q.isNotEmpty()) top = stackIn(page, listOf(Row(q)), RectF(zone.left, zone.top, zone.right, top - gap * 0.6f), gap, 1).top
                    return top
                }
                2 -> {
                    val q = qrs(S0 * 0.19f * big)
                    val texts = listOfNotNull(phonesEl(T, oneLine = false, alignRight = q.isNotEmpty()), addressEl(T * 0.9f, alignRight = q.isNotEmpty()))
                    val tg = T * 0.6f
                    if (q.isEmpty()) {
                        val top = stackIn(page, texts.map { Row(listOf(it), gapBefore = 0.5f) }, zone, gap, 1).top
                        val ln = line(zone.width() * 0.9f, 7); minimums(ln); moveCentre(ln, zone.centerX(), top - gap * 0.6f); page.add(ln)
                        return bb(ln).top
                    }
                    // QR codes on the left, contact lines on the right
                    val qGap = zone.width() * 0.04f
                    q.forEach { minimums(it) }
                    val qw = q.sumOf { bb(it).width().toDouble() }.toFloat() + qGap * (q.size - 1)
                    val textW = zone.width() - qw - zone.width() * 0.06f
                    texts.forEach { fitW(it, textW); minimums(it) }
                    val th = texts.sumOf { bb(it).height().toDouble() }.toFloat() + tg * (texts.size - 1).coerceAtLeast(0)
                    val qh = q.maxOf { bb(it).height() }
                    val blockH = maxOf(th, qh)
                    val y0 = zone.bottom - blockH
                    var x = zone.left
                    for (e in q) { val bw = bb(e).width(); moveCentre(e, x + bw / 2f, y0 + blockH / 2f); x += bw + qGap; page.add(e) }
                    var y = y0 + (blockH - th) / 2f
                    for (e in texts) { val bx = bb(e); moveCentre(e, zone.right - bx.width() / 2f, y + bx.height() / 2f); y += bx.height() + tg; page.add(e) }
                    val ln = line(zone.width(), listOf(0, 2, 7)[rnd.nextInt(3)]); minimums(ln)
                    moveCentre(ln, zone.centerX(), y0 - gap * 0.7f - bb(ln).height() / 2f); page.add(ln)
                    return bb(ln).top
                }
                3, 14 -> {
                    val rows = ArrayList<Row>()
                    val q = qrs(MIN_QR_MM * big)
                    if (q.isNotEmpty()) rows.add(Row(q))
                    phonesEl(maxOf(MIN_TEXT_MM * 1.2f, infoT * 0.72f) * big, oneLine = true)?.let { rows.add(Row(listOf(it), gapBefore = 0.5f)) }
                    addressEl(maxOf(MIN_TEXT_MM * 1.1f, infoT * 0.65f) * big)?.let { rows.add(Row(listOf(it), gapBefore = 0.35f)) }
                    return stackIn(page, rows, zone, gap * 0.7f, 1).top
                }
                4 -> {
                    val rows = ArrayList<Row>()
                    rows.add(Row(listOf(line(zone.width() * 0.8f, 5))))
                    phonesEl(T * 1.1f, oneLine = phoneLines.size <= 3)?.let { rows.add(Row(listOf(it), gapBefore = 0.8f)) }
                    addressEl(T * 0.95f)?.let { rows.add(Row(listOf(it), gapBefore = 0.45f)) }
                    val q = qrs(S0 * 0.16f * big)
                    if (q.isNotEmpty()) rows.add(Row(q, gapBefore = 0.8f))
                    return stackIn(page, rows, zone, gap * 0.8f, 1).top
                }
                1, 10, 15 -> {
                    val rows = ArrayList<Row>()
                    val q = qrs(S0 * 0.17f * big)
                    if (q.isNotEmpty()) rows.add(Row(q))
                    val ph = phoneLines.map { p -> TextEl().apply { text = p; fontId = body; sizeMm = T; icons = phoneIcons.toMutableList(); iconSide = 1; decoration = 2; this.name = "أرقام الهاتف" } }
                    ph.chunked(2).forEach { rows.add(Row(it, gapBefore = 0.55f)) }
                    addressEl(T * 0.9f, deco = 3)?.let { rows.add(Row(listOf(it), gapBefore = 0.55f)) }
                    return stackIn(page, rows, zone, gap * 0.8f, 1).top
                }
                16 -> {
                    val rows = ArrayList<Row>()
                    rows.add(Row(listOf(line(zone.width() * 0.55f, 6))))
                    addressEl(T * 0.92f)?.let { rows.add(Row(listOf(it), gapBefore = 0.8f)) }
                    phonesEl(T * 1.05f, oneLine = phoneLines.size <= 3)?.let { rows.add(Row(listOf(it), gapBefore = 0.45f)) }
                    val q = qrs(S0 * 0.15f * big)
                    if (q.isNotEmpty()) rows.add(Row(q, gapBefore = 0.8f))
                    return stackIn(page, rows, zone, gap * 0.8f, 1).top
                }
                6, 7, 9, 11, 12, 18, 22, 27, 28, 31, 34, 37, 39, 41, 47, 49, 53, 56 -> {
                    val rows = ArrayList<Row>()
                    if (layout == 41) rows.add(Row(listOf(FrameEl().apply { shapeType = 20; wMm = zone.width(); hMm = S0 * 0.03f; thickMm = (S0 * 0.005f).coerceAtLeast(MIN_LINE_MM) })))
                    else rows.add(Row(listOf(line(zone.width() * (if (layout == 37) 0.85f else 0.7f), when (layout) { 7, 34 -> 7; 11, 37 -> 2; 12, 18, 49, 56 -> 1; 22 -> 3; 27, 39, 47, 53 -> 0; 28 -> 5; 31 -> 4; else -> 6 }))))
                    phonesEl(T * 1.05f, oneLine = phoneLines.size <= 3)?.let { rows.add(Row(listOf(it), gapBefore = 0.8f)) }
                    addressEl(T * 0.92f)?.let { rows.add(Row(listOf(it), gapBefore = 0.45f)) }
                    val q = if (layout == 53) emptyList() else qrs(S0 * 0.15f * big)
                    if (q.isNotEmpty()) rows.add(Row(q, gapBefore = 0.8f))
                    return stackIn(page, rows, zone, gap * 0.8f, 1).top
                }
                17 -> {
                    val rows = ArrayList<Row>()
                    val side = listOfNotNull(phonesEl(T, oneLine = false), addressEl(T * 0.92f))
                    if (side.isNotEmpty()) rows.add(Row(side))
                    val q = qrs(S0 * 0.15f * big)
                    if (q.isNotEmpty()) rows.add(Row(q, gapBefore = 0.8f))
                    val r = stackIn(page, rows, zone, gap * 0.8f, 1)
                    val ln = line(zone.width() * 0.8f, 0); minimums(ln); moveCentre(ln, zone.centerX(), r.top - gap * 0.8f); page.add(ln)
                    return bb(ln).top
                }
                30, 44, 55 -> {
                    val rows = ArrayList<Row>()
                    addressEl(T * 0.92f)?.let { rows.add(Row(listOf(it))) }
                    val q = qrs(S0 * 0.15f * big)
                    val mid = ArrayList<Element>()
                    q.getOrNull(0)?.let { mid.add(it) }
                    phonesEl(T * 1.05f, oneLine = false)?.let { mid.add(it) }
                    q.getOrNull(1)?.let { mid.add(it) }
                    if (mid.isNotEmpty()) rows.add(Row(mid, gapBefore = 0.8f))
                    return stackIn(page, rows, zone, gap * 0.8f, 1).top
                }
                20 -> {
                    // a grid: contact lines and QR codes in two cells, ruled off from the name above
                    val q = qrs(S0 * 0.15f * big); q.forEach { minimums(it) }
                    val texts = listOfNotNull(phonesEl(T, oneLine = false), addressEl(T * 0.9f))
                    val qGap = zone.width() * 0.04f
                    val qw = if (q.isEmpty()) 0f else q.sumOf { bb(it).width().toDouble() }.toFloat() + qGap * (q.size - 1)
                    val split = if (q.isEmpty()) 0f else qw + zone.width() * 0.08f
                    texts.forEach { fitW(it, zone.width() - split - zone.width() * 0.04f); minimums(it) }
                    val tg = T * 0.6f
                    val th = texts.sumOf { bb(it).height().toDouble() }.toFloat() + tg * (texts.size - 1).coerceAtLeast(0)
                    val qh = q.maxOfOrNull { bb(it).height() } ?: 0f
                    val blockH = maxOf(th, qh)
                    val y0 = zone.bottom - blockH
                    val rc = if (q.isEmpty()) zone.centerX() else zone.left + split + (zone.width() - split) / 2f
                    var y = y0 + (blockH - th) / 2f
                    for (e in texts) { val b0 = bb(e); moveCentre(e, rc, y + b0.height() / 2f); y += b0.height() + tg; page.add(e) }
                    var x = zone.left
                    for (e in q) { val b0 = bb(e); moveCentre(e, x + b0.width() / 2f, y0 + blockH / 2f); x += b0.width() + qGap; page.add(e) }
                    val ry = y0 - gap * 0.9f
                    page.add(rule(m, ry - ruleT, W - m, ry))
                    if (q.isNotEmpty()) { val vx = zone.left + split - zone.width() * 0.04f; page.add(rule(vx - ruleT / 2f, ry, vx + ruleT / 2f, H - m)) }
                    return ry - ruleT
                }
                25 -> {
                    // two columns under a rule: description and address on the right, numbers and QR codes on the left
                    val colGap = zone.width() * 0.08f; val cw = (zone.width() - colGap) / 2f
                    val right = listOfNotNull(if (!info.twoPages) descEl(T * 1.05f) else null, addressEl(T * 0.92f))
                    val q = qrs(S0 * 0.14f * big)
                    val left = listOfNotNull(phonesEl(T, oneLine = false))
                    val tg = T * 0.7f
                    (right + left).forEach { fitW(it, cw); minimums(it) }
                    q.forEach { minimums(it) }
                    val qGap = cw * 0.06f
                    val qw = if (q.isEmpty()) 0f else q.sumOf { bb(it).width().toDouble() }.toFloat() + qGap * (q.size - 1)
                    if (qw > cw) q.forEach { it.scaleBy(cw / qw); it.invalidate(); minimums(it) }
                    val qh = q.maxOfOrNull { bb(it).height() } ?: 0f
                    val rh = right.sumOf { bb(it).height().toDouble() }.toFloat() + tg * (right.size - 1).coerceAtLeast(0)
                    val lh = left.sumOf { bb(it).height().toDouble() }.toFloat() + (if (q.isNotEmpty()) qh + (if (left.isNotEmpty()) tg * 1.3f else 0f) else 0f)
                    val blockH = maxOf(rh, lh)
                    val y0 = zone.bottom - blockH
                    val rx = zone.right - cw / 2f; val lx = zone.left + cw / 2f
                    var y = y0 + (blockH - rh) / 2f
                    for (e in right) { val b0 = bb(e); moveCentre(e, rx, y + b0.height() / 2f); y += b0.height() + tg; page.add(e) }
                    y = y0 + (blockH - lh) / 2f
                    for (e in left) { val b0 = bb(e); moveCentre(e, lx, y + b0.height() / 2f); y += b0.height() + tg * 1.3f; page.add(e) }
                    val qwAll = q.sumOf { bb(it).width().toDouble() }.toFloat() + qGap * (q.size - 1)
                    var x = lx - qwAll / 2f
                    for (e in q) { val b0 = bb(e); moveCentre(e, x + b0.width() / 2f, y + qh / 2f); x += b0.width() + qGap; page.add(e) }
                    if (right.isNotEmpty() && (left.isNotEmpty() || q.isNotEmpty())) page.add(rule(zone.centerX() - ruleT / 2f, y0, zone.centerX() + ruleT / 2f, zone.bottom))
                    val ry = y0 - gap * 0.8f
                    page.add(rule(zone.left, ry - ruleT, zone.right, ry))
                    return ry - ruleT
                }
                33 -> {
                    // the widest step: the contacts in a full-width box
                    val pad = S0 * 0.03f
                    val rows = ArrayList<Row>()
                    phonesEl(T * 1.05f, oneLine = phoneLines.size <= 3)?.let { rows.add(Row(listOf(it))) }
                    addressEl(T * 0.92f)?.let { rows.add(Row(listOf(it), gapBefore = 0.45f)) }
                    val q = qrs(S0 * 0.15f * big)
                    if (q.isNotEmpty()) rows.add(Row(q, gapBefore = 0.8f))
                    val r = stackIn(page, rows, RectF(zone.left + pad, zone.top, zone.right - pad, zone.bottom - pad), gap * 0.8f, 1)
                    val box = RectF(zone.left, r.top - pad, zone.right, zone.bottom)
                    page.add(boxAround(box, 0f))
                    return box.top
                }
                35 -> {
                    // two boxes: the QR codes in a narrow one, the contacts in a wide one
                    val pad = S0 * 0.025f
                    val q = qrs(S0 * 0.14f * big); q.forEach { minimums(it) }
                    val g2 = zone.width() * 0.03f
                    val qGap = pad
                    val qw = if (q.isEmpty()) 0f else q.sumOf { bb(it).width().toDouble() }.toFloat() + qGap * (q.size - 1) + 2 * pad
                    val texts = listOfNotNull(phonesEl(T, oneLine = false), addressEl(T * 0.9f))
                    val tw = zone.width() - (if (q.isEmpty()) 0f else qw + g2) - 2 * pad
                    texts.forEach { fitW(it, tw); minimums(it) }
                    val tg = T * 0.6f
                    val th = texts.sumOf { bb(it).height().toDouble() }.toFloat() + tg * (texts.size - 1).coerceAtLeast(0)
                    val qh = q.maxOfOrNull { bb(it).height() } ?: 0f
                    val bh = maxOf(th, qh) + 2 * pad
                    val top = zone.bottom - bh
                    val rT = RectF(zone.right - tw - 2 * pad, top, zone.right, zone.bottom)
                    page.add(boxAround(rT, 0f, true))
                    var y = top + (bh - th) / 2f
                    for (e in texts) { val b0 = bb(e); moveCentre(e, rT.centerX(), y + b0.height() / 2f); y += b0.height() + tg; page.add(e) }
                    if (q.isNotEmpty()) {
                        val rQ = RectF(zone.left, top, zone.left + qw, zone.bottom)
                        page.add(boxAround(rQ, 0f, true))
                        var x = rQ.left + pad
                        for (e in q) { val b0 = bb(e); moveCentre(e, x + b0.width() / 2f, top + bh / 2f); x += b0.width() + qGap; page.add(e) }
                    }
                    return top
                }
                42 -> {
                    // a till receipt: dashed rules around the contact lines, the QR codes under them
                    val rows = ArrayList<Row>()
                    rows.add(Row(listOf(line(zone.width() * 0.95f, 3))))
                    phonesEl(T * 1.05f, oneLine = false)?.let { rows.add(Row(listOf(it), gapBefore = 0.7f)) }
                    addressEl(T * 0.92f)?.let { rows.add(Row(listOf(it), gapBefore = 0.45f)) }
                    rows.add(Row(listOf(line(zone.width() * 0.95f, 3)), gapBefore = 0.7f))
                    val q = qrs(S0 * 0.15f * big)
                    if (q.isNotEmpty()) rows.add(Row(q, gapBefore = 0.7f))
                    return stackIn(page, rows, zone, gap * 0.8f, 1).top
                }
                43 -> {
                    // the QR codes, then the numbers cut out of a solid call button, the address under it
                    val addr = addressEl(T * 0.9f)
                    var bottom = zone.bottom
                    addr?.let { fitW(it, zone.width()); minimums(it); moveCentre(it, zone.centerX(), bottom - bb(it).height() / 2f); page.add(it); bottom = bb(it).top - gap * 0.6f }
                    val r = band(page, zone.centerX(), zone.width() * 0.9f, bottom, 1, big, withAddress = false)
                    var top = if (r.height() > 0f) r.top else bottom
                    val q = qrs(S0 * 0.15f * big)
                    if (q.isNotEmpty()) top = stackIn(page, listOf(Row(q)), RectF(zone.left, zone.top, zone.right, top - gap * 0.7f), gap, 1).top
                    return top
                }
                45 -> {
                    // QR codes on both sides with the numbers between, the address over a doorstep line
                    val rows = ArrayList<Row>()
                    val q = qrs(S0 * 0.15f * big)
                    val mid = ArrayList<Element>()
                    q.getOrNull(0)?.let { mid.add(it) }
                    phonesEl(T * 1.05f, oneLine = false)?.let { mid.add(it) }
                    q.getOrNull(1)?.let { mid.add(it) }
                    if (mid.isNotEmpty()) rows.add(Row(mid))
                    addressEl(T * 0.92f)?.let { rows.add(Row(listOf(it), gapBefore = 0.8f)) }
                    rows.add(Row(listOf(line(zone.width(), 0).apply { thickMm = maxOf(thickMm, 1f) }), gapBefore = 0.6f))
                    return stackIn(page, rows, zone, gap * 0.8f, 1).top
                }
                50 -> {
                    // a ticket: the QR codes in the stub, the contacts in the main part
                    val q = qrs(S0 * 0.14f * big)
                    stubRect?.let { sr ->
                        val pad = minOf(sr.width(), sr.height()) * 0.1f
                        val inner = RectF(sr.left + pad, sr.top + pad, sr.right - pad, sr.bottom - pad)
                        if (q.isNotEmpty()) {
                            if (sr.width() >= sr.height()) stackIn(page, listOf(Row(q)), inner, gap, 0, fill = 1f)
                            else stackIn(page, q.map { Row(listOf(it)) }, inner, gap * 0.6f, 0, fill = 1f)
                        } else stackIn(page, listOf(Row(listOf(iconEl(listOf(typeIc[0]), minOf(inner.width(), inner.height()) * 0.5f)), hero = true, maxGrow = 1.5f)), inner, gap, 0, fill = 0.7f)
                    }
                    val rows = ArrayList<Row>()
                    rows.add(Row(listOf(line(zone.width() * 0.7f, 3))))
                    phonesEl(T * 1.05f, oneLine = phoneLines.size <= 3)?.let { rows.add(Row(listOf(it), gapBefore = 0.8f)) }
                    addressEl(T * 0.92f)?.let { rows.add(Row(listOf(it), gapBefore = 0.45f)) }
                    return stackIn(page, rows, zone, gap * 0.8f, 1).top
                }
                51 -> {
                    // a clay oven's mouth: a solid half circle at the bottom, loaves around it,
                    // the QR codes on white squares and the contacts cut out inside it
                    val R = zone.width() / 2f
                    val arch = FrameEl().apply { filled = true; shapeType = 8; wMm = 2 * R; hMm = R; cx = zone.centerX(); cy = zone.bottom - R / 2f }
                    page.add(arch)
                    val inner = RectF(zone.centerX() - R * 0.66f, zone.bottom - R * 0.7f, zone.centerX() + R * 0.66f, zone.bottom - R * 0.06f)
                    val q = qrs(S0 * 0.14f * big)
                    val rows = ArrayList<Row>()
                    if (q.isNotEmpty()) rows.add(Row(q))
                    phonesEl(T, oneLine = phoneLines.size <= 3, knock = true)?.let { rows.add(Row(listOf(it), gapBefore = 0.7f)) }
                    addressEl(T * 0.88f, knock = true)?.let { rows.add(Row(listOf(it), gapBefore = 0.4f)) }
                    stackIn(page, rows, inner, gap * 0.7f, 0, fill = 1f)
                    for (e in q) {
                        val b0 = bb(e); val pad = b0.width() * 0.06f
                        val sq = FrameEl().apply { filled = true; knockout = true; shapeType = 1; radiusMm = pad; wMm = b0.width() + 2 * pad; hMm = b0.height() + 2 * pad; cx = b0.centerX(); cy = b0.centerY() }
                        page.add(page.indexOf(e), sq)
                    }
                    val lr = R * 1.1f; val ll = zone.width() * 0.09f
                    for (k in 0 until 5) {
                        val ang = Math.toRadians(180.0 + 22.5 + k * 33.75)
                        val x = zone.centerX() + (lr * kotlin.math.cos(ang)).toFloat(); val y = zone.bottom + (lr * kotlin.math.sin(ang)).toFloat()
                        page.add(shapeEl(34, ll, ll * 0.42f, true).apply { cx = x; cy = y; rot = (Math.toDegrees(ang) + 90.0).toFloat() + 90f })
                    }
                    return zone.bottom - lr - ll * 0.6f
                }
                52 -> {
                    // QR codes in outline hexagons, the contacts above them
                    val rows = ArrayList<Row>()
                    rows.add(Row(listOf(line(zone.width() * 0.7f, 0))))
                    phonesEl(T * 1.05f, oneLine = phoneLines.size <= 3)?.let { rows.add(Row(listOf(it), gapBefore = 0.8f)) }
                    addressEl(T * 0.92f)?.let { rows.add(Row(listOf(it), gapBefore = 0.45f)) }
                    val q = qrs(S0 * 0.14f * big)
                    val hexPad = S0 * 0.05f
                    if (q.isNotEmpty()) rows.add(Row(q, gapBefore = 0.8f + hexPad / gap))
                    val r = stackIn(page, rows, RectF(zone.left, zone.top, zone.right, zone.bottom - hexPad * 0.8f), gap * 0.8f, 1)
                    for (e in q) { val b0 = bb(e); val s = maxOf(b0.width(), b0.height()) * 1.38f; page.add(shapeEl(30, s, s * 1.06f).apply { cx = b0.centerX(); cy = b0.centerY() }) }
                    return r.top
                }
                54 -> {
                    // a menu: label on the right, a dotted leader, the value on the left, between two rules
                    val items = ArrayList<Pair<String, String>>()
                    phoneLines.forEach { items.add(Pair("هاتف", it)) }
                    info.address.trim().takeIf { it.isNotEmpty() }?.let { items.add(Pair("العنوان", it.lines().map { l -> l.trim() }.filter { l -> l.isNotEmpty() }.joinToString("\n"))) }
                    val q = qrs(S0 * 0.15f * big)
                    var bottom = zone.bottom
                    var top = bottom
                    if (q.isNotEmpty()) { top = stackIn(page, listOf(Row(q)), zone, gap, 1).top; bottom = top - gap * 0.9f }
                    if (items.isNotEmpty()) {
                        val lab = items.map { (l, _) -> TextEl().apply { text = l; fontId = body; weight = 700; sizeMm = T; align = 0; this.name = "عنوان سطر" } }
                        val vals = items.map { (l, v) -> if (l == "هاتف") TextEl().apply { text = v; fontId = body; sizeMm = T; align = 2; icons = phoneIcons.toMutableList(); iconSide = 1; this.name = "أرقام الهاتف" } else TextEl().apply { text = v; fontId = body; sizeMm = T * 0.9f; align = 2; this.name = "العنوان" } }
                        lab.forEach { minimums(it) }
                        val labW = lab.maxOf { bb(it).width() }
                        vals.forEach { fitW(it, zone.width() - labW - zone.width() * 0.2f); minimums(it) }
                        val rg = T * 0.7f
                        val rh = items.indices.map { maxOf(bb(lab[it]).height(), bb(vals[it]).height()) }
                        val bh = rh.sum() + rg * (items.size - 1)
                        val l2 = bottom - ruleT; val blockTop = l2 - gap * 0.7f - bh
                        page.add(rule(zone.left, l2, zone.right, l2 + ruleT))
                        var y = blockTop
                        for (i in items.indices) {
                            val bl = bb(lab[i]); moveCentre(lab[i], zone.right - bl.width() / 2f, y + rh[i] / 2f); page.add(lab[i])
                            val bv = bb(vals[i]); moveCentre(vals[i], zone.left + bv.width() / 2f, y + rh[i] / 2f); page.add(vals[i])
                            val dx0 = zone.left + bv.width() + T * 0.8f; val dx1 = zone.right - bl.width() - T * 0.8f
                            if (dx1 - dx0 > T * 2f) { val ln = line(dx1 - dx0, 4); minimums(ln); moveCentre(ln, (dx0 + dx1) / 2f, y + rh[i] / 2f + T * 0.25f); page.add(ln) }
                            y += rh[i] + rg
                        }
                        val l1 = blockTop - gap * 0.7f - ruleT
                        page.add(rule(zone.left, l1, zone.right, l1 + ruleT))
                        top = l1
                    }
                    return top
                }
                36 -> {
                    // three columns: numbers, address, QR codes
                    val rows = ArrayList<Row>()
                    rows.add(Row(listOf(line(zone.width() * 0.8f, 0))))
                    val cols = ArrayList<Element>()
                    phonesEl(T, oneLine = false)?.let { cols.add(it) }
                    addressEl(T * 0.9f)?.let { cols.add(it) }
                    cols.addAll(qrs(S0 * 0.13f * big))
                    if (cols.isNotEmpty()) rows.add(Row(cols, gapBefore = 0.8f))
                    return stackIn(page, rows, zone, gap * 0.8f, 1).top
                }
                13, 32, 46, 48 -> {
                    // right-aligned contact lines; QR codes on the left
                    val q = qrs(S0 * 0.15f * big); q.forEach { minimums(it) }
                    val texts = listOfNotNull(phonesEl(T, oneLine = false, alignRight = true), addressEl(T * 0.9f, alignRight = true))
                    val qw = if (q.isEmpty()) 0f else q.sumOf { bb(it).width().toDouble() }.toFloat() + zone.width() * 0.03f * (q.size - 1) + zone.width() * 0.06f
                    texts.forEach { fitW(it, zone.width() - qw); minimums(it) }
                    val tg = T * 0.6f
                    val th = texts.sumOf { bb(it).height().toDouble() }.toFloat() + tg * (texts.size - 1).coerceAtLeast(0)
                    val qh = q.maxOfOrNull { bb(it).height() } ?: 0f
                    val blockH = maxOf(th, qh)
                    val y0 = zone.bottom - blockH
                    var y = y0 + (blockH - th)
                    for (e in texts) { val b0 = bb(e); moveCentre(e, zone.right - b0.width() / 2f, y + b0.height() / 2f); y += b0.height() + tg; page.add(e) }
                    var x = zone.left
                    for (e in q) { val b0 = bb(e); moveCentre(e, x + b0.width() / 2f, zone.bottom - b0.height() / 2f); x += b0.width() + zone.width() * 0.03f; page.add(e) }
                    val ln = line(zone.width(), 0); minimums(ln)
                    moveCentre(ln, zone.centerX(), y0 - gap * 0.7f - bb(ln).height() / 2f); page.add(ln)
                    return bb(ln).top
                }
                8, 19, 21, 23, 24, 26, 29, 38, 40 -> {
                    val shape = when (layout) { 8, 23, 38 -> 1; 19 -> 9; 29 -> 6; 40 -> 5; else -> 0 }
                    val bw = when (layout) { 8, 19, 38 -> 0.94f; else -> 1f }
                    val r = band(page, zone.centerX(), zone.width() * bw, zone.bottom, shape, big)
                    val q = qrs(S0 * (if (layout == 26) 0.2f else 0.16f) * big)
                    var top = r.top
                    if (q.isNotEmpty()) {
                        val pad = if (layout == 24) S0 * 0.014f else 0f
                        top = stackIn(page, listOf(Row(q)), RectF(zone.left, zone.top, zone.right, top - gap * 0.7f - pad), gap, 1).top
                        if (layout == 24) {
                            for (e in q) { val b0 = bb(e); page.add(FrameEl().apply { shapeType = 3; wMm = b0.width() + 2 * pad; hMm = b0.height() + 2 * pad; thickMm = ruleT * 0.7f; cx = b0.centerX(); cy = b0.centerY() }) }
                            top -= pad
                        }
                    }
                    return top
                }
                else -> {
                    val r = band(page, zone.centerX(), zone.width(), zone.bottom, 0, big)
                    val q = qrs(S0 * 0.16f * big)
                    var top = r.top
                    if (q.isNotEmpty()) top = stackIn(page, listOf(Row(q)), RectF(zone.left, zone.top, zone.right, top - gap * 0.7f), gap, 1).top
                    return top
                }
            }
        }

        fun framePage(page: MutableList<Element>): RectF {
            val fr = FrameEl().apply {
                wMm = W - 2 * m; hMm = H - 2 * m; cx = W / 2f; cy = H / 2f
                thickMm = (S0 * listOf(0.005f, 0.009f)[rnd.nextInt(2)]).coerceAtLeast(MIN_LINE_MM); shapeType = 0
            }
            page.add(0, fr)
            return RectF(m, m, W - m, H - m)
        }

        /** Page decoration for some styles; returns the area left inside it. */
        fun decorate(page: MutableList<Element>): RectF {
            return when (layout) {
                5 -> framePage(page)
                6 -> {
                    val w = safe.width()
                    val top = motifStrip(w); val bot = motifStrip(w)
                    moveCentre(top, W / 2f, safe.top + bb(top).height() / 2f)
                    moveCentre(bot, W / 2f, safe.bottom - bb(bot).height() / 2f)
                    page.add(top); page.add(bot)
                    RectF(safe.left, bb(top).bottom + gap * 1.2f, safe.right, bb(bot).top - gap * 1.2f)
                }
                12 -> {
                    // the shop's symbols all over the page, a clear card cut out of the middle
                    val ip = S0 * 0.05f
                    val size = ip / 0.82f
                    val pitch = ip * 2.1f
                    val rowsN = ((H - 2 * m) / pitch).toInt().coerceAtLeast(2)
                    val perRow = ((W - 2 * m) / pitch).toInt().coerceAtLeast(2)
                    for (r in 0 until rowsN) {
                        val ids = (0 until perRow).map { typeIc[(it + r) % typeIc.size] }
                        val row = iconEl(ids, size).apply { iconGapScale = (pitch - ip) / ip; this.name = "نقشة" }
                        val shift = if (r % 2 == 1) pitch / 2f else 0f
                        moveCentre(row, W / 2f + shift - pitch / 4f, m + pitch * (r + 0.5f) + ((H - 2 * m) - rowsN * pitch) / 2f)
                        page.add(row)
                    }
                    val cw = (W - 2 * m) * 0.7f; val ch = (H - 2 * m) * 0.76f
                    val card = FrameEl().apply { filled = true; knockout = true; shapeType = 1; wMm = cw; hMm = ch; radiusMm = S0 * 0.04f; cx = W / 2f; cy = H / 2f }
                    page.add(card)
                    val edge = FrameEl().apply { shapeType = 1; wMm = cw * 0.96f; hMm = ch - cw * 0.04f; radiusMm = S0 * 0.03f; thickMm = (S0 * 0.004f).coerceAtLeast(MIN_LINE_MM); cx = W / 2f; cy = H / 2f }
                    page.add(edge)
                    val pad = cw * 0.08f
                    RectF(W / 2f - cw / 2f + pad, H / 2f - ch / 2f + pad, W / 2f + cw / 2f - pad, H / 2f + ch / 2f - pad)
                }
                16 -> {
                    val fr = FrameEl().apply {
                        wMm = W - 2 * m; hMm = H - 2 * m; cx = W / 2f; cy = H / 2f; shapeType = 10
                        thickMm = (S0 * 0.0035f).coerceAtLeast(MIN_LINE_MM)
                    }
                    page.add(0, fr)
                    val cIn = (minOf(fr.wMm, fr.hMm) * 0.11f).coerceAtLeast(fr.thickMm * 10f) * 0.7f + fr.thickMm * 4f
                    RectF(m + cIn, m + cIn, W - m - cIn, H - m - cIn)
                }
                17 -> {
                    val outer = FrameEl().apply { wMm = W - 2 * m; hMm = H - 2 * m; cx = W / 2f; cy = H / 2f; shapeType = 0; thickMm = (S0 * 0.009f).coerceAtLeast(MIN_LINE_MM) }
                    val ins = outer.thickMm + S0 * 0.012f
                    val inner = FrameEl().apply { wMm = W - 2 * m - 2 * ins; hMm = H - 2 * m - 2 * ins; cx = W / 2f; cy = H / 2f; shapeType = 0; thickMm = ruleT * 0.8f }
                    page.add(0, inner); page.add(0, outer)
                    val inset = ins + inner.thickMm + gap
                    RectF(m + inset, m + inset, W - m - inset, H - m - inset)
                }
                20 -> {
                    page.add(0, FrameEl().apply { wMm = W - 2 * m; hMm = H - 2 * m; cx = W / 2f; cy = H / 2f; shapeType = 0; thickMm = ruleT })
                    RectF(m + gap, m + gap, W - m - gap, H - m - gap)
                }
                25 -> {
                    // a newspaper masthead: a thick and a thin rule at the top and the bottom
                    val tk = (S0 * 0.012f).coerceAtLeast(1f); val tn = ruleT
                    page.add(0, rule(safe.left, safe.top, safe.right, safe.top + tk))
                    page.add(0, rule(safe.left, safe.top + tk + tn * 1.6f, safe.right, safe.top + tk + tn * 2.6f))
                    page.add(0, rule(safe.left, safe.bottom - tk, safe.right, safe.bottom))
                    page.add(0, rule(safe.left, safe.bottom - tk - tn * 2.6f, safe.right, safe.bottom - tk - tn * 1.6f))
                    val e = tk + tn * 2.6f + gap
                    RectF(safe.left, safe.top + e, safe.right, safe.bottom - e)
                }
                28 -> {
                    // a column of the shop's symbols down the right-hand edge
                    val cw = safe.width() * 0.13f
                    val ip = cw * 0.62f
                    val pitch = ip * 1.75f
                    val n = (safe.height() / pitch).toInt().coerceAtLeast(2)
                    val off = (safe.height() - n * pitch) / 2f
                    for (i in 0 until n) {
                        val ic = iconEl(listOf(typeIc[i % typeIc.size]), ip / 0.82f).apply { this.name = "نقشة" }
                        moveCentre(ic, safe.right - cw / 2f, safe.top + off + pitch * (i + 0.5f)); page.add(0, ic)
                    }
                    val vx = safe.right - cw - gap * 0.4f
                    page.add(0, rule(vx - ruleT / 2f, safe.top, vx + ruleT / 2f, safe.bottom))
                    RectF(safe.left, safe.top, vx - gap * 0.9f, safe.bottom)
                }
                42 -> {
                    val w = minOf(safe.width() * 0.84f, safe.height() * 0.95f); val h = safe.height()
                    page.add(0, shapeEl(21, w, h).apply { cx = W / 2f; cy = H / 2f })
                    val dep = w / 16f * 0.55f
                    RectF(W / 2f - w / 2f + w * 0.08f, safe.top + h * 0.05f, W / 2f + w / 2f - w * 0.08f, safe.bottom - dep - h * 0.04f)
                }
                43 -> {
                    val w = minOf(safe.width() * 0.76f, safe.height() * 0.62f); val h = safe.height()
                    page.add(0, shapeEl(22, w, h, thick = (S0 * 0.01f).coerceAtLeast(1.2f)).apply { cx = W / 2f; cy = H / 2f })
                    RectF(W / 2f - w / 2f + w * 0.1f, safe.top + h * 0.08f, W / 2f + w / 2f - w * 0.1f, safe.bottom - w * 0.1f)
                }
                45 -> {
                    val h = minOf(safe.height() * 0.17f, safe.width() * 0.22f)
                    page.add(0, shapeEl(24, safe.width(), h, thick = ruleT * 1.2f).apply { cx = W / 2f; cy = safe.top + h / 2f })
                    RectF(safe.left, safe.top + h + gap * 1.2f, safe.right, safe.bottom)
                }
                47 -> {
                    val w = minOf(safe.width() * 0.8f, safe.height() * 0.72f); val h = safe.height()
                    page.add(0, shapeEl(26, w, h, thick = (S0 * 0.006f)).apply { cx = W / 2f; cy = H / 2f })
                    if (!hasLogo) {
                        val capH = h * 0.15f
                        val ic = iconEl(listOf(typeIc[0]), capH * 0.55f / 0.82f, knock = true)
                        moveCentre(ic, W / 2f, safe.top + capH / 2f); page.add(ic)
                    }
                    RectF(W / 2f - w / 2f + w * 0.09f, safe.top + h * 0.25f + w * 0.08f, W / 2f + w / 2f - w * 0.09f, safe.bottom - w * 0.08f)
                }
                49 -> {
                    val w = minOf(safe.width() * 0.86f, safe.height() * 0.78f); val h = safe.height()
                    page.add(0, shapeEl(28, w, h, thick = (S0 * 0.006f)).apply { cx = W / 2f; cy = H / 2f })
                    val lidH = h * 0.11f
                    val ids = (0 until 7).map { typeIc[it % typeIc.size] }
                    val strip = iconEl(ids, lidH * 0.5f / 0.82f, knock = true).apply { this.name = "نقشة" }
                    fitW(strip, w * 0.6f)
                    moveCentre(strip, W / 2f, safe.top + lidH / 2f); page.add(strip)
                    RectF(W / 2f - w / 2f + w * 0.08f, safe.top + lidH + h * 0.025f + w * 0.07f, W / 2f + w / 2f - w * 0.08f, safe.bottom - w * 0.07f)
                }
                50 -> {
                    val tall = H > W
                    val stub = if (tall) safe.height() * 0.24f else safe.width() * 0.26f
                    page.add(0, shapeEl(29, safe.width(), safe.height(), thick = (S0 * 0.006f)).apply { radiusMm = stub; cx = W / 2f; cy = H / 2f })
                    stubRect = if (tall) RectF(safe.left, safe.bottom - stub, safe.right, safe.bottom) else RectF(safe.left, safe.top, safe.left + stub, safe.bottom)
                    val p = gap * 1.2f
                    if (tall) RectF(safe.left + p, safe.top + p, safe.right - p, safe.bottom - stub - p) else RectF(safe.left + stub + p, safe.top + p, safe.right - p, safe.bottom - p)
                }
                54 -> {
                    if (info.typeIndex in 1..3) {
                        val uw = safe.width() * 0.06f; val uh = safe.height() * 0.5f
                        val top = safe.top + safe.height() * 0.08f
                        page.add(0, shapeEl(35, uw, uh, true).apply { cx = safe.right - uw / 2f; cy = top + uh / 2f })
                        page.add(0, shapeEl(36, uw * 0.9f, uh, true).apply { cx = safe.left + uw / 2f; cy = top + uh / 2f })
                        RectF(safe.left + uw + gap, safe.top, safe.right - uw - gap, safe.bottom)
                    } else RectF(safe)
                }
                56 -> {
                    val sw = safe.width(); val sh = safe.height()
                    val vr = safe.right - sw * 0.14f; val vl = vr - sw * 0.1f
                    val ht = safe.top + sh * 0.26f; val hb = ht + sw * 0.08f
                    page.add(0, rule(safe.left, ht, safe.right, hb))
                    page.add(0, rule(vl, safe.top, vr, safe.bottom))
                    val bw = sw * 0.3f
                    page.add(shapeEl(33, bw, bw * 0.75f, true, ruleT * 2f).apply { cx = (vl + vr) / 2f; cy = (ht + hb) / 2f - bw * 0.12f })
                    giftTop = RectF(safe.left, safe.top, vl - gap, ht - gap)
                    RectF(safe.left, hb + gap * 1.2f, vl - gap, safe.bottom)
                }
                39 -> {
                    val rw = safe.width() * 0.045f
                    page.add(0, FrameEl().apply { shapeType = 18; wMm = rw; hMm = safe.height(); thickMm = ruleT; cx = safe.left + rw / 2f; cy = H / 2f })
                    RectF(safe.left + rw + gap, safe.top, safe.right, safe.bottom)
                }
                9 -> {
                    val fr = FrameEl().apply {
                        wMm = W - 2 * m; hMm = H - 2 * m; cx = W / 2f; cy = H / 2f; shapeType = 3
                        thickMm = (S0 * 0.004f).coerceAtLeast(MIN_LINE_MM)
                    }
                    page.add(0, fr)
                    val inset = fr.thickMm * 3.5f + gap
                    RectF(m + inset, m + inset, W - m - inset, H - m - inset)
                }
                else -> RectF(safe)
            }
        }

        val p0 = d.pages[0]
        p0.clear()
        if (!info.twoPages) {
            var zone = RectF(safe)
            var infoZone = RectF(safe)
            if (layout in DECOR) { zone = decorate(p0); infoZone = RectF(zone) }
            if (layout == 5) {
                val inner = framePage(p0)
                val pad = minOf(W, H) * 0.045f
                zone = RectF(inner.left + pad, inner.top + pad, inner.right - pad, inner.bottom)
                infoZone = RectF(inner.left, inner.top, inner.right, inner.bottom)
            }
            if (layout == 0) infoZone = RectF(safe.left, safe.top, safe.right, safe.bottom)
            // the contact part first, at the bottom; the name block fills what is left above it
            val infoPage = ArrayList<Element>()
            val top = pageInfo(infoPage, if (layout == 5) RectF(infoZone.left, infoZone.top, infoZone.right, infoZone.bottom) else infoZone, 1f)
            val heroZone = RectF(zone.left, zone.top, zone.right, top - gap * (if (layout == 3) 2.5f else 1.2f))
            pageHero(p0, heroZone)
            p0.addAll(0, infoPage.filter { it is FrameEl && it.filled })
            p0.addAll(infoPage.filter { !(it is FrameEl && it.filled) })
        } else {
            // page 1: the name block; page 2: description and contacts
            val z0 = when (layout) { 5 -> framePage(p0).let { RectF(it.left + gap, it.top + gap, it.right - gap, it.bottom - gap) }; in DECOR -> decorate(p0); else -> RectF(safe) }
            if (false) {
                // keep the style on the front too: a band with the description knocked out
                val desc = descEl(infoT * 1.3f, 0)
                if (desc != null) {
                    desc.knockout = true
                    val bandW = if (layout == 5) W - 2 * m else safe.width()
                    fitW(desc, bandW * 0.88f); minimums(desc)
                    val shape = if (layout == 5) 0 else 5
                    val pad = infoT * 0.9f
                    val bandEl = FrameEl().apply { filled = true; shapeType = shape; wMm = bandW; thickMm = MIN_LINE_MM }
                    var h = bb(desc).height() + 2 * pad
                    if (shape == 5) repeat(4) { h = bb(desc).height() + 2 * pad + FrameEl.waveDepth(bandW, h) * 0.95f }
                    bandEl.hMm = h; bandEl.cx = W / 2f; bandEl.cy = H - m - h / 2f; bandEl.invalidate()
                    p0.add(bandEl)
                    moveCentre(desc, W / 2f, H - m - pad - bb(desc).height() / 2f)
                    p0.add(desc)
                    pageHero(p0, RectF(z0.left, z0.top, z0.right, bb(bandEl).top - gap))
                } else pageHero(p0, z0)
            } else pageHero(p0, z0)
            val p1 = ArrayList<Element>()
            d.pages.add(p1)
            // page 2 is the bottom part of the face: its own height
            H = fh - h0; safe = RectF(m * 0.6f, m * 0.6f, W - m * 0.6f, H - m * 0.6f)
            // the short bottom sheet stays plain, like the print shop's: the style's shapes are on the top sheet
            val z1 = RectF(safe)
            val infoPage = ArrayList<Element>()
            // page 2 is short and wide, like the print shop's second sheet: big contact lines, the QR codes beside them
            run {
                val zone = RectF(z1.left + gap * 0.5f, z1.top + gap * 0.5f, z1.right - gap * 0.5f, z1.bottom - gap * 0.5f)
                val q = qrs(zone.height() * 0.62f)
                var tz = RectF(zone)
                if (q.isNotEmpty()) {
                    q.forEach { it.invalidate(); minimums(it) }
                    val qh = q.maxOf { bb(it).height() }
                    if (qh > zone.height()) q.forEach { it.scaleBy(zone.height() / qh); it.invalidate() }
                    val qGap = zone.width() * 0.03f
                    var x = zone.left
                    for (e in q) { val b = bb(e); moveCentre(e, x + b.width() / 2f, zone.centerY()); x += b.width() + qGap; infoPage.add(e) }
                    tz = RectF(x + zone.width() * 0.05f, zone.top, zone.right, zone.bottom)
                }
                val rows2 = ArrayList<Row>()
                // like the print shop's second sheet: the description in a rounded frame above the contacts
                descEl(infoT * 1.1f, 3)?.let { rows2.add(Row(listOf(it), hero = true, widthCap = 0.94f, maxGrow = 6f)) }
                phonesEl(infoT, oneLine = true)?.let { rows2.add(Row(listOf(it), hero = true, widthCap = 0.94f, maxGrow = 6f)) }
                addressEl(infoT * 0.85f)?.let { rows2.add(Row(listOf(it), hero = true, widthCap = 0.94f, maxGrow = 6f, gapBefore = 0.6f)) }
                if (rows2.isNotEmpty()) stackIn(infoPage, rows2, tz, gap * 0.5f, 0, fill = 0.92f)
                // icons widen a line after it is fitted: nothing may pass the safe area
                infoPage.filter { it is TextEl }.forEach { val w = bb(it).width(); if (w > tz.width()) { it.scaleBy(tz.width() / w); it.invalidate(); moveCentre(it, tz.centerX(), bb(it).centerY()) } }
            }
            val top = z1.top
            val rows = ArrayList<Row>()
            p1.addAll(if (p1.firstOrNull() is FrameEl) 1 else 0, infoPage.filter { it is FrameEl && it.filled })
            p1.addAll(infoPage.filter { !(it is FrameEl && it.filled) })
        }
        d.pages.forEach { pg -> pg.forEach { it.color = Color.BLACK; it.invalidate() } }
        d.page = 0
        return d
    }

    /** Two sheets laid out like the print shop's own files: the big name above the logo; the description and contacts on sheet 2. */
    fun printShop(info: Info, seed: Int): Design {
        val d = generate(info, seed)
        val first = d.pages[0]
        val logo = first.firstOrNull { it is LogoEl }
        val font = nameFonts[info.typeIndex.coerceIn(0, nameFonts.size - 1)].let { it[Math.floorMod(seed / LAYOUTS, it.size)] }
        first.clear()
        first.add(TextEl().apply { text = d.name; fontId = font; weight = 800; sizeMm = d.widthMm * 0.12f; name = "اسم البراند"; cx = d.widthMm / 2f })
        logo?.let { it.cx = d.widthMm / 2f; it.cy = d.pageH(0); it.invalidate(); first.add(it) }
        d.onPage(0) { Layout.fillPage(d) }
        d.pages[0].forEach { it.color = Color.BLACK; it.invalidate() }
        return d
    }

    /** A small picture of all pages, for choosing between designs. */
    fun thumbnail(d: Design, maxPx: Int): Bitmap {
        if (d.pages.size > 1) return Exporter.sheets(d, maxPx)
        val n = d.pages.size
        val gapH = d.faceHMm * 0.03f
        val totalH = d.faceHMm + (n - 1) * gapH
        val s = maxPx / maxOf(d.widthMm, totalH)
        val b = Bitmap.createBitmap((d.widthMm * s).toInt().coerceAtLeast(1), (totalH * s).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(0xFFB0BEC5.toInt())
        val bg = Paint().apply { color = d.bagColor }
        var y = 0f
        for (pi in 0 until n) {
            val ph = d.pageH(pi)
            c.save()
            c.translate(0f, y * s)
            y += ph + gapH
            c.drawRect(0f, 0f, d.widthMm * s, ph * s, bg)
            c.scale(s, s)
            Renderer.drawPage(c, d.pages[pi], true)
            c.restore()
        }
        return b
    }
}
