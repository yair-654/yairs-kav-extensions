package yair.myjourneys

import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * My Journeys' main page. The recap first, then how far on one card, the latest trips a card each, and everything else
 * closed under a row that says its main point, made only once it's opened.
 */
internal class Overview(private val look: Look, private val core: Core, private val scrolls: Boolean = true) : FrameLayout(look.c) {
    private val t = look.t
    private val col = look.column()
    private val scroll = object : ScrollView(look.c) {}.apply { isVerticalScrollBarEnabled = false; clipToPadding = false }
    private var period = core.shown ?: Period.of(Period.Kind.MONTH, core.today())
    private var drawn = 0
    private val refresh: () -> Unit = { core.ui { if (isAttachedToWindow) load() } }
    private val working: () -> Unit = { if (isAttachedToWindow) { if (visit != core.visit) afresh() else { bar?.show(core.work); finding?.show(); if ((core.work != null) != (bar != null) || core.going != going) load() } } }
    private var visit = core.visit
    private var going = false
    private var bar: WorkBar? = null
    private var finding: Finding? = null
    private var followed: Boolean? = null

    // Kav doesn't say when the rider turns one of its switches on or off, so a page showing the note about it looks again.
    private val recheck = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) return
            if (core.followOn() != followed) load()
            postDelayed(this, 1_000)
        }
    }

    init {
        layoutDirection = if (look.rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        if (scrolls) { scroll.addView(col, LayoutParams(FILL, WRAP)); addView(scroll, LayoutParams(FILL, FILL)) } else addView(col, LayoutParams(FILL, WRAP))
        load()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        core.store.onChange(refresh)
        core.watch(working)
        if (visit != core.visit) afresh()
        core.came()
        core.entered()
        core.sync()
        postDelayed(recheck, 1_000)
    }

    override fun onDetachedFromWindow() { core.left(); core.store.removeListener(refresh); core.unwatch(working); removeCallbacks(recheck); super.onDetachedFromWindow() }

    /** As a page of its own it reaches the bottom of the screen; as a tab, Kav already keeps its tab bar's room. */
    @Suppress("DEPRECATION")
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val at = IntArray(2); getLocationInWindow(at)
        val pad = if (rootView.height - (at[1] + height) < look.px(8f)) rootWindowInsets?.systemWindowInsetBottom ?: 0 else 0
        if (scroll.paddingBottom != pad) post { scroll.setPadding(0, 0, 0, pad) }
    }

    /** What's ready is shown at once. Otherwise it's worked out off the main thread, with the periods beside it after it. */
    private fun load() {
        val want = period
        val turn = ++drawn
        followed = core.followOn()
        val top = core.featured()
        if (top == null || core.ready(top) != null) core.ready(want)?.let { draw(it); near(want); return }
        core.io {
            top?.let(core::prepare)
            val r = core.prepare(want)
            core.ui { if (turn == drawn) draw(r) }
        }
        near(want)
    }

    private fun near(p: Period) {
        if (p.kind == Period.Kind.ALL) return
        core.io { if (p == period) { core.prepare(p.before()); if (!p.after().let { it.start > core.today() }) core.prepare(p.after()) } }
    }

    /** As when it's first opened: this month, every row closed, from the top. */
    private fun afresh() { visit = core.visit; period = core.shown ?: Period.of(Period.Kind.MONTH, core.today()); scroll.scrollTo(0, 0); load() }

    private fun show(p: Period) { period = p; core.shown = p; load() }

    private fun add(v: View, gap: Float = 16f) = col.addView(v, LinearLayout.LayoutParams(FILL, WRAP).apply { topMargin = look.px(if (col.childCount == 0) 0f else gap) })

    private fun draw(ready: Ready) {
        col.removeAllViews()
        bar = core.work?.let { WorkBar(look).apply { show(it) } }
        val s = ready.s
        val off = followed == false
        going = core.going
        if (ready.all.isEmpty() && core.work == null) { first(off); return }
        if (off) add(follow())
        bar?.let { add(it) }
        if (ready.all.isEmpty()) return
        // Around the end of a month and a year, its recap waits above everything.
        val top = core.featured()?.let { p -> if (p.key == period.key) ready else core.ready(p) }?.takeIf { it.s.trips.size >= Recap.LEAST }
        top?.let { add(banner(it.s, FEATURED)) }
        add(kinds(ready))
        if (period.kind != Period.Kind.ALL) add(steps(ready), 8f)

        if (s.empty) {
            story(ready)?.let { add(it) }
            underWay()?.let { add(it) }
            add(look.card(look.column(look.label(t.t("No trips here", "אין כאן נסיעות"), 17f, 600), look.gap(4f),
                look.label(t.t("Nothing was kept for this time. Try another one with the arrows.", "לא נשמר כלום לזמן הזה. נסו זמן אחר עם החצים."), 14f, 400, look.second))))
            end(); return
        }
        if (s.trips.size >= Recap.LEAST && top?.period?.key != period.key) add(banner(s, 156f))
        hero(ready)
        story(ready)?.let { add(it, 12f) }
        finding = if (core.store.useTickets && s.trips.any { it.source == Source.TICKETS }) Finding(look, core).also { add(it, 12f) } else null

        underWay()?.let { add(it, 20f) }
        val list = s.trips.sortedByDescending { it.dep }
        val box = look.column()
        latest(box)
        list.take(3).forEachIndexed { i, x -> box.add(TripCard.of(look, x, core) { TripPage(look, core, x) }, if (i == 0) 0f else 12f) }
        if (list.size > 3) box.add(look.button(t.t("See all ${t.trips(list.size)}", "כל ${t.num(list.size)} הנסיעות"), primary = false) { TripsPage(look, core, period) }, 12f)
        add(box, 0f)

        add(look.heading(if (period.kind == Period.Kind.ALL) t.t("More about your trips", "עוד על הנסיעות שלכם") else t.t("More about ${t.period(period, core.today()).let { if (period.kind == Period.Kind.WEEK) it.replaceFirstChar(Char::lowercase) else it }}", "עוד על ${t.period(period, core.today())}")), 0f)
        more(ready)
        end()
    }

    /**
     * The first five trips, as five stops to ride through. Gone for good after the fifth one Started; old trips the rider
     * added only hide it, and it's back when they're taken out.
     */
    private fun story(ready: Ready): View? {
        if (core.store.flag("rode") == "yes") return null
        if (ready.all.count { it.source == Source.FOLLOWED } >= FirstStops.OF) { core.io { core.store.setFlag("rode", "yes") }; return null }
        if (ready.all.size >= FirstStops.OF) return null
        // Counted in the month a recap would be of, so what it promises is what that recap needs.
        val followed = ready.all.filter { it.source == Source.FOLLOWED }
        if (followed.isEmpty()) return null
        val month = Period.of(Period.Kind.MONTH, core.today())
        val n = followed.count { it.day in month }
        val had = followed.filter { it.day < month.start }.groupingBy { it.day.withDayOfMonth(1) }.eachCount().values.any { it >= Recap.LEAST }
        return FirstStops.card(look, n.coerceAtMost(FirstStops.OF - 1), had, followed.any { it.day < month.start })
    }

    /** A small line while a trip goes on: it isn't in the list yet. Only on a time it will be in. */
    private fun underWay(): View? = if (!going || period.kind != Period.Kind.ALL && core.today() !in period) null else look.row().apply {
        gravity = Gravity.TOP
        setPadding(look.px(6f), 0, look.px(6f), 0)
        addView(Breath(look.c).apply { background = look.shape(look.ink, 4f) }, LinearLayout.LayoutParams(look.px(8f), look.px(8f)).apply { topMargin = look.px(6f) })
        val lead = t.t("A trip is under way.", "יש נסיעה פעילה.")
        val words = android.text.SpannableString(lead + " " + t.t("It's added here when it ends, or when you tap End trip.", "היא תתווסף לכאן כשתסתיים, או כשתקישו על סיום נסיעה."))
        words.setSpan(android.text.style.ForegroundColorSpan(look.text), 0, lead.length, 0)
        addView(look.label("", 14f, 400, look.second).apply { text = words }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = look.px(10f) })
    }

    /** The heading of the latest trips, closed until a tap, like the rows under it. */
    private fun latest(box: View) {
        val arrow = Icon(look.c, Icon.DOWN, look.second)
        val head = look.heading(t.t("Latest trips", "הנסיעות האחרונות"), FrameLayout(look.c).apply { addView(arrow, LayoutParams(look.px(20f), look.px(20f))) })
        fun set(open: Boolean, move: Boolean) {
            box.visibility = if (open) View.VISIBLE else View.GONE
            if (move) arrow.animate().rotation(if (open) 180f else 0f).setDuration(180).start() else arrow.rotation = if (open) 180f else 0f
            head.contentDescription = t.t("Latest trips", "הנסיעות האחרונות") + ". " + if (open) t.t("Open", "פתוח") else t.t("Closed", "סגור")
        }
        look.tappable(head, null) { val open = core.opened.add("latest"); if (!open) core.opened.remove("latest"); set(open, true) }
        set("latest" in core.opened, false)
        add(head, 0f)
    }

    private fun end() {
        add(look.button(t.t("Add old trips", "הוספת נסיעות ישנות"), primary = false, icon = Icon.HISTORY) { OldPage(look, core).open() }, 28f)
        add(look.card(look.label(t.t("Your trips are kept only on this phone. Each one you Start in Kav is saved as you ride it.", "הנסיעות שלכם נשמרות רק בטלפון הזה. כל נסיעה שמתחילים ב-Kav נשמרת תוך כדי הנסיעה."), 14f, 400, look.second)), 12f)
        col.addView(look.gap(24f))
    }

    // The top

    /** Without Kav's switch nothing is saved, so this is said before anything else. */
    private fun follow(): View = LinearLayout(look.c).apply {
        orientation = LinearLayout.VERTICAL
        background = look.shape(Look.mix(look.surface, look.accent, if (look.light) .30f else .20f), look.rCard, look.ink)
        setPadding(look.px(18f), look.px(18f), look.px(18f), look.px(18f))
        addView(look.label(t.t("Turn on \"Follow your trips\"", "הפעילו את \"מעקב אחרי הנסיעות שלכם\""), 20f, 700))
        addView(look.label(t.t("Without it, My Journeys can't save your trips.", "בלי זה, המסעות שלי לא יכול לשמור את הנסיעות שלכם."), 15f, 400), LinearLayout.LayoutParams(FILL, WRAP).apply { topMargin = look.px(6f) })
        addView(look.button(t.t("Turn it on", "להפעלה")) { core.openExtensions(look.c) }, LinearLayout.LayoutParams(FILL, WRAP).apply { topMargin = look.px(16f) })
    }

    private fun first(off: Boolean) {
        if (off) {
            col.addView(FirstRoute(look), LinearLayout.LayoutParams(FILL, look.px(170f)))
            add(follow(), 12f)
            return
        }
        underWay()?.let { add(it, 8f) }
        add(FirstSteps(look, core), if (going) 20f else 16f)
        add(look.button(t.t("Add old trips (rough estimate)", "הוספת נסיעות ישנות (הערכה גסה)"), primary = false, icon = Icon.HISTORY) { OldPage(look, core).open() }, 16f)
        col.addView(look.gap(24f))
    }

    private fun kinds(ready: Ready): View = look.row().apply {
        background = look.shape(look.fill, 22f)
        setPadding(look.px(3f), look.px(3f), look.px(3f), look.px(3f))
        val names = listOf(Period.Kind.WEEK to t.t("Week", "שבוע"), Period.Kind.MONTH to t.t("Month", "חודש"), Period.Kind.YEAR to t.t("Year", "שנה"), Period.Kind.ALL to t.t("All", "הכול"))
        for ((k, s) in names) {
            val on = k == period.kind
            val v = look.label(s, 14f, 600, if (on) look.onAccent else look.text).apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER; minHeight = look.px(40f); isSelected = on }
            look.tappable(v, look.shape(if (on) look.accent else 0, 20f), s) {
                if (k != period.kind) {
                    // To the same time in the other kind: a past month opens its own year, and a year its last month with trips.
                    val day = if (period.kind == Period.Kind.ALL || core.today() in period) core.today() else ready.all.lastOrNull { it.day in period }?.day ?: period.end
                    show(Period.of(k, day))
                }
            }
            addView(v, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
    }

    private fun steps(ready: Ready): View = look.row().apply {
        val first = ready.all.first().day
        fun arrow(icon: Int, s: String, on: Boolean, to: () -> Period) = look.iconButton(icon, s) { if (on) show(to()) }.also { it.alpha = if (on) 1f else .3f; it.isEnabled = on }
        addView(arrow(Icon.PREV, t.t("Earlier", "מוקדם יותר"), period.start > first) { period.before() }, LinearLayout.LayoutParams(look.px(44f), look.px(44f)))
        addView(look.label(t.period(period, core.today()), 20f, 700, lines = 1).apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER }, LinearLayout.LayoutParams(0, WRAP, 1f))
        addView(arrow(Icon.NEXT, t.t("Later", "מאוחר יותר"), period.end < core.today()) { period.after() }, LinearLayout.LayoutParams(look.px(44f), look.px(44f)))
    }

    /** The map on a card, and under it the numbers on theirs. */
    private fun hero(ready: Ready) {
        val s = ready.s
        if (RouteMap.worth(s.trips)) {
            val map = RouteMap(look, s.trips)
            look.tappable(map, null, t.t("Open the map", "פתיחת המפה")) { MapPage(look, s.trips, t.period(s.period, core.today())) }
            add(FrameLayout(look.c).apply {
                clipToOutline = true; background = look.shape(look.surface, look.rCard); foreground = look.shape(0, look.rCard, look.edge)
                addView(map, LayoutParams(FILL, look.px(210f)))
            }, 20f)
            // Without Kav's own map on the phone it's only the coast and the towns.
            if (!KavMap.here(look.c)) add(look.label(t.t("For a map with streets, keep Kav's map on your phone: Settings › Map in Kav.", "למפה עם רחובות, שמרו את המפה של Kav בטלפון: הגדרות › מפה ב-Kav."), 13f, 400, look.second).apply { setPadding(look.px(6f), 0, look.px(6f), 0) }, 8f)
        }
        val words = look.column().apply { setPadding(look.px(18f), look.px(16f), look.px(18f), look.px(18f)) }
        // One big number: the distance, or the trips when no distance is known.
        val (big, unit) = if (s.metres > 0) t.kmNumber(s.metres) to t.t("km", "ק״מ") else t.num(s.trips.size) to if (s.trips.size == 1) t.t("trip", "נסיעה") else t.t("trips", "נסיעות")
        words.addView(LinearLayout(look.c).apply {
            isBaselineAligned = true
            addView(look.label(big, 46f, 800).apply { letterSpacing = -.03f })
            addView(look.label(unit, 20f, 600, look.second), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = look.px(6f) })
        })
        (compared(ready)?.let { it to look.ink } ?: if (s.about) t.estimates to look.second else null)?.let { (w, c) -> words.addView(look.label(w, 14f, 600, c), LinearLayout.LayoutParams(FILL, WRAP).apply { topMargin = look.px(2f) }) }
        val facts = look.row().apply { gravity = Gravity.TOP }
        fun fact(v: String, n: String) { if (facts.childCount > 0) facts.addView(look.space()); facts.addView(look.fact(v, n), LinearLayout.LayoutParams(WRAP, WRAP)) }
        if (s.metres > 0) fact(t.num(s.trips.size), if (s.trips.size == 1) t.t("trip", "נסיעה") else t.t("trips", "נסיעות"))
        if (s.rideS > 0) fact(t.length(s.rideS), t.t("on board", "בנסיעה"))
        fact(t.num(s.activeDays), if (s.activeDays == 1) t.t("day out", "יום בדרכים") else t.t("days out", "ימים בדרכים"))
        words.addView(facts, LinearLayout.LayoutParams(FILL, WRAP).apply { topMargin = look.px(16f) })
        words.background = look.shape(look.surface, look.rCard, look.edge)
        add(words, 16f)
    }

    /**
     * Against the period before: the whole of it for one that's over, the same number of days for one still going. Only
     * between two that were followed from start to end: an estimate says nothing about a real month.
     */
    private fun compared(ready: Ready): String? {
        val s = ready.s; val was = ready.was
        if (was == null || was.empty || s.metres == 0L || s.about || was.about || was.period.start < dayOf(core.store.since)) return null
        val today = core.today()
        val before = if (today in s.period) {
            val gone = ChronoUnit.DAYS.between(s.period.start, today)
            was.trips.filter { ChronoUnit.DAYS.between(was.period.start, it.day) <= gone }.sumOf { it.metres.toLong() }
        } else was.metres
        if (before < 1000) return null
        val pct = ((s.metres - before) * 100.0 / before).roundToInt()
        val then = when (s.period.kind) {
            Period.Kind.WEEK -> if (today in s.period) t.t("this point last week", "אותו יום בשבוע שעבר") else t.t("the week before", "השבוע שלפניו")
            Period.Kind.MONTH -> if (today in s.period) t.t("this point in ${t.month(was.period.start)}", "אותו יום ב${t.month(was.period.start)}") else t.month(was.period.start)
            else -> if (today in s.period) t.t("this point in ${was.period.start.year}", "אותו יום ב-${was.period.start.year}") else "${was.period.start.year}"
        }
        return when {
            abs(pct) < 5 -> t.t("About the same as $then", "בערך כמו $then")
            pct >= 200 -> t.t("${String.format(java.util.Locale.US, "%.1f", s.metres / before.toDouble())}× $then", "פי ${String.format(java.util.Locale.US, "%.1f", s.metres / before.toDouble())} לעומת $then")
            pct > 0 -> t.t("$pct% more than $then", "$pct% יותר לעומת $then")
            else -> t.t("${-pct}% less than $then", "${-pct}% פחות לעומת $then")
        }
    }

    private fun banner(s: Stats, high: Float): View {
        val over = s.period.over(core.today()) || s.period.kind == Period.Kind.ALL
        val b = RecapBanner(look, Recap.title(t, s.period, core.today()), if (over) t.t("Play the recap", "לצפייה בסיכום") else t.t("Play it so far", "הסיכום עד עכשיו"), high)
        look.tappable(b, null, b.say) { core.play(look, s.period) }
        return b
    }

    // Everything else, a tap away

    private fun more(ready: Ready) {
        val s = ready.s
        val tops = s.topLines
        val modes = Mode.entries.filter { (s.ridesBy[it] ?: 0) > 0 }
        // "Most often", which is true of the top line even when it isn't most rides; two that tie are both named.
        val linesSay = when (tops.size) {
            1 -> t.t("Most often ${tops[0].line}, ${t.times(tops[0].times)}", "הכי הרבה ${t.iso(tops[0].line)}, ${t.times(tops[0].times)}")
            2 -> t.t("Most often ${tops[0].line} and ${tops[1].line}", "הכי הרבה ${t.iso(tops[0].line)} ו-${t.iso(tops[1].line)}")
            else -> t.rides(s.transit.size)
        }
        if (modes.isNotEmpty()) part("lines", Icon.BUS, t.t("Lines", "קווים"), linesSay) {
            add(modes(s, modes), 0f)
            if (s.lines.isNotEmpty()) list(this, t.t("Your lines", "הקווים שלכם"), s.lines.size) { i ->
                val l = s.lines[i]
                ranked(look.badge(l.line, l.mode), t.times(l.times), if (l.metres > 0) t.km(l.metres.toLong()) else "", l.times.toFloat() / s.lines[0].times, look.mode(l.mode))
            }
        }
        if (s.towns.isNotEmpty() || s.destinations.isNotEmpty()) part("places", Icon.PIN, t.t("Places", "מקומות"), t.towns(s.towns.size) + if (s.newTowns.isNotEmpty()) t.t(", ${s.newTowns.size} of them new", if (s.newTowns.size == 1) ", אחד מהם חדש" else ", ${s.newTowns.size} מהם חדשים") else "") {
            if (s.destinations.isNotEmpty()) list(this, t.t("Where you went", "לאן נסעתם"), s.destinations.size) { i ->
                val p = s.destinations[i]
                val town = t.town(p.town)
                place(t.stop(p.name, p.station).ifBlank { town }, if (town == p.name || p.name.isBlank()) "" else town, p.times, s.destinations[0].times, if (p.station) Icon.TRAIN else Icon.PIN)
            }
            if (s.stops.isNotEmpty()) list(this, t.t("Your stops", "התחנות שלכם"), s.stops.size) { i ->
                val p = s.stops[i]; place(t.stop(p.name, p.station), t.town(p.town).let { if (it == p.name) "" else it }, p.times, s.stops[0].times, if (p.station) Icon.TRAIN else Icon.BUS)
            }
            if (s.towns.isNotEmpty()) { small(this, t.t("Towns", "יישובים")); add(towns(s), 0f) }
        }
        val known = s.trips.any { it.source != Source.SEARCH }
        val b = bars(ready)
        val w = s.topWeekdays
        val daysSay = when (w.size) {
            1 -> t.t("Most often on ${t.weekday(w[0])}s", "הכי הרבה ב${t.weekday(w[0])}")
            2 -> t.t("Most often on ${t.weekday(w[0])}s and ${t.weekday(w[1])}s", "הכי הרבה ב${t.weekday(w[0])} וב${t.weekday(w[1])}")
            else -> ""
        }
        if (b != null || known) part("days", Icon.CLOCK, t.t("Days and times", "ימים ושעות"), daysSay) {
            b?.let { (bars, say) -> small(this, if (s.measured) t.t("Distance", "מרחק") else t.t("Trips", "נסיעות"), say); add(bars, 0f) }
            if (known) { small(this, t.t("When you travel", "מתי אתם נוסעים")); add(Rhythm(look, s.rhythm), 0f) }
        }
        val rec = records(s)
        part("records", Icon.TROPHY, t.t("Records and stamps", "שיאים וחותמות"), if (rec.isNotEmpty()) t.records(rec.size) else "") {
            rec.forEach { add(it, 0f) }
            small(this, t.t("Stamps from all your trips", "חותמות מכל הנסיעות"))
            val row = look.row()
            for (m in ready.marks) t.milestone(m.id).let { (big, small) -> row.addView(Stamp(look, big, small, (m.have / m.need).toFloat()).also { it.still() }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = look.px(6f) }) }
            add(HorizontalScrollView(look.c).apply { isHorizontalScrollBarEnabled = false; addView(row) }, 0f)
        }
    }

    private fun LinearLayout.add(v: View, gap: Float) = addView(v, LinearLayout.LayoutParams(FILL, WRAP).apply { topMargin = look.px(gap) })
    private fun small(box: LinearLayout, s: String, end: View? = null) = box.add(look.row(look.label(s, 15f, 700), look.space()).apply { end?.let { addView(it) } }, if (box.childCount == 0) 4f else 24f).also { box.addView(look.gap(8f)) }

    /** A closed row of its own. What's under it is made the first time it's opened, and it stays open until Kav is closed. */
    private fun part(id: String, icon: Int, title: String, point: String, fill: LinearLayout.() -> Unit) {
        val arrow = Icon(look.c, Icon.DOWN, look.second)
        val inside = look.column().apply { setPadding(look.px(18f), 0, look.px(18f), look.px(18f)); visibility = View.GONE }
        val head = look.row().apply {
            setPadding(look.px(16f), look.px(14f), look.px(16f), look.px(14f))
            addView(FrameLayout(look.c).apply { background = look.shape(look.fill, look.rTile); addView(Icon(look.c, icon, look.text), LayoutParams(look.px(22f), look.px(22f), Gravity.CENTER)) }, LinearLayout.LayoutParams(look.px(42f), look.px(42f)))
            addView(look.column(look.label(title, 17f, 600)).apply { if (point.isNotEmpty()) addView(look.label(point, 14f, 400, look.second), LinearLayout.LayoutParams(FILL, WRAP).apply { topMargin = look.px(2f) }) },
                LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = look.px(14f); marginEnd = look.px(8f) })
            addView(arrow, LinearLayout.LayoutParams(look.px(20f), look.px(20f)))
        }
        fun set(open: Boolean, move: Boolean) {
            if (open && inside.childCount == 0) inside.fill()
            inside.visibility = if (open) View.VISIBLE else View.GONE
            val to = if (open) 180f else 0f
            if (move) arrow.animate().rotation(to).setDuration(180).start() else arrow.rotation = to
            head.contentDescription = "$title. $point. " + if (open) t.t("Open", "פתוח") else t.t("Closed", "סגור")
        }
        look.tappable(head, null) { val open = core.opened.add(id); if (!open) core.opened.remove(id); set(open, true) }
        set(id in core.opened, false)
        val box = look.card(look.column(head, inside), 0f)
        this.add(box, if (id == "lines") 0f else 12f)
    }

    private fun bars(ready: Ready): Pair<View, View>? {
        val s = ready.s
        val today = core.today()
        val p = s.period
        fun sum(from: LocalDate, to: LocalDate) = s.byDay.entries.sumOf { if (it.key in from..to) it.value else 0L }
        fun bar(from: LocalDate, to: LocalDate, label: String, name: String) = sum(from, to).let { v ->
            Bars.Bar(v, label, today in from..to, "$name: ${if (s.measured) t.km(v) else t.trips(v.toInt())}")
        }
        val list = when (p.kind) {
            Period.Kind.WEEK -> (0L..6).map { i -> p.start.plusDays(i).let { bar(it, it, t.weekdayShort(i.toInt()), t.day(it)) } }
            Period.Kind.MONTH -> (0 until p.days).map { i -> p.start.plusDays(i.toLong()).let { bar(it, it, if (i == 0 || (i + 1) % 5 == 0 && i < 30) "${i + 1}" else "", t.day(it)) } }
            Period.Kind.YEAR -> (1..12).map { m -> Period.of(Period.Kind.MONTH, LocalDate.of(p.start.year, m, 1)).let { bar(it.start, it.end, if (t.he) "$m" else t.shortMonth(it.start).take(1), t.month(it.start)) } }
            Period.Kind.ALL -> {
                val a = ready.all.first().day; val b = maxOf(today, ready.all.last().day)
                val months = ChronoUnit.MONTHS.between(a.withDayOfMonth(1), b.withDayOfMonth(1)).toInt() + 1
                if (months <= 24) (0 until months).map { i -> Period.of(Period.Kind.MONTH, a.withDayOfMonth(1).plusMonths(i.toLong())).let { bar(it.start, it.end, if (months <= 12) t.shortMonth(it.start).take(3) else if (it.start.monthValue == 1 || i == 0) "${it.start.year}" else "", t.monthYear(it.start)) } }
                else (a.year..b.year).map { y -> bar(LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31), "$y", "$y") }
            }
        }
        if (list.count { it.value > 0 } < 2) return null
        val say = look.label("", 14f, 600)
        return Bars(look, list) { i -> say.text = i?.let { list[it].say } ?: "" } to say
    }

    private fun modes(s: Stats, modes: List<Mode>): View = look.column().apply {
        // Split by distance; by rides when it isn't known for nearly all of them.
        val by = if (s.measured && s.metres > 0) s.metresBy else s.ridesBy.mapValues { it.value.toLong() }
        val parts = modes.map { it to (by[it] ?: 0) }.filter { it.second > 0 }
        if (parts.size > 1) { addView(Split(look, parts)); addView(look.gap(6f)) }
        for (m in modes) addView(look.row().apply {
            setPadding(0, look.px(7f), 0, look.px(7f))
            addView(FrameLayout(look.c).apply { background = look.shape(look.mode(m), 5f); addView(Icon(look.c, Icon.of(m), 0xFFFFFFFF.toInt()), LayoutParams(look.px(18f), look.px(18f), Gravity.CENTER)) }, LinearLayout.LayoutParams(look.px(28f), look.px(28f)))
            addView(look.label(t.mode(m), 16f, 400), LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = look.px(12f) })
            addView(look.label(t.rides(s.ridesBy[m] ?: 0), 14f, 400, look.second))
            if (s.rides.none { it.mode == m && it.metres <= 0 }) addView(look.label(t.km(s.metresBy[m]!!), 15f, 600), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = look.px(12f) })
        })
    }

    /** The first five of a list, and the rest when asked. */
    private fun list(into: LinearLayout, title: String, size: Int, row: (Int) -> View) {
        val box = look.column()
        for (i in 0 until minOf(5, size)) box.addView(row(i))
        val end = if (size > 5) look.label(t.t("Show all ${t.num(size)}", "הצגת כל ה-${t.num(size)}"), 14f, 600, look.ink).apply {
            setPadding(look.px(8f), look.px(6f), look.px(8f), look.px(6f))
            look.tappable(this, look.shape(0, 10f)) { for (i in 5 until minOf(size, 60)) box.addView(row(i)); visibility = View.GONE }
        } else null
        small(into, title, end)
        into.add(box, 0f)
    }

    private fun ranked(lead: View, main: String, end: String, share: Float, color: Int): View = look.column().apply {
        setPadding(0, look.px(8f), 0, look.px(8f))
        addView(look.row().apply {
            addView(lead)
            addView(look.label(main, 16f, 600, lines = 1), LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = look.px(12f) })
            addView(look.label(end, 14f, 400, look.second))
        })
        addView(ShareBar(look, share, color), LinearLayout.LayoutParams(FILL, WRAP).apply { topMargin = look.px(8f) })
    }

    private fun place(name: String, town: String, times: Int, most: Int, icon: Int): View = look.column().apply {
        setPadding(0, look.px(8f), 0, look.px(8f))
        addView(look.row().apply {
            addView(Icon(look.c, icon, look.second), LinearLayout.LayoutParams(look.px(20f), look.px(20f)))
            addView(look.column().apply {
                addView(look.label(name, 16f, 400, lines = 2))
                if (town.isNotEmpty()) addView(look.label(town, 13f, 400, look.third, 1))
            }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = look.px(12f); marginEnd = look.px(10f) })
            addView(look.label(t.times(times), 14f, 600))
        })
        addView(ShareBar(look, times.toFloat() / most, look.ink), LinearLayout.LayoutParams(FILL, WRAP).apply { topMargin = look.px(8f) })
    }

    private fun towns(s: Stats): View = look.column().apply {
        if (s.newTowns.isNotEmpty()) addView(look.label(if (s.newTowns.size == 1) t.t("1 of them for the first time", "באחד מהם הייתם בפעם הראשונה") else t.t("${s.newTowns.size} of them for the first time", "ב-${s.newTowns.size} מהם הייתם בפעם הראשונה"), 14f, 400, look.second), LinearLayout.LayoutParams(FILL, WRAP).apply { bottomMargin = look.px(10f) })
        addView(Flow(look.c, look.px(8f)).apply {
            for (c in s.towns.take(40)) addView(look.row().apply {
                background = look.shape(if (c.new) look.accent.alpha(if (look.light) .35f else .22f) else look.fill, 16f)
                setPadding(look.px(12f), look.px(7f), look.px(12f), look.px(7f))
                if (c.new) addView(Icon(look.c, Icon.STAR, look.text), LinearLayout.LayoutParams(look.px(14f), look.px(14f)).apply { marginEnd = look.px(6f) })
                addView(look.label(t.town(c.town), 14f, 600))
                if (c.times > 1) addView(look.label(t.num(c.times), 13f, 400, look.second), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = look.px(6f) })
            })
        })
    }

    private fun records(s: Stats): List<View> {
        val out = ArrayList<View>()
        /** open: what a tap shows. A row with something to show has an arrow; the rest keep its room, so the numbers line up. */
        fun row(icon: Int, name: String, value: String, sub: String, open: (() -> Unit)? = null) {
            out += look.row().apply {
                setPadding(0, look.px(11f), 0, look.px(11f))
                addView(Icon(look.c, icon, look.second), LinearLayout.LayoutParams(look.px(20f), look.px(20f)))
                addView(look.column(look.label(name, 16f), look.label(sub, 14f, 400, look.second)), LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = look.px(14f); marginEnd = look.px(8f) })
                addView(look.label(value, 16f, 700))
                addView(if (open != null) Icon(look.c, Icon.NEXT, look.third) else View(look.c), LinearLayout.LayoutParams(look.px(16f), look.px(16f)).apply { marginStart = look.px(6f) })
                if (open != null) look.tappable(this, null, run = open)
            }
        }
        fun show(x: Trip?): (() -> Unit)? = x?.let { { TripPage(look, core, it); Unit } }
        fun trip(r: Ride) = show(s.trips.firstOrNull { r in it.rides })
        /** The trips of some days: the one there is, or a list of them. */
        fun days(from: LocalDate, to: LocalDate): () -> Unit = { s.trips.filter { it.day in from..to }.let { l -> if (l.size == 1) TripPage(look, core, l[0]) else TripsPage(look, core, period, from..to) }; Unit }
        fun what(r: Ride) = "${t.ride(r)} · ${t.shortDay(dayOf(r.dep))}"
        s.longest?.let { r -> row(Icon.ROAD, t.t("Longest ride", "הנסיעה הארוכה ביותר"), t.km(r.metres.toLong()), what(r), trip(r)) }
        s.longestTime?.let { r -> row(Icon.CLOCK, t.t("Longest ride by time", "הנסיעה הארוכה ביותר בזמן"), t.length(r.seconds), what(r) + t.guess(r.guessed), trip(r)) }
        s.longestTrip?.let { x -> row(Icon.PIN, t.t("Longest trip", "הנסיעה הארוכה ביותר כולל החלפות"), t.length(x.seconds), (if (x.rides.size > 1 && !t.he) "With changes and waiting · " else "") + t.beganShort(x) + t.guess(x.guessed), show(x)) }
        s.longestWait?.let { r -> row(Icon.CLOCK, t.t("Longest wait", "ההמתנה הארוכה ביותר"), t.length(r.waitS.toLong()), listOf(t.ride(r), t.place(r.from)).joinToString(" · "), trip(r)) }
        s.busiest?.takeIf { (s.tripsByDay[it] ?: 0) > 1 }?.let { d -> row(Icon.STAR, t.t("Busiest day", "היום העמוס ביותר"), t.trips(s.tripsByDay[d]!!), t.day(d), days(d, d)) }
        if (s.measured && s.activeDays > 1) s.furthest?.let { d -> row(Icon.ROAD, t.t("Most km in a day", "היום עם הכי הרבה ק״מ"), t.km(s.byDay[d]!!), t.day(d), days(d, d)) }
        s.earliest?.let { x -> row(Icon.CLOCK, t.t("Earliest start", "היציאה המוקדמת ביותר"), t.clock(x.dep), t.day(x.day), show(x)) }
        s.latest?.let { x -> row(Icon.CLOCK, t.t("Latest start", "היציאה המאוחרת ביותר"), t.clock(x.dep), t.began(x), show(x)) }
        s.mostChanges?.let { x -> row(Icon.ROAD, t.t("Most changes in a trip", "הכי הרבה החלפות בנסיעה"), t.num(x.changes), t.began(x), show(x)) }
        if (s.streak > 1) row(Icon.CHECK, t.t("Days in a row", "ימים ברצף"), t.num(s.streak), t.t("with a trip on each", "עם נסיעה בכל אחד"), s.streakEnd?.let { days(it.minusDays(s.streak - 1L), it) })
        s.onTime?.let { row(Icon.CLOCK, t.t("Arrived on time", "הגעתם בזמן"), "$it%", t.t("within 5 min of Kav's plan", "עד 5 דק׳ מהתכנון של Kav")) }
        if (s.savedG >= 500) row(Icon.LEAF, t.t("CO₂ saved", "CO₂ שנחסך"), (if (s.savedG < 10_000) String.format(java.util.Locale.US, "%.1f", s.savedG / 1000.0) else t.num(s.savedG / 1000)) + t.t(" kg", " ק״ג"), t.t("against the same way by taxi", "לעומת אותה דרך במונית"))
        return out
    }

    private companion object { const val FEATURED = 176f }
}

