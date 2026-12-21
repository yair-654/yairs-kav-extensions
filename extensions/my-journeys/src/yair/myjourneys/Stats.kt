package yair.myjourneys

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

/** A stretch of time to look back on. start and end are days, end included; ALL has the widest there is. */
internal class Period(val kind: Kind, val start: LocalDate, val end: LocalDate) {
    enum class Kind { WEEK, MONTH, YEAR, ALL }

    operator fun contains(d: LocalDate) = d >= start && d <= end
    val key get() = "$kind:$start"
    fun before() = of(kind, start.minusDays(1))
    fun after() = of(kind, end.plusDays(1))
    fun over(today: LocalDate) = end < today
    val days get() = ChronoUnit.DAYS.between(start, end).toInt() + 1

    companion object {
        fun of(kind: Kind, d: LocalDate): Period = when (kind) {
            Kind.WEEK -> d.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY)).let { Period(kind, it, it.plusDays(6)) }
            Kind.MONTH -> Period(kind, d.withDayOfMonth(1), d.with(TemporalAdjusters.lastDayOfMonth()))
            Kind.YEAR -> Period(kind, d.withDayOfYear(1), d.with(TemporalAdjusters.lastDayOfYear()))
            Kind.ALL -> Period(kind, LocalDate.of(2000, 1, 1), LocalDate.of(2999, 12, 31))
        }
    }
}

/** Everything the screens say about a period, worked out once. all: every trip, to tell what was new in it. */
internal class Stats(val period: Period, all: List<Trip>) {
    class LineCount(val line: String, val mode: Mode, val times: Int, val metres: Int)
    class PlaceCount(val name: String, val town: Int, val times: Int, val station: Boolean = false)
    class TownCount(val town: Int, val times: Int, val new: Boolean)

    val trips = all.filter { it.day in period }
    val rides = trips.flatMap { it.rides }
    /** Public transport only: a tremp counts in the distance and the time on board, never in lines, kinds of ride or stops. */
    val transit = rides.filter { it.mode.transit }
    val empty get() = trips.isEmpty()

    val metres = trips.sumOf { it.metres.toLong() }
    val km get() = metres / 1000.0
    val rideS = trips.sumOf { it.rideS }
    val waitS = trips.sumOf { it.waitS.toLong() }
    val walkM = trips.sumOf { it.walkM }
    /** Nearly every ride's distance is known. Otherwise shares go by rides: the few with a distance say nothing about the rest. */
    val measured = rides.isNotEmpty() && rides.count { it.metres > 0 } >= rides.size * .9
    /** What a day, a month or a kind of ride is weighed by. */
    fun weight(l: List<Trip>): Long = if (measured) l.sumOf { it.metres.toLong() } else l.size.toLong()

    /** Some of its trips are estimates, put together afterwards. */
    val about = trips.any { it.about }

    /** The trips whose day and hour are known: a past search is when it was searched, not when it was taken. */
    private val dated = trips.filter { it.source != Source.SEARCH }
    val byDay: Map<LocalDate, Long> = dated.groupBy { it.day }.mapValues { (_, l) -> weight(l) }
    val tripsByDay: Map<LocalDate, Int> = dated.groupingBy { it.day }.eachCount()
    val activeDays get() = tripsByDay.size

    val metresBy: Map<Mode, Long> = Mode.entries.filter { it.transit }.associateWith { m -> transit.filter { it.mode == m }.sumOf { it.metres.toLong() } }
    val ridesBy: Map<Mode, Int> = Mode.entries.filter { it.transit }.associateWith { m -> transit.count { it.mode == m } }

    val lines: List<LineCount> = transit.filter { it.line.isNotBlank() && it.mode != Mode.TRAIN }.groupBy { it.line to it.mode }
        .map { (k, l) -> LineCount(k.first, k.second, l.size, if (l.all { it.metres > 0 }) l.sumOf { it.metres } else 0) }.sortedWith(compareByDescending<LineCount> { it.times }.thenByDescending { it.metres })

    /** The line ridden most, or two that tie, when it was ridden more than once. None when three or more tie. */
    val topLines: List<LineCount> = top(lines.map { it to it.times }).takeIf { it.isNotEmpty() && it[0].times >= 2 }.orEmpty()

    /** Where trips ended, places close together as one, under the name used most. */
    val destinations: List<PlaceCount> = clusters(trips.map { it.to })

