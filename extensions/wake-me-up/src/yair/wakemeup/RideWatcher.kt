package yair.wakemeup

import android.Manifest
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

/** A ride you're on: where you get off, its road, and when Kav thinks you get there (seconds since 1970). */
class Target(
    val key: String,
    val stopName: String,
    val line: String,
    val lat: Double,
    val lon: Double,
    val road: Road?,
    var arrives: Long,
    /** A train ride: its "line" is the train's own number. */
    val train: Boolean = false,
) {
    /** Kav's navigation moved on from this ride. Kav does that as the phone reaches the stop, before you're off. */
    var kavPast = false
    /** How far along the road you are, and when it was measured (for your speed). */
    var along: Double? = null
    val track = ArrayDeque<Pair<Long, Double>>()
    var closeOnRoad = false
    var nearest = Float.MAX_VALUE
    var nearestAt = 0L
    var slowSince = 0L
    var matches = 0
    var askedAt = 0L
    /** A ride shorter than "Only rides of at least": it never rings for it. */
    var skip = false
    /** Where the stop before yours is along the road, for "Only once my stop is next"; null when it isn't known. */
    var prevAlong: Double? = null
    /** When its GPS starts, in seconds since 1970 (0: at once); before that, only the location Kav asks for itself. */
    var gpsAt = 0L
}

/** The ride you wait for, when "Wake me" includes your line coming. */
class Waiting(
    val key: String,
    val stopRef: String?,
    val stopName: String,
    val line: String,
    val planned: Long,
    var live: Long,
    val train: Boolean = false,
) {
    var askedAt = 0L
}

/**
 * Follows the trip Kav tells it about, and rings once for each ride, the set time before your stop.
 *
 * How long until your stop, as accurately as it can know:
 *  - Kav's own estimate of when this ride gets to your stop (Kav 5.3's step "alightAt": by the bus you're on and where
 *    you are on its road), told again each time it moves a minute (the "alight" event). Later parts of the trip don't
 *    change it. Without it (it shouldn't happen on Kav 5.3), the ride's live time, else the timetable.
 *  - Checked against your own progress: how far you still have along the ride's real road (its "shape") and how fast
 *    you actually moved along it over the last minute. If Kav says it's time but you're still far and slow (a jam), it
 *    waits; if you're moving faster than Kav thinks, it rings by your progress.
 *  - At the stop by road, or when Kav's navigation reaches the stop first: at once.
 *  - With no GPS on the road (none, stale, rough, underground): by Kav's time alone, and never more than 3 minutes late.
 *
 * It stops the way you chose, after the time limit, when you board the next ride, or when you end the trip.
 *
 * A missed stop: only when it's sure you're still on board past your stop (GPS shows you're 400 m past it, Kav's live
 * data has a vehicle of the same line moving with you for a minute, and you didn't stop the alarm yourself).
 *
 * Waiting (with "Wake me" on "When my line is coming" or "Both"): it rings the set time before your line's live
 * departure at your stop, and stops once you board. It follows the line of the trip as Kav has it: when a connection
 * won't work, it moves to another bus only once you take Kav's new route (a "replan" with the new trip).
 */
class RideWatcher(private val core: Core) : LocationListener {
    private var target: Target? = null
    private var waiting: Waiting? = null
    private var fix: Location? = null
    private var fixAt = 0L
    private var prev: Location? = null
    private var prevAt = 0L
    private var listening = false
    private var gpsOn = false
    private val store get() = core.store

    /** Whether Kav ever told it about a trip: then the rider allowed following trips. */
    val followSeen: Boolean get() = store.getBoolean("followSeen", false)

