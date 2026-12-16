package yair.myjourneys

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/**
 * The rider's rides as a drawing: each road once, wider the more it was ridden, over the sea and the lakes or over Kav's
 * own map (KavMap). Drawn by My Journeys itself, so nothing about the trips is asked of any map server.
 *
 * safe: for a picture to share. The ends of every road near where a trip began or ended are left out.
 */
internal class RouteDrawing(trips: List<Trip>, private val he: Boolean, private val safe: Boolean = false) {
    class Colors(val land: Int, val water: Int, val shore: Int, val route: (Mode) -> Int, val text: Int, val halo: Int)

    private class Road(val path: Path, val mode: Mode, val times: Int, val known: Boolean)
    private class Label(val name: String, val x: Float, val y: Float, val times: Int)

    private val roads: List<Road>
    private val labels: List<Label>
    private val ends = ArrayList<FloatArray>()
    val bounds = RectF()
    val empty get() = roads.isEmpty() && labels.isEmpty()

    init {
        var any = false
        fun grow(x: Float, y: Float) { if (any) bounds.union(x, y) else { bounds.set(x, y, x, y); any = true } }
        class Key(val mode: Mode, val known: Boolean, val line: DoubleArray) { var n = 0 }
        val by = LinkedHashMap<String, Key>()
        for (t in trips) for ((i, r) in t.rides.withIndex()) {
            // A ride abroad counts, but would shrink Israel to a dot.
            if (abroad(r.from) || abroad(r.to)) continue
            val trim = (if (i == 0) 1 else 0) + (if (i == t.rides.lastIndex) 2 else 0)
            val id = r.road.ifEmpty { if (r.from.located && r.to.located) "${r.from.lat},${r.from.lon},${r.to.lat},${r.to.lon}" else continue } + "|" + (if (safe) trim else 0)
            val k = by.getOrPut(id) {
                var p = if (r.road.isNotEmpty()) Geo.decode(r.road) else doubleArrayOf(r.from.lat, r.from.lon, r.to.lat, r.to.lon)
                if (safe) { val m = Geo.length(p); p = Geo.cut(p, if (trim and 1 != 0) HIDE_M else 0.0, if (trim and 2 != 0) m - HIDE_M else m) }
                Key(r.mode, r.road.isNotEmpty(), p)
            }
            k.n++
        }
        roads = by.values.filter { it.line.size >= 4 }.map { k ->
            val p = Path()
            val l = k.line
            p.moveTo(x(l[1]), y(l[0])); grow(x(l[1]), y(l[0]))
            if (!k.known && l.size == 4) {
                // Only its two ends are known: a gentle arc, never mistaken for a road.
                val ax = x(l[1]); val ay = y(l[0]); val bx = x(l[3]); val by2 = y(l[2])
                p.quadTo((ax + bx) / 2 + (by2 - ay) * .16f, (ay + by2) / 2 - (bx - ax) * .16f, bx, by2); grow(bx, by2)
            } else for (i in 2 until l.size step 2) { p.lineTo(x(l[i + 1]), y(l[i])); grow(x(l[i + 1]), y(l[i])) }
            Road(p, k.mode, k.n, k.known)
        }.sortedBy { it.times }
        if (!safe) for (t in trips) if (t.rides.isEmpty()) for (p in listOf(t.from, t.to)) if (p.located && !abroad(p)) { ends += floatArrayOf(x(p.lon), y(p.lat)); grow(x(p.lon), y(p.lat)) }
        val towns = HashMap<Int, Int>()
        for (t in trips) for (c in (listOf(t.from, t.to) + t.rides.flatMap { listOf(it.from, it.to) }).map { it.town }.toSet()) if (c > 0) towns.merge(c, 1, Int::plus)
        labels = towns.entries.sortedByDescending { it.value }.mapNotNull { (c, n) -> Towns.get(c)?.let { Label(Towns.name(c, he), x(it.lon), y(it.lat), n) } }
        if (!any) labels.forEach { grow(it.x, it.y) }
        // Never closer than about 5 km across.
        val least = .05f * K
        if (bounds.width() < least) bounds.inset((bounds.width() - least) / 2, 0f)
        if (bounds.height() < least) bounds.inset(0f, (bounds.height() - least) / 2)
    }

