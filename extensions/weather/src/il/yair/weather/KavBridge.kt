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

    /** A ministry stop from Kav's timetable: where it is and its town (as Kav shows town names; "" when it has none). */
    class Stop(val lat: Double, val lon: Double, val town: String)

    private val stops = HashMap<Int, Stop>()
    private val towns = HashMap<String, String>()

    /** A ministry stop from Kav's timetable, or null (no timetable yet, or an unknown stop). */
    fun stop(code: Int): Stop? {
        if (code <= 0) return null
        synchronized(stops) { stops[code]?.let { return it } }
        val found = try {
            val answer = kav.stops(JSONObject().put("code", code).put("limit", 1).toString()) ?: return null
            read(JSONArray(answer)) ?: return null
        } catch (e: Exception) {
            kav.log("can't read stop $code from Kav's timetable: $e")
            return null
        }
        synchronized(stops) { stops[code] = found }
        return found
    }

    /**
     * Kav's town for a place with no stop of its own (the rider's location, a saved place): the town of the nearest
     * stop in Kav's timetable, when one is within 500 m; "" otherwise.
     */
    fun townNear(lat: Double, lon: Double): String {
        val key = String.format(java.util.Locale.US, "%.3f,%.3f", lat, lon)
        synchronized(towns) { towns[key]?.let { return it } }
        val town = try {
            val answer = kav.stops(JSONObject().put("near", JSONArray().put(lat).put(lon)).put("limit", 1).toString()) ?: return ""
            val s = JSONArray(answer).optJSONObject(0)
            if (s != null && s.optDouble("metres", 1e9) <= 500) s.optString("city").trim().takeIf { it != "null" } ?: "" else ""
        } catch (e: Exception) {
            ""
        }
        synchronized(towns) { towns[key] = town }
        return town
    }

    /** Whether the rider shows stop and town names in Hebrew in Kav (its "stopNames" setting; else Kav's language). */
    fun hebrewPlaceNames(): Boolean {
        val names = runCatching { JSONObject(kav.prefs()).optString("stopNames") }.getOrDefault("")
        return if (names == "he" || names == "en") names == "he" else kav.locale() == "he"
    }

    /**
     * A place's town as the rider should see it: its own locality from the built-in list (the village, not Kav's
     * regional council), in the language of the rider's stop names; else Kav's town as it is; "" when neither.
     */
    fun town(kavTown: String, lat: Double, lon: Double): String =
        Localities.of(kavTown, lat, lon)?.name(hebrewPlaceNames()) ?: kavTown

    private fun read(arr: JSONArray): Stop? {
        val s = arr.optJSONObject(0) ?: return null
        val la = s.optDouble("lat", 0.0)
        val lo = s.optDouble("lon", 0.0)
        if (la == 0.0 && lo == 0.0) return null
        return Stop(la, lo, s.optString("city").trim().takeIf { it != "null" } ?: "")
    }
}
