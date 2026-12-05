package yair.bestseat

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** A side of the bus or train, facing forward in the direction of travel. */
internal enum class Side {
    LEFT, RIGHT;

    val other get() = if (this == LEFT) RIGHT else LEFT
}

/** What the rider wants to sit in. */
internal enum class Want { SHADE, SUN }

/** "Summer shade, winter sun": winter is December to February, by the date in Israel. */
internal object Season {
    fun isWinter(atSeconds: Long): Boolean {
        val month = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Jerusalem"))
            .apply { timeInMillis = atSeconds * 1000 }.get(java.util.Calendar.MONTH)
        return month == java.util.Calendar.DECEMBER || month == java.util.Calendar.JANUARY || month == java.util.Calendar.FEBRUARY
    }
}

/** One stop of a ride, as the track is built from it. underground: one of the tunnel stations (Underground.kt). */
internal class StopIn(val name: String, val lat: Double, val lon: Double, val underground: Boolean)

/**
 * A ride's road, from the stop it's boarded at to the one it's left at, and what's known about each piece of it.
 * hidden: per piece between two points, true where the sun can't be worked out: in a tunnel, or a long stretch whose
 * road isn't known (only the stops at each end). stops: where each stop is along the road, for naming a split.
 */
internal class Track private constructor(
    private val lats: DoubleArray,
    private val lons: DoubleArray,
    private val along: DoubleArray,
    private val hidden: BooleanArray,
    val stops: List<Pair<String, Double>>,
    /** Whether the road is only the stops joined by straight lines (no real road from the planner), for the log. */
    val fromStops: Boolean,
) {
    val length get() = along.last()

    companion object {
        /** A long stretch between two stops with no road known: its direction is a guess, so it doesn't count. */
        const val UNKNOWN_GAP_M = 3_000.0
        /** How close a road's point must be to a stop for the road to count as "only the stops joined by lines". */
        private const val ON_STOP_M = 30.0

        /**
         * The track of a ride. points: its road (empty when Kav has none); stops: its stops in order. When there is no
         * road, or the road is only its stops joined by straight lines (what Kav makes when a planner gave none), the
         * stops are the road, and stretches of more than 3 km between them don't count.
         */
        fun of(points: List<Pair<Double, Double>>, stops: List<StopIn>): Track? {
            val onlyStops = points.size < 2 ||
                (stops.size >= 2 && points.size <= stops.size + 2 && points.all { p -> stops.any { metres(p.first, p.second, it.lat, it.lon) <= ON_STOP_M } })
            val raw = if (onlyStops) stops.map { it.lat to it.lon } else points
            // Repeated points make pieces of no length and no direction.
            val road = ArrayList<Pair<Double, Double>>(raw.size)
            for (p in raw) if (road.isEmpty() || metres(road.last().first, road.last().second, p.first, p.second) > 0.5) road += p
            if (road.size < 2) return null

            val lats = DoubleArray(road.size) { road[it].first }
            val lons = DoubleArray(road.size) { road[it].second }
            val along = DoubleArray(road.size)
            for (i in 1 until road.size) along[i] = along[i - 1] + metres(lats[i - 1], lons[i - 1], lats[i], lons[i])
            val hidden = BooleanArray(road.size - 1)
            if (onlyStops) for (i in hidden.indices) hidden[i] = along[i + 1] - along[i] > UNKNOWN_GAP_M

            // Each stop's place on the road: the nearest point at or after the stop before it, so a road that comes back
            // past a stop doesn't put it on the wrong pass.
            val at = IntArray(stops.size)
            var from = 0
            for ((k, s) in stops.withIndex()) {
                var best = from
                var bestM = Double.MAX_VALUE
                for (i in from until road.size) {
                    val m = metres(s.lat, s.lon, lats[i], lons[i])
                    if (m < bestM) { bestM = m; best = i }
                }
                at[k] = best
                from = best
            }
            // Between two tunnel stations in a row, the ride is in the tunnel.
            for (k in 0 until stops.size - 1) {
                if (stops[k].underground && stops[k + 1].underground) for (i in at[k] until at[k + 1]) hidden[i] = true
            }
            return Track(lats, lons, along, hidden, stops.indices.map { stops[it].name to along[at[it]] }, onlyStops)
        }

        /** Metres between two places, along the ground. */
        fun metres(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dLat = rad(lat2 - lat1)
            val dLon = rad(lon2 - lon1)
            val a = sin(dLat / 2).let { it * it } + cos(rad(lat1)) * cos(rad(lat2)) * sin(dLon / 2).let { it * it }
            return 2 * 6_371_000.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
        }

        /** The compass direction from one place to another, degrees clockwise from north. */
        fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val y = sin(rad(lon2 - lon1)) * cos(rad(lat2))
            val x = cos(rad(lat1)) * sin(rad(lat2)) - sin(rad(lat1)) * cos(rad(lat2)) * cos(rad(lon2 - lon1))
            return (atan2(y, x) * 180 / PI).mod(360.0)
        }

        private fun rad(d: Double) = d * PI / 180
    }

    /** The piece of road the place d metres along is on. */
    private fun piece(d: Double): Int {
        var lo = 0
        var hi = along.size - 1
        while (hi - lo > 1) {
            val mid = (lo + hi) / 2
            if (along[mid] <= d) lo = mid else hi = mid
        }
        return lo
    }

    fun hiddenAt(d: Double) = hidden[piece(d.coerceIn(0.0, length))]

    fun pointAt(d: Double): Pair<Double, Double> {
        val dd = d.coerceIn(0.0, length)
        val i = piece(dd)
        val span = along[i + 1] - along[i]
        val f = if (span > 0) (dd - along[i]) / span else 0.0
        return lats[i] + (lats[i + 1] - lats[i]) * f to lons[i] + (lons[i + 1] - lons[i]) * f
    }

    /** Which way the ride heads d metres along: over the 60 m before and after, so a kink in the road doesn't flip it. */
    fun headingAt(d: Double): Double {
        val a = pointAt(d - 60)
        val b = pointAt(d + 60)
        if (metres(a.first, a.second, b.first, b.second) >= 5) return bearing(a.first, a.second, b.first, b.second)
        val i = piece(d.coerceIn(0.0, length))
        return bearing(lats[i], lons[i], lats[i + 1], lons[i + 1])
    }
}

