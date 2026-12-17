package yair.bestseat

import kav.kavapp.api.Kav
import org.json.JSONObject

/**
 * A ride as Kav describes it to extensions (a leg of the trip, `kind` "ride"), and its answer, worked out once and kept
 * while the ride is on screen: Kav makes the line again each time the card is drawn, which is often during a ride.
 */
internal class Rides(
    private val kav: Kav,
    private val prefs: Prefs,
    private val underground: Underground,
    /** A light rail ride came while its underground stations aren't known: look for them again. */
    private val tunnelsNeeded: () -> Unit = {},
) {
    private companion object {
        /** Kinds of ride with a left and a right to sit on: bus, trolleybus, shuttle, shared taxi (sherut); tram and light
         *  rail; metro; train. */
        val SEATED = setOf(3, 11, 711, 715, 0, 12, 1, 2)
        val LIGHT_RAIL = setOf(0, 12, 1)
        /** A ride's live start or end moving by this much gives it a new answer. */
        const val MOVED_SEC = 5 * 60L
        const val KEEP = 64
    }

    /** start, end: when the ride runs, by live times where Kav has them (Unix seconds). mode: its kind (GTFS route type). */
    class Worked(val answer: Answer, val want: Want, val start: Long, val end: Long, val mode: Int)

    /** Goes up each time the answers are forgotten, so whoever holds on to one knows it's old. */
    @Volatile var round = 0
        private set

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
        if (mode in LIGHT_RAIL && !underground.ready) tunnelsNeeded()

        // Its line and its road too: two lines between the same stops can leave at the same minute, and Kav may have a
        // ride's road only later on.
        val key = listOf(
            leg.optString("trip"), leg.optString("line"), leg.optString("lineNumber"), mode,
            leg.optJSONObject("from")?.optString("stop"), leg.optJSONObject("to")?.optString("stop"),
            leg.optString("shape").let { "${it.length}:${it.hashCode()}" }, leg.optJSONArray("stopList")?.length() ?: 0,
            dep, arr, Math.floorDiv(start - dep, MOVED_SEC), Math.floorDiv(end - arr, MOVED_SEC), want, underground.ready,
        ).joinToString("|")
        synchronized(kept) { kept[key] }?.let { return it }

        val before = round
        val worked = Worked(work(leg, start, end, want, where), want, start, end, mode)
        // Not kept when the answers were forgotten meanwhile: it may be by the settings or stations of before.
        synchronized(kept) { if (round == before) kept[key] = worked }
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
        // The name in the log is put in as it is, never as part of the format: a % in it would break that.
        kav.log("Line $line ($where), " + "leaves %tR, %d min, %s, %s: minutes of sun from the left %.0f, from the right %.0f (on the windows %.1f and %.1f)".format(
            java.util.Locale.US, java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Jerusalem")).apply { timeInMillis = start * 1000 },
            Math.round((end - start) / 60.0), want.name.lowercase(), if (track.fromStops) "road: only the stops" else "road: real",
            result.leftMinutes, result.rightMinutes, result.left, result.right,
        ) + (if (result.switch.isEmpty()) "" else "; ${result.switch}") + " → ${describe(result.answer)}")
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
    fun forget() = synchronized(kept) { round++; kept.clear() }

    private fun JSONObject.liveTime(key: String): Long? = if (isNull(key)) null else optLong(key, 0L).takeIf { it > 0 }
}
