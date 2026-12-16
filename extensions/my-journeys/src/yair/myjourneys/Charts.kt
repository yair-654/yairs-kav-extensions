package yair.myjourneys

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.max

/** A view drawn by My Journeys that grows in once. x() and mirror() turn it around in Hebrew, time included. */
internal abstract class Chart(protected val look: Look, private val high: Float) : View(look.c) {
    protected val p = Paint(Paint.ANTI_ALIAS_FLAG)
    protected var grown = 0f
    private val grow = ValueAnimator.ofFloat(0f, 1f).apply { duration = 650; addUpdateListener { grown = RouteDrawing.ease(it.animatedValue as Float); invalidate() } }
    protected val d = resources.displayMetrics.density
    protected fun x(v: Float) = if (look.rtl) width - v else v
    protected fun box(l: Float, t: Float, r: Float, b: Float) = if (look.rtl) RectF(width - r, t, width - l, b) else RectF(l, t, r, b)

    fun still() { grow.cancel(); grown = 1f }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (high * d).toInt())
    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (grown == 0f) grow.start() }
    override fun onDetachedFromWindow() { grow.cancel(); grown = 1f; super.onDetachedFromWindow() }

    protected fun text(c: Canvas, s: String, x: Float, y: Float, sp: Float, color: Int, weight: Int = 400, align: Paint.Align = Paint.Align.CENTER) {
        p.style = Paint.Style.FILL; p.color = color; p.textSize = sp * resources.displayMetrics.scaledDensity; p.typeface = Type.of(weight); p.textAlign = align
        c.drawText(s, x, y, p)
    }
}

/** A bar for each day, or month, or year. A tap or a slide says what one is. */
internal class Bars(look: Look, private val bars: List<Bar>, private val told: (Int?) -> Unit) : Chart(look, 132f) {
    class Bar(val value: Long, val label: String, val now: Boolean, val say: String)

    private var chosen = -1
    private val most = max(1L, bars.maxOfOrNull { it.value } ?: 1)

    init { contentDescription = bars.filter { it.value > 0 }.joinToString(". ") { it.say }; isFocusable = true }

    override fun onDraw(c: Canvas) {
        val base = height - 20 * d
        val top = 6 * d
        val slot = width.toFloat() / bars.size
        // A bar is never wider than 24 dp, with at least 2 dp between bars.
        val w = minOf(24 * d, slot - max(2 * d, slot * .28f))
        p.style = Paint.Style.FILL
        p.color = look.separator
        c.drawRect(0f, base, width.toFloat(), base + max(1f, d * .5f), p)
        bars.forEachIndexed { i, b ->
            val mid = slot * (i + .5f)
            if (b.value > 0) {
                val h = max(3 * d, (base - top) * b.value / most * grown)
                val r = box(mid - w / 2, base - h, mid + w / 2, base)
                val k = minOf(4 * d, w / 2)
                p.style = Paint.Style.FILL
                p.color = if (chosen == -1 || chosen == i) look.ink else look.ink.alpha(.32f)
                c.drawPath(Path().apply { addRoundRect(r, floatArrayOf(k, k, k, k, 0f, 0f, 0f, 0f), Path.Direction.CW) }, p)
            }
            if (b.label.isNotEmpty()) text(c, b.label, x(mid), height - 4 * d, 11f, if (b.now || chosen == i) look.text else look.third, if (b.now || chosen == i) 700 else 400)
        }
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        fun pick() { val i = (x(e.x) / width * bars.size).toInt().coerceIn(0, bars.lastIndex); set(if (bars[i].value > 0) i else -1) }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { before = chosen; pick() }
            // A slide along the bars reads them; a slide up or down is still the page's.
            MotionEvent.ACTION_MOVE -> if (kotlin.math.abs(e.x - downX) > 12 * d) { parent.requestDisallowInterceptTouchEvent(true); pick() }
            MotionEvent.ACTION_UP -> if (before == chosen && before != -1 && kotlin.math.abs(e.x - downX) < 12 * d) set(-1)
            MotionEvent.ACTION_CANCEL -> set(before)
        }
        if (e.actionMasked == MotionEvent.ACTION_DOWN) downX = e.x
        return true
    }
    private var downX = 0f
    private var before = -1

    private fun set(i: Int) { if (i == chosen) return; chosen = i; invalidate(); told(i.takeIf { it >= 0 }) }
}

/** One thick line split between the kinds of ride, each with its own color and a gap between. */
internal class Split(look: Look, private val parts: List<Pair<Mode, Long>>) : Chart(look, 14f) {
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onDraw(c: Canvas) {
        val sum = parts.sumOf { it.second }.toFloat()
        if (sum <= 0) return
        val gap = 2 * d
        val room = (width - gap * (parts.size - 1)) * grown
        var at = 0f
        val clip = Path().apply { addRoundRect(box(0f, 0f, width * grown, height.toFloat()), height / 2f, height / 2f, Path.Direction.CW) }
        c.save(); c.clipPath(clip)
        for ((m, v) in parts) {
            val w = room * v / sum
            p.color = look.mode(m); c.drawRect(box(at, 0f, at + w, height.toFloat()), p)
            at += w + gap
        }
        c.restore()
    }
}

