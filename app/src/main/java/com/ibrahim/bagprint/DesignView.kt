package com.ibrahim.bagprint

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot

/** Shows the design page and lets the user select, drag and pinch-resize elements. */
class DesignView(ctx: Context) : View(ctx) {
    var design: Design = Design()
    var selected: Element? = null
    var onSelect: (Element?) -> Unit = {}
    var onEditStart: () -> Unit = {}
    var onEditEnd: () -> Unit = {}
    var onTapPlaceholder: (LogoEl) -> Unit = {}
    var showMargins = true
    /** Two pages: shows the whole printed sheet (e.g. 20 × 25) with the design turned on it, as in the print file. */
    var showSheet = true
    private val onSheet get() = showSheet && design.pages.size > 1

    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f
    private val view = Matrix()
    private val inv = Matrix()
    /** A line the dragged element is caught on: upright at [at] or level at [at], from [a] to [b]. */
    private class Guide(val at: Float, val a: Float, val b: Float)
    private var guideX: Guide? = null
    private var guideY: Guide? = null
    /** Lets elements catch on the page's and each other's lines. */
    var smart = true
    /** A tap without dragging, on an element or on the empty page. */
    var onTap: (Element?) -> Unit = {}

    private val bgPaint = Paint().apply { color = Theme.canvas }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 }
    private val page = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sel = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFF1E88E5.toInt() }
    private val guide = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFE91E63.toInt() }
    private val margin = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x5500897B }

    private fun dp(v: Float) = v * resources.displayMetrics.density

    fun resetView() { zoom = 1f; panX = 0f; panY = 0f; invalidate() }

    private fun computeView() {
        val pad = dp(18f)
        val (vw, vh) = if (onSheet) Renderer.trimMm(design) else Pair(design.widthMm, design.heightMm)
        val s = minOf((width - 2 * pad) / vw, (height - 2 * pad) / vh).coerceAtLeast(0.01f) * zoom
        viewScale = s
        val ox = (width - vw * s) / 2f + panX
        val oy = (height - vh * s) / 2f + panY
        if (onSheet) view.set(Renderer.sheetMatrix(design)) else view.reset()
        view.postScale(s, s)
        view.postTranslate(ox, oy)
        view.invert(inv)
    }

    private var viewScale = 1f
    private fun scale() = viewScale

    override fun onDraw(c: Canvas) {
        computeView()
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        val W = design.widthMm; val H = design.heightMm
        val s = scale()
        // the paper: the whole sheet, or the page itself
        val (tw, th) = if (onSheet) Renderer.trimMm(design) else Pair(W, H)
        val left = (width - tw * s) / 2f + panX; val top = (height - th * s) / 2f + panY
        c.drawRect(left + dp(1.2f), top + dp(1.8f), left + tw * s + dp(2.5f), top + th * s + dp(3.5f), shadow)
        page.color = design.bagColor
        c.drawRect(left, top, left + tw * s, top + th * s, page)
        c.save()
        c.concat(view)
        if (showMargins && design.marginMm > 0) {
            margin.strokeWidth = dp(1f) / s
            margin.pathEffect = DashPathEffect(floatArrayOf(dp(5f) / s, dp(4f) / s), 0f)
            c.drawRect(design.marginMm, design.marginMm, W - design.marginMm, H - design.marginMm, margin)
        }
        c.save()
        c.clipRect(-W, -H, W * 2, H * 2)
        Renderer.drawPage(c, design.elements, false)
        c.restore()
        selected?.let { e ->
            sel.strokeWidth = dp(1.6f) / s
            sel.pathEffect = DashPathEffect(floatArrayOf(dp(6f) / s, dp(4f) / s), 0f)
            c.save(); c.concat(e.matrix())
            val b = RectF(e.geo().bounds); val pad = dp(4f) / s
            b.inset(-pad, -pad)
            c.drawRect(b, sel)
            c.restore()
        }
        guide.strokeWidth = dp(1.2f) / s
        guideX?.let { c.drawLine(it.at, it.a, it.at, it.b, guide) }
        guideY?.let { c.drawLine(it.a, it.at, it.b, it.at, guide) }
        c.restore()
    }

    // ---------------- touch ----------------
    private var dragging: Element? = null
    private var lastX = 0f
    private var lastY = 0f
    private var startCx = 0f
    private var startCy = 0f
    private var accDx = 0f
    private var accDy = 0f
    private var panning = false
    private var scaling = false
    private var editing = false

    private fun pageCoords(x: Float, y: Float): FloatArray { val p = floatArrayOf(x, y); inv.mapPoints(p); return p }

    private fun hit(x: Float, y: Float): Element? {
        val p = pageCoords(x, y)
        val tol = dp(10f) / scale()
        for (e in design.elements.asReversed()) {
            if (e.hidden || e is PatternEl) continue
            val m = Matrix(); e.matrix().invert(m)
            val q = floatArrayOf(p[0], p[1]); m.mapPoints(q)
            val b = RectF(e.geo().bounds); b.inset(-tol, -tol)
            if (!b.contains(q[0], q[1])) continue
            // a frame around the page is taken by its edge, so the middle stays free
            if (e.isBackdrop(design.widthMm)) { val k = maxOf(minOf(b.width(), b.height()) * 0.1f, tol * 1.5f); b.inset(k, k); if (b.contains(q[0], q[1])) continue }
            return e
        }
        return null
    }

    private val scaleDetector = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean { scaling = true; if (selected != null) beginEdit(); return true }
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val f = d.scaleFactor
            val e = selected
            if (e != null) { e.scaleBy(f); e.invalidate() } else { zoom = (zoom * f).coerceIn(0.5f, 8f) }
            invalidate()
            return true
        }
    })

    private val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean { resetView(); return true }
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            val h = hit(e.x, e.y)
            if (h is LogoEl && h.image.isEmpty() && h == selected) onTapPlaceholder(h)
            return false
        }
    })

    private var moved = false
    private var downSel: Element? = null

    /**
     * Where [e] should sit when dragged to [nx], [ny]: its edges and centre are drawn to the page centre, the margins,
     * and the edges and centres of the other elements. Sets the lines to show and ticks when a new one is caught.
     */
    private fun caught(e: Element, nx: Float, ny: Float, snap: Float): FloatArray {
        val b = RectF(e.pageBounds()); b.offset(nx - e.cx, ny - e.cy)
        val W = design.widthMm; val H = design.heightMm; val m = design.marginMm
        val others = design.elements.filter { it !== e && !it.hidden && !it.isBackdrop(W) }.map { it.pageBounds() }
        val big = e.isBackdrop(W)
        // position, extent of the line it belongs to, and how much it is preferred
        fun best(own: FloatArray, page: List<Float>, around: List<FloatArray>): Pair<Float, Guide>? {
            var bd = snap; var res: Pair<Float, FloatArray>? = null
            fun tryAt(v: Float, i: Int, line: FloatArray, like: Float) { val d = abs(v - own[i]) * like; if (d < bd) { bd = d; res = Pair(v - own[i], floatArrayOf(v, line[0], line[1])) } }
            val whole = floatArrayOf(-1e6f, 1e6f)
            tryAt(page[0], 1, whole, 0.7f); tryAt(page[1], 0, whole, 1f); tryAt(page[2], 2, whole, 1f)
            if (!big) for (o in around) { tryAt(o[1], 1, floatArrayOf(o[3], o[4]), 0.9f); for (i in intArrayOf(0, 2)) for (k in intArrayOf(0, 2)) tryAt(o[k], i, floatArrayOf(o[3], o[4]), 1f) }
            return res?.let { (d, g) -> Pair(d, Guide(g[0], g[1], g[2])) }
        }
        val gx = best(floatArrayOf(b.left, b.centerX(), b.right), listOf(W / 2, m, W - m), others.map { floatArrayOf(it.left, it.centerX(), it.right, it.top, it.bottom) })
        val gy = best(floatArrayOf(b.top, b.centerY(), b.bottom), listOf(H / 2, m, H - m), others.map { floatArrayOf(it.top, it.centerY(), it.bottom, it.left, it.right) })
        // draw from the far end of one to the far end of the other
        val x = gx?.let { (_, g) -> if (g.a < -1e5f) Guide(g.at, -H * 0.04f, H * 1.04f) else Guide(g.at, minOf(g.a, b.top), maxOf(g.b, b.bottom)) }
        val y = gy?.let { (_, g) -> if (g.a < -1e5f) Guide(g.at, -W * 0.04f, W * 1.04f) else Guide(g.at, minOf(g.a, b.left), maxOf(g.b, b.right)) }
        if ((x != null && x.at != guideX?.at) || (y != null && y.at != guideY?.at)) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        guideX = x; guideY = y
        return floatArrayOf(nx + (gx?.first ?: 0f), ny + (gy?.first ?: 0f))
    }

    private fun beginEdit() { if (!editing) { editing = true; onEditStart() } }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(ev)
        gestures.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                computeView()
                lastX = ev.x; lastY = ev.y
                val h = hit(ev.x, ev.y)
                if (h != selected) { selected = h; onSelect(h) }
                dragging = h
                panning = h == null
                scaling = false
                accDx = 0f; accDy = 0f; moved = false; downSel = h
                h?.let { startCx = it.cx; startCy = it.cy }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (ev.pointerCount > 1 || scaling || hypot(ev.x - lastX, ev.y - lastY) > dp(3f) || abs(accDx) + abs(accDy) > dp(4f) / scale()) moved = true
                if (ev.pointerCount > 1 || scaling) { lastX = ev.x; lastY = ev.y; return true }
                val dx = ev.x - lastX; val dy = ev.y - lastY
                lastX = ev.x; lastY = ev.y
                val e = dragging
                if (e != null) {
                    val s = scale()
                    val v = floatArrayOf(dx, dy); inv.mapVectors(v)   // the sheet may be turned
                    accDx += v[0]; accDy += v[1]
                    if (abs(accDx) + abs(accDy) > 0.3f) beginEdit()
                    var nx = startCx + accDx; var ny = startCy + accDy
                    if (smart) { val c = caught(e, nx, ny, dp(7f) / s); nx = c[0]; ny = c[1] }
                    e.cx = nx; e.cy = ny
                    invalidate()
                } else if (panning && zoom > 1f) {
                    panX += dx; panY += dy; invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = null; panning = false
                guideX = null; guideY = null
                if (editing) { editing = false; onEditEnd() }
                if (!moved && ev.actionMasked == MotionEvent.ACTION_UP) onTap(downSel)
                invalidate()
            }
        }
        return true
    }

    @Suppress("unused") private val unused = Color.BLACK
}