    /** The drawing's own units to a place on the canvas: all of it in view, inside pad. */
    fun fit(into: RectF, pad: Float): Matrix {
        val s = min((into.width() - 2 * pad) / bounds.width(), (into.height() - 2 * pad) / bounds.height())
        return Matrix().apply {
            setTranslate(-bounds.centerX(), -bounds.centerY()); postScale(s, s); postTranslate(into.centerX(), into.centerY())
        }
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val piece = Path()

    /** Everything as it lies under one matrix, worked out once: the same paths are drawn frame after frame. */
    private class Laid(val m: Matrix, val water: List<Path>, val roads: List<Path>, val measures: List<PathMeasure>)
    private var laid: Laid? = null
    private fun lay(m: Matrix): Laid = laid?.takeIf { it.m == m } ?: run {
        fun put(p: Path) = Path().also { p.transform(m, it) }
        val r = roads.map { put(it.path) }
        Laid(Matrix(m), WATER.map(::put), r, r.map { PathMeasure(it, false) }).also { laid = it }
    }

    /** u: the canvas's dp. progress: 0 to 1, the roads growing in, the least ridden first. labelled: town names. */
    fun draw(c: Canvas, area: RectF, m: Matrix, u: Float, colors: Colors, progress: Float = 1f, labelled: Boolean = true, names: Int = 7, over: Boolean = false) {
        c.save()
        c.clipRect(area)
        val laid = lay(m)
        // over: another map is there already.
        if (!over) {
            c.drawColor(colors.land)
            for (w in laid.water) {
                paint.style = Paint.Style.FILL; paint.color = colors.water; c.drawPath(w, paint)
                paint.style = Paint.Style.STROKE; paint.color = colors.shore; paint.strokeWidth = u; c.drawPath(w, paint)
            }
        }
        paint.style = Paint.Style.STROKE
        val most = max(1, roads.maxOfOrNull { it.times } ?: 1)
        roads.forEachIndexed { i, r ->
            val from = if (roads.size < 2) 0f else i.toFloat() / roads.size * .65f
            val p = ((progress - from) / .35f).coerceIn(0f, 1f)
            if (p <= 0f) return@forEachIndexed
            val part = if (p >= 1f) laid.roads[i] else piece.also { it.rewind(); laid.measures[i].let { l -> l.getSegment(0f, l.length * ease(p), it, true) } }
            val heavy = if (most == 1) .4f else (ln(r.times.toFloat()) / ln(most.toFloat()))
            val width = u * (1.6f + 2f * heavy)
            val color = colors.route(r.mode)
            if (r.known) { paint.color = color.alpha(.16f); paint.strokeWidth = width * 2.6f; c.drawPath(part, paint) }
            paint.pathEffect = if (r.known) null else DashPathEffect(floatArrayOf(u * 1f, u * 5f), 0f)
            paint.color = color.alpha(if (r.known) .72f + .28f * heavy else .85f); paint.strokeWidth = width
            c.drawPath(part, paint)
            paint.pathEffect = null
        }
        paint.style = Paint.Style.FILL
        val xy = FloatArray(2)
        for (e in ends) { m.mapPoints(xy, e); paint.color = colors.route(Mode.OTHER).alpha(.25f * progress); c.drawCircle(xy[0], xy[1], u * 7, paint); paint.color = colors.route(Mode.OTHER).alpha(progress); c.drawCircle(xy[0], xy[1], u * 2.6f, paint) }
        if (labelled && progress > .6f) labels(c, area, m, u, colors, ((progress - .6f) / .4f).coerceIn(0f, 1f), names)
        c.restore()
    }

    private fun labels(c: Canvas, area: RectF, m: Matrix, u: Float, colors: Colors, a: Float, most: Int) {
        val taken = ArrayList<RectF>()
        val xy = FloatArray(2)
        paint.textSize = u * 12.5f; paint.typeface = Type.of(700); paint.textAlign = Paint.Align.CENTER
        for (l in labels) {
            if (taken.size >= most) break
            m.mapPoints(xy, floatArrayOf(l.x, l.y))
            val w = paint.measureText(l.name)
            val r = RectF(xy[0] - w / 2 - u * 4, xy[1] - u * 20, xy[0] + w / 2 + u * 4, xy[1] + u * 4)
            if (r.left < area.left + u * 3 || r.right > area.right - u * 3 || r.top < area.top + u * 3 || r.bottom > area.bottom - u * 3) continue
            if (taken.any { RectF.intersects(it, r) }) continue
            taken += r
            paint.style = Paint.Style.STROKE; paint.strokeWidth = u * 3.5f; paint.color = colors.halo.alpha(a * .85f)
            c.drawText(l.name, xy[0], xy[1] - u * 7, paint)
            paint.style = Paint.Style.FILL; paint.color = colors.text.alpha(a)
            c.drawText(l.name, xy[0], xy[1] - u * 7, paint)
            paint.color = colors.halo.alpha(a); c.drawCircle(xy[0], xy[1], u * 3.6f, paint)
            paint.color = colors.text.alpha(a); c.drawCircle(xy[0], xy[1], u * 2.2f, paint)
        }
    }

    companion object {
        private const val K = 1000f
        fun abroad(p: Place) = p.located && !Geo.home(p.lat, p.lon)
        /** What's left out at each end of a shared trip. */
        const val HIDE_M = 800.0
        /** The whole world's width in these units, and a place in it, 0 to 1 across and down, as web maps count. */
        const val WORLD = 360.0 * K
        fun across(x: Float) = (x / K + 35.0 + 180.0) / 360.0
        fun down(y: Float) = (180.0 - (MID - y / K)) / 360.0
        /** A longitude (across) or a latitude in these units. */
        fun unit(deg: Double, across: Boolean) = if (across) x(deg) else y(deg.coerceIn(-85.0, 85.0))
        fun unitX(f: Double) = ((f * 360.0 - 215.0) * K).toFloat()
        fun unitY(f: Double) = ((MID - 180.0 + 360.0 * f) * K).toFloat()
        private fun x(lon: Double) = ((lon - 35.0) * K).toFloat()
        private fun merc(lat: Double) = Math.toDegrees(ln(tan(Math.PI / 4 + Math.toRadians(lat) / 2)))
        private val MID = merc(32.0)
        private fun y(lat: Double) = ((MID - merc(lat)) * K).toFloat()
        val WATER: List<Path> by lazy {
            Water.SHAPES.map { s -> Path().apply { for (i in s.indices step 2) if (i == 0) moveTo(x(s[1]), y(s[0])) else lineTo(x(s[i + 1]), y(s[i])); close() } }
        }
        /** From Eilat to Metula, in these units. */
        val ISRAEL by lazy { RectF(x(34.2), y(33.4), x(35.95), y(29.45)) }
        fun ease(t: Float): Float { val p = 1 - t.coerceIn(0f, 1f); return 1 - p * p * p }
        fun colors(l: Look) = Colors(
            land = if (l.light) 0xFFECECE7.toInt() else Look.mix(l.surface, 0xFF000000.toInt(), .28f),
            water = if (l.light) 0xFFD5DEE4.toInt() else Look.mix(l.surface, 0xFF1C3A55.toInt(), .42f),
            shore = if (l.light) 0xFFC3CED6.toInt() else 0x24FFFFFF,
            route = l::mode, text = l.text, halo = if (l.light) 0xFFFFFFFF.toInt() else l.bg)
    }
}

/**
 * The drawing as a view. It's drawn off the main thread into a picture, which then fades in, so however many rides there
 * are the page it's on stays quick. explore: moved and zoomed with the fingers: the picture follows them, and is drawn
 * again, sharp, when they rest. streets: every street under it, for one trip.
 */
internal class RouteMap(private val look: Look, private val trips: List<Trip>, private val explore: Boolean = false, private val small: Boolean = false, private val streets: Boolean = false,
    made: RouteDrawing? = null) : View(look.c) {
    private val colors = RouteDrawing.colors(look)
    @Volatile private var turn = 0
    @Volatile private var drawing: RouteDrawing? = made
    private var m = Matrix()
    private var fitted = false
    private var least = 1f
    private class Picture(val b: Bitmap, val m: Matrix, val ox: Float, val oy: Float, val real: Boolean)
    private var picture: Picture? = null
    private var fade = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val come = android.animation.ValueAnimator.ofFloat(0f, 1f).apply { duration = 260; addUpdateListener { fade = it.animatedValue as Float; invalidate() } }
    private val sharpen = Runnable { render() }

    init { contentDescription = look.t.t("A map of your rides", "מפה של הנסיעות שלכם") }

    override fun onDetachedFromWindow() { turn++; come.cancel(); removeCallbacks(sharpen); super.onDetachedFromWindow() }
    fun still() { come.cancel(); fade = 1f; if (width > 0) { turn++; draw(width, height, if (fitted) Matrix(m) else null)?.let(::show); come.cancel(); fade = 1f } }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { fitted = false; render() }

    private fun render() {
        val w = width; val h = height
        if (w <= 0 || h <= 0) return
        val mine = ++turn
        val at = if (fitted) Matrix(m) else null
        pen.execute {
            val p = try { if (mine == turn) draw(w, h, at) else null } catch (e: Throwable) { null }
            if (p != null) post { if (mine == turn) show(p) }
        }
    }

    private fun draw(w: Int, h: Int, at: Matrix?): Picture? {
        val d = drawing ?: RouteDrawing(trips, look.t.heStops).also { drawing = it }
        val size = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val place = at ?: d.fit(size, look.dp(if (small) 10f else if (explore) 40f else 26f))
        // Room around an explored map, to move into before it's drawn again.
        val ox = if (explore) w * .25f else 0f; val oy = if (explore) h * .2f else 0f
        val b = Bitmap.createBitmap((w + 2 * ox).toInt(), (h + 2 * oy).toInt(), if (explore) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val u = resources.displayMetrics.density
        val here = Matrix(place).apply { postTranslate(ox, oy) }
        val area = RectF(0f, 0f, b.width.toFloat(), b.height.toFloat())
        val scale = FloatArray(9).also { place.getValues(it) }[Matrix.MSCALE_X]
        // Looked at closely, every street helps; from far only the main roads do.
        val near = streets || explore && scale * RouteDrawing.WORLD / u / 512 > 1 shl 11
        val mine = turn
        val real = !small && KavMap.draw(look.c, c, area, here, u, colors, look.light, near) { mine != turn }
        // The rider moved on meanwhile: this one is of no use any more.
        if (mine != turn) return null
        d.draw(c, area, here, u * (if (small) .7f else 1f), colors, 1f, labelled = !small, names = if (explore) 40 else 7, over = real)
        return Picture(b, place, ox, oy, real)
    }

    private fun show(p: Picture) {
        val first = picture == null
        picture = p
        if (!fitted) { m = Matrix(p.m); fitted = true; least = minOf(scale() * .5f, country()); if (explore) behind() }
        if (first) come.start() else invalidate()
    }

    /** The scale at which all of Israel is on the screen. */
    private fun country() = RouteDrawing.ISRAEL.let { minOf(width / it.width(), height / it.height()) } * .92f

    /**
     * The whole country, once and roughly, under the sharp picture: moving or zooming out always shows a map, never an
     * empty edge, until the sharp one catches up.
     */
    private var behind: Picture? = null
    private fun behind() {
        val w = width; val h = height
        pen.execute {
            try {
                val all = RectF(RouteDrawing.ISRAEL).apply { drawing?.bounds?.let { union(it) }; inset(-width() * .9f, -height() * .35f) }
                val b = Bitmap.createBitmap(900, (900 * all.height() / all.width()).toInt().coerceIn(300, 2400), Bitmap.Config.RGB_565)
                val at = Matrix().apply { setRectToRect(all, RectF(0f, 0f, b.width.toFloat(), b.height.toFloat()), Matrix.ScaleToFit.CENTER) }
                val c = Canvas(b); val area = RectF(0f, 0f, b.width.toFloat(), b.height.toFloat())
                val real = KavMap.draw(look.c, c, area, at, 1f, colors, look.light, false) { w != width || !isAttachedToWindow }
                RouteDrawing(trips, look.t.heStops).draw(c, area, at, 1f, colors, 1f, labelled = false, over = real)
                post { behind = Picture(b, at, 0f, 0f, real); invalidate() }
            } catch (e: Throwable) { /* Only the edges go without. */ }
        }
    }

    private fun scale() = FloatArray(9).also { m.getValues(it) }[Matrix.MSCALE_X]

    override fun onDraw(c: Canvas) {
        c.drawColor(colors.land)
        val p = picture ?: return
        paint.alpha = (fade * 255).toInt()
        fun put(p: Picture) {
            c.save()
            if (explore) c.concat(Matrix().also { p.m.invert(it); it.postConcat(m) })
            c.drawBitmap(p.b, -p.ox, -p.oy, paint)
            c.restore()
        }
        behind?.let(::put)
        put(p)
        if (p.real) {
            // Whose map it is, as its license asks.
            paint.color = look.third; paint.alpha = (fade * 255).toInt(); paint.textSize = look.dp(9f); paint.typeface = Type.of(400); paint.textAlign = if (look.rtl) Paint.Align.RIGHT else Paint.Align.LEFT
            c.drawText("© OpenStreetMap", if (look.rtl) width - look.dp(8f) else look.dp(8f), height - look.dp(if (explore) 22f else 7f), paint)
        }
    }

    private val pinch = ScaleGestureDetector(look.c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean { zoom(d.scaleFactor, d.focusX, d.focusY); return true }
    })
    private val move = GestureDetector(look.c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onScroll(a: MotionEvent?, b: MotionEvent, dx: Float, dy: Float): Boolean { m.postTranslate(-dx, -dy); moved(); return true }
        override fun onDoubleTap(e: MotionEvent): Boolean { zoom(2f, e.x, e.y); return true }
    })

