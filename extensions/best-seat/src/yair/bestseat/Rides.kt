package yair.bestseat

import kav.kavapp.api.Kav
import org.json.JSONObject

/**
 * A ride as Kav describes it to extensions (a leg of the trip, `kind` "ride"), and its answer, worked out once and kept
 * while the ride is on screen: Kav makes the line again each time the card is drawn, which is often during a ride.
 */
internal class Rides(private val kav: Kav, private val prefs: Prefs, private val underground: Underground) {
    private companion object {
        /** Kinds of ride with a left and a right to sit on: bus, trolleybus, shuttle, shared taxi (sherut); tram and light
         *  rail; metro; train. */
        val SEATED = setOf(3, 11, 711, 715, 0, 12, 1, 2)
        /** A ride's live start moving by this much gives it a new answer. */
        const val MOVED_SEC = 5 * 60L
        const val KEEP = 64
    }

    /** start, end: when the ride runs, by live times where Kav has them (Unix seconds). mode: its kind (GTFS route type). */
    class Worked(val answer: Answer, val want: Want, val start: Long, val end: Long, val mode: Int)

    private val kept = object : LinkedHashMap<String, Worked>(KEEP, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Worked>) = size > KEEP
    }

    /** The answer for a ride's leg, or null when the leg isn't a ride with sides to sit on. where: what asked, for the log. */
    fun answer(leg: JSONObject, where: String = "notification"): Worked? {
        if (leg.optString("kind") != "ride") return null
        val mode = leg.optInt("mode", -1)
        if (mode !in SEATED) return null
        val dep = leg.optLong("dep", 0L)
        val arr = leg.optLong("arr", 0L)
        if (dep <= 0 || arr <= dep) return null
        // When the ride really runs: its live times where Kav has them, so the sun is where it will be.
        val start = leg.liveTime("liveDep") ?: dep
        val end = (leg.liveTime("liveArr") ?: (arr + (start - dep))).takeIf { it > start } ?: (start + (arr - dep))
        val want = prefs.want(start)

        val key = listOf(
            leg.optString("trip"), leg.optJSONObject("from")?.optString("stop"), leg.optJSONObject("to")?.optString("stop"),
            dep, Math.floorDiv(start - dep, MOVED_SEC), want, underground.ready,
        ).joinToString("|")
        synchronized(kept) { kept[key] }?.let { return it }

        val worked = Worked(work(leg, start, end, want, where), want, start, end, mode)
        synchronized(kept) { kept[key] = worked }
        return worked
    }

    private fun work(leg: JSONObject, start: Long, end: Long, want: Want, where: String): Answer {
        val line = leg.optString("lineNumber")
        // The Carmelit runs in a tunnel all the way (Kav gives it type 7, a funicular), and isn't among SEATED.
        val stops = ArrayList<StopIn>()
        leg.optJSONArray("stopList")?.let { list ->
            for (i in 0 until list.length()) {
                val s = list.optJSONObject(i) ?: continue
                val lat = s.optDouble("lat", 0.0)
                val lon = s.optDouble("lon", 0.0)
                if (lat == 0.0 && lon == 0.0) continue
                val ref = s.optString("stop").takeIf { !s.isNull("stop") }
                stops += StopIn(s.optString("name").takeIf { !s.isNull("name") }.orEmpty(), lat, lon, underground.isUnderground(ref))
            }
        }
        val track = Track.of(Polyline.decode(leg.optString("shape")), stops)
        if (track == null) {
            kav.log("Line $line: no road and too few stops")
            return Answer.Nothing("no road")
        }
        val result = Seat.work(track, start, end, want)
        kav.log("Line $line ($where), ${end - start} s, ${want.name.lowercase()}, %s: sun on the left %.1f, on the right %.1f → %s".format(
            java.util.Locale.US, if (track.fromStops) "road: only the stops" else "road: real",
            result.left, result.right, describe(result.answer),
        ))
        return result.answer
    }

    private fun describe(a: Answer) = when (a) {
        is Answer.Nothing -> "nothing (${a.reason})"
        Answer.BothShade -> "shade on both sides"
        Answer.BothSun -> "sun on both sides"
        is Answer.OneSide -> "${a.side.name.lowercase()}, ${if (a.allTheWay) "all" else "most"} of the way"
        is Answer.Split -> "${a.first.name.lowercase()} until ${a.stop}, then ${a.then.name.lowercase()}"
    }

    /** Forgets every answer: the settings changed, or the underground stations were found. */
    fun forget() = synchronized(kept) { kept.clear() }

    private fun JSONObject.liveTime(key: String): Long? = if (isNull(key)) null else optLong(key, 0L).takeIf { it > 0 }
}