/** A trip on a card of its own: when, from where, to where, and by what. */
internal object TripCard {
    fun of(look: Look, x: Trip, core: Core, open: () -> Unit): View {
        val t = look.t
        val box = look.column().apply { setPadding(look.px(16f), look.px(14f), look.px(16f), look.px(14f)); background = look.shape(look.surface, look.rCard, look.edge); clipToOutline = true }
        // A trip after midnight is the evening before's, as in Kav: said as that night, so 1:10 AM isn't taken for the morning.
        val day = if (at(x.dep).hour < 4) t.beganShort(x) else if (x.day.year == core.today().year) t.day(x.day) else t.fullDay(x.day)
        val whole = x.rides.isNotEmpty() && x.arr > x.dep && x.metres > 0
        box.addView(look.label(day + if (x.source == Source.SEARCH) "" else " · " + t.iso(t.clock(x.dep) + if (whole) "–" + t.clock(x.arr) else ""), 13f, 600, look.second, 1))
        val ends = look.row()
        val from = x.from.known; val to = x.to.known
        if (from && to) {
            ends.addView(Ends(look), LinearLayout.LayoutParams(look.px(14f), FILL))
            ends.addView(look.column(end(look, t.t("From", "מ-"), t.place(x.from), false), look.gap(8f), end(look, t.t("To", "אל"), t.place(x.to), true)), LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = look.px(12f) })
        } else ends.addView(end(look, if (from) t.t("From", "מ-") else if (to) t.t("To", "אל") else "", if (from) t.place(x.from) else if (to) t.place(x.to) else t.trip(x), true), LinearLayout.LayoutParams(0, WRAP, 1f))
        box.addView(ends, LinearLayout.LayoutParams(FILL, WRAP).apply { topMargin = look.px(10f) })
        if (x.rides.isNotEmpty()) box.addView(look.row().apply {
            x.rides.take(4).forEachIndexed { i, r ->
                if (i > 0) addView(Icon(look.c, Icon.NEXT, look.third), LinearLayout.LayoutParams(look.px(12f), look.px(12f)).apply { marginStart = look.px(4f); marginEnd = look.px(4f) })
                addView(look.badge(r.line, r.mode, 13f))
            }
            if (x.rides.size > 4) addView(look.label("+${x.rides.size - 4}", 13f, 600, look.second), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = look.px(6f) })
            addView(look.space())
            if (x.metres > 0) addView(look.label(t.km(x.metres.toLong()) + if (x.rideS > 0) " · " + t.length(x.seconds) else "", 14f, 600, look.second, 1))
        }, LinearLayout.LayoutParams(FILL, WRAP).apply { topMargin = look.px(12f) })
        look.tappable(box, box.background as android.graphics.drawable.GradientDrawable, run = open)
        return box
    }

    private fun end(look: Look, word: String, name: String, strong: Boolean) = look.row().apply {
        if (word.isNotEmpty()) addView(look.label(word, 14f, 400, look.second), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = look.px(8f) })
        addView(look.label(name, if (strong) 17f else 15f, if (strong) 700 else 600, lines = 1), LinearLayout.LayoutParams(0, WRAP, 1f))
    }

    /** A ring, a line and a dot: from here to there. */
    private class Ends(private val look: Look) : View(look.c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(c: Canvas) {
            val x = width / 2f; val d = look.dp(1f); val a = 10 * d; val b = height - 11 * d
            p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = look.third
            c.drawLine(x, a + 6 * d, x, b - 6 * d, p); c.drawCircle(x, a, 4 * d, p)
            p.style = Paint.Style.FILL; p.color = look.ink; c.drawCircle(x, b, 5 * d, p)
        }
    }
}

