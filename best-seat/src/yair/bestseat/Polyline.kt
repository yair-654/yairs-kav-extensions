package yair.bestseat

/**
 * A ride's road as Kav gives it to extensions (Kav 5.2.5 and later): Google's encoded polyline at five decimal places.
 * A broken one gives the points read before it broke.
 */
internal object Polyline {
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
