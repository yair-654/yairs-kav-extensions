package yair.bestseat

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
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
 * unknown: per piece between two points, true for a long stretch whose road isn't known (only the stops at each end).
 * tunnels: the stretches, from one place along the road to another, in a tunnel. The sun can't be worked out on either.
 * stops: where each stop is along the road, for naming a split.
 */
internal class Track private constructor(
    private val lats: DoubleArray,
    private val lons: DoubleArray,
    private val along: DoubleArray,
    private val unknown: BooleanArray,
    private val tunnels: List<Pair<Double, Double>>,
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
            val unknown = BooleanArray(road.size - 1)
            if (onlyStops) for (i in unknown.indices) unknown[i] = along[i + 1] - along[i] > UNKNOWN_GAP_M

            val at = places(lats, lons, along, stops)
            // Between two tunnel stations in a row, the ride is in the tunnel.
            val tunnels = (0 until stops.size - 1).filter { stops[it].underground && stops[it + 1].underground }.map { at[it] to at[it + 1] }
            return Track(lats, lons, along, unknown, tunnels, stops.indices.map { stops[it].name to at[it] }, onlyStops)
        }

        /** The road's ends are the ride's first and last stops, when they are this near them. */
        private const val ROAD_END_M = 150.0

        /**
         * How far along the road each stop is. All of them are matched together: in their order, as near the road as they
         * can be in all. One by one, each to the nearest place on the road, goes wrong where a bus drives into a
         * neighbourhood and comes back on the same road: a stop on the way in can be nearer a point of the way back, and
         * every stop after it is then pushed along too.
         */
        private fun places(lats: DoubleArray, lons: DoubleArray, along: DoubleArray, stops: List<StopIn>): DoubleArray {
            val n = stops.size
            val pieces = along.size - 1
            val out = DoubleArray(n)
            if (n == 0) return out
            // Flat metres around the ride's start: exact enough for telling which piece of road a stop is nearest.
            val perLat = 111_195.0
            val perLon = perLat * cos(rad(lats[0]))
            val px = DoubleArray(along.size) { (lons[it] - lons[0]) * perLon }
            val py = DoubleArray(along.size) { (lats[it] - lats[0]) * perLat }
            // best[j]: the least the stops so far can be off the road in all, with the last of them on piece j or before it.
            // on[k][j]: the piece stop k is on then. spot[k][j]: how far along the road stop k is when it's on piece j.
            var best = DoubleArray(pieces)
            val on = Array(n) { IntArray(pieces) }
            val spot = Array(n) { FloatArray(pieces) }
            for (k in 0 until n) {
                val x = (stops[k].lon - lons[0]) * perLon
                val y = (stops[k].lat - lats[0]) * perLat
                val atStart = k == 0 && hypot(x - px[0], y - py[0]) <= ROAD_END_M
                val atEnd = k > 0 && k == n - 1 && hypot(x - px[pieces], y - py[pieces]) <= ROAD_END_M
                val now = DoubleArray(pieces)
                var least = Double.MAX_VALUE
                var leastOn = 0
                for (j in 0 until pieces) {
                    val dx = px[j + 1] - px[j]
                    val dy = py[j + 1] - py[j]
                    val f = when {
                        atStart -> 0.0
                        atEnd -> 1.0
                        else -> (((x - px[j]) * dx + (y - py[j]) * dy) / max(dx * dx + dy * dy, 1e-9)).coerceIn(0.0, 1.0)
                    }
                    spot[k][j] = (along[j] + (along[j + 1] - along[j]) * f).toFloat()
                    val off = when {
                        atStart -> if (j == 0) 0.0 else FAR
                        atEnd -> if (j == pieces - 1) 0.0 else FAR
                        else -> hypot(x - (px[j] + dx * f), y - (py[j] + dy * f))
                    }
                    val total = best[j] + off
                    if (total < least) { least = total; leastOn = j }
                    now[j] = least
                    on[k][j] = leastOn
                }
                best = now
            }
            var j = pieces - 1
            for (k in n - 1 downTo 0) {
                j = on[k][j]
                out[k] = spot[k][j].toDouble()
            }
            // Two stops on one long piece keep their order too.
            for (k in 1 until n) if (out[k] < out[k - 1]) out[k] = out[k - 1]
            return out
        }

        private const val FAR = 1e9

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

    /** Where the sun can't be worked out: in a tunnel, or on a long stretch whose road isn't known. */
    fun hiddenAt(d: Double) = unknown[piece(d.coerceIn(0.0, length))] || tunnels.any { d >= it.first && d < it.second }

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
    /** One side, for all (9 in 10 of the sun or more) or most (6 to 9) of the way. */
    class OneSide(val side: Side, val allTheWay: Boolean) : Answer()
    /** One side until a stop, then the other. at: how far along the ride the stop is, from 0 to 1, for timing a notification. */
    class Split(val first: Side, val stop: String, val then: Side, val at: Double = 0.5) : Answer()
}