/** What the line says. */
internal sealed class Answer {
    /** No line: night, too little sun, too short, mostly underground or its road unknown. reason: for the log. */
    class Nothing(val reason: String) : Answer()
    /** The sun is up but barely reaches the side windows (high overhead, or ahead or behind). */
    object BothShade : Answer()
    /** Both sides get about the same sun. */
    object BothSun : Answer()
    /** One side, for all (9 in 10 sunny minutes or more) or most (6 to 9) of the way. */
    class OneSide(val side: Side, val allTheWay: Boolean) : Answer()
    /** One side until a stop, then the other. at: how far along the ride the stop is, from 0 to 1, for timing a notification. */
    class Split(val first: Side, val stop: String, val then: Side, val at: Double = 0.5) : Answer()
}

/**
 * Which side to sit on, worked out from the ride's road and the sun. Every 20 seconds of the ride it takes where the bus
 * is (at an even speed along the road, from when it leaves to when it arrives), which way it heads, and where the sun
 * is, and adds up the direct sun on each side's windows: its strength times how square it hits a side window. In a
 * tunnel, on a stretch whose road isn't known, and with the sun down, nothing is added.
 */
internal object Seat {
    private const val STEP_SEC = 20L
    /** Less direct sun than about 2 minutes of strong sun over the whole ride (dusk, say): no line. */
    private const val MIN_SUN = 2.0
    /** The sunnier side gets less than this on average, as a part of full sun, or less than 1.5 minutes of full sun in
     *  all: neither side really gets sun. */
    private const val SHADE_BOTH = 0.1
    private const val MIN_SIDE = 1.5
    /** The sun's average strength while up, as a part of full sun, above which it's strong (not near the horizon). */
    private const val STRONG = 0.4
    /** The sunnier side's share of all the sun on the windows: 9 in 10 or more is "all the way", 6 to 9 "most of the way",
     *  below 6 both sides are about alike. */
    private const val ALL_THE_WAY = 0.9
    private const val MOST = 0.6
    /** A split: each part at least 10 minutes, each with one side clearly sunnier (3 in 4), on opposite sides. */
    private const val SPLIT_PART_SEC = 10 * 60.0
    private const val SPLIT_SHARE = 0.75
    /** More than half the ride in tunnels or on unknown road: no line. */
    private const val MOST_HIDDEN = 0.5

    /** The answer, with the sun on each side (in minutes of full sun) for the log. */
    class Result(val answer: Answer, val left: Double, val right: Double)

    private class Sample(val along: Double, val seconds: Double, val left: Double, val right: Double, val sunUp: Boolean)

