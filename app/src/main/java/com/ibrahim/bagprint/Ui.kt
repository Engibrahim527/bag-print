package com.ibrahim.bagprint

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import java.util.Locale

object Theme {
    var dark = false; private set
    var primary = 0; private set
    /** Text and icons in the brand colour. */
    var primaryDark = 0; private set
    val accent = 0xFFFF8F00.toInt()
    var text = 0; private set
    var sub = 0; private set
    var chipBg = 0; private set
    var panelBg = 0; private set
    /** Bars, sheets and small buttons on top of [panelBg]. */
    var card = 0; private set
    /** Around the page in the design area. */
    var canvas = 0; private set
    var line = 0; private set

    init { use(false) }

    fun use(night: Boolean) {
        dark = night
        fun c(light: Long, dark: Long) = (if (night) dark else light).toInt()
        primary = c(0xFF00695C, 0xFF00897B); primaryDark = c(0xFF004D40, 0xFF9FE0D6)
        text = c(0xFF1E2628, 0xFFE8ECEC); sub = c(0xFF5E6A6D, 0xFFA3AFB1)
        chipBg = c(0xFFE2F1EF, 0xFF24393A); panelBg = c(0xFFF7F9F9, 0xFF14191B); card = c(0xFFFFFFFF, 0xFF1D2426)
        canvas = c(0xFFE4E7E7, 0xFF0C1011); line = c(0xFFDCE3E3, 0xFF2F3A3C)
    }
}

/** One drawing from the icon set as a drawable. */
class Ico(private val shape: VShape, private val color: Int, private val size: Int) : android.graphics.drawable.Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@Ico.color }
    override fun draw(c: Canvas) {
        val b = bounds; val s = minOf(b.width(), b.height()) / 24f
        val m = Matrix(); m.setScale(s, s); m.postTranslate(b.exactCenterX() - 12 * s, b.exactCenterY() - 12 * s)
        c.drawPath(shape.toPath(m).apply { fillType = android.graphics.Path.FillType.WINDING }, p)
    }
    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
    override fun setAlpha(a: Int) { p.alpha = a }
    override fun setColorFilter(f: android.graphics.ColorFilter?) { p.colorFilter = f }
    @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}

/** A background that answers a touch with a ripple. */
fun touchBg(color: Int, radius: Float) = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(if (Theme.dark) 0x33FFFFFF else 0x22000000), roundBg(color, radius), roundBg(Color.WHITE, radius))

/** A small picture of an element that does not exist yet; made in the background. */
class Thumb(ctx: Context, private val color: Int, private val make: () -> Element) : View(ctx) {
    companion object { private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "thumbs").apply { isDaemon = true } } }
    private var path: android.graphics.Path? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    init { worker.execute { val g = try { make().geo() } catch (t: Throwable) { null }; val q = (g?.ops?.firstOrNull() as? Op.Fill)?.path; if (q != null) post { path = q; invalidate() } } }
    override fun onDraw(c: Canvas) {
        val q = path ?: return
        val b = android.graphics.RectF(); q.computeBounds(b, true); if (b.isEmpty) return
        val s = minOf(width * 0.86f / b.width(), height * 0.86f / b.height())
        p.color = color; c.translate(width / 2f, height / 2f); c.scale(s, s); c.translate(-b.centerX(), -b.centerY()); c.drawPath(q, p)
    }
}

fun Context.dp(v: Float) = (v * resources.displayMetrics.density)
fun Context.dpi(v: Float) = Math.round(v * resources.displayMetrics.density)

fun roundBg(color: Int, radius: Float, stroke: Int = 0, strokeW: Int = 0) = GradientDrawable().apply {
    setColor(color); cornerRadius = radius
    if (strokeW > 0) setStroke(strokeW, stroke)
}

fun fmt(v: Float, dec: Int = 1): String {
    val s = String.format(Locale.US, "%.${dec}f", v)
    return if (s.contains('.')) s.trimEnd('0').trimEnd('.') else s
}

/** Small square that draws one icon from the icon library. */
class IconView(ctx: Context, val icon: IconLib.Icon) : View(ctx) {
    var tint = Theme.text
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val s = minOf(width, height) * 0.8f / 24f
        val m = Matrix(); m.setScale(s, s); m.postTranslate((width - 24 * s) / 2f, (height - 24 * s) / 2f)
        p.color = tint
        c.drawPath(icon.shape.toPath(m), p)
    }
}

