package yair.myjourneys

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout

/** Trips from before My Journeys: where they can come from, each added and taken out on its own, and how far to trust them. */
internal class OldPage(look: Look, private val core: Core) : Full(look) {
    override val again = { l: Look -> OldPage(l, core).open() }
    private val t = look.t
    private val col = look.column()
    private var bar: WorkBar? = null
    private val redraw: () -> Unit = { core.ui { if (isShowing && core.work == null) fill() } }
    private val working: () -> Unit = { if (isShowing) { if ((core.work != null) != (bar != null)) fill() else bar?.show(core.work) } }

    init { setOnDismissListener { core.left(); core.store.removeListener(redraw); core.unwatch(working) } }

    fun open() {
        core.store.onChange(redraw)
        core.watch(working)
        core.entered()
        fill()
        page(t.t("Old trips", "נסיעות ישנות"), col)
    }

    /** From Kav's own switches, which can change while this page is under another. */
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) fill() }

    private fun add(v: View, gap: Float = 16f) = col.addView(v, LinearLayout.LayoutParams(FILL, WRAP).apply { topMargin = px(gap) })

    private fun source(icon: Int, title: String, text: String, vararg below: View): View = look.card(look.column().apply {
        addView(look.row().apply {
            addView(FrameLayout(look.c).apply { background = look.shape(look.fill, look.rTile); addView(Icon(look.c, icon, look.text), FrameLayout.LayoutParams(px(22f), px(22f), Gravity.CENTER)) }, LinearLayout.LayoutParams(px(42f), px(42f)))
            addView(look.label(title, 17f, 600), LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = px(12f) })
        })
        addView(look.label(text, 14f, 400, look.second), LinearLayout.LayoutParams(FILL, WRAP).apply { topMargin = px(10f) })
        for (b in below) addView(b, LinearLayout.LayoutParams(FILL, WRAP).apply { topMargin = px(12f) })
    })

    private var turn = 0
    private fun fill() {
        val mine = ++turn
        core.io {
            val rides = core.old.historySize()
            val on = core.store.useTickets
            val tickets = core.store.ticketTrips().count { it.dep < core.store.since }
            val searches = core.searches()
            val took = core.store.old(Source.SEARCH).size
            val timeline = core.store.old(Source.TIMELINE).size
            core.ui { if (mine == turn) draw(rides, on, tickets, searches, took, timeline) }
        }
    }

    private fun draw(rides: Int, on: Boolean, tickets: Int, searches: List<Trip>?, took: Int, timeline: Int) {
        val work = core.work
        col.removeAllViews()
        bar = work?.let { WorkBar(look).apply { show(it) } }
        add(look.label(t.t("Trips from before you installed My Journeys can only be a rough estimate: some will be missing or wrong. From now on, every trip you Start is accurate.",
            "נסיעות מלפני ההתקנה יכולות להיות רק הערכה גסה: חלקן יהיו חסרות או שגויות. מעכשיו, כל נסיעה שתתחילו היא מדויקת."), 16f, 600), 4f)
        bar?.let { add(it) }
        fun free(v: View) = v.apply { if (work != null) { alpha = .4f; isEnabled = false } }

        val paid = t.t("A ticket shows where you got on, but not always where you got off. We work that out from where you went next that day, with Kav's planner, so it's a good guess.\n\nTrain rides with an exit ticket are accurate. Only their distance is estimated.",
            "בכרטיס כתוב איפה עליתם, אבל לא תמיד איפה ירדתם. את זה מסיקים מהמקום שהמשכתם אליו באותו יום, בעזרת המתכנן של Kav, אז זו השערה טובה.\n\nנסיעות רכבת עם כרטיס יציאה הן מדויקות. רק המרחק שלהן הוא הערכה.")
        val how = look.button(t.t("How it works", "איך זה עובד"), primary = false) { core.kav.ui().dialog(look.c.activity() ?: look.c, t.t("Finding your stops", "מוצאים את התחנות שלכם"), Finding.how(t), t.t("Got it", "הבנתי")) {} }
        val history = t.t("Rides you paid for", "נסיעות ששילמתם עליהן")
        val p = core.finder.progress()
        val found = p?.let { (n, of) -> if (n < of) t.t("Finding stops: ${t.num(n)} of ${t.num(of)}.", "מחפשים תחנות: ${t.num(n)} מתוך ${t.num(of)}.") + " " else "" }.orEmpty()
        add(if (on) source(Icon.TICKET, history, (if (tickets > 0) t.t("${t.trips(tickets)} added.", "נוספו ${t.trips(tickets)}.") + " " + found + "\n\n" else "") + paid,
            free(look.button(t.t("Take them out", "הסרה"), primary = false) { core.io { core.store.useTickets = false } }), how)
        else if (rides > 0) source(Icon.TICKET, history, paid, free(look.button(t.t("Add ${t.rides(rides)}", "הוספת ${t.rides(rides)}")) { core.adding(Source.TICKETS) { told -> core.store.useTickets = true; core.old.syncTickets(told) } }), how)
        else source(Icon.TICKET, history, t.t("There are none in Kav's ride history.", "אין כאלה בהיסטוריית הנסיעות של Kav.")))

        val buttons = ArrayList<View>()
        if (searches != null && searches.isNotEmpty()) buttons += free(look.button(t.t("Choose from ${t.num(searches.size)}", "בחירה מתוך ${t.num(searches.size)}")) { PickPage(look, core, searches).open() })
        if (took > 0) buttons += free(look.button(t.t("Take out the ${t.num(took)} added", "הסרת ה-${t.num(took)} שנוספו"), primary = false) { core.io { core.store.removeOld(Source.SEARCH) } })
        if (searches == null) buttons += look.button(t.t("Turn it on", "להפעלה"), primary = false) { dismiss(); core.openExtensions(look.c) }
        add(source(Icon.SEARCH, t.t("Past searches", "חיפושים קודמים"), when {
            searches == null -> t.t("You can tick the ones you really took. First turn on \"Read your trip history\" on My Journeys' page in Extensions, then come back here.", "אפשר לסמן את אלה שבאמת נסעתם. קודם הפעילו את \"קריאת היסטוריית הנסיעות שלכם\" בעמוד של המסעות שלי בתוספים, וחזרו לכאן.")
            searches.isEmpty() && took == 0 -> t.t("There are none from before.", "אין כאלה מהעבר.")
            else -> t.t("Places you searched for in Kav. You tick the ones you really took. They count as trips and places, without a distance.", "מקומות שחיפשתם ב-Kav. אתם מסמנים את אלה שבאמת נסעתם. הם נספרים כנסיעות ומקומות, בלי מרחק.")
        }, *buttons.toTypedArray()))

        val more = free(look.button(t.t("Choose a file", "בחירת קובץ"), primary = false) { pickFile(look, core) })
        add(source(Icon.FILE, t.t("Google Timeline", "ציר הזמן של Google"), t.t("Your rides by bus, train and light rail, from a file you export. On Android: Settings › Location › Timeline › Export. On iPhone: in Google Maps' settings.\n\nThis import is experimental. Some trips may be missing or wrong, and you can take them all out at any time.",
            "הנסיעות שלכם באוטובוס, ברכבת וברכבת הקלה, מקובץ שמייצאים. ב-Android: הגדרות › מיקום › ציר הזמן › ייצוא. ב-iPhone: בהגדרות של מפות Google.\n\nהייבוא הזה ניסיוני. ייתכן שחלק מהנסיעות יהיו חסרות או שגויות, ואפשר להסיר את כולן בכל רגע."),
            *listOfNotNull(more, if (timeline > 0) free(look.button(t.t("Take out the ${t.num(timeline)} added", "הסרת ה-${t.num(timeline)} שנוספו"), primary = false) { core.io { core.store.removeOld(Source.TIMELINE) } }) else null).toTypedArray()))
        add(look.card(look.label(t.t("The same trip is never counted twice. A backup of My Journeys can be restored with \"Choose a file\" too.",
            "אותה נסיעה לא נספרת פעמיים. גם גיבוי של המסעות שלי אפשר לשחזר עם \"בחירת קובץ\"."), 14f, 400, look.second)))
    }

    companion object {
        /** Android's file picker, then the file's trips. Says how it went. */
        fun pickFile(look: Look, core: Core) {
            val t = core.texts()
            val c = look.c
            core.kav.pickFile(arrayOf("application/json", "application/zip", "application/octet-stream", "text/plain")) { uri ->
                if (uri == null) return@pickFile
                core.adding(Source.TIMELINE) { told ->
                    val words = try {
                        val n = core.old.addFile(told) { c.applicationContext.contentResolver.openInputStream(android.net.Uri.parse(uri)) ?: throw OldTrips.BadFile() }
                        if (n > 0) t.t("Added ${t.trips(n)}", "נוספו ${t.trips(n)}") else t.t("No new trips in this file", "אין נסיעות חדשות בקובץ הזה")
                    } catch (e: Exception) {
                        core.kav.log("File: ${e.javaClass.simpleName}: ${e.message}")
                        t.t("This isn't a Timeline file or a backup from My Journeys", "זה לא קובץ של ציר הזמן או גיבוי של המסעות שלי")
                    } catch (e: OutOfMemoryError) { t.t("This file is too big to read", "הקובץ גדול מדי לקריאה") }
                    core.ui { Share.say(c, words) }
                }
            }
        }
    }
}

