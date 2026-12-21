package yair.myjourneys

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import kav.kavapp.api.KavUi

internal fun Context.dp(v: Float): Float = v * resources.displayMetrics.density
internal fun Context.px(v: Float): Int = (v * resources.displayMetrics.density + .5f).toInt()
internal fun Context.activity(): Activity? { var c: Context? = this; while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }; return null }
internal fun Int.alpha(a: Float): Int = (this and 0xFFFFFF) or ((Color.alpha(this) * a).toInt().coerceIn(0, 255) shl 24)
internal const val FILL = ViewGroup.LayoutParams.MATCH_PARENT
internal const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** Kav's own typeface (Open Sans, a variable font), from Kav's resources; the phone's when a later Kav has none by that name. */
internal object Type {
    @Volatile private var base: Typeface? = null
    @Volatile private var own = false
    private val weights = HashMap<Int, Typeface>()

    fun load(c: Context) {
        if (base != null) return
        val id = try { c.resources.getIdentifier("open_sans", "font", c.packageName) } catch (e: Exception) { 0 }
        base = try { if (id != 0) c.resources.getFont(id).also { own = true } else Typeface.DEFAULT } catch (e: Exception) { Typeface.DEFAULT }
    }

    /** weight: 300 to 800. */
    @Synchronized fun of(weight: Int): Typeface = weights.getOrPut(weight) {
        val b = base ?: Typeface.DEFAULT
        if (own) Paint().run { typeface = b; if (setFontVariationSettings("'wght' $weight")) typeface else Typeface.create(b, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL) }
        else if (Build.VERSION.SDK_INT >= 28) Typeface.create(b, weight, false) else Typeface.create(b, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
    }
}

/** Kav's look as it is now: its colors, sizes and corners, and the views My Journeys draws in it. Made for each screen. */
internal class Look(val c: Context, private val ui: KavUi, val t: Texts, private val again: () -> Look) {
    /** Kav's look can change under an open page (the phone goes dark in the evening): then this is an old one. */
    private val key = key()
    private fun key() = intArrayOf(ui.color("bg"), ui.color("surface"), ui.color("text"), ui.color("accent")).contentHashCode()
    fun old() = key() != key
    /** Or Kav's words, its clock or the language of its stops did. Slower to know, so only looked at now and then. */
    fun stale() = old() || again().t.key != t.key
    fun now() = again()

    val bg = ui.color("bg"); val surface = ui.color("surface"); val raised = ui.color("surfaceRaised")
    val fill = ui.color("fill"); val fillStrong = ui.color("fillStrong"); val separator = ui.color("separator")
    val text = ui.color("text"); val second = ui.color("textSecondary"); val third = ui.color("textTertiary")
    /** The edge of a card, clear enough to tell one from the next. */
    val edge = mix(separator.let { if (Color.alpha(it) == 255) it else over(surface, it) }, text, .10f)
    val accent = ui.color("accent"); val critical = ui.color("critical")
    val light = luma(bg) > .5f
    /** The accent where it's a line or a letter on the page: a pale one is deepened on the light look, as Kav does. */
    val ink = if (light) deepen(accent) else accent
    val onAccent = if (luma(accent) > .35f) 0xFF16161A.toInt() else Color.WHITE
    val rCard = ui.dp("rCard"); val rTile = ui.dp("rTile"); val rBadge = ui.dp("rBadge")
    val rtl get() = t.he

    init { Type.load(c) }

    /** Each kind of ride keeps its color everywhere. Checked to tell apart with any color vision, on Kav's dark and light cards. */
    fun mode(m: Mode): Int = when (m) {
        Mode.BUS -> if (light) 0xFF7A4FE0.toInt() else 0xFF9B7BEA.toInt()
        Mode.TRAIN -> if (light) 0xFF0F8F7F.toInt() else 0xFF1F9E8F.toInt()
        Mode.LIGHT -> if (light) 0xFFB8690A.toInt() else 0xFFC97F26.toInt()
        Mode.OTHER -> if (light) 0xFF2F74CC.toInt() else 0xFF4C8FE0.toInt()
        Mode.TREMP -> if (light) 0xFF5A2E44.toInt() else 0xFFF2C4D8.toInt()
    }

