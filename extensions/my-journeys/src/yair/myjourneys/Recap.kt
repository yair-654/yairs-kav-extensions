package yair.myjourneys

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * What a slide is drawn on: 360 units wide whatever the screen, so the same slide fits a phone and a picture to share.
 * t: seconds since the slide came. Everything starts from the side the language does.
 */
internal class Scene(val c: Canvas, w: Float, h: Float, val t: Float, val texts: Texts, val top: Float, val bottom: Float) {
    val k = w / 360f
    val high = h / k
    val rtl = texts.he
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pen = TextPaint(Paint.ANTI_ALIAS_FLAG)
    fun x(v: Float) = if (rtl) 360f - v else v

    /** 0 to 1, from a moment on, gently. */
    fun on(from: Float, over: Float = .7f) = RouteDrawing.ease((t - from) / over)

    /** One line of text, as large as asked or as fits. Returns its size. */
    fun line(s: String, x: Float, y: Float, size: Float, color: Int, weight: Int = 800, room: Float = 304f, align: Paint.Align = Paint.Align.LEFT, tight: Float = -.02f): Float {
        pen.typeface = Type.of(weight); pen.color = color; pen.letterSpacing = tight
        pen.textAlign = if (!rtl || align == Paint.Align.CENTER) align else if (align == Paint.Align.LEFT) Paint.Align.RIGHT else Paint.Align.LEFT
        pen.textSize = size
        val w = pen.measureText(s)
        if (w > room) pen.textSize = size * room / w
        c.drawText(s, x(x), y, pen)
        return pen.textSize
    }

    private fun layout(s: String, size: Float, color: Int, weight: Int, room: Float, lines: Int): StaticLayout {
        pen.typeface = Type.of(weight); pen.color = color; pen.letterSpacing = 0f; pen.textAlign = Paint.Align.LEFT; pen.textSize = size
        return StaticLayout.Builder.obtain(s, 0, s.length, pen, room.toInt()).setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false)
            .setTextDirection(if (rtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR).setLineSpacing(0f, if (size > 24f) .82f else .95f).setMaxLines(lines)
            .setEllipsize(android.text.TextUtils.TruncateAt.END).build()
    }

    /** Wrapped text from its top. Returns where it ends. */
    fun words(s: String, x: Float, y: Float, size: Float, color: Int, weight: Int = 600, room: Float = 304f, lines: Int = 4): Float {
        val l = layout(s, size, color, weight, room, lines)
        c.save(); c.translate(if (rtl) 360f - x - room.toInt() else x, y); l.draw(c); c.restore()
        return y + l.height
    }

    /** Something coming in from a moment on: fading, and rising a little. */
    inline fun come(from: Float, draw: () -> Unit) {
        val a = on(from)
        if (a <= 0f) return
        val n = if (a < 1f) c.saveLayerAlpha(0f, -60f, 360f, high + 60f, (a * 255).toInt()) else c.save()
        c.translate(0f, (1 - a) * 18f)
        draw()
        c.restoreToCount(n)
    }

    /** A thick route line through points (x, y, ...), bending as on a metro map, drawn up to progress. */
    fun route(color: Int, width: Float, progress: Float, vararg p: Float) {
        if (progress <= 0f) return
        val path = Path().apply { moveTo(x(p[0]), p[1]); for (i in 2 until p.size step 2) lineTo(x(p[i]), p[i + 1]) }
        val part = if (progress >= 1f) path else Path().also { PathMeasure(path, false).let { m -> m.getSegment(0f, m.length * progress, it, true) } }
        paint.style = Paint.Style.STROKE; paint.color = color; paint.strokeWidth = width; paint.strokeCap = Paint.Cap.ROUND; paint.strokeJoin = Paint.Join.ROUND
        paint.pathEffect = CornerPathEffect(width * 1.1f); c.drawPath(path.let { part }, paint); paint.pathEffect = null
    }

    fun dot(x: Float, y: Float, r: Float, fill: Int, ring: Int, wide: Float) {
        paint.style = Paint.Style.FILL; paint.color = fill; c.drawCircle(x(x), y, r, paint)
        paint.style = Paint.Style.STROKE; paint.color = ring; paint.strokeWidth = wide; c.drawCircle(x(x), y, r, paint)
    }

    fun block(l: Float, t: Float, r: Float, b: Float, radius: Float, color: Int) {
        paint.style = Paint.Style.FILL; paint.color = color
        c.drawRoundRect(if (rtl) RectF(360 - r, t, 360 - l, b) else RectF(l, t, r, b), radius, radius, paint)
    }

    /** A line's number on a plate, or the picture of the kind of ride. From its start corner. Returns its width. */
    fun plate(line: String, mode: Mode, x: Float, y: Float, high: Float, plate: Int, ink: Int, most: Float): Float {
        val sign = line.isBlank() || mode == Mode.TRAIN
        var size = high * .66f
        pen.typeface = Type.of(800); pen.letterSpacing = -.02f; pen.textSize = size
        val w = if (sign) high * 1.15f else max(high * 1.15f, min(most, pen.measureText(line) + high * .46f))
        if (!sign) { pen.textSize = size; val room = w - high * .36f; if (pen.measureText(line) > room) size *= room / pen.measureText(line) }
        block(x, y, x + w, y + high, high * .2f, plate)
        if (sign) { val s = high * .68f; Icon.draw(c, Icon.of(mode), x(x + w / 2) - s / 2, y + (high - s) / 2, s, ink) }
        else { pen.textSize = size; pen.textAlign = Paint.Align.CENTER; pen.color = ink; c.drawText(line, x(x + w / 2), y + high / 2 + size * .355f, pen) }
        return w
    }
}

