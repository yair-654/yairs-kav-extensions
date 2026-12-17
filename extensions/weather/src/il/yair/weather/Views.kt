package il.yair.weather

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import il.yair.weather.IMS.Kind
import il.yair.weather.IMS.Level
import il.yair.weather.WeatherExtension.Weather
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

// ---------------- Shared bits ----------------

/** Whether Kav is in a dark look now, from its background color. Main thread. */
fun WeatherExtension.isDark(): Boolean {
    val bg = kav.ui().color("bg")
    val lum = (0.299 * Color.red(bg) + 0.587 * Color.green(bg) + 0.114 * Color.blue(bg)) / 255
    return lum < 0.5
}

/**
 * A warning's color by its level, in Kav's own warning colors, so they're as calm as Kav's and follow the rider's look
 * and theme: yellow is Kav's "problem" (amber), red its "critical", and orange halfway between them. Main thread.
 */
fun WeatherExtension.warningColor(level: Level): Int {
    val ui = kav.ui()
    val dark = isDark()
    val amber = ui.color("problem").takeIf { it != 0 } ?: if (dark) 0xFFE7C17A.toInt() else 0xFF9A6A00.toInt()
    val red = ui.color("critical").takeIf { it != 0 } ?: if (dark) 0xFFEE929A.toInt() else 0xFFB3424E.toInt()
    return when (level) {
        Level.RED -> red
        Level.ORANGE -> Color.rgb((Color.red(amber) + Color.red(red)) / 2, (Color.green(amber) + Color.green(red)) / 2,
            (Color.blue(amber) + Color.blue(red)) / 2)
        Level.YELLOW -> amber
    }
}

/**
 * A text in Kav's font, color and size, at the weight Kav gives that size: 600 for titles and headlines, 500 for
 * captions, 400 for the rest; or the weight asked for. Main thread.
 */
fun WeatherExtension.words(c: Context, s: CharSequence, style: String, role: String = "text", weight: Int = 0, lines: Int = 0): TextView {
    val ui = kav.ui()
    return TextView(c).apply {
        text = s
        setTextColor(ui.color(role)); textSize = ui.textSize(style)
        typeface = newKav.font(c, when {
            weight > 0 -> weight
            style == "title" || style == "headline" || style == "largeTitle" -> 600
            style == "caption" -> 500
            else -> 400
        })
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        // A Hebrew line that begins with a number or a Latin name is still a Hebrew line.
        if (hebrew) textDirection = View.TEXT_DIRECTION_RTL
        if (lines > 0) { maxLines = lines; ellipsize = TextUtils.TruncateAt.END }
    }
}

/**
 * Asks Kav to draw a view whose content changed, now and a few more times in the next second. Kav's screens keep a drawn
 * copy of each extension view, and can miss that it changed, above all while a card grows or slides: the view then keeps
 * its room but stays blank (seen on Dec 5 and Dec 18, 2026). A view that's waiting to be drawn says nothing more to its
 * parents, so each parent is told directly. Main thread.
 */
fun WeatherExtension.redraw(v: View) {
    fun now() {
        if (!v.isAttachedToWindow) return
        v.requestLayout()
        v.invalidate()
        var child = v
        while (true) {
            val parent = child.parent as? ViewGroup ?: break
            parent.onDescendantInvalidated(child, v)
            child = parent
        }
    }
    now()
    for (ms in longArrayOf(50, 200, 500, 1000)) v.postDelayed({ now() }, ms)
}

/** A small warning triangle in a warning's color. Main thread. */
fun WeatherExtension.warningSign(c: Context, color: Int, dp: Float): ImageView = ImageView(c).apply {
    val size = pxOf(dp)
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val d = size / 24f
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.STROKE; strokeWidth = 2.2f * d; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    Canvas(bmp).apply {
        drawPath(Path().apply { moveTo(12f * d, 4f * d); lineTo(21.5f * d, 20f * d); lineTo(2.5f * d, 20f * d); close() }, p)
        drawLine(12f * d, 10f * d, 12f * d, 13.8f * d, p)
        drawLine(12f * d, 16.9f * d, 12f * d, 17f * d, p)
    }
    setImageBitmap(bmp)
}

/**
 * Rows on one card, as Kav's own settings: its surface and corner, a hairline round it and one between the rows, from
 * where their text starts. (KavUi.card pads its content, so rows inside it would sit further in than Kav's.)
 */
fun WeatherExtension.rowsCard(c: Context, rows: List<View>, inset: Float = 16f): LinearLayout {
    val ui = kav.ui()
    val hairline = pxOf(0.5f).coerceAtLeast(1)
    return LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            setColor(ui.color("surface"))
            cornerRadius = ui.dp("rCard") * c.resources.displayMetrics.density
            setStroke(hairline, ui.color("separator"))
        }
        clipToOutline = true
        rows.forEachIndexed { i, row ->
            if (i > 0) addView(View(c).apply { setBackgroundColor(ui.color("separator")) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, hairline).apply { marginStart = pxOf(inset) })
            addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }
}

/**
 * A row that takes every tap itself, so a tap on its words counts as a tap on the card: inside Kav's card, a tap on
 * a child view never reached the card's own listener.
 */
class TapRow(c: Context) : LinearLayout(c) {
    override fun onInterceptTouchEvent(ev: android.view.MotionEvent?): Boolean = isClickable
}