    fun dp(v: Float) = c.dp(v)
    fun px(v: Float) = c.px(v)

    // Views

    fun label(s: CharSequence, sp: Float = 16f, weight: Int = 400, color: Int = text, lines: Int = 0) = TextView(c).apply {
        text = s
        setTextColor(color)
        textSize = sp
        typeface = Type.of(weight)
        includeFontPadding = false
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        // A Hebrew line that happens to begin with "Kav" is still a Hebrew line.
        if (rtl) textDirection = View.TEXT_DIRECTION_RTL
        setLineSpacing(0f, 1.12f)
        if (lines > 0) { maxLines = lines; ellipsize = TextUtils.TruncateAt.END }
    }

    fun column(vararg v: View) = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; v.forEach { addView(it, it.layoutParams ?: LinearLayout.LayoutParams(FILL, WRAP)) } }
    /** A number over its name, only as wide as they are. */
    fun fact(value: String, name: String) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        addView(label(value, 18f, 700, lines = 1), LinearLayout.LayoutParams(WRAP, WRAP))
        addView(label(name, 12f, 400, second), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = px(2f) })
    }
    fun row(vararg v: View) = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; v.forEach { addView(it) } }
    fun gap(h: Float) = View(c).apply { layoutParams = LinearLayout.LayoutParams(1, px(h)) }
    fun space() = View(c).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }

    fun shape(color: Int, r: Float, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(r)
        if (stroke != 0) setStroke(maxOf(1, px(1f)), stroke)
    }

    fun tappable(v: View, shape: GradientDrawable?, label: String? = null, run: () -> Unit) {
        val mask = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = shape?.cornerRadius ?: 0f }
        v.background = RippleDrawable(android.content.res.ColorStateList.valueOf(fillStrong), shape ?: ColorDrawable(0), mask)
        v.isClickable = true; v.isFocusable = true
        label?.let { v.contentDescription = it }
        v.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(h: View, i: android.view.accessibility.AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(h, i); i.className = "android.widget.Button"
            }
        }
        v.setOnClickListener { run() }
    }

    /** Kav's card. pad: the space inside it. */
    fun card(content: View, pad: Float = 16f): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = shape(surface, rCard, edge)
        clipToOutline = true
        setPadding(px(pad), px(pad), px(pad), px(pad))
        addView(content, LinearLayout.LayoutParams(FILL, WRAP))
    }

    /** Rows on one card, a hairline between them. */
    fun rows(list: List<View>): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = shape(surface, rCard, edge)
        clipToOutline = true
        list.forEachIndexed { i, r ->
            if (i > 0) addView(View(c).apply { setBackgroundColor(separator) }, LinearLayout.LayoutParams(FILL, maxOf(1, px(.5f))).apply { marginStart = px(16f) })
            addView(r, LinearLayout.LayoutParams(FILL, WRAP))
        }
    }

    fun heading(s: String, end: View? = null) = row(label(s, 19f, 700), space()).apply {
        end?.let { addView(it) }
        setPadding(px(4f), px(32f), px(4f), px(12f))
        if (Build.VERSION.SDK_INT >= 28) getChildAt(0).isAccessibilityHeading = true
    }

    fun button(s: String, primary: Boolean = true, icon: Int = 0, run: () -> Unit): View {
        val fg = if (primary) onAccent else text
        val v = row().apply { gravity = Gravity.CENTER; minimumHeight = px(48f); setPadding(px(20f), px(10f), px(20f), px(10f)) }
        if (icon != 0) v.addView(Icon(c, icon, fg), LinearLayout.LayoutParams(px(18f), px(18f)).apply { marginEnd = px(8f) })
        v.addView(label(s, 16f, 600, fg).apply { gravity = Gravity.CENTER })
        tappable(v, shape(if (primary) accent else fillStrong, 24f), s, run)
        return v
    }

    fun iconButton(icon: Int, label: String, run: () -> Unit): View = android.widget.FrameLayout(c).apply {
        addView(Icon(c, icon, this@Look.text), android.widget.FrameLayout.LayoutParams(px(22f), px(22f), Gravity.CENTER))
        tappable(this, shape(fill, 22f), label, run)
        minimumWidth = px(44f); minimumHeight = px(44f)
    }

    /** A line's number on its plate, or the kind of ride's picture when it has none. */
    fun badge(line: String, mode: Mode, sp: Float = 14f): View =
        if (line.isBlank() || mode == Mode.TRAIN) android.widget.FrameLayout(c).apply {
            background = shape(mode(mode).alpha(if (light) .14f else .24f), rBadge)
            val s = px(sp * 1.35f)
            addView(Icon(c, Icon.of(mode), if (light) mode(mode) else this@Look.text), android.widget.FrameLayout.LayoutParams(s, s, Gravity.CENTER))
            minimumWidth = px(sp * 2.6f); minimumHeight = px(sp * 1.9f)
        } else label(line, sp, 700, if (light) mode(mode) else text, 1).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            background = shape(mode(mode).alpha(if (light) .14f else .24f), rBadge)
            setPadding(px(7f), 0, px(7f), 0)
            minWidth = px(sp * 2.6f); minHeight = px(sp * 1.9f)
        }

    companion object {
        fun luma(c: Int) = (.2126f * Color.red(c) + .7152f * Color.green(c) + .0722f * Color.blue(c)) / 255f
        private fun over(under: Int, c: Int): Int { val a = Color.alpha(c) / 255f; return mix(under, c or (255 shl 24), a) }
        fun mix(a: Int, b: Int, t: Float): Int {
            fun m(x: Int, y: Int) = (x + (y - x) * t).toInt().coerceIn(0, 255)
            return Color.argb(m(Color.alpha(a), Color.alpha(b)), m(Color.red(a), Color.red(b)), m(Color.green(a), Color.green(b)), m(Color.blue(a), Color.blue(b)))
        }
        private fun contrast(a: Int, b: Int): Double = androidContrast(a, b)
        private fun androidContrast(a: Int, b: Int): Double {
            val x = Color.luminance(a) + .05; val y = Color.luminance(b) + .05
            return if (x > y) x / y else y / x
        }
        private fun deepen(c: Int): Int {
            var k = 0f
            while (k < 1f) { val m = mix(c, Color.BLACK, k); if (contrast(m, Color.WHITE) >= 4.5) return m; k += .04f }
            return Color.BLACK
        }
    }
}