fun tile(ctx: Context, icon: String, t: String, bg: Int, fg: Int, f: () -> Unit) = LinearLayout(ctx).apply {
    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = touchBg(bg, ctx.dp(14f)); contentDescription = t; setOnClickListener { f() }
    addView(android.widget.ImageView(ctx).apply { setImageDrawable(Ico(UiIcons.shape(icon), fg, ctx.dpi(24f))) }, LinearLayout.LayoutParams(ctx.dpi(24f), ctx.dpi(24f)))
    addView(TextView(ctx).apply { text = t; textSize = 11.5f; maxLines = 2; gravity = Gravity.CENTER; setTextColor(fg); setPadding(ctx.dpi(2f), ctx.dpi(4f), ctx.dpi(2f), 0) })
}

/** Builds the property panel rows. */
class Panel(val ctx: Context, val box: LinearLayout) {
    fun clear() = box.removeAllViews()

    private fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT) = LinearLayout.LayoutParams(w, h)

    fun header(t: String) {
        box.addView(TextView(ctx).apply {
            text = t; textSize = 16f; setTypeface(typeface, Typeface.BOLD); setTextColor(Theme.primaryDark)
            setPadding(0, ctx.dpi(12f), 0, ctx.dpi(4f))
        }, lp())
    }

    fun note(t: String, color: Int = Theme.sub): TextView {
        val tv = TextView(ctx).apply { text = t; textSize = 12.5f; setTextColor(color); setPadding(0, ctx.dpi(2f), 0, ctx.dpi(4f)) }
        box.addView(tv, lp())
        return tv
    }

    fun label(t: String) = TextView(ctx).apply { text = t; textSize = 14f; setTextColor(Theme.text) }

    init { box.layoutDirection = View.LAYOUT_DIRECTION_RTL }

    fun button(t: String, primary: Boolean = false, onClick: () -> Unit): Button = Button(ctx).apply {
        text = t; isAllCaps = false; textSize = 13.5f
        setTextColor(if (primary) Color.WHITE else Theme.primaryDark)
        background = touchBg(if (primary) Theme.primary else Theme.chipBg, ctx.dp(12f)); stateListAnimator = null
        minHeight = ctx.dpi(40f); minimumHeight = ctx.dpi(40f)
        setPadding(ctx.dpi(10f), 0, ctx.dpi(10f), 0)
        setOnClickListener { onClick() }
    }

    /** A row of equally wide buttons. */
    fun buttons(vararg items: Pair<String, () -> Unit>, perRow: Int = 3) {
        items.toList().chunked(perRow).forEach { chunk ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { (t, f) ->
                row.addView(button(t) { f() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(ctx.dpi(3f), ctx.dpi(3f), ctx.dpi(3f), ctx.dpi(3f)) })
            }
            repeat(perRow - chunk.size) { row.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f)) }
            box.addView(row, lp())
        }
    }

    fun primaryButton(t: String, onClick: () -> Unit) {
        box.addView(button(t, true, onClick), lp().apply { setMargins(ctx.dpi(3f), ctx.dpi(6f), ctx.dpi(3f), ctx.dpi(3f)) })
    }

    fun num(label: String, unit: String, get: () -> Float, set: (Float) -> Unit, step: Float, min: Float, max: Float, dec: Int = 1, onChange: () -> Unit) {
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(label(label), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f))
        val et = EditText(ctx).apply {
            setText(fmt(get(), dec)); inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            gravity = Gravity.CENTER; textSize = 15f; setSelectAllOnFocus(true); setTextColor(Theme.text)
            textDirection = View.TEXT_DIRECTION_LTR
        }
        var internal = false
        et.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (internal) return
                val v = s?.toString()?.replace(',', '.')?.toFloatOrNull() ?: return
                set(v.coerceIn(min, max)); onChange()
            }
        })
        fun bump(d: Float) {
            val v = (get() + d).coerceIn(min, max)
            set(v); internal = true; et.setText(fmt(v, dec)); internal = false; onChange()
        }
        val minus = button("−") { bump(-step) }
        val plus = button("+") { bump(step) }
        row.addView(minus, LinearLayout.LayoutParams(ctx.dpi(44f), ctx.dpi(40f)))
        row.addView(et, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(plus, LinearLayout.LayoutParams(ctx.dpi(44f), ctx.dpi(40f)))
        row.addView(TextView(ctx).apply { text = unit; textSize = 12f; setTextColor(Theme.sub); setPadding(ctx.dpi(4f), 0, ctx.dpi(4f), 0) }, LinearLayout.LayoutParams(ctx.dpi(34f), ViewGroup.LayoutParams.WRAP_CONTENT))
        box.addView(row, lp())
    }

    fun seek(label: String, min: Int, max: Int, get: () -> Int, set: (Int) -> Unit, onChange: () -> Unit, onRelease: () -> Unit = {}) {
        val tv = label("$label: ${get()}")
        box.addView(tv, lp())
        val sb = SeekBar(ctx).apply {
            this.max = max - min; progress = get() - min
            progressTintList = ColorStateList.valueOf(Theme.primary); thumbTintList = ColorStateList.valueOf(Theme.primary)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) { set(p + min); tv.text = "$label: ${p + min}"; onChange() } }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) { onRelease() }
            })
        }
        box.addView(sb, lp())
    }

    fun choice(label: String, options: List<String>, get: () -> Int, set: (Int) -> Unit, onChange: () -> Unit) {
        if (label.isNotEmpty()) box.addView(label(label), lp())
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val btns = ArrayList<Button>()
        fun paint() = btns.forEachIndexed { i, b ->
            val on = i == get()
            b.background = roundBg(if (on) Theme.primary else Theme.chipBg, ctx.dp(10f))
            b.setTextColor(if (on) Color.WHITE else Theme.primaryDark)
        }
        options.forEachIndexed { i, o ->
            val b = button(o) { set(i); paint(); onChange() }
            btns.add(b)
            row.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(ctx.dpi(2f), ctx.dpi(2f), ctx.dpi(2f), ctx.dpi(2f)) })
        }
        paint()
        box.addView(row, lp())
    }

    fun spinner(label: String, options: List<String>, get: () -> Int, set: (Int) -> Unit, onChange: () -> Unit) {
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(label(label), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sp = Spinner(ctx)
        sp.adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item, options)
        sp.setSelection(get().coerceIn(0, options.size - 1))
        sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { if (pos != get()) { set(pos); onChange() } }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        row.addView(sp, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.6f))
        box.addView(row, lp())
    }

    fun check(label: String, get: () -> Boolean, set: (Boolean) -> Unit, onChange: () -> Unit) {
        box.addView(CheckBox(ctx).apply {
            text = label; isChecked = get(); textSize = 14f; setTextColor(Theme.text)
            buttonTintList = ColorStateList.valueOf(Theme.primary)
            setOnCheckedChangeListener { _, c -> set(c); onChange() }
        }, lp())
    }

    fun edit(label: String, get: () -> String, set: (String) -> Unit, multiline: Boolean, ltr: Boolean = false, onChange: () -> Unit): EditText {
        if (label.isNotEmpty()) box.addView(label(label), lp())
        val et = EditText(ctx).apply {
            setText(get()); textSize = 16f; setTextColor(Theme.text)
            inputType = if (multiline) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            if (multiline) { minLines = 2; maxLines = 6; isSingleLine = false }
            if (ltr) textDirection = View.TEXT_DIRECTION_LTR
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { set(s?.toString() ?: ""); onChange() }
            })
        }
        box.addView(et, lp())
        return et
    }

    fun colors(label: String, get: () -> Int, set: (Int) -> Unit, onChange: () -> Unit, palette: List<Pair<String, Int>> = Palette.ink) {
        box.addView(label(label), lp())
        val hs = HorizontalScrollView(ctx)
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val views = ArrayList<Pair<View, Int>>()
        lateinit var customSw: View
        fun paint() {
            val cur = get()
            views.forEach { (v, c) -> v.background = roundBg(c, ctx.dp(18f), if (c == cur) Theme.accent else 0xFF9E9E9E.toInt(), ctx.dpi(if (c == cur) 4f else 1f)) }
            val custom = palette.none { it.second == cur }
            customSw.background = if (custom) roundBg(cur, ctx.dp(18f), Theme.accent, ctx.dpi(4f)) else roundBg(Color.WHITE, ctx.dp(18f), 0xFF9E9E9E.toInt(), ctx.dpi(1f))
        }
        fun cell(name: String, sw: View, extra: View? = null) {
            val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            val fr = android.widget.FrameLayout(ctx)
            fr.addView(sw, android.widget.FrameLayout.LayoutParams(ctx.dpi(36f), ctx.dpi(36f)))
            if (extra != null) fr.addView(extra, android.widget.FrameLayout.LayoutParams(ctx.dpi(36f), ctx.dpi(36f)))
            col.addView(fr, LinearLayout.LayoutParams(ctx.dpi(36f), ctx.dpi(36f)))
            col.addView(TextView(ctx).apply { text = name; textSize = 10.5f; gravity = Gravity.CENTER; setTextColor(Theme.text) }, LinearLayout.LayoutParams(ctx.dpi(52f), ViewGroup.LayoutParams.WRAP_CONTENT))
            row.addView(col)
        }
        // first: any colour, through a picker
        customSw = View(ctx)
        val plus = TextView(ctx).apply { text = "🎨"; textSize = 16f; gravity = Gravity.CENTER; isClickable = false }
        customSw.setOnClickListener { pickColor(ctx, get()) { c -> set(c); paint(); onChange() } }
        cell("لون آخر", customSw, plus)
        palette.forEach { (name, c) ->
            val sw = View(ctx)
            sw.setOnClickListener { set(c); paint(); onChange() }
            views.add(sw to c)
            cell(name, sw)
        }
        paint()
        hs.addView(row)
        box.addView(hs, lp())
    }

    fun view(v: View) = box.addView(v, lp())

    /** Pictures to choose from, [perRow] in a row. */
    fun gallery(items: List<Pair<String, () -> Element>>, perRow: Int, cell: Float, current: () -> Int = { -1 }, onPick: (Int) -> Unit) {
        items.indices.chunked(perRow).forEach { chunk ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in chunk) {
                val on = i == current()
                val c = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; background = touchBg(if (on) Theme.primary else Theme.chipBg, ctx.dp(14f)); setPadding(ctx.dpi(4f), ctx.dpi(6f), ctx.dpi(4f), ctx.dpi(6f)); setOnClickListener { onPick(i) } }
                c.addView(Thumb(ctx, if (on) Color.WHITE else Theme.text, items[i].second), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dpi(cell)))
                c.addView(TextView(ctx).apply { text = items[i].first; textSize = 11.5f; maxLines = 1; gravity = Gravity.CENTER; setTextColor(if (on) Color.WHITE else Theme.text) })
                row.addView(c, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(ctx.dpi(3f), ctx.dpi(3f), ctx.dpi(3f), ctx.dpi(3f)) })
            }
            repeat(perRow - chunk.size) { row.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f)) }
            box.addView(row, lp())
        }
    }

    /** Tiles with an icon above a word. */
    fun tiles(items: List<Triple<String, String, () -> Unit>>, perRow: Int) {
        items.chunked(perRow).forEach { chunk ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            for ((icon, t, f) in chunk) row.addView(tile(ctx, icon, t, Theme.chipBg, Theme.text, f), LinearLayout.LayoutParams(0, ctx.dpi(76f), 1f).apply { setMargins(ctx.dpi(3f), ctx.dpi(3f), ctx.dpi(3f), ctx.dpi(3f)) })
            repeat(perRow - chunk.size) { row.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f)) }
            box.addView(row, lp())
        }
    }
}