/** The icon for a place's weather: its kind, with a moon instead of the sun after dark, and Cold as IMS says it. */
fun WeatherExtension.iconName(w: Weather): String = when (kindOf(w)) {
    Kind.CLEAR -> if (w.night) "moon" else "sun"
    Kind.PARTLY -> if (w.night) "cloud_moon" else "cloud_sun"
    Kind.CLOUDY -> "cloud"
    Kind.RAIN -> "rain"
    Kind.THUNDERSTORM -> "storm"
    Kind.SNOW -> "snow"
    Kind.FOG -> "fog"
    Kind.HEAT -> "heat"
    Kind.MUGGY -> "muggy"
    Kind.COLD -> when (w.code) {
        IMS.EXTREMELY_COLD -> "cold_extreme"
        IMS.FROST -> "frost"
        else -> "cold"
    }
    Kind.WIND -> "wind"
    Kind.DUST -> "dust"
}

/** An icon for a place's weather, in Kav's look now. Main thread. */
fun WeatherExtension.icon(w: Weather, sizePx: Int): Bitmap = drawIcon(iconName(w), sizePx, isDark())

private val iconCache = ConcurrentHashMap<String, Bitmap>()

/**
 * Draws a condition icon on a 24-unit grid. Plain colors that read on light and dark looks alike, except ice, which is
 * a deeper blue on a light look so it doesn't fade into white.
 */