/** A view of My Journeys inside Kav, made again by itself when Kav's look changes under it. */
internal class Living(private var look: Look, private val make: (Look) -> View) : android.widget.FrameLayout(look.c), android.view.ViewTreeObserver.OnPreDrawListener {
    // Kav can repaint its part without this one being drawn, so it's also looked at now and then.
    private val glance = object : Runnable { override fun run() { if (isAttachedToWindow) { if (look.stale()) renew(); postDelayed(this, 1_500) } } }
    private var watched: android.view.ViewTreeObserver? = null

    init { addView(make(look), LayoutParams(FILL, FILL)) }

    private fun check() { if (look.old()) renew() }
    private fun renew() {
        look = look.now()
        removeAllViews()
        addView(make(look), LayoutParams(FILL, FILL))
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); watched = viewTreeObserver.also { it.addOnPreDrawListener(this) }; check(); postDelayed(glance, 1_500) }
    override fun onDetachedFromWindow() {
        removeCallbacks(glance)
        (watched?.takeIf { it.isAlive } ?: viewTreeObserver).removeOnPreDrawListener(this); watched = null
        super.onDetachedFromWindow()
    }
    override fun onPreDraw(): Boolean { if (look.old()) post { check() }; return true }
    override fun onConfigurationChanged(n: android.content.res.Configuration?) { super.onConfigurationChanged(n); postDelayed({ check() }, 300) }
}