    /**
     * Whether "Follow your trips" is on now. First Kav's own answer (kav.allows, from Kav's extension-switches change);
     * a Kav without it has no such method, so then it reads Kav's own record of the rider's switch
     * (uk.noammm.kav.ext.TripAccess.allows, through Kav's class loader; read only, nothing hooked or changed), as
     * Soldiers does. If a Kav update renames it: whether a trip event ever came (followSeen), as before.
     */
    val followOn: Boolean
        get() {
            if (!publicFailed) {
                try {
                    val m = publicAllows ?: core.kav.javaClass.getMethod("allows", String::class.java).also { publicAllows = it }
                    return m.invoke(core.kav, "trips.follow") as Boolean
                } catch (x: Throwable) {
                    // NoSuchMethodException or a LinkageError on a Kav without it: the old way from now on.
                    publicFailed = true
                }
            }
            try {
                val m = allowsMethod ?: run {
                    val c = Class.forName("uk.noammm.kav.ext.TripAccess", true, core.kav.kavClassLoader())
                    val inst = c.getField("INSTANCE").get(null)
                    val method = c.getMethod("allows", String::class.java, String::class.java)
                    allowsOwner = inst
                    method.also { allowsMethod = it }
                }
                return m.invoke(allowsOwner, core.kav.id(), "trips.follow") as Boolean
            } catch (x: Throwable) {
                if (!allowsFailed) { allowsFailed = true; core.kav.log("can't read the Follow your trips switch: ${x.javaClass.simpleName}") }
            }
            return followSeen
        }
    @Volatile private var allowsMethod: java.lang.reflect.Method? = null
    @Volatile private var allowsOwner: Any? = null
    @Volatile private var allowsFailed = false
    @Volatile private var publicAllows: java.lang.reflect.Method? = null
    @Volatile private var publicFailed = false

    private val tick = object : Runnable {
        override fun run() {
            // Switched off: Kav doesn't tell, it just stops calling. Clean up everything this copy started.
            if (!core.alive()) { core.cleanUp(); return }
            check()
            checkWaiting()
            if (target != null || waiting != null) core.main.postDelayed(this, TICK_MS)
        }
    }

    private fun ticking() {
        core.main.removeCallbacks(tick)
        core.main.postDelayed(tick, TICK_MS)
    }

    fun onTrip(event: String) {
        val e = try { JSONObject(event) } catch (x: Exception) { return }
        if (!followSeen) store.edit().putBoolean("followSeen", true).apply()
        val kind = e.optString("event")
        if (kind == "end") {
            stopWaiting("trip ended")
            // Ended by the rider: they're awake. Arrived: Kav reached the destination, maybe with you still on board.
            if (e.optString("reason") == "ended") release("trip ended") else kavMovedOn()
            return
        }
        val trip = e.optJSONObject("trip") ?: return
        val step = e.optJSONObject("step") ?: return
        val stepKind = step.optString("kind")
        val index = step.optInt("legIndex", -1)
        val leg = step.optJSONObject("leg") ?: trip.optJSONArray("legs")?.optJSONObject(index)

        if (stepKind == "wait" && leg != null) { onWait(leg, e, step); return }
        stopWaiting(if (stepKind == "ride") "boarded" else "moved on")
        if (stepKind != "ride" || leg == null) { kavMovedOn(); return }

        val to = leg.optJSONObject("to") ?: return
        val lat = to.optDouble("lat", 0.0)
        val lon = to.optDouble("lon", 0.0)
        val line = text(leg, "lineNumber") ?: ""
        val place = e.optJSONArray("steps")?.optJSONObject(step.optInt("index", -1))?.let { text(it, "place") }
        val name = text(to, "name") ?: place ?: ""
        val where = text(to, "stop") ?: String.format(Locale.ROOT, "%.5f,%.5f", lat, lon)
        val key = "$where|$line|${leg.optLong("dep", 0)}"
        // "Wake me" is only for your line: nothing to watch on board. A new ride still stops the last one's alarm.
        if (!core.prefs.rideAlarm) {
            if (target?.key != key) release("next ride")
            return
        }

        var t = target
        if (t == null || t.key != key) {
            // A new ride: you got off the last one, so its alarm stops.
            release("next ride")
            t = Target(key, name, line, lat, lon, Road.of(leg.optString("shape")), 0, train = leg.optInt("mode", -1) == 2)
            val minutes = core.prefs.minMinutes
            val planned = leg.optLong("arr", 0) - leg.optLong("dep", 0)
            t.skip = minutes > 0 && planned in 1 until minutes * 60L
            t.prevAlong = stopBefore(leg, t.road)
            target = t
            if (t.skip) core.kav.log("not watching: a ${planned / 60} min ride, under $minutes min")
            else {
                if (t.road == null) core.kav.log("no road for this ride: by Kav's time only")
                listen()
                ticking()
            }
        }
        if (t.skip) return
        t.kavPast = false
        t.arrives = estimate(leg, step)
        if (!fired(key) && t.arrives > 0) {
            // Wakes Kav in time even if Android put it to sleep.
            try { core.kav.alarm(ALARM_RIDE, (t.arrives - core.prefs.leadS) * 1000) } catch (x: Exception) { core.kav.log("alarm: ${x.message}") }
        }
        planGps(t, leg)
        check()
    }

