package il.yair.weather

import kav.kavapp.api.Kav
import org.json.JSONArray
import org.json.JSONObject

/**
 * What this extension asks Kav for, through Kav's own API 5 calls (no reaching into Kav's code). The approach
 * is Noam's, from his API 5 port of Weather:
 *  - `kav.prefs()`: the rider's display settings, whose "clock" is 12 or 24, the clock every time in Kav is shown in.
 *  - `kav.stops({"code": N})`: a ministry stop from Kav's timetable on the phone, with its lat, lon and town; and
 *    `kav.stops({"near": [lat, lon]})` for the town of a place with no stop.
 */
class KavBridge(private val kav: Kav) {

    /** Kav's clock pattern now ("HH:mm" or "h:mm a"), read each time so a change in Kav's settings shows at once. */
    fun clockPattern(): String {
        val clock = runCatching { JSONObject(kav.prefs()).optInt("clock", 0) }.getOrDefault(0)
        return when (clock) {
            12 -> "h:mm a"
            24 -> "HH:mm"
            else -> if (android.text.format.DateFormat.is24HourFormat(kav.context())) "HH:mm" else "h:mm a"
        }
    }

    /** A ministry stop from Kav's timetable: where it is, and its town's number in Towns (0: none near). */
    class Stop(val lat: Double, val lon: Double, val town: Int)

    private val stops = HashMap<Int, Stop>()
    private val towns = HashMap<String, Int>()

    /** Whether Kav's timetable has loaded (it answers nothing until then). */
    fun timetableReady(): Boolean = try { kav.stops("""{"code": 0, "limit": 1}""") != null } catch (e: Exception) { false }

    /** A ministry stop from Kav's timetable, or null (no timetable yet, or an unknown stop). */
    fun stop(code: Int): Stop? {
        if (code <= 0) return null
        synchronized(stops) { stops[code]?.let { return it } }
        val found = try {
            val s = JSONArray(kav.stops(JSONObject().put("code", code).put("limit", 1).toString()) ?: return null).optJSONObject(0) ?: return null
            val la = s.optDouble("lat", 0.0)
            val lo = s.optDouble("lon", 0.0)
            if (la == 0.0 && lo == 0.0) return null
            Stop(la, lo, townOf(code, city(s), la, lo))
        } catch (e: Exception) {
            kav.log("can't read stop $code from Kav's timetable: $e")
            return null
        }
        synchronized(stops) { stops[code] = found }
        return found
    }

    /** A stop's town: a station's from the list, else the one the timetable names, else the nearest. */
    private fun townOf(code: Int, city: String, lat: Double, lon: Double): Int =
        Towns.ofStation(code).takeIf { it > 0 } ?: Towns.called(city, lat, lon).takeIf { it > 0 } ?: Towns.near(lat, lon)

    private fun city(s: JSONObject) = if (s.isNull("city")) "" else s.optString("city").trim()

    /**
     * The town of a place with no stop of its own (the rider's location, a saved place): the nearest stop's, so a home
     * in Herzliya is in Herzliya though a kibbutz's middle is nearer; with no stop within 1.5 km, the nearest town. 0
     * when none is near.
     */
    fun townNear(lat: Double, lon: Double): Int {
        val key = String.format(java.util.Locale.US, "%.3f,%.3f", lat, lon)
        synchronized(towns) { towns[key]?.let { return it } }
        val town = try {
            val answer = kav.stops(JSONObject().put("near", JSONArray().put(lat).put(lon)).put("limit", 1).toString())
                ?: return Towns.near(lat, lon)   // no timetable yet: not kept, it's asked again next time
            val s = JSONArray(answer).optJSONObject(0)
            if (s != null && s.optDouble("metres", 1e9) <= 1_500) townOf(s.optInt("code"), city(s), s.optDouble("lat"), s.optDouble("lon"))
            else Towns.near(lat, lon)
        } catch (e: Exception) {
            return Towns.near(lat, lon)
        }
        synchronized(towns) { towns[key] = town }
        return town
    }

    /** Whether the rider shows stop and town names in Hebrew in Kav (its "stopNames" setting; else Kav's language). */
    fun hebrewPlaceNames(): Boolean {
        val names = runCatching { JSONObject(kav.prefs()).optString("stopNames") }.getOrDefault("")
        return if (names == "he" || names == "en") names == "he" else kav.locale() == "he"
    }
}
