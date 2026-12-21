package yair.myjourneys

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout

/** One trip: its map, how long and how far, and every step of it, with the stops passed. */
internal class TripPage(look: Look, private val core: Core, private val trip: Trip) : Full(look) {
    override val again = { l: Look -> TripPage(l, core, trip); Unit }
    private val t = look.t

    init {
        val col = look.column()
        fun add(v: View, gap: Float = 12f) = col.addView(v, LinearLayout.LayoutParams(FILL, WRAP).apply { topMargin = px(gap) })

        add(look.label(t.tripDate(trip) + (if (trip.source == Source.SEARCH) "" else " · " + t.iso(t.clock(trip.dep) + "–" + t.clock(trip.arr))), 14f, 400, look.second), 0f)
        if (RouteMap.worth(listOf(trip))) {
            val map = RouteMap(look, listOf(trip), streets = true)
            look.tappable(map, null, t.t("Open the map", "פתיחת המפה")) { MapPage(look, listOf(trip), t.trip(trip)) }
            map.clipToOutline = true
            map.outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, look.dp(look.rCard))
            }
            col.addView(map, LinearLayout.LayoutParams(FILL, px(220f)).apply { topMargin = px(12f) })
        }

        val facts = look.row().apply { gravity = Gravity.TOP }
        fun fact(value: String, name: String) { if (facts.childCount > 0) facts.addView(look.space()); facts.addView(look.fact(value, name), LinearLayout.LayoutParams(WRAP, WRAP)) }
        if (trip.metres > 0) fact(t.km(trip.metres.toLong()), t.t("distance", "מרחק"))
        if (trip.rideS > 0) fact(t.length(trip.rideS), t.t("on board", "בנסיעה"))
        // Only when there was waiting: a bus that came at once isn't "0 min waiting".
        if (trip.source == Source.FOLLOWED && trip.waitS >= 60) fact(t.length(trip.waitS.toLong()), t.t("waiting", "בהמתנה"))
        if (trip.walkM > 0) fact(t.km(trip.walkM.toLong()), t.t("on foot", "ברגל"))
        if (facts.childCount > 0) add(look.card(facts))

        if (trip.rides.isNotEmpty()) add(look.card(steps()))

        val notes = ArrayList<String>()
        if (trip.planned > 0) notes += t.t("Arrived ", "הגעתם ") + t.against(trip.planned, trip.arr) + "."
        when (trip.source) {
            Source.TICKETS -> notes += if (trip.rides.all { it.mode == Mode.TRAIN && !it.guessed && it.to.known }) t.t("From your train tickets: the stations and times are accurate. Only the distance is estimated.",
                "מכרטיסי הרכבת שלכם: התחנות והשעות מדויקות. רק המרחק הוא הערכה.")
                else if (trip.rides.any { !it.to.known }) t.t("An estimate, from Kav's ride history. Where you got off isn't known, so this ride has no distance.",
                "הערכה, מהיסטוריית הנסיעות של Kav. לא ידוע איפה ירדתם, ולכן לנסיעה הזו אין מרחק.")
                else t.t("An estimate, from Kav's ride history. Distances and times are worked out, and so is where you got off when the ticket doesn't say.",
                "הערכה, מהיסטוריית הנסיעות של Kav. המרחקים והזמנים מחושבים, וכך גם תחנת הירידה כשהיא לא כתובה בכרטיס.")
            Source.SEARCH -> notes += t.t("From your past searches in Kav, so there are no lines, times or distance here.",
                "מהחיפושים הקודמים שלכם ב-Kav, ולכן אין כאן קווים, זמנים או מרחק.")
            Source.TIMELINE -> notes += t.t("An estimate, from your Google Timeline file, which doesn't know line numbers.", "הערכה, מקובץ ציר הזמן של Google, שאין בו מספרי קווים.")
            Source.FOLLOWED -> {}
        }
        if (notes.isNotEmpty()) add(look.card(look.label(notes.joinToString("\n"), 14f, 400, look.second)))

        page(t.trip(trip), col, end = look.iconButton(Icon.TRASH, t.t("Delete this trip", "מחיקת הנסיעה")) {
            core.kav.ui().dialog(look.c.activity() ?: look.c, t.t("Delete this trip?", "למחוק את הנסיעה?"),
                t.t("It's taken out of My Journeys and its summaries. This can't be undone.", "היא תוסר מהמסעות שלי ומהסיכומים. אי אפשר לבטל את זה."),
                t.t("Delete", "מחיקה")) { core.io { core.store.delete(trip) }; dismiss() }
        })
    }

    private fun steps(): View {
        val col = look.column()
        fun stop(name: String, time: String, color: Int, above: Boolean, below: Boolean, next: Int = color) = look.row().apply {
            addView(Rail(look, color, next, above, below, true), LinearLayout.LayoutParams(px(20f), FILL))
            addView(look.label(name, 16f, 600), LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = px(12f); topMargin = px(5f); bottomMargin = px(5f) })
            if (time.isNotEmpty()) addView(look.label(time, 14f, 600, look.second), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = px(8f) })
        }
        trip.rides.forEachIndexed { i, r ->
            val color = look.mode(r.mode)
            val before = trip.rides.getOrNull(i - 1)
            val same = before != null && before.to.name == r.from.name
            if (!same) {
                if (before != null) col.addView(between(t.t("Change", "החלפה")))
                col.addView(stop(t.place(r.from), t.clock(r.dep), color, above = false, below = true))
            }
            // The ride: its line, how long, how far, and its stops a tap away.
            val mid = look.row()
            mid.addView(Rail(look, color, color, true, r.to.known, false), LinearLayout.LayoutParams(px(20f), FILL))
            val passed = r.stops.drop(1).dropLast(1)
            val info = look.column()
            val facts = listOfNotNull(if (r.mode == Mode.TREMP) t.mode(r.mode) else null, if (r.seconds > 0) t.length(r.seconds) else null, if (r.metres > 0) t.km(r.metres.toLong()) else null,
                if (r.mode.transit && r.stops.size > 1) t.stops(r.stops.size - 1) else null).joinToString(" · ")
            val head = look.row()
            head.addView(look.badge(r.line, r.mode))
            head.addView(look.label(facts, 14f, 400, look.second), LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = px(10f) })
            info.addView(head, LinearLayout.LayoutParams(FILL, WRAP).apply { topMargin = px(6f); bottomMargin = px(6f) })
            if (r.waitS >= 60) info.addView(look.label(t.t("Waited ", "המתנתם ") + t.length(r.waitS.toLong()), 13f, 400, look.third), LinearLayout.LayoutParams(FILL, WRAP).apply { bottomMargin = px(6f) })
            if (passed.isNotEmpty()) {
                val list = look.column().apply { visibility = View.GONE; for (s in passed) addView(look.label(s, 14f, 400, look.second).apply { setPadding(0, px(4f), 0, px(4f)) }) }
                val arrow = Icon(look.c, Icon.DOWN, look.second)
                head.addView(arrow, LinearLayout.LayoutParams(px(18f), px(18f)))
                info.addView(list)
                look.tappable(head, null, t.t("Show the stops on the way", "הצגת התחנות בדרך")) {
                    val open = list.visibility != View.VISIBLE
                    list.visibility = if (open) View.VISIBLE else View.GONE
                    arrow.animate().rotation(if (open) 180f else 0f).setDuration(180).start()
                }
                head.minimumHeight = px(40f)
            }
            mid.addView(info, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = px(12f) })
            col.addView(mid)
            val next = trip.rides.getOrNull(i + 1)
            val goesOn = next != null && next.from.name == r.to.name
            if (r.to.known) col.addView(stop(t.place(r.to), t.clock(if (goesOn && next != null) next.dep else r.arr), color, above = true, below = goesOn, next = if (goesOn && next != null) look.mode(next.mode) else color))
        }
        return col
    }

    private fun between(s: String) = look.row().apply {
        addView(Rail(look, look.third, look.third, true, true, false, dashed = true), LinearLayout.LayoutParams(px(20f), px(34f)))
        addView(look.label(s, 13f, 400, look.third), LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = px(12f) })
    }
}

/** The line down the side of a trip's steps, with a ring at each stop. */
internal class Rail(private val look: Look, private val color: Int, private val next: Int, private val above: Boolean, private val below: Boolean, private val stop: Boolean,
    private val dashed: Boolean = false) : View(look.c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onDraw(c: Canvas) {
        val x = width / 2f; val m = height / 2f; val d = look.dp(1f)
        p.style = Paint.Style.STROKE; p.strokeWidth = (if (dashed) 2 else 4) * d
        p.pathEffect = if (dashed) DashPathEffect(floatArrayOf(3 * d, 4 * d), 0f) else null
        if (above) { p.color = color; c.drawLine(x, 0f, x, m, p) }
        if (below) { p.color = next; c.drawLine(x, m, x, height.toFloat(), p) }
        p.pathEffect = null
        if (stop) {
            p.style = Paint.Style.FILL; p.color = look.surface; c.drawCircle(x, m, 6.5f * d, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 3.2f * d; p.color = if (below && !above) next else color; c.drawCircle(x, m, 5.2f * d, p)
        }
    }
}