    /**
     * Full GPS (every second) only from 8 minutes plus "How early" before the ride gets there, by the earlier of Kav's
     * estimate and the timetable, as Kav does for its own trip. Before that it takes only the location Kav asks for
     * itself (every 2 minutes on board). Worked out again on every trip event; a Kav alarm starts it with Kav asleep.
     */
    private fun planGps(t: Target, leg: JSONObject) {
        if (fired(t.key)) {
            // Rang already (Kav started again after that, say): GPS stays for "You missed your stop".
            if (!userStopped(t.key) && !fired(missedKey(t))) gpsStart("rang already, watching for a missed stop")
            return
        }
        val now = System.currentTimeMillis() / 1000
        val arr = leg.optLong("arr", 0)
        val soonest = listOf(arr, t.arrives).filter { it > 0 }.minOrNull()
        val was = t.gpsAt
        t.gpsAt = if (soonest == null) 0L else soonest - core.prefs.leadS - GPS_BEFORE_S
        if (t.gpsAt <= now) {
            try { core.kav.alarm(ALARM_GPS, 0) } catch (x: Exception) {}
            gpsStart(if (soonest == null) "no arrival time for this ride" else "${(soonest - now) / 60} min to the stop")
            return
        }
        try { core.kav.alarm(ALARM_GPS, t.gpsAt * 1000) } catch (x: Exception) { core.kav.log("gps alarm: ${x.message}") }
        if (gpsOn && t.gpsAt - now > GPS_LATER_S && core.ringer.current?.key != t.key) {
            gpsStop("Kav's estimate moved later: GPS again in ${(t.gpsAt - now) / 60} min")
        } else if (!gpsOn && abs(t.gpsAt - was) >= 60) {
            core.kav.log("GPS from ${java.text.SimpleDateFormat("HH:mm", Locale.ROOT).format(java.util.Date(t.gpsAt * 1000))}, until then Kav's own location")
        }
    }

    private fun kavMovedOn() {
        val t = target ?: return
        if (t.skip) { release(null); return }
        if (t.kavPast) return
        t.kavPast = true
        if (!fired(t.key)) {
            // Kav saw the phone reach the stop before it rang: ring now, while the bus is there.
            val m = straightNow(t)
            if ((m == null || m <= 150f) && slowFor(t) < 20_000L) fire(t, "Kav reached the stop")
        }
        check()
    }

