package yair.myjourneys

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

internal val ISRAEL: ZoneId = ZoneId.of("Asia/Jerusalem")
internal fun at(sec: Long): ZonedDateTime = Instant.ofEpochSecond(sec).atZone(ISRAEL)
internal fun nowS() = System.currentTimeMillis() / 1000

/** From one time to another as a clock without seconds shows them, in seconds. Never below 0. */
internal fun between(from: Long, to: Long): Long = (Math.floorDiv(to, 60L) - Math.floorDiv(from, 60L)).coerceAtLeast(0) * 60

/** The ministry's number of a stop, from Kav's reference to it. 0 for anything else: another extension's stops have numbers of their own. */
internal fun stopCode(o: JSONObject): Int = if (o.isNull("stop")) 0 else o.optString("stop").let { if (it.startsWith(MOT)) it.substring(MOT.length).toIntOrNull() ?: 0 else 0 }
private const val MOT = "il.mot/gtfs/stop/"

/** What Kav calls a place that has no name of its own, in both its languages. It says nothing about where a trip was. */
internal fun nameless(s: String) = s.trim() in NAMELESS
private val NAMELESS = setOf("", "Current location", "המיקום הנוכחי", "My location", "המיקום שלי", "Pinned location", "מיקום מסומן")

internal enum class Mode {
    BUS, TRAIN, LIGHT, OTHER,
    /** A tremp: a ride in someone's car, which Kav tells as a leg of its own. Never from a route type. */
    TREMP;

    companion object {
        /** By GTFS route type, the basic and the extended ones. */
        fun of(type: Int): Mode = when (type) {
            2, in 100..199 -> TRAIN
            0, 1, in 400..499, in 900..999 -> LIGHT
            3, 11, in 200..299, in 700..799, -1 -> BUS
            else -> OTHER
        }
    }

    /** Grams of CO2e per passenger-km: the figures Kav uses (UK government, DESNZ, 2026). */
    val grams get() = when (this) { BUS -> 101.51; TRAIN -> 30.92; LIGHT, OTHER -> 21.21; TREMP -> 0.0 }

    /** Public transport: a tremp isn't, and stays out of lines, kinds of ride, stops, CO2 and the records of rides. */
    val transit get() = this != TREMP
}

/** The day a time belongs to, as Kav counts it: a day ends at 4 in the morning, so a night out stays with its evening. */
internal fun dayOf(sec: Long): LocalDate = at(sec - DAY_ENDS_S).toLocalDate()
internal const val DAY_ENDS_S = 4 * 3600L

/**
 * A stop or a place: its name as Kav showed it, where it is, its town's code and, for a stop, its number. near: the trip
 * began or ended a walk away from that stop, at a place with no name of its own: shown as "Near" the stop.
 */
internal class Place(val name: String, val lat: Double, val lon: Double, val town: Int, val code: Int = 0, val near: Boolean = false) {
    val located get() = Geo.good(lat, lon)
    fun plain() = Place(name, lat, lon, town, 0, near)
    fun called(n: String) = Place(n, lat, lon, town, code, near)
    fun within(t: Int) = Place(name, lat, lon, t, code, near)
    val known get() = name.isNotBlank() || town > 0

    fun json(): JSONObject = JSONObject().put("n", name).put("t", town).put("c", code)
        .apply { if (located) put("la", lat).put("lo", lon); if (near) put("nr", true) }

    companion object {
        fun of(o: JSONObject?): Place? = o?.let { val la = it.optDouble("la", 0.0); val lo = it.optDouble("lo", 0.0); Place(it.optString("n"), la, lo, Towns.kept(it.optInt("t"), la, lo), it.optInt("c"), it.optBoolean("nr")) }
        val NOWHERE = Place("", 0.0, 0.0, 0)
    }
}

/**
 * One ride. Times in seconds since 1970. road: its road, encoded, "" without one. stops: the stops passed, first to last.
 * guessed: its length of time is worked out from its distance, not known.
 */
