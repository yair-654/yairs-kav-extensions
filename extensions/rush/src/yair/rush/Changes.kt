package yair.rush

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kav.kavapp.api.Kav
import org.json.JSONArray
import org.json.JSONObject

/**
 * "Sooner connections at transfers": during a trip, a little before the rider gets off a bus or train before a change,
 * Rush asks Kav's planner once for routes from the stop they get off at, as they get there (Kav's own estimate of it,
 * which on board follows the phone on the bus or train). If one gets there at least the rider's "Saves at least" sooner,
 * Rush offers it: a notification and a card in the step-by-step guide, asked as a question, with Switch trip (Kav's own
 * switch of the trip under way) and Not now. It never switches by itself.
 *
 * Walking first: when walking from that stop, at the rider's own pace in Kav and with their own time at the stop to
 * spare, makes the sooner connection, Rush offers it as a walk, in Kav's usual colours. Only when walking doesn't is it
 * a jog, then a run. While an offer stands, each new estimate of when the rider gets off is weighed again: the offer
 * changes with it, or is taken back once it no longer makes the bus.
 *
 * It goes with Kav, never against it: while Kav says the plan stopped working, Rush offers nothing and takes back what
 * it offered; under Kav's own warning it only says when a run, from when Kav says the rider gets there, still makes the
 * bus Kav thinks is lost.
 *
 * Kav tells Rush about the trip only while the rider allows "Follow your trips" on Rush's page.
 */
