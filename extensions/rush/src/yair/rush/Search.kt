package yair.rush

import kav.kavapp.api.Kav
import org.json.JSONArray
import org.json.JSONObject

/**
 * Runs in Kav's results. Kav's planner never plans a run, but catching a bus by running is the same as having left a few
 * minutes earlier. So once Kav's own routes are on screen (Kav asks "results.add"), Rush asks Kav's planner for routes
 * leaving a little earlier (as much as a jog or a run can gain), at the fast pace, and works out for each one whether a jog
 * or a run from the search's start still makes its first bus, by the bus's live time when Kav has one.
 *
 * Rush only says what it found (the chip); its routes go first in the results only after the rider taps the chip, for
 * that one search. Kav's New route from here on a trip that came from a run looks for runs too, from where Kav plans it:
 * on a bus or train, the stop the rider gets off at, as they get there; never from where the phone is on board.
 */
internal class Search(
    private val kav: Kav, private val settings: Settings, private val texts: Texts, private val runs: Runs, private val refresh: () -> Unit,
) {
    /** What the chip says: for which search, how much the best run saves, and whether its routes are in the results. */
    class Status(val search: String, val saves: Long, val on: Boolean, val at: Long)

    /** A run found: the route's ref with Kav, when the rider leaves, each walk's seconds, and the run. */
    private class Found(val ref: String, val start: Long, val walks: List<Long>, val arr: Long, val key: String, val run: Runs.Run) {
        val effort get() = RunMath.effort(run.kind, run.tight)
    }

    @Volatile var status: Status? = null; private set

    /** The search the rider tapped the chip for: its routes go first the next time Kav asks, then it's off again. */
    @Volatile private var wanted: Pair<String, Long>? = null

    /** The search the results screen shows now, by its places as Kav's results.endpoints part tells them. */
    @Volatile private var shown: String? = null

    /** Kav's planner's answer for a search, kept a minute so tapping the chip doesn't ask again. */
    @Volatile private var cached: Pair<String, Pair<Long, List<JSONObject>>>? = null

    /**
     * The rider's planner settings in Kav (pace, walking, changes, time at the stop), as its last search had them:
     * Kav's usual until a search tells them.
     */
    @Volatile var lastSettings = "nnnn"; private set

    /** Whether the rider is on a bus or train now, as Kav's trip events last said (Changes tells it). */
    @Volatile var riding: () -> Boolean = { false }

    /** When Kav's best route you can make gets there, in the last search looked at. */
    @Volatile private var lastBest = Long.MAX_VALUE

    fun install() {
        kav.provide("results.add", Kav.Hook { input -> answer(JSONObject(input)) })
    }

    /** Kav's results show another search (its places or stops on the way changed): the chip is for the old one. */
    fun endpoints(about: String) {
        if (about == shown) return
        val was = shown
        shown = about
        if (was != null && status != null) kav.log("Rush: chip cleared: the search's places changed")
        status = null
        refresh()
    }

    /** The chip tapped: this search's runs first, or not. True when Kav should search again. */
    fun toggle(): Boolean {
        val s = status ?: return false
        if (s.on) { wanted = null; status = Status(s.search, s.saves, false, s.at) }
        else { wanted = s.search to Runs.now(); status = Status(s.search, s.saves, true, s.at) }
        refresh()
        return true
    }

    /** Whether the chip has something to say for the results on screen. */
    fun current(): Status? = status?.takeIf { Runs.now() - it.at < STATUS_S }

    private fun answer(input: JSONObject): String {
        val q = input.getJSONObject("query")
        val reason = q.optString("reason")
        lastSettings = q.optString("settings").takeIf { it.length == 4 } ?: lastSettings
        return when (reason) {
            "search" -> search(q, input.optJSONArray("routes") ?: JSONArray())
            "replan" -> replan(q, input.optJSONArray("routes") ?: JSONArray(), input.optJSONObject("trip"))
            else -> "[]"
        }
    }

    private fun search(q: JSONObject, kavRoutes: JSONArray): String {
        val key = keyOf(q)
        val on = wanted?.let { (k, at) -> k == key && Runs.now() - at < WANTED_S } == true
        wanted = null
        if (q.optLong("at") != 0L || q.optString("way") != "d" || !settings.inResults) {
            status = null; refresh(); return "[]"
        }
        val found = try { find(q, kavRoutes, key, Runs.now(), cache = true, startS = RunMath.START_S) } catch (e: Exception) {
            kav.log("Rush: couldn't look for runs: ${e.javaClass.simpleName}")
            emptyList()
        }
        val best = found.firstOrNull()
        val kavBest = lastBest
        status = best?.let { Status(key, kavBest - it.arr, on, Runs.now()) }
        if (best != null) kav.log("Rush: chip asked for (${(kavBest - best.arr) / 60} min${if (on) ", on" else ""})")
        refresh()
        if (!on || best == null) return "[]"
        for (f in found) runs.put(f.key, f.run)
        return JSONArray(found.map { f -> JSONObject().put("ref", f.ref).put("start", f.start).put("walks", JSONArray(f.walks)) }).toString()
    }

    /** Kav's New route from here: on a trip that came from a run, the new route may be one too. */
    private fun replan(q: JSONObject, kavRoutes: JSONArray, trip: JSONObject?): String {
        val legs = Routes.legs(trip?.optJSONObject("trip"))
        if (!runs.any(legs)) { kav.log("Rush: new route from here: the trip had no run of Rush's, nothing added"); return "[]" }
        // From where the trip goes on, and when: the stop it changes at as the bus gets there (at), or where the rider
        // is now (no at). On board, "where the rider is now" is a moving bus: no run starts there.
        val at = q.optLong("at")
        if (at == 0L && riding()) { kav.log("Rush: new route from here: planned from where the phone is on board, no run added"); return "[]" }
        val from = maxOf(Runs.now(), at)
        val startS = if (at > 0) RunMath.OFF_BUS_S else RunMath.START_S
        kav.log("Rush: new route from here, from ${if (at > 0) "the stop gotten off at, at ${texts.clock(at)}" else "where you are"}")
        val best = try { find(q, kavRoutes, keyOf(q), from, cache = false, startS = startS).firstOrNull() } catch (e: Exception) { null } ?: return "[]"
        val kavFirst = kavRoutes.optJSONObject(0)?.optLong("arr") ?: Long.MAX_VALUE
        if (kavFirst - best.arr < settings.savesSeconds) { kav.log("Rush: new route from here: the run saves too little"); return "[]" }
        runs.put(best.key, best.run)
        return JSONArray().put(JSONObject().put("ref", best.ref).put("start", best.start).put("walks", JSONArray(best.walks))).toString()
    }

    /**
     * The runs worth it for this search, soonest first, at most [MOST]. Writes in Rush's log how Kav's own routes were
     * read and what became of each route the planner gave, bus by bus, then a summary.
     */
    private fun find(q: JSONObject, kavRoutes: JSONArray, key: String, now: Long, cache: Boolean, startS: Int): List<Found> {
        val letters = q.optString("settings").takeIf { it.length == 4 } ?: "nnnn"
        val routes = (if (cache) cached?.takeIf { (k, v) -> k == key && now - v.first < CACHE_S }?.second?.second else null)
            ?: planned(q.getJSONArray("from"), q.getJSONArray("to"), now, letters, q.optJSONArray("modes"))
                ?.also { if (cache) cached = key to (now to it) }
            ?: run { kav.log("Rush: Kav's planner didn't answer"); return emptyList() }
        val kav5 = kavRoutes(kavRoutes, now)
        val makeable = kav5.filter { it.makeable }
        val kavBuses = makeable.mapNotNull { it.bus }.toSet()
        val best = makeable.minByOrNull { it.arr }
        val bestKav = best?.arr ?: Long.MAX_VALUE
        lastBest = bestKav
        val speeds = settings.speeds
        val tightOk = settings.tightOk
        val saves = maxOf(settings.savesSeconds, MIN_SAVES_S)
        val why = Tally()
        val out = ArrayList<Found>()
        kav.log("Rush: --- search at ${texts.clock(now)}, Kav's own routes: " +
            kav5.joinToString("; ") { it.said }.ifEmpty { "none" } +
            ". Measured against: " + (best?.let { "${it.what}, there at ${texts.clock(it.arr)}" } ?: "nothing"))
        for (route in routes) {
            val ref = route.optString("ref")
            val legs = Routes.legs(route)
            val ride = Routes.firstRide(legs)
            fun say(verdict: String) = kav.log("Rush: · ${describe(legs, ride, now)}: $verdict")
            if (ref.isEmpty()) { why.other++; say("Kav can't add it"); continue }
            if (ride < 0) {
                val kinds = legs.joinToString("+") { Routes.kind(it) }
                if (legs.none { Routes.kind(it) == "ride" }) { why.noBus++; say("no bus ($kinds)") }
                else { why.notFirst++; say("something other than a walk before the first bus ($kinds)") }
                continue
            }
            val trip = Routes.bus(legs[ride])
            if (trip in kavBuses) { why.inKav++; say("Kav already offers this bus, and you can make it walking"); continue }
            val board = Routes.boards(legs[ride])
            if (board <= now) { why.gone++; say("already gone"); continue }
            val approach = Routes.approach(legs, ride)
            if (approach == null) { why.atStop++; say("starts right at the stop"); continue }
            val metres = approach.metres(legs)
            val distance = approach.effective(legs)
            val crossings = RunMath.crossings(approach.turns(legs), metres)
            val station = approach.insideSeconds(legs).takeIf { it > 0 }?.let { " (with ${it} s inside a station, run as $distance m)" }.orEmpty()
            // A bus the rider makes walking, at their own pace in Kav and with their own time at the stop, isn't a run,
            // whether or not Kav's results happen to list it.
            RunMath.walk(approach.outsideMetres(legs), approach.insideSeconds(legs), now, board,
                RunMath.pace(lastSettings[0]), RunMath.slack(lastSettings[3]), if (startS == RunMath.OFF_BUS_S) startS else 0)?.let { w ->
                why.walkable++; say("you can make it walking (${w.seconds} s, ${w.spare} s to spare): not a run"); continue
            }
            if (distance > maxOf(speeds.jogMetres, speeds.runMetres)) {
                why.far++; say("$distance m$station is more than you jog (${speeds.jogMetres} m) or run (${speeds.runMetres} m)"); continue
            }
            val choice = RunMath.choose(distance, crossings, now, board, speeds, tightOk, startS)
            if (choice == null) {
                why.missed++
                val jog = RunMath.seconds(distance, speeds.jogKmh, crossings, startS)
                val run = RunMath.seconds(distance, maxOf(speeds.runKmh, speeds.jogKmh + RunMath.RUN_OVER_JOG_KMH), crossings, startS)
                say("can't be made: ${board - now} s until it leaves$station; jog ${jog} s" + (if (distance > speeds.jogMetres) " (too far)" else "") +
                    ", run ${run} s" + (if (distance > speeds.runMetres) " (too far)" else "") +
                    ", $crossings crossings; at least ${RunMath.MIN_SPARE_S} s to spare needed" +
                    if (!tightOk) ", ${RunMath.TIGHT_S} s unless tight runs are on" else "")
                continue
            }
            val arr = route.optLong("arr")
            val how = "${choice.kind.name.lowercase()} ${choice.seconds} s$station, ${choice.spare} s to spare, there at ${texts.clock(arr)}"
            if (bestKav - arr < saves) {
                why.small++
                say("$how: not worth it, ${(bestKav - arr) / 60} min sooner than Kav's best, ${saves / 60} min needed"); continue
            }
            val walks = RunMath.share(choice.seconds, approach.walkMetres(legs), startS)
            say("$how: ${(bestKav - arr) / 60} min sooner")
            out.add(Found(ref, now, walks, arr, runs.key(trip, walks.sum()), Runs.Run(choice.kind, metres, choice.seconds, choice.spare, board, now)))
        }
        val byRef = routes.associateBy { it.optString("ref") }
        val found = ArrayList<Found>()
        // Soonest at the destination first; at the same time, the gentler. One that gets there no sooner than a gentler
        // one already kept gets the rider nothing for the effort.
        for (f in out.sortedWith(compareBy({ it.arr }, { it.effort })).distinctBy { it.key }) {
            if (found.size == MOST) break
            if (found.any { it.effort <= f.effort }) { why.harder++; continue }
            val legs = Routes.legs(byRef[f.ref])
            if (legs.getOrNull(Routes.firstRide(legs))?.let(::cancelled) == true) {
                why.cancelled++; kav.log("Rush: · ${describe(legs, Routes.firstRide(legs), now)}: cancelled on its stop's board")
            } else found.add(f)
        }
        kav.log("Rush: ${routes.size} routes from Kav's planner: ${why.text()}; " +
            if (found.isEmpty()) "nothing to suggest" else "${found.size} found, the best ${(bestKav - found[0].arr) / 60} min sooner")
        return found
    }

    /** A route for the log: its first bus, when it leaves and the walk to it. */
    private fun describe(legs: List<JSONObject>, ride: Int, now: Long): String {
        val bus = legs.getOrNull(ride) ?: return "a route with no bus"
        val line = Routes.line(bus).ifEmpty { "a bus" }
        val walk = Routes.approach(legs, ride)?.metres(legs)
        return "line $line at ${texts.clock(Routes.boards(bus))} (in ${Routes.boards(bus) - now} s)" + (walk?.let { ", walk $it m" } ?: "")
    }

    /** One of Kav's own routes as Rush reads it: its first bus, when it gets there, and whether a walk makes it. */
    private class KavRoute(val bus: String?, val arr: Long, val makeable: Boolean, val what: String, val said: String)

    /**
     * Kav's own routes, each read for whether you can make it by walking, by Kav's own walking time from now: Kav can
     * still list a bus you can't make (it's on the card with the next one), or one it says you'll likely miss, or one
     * from a search a minute or two ago. Those are exactly the buses a run may make, so they aren't counted as offered
     * nor measured against. Routes by bike or taxi aren't measured against either: running for a bus is weighed against
     * going by bus or walking.
     */
    private fun kavRoutes(routes: JSONArray, now: Long): List<KavRoute> =
        (0 until routes.length()).mapNotNull { routes.optJSONObject(it) }.map { r ->
            val legs = Routes.legs(r)
            val arr = r.optLong("arr")
            val ride = Routes.firstRide(legs)
            val tags = r.optJSONArray("tags")
            val missed = tags != null && (0 until tags.length()).any { tags.optString(it) == LIKELY_MISSED }
            val wheels = legs.any { Routes.kind(it) in listOf("bike", "taxi") }
            if (ride < 0) {
                val what = if (legs.none { Routes.kind(it) == "ride" }) legs.joinToString("+") { Routes.kind(it) } else "a route"
                KavRoute(null, arr, !wheels && legs.none { Routes.kind(it) == "ride" }, what,
                    "$what there at ${texts.clock(arr)}" + if (wheels) " (not measured against)" else "")
            } else {
                val bus = legs[ride]
                val walk = Routes.approach(legs, ride)?.seconds(legs) ?: 0L
                val board = Routes.boards(bus)
                val makes = !missed && !wheels && now + walk <= board
                val what = "line ${Routes.line(bus).ifEmpty { "?" }} at ${texts.clock(board)}"
                KavRoute(Routes.bus(bus), arr, makes, what, "$what, walk ${walk} s, leaves in ${board - now} s, there at ${texts.clock(arr)}" +
                    when { missed -> " (Kav: likely to miss)"; wheels -> " (bike or taxi, not measured against)"; !makes -> " (you can't make it walking)"; else -> "" })
            }
        }

    /** Why the planner's routes weren't runs, for Rush's log. */
    private class Tally {
        var inKav = 0; var gone = 0; var far = 0; var missed = 0; var small = 0; var cancelled = 0; var harder = 0
        var noBus = 0; var notFirst = 0; var atStop = 0; var other = 0; var walkable = 0
        fun text() = listOf("$inKav already in Kav's results", "$walkable you can make walking", "$gone buses already gone", "$far too far to run",
            "$missed can't be made", "$small not worth it", "$cancelled cancelled", "$harder no sooner than an easier one",
            "$noBus with no bus", "$notFirst with something other than a walk before the first bus",
            "$atStop starting right at the stop", "$other Kav can't add")
            .filterNot { it.startsWith("0 ") }.joinToString(", ").ifEmpty { "none usable" }
    }

    /**
     * Kav's planner from [from] to [to], asked twice at once at the fast pace: as if leaving as far back as a
     * jog can gain, and as far back as a run can (once when they're close), so the bus just out of reach is among its
     * routes. Each route once. Null when the planner didn't answer.
     */
    fun planned(from: JSONArray, to: JSONArray, base: Long, letters: String, modes: JSONArray?): List<JSONObject>? {
        val s = settings.speeds
        val backs = listOf(RunMath.lookback(s.jogKmh, s.jogMetres), RunMath.lookback(maxOf(s.runKmh, s.jogKmh + RunMath.RUN_OVER_JOG_KMH), s.runMetres))
            .sortedDescending().let { (a, b) -> if (a - b < SAME_BACK_S) listOf(a) else listOf(a, b) }
        // Both at once: the time one waits for the other is time a run doesn't have.
        val answers = arrayOfNulls<String>(backs.size)
        val asks = backs.mapIndexed { i, back ->
            // Rush's own pace and time at the stop, whatever the rider's planner settings: fast, and tight only with
            // "Runs with under a minute to spare" on, never relaxed.
            val ask = JSONObject().put("from", from).put("to", to).put("at", base - back).put("way", "d")
                .put("settings", "f${letters[1]}${letters[2]}${if (settings.tightOk) 't' else 'n'}")
            modes?.let { ask.put("modes", it) }
            Thread({ answers[i] = runCatching { kav.plan(ask.toString()) }.getOrNull() }, "rush-plan").apply { start() }
        }
        asks.forEach { it.join(PLAN_WAIT_MS) }
        var answered = false
        val out = LinkedHashMap<String, JSONObject>()
        for (answer in answers.toList()) {
            if (answer == null) continue
            answered = true
            val a = runCatching { JSONObject(answer).optJSONArray("routes") }.getOrNull() ?: continue
            for (i in 0 until a.length()) {
                val r = a.optJSONObject(i) ?: continue
                val legs = Routes.legs(r)
                val id = legs.getOrNull(Routes.firstRide(legs))?.let { "${Routes.bus(it)}|${r.optLong("arr")}" } ?: r.optString("ref")
                out.putIfAbsent(id, r)
            }
        }
        return if (answered) out.values.toList() else null
    }

    /** Kav marks a cancelled bus on its stop's board; a run for one is no run. */
    private fun cancelled(ride: JSONObject): Boolean = runCatching {
        val stop = ride.optJSONObject("from")?.optString("stop")?.takeIf { it.startsWith("il.mot/") } ?: return false
        val board = kav.departures(JSONObject().put("stop", stop).put("limit", 30).toString()) ?: return false
        val a = JSONArray(board)
        val line = Routes.line(ride)
        val dep = ride.optLong("dep")
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.any { d ->
            d.optBoolean("cancelled") && d.optString("line") == line && Math.abs(d.optLong("at") - dep) <= 60
        }
    }.getOrDefault(false)

    /** A search by its places (to about 10 m), modes and planner settings. */
    private fun keyOf(q: JSONObject): String {
        fun p(name: String) = q.optJSONArray(name)?.let { "%.4f,%.4f".format(java.util.Locale.US, it.optDouble(0), it.optDouble(1)) }
        return listOf(p("from"), p("to"), q.optJSONArray("modes")?.toString(), q.optString("settings")).joinToString("|")
    }

    companion object {
        const val CACHE_S = 60L
        const val WANTED_S = 60L
        const val STATUS_S = 10 * 60L
        const val MOST = 3
        /** Kav's own tag for a route it thinks you'll likely miss. */
        const val LIKELY_MISSED = "likely_missed"
        /** Look-backs this close are asked once. */
        const val SAME_BACK_S = 30L
        /** How long Rush waits for Kav's planner, within the 20 seconds Kav gives it. */
        const val PLAN_WAIT_MS = 15_000L
        /** A run is worth offering only when it's at least this much sooner than walking, whatever the setting. */
        const val MIN_SAVES_S = 60L
    }
}