    fun work(track: Track, dep: Long, arr: Long, want: Want): Result {
        val duration = arr - dep
        if (duration <= 0) return Result(Answer.Nothing("no time"), 0.0, 0.0)
        if (track.length < 300) return Result(Answer.Nothing("no road to follow"), 0.0, 0.0)

        val n = ceil(duration.toDouble() / STEP_SEC).toInt()
        val dt = duration.toDouble() / n
        val samples = ArrayList<Sample>(n)
        var hiddenSec = 0.0
        var left = 0.0
        var right = 0.0
        var possible = 0.0
        var sunUpSec = 0.0
        for (i in 0 until n) {
            val f = (i + 0.5) / n
            val d = f * track.length
            if (track.hiddenAt(d)) { hiddenSec += dt; continue }
            val (lat, lon) = track.pointAt(d)
            val sun = Sun.at(lat, lon, dep + (f * duration).toLong())
            val light = Sun.directLight(sun.elevation)
            if (light <= 0) { samples += Sample(d, dt, 0.0, 0.0, false); continue }
            val minutes = dt / 60
            val onWindows = light * cos(sun.elevation * PI / 180) * minutes
            val across = sin((sun.azimuth - track.headingAt(d)) * PI / 180)
            val l = if (across < 0) -across * onWindows else 0.0
            val r = if (across > 0) across * onWindows else 0.0
            left += l
            right += r
            possible += light * minutes
            sunUpSec += dt
            samples += Sample(d, dt, l, r, true)
        }

        fun result(a: Answer) = Result(a, left, right)
        if (hiddenSec / duration > MOST_HIDDEN) return result(Answer.Nothing("mostly underground or on unknown road"))
        if (possible < MIN_SUN) return result(Answer.Nothing("too little sun"))
        val sunnier = if (right > left) Side.RIGHT else Side.LEFT
        val most = max(left, right)
        val sunUpMin = sunUpSec / 60
        val strong = possible / sunUpMin >= STRONG
        // Almost no sun on either side's windows. With strong sun that's because it's high, ahead or behind: "shade on both
        // sides". With weak sun near sunrise or sunset: no line, as at night.
        if (most < MIN_SIDE) return result(if (strong) Answer.BothShade else Answer.Nothing("weak sun"))
        // Strong sun that barely reaches the windows: shade on both sides. Low, weak sun is told like any other: it shines
        // straight into the eyes through a side window.
        if (strong && most / sunUpMin < SHADE_BOTH) return result(Answer.BothShade)
        val share = most / (left + right)
        fun pick(s: Side) = if (want == Want.SHADE) s.other else s
        if (share >= ALL_THE_WAY) return result(Answer.OneSide(pick(sunnier), true))
        split(track, samples)?.let { (sides, stop, at) -> return result(Answer.Split(pick(sides.first), stop, pick(sides.second), at / track.length)) }
        if (share < MOST) return result(Answer.BothSun)
        return result(Answer.OneSide(pick(sunnier), false))
    }

    /** The best stop to switch sides at: the sunnier sides before and after it, the stop, and how far along it is; or none. */
    private fun split(track: Track, samples: List<Sample>): Triple<Pair<Side, Side>, String, Double>? {
        var best: Triple<Pair<Side, Side>, String, Double>? = null
        var bestScore = 0.0
        var bestMiddle = Double.MAX_VALUE
        // Not the first stop or the last: a switch there is no switch.
        for ((name, at) in track.stops.drop(1).dropLast(1)) {
            // A stop with no name can't be named in the line.
            if (name.isBlank()) continue
            val a = part(samples.filter { it.along < at }) ?: continue
            val b = part(samples.filter { it.along >= at }) ?: continue
            if (a.first == b.first) continue
            val score = minOf(a.second, b.second)
            val middle = kotlin.math.abs(at - track.length / 2)
            if (score > bestScore || (score == bestScore && middle < bestMiddle)) {
                best = Triple(a.first to b.first, name, at)
                bestScore = score
                bestMiddle = middle
            }
        }
        return best
    }

    /** One part of a split: its sunnier side and how clearly, when it's long enough and sunny enough to count. */
    private fun part(samples: List<Sample>): Pair<Side, Double>? {
        if (samples.sumOf { it.seconds } < SPLIT_PART_SEC) return null
        val l = samples.sumOf { it.left }
        val r = samples.sumOf { it.right }
        val sunUpMin = samples.filter { it.sunUp }.sumOf { it.seconds } / 60
        if (sunUpMin <= 0 || max(l, r) / sunUpMin < SHADE_BOTH) return null
        val share = max(l, r) / (l + r)
        if (share < SPLIT_SHARE) return null
        return (if (r > l) Side.RIGHT else Side.LEFT) to share
    }
}
