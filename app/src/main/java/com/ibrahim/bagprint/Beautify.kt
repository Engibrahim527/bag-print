package com.ibrahim.bagprint

import android.graphics.RectF
import kotlin.math.abs

/** «جمّله»: gives every element a fitting size, equal breathing room and a common centre line. Order and content stay as they are. */
object Beautify {
    /** Things that move and grow together, such as a filled band and the name cut out of it. */
    private class Unit(val els: MutableList<Element>) {
        fun box() = RectF(els[0].pageBounds()).also { b -> els.drop(1).forEach { b.union(it.pageBounds()) } }
        fun scale(f: Float) { val b = box(); for (e in els) { e.scaleBy(f); e.cx = b.centerX() + (e.cx - b.centerX()) * f; e.cy = b.centerY() + (e.cy - b.centerY()) * f; e.invalidate() } }
        fun moveTo(x: Float, y: Float) { val b = box(); for (e in els) { e.cx += x - b.centerX(); e.cy += y - b.centerY(); e.invalidate() } }
        val main get() = els.firstOrNull { !(it is FrameEl) } ?: els[0]
    }

    fun run(d: Design) { val cur = d.page; for (i in d.pages.indices) { d.page = i; page(d) }; d.page = cur; Layout.fitBackdrops(d) }

    private fun lines(e: Element) = (e as? TextEl)?.text?.split('\n')?.count { it.isNotBlank() }?.coerceAtLeast(1) ?: 1

    /** Target width and largest height, as parts of the free area. */
    private fun target(u: Unit, alone: Boolean): Pair<Float, Float> {
        val e = u.main
        if (u.els.any { it is FrameEl && it.filled }) return Pair(1f, 0.34f)
        return when (e) {
            is BadgeEl -> Pair(0.8f, 0.55f)
            is LogoEl -> Pair(0.62f, 0.36f)
            is OrnEl -> if (e.wMm > e.hMm * 3) Pair(0.72f, 0.12f) else Pair(0.5f, 0.32f)
            is ArtEl -> Pair(0.42f, 0.24f)
            is QrEl -> Pair(0.3f, 0.2f)
            is TextEl -> when (e.name) {
                "اسم البراند" -> Pair(0.94f, 0.3f)
                "الاسم بالإنجليزي" -> Pair(0.6f, 0.09f)
                "الوصف" -> Pair(0.76f, 0.085f * lines(e))
                "أرقام الهاتف", "رقم الهاتف" -> Pair(0.7f, 0.075f * lines(e))
                "العنوان" -> Pair(0.84f, 0.062f * lines(e))
                "الحسابات" -> Pair(0.6f, 0.06f * lines(e))
                else -> Pair(0.7f, 0.08f * lines(e))
            }
            else -> Pair(0.7f, 0.2f)
        }.let { (w, h) -> Pair(w, if (alone) 0.8f else h) }
    }

    /** Space wanted between two neighbours, against the normal gap. */
    private fun gap(a: Element, b: Element): Float {
        fun kind(e: Element) = when { e is BadgeEl || e is LogoEl || (e is TextEl && (e.name == "اسم البراند" || e.name == "الاسم بالإنجليزي" || e.name == "الوصف")) -> 1; e is TextEl -> 2; else -> 0 }
        return if (kind(a) != 0 && kind(a) == kind(b)) 0.8f else 1.2f
    }