/** One slide: its colors, what it says to a screen reader, how long it stays, and its drawing. still: from when on nothing in it moves. */
internal class Slide(val id: String, val bg: Int, val ink: Int, val say: String, val seconds: Float = 5.5f, val still: Float = 3.4f, val draw: Scene.() -> Unit)

/**
 * The recap of a period, as slides. Flat poster colors and thick route lines that run through them, as on a transit map.
 *
 * safe: for sharing. Places are said by their town only, and the map leaves out the ends of each trip.
 */
internal object Recap {
    /** Fewer trips than this don't make a recap. */
    const val LEAST = 3

    private const val NIGHT = 0xFF17141F.toInt(); private const val PAPER = 0xFFF7F4FF.toInt()
    private const val LILAC = 0xFFC8A8FF.toInt(); private const val LILAC2 = 0xFFB18CF2.toInt(); private const val LILAC3 = 0xFFDDC8FF.toInt()
    private const val CORAL = 0xFFFF8F6B.toInt(); private const val CORAL2 = 0xFFF2714A.toInt(); private const val CORAL3 = 0xFFFFB79E.toInt()
    private const val SUN = 0xFFFFD166.toInt(); private const val SUN2 = 0xFFF5B82E.toInt(); private const val SUN3 = 0xFFFFE5A6.toInt()
    private const val MINT = 0xFF8FE3CF.toInt(); private const val MINT2 = 0xFF62CDB4.toInt(); private const val MINT3 = 0xFFBFF2E5.toInt()
    private const val DEEP = 0xFF1D2B64.toInt(); private const val DEEP2 = 0xFF31459B.toInt(); private const val DEEP3 = 0xFF4A63C9.toInt()

    fun title(t: Texts, p: Period, today: LocalDate): String = when (p.kind) {
        Period.Kind.WEEK -> if (today in p) t.t("Your week", "השבוע שלכם") else t.t("Your week: ", "השבוע שלכם: ") + t.period(p, today)
        Period.Kind.MONTH -> t.t("Your ${t.month(p.start)}", "ה${t.month(p.start)} שלכם")
        Period.Kind.YEAR -> t.t("Your ${p.start.year}", "ה-${p.start.year} שלכם")
        Period.Kind.ALL -> t.t("Your journeys", "המסעות שלכם")
    }

    /** What kind of traveller the numbers make. Title, why, and its picture. */
    /** Who the rider was: of what fits, what they're most of all. Only one is ever shown. */
    fun traveller(t: Texts, s: Stats): Triple<String, String, Int> {
        val known = s.trips.filter { it.source != Source.SEARCH }
        fun of(n: Int, all: Int) = if (all == 0) 0.0 else n / all.toDouble()
        val early = of(known.count { at(it.dep).hour in 4..6 }, known.size)
        val late = of(known.count { at(it.dep).hour.let { h -> h >= 21 || h < 4 } }, known.size)
        // By rides, as the lines and the bars count them: one long train ride doesn't make a train fan.
        // Public transport only: a tremp is no kind of ride and no line.
        val rail = of(s.ridesBy[Mode.TRAIN] ?: 0, s.transit.size)
        val tram = of(s.ridesBy[Mode.LIGHT] ?: 0, s.transit.size)
        val top = s.topLines.singleOrNull()
        val loyal = if (s.transit.size >= 5) of(top?.times ?: 0, s.transit.size) else 0.0
        val changed = s.trips.filter { x -> x.rides.count { it.mode.transit } > 0 }.let { l -> of(l.count { it.changes > 0 }, l.size) }
        fun pct(x: Double) = "${(x * 100).roundToInt()}%"
        class Fit(val have: Double, val need: Double, val most: Double, val who: Triple<String, String, Int>) { /** How far past what it takes: 0 just there, 1 all the way. */ val by = (have - need) / (most - need) }
        return listOf(
            Fit(early, .35, 1.0, Triple(t.t("The early bird", "משכים קום"), t.t("${pct(early)} of your trips began before 7 in the morning.", "${pct(early)} מהנסיעות שלכם התחילו לפני 7 בבוקר."), Icon.CLOCK)),
            Fit(late, .3, 1.0, Triple(t.t("The night owl", "ציפור לילה"), t.t("${pct(late)} of your trips began after 9 in the evening.", "${pct(late)} מהנסיעות שלכם התחילו אחרי 9 בערב."), Icon.STAR)),
            Fit(rail, .5, 1.0, Triple(t.t("The train fan", "חובב רכבות"), t.t("${pct(rail)} of your rides were by train.", "${pct(rail)} מהנסיעות שלכם היו ברכבת."), Icon.TRAIN)),
            Fit(tram, .5, 1.0, Triple(t.t("The light rail fan", "חובב הרכבת הקלה"), t.t("${pct(tram)} of your rides were by light rail.", "${pct(tram)} מהנסיעות שלכם היו ברכבת הקלה."), Icon.TRAM)),
            Fit(s.newTowns.size.toDouble(), 4.0, 16.0, Triple(t.t("The explorer", "חוקר הארץ"), t.t("${s.newTowns.size} towns you'd never been to before, as far as My Journeys knows.", "${s.newTowns.size} יישובים שלא הייתם בהם קודם, לפי המסעות שלי."), Icon.PIN)),
            Fit(loyal, .45, 1.0, Triple(t.t("Loyal to one line", "נאמן לקו"), t.t("${pct(loyal)} of your rides were on line ${top?.line}.", "${pct(loyal)} מהנסיעות שלכם היו בקו ${t.iso(top?.line.orEmpty())}."), Icon.BUS)),
            Fit(changed, .5, 1.0, Triple(t.t("The transfer champion", "אלוף ההחלפות"), t.t("You changed lines on ${pct(changed)} of your trips.", "החלפתם קו ב-${pct(changed)} מהנסיעות."), Icon.ROAD)),
            Fit(s.towns.size.toDouble(), 8.0, 60.0, Triple(t.t("The explorer", "חוקר הארץ"), t.t("${t.towns(s.towns.size)}, and still going.", "${t.towns(s.towns.size)}, והיד עוד נטויה."), Icon.PIN)),
        ).filter { it.by >= 0 }.maxByOrNull { it.by }?.who
            ?: Triple(t.t("The steady traveler", "נוסע מתמיד"), t.t("${t.trips(s.trips.size)} on ${t.days(s.activeDays)}, one stop at a time.", "${t.trips(s.trips.size)} ב${t.days(s.activeDays).let { if (it.first().isDigit()) "-$it" else it }}, תחנה אחרי תחנה."), Icon.WALK)
    }