    fun check() {
        val t = target ?: return
        if (t.skip) return
        val now = System.currentTimeMillis() / 1000
        val nowMs = SystemClock.elapsedRealtime()
        val ringingKey = core.ringer.current?.key
        val ringing = ringingKey == t.key || ringingKey == missedKey(t)
        // Its time came (the GPS alarm or the timer): full GPS from now.
        if (!gpsOn && listening && !fired(t.key) && now >= t.gpsAt) gpsStart("its time: 8 min plus How early before the stop")

        val straight = straightNow(t)
        if (straight != null && straight < t.nearest) { t.nearest = straight; t.nearestAt = nowMs }
        val left = roadLeft(t, nowMs)
        trackSlow(t)

        // While it rings, it stops only the rider's way, at the time limit, at the next ride or when the trip ends.
        if (ringing) return
        // "Wake me" changed to only your line during the ride: stop watching it.
        if (!core.prefs.rideAlarm) { release(null); return }
        if (t.arrives > 0 && now > t.arrives + FORGET_S) { release(null); return }

        if (fired(t.key)) {
            if (userStopped(t.key) || fired(missedKey(t))) {
                // Done with this ride: the rider stopped it, or it already said they missed it.
                unlisten()
                if (t.kavPast) release(null)
            } else {
                watchMissed(t, straight)
            }
            return
        }

        // Got off by themselves before it rang (Kav woke late, say): stay quiet.
        if (t.kavPast && straight != null && straight <= 300f && slowFor(t) >= 20_000L) {
            markFired(t.key)
            core.kav.log("not ringing: already off")
            return
        }

        val lead = core.prefs.leadS
        val kavLeft = if (t.arrives > 0) t.arrives - now else null
        if (left != null) {
            // On the road with GPS: Kav's live time, checked against your own progress along the road.
            val speed = speedAlong(t, nowMs)
            val ownLeft = if (speed != null && speed >= 0.5) (left / speed).toLong() else null
            val atStop = left <= AT_STOP_M
            val kavSays = kavLeft != null && kavLeft <= lead
            // Kav says it's time, unless your own progress says you're clearly still far (stuck in a jam).
            val farBehind = ownLeft == null && speed != null && left > 300 || ownLeft != null && ownLeft > lead * 2 && left > 300
            val ownSays = ownLeft != null && ownLeft <= lead && (speed ?: 0.0) >= 2.0
            // "Only once my stop is next": by time only once you're past the stop before yours on the road.
            val early = core.prefs.nextOnly && t.prevAlong.let { pa -> pa != null && (t.along ?: 0.0) < pa + PAST_PREV_M }
            when {
                atStop -> fire(t, "at the stop by road")
                early && (kavSays || ownSays) -> {}
                kavSays && !farBehind -> fire(t, "Kav's live time: ${kavLeft}s left, ${left.toInt()} m by road")
                ownSays -> fire(t, "your progress: about ${ownLeft}s left, ${left.toInt()} m by road")
                passed(t, straight, nowMs) -> fire(t, "just passed the stop")
            }
            return
        }
        // No GPS on the road: Kav's live time alone, never more than 3 minutes late.
        if (kavLeft != null && kavLeft <= lead) {
            if (now <= t.arrives + LATE_S) fire(t, "Kav's live time, no GPS on the road")
            else { markFired(t.key); core.kav.log("not ringing: more than 3 minutes late, no GPS") }
            return
        }
        if (passed(t, straight, nowMs)) fire(t, "just passed the stop")
    }

    /**
     * How far along the ride's road the stop before yours is, from the ride's list of stops (Kav 5.2.5's "stopList"),
     * found stop by stop from the first so a road that loops back finds the right place. Null without a road, without
     * the list, or when it doesn't fit the road (the gate is then off and it rings by time, as before).
     */
    private fun stopBefore(leg: JSONObject, road: Road?): Double? {
        road ?: return null
        val stops = leg.optJSONArray("stopList") ?: return null
        if (stops.length() < 3) return 0.0
        var at = 0.0
        for (i in 1 until stops.length() - 1) {
            val s = stops.optJSONObject(i) ?: return null
            val la = s.optDouble("lat", 0.0); val lo = s.optDouble("lon", 0.0)
            if (la == 0.0 && lo == 0.0) return null
            val spot = road.locate(la, lo, at)
            if (spot.off > OFF_ROAD_M) return null
            at = maxOf(at, spot.along)
        }
        return if (at < road.length - 5) at else null
    }

    /** Came near the stop and now going away, within 3 minutes: the stop's pin is a little off the road. */
    private fun passed(t: Target, straight: Float?, nowMs: Long): Boolean =
        straight != null && t.closeOnRoad && t.nearest <= 250f && straight >= t.nearest + 150 &&
            nowMs - t.nearestAt <= LATE_S * 1000

    /** Metres left along the road to your stop, from a fresh fix on the road; null when that isn't known. */
    private fun roadLeft(t: Target, nowMs: Long): Double? {
        val road = t.road ?: return null
        val f = fresh() ?: return null
        val spot = road.locate(f.latitude, f.longitude, t.along)
        if (spot.off > OFF_ROAD_M) return null
        // Along the road you only go forward: a fix a little behind is noise.
        val along = maxOf(spot.along, (t.along ?: 0.0) - 30.0)
        t.along = along
        t.track.addLast(fixAt to along)
        while (t.track.size > 2 && nowMs - t.track.first().first > SPEED_WINDOW_MS + 30_000) t.track.removeFirst()
        val left = (road.length - along).coerceAtLeast(0.0)
        if (left <= 200) t.closeOnRoad = true
        return left
    }

    /** Your speed along the road over about the last minute, in m/s; null until there's enough to tell. */
    private fun speedAlong(t: Target, nowMs: Long): Double? {
        val last = t.track.lastOrNull() ?: return null
        val first = t.track.firstOrNull { last.first - it.first <= SPEED_WINDOW_MS } ?: return null
        val secs = (last.first - first.first) / 1000.0
        if (secs < 20) return null
        return ((last.second - first.second) / secs).coerceAtLeast(0.0)
    }