/**
 * Which side to sit on, worked out from the ride's road and the sun. Every 20 seconds of the ride it takes where the bus
 * is (at an even speed along the road, from when it leaves to when it arrives), which way it heads, and where the sun
 * is. For each side it adds up two things: the minutes the sun shines in from that side, and the direct sun on its
 * windows (its strength times how square it hits them). The minutes are what a rider feels, so they weigh most; the sun
 * on the windows tells what's left: whether there's enough sun to speak of, and which side has less when it's almost
 * straight ahead or behind. In a tunnel, on a stretch whose road isn't known, and with the sun down, nothing is added.
 */
internal object Seat {
    private const val STEP_SEC = 20L
    /** Less direct sun than about 2 minutes of strong sun over the whole ride (dusk, say): no line. */
    private const val MIN_SUN = 2.0
    /** The sunnier side gets less than this on average, as a part of full sun, or less than 1.5 minutes of full sun in
     *  all: neither side really gets sun. */
    private const val SHADE_BOTH = 0.1
    private const val MIN_SIDE = 1.5
    /** A ride too short for MIN_SIDE still has a sunny side when that side gets at least this much on average. */
    private const val SHORT_SUNNY = 0.25
    /** The sun's average strength while up, as a part of full sun, above which it's strong (not near the horizon). */
    private const val STRONG = 0.4
    /** Sun nearer than this to straight ahead or behind (in degrees) doesn't count as shining in from a side: the seats
     *  and people in front mostly block it. */
    private const val AHEAD_DEG = 20.0
    /** The sunnier side's share of all the sun (its minutes and what's on the windows): 9 in 10 or more is "all the way", 6 to 9 "most of the way",
     *  below 6 both sides are about alike. */
    private const val ALL_THE_WAY = 0.9
    private const val MOST = 0.6
    /** Switching sides at a stop is worth it when it saves at least this many minutes of sun over the better side alone
     *  (in sun mode: when it gives as many more). */
    private const val SWITCH_SAVES_MIN = 5.0
    /** More than half the ride in tunnels or on unknown road: no line. */
    private const val MOST_HIDDEN = 0.5

    /**
     * The answer, and for the log: the minutes the sun shines in from each side, the sun on each side's windows (in minutes
     * of full sun), and the best stop to switch at, if any, with what switching there saves.
     */
    class Result(val answer: Answer, val left: Double, val right: Double, val leftMinutes: Double = 0.0,
                 val rightMinutes: Double = 0.0, val switch: String = "")

    /** A piece of the ride: how far along it is, and, for each side, its minutes of sun and the sun on its windows. */
    private class Sample(val along: Double, val leftMin: Double, val rightMin: Double, val left: Double, val right: Double)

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
        var leftMin = 0.0
        var rightMin = 0.0
        val aside = sin(AHEAD_DEG * PI / 180)
        for (i in 0 until n) {
            val f = (i + 0.5) / n
            val d = f * track.length
            if (track.hiddenAt(d)) { hiddenSec += dt; continue }
            val (lat, lon) = track.pointAt(d)
            val sun = Sun.at(lat, lon, dep + (f * duration).toLong())
            val light = Sun.directLight(sun.elevation)
            if (light <= 0) continue
            val minutes = dt / 60
            val onWindows = light * cos(sun.elevation * PI / 180) * minutes
            val across = sin((sun.azimuth - track.headingAt(d)) * PI / 180)
            val l = if (across < 0) -across * onWindows else 0.0
            val r = if (across > 0) across * onWindows else 0.0
            left += l
            right += r
            possible += light * minutes
            sunUpSec += dt
            // Shining in from a side: well off straight ahead, and, unless it's low and weak, not so high that it hardly
            // comes in through a side window.
            val shines = abs(across) >= aside && (light < STRONG || light * cos(sun.elevation * PI / 180) * abs(across) >= SHADE_BOTH)
            val lm = if (shines && across < 0) minutes else 0.0
            val rm = if (shines && across > 0) minutes else 0.0
            leftMin += lm
            rightMin += rm
            samples += Sample(d, lm, rm, l, r)
        }

