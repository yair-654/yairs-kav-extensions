package yair.bestseat

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import kav.kavapp.api.Kav
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * The notification as the bus nears, when the rider turned it on. Kav tells the extension where the trip it follows is
 * (`kav.onTrip`, only while the rider allows "Follow your trips"); while the rider waits at a stop for a ride, the
 * extension asks Kav every 15 seconds (every minute while it's still far off) for the ride's live time at that stop
 * (`kav.departures`) and, for a bus, where the line's buses are (`kav.vehicles`). It notifies once, when the ride is a
 * minute or less away, or a bus of the line is within 350 m of the stop and coming closer (so a bus parked at its first
 * stop doesn't count). Never for a ride Best Seat has no line for, and once for a ride; it follows the ride the rider
 * picks: picking another takes the notification of the one before away, and going back to that one is a new pick. It
 * stops asking once the rider boards, the trip ends, the setting or "Follow your trips" is turned off, or the extension
 * is; half an hour after the ride was due, by its live time when it's late; and 2 hours after at the very most.
 *
 * And on board, for a ride that switches sides, once, about a minute before the stop to move at. From about 3 minutes
 * before the bus should get there (its timetable time at that stop plus how late it runs; at an even pace along its
 * road between its live times when the stop's board doesn't say), it looks every 15 seconds
 * the same way as at the boarding stop: the line's live time on that stop's board, and for a bus, a bus of the line
 * within 350 m of it and coming closer. When neither has anything live to say, that expected time is used. An alarm of
 * Kav's (`kav.alarm`) is the backup should Kav be asleep then.
 */
internal class Notices(
    private val app: Context,
    private val kav: Kav,
    private val prefs: Prefs,
    private val rides: Rides,
    private val follow: Follow,
) {
    companion object {
        const val CHANNEL = "best_seat_boarding"
        const val NOTIFICATION_ID = 0x5EA7
        const val SWITCH_ID = 0x5EA8
        const val SHOWN_MS = 5 * 60_000L
        const val SWITCH_ALARM = "switch"
        /** While a ride is waited for, Kav is woken this often, so a Kav Android closed still gets to notify. */
        const val WAKE_ALARM = "wake"
        const val WAKE_EVERY_MS = 3 * 60_000L
        const val WAKE_SOONEST_MS = 30_000L
        const val WAKE_LEFT_SEC = 50L
        /** The switch notice comes this long before the ride reaches the stop to move at. */
        const val SWITCH_BEFORE_SEC = 60L
        /** Live looks at the stop to move at start this long before the ride should reach it... */
        const val SWITCH_LOOK_SEC = 3 * 60L
        /** ...and end this long after: later than that, it has passed the stop, and a late notice would mislead. */
        const val SWITCH_LATE_SEC = 4 * 60L
        /** A row of the line on that stop's board further than this from when the ride should get there is another bus. */
        const val SAME_BUS_SEC = 5 * 60L
        /** However late the stop's live time has it, no switch notice this long after the ride should have got there. */
        const val SWITCH_GIVE_UP_SEC = 15 * 60L
        const val DUE_SEC = 75L
        const val NEAR_M = 350
        const val CLOSER_M = 15
        const val BUS_LOOK_SEC = 6 * 60L
        const val FAR_SEC = 10 * 60L
        const val OFTEN_MS = 15_000L
        const val SELDOM_MS = 60_000L
        /** A ride that doesn't come within this long after it was due: stop asking. */
        const val GIVE_UP_SEC = 30 * 60L
        /** And however late its live times say it is, this long after it was due. */
        const val GIVE_UP_AT_MOST_SEC = 2 * 60 * 60L
        /** A look this late means the phone slept through it: the next thing that wakes it makes up for it. */
        const val OVERDUE_MS = 5_000L
        /** How long an alarm waits for its look to finish: Kav keeps the phone awake for 8 seconds at most meanwhile. */
        const val ALARM_WAIT_MS = 7_000L
        /** A live time gone while the bus was no further than this from the stop: it left the stop. Further: no live data. */
        const val LEFT_SEC = 60L
        val BUSES = setOf(3, 11, 711)
        /** Trip events that only tell of new times or another card looked at, not of the trip itself. */
        val ONLY_TIMES = setOf("eta", "alight", "shown")
    }

    /**
     * The ride being waited for. route: its line in Kav's live data, for matching its buses; null when unknown. leg: as
     * Kav last told it. expected: when it was due, or the latest live time seen for it.
     */
    private class Watch(val key: String, var leg: JSONObject, val mode: Int, val line: String, val stop: String?,
                        val lat: Double, val lon: Double, val route: Int?, val due: Long) {
        val lastMetres = HashMap<String, Long>()
        var expected = due
        var state = State.PAUSED
        /** When the next look is due, in milliseconds. */
        var nextLook = 0L
    }

    /** PAUSED: not on the Wait step now. SENT: its notification was sent. GAVE_UP: it never came. NO_LINE: Best Seat has
     *  nothing to say for it. Only WATCHING asks Kav anything. */
    private enum class State { PAUSED, WATCHING, SENT, GAVE_UP, NO_LINE }

    private val handler = Handler(HandlerThread("best-seat-notices").apply { start() }.looper)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    /** Only touched on the handler's thread. */
    private var watch: Watch? = null
    /** The last trip event, so turning the setting on during a wait starts watching at once, not at Kav's next event. */
    private var last: JSONObject? = null
    private val notified = LinkedHashSet<String>()
    private val poll = Runnable { guarded("wait") { poll() } }
    /** The trip ended: an update of its arrival that Kav worked out just before may still come after that. */
    private var ended = false
    /** Whether an alarm may be set; true at first, as one of an earlier run of Kav may be. */
    private val alarmSet = hashMapOf(WAKE_ALARM to true, SWITCH_ALARM to true)

    /**
     * The switch notice waiting for its time: its ride's key, when the ride should reach the stop to move at (by an even
     * pace), its words, and that stop and the ride's line, for the live looks.
     */
    private class Switch(val key: String, var reach: Long, var words: String, val stop: String?, val lat: Double,
                         val lon: Double, val line: String, val route: Int?, val mode: Int, val name: String) {
        val lastMetres = HashMap<String, Long>()
        /** The stop's board had a live time for the ride: its going (twice running) means the bus left the stop. */
        var sawLive = false
        /** That live time, the last one seen. */
        var lastLive = 0L
        var gone = 0
        /** The ride's timetable time at that stop, from its board, once it was read (null: not found there). */
        var timetable: Long? = null
        var boardRead = false
    }
    private var switch: Switch? = null
    private val switchNow = Runnable { guarded("switch") { switchNow() } }

    /** The answer for the ride the rider is on, as it was on boarding, so the switch notice says what the card did. */
    private class Boarded(val key: String, val round: Int, val worked: Rides.Worked)
    private var boarded: Boarded? = null

    fun install() {
        kav.onTrip(Kav.TripListener { event ->
            // Never let a mistake of ours count against the extension: Kav's own trip goes on as always.
            val e = try { JSONObject(event) } catch (x: Exception) { return@TripListener }
            follow.sawTrip()
            handler.post { guarded("trip") { onTrip(e) } }
        })
        // Woken by an alarm: look at once. The phone's own sleep stops this thread's timers, so a look that was due
        // waits until then. Kav keeps the phone awake only until this returns, so it waits for the look to finish.
        // With Kav closed meanwhile, it has started the extension again first, and tells a trip under way at once: the wait
        // or the switch is picked up again from that.
        kav.onAlarm(Kav.Alarm { id ->
            val done = CountDownLatch(1)
            handler.post {
                try {
                    alarmSet[id] = false
                    if (id == WAKE_ALARM) guarded("wait") { poll() } else if (id == SWITCH_ALARM) guarded("switch") { switchNow() }
                } finally { done.countDown() }
            }
            done.await(ALARM_WAIT_MS, TimeUnit.MILLISECONDS)
        })
        prefs.onChange { handler.post { guarded("settings") { settingsChanged() } } }
    }

    /** Runs a step of this, so a mistake in it stops the notifications of this trip rather than close Kav. */
    private fun guarded(what: String, step: () -> Unit) {
        try { step() } catch (x: Exception) {
            kav.log("Notifications ($what): ${x.javaClass.simpleName}: ${x.message}")
            try { watch?.state = State.GAVE_UP; pause(); dropSwitch() } catch (y: Exception) { }
        }
    }

    private fun settingsChanged() {
        boarded = null
        if (!prefs.notify) { clear(); return }
        // A ride that had no line may have one now, shade or sun.
        if (watch?.state == State.NO_LINE) watch?.state = State.PAUSED
        last?.let { onTrip(it) }
    }

    /** Nothing more to tell: no looks, no alarms, and what was shown goes. */
    private fun clear() {
        pause(); dropSwitch()
        watch = null; boarded = null
        notified.clear()
        notifications.cancel(NOTIFICATION_ID)
        notifications.cancel(SWITCH_ID)
    }

    /** Whether Kav no longer tells this copy of the extension about trips: then nothing would ever stop it but this. */
    private fun cutOff(): Boolean {
        if (follow.replaced) {
            // Quietly: the alarms and notifications may be those of the copy that took its place.
            handler.removeCallbacks(poll); handler.removeCallbacks(switchNow)
            watch = null; switch = null; last = null
            return true
        }
        if (!follow.refused) return false
        kav.log("Notifications: stopped (Follow your trips is off)")
        last = null
        clear()
        return true
    }

    private fun onTrip(e: JSONObject) {
        val event = e.optString("event")
        if (event == "end") { last = null; ended = true; clear(); return }
        if (ended && event in ONLY_TIMES) return
        ended = false
        last = e
        val step = e.optJSONObject("step") ?: return
        val leg = step.optJSONObject("leg")?.takeIf { it.optString("kind") == "ride" }
        val kind = step.optString("kind")
        // Off the ride (a walk or the end after getting off, or the next wait): its switch notice is no use any more.
        if (kind != "ride") { notifications.cancel(SWITCH_ID); boarded = null }
        if (!prefs.notify || leg == null) {
            if (watch?.state == State.WATCHING || switch != null) kav.log("Notifications: stopped (${if (!prefs.notify) "turned off" else "no ride on this step"})")
            pause(); dropSwitch(); return
        }
        if (kind == "ride") { pause(); onBoard(leg, step); return }
        dropSwitch()
        if (kind != "wait") { pause(); return }
        val from = leg.optJSONObject("from") ?: run { pause(); return }
        val key = rideKey(leg)
        val same = watch?.takeIf { it.key == key }
        if (same != null) { waitAgain(same, leg); return }
        // Another ride: the one just picked, or the next one of the trip. What was said about the one before is no use.
        pause()
        notifications.cancel(NOTIFICATION_ID)
        val route = leg.optString("line").substringAfterLast("/route/", "").toIntOrNull()
        val due = leg.optLong("dep", 0L)
        val w = Watch(key, leg, leg.optInt("mode", -1), leg.optString("lineNumber"), from.optString("stop").takeIf { !from.isNull("stop") },
            from.optDouble("lat", 0.0), from.optDouble("lon", 0.0), route, due)
        watch = w
        kav.log("Notifications: waiting for line ${w.line} at ${from.optString("name")}, due $due")
        look(w)
    }

    /** One ride, told apart from any other, also of another line between the same stops at the same minute. */
    private fun rideKey(leg: JSONObject) = listOf(leg.optString("trip"), leg.optString("line"), leg.optString("lineNumber"),
        leg.optJSONObject("from")?.optString("stop"), leg.optLong("dep")).joinToString("|")

    /** Kav told of the same ride again: its newest times are kept, and the looks go on where they should. */
    private fun waitAgain(w: Watch, leg: JSONObject) {
        w.leg = leg
        when (w.state) {
            State.SENT, State.GAVE_UP -> Unit
            State.PAUSED -> look(w)
            // Its road may be known only now.
            State.NO_LINE -> if (wordsFor(w) != null) look(w)
            State.WATCHING -> if (System.currentTimeMillis() > w.nextLook + OVERDUE_MS) look(w)
        }
    }

    private fun look(w: Watch) {
        w.state = State.WATCHING
        w.nextLook = System.currentTimeMillis()
        handler.removeCallbacks(poll)
        handler.post(poll)
    }

    /** No more looks at the stop waited at, until Kav tells of a wait again. */
    private fun pause() {
        watch?.let { if (it.state == State.WATCHING) it.state = State.PAUSED }
        handler.removeCallbacks(poll)
        alarmOff(WAKE_ALARM)
    }

    /** When a sleeping phone should be woken next, in milliseconds from now: every 3 minutes, and when there's about a
     *  minute left, so that minute isn't slept through. left: seconds until the bus is there, null when unknown. */
    private fun wakeIn(left: Long?): Long =
        if (left == null) WAKE_EVERY_MS else ((left - WAKE_LEFT_SEC) * 1000).coerceIn(WAKE_SOONEST_MS, WAKE_EVERY_MS)

    private fun alarmOn(id: String, atMillis: Long) { alarmSet[id] = true; kav.alarm(id, atMillis) }
    private fun alarmOff(id: String) { if (alarmSet[id] != false) { alarmSet[id] = false; kav.alarm(id, 0) } }

    // On board: the switch notice

    /** A ride under way: when it switches sides, the live looks at the stop to move at are set for 3 minutes before. */
    private fun onBoard(leg: JSONObject, step: JSONObject) {
        val key = "${rideKey(leg)}|switch"
        val now = System.currentTimeMillis() / 1000
        val times = rides.answer(leg) ?: run { dropSwitch(); return }
        // Kept from the first answer there is: the times move on the way, and the notice shouldn't change its mind with them.
        val kept = boarded?.takeIf { it.key == key && it.round == rides.round && it.worked.answer !is Answer.Nothing }
        val worked = (kept ?: Boarded(key, rides.round, times).also { boarded = it }).worked
        val split = worked.answer as? Answer.Split
        if (split == null || key in notified) { dropSwitch(); return }
        val words = Texts(kav.locale() == "he").switchNotice(split, worked.want, worked.mode)
        val s = switch?.takeIf { it.key == key && it.name == split.stop } ?: run {
            val at = stopAt(leg, split)
            Switch(key, 0L, words, at?.optString("stop")?.takeIf { !at.isNull("stop") && it.isNotBlank() },
                at?.optDouble("lat", 0.0) ?: 0.0, at?.optDouble("lon", 0.0) ?: 0.0, leg.optString("lineNumber"),
                leg.optString("line").substringAfterLast("/route/", "").toIntOrNull(), worked.mode, split.stop)
        }
        // The ride's timetable time at the stop to move at, read once from that stop's board (again later if it
        // couldn't be read): it knows the road's slow stretches, which an even pace doesn't.
        if (!s.boardRead && s.stop != null) {
            try { s.timetable = timetableAt(s, leg, split); s.boardRead = true } catch (e: Exception) { }
        }
        // Kav's estimate of when the ride gets to the stop the rider gets off at, by where the bus is (Kav 5.3 on).
        val alightAt = if (step.isNull("alightAt")) null else step.optLong("alightAt", 0L).takeIf { it > 0 }
        val end = alightAt?.takeIf { it > times.start } ?: times.end
        val evenPace = times.start + ((end - times.start) * split.at).toLong()
        val reach = s.timetable?.let { it + lateBy(leg, split.at, alightAt) } ?: evenPace
        // Past the stop already: nothing to say. One already being looked at decides that itself, by the stop's live time.
        if (now > reach + (if (switch === s) SWITCH_GIVE_UP_SEC else SWITCH_LATE_SEC)) { dropSwitch(); return }
        if (switch !== s) kav.log("Notifications: a switch at ${split.stop}, due there about $reach (${if (s.timetable != null) "timetable" else "even pace"})")
        s.reach = reach
        s.words = words
        switch = s
        handler.removeCallbacks(switchNow)
        handler.postDelayed(switchNow, maxOf(0L, s.reach - SWITCH_LOOK_SEC - now) * 1000)
        alarmOn(SWITCH_ALARM, (maxOf(now, s.reach - SWITCH_LOOK_SEC) + 30) * 1000)
    }

    /**
     * The ride's timetable time at the stop to move at, from that stop's board: the row of the ride's line between the
     * ride's planned start and end, nearest the even-pace time. null when there's none. Throws when the board can't be read.
     */
    private fun timetableAt(s: Switch, leg: JSONObject, split: Answer.Split): Long? {
        if (s.line.isBlank()) return null
        val dep = leg.optLong("dep", 0L)
        val arr = leg.optLong("arr", 0L)
        if (dep <= 0 || arr <= dep) return null
        val planned = dep + ((arr - dep) * split.at).toLong()
        val board = kav.departures(JSONObject().put("stop", s.stop).put("limit", 100).toString()) ?: error("no board")
        val list = JSONArray(board)
        return (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            .filter { it.optString("line") == s.line && it.optLong("at", 0L) in (dep + 1) until arr }
            .minByOrNull { abs(it.optLong("at") - planned) }?.optLong("at")
    }

    /**
     * How late the ride runs at a point along it (0 to 1): from how late it started and how late it will end, in between.
     * Its end by Kav's estimate from where the bus is (alightAt) where Kav gives one, else by the ride's live arrival.
     */
    private fun lateBy(leg: JSONObject, along: Double, alightAt: Long?): Long {
        fun late(live: String, plan: String): Long? {
            val l = if (leg.isNull(live)) 0L else leg.optLong(live, 0L)
            return if (l > 0) l - leg.optLong(plan, 0L) else null
        }
        val atStart = late("liveDep", "dep")
        val atEnd = alightAt?.let { it - leg.optLong("arr", 0L) } ?: late("liveArr", "arr")
        return when {
            atStart != null && atEnd != null -> atStart + ((atEnd - atStart) * along).toLong()
            else -> atStart ?: atEnd ?: 0L
        }
    }

    /** The stop to move at in the ride's list of stops: the one of that name nearest its place along the ride. */
    private fun stopAt(leg: JSONObject, split: Answer.Split): JSONObject? {
        val list = leg.optJSONArray("stopList") ?: return null
        val n = list.length()
        if (n < 2) return null
        return (0 until n).mapNotNull { i -> list.optJSONObject(i)?.let { i to it } }
            .filter { (_, o) -> !o.isNull("name") && o.optString("name") == split.stop }
            .minByOrNull { (i, _) -> abs(i.toDouble() / (n - 1) - split.at) }?.second
    }

    /**
     * Looks whether it's time for the switch notice, every 15 seconds from 3 minutes before the ride should reach the
     * stop: its line's live time there a minute or less away, or one of the line's buses within 350 m and coming closer.
     * With nothing live to go by, the expected time, only in the minute before the ride should get there. A live time
     * that was there and is gone twice running means the bus left the stop: nothing then. Never once the ride should have passed the
     * stop by 4 minutes, unless the stop's live time still has it coming (at most 15 minutes late).
     */
    private fun switchNow() {
        val s = switch ?: return
        if (cutOff()) return
        val now = System.currentTimeMillis() / 1000
        if (!prefs.notify || s.key in notified) { dropSwitch(); return }
        // Woken early (a new time from the live times): wait for it.
        if (now < s.reach - SWITCH_LOOK_SEC - 5) {
            handler.removeCallbacks(switchNow); handler.postDelayed(switchNow, (s.reach - SWITCH_LOOK_SEC - now) * 1000); return
        }
        var asked = true
        val live = try { liveAtSwitch(s, now) } catch (e: Exception) { asked = false; null }
        if (live != null) { s.sawLive = true; s.lastLive = now + live; s.gone = 0 } else if (asked && s.sawLive) s.gone++
        // Gone while the bus was still well before the stop: Kav lost its live time, so from here on it's the last one known.
        if (s.gone >= 2 && s.lastLive - now > LEFT_SEC) {
            s.reach = s.lastLive
            s.sawLive = false
            s.gone = 0
        }
        val coming = live != null && live > DUE_SEC
        if ((now > s.reach + SWITCH_LATE_SEC && !coming) || now > s.reach + SWITCH_GIVE_UP_SEC || s.gone >= 2) {
            kav.log("Notifications: the bus is past the switch stop, so no notice")
            // Not again for this ride, whatever Kav tells of it next.
            remember(s.key)
            dropSwitch(); return
        }
        val close = s.mode in BUSES && (try { busNear(s.route, s.line, s.lat, s.lon, s.lastMetres) } catch (e: Exception) { false })
        val why = when {
            live != null && live in -15L..DUE_SEC -> "live, $live s to the stop"
            close -> "a bus of the line is near the stop"
            live == null && !s.sawLive && now in (s.reach - SWITCH_BEFORE_SEC)..s.reach -> "no live time, by the ride's times"
            else -> null
        }
        if (why != null) {
            kav.log("Notifications: switch now ($why)")
            post(SWITCH_ID, s.words)
            remember(s.key)
            dropSwitch()
            return
        }
        kav.log("Notifications: switch stop in ${live ?: (s.reach - now)} s${if (live != null) " (live)" else ""}")
        handler.removeCallbacks(switchNow)
        handler.postDelayed(switchNow, OFTEN_MS)
        alarmOn(SWITCH_ALARM, System.currentTimeMillis() + wakeIn(live ?: (s.reach - now)))
    }

    /**
     * Seconds until the ride reaches the stop to move at, by the live time of its line on that stop's board: the row of
     * the line nearest when the ride should get there, within 5 minutes of it (further, it's another bus). null when the
     * board has no live time for it.
     */
    private fun liveAtSwitch(s: Switch, now: Long): Long? {
        val stop = s.stop ?: return null
        if (s.line.isBlank()) return null
        // No board (Kav's live source unreachable): an error, so it isn't taken for the bus having left.
        val board = kav.departures(JSONObject().put("stop", stop).put("limit", 40).toString()) ?: error("no board")
        val list = JSONArray(board)
        val row = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            .filter { !it.optBoolean("cancelled") && it.optString("line") == s.line && !it.isNull("live") && it.optLong("live", 0L) > 0 }
            .filter { abs(it.optLong("live") - s.reach) <= SAME_BUS_SEC }
            .minByOrNull { abs(it.optLong("live") - s.reach) } ?: return null
        return row.optLong("live") - now
    }

    private fun dropSwitch() {
        switch = null
        handler.removeCallbacks(switchNow)
        alarmOff(SWITCH_ALARM)
    }

    private fun remember(key: String) {
        notified += key
        while (notified.size > 20) notified.remove(notified.first())
    }

    /** What the notification would say for the ride waited for, by its newest times; null when Best Seat has no line for it. */
    private fun wordsFor(w: Watch): String? =
        rides.answer(w.leg)?.let { Texts(kav.locale() == "he").near(it.answer, it.want, w.mode, w.line) }

    private fun poll() {
        val w = watch ?: return
        if (w.state != State.WATCHING || cutOff()) return
        // Also when an alarm or a trip event brought this look forward: only one is ever waiting.
        handler.removeCallbacks(poll)
        if (!prefs.notify) { pause(); return }
        val words = wordsFor(w)
        if (words == null) {
            kav.log("Notifications: no line for this ride (night, little sun or no road), so none")
            pause(); w.state = State.NO_LINE; return
        }
        val now = System.currentTimeMillis() / 1000
        val left = try { secondsLeft(w, now) } catch (e: Exception) { null }
        // Due within the next minute or so; one that left more than a minute ago is gone, so nothing then.
        var due = left != null && left in -60L..DUE_SEC
        if (!due && w.mode in BUSES && (left == null || left <= BUS_LOOK_SEC)) due = try { busClose(w) } catch (e: Exception) { false }
        if (due) {
            post(NOTIFICATION_ID, words)
            pause(); w.state = State.SENT
            return
        }
        if (now > minOf(w.expected + GIVE_UP_SEC, w.due + GIVE_UP_AT_MOST_SEC)) {
            kav.log("Notifications: line ${w.line} never came, so it stops waiting for it")
            pause(); w.state = State.GAVE_UP; return
        }
        if (left == null || left > FAR_SEC || left % 60 < 15) kav.log("Notifications: line ${w.line} in ${left ?: "?"} s")
        val wait = if (left != null && left > FAR_SEC) SELDOM_MS else OFTEN_MS
        w.nextLook = System.currentTimeMillis() + wait
        handler.postDelayed(poll, wait)
        alarmOn(WAKE_ALARM, System.currentTimeMillis() + wakeIn(left))
    }

    /**
     * Seconds until the ride leaves the stop: the next bus of the ride's line on the stop's board by its live time, so an
     * earlier one that comes, or a later one after the planned one was missed, counts too (the same line takes the same
     * road). A train or light rail's board may name its line otherwise, so failing that, the only row of the ride's kind
     * at its timetable time; failing that, the plan.
     */
    private fun secondsLeft(w: Watch, now: Long): Long {
        // A board that can't be read now leaves the ride's own times to go by.
        val board = try { w.stop?.let { kav.departures(JSONObject().put("stop", it).put("limit", 40).toString()) } } catch (e: Exception) { null }
        if (board != null) {
            val list = JSONArray(board)
            val rows = (0 until list.length()).mapNotNull { list.optJSONObject(it) }.filter { !it.optBoolean("cancelled") }
            fun time(r: JSONObject) = (if (r.isNull("live")) 0L else r.optLong("live", 0L)).takeIf { it > 0 } ?: r.optLong("at", 0L)
            val row = rows.filter { w.line.isNotBlank() && it.optString("line") == w.line && time(it) >= now - 60 }.minByOrNull { time(it) }
                ?: rows.filter { it.optInt("mode", -1) == w.mode && abs(it.optLong("at", 0L) - w.due) <= 60 }.singleOrNull()
            if (row != null) {
                val live = if (row.isNull("live")) 0L else row.optLong("live", 0L)
                if (live > 0) w.expected = maxOf(w.expected, live)
                return (if (live > 0) live else row.optLong("at", 0L)) - now
            }
        }
        val live = if (w.leg.isNull("liveDep")) 0L else w.leg.optLong("liveDep", 0L)
        if (live > 0) w.expected = maxOf(w.expected, live)
        return (if (live > 0) live else w.due) - now
    }

    /** Whether a bus of the ride's own line (and direction) is near its boarding stop and coming closer since the last look. */
    private fun busClose(w: Watch): Boolean = busNear(w.route, w.line, w.lat, w.lon, w.lastMetres)

    /** Whether a bus of the line (route: its direction too) is within 350 m of a place and coming closer since the last look. */
    private fun busNear(route: Int?, line: String, lat: Double, lon: Double, lastMetres: HashMap<String, Long>): Boolean {
        if (route == null || line.isBlank() || (lat == 0.0 && lon == 0.0)) return false
        val answer = kav.vehicles(JSONObject().put("line", line).put("near", JSONArray().put(lat).put(lon)).put("km", 1).toString())
            ?: return false
        val buses = JSONArray(answer)
        var close = false
        for (i in 0 until buses.length()) {
            val b = buses.optJSONObject(i) ?: continue
            if (b.optInt("route", -1) != route || !b.has("metres")) continue
            val key = b.optString("key")
            val metres = b.optLong("metres")
            val before = lastMetres[key]
            if (before != null && metres <= NEAR_M && metres < before - CLOSER_M) close = true
            lastMetres[key] = metres
        }
        return close
    }

    private fun post(id: Int, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            kav.log("Notifications: Kav isn't allowed to show notifications")
            return
        }
        val t = Texts(kav.locale() == "he")
        // Creating it again only updates its name: the rider's own choices for the channel are kept.
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, t.channel, NotificationManager.IMPORTANCE_HIGH).apply {
            // Which side to sit on is no secret: shown on the lock screen, so riders needn't unlock to see it.
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        val builder = Notification.Builder(app, CHANNEL)
            .setSmallIcon(Icon.createWithBitmap(Look.sun(96, Color.WHITE)))
            .setContentTitle(t.name)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            // Only useful while choosing a seat: it goes quietly after 5 minutes.
            .setTimeoutAfter(SHOWN_MS)
        app.packageManager.getLaunchIntentForPackage(app.packageName)?.let { open ->
            builder.setContentIntent(PendingIntent.getActivity(app, 0x5E, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }
        notifications.notify(id, builder.build())
        kav.log("Notifications: sent ${if (id == SWITCH_ID) "a switch of sides" else "the bus is near"}")
    }
}