    fun slides(s: Stats, t: Texts, today: LocalDate, safe: Boolean): List<Slide> {
        val out = ArrayList<Slide>()
        val name = title(t, s.period, today)
        val going = today in s.period && s.period.kind != Period.Kind.ALL
        fun place(p: Stats.PlaceCount) = if (safe) t.town(p.town).ifBlank { t.t("Somewhere", "אי שם") } else t.stop(p.name, p.station).ifBlank { t.town(p.town) }
        val map = RouteDrawing(s.trips, t.heStops, safe)

        // The cover
        out += Slide("cover", NIGHT, PAPER, "$name. ${t.trips(s.trips.size)}", 3.6f) {
            val y = high * .60f
            route(LILAC, 26f, on(.0f, 1.6f), -20f, y + 150, 110f, y + 150, 250f, y + 10, 250f, y - 60, 400f, y - 210)
            route(CORAL, 26f, on(.15f, 1.6f), -20f, y + 184, 124f, y + 184, 284f, y + 24, 284f, y - 46, 400f, y - 162)
            route(SUN, 26f, on(.3f, 1.6f), -20f, y + 218, 138f, y + 218, 318f, y + 38, 318f, y - 32, 400f, y - 114)
            var under = high * .16f + 172f
            if (on(1.1f) > 0) { val r = 17f * on(1.1f); dot(267f, y - 6f, r, NIGHT, PAPER, 6f * on(1.1f)) }
            come(.25f) {
                val big = if (s.period.kind == Period.Kind.YEAR) "${s.period.start.year}" else null
                if (big != null) {
                    words(t.t("Your year", "השנה שלכם"), 28f, high * .16f, 30f, PAPER, 700)
                    line(big, 26f, high * .16f + 132f, 118f, LILAC, 800, 308f, tight = -.05f)
                } else under = words(name, 28f, high * .16f, 54f, PAPER, 800, lines = 3) + 30f
            }
            come(.7f) { line(if (going) t.t("so far", "עד עכשיו") else t.t("on the road", "בדרכים"), 28f, under, 22f, PAPER.alpha(.75f), 600) }
        }

        // How far
        if (s.metres >= 1000) out += Slide("far", LILAC, NIGHT, "${t.km(s.metres)}. ${Compare.like(t, s).orEmpty()}") {
            val p = on(.2f, 2.2f)
            route(LILAC3, 40f, p, -30f, high * .80f, 120f, high * .80f, 210f, high * .80f - 90, 400f, high * .80f - 90)
            route(LILAC2, 40f, p, -30f, high * .80f + 48, 140f, high * .80f + 48, 230f, high * .80f - 42, 400f, high * .80f - 42)
            come(0f) { words(t.t("You traveled", "עברתם"), 28f, high * .17f, 26f, NIGHT, 700) }
            come(.15f) {
                val part = on(.15f, 1.5f); val now = if (part >= 1f) s.metres else (s.metres * part.toDouble()).toLong()
                val size = line(if (s.metres < 9_950) t.kmNumber(now) else t.num(Math.round(now / 1000.0)), 26f, high * .17f + 138f, 112f, NIGHT, 800, 308f, tight = -.05f)
                line(t.t("kilometers", "קילומטרים"), 28f, high * .17f + 138f + size * .42f, 30f, NIGHT, 700)
            }
            var under = high * .17f + 226f
            Compare.like(t, s)?.let { l -> come(1.2f) { under = words(l, 28f, under, 21f, NIGHT.alpha(.85f), 600) + 8f } }
            if (s.about) come(1.4f) { line(t.estimates, 28f, under + 16f, 15f, NIGHT.alpha(.7f), 600, tight = 0f) }
        }

        // How long
        if (s.rideS >= 600) {
            val sit = s.waitS
            out += Slide("long", CORAL, 0xFF2B0F06.toInt(), t.t("${t.length(s.rideS)} on board", "${t.length(s.rideS)} בנסיעה")) {
                val ink = 0xFF2B0F06.toInt()
                // A clock whose hand runs the hours.
                val cx = 246f; val cy = high * .74f; val r = 124f
                paint.style = Paint.Style.FILL; paint.color = CORAL2; c.drawCircle(x(cx), cy, r, paint)
                val turn = on(.1f, 2f)
                paint.color = CORAL3; c.drawArc(RectF(x(cx) - r, cy - r, x(cx) + r, cy + r), -90f, min(360f, s.rideS / 3600f * 30f) * turn, true, paint)
                paint.color = CORAL2; c.drawCircle(x(cx), cy, r * .62f, paint)
                Icon.draw(c, Icon.CLOCK, x(cx) - 38, cy - 38, 76f, ink)
                val h = s.rideS / 3600; val m = s.rideS % 3600 / 60
                come(0f) { words(t.t("On board for", "ביליתם בנסיעות"), 28f, high * .15f, 26f, ink, 700) }
                come(.15f) {
                    if (h > 0) {
                        val size = line(t.num((h * on(.15f, 1.3f)).roundToInt()), 26f, high * .15f + 132f, 108f, ink, 800, 308f, tight = -.05f)
                        line((if (h == 1L) t.t("hour", "שעה") else t.t("hours", "שעות")) + if (m > 0 && h < 100) t.t(" and $m min", " ו-$m דק׳") else "", 28f, high * .15f + 132f + size * .42f, 28f, ink, 700)
                    } else { line("$m", 26f, high * .15f + 132f, 108f, ink, 800); line(t.t("minutes", "דקות"), 28f, high * .15f + 178f, 28f, ink, 700) }
                }
                if (sit >= 300) come(1f) { words(t.t("and ${t.length(sit)} waiting at stops", "ועוד ${t.length(sit)} בהמתנה בתחנות"), 28f, high * .15f + 204f, 20f, ink.alpha(.85f), 600) }
            }
        }

        // The map
        if (!map.empty) out += Slide("map", 0xFF0D1524.toInt(), 0xFFF2F6FF.toInt(), t.t("Your map: ${t.towns(s.towns.size)}", "המפה שלכם: ${t.towns(s.towns.size)}"), 7f, 3.8f) {
            val colors = RouteDrawing.Colors(0xFF0D1524.toInt(), 0xFF15304D.toInt(), 0xFF22466B.toInt(), { m -> when (m) { Mode.BUS -> LILAC; Mode.TRAIN -> MINT; Mode.LIGHT -> SUN; Mode.OTHER -> CORAL; Mode.TREMP -> 0xFFF2C4D8.toInt() } }, 0xFFF2F6FF.toInt(), 0xFF0D1524.toInt())
            val area = RectF(0f, 0f, 360f, high)
            map.draw(c, area, map.fit(RectF(0f, high * .24f, 360f, high * .88f), 34f), 1f, colors, (this.t / 3.6f).coerceIn(0f, 1f), names = 8)
            paint.style = Paint.Style.FILL
            paint.shader = android.graphics.LinearGradient(0f, 0f, 0f, high * .3f, 0xFF0D1524.toInt(), 0x000D1524, android.graphics.Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, 360f, high * .3f, paint); paint.shader = null
            come(0f) { words(t.t("You drew this", "את זה אתם ציירתם"), 28f, high * .125f, 34f, 0xFFF2F6FF.toInt(), 800) }
        }

        // The line: one ridden most, or two that tie. With three or more tied, or none ridden twice, there's no line of yours.
        val tops = s.topLines
        if (tops.isNotEmpty()) {
            val two = tops.size == 2
            val say = if (two) t.t("Your lines: ${tops[0].line} and ${tops[1].line}, ${t.times(tops[0].times)} each", "הקווים שלכם: ${tops[0].line} ו-${tops[1].line}, ${t.times(tops[0].times)} כל אחד")
                else t.t("Your line: ${tops[0].line}, ${t.times(tops[0].times)}", "הקו שלכם: ${tops[0].line}, ${t.times(tops[0].times)}")
            out += Slide("line", SUN, 0xFF2A1E00.toInt(), say) {
                val ink = 0xFF2A1E00.toInt()
                route(SUN2, 46f, on(.1f, 1.8f), 400f, high * .30f, 330f, high * .30f, 300f, high * .33f + 20f, 300f, high + 60)
                route(SUN3, 46f, on(.25f, 1.8f), 400f, high * .30f - 54, 300f, high * .30f - 54, 246f, high * .33f, 246f, high + 60)
                come(0f) { words(if (two) t.t("Your lines were", "הקווים שלכם היו") else t.t("Your line was", "הקו שלכם היה"), 28f, high * .15f, 26f, ink, 700) }
                come(.2f) {
                    if (two) {
                        val w = plate(tops[0].line, tops[0].mode, 28f, high * .15f + 50f, 96f, ink, SUN, 140f)
                        plate(tops[1].line, tops[1].mode, 28f + w + 16f, high * .15f + 50f, 96f, ink, SUN, 140f)
                        words(t.t("You got on each ${t.times(tops[0].times)}", "עליתם על כל אחד ${t.times(tops[0].times)}"), 28f, high * .15f + 168f, 25f, ink, 800)
                    } else {
                        val top = tops[0]
                        plate(top.line, top.mode, 28f, high * .15f + 50f, 124f, ink, SUN, 290f)
                        val y = words(t.t("You got on it ${t.times(top.times)}", "עליתם עליו ${t.times(top.times)}"), 28f, high * .15f + 192f, 25f, ink, 800)
                        if (top.metres > 0) words(t.km(top.metres.toLong()) + t.t(" together", " ביחד"), 28f, y + 4f, 18f, ink.alpha(.8f), 600)
                    }
                }
                s.lines.drop(tops.size).take(3).forEachIndexed { i, l -> come(1f + i * .18f) {
                    val y = high * .15f + 300f + i * 52f
                    val w = plate(l.line, l.mode, 28f, y, 40f, ink.alpha(.14f), ink, 110f)
                    line(t.times(l.times), 28f + w + 14f, y + 27f, 18f, ink, 700)
                } }
            }
        }

        // The places: a line with its stops
        val places = s.destinations.filter { place(it).isNotBlank() }.let { l -> if (!safe) l else l.groupBy { place(it) }.map { (_, g) -> Stats.PlaceCount("", g[0].town, g.sumOf { it.times }) }.sortedByDescending { it.times } }.let { l -> l.filter { it.times > 1 }.takeIf { it.size >= 3 } ?: l }.take(5)
        val back = places.size >= 3 && places.all { it.times > 1 }
        if (places.size >= 2) out += Slide("places", MINT, 0xFF05291F.toInt(), t.t("Where you went most: ", "לאן נסעתם הכי הרבה: ") + places.joinToString { place(it) }) {
            val ink = 0xFF05291F.toInt()
            val from = high * .34f; val step = min(if (places.size > 3) 88f else 112f, (high * .84f - from) / (places.size - 1).coerceAtLeast(2))
            route(MINT3, 22f, on(0f, 1.4f), 52f, from - 400f, 52f, from + step * (places.size - 1) + 8f)
            route(ink, 10f, on(.2f, 1.6f), 52f, from, 52f, from + step * (places.size - 1))
            come(0f) { words(if (back) t.t("Where you kept going back to", "לאן חזרתם שוב ושוב") else t.t("Where you went", "לאן נסעתם"), 28f, high * .13f, 31f, ink, 800, lines = 2) }
            places.forEachIndexed { i, p -> come(.4f + i * .2f) {
                val y = from + i * step
                dot(52f, y, if (i == 0) 15f else 10f, MINT, ink, if (i == 0) 7f else 5f)
                words(place(p), 86f, y - (if (i == 0) 25f else 20f), if (i > 0) 18f else if (place(p).length > 18) 19f else 24f, ink, if (i == 0) 800 else 700, 250f, 1)
                line(t.times(p.times), 86f, y + (if (i == 0) 24f else 20f), 15f, ink.alpha(.75f), 600, tight = 0f)
            } }
        }

        // When: the day with the most trips, or two that tie; with three or more tied, the week as it was, none picked out.
        val days = s.topWeekdays
        val day = days.singleOrNull()
        // The hours only of that day's own trips, when most of them fall in two hours.
        val peak = day?.let { s.peak(it) }
        if (s.trips.size >= 5 && s.activeDays >= 3) out += Slide("when", DEEP, 0xFFF2F4FF.toInt(), when (days.size) {
            1 -> t.t("Most trips on ${t.weekday(days[0])}", "הכי הרבה נסיעות ב${t.weekday(days[0])}")
            2 -> t.t("Most trips on ${t.weekday(days[0])} and ${t.weekday(days[1])}", "הכי הרבה נסיעות ב${t.weekday(days[0])} וב${t.weekday(days[1])}")
            else -> t.t("Trips spread across the week", "נסיעות לאורך כל השבוע")
        }) {
            val ink = 0xFFF2F4FF.toInt()
            var under = 0f
            val head = when (days.size) {
                1 -> if (day == 6) t.t("Saturday is your day", "שבת הוא היום שלכם") else t.t("${t.weekday(days[0])} is your day", "${t.weekday(days[0])} הוא היום שלכם")
                2 -> t.t("${t.weekday(days[0])} and ${t.weekday(days[1])} are your days", "${t.weekday(days[0])} ו${t.weekday(days[1])} הם הימים שלכם")
                else -> t.t("Spread across the week", "לאורך כל השבוע")
            }
            come(0f) { under = words(head, 28f, high * .14f, 42f, ink, 800, lines = 3) }
            if (peak != null) come(.5f) { words(t.t("and mostly between ${t.hour(peak)} and ${t.hour(peak + 2)}", "ובעיקר בין ${t.hour(peak)} ל-${t.hour(peak + 2)}"), 28f, under + 10f, 20f, ink.alpha(.8f), 600) }
            val base = high * .83f; val room = high * .34f
            val most = s.weekday.max().coerceAtLeast(1)
            for (i in 0..6) {
                val cx = 28f + 304f / 7 * (i + .5f)
                val hgt = max(30f, room * s.weekday[i] / most)
                val g = on(.2f + i * .07f, .9f)
                val lit = i in days
                block(cx - 17f, base - hgt * g, cx + 17f, base, 17f, if (lit) SUN else if (s.weekday[i] == 0) DEEP2.alpha(.5f) else DEEP3)
                if (s.weekday[i] > 0 && g > .8f) line("${s.weekday[i]}", cx, base - hgt + 22f, 14f, if (lit) 0xFF2A1E00.toInt() else ink, 800, 34f, Paint.Align.CENTER)
                line(t.weekdayShort(i), cx, base + 24f, 13f, ink.alpha(if (lit) 1f else .7f), 700, 40f, Paint.Align.CENTER, 0f)
            }
        }

        // The month as its days, or the year as its months
        if (s.period.kind == Period.Kind.MONTH && s.activeDays >= 3) out += Slide("days", 0xFFF6E9E1.toInt(), NIGHT, t.t("${t.days(s.activeDays)} with trips", "${t.days(s.activeDays)} עם נסיעות")) {
            var under = 0f
            come(0f) { under = words(t.t("${t.days(s.activeDays)} with trips", "${t.days(s.activeDays)} עם נסיעות"), 28f, high * .14f, 42f, NIGHT, 800, lines = 2) }
            if (s.streak > 2) come(.4f) { words(if (s.streak >= s.activeDays) t.t("All ${t.num(s.streak)} in a row", "כולם ברצף") else t.t("${t.num(s.streak)} of them in a row", "${t.num(s.streak)} מהם ברצף"), 28f, under + 6f, 20f, NIGHT.alpha(.75f), 600) }
            val most = (s.byDay.values.maxOrNull() ?: 1L).coerceAtLeast(1)
            val shift = s.period.start.dayOfWeek.value % 7
            val from = high * .36f; val cell = 304f / 7
            for (i in 0..6) line(t.weekdayLetter(i), 28f + cell * (i + .5f), from, 13f, NIGHT.alpha(.55f), 700, 40f, Paint.Align.CENTER, 0f)
            for (i in 0 until s.period.days) {
                val d = s.period.start.plusDays(i.toLong()); val at = i + shift
                val cx = 28f + cell * (at % 7 + .5f); val cy = from + 34f + (at / 7) * (cell + 4f)
                val n = s.tripsByDay[d] ?: 0
                if (n > 0) {
                    val r = (11f + 9.5f * sqrt((s.byDay[d] ?: 0).toFloat() / most)) * on(.3f + i * .03f, .5f)
                    paint.style = Paint.Style.FILL; paint.color = if (d == s.busiest) CORAL else LILAC; c.drawCircle(x(cx), cy, r, paint)
                }
                line("${i + 1}", cx, cy + 4.5f, 13f, if (n > 0) NIGHT else NIGHT.alpha(.35f), if (n > 0) 800 else 500, 40f, Paint.Align.CENTER, 0f)
            }
            s.busiest?.takeIf { (s.tripsByDay[it] ?: 0) > 1 }?.let { b -> come(1.6f) {
                val y = high * .36f + 34f + 5 * (cell + 4f) + 34f
                paint.style = Paint.Style.FILL; paint.color = CORAL; c.drawCircle(x(36f), y + 11f, 7f, paint)
                words(t.t("Busiest: ", "הכי עמוס: ") + t.shortDay(b) + ", " + t.trips(s.tripsByDay[b]!!), 52f, y, 17f, NIGHT, 700, 280f, 2)
            } }
        }
        if (s.period.kind == Period.Kind.YEAR) {
            val by = LongArray(12).also { for ((d, m) in s.byDay) it[d.monthValue - 1] += m }
            val most = by.max()
            // The biggest month, or two that tie; three or more tied pick none out.
            val bests = by.indices.filter { most > 0 && by[it] == most }.takeIf { it.size <= 2 }.orEmpty()
            fun m(i: Int) = t.month(LocalDate.of(2026, i + 1, 1))
            val head = when (bests.size) {
                1 -> t.t("${m(bests[0])} was your biggest month", "${m(bests[0])} היה החודש הגדול שלכם")
                2 -> t.t("${m(bests[0])} and ${m(bests[1])} were your biggest months", "${m(bests[0])} ו${m(bests[1])} היו החודשים הגדולים שלכם")
                else -> t.t("Your year, month by month", "השנה שלכם, חודש אחר חודש")
            }
            if (by.count { it > 0 } >= 2) out += Slide("months", 0xFFF6E9E1.toInt(), NIGHT, head) {
                come(0f) { words(head, 28f, high * .13f, 34f, NIGHT, 800, lines = 3) }
                val from = high * .35f; val step = (high * .84f - from) / 12
                for (i in 0..11) {
                    val y = from + i * step; val g = on(.2f + i * .06f, .9f)
                    line(t.shortMonth(LocalDate.of(2026, i + 1, 1)), 28f, y + step * .62f, 14f, NIGHT.alpha(if (i in bests) 1f else .65f), 700, 46f, tight = 0f)
                    if (by[i] > 0) {
                        val long = max(step * .74f, 190f * by[i] / most * g)
                        block(80f, y + step * .13f, 80f + long, y + step * .87f, step * .37f, if (i in bests) CORAL else LILAC)
                        if (g > .8f) line(if (s.measured) t.km(by[i]) else t.num(by[i]), 80f + long + 8f, y + step * .62f, 13f, NIGHT.alpha(.8f), 700, 76f, tight = 0f)
                    } else block(80f, y + step * .42f, 88f, y + step * .58f, step * .08f, NIGHT.alpha(.18f))
                }
            }
        }

        // New places
        if (s.newTowns.isNotEmpty()) out += Slide("new", 0xFF103B36.toInt(), 0xFFEFFFFA.toInt(), t.t("New to you: ", "חדש לכם: ") + s.newTowns.take(6).joinToString { t.town(it.town) }) {
            val ink = 0xFFEFFFFA.toInt()
            route(0xFF1B574F.toInt(), 60f, on(0f, 1.8f), 400f, high * .62f, 250f, high * .62f, 120f, high * .62f + 130f, 120f, high + 80)
            var y = 0f
            come(0f) { y = words(t.t("New on your map", "חדש במפה שלכם"), 28f, high * .14f, 42f, ink, 800, lines = 2) + 36f }
            s.newTowns.take(6).forEachIndexed { i, n -> come(.4f + i * .16f) {
                Icon.draw(c, Icon.STAR, x(42f) - 13f, y - 1f, 26f, SUN)
                words(t.town(n.town), 68f, y - 3f, 23f, ink, 700, 262f, 1)
            }; y += 46f }
            if (s.newTowns.size > 6) come(1.5f) { words(t.t("and ${s.newTowns.size - 6} more", "ועוד ${s.newTowns.size - 6}"), 68f, y, 18f, ink.alpha(.75f), 600) }
        }

        // The records
        fun what(r: Ride) = t.ride(r) + " · " + t.shortDay(dayOf(r.dep))
        val records = listOfNotNull(
            s.longest?.let { Triple(t.km(it.metres.toLong()), t.t("longest ride", "הנסיעה הארוכה ביותר"), what(it)) },
            s.longestTime?.let { Triple(t.length(it.seconds), t.t("longest ride by time", "הנסיעה הארוכה ביותר בזמן"), what(it) + t.guess(it.guessed)) },
            s.longestTrip?.takeIf { x -> x.rides.size > 1 || x.rides[0] !== s.longestTime }?.let { Triple(t.length(it.seconds), t.t("longest trip", "הנסיעה הארוכה ביותר כולל החלפות"), (if (it.rides.size > 1 && !t.he) "with changes · " else "") + t.beganShort(it) + t.guess(it.guessed)) },
            s.busiest?.takeIf { (s.tripsByDay[it] ?: 0) > 1 }?.let { Triple(t.trips(s.tripsByDay[it]!!), t.t("busiest day", "היום העמוס ביותר"), t.shortDay(it)) },
            if (s.streak >= 5) Triple(t.num(s.streak), t.t("days in a row", "ימים ברצף"), s.streakEnd?.let { e -> t.t("until ${t.shortDay(e)}", "עד ${t.shortDay(e)}") } ?: "") else null,
            s.earliest?.let { Triple(t.clock(it.dep), t.t("earliest start", "היציאה המוקדמת ביותר"), t.shortDay(it.day)) },
            s.latest?.let { Triple(t.clock(it.dep), t.t("latest start", "היציאה המאוחרת ביותר"), t.beganShort(it)) },
            s.longestWait?.let { Triple(t.length(it.waitS.toLong()), t.t("longest wait", "ההמתנה הארוכה ביותר"), what(it)) },
            if (s.savedG >= 1000) Triple(t.num(s.savedG / 1000) + t.t(" kg", " ק״ג"), t.t("of CO₂ saved", "CO₂ שנחסכו"), t.t("against a taxi", "לעומת מונית")) else null,
            s.onTime?.let { Triple("$it%", t.t("arrived on time", "הגעתם בזמן"), t.t("within 5 min", "עד 5 דק׳")) },
        ).take(6)
        if (records.size >= 2) out += Slide("records", NIGHT, PAPER, records.joinToString(". ") { "${it.second}: ${it.first}" }, if (records.size > 3) 8f else 5.5f) {
            come(0f) { words(t.t("Your records", "השיאים שלכם"), 28f, high * .13f, 34f, PAPER, 800) }
            val from = high * .25f
            val colors = listOf(LILAC, CORAL, MINT, SUN, MINT3, LILAC3)
            if (records.size <= 3) {
                val step = min(168f, (high * .86f - from) / records.size)
                records.forEachIndexed { i, r -> come(.3f + i * .3f) {
                    val y = from + i * step
                    block(28f, y, 332f, y + step - 14f, 20f, colors[i])
                    line(r.first, 46f, y + step * .40f, min(46f, step * .33f), NIGHT, 800, 268f, tight = -.03f)
                    line(r.second, 46f, y + step * .42f + 27f, 17f, NIGHT, 800, 268f, tight = 0f)
                    line(r.third, 46f, y + step * .42f + 47f, 14f, NIGHT.alpha(.75f), 600, 268f, tight = 0f)
                } }
            } else {
                // Two beside each other; an odd last one has the row to itself.
                val rows = (records.size + 1) / 2
                val step = min(142f, (high * .86f - from) / rows)
                records.forEachIndexed { i, r -> come(.25f + i * .2f) {
                    val y = from + i / 2 * step; val alone = i == records.lastIndex && i % 2 == 0
                    val x = if (i % 2 == 0) 28f else 186f; val w = if (alone) 304f else 146f
                    block(x, y, x + w, y + step - 12f, 18f, colors[i])
                    line(r.first, x + 14f, y + 38f, 28f, NIGHT, 800, w - 28f, tight = -.03f)
                    val below = words(r.second, x + 14f, y + 47f, if (r.second.length > 28) 14f else 15f, NIGHT, 800, w - 28f, 3)
                    words(r.third, x + 14f, below + 4f, 13f, NIGHT.alpha(.75f), 600, w - 28f, 2)
                } }
            }
        }

        // The traveller
        if (s.trips.size >= 5) traveller(t, s).let { (who, why, icon) ->
            out += Slide("traveller", 0xFF5B34C9.toInt(), Color.WHITE, "$who. $why", still = Float.MAX_VALUE) {
                val cy = high * .34f; val g = on(.1f, 1f)
                val spin = this.t * 6f
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 9f; paint.strokeCap = Paint.Cap.ROUND
                listOf(LILAC, SUN, CORAL).forEachIndexed { i, col -> paint.color = col; val r = (84f + i * 18f) * g; c.drawArc(RectF(180 - r, cy - r, 180 + r, cy + r), spin * (if (i % 2 == 0) 1 else -1) + i * 70f, 250f * g, false, paint) }
                Icon.draw(c, icon, 180 - 42f * g, cy - 42f * g, 84f * g, Color.WHITE)
                come(.5f) { words(t.t("Your title", "התואר שלכם"), 28f, high * .57f, 22f, Color.WHITE.alpha(.8f), 700) }
                come(.65f) { val y = words(who, 28f, high * .57f + 30f, 42f, Color.WHITE, 800, lines = 2); words(why, 28f, y + 10f, 19f, Color.WHITE.alpha(.88f), 600) }
            }
        }

        // All of it on one card
        out += Slide("summary", NIGHT, PAPER, t.t("The summary", "הסיכום"), 60f, 3f) { summary(this, s, t, name, map) }
        return out
    }