    // Waiting for your ride

    private fun onWait(leg: JSONObject, e: JSONObject, step: JSONObject) {
        // Kav moved on from the last ride (at a transfer it can jump to the wait while the bus is still at the stop), so
        // its alarm keeps going: only boarding the next ride stops it.
        if (target != null) kavMovedOn()
        if (!core.prefs.waitAlarm) { stopWaiting("setting off"); return }
        val from = leg.optJSONObject("from")
        val stopRef = from?.let { text(it, "stop") }
        val line = text(leg, "lineNumber") ?: ""
        val planned = leg.optLong("dep", 0)
        val name = from?.let { text(it, "name") }
            ?: e.optJSONArray("steps")?.optJSONObject(step.optInt("index", -1))?.let { text(it, "place") } ?: ""
        val key = "wait|${stopRef ?: name}|$line|$planned"
        val live = num(leg, "liveDep").takeIf { it > 0 } ?: planned
        val w = waiting
        if (w == null || w.key != key) {
            stopWaiting("another ride")
            waiting = Waiting(key, stopRef, name, line, planned, live, train = leg.optInt("mode", -1) == 2)
            ticking()
        } else if (num(leg, "liveDep") > 0) {
            w.live = live
        }
        val ww = waiting ?: return
        if (!fired(ww.key) && ww.live > 0) {
            try { core.kav.alarm(ALARM_WAIT, (ww.live - core.prefs.leadS) * 1000) } catch (x: Exception) {}
        }
        checkWaiting()
    }

    /** Rings the set time before your ride's live departure from your stop. */
    fun checkWaiting() {
        val w = waiting ?: return
        if (!core.prefs.waitAlarm) { stopWaiting("setting off"); return }
        if (fired(w.key)) return
        val now = System.currentTimeMillis() / 1000
        val nowMs = SystemClock.elapsedRealtime()
        // Kav's live departures at the stop, as its board shows them: off the main thread, every 20 s, or once a minute while it's still far.
        val every = if (w.live > 0 && w.live - now > core.prefs.leadS + DEPARTURES_NEAR_S) DEPARTURES_FAR_MS else DEPARTURES_EVERY_MS
        if (w.stopRef != null && w.line.isNotBlank() && nowMs - w.askedAt >= every) {
            w.askedAt = nowMs
            val q = JSONObject().put("stop", w.stopRef).put("limit", 40).toString()
            core.background.execute {
                val answer = try { core.kav.departures(q) } catch (x: Exception) { null }
                core.main.post {
                    if (waiting !== w || answer == null) return@post
                    val list = try { JSONArray(answer) } catch (x: Exception) { return@post }
                    var best: JSONObject? = null
                    for (i in 0 until list.length()) {
                        val d = list.optJSONObject(i) ?: continue
                        if (d.optString("line") != w.line || d.optBoolean("cancelled", false)) continue
                        val off = abs(d.optLong("at", 0) - w.planned)
                        if (off <= 15 * 60 && (best == null || off < abs(best.optLong("at", 0) - w.planned))) best = d
                    }
                    best?.let { d -> w.live = num(d, "live").takeIf { it > 0 } ?: d.optLong("at", w.live) }
                    checkWaiting()
                }
            }
        }
        val left = w.live - now
        if (w.live > 0 && left <= core.prefs.leadS) {
            markFired(w.key)
            try { core.kav.alarm(ALARM_WAIT, 0) } catch (x: Exception) {}
            if (left < -60) { core.kav.log("not ringing: your ride already left"); return }
            core.kav.log("ringing: line ${w.line} is coming, ${left}s by its live time")
            core.ringer.ring(Ring(w.key, w.stopName, w.line, test = false, kind = Ring.Kind.WAIT, train = w.train))
        }
    }

    private fun stopWaiting(why: String?) {
        val w = waiting ?: return
        waiting = null
        try { core.kav.alarm(ALARM_WAIT, 0) } catch (x: Exception) {}
        if (why != null) core.ringer.stopFor(w.key, why)
    }

