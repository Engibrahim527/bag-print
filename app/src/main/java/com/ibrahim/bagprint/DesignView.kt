package com.ibrahim.bagprint

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.abs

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
    private var guideX = false
    private var guideY = false

    private val bgPaint = Paint().apply { color = 0xFFE3E1DC.toInt() }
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
        if (guideX) c.drawLine(W / 2, -H * 0.05f, W / 2, H * 1.05f, guide)
        if (guideY) c.drawLine(-W * 0.05f, H / 2, W * 1.05f, H / 2, guide)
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
            if (e.hidden) continue
            val m = Matrix(); e.matrix().invert(m)
            val q = floatArrayOf(p[0], p[1]); m.mapPoints(q)
            val b = RectF(e.geo().bounds); b.inset(-tol, -tol)
            if (b.contains(q[0], q[1])) return e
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
                accDx = 0f; accDy = 0f
                h?.let { startCx = it.cx; startCy = it.cy }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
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
                    // snap the element's visual centre to the page centre
                    val b = e.pageBounds()
                    val offX = b.centerX() - e.cx; val offY = b.centerY() - e.cy
                    val snap = dp(8f) / s
                    guideX = abs(nx + offX - design.widthMm / 2) < snap
                    guideY = abs(ny + offY - design.heightMm / 2) < snap
                    if (guideX) nx = design.widthMm / 2 - offX
                    if (guideY) ny = design.heightMm / 2 - offY
                    e.cx = nx; e.cy = ny
                    invalidate()
                } else if (panning && zoom > 1f) {
                    panX += dx; panY += dy; invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = null; panning = false
                guideX = false; guideY = false
                if (editing) { editing = false; onEditEnd() }
                invalidate()
            }
        }
        return true
    }

    @Suppress("unused") private val unused = Color.BLACK
}