    private fun summary(x: Scene, s: Stats, t: Texts, name: String, map: RouteDrawing) = with(x) {
        route(LILAC, 20f, on(0f, 1.4f), -20f, high * .93f, 150f, high * .93f, 400f, high * .93f - 250f)
        route(CORAL, 20f, on(.1f, 1.4f), -20f, high * .93f + 27f, 161f, high * .93f + 27f, 400f, high * .93f - 212f)
        route(SUN, 20f, on(.2f, 1.4f), -20f, high * .93f + 54f, 172f, high * .93f + 54f, 400f, high * .93f - 174f)
        come(.1f) {
            val top = high * .12f; val bottom = high * .84f
            block(22f, top, 338f, bottom, 26f, PAPER)
            c.save()
            val mapTop = top + 12f; val mapEnd = top + (bottom - top) * .40f
            val area = RectF(34f, mapTop, 326f, mapEnd)
            c.clipPath(Path().apply { addRoundRect(area, 18f, 18f, Path.Direction.CW) })
            if (!map.empty) map.draw(c, area, map.fit(area, 20f), 1f, RouteDrawing.Colors(0xFFE9E2F8.toInt(), 0xFFD3DDF0.toInt(), 0xFFBFCDE6.toInt(),
                { m -> when (m) { Mode.BUS -> 0xFF7A4FE0.toInt(); Mode.TRAIN -> 0xFF0F8F7F.toInt(); Mode.LIGHT -> 0xFFB8690A.toInt(); Mode.OTHER -> 0xFF2F74CC.toInt(); Mode.TREMP -> 0xFF5A2E44.toInt() } }, NIGHT, PAPER), on(.3f, 1.6f), labelled = false)
            c.restore()
            line(name, 40f, mapEnd + 42f, 30f, NIGHT, 800, 280f)
            val facts = listOfNotNull(
                if (s.metres > 0) t.km(s.metres) to t.t("traveled", "דרך") else null,
                t.num(s.trips.size) to if (s.trips.size == 1) t.t("trip", "נסיעה") else t.t("trips", "נסיעות"),
                if (s.rideS > 0) t.length(s.rideS) to t.t("on board", "בנסיעה") else null,
                t.num(s.towns.size) to if (s.towns.size == 1) t.t("town", "יישוב") else t.t("towns", "יישובים"),
            ).filter { it.first != "0" }
            val from = mapEnd + 62f; val foot = bottom - 70f; val row = (foot - from) / 2
            facts.forEachIndexed { i, f ->
                val fx = if (i % 2 == 0) 40f else 206f; val fy = from + (i / 2) * row + row * .55f
                line(f.first, fx, fy, min(27f, row * .42f), NIGHT, 800, if (i % 2 == 0) 132f else 114f, tight = -.03f)
                line(f.second, fx, fy + 19f, 14f, NIGHT.alpha(.65f), 600, if (i % 2 == 0) 132f else 114f, tight = 0f)
            }
            paint.style = Paint.Style.FILL; paint.color = NIGHT.alpha(.12f); c.drawRect(40f, foot, 320f, foot + 1f, paint)
            val top1 = s.topLines.singleOrNull()
            if (top1 != null) {
                val w = plate(top1.line, top1.mode, 40f, foot + 18f, 34f, NIGHT, PAPER, 90f)
                line(t.t("my line, ${t.times(top1.times)}", "הקו שלי, ${t.times(top1.times)}"), 40f + w + 12f, foot + 41f, 16f, NIGHT, 700, 280f - w - 12f, tight = 0f)
            } else line(traveller(t, s).first, 40f, foot + 41f, 18f, NIGHT, 800, 280f)
            line(t.t("My Journeys", "המסעות שלי"), 180f, top - 16f, 14f, PAPER.alpha(.85f), 700, 280f, Paint.Align.CENTER, 0f)
        }
    }