    /** Sure you're still riding past your stop: on the line's live vehicle, well past the stop. */
    private fun watchMissed(t: Target, straight: Float?) {
        val f = fresh()
        // A train's "line" is its own number, which buses can share: Kav's live vehicles by line can't tell them apart.
        if (t.train || t.line.isBlank() || f == null || straight == null) { t.matches = 0; return }
        val nowMs = SystemClock.elapsedRealtime()
        if (nowMs - t.askedAt < VEHICLE_EVERY_MS) return
        t.askedAt = nowMs
        val speed = speedOf(f)
        val q = JSONObject().put("line", t.line).put("near", JSONArray().put(f.latitude).put(f.longitude)).put("km", 1).toString()
        core.background.execute {
            val answer = try { core.kav.vehicles(q) } catch (x: Exception) { null }
            core.main.post {
                if (target !== t) return@post
                var together = false
                if (answer != null && speed >= 3f) {
                    val list = try { JSONArray(answer) } catch (x: Exception) { JSONArray() }
                    val v = list.optJSONObject(0)
                    if (v != null) {
                        // A vehicle's position is a little old: allow for how far the bus went since.
                        val age = (System.currentTimeMillis() / 1000 - v.optLong("at", 0)).coerceAtLeast(0)
                        val allowed = (80 + age * speed).coerceAtMost(500f)
                        together = age <= 90 && v.optDouble("metres", 1e9) <= allowed
                    }
                }
                t.matches = if (together) t.matches + 1 else 0
                val now = straightNow(t)
                val past = now != null && t.nearest <= 400f && now >= t.nearest + MISSED_PAST_M
                if (t.matches >= MISSED_MATCHES && past && !fired(missedKey(t)) && !userStopped(t.key)) {
                    markFired(missedKey(t))
                    core.kav.log("missed the stop: on line ${t.line}'s vehicle, ${now?.toInt()} m past")
                    core.ringer.ring(Ring(missedKey(t), t.stopName, t.line, test = false, kind = Ring.Kind.MISSED, train = t.train))
                }
            }
        }
    }

    /** Switched off or reloaded: stop watching and stop GPS. */
    fun shutDown() {
        target = null
        waiting = null
        core.main.removeCallbacks(tick)
        unlisten()
        try { core.kav.alarm(ALARM_GPS, 0) } catch (x: Exception) {}
    }

    private fun fire(t: Target, why: String) {
        markFired(t.key)
        try { core.kav.alarm(ALARM_RIDE, 0) } catch (x: Exception) {}
        try { core.kav.alarm(ALARM_GPS, 0) } catch (x: Exception) {}
        // "You missed your stop" needs GPS after the stop.
        if (listening) gpsStart("ringing")
        core.kav.log("ringing: $why")
        core.ringer.ring(Ring(t.key, t.stopName, t.line, test = false, train = t.train))
    }

    /** The rider stopped this alarm themselves: no "you missed it" afterwards. */
    fun stoppedByRider(key: String) {
        store.edit().putLong("user:$key", System.currentTimeMillis()).apply()
    }

    private fun release(why: String?) {
        val t = target ?: return
        target = null
        if (waiting == null) core.main.removeCallbacks(tick)
        unlisten()
        try { core.kav.alarm(ALARM_RIDE, 0) } catch (x: Exception) {}
        try { core.kav.alarm(ALARM_GPS, 0) } catch (x: Exception) {}
        if (why != null) {
            core.ringer.stopFor(t.key, why)
            core.ringer.stopFor(missedKey(t), why)
        }
    }

    private fun missedKey(t: Target) = "missed:" + t.key

    /** When you get off this ride: Kav's own estimate (Kav 5.3's "alightAt"), else the ride's live time, else the timetable. */
    private fun estimate(leg: JSONObject, step: JSONObject): Long {
        val arr = leg.optLong("arr", 0)
        val alight = num(step, "alightAt")
        if (alight > 0 && (arr <= 0 || abs(alight - arr) < 3 * 3600)) return alight
        val live = num(leg, "liveArr")
        return if (live > 0) live else arr
    }

    private fun trackSlow(t: Target) {
        val f = fresh()
        if (f == null || speedOf(f) >= SLOW_MPS) { t.slowSince = 0L; return }
        if (t.slowSince == 0L) t.slowSince = SystemClock.elapsedRealtime()
    }

    private fun slowFor(t: Target) = if (t.slowSince == 0L) 0L else SystemClock.elapsedRealtime() - t.slowSince

