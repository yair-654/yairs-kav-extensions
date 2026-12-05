package yair.wakemeup

import kotlin.math.cos
import kotlin.math.hypot

/**
 * A ride's real road, as Kav 5.2.5 and later give it to extensions: the leg's "shape", an encoded polyline from the
 * stop you board at to the stop you get off at. It answers how far along the road you are, so the time left to your
 * stop is measured by road, not in a straight line (which rang far too early on roads that bend or loop).
 */
class Road private constructor(private val lat: DoubleArray, private val lon: DoubleArray) {
    private val along = DoubleArray(lat.size)
    private val kx: Double
    private val ky = 110_540.0

    init {
        kx = 111_320.0 * cos(Math.toRadians(lat.average()))
        for (i in 1 until lat.size) along[i] = along[i - 1] + metres(i - 1, i)
    }

    /** The road's length, from the boarding stop to the stop you get off at. */
    val length: Double get() = along.last()

    /** Where a place is on the road: metres from its start, and how far off the road it is. */
    class Spot(val along: Double, val off: Double)

    /**
     * The nearest point of the road to (lat, lon). Near a loop the road passes the same place twice, so with a
     * previous position known, only the stretch from a little behind it onwards counts.
     */
    fun locate(la: Double, lo: Double, after: Double? = null): Spot {
        var best: Spot? = null
        val from = (after ?: 0.0) - 300.0
        for (i in 0 until lat.size - 1) {
            if (along[i + 1] < from) continue
            // In local metres, with the segment's start at 0.
            val ax = 0.0; val ay = 0.0
            val bx = (lon[i + 1] - lon[i]) * kx; val by = (lat[i + 1] - lat[i]) * ky
            val px = (lo - lon[i]) * kx; val py = (la - lat[i]) * ky
            val len2 = bx * bx + by * by
            val t = if (len2 <= 0.0) 0.0 else ((px * bx + py * by) / len2).coerceIn(0.0, 1.0)
            val off = hypot(px - (ax + t * bx), py - (ay + t * by))
            if (best == null || off < best.off) best = Spot(along[i] + t * (along[i + 1] - along[i]), off)
        }
        return best ?: Spot(0.0, Double.MAX_VALUE)
    }

    private fun metres(i: Int, j: Int) = hypot((lon[j] - lon[i]) * kx, (lat[j] - lat[i]) * ky)

    companion object {
        /** From the leg's encoded shape; null when there's no usable road (fewer than two points). */
        fun of(encoded: String?): Road? {
            val pts = decode(encoded)
            if (pts.size < 2) return null
            return Road(DoubleArray(pts.size) { pts[it].first }, DoubleArray(pts.size) { pts[it].second })
        }

        /** Google's encoded polyline at five decimal places, as Kav encodes it. A broken one gives the points before it broke. */
        fun decode(encoded: String?): List<Pair<Double, Double>> {
            if (encoded.isNullOrEmpty()) return emptyList()
            val out = ArrayList<Pair<Double, Double>>(encoded.length / 4)
            var i = 0
            var lat = 0L
            var lon = 0L
            fun next(): Long? {
                var shift = 0
                var result = 0L
                while (true) {
                    if (i >= encoded.length || shift > 60) return null
                    val b = encoded[i++].code - 63
                    if (b < 0) return null
                    result = result or ((b and 0x1f).toLong() shl shift)
                    shift += 5
                    if (b < 0x20) break
                }
                return if (result and 1L != 0L) (result shr 1).inv() else result shr 1
            }
            while (i < encoded.length) {
                lat += next() ?: break
                lon += next() ?: break
                val la = lat / 1e5
                val lo = lon / 1e5
                if (la < -90 || la > 90 || lo < -180 || lo > 180) break
                out += la to lo
            }
            return out
        }
    }
}