fun drawIcon(name: String, sizePx: Int, dark: Boolean): Bitmap {
    val cacheKey = "$name-$sizePx-$dark"
    iconCache[cacheKey]?.let { return it }
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val cv = Canvas(bmp)
    val d = sizePx / 24f
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val sun = 0xFFFDB813.toInt()
    val moon = 0xFFFFE082.toInt()
    val cloud = 0xFF90A4AE.toInt()
    val drop = 0xFF4FC3F7.toInt()
    val hot = 0xFFE53935.toInt()
    val cold = 0xFF2979FF.toInt()
    val ice = if (dark) 0xFF81D4FA.toInt() else 0xFF039BE5.toInt()
    val ground = 0xFF8D9EA8.toInt()

    fun cloudAt(top: Float) {
        p.style = Paint.Style.FILL; p.color = cloud
        cv.drawCircle(9f * d, (top + 3f) * d, 4.5f * d, p)
        cv.drawCircle(14.5f * d, (top + 3f) * d, 3.8f * d, p)
        cv.drawRoundRect(RectF(4f * d, (top + 3.5f) * d, 20f * d, (top + 9f) * d), 2.8f * d, 2.8f * d, p)
    }
    fun moonAt(cx: Float, cy: Float, r: Float) {
        p.style = Paint.Style.FILL; p.color = moon
        val path = Path()
        path.addCircle(cx * d, cy * d, r * d, Path.Direction.CW)
        val cut = Path()
        cut.addCircle((cx + r * 0.55f) * d, (cy - r * 0.35f) * d, r * 0.85f * d, Path.Direction.CW)
        path.op(cut, Path.Op.DIFFERENCE)
        cv.drawPath(path, p)
    }
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) {
        p.style = Paint.Style.STROKE; p.color = color; p.strokeWidth = width * d; p.strokeCap = Paint.Cap.ROUND
        cv.drawLine(x1 * d, y1 * d, x2 * d, y2 * d, p)
    }
    /** A thermometer whose tube is centred on x, filled from its bulb up to top. */
    fun thermometer(x: Float, color: Int, top: Float) {
        p.color = color; p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f * d
        cv.drawRoundRect(RectF((x - 2f) * d, 3f * d, (x + 2f) * d, 16f * d), 2f * d, 2f * d, p)
        p.style = Paint.Style.FILL
        cv.drawCircle(x * d, 18.5f * d, 3.5f * d, p)
        cv.drawRoundRect(RectF((x - 0.8f) * d, top * d, (x + 0.8f) * d, 17f * d), 0.8f * d, 0.8f * d, p)
    }
    /** A six-armed snowflake: three lines through its centre, each end with two small barbs. */
    fun flake(x: Float, y: Float, r: Float, color: Int, width: Float) {
        for (i in 0..2) {
            val a = Math.toRadians(90.0 + i * 60)
            val dx = (Math.cos(a) * r).toFloat()
            val dy = (Math.sin(a) * r).toFloat()
            line(x - dx, y - dy, x + dx, y + dy, color, width)
            for (s in intArrayOf(1, -1)) {
                val ex = x + s * dx * 0.62f
                val ey = y + s * dy * 0.62f
                for (b in intArrayOf(35, -35)) {
                    val ba = a + Math.toRadians(b.toDouble()) + if (s < 0) Math.PI else 0.0
                    line(ex, ey, ex + (Math.cos(ba) * r * 0.35).toFloat(), ey + (Math.sin(ba) * r * 0.35).toFloat(), color, width * 0.8f)
                }
            }
        }
    }
    /** A water drop: a round bottom of radius r under a point, its widest at y. */
    fun dropAt(x: Float, y: Float, r: Float) {
        p.style = Paint.Style.FILL; p.color = drop
        cv.drawCircle(x * d, (y + r * 0.5f) * d, r * d, p)
        val tip = Path()
        tip.moveTo((x - r * 0.85f) * d, y * d); tip.lineTo((x + r * 0.85f) * d, y * d); tip.lineTo(x * d, (y - r * 1.9f) * d)
        tip.close(); cv.drawPath(tip, p)
    }

    when (name) {
        "sun" -> {
            p.color = sun; cv.drawCircle(12f * d, 12f * d, 5f * d, p)
            for (i in 0..7) {
                val a = Math.toRadians(i * 45.0)
                line((12 + Math.cos(a) * 7.5).toFloat(), (12 + Math.sin(a) * 7.5).toFloat(),
                    (12 + Math.cos(a) * 9.8).toFloat(), (12 + Math.sin(a) * 9.8).toFloat(), sun, 1.6f)
            }
        }
        "moon" -> moonAt(12f, 12f, 7f)
        "cloud_sun" -> { p.color = sun; cv.drawCircle(16f * d, 8f * d, 4f * d, p); cloudAt(8f) }
        "cloud_moon" -> { moonAt(16f, 8f, 4.2f); cloudAt(8f) }
        "cloud" -> cloudAt(7f)
        "rain" -> {
            cloudAt(5f)
            for (x in listOf(8f, 12f, 16f)) line(x, 17.5f, x - 1.5f, 21.5f, drop, 1.8f)
        }
        "storm" -> {
            cloudAt(4.5f)
            p.color = 0xFFFFC107.toInt(); p.style = Paint.Style.FILL
            val bolt = Path()
            bolt.moveTo(12.5f * d, 14f * d); bolt.lineTo(9f * d, 19f * d); bolt.lineTo(11.5f * d, 19f * d)
            bolt.lineTo(10f * d, 23f * d); bolt.lineTo(15f * d, 17.5f * d); bolt.lineTo(12.5f * d, 17.5f * d); bolt.lineTo(14f * d, 14f * d)
            bolt.close(); cv.drawPath(bolt, p)
        }
        "snow" -> {
            cloudAt(5f)
            for ((x, y) in listOf(7.5f to 19.5f, 12f to 21f, 16.5f to 19.5f)) {
                line(x - 1.6f, y, x + 1.6f, y, drop, 1.4f)
                line(x, y - 1.6f, x, y + 1.6f, drop, 1.4f)
            }
        }
        "fog" -> {
            cloudAt(3.5f)
            for (y in listOf(16.5f, 19f, 21.5f)) line(5f, y, 19f, y, 0xFFB0BEC5.toInt(), 1.6f)
        }
        "heat" -> {
            // a thermometer beside a small sun
            p.style = Paint.Style.FILL; p.color = sun; cv.drawCircle(17f * d, 7f * d, 3.5f * d, p)
            thermometer(9f, hot, 8f)
        }
        "muggy" -> {
            // the heat thermometer with drops beside it instead of the sun
            thermometer(8f, hot, 9f)
            dropAt(16.5f, 6.5f, 2f); dropAt(19f, 13f, 1.6f); dropAt(14.5f, 14.5f, 1.4f)
        }
        "cold" -> {
            thermometer(8f, cold, 13f)
            flake(17f, 8.5f, 4.2f, ice, 1.3f)
        }
        "cold_extreme" -> {
            // colder: the column lower, and two snowflakes
            thermometer(8f, cold, 15.5f)
            flake(16.5f, 7f, 3.6f, ice, 1.2f)
            flake(19f, 15.5f, 2.8f, ice, 1.1f)
        }
        "frost" -> {
            // ice growing up from the ground, with a small snowflake above: on the ground, not falling like snow
            line(3f, 20f, 21f, 20f, ground, 2f)
            for ((x, h) in listOf(6f to 6f, 12f to 9f, 18f to 6.5f)) {
                line(x, 20f, x, 20f - h, ice, 1.8f)
                line(x, 20f - h * 0.55f, x - 2f, 20f - h * 0.55f - 2f, ice, 1.5f)
                line(x, 20f - h * 0.55f, x + 2f, 20f - h * 0.55f - 2f, ice, 1.5f)
            }
            flake(18f, 5.5f, 3.4f, ice, 1.5f)
        }
        "wind" -> {
            p.color = 0xFF90A4AE.toInt(); p.style = Paint.Style.STROKE; p.strokeWidth = 2f * d; p.strokeCap = Paint.Cap.ROUND
            cv.drawPath(Path().apply { moveTo(3f * d, 8f * d); lineTo(15f * d, 8f * d); quadTo(19f * d, 8f * d, 19f * d, 5f * d) }, p)
            cv.drawPath(Path().apply { moveTo(3f * d, 13f * d); lineTo(19f * d, 13f * d) }, p)
            cv.drawPath(Path().apply { moveTo(3f * d, 18f * d); lineTo(13f * d, 18f * d); quadTo(17f * d, 18f * d, 17f * d, 21f * d) }, p)
        }
        "dust" -> {
            // a pale sun behind dotted haze
            p.style = Paint.Style.FILL
            p.color = 0x99FDB813.toInt(); cv.drawCircle(12f * d, 9f * d, 5f * d, p)
            p.color = 0xFFC8A165.toInt()
            for (row in 0..2) for (col in 0..4) cv.drawCircle((4f + col * 4f + (row % 2) * 2f) * d, (14f + row * 3.2f) * d, 1.1f * d, p)
        }
    }
    iconCache[cacheKey] = bmp
    return bmp
}

// ---------------- The results line ----------------

/**
 * The line under each search result: one line for the trip's weather ("Rain expected on this trip · 14–18°, 40%
 * chance of rain") and, when IMS warns about a place on it, one more line for the warning. When IMS can't be reached
 * for any of the trip's places, it says so, and fills in by itself once IMS can be reached. Otherwise nothing at all
 * when there's nothing to say; why goes to the log, so an empty line can be traced.
 */
class ResultsLine(private val ext: WeatherExtension, private val c: Context, private val trip: JSONObject) {

