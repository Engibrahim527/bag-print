package com.ibrahim.bagprint

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    companion object {
        const val REQ_LOGO = 11
        const val REQ_FONT = 12
        const val REQ_TREE = 13
        const val REQ_AUTO_LOGO = 14
    }

    private lateinit var design: Design
    private lateinit var dv: DesignView
    private lateinit var chips: LinearLayout
    private lateinit var faceBar: LinearLayout
    private lateinit var panelBox: LinearLayout
    private lateinit var panel: Panel
    private lateinit var panelScroll: ScrollView
    private val main = Handler(Looper.getMainLooper())

    private val undo = ArrayList<String>()
    private var committed = ""
    private var pending = false
    private var logoTarget: LogoEl? = null
    private var traceGen = 0
    private var pendingExport: ExportOptions? = null
    private var pendingFormats = booleanArrayOf(true, true, true)
    private var exportMockup = true

    override fun onCreate(savedInstanceState: Bundle?) {
        App.ctx = applicationContext
        Theme.use(nightWanted(resources.configuration))
        setTheme(if (Theme.dark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
        super.onCreate(savedInstanceState)
        Fonts.loadUserFonts(this)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        window.statusBarColor = Theme.card; window.navigationBarColor = Theme.panelBg
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (Theme.dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        design = Storage.loadCurrent() ?: Templates.make(Templates.list[0], 20f, 25f, false)
        committed = design.toJson().toString()
        buildUi()
        refreshAll()
    }

    // ------------------------------------------------------------ updates
    /** [asked]: the user pressed the button, so say so when there is nothing new or no connection. */
    private fun checkUpdate(asked: Boolean) {
        val clock = android.os.SystemClock.elapsedRealtime()
        if (!asked && (clock < Updater.nextCheck || updateDialog?.isShowing == true)) return
        Updater.nextCheck = clock + Updater.EVERY
        val code = Updater.installedCode(this)
        Thread {
            val r = try { Updater.check(code) } catch (t: Throwable) { Updater.nextCheck = 0L; if (asked) main.post { toast("تعذّر فحص التحديثات، تأكد من الإنترنت") }; return@Thread }
            main.post {
                if (isFinishing || isDestroyed) return@post
                if (r == null) { if (asked) toast("عندك أحدث نسخة"); return@post }
                if (updateDialog?.isShowing == true) return@post
                updateDialog = AlertDialog.Builder(this).setTitle("يوجد تحديث: النسخة ${r.name}")
                    .setMessage((if (r.notes.isBlank()) "" else r.notes + "\n\n") + "تصاميمك تبقى كما هي.")
                    .setPositiveButton("تحديث الآن") { _, _ -> startUpdate(r) }
                    .setNegativeButton("لاحقاً") { _, _ -> Updater.nextCheck = android.os.SystemClock.elapsedRealtime() + Updater.AFTER_LATER }.show()
            }
        }.start()
    }

    private fun startUpdate(r: Release) {
        if (!packageManager.canRequestPackageInstalls()) {
            updateWaiting = r
            toast("فعّل السماح لهذا التطبيق ثم ارجع (مرة واحدة فقط)")
            try { startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))) } catch (_: Throwable) { updateWaiting = null; toast("اسمح بتثبيت التطبيقات من إعدادات الهاتف") }
            return
        }
        Storage.saveCurrent(design)
        val msg = TextView(this).apply { text = "جاري تنزيل التحديث..."; textSize = 15f; setPadding(dpi(20f), dpi(16f), dpi(20f), dpi(16f)) }
        val dlg = AlertDialog.Builder(this).setTitle("تحديث").setView(msg).setCancelable(false).show()
        Thread {
            var err: String? = null
            try {
                val f = File(cacheDir, "update.apk")
                Updater.download(r, f) { p -> main.post { msg.text = "جاري تنزيل التحديث... $p%" } }
                main.post { msg.text = "جاري التثبيت..." }
                Updater.nextCheck = android.os.SystemClock.elapsedRealtime() + Updater.EVERY
                Updater.install(this, f)
                f.delete()
            } catch (t: Throwable) { err = t.message ?: t.toString() }
            main.post { if (!isDestroyed) dlg.dismiss(); err?.let { toast("لم يكتمل التحديث: $it") } }
        }.start()
    }

    private var updateWaiting: Release? = null
    private var updateDialog: AlertDialog? = null
    override fun onResume() {
        super.onResume()
        val r = updateWaiting ?: return checkUpdate(false)
        updateWaiting = null
        if (packageManager.canRequestPackageInstalls()) startUpdate(r)
    }

    override fun onPause() {
        super.onPause()
        Storage.saveCurrent(design)
    }

    // ------------------------------------------------------------ layout
    private fun nightWanted(c: android.content.res.Configuration) = when (Prefs.look) { 1 -> false; 2 -> true; else -> c.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES }

    override fun onConfigurationChanged(c: android.content.res.Configuration) { super.onConfigurationChanged(c); if (nightWanted(c) != Theme.dark) recreate() }

    private lateinit var panelArea: LinearLayout
    private lateinit var caret: ImageView
    private lateinit var undoBtn: ImageView
    private var panelOpen = false
    private val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    private val match = ViewGroup.LayoutParams.MATCH_PARENT

    private fun iconBtn(icon: String, name: String, tint: Int = Theme.text, bg: Int = Color.TRANSPARENT, f: () -> Unit) = ImageView(this).apply {
        setImageDrawable(Ico(UiIcons.shape(icon), tint, dpi(23f))); scaleType = ImageView.ScaleType.CENTER; contentDescription = name
        tooltipText = name; background = touchBg(bg, dp(12f)); setOnClickListener { f() }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setBackgroundColor(Theme.card); fitsSystemWindows = true }

        // one slim bar: file actions behind the menu, the everyday ones as icons
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(6f), dpi(4f), dpi(6f), dpi(4f)) }
        val sq = { LinearLayout.LayoutParams(dpi(44f), dpi(42f)).apply { setMargins(dpi(1f), 0, dpi(1f), 0) } }
        top.addView(iconBtn("dots-three-vertical", "القائمة") { menuSheet() }, sq())
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        undoBtn = iconBtn("arrow-counter-clockwise", "تراجع") { doUndo() }
        top.addView(undoBtn, sq())
        top.addView(iconBtn("floppy-disk", "حفظ") { saveDesign() }, sq())
        fun wide(icon: String, t: String, bg: Int, fg: Int, f: () -> Unit) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; background = touchBg(bg, dp(12f)); setPadding(dpi(12f), 0, dpi(12f), 0); contentDescription = t; setOnClickListener { f() }
            addView(ImageView(this@MainActivity).apply { setImageDrawable(Ico(UiIcons.shape(icon), fg, dpi(20f))) }, LinearLayout.LayoutParams(dpi(20f), dpi(20f)))
            addView(TextView(this@MainActivity).apply { text = t; textSize = 14f; setTextColor(fg); setTypeface(typeface, Typeface.BOLD); setPaddingRelative(dpi(6f), 0, 0, 0) })
        }
        top.addView(wide("cube", "معاينة", Theme.primary, Color.WHITE) { previewDialog() }, LinearLayout.LayoutParams(wrap, dpi(42f)).apply { setMargins(dpi(4f), 0, dpi(3f), 0) })
        top.addView(wide("export", "تصدير", Theme.accent, Color.BLACK) { exportDialog() }, LinearLayout.LayoutParams(wrap, dpi(42f)).apply { setMargins(dpi(3f), 0, dpi(3f), 0) })
        root.addView(top, LinearLayout.LayoutParams(match, wrap))

        faceBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dpi(6f), 0, dpi(6f), dpi(4f)) }
        root.addView(faceBar, LinearLayout.LayoutParams(match, wrap))

        dv = DesignView(this)
        dv.design = design
        dv.layoutDirection = View.LAYOUT_DIRECTION_LTR
        dv.onSelect = { refreshChips(); refreshPanel() }
        // the panel moves only after a tap, so the page never shifts under a finger that is dragging
        dv.onTap = { openPanel(it != null) }
        dv.onEditStart = { noteChange() }
        dv.onEditEnd = { refreshPanel() }
        dv.onTapPlaceholder = { pickLogo(it) }
        root.addView(dv, LinearLayout.LayoutParams(match, 0, 1f))

        chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dpi(6f), dpi(6f), dpi(6f), dpi(4f)) }
        root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, LinearLayout.LayoutParams(match, wrap))

        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(4f), 0, dpi(4f), dpi(4f)) }
        fun tool(icon: String, t: String, hot: Boolean = false, f: () -> Unit) = tools.addView(tile(this, icon, t, if (hot) Theme.primary else Color.TRANSPARENT, if (hot) Color.WHITE else Theme.text, f), LinearLayout.LayoutParams(0, dpi(58f), 1f).apply { setMargins(dpi(1f), 0, dpi(1f), 0) })
        tool("plus", "إضافة") { addDialog() }
        tool("seal", "اسم شعار") { badgeSheet() }
        tool("flower-lotus", "زخارف") { ornSheet() }
        tool("image", "رسومات") { artSheet { a -> addArt(a) } }
        tool("grid-nine", "نقشة") { patternTool() }
        tool("magic-wand", "جمّله", true) { beautifySheet() }
        root.addView(tools, LinearLayout.LayoutParams(match, wrap))

        // the settings, folded away until something is chosen
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER; setBackgroundColor(Theme.panelBg); contentDescription = "فتح أو طي الإعدادات"; setOnClickListener { openPanel(!panelOpen) } }
        caret = ImageView(this).apply { setImageDrawable(Ico(UiIcons.shape("caret-up"), Theme.sub, dpi(18f))) }
        bar.addView(caret, LinearLayout.LayoutParams(dpi(18f), dpi(18f)))
        root.addView(bar, LinearLayout.LayoutParams(match, dpi(26f)))
        panelBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(12f), 0, dpi(12f), dpi(24f)) }
        panel = Panel(this, panelBox)
        panelScroll = ScrollView(this).apply { setBackgroundColor(Theme.panelBg); addView(panelBox) }
        panelArea = LinearLayout(this).apply { addView(panelScroll, LinearLayout.LayoutParams(match, match)) }
        root.addView(panelArea, LinearLayout.LayoutParams(match, 0))
        setContentView(root)
    }

    /** Unfolds or folds the settings; the design area takes the rest of the screen. */
    private fun openPanel(open: Boolean) {
        if (open == panelOpen) return
        panelOpen = open
        caret.animate().rotation(if (open) 180f else 0f).setDuration(200).start()
        val to = if (open) (resources.displayMetrics.heightPixels * 0.4f).toInt() else 0
        android.animation.ValueAnimator.ofInt(panelArea.layoutParams.height.coerceAtLeast(0), to).apply {
            duration = 220; interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { panelArea.layoutParams.height = it.animatedValue as Int; panelArea.requestLayout() }
        }.start()
    }

    // ------------------------------------------------------------ sheets
    /** A sheet that slides up from the bottom. [tall] takes the whole screen. */
    private fun sheet(title: String, tall: Boolean = false, build: (Panel, android.app.Dialog) -> Unit): android.app.Dialog {
        val dlg = android.app.Dialog(this)
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(12f), 0, dpi(12f), dpi(18f)) }
        val r = dp(22f)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; fitsSystemWindows = true
            background = android.graphics.drawable.GradientDrawable().apply { setColor(Theme.card); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
        }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPaddingRelative(dpi(16f), dpi(10f), dpi(8f), dpi(4f)) }
        head.addView(TextView(this).apply { text = title; textSize = 18f; setTypeface(typeface, Typeface.BOLD); setTextColor(Theme.text) }, LinearLayout.LayoutParams(0, wrap, 1f))
        head.addView(iconBtn("x", "إغلاق") { dlg.dismiss() }, LinearLayout.LayoutParams(dpi(42f), dpi(42f)))
        body.addView(head)
        body.addView(ScrollView(this).apply { addView(box) }, LinearLayout.LayoutParams(match, if (tall) 0 else wrap, 1f))
        build(Panel(this, box), dlg)
        dlg.setContentView(body)
        dlg.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)); setGravity(Gravity.BOTTOM)
            val max = (resources.displayMetrics.heightPixels * 0.82f).toInt()
            body.measure(View.MeasureSpec.makeMeasureSpec(resources.displayMetrics.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(max, View.MeasureSpec.AT_MOST))
            setLayout(match, if (tall) max else body.measuredHeight.coerceIn(1, max)); setWindowAnimations(android.R.style.Animation_InputMethod)
        }
        dlg.show()
        return dlg
    }

    private fun menuSheet() = sheet("القائمة") { p, dlg ->
        fun go(f: () -> Unit): () -> Unit = { dlg.dismiss(); f() }
        p.tiles(listOf(
            Triple("file-plus", "تصميم جديد", go { newChooser() }), Triple("folder-open", "تصاميمي", go { openDialog() }), Triple("floppy-disk", "حفظ", go { saveDesign() }),
            Triple("sparkle", "تصاميم أخرى بنفس المعلومات", go { gallery(infoFromDesign(), design.autoSeed + 1) }), Triple("identification-card", "صورة المراجعة", go { proofDialog() }), Triple("arrows-clockwise", "فحص التحديثات", go { checkUpdate(true) })), 3)
        p.header("مظهر التطبيق")
        p.choice("", listOf("مثل الهاتف", "فاتح", "ليلي"), { Prefs.look }, { Prefs.look = it }) { if (nightWanted(resources.configuration) != Theme.dark) { dlg.dismiss(); Storage.saveCurrent(design); recreate() } }
        p.header("اسم مطبعتك")
        p.note("يظهر أسفل صورة الزبون والفيديو.")
        p.edit("", { Prefs.press }, { Prefs.press = it }, false) {}
        p.note("النسخة ${Updater.installedName(this)}")
    }

    // ------------------------------------------------------------ ornaments, drawings, patterns, name logos
    private fun inkColor() = design.elements.firstOrNull()?.color ?: design.pages.flatten().firstOrNull()?.color ?: Color.BLACK

    /** Puts a new element on the page, under what is there when there is room. */
    private fun place(e: Element) {
        e.cx = design.widthMm / 2; e.cy = design.heightMm / 2; e.color = inkColor()
        val vis = design.elements.filter { !it.hidden && !it.isBackdrop(design.widthMm) }
        if (vis.isNotEmpty() && !e.isBackdrop(design.widthMm)) {
            val y = vis.maxOf { it.pageBounds().bottom } + design.heightMm * 0.02f + e.pageBounds().height() / 2f
            if (y + e.pageBounds().height() / 2f <= design.heightMm - design.marginMm * 0.5f) e.cy += y - e.pageBounds().centerY()
        }
        design.elements.add(if (e.isBackdrop(design.widthMm)) design.elements.count { it is PatternEl } else design.elements.size, e)
    }

    private fun ornSheet() = sheet("زخارف") { p, dlg ->
        p.note("كلها خطوط فيكتور بلون واحد، جاهزة للطباعة.")
        p.gallery(OrnEl.kinds.mapIndexed { i, n -> n to { OrnEl.make(i, Design().apply { widthMm = 200f; faceHMm = if (i in OrnEl.FRAMES) 240f else 250f }).apply { thickMm *= 1.8f } } }, 3, 84f) { i ->
            dlg.dismiss(); noteChange()
            // a page has one frame: a new one takes the old one's place
            if (i in OrnEl.FRAMES) design.elements.removeAll { it.isBackdrop(design.widthMm) && it !is PatternEl }
            val e = OrnEl.make(i, design); place(e)
            if (i in OrnEl.FRAMES) keepInside()
            select(e)
        }
    }

    /** After a frame is added: elements reaching over it are laid out again inside it. */
    private fun keepInside() {
        val a = Layout.freeArea(design); a.inset(-1f, -1f)
        if (design.elements.any { !it.hidden && !it.isBackdrop(design.widthMm) && !a.contains(it.pageBounds()) }) { val cur = design.page; Beautify.run(design); design.page = cur }
    }

    /** The group of drawings that suits the shop: by the words of its name and description, else by the chosen trade. */
    private fun artGroup(): Int {
        val all = design.pages.flatten(); val s = design.name + " " + all.joinToString(" ") { (it as? TextEl)?.text ?: (it as? BadgeEl)?.let { b -> b.text + " " + b.sub } ?: "" }
        val words = listOf(0 to "ملابس|ألبسة|البسة|أزياء|ازياء|بوتيك|أحذية|احذية|حقائب|عباي|فساتين", 1 to "حلويات|أفران|افران|مخبز|مخابز|معجنات|كيك|خبز|صمون", 2 to "عطور|تجميل|صالون|حلاقة|جمال|مكياج|ورد|زهور", 3 to "مطعم|كافيه|مقهى|مشويات|قهوة|شاي|بهارات|وجبات|برغر|بيتزا", 5 to "موبايل|أجهزة|اجهزة|أثاث|اثاث|كهربائي|صيانة|مفروشات", 4 to "فواكه|خضر|ماركت|أسواق|اسواق|غذائية|علوة")
        words.map { (g, w) -> g to w.split('|').count { it in s } }.maxByOrNull { it.second }?.takeIf { it.second > 0 }?.let { return it.first }
        val t = try { infoFromDesign().typeIndex } catch (_: Throwable) { 0 }; return ArtLib.groupForType.getOrElse(t) { 0 }
    }

    /** Every drawing by trade; [onPick] gets the one chosen. */
    private fun artSheet(onPick: (String) -> Unit) {
        val first = artGroup(); val order = listOf(first) + ArtLib.groups.indices.filter { it != first }
        sheet("رسومات حسب النشاط", true) { p, dlg ->
            for (g in order) { val gr = ArtLib.groups[g]; p.header(gr.title); p.gallery(gr.items.map { a -> a.label to { ArtEl().apply { arts = mutableListOf(a.id) } } }, 5, 44f) { i -> dlg.dismiss(); onPick(gr.items[i].id) } }
        }
    }

    private fun addArt(id: String) { noteChange(); val e = ArtEl().apply { arts = mutableListOf(id); wMm = minOf(design.widthMm, design.heightMm) * 0.3f }; place(e); select(e) }

    private fun patternTool() {
        design.elements.firstOrNull { it is PatternEl }?.let { select(it); return }
        noteChange()
        val e = PatternEl().apply {
            wMm = design.widthMm; hMm = design.heightMm; tileMm = design.widthMm * 0.07f
            source = if (design.elements.any { it is LogoEl && it.traced.isNotEmpty() }) 0 else 1; arts = ArtLib.groups[artGroup()].items.take(3).map { it.id }.toMutableList()
        }
        e.cx = design.widthMm / 2; e.cy = design.heightMm / 2; e.color = inkColor(); design.elements.add(0, e); select(e)
    }

    private fun newBadge(style0: Int) = BadgeEl().apply {
        val all = design.pages.flatten(); val old = all.firstOrNull { it is BadgeEl } as BadgeEl?
        val brand = all.firstOrNull { it is TextEl && it.name == "اسم البراند" } as TextEl?
        text = (brand?.text ?: old?.text ?: infoFromDesign().name).ifBlank { "اسم المحل" }
        sub = (all.firstOrNull { it is TextEl && it.name == "الوصف" } as TextEl?)?.text?.replace('\n', ' ')?.take(60) ?: old?.sub ?: ""
        brand?.let { fontId = it.fontId; weight = it.weight }; old?.let { fontId = it.fontId; weight = it.weight; art = it.art }
        if (old == null) art = ArtLib.groups[artGroup()].items[0].id
        style = style0; wMm = minOf(design.widthMm, design.heightMm) * 0.6f
    }

    private fun badgeSheet() {
        (dv.selected as? BadgeEl)?.let { openPanel(true); return }
        sheet("الاسم بشكل شعار", true) { p, dlg ->
            p.note("يُرسم اسم المحل ووصفه كشعار كامل، ويحل محل الاسم والوصف في التصميم. «تراجع» يرجّعها.")
            p.gallery(BadgeEl.styles.mapIndexed { i, n -> n to { newBadge(i) } }, 2, 128f) { i ->
                dlg.dismiss(); noteChange()
                val e = newBadge(i)
                val gone = design.pages.flatten().filter { it is BadgeEl || (it is TextEl && (it.name == "اسم البراند" || (it.name == "الوصف" && e.sub.isNotBlank()))) || (it is LogoEl && it.image.isEmpty()) }
                val home = design.pages.indexOfFirst { pg -> pg.any { it in gone && !(it is TextEl && it.name == "الوصف") } }.let { if (it < 0) design.page else it }
                val y = gone.filter { it in design.pages[home] }.minOfOrNull { it.pageBounds().top }
                design.pages.forEach { it.removeAll(gone.toSet()) }
                design.page = home; place(e); if (y != null) e.cy = y
                Beautify.run(design); refreshFaces(); select(e)
            }
        }
    }

    // ------------------------------------------------------------ «جمّله»
    private fun beautifySheet() {
        select(null); openPanel(false)
        val before = design.toJson(); var extra = 0; var after = Design.fromJson(before); var gen = 0
        fun build(): Design { val d = Design.fromJson(before)
            for (i in d.pages.indices) d.onPage(i) {
                val c = d.elements.firstOrNull()?.color ?: Color.BLACK
                if (extra == 1 && d.elements.none { it.isBackdrop(d.widthMm) && it !is PatternEl }) d.elements.add(d.elements.count { it is PatternEl }, OrnEl.make(0, d).apply { cx = d.widthMm / 2; cy = d.heightMm / 2; color = c })
                if (extra == 2 && d.elements.none { it is PatternEl }) d.elements.add(0, PatternEl().apply { source = if (d.elements.any { it is LogoEl && it.traced.isNotEmpty() }) 0 else 1; arts = ArtLib.groups[artGroup()].items.take(3).map { it.id }.toMutableList(); tileMm = d.widthMm * 0.07f; color = c })
            }
            Beautify.run(d); return d }
        sheet("جمّله", true) { p, dlg ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            fun side(t: String): ImageView { val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }; val im = ImageView(this).apply { adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER; background = roundBg(Theme.canvas, dp(12f)); setPadding(dpi(6f), dpi(6f), dpi(6f), dpi(6f)) }
                col.addView(TextView(this).apply { text = t; textSize = 14f; gravity = Gravity.CENTER; setTextColor(Theme.sub) }); col.addView(im, LinearLayout.LayoutParams(match, dpi(250f))); row.addView(col, LinearLayout.LayoutParams(0, wrap, 1f).apply { setMargins(dpi(4f), 0, dpi(4f), dpi(6f)) }); return im }
            val a = side("قبل"); val b = side("بعد"); p.view(row)
            fun redraw() { val g = ++gen; Thread { val d = try { build() } catch (t: Throwable) { null }; val t0 = AutoDesign.thumbnail(Design.fromJson(before), 520); val t1 = d?.let { AutoDesign.thumbnail(it, 520) }; main.post { if (g == gen && dlg.isShowing || g == gen) { if (d != null) after = d; a.setImageBitmap(t0); b.setImageBitmap(t1) } } }.start() }
            p.choice("إضافة", listOf("بدون", "إطار زخرفي", "نقشة خفيفة"), { extra }, { extra = it }) { redraw() }
            p.note("يضبط الأحجام والمسافات والتوازن، ولا يغيّر الكتابة ولا ترتيبها. مربع اللوكو الفارغ يُحذف، وتقدر تضيفه من «إضافة».")
            p.primaryButton("اعتمد «بعد»") { dlg.dismiss(); gen++; noteChange(); val pg = design.page; design = build().also { it.page = pg.coerceIn(0, it.pages.size - 1) }; after = design; refreshAll() }
            p.buttons("إبقاء التصميم كما كان" to { gen++; dlg.dismiss() }, perRow = 1)
            redraw()
        }
    }

    private fun refreshAll() {
        dv.design = design
        design.elements.forEach { it.invalidate() }
        dv.selected = null
        dv.resetView()
        refreshFaces(); refreshChips(); refreshPanel()
        openPanel(false)
        panelScroll.post { panelScroll.scrollTo(0, 0) }
    }

    private fun refreshFaces() {
        faceBar.removeAllViews()
        faceBar.visibility = if (design.pages.size > 1) View.VISIBLE else View.GONE
        if (design.pages.size > 1) design.pages.indices.forEach { i ->
            val on = i == design.page
            faceBar.addView(Button(this).apply {
                text = "الورقة ${i + 1}"; isAllCaps = false; textSize = 13f; setPadding(0, 0, 0, 0)
                setTextColor(if (on) Color.WHITE else Theme.primaryDark)
                background = touchBg(if (on) Theme.primary else Theme.chipBg, dp(16f)); stateListAnimator = null
                minHeight = dpi(32f); minimumHeight = dpi(32f)
                setOnClickListener { design.page = i; dv.selected = null; design.elements.forEach { it.invalidate() }; refreshFaces(); refreshChips(); refreshPanel(); dv.invalidate() }
            }, LinearLayout.LayoutParams(0, dpi(34f), 1f).apply { setMargins(dpi(4f), dpi(2f), dpi(4f), dpi(2f)) })
        }
    }

    private fun chip(t: String, on: Boolean, f: () -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; textSize = 13f; maxLines = 1
        setTextColor(if (on) Color.WHITE else Theme.primaryDark)
        background = touchBg(if (on) Theme.primary else Theme.chipBg, dp(16f)); stateListAnimator = null
        minHeight = dpi(34f); minimumHeight = dpi(34f); minWidth = 0; minimumWidth = 0
        setPadding(dpi(12f), 0, dpi(12f), 0)
        setOnClickListener { f() }
    }

    private fun refreshChips() {
        chips.removeAllViews()
        val lp = { LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dpi(34f)).apply { setMargins(dpi(3f), 0, dpi(3f), 0) } }
        chips.addView(chip("المقاس والصفحة", dv.selected == null) { select(null); openPanel(true) }, lp())
        design.elements.forEach { e -> chips.addView(chip(e.label(), dv.selected == e) { select(e) }, lp()) }
        if (::undoBtn.isInitialized) undoBtn.alpha = if (undo.isEmpty()) 0.35f else 1f
    }

    private fun select(e: Element?) {
        dv.selected = e
        dv.invalidate()
        refreshChips(); refreshPanel()
        panelScroll.scrollTo(0, 0)
        if (e != null) openPanel(true)
    }

    // ------------------------------------------------------------ undo
    private fun noteChange() {
        if (!pending) {
            undo.add(committed)
            if (undo.size > 40) undo.removeAt(0)
            pending = true
            undoBtn.alpha = 1f
        }
        main.removeCallbacks(commitRunnable)
        main.postDelayed(commitRunnable, 900)
    }

    private val commitRunnable = Runnable { committed = design.toJson().toString(); pending = false }

    private fun doUndo() {
        main.removeCallbacks(commitRunnable)
        if (pending) { pending = false }
        if (undo.isEmpty()) { toast("لا يوجد شيء للتراجع عنه"); return }
        val s = undo.removeAt(undo.size - 1)
        val page = design.page
        design = Design.fromJson(JSONObject(s))
        design.page = page.coerceIn(0, design.pages.size - 1)
        committed = s
        refreshAll()
    }

    private fun changed(e: Element?) {
        e?.invalidate()
        dv.invalidate()
        noteChange()
    }

    // ------------------------------------------------------------ panels
    private fun refreshPanel() {
        panel.clear()
        dv.selected?.let { if (it !is PatternEl) placementPanel(it) }
        when (val e = dv.selected) {
            null -> pagePanel()
            is TextEl -> textPanel(e)
            is LogoEl -> logoPanel(e)
            is LineEl -> linePanel(e)
            is FrameEl -> framePanel(e)
            is QrEl -> qrPanel(e)
            is OrnEl -> ornPanel(e)
            is ArtEl -> artPanel(e)
            is PatternEl -> patternPanel(e)
            is BadgeEl -> badgePanel(e)
        }
    }

    /** Two pages lie across (landscape), one page stands upright; then everything is laid out again. */
    private fun orientForFaces() {
        design.pages.forEach { pg -> pg.forEach { it.invalidate() } }
        Layout.arrangeAll(design)
        dv.selected = null
        dv.resetView()
    }

    /** New width and face height; each page keeps its share of the face. */
    private fun resizePage(wMm: Float, faceHMm: Float) {
        if (design.widthMm == wMm && design.faceHMm == faceHMm) return
        Layout.resizeFace(design, wMm, faceHMm)
        dv.resetView()
        changed(null)
    }

    private fun setSplit(f: Float) {
        if (design.pages.size < 2 || Math.abs(design.split - f) < 0.001f) return
        noteChange()
        Layout.setSplit(design, f)
        design.marginMm = design.marginMm.coerceAtMost(minOf(design.widthMm, design.pageH(0), design.pageH(1)) / 4f)
        dv.resetView(); changed(null); refreshPanel()
    }

    private fun pagePanel() {
        val p = panel
        p.header("التصميم")
        p.edit("اسم التصميم (يُستخدم كاسم للملفات)", { design.name }, { design.name = it }, false) { noteChange() }
        p.header("مقاس الطباعة")
        p.note("المقاس الحالي: عرض ${fmt(design.faceW / 10f)} × ارتفاع ${fmt(design.faceH / 10f)} سم" +
            if (design.pages.size > 1) "\nورقتان، كل ورقة ${fmt(minOf(design.faceW, design.faceH) / 10f)} × ${fmt(maxOf(design.faceW, design.faceH) / 10f)} سم" else "")
        p.buttons(*Sizes.bags.map { s -> s.label to {
            val a = minOf(s.wCm, s.hCm) * 10f; val b = maxOf(s.wCm, s.hCm) * 10f
            resizePage(a, b)
            refreshPanel()
        } }.toTypedArray(), perRow = 2)
        p.num("العرض", "سم", { design.widthMm / 10f }, { resizePage(it * 10f, design.faceHMm) }, 0.5f, 1f, 300f) { }
        p.num("الارتفاع", "سم", { design.faceH / 10f }, { resizePage(design.widthMm, it * 10f) }, 0.5f, 1f, 300f) { }
        if (design.pages.size == 1) p.buttons("↻ تدوير الصفحة (طولي/عرضي)" to { resizePage(design.heightMm, design.widthMm); refreshPanel() }, perRow = 1)

        p.header("عدد الصفحات")
        p.choice("", listOf("صفحة واحدة (بالطول)", "ورقتان (من اليسار لليمين)"), { if (design.pages.size > 1) 1 else 0 }, { i ->
            noteChange()
            val fw = minOf(design.faceW, design.faceH); val fh = maxOf(design.faceW, design.faceH)
            // two pages: page 1 is the top part of the bag's face, page 2 the bottom part; each file is a sheet of the bag's size
            if (i == 1 && design.pages.size == 1) { design.widthMm = fw; design.faceHMm = fh; Layout.splitFaces(design); design.page = 0; Layout.arrangeAll(design) }
            if (i == 0 && design.pages.size > 1) { Layout.mergeFaces(design); design.widthMm = fw; design.faceHMm = fh }
            design.marginMm = design.marginMm.coerceAtMost(minOf(design.widthMm, design.heightMm) / 4f)
            orientForFaces()
        }) { changed(null); refreshFaces(); refreshChips(); refreshPanel() }
        if (design.pages.size > 1) {
            p.note("الورقة 1: الاسم واللوكو. الورقة 2: الوصف والأرقام والعنوان. كل ورقة بمقاس الكيس، والتصميم عليها من اليسار لليمين مثل ملفات المطبعة.")
            p.check("عرض الورقة كاملة كما تُطبع (ألغِه لقراءة الكتابة بوضعها العادي)", { dv.showSheet }, { dv.showSheet = it }) { dv.resetView() }
            p.buttons("🔲 املأ الورقتين مثل ملف المطبعة" to { noteChange(); Layout.likePrintShop(design); dv.selected = null; changed(null); refreshChips(); refreshPanel() }, perRow = 1)
            p.header("حصة الورقة الأولى على الكيس")
            p.buttons("ثلاثة أرباع (الافتراضي)" to { setSplit(0.75f) }, "ثلثين" to { setSplit(2f / 3f) }, "النصف" to { setSplit(0.5f) }, perRow = 3)
            p.num("الورقة الأولى", "%", { Math.round(design.split * 100f).toFloat() }, { setSplit(it / 100f) }, 5f, 20f, 85f) { }

        }

        p.header("الألوان")
        p.colors("لون الطباعة (يُطبّق على كل العناصر)", { design.elements.firstOrNull()?.color ?: Color.BLACK }, { c ->
            design.pages.forEach { pg -> pg.forEach { it.color = c; it.invalidate() } }
        }, { dv.invalidate(); noteChange() })
        p.colors("لون الكيس (للمعاينة فقط، لا يُطبع)", { design.bagColor }, { design.bagColor = it }, { dv.invalidate(); noteChange() }, Palette.bags)

        orderList()
        p.buttons("✨ تصاميم أخرى بنفس المعلومات" to { gallery(infoFromDesign(), design.autoSeed + 1) }, "✏️ تعديل المعلومات وتصميم تلقائي" to { autoForm(infoFromDesign()) }, perRow = 1)

        p.header("الترتيب")
        p.num("الهامش الآمن", "ملم", { design.marginMm }, { design.marginMm = it }, 1f, 0f, 100f) { dv.invalidate(); noteChange() }
        p.check("خطوط ذكية: العنصر يلتصق بالوسط وبحواف العناصر الأخرى", { dv.smart }, { dv.smart = it }) {}
        p.check("إظهار خط الهامش الآمن", { dv.showMargins }, { dv.showMargins = it }) { dv.invalidate() }
        p.buttons("ترتيب تلقائي (لوكو، اسم، خط، معلومات)" to { noteChange(); if (design.pages.size > 1) Layout.fillPage(design) else Layout.autoArrange(design); dv.selected = null; dv.invalidate() }, perRow = 1)
        p.buttons("توسيط كل العناصر أفقياً" to {
            noteChange()
            design.elements.forEach { e -> val b = e.pageBounds(); e.cx += design.widthMm / 2 - b.centerX(); e.invalidate() }
            dv.invalidate()
        }, perRow = 1)
        p.note("نصيحة: اضغط على أي عنصر في التصميم لتحديده، اسحبه بإصبع لتحريكه، وبإصبعين لتكبيره أو تصغيره. ضغطتان سريعتان على الخلفية ترجع العرض.")
    }

    private var nudgeStep = 1f

    /** Buttons to move the selected element; shown at the top of every element panel. */
    private fun placementPanel(e: Element) {
        val p = panel
        p.header("مكان العنصر على الصفحة")
        val m = design.marginMm
        p.buttons(
            "→ يمين الصفحة" to { noteChange(); val b = e.pageBounds(); e.cx += (design.widthMm - m) - b.right; dv.invalidate(); refreshPanel() },
            "وسط" to { noteChange(); val b = e.pageBounds(); e.cx += design.widthMm / 2 - b.centerX(); dv.invalidate(); refreshPanel() },
            "يسار الصفحة ←" to { noteChange(); val b = e.pageBounds(); e.cx += m - b.left; dv.invalidate(); refreshPanel() },
        )
        p.note("تحريك خطوة خطوة:")
        p.choice("", listOf("خطوة 1 ملم", "خطوة 5 ملم"), { if (nudgeStep > 1f) 1 else 0 }, { nudgeStep = if (it == 1) 5f else 1f }) {}
        p.buttons(
            "→ يمين" to { noteChange(); e.cx += nudgeStep; dv.invalidate(); refreshPanel() },
            "↑ أعلى" to { noteChange(); e.cy -= nudgeStep; dv.invalidate(); refreshPanel() },
            "↓ أسفل" to { noteChange(); e.cy += nudgeStep; dv.invalidate(); refreshPanel() },
            "يسار ←" to { noteChange(); e.cx -= nudgeStep; dv.invalidate(); refreshPanel() },
            perRow = 4
        )
        p.header("ترتيب العنصر")
        val items = mutableListOf<Pair<String, () -> Unit>>(
            "⇡ تبديل مع اللي فوقه" to { noteChange(); swapVertical(e, true); dv.invalidate(); refreshPanel() },
            "⇣ تبديل مع اللي تحته" to { noteChange(); swapVertical(e, false); dv.invalidate(); refreshPanel() },
        )
        if (design.pages.size > 1) items.add("↔ نقل للصفحة ${if (design.page == 0) 2 else 1}" to { moveToOtherFace(e) })
        items.add("حذف 🗑" to { confirmDelete(e) })
        p.buttons(*items.toTypedArray(), perRow = 2)
    }

    /** Sorted top-to-bottom by the top edge of each element. */
    private fun verticalOrder(list: List<Element>) = list.filter { !it.hidden && !it.isBackdrop(design.widthMm) }.sortedBy { it.pageBounds().top }

    /** Swaps an element with its neighbour above or below, keeping the gap between them. */
    private fun swapVertical(e: Element, up: Boolean, list: List<Element> = design.elements) {
        val order = verticalOrder(list)
        val i = order.indexOf(e); if (i < 0) return
        val j = if (up) i - 1 else i + 1
        if (j !in order.indices) { toast(if (up) "هذا أعلى عنصر" else "هذا أسفل عنصر"); return }
        val a = if (up) order[j] else e      // the upper one
        val b = if (up) e else order[j]      // the lower one
        val ra = a.pageBounds(); val rb = b.pageBounds()
        val gap = rb.top - ra.bottom
        val bDy = ra.top - rb.top
        val aDy = (ra.top + rb.height() + gap) - ra.top
        b.cy += bDy; a.cy += aDy
        a.invalidate(); b.invalidate()
    }

    private fun moveToOtherFace(e: Element) {
        if (design.pages.size < 2) return
        noteChange()
        val from = design.pages[design.page]
        val to = design.pages[if (design.page == 0) 1 else 0]
        from.remove(e); to.add(e)
        select(null)
        toast("انتقل «${e.label()}» إلى الصفحة ${if (design.page == 0) 2 else 1}")
    }

    private fun confirmDelete(e: Element) {
        AlertDialog.Builder(this).setMessage("حذف «${e.label()}»؟").setPositiveButton("حذف") { _, _ ->
            noteChange(); design.pages.forEach { it.remove(e) }; select(null)
        }.setNegativeButton("إلغاء", null).show()
    }

    /** A list of the face's elements from top to bottom, each with order, move and delete buttons. */
    private fun orderList() {
        val p = panel
        p.header(if (design.pages.size > 1) "عناصر الصفحة ${design.page + 1} من الأعلى للأسفل" else "العناصر من الأعلى للأسفل")
        val order = verticalOrder(design.elements)
        if (order.isEmpty()) p.note("لا توجد عناصر. أضف عنصراً من الزر بالأسفل.")
        for (e in order) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = roundBg(Theme.chipBg, dp(10f)); setPadding(dpi(8f), dpi(2f), dpi(4f), dpi(2f))
            }
            row.addView(TextView(this).apply {
                text = e.label(); textSize = 15f; setTextColor(Theme.text); maxLines = 1
                setPadding(0, dpi(10f), 0, dpi(10f))
                setOnClickListener { select(e) }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            fun small(t: String, f: () -> Unit) = Button(this).apply {
                text = t; isAllCaps = false; textSize = 15f; minWidth = 0; minimumWidth = 0; setPadding(dpi(8f), 0, dpi(8f), 0)
                setTextColor(Theme.text); background = touchBg(Theme.card, dp(8f)); stateListAnimator = null
                setOnClickListener { f() }
            }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dpi(40f)).apply { setMargins(dpi(2f), 0, dpi(2f), 0) }
            row.addView(small("↑") { noteChange(); swapVertical(e, true); dv.invalidate(); refreshPanel() }, lp)
            row.addView(small("↓") { noteChange(); swapVertical(e, false); dv.invalidate(); refreshPanel() }, lp)
            if (design.pages.size > 1) row.addView(small("↔") { moveToOtherFace(e) }, lp)
            row.addView(small("🗑") { confirmDelete(e) }, lp)
            p.view(row)
        }
        p.note("↑ ↓ تبدّل مكان العنصر مع اللي فوقه أو تحته (مثلاً اسم المحل فوق اللوكو). ↔ تنقله للصفحة الثانية. اضغط على الاسم لتعديله.")
    }

    private fun commonPanel(e: Element) {
        val p = panel
        p.header("الموضع بالأرقام والاتجاه")
        p.num("أفقي (من اليسار)", "ملم", { e.cx }, { e.cx = it }, 1f, -5000f, 5000f) { changed(null) }
        p.num("عمودي (من الأعلى)", "ملم", { e.cy }, { e.cy = it }, 1f, -5000f, 5000f) { changed(null) }
        p.num("التدوير", "درجة", { e.rot }, { e.rot = it }, 5f, -360f, 360f) { changed(null) }
        p.buttons(
            "توسيط أفقي" to { noteChange(); val b = e.pageBounds(); e.cx += design.widthMm / 2 - b.centerX(); dv.invalidate(); refreshPanel() },
            "توسيط عمودي" to { noteChange(); val b = e.pageBounds(); e.cy += design.heightMm / 2 - b.centerY(); dv.invalidate(); refreshPanel() },
            "بدون تدوير" to { noteChange(); e.rot = 0f; dv.invalidate(); refreshPanel() },
        )
        p.colors("اللون", { e.color }, { e.color = it }, { changed(e) })
        p.check("مفرّغ (يظهر بلون الكيس فوق الشريط الممتلئ)", { e.knockout }, { e.knockout = it }) { changed(e) }
        p.header("العنصر")
        p.buttons(
            "تكرار" to { noteChange(); val c = e.copy(); c.cy += 8f; design.elements.add(c); select(c) },
            "تقديم ⬆" to { noteChange(); val i = design.elements.indexOf(e); if (i < design.elements.size - 1) { design.elements.removeAt(i); design.elements.add(i + 1, e) }; refreshChips(); dv.invalidate() },
            "تأخير ⬇" to { noteChange(); val i = design.elements.indexOf(e); if (i > 0) { design.elements.removeAt(i); design.elements.add(i - 1, e) }; refreshChips(); dv.invalidate() },
            "حذف 🗑" to { confirmDelete(e) },
            if (design.pages.size > 1) ("نسخه للصفحة الثانية" to {
                noteChange(); val other = design.pages[if (design.page == 0) 1 else 0]; other.add(e.copy()); toast("تمت إضافته للصفحة الثانية")
            }) else ("إلغاء التحديد" to { select(null) }),
            "إلغاء التحديد" to { select(null) },
        )
    }

    private fun textPanel(e: TextEl) {
        val p = panel
        p.header("النص")
        p.edit("", { e.text }, { e.text = it }, true) { changed(e); refreshChipsLater() }
        p.note("اكتب كل رقم أو سطر في سطر جديد. الأرقام والعربي يظهران بالاتجاه الصحيح.")
        val def = Fonts.get(e.fontId)
        p.view(p.button("الخط: ${def.name}  ▾") { fontDialog(e) }.apply { typeface = Fonts.typeface(def); textSize = 17f })
        if (def.variable) p.seek("سُمك الخط", def.wMin, def.wMax, { e.weight.coerceIn(def.wMin, def.wMax) }, { e.weight = it }, { changed(e) })
        p.num("حجم الخط", "ملم", { e.sizeMm }, { e.sizeMm = it }, 0.5f, 0.5f, 400f) { changed(e) }
        p.num("تعريض إضافي", "ملم", { e.boldMm }, { e.boldMm = it }, 0.05f, 0f, 20f, 2) { changed(e) }
        p.choice("محاذاة الأسطر بعضها مع بعض (تظهر عندما تختلف أطوال الأسطر)", listOf("يمين", "وسط", "يسار"), { e.align }, { e.align = it }) { changed(e) }
        p.note("لتحريك النص كله يميناً أو يساراً استخدم «مكان العنصر على الصفحة» في الأعلى.")
        p.spinner("زخرفة حول النص", Deco.textStyles, { e.decoration.coerceIn(0, Deco.textStyles.size - 1) }, { e.decoration = it }) { changed(e) }
        p.header("تأثيرات الحروف")
        p.spinner("شكل الكتابة", TextArt.warps, { e.warp.coerceIn(0, TextArt.warps.size - 1) }, { e.warp = it }) { changed(e); refreshPanel() }
        if (e.warp > 0) p.seek("قوة الانحناء", 0, 100, { (e.warpAmount * 100).toInt() }, { e.warpAmount = it / 100f }, { changed(e) })
        if (TextArt.isArabic(e.text)) {
            p.seek("مدّ الحروف (كشيدة)", 0, 8, { e.kashida }, { e.kashida = it }, { changed(e) })
            p.check("تداخل الحروف والكلمات (للنص بدون أيقونات)", { e.interlock }, { e.interlock = it }) { changed(e) }
            p.note("بعض الخطوط لا تقبل المدّ. إذا لم يتغيّر الشكل جرّب خطاً آخر مثل «لاله زار».")
        }
        if (e.name == "اسم البراند") p.buttons("اجعل الاسم شعاراً كاملاً" to { badgeSheet() }, perRow = 1)
        p.num("تباعد الأسطر", "×", { e.lineSpacing }, { e.lineSpacing = it }, 0.05f, 0.5f, 4f, 2) { changed(e) }
        p.num("تباعد الحروف (للأرقام واللاتيني)", "", { e.letterSpacing }, { e.letterSpacing = it }, 0.02f, -0.2f, 1f, 2) { changed(e) }

        p.header("الأيقونات بجانب النص")
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        IconLib.all.chunked(4).forEach { chunk ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { ic ->
                val on = e.icons.contains(ic.id)
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                    background = roundBg(if (on) Theme.primary else Theme.chipBg, dp(10f))
                    setPadding(0, dpi(4f), 0, dpi(4f))
                }
                cell.addView(IconView(this, ic).apply { tint = if (on) Color.WHITE else Theme.text }, LinearLayout.LayoutParams(dpi(28f), dpi(28f)))
                cell.addView(TextView(this).apply { text = ic.label; textSize = 11f; gravity = Gravity.CENTER; setTextColor(if (on) Color.WHITE else Theme.text) })
                cell.setOnClickListener {
                    noteChange()
                    if (on) e.icons.remove(ic.id) else { if (e.icons.isEmpty() && ic.id == "location") e.iconFirstOnly = true; e.icons.add(ic.id) }
                    changed(e); refreshPanel()
                }
                row.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dpi(3f), dpi(3f), dpi(3f), dpi(3f)) })
            }
            repeat(4 - chunk.size) { row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            grid.addView(row)
        }
        p.view(grid)
        if (e.icons.isNotEmpty()) {
            p.choice("مكان الأيقونات", listOf("يمين النص", "يسار النص"), { e.iconSide }, { e.iconSide = it }) { changed(e) }
            p.choice("الأيقونات تظهر في", listOf("كل سطر", "السطر الأول فقط"), { if (e.iconFirstOnly) 1 else 0 }, { e.iconFirstOnly = it == 1 }) { changed(e) }
            p.num("حجم الأيقونات", "×", { e.iconScale }, { e.iconScale = it }, 0.05f, 0.3f, 3f, 2) { changed(e) }
            p.buttons("ترتيب الأيقونات بالعكس" to { e.icons.reverse(); changed(e) }, perRow = 1)
        }
        commonPanel(e)
    }

    private var chipsPending = false
    private fun refreshChipsLater() {
        if (chipsPending) return
        chipsPending = true
        main.postDelayed({ chipsPending = false; refreshChips() }, 600)
    }

    private fun logoPanel(e: LogoEl) {
        val p = panel
        p.header("اللوكو")
        p.primaryButton(if (e.image.isEmpty()) "🖼 اختيار صورة اللوكو من الهاتف" else "🖼 تغيير صورة اللوكو") { pickLogo(e) }
        if (e.image.isNotEmpty()) {
            p.choice("طريقة الطباعة", listOf("فيكتور (أفضل جودة)", "الصورة كما هي"), { if (e.vector) 0 else 1 }, { e.vector = it == 0 }) {
                changed(e); if (e.vector && e.traced.isEmpty()) retrace(e); refreshPanel()
            }
            if (e.vector) {
                p.note("الفيكتور يحوّل اللوكو إلى أشكال لون واحد، فيبقى حاداً مهما كبّرت المقاس في PDF وSVG.")
                val status = p.note(if (e.traced.isEmpty()) "جاري التحويل..." else "✓ جاهز كفيكتور", Theme.primary)
                logoStatus = status
                p.seek("درجة القص (فاتح ← غامق)", 5, 95, { e.threshold }, { e.threshold = it }, { }, { retrace(e) })
                p.seek("تنعيم الحواف", 0, 4, { e.smooth }, { e.smooth = it }, { }, { retrace(e) })
                p.seek("إزالة النقاط الصغيرة", 0, 15, { e.despeckle }, { e.despeckle = it }, { }, { retrace(e) })
                p.check("عكس (اللوكو فاتح على خلفية غامقة)", { e.invert }, { e.invert = it }) { retrace(e) }
            } else {
                p.note("الصورة الأصلية تُطبع كما هي. للمقاسات الكبيرة استخدم صورة عالية الدقة، أو اختر الفيكتور.")
            }
        }
        p.num("عرض اللوكو", "ملم", { e.widthMm }, { e.widthMm = it }, 2f, 2f, 3000f) { changed(e) }
        p.header("إطار اللوكو")
        p.spinner("شكل الإطار", Deco.logoFrames, { e.frame.coerceIn(0, Deco.logoFrames.size - 1) }, { e.frame = it }) { changed(e); refreshPanel() }
        if (e.frame != 0) {
            p.seek("المسافة بين اللوكو والإطار", 0, 40, { (e.framePad * 100).toInt() }, { e.framePad = it / 100f }, { changed(e) })
            p.seek("سُمك الإطار", 1, 12, { (e.frameThickRel * 200).toInt().coerceIn(1, 12) }, { e.frameThickRel = it / 200f }, { changed(e) })
            if (e.frame == 7) {
                p.edit("الكتابة داخل الشريط", { e.frameText }, { e.frameText = it }, false) { changed(e) }
                p.spinner("خط الشريط", Fonts.all().map { it.name }, { Fonts.all().indexOfFirst { it.id == e.frameFont }.coerceAtLeast(0) }, { e.frameFont = Fonts.all()[it].id }) { changed(e) }
            }
        }
        commonPanel(e)
    }

    private var logoStatus: TextView? = null
    private var arrangeAfterLogo = false

    private fun pickLogo(e: LogoEl) {
        logoTarget = e
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "image/*" }
        try { startActivityForResult(i, REQ_LOGO) } catch (_: Throwable) {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }, REQ_LOGO)
        }
    }

    private fun retrace(e: LogoEl) {
        val bmp = Images.load(e.image) ?: return
        val gen = ++traceGen
        logoStatus?.text = "جاري التحويل إلى فيكتور..."
        val th = e.threshold; val sm = e.smooth; val ds = e.despeckle; val inv = e.invert
        Thread {
            val r = try { Tracer.trace(bmp, th, sm, ds, inv) } catch (t: Throwable) { null }
            main.post {
                if (gen != traceGen) return@post
                if (r == null || r.contours == 0) {
                    logoStatus?.text = "لم يظهر شيء. غيّر «درجة القص» أو جرّب «عكس»."
                    e.traced = r?.data ?: ""
                } else {
                    noteChange()
                    e.traced = r.data; e.tracedW = r.w; e.tracedH = r.h
                    design.pages.forEach { pg -> pg.filterIsInstance<LogoEl>().filter { it !== e && it.image == e.image && it.traced.isEmpty() }.forEach { o ->
                        o.traced = r.data; o.tracedW = r.w; o.tracedH = r.h; o.threshold = e.threshold; o.smooth = e.smooth; o.despeckle = e.despeckle; o.invert = e.invert; o.invalidate() } }
                    logoStatus?.text = "✓ جاهز كفيكتور (${r.contours} شكل)"
                    if (arrangeAfterLogo) { arrangeAfterLogo = false; e.invalidate(); design.pages.forEach { pg -> pg.forEach { it.invalidate() } }; Layout.autoArrange(design); if (design.pages.size > 1) { val cur = design.page; design.pages.indices.forEach { design.page = it; Layout.autoArrange(design) }; design.page = cur } }
                }
                e.invalidate(); dv.invalidate()
            }
        }.start()
    }

    private fun linePanel(e: LineEl) {
        val p = panel
        p.header("الخط الفاصل")
        p.spinner("الشكل", LineEl.styles, { e.style }, { e.style = it }) { changed(e) }
        p.num("الطول", "ملم", { e.lengthMm }, { e.lengthMm = it }, 2f, 1f, 3000f) { changed(e) }
        p.num("السُمك", "ملم", { e.thickMm }, { e.thickMm = it }, 0.1f, 0.05f, 50f, 2) { changed(e) }
        p.buttons("بعرض الصفحة" to { noteChange(); e.lengthMm = design.widthMm - 2 * design.marginMm; changed(e); refreshPanel() }, "عمودي" to { noteChange(); e.rot = 90f; changed(e); refreshPanel() }, perRow = 2)
        commonPanel(e)
    }

    private fun framePanel(e: FrameEl) {
        val p = panel
        p.header("الإطار")
        p.spinner("الشكل", FrameEl.shapes, { e.shapeType }, { e.shapeType = it }) { changed(e) }
        p.check("ممتلئ (شريط بلون الطباعة)", { e.filled }, { e.filled = it }) { changed(e); refreshPanel() }
        p.num("العرض", "ملم", { e.wMm }, { e.wMm = it }, 2f, 2f, 3000f) { changed(e) }
        p.num("الارتفاع", "ملم", { e.hMm }, { e.hMm = it }, 2f, 2f, 3000f) { changed(e) }
        p.num("السُمك", "ملم", { e.thickMm }, { e.thickMm = it }, 0.1f, 0.05f, 50f, 2) { changed(e) }
        if (e.shapeType == 1 || e.shapeType == 9) p.num("استدارة الزوايا", "ملم", { e.radiusMm }, { e.radiusMm = it }, 1f, 0f, 500f) { changed(e) }
        p.buttons("بحجم الصفحة" to {
            noteChange(); e.wMm = design.widthMm - 2 * design.marginMm; e.hMm = design.heightMm - 2 * design.marginMm
            e.cx = design.widthMm / 2; e.cy = design.heightMm / 2; e.rot = 0f; changed(e); refreshPanel()
        }, perRow = 1)
        commonPanel(e)
    }

    private fun ornPanel(e: OrnEl) {
        val p = panel
        p.header("الزخرفة")
        p.spinner("الشكل", OrnEl.kinds, { e.kind.coerceIn(0, OrnEl.kinds.size - 1) }, { k ->
            val n = OrnEl.make(k, design); if ((k in OrnEl.FRAMES) != (e.kind in OrnEl.FRAMES) || n.wMm / n.hMm > 2f * e.wMm / e.hMm || e.wMm / e.hMm > 2f * n.wMm / n.hMm) { e.wMm = n.wMm; e.hMm = n.hMm; e.thickMm = n.thickMm; if (k in OrnEl.FRAMES) { e.cx = design.widthMm / 2; e.cy = design.heightMm / 2 } }
            e.kind = k
        }) { changed(e); refreshPanel() }
        p.num("السُمك", "ملم", { e.thickMm }, { e.thickMm = it }, 0.1f, 0.15f, 20f, 2) { changed(e) }
        p.num("العرض", "ملم", { e.wMm }, { e.wMm = it }, 2f, 3f, 3000f) { changed(e) }
        p.num("الارتفاع", "ملم", { e.hMm }, { e.hMm = it }, 2f, 2f, 3000f) { changed(e) }
        if (e.kind in OrnEl.FRAMES) p.buttons("بحجم الصفحة" to { noteChange(); val n = OrnEl.make(e.kind, design); e.wMm = n.wMm; e.hMm = n.hMm; e.cx = design.widthMm / 2; e.cy = design.heightMm / 2; e.rot = 0f; changed(e); refreshPanel() }, "رتّب الكتابة داخل الإطار" to { noteChange(); Beautify.run(design); changed(null) }, perRow = 2)
        commonPanel(e)
    }

    private fun artPanel(e: ArtEl) {
        val p = panel
        p.header("الرسمة")
        p.buttons("تغيير الرسمة" to { artSheet { a -> noteChange(); e.arts = mutableListOf(a); changed(e); refreshChips(); refreshPanel() } },
            "إضافة رسمة بجانبها" to { if (e.arts.size >= 3) toast("ثلاث رسومات كحد أقصى") else artSheet { a -> noteChange(); val n = e.arts.size; e.arts.add(a); if (e.style == 0) e.wMm *= (n + 1f) / n; changed(e); refreshPanel() } }, perRow = 2)
        if (e.arts.size > 1) p.buttons("إزالة آخر رسمة" to { noteChange(); e.arts.removeAt(e.arts.size - 1); changed(e); refreshPanel() }, perRow = 1)
        p.gallery(ArtEl.styles.mapIndexed { i, n -> n to { ArtEl().apply { arts = e.arts.toMutableList(); style = i; filled = e.filled } } }, 3, 62f, { e.style }) { i -> noteChange(); e.style = i; changed(e); refreshPanel() }
        p.check("رسمة ممتلئة بدل الخطوط", { e.filled }, { e.filled = it }) { changed(e); refreshPanel() }
        p.num("العرض", "ملم", { e.wMm }, { e.wMm = it }, 2f, 3f, 2000f) { changed(e) }
        commonPanel(e)
    }

    private fun patternPanel(e: PatternEl) {
        val p = panel
        p.header("نقشة الخلفية")
        p.choice("تتكرر", PatternEl.sources, { e.source }, { i ->
            if (i == 0 && design.elements.none { it is LogoEl && it.traced.isNotEmpty() }) toast("أضف لوكو بطريقة الفيكتور أولاً، وإلى ذلك الحين تظهر نجوم")
            e.source = i
        }) { changed(e); refreshPanel() }
        if (e.source == 1) {
            p.buttons("إضافة رسمة" to { artSheet { a -> noteChange(); if (a !in e.arts) e.arts.add(a); changed(e); refreshPanel() } }, "إزالة آخر رسمة" to { if (e.arts.size > 1) { noteChange(); e.arts.removeAt(e.arts.size - 1); changed(e); refreshPanel() } }, perRow = 2)
            p.buttons(*ArtLib.groups.map { g -> g.title to { noteChange(); e.arts = g.items.take(4).map { it.id }.toMutableList(); changed(e); refreshPanel() } }.toTypedArray(), perRow = 3)
        }
        p.num("حجم الشكل", "ملم", { e.tileMm }, { e.tileMm = it }, 1f, 3f, 120f) { changed(e) }
        p.seek("التباعد", 20, 300, { (e.gap * 100).toInt() }, { e.gap = it / 100f }, { changed(e) })
        p.seek("الميلان", -90, 90, { e.angle.toInt() }, { e.angle = it.toFloat() }, { changed(e) })
        p.note("تترك النقشة فراغاً حول الكتابة واللوكو. الحبر لون واحد، فالخفّة تأتي من تصغير الشكل وزيادة التباعد.")
        p.colors("اللون", { e.color }, { e.color = it }, { changed(e) })
        p.buttons("حذف النقشة" to { confirmDelete(e) }, perRow = 1)
    }

    private fun badgePanel(e: BadgeEl) {
        val p = panel
        p.header("الاسم بشكل شعار")
        p.edit("الاسم", { e.text }, { e.text = it }, false) { changed(e) }
        p.edit("السطر الصغير", { e.sub }, { e.sub = it }, false) { changed(e) }
        p.gallery(BadgeEl.styles.mapIndexed { i, n -> n to { (Element.fromJson(e.toJson()) as BadgeEl).apply { style = i } } }, 3, 84f, { e.style }) { i -> noteChange(); e.style = i; changed(e); refreshPanel() }
        val fonts = Fonts.all()
        p.spinner("الخط", fonts.map { it.name }, { fonts.indexOfFirst { it.id == e.fontId }.coerceAtLeast(0) }, { e.fontId = fonts[it].id; if (fonts[it].variable) e.weight = fonts[it].wMax }) { changed(e); refreshPanel() }
        p.seek("مدّ الحروف (كشيدة)", 0, 8, { e.kashida }, { e.kashida = it }, { changed(e) })
        p.buttons("تغيير الرسمة" to { artSheet { a -> noteChange(); e.art = a; changed(e); refreshPanel() } }, "بدون رسمة" to { noteChange(); e.art = ""; changed(e); refreshPanel() }, perRow = 2)
        p.num("العرض", "ملم", { e.wMm }, { e.wMm = it }, 2f, 5f, 2000f) { changed(e) }
        commonPanel(e)
    }

    private fun qrPanel(e: QrEl) {
        val p = panel
        p.header("رمز QR")
        val et = p.edit("الرابط أو النص داخل الرمز", { e.content }, { e.content = it }, false, ltr = true) { changed(e) }
        p.note("بداية رابط جاهزة، أكمل بعدها اسم الحساب:")
        p.buttons(
            "انستغرام" to { et.setText("https://instagram.com/"); e.caption = "انستا"; et.setSelection(et.text.length); changed(e) },
            "تيك توك" to { et.setText("https://www.tiktok.com/@"); e.caption = "تيك توك"; et.setSelection(et.text.length); changed(e) },
            "فيسبوك" to { et.setText("https://facebook.com/"); e.caption = "فيسبوك"; et.setSelection(et.text.length); changed(e) },
            "واتساب" to { et.setText("https://wa.me/964"); e.caption = "واتساب"; et.setSelection(et.text.length); changed(e) },
            "سناب" to { et.setText("https://snapchat.com/add/"); e.caption = "سناب"; et.setSelection(et.text.length); changed(e) },
            "خرائط" to { et.setText("https://maps.app.goo.gl/"); e.caption = "الموقع"; et.setSelection(et.text.length); changed(e) },
        )
        p.edit("الكتابة تحت الرمز (اتركها فارغة لإخفائها)", { e.caption }, { e.caption = it }, false) { changed(e); refreshChipsLater() }
        p.num("حجم الرمز", "ملم", { e.sizeMm }, { e.sizeMm = it }, 1f, 5f, 1000f) { changed(e) }
        p.num("حجم الكتابة", "ملم", { e.captionSize }, { e.captionSize = it }, 0.5f, 0.5f, 200f) { changed(e) }
        p.check("مربعات بزوايا دائرية", { e.rounded }, { e.rounded = it }) { changed(e) }
        p.note("للطباعة: لا تصغّر الرمز عن 2 سم حتى يُقرأ بسهولة بالكاميرا.")
        commonPanel(e)
    }

    // ------------------------------------------------------------ dialogs
    private fun addDialog() {
        fun add(w: Int) {
            noteChange()
            val s = minOf(design.widthMm, design.heightMm)
            val e: Element = when (w) {
                0 -> TextEl().apply { text = "نص جديد"; sizeMm = s * 0.06f }
                1 -> TextEl().apply { text = "07700000000"; sizeMm = s * 0.05f; icons = mutableListOf("whatsapp", "viber"); iconSide = 1; name = "رقم الهاتف" }
                2 -> TextEl().apply { text = "المحافظة - المنطقة - الشارع"; sizeMm = s * 0.042f; icons = mutableListOf("location"); name = "العنوان" }
                3 -> TextEl().apply { text = "@account"; sizeMm = s * 0.045f; icons = mutableListOf("instagram", "tiktok"); iconSide = 1; name = "الحسابات" }
                4 -> QrEl().apply { sizeMm = s * 0.2f; captionSize = s * 0.03f }
                5 -> LogoEl().apply { widthMm = s * 0.35f }
                6 -> LineEl().apply { lengthMm = design.widthMm * 0.7f; thickMm = (s * 0.004f).coerceAtLeast(0.4f) }
                7 -> FrameEl().apply { wMm = design.widthMm - 2 * design.marginMm; hMm = design.heightMm - 2 * design.marginMm; thickMm = (s * 0.006f).coerceAtLeast(0.5f) }
                else -> FrameEl().apply { filled = true; shapeType = 5; wMm = design.widthMm - 2 * design.marginMm; hMm = design.heightMm * 0.2f; thickMm = (s * 0.006f).coerceAtLeast(0.5f) }
            }
            place(e)
            select(e)
            if (e is LogoEl) pickLogo(e)
        }
        sheet("إضافة عنصر") { p, dlg ->
            fun t(icon: String, n: String, w: Int) = Triple<String, String, () -> Unit>(icon, n) { dlg.dismiss(); add(w) }
            p.tiles(listOf(t("text-t", "نص", 0), t("phone", "رقم هاتف", 1), t("map-pin", "العنوان", 2), t("instagram-logo", "حساب انستغرام أو تيك توك", 3), t("qr-code", "رمز QR", 4), t("image", "لوكو أو صورة", 5),
                t("minus", "خط فاصل", 6), t("rectangle", "إطار", 7), t("paint-bucket", "شريط ممتلئ", 8),
                Triple("seal", "الاسم بشكل شعار") { dlg.dismiss(); badgeSheet() }, Triple("flower-lotus", "زخرفة") { dlg.dismiss(); ornSheet() }, Triple("sparkle", "رسمة جاهزة") { dlg.dismiss(); artSheet { addArt(it) } }), 3)
        }
    }

    private fun fontDialog(e: TextEl) {
        val fonts = Fonts.all()
        val sample = e.text.lineSequence().firstOrNull()?.take(24)?.ifBlank { "اسم البراند" } ?: "اسم البراند"
        val list = ListView(this)
        var dlg: AlertDialog? = null
        list.adapter = object : BaseAdapter() {
            override fun getCount() = fonts.size + 1
            override fun getItem(p: Int) = p
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(p: Int, cv: View?, parent: ViewGroup?): View {
                if (p == 0) return TextView(this@MainActivity).apply {
                    text = "➕ إضافة خط من الهاتف (TTF أو OTF)"; textSize = 15f; setTextColor(Theme.primary); setPadding(dpi(16f), dpi(14f), dpi(16f), dpi(14f))
                }
                val f = fonts[p - 1]
                return LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), dpi(8f), dpi(16f), dpi(8f))
                    if (f.id == e.fontId) setBackgroundColor(Theme.chipBg)
                    addView(TextView(this@MainActivity).apply { text = f.name; textSize = 12f; setTextColor(Theme.sub) })
                    addView(TextView(this@MainActivity).apply { text = sample; textSize = 24f; typeface = Fonts.typeface(f); setTextColor(Theme.text) })
                }
            }
        }
        list.setOnItemClickListener { _, _, pos, _ ->
            if (pos == 0) {
                fontTarget = e
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }, REQ_FONT)
            } else {
                noteChange()
                val f = fonts[pos - 1]
                val w0 = e.geo().bounds.width()
                e.fontId = f.id
                if (f.variable) e.weight = f.wDef
                e.invalidate()
                val w1 = e.geo().bounds.width()
                if (w0 > 0f && w1 > 0f) e.scaleBy((w0 / w1).coerceIn(0.4f, 3f))
                changed(e); refreshPanel()
            }
            dlg?.dismiss()
        }
        dlg = AlertDialog.Builder(this).setTitle("اختر الخط").setView(list).setNegativeButton("إغلاق", null).show()
    }

    private var fontTarget: TextEl? = null

    // ------------------------------------------------------------ automatic design
    private fun newChooser() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), dpi(8f), dpi(16f), dpi(8f)); layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val p = Panel(this, box)
        var dlg: AlertDialog? = null
        p.primaryButton("✨ صمّم لي تلقائياً") { dlg?.dismiss(); autoForm(AutoDesign.Info().apply { wCm = 25f; hCm = 30f }) }
        p.note("تكتب المعلومات، والتطبيق يقترح عليك تصاميم جاهزة تختار منها.")
        p.buttons("قالب جاهز أعدّله بنفسي" to { dlg?.dismiss(); newDialog() }, perRow = 1)
        dlg = AlertDialog.Builder(this).setTitle("تصميم جديد").setView(box).setNegativeButton("إلغاء", null).show()
    }

    /** The shop details of the current design, to make other designs from them. */
    private fun infoFromDesign(): AutoDesign.Info {
        if (design.autoInfo.isNotEmpty()) try { return AutoDesign.Info.fromJson(org.json.JSONObject(design.autoInfo)) } catch (_: Throwable) { }
        val all = design.pages.flatten()
        fun text(n: String) = all.filterIsInstance<TextEl>().firstOrNull { it.name == n }?.text ?: ""
        val logo = all.filterIsInstance<LogoEl>().firstOrNull { it.image.isNotEmpty() }
        val qrs = all.filterIsInstance<QrEl>()
        return AutoDesign.Info().apply {
            name = text("اسم البراند").ifBlank { all.filterIsInstance<BadgeEl>().firstOrNull()?.text ?: design.name }; english = text("الاسم بالإنجليزي"); desc = text("الوصف").ifBlank { all.filterIsInstance<BadgeEl>().firstOrNull()?.sub ?: "" }; phones = text("أرقام الهاتف"); address = text("العنوان")
            instagram = qrs.firstOrNull { it.content.contains("instagram") }?.content ?: ""
            tiktok = qrs.firstOrNull { it.content.contains("tiktok") }?.content ?: ""
            if (logo != null) { logoImage = logo.image; logoTraced = logo.traced; logoTw = logo.tracedW; logoTh = logo.tracedH }
            wCm = minOf(design.faceW, design.faceH) / 10f; hCm = maxOf(design.faceW, design.faceH) / 10f
            twoPages = design.pages.size > 1; split = design.split; bagType = design.bagType; bagColor = design.bagColor
        }
    }

    private var autoInfoPending: AutoDesign.Info? = null
    private var autoLogoStatus: TextView? = null

    private fun autoForm(info: AutoDesign.Info) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), dpi(6f), dpi(16f), 0); layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val p = Panel(this, box)
        p.spinner("نوع المحل", Templates.list.map { it.title }, { info.typeIndex }, { info.typeIndex = it }) {}
        p.edit("اسم المحل", { info.name }, { info.name = it }, false) {}
        p.edit("اسم المحل بالإنجليزي (اختياري)", { info.english }, { info.english = it }, false, ltr = true) {}
        p.edit("الوصف (ماذا يبيع)", { info.desc }, { info.desc = it }, false) {}
        p.edit("أرقام الهاتف (كل رقم في سطر)", { info.phones }, { info.phones = it }, true, ltr = true) {}
        p.edit("العنوان", { info.address }, { info.address = it }, true) {}
        p.header("اللوكو (اختياري)")
        autoLogoStatus = p.note(if (info.logoImage.isEmpty()) "بدون لوكو: يصنع التطبيق شعاراً من اسم المحل." else "✓ تمت إضافة اللوكو", Theme.primary)
        p.buttons("🖼 اختيار صورة اللوكو" to {
            autoInfoPending = info
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "image/*" }
            try { startActivityForResult(i, REQ_AUTO_LOGO) } catch (_: Throwable) { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }, REQ_AUTO_LOGO) }
        }, "بدون لوكو" to { info.logoImage = ""; info.logoTraced = ""; autoLogoStatus?.text = "بدون لوكو: يصنع التطبيق شعاراً من اسم المحل." }, perRow = 2)
        p.header("رموز QR (اختياري)")
        p.edit("رابط انستغرام", { info.instagram }, { info.instagram = it }, false, ltr = true) {}
        p.edit("رابط تيك توك", { info.tiktok }, { info.tiktok = it }, false, ltr = true) {}
        p.header("الكيس")
        p.spinner("نوع العلاكة", Mockup.bagTypes, { info.bagType }, { info.bagType = it }) {}
        p.spinner("المقاس", Sizes.bags.map { it.label }, { Sizes.bags.indexOfFirst { it.wCm == info.wCm && it.hCm == info.hCm }.coerceAtLeast(0) }, { info.wCm = Sizes.bags[it].wCm; info.hCm = Sizes.bags[it].hCm }) {}
        p.num("العرض", "سم", { info.wCm }, { info.wCm = it }, 0.5f, 1f, 300f) {}
        p.num("الارتفاع", "سم", { info.hCm }, { info.hCm = it }, 0.5f, 1f, 300f) {}
        p.choice("الصفحات", listOf("صفحة واحدة (بالطول)", "ورقتان (من اليسار لليمين)"), { if (info.twoPages) 1 else 0 }, { info.twoPages = it == 1 }) {}
        AlertDialog.Builder(this).setTitle("✨ صمّم لي تلقائياً").setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("اقترح تصاميم") { _, _ ->
                if (info.name.isBlank()) { toast("اكتب اسم المحل أولاً"); autoForm(info); return@setPositiveButton }
                gallery(info, 0)
            }
            .setNegativeButton("إلغاء", null).show()
    }

    /** Shows 8 designs made from the details; one press picks a design, «تصاميم أخرى» makes 8 new ones. */
    private fun gallery(info: AutoDesign.Info, startSeed: Int) {
        val count = (AutoDesign.LAYOUTS + 1) / 2 * 2
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(8f), dpi(6f), dpi(8f), 0) }
        val wait = TextView(this).apply { text = "جاري تجهيز التصاميم..."; textSize = 15f; setTextColor(Theme.text); gravity = Gravity.CENTER; setPadding(0, dpi(24f), 0, dpi(24f)) }
        grid.addView(wait)
        val dlg = AlertDialog.Builder(this).setTitle("اختر التصميم الذي يعجبك").setView(ScrollView(this).apply { addView(grid) })
            .setNeutralButton("تصاميم أخرى", null)
            .setNegativeButton("إلغاء", null).show()
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { dlg.dismiss(); gallery(info, startSeed + count) }
        Thread {
            val made = (startSeed until startSeed + count).map { seed ->
                val d = try { AutoDesign.generate(info, seed) } catch (t: Throwable) { null }
                val th = d?.let { try { AutoDesign.thumbnail(it, 420) } catch (t: Throwable) { null } }
                Triple(seed, d, th)
            }.filter { it.second != null && it.third != null }.toMutableList()
            // two sheets: the print shop's own layout comes first
            val shop = if (info.twoPages) try { AutoDesign.printShop(info, startSeed) } catch (t: Throwable) { null } else null
            if (shop != null) try { made.add(0, Triple(startSeed, shop, AutoDesign.thumbnail(shop, 420))) } catch (_: Throwable) { }
            main.post {
                if (!dlg.isShowing) return@post
                grid.removeAllViews()
                if (made.isEmpty()) { grid.addView(wait.apply { text = "تعذّر تجهيز التصاميم" }); return@post }
                made.chunked(2).forEach { pair ->
                    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    pair.forEach { (seed, d, th) ->
                        val cell = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                            background = roundBg(Theme.chipBg, dp(10f)); setPadding(dpi(6f), dpi(6f), dpi(6f), dpi(6f))
                        }
                        cell.addView(android.widget.ImageView(this).apply { setImageBitmap(th); adjustViewBounds = true }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                        cell.addView(TextView(this).apply { text = if (d === shop) "مثل ملف المطبعة" else AutoDesign.styles[Math.floorMod(seed, AutoDesign.LAYOUTS)]; textSize = 13f; setTextColor(Theme.text); gravity = Gravity.CENTER }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(4f) })
                        cell.addView(Button(this).apply {
                            text = if (d === shop) "اختيار هذا التصميم" else "اختيار تصميم ${seed + 1}"; isAllCaps = false; textSize = 13f; setTextColor(Color.WHITE)
                            background = roundBg(Theme.primary, dp(8f))
                            setOnClickListener {
                                dlg.dismiss()
                                Storage.saveCurrent(design)
                                undo.add(committed)
                                design = d!!
                                committed = design.toJson().toString(); pending = false
                                refreshAll()
                                toast("تم. تقدر تعدّل أي شيء، أو تفتح «تصاميم أخرى» من القائمة.")
                            }
                        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpi(40f)).apply { topMargin = dpi(6f) })
                        row.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dpi(4f), dpi(4f), dpi(4f), dpi(4f)) })
                    }
                    if (pair.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                    grid.addView(row)
                }
            }
        }.start()
    }

    private fun newDialog() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), dpi(8f), dpi(16f), 0); layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val p = Panel(this, box)
        var t = 0; var s = 2; var faces = 0; var bag = design.bagType.coerceIn(0, Mockup.bagTypes.size - 1)
        p.spinner("نوع العلاكة", Mockup.bagTypes, { bag }, { bag = it }) {}
        p.spinner("نوع المحل", Templates.list.map { it.title }, { t }, { t = it }) {}
        // size: a standard size from the list, or the width and height typed in by hand
        fun cmText(v: Float) = SvgNum.f(v, 1)
        val wEdit = EditText(this).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL; setText(cmText(Sizes.bags[s].wCm)); gravity = Gravity.CENTER; setTextColor(Theme.text); textSize = 17f }
        val hEdit = EditText(this).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL; setText(cmText(Sizes.bags[s].hCm)); gravity = Gravity.CENTER; setTextColor(Theme.text); textSize = 17f }
        p.spinner("المقاس", listOf("✏️ مقاس أكتبه بنفسي") + Sizes.bags.map { it.label }, { s + 1 }, { i -> if (i > 0) { s = i - 1; wEdit.setText(cmText(Sizes.bags[s].wCm)); hEdit.setText(cmText(Sizes.bags[s].hCm)) } else hEdit.requestFocus() }) {}
        p.note("أو اكتب المقاس الذي تريده بالسنتيمتر:")
        val sizeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        sizeRow.addView(p.label("العرض"), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        sizeRow.addView(wEdit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        sizeRow.addView(p.label("الارتفاع"), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        sizeRow.addView(hEdit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        sizeRow.addView(p.label("سم"), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        p.view(sizeRow)
        p.choice("الصفحات", listOf("صفحة واحدة (بالطول)", "ورقتان (من اليسار لليمين)"), { faces }, { faces = it }) {}
        p.note("يتجهز التصميم بلوكو واسم وخط وأرقام وعنوان، وبعدها تعدّل كل شيء. مع صفحتين: الأولى للوكو والاسم، والثانية لباقي المعلومات.")
        AlertDialog.Builder(this).setTitle("تصميم جديد").setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("إنشاء") { _, _ ->
                Storage.saveCurrent(design)
                fun num(e: EditText) = e.text.toString().replace('٫', '.').replace(',', '.').map { c -> if (c in '٠'..'٩') ('0' + (c - '٠')) else c }.joinToString("").toFloatOrNull()
                val wc = num(wEdit); val hc = num(hEdit)
                if (wc == null || hc == null || wc < 1f || hc < 1f || wc > 300f || hc > 300f) { toast("اكتب العرض والارتفاع بالسنتيمتر، من 1 إلى 300"); return@setPositiveButton }
                design = Templates.make(Templates.list[t], wc, hc, faces == 1)
                design.bagType = bag
                undo.clear(); committed = design.toJson().toString(); pending = false
                refreshAll()
            }.setNegativeButton("إلغاء", null).show()
    }

    // ------------------------------------------------------------ bag preview
    private fun previewDialog() {
        select(null)
        val dlg = android.app.Dialog(this, if (Theme.dark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setBackgroundColor(Theme.card); fitsSystemWindows = true }
        var scene = Prefs.scene.coerceIn(0, Bag3D.scenes.size - 1); var both = true
        val bv = Bag3DView(this)
        fun reload() = bv.show(design, scene, both)
        val fr = android.widget.FrameLayout(this)
        fr.addView(bv, android.widget.FrameLayout.LayoutParams(match, match))
        val hint = TextView(this).apply { text = "لفّ الكيس بإصبعك"; textSize = 13f; setTextColor(Color.WHITE); background = roundBg(0x77000000, dp(14f)); setPadding(dpi(14f), dpi(6f), dpi(14f), dpi(6f)) }
        fr.addView(hint, android.widget.FrameLayout.LayoutParams(wrap, wrap, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dpi(10f) })
        hint.animate().alpha(0f).setStartDelay(3500).setDuration(600).start()
        fr.addView(iconBtn("x", "إغلاق", Color.WHITE, 0x66000000) { dlg.dismiss() }, android.widget.FrameLayout.LayoutParams(dpi(42f), dpi(42f), Gravity.TOP or Gravity.END).apply { setMargins(dpi(10f), dpi(10f), dpi(10f), 0) })
        root.addView(fr, LinearLayout.LayoutParams(match, 0, 1f))

        val sc = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dpi(8f), dpi(8f), dpi(8f), 0) }
        fun scenes() { sc.removeAllViews(); Bag3D.scenes.forEachIndexed { i, n -> sc.addView(chip(n, i == scene) { scene = i; Prefs.scene = i; scenes(); reload() }, LinearLayout.LayoutParams(wrap, dpi(36f)).apply { setMargins(dpi(3f), 0, dpi(3f), 0) }) } }
        scenes()
        root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(sc) }, LinearLayout.LayoutParams(match, wrap))

        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(8f), dpi(4f), dpi(8f), dpi(10f)) }
        val p = Panel(this, box)
        p.tiles(listOf(
            Triple("identification-card", "صورة للزبون") { cardSheet(scene, both) }, Triple("video-camera", "فيديو") { videoSheet(scene, both) },
            Triple("download-simple", "حفظ الصورة") { shot(scene, both, bv.yaw, bv.pitch, false) }, Triple("share-network", "إرسال") { shot(scene, both, bv.yaw, bv.pitch, true) }), 4)
        p.spinner("نوع العلاكة", Mockup.bagTypes, { design.bagType.coerceIn(0, Mockup.bagTypes.size - 1) }, { design.bagType = it }) { noteChange(); reload() }
        p.colors("لون الكيس", { design.bagColor }, { design.bagColor = it }, { dv.invalidate(); noteChange(); reload() }, Palette.bags)
        p.colors("لون الطباعة", { inkColor() }, { c -> noteChange(); design.pages.forEach { pg -> pg.forEach { it.color = c; it.invalidate() } } }, { dv.invalidate(); reload() })
        p.check("الطباعة على الوجهين", { both }, { both = it }) { reload() }
        p.note("المعاينة صورة توضيحية للزبون، والطباعة الحقيقية تكون من «تصدير».")
        root.addView(ScrollView(this).apply { addView(box) }, LinearLayout.LayoutParams(match, (resources.displayMetrics.heightPixels * 0.27f).toInt()))
        dlg.setContentView(root)
        dlg.window?.apply { statusBarColor = Theme.card; navigationBarColor = Theme.card; @Suppress("DEPRECATION") if (!Theme.dark) decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR }
        dlg.setOnDismissListener { bv.close(); refreshPanel() }
        dlg.show(); reload(); bv.intro()
    }

    /** Work that takes a moment: runs in the background with a message, and can be stopped. */
    private fun busy(title: String, work: (say: (String) -> Unit, stopped: () -> Boolean) -> Unit) {
        val msg = TextView(this).apply { text = "لحظات..."; textSize = 15f; setTextColor(Theme.text); setPadding(dpi(22f), dpi(16f), dpi(22f), dpi(16f)) }
        var stop = false
        val dlg = AlertDialog.Builder(this).setTitle(title).setView(msg).setCancelable(false).setNegativeButton("إلغاء") { _, _ -> stop = true }.show()
        Thread {
            var err: String? = null
            try { work({ t -> main.post { msg.text = t } }, { stop }) } catch (t: OutOfMemoryError) { err = "الذاكرة لا تكفي" } catch (t: Throwable) { err = t.message ?: t.toString() }
            main.post { if (!isDestroyed && dlg.isShowing) dlg.dismiss(); if (err != null && !stop) toast("لم يكتمل: $err") }
        }.start()
    }

    private fun shot(scene: Int, both: Boolean, yaw: Float, pitch: Float, send: Boolean) {
        val d = Design.fromJson(design.toJson())
        busy("تجهيز الصورة") { _, _ -> val b = ClientCard.single(d, scene, both, yaw, pitch); main.post { saveMockup(b, send) } }
    }

    private fun cardSheet(scene: Int, both: Boolean) = sheet("صورة للزبون", true) { p, dlg ->
        val img = ImageView(this).apply { adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER }
        p.box.addView(img, LinearLayout.LayoutParams(match, dpi(360f)))
        var b: android.graphics.Bitmap? = null; var gen = 0
        val d = Design.fromJson(design.toJson())
        val again = Runnable { val g = ++gen; Thread { val n = try { ClientCard.make(d, scene, both, Prefs.press, Prefs.pressPhone) } catch (t: Throwable) { null }; main.post { if (g == gen && n != null) { b = n; img.setImageBitmap(n) } } }.start() }
        fun later() { main.removeCallbacks(again); main.postDelayed(again, 700) }
        p.buttons("إرسال (واتساب وغيره)" to { b?.let { saveMockup(it, true) } ?: toast("لحظات، الصورة تتجهز") }, "حفظ في الهاتف" to { b?.let { saveMockup(it, false) } ?: toast("لحظات، الصورة تتجهز") }, perRow = 2)
        p.edit("اسم مطبعتك (يُحفظ للمرات القادمة)", { Prefs.press }, { Prefs.press = it }, false) { later() }
        p.edit("رقمك (اختياري)", { Prefs.pressPhone }, { Prefs.pressPhone = it }, false, ltr = true) { later() }
        again.run()
    }

    private fun videoSheet(scene: Int, both: Boolean) = sheet("فيديو الكيس وهو يدور") { p, dlg ->
        p.note("خمس ثوانٍ، طولي، يناسب الحالات والستوري. قد يستغرق صنعه دقيقة.")
        p.edit("اسم مطبعتك أسفل الفيديو (اختياري)", { Prefs.press }, { Prefs.press = it }, false) {}
        p.buttons("اصنع وأرسل" to { dlg.dismiss(); makeVideo(scene, both, true) }, "اصنع واحفظ" to { dlg.dismiss(); makeVideo(scene, both, false) }, perRow = 2)
    }

    private fun makeVideo(scene: Int, both: Boolean, send: Boolean) {
        val d = Design.fromJson(design.toJson()); val press = Prefs.press
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        busy("صنع الفيديو") { say, stopped ->
            try {
                val f = File(cacheDir, "turn.mp4")
                TurnVideo(d, scene, both, press).write(f, { say("جاري صنع الفيديو... $it%") }, stopped)
                main.post { saveMedia(Exporter.safeName(d) + "_فيديو.mp4", "video/mp4", send) { o -> f.inputStream().use { it.copyTo(o) }; f.delete() } }
            } finally { main.post { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } }
        }
    }

    /** The flat picture with the check-your-details lines above it. */
    private fun proofDialog() {
        select(null)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(12f), dpi(6f), dpi(12f), 0); layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val img = ImageView(this).apply { adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER }
        box.addView(img, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val opts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(opts)
        val p = Panel(this, opts)
        var face = design.page.coerceIn(0, design.pages.size - 1)
        var bmp: android.graphics.Bitmap? = null
        var gen = 0
        fun redraw() {
            val g = ++gen
            val d = Design.fromJson(design.toJson())
            Thread {
                val b = try { Mockup.render(d, face, 1200) } catch (t: Throwable) { null }
                main.post { if (g == gen && b != null) { bmp = b; img.setImageBitmap(b) } }
            }.start()
        }
        p.spinner("نوع العلاكة", Mockup.bagTypes, { design.bagType.coerceIn(0, Mockup.bagTypes.size - 1) }, { design.bagType = it }) { noteChange(); redraw() }
        p.colors("لون الكيس", { design.bagColor }, { design.bagColor = it }, { dv.invalidate(); noteChange(); redraw() }, Palette.bags)
        p.colors("لون الطباعة (الخط واللوكو)", { design.elements.firstOrNull()?.color ?: Color.BLACK }, { c ->
            noteChange()
            design.pages.forEach { pg -> pg.forEach { it.color = c; it.invalidate() } }
        }, { dv.invalidate(); redraw() })
        p.check("إظهار الكتابة أعلى الصورة", { design.mockHeader }, { design.mockHeader = it }) { noteChange(); redraw() }
        p.edit("السطر الأبيض", { design.mockLine1 }, { design.mockLine1 = it }, false) { noteChange(); redraw() }
        p.edit("السطر الأحمر", { design.mockLine2 }, { design.mockLine2 = it }, false) { noteChange(); redraw() }
        p.note("المعاينة صورة توضيحية للزبون، والطباعة الحقيقية تكون من «تصدير».")
        redraw()
        AlertDialog.Builder(this).setTitle("صورة المراجعة").setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("حفظ الصورة") { _, _ -> bmp?.let { saveMockup(it, false) } }
            .setNeutralButton("مشاركة") { _, _ -> bmp?.let { saveMockup(it, true) } }
            .setNegativeButton("إغلاق", null).show()
    }

    private fun saveMockup(b: android.graphics.Bitmap, shareIt: Boolean) = saveMedia(Exporter.safeName(design) + "_معاينة.jpg", "image/jpeg", shareIt) { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 93, it) }

    private fun saveMedia(name: String, mime: String, shareIt: Boolean, write: (java.io.OutputStream) -> Unit) {
        Thread {
            var err: String? = null
            var file: File? = null
            try {
                if (!shareIt && Build.VERSION.SDK_INT >= 29) {
                    val cv = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                        put(MediaStore.MediaColumns.MIME_TYPE, mime)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/طبعات الأكياس")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: throw IllegalStateException("تعذّر إنشاء $name")
                    contentResolver.openOutputStream(uri)?.use { write(it) } ?: throw IllegalStateException("تعذّر الكتابة")
                    contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                } else {
                    Storage.shareDir().listFiles()?.forEach { it.delete() }
                    val f = File(Storage.shareDir(), name)
                    f.outputStream().use { write(it) }
                    file = f
                }
            } catch (t: Throwable) { err = t.message ?: t.toString() }
            main.post {
                when {
                    err != null -> toast("لم يُحفظ: $err")
                    file != null && shareIt -> share(listOf(file!!))
                    file != null -> toast("تم الحفظ")
                    else -> toast("تم الحفظ في التنزيلات ← طبعات الأكياس")
                }
            }
        }.start()
    }

    private fun saveDesign() {
        try { Storage.save(design); toast("تم حفظ «${design.name}» في تصاميمي") } catch (t: Throwable) { toast("تعذّر الحفظ: ${t.message}") }
    }

    private fun openDialog() {
        val items = Storage.list()
        if (items.isEmpty()) { toast("لا توجد تصاميم محفوظة بعد. اضغط «حفظ» لحفظ التصميم الحالي."); return }
        val list = ListView(this)
        var dlg: AlertDialog? = null
        val df = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US)
        val thumbs = HashMap<String, android.graphics.Bitmap>()
        list.adapter = object : BaseAdapter() {
            override fun getCount() = items.size
            override fun getItem(p: Int) = items[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(p: Int, cv: View?, parent: ViewGroup?): View {
                val d = items[p]
                val row = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(12f), dpi(8f), dpi(12f), dpi(8f)) }
                val th = thumbs.getOrPut(d.id) { try { Exporter.thumbnail(d, dpi(64f)) } catch (_: Throwable) { android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888) } }
                row.addView(ImageView(this@MainActivity).apply { setImageBitmap(th); setBackgroundColor(Theme.canvas) }, LinearLayout.LayoutParams(dpi(64f), dpi(64f)))
                row.addView(TextView(this@MainActivity).apply {
                    text = "${d.name}\n${fmt(d.faceW / 10f)} × ${fmt(d.faceH / 10f)} سم • ${if (d.pages.size > 1) "صفحتان" else "صفحة واحدة"}\n${df.format(Date(d.updated))}"
                    textSize = 14f; setPadding(dpi(12f), 0, dpi(12f), 0)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                return row
            }
        }
        list.setOnItemClickListener { _, _, pos, _ ->
            Storage.saveCurrent(design)
            design = Storage.list().firstOrNull { it.id == items[pos].id } ?: items[pos]
            undo.clear(); committed = design.toJson().toString(); pending = false
            refreshAll(); dlg?.dismiss()
        }
        list.setOnItemLongClickListener { _, _, pos, _ ->
            AlertDialog.Builder(this).setMessage("حذف «${items[pos].name}» من تصاميمي؟").setPositiveButton("حذف") { _, _ ->
                Storage.delete(items[pos]); dlg?.dismiss(); openDialog()
            }.setNegativeButton("إلغاء", null).show()
            true
        }
        dlg = AlertDialog.Builder(this).setTitle("تصاميمي (اضغط مطولاً للحذف)").setView(list).setNegativeButton("إغلاق", null).show()
    }

    // ------------------------------------------------------------ export
    private fun exportDialog() {
        val o = pendingExport ?: ExportOptions()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), dpi(4f), dpi(16f), 0); layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val p = Panel(this, box)
        val f = pendingFormats
        p.header("الصيغ")
        p.check("PDF فيكتور (للمطبعة، ملف لكل صفحة)", { f[2] }, { f[2] = it }) {}
        p.check("SVG فيكتور (للتعديل في إليستريتر وكورل)", { f[1] }, { f[1] = it }) {}
        p.check("PNG بدقة عالية", { f[0] }, { f[0] = it }) {}
        p.check("PNG معاينة على العلاكة (لإرسالها للزبون)", { exportMockup }, { exportMockup = it }) {}
        p.check("ملفات المطبعة (PDF وSVG وPNG) بالأسود على أبيض فقط", { o.mono }, { o.mono = it }) {}
        p.note("التصميم ومعاينة العلاكة يبقيان بالألوان اللي اخترتها.")
        p.choice("صفحة PDF", listOf("ورقة A4 (مثل ملفات المطبعة)", "بمقاس الكيس الحقيقي"), { if (o.a4) 0 else 1 }, { o.a4 = it == 0 }) {}
        p.note("أسماء الملفات مثل: ${Exporter.printName(design)}.pdf" + if (design.pages.size > 1) " و ${Exporter.printName(design)} 2.pdf" else "")
        p.header("دقة PNG")
        val info = p.note("")
        fun upd() { val (w, h) = Exporter.pngPixels(design, o); info.text = "${o.dpi} نقطة/إنش = $w × $h بكسل" }
        p.choice("", listOf("300", "600", "1200"), { when (o.dpi) { 300 -> 0; 1200 -> 2; else -> 1 } }, { o.dpi = listOf(300, 600, 1200)[it] }) { upd() }
        upd()
        p.header("الخلفية")
        p.choice("", listOf("شفافة", "بيضاء", "بلون الكيس"), { o.background }, { o.background = it }) {}
        p.header("خيارات المطبعة")
        p.choice("هامش القص (Bleed)", listOf("بدون", "3 ملم", "5 ملم"), { when (o.bleedMm) { 3f -> 1; 5f -> 2; else -> 0 } }, { o.bleedMm = listOf(0f, 3f, 5f)[it] }) { upd() }
        p.check("علامات القص في PDF", { o.cropMarks }, { o.cropMarks = it }) {}
        p.check("طباعة معكوسة (مرآة) لأفلام الشاشة والطباعة الحرارية", { o.mirror }, { o.mirror = it }) {}
        p.check("عكس الألوان (أبيض على أكياس غامقة / نيجاتيف)", { o.invert }, { o.invert = it }) {}
        p.header("مكان الحفظ")
        p.choice("", listOf("التنزيلات", "مجلد أختاره"), { saveTarget }, { saveTarget = it }) {}
        p.note("التنزيلات: تُحفظ الملفات في مجلد Download/طبعات الأكياس على هاتفك.")
        AlertDialog.Builder(this).setTitle("تصدير «${design.name}»").setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("حفظ") { _, _ ->
                pendingExport = o
                if (!f.any { it } && !exportMockup) { toast("اختر صيغة واحدة على الأقل"); return@setPositiveButton }
                if (saveTarget == 0 && Build.VERSION.SDK_INT >= 29) { runExport(o, Target.DOWNLOADS, null); return@setPositiveButton }
                try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_TREE) } catch (_: Throwable) { toast("الهاتف لا يدعم اختيار مجلد، استخدم «مشاركة»") }
            }
            .setNeutralButton("مشاركة") { _, _ ->
                pendingExport = o
                if (!f.any { it } && !exportMockup) { toast("اختر صيغة واحدة على الأقل"); return@setNeutralButton }
                runExport(o, Target.SHARE, null)
            }
            .setNegativeButton("إلغاء", null).show()
    }

    private enum class Target { DOWNLOADS, TREE, SHARE }
    private var saveTarget = 0

    /** Writes the chosen files. If tree is null the files are shared to another app. */
    private fun runExport(o: ExportOptions, target: Target, tree: Uri?) {
        val d = Design.fromJson(design.toJson())
        val base = Exporter.printName(d)
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
        val msg = TextView(this).apply { text = "جاري التجهيز..."; textSize = 14f }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(20f), dpi(16f), dpi(20f), dpi(8f)); addView(msg); addView(bar) }
        val dlg = AlertDialog.Builder(this).setTitle("تصدير").setView(box).setCancelable(false).show()
        Thread {
            val made = ArrayList<String>()
            var firstPdf: Uri? = null
            val shareFiles = ArrayList<File>()
            var error: String? = null
            try {
                val jobs = ArrayList<Triple<String, String, (java.io.OutputStream) -> Unit>>()
                val faces = d.pages.size
                for (pi in 0 until faces) {
                    val sfx = if (pi > 0) " ${pi + 1}" else ""
                    if (pendingFormats[2]) jobs.add(Triple("$base$sfx.pdf", "application/pdf") { out -> Exporter.writePdf(d, o, out, listOf(pi)) })
                    if (pendingFormats[1]) jobs.add(Triple("$base$sfx.svg", "image/svg+xml") { out -> out.write(Exporter.buildSvg(d, o, pi).toByteArray(Charsets.UTF_8)) })
                    if (pendingFormats[0]) jobs.add(Triple("${base}$sfx.png", "image/png") { out ->
                        Exporter.writePng(d, o, pi, out) { fr -> main.post { msg.text = "PNG$sfx ${(fr * 100).toInt()}%" } }
                    })
                    if (exportMockup && pi == 0) jobs.add(Triple("$base معاينة.png", "image/png") { out ->
                        val b = Mockup.render(d, pi, 2000)
                        b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out); b.recycle()
                    })
                }
                val treeDoc = tree?.let { DocumentsContract.buildDocumentUriUsingTree(it, DocumentsContract.getTreeDocumentId(it)) }
                if (target == Target.SHARE) Storage.shareDir().listFiles()?.forEach { it.delete() }
                jobs.forEachIndexed { k, (name, mime, write) ->
                    main.post { msg.text = "جاري إنشاء $name"; bar.progress = (k * 1000 / jobs.size) }
                    if (target == Target.DOWNLOADS && Build.VERSION.SDK_INT >= 29) {
                        // replace earlier files of the same name (and their "(1)" copies) so the newest is the one that opens
                        val dot = name.lastIndexOf('.')
                        val stem = name.substring(0, dot); val ext = name.substring(dot)
                        try {
                            contentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME),
                                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND (${MediaStore.MediaColumns.DISPLAY_NAME} = ? OR ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?)",
                                arrayOf(Environment.DIRECTORY_DOWNLOADS + "/طبعات الأكياس%", name, "$stem (%)$ext"), null)?.use { c ->
                                while (c.moveToNext()) {
                                    val old = c.getString(1) ?: continue
                                    if (old != name && !Regex(Regex.escape(stem) + " \\(\\d+\\)" + Regex.escape(ext)).matches(old)) continue
                                    try { contentResolver.delete(android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0)), null, null) } catch (_: Throwable) {}
                                }
                            }
                        } catch (_: Throwable) {}
                        val cv = ContentValues().apply {
                            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                            put(MediaStore.MediaColumns.MIME_TYPE, mime)
                            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/طبعات الأكياس")
                            put(MediaStore.MediaColumns.IS_PENDING, 1)
                        }
                        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: throw IllegalStateException("تعذّر إنشاء $name")
                        contentResolver.openOutputStream(uri)?.use { raw -> java.io.BufferedOutputStream(raw, 1 shl 16).use { write(it) } } ?: throw IllegalStateException("تعذّر الكتابة")
                        contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                        if (firstPdf == null && mime == "application/pdf") firstPdf = uri
                    } else if (treeDoc != null) {
                        val doc = DocumentsContract.createDocument(contentResolver, treeDoc, mime, name) ?: throw IllegalStateException("تعذّر إنشاء $name")
                        contentResolver.openOutputStream(doc)?.use { raw -> java.io.BufferedOutputStream(raw, 1 shl 16).use { write(it) } } ?: throw IllegalStateException("تعذّر الكتابة")
                        if (firstPdf == null && mime == "application/pdf") firstPdf = doc
                    } else {
                        val f = File(Storage.shareDir(), name)
                        java.io.BufferedOutputStream(f.outputStream(), 1 shl 16).use { write(it) }
                        shareFiles.add(f)
                    }
                    made.add(name)
                }
            } catch (oom: OutOfMemoryError) {
                error = "الذاكرة لا تكفي لهذه الدقة. جرّب دقة أقل لـ PNG."
            } catch (t: Throwable) {
                error = t.message ?: t.toString()
            }
            main.post {
                dlg.dismiss()
                if (error != null) {
                    AlertDialog.Builder(this).setTitle("لم يكتمل التصدير").setMessage(error).setPositiveButton("حسناً", null).show()
                } else if (target != Target.SHARE) {
                    val where = if (target == Target.DOWNLOADS) "في مجلد التنزيلات ← طبعات الأكياس:\n" else "في المجلد الذي اخترته:\n"
                    val note = if (o.mono) "\n\nملفات المطبعة بالأسود على أبيض. الملفات القديمة بنفس الاسم استُبدلت بالجديدة." else ""
                    val b = AlertDialog.Builder(this).setTitle("✓ تم الحفظ").setMessage("تم حفظ الملفات " + where + made.joinToString("\n") + note).setPositiveButton("حسناً", null)
                    firstPdf?.let { u -> b.setNeutralButton("فتح ملف PDF") { _, _ ->
                        try { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } catch (_: Throwable) { toast("لا يوجد تطبيق لفتح PDF") }
                    } }
                    b.show()
                } else {
                    share(shareFiles)
                }
            }
        }.start()
    }

    private fun share(files: List<File>) {
        if (files.isEmpty()) return
        val uris = ArrayList(files.map { ShareProvider.uriFor(it) })
        val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).apply { type = ShareProvider.mime(files[0].name); putExtra(Intent.EXTRA_STREAM, uris[0]) }
        else Intent(Intent.ACTION_SEND_MULTIPLE).apply { type = "*/*"; putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris) }
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(i, "إرسال الملفات"))
    }

    // ------------------------------------------------------------ results
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data?.data == null) return
        val uri = data.data!!
        when (requestCode) {
            REQ_LOGO -> {
                val e = logoTarget ?: return
                toast("جاري تحميل الصورة...")
                Thread {
                    val name = try { Images.import(uri) } catch (t: Throwable) { null }
                    main.post {
                        if (name == null) { toast("تعذّر فتح الصورة"); return@post }
                        noteChange()
                        arrangeAfterLogo = e.image.isEmpty()
                        e.image = name; e.traced = ""
                        // a two-face bag gets the same logo on the other face if it has none yet
                        design.pages.forEach { pg -> pg.filterIsInstance<LogoEl>().filter { it !== e && it.image.isEmpty() }.forEach { o -> o.image = name; o.traced = ""; o.vector = e.vector; o.invalidate() } }
                        e.invalidate(); dv.invalidate()
                        if (dv.selected != e) select(e) else { refreshPanel(); panelScroll.post { panelScroll.scrollTo(0, 0) } }
                        if (e.vector) retrace(e) else if (arrangeAfterLogo) { arrangeAfterLogo = false; Layout.autoArrange(design); dv.invalidate() }
                    }
                }.start()
            }
            REQ_FONT -> {
                val e = fontTarget ?: return
                var display: String? = null
                try { contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) display = it.getString(0) } } catch (_: Throwable) { }
                val f = try { Fonts.importFont(this, uri, display) } catch (_: Throwable) { null }
                if (f == null) { toast("هذا الملف ليس خطاً صالحاً (TTF أو OTF)") ; return }
                noteChange(); e.fontId = f.id; changed(e); refreshPanel()
                toast("تمت إضافة الخط")
            }
            REQ_AUTO_LOGO -> {
                val info = autoInfoPending ?: return
                autoLogoStatus?.text = "جاري تجهيز اللوكو..."
                Thread {
                    val name = try { Images.import(uri) } catch (t: Throwable) { null }
                    val tr = name?.let { n -> Images.load(n)?.let { b -> try { Tracer.trace(b, 50, 1, 3, false) } catch (t: Throwable) { null } } }
                    main.post {
                        if (name == null) { autoLogoStatus?.text = "تعذّر فتح الصورة"; return@post }
                        info.logoImage = name
                        info.logoTraced = tr?.data ?: ""; info.logoTw = tr?.w ?: 0f; info.logoTh = tr?.h ?: 0f
                        autoLogoStatus?.text = "✓ تمت إضافة اللوكو"
                    }
                }.start()
            }
            REQ_TREE -> {
                val o = pendingExport ?: return
                runExport(o, Target.TREE, uri)
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (dv.selected != null || panelOpen) { select(null); openPanel(false); return }
        AlertDialog.Builder(this).setMessage("الخروج من التطبيق؟ تصميمك الحالي محفوظ تلقائياً.")
            .setPositiveButton("خروج") { _, _ -> Storage.saveCurrent(design); finish() }
            .setNegativeButton("بقاء", null).show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    @Suppress("unused") private fun unusedEdit(e: EditText) = e
}
