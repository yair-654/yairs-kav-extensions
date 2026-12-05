package yair.heroes

import kav.kavapp.api.Kav
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The trip the rider follows, as Kav tells it (`kav.onTrip`, API 5), once the rider turns on "Follow your trips" on the
 * extension's page: which step navigation shows, every step of the trip, and when it ends. Without it Kav tells nothing,
 * and [now] stays null.
 *
 * Each time Kav tells a trip, every step is checked once for whether it's at a station's way in (see [Stations]),
 * here on Kav's thread, so the button only has to look the answer up.
 */
internal class Trips(private val kav: Kav, private val store: Store) {
    class Now(
        val trip: JSONObject,
        val key: String,
        val steps: JSONArray,
        /** The step whose card navigation shows, or -1 while navigation isn't open. */
        val shown: Int,
        /** The step the trip is on now. */
        val current: Int,
        /** For each step, whether it's at a station's way in. */
        val atStation: BooleanArray,
        /** Whether every stop name needed was known, so the answers can be kept. */
        val sure: Boolean,
    )

    @Volatile var now: Now? = null; private set
    private val since = System.currentTimeMillis()
    @Volatile private var heard = false

    /** Whether the trip is on a walking step now. */
    val walking get() = now?.let { it.steps.optJSONObject(it.current)?.optString("kind") == "walk" } == true

    /**
     * Kav follows no trip now, as far as Soldiers can tell: none told, and either Kav has told an event since it started
     * or a minute has passed (Kav tells a trip under way at once when it starts). Only meaningful while the rider allows
     * "Follow your trips".
     */
    val noTrip get() = now == null && (heard || System.currentTimeMillis() - since > 60_000)
    private val listeners = CopyOnWriteArrayList<(event: String, was: Now?, now: Now?) -> Unit>()
    private val stations = Stations(kav)
    private var loggedKey: String? = null

    /** Told every event, on a thread of Kav's: "start", "step", "replan", "shown", "eta", "alight" (Kav 5.3) or "end". */
    fun onEvent(listener: (event: String, was: Now?, now: Now?) -> Unit) { listeners += listener }

    init {
        kav.onTrip(Kav.TripListener { text ->
            val e = try { JSONObject(text) } catch (ex: Exception) { return@TripListener }
            store.followWorks()
            heard = true
            val event = e.optString("event")
            if (event != "eta" && event != "shown" && event != "alight") kav.log("Trip: $event" + (e.optJSONArray("steps")?.let { ", ${it.length()} steps" } ?: "") +
                (e.optJSONObject("step")?.let { ", on step ${it.optInt("index", -1)}" } ?: "") +
                (e.optString("reason").takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: ""))
            val was = now
            now = if (event == "end") null else e.optJSONObject("trip")?.let { trip ->
                val key = key(trip)
                val steps = e.optJSONArray("steps") ?: JSONArray()
                // Same trip, same steps: keep the answers worked out before, unless a stop's name wasn't known yet
                // (Kav's timetable still loading), when they're worked out again.
                val known = was?.takeIf { it.key == key && it.steps.length() == steps.length() && event != "replan" && it.sure }
                val checked = if (known == null) stations.check(trip, steps) else null
                val atStation = known?.atStation ?: checked!!.at
                if (checked != null) {
                    val logKey = "$key:${steps.length()}:${checked.at.joinToString("") { if (it) "1" else "0" }}:${checked.sure}"
                    if (loggedKey != logKey) {
                        loggedKey = logKey
                        kav.log("Stations: ${steps.length()} steps" + (if (checked.sure) "" else " (some stop names not known yet: checking again)") +
                            checked.why.joinToString("") { "\n  $it" })
                    }
                }
                Now(trip, key, steps, e.optJSONObject("step")?.optInt("shown", -1) ?: -1, e.optJSONObject("step")?.optInt("index", -1) ?: -1,
                    atStation, known?.sure ?: checked!!.sure)
            }
            for (l in listeners) l(event, was, now)
        })
    }

    companion object {
        /** A trip's own key, the same each time Kav tells it, and the same in a ride card's part. */
        fun key(trip: JSONObject): String {
            val legs = trip.optJSONArray("legs")
            val firstRide = legs?.let { l -> (0 until l.length()).map { l.optJSONObject(it) }.firstOrNull { it?.optString("kind") == "ride" } }
            return "${trip.optLong("dep")}:${trip.optLong("arr")}:${firstRide?.optString("trip")}:${firstRide?.optString("line")}"
        }
    }
}

