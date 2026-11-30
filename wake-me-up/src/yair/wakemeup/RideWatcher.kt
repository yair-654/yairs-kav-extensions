package yair.wakemeup

import android.Manifest
import android.content.Context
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
import kotlin.math.max

/** A ride you're on: where you get off, and when Kav thinks you get there (seconds since 1970). */
class Target(
    val key: String,
    val stopName: String,
    val line: String,
    val lat: Double,
    val lon: Double,
    var arrives: Long,
) {
    /** Kav's navigation moved on from this ride. Kav does that as the phone reaches the stop, before you're off. */
    var kavPast = false
    var seenFar = false
    var nearest = Float.MAX_VALUE
    var nearestAt = 0L
    var slowSince = 0L
    var matches = 0
    var askedAt = 0L
    /** A ride shorter than "Only rides of at least": it never rings for it. */
    var skip = false
}

/**
 * Follows the trip Kav tells it about, and rings once for each ride.
 *
 * With GPS: when you're within the set distance of your stop; right after you passed it (its pin off the road); or when
 * Kav's navigation reaches the stop first. Not if you already got off by yourself. No clock backstop, so traffic
 * can't make it ring early.
 * Without GPS (none, stale or rough, as underground): from 20 s before Kav's live arrival time until 3 minutes after
 * it, and never later.
 *
 * It stops the way you chose, after the time limit, when you board the next ride, or when you end the trip. Kav moving
 * its navigation on doesn't stop it: Kav does that while the bus is still at the stop.
 *
 * A missed stop: only when it's sure you're still on board past your stop: GPS shows you came close and are now
 * 400 m past it, Kav's live data has a vehicle of the same line moving with you for a minute, and you didn't stop the
 * alarm yourself. Then it rings once more, the way you set, saying you missed it.
 */
class RideWatcher(private val core: Core) : LocationListener {
    private var target: Target? = null
    private var fix: Location? = null
    private var fixAt = 0L
    private var prev: Location? = null
    private var prevAt = 0L
    private var listening = false

    private val store = core.app.getSharedPreferences(
        "wakemeup." + core.kav.id().replace(Regex("[^A-Za-z0-9._-]"), "_"), Context.MODE_PRIVATE)

    /** Whether Kav ever told it about a trip: then the rider allowed following trips. */
    val followSeen: Boolean get() = store.getBoolean("followSeen", false)

    private val tick = object : Runnable {
        override fun run() {
            // Switched off: Kav doesn't tell, it just stops calling. Stop watching (and with it, GPS).
            if (!core.alive()) { core.ringer.stop("switched off"); shutDown(); return }
            check()
            if (target != null) core.main.postDelayed(this, TICK_MS)
        }
    }

    fun onTrip(event: String) {
        val e = try { JSONObject(event) } catch (x: Exception) { return }
        if (!followSeen) store.edit().putBoolean("followSeen", true).apply()
        val kind = e.optString("event")
        if (kind == "end") {
            // Ended by the rider: they're awake. Arrived: Kav reached the destination, maybe with you still on board.
            if (e.optString("reason") == "ended") release("trip ended") else kavMovedOn()
            return
        }
        val trip = e.optJSONObject("trip") ?: return
        val step = e.optJSONObject("step") ?: return
        if (step.optString("kind") != "ride") { kavMovedOn(); return }

        val index = step.optInt("legIndex", -1)
        val leg = step.optJSONObject("leg") ?: trip.optJSONArray("legs")?.optJSONObject(index) ?: return
        val to = leg.optJSONObject("to") ?: return
        val lat = to.optDouble("lat", 0.0)
        val lon = to.optDouble("lon", 0.0)
        val line = text(leg, "lineNumber") ?: ""
        val place = e.optJSONArray("steps")?.optJSONObject(step.optInt("index", -1))?.let { text(it, "place") }
        val name = text(to, "name") ?: place ?: ""
        val where = text(to, "stop") ?: String.format(Locale.ROOT, "%.5f,%.5f", lat, lon)
        val key = "$where|$line|${leg.optLong("dep", 0)}"

        var t = target
        if (t == null || t.key != key) {
            // A new ride: you got off the last one, so its alarm stops.
            release("next ride")
            t = Target(key, name, line, lat, lon, 0)
            val minutes = core.prefs.minMinutes
            val planned = leg.optLong("arr", 0) - leg.optLong("dep", 0)
            t.skip = minutes > 0 && planned in 1 until minutes * 60L
            target = t
            if (t.skip) core.kav.log("not watching: a ${planned / 60} min ride, under $minutes min")
            else {
                listen()
                core.main.postDelayed(tick, TICK_MS)
            }
        }
        if (t.skip) return
        t.kavPast = false
        t.arrives = estimate(trip, leg, e)
        if (!fired(key) && t.arrives > 0) {
            // Wakes Kav at the arrival time even if Android put it to sleep.
            try { core.kav.alarm(ALARM_RIDE, (t.arrives - EARLY_S) * 1000) } catch (x: Exception) { core.kav.log("alarm: ${x.message}") }
        }
        check()
    }