/** Every trip of a period, or of some days in it, newest first. Only the cards on the screen exist, so it scrolls the same with ten or a thousand. */
internal class TripsPage(look: Look, private val core: Core, private val period: Period, private val days: ClosedRange<LocalDate>? = null) : Full(look) {
    override val again = { l: Look -> TripsPage(l, core, period, days); Unit }
    private var list: List<Trip> = emptyList()
    private val rows = object : BaseAdapter() {
        override fun getCount() = list.size
        override fun getItem(i: Int) = list[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, into: android.view.ViewGroup?): View = FrameLayout(look.c).apply {
            setPadding(px(16f), 0, px(16f), px(12f))
            addView(TripCard.of(look, list[i], core) { TripPage(look, core, list[i]) }, FrameLayout.LayoutParams(FILL, WRAP))
        }
    }
    private val view = ListView(look.c).apply { divider = null; dividerHeight = 0; selector = android.graphics.drawable.ColorDrawable(0); isVerticalScrollBarEnabled = false; clipToPadding = false; itemsCanFocus = true }
    private val refresh: () -> Unit = { load() }

    init {
        setOnDismissListener { core.store.removeListener(refresh) }
        core.store.onChange(refresh)
        view.adapter = rows
        val t = look.t
        page(days?.let { d -> if (d.start == d.endInclusive) t.day(d.start) else "${t.shortDay(d.start)} – ${t.shortDay(d.endInclusive)}" } ?: t.period(period, core.today()), view, scroll = false)
        load()
    }