    fun view(): View {
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val e = ext
        // What this route's line said a moment ago (Kav makes the line again whenever its live times change), at once.
        val life = Life()
        box.tag = life
        ext.lineMemory.get(trip)?.let { fill(box, it.verdict, it.warning) }
        box.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                life.shown = true
                life.gone = false
                // Back on screen after its work was skipped: do it now.
                if (life.skipped) { life.skipped = false; load(box) }
                e.redraw(v)
            }
            override fun onViewDetachedFromWindow(v: View) { life.gone = true }
        })
        load(box)
        return box
    }

    /** Whether the line has been on screen, has left it, and skipped its work because it had. Main thread writes. */
    class Life {
        @Volatile var shown = false; @Volatile var gone = false; @Volatile var skipped = false
        /** Its two lines, made once: the weather's and the warning's. Main thread. */
        var weather: TextView? = null; var warning: TextView? = null
    }

    fun load(box: LinearLayout, tries: Int = 0) {
        val life = box.tag as? Life
        ext.cardPool.execute {
            // A line that was on screen and has left it (Kav made a new one, or it was scrolled away) waits until it's back.
            if (life != null && life.shown && life.gone) {
                life.skipped = true
                // It may have come back while this was deciding.
                ext.main.post { if (box.isAttachedToWindow && life.skipped) { life.skipped = false; load(box) } }
                return@execute
            }
            try {
                val items = ext.tripWeather(trip)
                val offline = items.any { it.status == Weather.Status.NETWORK }
                val noConnection = offline && items.none { it.status == Weather.Status.OK }
                val verdict = if (noConnection) ext.t("No connection to IMS", "אין חיבור לשירות המטאורולוגי") else ext.verdict(items)
                val warning = ext.warningLine(items)
                if (verdict.isEmpty() && warning == null) {
                    ext.logEmptyLine(when {
                        items.isEmpty() -> "no places with coordinates on this route"
                        items.none { it.status == Weather.Status.OK } ->
                            "no forecast: " + items.map { it.status.name }.distinct().sorted().joinToString()
                        else -> "every condition on this trip is switched off, and so are its temperatures"
                    })
                }
                if (!offline) ext.lineMemory.put(trip, verdict, warning)
                ext.main.post {
                    try { fill(box, verdict, warning) } catch (e: Exception) { ext.kav.log("results line view: $e") }
                }
                // Built from the extension and the trip alone, never this line's view or screen, so waiting can't keep them.
                val e = ext
                val tr = trip
                if (offline) e.retryWhenBack(box) { v -> ResultsLine(e, v.context, tr).load(v as LinearLayout) }
                else e.doneWaiting(box)
            } catch (e: Exception) {
                ext.kav.log("results line: $e")
                if (tries < 3) ext.main.postDelayed({ if (box.isAttachedToWindow) load(box, tries + 1) }, 3_000)
            }
        }
    }

    /** Sets what the line says. One that says the same already is left alone, and one that changed keeps its views. */
    private fun fill(box: LinearLayout, verdict: String, warning: Pair<String, IMS.Warning>?) {
        val life = box.tag as Life
        val first = life.weather ?: ext.words(c, "", "subhead", "textSecondary", lines = 2).also { life.weather = it; box.addView(it) }
        val second = life.warning ?: ext.words(c, "", "subhead", weight = 600, lines = 1).also { life.warning = it; box.addView(it) }
        ext.direct(box)
        val changed = set(first, verdict, ext.kav.ui().color("textSecondary")) or set(second, warning?.first ?: "", warning?.let { ext.warningColor(it.second.level) })
        if (changed) ext.redraw(box)
    }

    /** Whether it changed anything. */
    private fun set(v: TextView, words: String, color: Int?): Boolean {
        val shown = if (words.isEmpty()) View.GONE else View.VISIBLE
        if (v.visibility == shown && v.text.toString() == words && (color == null || v.currentTextColor == color)) return false
        v.text = words
        v.visibility = shown
        if (color != null) v.setTextColor(color)
        return true
    }
}

// ---------------- The trip card ----------------

/**
 * The card on a trip's page: the leave-later hint when there is one, then a tile for each place the rider is outside,
 * and the same places as icons on the trip map.
 */
class TripCard(private val ext: WeatherExtension, private val c: Context, private val trip: JSONObject) {

    private fun t(en: String, he: String) = ext.t(en, he)