/** Which past searches were trips. None is ticked: most were only looked up, and only the rider knows. */
internal class PickPage(look: Look, private val core: Core, private val list: List<Trip>, private val on: HashSet<String> = HashSet()) : Full(look) {
    private val t = look.t
    override val again = { l: Look -> PickPage(l, core, list, on).open() }
    private var go: FrameLayout = FrameLayout(look.c)

    fun open() {
        val all = LinearLayout(look.c).apply { orientation = LinearLayout.VERTICAL }
        val rows = look.column()
        rows.addView(look.label(t.t("These are searches, not trips. Tick only the ones you really took.", "אלה חיפושים, לא נסיעות. סמנו רק את אלה שבאמת נסעתם."), 16f, 600), LinearLayout.LayoutParams(FILL, WRAP).apply { bottomMargin = px(8f) })
        rows.addView(look.rows(list.map { x ->
            val tick = FrameLayout(look.c)
            val row = look.row().apply {
                setPadding(px(16f), px(11f), px(16f), px(11f))
                addView(look.column(look.label(t.place(x.to), 16f, 600, lines = 1), look.gap(2f),
                    look.label(t.fullDay(x.day) + (if (x.from.name.isBlank() && x.from.town == 0) "" else " · " + t.t("from ", "מ") + t.iso(t.place(x.from))), 14f, 400, look.second, 1)), LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(tick, LinearLayout.LayoutParams(px(26f), px(26f)).apply { marginStart = px(12f) })
            }
            fun show() {
                val yes = x.id in on
                tick.removeAllViews()
                tick.background = if (yes) look.shape(look.accent, 8f) else look.shape(0, 8f).apply { setStroke(px(2f), look.third) }
                if (yes) tick.addView(Icon(look.c, Icon.CHECK, look.onAccent), FrameLayout.LayoutParams(px(18f), px(18f), Gravity.CENTER))
                row.isSelected = yes
                row.contentDescription = t.place(x.to) + ", " + t.fullDay(x.day) + ", " + if (yes) t.t("ticked", "מסומן") else t.t("not ticked", "לא מסומן")
            }
            look.tappable(row, null) { if (!on.remove(x.id)) on.add(x.id); show(); button() }
            show()
            row
        }))
        val scroll = android.widget.ScrollView(look.c).apply { isVerticalScrollBarEnabled = false; setPadding(0, 0, 0, px(16f)); clipToPadding = false; addView(rows) }
        all.addView(scroll, LinearLayout.LayoutParams(FILL, 0, 1f))
        all.addView(go, LinearLayout.LayoutParams(FILL, WRAP))
        all.setPadding(px(16f), px(4f), px(16f), 0)
        button()
        page(t.t("Which did you take?", "באילו נסעתם?"), all, scroll = false)
    }

    private fun button() {
        go.removeAllViews()
        val b = look.button(if (on.isEmpty()) t.t("None chosen", "לא נבחרו נסיעות") else t.t("Add ${t.trips(on.size)}", "הוספת ${t.trips(on.size)}")) {
            if (on.isNotEmpty()) { val chosen = list.filter { it.id in on }; core.io { core.store.addOld(chosen) }; dismiss() }
        }
        b.alpha = if (on.isEmpty()) .4f else 1f
        go.addView(b, FrameLayout.LayoutParams(FILL, WRAP))
        go.setPadding(0, px(10f), 0, bottom + px(14f))
    }
}