    /** The same lines, small, for the banner that opens the recap. */
    fun lines(s: Scene, p: Float) {
        s.route(LILAC2, 15f, p, 208f, -20f, 208f, 22f, 280f, 94f, 400f, 94f)
        s.route(CORAL, 15f, p, 230f, -20f, 230f, 13f, 290f, 73f, 400f, 73f)
        s.route(SUN, 15f, p, 252f, -20f, 252f, 4f, 300f, 52f, 400f, 52f)
    }
    /** The banner follows Kav's look: night in the dark one, paper in the light one. */
    fun banner(light: Boolean) = if (light) 0xFFEDE5FF.toInt() else NIGHT
    fun bannerInk(light: Boolean) = if (light) NIGHT else PAPER
}

/** The card that opens a recap. high: in dp. */
internal class RecapBanner(look: Look, private val title: String, private val sub: String, private val high: Float) : Chart(look, high) {
    private val paper = Recap.banner(look.light)
    private val ink = Recap.bannerInk(look.light)
    val say = "$title. $sub"

    init {
        clipToOutline = true
        outlineProvider = object : android.view.ViewOutlineProvider() { override fun getOutline(v: android.view.View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, look.dp(look.rCard)) }
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(paper)
        // The lines keep their shape and grow with the card's height.
        val k = maxOf(width / 360f, height / 104f)
        c.save(); if (!look.rtl) c.translate(width - 360f * k, 0f); c.scale(k, k)
        Recap.lines(Scene(c, 360f, height / k, 99f, look.t, 0f, 0f), grown)
        c.restore()
        val edge = 20 * d
        val r = 26 * d
        p.style = Paint.Style.FILL; p.color = ink
        c.drawCircle(x(width - edge - r), height / 2f, r, p)
        Icon.draw(c, Icon.PLAY, x(width - edge - r) - 12 * d, height / 2f - 12 * d, 24 * d, paper, look.rtl)
        val align = if (look.rtl) Paint.Align.RIGHT else Paint.Align.LEFT
        // As large as fits beside the button.
        var size = if (high > 130f) 32f else 27f
        p.typeface = Type.of(800)
        while (size > 15f) { p.textSize = size * resources.displayMetrics.scaledDensity; if (p.measureText(title) <= width - 3 * edge - 2 * r) break; size -= 1f }
        p.setShadowLayer(8 * d, 0f, 0f, paper)
        repeat(2) {
            text(c, title, x(edge), height / 2f + 2 * d, size, ink, 800, align)
            text(c, sub, x(edge), height / 2f + 28 * d, 15f, ink, 600, align)
        }
        p.clearShadowLayer()
    }
}