    private fun kavMovedOn() {
        val t = target ?: return
        if (t.skip) { release(null); return }
        if (t.kavPast) return
        t.kavPast = true
        if (!fired(t.key)) {
            // Kav saw the phone reach the stop before it rang (a small distance, a jumpy fix): ring now, while the bus is there.
            val m = metresNow(t)
            if (m != null && m <= max(core.prefs.distance, 150).toFloat() && slowFor(t) < 20_000L) fire(t, "Kav reached the stop")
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

        val metres = metresNow(t)
        val near = core.prefs.distance
        if (metres != null) {
            if (metres > near + 100) t.seenFar = true
            if (metres < t.nearest) { t.nearest = metres; t.nearestAt = nowMs }
        }
        trackSlow(t)

        // While it rings, it stops only the rider's way, at the time limit, at the next ride or when the trip ends.
        // (No "got off" guess: Kav's live bus positions lag 25-60 s, so the bus still looked next to you.)
        if (ringing) return
        if (t.arrives > 0 && now > t.arrives + FORGET_S) { release(null); return }

        if (fired(t.key)) {
            if (userStopped(t.key) || fired(missedKey(t))) {
                // Done with this ride: the rider stopped it, or it already said they missed it.
                unlisten()
                if (t.kavPast) release(null)
            } else {
                watchMissed(t, metres)
            }
            return
        }

        // Got off by themselves before it rang (Kav woke late, say): stay quiet.
        if (t.kavPast && metres != null && metres <= 300f && slowFor(t) >= 20_000L) {
            markFired(t.key)
            core.kav.log("not ringing: already off")
            return
        }

        // On a short ride that starts near the stop, distance alone would ring at once: then wait until close to arrival.
        val soon = t.arrives > 0 && t.arrives - now <= 120
        val byGps = metres != null && metres <= near && (t.seenFar || soon)
        // Came close and is now going away, within 3 minutes: the stop's pin is a little off the road.
        val passed = metres != null && t.seenFar && t.nearest <= near + 200 && metres >= t.nearest + 150 &&
            nowMs - t.nearestAt <= LATE_S * 1000
        val byTime = metres == null && t.arrives > 0 && now >= t.arrives - EARLY_S
        when {
            byGps -> fire(t, "${metres?.toInt()} m from the stop")
            passed -> fire(t, "just passed the stop")
            byTime && now <= t.arrives + LATE_S -> fire(t, "arrival time, no GPS")
            byTime -> {
                markFired(t.key)
                core.kav.log("not ringing: more than 3 minutes late, no GPS")
            }
        }
    }

    /** Sure you're still riding past your stop: on the line's live vehicle, well past the stop. */
    private fun watchMissed(t: Target, metres: Float?) {
        val f = fresh()
        if (t.line.isBlank() || f == null || metres == null) { t.matches = 0; return }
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
                val now = metresNow(t)
                val past = now != null && t.nearest <= core.prefs.distance + 200 && now >= t.nearest + MISSED_PAST_M
                if (t.matches >= MISSED_MATCHES && past && !fired(missedKey(t)) && !userStopped(t.key)) {
                    markFired(missedKey(t))
                    core.kav.log("missed the stop: on line ${t.line}'s vehicle, ${now?.toInt()} m past")
                    core.ringer.ring(Ring(missedKey(t), t.stopName, t.line, test = false, missed = true))
                }
            }
        }
    }

    /** Switched off or reloaded: stop watching and stop GPS. */
    fun shutDown() {
        target = null
        core.main.removeCallbacks(tick)
        unlisten()
    }

    private fun fire(t: Target, why: String) {
        markFired(t.key)
        try { core.kav.alarm(ALARM_RIDE, 0) } catch (x: Exception) {}
        core.kav.log("ringing: $why")
        core.ringer.ring(Ring(t.key, t.stopName, t.line, test = false))
    }

    /** The rider stopped this alarm themselves: no "you missed it" afterwards. */
    fun stoppedByRider(key: String) {
        store.edit().putLong("user:$key", System.currentTimeMillis()).apply()
    }

    private fun release(why: String?) {
        val t = target ?: return
        target = null
        core.main.removeCallbacks(tick)
        unlisten()
        try { core.kav.alarm(ALARM_RIDE, 0) } catch (x: Exception) {}
        if (why != null) {
            core.ringer.stopFor(t.key, why)
            core.ringer.stopFor(missedKey(t), why)
        }
    }

    private fun missedKey(t: Target) = "missed:" + t.key

    /** When Kav thinks you get off this ride: its own live estimate while on board, else the ride's live time, else the timetable. */
    private fun estimate(trip: JSONObject, leg: JSONObject, e: JSONObject): Long {
        val arr = leg.optLong("arr", 0)
        val eta = num(e, "eta")
        val tripArr = trip.optLong("arr", 0)
        if (eta > 0 && tripArr > 0 && arr > 0) {
            // Kav's eta is "when you get off now" plus the planned rest of the trip, so take the rest off again.
            val est = eta - (tripArr - arr)
            if (abs(est - arr) < 3 * 3600) return est
        }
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

    private fun metresNow(t: Target): Float? {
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

    private fun listen() {
        if (listening) return
        val ctx = core.app
        val fine = ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) { core.kav.log("no location permission: using arrival times only"); return }
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return
        val providers = if (fine) listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                        else listOf(LocationManager.NETWORK_PROVIDER)
        for (p in providers) {
            try {
                if (lm.isProviderEnabled(p)) {
                    lm.requestLocationUpdates(p, 1000L, 0f, this, Looper.getMainLooper())
                    listening = true
                }
            } catch (x: Exception) {
                core.kav.log("can't use $p: ${x.message}")
            }
        }
    }

    private fun unlisten() {
        fix = null
        prev = null
        if (!listening) return
        listening = false
        try { core.app.getSystemService(LocationManager::class.java)?.removeUpdates(this) } catch (x: Exception) {}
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