/**
 * Which steps of a trip are at a station's way in, where security asks to see a choger or Tzav 8: every train station,
 * and central bus stations.
 *
 * A central bus station is found by its stops' Hebrew names: from Kav's timetable (`kav.stops`, "nameHe") for the
 * Ministry's stops, so it works whatever language the rider reads stop names in, and for another planner's stops (as
 * Moovit's) the planner's own name when it's Hebrew, else the timetable's stop at the same place. Its own stops start with its name and, after a slash, a part of the
 * station or nothing: "ת. מרכזית ירושלים קומה 3/רציפים", "ת. מרכזית רחובות/הורדה". A stop on the street beside it has
 * a street after the slash instead: "ת. מרכזית ירושלים/יפו".
 *
 * The button goes on the walk into the station, on the wait there, and on the start of a trip that begins there, but
 * not when the rider is inside already: a change from a train to a train, or off a bus at the same central station
 * (its own drop-off or platform) onto another bus there.
 */
internal class Stations(private val kav: Kav) {
    private companion object {
        const val TRAIN = 2
        const val LIGHT_RAIL = 0
        /** Two stops of one central station are never further apart than this. */
        const val SAME_STATION_METRES = 400.0
        val CENTRAL = Regex("""^(ת\. ?מרכזית|תחנה מרכזית|התחנה המרכזית|מרכזית (המפרץ|הקריות|חוף הכרמל))""")
        /**
         * Words for a part of the station, as they start a word: a Hebrew letter at a word's end takes its final form
         * (ף, ך, ם, ן, ץ), so each that ends in one is here in both forms, "רציף" and the "רציפ" of "רציפים".
         */
        val STATION_PARTS = listOf("רציף", "רציפ", "הורדה", "איסוף", "איסופ", "קומה", "עירוני", "מטרונית")
        val HEBREW = Regex("[\u05D0-\u05EA]")
        /** Another planner's stop is taken for the timetable's nearest one only this close. */
        const val NEAR_METRES = 40.0
    }

    /** The answer for each step, whether every name needed was known, and a line on each wait for the log. */
    class Result(val at: BooleanArray, val sure: Boolean, val why: List<String>)

    /** A stop's Hebrew name by its code, kept while Kav runs. */
    private val names = ConcurrentHashMap<Int, String>()

    /** A stop name looked up but not known: Kav's timetable hasn't loaded, or the stop isn't in it. */
    private class Unknown(val what: String) : Exception(what)

    fun check(trip: JSONObject, steps: JSONArray): Result {
        val legs = trip.optJSONArray("legs") ?: JSONArray()
        var sure = true
        val why = ArrayList<String>()
        val at = BooleanArray(steps.length())
        // Each wait decides for itself and for the walk or start just before it.
        for (i in 0 until steps.length()) {
            if (steps.optJSONObject(i)?.optString("kind") != "wait") continue
            val (yes, reason) = try {
                atWait(legs, steps.optJSONObject(i))
            } catch (e: Unknown) {
                sure = false
                false to "not known: ${e.what}"
            } catch (e: Exception) {
                false to "couldn't check: ${e.javaClass.simpleName}"
            }
            why += "step $i (wait): ${if (yes) "button" else "no button"}, $reason"
            if (!yes) continue
            at[i] = true
            val before = steps.optJSONObject(i - 1)?.optString("kind")
            if (before == "walk" || before == "start") at[i - 1] = true
        }
        return Result(at, sure, why)
    }