    /** Stops got on and off at; changing at a stop counts it once. */
    val stops: List<PlaceCount> = trips.flatMap { t ->
        val out = ArrayList<Place>()
        for (r in t.rides) if (r.mode.transit) for (p in listOf(r.from, r.to)) if (p.name.isNotBlank() && out.lastOrNull()?.name != p.name) out.add(p)
        out
    }.groupBy { Triple(it.name, it.town, Towns.station(it.code)) }.map { (k, l) -> PlaceCount(k.first, k.second, l.size, k.third) }.sortedByDescending { it.times }

    private fun townsOf(t: Trip): Set<Int> = (listOf(t.from, t.to) + t.rides.flatMap { listOf(it.from, it.to) }).mapNotNullTo(LinkedHashSet()) { it.town.takeIf { c -> c > 0 } }

    val towns: List<TownCount> = run {
        val before = if (period.kind == Period.Kind.ALL) emptySet() else all.filter { it.day < period.start }.flatMapTo(HashSet()) { townsOf(it) }
        // With nothing much from before, every town would be new.
        val first = before.isEmpty() || (all.firstOrNull()?.day ?: period.start) > period.start.minusDays(28)
        trips.flatMap { townsOf(it) }.groupingBy { it }.eachCount().map { (c, n) -> TownCount(c, n, !first && c !in before) }.sortedByDescending { it.times }
    }
    val newTowns get() = towns.filter { it.new }

    /** Trips by day of week (0 Sunday) and hour. A trip before 4 in the morning belongs to the evening before it, as in Kav. */
    val rhythm: Array<IntArray> = Array(7) { IntArray(24) }.also { g -> for (t in dated) g[t.day.dayOfWeek.value % 7][at(t.dep).hour]++ }
    val weekday: IntArray = IntArray(7) { rhythm[it].sum() }
    /** The days of the week with the most trips: one, or two that tie. None when three or more tie, so none stands out. */
    val topWeekdays: List<Int> = top(weekday.indices.map { it to weekday[it] })
    val topWeekday: Int? = topWeekdays.singleOrNull()

    /**
     * The two hours most of a day of the week's trips set out in, as the hour they begin: only when at least two of them,
     * and more than half, did. Its own trips alone: another day's hours say nothing about it.
     */
    fun peak(day: Int): Int? {
        val h = rhythm.getOrNull(day) ?: return null
        val all = h.sum()
        // The day as Kav counts it, from 4 in the morning to 4 the next.
        val starts = (0 until 24).map { s -> (s + 4) % 24 }.filter { it != 3 }
        fun n(s: Int) = h[s] + h[(s + 1) % 24]
        val best = starts.maxByOrNull { n(it) } ?: return null
        val most = n(best)
        // More than half: no two other hours apart from these can have as many (two that overlap them say much the same).
        return best.takeIf { most >= 2 && most * 2 > all }
    }

    val longest: Ride? = transit.filter { it.metres > 0 }.maxByOrNull { it.metres }
    /** By time. An old ride's can be worked out from its distance, and then the record says it's an estimate. */
    val longestTime: Ride? = transit.filter { it.seconds >= 60 }.maxByOrNull { it.seconds }
    /** A whole trip, with its changes and waits, by time, when there's a time for each of its rides. */
    val longestTrip: Trip? = trips.filter { x -> x.rides.isNotEmpty() && x.rides.all { it.seconds > 0 } && x.seconds in 60L..86_400L }.maxByOrNull { it.seconds }
    val longestWait: Ride? = transit.maxByOrNull { it.waitS }?.takeIf { it.waitS >= 120 }
    /** The day with the most trips, when one day has more than any other. */
    val busiest: LocalDate? = top(tripsByDay.entries.map { it.key to it.value }).singleOrNull()
    val furthest: LocalDate? = byDay.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.key
    val earliest: Trip? = trips.filter { it.source != Source.SEARCH && at(it.dep).hour >= 4 }.minByOrNull { at(it.dep).toLocalTime() }

    /** The trip that began latest in the evening or the night, up to 4 in the morning. */
    val latest: Trip? = trips.filter { it.source != Source.SEARCH && at(it.dep).hour.let { h -> h >= 20 || h < 4 } }.maxByOrNull { at(it.dep - 4 * 3600).toLocalTime() }
    val mostChanges: Trip? = trips.maxByOrNull { it.changes }?.takeIf { it.changes >= 2 }