/** When the rider travels: the days of the week by parts of the day, fuller the more trips. */
internal class Rhythm(look: Look, private val grid: Array<IntArray>) : Chart(look, 7 * 24f + 22f) {
    private val most = max(1, cells().maxOf { it.max() })
    private fun cells() = grid.map { h -> IntArray(12) { h[(it * 2 + 4) % 24] + h[(it * 2 + 5) % 24] } }

    override fun onInitializeAccessibilityNodeInfo(i: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(i)
        i.contentDescription = grid.withIndex().filter { it.value.sum() > 0 }.joinToString(". ") { (day, h) -> look.t.weekday(day) + ": " + look.t.trips(h.sum()) }
    }

    override fun onDraw(c: Canvas) {
        val left = 40 * d
        val cw = (width - left) / 12
        val ch = 24 * d
        cells().forEachIndexed { day, row ->
            text(c, look.t.weekdayShort(day), x(0f), day * ch + ch / 2 + 4 * d, 12f, look.second, 600, if (look.rtl) Paint.Align.RIGHT else Paint.Align.LEFT)
            row.forEachIndexed { i, n ->
                val r = box(left + i * cw + d, day * ch + d, left + (i + 1) * cw - d, (day + 1) * ch - d)
                p.style = Paint.Style.FILL
                p.color = if (n == 0) look.fill else Look.mix(look.surface, look.ink, (.28f + .72f * n / most) * grown)
                c.drawRoundRect(r, 4 * d, 4 * d, p)
            }
        }
        // The day here begins at 4 in the morning, so a night out stays on its evening's side.
        for (i in listOf(1, 4, 7, 10)) text(c, look.t.hour((i * 2 + 4) % 24), x(left + i * cw), 7 * ch + 16 * d, 11f, look.third)
    }
}

/** A thin bar behind a row of a list, as long as its share. */
internal class ShareBar(look: Look, private val share: Float, private val color: Int) : Chart(look, 5f) {
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onDraw(c: Canvas) {
        p.color = look.fill; c.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), height / 2f, height / 2f, p)
        p.color = color; c.drawRoundRect(box(0f, 0f, max(height.toFloat(), width * share * grown), height.toFloat()), height / 2f, height / 2f, p)
    }
}

/** A round stamp, as on a passport: reached ones inked in the accent, the next ones with a ring filling up. */
internal class Stamp(look: Look, private val big: String, private val small: String, private val share: Float) : Chart(look, 104f) {
    private val done = share >= 1f

    init { contentDescription = "$big $small. " + if (done) look.t.t("Reached", "הושג") else "${(share * 100).toInt()}%" }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((104 * d).toInt(), (104 * d).toInt())

    override fun onDraw(c: Canvas) {
        val mid = width / 2f
        val r = mid - 5 * d
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        if (done) {
            c.save()
            // Each a little askew, as a hand would stamp it, and always the same way.
            c.rotate(((big + small).hashCode() % 9).toFloat() - 2, mid, mid)
            p.color = look.accent.alpha(if (look.light) .30f else .16f); p.style = Paint.Style.FILL; c.drawCircle(mid, mid, r, p)
            p.style = Paint.Style.STROKE; p.color = look.ink; p.strokeWidth = 2.4f * d
            // A scalloped rim.
            val rim = Path()
            for (i in 0..360 step 3) {
                val a = Math.toRadians(i.toDouble()); val q = r - d + Math.cos(a * 20) * 1.8 * d
                val px = (mid + q * Math.cos(a)).toFloat(); val py = (mid + q * Math.sin(a)).toFloat()
                if (i == 0) rim.moveTo(px, py) else rim.lineTo(px, py)
            }
            rim.close(); c.drawPath(rim, p)
            p.strokeWidth = d; c.drawCircle(mid, mid, r - 7 * d, p)
            words(c, mid, look.ink, look.ink)
            c.restore()
        } else {
            p.color = look.fillStrong; p.strokeWidth = 3 * d; c.drawCircle(mid, mid, r - 2 * d, p)
            p.color = look.second
            val q = r - 2 * d
            c.drawArc(RectF(mid - q, mid - q, mid + q, mid + q), -90f, (if (look.rtl) -360f else 360f) * share * grown, false, p)
            words(c, mid, look.second, look.third)
        }
    }

    private fun words(c: Canvas, mid: Float, a: Int, b: Int) {
        val sp = if (big.length > 5) 19f else if (big.length > 3) 22f else 27f
        val lines = if (small.length > 12) small.split(", ", limit = 2).let { if (it.size == 2) listOf(it[0] + ",", it[1]) else it } else listOf(small)
        val up = if (lines.size > 1) 4 * d else 0f
        text(c, big, mid, mid + 4 * d - up, sp, a, 800)
        lines.forEachIndexed { i, s -> text(c, s, mid, mid + 20 * d - up + i * 12 * d, if (s.length > 12) 8.5f else 10.5f, b, 600) }
    }
}