    private fun fresh(): Location? {
        val f = fix ?: return null
        if (SystemClock.elapsedRealtime() - fixAt >= FRESH_MS) return null
        if (f.hasAccuracy() && f.accuracy > MAX_ACCURACY_M) return null
        return f
    }

    /** Straight-line metres to the stop (for "passed" and a missed stop only; the ring itself goes by road). */
    private fun straightNow(t: Target): Float? {
        val f = fresh() ?: return null
        if (t.lat == 0.0 && t.lon == 0.0) return null
        val out = FloatArray(1)
        Location.distanceBetween(f.latitude, f.longitude, t.lat, t.lon, out)
        return out[0]
    }

    private fun speedOf(f: Location): Float {
        if (f.hasSpeed()) return f.speed
        val p = prev ?: return 0f
        val secs = (fixAt - prevAt) / 1000f
        return if (secs >= 1f) p.distanceTo(f) / secs else 0f
    }

    private fun hasFine() = core.app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    private fun hasCoarse() = core.app.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** From boarding: the location other apps ask for (Kav's own, for its trip), at no cost of its own. */
    private fun listen() {
        if (listening) return
        if (!hasFine() && !hasCoarse()) { core.kav.log("no location permission: by Kav's time only"); return }
        val lm = core.app.getSystemService(LocationManager::class.java) ?: return
        listening = true
        passive(lm)
    }

    private fun passive(lm: LocationManager) {
        try {
            lm.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
        } catch (x: Exception) {
            core.kav.log("can't use passive: ${x.message}")
        }
    }

    /** Full GPS, every second, near the stop. */
    private fun gpsStart(why: String) {
        if (gpsOn || !listening) return
        val lm = core.app.getSystemService(LocationManager::class.java) ?: return
        val providers = if (hasFine()) listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                        else listOf(LocationManager.NETWORK_PROVIDER)
        for (p in providers) {
            try {
                if (lm.isProviderEnabled(p)) {
                    lm.requestLocationUpdates(p, 1000L, 0f, this, Looper.getMainLooper())
                    gpsOn = true
                }
            } catch (x: Exception) {
                core.kav.log("can't use $p: ${x.message}")
            }
        }
        core.kav.log(if (gpsOn) "GPS on: $why" else "GPS couldn't start ($why): Kav's own location only")
    }

    /** Back to Kav's own location only, keeping the last fix. */
    private fun gpsStop(why: String) {
        if (!gpsOn) return
        gpsOn = false
        val lm = core.app.getSystemService(LocationManager::class.java)
        try { lm?.removeUpdates(this) } catch (x: Exception) {}
        if (listening && lm != null) passive(lm)
        core.kav.log("GPS off: $why")
    }

    private fun unlisten() {
        fix = null
        prev = null
        if (!listening) return
        listening = false
        val was = gpsOn
        gpsOn = false
        try { core.app.getSystemService(LocationManager::class.java)?.removeUpdates(this) } catch (x: Exception) {}
        if (was) core.kav.log("GPS off: done with this ride")
    }

    override fun onLocationChanged(location: Location) {
        val old = fix
        // Keep a sharp GPS fix over a rougher network one that comes right after it.
        if (old != null && SystemClock.elapsedRealtime() - fixAt < 10_000 && old.hasAccuracy() && location.hasAccuracy() &&
            location.accuracy > old.accuracy + 50) return
        prev = old
        prevAt = fixAt
        fix = location
        fixAt = SystemClock.elapsedRealtime()
        check()
    }

    // Android 8 to 10 have no default bodies for these.
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}
    @Deprecated("Deprecated in Android")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    private fun fired(key: String) = store.getLong("fired:$key", 0) > 0
    private fun userStopped(key: String) = store.getLong("user:$key", 0) > 0

    private fun markFired(key: String) {
        val now = System.currentTimeMillis()
        val edit = store.edit()
        for ((k, v) in store.all) {
            if ((k.startsWith("fired:") || k.startsWith("user:")) && v is Long && now - v > 86_400_000L) edit.remove(k)
        }
        edit.putLong("fired:$key", now).apply()
    }

    private fun text(o: JSONObject, key: String): String? =
        if (o.isNull(key)) null else o.optString(key).trim().takeIf { it.isNotEmpty() }

    private fun num(o: JSONObject, key: String): Long = if (o.isNull(key)) 0 else o.optLong(key, 0)
}
