package yair.myjourneys

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Writes down the trip the rider follows in Kav, from Kav's own trip events, and checks it against the places Kav itself
 * has the phone find meanwhile (Where): a ride the phone was clearly not on is left out.
 *
 * A ride begins when Kav moves the trip on to its Ride step and ends when it moves on from it, so its times are when
 * the rider really was on board. What is known so far is kept on the phone after every event: Kav can close at any
 * moment, and tells the trip again ("start") when it opens.
 *
 * With its screen closed Kav says little: not each step, and, up to Kav 5.5, not the end. Kav's own note of the trip
 * (Journal) fills that in. A trip finished that way is kept so it can go on, as the same trip, should Kav tell more of it.
 */
internal class Recorder(
    private val store: Store, private val townOf: (Int, Double, Double) -> Int, private val journal: Journal? = null,
    /** The places the rider saved in Kav, to name a trip's end that Kav calls only "Current location". */
    private val places: () -> List<Saved.Place> = { emptyList() },
    private val log: (String) -> Unit,
) {

    /** One of Kav's events. now: seconds since 1970. */
    @Synchronized fun event(e: JSONObject, now: Long) {
        val kind = e.optString("event")
        if (kind == "shown") return
        val trip = e.optJSONObject("trip") ?: return
        val step = e.optJSONObject("step") ?: return
        val steps = e.optJSONArray("steps") ?: JSONArray()
        val key = key(trip)
        var held = store.underWay()
        if (held == null) store.last()?.let { l ->
            // The trip finished without being told its end, after all still going, or told its end now: the same trip goes on.
            if (l.optString("key") != key || now - l.optLong("seen") >= RESUME_S) { if (kind != "end") store.setLast(null) }
            else if (l.optBoolean("deleted")) return
            else { store.reopen(l); held = l; log("Trip goes on") }
        }
        held?.let { h ->
            val from = h.optString("from") == e.optString("from"); val to = h.optString("to") == e.optString("to")
            // Told from its start again, it's the same trip when its rides are; the same way home an hour later is another one.
            val another = kind != "end" && when {
                now - h.optLong("seen") >= RESUME_S -> true
                kind == "start" -> if (h.has("key")) h.optString("key") != key else !(from && to)
                // Another trip Started while this one was under way is told as a new route, with neither end the same.
                kind == "replan" -> !from && !to
                else -> false
            }
            if (another) { over(h, now); store.setLast(null); held = null }
        }
        if (held == null && kind == "end") return
        val t = held ?: JSONObject().put("began", now).put("from", e.optString("from")).put("plan", trip.optLong("arr"))
            .put("rides", JSONArray()).put("walk", 0).put("index", -1).put("shape", shape(steps))
            .put("start", end(trip, first = true)?.json())
        t.put("key", key)
        tail(trip)?.let { t.put("tail", it) }
        // How long the plan gives to walk to the first stop: from the route as first told, not a new one from the way.
        if (!t.has("lead")) lead(trip)?.let { t.put("lead", it) }
        t.put("to", e.optString("to")).put("seen", now).put("eta", e.optLong("eta"))
        end(trip, first = false)?.let { t.put("end", it.json()) }
        // The streets the trip begins and ends on, for an end with no name and no stop near it.
        street(trip, first = true)?.let { t.put("fromStreet", it) }
        street(trip, first = false).let { if (it != null) t.put("toStreet", it) else t.remove("toStreet") }

        val index = step.optInt("index")
        val last = t.optInt("index", -1)
        val fresh = kind == "replan" || t.optString("shape") != shape(steps)
        if (fresh) {
            // A new route on the way: its steps count from the start again, so none of them was passed.
            val rides = t.getJSONArray("rides")
            for (i in 0 until rides.length()) rides.getJSONObject(i).put("step", -1)
            t.put("walk", walked(t)).remove("walks")
            t.put("shape", shape(steps)).remove("chose")
        } else if (index < last) back(t, index) else if (last >= 0) {
            for (i in last until index) passed(t, steps, trip, i, now, i == last)
        }
        t.put("index", index)
        // What's left of the trip from here: whether a ride is still ahead, and the walking still to do.
        t.put("ahead", (index + 1 until steps.length()).any { steps.optJSONObject(it)?.optString("kind") in RIDES })
        t.put("rest", (index until steps.length()).filter { steps.optJSONObject(it)?.optString("kind") == "walk" }.sumOf { walk(steps, trip, it) })
        // The way itself, to know what was passed while Kav says nothing.
        if (journal != null && t.optString("way") != key + t.optString("shape")) { store.setWay(JSONObject().put("trip", trip).put("steps", steps)); t.put("way", key + t.optString("shape")) }
        at(t, step, index, now, fresh || kind == "step", trip)

        if (kind == "end") finish(t, now, e.optString("reason")) else store.setUnderWay(t)
    }

    /** A place the phone was found at while the trip goes on. accuracy: in metres. Returns at once when nobody is on board. */
    @Synchronized fun fix(lat: Double, lon: Double, accuracy: Float, now: Long) {
        if (accuracy > 150f || !Geo.good(lat, lon)) return
        val t = store.underWay() ?: return
        val rides = t.optJSONArray("rides") ?: return
        val r = rides.optJSONObject(rides.length() - 1)?.takeIf { !it.has("off") } ?: return
        val x = r.optJSONObject("fix") ?: JSONObject().put("a", lat).put("o", lon).put("t0", now).also { r.put("fix", it) }
        x.put("n", x.optInt("n") + 1).put("t1", now)
        x.put("moved", maxOf(x.optDouble("moved", 0.0), Geo.metres(x.getDouble("a"), x.getDouble("o"), lat, lon)))
        // On the line's way: how far along it. Off it: how many places in a row, which at the end says the rider got off before.
        val way = if (tremp(r.getJSONObject("leg"))) DoubleArray(0) else way(r.getJSONObject("leg"))
        if (way.size >= 4) {
            val at = DoubleArray(1)
            val far = Geo.off(lat, lon, way, at)
            if (far > OFF_M + accuracy) x.put("off", x.optInt("off") + 1)
            if (far > LEFT_M + accuracy) x.put("tail", x.optInt("tail") + 1) else x.put("tail", 0).put("along", at[0]).put("onAt", now)
        }
        // Kept with the trip now and then, and at each of Kav's events.
        if (now - saved > 60) { saved = now; store.setUnderWay(t) }
    }
    private var saved = 0L
    private var wayOf: JSONObject? = null
    private var wayIs = DoubleArray(0)
    private fun way(leg: JSONObject): DoubleArray {
        if (wayOf !== leg) { wayOf = leg; wayIs = Geo.decode(leg.optString("shape")).takeIf { it.size >= 4 } ?: through(leg) }
        return wayIs
    }

    private fun through(leg: JSONObject): DoubleArray {
        val l = leg.optJSONArray("stopList") ?: return DoubleArray(0)
        return DoubleArray(l.length() * 2) { i -> l.getJSONObject(i / 2).optDouble(if (i % 2 == 0) "lat" else "lon", 0.0) }
    }

    /**
     * Whether the rider was on it, as far as anyone can tell. With enough places found along the way: not when the phone
     * stayed where it was, or was somewhere else most of the time. With none (location off, or underground), Kav moved the
     * trip along by the timetable: it counts after five minutes, or half way through a shorter ride.
     */
    private fun aboard(r: JSONObject, leg: JSONObject, on: Long, off: Long): Boolean {
        val long = (time(leg, "arr", 0) - time(leg, "dep", 0)).takeIf { it > 0 } ?: (off - on)
        // A tremp has no line to be on: it counts after five minutes, or half way through a shorter one.
        if (tremp(leg)) return off - on >= minOf(5 * 60L, long / 2)
        val x = r.optJSONObject("fix")
        // Places found after the rider got off say nothing about before it.
        val left = if (x != null && left(x)) x.optInt("tail") else 0
        val told = (x?.optInt("n") ?: 0) - left
        if (x != null && told >= 4) {
            val away = (x.optInt("off") - left).coerceAtLeast(0)
            val time = (if (left > 0) x.optLong("onAt") else x.optLong("t1")) - x.optLong("t0")
            if (time >= maxOf(4 * 60L, (off - on) / 2)) return x.optDouble("moved") >= STAYED_M && away <= told * .6
            if (away <= told * .4 && x.optDouble("moved") >= STAYED_M) return true
        }
        return off - on >= minOf(5 * 60L, long / 2)
    }

    @Synchronized fun going(): Boolean = store.underWay() != null

    /** Whether Kav's own note of this trip was seen: only then does its absence mean anything. */
    @Synchronized fun noted(): Boolean = store.underWay()?.optBoolean("noted") == true

    /** When Kav reckons the trip under way gets there. 0 with none. */
    @Synchronized fun due(): Long = store.underWay()?.optLong("eta") ?: 0

    /**
     * How the trip under way is doing, from Kav's own note of it: the steps Kav didn't tell, and its end. sure: Kav had its
     * time to tell the end itself; without it, the note has to be gone twice in a row.
     */
    @Synchronized fun look(now: Long, sure: Boolean = false) {
        val t = store.underWay() ?: return
        val at = journal?.written() ?: 0
        if (at > 0) {
            missed = 0
            if (!t.optBoolean("noted")) { t.put("noted", true); store.setUnderWay(t) }
            if (at != looked) {
                looked = at
                val n = journal!!.read()
                // Kav forgets a trip three hours after its time, and may have been closed ever since.
                if (n != null && now > maxOf(n.arr, at) + RESUME_S) { over(t, now); return }
                if (n != null) catchUp(t, n, at)
            }
            store.underWay()?.put("going", now)
        } else if (t.optBoolean("noted")) {
            if (missed == 0L) missed = now
            if (sure || now - missed >= SURE_S) { missed = 0; over(t, now); return }
        }
        sweep(now)
    }
    private var looked = 0L
    private var missed = 0L

    /** The step in Kav's note, when Kav moved the trip on without telling. at: when it did. */
    private fun catchUp(t: JSONObject, n: Journal.Note, at: Long) {
        val index = t.optInt("index", -1); val seen = t.optLong("seen")
        if (n.cut || n.step == index || at < seen || at == seen && n.step < index) return
        val way = store.way() ?: return
        val trip = way.optJSONObject("trip") ?: return; val steps = way.optJSONArray("steps") ?: return
        if (t.optString("way") != key(trip) + shape(steps) || trip.optLong("dep") != n.dep) return
        val s = steps.optJSONObject(n.step) ?: return
        event(JSONObject().put("event", "step").put("from", t.optString("from")).put("to", t.optString("to")).put("trip", trip).put("steps", steps).put("eta", t.optLong("eta"))
            .put("step", JSONObject(s.toString()).put("index", n.step).put("leg", leg(t, trip, s.optInt("legIndex", -1)) ?: JSONObject.NULL)), at)
    }

    /** The leg of a ride or a wait: the line the rider chose there, else the plan's. */
    private fun leg(t: JSONObject, trip: JSONObject, i: Int): JSONObject? = t.optJSONObject("chose")?.optJSONObject("$i") ?: trip.optJSONArray("legs")?.optJSONObject(i)

    /** What tells a trip from another: when it leaves, and when each of its rides does, as planned. */
    private fun key(trip: JSONObject): String {
        val legs = trip.optJSONArray("legs") ?: JSONArray()
        return trip.optLong("dep").toString() + (0 until legs.length()).map { legs.getJSONObject(it) }.filter { it.optString("kind") in RIDES }.joinToString("") { "|" + it.optLong("dep") }
    }

    /** A trip whose end Kav didn't tell, ended as near as can be known. */
    private fun over(t: JSONObject, now: Long) {
        val going = t.optLong("going")
        when {
            // It had got there.
            t.optLong("there") > 0 -> finish(t, t.optLong("there"), "arrived", untold = true)
            // Seen going on a moment before: the rider ended it, from Kav's notification.
            going > 0 && now - going <= JUST_S -> finish(t, maxOf(going, t.optLong("seen")), "ended", untold = true)
            else -> finish(t, now, null, untold = true)
        }
    }

    /** The end of the trip under way, for a Kav whose note was never seen: it was asked, and has no trip. */
    @Synchronized fun none(now: Long) { store.underWay()?.let { over(it, now) } }

    /** Whether the last places found were all away from the line, for a while: the rider got off before their stop. */
    private fun left(x: JSONObject) = x.optInt("tail") >= 4 && x.has("onAt") && x.optLong("t1") - x.optLong("onAt") >= 3 * 60 && x.optDouble("along") < .95

    /** A trip Kav stopped telling about: finished once it can't be told again. */
    @Synchronized fun sweep(now: Long) {
        val t = store.underWay() ?: run { if (store.last()?.let { now - it.optLong("seen") >= RESUME_S } == true) store.setLast(null); return }
        if (now > maxOf(t.optLong("seen"), t.optLong("going"), t.optLong("eta")) + RESUME_S) over(t, now)
    }

    private fun shape(steps: JSONArray) = (0 until steps.length()).joinToString(",") {
        val s = steps.getJSONObject(it); s.optString("kind").take(2) + s.optInt("legIndex") + (if (s.isNull("place")) "" else s.optString("place"))
    }.hashCode().toString()

    // The step the rider is on

    private fun at(t: JSONObject, step: JSONObject, index: Int, now: Long, live: Boolean, trip: JSONObject) {
        val leg = step.optJSONObject("leg")
        // Another line than the plan's, which the rider chose there.
        val i = step.optInt("legIndex", -1)
        if (leg != null && i >= 0 && step.optString("kind").let { it == "wait" || it == "ride" })
            if (trip.optJSONArray("legs")?.optJSONObject(i)?.let { same(it, leg) } != false) t.optJSONObject("chose")?.remove("$i")
            else (t.optJSONObject("chose") ?: JSONObject().also { t.put("chose", it) }).put("$i", slim(leg))
        val rides = t.getJSONArray("rides")
        val open = (rides.length() - 1).takeIf { it >= 0 }?.let { rides.getJSONObject(it) }?.takeIf { !it.has("off") }
        // When they got there: told as it happens, now; told late (Kav was closed), no later than Kav reckoned.
        if (step.optString("kind") != "arrive") t.remove("there")
        else if (!t.has("there")) t.put("there", if (live || t.optLong("eta") <= 0) now else minOf(now, t.optLong("eta")))
        when (step.optString("kind")) {
            // A tremp is ridden like a ride: from the moment its step comes. Waiting for the driver isn't counted.
            "ride", "tremp" -> if (leg != null) {
                if (open != null && same(open.getJSONObject("leg"), leg, step.optString("kind"))) {
                    // The same ride told again: its leg may know more now (another stop to get off at, live times).
                    open.put("leg", slim(leg, step.optString("kind"))).put("step", index)
                } else {
                    open?.put("off", now)
                    // Told as it happens, now is when the rider got on; told late, the bus's own time is better.
                    val on = if (live) now else minOf(now, time(leg, "dep", now))
                    rides.put(JSONObject().put("leg", slim(leg, step.optString("kind"))).put("step", index).put("on", on).put("wait", if (step.optString("kind") == "tremp") 0 else waited(t, on)))
                }
                step.optLong("alightAt").takeIf { it > 0 }?.let { rides.getJSONObject(rides.length() - 1).put("est", it) }
                t.remove("waiting")
            }
            "wait" -> { open?.put("off", now); if (!t.has("waiting")) t.put("waiting", now) }
            "start" -> {}
            else -> { open?.put("off", now); t.remove("waiting") }
        }
    }

    private fun waited(t: JSONObject, on: Long): Long = t.optLong("waiting").takeIf { it > 0 }?.let { (on - it).coerceIn(0, 4 * 3600) } ?: 0

    /** A step the trip moved on from. wasOn: the one it was seen on, already written down by at(). */
    private fun passed(t: JSONObject, steps: JSONArray, trip: JSONObject, i: Int, now: Long, wasOn: Boolean) {
        val s = steps.optJSONObject(i) ?: return
        when (s.optString("kind")) {
            // By its step, so going back and over it again counts it once.
            "walk" -> (t.optJSONObject("walks") ?: JSONObject().also { t.put("walks", it) }).put("$i", walk(steps, trip, i))
            "ride", "tremp" -> if (!wasOn) {
                // Kav moved past it between two events (its screen was closed): by its own times.
                val kind = s.optString("kind")
                val leg = leg(t, trip, s.optInt("legIndex", -1)) ?: return
                val off = minOf(now, time(leg, "arr", now))
                val on = minOf(off, time(leg, "dep", off))
                t.getJSONArray("rides").put(JSONObject().put("leg", slim(leg, kind)).put("step", i).put("on", on).put("off", off).put("wait", if (kind == "tremp") 0 else waited(t, on)))
                t.remove("waiting")
            }
        }
    }

    /** The rider went back to an earlier step: the rides from there on didn't happen, as far as Kav knows now. */
    private fun back(t: JSONObject, index: Int) {
        val rides = t.getJSONArray("rides")
        val kept = JSONArray()
        for (i in 0 until rides.length()) {
            val r = rides.getJSONObject(i)
            if (r.optInt("step") < index) kept.put(r)
            else if (r.optInt("step") == index) { r.remove("off"); kept.put(r) }
        }
        t.put("rides", kept)
    }

    /** The metres of the walking legs a walk step is made of: those between the ride before it and the one after. */
    private fun walk(steps: JSONArray, trip: JSONObject, i: Int): Int {
        val legs = trip.optJSONArray("legs") ?: return 0
        fun leg(k: Int) = steps.optJSONObject(k)?.optInt("legIndex", -1) ?: -1
        val from = (i - 1 downTo 0).firstOrNull { leg(it) >= 0 }?.let(::leg) ?: -1
        val to = (i + 1 until steps.length()).firstOrNull { leg(it) >= 0 }?.let(::leg) ?: legs.length()
        return (from + 1 until to).sumOf { k -> legs.optJSONObject(k)?.takeIf { it.optString("kind") == "walk" }?.optInt("metres") ?: 0 }
    }

    private fun walked(t: JSONObject): Int = t.optInt("walk") + (t.optJSONObject("walks")?.let { w -> w.keys().asSequence().sumOf { w.optInt(it) } } ?: 0)

    /**
     * The same ride told again. kind: the step's, "ride" or "tremp": a tremp keeps where and when it began when the rider
     * picks another place to get off, and only that changes; a ride is its line from its stop.
     */
    private fun same(a: JSONObject, b: JSONObject, kind: String = "ride"): Boolean =
        a.optString("kind", "ride") == kind && line(a) == line(b) && a.optJSONObject("from")?.optString("stop") == b.optJSONObject("from")?.optString("stop") &&
            a.optJSONObject("from")?.optString("name") == b.optJSONObject("from")?.optString("name") && (kind != "tremp" || a.optLong("dep") == b.optLong("dep"))

    /** A leg's line number; none when Kav gives null, as slim() leaves it out. */
    private fun line(leg: JSONObject) = if (leg.isNull("lineNumber")) "" else leg.optString("lineNumber")

    private fun slim(leg: JSONObject, kind: String = "ride") = JSONObject().apply {
        put("kind", kind)
        for (k in listOf("lineNumber", "mode", "from", "to", "dep", "arr", "liveDep", "liveArr", "metres", "shape", "stopList")) if (!leg.isNull(k)) put(k, leg.get(k))
    }

    private fun tremp(leg: JSONObject) = leg.optString("kind") == "tremp"

    /** The first street of a trip's first walk, or the last of its last: where it begins or ends, when nothing names it. */
    private fun street(trip: JSONObject, first: Boolean): String? {
        val legs = trip.optJSONArray("legs") ?: return null
        val leg = legs.optJSONObject(if (first) 0 else legs.length() - 1)?.takeIf { it.optString("kind") == "walk" } ?: return null
        val turns = leg.optJSONArray("turns") ?: return null
        val names = (0 until turns.length()).mapNotNull { turns.optJSONObject(it)?.optString("street")?.trim()?.takeIf { s -> s.isNotEmpty() } }
        return if (first) names.firstOrNull() else names.lastOrNull()
    }

    private fun time(leg: JSONObject, k: String, or: Long): Long =
        (if (k == "dep") leg.optLong("liveDep") else leg.optLong("liveArr")).takeIf { it > 0 } ?: leg.optLong(k).takeIf { it > 0 } ?: or

    private fun end(trip: JSONObject, first: Boolean): Place? {
        val legs = trip.optJSONArray("legs") ?: return null
        if (legs.length() == 0) return null
        return if (first) place(legs.getJSONObject(0).optJSONObject("from")) else place(legs.getJSONObject(legs.length() - 1).optJSONObject("to"))
    }

    /** How long the plan gives from getting off the last ride to the end, in seconds. Null for a trip that ends another way. */
    private fun tail(trip: JSONObject): Long? {
        val legs = trip.optJSONArray("legs") ?: return null
        val last = (legs.length() - 1 downTo 0).map { legs.getJSONObject(it) }.firstOrNull { it.optString("kind") != "walk" }?.takeIf { it.optString("kind") in RIDES } ?: return null
        return (trip.optLong("arr") - last.optLong("arr")).takeIf { trip.has("arr") && last.optLong("arr") > 0 && it >= 0 }
    }

    /** How long the plan gives to walk from the start to the first stop, in seconds. Null for a trip that starts another way. */
    private fun lead(trip: JSONObject): Long? {
        val legs = trip.optJSONArray("legs") ?: return null
        val all = (0 until legs.length()).map { legs.getJSONObject(it) }
        val first = all.indexOfFirst { it.optString("kind") != "walk" }.takeIf { it >= 0 } ?: return null
        if (all[first].optString("kind") !in RIDES + "wait") return null
        return all.take(first).sumOf { (it.optLong("arr") - it.optLong("dep")).coerceAtLeast(0) }.takeIf { it <= 2 * 3600 }
    }

    private fun place(o: JSONObject?): Place? {
        if (o == null) return null
        val lat = o.optDouble("lat", 0.0); val lon = o.optDouble("lon", 0.0)
        val code = stopCode(o)
        val name = if (o.isNull("name")) "" else o.optString("name")
        return Place(name, lat, lon, townOf(code, lat, lon), code)
    }

    // The end

    /** reason: Kav's ("arrived", "ended"), or null for a trip Kav stopped telling about. untold: Kav didn't say it ended. */
    private fun finish(t: JSONObject, now: Long, reason: String?, untold: Boolean = false) {
        store.ended(if (untold && t.has("key")) t else null)
        val seen = maxOf(t.optLong("seen"), t.optLong("going"))
        val list = t.getJSONArray("rides")
        val rides = ArrayList<Ride>()
        var partly = false
        // Whether the phone was found on the way at all. Without its location Kav goes by the timetable alone, and then says nothing about being late.
        var located = false
        // Ended by the rider before the end. A ride still ahead, or the last one with more than a few minutes to go, ends the
        // trip where they were; on the last walk, or the last ride close to its stop, they know the way: they got there.
        val ended = reason == "ended" && t.optLong("eta").let { it <= 0 || it - now > 60 }
        var cut = ended && t.optBoolean("ahead")
        // The last ride ridden in public transport, and whether a tremp came after it: "Arrived on time" goes by its timetable.
        var plannedEnd = 0L; var trempLast = false; var tremped = false
        for (i in 0 until list.length()) {
            val r = list.getJSONObject(i)
            val leg = r.getJSONObject("leg")
            val isTremp = tremp(leg)
            val on = r.optLong("on")
            val due = maxOf(r.optLong("est"), if (r.has("est")) 0 else time(leg, "arr", 0))
            var share = 1.0
            var off = if (r.has("off")) r.optLong("off") else when (reason) {
                "ended" -> {
                    // Ended on board: close to the stop, and the last ride, it's the rider putting the phone away.
                    val near = due > on && now >= due - NEARLY_S
                    if (due > on && !near) { share = ((now - on).toDouble() / (due - on)).coerceIn(0.0, 1.0); cut = true }
                    else if (t.optBoolean("ahead")) cut = true
                    if (near && !t.optBoolean("ahead")) maxOf(now, due) else now
                }
                "arrived" -> now
                else -> if (due in on..now) due else seen
            }
            val x = r.optJSONObject("fix")
            // A tremp has no line to be off: where the phone was says nothing about where its road went.
            if (!isTremp && x != null && left(x) && x.optLong("onAt") > on) { share = x.optDouble("along"); off = x.optLong("onAt"); cut = cut || ended }
            // Ended on board: where the phone was then is truer than the time.
            else if (!isTremp && share < 1 && x != null && x.has("onAt") && x.optInt("tail") == 0 && now - x.optLong("onAt") < 150) share = x.optDouble("along")
            if (!aboard(r, leg, on, off)) { log("Ride left out: not on board, as far as the phone could tell"); continue }
            if ((x?.optInt("n") ?: 0) >= 2) located = true
            ride(leg, on, off, r.optInt("wait"), share)?.let {
                rides += it; partly = share < 1
                if (isTremp) { tremped = true; trempLast = true } else { trempLast = false; plannedEnd = leg.optLong("arr") }
            }
        }
        if (rides.isEmpty()) { log("Trip not kept: no ride in it"); return }
        val start = Place.of(t.optJSONObject("start")) ?: rides.first().from
        partly = partly || cut
        // Got there: the whole of its last walk counts, and it ends when Kav reckoned it would.
        val there0 = ended && !cut
        val arrived = reason == "arrived" || (reason == "ended" && !cut && !ended)
        val end = if (partly) rides.last().to else Place.of(t.optJSONObject("end")) ?: rides.last().to
        // There when Kav's Arrive step came, or when the rider ended it, whichever was first.
        val there = t.optLong("there").takeIf { it > 0 }
        val told = if (reason == "arrived" || reason == "ended") minOf(now, there ?: now) else there
        // A last walk that takes far longer than planned is a trip left running, not a walk: it ends as planned, and how late it was isn't known.
        val walked = if (t.has("tail")) rides.last().arr + t.optLong("tail") else null
        val left = told != null && walked != null && told > walked + LEFT_S
        val arr = when {
            there0 -> maxOf(now, t.optLong("eta"), rides.last().arr)
            left -> walked!!
            else -> told ?: maxOf(rides.last().arr, minOf(seen, maxOf(t.optLong("eta"), rides.last().arr)))
        }
        val from = name(t.optString("from"), start, rides.first().from, first = true, street = t.optString("fromStreet"))
        val to = if (partly) end else name(t.optString("to"), end, rides.last().to, first = false, street = t.optString("toStreet"))
        val began = t.optLong("began")
        // A trip is often started at home before leaving: it begins with its first walk, not with the tap. With a tremp
        // first, when the tremp does: waiting for the driver isn't the trip.
        val first = rides.first()
        // Else when the rider left for the first stop: on board, less the wait, less the walk the plan gave; not when Start was tapped.
        val dep = when {
            first.mode == Mode.TREMP -> first.dep
            t.has("lead") -> first.dep - first.waitS - t.optLong("lead")
            else -> maxOf(began, first.dep - first.waitS - LEAVE_S).coerceAtMost(first.dep)
        }
        // Arrived on time: by Kav's plan; with a tremp, the tremp isn't judged, and a bus or train after it by its own timetable.
        val planned = when {
            !(arrived && located && !left) -> 0L
            !tremped -> t.optLong("plan")
            !trempLast && plannedEnd > 0 && t.has("tail") -> plannedEnd + t.optLong("tail")
            else -> 0L
        }
        store.add(Trip("trip:$began", Source.FOLLOWED, from, to, dep, maxOf(arr, rides.last().arr), planned,
            walked(t) + if (there0) t.optInt("rest") else 0, rides))
        log("Trip kept: ${rides.size} ride(s)")
    }

    /**
     * A trip's end, named: as Kav named it; else a place the rider saved, when it's at one; else the stop it began or ended
     * at, or "near" it, a short walk away; else the street it began or ended on; else just where it is (its town).
     */
    private fun name(label: String, at: Place, stop: Place, first: Boolean, street: String): Place {
        if (!nameless(label)) return Place(label, at.lat, at.lon, at.town, at.code)
        if (at.located) Saved.at(places(), at.lat, at.lon)?.let { return Place(it.name, at.lat, at.lon, at.town) }
        if (at.name.isNotBlank() && !nameless(at.name)) return at
        if (at.located && stop.located && stop.name.isNotBlank()) {
            val m = Geo.metres(at.lat, at.lon, stop.lat, stop.lon)
            if (m <= AT_STOP_M) return Place(stop.name, at.lat, at.lon, at.town.takeIf { it > 0 } ?: stop.town, stop.code)
            if (m <= NEAR_M) return Place(stop.name, at.lat, at.lon, at.town.takeIf { it > 0 } ?: stop.town, stop.code, near = true)
        } else if (!at.located && stop.name.isNotBlank()) return stop
        if (street.isNotBlank()) return Place(street, at.lat, at.lon, at.town)
        return Place("", at.lat, at.lon, at.town.takeIf { it > 0 } ?: stop.town)
    }

    /** share: how much of the ride was ridden, below 1 when the rider got off early. Null for next to nothing. */
    private fun ride(leg: JSONObject, on: Long, off: Long, wait: Int, share: Double): Ride? {
        val from = place(leg.optJSONObject("from")) ?: return null
        var to = place(leg.optJSONObject("to")) ?: return null
        val list = leg.optJSONArray("stopList")
        var stops = (0 until (list?.length() ?: 0)).map { list!!.getJSONObject(it) }
        var road = Geo.decode(leg.optString("shape"))
        val through = DoubleArray(stops.size * 2) { i -> stops[i / 2].optDouble(if (i % 2 == 0) "lat" else "lon", 0.0) }
        var metres = when {
            road.size >= 4 -> Geo.length(road)
            stops.size >= 2 -> Geo.length(through) * Geo.DETOUR
            leg.optInt("metres") > 0 -> leg.optInt("metres").toDouble()
            from.located && to.located -> Geo.metres(from.lat, from.lon, to.lat, to.lon) * Geo.DETOUR
            else -> 0.0
        }
        val isTremp = tremp(leg)
        // A tremp left where there's no stop: Kav names it by the stop nearest it.
        if (isTremp && to.code == 0 && to.name.isNotBlank()) to = Place(to.name, to.lat, to.lon, to.town, 0, near = true)
        if (share < 1) {
            if (off - on < 60) return null
            metres *= share
            if (road.size >= 4) road = Geo.upTo(road, share)
            if (stops.size >= 2) {
                stops = stops.take(((stops.size - 1) * share).roundToInt() + 1)
                if (stops.size < 2) return null
                to = place(stops.last()) ?: to
            } else if (road.size >= 4) road.let { r -> to = Place("", r[r.size - 2], r[r.size - 1], townOf(0, r[r.size - 2], r[r.size - 1])) }
        }
        if (road.size < 4 && stops.size >= 2) road = through.copyOf(stops.size * 2)
        return Ride(if (isTremp || leg.isNull("lineNumber")) "" else leg.optString("lineNumber"), if (isTremp) Mode.TREMP else Mode.of(leg.optInt("mode", 3)), from, to, on, maxOf(off, on), wait,
            metres.roundToInt(), if (road.size >= 4) Geo.encode(Geo.simplify(road, 25.0)) else "",
            stops.filter { !it.isNull("name") && it.optString("name").isNotEmpty() }.map { it.optString("name") },
            codes = stops.filter { !it.isNull("name") && it.optString("name").isNotEmpty() }.map(::stopCode))
    }

    companion object {
        /** Kav itself keeps a trip it stopped following this long. */
        const val RESUME_S = 3 * 3600L
        /** Kav's note gone this long without a word: the trip is over. */
        const val SURE_S = 2L
        /** Seen going on this long ago is as good as just now. */
        const val JUST_S = 3 * 60L
        /** Ended on the last ride this near its stop: the rider knows the way from there, and got there. */
        const val NEARLY_S = 5 * 60L
        /** What a rider rides: a ride, or a tremp. */
        private val RIDES = setOf("ride", "tremp")
        /** This close to a stop is at it; up to this, near it. */
        const val AT_STOP_M = 50.0
        const val NEAR_M = 300.0
        const val LEAVE_S = 30 * 60L
        /** This much later than planned at the end, after the last ride, is no walk any more. */
        const val LEFT_S = 15 * 60L
        /** This far from the line's way isn't on it. */
        private const val OFF_M = 700.0
        private const val LEFT_M = 250.0
        private const val STAYED_M = 300.0
    }
}