    fun view(): View {
        val ui = ext.kav.ui()
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        ext.direct(box)
        box.addView(ext.words(c, t("Weather along the route", "מזג האוויר לאורך המסלול"), "headline"))
        val body = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        box.addView(body)
        body.addView(note(t("Loading the IMS forecast…", "טוען את תחזית השירות המטאורולוגי…")))
        val page = WeatherExtension.TripPage(ext.routeKey(trip))
        body.tag = page
        val e = ext
        body.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = e.tripPageShown(page)
            override fun onViewDetachedFromWindow(v: View) = e.tripPageGone(page)
        })
        load(body)
        return ui.card(c, box)
    }

    /**
     * Fills the card, and puts its places on the trip map while this is the page on screen. Loaded again when IMS comes
     * back after being unreachable.
     */
    fun load(body: LinearLayout) {
        val page = body.tag as? WeatherExtension.TripPage
        ext.cardPool.execute {
            try {
                val items = ext.tripWeather(trip)
                val hint = ext.easeHint(items)
                ext.main.post {
                    try {
                        body.removeAllViews(); fill(body, items, hint)
                        ext.redraw(body)
                        if (page != null) ext.tripPageLoaded(page, items)
                    } catch (e: Exception) { ext.kav.log("trip card view: $e") }
                }
                // Built from the extension and the trip alone, never this card's view or screen, so waiting can't keep them.
                val e = ext
                val tr = trip
                if (items.any { it.status == Weather.Status.NETWORK }) e.retryWhenBack(body) { v -> TripCard(e, v.context, tr).load(v as LinearLayout) }
                else e.doneWaiting(body)
            } catch (e: Exception) {
                ext.kav.log("trip card: $e")
                ext.main.post { body.removeAllViews(); body.addView(note(t("Couldn't load the forecast", "לא ניתן לטעון את התחזית"))); ext.redraw(body) }
            }
        }
    }

    private fun note(s: String): TextView = ext.words(c, s, "body", "textSecondary").apply {
        setPadding(0, ext.pxOf(ext.kav.ui().dp("gap2")), 0, 0)
    }

    private fun fill(body: LinearLayout, items: List<Weather>, hint: String?) {
        val ui = ext.kav.ui()
        if (items.isEmpty()) {
            body.addView(note(t("No IMS forecast for the places on this route", "אין תחזית של השירות המטאורולוגי למקומות במסלול הזה")))
            return
        }
        if (items.all { it.status == Weather.Status.NETWORK }) {
            body.addView(note(t("Can't reach IMS from this phone right now, so there's no forecast. If you're using a VPN, IMS may be blocking it. It will be tried again as soon as the connection changes.",
                "אין כרגע חיבור לשירות המטאורולוגי, ולכן אין תחזית. אם מופעל אצלכם VPN, ייתכן שהשירות המטאורולוגי חוסם אותו. ננסה להתחבר שוב ברגע שהחיבור בטלפון ישתנה.")))
            return
        }
        if (hint != null) {
            body.addView(ext.words(c, hint, "subhead", "accent").apply { setPadding(0, ext.pxOf(ui.dp("gap2")), 0, 0) })
        }
        body.addView(ext.words(c, t("IMS forecast for each place, at the time you're there", "תחזית השירות המטאורולוגי לכל מקום, בשעה שתהיו בו"),
            "caption", "textSecondary").apply {
            setPadding(0, ext.pxOf(ui.dp("gap2")), 0, ext.pxOf(ui.dp("gap2")))
        })
        val scroll = HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        for (w in items) {
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
            lp.marginEnd = ext.pxOf(ui.dp("gap2"))
            row.addView(tile(w), lp)
        }
        scroll.addView(row)
        body.addView(scroll, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        if (ext.takeFollowHint(trip)) body.addView(ext.words(c, t("To see the weather on the map during your trip, turn on Follow your trips.",
            "כדי לראות את מזג האוויר במפה בזמן הנסיעה, הפעילו את מעקב אחרי הנסיעות שלכם."), "caption", "textSecondary").apply {
            setPadding(0, ext.pxOf(ui.dp("gap3")), 0, 0)
            isClickable = true; isFocusable = true
            setOnClickListener { ext.newKav.openOwnPage(c) }
        })
    }

    private fun caption(s: String, role: String = "textSecondary") = ext.words(c, s, "caption", role, lines = 2).apply {
        maxWidth = ext.pxOf(150f)
    }

    /**
     * One place's tile, short: when, the town, the weather, and the worst warning. Everything else is on the weather page
     * a tap opens, which a tile with nothing more to say doesn't have.
     */
    private fun tile(w: Weather): View {
        val ui = ext.kav.ui()
        val card = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            minimumWidth = ext.pxOf(92f)
            setPadding(ext.pxOf(12f), ext.pxOf(11f), ext.pxOf(12f), ext.pxOf(11f))
            background = GradientDrawable().apply {
                cornerRadius = ui.dp("rTile") * c.resources.displayMetrics.density
                setColor(ui.color("fill"))
            }
        }
        val at = w.point.time
        card.addView(caption(if (ext.isToday(at)) ext.clock(at) else "${ext.dayLabel(at)}, ${ext.clock(at)}"))
        card.addView(ext.words(c, ext.townTitle(w), "subhead", weight = 600, lines = 2).apply { maxWidth = ext.pxOf(150f) })

        if (w.status == Weather.Status.OK) {
            val iconTemp = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            iconTemp.addView(ImageView(c).apply {
                setImageBitmap(ext.icon(w, ext.pxOf(22f)))
                setPaddingRelative(0, 0, ext.pxOf(5f), 0)
            })
            iconTemp.addView(ext.words(c, ext.tempText(w), "title"))
            card.addView(iconTemp)
            val wet = ext.kindOf(w).let { it == Kind.RAIN || it == Kind.THUNDERSTORM }
            val chance = w.rainChance?.takeIf { it > 0 }
            card.addView(caption(ext.shortDesc(w) + if (wet && chance != null) ", $chance%" else ""))
            // With no rain in the words, a number alone wouldn't say what it's the chance of.
            if (!wet && chance != null && chance >= ext.units.rainMin) card.addView(caption(ext.rainText(chance)))
        } else {
            card.addView(caption(when (w.status) {
                Weather.Status.NO_STATION -> t("No IMS forecast nearby", "אין תחזית של השירות המטאורולוגי בקרבת מקום")
                Weather.Status.NETWORK -> t("No connection to IMS", "אין חיבור לשירות המטאורולוגי")
                else -> t("No forecast yet for this time", "אין עדיין תחזית לשעה הזו")
            }))
        }
        w.warning?.let { wa ->
            val color = ext.warningColor(wa.level)
            val more = w.warnings.size - 1
            card.addView(LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ext.warningSign(c, color, 13f).apply { setPaddingRelative(0, 0, ext.pxOf(4f), 0) })
                addView(caption(ext.warningTitle(wa) + if (more > 0) " \u2066+$more\u2069" else "").apply {
                    setTextColor(color)
                    contentDescription = ext.warningShort(wa) + if (more > 0) " +$more" else ""
                })
            })
        }
        if (w.status == Weather.Status.OK || w.warning != null) {
            card.isClickable = true
            card.isFocusable = true
            card.setOnClickListener { Detail(ext).show(w, c) }
        }
        return card
    }
}