/** My Journeys' own small pictures, drawn, so they take any color and size. */
internal class Icon(c: Context, private val which: Int, private val color: Int) : View(c) {
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onDraw(canvas: Canvas) = draw(canvas, which, 0f, 0f, minOf(width, height).toFloat(), color, resources.configuration.layoutDirection == LAYOUT_DIRECTION_RTL || layoutDirection == LAYOUT_DIRECTION_RTL)

    companion object {
        const val BACK = 1; const val NEXT = 2; const val PREV = 3; const val PLAY = 4; const val SHARE = 5; const val CLOSE = 6; const val BUS = 7; const val TRAIN = 8
        const val TRAM = 9; const val FERRY = 10; const val WALK = 11; const val PIN = 12; const val HISTORY = 13; const val CHECK = 14; const val TRASH = 15
        const val CLOCK = 16; const val ROAD = 17; const val TOWN = 18; const val STAR = 19; const val LEAF = 20; const val FILE = 21; const val TICKET = 22; const val SEARCH = 23; const val MAP = 24; const val DOWN = 25; const val SOUND = 26; const val MUTE = 27; const val TROPHY = 28; const val CAR = 29

        fun of(m: Mode) = when (m) { Mode.BUS -> BUS; Mode.TRAIN -> TRAIN; Mode.LIGHT -> TRAM; Mode.OTHER -> FERRY; Mode.TREMP -> CAR }

        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        private val solid = Paint(Paint.ANTI_ALIAS_FLAG)

        /** On a 24 by 24 grid, at x, y, size s. flip: for a right-to-left screen, where a direction matters. */
        @Synchronized fun draw(c: Canvas, which: Int, x: Float, y: Float, s: Float, color: Int, flip: Boolean = false) {
            c.save()
            c.translate(x, y); c.scale(s / 24, s / 24)
            if (flip && which in intArrayOf(BACK, NEXT, PREV, PLAY, WALK, HISTORY)) { c.translate(24f, 0f); c.scale(-1f, 1f) }
            line.color = color; line.strokeWidth = 2f; solid.color = color
            fun l(vararg p: Float) { val q = Path(); q.moveTo(p[0], p[1]); for (i in 2 until p.size step 2) q.lineTo(p[i], p[i + 1]); c.drawPath(q, line) }
            fun rr(a: Float, b: Float, d: Float, e: Float, r: Float, p: Paint = line) = c.drawRoundRect(RectF(a, b, d, e), r, r, p)
            when (which) {
                BACK -> { l(20f, 12f, 4.5f, 12f); l(11f, 5f, 4f, 12f, 11f, 19f) }
                NEXT -> l(9f, 5f, 16f, 12f, 9f, 19f)
                PREV -> l(15f, 5f, 8f, 12f, 15f, 19f)
                DOWN -> l(5f, 9f, 12f, 16f, 19f, 9f)
                PLAY -> c.drawPath(Path().apply { moveTo(7f, 4.5f); lineTo(19.5f, 12f); lineTo(7f, 19.5f); close() }, solid.also { line.strokeWidth = 1.5f }).also { l(7f, 4.5f, 19.5f, 12f, 7f, 19.5f, 7f, 4.5f) }
                SHARE -> { l(12f, 15f, 12f, 3.5f); l(7.5f, 7.5f, 12f, 3f, 16.5f, 7.5f); l(5f, 12f, 5f, 20f, 19f, 20f, 19f, 12f) }
                CLOSE -> { l(5.5f, 5.5f, 18.5f, 18.5f); l(18.5f, 5.5f, 5.5f, 18.5f) }
                BUS -> { rr(4.5f, 3.5f, 19.5f, 18f, 3f); l(4.5f, 12f, 19.5f, 12f); l(7f, 18f, 7f, 20.5f); l(17f, 18f, 17f, 20.5f); c.drawCircle(8f, 15f, 1.1f, solid); c.drawCircle(16f, 15f, 1.1f, solid) }
                TRAIN -> { rr(5f, 3f, 19f, 17.5f, 4.5f); l(5f, 10.5f, 19f, 10.5f); l(8.5f, 17.5f, 6f, 21f); l(15.5f, 17.5f, 18f, 21f); c.drawCircle(8.7f, 14f, 1.1f, solid); c.drawCircle(15.3f, 14f, 1.1f, solid) }
                TRAM -> { rr(6f, 6.5f, 18f, 18.5f, 3f); l(6f, 13f, 18f, 13f); l(8.5f, 3f, 15.5f, 3f); l(12f, 3f, 12f, 6.5f); l(8f, 18.5f, 7f, 21f); l(16f, 18.5f, 17f, 21f); c.drawCircle(9.5f, 15.8f, 1f, solid); c.drawCircle(14.5f, 15.8f, 1f, solid) }
                FERRY -> { l(4f, 13f, 20f, 13f, 17.5f, 18.5f, 6.5f, 18.5f, 4f, 13f); l(12f, 13f, 12f, 4f, 18f, 10f, 12f, 10f) }
                WALK -> { c.drawCircle(13f, 4.2f, 1.9f, solid); l(12.5f, 8.5f, 11f, 14f, 14.5f, 17f, 15.5f, 21f); l(11f, 14f, 9.5f, 18f, 7f, 21f); l(8f, 12f, 9f, 9.2f, 12.5f, 8.5f, 15f, 11.5f, 17.5f, 12f) }
                PIN -> { c.drawPath(Path().apply { moveTo(12f, 21f); cubicTo(7f, 15.5f, 5f, 12.8f, 5f, 9.8f); cubicTo(5f, 1.2f, 19f, 1.2f, 19f, 9.8f); cubicTo(19f, 12.8f, 17f, 15.5f, 12f, 21f); close() }, line); c.drawCircle(12f, 9.8f, 2.1f, solid) }
                HISTORY -> { c.drawArc(RectF(4f, 4f, 20f, 20f), 200f, 320f, false, line); l(3.2f, 5f, 4.2f, 10f, 9f, 9f); l(12f, 8f, 12f, 12.5f, 15f, 14.5f) }
                CHECK -> { line.strokeWidth = 2.6f; l(5f, 12.5f, 10f, 17.5f, 19f, 7f) }
                TRASH -> { l(4.5f, 6.5f, 19.5f, 6.5f); l(9f, 6.5f, 9f, 3.5f, 15f, 3.5f, 15f, 6.5f); l(6.5f, 6.5f, 7.5f, 20.5f, 16.5f, 20.5f, 17.5f, 6.5f); l(10.3f, 10.5f, 10.5f, 16.5f); l(13.7f, 10.5f, 13.5f, 16.5f) }
                CLOCK -> { c.drawCircle(12f, 12f, 8.5f, line); l(12f, 7f, 12f, 12.3f, 15.5f, 14.3f) }
                ROAD -> { l(8f, 3.5f, 4f, 20.5f); l(16f, 3.5f, 20f, 20.5f); l(12f, 4f, 12f, 7f); l(12f, 10.5f, 12f, 13.5f); l(12f, 17f, 12f, 20f) }
                TOWN -> { l(3.5f, 20.5f, 20.5f, 20.5f); l(5.5f, 20.5f, 5.5f, 9f, 12f, 9f, 12f, 20.5f); l(12f, 13f, 12f, 4f, 18.5f, 4f, 18.5f, 20.5f); l(8.7f, 12.5f, 8.8f, 12.5f); l(8.7f, 16.5f, 8.8f, 16.5f); l(15.2f, 8f, 15.3f, 8f); l(15.2f, 12f, 15.3f, 12f); l(15.2f, 16f, 15.3f, 16f) }
                STAR -> c.drawPath(Path().apply { for (i in 0 until 10) { val a = Math.toRadians(-90.0 + i * 36); val r = if (i % 2 == 0) 9.2 else 4.0; val px = (12 + r * Math.cos(a)).toFloat(); val py = (12.6 + r * Math.sin(a)).toFloat(); if (i == 0) moveTo(px, py) else lineTo(px, py) }; close() }, line)
                LEAF -> { c.drawPath(Path().apply { moveTo(5f, 19f); cubicTo(2f, 9f, 9f, 4f, 20f, 4f); cubicTo(20.5f, 15f, 15f, 21f, 7f, 17.5f) }, line); l(5f, 20.5f, 8f, 14.5f, 13.5f, 10f) }
                FILE -> { l(14f, 3.5f, 6f, 3.5f, 6f, 20.5f, 18f, 20.5f, 18f, 7.5f, 14f, 3.5f); l(13.5f, 4f, 13.5f, 8f, 17.5f, 8f) }
                TICKET -> { l(4f, 7f, 20f, 7f, 20f, 10.3f); c.drawArc(RectF(18.3f, 10.3f, 21.7f, 13.7f), 270f, -180f, false, line); l(20f, 13.7f, 20f, 17f, 4f, 17f, 4f, 13.7f); c.drawArc(RectF(2.3f, 10.3f, 5.7f, 13.7f), 90f, -180f, false, line); l(4f, 10.3f, 4f, 7f); l(14f, 10f, 14f, 10.1f); l(14f, 14f, 14f, 14.1f) }
                SEARCH -> { c.drawCircle(10.5f, 10.5f, 6.5f, line); l(15.3f, 15.3f, 20.5f, 20.5f) }
                SOUND -> { l(4f, 9.5f, 7.5f, 9.5f, 12f, 5f, 12f, 19f, 7.5f, 14.5f, 4f, 14.5f, 4f, 9.5f); c.drawArc(RectF(11.5f, 8f, 17.5f, 16f), -60f, 120f, false, line); c.drawArc(RectF(10f, 4.5f, 21.5f, 19.5f), -58f, 116f, false, line) }
                MUTE -> { l(4f, 9.5f, 7.5f, 9.5f, 12f, 5f, 12f, 19f, 7.5f, 14.5f, 4f, 14.5f, 4f, 9.5f); l(16f, 9.5f, 21f, 14.5f); l(21f, 9.5f, 16f, 14.5f) }
                TROPHY -> { l(7.5f, 4f, 16.5f, 4f, 16.5f, 10f); c.drawArc(RectF(7.5f, 5.5f, 16.5f, 14.5f), 0f, 180f, false, line); l(7.5f, 10f, 7.5f, 4f); l(12f, 14.5f, 12f, 19.5f); l(8f, 20f, 16f, 20f); c.drawArc(RectF(3.5f, 5f, 11f, 11.5f), 110f, 160f, false, line); c.drawArc(RectF(13f, 5f, 20.5f, 11.5f), -90f, 160f, false, line) }
                // A car from the side: its body, cabin, window line and two wheels.
                CAR -> { l(3.5f, 16.5f, 3.5f, 12.5f, 6f, 11.5f, 8.5f, 7.5f, 15.5f, 7.5f, 18.5f, 11.5f, 20.5f, 12.5f, 20.5f, 16.5f); l(5.5f, 11.5f, 18.5f, 11.5f); l(12f, 7.5f, 12f, 11.5f); c.drawCircle(7.5f, 17f, 2f, line); c.drawCircle(16.5f, 17f, 2f, line); l(3.5f, 16.5f, 5.5f, 16.5f); l(9.5f, 16.5f, 14.5f, 16.5f); l(18.5f, 16.5f, 20.5f, 16.5f) }
                MAP -> { l(3.5f, 6f, 9f, 3.5f, 15f, 6f, 20.5f, 3.5f, 20.5f, 18f, 15f, 20.5f, 9f, 18f, 3.5f, 20.5f, 3.5f, 6f); l(9f, 3.5f, 9f, 18f); l(15f, 6f, 15f, 20.5f) }
            }
            c.restore()
        }
    }
}
