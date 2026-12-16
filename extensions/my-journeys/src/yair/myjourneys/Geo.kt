package yair.myjourneys

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/** Distances and roads. A road is (lat, lon, lat, lon, ...) or, kept, a Google encoded polyline at five decimals. */
internal object Geo {
    /** In Israel or right beside it: what the map shows. */
    fun home(lat: Double, lon: Double) = lat in 29.3..33.6 && lon in 34.0..36.1

    /** A ride without its road follows it about this much further than straight (the figure Kav itself uses). */
    const val DETOUR = 1.25

    fun metres(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).let { it * it } + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).let { it * it }
        return 2 * 6_371_000.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    fun length(p: DoubleArray): Double {
        var m = 0.0
        var i = 2
        while (i + 1 < p.size) { m += metres(p[i - 2], p[i - 1], p[i], p[i + 1]); i += 2 }
        return m
    }

    fun decode(s: String): DoubleArray {
        val out = ArrayList<Double>(s.length / 2)
        var i = 0
        var lat = 0L
        var lon = 0L
        fun next(): Long? {
            var shift = 0
            var v = 0L
            while (i < s.length) {
                val b = s[i++].code - 63
                if (b < 0 || shift > 60) return null
                v = v or ((b and 31).toLong() shl shift)
                shift += 5
                if (b < 32) return if (v and 1L != 0L) (v shr 1).inv() else v shr 1
            }
            return null
        }
        while (i < s.length) {
            lat += next() ?: break
            lon += next() ?: break
            out += lat / 1e5
            out += lon / 1e5
        }
        return out.toDoubleArray()
    }

    fun encode(p: DoubleArray): String {
        val sb = StringBuilder()
        var lat = 0L
        var lon = 0L
        fun put(d: Long) {
            var v = if (d < 0) (d shl 1).inv() else d shl 1
            while (v >= 32) { sb.append(((32L or (v and 31)) + 63).toInt().toChar()); v = v shr 5 }
            sb.append((v + 63).toInt().toChar())
        }
        var i = 0
        while (i + 1 < p.size) {
            val a = (p[i] * 1e5).roundToLong()
            val b = (p[i + 1] * 1e5).roundToLong()
            put(a - lat); put(b - lon)
            lat = a; lon = b
            i += 2
        }
        return sb.toString()
    }

    /** How far a place is from a road, in metres. along: how far along it that is, 0 to 1. */
    fun off(lat: Double, lon: Double, p: DoubleArray, along: DoubleArray? = null): Double {
        val k = cos(Math.toRadians(lat)) * 111_320.0
        var best = Double.MAX_VALUE
        var gone = 0.0; var at = 0.0
        var i = 2
        while (i + 1 < p.size) {
            val ax = (p[i - 1] - lon) * k; val ay = (p[i - 2] - lat) * 110_574.0
            val dx = (p[i + 1] - lon) * k - ax; val dy = (p[i] - lat) * 110_574.0 - ay
            val len = dx * dx + dy * dy
            val t = if (len == 0.0) 0.0 else ((-ax * dx - ay * dy) / len).coerceIn(0.0, 1.0)
            val far = hypot(ax + t * dx, ay + t * dy); val long = sqrt(len)
            if (far < best) { best = far; at = gone + t * long }
            gone += long
            i += 2
        }
        if (along != null) along[0] = if (gone > 0) at / gone else 0.0
        return best
    }

    /** The same road with fewer points: none further than about this many metres from it (Douglas-Peucker). */
    fun simplify(p: DoubleArray, metres: Double): DoubleArray {
        val n = p.size / 2
        if (n < 3) return p
        val keep = BooleanArray(n)
        keep[0] = true; keep[n - 1] = true
        val k = cos(Math.toRadians(p[0]))
        val tolerance = metres / 111_200.0
        val todo = ArrayDeque<IntArray>()
        todo.add(intArrayOf(0, n - 1))
        while (todo.isNotEmpty()) {
            val (a, b) = todo.removeLast()
            val ax = p[a * 2 + 1] * k; val ay = p[a * 2]
            val dx = p[b * 2 + 1] * k - ax; val dy = p[b * 2] - ay
            val len = dx * dx + dy * dy
            var far = 0.0
            var at = -1
            for (i in a + 1 until b) {
                val px = p[i * 2 + 1] * k - ax; val py = p[i * 2] - ay
                val t = if (len == 0.0) 0.0 else ((px * dx + py * dy) / len).coerceIn(0.0, 1.0)
                val d = hypot(px - t * dx, py - t * dy)
                if (d > far) { far = d; at = i }
            }
            if (at > 0 && far > tolerance) { keep[at] = true; todo.add(intArrayOf(a, at)); todo.add(intArrayOf(at, b)) }
        }
        val out = ArrayList<Double>()
        for (i in 0 until n) if (keep[i]) { out += p[i * 2]; out += p[i * 2 + 1] }
        return out.toDoubleArray()
    }

    /** The road up to this share of its length. */
    fun upTo(p: DoubleArray, share: Double): DoubleArray = cut(p, 0.0, length(p) * share.coerceIn(0.0, 1.0))

    /** The road between two distances along it, in metres. Empty when nothing is left. */
    fun cut(p: DoubleArray, from: Double, to: Double): DoubleArray {
        if (p.size < 4 || to <= from) return DoubleArray(0)
        val out = ArrayList<Double>()
        var m = 0.0
        var i = 2
        while (i + 1 < p.size) {
            val d = metres(p[i - 2], p[i - 1], p[i], p[i + 1])
            fun at(x: Double) = if (d <= 0) 0.0 else ((x - m) / d).coerceIn(0.0, 1.0)
            if (m + d >= from && m <= to) {
                val a = at(from); val b = at(to)
                if (out.isEmpty()) { out += p[i - 2] + (p[i] - p[i - 2]) * a; out += p[i - 1] + (p[i + 1] - p[i - 1]) * a }
                out += p[i - 2] + (p[i] - p[i - 2]) * b; out += p[i - 1] + (p[i + 1] - p[i - 1]) * b
            }
            m += d
            i += 2
        }
        return out.toDoubleArray()
    }

    fun good(lat: Double, lon: Double) = !lat.isNaN() && !lon.isNaN() && (abs(lat) > 0.01 || abs(lon) > 0.01)
}