    private fun page(d: Design) {
        // an empty logo box prints nothing and would leave a hole
        if (d.elements.any { it !is LogoEl && !it.isBackdrop(d.widthMm) }) d.elements.removeAll { it is LogoEl && it.image.isEmpty() }
        val els = d.elements.filter { !it.hidden && !it.isBackdrop(d.widthMm) }; if (els.isEmpty()) return
        val area = Layout.freeArea(d); val W = area.width(); val H = area.height(); if (W < 5f || H < 5f) return
        // what belongs together
        val units = els.map { Unit(mutableListOf(it)) }.toMutableList()
        fun joined(a: Element, b: Element): Boolean {
            val x = a.pageBounds(); val y = b.pageBounds()
            if (!RectF.intersects(x, y)) return false
            fun holds(f: Element, o: RectF) = f is FrameEl && f.pageBounds().contains(o.centerX(), o.centerY())
            return holds(a, y) || holds(b, x) || a.knockout || b.knockout
        }
        var merged = true
        while (merged) {
            merged = false
            outer@ for (i in units.indices) for (j in i + 1 until units.size) if (units[i].els.any { a -> units[j].els.any { joined(a, it) } }) { units[i].els.addAll(units[j].els); units.removeAt(j); merged = true; break@outer }
        }
        // rows: things standing side by side stay side by side
        val rows = ArrayList<MutableList<Unit>>()
        for (u in units.sortedBy { it.box().centerY() }) {
            val b = u.box()
            val row = rows.lastOrNull()?.takeIf { r -> r.all { o -> val q = o.box(); minOf(q.bottom, b.bottom) - maxOf(q.top, b.top) > 0.5f * minOf(q.height(), b.height()) && (q.right <= b.left + 1f || b.right <= q.left + 1f) } }
            if (row != null) row.add(u) else rows.add(mutableListOf(u))
        }
        for (r in rows) for (u in r) {
            val e = u.main
            if (e is LineEl) { if (abs(e.rot % 180f) < 1f) { e.lengthMm = W * 0.72f; e.thickMm = e.thickMm.coerceIn(W * 0.003f, W * 0.012f); e.invalidate() }; continue }
            val (tw, th) = target(u, rows.size == 1 && r.size == 1)
            val b = u.box(); if (b.width() <= 0.01f || b.height() <= 0.01f) continue
            val share = if (r.size > 1 && e !is QrEl && e !is ArtEl) 0.92f / r.size else 1f
            u.scale(minOf(W * tw * share / b.width(), H * th / b.height()))
        }
        val side = W * 0.05f
        fun rowBox(r: List<Unit>): Pair<Float, Float> { val bs = r.map { it.box() }; return Pair(bs.map { it.width() }.sum() + side * (r.size - 1), bs.maxOf { it.height() }) }
        for (r in rows) { val (w, _) = rowBox(r); if (w > W) r.forEach { it.scale(W / w * 0.99f) } }
        // spread over the height
        val g = H * 0.036f
        val rel = (0 until rows.size - 1).map { gap(rows[it].last().main, rows[it + 1].first().main) }
        fun ink() = rows.map { rowBox(it).second }.sum()
        val want = g * rel.sum()
        var ih = ink()
        fun grow(f0: Float) { for (r in rows) { if (r[0].main is LineEl) continue; val (w, _) = rowBox(r); val f = if (f0 > 1f) minOf(f0, W * (if (r.size > 1) 0.9f else target(r[0], false).first) / w).coerceAtLeast(1f) else f0; r.forEach { it.scale(f) } } }
        if (ih + want > H) grow(((H - want) / ih).coerceAtLeast(0.2f)) else repeat(5) { val now = ink(); if (now > 0f) grow(((H * 0.88f - want) / now).coerceIn(1f, 2f)) }   // rows at full width stop, the others go on
        ih = ink()
        val k = if (rel.isEmpty()) 0f else ((H - ih) / rel.sum()).coerceIn(0f, g * 2.6f)
        var y = area.centerY() - (ih + k * rel.sum()) / 2f
        rows.forEachIndexed { i, r ->
            val (w, h) = rowBox(r)
            var x = area.centerX() - w / 2f
            for (u in r.sortedBy { it.box().centerX() }) { val b = u.box(); u.moveTo(x + b.width() / 2f, y + h / 2f); x += b.width() + side }
            y += h + (rel.getOrNull(i) ?: 0f) * k
        }
    }
}