internal class Changes(
    private val app: Context,
    private val kav: Kav,
    private val settings: Settings,
    private val texts: Texts,
    private val runs: Runs,
    private val search: Search,
    private val follow: Follow,
    private val refresh: () -> Unit,
    private val refreshProblem: () -> Unit = {},
) {
    /** The way to a connection's first bus from the stop gotten off at, as the planner's route has it. */
    private class Way(val outside: Int, val inside: Int, val distance: Int, val metres: Int, val crossings: Int, val walkMetres: List<Int>)

    private class Offer(
        val change: String, val ref: String, val after: Int, val dep: Long, val arr: Long,
        val getOff: Long, val choice: RunMath.Choice, val board: Long, val way: Way, val bus: String, val line: String,
        val vehicle: Routes.Vehicle, val saves: Long,
    ) {
        val walks get() = RunMath.share(choice.seconds, way.walkMetres, RunMath.OFF_BUS_S)
        fun run() = Runs.Run(choice.kind, way.metres, choice.seconds, choice.spare, board, Runs.now())
    }

    private val thread = HandlerThread("rush-changes").apply { start() }
    private val handler = Handler(thread.looper)

    /** The last trip event Kav told, the changes already looked at, the offer standing, and Kav's warning on screen. */
    @Volatile private var last: JSONObject? = null
    private val looked = HashSet<String>()
    @Volatile private var offer: Offer? = null
    @Volatile private var problem: String? = null
    private var tries = 0

    private val check = Runnable { check() }

    fun install() {
        kav.onTrip(Kav.TripListener { event -> handler.post { onTrip(event) } })
        kav.onAlarm(Kav.Alarm { id -> if (id == ALARM) handler.post { plan() } })
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.action) {
                    SWITCH -> handler.post { switchNow() }
                    LATER -> handler.post { kav.log("Rush: offer: Not now"); withdraw() }
                }
            }
        }
        val filter = IntentFilter().apply { addAction(SWITCH); addAction(LATER) }
        // Switched off and on again while Kav runs, Rush starts again: the earlier start's receiver and thread go.
        synchronized(Changes) {
            earlier?.let { (r, t) -> runCatching { app.unregisterReceiver(r) }; t.quitSafely() }
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else app.registerReceiver(receiver, filter)
            earlier = receiver to thread
        }
        search.riding = { last?.optJSONObject("step")?.optString("kind") == "ride" }
    }

    // The trip as Kav tells it.

    private fun onTrip(text: String) {
        val e = runCatching { JSONObject(text) }.getOrNull() ?: return
        follow.told()
        val event = e.optString("event")
        val step = e.optJSONObject("step")
        kav.log("Rush: trip event \"$event\": step ${step?.optInt("index")} (${step?.optString("kind")}, leg ${step?.optInt("legIndex")})" +
            (step?.takeUnless { it.isNull("alightAt") }?.let { ", Kav says you get off at ${texts.clock(it.optLong("alightAt"))}" }.orEmpty()) +
            ", there at ${texts.clock(e.optLong("eta"))}")
        if (event == "end") {
            last = null; looked.clear(); problem = null; withdraw(); handler.removeCallbacks(problemTick); kav.alarm(ALARM, 0); return
        }
        val was = last
        val showing = navigating()
        last = e
        // The plan shown over navigation: until the trip says more (Kav tells nothing when it closes), as Soldiers does.
        if (event != "eta") planOpen = false
        if (navigating() != showing) refresh()
        val stepMoved = was == null || was.optJSONObject("step")?.optInt("index") != step?.optInt("index")
        if (event == "replan" || stepMoved) {
            problem = null
            offer?.let { o -> if (event == "replan" || rideNow(e) != o.after) { kav.log("Rush: offer taken back: the trip moved on"); withdraw() } }
        }
        offer?.let { weighAgain(e, it) }
        plan()
    }

    // Navigation open on the step the trip is on: step.shown is -1 while navigation isn't open, and another step's
    // index while the rider swiped to look at it.
    private fun navOpen(e: JSONObject?): Boolean {
        val step = e?.optJSONObject("step") ?: return false
        val shown = step.optInt("shown", -1)
        return shown >= 0 && shown == step.optInt("index", -2)
    }

    /** Whether Kav's navigation is open on the step the trip is on, its plan not over it, for the offer's card. */
    fun navigating(): Boolean = !planOpen && navOpen(last)

    @Volatile private var planOpen = false

    /** The rider opened the trip's plan over navigation (Kav's action nav.plan): the card hides under it. */
    fun planOpened() { handler.post { if (!planOpen) { planOpen = true; refresh() } } }

    /** The ride the rider is on or waiting for: its index in the trip's legs, or -1. */
    private fun rideNow(e: JSONObject): Int {
        val step = e.optJSONObject("step") ?: return -1
        return if (step.optString("kind") in listOf("ride", "wait")) step.optInt("legIndex", -1) else -1
    }

    /**
     * When the rider gets off the ride at [ride] of [legs]: Kav's own estimate while it's the ride they're on or wait for
     * (Kav 5.3), else its live time, else its timetabled one. With which it was, for the log.
     */
    private fun getOff(e: JSONObject?, legs: List<JSONObject>, ride: Int): Pair<Long, String> {
        val step = e?.optJSONObject("step")
        if (step != null && step.optInt("legIndex", -1) == ride && step.optString("kind") in listOf("ride", "wait") &&
            !step.isNull("alightAt") && step.optLong("alightAt") > 0) return step.optLong("alightAt") to "Kav's estimate"
        val leg = step?.optJSONObject("leg")?.takeIf { step.optInt("legIndex", -1) == ride } ?: legs.getOrNull(ride) ?: return Runs.now() to "now"
        return Routes.alights(leg) to if (leg.isNull("liveArr")) "timetable" else "live time"
    }

    /**
     * When the rider gets off the ride at [ride] of these legs, for a run's time to spare on a trip's page: Kav's own
     * estimate when these are the legs of the trip under way, else the ride's live or timetabled time.
     */
    fun getOffAt(legs: List<JSONObject>, ride: Int): Long {
        val e = last
        val same = e != null && Routes.legs(e.optJSONObject("trip")).let { t ->
            t.size == legs.size && t.firstOrNull()?.optLong("dep") == legs.firstOrNull()?.optLong("dep")
        }
        return getOff(if (same) e else null, legs, ride).first
    }

    /** When to look at the change after the ride the rider is on: [CHECK_S] before they get off. */
    private fun plan() {
        handler.removeCallbacks(check)
        val e = last ?: return
        if (!settings.betweenRides) return
        val legs = Routes.legs(e.optJSONObject("trip"))
        val ride = rideNow(e)
        if (ride < 0 || Routes.changeAfter(legs, ride) < 0 || changeKey(e, legs, ride) in looked) return
        val (off, how) = getOff(e, legs, ride)
        val at = off - CHECK_S
        val wait = (at - Runs.now()) * 1000
        if (wait <= 0) handler.post(check)
        else {
            handler.postDelayed(check, wait); kav.alarm(ALARM, at * 1000)
            kav.log("Rush: change after leg $ride: you get off at ${texts.clock(off)} ($how), looking at ${texts.clock(at)}")
        }
    }

    private fun changeKey(e: JSONObject, legs: List<JSONObject>, ride: Int): String =
        "${e.optJSONObject("trip")?.optLong("dep")}|${Routes.bus(legs[ride])}|${Routes.changeAfter(legs, ride)}"

    // Looking at a change.

    private fun check() {
        val e = last ?: return
        if (!settings.betweenRides) return
        if (problem != null) { kav.log("Rush: change not looked at: Kav's own warning is showing"); return }
        val trip = e.optJSONObject("trip") ?: return
        val legs = Routes.legs(trip)
        val ride = rideNow(e)
        val change = if (ride >= 0) Routes.changeAfter(legs, ride) else -1
        if (change < 0) return
        val key = changeKey(e, legs, ride)
        if (key in looked) return
        val bus = e.optJSONObject("step")?.optJSONObject("leg")?.takeIf { e.optJSONObject("step")?.optInt("legIndex", -1) == ride } ?: legs[ride]
        val (off, how) = getOff(e, legs, ride)
        // From the stop gotten off at, never from where the phone is on board.
        val from = Routes.place(bus.optJSONObject("to")) ?: return
        val to = legs.asReversed().firstNotNullOfOrNull { Routes.place(it.optJSONObject("to")) } ?: return
        val routes = search.planned(JSONArray().put(from[0]).put(from[1]), JSONArray().put(to[0]).put(to[1]), off,
            search.lastSettings, null)
        if (routes == null) {
            kav.log("Rush: change: Kav's planner didn't answer (try ${tries + 1} of $TRIES)")
            if (++tries < TRIES) handler.postDelayed(check, RETRY_MS) else { looked.add(key); tries = 0 }
            return
        }
        looked.add(key); tries = 0
        val eta = e.optLong("eta").takeIf { it > 0 } ?: trip.optLong("arr")
        kav.log("Rush: --- change: you get off at ${texts.clock(off)} ($how), there at ${texts.clock(eta)} as the trip is; " +
            "${routes.size} routes from Kav's planner")
        val o = best(routes, legs, change, off, eta)?.let { f ->
            Offer(key, f.ref, ride, trip.optLong("dep"), trip.optLong("arr"), off, f.choice, f.board, f.way, f.bus, f.line, f.vehicle, eta - f.arr)
        }
        kav.log("Rush: change: " + if (o == null) "nothing to suggest" else
            "offering ${o.choice.kind.name.lowercase()} to line ${o.line.ifEmpty { "?" }} at ${texts.clock(o.board)}, ${o.saves / 60} min sooner")
        if (o == null) return
        offer = o
        notifyOffer()
        refresh()
        goneWith(o)
    }

    /** The offer goes with the bus it's for. */
    private val gone = Runnable { if (offer != null) { kav.log("Rush: offer gone with its bus"); withdraw() } }

    private fun goneWith(o: Offer) {
        handler.removeCallbacks(gone)
        handler.postDelayed(gone, ((o.board - Runs.now()) * 1000).coerceAtLeast(0))
    }

    private class Found(val ref: String, val arr: Long, val bus: String, val line: String, val vehicle: Routes.Vehicle,
        val board: Long, val way: Way, val choice: RunMath.Choice)

    /** How to make a bus leaving at [board] by the way [w] from getting off at [off]: walking if that does, else a jog or a run. */
    private fun option(w: Way, off: Long, board: Long): RunMath.Choice? {
        val letters = search.lastSettings
        return RunMath.walk(w.outside, w.inside, off, board, RunMath.pace(letters[0]), RunMath.slack(letters[3]), RunMath.OFF_BUS_S)
            ?: RunMath.choose(w.distance, w.crossings, off, board, settings.speeds, settings.tightOk, RunMath.OFF_BUS_S)
    }

    /**
     * The soonest route from the change that walking, or else a jog or a run, makes, sooner by at least "Saves at least"
     * than the trip as it is. At the same time at the destination, the gentler. Each route's verdict goes in Rush's log.
     *
     * Never what Kav already offers there: at the trip's change ([change] of [trip]) Kav's step-by-step guide lets the
     * rider pick any bus of the planned ride's lines, and the other lines going from its stop to where it gets off, that
     * leaves once they can walk there. A route whose first ride is one of those, leaving then or later, isn't Rush's to
     * offer; an earlier one, that only a jog or a run makes, still is.
     */
    private fun best(routes: List<JSONObject>, trip: List<JSONObject>, change: Int, off: Long, eta: Long): Found? {
        val saves = maxOf(settings.savesSeconds, Search.MIN_SAVES_S)
        val planned = trip[change]
        val plannedBus = Routes.bus(planned)
        val kavReach = off + (Routes.approach(trip, change)?.seconds(trip) ?: 0L)
        fun kavOffers(ride: JSONObject): Boolean {
            val from = Routes.near(Routes.place(ride.optJSONObject("from")), Routes.place(planned.optJSONObject("from")))
            val sameLine = Routes.lineRef(ride).let { it.isNotEmpty() && it == Routes.lineRef(planned) } ||
                Routes.line(ride).let { it.isNotEmpty() && it == Routes.line(planned) }
            val sameWay = Routes.near(Routes.place(ride.optJSONObject("to")), Routes.place(planned.optJSONObject("to")))
            return from && (sameLine || sameWay) && Routes.boards(ride) >= kavReach
        }
        var best: Found? = null
        for (route in routes) {
            val ref = route.optString("ref")
            val arr = route.optLong("arr")
            val legs = Routes.legs(route)
            val first = Routes.firstRide(legs)
            val ride = legs.getOrNull(first)
            val name = ride?.let { "line ${Routes.line(it).ifEmpty { "?" }} at ${texts.clock(Routes.boards(it))}" } ?: "a route with no bus"
            fun say(verdict: String) = kav.log("Rush: · $name, there at ${texts.clock(arr)}: $verdict")
            if (ref.isEmpty() || ride == null) { say("not usable"); continue }
            if (Routes.bus(ride) == plannedBus) { say("the trip's own bus"); continue }
            if (kavOffers(ride)) { say("Kav already offers it at this change (leaves after ${texts.clock(kavReach)}, when you'd walk there)"); continue }
            if (eta - arr < saves) { say("${(eta - arr) / 60} min sooner, ${saves / 60} min needed"); continue }
            val approach = Routes.approach(legs, first) ?: run { say("starts right at the stop"); null } ?: continue
            val metres = approach.metres(legs)
            val way = Way(approach.outsideMetres(legs), approach.insideSeconds(legs), approach.effective(legs), metres,
                RunMath.crossings(approach.turns(legs), metres), approach.walkMetres(legs))
            val board = Routes.boards(ride)
            val choice = option(way, off, board)
            val station = if (way.inside > 0) " ($metres m, ${way.inside} s of it inside a station)" else " ($metres m)"
            if (choice == null) { say("can't be made from getting off at ${texts.clock(off)}$station, ${board - off} s until it leaves"); continue }
            say("${choice.kind.name.lowercase()} ${choice.seconds} s$station, ${choice.spare} s to spare")
            if (best != null && (best.arr < arr || (best.arr == arr && best.choice.effort <= choice.effort))) continue
            best = Found(ref, arr, Routes.bus(ride), Routes.line(ride), Routes.vehicle(ride), board, way, choice)
        }
        return best
    }

    /** Kav's estimate of when the rider gets off moved: the offer as it now stands, or taken back once it doesn't make it. */
    private fun weighAgain(e: JSONObject, o: Offer) {
        if (rideNow(e) != o.after) return
        val legs = Routes.legs(e.optJSONObject("trip"))
        val (off, how) = getOff(e, legs, o.after)
        if (off == o.getOff) return
        val c = option(o.way, off, o.board)
        if (c == null) {
            kav.log("Rush: offer taken back: you now get off at ${texts.clock(off)} ($how), line ${o.line} at ${texts.clock(o.board)} can't be made")
            withdraw()
            note(texts.gone(o.vehicle, o.line))
            return
        }
        val now = Offer(o.change, o.ref, o.after, o.dep, o.arr, off, c, o.board, o.way, o.bus, o.line, o.vehicle, o.saves)
        offer = now
        kav.log("Rush: offer weighed again: you get off at ${texts.clock(off)} ($how): ${c.kind.name.lowercase()} ${c.seconds} s, ${c.spare} s to spare")
        if (c.kind != o.choice.kind || off / 60 != o.getOff / 60 || minutes(c.seconds) != minutes(o.choice.seconds)) {
            notifyOffer()
            refresh()
        }
    }

    private fun minutes(seconds: Int) = (seconds + 59) / 60

    // The offer.

    /** The offer's card, over Kav's screen just above navigation's cards (OfferLayer), while an offer stands. */
    fun offerCard(c: Context): View? {
        val o = offer ?: return null
        val ui = kav.ui()
        fun px(name: String) = (ui.dp(name) * c.resources.displayMetrics.density).toInt()
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        box.addView(TextView(c).apply {
            text = texts.offerTitle(o.choice.kind, o.line, o.vehicle, o.board)
            setTextColor(ui.color("text")); textSize = ui.textSize("headline")
        })
        box.addView(TextView(c).apply {
            text = texts.offerBody(o.choice.kind, o.getOff, o.way.metres, o.choice.seconds, o.saves)
            setTextColor(ui.color(when (o.choice.kind) {
                RunMath.Kind.WALK -> "textSecondary"
                RunMath.Kind.JOG -> "problem"
                RunMath.Kind.RUN -> "critical"
            }))
            textSize = ui.textSize("subhead")
            setPaddingRelative(0, px("gap1"), 0, px("gap3"))
        })
        val buttons = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        val weight = { LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }
        buttons.addView(ui.button(c, texts.notNow, false) { handler.post { kav.log("Rush: offer: Not now"); withdraw() } }, weight())
        buttons.addView(ui.button(c, texts.switch, true) { handler.post { switchNow() } },
            weight().apply { marginStart = px("gap2") })
        box.addView(buttons)
        // Touches on the card are its own, never Kav's map under it.
        return ui.card(c, box).apply { isClickable = true }
    }

    private fun switchNow() {
        val o = offer ?: return
        val change = JSONObject().put("ref", o.ref).put("after", o.after).put("dep", o.dep).put("arr", o.arr)
            .put("start", o.getOff).put("walks", JSONArray(o.walks))
        val ok = try { kav.switchTrip(change.toString()) } catch (e: Exception) {
            kav.log("Rush: couldn't switch: ${e.javaClass.simpleName}"); false
        }
        kav.log("Rush: offer: Switch trip: ${if (ok) "switched" else "Kav didn't switch"}")
        if (ok) {
            if (o.choice.kind != RunMath.Kind.WALK) runs.put(runs.key(o.bus, o.walks.sum()), o.run())
            withdraw()
            note(if (o.choice.kind == RunMath.Kind.WALK) texts.switchedWalk else texts.switched)
        } else if (Runs.now() > o.board - RunMath.MIN_SPARE_S) {
            withdraw()
            note(texts.gone(o.vehicle, o.line))
        } else note(texts.notSwitched)
    }

    /** Takes the offer back: the notification and the card go. The change isn't looked at again. */
    private fun withdraw() {
        handler.removeCallbacks(gone)
        if (offer == null) return
        offer = null
        manager()?.cancel(OFFER_ID)
        refresh()
    }

    // Kav's own warning.

    /**
     * Kav shows its warning that the plan stopped working: Rush steps back for this step of the trip. Kav makes the
     * part under its warning once for each warning, so while it shows Rush asks Kav to make it again every
     * [PROBLEM_REFRESH_MS], to say what a run makes with Kav's newest times (or nothing, once it doesn't).
     */
    fun problemShown(key: String) {
        if (key.isEmpty() || key == problem) return
        problem = key
        kav.log("Rush: Kav's warning \"$key\" is showing: Rush offers nothing while it does")
        handler.post { withdraw() }
        handler.removeCallbacks(problemTick)
        handler.postDelayed(problemTick, PROBLEM_REFRESH_MS)
    }

    private val problemTick: Runnable = object : Runnable {
        override fun run() {
            if (problem == null) return
            refreshProblem()
            handler.postDelayed(this, PROBLEM_REFRESH_MS)
        }
    }

    /**
     * For Kav's "This connection won't work" (its key "late-<the next ride's leg>-<its trip>"): whether a run from when
     * Kav says the rider gets off (its "arrive") still makes the bus Kav says they'll miss ("missed", leaving at
     * "leaves"), and what Rush says about it. Null when it doesn't, or when Kav didn't give those times.
     */
    fun stillMake(a: JSONObject): Pair<String, RunMath.Kind>? {
        val key = a.optString("key")
        val arrive = if (a.isNull("arrive")) 0L else a.optLong("arrive")
        val leaves = if (a.isNull("leaves")) 0L else a.optLong("leaves")
        if (arrive <= 0 || leaves <= 0) { kav.log("Rush: under Kav's warning: Kav gave no times, nothing said"); return null }
        val legs = Routes.legs(a.optJSONObject("trip"))
        val next = key.split('-').getOrNull(1)?.toIntOrNull() ?: return null
        val approach = Routes.approach(legs, next) ?: return null
        val missed = a.optJSONObject("missed") ?: legs[next]
        val metres = approach.metres(legs)
        val distance = approach.effective(legs)
        val choice = RunMath.choose(distance, RunMath.crossings(approach.turns(legs), metres), arrive, leaves, settings.speeds,
            settings.tightOk, RunMath.OFF_BUS_S)
        kav.log("Rush: under Kav's warning: you get off at ${texts.clock(arrive)}, line ${Routes.line(missed).ifEmpty { "?" }} " +
            "leaves at ${texts.clock(leaves)}, $metres m" + (approach.insideSeconds(legs).takeIf { it > 0 }?.let { " ($it s inside a station)" }.orEmpty()) +
            ": " + (choice?.let { "${it.kind.name.lowercase()} ${it.seconds} s, ${it.spare} s to spare" } ?: "no run makes it, nothing said"))
        choice ?: return null
        return texts.stillMake(Routes.line(missed), Routes.vehicle(missed), leaves, choice.kind, metres, choice.spare) to choice.kind
    }

    // Notifications.

    private fun manager(): NotificationManager? = app.getSystemService(NotificationManager::class.java)

    private fun notifyOffer() {
        val o = offer ?: return
        val m = manager() ?: return
        if (!m.areNotificationsEnabled()) return
        channel(m)
        val left = (o.board - Runs.now()) * 1000
        if (left <= 0) return
        val n = builder(texts.offerTitle(o.choice.kind, o.line, o.vehicle, o.board), texts.offerBody(o.choice.kind, o.getOff, o.way.metres, o.choice.seconds, o.saves))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setTimeoutAfter(left)
            .addAction(Notification.Action.Builder(Look.small(), texts.switch, broadcast(SWITCH, 1)).build())
            .addAction(Notification.Action.Builder(Look.small(), texts.notNow, broadcast(LATER, 2)).build())
            .build()
        m.notify(OFFER_ID, n)
    }

    /** A short word after Switch trip, or when an offer is taken back, gone by itself. */
    private fun note(text: String) {
        val m = manager() ?: return
        if (!m.areNotificationsEnabled()) return
        channel(m)
        m.notify(NOTE_ID, builder(text, null).setTimeoutAfter(NOTE_MS).build())
    }

    private fun builder(title: String, text: String?): Notification.Builder =
        Notification.Builder(app, CHANNEL)
            .setSmallIcon(Look.small())
            .setLargeIcon(Look.large())
            .setContentTitle(title)
            .apply { if (text != null) setContentText(text) }
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .apply { openKav()?.let(::setContentIntent) }

    /** Made, or renamed in Kav's language now: Android keeps everything else the rider set for it. */
    private fun channel(m: NotificationManager) {
        m.createNotificationChannel(NotificationChannel(CHANNEL, texts.channel, NotificationManager.IMPORTANCE_HIGH))
    }

    private fun broadcast(action: String, code: Int): PendingIntent = PendingIntent.getBroadcast(app, code,
        Intent(action).setPackage(app.packageName), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun openKav(): PendingIntent? = app.packageManager.getLaunchIntentForPackage(app.packageName)?.let {
        PendingIntent.getActivity(app, 3, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    companion object {
        private var earlier: Pair<BroadcastReceiver, HandlerThread>? = null

        /** How long before the rider gets off before a change Rush looks at it. */
        const val CHECK_S = 4 * 60L
        const val TRIES = 3
        const val RETRY_MS = 30_000L
        const val NOTE_MS = 15_000L
        const val PROBLEM_REFRESH_MS = 20_000L
        const val ALARM = "change"
        const val CHANNEL = "rush.changes"
        const val OFFER_ID = 7801
        const val NOTE_ID = 7802
        const val SWITCH = "yair.rush.SWITCH"
        const val LATER = "yair.rush.LATER"
    }
}