    override fun settled() = view.setPadding(0, px(4f), 0, bottom + px(24f))

    private fun load() = core.io { val l = core.prepare(period).s.trips.filter { days == null || it.day in days }.sortedByDescending { it.dep }; core.ui { list = l; rows.notifyDataSetChanged(); if (l.isEmpty()) dismiss() } }
}

/** The whole of My Journeys as a window of its own, for opening it from anywhere: the same page as the tab. */
internal class JourneysPage(look: Look, core: Core) : Full(look) {
    override val again = { l: Look -> JourneysPage(l, core); Unit }
    private val inside = Overview(look, core)
    init { page(look.t.t("Journeys", "מסעות"), inside, scroll = false) }
    override fun settled() = inside.setPadding(px(16f), px(4f), px(16f), 0)
}

/** How adding old trips goes. */
internal class WorkBar(private val look: Look) : LinearLayout(look.c) {
    private val words = look.label("", 15f, 600)
    private val line = object : View(look.c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c: Canvas) {
            val h = height / 2f
            p.color = look.fill; c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), h, h, p)
            val w = width * part; p.color = look.ink
            if (w > 0) if (look.rtl) c.drawRoundRect(width - w, 0f, width.toFloat(), height.toFloat(), h, h, p) else c.drawRoundRect(0f, 0f, w, height.toFloat(), h, h, p)
        }
    }
    private var part = 0f

    init {
        orientation = VERTICAL
        background = look.shape(look.surface, look.rCard, look.edge)
        setPadding(look.px(16f), look.px(14f), look.px(16f), look.px(16f))
        addView(words, LayoutParams(FILL, WRAP))
        addView(line, LayoutParams(FILL, look.px(6f)).apply { topMargin = look.px(10f) })
    }

    fun show(w: Core.Work?) {
        if (w == null) return
        val t = look.t
        words.text = if (w.of == 0) t.t("Looking for trips…", "מחפשים נסיעות…") else t.t("Adding ${t.num(w.done)} of ${t.num(w.of)}…", "מוסיף ${t.num(w.done)} מתוך ${t.num(w.of)}…")
        part = if (w.of == 0) 0f else (w.done.toFloat() / w.of).coerceIn(0f, 1f)
        line.invalidate()
    }
}