    /** The most days in a row with a trip. */
    val streak: Int
    /** The last of those days. */
    val streakEnd: LocalDate?
    init {
        var best = 0; var run = 0; var last: LocalDate? = null; var end: LocalDate? = null
        for (d in tripsByDay.keys.sorted()) { run = if (last?.plusDays(1) == d) run + 1 else 1; if (run > best) { best = run; end = d }; last = d }
        streak = best; streakEnd = end
    }

    /** How late trips arrived against the plan, in minutes, for those that got where they were going. */
    private val late = trips.filter { it.planned > 0 && it.source == Source.FOLLOWED }.map { (Math.floorDiv(it.arr, 60L) - Math.floorDiv(it.planned, 60L)).toInt() }.filter { it in -60..120 }
    val onTime: Int? = late.takeIf { it.size >= 3 }?.let { l -> (l.count { it <= 5 } * 100.0 / l.size).roundToInt() }

    /** CO2e less than the same distance by taxi, the car Kav's own figures have (148.61 g a km), in grams. */
    val savedG: Long = if (!measured) 0 else transit.sumOf { it.metres / 1000.0 * (TAXI_G - it.mode.grams) }.toLong()

    private fun clusters(l: List<Place>): List<PlaceCount> {
        class C(val p: Place) { val all = arrayListOf(p) }
        val out = ArrayList<C>()
        for (p in l) {
            if (p.name.isBlank() && p.town == 0) continue
            val c = out.firstOrNull { c -> if (p.located && c.p.located) Geo.metres(p.lat, p.lon, c.p.lat, c.p.lon) < 180 else p.name.isNotBlank() && p.name == c.p.name }
            if (c != null) c.all.add(p) else out.add(C(p))
        }
        return out.map { c -> c.all.groupBy { it.name }.maxByOrNull { it.value.size }!!.let { (n, l) -> PlaceCount(n, c.p.town, c.all.size, l.any { Towns.station(it.code) }) } }.sortedByDescending { it.times }
    }

    companion object {
        const val TAXI_G = 148.61

        /** What has the most, when one or two have it: three or more tied say nothing. Nothing for none. */
        fun <T> top(l: List<Pair<T, Int>>): List<T> {
            val most = l.maxOfOrNull { it.second } ?: return emptyList()
            if (most <= 0) return emptyList()
            return l.filter { it.second == most }.map { it.first }.takeIf { it.size <= 2 }.orEmpty()
        }
    }
}

/** The marks on the way: how many of something, and which are reached. */
internal class Milestone(val id: String, val have: Double, val need: Double) {
    val done get() = have >= need

    companion object {
        fun all(trips: List<Trip>): List<Milestone> {
            val s = Stats(Period.of(Period.Kind.ALL, LocalDate.of(2026, 1, 1)), trips)
            val lines = s.lines.size.toDouble()
            return listOf(1, 10, 50, 100, 250, 500, 1000, 2500).map { Milestone("trips:$it", s.trips.size.toDouble(), it.toDouble()) } +
                listOf(100, 500, 1000, 2500, 5000, 10_000, 25_000, 40_000).map { Milestone("km:$it", s.km, it.toDouble()) } +
                listOf(5, 10, 25, 50, 100).map { Milestone("towns:$it", s.towns.size.toDouble(), it.toDouble()) } +
                listOf(5, 10, 25, 50, 100).map { Milestone("lines:$it", lines, it.toDouble()) } +
                listOf(5, 10, 20).map { Milestone("streak:$it", s.streak.toDouble(), it.toDouble()) } +
                Milestone("modes:3", listOf(Mode.BUS, Mode.TRAIN, Mode.LIGHT).count { (s.ridesBy[it] ?: 0) > 0 }.toDouble(), 3.0)
        }

        /** For the screen: what's reached last in each kind, then the next of each kind. */
        fun shown(trips: List<Trip>): List<Milestone> {
            val kinds = all(trips).groupBy { it.id.substringBefore(':') }.values
            return kinds.mapNotNull { k -> k.lastOrNull { it.done } } + kinds.mapNotNull { k -> k.firstOrNull { !it.done } }.sortedByDescending { it.have / it.need }
        }
    }
}
