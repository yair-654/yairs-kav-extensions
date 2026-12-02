package yair.games

import org.json.JSONObject

/**
 * Follows the rider's trip (kav.onTrip) to know when navigation is open, and to pause the game:
 * when the trip moves to a new step, a few minutes before the bus comes, a few minutes before the stop where the
 * rider gets off, and when the trip ends. Never pauses when the setting is Off.
 */
class TripWatch(private val app: App) {
    private var last: JSONObject? = null
    private var lastStep = -1
    private val fired = HashSet<String>()
    private val timers = ArrayList<Runnable>()
    /** When Kav last told about the trip (milliseconds). */
    var lastEventAt = 0L
        private set
    /** Which trip is under way: when it leaves and where to, or null. */
    var currentKey: String? = null
        private set

    /** Called on a thread of Kav's. */
    fun onEvent(text: String) {
        app.main.post {
            try {
                handle(JSONObject(text))
            } catch (e: Exception) {
                app.kav.log("Couldn't read a trip event: $e")
            }
        }
    }

    private fun handle(e: JSONObject) {
        lastEventAt = System.currentTimeMillis()
        val event = e.optString("event")
        // An arrival-time or card update that comes in just after the trip ended belongs to that trip: ignore it, so it
        // doesn't bring the bubble back. A new trip always starts with "start" (or "step"/"replan" mid-trip).
        if (currentKey == null && (event == "eta" || event == "shown")) return
        val step = e.optJSONObject("step")
        if (step != null) app.inNav = step.optInt("shown", -1) >= 0
        if (e.optString("event") in setOf("start", "step", "replan", "eta", "shown")) app.inTrip = true
        when (e.optString("event")) {
            "start" -> {
                // Kav tells a trip under way as "start" again when asked; only another trip brings a hidden bubble back.
                val key = keyOf(e)
                if (key != app.hiddenTrip) app.hiddenUntilNextTrip = false
                currentKey = key
                last = e
                lastStep = step?.optInt("index", -1) ?: -1
                reschedule()
            }
            "step" -> {
                if (currentKey == null) currentKey = keyOf(e)
                last = e
                val index = step?.optInt("index", -1) ?: -1
                if (index != lastStep && step != null) {
                    lastStep = index
                    app.overlay.autoPause(stepMessage(e, step))
                }
                reschedule()
            }
            "replan" -> {
                last = e
                currentKey = keyOf(e)
                if (app.hiddenUntilNextTrip) app.hiddenTrip = currentKey
                lastStep = step?.optInt("index", -1) ?: -1
                app.overlay.autoPause(app.t("Your route changed", "המסלול שלך השתנה"))
                reschedule()
            }
            "eta" -> {
                // Fresh live times: move the timers.
                last = e
                reschedule()
            }
            "shown" -> last = e
            "end" -> {
                ended()
                val message = if (e.optString("reason") == "arrived") app.t("You've arrived", "הגעתם")
                else app.t("Trip ended", "הנסיעה הסתיימה")
                app.overlay.autoPause(message)
            }
            else -> return // An event a later Kav may add.
        }
        app.overlay.refresh()
    }

    /** No trip any more: forget it and stop its timers. */
    fun ended() {
        last = null
        lastStep = -1
        currentKey = null
        app.inNav = false
        app.inTrip = false
        cancelTimers()
        fired.clear()
    }

    private fun keyOf(e: JSONObject): String =
        "${e.optJSONObject("trip")?.optLong("dep", 0L) ?: 0L}:${e.optString("to", "")}"

    /** Sets the timers for the step the trip is on: before the bus comes, or before getting off. */
    fun reschedule() {
        cancelTimers()
        if (app.pauseMinutes <= 0) return
        val e = last ?: return
        val step = e.optJSONObject("step") ?: return
        val leg = step.optJSONObject("leg") ?: return
        val legIndex = step.optInt("legIndex", -1)
        val tripKey = e.optJSONObject("trip")?.optLong("dep", 0L) ?: 0L
        val before = app.pauseMinutes * 60_000L
        val line = str(leg, "lineNumber")
        when (step.optString("kind")) {
            "wait" -> {
                val dep = time(leg, "liveDep", "dep")
                if (dep > 0) at(dep * 1000 - before, "bus:$tripKey:$legIndex") {
                    if (line.isEmpty()) app.t("Your ride is coming", "הנסיעה שלך מגיעה")
                    else app.t("Line $line is coming", "קו $line מגיע")
                }
            }
            "ride" -> {
                val arr = time(leg, "liveArr", "arr")
                val place = placeOf(e, step).ifEmpty { str(leg.optJSONObject("to"), "name") }
                if (arr > 0) at(arr * 1000 - before, "off:$tripKey:$legIndex") {
                    if (place.isEmpty()) app.t("Get off soon", "יורדים בקרוב")
                    else app.t("Get off soon: $place", "יורדים בקרוב: $place")
                }
            }
        }
    }

    private fun at(whenMillis: Long, key: String, message: () -> String) {
        if (key in fired) return
        val delay = whenMillis - System.currentTimeMillis()
        // Already inside the window: the pause for the step itself has told the rider.
        if (delay <= 0) return
        val r = object : Runnable {
            override fun run() {
                timers.remove(this)
                fired.add(key)
                app.overlay.autoPause(message())
            }
        }
        timers.add(r)
        app.main.postDelayed(r, delay)
    }

    private fun cancelTimers() {
        for (r in timers) app.main.removeCallbacks(r)
        timers.clear()
    }

    private fun stepMessage(e: JSONObject, step: JSONObject): String {
        val leg = step.optJSONObject("leg")
        val line = str(leg, "lineNumber")
        val place = placeOf(e, step)
        return when (step.optString("kind")) {
            "walk" -> if (place.isEmpty()) app.t("Time to walk", "הזמן ללכת")
            else app.t("Time to walk to $place", "הזמן ללכת אל $place")
            "wait" -> when {
                line.isEmpty() -> app.t("Wait for your ride", "מחכים לנסיעה הבאה")
                place.isEmpty() -> app.t("Wait for line $line", "מחכים לקו $line")
                else -> app.t("Wait for line $line at $place", "מחכים לקו $line בתחנה $place")
            }
            "ride" -> when {
                line.isEmpty() && place.isEmpty() -> app.t("You're on your way", "אתם בדרך")
                place.isEmpty() -> app.t("On line $line", "בקו $line")
                line.isEmpty() -> app.t("Get off at $place", "יורדים בתחנה $place")
                else -> app.t("On line $line. Get off at $place", "בקו $line. יורדים בתחנה $place")
            }
            "arrive" -> app.t("You've arrived", "הגעתם")
            else -> app.t("Next step of your trip", "השלב הבא בנסיעה")
        }
    }

    private fun placeOf(e: JSONObject, step: JSONObject): String {
        val steps = e.optJSONArray("steps") ?: return ""
        return str(steps.optJSONObject(step.optInt("index", -1)), "place")
    }

    /** A text field, "" when it's missing or null (optString would give "null"). */
    private fun str(o: JSONObject?, key: String): String =
        if (o == null || !o.has(key) || o.isNull(key)) "" else o.optString(key, "")

    /** The live time when Kav has one, else the planned one, in seconds since 1970. */
    private fun time(leg: JSONObject, live: String, planned: String): Long =
        if (leg.has(live) && !leg.isNull(live)) leg.optLong(live, 0L) else leg.optLong(planned, 0L)
}
