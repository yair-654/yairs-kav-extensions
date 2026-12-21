package yair.myjourneys

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** The words, in Kav's language, and how numbers, times and dates are said. h12: the rider's clock. */
internal class Texts(val he: Boolean, private val h12: Boolean, val heStops: Boolean = he) {
    val key get() = "$he$h12$heStops"
    /** A town, in the language the rider reads stop names in. */
    fun town(code: Int) = Towns.name(code, heStops)
    fun t(en: String, he: String) = if (this.he) he else en
    private val locale = if (he) Locale.forLanguageTag("he") else Locale.ENGLISH
    private fun f(pattern: String) = DateTimeFormatter.ofPattern(pattern, locale)

    /** A piece that keeps its own direction inside a Hebrew line. */
    fun iso(s: String) = if (he) "⁨$s⁩" else s

    fun num(n: Long): String = String.format(Locale.US, "%,d", n)
    fun num(n: Int) = num(n.toLong())

    fun trips(n: Int) = if (n == 1) t("1 trip", "נסיעה אחת") else t("${num(n)} trips", "${num(n)} נסיעות")
    fun rides(n: Int) = if (n == 1) t("1 ride", "עלייה אחת") else t("${num(n)} rides", "${num(n)} עליות")
    fun times(n: Int) = if (n == 1) t("once", "פעם אחת") else if (n == 2) t("twice", "פעמיים") else t("${num(n)} times", "${num(n)} פעמים")
    fun days(n: Int) = if (n == 1) t("1 day", "יום אחד") else if (n == 2) t("2 days", "יומיים") else t("${num(n)} days", "${num(n)} ימים")
    fun towns(n: Int) = if (n == 1) t("1 town", "יישוב אחד") else t("${num(n)} towns", "${num(n)} יישובים")
    fun stops(n: Int) = if (n == 1) t("1 stop", "תחנה אחת") else t("${num(n)} stops", "${num(n)} תחנות")

    /** Kilometres: one decimal under 10. */
    fun kmNumber(m: Long): String = if (m < 9_950) String.format(Locale.US, "%.1f", m / 1000.0).removeSuffix(".0") else num((m / 1000.0).roundToInt())
    fun km(m: Long) = if (m < 950 && m > 0) t("$m m", "$m מ׳") else kmNumber(m) + t(" km", " ק״מ")

    /** "9 h 40 min", "25 min". */
    fun length(s: Long): String {
        // Rounded down, as Kav does.
        val m = (s / 60).toInt()
        val h = m / 60; val r = m % 60
        return when {
            h == 0 -> t("$m min", "$m דק׳")
            r == 0 || h >= 100 -> t("${num(h)} h", "${num(h)} ש׳")
            else -> t("$h h $r min", "$h ש׳ $r דק׳")
        }
    }

