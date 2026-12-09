package yair.bestseat

import kav.kavapp.api.Kav
import org.json.JSONArray
import org.json.JSONObject

/**
 * The stations whose stretches between them are in a tunnel, where the sun can't reach. Kav's timetable doesn't say
 * which stops are underground, so they're listed here, and found in Kav's own timetable on the phone by name, only
 * among light rail stops, and only inside Gush Dan, so no bus stop or other city's station with the same name is taken.
 * What's found is written in the extension's log, to check.
 *
 * The Tel Aviv Red Line's ten underground stations (NTA, as reported by Walla, Time Out and Mako): Em HaMoshavot,
 * Aharonovich, Ben Gurion, Bialik, Abba Hillel, Arlozorov, Shaul HaMelech, Yehudit, Carlebach and Allenby. Elifelet is
 * just outside the tunnel. The Carmelit, all underground, is left out by its kind instead (Rides.kt). Add new lines'
 * underground stations here as they open: the Purple and Green Lines and Jerusalem's Blue Line.
 */
internal class Underground(private val kav: Kav) {
    private companion object {
        val STATIONS = listOf(
            "אם המושבות", "אהרונוביץ", "בן גוריון", "ביאליק", "אבא הלל",
            "ארלוזורוב", "שאול המלך", "יהודית", "קרליבך", "אלנבי",
        )
        /** Light rail: GTFS route types 0 (tram) and 12 (monorail), and 1 (metro) for when there is one. */
        val MODES = listOf(0, 12, 1)
        /** Gush Dan, around the Red Line. */
        const val SOUTH = 32.02
        const val NORTH = 32.13
        const val WEST = 34.74
        const val EAST = 34.93
    }

    @Volatile private var codes: Set<String>? = null

    /** Whether the stations were found yet: until Kav's timetable has loaded, none are. */
    val ready get() = codes != null

    fun isUnderground(stopRef: String?) = stopRef != null && codes?.contains(stopRef) == true

    /** Looks the stations up in Kav's timetable, once it has loaded. True once done. From any thread. */
    @Synchronized
    fun load(): Boolean {
        if (codes != null) return true
        val found = HashSet<String>()
        val missing = ArrayList<String>()
        val seen = LinkedHashSet<String>()
        for (name in STATIONS) {
            var hit = false
            for (mode in MODES) {
                val answer = kav.stops(JSONObject().put("name", name).put("mode", mode).put("limit", 50).toString()) ?: return false
                val stops = JSONArray(answer)
                for (i in 0 until stops.length()) {
                    val s = stops.optJSONObject(i) ?: continue
                    val lat = s.optDouble("lat", 0.0)
                    val lon = s.optDouble("lon", 0.0)
                    if (lat < SOUTH || lat > NORTH || lon < WEST || lon > EAST) continue
                    val ref = s.optString("stop").takeIf { it.isNotEmpty() } ?: continue
                    found += ref
                    seen += "${s.optString("nameHe")} ${s.optInt("code")}"
                    hit = true
                }
            }
            if (!hit) missing += name
        }
        codes = found
        kav.log("Underground stops: ${seen.joinToString(", ")}" + if (missing.isEmpty()) "" else "; not found: ${missing.joinToString(", ")}")
        return true
    }
}