// ---------------- The trip map ----------------

/**
 * The places as small round icons on the trip map (on a trip's page, never on Live), in place of whatever was there.
 * Each icon sits just above its place, so the stop's own mark stays in sight and can be tapped; on a Kav that can't move
 * an icon off its place, on it. Its ring is the
 * warning's color when one holds there. A tap opens the details. Main thread.
 */
fun WeatherExtension.drawMarkers(items: List<Weather>) {
    val map = kav.map()
    map.clear()
    mapItems.clear()
    val ui = kav.ui()
    val size = pxOf(26f)
    val bg = ui.color("surfaceRaised")
    val ring = ui.color("separator")
    val stroke = pxOf(1.5f).toFloat().coerceAtLeast(2f)
    for ((i, w) in items.withIndex()) {
        if (w.status != Weather.Status.OK) continue
        val id = "w$i"
        mapItems[id] = w
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = size / 2f
        p.style = Paint.Style.FILL; p.color = bg
        cv.drawCircle(r, r, r - 1, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = stroke; p.color = w.warning?.let { warningColor(it.level) } ?: ring
        cv.drawCircle(r, r, r - stroke / 2f, p)
        val inner = (size * 0.7f).toInt()
        cv.drawBitmap(icon(w, inner), (size - inner) / 2f, (size - inner) / 2f, null)
        newKav.markerAbove(id, w.point.lat, w.point.lon, bmp, 26f)
    }
}

/**
 * Lays a view out right to left in Hebrew and left to right in English, whatever its window says: Kav's sheets open in
 * a window of their own that lays out left to right even in Hebrew (seen on Dec 5, 2026), which put the icon and the
 * rows on the wrong side.
 */
fun WeatherExtension.direct(v: View) {
    v.layoutDirection = if (hebrew) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
}

/** A tile's words for the weather: IMS's own when they're short ("Partly cloudy"), else the kind's ("Rain"). */
fun WeatherExtension.shortDesc(w: Weather): String = desc(w).takeIf { it.length <= 14 } ?: kindLabel(kindOf(w))

/** dp to px, for Kav's sizes. */
fun WeatherExtension.pxOf(dp: Float): Int = (dp * kav.context().resources.displayMetrics.density).toInt()

// ---------------- The stop board row ----------------

/**
 * One card at the top of a stop's departures (under its buttons): the weather there now, the next rain worth
 * mentioning in the coming 6 hours, and an IMS warning if one holds. The stop's place comes from Kav's own
 * timetable; with none (an extension's stop, no timetable yet) there's no card at all. Kav's board puts views only 4 dp
 * (gap1) from the screen's edges, but its own cards above sit 16 dp (gap4) in, so the card gets the difference on each
 * side to line up with them. It stays hidden until there's something to show, and a tap anywhere on it opens the
 * details.
 */
class StopRow(private val ext: WeatherExtension, private val c: Context, private val about: JSONObject) {

    private fun t(en: String, he: String) = ext.t(en, he)

    fun view(): View {
        val ui = ext.kav.ui()
        val content = TapRow(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val card = ui.card(c, content)
        val side = ext.pxOf(ui.dp("gap4") - ui.dp("gap1"))
        val frame = FrameLayout(c).apply { setPadding(side, 0, side, 0); visibility = View.GONE; addView(card); tag = Pair(card, content) }
        ext.direct(frame)
        val ref = about.optString("stop")
        if (!ref.startsWith("il.mot/gtfs/stop/")) return frame
        val code = ref.substringAfterLast('/').toIntOrNull() ?: return frame
        val stopName = about.optString("name").takeIf { it.isNotEmpty() && it != "null" } ?: ""
        load(frame, card, content, code, stopName)
        return frame
    }

    /**
     * Fills the card, or leaves it hidden. While IMS can't be reached it stays hidden and fills in by itself once IMS
     * can be reached.
     */
    private fun load(frame: View, card: View, content: TapRow, code: Int, stopName: String, tries: Int = 0) {
        // Built from the extension and the stop alone, never this card's views or screen, so waiting can't keep them.
        val e = ext
        val ab = about
        fun waitForIms() = e.retryWhenBack(frame) { v ->
            val parts = v.tag as Pair<*, *>
            StopRow(e, v.context, ab).load(v, parts.first as View, parts.second as TapRow, code, stopName)
        }
        ext.cardPool.execute {
            try {
                val st = ext.bridge.stop(code)
                if (st == null) {
                    // Opened before Kav's timetable has loaded: asked again in a moment, while the board shows. A stop the
                    // timetable doesn't know stays without a card.
                    if (!ext.bridge.timetableReady() && tries < 60) ext.main.postDelayed({
                        if (frame.isAttachedToWindow) load(frame, card, content, code, stopName, tries + 1)
                    }, 2_000)
                    return@execute
                }
                val pt = Pair(st.lat, st.lon)
                val city = ext.nearestCity(pt.first, pt.second)
                if (city == null) {
                    if (!ext.placesKnown) { waitForIms(); ext.main.post { offline(frame, card, content) } }
                    return@execute
                }
                val now = System.currentTimeMillis() / 1000
                val point = WeatherExtension.RoutePoint(city, stopName, now, pt.first, pt.second, st.town)
                val w = ext.withWarnings(ext.weatherFor(point))
                if (w.status == Weather.Status.NETWORK) waitForIms() else ext.doneWaiting(frame)
                if (w.status == Weather.Status.NETWORK && w.warning == null) { ext.main.post { offline(frame, card, content) }; return@execute }
                if (w.status != Weather.Status.OK && w.warning == null) return@execute
                val rain = nextRain(city, now)
                ext.main.post {
                    try { fill(frame, card, content, w, rain) } catch (e: Exception) { ext.kav.log("stop row view: $e") }
                }
            } catch (e: Exception) {
                ext.kav.log("stop row: $e")
                if (tries < 3) ext.main.postDelayed({ if (frame.isAttachedToWindow) load(frame, card, content, code, stopName, tries + 1) }, 3_000)
            }
        }
    }

    /** The first hour within 6 hours whose rain chance reaches the rider's threshold: (time, chance), or null. None while Rain is off. */
    private fun nextRain(city: IMS.City, now: Long): Pair<Long, Int>? {
        if (!ext.kinds.isEnabled(Kind.RAIN.id)) return null
        val f = ext.forecast(city.lid) ?: return null
        for ((at, h) in f.hours) {
            if (at < now - 1800) continue
            if (at > now + 6 * 3600) break
            val chance = h.optString("rain_chance").toIntOrNull() ?: continue
            if (chance >= ext.units.rainMin) return Pair(at, chance)
        }
        return null
    }

    /** IMS can't be reached: says so, and why it may be, in Kav's regular colors; filled in by itself once it can. */
    private fun offline(frame: View, card: View, row: TapRow) {
        row.removeAllViews()
        for (v in listOf(card, row)) { v.setOnClickListener(null); v.isClickable = false }
        val texts = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(ext.words(c, t("No connection to IMS", "אין חיבור לשירות המטאורולוגי"), "subhead"))
        texts.addView(ext.words(c, t("If you're using a VPN, IMS may be blocking it.", "אם מופעל אצלכם VPN, ייתכן שהשירות המטאורולוגי חוסם אותו."),
            "caption", "textSecondary"))
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        frame.visibility = View.VISIBLE
        ext.redraw(row)
    }

    private fun fill(frame: View, card: View, row: TapRow, w: Weather, rain: Pair<Long, Int>?) {
        row.removeAllViews()
        if (w.status == Weather.Status.OK) {
            row.addView(ImageView(c).apply {
                setImageBitmap(ext.icon(w, ext.pxOf(26f)))
                contentDescription = ext.desc(w)
                setPaddingRelative(0, 0, ext.pxOf(10f), 0)
            })
        }
        val texts = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        if (w.status == Weather.Status.OK) {
            val d = ext.desc(w).let { if (ext.hebrew) it else it.replaceFirstChar { ch -> ch.lowercaseChar() } }
            texts.addView(ext.words(c, t("Now ${ext.tempText(w)}, $d", "עכשיו ${ext.tempText(w)}, $d"), "subhead", weight = 600))
            if (rain != null) {
                val at = if (rain.first <= System.currentTimeMillis() / 1000 + 1800) t("now", "עכשיו")
                         else t("at ${ext.clock(rain.first)}", "ב־${ext.clock(rain.first)}")
                texts.addView(ext.words(c, ext.rainText(rain.second) + " " + at, "caption", "textSecondary"))
            }
        }
        w.warning?.let { wa ->
            texts.addView(ext.words(c, ext.warningShort(wa), "caption", weight = 600, lines = 2).apply { setTextColor(ext.warningColor(wa.level)) })
        }
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (w.status == Weather.Status.OK || w.warning != null) {
            // The whole card opens the details: its padding (the card) and everything inside it (the row).
            for (v in listOf(card, row)) {
                v.isClickable = true
                v.setOnClickListener { Detail(ext).show(w, c) }
            }
            card.isFocusable = true
        }
        frame.visibility = View.VISIBLE
        ext.redraw(row)
    }
}

// ---------------- The weather page ----------------

/**
 * Kav's own sheet over the screen with one place's weather: when, the weather now, a short row for each IMS warning (a
 * tap opens its whole text, as they can be very long), and small boxes for the rest of what IMS gave. What it didn't give
 * isn't there. Main thread.
 */
class Detail(private val ext: WeatherExtension) {

    private fun t(en: String, he: String) = ext.t(en, he)

    fun show(w: Weather, c: Context) {
        val ui = ext.kav.ui()
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val ok = w.status == Weather.Status.OK
        fun gap(name: String) = ext.pxOf(ui.dp(name))
        fun add(v: View, top: Int = 0) = box.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = top })
        fun small(s: String, top: Int = 0) = add(ext.words(c, s, "caption", "textSecondary"), top)

        small(ext.dayLabel(w.point.time) + ", " + ext.clock(w.point.time))
        ext.stopLine(w)?.let { small(t("Stop: ", "תחנה: ") + it) }
        if (ok) ext.forecastPlace(w)?.let { small(ext.forecastForText(it)) }
        // An older forecast, kept because IMS can't be reached now.
        if (ok) ext.staleText(w)?.let { old ->
            if (ext.hadFailure) add(ext.words(c, t("No connection to IMS", "אין חיבור לשירות המטאורולוגי"), "subhead"), gap("gap2"))
            small(old)
        }
        if (ok) {
            val head = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            head.addView(ImageView(c).apply {
                setImageBitmap(ext.icon(w, ext.pxOf(36f)))
                setPaddingRelative(0, 0, ext.pxOf(8f), 0)
            })
            head.addView(ext.words(c, ext.tempText(w), "largeTitle").apply { setPaddingRelative(0, 0, ext.pxOf(12f), 0) })
            head.addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                addView(ext.words(c, ext.desc(w), "subhead", "textSecondary"))
                w.feelsC?.let { addView(ext.words(c, t("Feels like ${ext.temp(it)}", "טמפרטורה מורגשת ${ext.temp(it)}"), "subhead", "textSecondary")) }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            add(head, gap("gap2"))
        }
        if (w.daily) small(t("The hourly forecast isn't out yet, so this is the day's forecast.",
            "התחזית לפי שעות עוד לא פורסמה, אז זו התחזית ליום כולו."), gap("gap2"))
        if (w.warnings.isNotEmpty()) add(ext.rowsCard(c, w.warnings.map { warningRow(it, c) }), gap("gap3"))
        if (ok) boxes(w, c)?.let { add(it, gap("gap3")) }
        small(t("From IMS (ims.gov.il)", "מהשירות המטאורולוגי (ims.gov.il)"), gap("gap3"))

        box.setPadding(0, 0, 0, gap("gap4"))
        // Kav's sheet is as tall as its content up to the screen; a longer one (an open warning) scrolls inside it.
        val scroll = ScrollView(c).apply { addView(box); isVerticalScrollBarEnabled = false }
        ext.direct(scroll)
        ui.sheet(c, ext.townTitle(w), scroll)
    }

    /** "Flooding", "Yellow warning, until 22:00"; a tap opens and closes the whole text under it. */
    private fun warningRow(wa: IMS.Warning, c: Context): View {
        val ui = ext.kav.ui()
        val color = ext.warningColor(wa.level)
        val side = ext.pxOf(14f)
        val full = ext.words(c, wa.text(ext.hebrew), "subhead").apply {
            setPadding(side, 0, side, ext.pxOf(12f))
            visibility = View.GONE
        }
        val arrow = Chevron(c, ui.color("textTertiary"))
        val head = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(side, ext.pxOf(11f), side, ext.pxOf(11f))
            addView(ext.warningSign(c, color, 20f))
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                addView(ext.words(c, ext.warningTitle(wa), "subhead", weight = 600).apply { setTextColor(color) })
                addView(ext.words(c, ext.warningLevelText(wa), "caption", "textSecondary"))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = ext.pxOf(10f); marginEnd = ext.pxOf(10f) })
            addView(arrow, LinearLayout.LayoutParams(ext.pxOf(18f), ext.pxOf(18f)))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val open = full.visibility != View.VISIBLE
                full.visibility = if (open) View.VISIBLE else View.GONE
                arrow.rotation = if (open) 180f else 0f
            }
        }
        return LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; addView(head); addView(full) }
    }

    /** The arrow at a warning's end: down while its text is closed, up while it's open. */
    private class Chevron(c: Context, color: Int) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        override fun onDraw(cv: Canvas) {
            val d = width / 24f
            p.strokeWidth = 2.2f * d
            cv.drawPath(Path().apply { moveTo(6f * d, 9f * d); lineTo(12f * d, 15f * d); lineTo(18f * d, 9f * d) }, p)
        }
    }

    /** What else IMS gave, two small boxes a row; null when it gave nothing else. */
    private fun boxes(w: Weather, c: Context): View? {
        val ui = ext.kav.ui()
        val facts = ArrayList<Pair<String, String>>()
        fun fact(label: String, value: String?) { if (!value.isNullOrEmpty()) facts.add(label to value) }
        if (!w.daily) {
            fact(t("Rain chance", "סיכוי לגשם"), w.rainChance?.let { p -> "$p%" + (w.rainMm?.let { " · " + ext.millimetres(it) } ?: "") })
            fact(t("Wind", "רוח"), w.windKmh?.let { k ->
                val dir = IMS.windDirectionName(w.windDir, ext.hebrew)
                if (dir.isEmpty()) ext.speed(k) else "${ext.speed(k)}, $dir"
            })
            fact(t("Gusts", "משבי רוח"), w.gustKmh?.let { ext.speed(it) })
            fact(t("Humidity", "לחות"), w.humidity?.let { "$it%" })
            // At night it's 0: nothing to say.
            fact(t("UV index", "מדד קרינת UV"), w.uv.takeIf { it != "0" })
        } else {
            fact(t("Max UV (day)", "קרינת UV מרבית (יומית)"), w.uvMax)
        }
        if (facts.isEmpty()) return null
        val gap = ext.pxOf(ui.dp("gap2"))
        return LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            facts.chunked(2).forEachIndexed { i, pair ->
                addView(LinearLayout(c).apply {
                    orientation = LinearLayout.HORIZONTAL
                    for (j in 0..1) addView(pair.getOrNull(j)?.let { factBox(it.first, it.second, c) } ?: View(c),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { if (j == 1) marginStart = gap })
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (i > 0) topMargin = gap })
            }
        }
    }

    private fun factBox(label: String, value: String, c: Context): View = LinearLayout(c).apply {
        val ui = ext.kav.ui()
        orientation = LinearLayout.VERTICAL
        setPadding(ext.pxOf(12f), ext.pxOf(10f), ext.pxOf(12f), ext.pxOf(10f))
        background = GradientDrawable().apply {
            cornerRadius = ui.dp("rTile") * c.resources.displayMetrics.density
            setColor(ui.color("fill"))
        }
        addView(ext.words(c, label, "caption", "textSecondary"))
        addView(ext.words(c, value, "subhead", weight = 600))
    }
}
