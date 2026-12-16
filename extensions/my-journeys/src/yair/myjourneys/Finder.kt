package yair.myjourneys

import kav.kavapp.api.Kav
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Works out where rides with no end to trust ended. A ticket has the line and the stop the rider got on at; where they
 * went next (the place they searched for then, the stop they next got on at) says where about they got off, and Kav's
 * planner says whether that line goes there and which of its stops fits. What isn't found stays unknown.
 *
 * Each question is seconds of hard work for Kav's server, which every rider shares, so they're asked one at a time, with
 * rests, and never while the rider may be searching themselves (Core decides when). What's found is kept at once.
 */
internal class Finder(private val kav: Kav, private val store: Store, private val stops: Stops, private val searched: () -> List<Trip>) {
    enum class Step { /** Nothing left. */ DONE, /** One worked out without asking. */ FREE, /** Asked: rest now. */ ASKED, /** No answer: rest longer. */ BUSY }

    private val asked = HashMap<String, Found?>()
    private var untold = 0

    /** How many rides were looked at, of how many. Null with nothing to look at. */
    fun progress(): Pair<Int, Int>? {
        val all = Ticket.once(store.tickets()).filter { it.at < store.since && it.to == null && (it.kind == "BUS" || it.kind == "LIGHT") }
        return if (all.isEmpty()) null else all.count { it.looked || it.from == null } to all.size
    }

    /** Shows the trips what was found since it last did. */
    fun tell() = synchronized(store.ticketsLock) { if (untold > 0) { untold = 0; store.setTickets(store.tickets()) } }

    private fun settle(t: Ticket, found: Found?, from: Place?): Step = synchronized(store.ticketsLock) {
        val all = store.tickets().map { if (it.key == t.key) it.with(found, from) else it }
        untold++
        val now = untold >= 12
        if (now) untold = 0
        store.setTickets(all, tell = now)
        Step.FREE
    }

    private class On(val at: Long, val from: Place)

    /** The newest ride not looked at yet, one question further. */
    fun step(): Step {
        val all = Ticket.once(store.tickets())
        // Rides since My Journeys came count only when they're followed.
        val t = all.lastOrNull { it.open && it.at < store.since } ?: return Step.DONE
        val mode = if (t.kind == "LIGHT") Mode.LIGHT else Mode.BUS
        // Many towns have a stop of the same name: each of them may be it.
        val froms = if (t.from!!.located) listOf(t.from) else stops.all(t.from.name)
        if (froms.isEmpty()) return settle(t, null, null)
        val rides = store.followed().flatMap { it.rides }
        val boardings = (all.mapNotNull { x -> x.from?.takeIf { it.located && x.kind != "TRAIN_OUT" && x.key != t.key }?.let { On(x.at, it) } } + rides.filter { it.from.located }.map { On(it.dep, it.from) }).sortedBy { it.at }
        val next = boardings.firstOrNull { it.at > t.at + 4 * 60 }
        val sameDay = next != null && at(next.at - 4 * 3600).toLocalDate() == at(t.at - 4 * 3600).toLocalDate()
        val goals = listOfNotNull(
            searched().filter { it.to.located && it.dep in t.at - 45 * 60..t.at + 10 * 60 }.minByOrNull { abs(it.dep - t.at) }?.to,
            if (sameDay) next?.from else null,
            if (!sameDay && next != null && next.at - t.at < 40 * 3600) next.from else null,
        )
        for (g in goals) for (from in froms.sortedBy { Geo.metres(it.lat, it.lon, g.lat, g.lon) }.filter { Geo.metres(it.lat, it.lon, g.lat, g.lon) in 600.0..150_000.0 }.take(3)) {
            val key = "${t.kind}|${t.line}|%.3f,%.3f|%.3f,%.3f".format(java.util.Locale.US, from.lat, from.lon, g.lat, g.lon)
            if (key in asked) { asked[key]?.let { return settle(t, it, from) }; continue }
            val routes = plan(from, g, t.at) ?: return Step.BUSY
            asked[key] = along(routes, t, mode, from, g)
            return Step.ASKED
        }
        // No luck: where they usually get off that line, from trips that were followed.
        val usual = rides.filter { r -> r.line == t.line && r.mode == mode && r.metres > 0 && r.from.located && froms.any { Geo.metres(r.from.lat, r.from.lon, it.lat, it.lon) < 400 } }.groupBy { it.to.name }.values.maxByOrNull { it.size }?.first()
        if (usual != null) return settle(t, Found(usual.to, usual.metres, usual.seconds.toInt(), usual.road), usual.from)
        // At least which of the stops of that name it was: the one near the rest of that day.
        val near = boardings.filter { abs(it.at - t.at) < 16 * 3600 }.minByOrNull { abs(it.at - t.at) }?.from
        val from = if (froms.size == 1) froms[0] else near?.let { n -> froms.minByOrNull { Geo.metres(it.lat, it.lon, n.lat, n.lon) }?.takeIf { Geo.metres(it.lat, it.lon, n.lat, n.lon) < 40_000 } }
        return settle(t, null, from)
    }

    /** Kav's planner from one place to another, on the same day of the coming week at the same hour. Null when it can't be asked. */
    private fun plan(a: Place, b: Place, then: Long): JSONArray? = try {
        val now = nowS()
        val day = at(then).plusWeeks((now - then) / (7 * 86_400L) + 1).toEpochSecond()
        kav.plan(JSONObject().put("from", JSONArray().put(a.lat).put(a.lon)).put("to", JSONArray().put(b.lat).put(b.lon)).put("at", day).put("way", "d").toString())
            ?.let { JSONObject(it).getJSONArray("routes") }
    } catch (e: Throwable) { null }

    /** The ride on the ticket's own line in those routes, when it leaves from its stop and ends near the goal. */
    private fun along(routes: JSONArray, t: Ticket, mode: Mode, from: Place, goal: Place): Found? {
        var best: Found? = null
        var near = 1_200.0
        for (i in 0 until routes.length()) {
            val legs = routes.getJSONObject(i).optJSONArray("legs") ?: continue
            for (k in 0 until legs.length()) {
                val leg = legs.getJSONObject(k)
                if (leg.optString("kind") != "ride" || Mode.of(leg.optInt("mode", 3)) != mode) continue
                if (if (t.line.isEmpty()) mode != Mode.LIGHT else leg.optString("lineNumber") != t.line) continue
                val a = leg.optJSONObject("from") ?: continue
                val b = leg.optJSONObject("to") ?: continue
                if (Geo.metres(from.lat, from.lon, a.optDouble("lat", 0.0), a.optDouble("lon", 0.0)) > 500) continue
                val lat = b.optDouble("lat", 0.0); val lon = b.optDouble("lon", 0.0)
                val far = Geo.metres(goal.lat, goal.lon, lat, lon)
                if (far >= near) continue
                near = far
                val road = Geo.decode(leg.optString("shape"))
                val metres = if (road.size >= 4) Geo.length(road) else leg.optInt("metres").toDouble().takeIf { it > 0 } ?: (Geo.metres(from.lat, from.lon, lat, lon) * Geo.DETOUR)
                val code = stopCode(b)
                best = Found(Place(if (b.isNull("name")) "" else b.optString("name"), lat, lon, stops.town(code, lat, lon), code), metres.roundToInt(),
                    (leg.optLong("arr") - leg.optLong("dep")).coerceIn(0, 6 * 3600).toInt(), if (road.size >= 4) Geo.encode(Geo.simplify(road, 25.0)) else "")
            }
        }
        return best
    }
}