/** A colour picker for any colour: hue, strength and lightness sliders, or a code like #7B4A2A. */
fun pickColor(ctx: Context, initial: Int, onPick: (Int) -> Unit) {
    val hsv = FloatArray(3); Color.colorToHSV(initial, hsv)
    val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(ctx.dpi(18f), ctx.dpi(8f), ctx.dpi(18f), 0); layoutDirection = View.LAYOUT_DIRECTION_RTL }
    val preview = View(ctx)
    box.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dpi(64f)))
    val hex = EditText(ctx).apply { setTextColor(Theme.text); textSize = 16f; gravity = Gravity.CENTER; layoutDirection = View.LAYOUT_DIRECTION_LTR; textDirection = View.TEXT_DIRECTION_LTR }
    var updating = false
    val bars = ArrayList<SeekBar>()
    fun color() = Color.HSVToColor(hsv)
    fun refresh(fromHex: Boolean) {
        updating = true
        preview.background = roundBg(color(), ctx.dp(12f), 0xFF9E9E9E.toInt(), ctx.dpi(1f))
        if (!fromHex) hex.setText(String.format(Locale.US, "#%06X", color() and 0xFFFFFF))
        bars[0].progress = hsv[0].toInt(); bars[1].progress = (hsv[1] * 100).toInt(); bars[2].progress = (hsv[2] * 100).toInt()
        updating = false
    }
    for ((i, name) in listOf("اللون", "قوة اللون", "الفتاحة").withIndex()) {
        box.addView(TextView(ctx).apply { text = name; textSize = 14f; setTextColor(Theme.text); setPadding(0, ctx.dpi(8f), 0, 0) })
        val sb = SeekBar(ctx).apply { max = if (i == 0) 360 else 100 }
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar?, p: Int, fromUser: Boolean) {
                if (updating || !fromUser) return
                if (i == 0) hsv[0] = p.toFloat() else hsv[i] = p / 100f
                refresh(false)
            }
            override fun onStartTrackingTouch(b: SeekBar?) {}
            override fun onStopTrackingTouch(b: SeekBar?) {}
        })
        bars.add(sb); box.addView(sb)
    }
    box.addView(TextView(ctx).apply { text = "أو اكتب رمز اللون:"; textSize = 14f; setTextColor(Theme.text); setPadding(0, ctx.dpi(8f), 0, 0) })
    box.addView(hex)
    hex.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(e: Editable?) {
            if (updating) return
            val t = e.toString().trim().removePrefix("#")
            if (t.length == 6) t.toIntOrNull(16)?.let { v -> Color.colorToHSV(0xFF000000.toInt() or v, hsv); refresh(true) }
        }
    })
    refresh(false)
    android.app.AlertDialog.Builder(ctx).setTitle("اختر أي لون").setView(android.widget.ScrollView(ctx).apply { addView(box) })
        .setPositiveButton("اختيار") { _, _ -> onPick(color()) }
        .setNegativeButton("إلغاء", null).show()
}