/** Views side by side, on as many lines as they need. */
internal class Flow(c: android.content.Context, private val gap: Int) : android.view.ViewGroup(c) {
    override fun onMeasure(w: Int, h: Int) {
        val room = MeasureSpec.getSize(w)
        measureChildren(MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        setMeasuredDimension(room, place(room, false))
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { place(r - l, true) }

    private fun place(room: Int, lay: Boolean): Int {
        var x = 0; var y = 0; var high = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (x > 0 && x + v.measuredWidth > room) { x = 0; y += high + gap; high = 0 }
            if (lay) { val l = if (layoutDirection == LAYOUT_DIRECTION_RTL) room - x - v.measuredWidth else x; v.layout(l, y, l + v.measuredWidth, y + v.measuredHeight) }
            x += v.measuredWidth + gap
            high = maxOf(high, v.measuredHeight)
        }
        return y + high
    }
}

/** Before there is anything to show: a first line being drawn from stop to stop. */
internal class FirstRoute(look: Look) : Chart(look, 170f) {
    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        fun line(y: Float, up: Float, color: Int) {
            p.style = Paint.Style.STROKE; p.strokeWidth = 7 * d; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; p.color = color
            val full = android.graphics.Path().apply { moveTo(x(w * .06f), y); lineTo(x(w * .34f), y); lineTo(x(w * .34f + up), y - up); lineTo(x(w * .66f), y - up); lineTo(x(w * .66f + up * .6f), y - up * .4f); lineTo(x(w * .94f), y - up * .4f) }
            val m = android.graphics.PathMeasure(full, false); val part = android.graphics.Path(); m.getSegment(0f, m.length * grown, part, true); c.drawPath(part, p)
        }
        line(132 * d, 62 * d, look.mode(Mode.BUS)); line(146 * d, 62 * d, look.mode(Mode.TRAIN)); line(118 * d, 62 * d, look.mode(Mode.LIGHT))
        for ((at, y) in listOf(.16f to 132f, .5f to 70f, .86f to 107f)) if (grown > at) {
            p.style = Paint.Style.FILL; p.color = look.bg; c.drawCircle(x(w * at), y * d, 10 * d, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 4 * d; p.color = look.text; c.drawCircle(x(w * at), y * d, 8 * d, p)
        }
    }
}

/** How finding the stops of old rides goes, while there are any left. A tap says how it works. */
internal class Finding(private val look: Look, private val core: Core) : LinearLayout(look.c) {
    private val t = look.t
    private val words = look.label("", 14f, 600, look.second)

