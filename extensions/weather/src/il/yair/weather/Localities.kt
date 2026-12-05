package il.yair.weather

import kotlin.math.cos

/**
 * Every locality in Israel, from the Central Bureau of Statistics' list, built in (LocalityData.kt): a stop's own
 * village, kibbutz, moshav or town, found on the phone, offline.
 *
 * Kav's timetable names a small village's stops by its regional council ("Emek HaMa'ayanot" for Tirat Zevi), so:
 * a stop whose Kav town is itself a locality near it (a city, a town) keeps it; otherwise (a regional council) it's the
 * locality nearest the stop, within 2 km; otherwise Kav's town as it is. Going by Kav's town first keeps a stop at the
 * edge of a big city in that city, even when a neighbouring town's centre is nearer.
 */
internal object Localities {

    class Locality(val he: String, val en: String, val lat: Double, val lon: Double) {
        fun name(hebrew: Boolean) = if (hebrew) he else en.ifEmpty { he }
    }

    private const val NEAR_KM = 2.0
    private const val TOWN_KM = 15.0

    private val list: List<Locality> by lazy {
        val out = ArrayList<Locality>(1500)
        for (chunk in LocalityData.CHUNKS) for (line in chunk.split('\n')) {
            val f = line.split('|')
            if (f.size < 5) continue
            val lat = f[3].toDoubleOrNull() ?: continue
            val lon = f[4].toDoubleOrNull() ?: continue
            out += Locality(f[1], f[2], lat, lon)
        }
        out
    }

    private val byName: Map<String, Locality> by lazy {
        val m = HashMap<String, Locality>(list.size * 2)
        for (l in list) { m.putIfAbsent(key(l.he), l); if (l.en.isNotEmpty()) m.putIfAbsent(key(l.en), l) }
        m
    }

    /** A name to compare by: no case, spaces, dashes, quotes or apostrophes ("Bet She'an" and "Bet Shean" match). */
    fun key(name: String): String = name.lowercase().filter { it.isLetterOrDigit() }

    /** The locality for a stop: Kav's town (shown as Kav shows it), where it is. Null to keep Kav's town as it is. */
    fun of(kavTown: String, lat: Double, lon: Double): Locality? {
        if (lat == 0.0 && lon == 0.0) return null
        if (kavTown.isNotEmpty()) byName[key(kavTown)]?.let { if (km(it, lat, lon) <= TOWN_KM) return it }
        return nearest(lat, lon)?.takeIf { km(it, lat, lon) <= NEAR_KM }
    }

    private fun nearest(lat: Double, lon: Double): Locality? {
        val k = cos(Math.toRadians(lat))
        var best: Locality? = null
        var bestD = Double.MAX_VALUE
        for (p in list) {
            val dy = p.lat - lat
            val dx = (p.lon - lon) * k
            val d = dx * dx + dy * dy
            if (d < bestD) { bestD = d; best = p }
        }
        return best
    }

    private fun km(p: Locality, lat: Double, lon: Double): Double {
        val dy = (p.lat - lat) * 111.2
        val dx = (p.lon - lon) * 111.2 * cos(Math.toRadians(lat))
        return Math.sqrt(dx * dx + dy * dy)
    }
}