    private fun zoom(by: Float, x: Float, y: Float) {
        val s = scale()
        val k = (s * by).coerceIn(least, least * 2000) / s
        m.postScale(k, k, x, y); moved()
    }

    private fun moved() { hold(); invalidate(); removeCallbacks(sharpen); postDelayed(sharpen, 160) }

    /** Anywhere in the country, with a little room around it: never off into nothing. */
    private fun hold() {
        val r = RectF(RouteDrawing.ISRAEL).apply { drawing?.bounds?.let { union(it) } }; m.mapRect(r)
        fun back(from: Float, to: Float, size: Float): Float {
            val room = size * .15f
            return if (to - from <= size) { if (from < 0) -from else if (to > size) size - to else 0f }
            else if (from > room) room - from else if (to < size - room) size - room - to else 0f
        }
        val dx = back(r.left, r.right, width.toFloat()); val dy = back(r.top, r.bottom, height.toFloat())
        m.postTranslate(dx, dy)
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!explore) return super.onTouchEvent(e)
        if (!fitted) return true
        pinch.onTouchEvent(e)
        if (!pinch.isInProgress) move.onTouchEvent(e)
        return true
    }

    companion object {
        private val pen: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "my-journeys-map").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
        /** Whether there's anything of these trips to put on a map. */
        fun worth(trips: List<Trip>) = trips.any { t -> t.from.town > 0 || t.to.town > 0 || t.to.located && !RouteDrawing.abroad(t.to) || t.rides.any { !RouteDrawing.abroad(it.from) && !RouteDrawing.abroad(it.to) && (it.road.isNotEmpty() || it.from.located && it.to.located) } }
    }
}
