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
import kotlin.math.abs

/**
 * The notification as the bus nears, when the rider turned it on. Kav tells the extension where the trip it follows is
 * (`kav.onTrip`, only while the rider allows "Follow your trips"); while the rider waits at a stop for a ride, the
 * extension asks Kav every 15 seconds (every minute while it's still far off) for the ride's live time at that stop
 * (`kav.departures`) and, for a bus, where the line's buses are (`kav.vehicles`). It notifies once, when the ride is a
 * minute or less away, or a bus of the line is within 350 m of the stop and coming closer (so a bus parked at its first
 * stop doesn't count). Never for a ride Best Seat has no line for, never twice for one ride, and it stops asking once
 * the rider boards, the trip ends or the setting is turned off.
 *
 * And on board, for a ride that switches sides, once, about a minute before the stop to move at: timed by the ride's
 * live times, worked out again at each of Kav's trip events. An alarm of Kav's (`kav.alarm`) is the backup should Kav
 * be asleep then.
 */
internal class Notices(
    private val app: Context,
    private val kav: Kav,
    private val prefs: Prefs,
    private val rides: Rides,
) {
    private companion object {
        const val CHANNEL = "best_seat_boarding"
        const val NOTIFICATION_ID = 0x5EA7
        const val SWITCH_ID = 0x5EA8
        const val SWITCH_ALARM = "switch"
        /** While a ride is waited for, Kav is woken this often, so a Kav Android closed still gets to notify. */
        const val WAKE_ALARM = "wake"
        const val WAKE_EVERY_MS = 3 * 60_000L
        /** The switch notice comes this long before the ride reaches the stop to move at. */
        const val SWITCH_BEFORE_SEC = 60L
        const val DUE_SEC = 75L
        const val NEAR_M = 350
        const val CLOSER_M = 15
        const val BUS_LOOK_SEC = 6 * 60L
        const val FAR_SEC = 10 * 60L
        const val OFTEN_MS = 15_000L
        const val SELDOM_MS = 60_000L
        /** A ride that doesn't come within this long after it was due: stop asking. */
        const val GIVE_UP_SEC = 30 * 60L
        val BUSES = setOf(3, 11, 711)
    }

    /** The ride being waited for. route: its line in Kav's live data, for matching its buses; null when unknown. */
    private class Watch(val key: String, val leg: JSONObject, val mode: Int, val line: String, val stop: String?,
                        val lat: Double, val lon: Double, val route: Int?, val due: Long) {
        val lastMetres = HashMap<String, Long>()
    }

    private val handler = Handler(HandlerThread("best-seat-notices").apply { start() }.looper)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    /** Only touched on the handler's thread. */
    private var watch: Watch? = null
    /** The last trip event, so turning the setting on during a wait starts watching at once, not at Kav's next event. */
    private var last: JSONObject? = null
    private val notified = LinkedHashSet<String>()
    private val poll = Runnable { poll() }

    /** The switch notice waiting for its time: its ride's key, when, and its words. */
    private class Switch(val key: String, val at: Long, val words: String)
    private var switch: Switch? = null
    private val switchNow = Runnable { switchNow() }

    fun install() {
        kav.onTrip(Kav.TripListener { event ->
            // Never let a mistake of ours count against the extension: Kav's own trip goes on as always.
            val e = try { JSONObject(event) } catch (x: Exception) { return@TripListener }
            handler.post { try { onTrip(e) } catch (x: Exception) { kav.log("Notifications: ${x.javaClass.simpleName}: ${x.message}") } }
        })
        // Woken by an alarm, Kav has started the extension again first, and Kav tells a trip under way at once: the wait
        // or the switch is picked up again from that.
        kav.onAlarm(Kav.Alarm { id -> if (id == SWITCH_ALARM) handler.post { switchNow() } })
        prefs.onChange { handler.post { if (!prefs.notify) { stop(); dropSwitch() } else last?.let { onTrip(it) } } }
    }

    private fun onTrip(e: JSONObject) {
        if (e.optString("event") == "end") { last = null; stop(); dropSwitch(); return }
        last = e
        val step = e.optJSONObject("step") ?: return
        val leg = step.optJSONObject("leg")?.takeIf { it.optString("kind") == "ride" }
        val kind = step.optString("kind")
        if (!prefs.notify || leg == null) {
            if (watch != null || switch != null) kav.log("Notifications: stopped (${if (!prefs.notify) "turned off" else "no ride on this step"})")
            stop(); dropSwitch(); return
        }
        if (kind == "ride") { stop(); onBoard(leg); return }
        dropSwitch()
        if (kind != "wait") { stop(); return }
        val from = leg.optJSONObject("from") ?: return
        val key = "${leg.optString("trip")}|${from.optString("stop")}|${leg.optLong("dep")}"
        if (key == watch?.key || key in notified) return
        val route = leg.optString("line").substringAfterLast("/route/", "").toIntOrNull()
        val due = leg.optLong("dep", 0L)
        watch = Watch(key, leg, leg.optInt("mode", -1), leg.optString("lineNumber"), from.optString("stop").takeIf { !from.isNull("stop") },
            from.optDouble("lat", 0.0), from.optDouble("lon", 0.0), route, due)
        kav.log("Notifications: waiting for line ${watch?.line} at ${from.optString("name")}, due ${due}")
        handler.removeCallbacks(poll)
        handler.post(poll)
    }

    private fun stop() {
        watch = null
        handler.removeCallbacks(poll)
        kav.alarm(WAKE_ALARM, 0)
    }

    // On board: the switch notice

    /** A ride under way: when it switches sides, the notice is set for a minute before the stop to move at. */
    private fun onBoard(leg: JSONObject) {
        val worked = rides.answer(leg)
        val split = worked?.answer as? Answer.Split ?: run { dropSwitch(); return }
        val key = "${leg.optString("trip")}|${leg.optJSONObject("from")?.optString("stop")}|${leg.optLong("dep")}|switch"
        if (key in notified) return
        val at = worked.start + ((worked.end - worked.start) * split.at).toLong() - SWITCH_BEFORE_SEC
        val now = System.currentTimeMillis() / 1000
        // Past the stop already: nothing to say.
        if (at < now - SWITCH_BEFORE_SEC) { dropSwitch(); return }
        switch = Switch(key, at, Texts(kav.locale() == "he").switchNotice(split, worked.want))
        handler.removeCallbacks(switchNow)
        handler.postDelayed(switchNow, maxOf(0L, at - now) * 1000)
        kav.alarm(SWITCH_ALARM, (at + 30) * 1000)
    }

    private fun switchNow() {
        val s = switch ?: return
        val now = System.currentTimeMillis() / 1000
        if (!prefs.notify || s.key in notified) { dropSwitch(); return }
        // Woken early (a new time from the live times): wait for it.
        if (now < s.at - 5) { handler.removeCallbacks(switchNow); handler.postDelayed(switchNow, (s.at - now) * 1000); return }
        post(SWITCH_ID, s.words)
        remember(s.key)
        dropSwitch()
    }

    private fun dropSwitch() {
        switch = null
        handler.removeCallbacks(switchNow)
        kav.alarm(SWITCH_ALARM, 0)
    }

    private fun remember(key: String) {
        notified += key
        while (notified.size > 20) notified.remove(notified.first())
    }

    private fun poll() {
        val w = watch ?: return
        val now = System.currentTimeMillis() / 1000
        if (!prefs.notify || now > w.due + GIVE_UP_SEC) { stop(); return }
        val worked = rides.answer(w.leg)
        val words = worked?.let { Texts(kav.locale() == "he").line(it.answer, it.want) }
        if (words == null) { kav.log("Notifications: no line for this ride (night, little sun or no road), so none"); stop(); return }

        val left = try { secondsLeft(w, now) } catch (e: Exception) { null }
        // Due within the next minute or so; one that left more than a minute ago is gone, so nothing then.
        var due = left != null && left in -60L..DUE_SEC
        if (!due && w.mode in BUSES && (left == null || left <= BUS_LOOK_SEC)) due = try { busClose(w) } catch (e: Exception) { false }
        if (due) {
            post(NOTIFICATION_ID, "${Texts(kav.locale() == "he").arriving(w.mode, w.line)} $words")
            remember(w.key)
            stop()
            return
        }
        if (left == null || left > FAR_SEC || left % 60 < 15) kav.log("Notifications: line ${w.line} in ${left ?: "?"} s")
        handler.postDelayed(poll, if (left != null && left > FAR_SEC) SELDOM_MS else OFTEN_MS)
        kav.alarm(WAKE_ALARM, System.currentTimeMillis() + WAKE_EVERY_MS)
    }

    /**
     * Seconds until the ride leaves the stop: by its live time on the stop's board, else by the plan. The board's row is
     * the one with the ride's line number and timetable time; a train or light rail's board may name its line otherwise,
     * so failing that, the only row of the ride's kind at its timetable time.
     */
    private fun secondsLeft(w: Watch, now: Long): Long {
        val board = w.stop?.let { kav.departures(JSONObject().put("stop", it).put("limit", 40).toString()) }
        if (board != null) {
            val list = JSONArray(board)
            val rows = (0 until list.length()).mapNotNull { list.optJSONObject(it) }.filter { !it.optBoolean("cancelled") }
            val row = rows.firstOrNull { it.optString("line") == w.line && abs(it.optLong("at", 0L) - w.due) <= 180 }
                ?: rows.filter { it.optInt("mode", -1) == w.mode && abs(it.optLong("at", 0L) - w.due) <= 60 }.singleOrNull()
            if (row != null) {
                val live = if (row.isNull("live")) 0L else row.optLong("live", 0L)
                return (if (live > 0) live else row.optLong("at", 0L)) - now
            }
        }
        val live = if (w.leg.isNull("liveDep")) 0L else w.leg.optLong("liveDep", 0L)
        return (if (live > 0) live else w.due) - now
    }

    /** Whether a bus of the ride's own line (and direction) is near the stop and coming closer since the last look. */
    private fun busClose(w: Watch): Boolean {
        val route = w.route ?: return false
        if (w.line.isBlank() || (w.lat == 0.0 && w.lon == 0.0)) return false
        val answer = kav.vehicles(JSONObject().put("line", w.line).put("near", JSONArray().put(w.lat).put(w.lon)).put("km", 1).toString())
            ?: return false
        val buses = JSONArray(answer)
        var close = false
        for (i in 0 until buses.length()) {
            val b = buses.optJSONObject(i) ?: continue
            if (b.optInt("route", -1) != route || !b.has("metres")) continue
            val key = b.optString("key")
            val metres = b.optLong("metres")
            val before = w.lastMetres[key]
            if (before != null && metres <= NEAR_M && metres < before - CLOSER_M) close = true
            w.lastMetres[key] = metres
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
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, t.channel, NotificationManager.IMPORTANCE_HIGH))
        val builder = Notification.Builder(app, CHANNEL)
            .setSmallIcon(Icon.createWithBitmap(Look.sun(96, Color.WHITE)))
            .setContentTitle(t.name)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setTimeoutAfter(15 * 60_000L)
        app.packageManager.getLaunchIntentForPackage(app.packageName)?.let { open ->
            builder.setContentIntent(PendingIntent.getActivity(app, 0x5E, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }
        notifications.notify(id, builder.build())
        kav.log("Notifications: sent ${if (id == SWITCH_ID) "a switch of sides" else "the bus is near"}")
    }
}
