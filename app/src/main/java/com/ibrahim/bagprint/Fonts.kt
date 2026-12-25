package com.ibrahim.bagprint

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import java.io.File

class FontDef(
    val id: String,
    val name: String,
    val file: String,
    val wMin: Int = 0,
    val wMax: Int = 0,
    val wDef: Int = 400,
    val user: Boolean = false
) {
    val variable get() = wMax > wMin
}

object Fonts {
    val builtin = listOf(
        FontDef("lalezar", "لاله زار (عريض للعناوين)", "Lalezar-Regular.ttf"),
        FontDef("jomhuria", "جمهورية (عريض جداً)", "Jomhuria-Regular.ttf"),
        FontDef("cairo", "القاهرة Cairo", "Cairo-VF.ttf", 200, 1000, 800),
        FontDef("tajawal_black", "تجوال أسود", "Tajawal-Black.ttf"),
        FontDef("tajawal_bold", "تجوال عريض", "Tajawal-Bold.ttf"),
        FontDef("tajawal_medium", "تجوال متوسط", "Tajawal-Medium.ttf"),
        FontDef("almarai_xbold", "المراعي عريض جداً", "Almarai-ExtraBold.ttf"),
        FontDef("almarai_bold", "المراعي عريض", "Almarai-Bold.ttf"),
        FontDef("changa", "تشانغا", "Changa-VF.ttf", 200, 800, 700),
        FontDef("reemkufi", "ريم كوفي", "ReemKufi-VF.ttf", 400, 700, 700),
        FontDef("kufam", "كوفام", "Kufam-VF.ttf", 400, 900, 800),
        FontDef("notokufi", "نوتو كوفي", "NotoKufiArabic-VF.ttf", 100, 900, 800),
        FontDef("qahiri", "قاهري (كوفي هندسي)", "Qahiri-Regular.ttf"),
        FontDef("arefruqaa", "عارف رقعة", "ArefRuqaa-Bold.ttf"),
        FontDef("amiri_bold", "أميري نسخ عريض", "Amiri-Bold.ttf"),
        FontDef("amiri", "أميري نسخ", "Amiri-Regular.ttf"),
        FontDef("notonaskh", "نوتو نسخ", "NotoNaskhArabic-VF.ttf", 400, 700, 700),
        FontDef("elmessiri", "المسيري", "ElMessiri-VF.ttf", 400, 700, 700),
        FontDef("marhey", "مرحي", "Marhey-VF.ttf", 300, 700, 700),
        FontDef("lemonada", "ليموناضة", "Lemonada-VF.ttf", 300, 700, 700),
        FontDef("rakkas", "رقّاص", "Rakkas-Regular.ttf"),
        FontDef("katibeh", "كاتبة", "Katibeh-Regular.ttf"),
        FontDef("mirza", "ميرزا عريض", "Mirza-Bold.ttf"),
        FontDef("plex", "بلكس عريض", "IBMPlexSansArabic-Bold.ttf"),
        FontDef("readex", "ريدكس", "ReadexPro-VF.ttf", 160, 700, 700),
        FontDef("mada", "مدى", "Mada-VF.ttf", 200, 900, 800),
        FontDef("playpen", "بلاي بن (خط يدوي)", "PlaypenSansArabic-VF.ttf", 100, 800, 700),
        FontDef("badeen", "بديع", "BadeenDisplay-Regular.ttf"),
        FontDef("alkalami", "القلمي", "Alkalami-Regular.ttf"),
        FontDef("handjet", "هاندجت (نقطي)", "Handjet-VF.ttf", 100, 900, 700),
        FontDef("blaka", "بلاكا (زخرفي)", "Blaka-Regular.ttf"),
        FontDef("vibes", "فايبز (زخرفي)", "Vibes-Regular.ttf"),
    )

    /** Only used by desktop tests: read the bundled fonts from a folder instead of the app assets. */
    var assetRoot: File? = null

    private val userFonts = ArrayList<FontDef>()
    private val cache = HashMap<String, Typeface>()

    fun all(): List<FontDef> = builtin + userFonts

    fun get(id: String): FontDef = all().firstOrNull { it.id == id } ?: builtin[0]

    private fun userDir(ctx: Context) = File(ctx.filesDir, "fonts").apply { mkdirs() }

    fun loadUserFonts(ctx: Context) {
        userFonts.clear()
        userDir(ctx).listFiles()?.sortedBy { it.name }?.forEach { f ->
            userFonts.add(FontDef("user:" + f.name, "★ " + f.nameWithoutExtension, f.absolutePath, user = true))
        }
    }

    fun typeface(def: FontDef): Typeface {
        cache[def.id]?.let { return it }
        val tf = try {
            if (def.user) Typeface.createFromFile(def.file)
            else if (assetRoot != null) Typeface.createFromFile(File(assetRoot, def.file))
            else Typeface.createFromAsset(App.ctx.assets, "fonts/" + def.file)
        } catch (e: Throwable) { Typeface.DEFAULT_BOLD }
        cache[def.id] = tf
        return tf
    }

    /** Sets typeface and weight on a paint. */
    fun apply(paint: Paint, id: String, weight: Int) {
        val def = get(id)
        paint.typeface = typeface(def)
        if (def.variable) {
            val w = weight.coerceIn(def.wMin, def.wMax)
            try { paint.fontVariationSettings = "'wght' $w" } catch (_: Throwable) { }
        } else {
            try { paint.fontVariationSettings = null } catch (_: Throwable) { }
        }
    }

    /** Copies a font file chosen by the user into the app. Returns the new font or null. */
    fun importFont(ctx: Context, uri: Uri, displayName: String?): FontDef? {
        val base = (displayName ?: "font").substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N}_ -]"), "_").take(40).ifBlank { "font" }
        val ext = displayName?.substringAfterLast('.', "ttf")?.lowercase()?.takeIf { it == "otf" || it == "ttf" } ?: "ttf"
        val out = File(userDir(ctx), "$base.$ext")
        ctx.contentResolver.openInputStream(uri)?.use { inp -> out.outputStream().use { inp.copyTo(it) } } ?: return null
        val ok = try {
            val tf = Typeface.createFromFile(out)
            val p = Paint(); p.typeface = tf; p.textSize = 40f
            tf != null && p.measureText("اب") > 0
        } catch (e: Throwable) { false }
        if (!ok) { out.delete(); return null }
        cache.remove("user:" + out.name)
        loadUserFonts(ctx)
        return get("user:" + out.name)
    }
}