    private fun atWait(legs: JSONArray, wait: JSONObject): Pair<Boolean, String> {
        val rideIndex = wait.optInt("legIndex", -1)
        val ride = legs.optJSONObject(rideIndex) ?: return false to "no ride for this wait"
        val before = (rideIndex - 1 downTo 0).map { legs.optJSONObject(it) }.firstOrNull { it?.optString("kind") == "ride" }
        val board = ride.optJSONObject("from") ?: return false to "the ride has no stop"

        if (ride.optInt("mode", -1) == TRAIN) {
            // Off a train onto a train: inside the station already.
            return if (before?.optInt("mode", -1) == TRAIN) false to "train after a train" else true to "train at ${label(board)}"
        }
        // Light rail (GTFS route type 0) never: its stations aren't screened.
        if (ride.optInt("mode", -1) == LIGHT_RAIL) return false to "light rail at ${label(board)}"
        val name = hebrewName(board)
        if (name == null) {
            // A stop no Hebrew name was found for (another planner's, in another language, with no timetable stop at
            // its place): a walk to it that's partly inside a station (Kav 5.3's insideMetres and insideSeconds) says
            // it's a station's own. Without one, no button.
            // The walk just before it: a wait leg sits between them.
            val walk = (rideIndex - 1 downTo 0).map { legs.optJSONObject(it) }
                .firstOrNull { it?.optString("kind") != "wait" }?.takeIf { it.optString("kind") == "walk" }
            val inside = walk != null && (walk.optDouble("insideMetres", 0.0) > 0 || walk.optDouble("insideSeconds", 0.0) > 0)
            return if (inside) true to "bus at ${label(board)}, walked to it inside a station"
            else false to "bus at ${label(board)}, no Hebrew name and not inside a station"
        }
        if (!ownStop(name)) return false to "bus at \"$name\", not a central station's own stop"
        // Off a bus at this same central station, at its own drop-off or platform: inside already.
        val off = before?.optJSONObject("to")
        if (off != null && before.optInt("mode", -1) != TRAIN) {
            // A stop Kav can't name here is taken as not the station's own.
            val offName = try { hebrewName(off) ?: "" } catch (e: Unknown) { "" }
            if (ownStop(offName) && metres(off, board) <= SAME_STATION_METRES) return false to "bus at \"$name\", off a bus inside the same station (\"$offName\")"
        }
        return true to "bus at \"$name\""
    }

    /** Whether a stop is one of a central bus station's own (a platform, a floor, its drop-off), not a street beside it. */
    private fun ownStop(name: String): Boolean {
        if (!CENTRAL.containsMatchIn(name)) return false
        val after = name.substringAfter('/', "").trim()
        return after.isEmpty() || STATION_PARTS.any { after.contains(it) }
    }

    private fun label(stop: JSONObject) = "\"${stop.optString("name")}\" (${stop.optString("stop")})"

    /**
     * The stop's Hebrew name. A Ministry stop: its name in Kav's timetable, by its code. Another planner's stop (Moovit,
     * say): the planner's own name when it's in Hebrew, else the timetable's stop nearest it, if one is within
     * [NEAR_METRES]; else null. Throws [Unknown] when Kav's timetable hasn't loaded.
     */
    private fun hebrewName(stop: JSONObject): String? {
        val ref = stop.optString("stop")
        val own = stop.optString("name")
        if (!ref.startsWith("il.mot/gtfs/stop/")) {
            if (HEBREW.containsMatchIn(own)) return own
            return nearest(stop)
        }
        val code = ref.substringAfterLast('/').toIntOrNull() ?: throw Unknown("${label(stop)} has no stop code")
        names[code]?.let { return it }
        val answer = kav.stops(JSONObject().put("code", code).put("limit", 1).toString())
            ?: throw Unknown("stop $code (Kav's timetable hasn't loaded yet)")
        val found = JSONArray(answer).optJSONObject(0)?.optString("nameHe")?.takeIf { it.isNotEmpty() }
            ?: throw Unknown("stop $code (${label(stop)}) isn't in Kav's timetable")
        names[code] = found
        return found
    }

    /** The Hebrew name of the timetable's stop nearest this one, if one is close enough to be the same stop. */
    private fun nearest(stop: JSONObject): String? {
        val lat = stop.optDouble("lat", 0.0); val lon = stop.optDouble("lon", 0.0)
        if (lat == 0.0 && lon == 0.0) return null
        val answer = kav.stops(JSONObject().put("near", JSONArray().put(lat).put(lon)).put("limit", 1).toString())
            ?: throw Unknown("${label(stop)} (Kav's timetable hasn't loaded yet)")
        val found = JSONArray(answer).optJSONObject(0) ?: return null
        if (found.optDouble("metres", Double.MAX_VALUE) > NEAR_METRES) return null
        return found.optString("nameHe").takeIf { it.isNotEmpty() }
    }

    private fun metres(a: JSONObject, b: JSONObject): Double {
        val r = 6_371_000.0
        val la1 = Math.toRadians(a.optDouble("lat")); val la2 = Math.toRadians(b.optDouble("lat"))
        val dLa = la2 - la1; val dLo = Math.toRadians(b.optDouble("lon") - a.optDouble("lon"))
        val h = Math.sin(dLa / 2).let { it * it } + Math.cos(la1) * Math.cos(la2) * Math.sin(dLo / 2).let { it * it }
        return 2 * r * Math.asin(Math.sqrt(h))
    }
}