internal class Ride(
    val line: String, val mode: Mode, val from: Place, val to: Place, val dep: Long, val arr: Long,
    val waitS: Int, val metres: Int, val road: String, val stops: List<String>, val guessed: Boolean = false, val codes: List<Int> = emptyList(),
) {
    /** In whole minutes of the clock, so it's always what the two times shown say: 8:17 to 8:25 is 8 minutes. */
    val seconds get() = between(dep, arr)

    fun json(): JSONObject = JSONObject().put("l", line).put("k", mode.name).put("a", from.json()).put("b", to.json())
        .put("d", dep).put("e", arr).put("w", waitS).put("m", metres).put("r", road).put("s", JSONArray(stops))
        .apply { if (guessed) put("g", true); if (codes.isNotEmpty()) put("sc", JSONArray(codes)) }

    companion object {
        fun of(o: JSONObject): Ride? {
            val from = Place.of(o.optJSONObject("a")) ?: return null
            val to = Place.of(o.optJSONObject("b")) ?: return null
            val s = o.optJSONArray("s")
            return Ride(o.optString("l"), Mode.entries.firstOrNull { it.name == o.optString("k") } ?: Mode.BUS, from, to,
                o.optLong("d"), o.optLong("e"), o.optInt("w"), o.optInt("m"), o.optString("r"),
                (0 until (s?.length() ?: 0)).map { s!!.optString(it) }, o.optBoolean("g"), o.optJSONArray("sc")?.let { c -> (0 until c.length()).map { c.optInt(it) } }.orEmpty())
        }
    }
}

/** Where a trip is known from. */
internal enum class Source {
    /** Followed as it happened, after Start in Kav. */ FOLLOWED,
    /** Put together from Kav's ride history: tickets paid for. */ TICKETS,
    /** One of Kav's past searches, which the rider said they took: only where from, where to and when. */ SEARCH,
    /** A Google Timeline file. */ TIMELINE,
}

/**
 * A trip. from, to: where it started and ended. planned: when Kav's plan said it would arrive, 0 when not known.
 */
internal class Trip(
    val id: String, val source: Source, from: Place, to: Place, val dep: Long, val arr: Long, val planned: Long,
    val walkM: Int, val rides: List<Ride>,
) {
    /** An end the rider named (Work) isn't the stop it's at. */
    val from: Place = rides.firstOrNull()?.from.let { if (from.code > 0 && it != null && it.name != from.name) from.plain() else from }
    val to: Place = rides.lastOrNull()?.to.let { if (to.code > 0 && it != null && it.name != to.name) to.plain() else to }
    val metres: Int = rides.sumOf { it.metres }
    /** How many times the rider changed: to the same line again isn't a change. */
    val changes: Int get() = rides.filter { it.mode.transit }.zipWithNext().count { (a, b) -> a.mode != b.mode || a.line != b.line || a.mode == Mode.TRAIN }

    /** The same trip with each of its places changed. */
    fun map(stop: (Place) -> Place, names: (Ride) -> List<String> = { it.stops }): Trip {
        val r = rides.map { Ride(it.line, it.mode, stop(it.from), stop(it.to), it.dep, it.arr, it.waitS, it.metres, it.road, names(it), it.guessed, it.codes) }
        // An end that is a ride's stop goes by that stop's name; one the rider named (Home) keeps it.
        fun end(p: Place, was: Place?, now: Place?) = stop(p).let { q -> if (was != null && now != null && p.name == was.name) q.called(now.name) else if (p.code > 0) q.called(p.name) else q }
        return Trip(id, source, end(from, rides.firstOrNull()?.from, r.firstOrNull()?.from), end(to, rides.lastOrNull()?.to, r.lastOrNull()?.to), dep, arr, planned, walkM, r)
    }
    val rideS: Long get() = rides.sumOf { it.seconds }
    /** From start to end, with its changes and waits. */
    val seconds: Long get() = between(dep, arr)
    /** Its times are worked out, some or all of them. */
    val guessed: Boolean get() = rides.any { it.guessed }
    val waitS: Int get() = rides.sumOf { it.waitS }
    /** Put together afterwards rather than followed as it happened: an estimate. */
    val about: Boolean get() = source != Source.FOLLOWED
    /** As Kav counts days: a trip before 4 in the morning is the evening before's. */
    val day: LocalDate = dayOf(dep)

    fun json(): JSONObject = JSONObject().put("id", id).put("src", source.name).put("a", from.json()).put("b", to.json())
        .put("d", dep).put("e", arr).put("p", planned).put("w", walkM).put("r", JSONArray(rides.map { it.json() }))

    companion object {
        fun of(o: JSONObject): Trip? {
            val id = o.optString("id").ifEmpty { return null }
            val rides = o.optJSONArray("r")
            return Trip(id, Source.entries.firstOrNull { it.name == o.optString("src") } ?: return null,
                Place.of(o.optJSONObject("a")) ?: return null, Place.of(o.optJSONObject("b")) ?: return null,
                o.optLong("d").takeIf { it > 0 } ?: return null, o.optLong("e"), o.optLong("p"), o.optInt("w"),
                (0 until (rides?.length() ?: 0)).mapNotNull { Ride.of(rides!!.getJSONObject(it)) })
        }
    }
}