    init {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(look.px(14f), look.px(10f), look.px(14f), look.px(10f))
        addView(Icon(look.c, Icon.SEARCH, look.second), LayoutParams(look.px(16f), look.px(16f)))
        addView(words, LayoutParams(0, WRAP, 1f).apply { marginStart = look.px(8f); marginEnd = look.px(8f) })
        addView(look.label(t.t("How?", "איך?"), 14f, 600, look.ink))
        look.tappable(this, look.shape(look.fill, 14f)) { core.kav.ui().dialog(look.c.activity() ?: look.c, t.t("Finding your stops", "מוצאים את התחנות שלכם"), how(t), t.t("Got it", "הבנתי")) {} }
        show()
    }

    fun show() {
        val p = core.finder.progress()
        visibility = if (p == null || p.first >= p.second) View.GONE else View.VISIBLE
        if (p != null) words.text = t.t("Finding stops: ${t.num(p.first)} of ${t.num(p.second)}", "מחפשים תחנות: ${t.num(p.first)} מתוך ${t.num(p.second)}")
    }

    companion object {
        fun how(t: Texts) = t.t("A ticket shows your line and where you got on, but not always where you got off. So we look at where you went next that day, and ask Kav's planner which stop on your line fits best. It's a good guess, not a fact.\n\nIt runs slowly in the background, and waits while you use the rest of Kav.",
            "בכרטיס כתובים הקו ותחנת העלייה, אבל לא תמיד תחנת הירידה. לכן בודקים לאן המשכתם באותו יום, ושואלים את המתכנן של Kav איזו תחנה בקו הכי מתאימה. זו השערה טובה, לא עובדה.\n\nזה קורה לאט ברקע, ומחכה כשאתם משתמשים בשאר Kav.")
    }
}

/**
 * The dot of a trip under way, breathing softly: from full to half strength and back, every two seconds. Only while it's
 * shown; still when the phone's "Remove animations" is on.
 */
internal class Breath(c: android.content.Context) : View(c) {
    private val breath = android.animation.ObjectAnimator.ofFloat(this, View.ALPHA, 1f, .45f).apply {
        duration = 1000; repeatMode = android.animation.ValueAnimator.REVERSE; repeatCount = android.animation.ValueAnimator.INFINITE
        interpolator = android.view.animation.AccelerateDecelerateInterpolator()
    }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    private fun run(on: Boolean) {
        if (on && isAttachedToWindow && android.animation.ValueAnimator.areAnimatorsEnabled()) { if (!breath.isStarted) breath.start() }
        else { breath.cancel(); alpha = 1f }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); run(isShown) }
    override fun onDetachedFromWindow() { run(false); super.onDetachedFromWindow() }
    override fun onVisibilityAggregated(visible: Boolean) { super.onVisibilityAggregated(visible); run(visible) }
}
