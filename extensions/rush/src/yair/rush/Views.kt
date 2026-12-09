package yair.rush

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kav.kavapp.api.Kav
import org.json.JSONObject

/** What Rush adds to Kav's screens, each made of Kav's own components and colours. */
internal class Views(
    private val kav: Kav,
    private val texts: Texts,
    private val runs: Runs,
    private val search: Search,
    private val changes: Changes,
) {
    private val ui get() = kav.ui()

    // The chip under Kav's time and sort: only when Rush found a run worth it, and nothing else, so the results move
    // as little as they can.

    fun chipRow(c: Context, about: String): View? {
        val a = JSONObject(about)
        val s = search.current()
        if (a.optLong("at", -1) != 0L || a.optString("way") != "depart") {
            if (s != null) kav.log("Rush: chip not shown: Kav's time is ${a.optLong("at")} / ${a.optString("way")}, not leave now")
            return null
        }
        if (s == null) return null
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            val g = px(c, "gap4")
            setPaddingRelative(g, 0, g, 0)
        }
        try {
            val chip = ui.chip(c, texts.chip(s.saves), s.on) { if (search.toggle()) searchAgain(c) }
            // Off, Kav's chip is a quiet pill that's easy to miss: a thin frame shows it's there to tap.
            if (!s.on) chip.foreground = GradientDrawable().apply {
                cornerRadius = 999f * c.resources.displayMetrics.density
                setStroke(maxOf(1, px(c, "gap1") / 4), ui.color("borderStrong"))
            }
            row.addView(chip)
        } catch (e: Exception) {
            kav.log("Rush: chip couldn't be made: ${e.javaClass.simpleName}: ${e.message}")
            return null
        }
        kav.log("Rush: chip shown: ${texts.chip(s.saves)}${if (s.on) " (on)" else ""}")
        return row
    }

    /** Kav's own search again, for the results on screen: its routes come with Rush's first, or without them. */
    private fun searchAgain(c: Context) {
        val activity = c.activity() ?: return
        try { kav.kavAction("plan", activity, "{}") } catch (e: Exception) {
            kav.log("Rush: couldn't search again: ${e.javaClass.simpleName}")
        }
    }

    /** Kav's results screen shows these places: told so the chip is never for another search. */
    fun endpoints(about: String): View? {
        search.endpoints(about)
        return null
    }

    // A run, in red, or a jog, in amber, wherever its walk shows.

    /** In the footer of a route's card in the results. */
    fun routeLine(c: Context, about: String): View? {
        val legs = Routes.legs(JSONObject(about).optJSONObject("trip"))
        val ride = Routes.firstRide(legs)
        val run = runs.on(legs, ride) ?: return null
        val spare = spare(legs, ride, Routes.approach(legs, ride) ?: return null, run) ?: return null
        return line(c, texts.runLine(run, spare), run, "subhead")
    }

    /** In place of the walk's line on a trip's page. Kav's own line for any other walk. */
    fun tripWalk(c: Context, about: String): View? {
        val a = JSONObject(about)
        val legs = Routes.legs(a.optJSONObject("trip"))
        val index = a.optInt("index", -1)
        var ride = index
        while (ride in legs.indices && Routes.kind(legs[ride]).let { it == "walk" || it == "wait" }) ride++
        val approach = Routes.approach(legs, ride) ?: return null
        if (approach.walks.firstOrNull() != index) return null
        val run = runs.on(legs, ride) ?: return null
        val spare = spare(legs, ride, approach, run) ?: return null
        return line(c, texts.runLine(run, spare), run, "body")
    }

    /**
     * The time to spare on a run to the ride at [ride], by live times: its bus's live departure, less the run, from now
     * or, at a transfer, from when the rider gets off the ride before (Kav's own estimate while they're on it), so it
     * doesn't shrink while they're still riding. Null once it no longer makes the bus.
     */
    private fun spare(legs: List<JSONObject>, ride: Int, approach: Routes.Approach, run: Runs.Run): Int? {
        var before = approach.walks.first() - 1
        while (before >= 0 && Routes.kind(legs[before]) == "wait") before--
        val now = Runs.now()
        val setOff = if (before >= 0 && Routes.kind(legs[before]) == "ride") maxOf(now, changes.getOffAt(legs, before)) else now
        return (Routes.boards(legs[ride]) - setOff - run.seconds).toInt().takeIf { it >= RunMath.MIN_SPARE_S }
    }

    /** Above a step's card in the step-by-step guide: a run on its walk, and Rush's offer at a change. */
    /** The layer over Kav's screen with a transfer offer's card (OfferLayer), while navigation is open. */
    fun overlay(c: Context): View = OfferLayer(c, kav) { ctx -> if (changes.navigating()) changes.offerCard(ctx) else null }
        .also { it.update() }

    /** The offer, or navigation being open, changed: the layer shows it as it now stands. */
    fun offerChanged() = OfferLayer.updateAll()

    fun guide(c: Context, about: String): View? {
        val a = JSONObject(about)
        val legs = Routes.legs(a.optJSONObject("trip"))
        val step = a.optInt("step", -1)
        val views = ArrayList<View>()
        Routes.walkSteps(legs).getOrNull(step)?.takeIf { it >= 0 }?.let { ride ->
            val run = runs.on(legs, ride) ?: return@let
            val approach = Routes.approach(legs, ride) ?: return@let
            val spare = spare(legs, ride, approach, run) ?: return@let
            views.add(ui.card(c, line(c, texts.guideLine(run, spare), run, "subhead", padded = false)))
        }
        return when (views.size) {
            0 -> null
            1 -> views[0]
            else -> LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                views.forEachIndexed { i, v ->
                    addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                        .apply { if (i > 0) topMargin = px(c, "gap2") })
                }
            }
        }
    }

    /**
     * Under Kav's "This connection won't work": a run that still makes the change, when there is one, in a box of its own
     * set like Kav's warning above it (the same margins), with Rush's name on top.
     */
    fun problem(c: Context, about: String): View? {
        val a = JSONObject(about)
        changes.problemShown(a.optString("key"))
        if (a.optString("reason") != "late_change") return null
        val still = changes.stillMake(a) ?: return null
        val content = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        content.addView(ui.row(c, "walk", texts.name, null, null))
        content.addView(line(c, still.first, still.second, "subhead", padded = false))
        return LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            val g = px(c, "gap4")
            setPaddingRelative(g, 0, g, 0)
            addView(ui.card(c, content), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun line(c: Context, text: String, run: Runs.Run, style: String, padded: Boolean = true): View =
        line(c, text, run.kind, style, padded)

    private fun line(c: Context, text: String, kind: RunMath.Kind, style: String, padded: Boolean = true): View =
        line(c, text, when (kind) { RunMath.Kind.WALK -> "text"; RunMath.Kind.JOG -> "problem"; RunMath.Kind.RUN -> "critical" }, style, padded)

    private fun line(c: Context, text: String, colour: String, style: String, padded: Boolean): View = TextView(c).apply {
        this.text = text
        setTextColor(ui.color(colour))
        textSize = ui.textSize(style)
        if (padded) setPaddingRelative(0, px(c, "gap1"), 0, px(c, "gap1"))
    }

    private fun px(c: Context, name: String) = (ui.dp(name) * c.resources.displayMetrics.density).toInt()
}

/** The Activity behind a view's Context, for Kav's actions. */
internal fun Context.activity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