    fun clock(sec: Long): String = iso(if (h12) at(sec).format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)) else at(sec).format(DateTimeFormatter.ofPattern("HH:mm")))
    fun hour(h: Int): String = if (h12) iso("${if (h % 12 == 0) 12 else h % 12} ${if (h % 24 < 12) "AM" else "PM"}") else iso("%02d:00".format(h % 24))

    fun month(d: LocalDate): String = f("LLLL").format(d)
    fun shortMonth(d: LocalDate): String = f("LLL").format(d)
    fun monthYear(d: LocalDate): String = f("LLLL yyyy").format(d)
    fun day(d: LocalDate): String = if (he) f("EEEE, d בMMMM").format(d) else f("EEEE, MMMM d").format(d)
    fun shortDay(d: LocalDate): String = if (he) f("d בMMMM").format(d) else f("MMM d").format(d)
    fun fullDay(d: LocalDate): String = if (he) f("d בMMMM yyyy").format(d) else f("MMM d, yyyy").format(d)

    /** 0 is Sunday. */
    private val enDays = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
    private val heDays = listOf("ראשון", "שני", "שלישי", "רביעי", "חמישי", "שישי", "שבת")
    fun weekday(i: Int) = t(enDays[i], if (i == 6) "שבת" else "יום ${heDays[i]}")
    fun weekdayLetter(i: Int) = t(enDays[i].take(1), listOf("א׳", "ב׳", "ג׳", "ד׳", "ה׳", "ו׳", "ש׳")[i])
    fun weekdayShort(i: Int) = t(enDays[i].take(3), listOf("א׳", "ב׳", "ג׳", "ד׳", "ה׳", "ו׳", "ש׳")[i])

    fun period(p: Period, today: LocalDate): String = when (p.kind) {
        Period.Kind.WEEK -> when (p.key) {
            Period.of(Period.Kind.WEEK, today).key -> t("This week", "השבוע")
            Period.of(Period.Kind.WEEK, today).before().key -> t("Last week", "השבוע שעבר")
            else -> if (p.start.month == p.end.month) (if (he) "${p.start.dayOfMonth}–${f("d בMMMM").format(p.end)}" else "${f("MMM d").format(p.start)}–${p.end.dayOfMonth}")
                else "${shortDay(p.start)} – ${shortDay(p.end)}"
        }
        Period.Kind.MONTH -> if (p.start.year == today.year) month(p.start) else monthYear(p.start)
        Period.Kind.YEAR -> "${p.start.year}"
        Period.Kind.ALL -> t("All time", "הכול")
    }

    /** A place's name, its town's when it has none, or where the rider was. */
    fun place(p: Place): String = stop(p.name, Towns.station(p.code)).let { n -> if (p.near && n.isNotBlank()) t("Near $n", "ליד $n") else n }
        .ifBlank { town(p.town).ifBlank { t("Where you were", "מהמקום שהייתם בו") } }

    /** A train station is often called only by its town, so it says what it is. */
    fun stop(name: String, station: Boolean) = if (!station || name.isBlank() || name.contains("רכבת") || name.contains("station", true)) name else if (name.any { it in 'א'..'ת' }) "תחנת רכבת $name" else "$name train station"

    /** Where a trip went; a ride whose end isn't known goes by its line. */
    fun trip(x: Trip): String = if (!x.to.known && x.rides.isNotEmpty()) x.rides.last().let { r -> if (r.from.known) place(r.from).let { p -> t("${ride(r)} from $p", "${ride(r)} מ${if (p[0] in 'א'..'ת') p else "-" + iso(p)}") } else ride(r) } else place(x.to)

    /** The day a trip began, said so one after midnight can't be taken for that day's morning. */
    fun began(x: Trip): String = at(x.dep).toLocalDate().let { d ->
        if (at(x.dep).hour >= 4) day(d) else (d.dayOfWeek.value % 7).let { now ->
            val was = (now + 6) % 7
            t("Night between ${enDays[was]} and ${enDays[now]}, ${f("MMMM d").format(d)}", "בלילה שבין ${heDays[was]} ל${heDays[now]}, ${shortDay(d)}")
        }
    }
    /** The same, short: "night of Dec 13–14". */
    fun beganShort(x: Trip): String = at(x.dep).toLocalDate().let { d ->
        if (at(x.dep).hour >= 4) shortDay(d) else d.minusDays(1).let { was ->
            if (was.month == d.month) (if (he) "הלילה שבין ${was.dayOfMonth} ל-${shortDay(d)}" else "night of ${shortDay(was)}–${d.dayOfMonth}")
            else t("night of ${shortDay(was)}–${shortDay(d)}", "הלילה שבין ${shortDay(was)} ל-${shortDay(d)}")
        }
    }
    /** The date a trip is shown with, with its year: a trip after midnight says the night it was. */
    fun tripDate(x: Trip): String = if (at(x.dep).hour >= 4) fullDay(at(x.dep).toLocalDate()) else beganShort(x) + (if (he) " " else ", ") + at(x.dep).year
    /** Added to a record whose time is worked out. */
    fun guess(yes: Boolean) = if (yes) t(" · estimate", " · הערכה") else ""

    val estimates get() = t("Includes estimates", "כולל הערכות")
    fun records(n: Int) = if (n == 1) t("1 record", "שיא אחד") else t("${num(n)} records", "${num(n)} שיאים")
    fun changes(n: Int) = t("${num(n)} changes", "${num(n)} החלפות")

    fun mode(m: Mode) = when (m) {
        Mode.BUS -> t("Bus", "אוטובוס"); Mode.TRAIN -> t("Train", "רכבת"); Mode.LIGHT -> t("Light rail", "רכבת קלה"); Mode.OTHER -> t("Other", "אחר"); Mode.TREMP -> t("Tremp", "טרמפ")
    }

    fun ride(r: Ride): String = if (r.line.isBlank() || r.mode == Mode.TRAIN) mode(r.mode) else t("Line ${r.line}", "קו ${iso(r.line)}")

    /** "4 min late", "on time". */
    fun against(plan: Long, real: Long): String {
        val m = (Math.floorDiv(real, 60L) - Math.floorDiv(plan, 60L)).toInt()
        return when { m > 1 -> t("$m min later than planned", "$m דק׳ אחרי המתוכנן"); m < -1 -> t("${abs(m)} min earlier than planned", "${abs(m)} דק׳ לפני המתוכנן"); else -> t("right on time", "בדיוק בזמן") }
    }

    /** What a distance is like, in trips everyone knows, worked out from the map. */
    fun like(m: Long): String? {
        fun d(a: DoubleArray, b: DoubleArray) = Geo.metres(a[0], a[1], b[0], b[1])
        val metula = doubleArrayOf(33.279, 35.579); val eilat = doubleArrayOf(29.557, 34.952)
        val tlv = doubleArrayOf(32.080, 34.780); val jerusalem = doubleArrayOf(31.778, 35.220)
        fun times(x: Double) = if (x >= 10) num(x.roundToInt()) else String.format(Locale.US, "%.1f", x).removeSuffix(".0")
        val abroad = listOf(
            Triple(doubleArrayOf(40.71, -74.01), "New York", "ניו יורק"), Triple(doubleArrayOf(35.68, 139.69), "Tokyo", "טוקיו"), Triple(doubleArrayOf(13.75, 100.50), "Bangkok", "בנגקוק"),
            Triple(doubleArrayOf(51.51, -.13), "London", "לונדון"), Triple(doubleArrayOf(48.86, 2.35), "Paris", "פריז"), Triple(doubleArrayOf(41.90, 12.50), "Rome", "רומא"), Triple(doubleArrayOf(37.98, 23.73), "Athens", "אתונה"),
        ).map { Triple(d(tlv, it.first), it.second, it.third) }.sortedByDescending { it.first }
        val world = 40_075_000.0
        if (m >= world * .5) return times(m / world).let { t("That's $it times around the world", "זה $it פעמים סביב העולם") }
        abroad.firstOrNull { m >= it.first }?.let { return t("Farther than from Tel Aviv to ${it.second}", "יותר מהמרחק מתל אביב ל${it.third}") }
        val country = d(metula, eilat)
        if (m >= country) return times(m / country).let { if (it == "1") t("That's all of Israel, from Metula to Eilat", "זה כל הארץ, ממטולה עד אילת") else t("That's Metula to Eilat, $it times", "זה ממטולה עד אילת, $it פעמים") }
        val hills = d(tlv, jerusalem)
        if (m >= hills) return times(m / hills).let { if (it == "1") t("That's Tel Aviv to Jerusalem", "זה מתל אביב עד ירושלים") else t("That's Tel Aviv to Jerusalem, $it times", "זה מתל אביב עד ירושלים, $it פעמים") }
        return null
    }

    fun milestone(id: String): Pair<String, String> {
        val n = id.substringAfter(':').toInt()
        return when (id.substringBefore(':')) {
            "trips" -> if (n == 1) "1" to t("First trip", "נסיעה ראשונה") else num(n) to t("trips", "נסיעות")
            "km" -> num(n) to t("km", "ק״מ")
            "towns" -> num(n) to t("towns", "יישובים")
            "lines" -> num(n) to t("lines", "קווים")
            "streak" -> num(n) to t("days in a row", "ימים ברצף")
            else -> "3" to t("Bus, train, light rail", "אוטובוס, רכבת, קלה")
        }
    }
}
