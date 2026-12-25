package com.ibrahim.bagprint

import android.graphics.Color

object Sizes {
    class Preset(val label: String, val wCm: Float, val hCm: Float)

    val bags = listOf(
        Preset("كيس 10 × 18", 10f, 18f),
        Preset("كيس 14 × 18", 14f, 18f),
        Preset("كيس 20 × 25", 20f, 25f),
        Preset("كيس 24 × 30", 24f, 30f),
        Preset("كيس 25 × 30", 25f, 30f),
        Preset("كيس 30 × 40", 30f, 40f),
        Preset("كيس 35 × 45", 35f, 45f),
        Preset("كيس 40 × 50", 40f, 50f),
        Preset("ورقة A4", 21f, 29.7f),
        Preset("ورقة A5", 14.8f, 21f),
        Preset("ملصق مربع 10 × 10", 10f, 10f),
        Preset("ملصق 5 × 5", 5f, 5f),
        Preset("علبة / باكجنج 15 × 10", 15f, 10f),
    )
}

object Templates {
    class T(val title: String, val brand: String, val brandFont: String, val desc: String, val logoHint: String)

    val list = listOf(
        T("محل عام / ماركت", "اسم البراند", "lalezar", "للمواد الغذائية والمنزلية", ""),
        T("مطعم", "مطعم الذوق الأصيل", "lalezar", "مشويات • وجبات سريعة • لدينا خدمة توصيل", ""),
        T("مقهى / كافيه", "كافيه السعادة", "arefruqaa", "قهوة مختصة • حلويات • مشروبات باردة", ""),
        T("أفران ومخابز", "أفران الخير", "jomhuria", "صمون • خبز • معجنات طازجة يومياً", ""),
        T("علوة فواكه وخضر", "علوة تفاحة", "lalezar", "للفواكه والخضر والتمور", ""),
        T("بوتيك ملابس", "بوتيك الأناقة", "elmessiri", "أزياء نسائية ورجالية", ""),
        T("مستحضرات تجميل", "عالم الجمال", "marhey", "مستحضرات تجميل وعطور أصلية", ""),
        T("صالون حلاقة", "صالون الأمير", "reemkufi", "حلاقة رجالية • تصفيف • عناية", ""),
        T("تصليح موبايل وأجهزة", "مركز التقنية", "changa", "صيانة موبايل • إكسسوارات • برامجيات", ""),
        T("عطارة / شاي وبهارات", "شاي جاسم", "arefruqaa", "شاي • بهارات • أعشاب", ""),
    )

    fun make(t: T, wCm: Float, hCm: Float, twoFaces: Boolean): Design {
        // one page: the face stands upright; two pages: the top and bottom halves of the same face, each laid across
        val a = minOf(wCm, hCm) * 10f; val b = maxOf(wCm, hCm) * 10f
        // the face is the bag, upright; with two pages it is split into a top part and a bottom part
        val w = a; val h = b
        val d = Design()
        d.name = t.brand
        d.widthMm = w; d.heightMm = h
        d.marginMm = (minOf(w, h) * 0.06f).coerceIn(4f, 15f)
        val s = minOf(w, h * 0.8f)
        d.elements.add(LogoEl().apply { widthMm = s * 0.5f })
        d.elements.add(TextEl().apply { text = t.brand; fontId = t.brandFont; weight = 800; sizeMm = s * 0.12f; name = "اسم البراند" })
        d.elements.add(TextEl().apply { text = t.desc; fontId = "tajawal_bold"; sizeMm = s * 0.045f; name = "الوصف" })
        d.elements.add(LineEl().apply { lengthMm = w * 0.72f; thickMm = (s * 0.004f).coerceAtLeast(0.4f); style = 5 })
        d.elements.add(TextEl().apply { text = "07700000000\n07800000000"; fontId = "tajawal_bold"; sizeMm = s * 0.05f; icons = mutableListOf("whatsapp", "viber"); iconSide = 1; name = "أرقام الهاتف" })
        d.elements.add(TextEl().apply { text = "بغداد - المنطقة - الشارع - قرب ..."; fontId = "tajawal_bold"; sizeMm = s * 0.042f; icons = mutableListOf("location"); iconFirstOnly = true; name = "العنوان" })
        for (e in d.elements) e.color = Color.BLACK
        Layout.autoArrange(d)
        if (twoFaces) {
            // splitting turns the page into the face's top part; the elements are sized for the whole face, so fit them again
            Layout.splitFaces(d); Layout.arrangeAll(d)
        }
        return d
    }
}