object Palette {
    private fun c(v: Long) = v.toInt()
    /** Print (ink) colours. */
    val ink = listOf(
        "أسود" to Color.BLACK, "أبيض" to Color.WHITE, "كريمي" to c(0xFFF3E5C0), "بيج" to c(0xFFD8C3A0),
        "ذهبي" to c(0xFFC9A227), "فضي" to c(0xFFA8A9AD), "رمادي" to c(0xFF616161), "جوزي" to c(0xFF6B3E26),
        "قهوائي" to c(0xFF5C4033), "بني" to c(0xFF4E342E), "أحمر" to c(0xFFD32F2F), "عنابي" to c(0xFF7B1E3A),
        "نبيتي" to c(0xFF5E1A2E), "وردي" to c(0xFFE91E63), "فوشي" to c(0xFFC2185B), "بنفسجي" to c(0xFF6A1B9A),
        "برتقالي" to c(0xFFEF6C00), "أصفر" to c(0xFFFBC02D), "ليموني" to c(0xFFCDDC39), "زيتوني" to c(0xFF6B7A2E),
        "أخضر" to c(0xFF2E7D32), "أخضر فاتح" to c(0xFF7CB342), "فيروزي" to c(0xFF00897B), "سمائي" to c(0xFF4FC3F7),
        "أزرق" to c(0xFF1565C0), "كحلي" to c(0xFF0D1B4C)
    )
    /** Bag (film) colours. */
    val bags = listOf(
        "أبيض" to Color.WHITE, "شفاف" to c(0xFFF2F2F2), "كريمي" to c(0xFFFFF3D6), "بيج" to c(0xFFE8D5B5),
        "كرافت" to c(0xFFC8A27A), "بني فاتح" to c(0xFFD9BC94), "جوزي" to c(0xFF7B4A2A), "قهوائي" to c(0xFF6F4E37),
        "بني" to c(0xFF5D4037), "أسود" to c(0xFF1C1C1C), "رمادي" to c(0xFF9E9E9E), "فضي" to c(0xFFC0C0C0),
        "ذهبي" to c(0xFFD4AF37), "أصفر" to c(0xFFFFEB3B), "ليموني" to c(0xFFE6EE9C), "برتقالي" to c(0xFFFB8C00),
        "أحمر" to c(0xFFC62828), "عنابي" to c(0xFF7B1E3A), "نبيتي" to c(0xFF6D1F3A), "وردي" to c(0xFFF8BBD0),
        "فوشي" to c(0xFFD81B60), "بنفسجي" to c(0xFF7E57C2), "سمائي" to c(0xFF81D4FA), "أزرق" to c(0xFF1565C0),
        "كحلي" to c(0xFF1A237E), "فيروزي" to c(0xFF26A69A), "أخضر" to c(0xFF2E7D32), "أخضر فاتح" to c(0xFF9CCC65),
        "زيتوني" to c(0xFF6B7A2E)
    )
}