        var switch = ""
        fun result(a: Answer) = Result(a, left, right, leftMin, rightMin, switch)
        if (hiddenSec / duration > MOST_HIDDEN) return result(Answer.Nothing("mostly underground or on unknown road"))
        if (possible < MIN_SUN) return result(Answer.Nothing("too little sun"))
        val most = max(left, right)
        val sunUpMin = sunUpSec / 60
        val strong = possible / sunUpMin >= STRONG
        // Almost no sun on either side's windows. With strong sun that's because it's high, ahead or behind: "shade on both
        // sides". With weak sun near sunrise or sunset: no line, as at night.
        // A short ride gets little sun in all, so there it goes by the average.
        if (most < MIN_SIDE && !(strong && most / sunUpMin >= SHORT_SUNNY)) return result(if (strong) Answer.BothShade else Answer.Nothing("weak sun"))
        // Strong sun that barely reaches the windows: shade on both sides. Low, weak sun is told like any other: it shines
        // straight into the eyes through a side window.
        if (strong && most / sunUpMin < SHADE_BOTH) return result(Answer.BothShade)
        val sunLeft = leftMin + left
        val sunRight = rightMin + right
        val sunnier = if (sunRight > sunLeft) Side.RIGHT else Side.LEFT
        val share = max(sunLeft, sunRight) / (sunLeft + sunRight)
        fun pick(s: Side) = if (want == Want.SHADE) s.other else s

        val best = bestSwitch(track, samples)
        if (best != null) {
            val saves = minOf(leftMin, rightMin) - best.minutes
            val worth = saves >= SWITCH_SAVES_MIN
            switch = "best switch at ${best.stop} saves %.1f min".format(java.util.Locale.US, saves) +
                if (worth) "" else " (under ${SWITCH_SAVES_MIN.toInt()}, so not offered)"
            if (worth) return result(Answer.Split(pick(best.first), best.stop, pick(best.first.other), best.along / track.length))
        } else switch = "no stop to switch at"
        if (share >= ALL_THE_WAY) return result(Answer.OneSide(pick(sunnier), true))
        if (share < MOST) return result(Answer.BothSun)
        return result(Answer.OneSide(pick(sunnier), false))
    }

    /** A stop to switch sides at. first: the side the sun is on before it. minutes: the minutes of sun left over, from the
     *  other side than that before the stop, and from that side after it. */
    private class Switch(val first: Side, val stop: String, val along: Double, val minutes: Double, val score: Double)

    /**
     * The stop where switching sides leaves the least sun: the fewest minutes of it, and then the least on the windows;
     * of stops that are alike, the one nearest the middle of the ride. null when no stop can be named.
     */
    private fun bestSwitch(track: Track, samples: List<Sample>): Switch? {
        // Not the first stop or the last: a switch there is no switch. A stop with no name can't be named in the line.
        val stops = track.stops.drop(1).dropLast(1).filter { it.first.isNotBlank() && it.second > 0 && it.second < track.length }
        if (stops.isEmpty() || samples.isEmpty()) return null
        // The sun before each sample, added up once, so each stop is a subtraction.
        val n = samples.size
        val leftMin = DoubleArray(n + 1); val rightMin = DoubleArray(n + 1)
        val left = DoubleArray(n + 1); val right = DoubleArray(n + 1)
        for ((i, s) in samples.withIndex()) {
            leftMin[i + 1] = leftMin[i] + s.leftMin; rightMin[i + 1] = rightMin[i] + s.rightMin
            left[i + 1] = left[i] + s.left; right[i + 1] = right[i] + s.right
        }
        var best: Switch? = null
        var i = 0
        for ((name, at) in stops) {
            while (i < n && samples[i].along < at) i++
            for (first in Side.values()) {
                // The sun on the left before and on the right after, or the other way round: what's left over is the rest.
                val sunLeftFirst = first == Side.LEFT
                val minutes = if (sunLeftFirst) rightMin[i] + leftMin[n] - leftMin[i] else leftMin[i] + rightMin[n] - rightMin[i]
                val windows = if (sunLeftFirst) right[i] + left[n] - left[i] else left[i] + right[n] - right[i]
                val score = minutes + windows
                val b = best
                val middle = track.length / 2
                if (b == null || score < b.score - 1e-6 || (score < b.score + 1e-6 && abs(at - middle) < abs(b.along - middle)))
                    best = Switch(first, name, at, minutes, score)
            }
        }
        return best
    }
}
