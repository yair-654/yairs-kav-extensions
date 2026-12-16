package yair.myjourneys

import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout

/** The card on Kav's Home: this month so far, and around the end of a month or a year, its recap on top. */
internal class HomeCard(private val look: Look, private val core: Core) : FrameLayout(look.c) {
    private val t = look.t
    private val refresh: () -> Unit = { core.ui { if (isAttachedToWindow) load() } }

    init { layoutDirection = if (look.rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR; load() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); core.store.onChange(refresh) }
    override fun onDetachedFromWindow() { core.store.removeListener(refresh); super.onDetachedFromWindow() }

    private fun load() {
        val month = Period.of(Period.Kind.MONTH, core.today())
        val top = core.featured()
        val off = core.followOn() == false
        val a = core.ready(month); val b = top?.let(core::ready)
        fun show(a: Ready, b: Ready?) = draw(a.s, b?.s?.takeIf { it.trips.size >= Recap.LEAST }, a.all.isEmpty(), off)
        if (a != null && (top == null || b != null)) show(a, b)
        else core.io { val x = core.prepare(month); val y = top?.let(core::prepare); core.ui { show(x, y) } }
    }

    private fun draw(s: Stats, top: Stats?, nothing: Boolean, off: Boolean) {
        removeAllViews()
        // Kav already draws the card and the extension's name on it.
        val col = look.column().apply { setPadding(look.px(16f), look.px(4f), look.px(16f), look.px(16f)) }
        if (off) {
            // Nothing is saved without Kav's switch: the same message as on the page, short.
            col.addView(look.label(t.t("Turn on \"Follow your trips\" to save them here.", "הפעילו את \"מעקב אחרי הנסיעות שלכם\" כדי לשמור אותן כאן."), 16f, 600))
            col.addView(look.button(t.t("Turn it on", "להפעלה")) { core.openExtensions(look.c) }, LinearLayout.LayoutParams(FILL, WRAP).apply { topMargin = look.px(12f); bottomMargin = look.px(if (nothing) 0f else 14f) })
            if (nothing) { addView(col, LayoutParams(FILL, WRAP)); return }
        }
        if (top != null) {
            val b = RecapBanner(look, Recap.title(t, top.period, core.today()), if (top.period.over(core.today())) t.t("Play the recap", "לצפייה בסיכום") else t.t("Play it so far", "הסיכום עד עכשיו"), 128f)
            look.tappable(b, null, b.say) { core.play(look, top.period) }
            col.addView(b)
        }
        if (!s.empty) {
            val words = look.column(look.label(t.month(s.period.start), 14f, 600, look.second), look.gap(2f),
                look.label(if (s.metres > 0) t.km(s.metres) else t.trips(s.trips.size), 26f, 800),
                look.label(listOfNotNull(if (s.metres > 0) t.trips(s.trips.size) else null, if (s.rideS > 0) t.length(s.rideS) else null).joinToString(" · "), 14f, 400, look.second))
            val row = look.row()
            row.addView(words, LinearLayout.LayoutParams(0, WRAP, 1f))
            if (RouteMap.worth(s.trips)) row.addView(RouteMap(look, s.trips, small = true).apply {
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() { override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, look.dp(look.rTile)) }
            }, LinearLayout.LayoutParams(look.px(112f), look.px(84f)).apply { marginStart = look.px(12f) })
            if (s.trips.size >= Recap.LEAST) look.tappable(row, null, t.t("Play your month so far", "החודש שלכם עד עכשיו")) { core.play(look, s.period) }
            col.addView(row, LinearLayout.LayoutParams(FILL, WRAP).apply { if (top != null) topMargin = look.px(14f) })
        } else if (top == null) col.addView(look.label(if (nothing) t.t("Start a trip in Kav and your month begins here.", "התחילו נסיעה ב-Kav והחודש שלכם יתחיל כאן.") else t.t("No trips yet this month.", "עוד אין נסיעות החודש."), 15f, 400, look.second))
        if (!nothing) col.addView(look.button(t.t("Open Journeys", "פתיחת המסעות"), primary = false) { JourneysPage(look, core) }, LinearLayout.LayoutParams(FILL, WRAP).apply { topMargin = look.px(14f) })
        addView(col, LayoutParams(FILL, WRAP))
    }
}

/** Its part of its page in Settings › Extensions, of Kav's own components: what's still missing, old trips, a copy, and how it works. */
internal class SettingsView(private val look: Look, private val core: Core) : LinearLayout(look.c) {
    private val t = look.t
    private val ui = core.kav.ui()
    private val refresh: () -> Unit = { core.ui { if (isAttachedToWindow) load() } }

    init { orientation = VERTICAL; load() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); core.store.onChange(refresh) }
    override fun onDetachedFromWindow() { core.store.removeListener(refresh); super.onDetachedFromWindow() }

    private fun load() = core.io { val n = core.store.trips().size; core.ui { fill(n) } }

    private fun add(v: View, gap: Float = 0f) = addView(v, LayoutParams(FILL, WRAP).apply { topMargin = look.px(gap) })

    private fun fill(n: Int) {
        removeAllViews()
        val c = look.c
        if (core.followOn() == false) add(look.rows(listOf(ui.row(c, "info", t.t("Turn on \"Follow your trips\"", "הפעילו את \"מעקב אחרי הנסיעות שלכם\""),
            t.t("The switch is on this page. Without it, My Journeys can't save your trips.", "המתג נמצא בעמוד הזה. בלעדיו, המסעות שלי לא יכול לשמור את הנסיעות שלכם."), null))))
        add(look.button(t.t("Open Journeys", "פתיחת המסעות")) { JourneysPage(look, core) }, 12f)
        add(ui.header(c, t.t("Your trips", "הנסיעות שלכם")), 8f)
        add(look.rows(listOfNotNull(
            ui.row(c, "clock", t.t("Old trips", "נסיעות ישנות"), t.t("A rough estimate, from Kav's ride history, past searches or Google Timeline", "הערכה גסה, מהיסטוריית הנסיעות של Kav, מחיפושים קודמים או מציר הזמן של Google")) { OldPage(look, core).open() },
            if (n > 0) ui.row(c, "delete", t.t("Delete everything", "מחיקת הכול"), t.trips(n)) {
                ui.dialog(c.activity() ?: c, t.t("Delete all your trips?", "למחוק את כל הנסיעות?"), t.t("Every trip in My Journeys is deleted from this phone. This can't be undone.", "כל הנסיעות במסעות שלי יימחקו מהטלפון הזה. אי אפשר לבטל את זה."), t.t("Delete", "מחיקה")) { core.io { core.store.wipe() } }
            } else null,
        )))
        add(ui.header(c, t.t("Backup and restore", "גיבוי ושחזור")), 12f)
        add(look.rows(listOfNotNull(
            if (n > 0) ui.row(c, "check", t.t("Back up", "גיבוי"), t.t("Saves all your trips to a file in Downloads", "שומר את כל הנסיעות לקובץ בהורדות")) { Share.copy(c, core) } else null,
            ui.row(c, "plus", t.t("Restore", "שחזור"), t.t("Adds the trips from a backup file. Nothing you have is deleted", "מוסיף את הנסיעות מקובץ גיבוי. שום דבר קיים לא נמחק")) { OldPage.pickFile(look, core) },
            ui.row(c, "info", t.t("Kav's own backup doesn't include these trips", "הגיבוי של Kav לא כולל את הנסיעות האלה"), t.t("Back up here too before you change phones or delete Kav.", "גבו גם כאן לפני שמחליפים טלפון או מוחקים את Kav."), null),
        )))
        add(ui.header(c, t.t("How it works", "איך זה עובד")), 12f)
        add(look.rows(listOf(
            ui.row(c, "map", t.t("New trips", "נסיעות חדשות"), t.t("Tap Start on a trip in Kav, and it's saved as you ride. A trip you don't Start isn't counted.", "לחצו על התחלה בנסיעה ב-Kav, והיא נשמרת תוך כדי. נסיעה שלא התחלתם לא נספרת."), null),
            ui.row(c, "calendar", t.t("Recaps", "סיכומים"), t.t("For any week, month or year, on its page or tab. A month's is ready on the 1st, a year's on January 1.", "לכל שבוע, חודש או שנה, בעמוד או בלשונית שלו. סיכום החודש מוכן ב-1 לחודש, וסיכום השנה ב-1 בינואר."), null),
            ui.row(c, "info", t.t("Your location", "המיקום שלכם"), t.t("Only during a trip you Started, from the location Kav already finds, to check you were really on board. It's not saved, and uses no extra battery.", "רק במהלך נסיעה שהתחלתם, מהמיקום ש-Kav כבר מוצאת, כדי לבדוק שבאמת הייתם בנסיעה. הוא לא נשמר ולא צורך עוד סוללה."), null),
            ui.row(c, "heart", t.t("Sharing", "שיתוף"), t.t("Shared pictures name towns only, never your stops or addresses, and the map leaves out the ends of each trip.", "בתמונות לשיתוף יש רק שמות יישובים, אף פעם לא תחנות או כתובות, והמפה משמיטה את הקצוות של כל נסיעה."), null),
            ui.row(c, "info", t.t("Only on this phone", "רק בטלפון הזה"), t.t("Your trips aren't sent anywhere. Only rides you paid for, if you add them, are checked with Kav's planner, like a search.", "הנסיעות שלכם לא נשלחות לשום מקום. רק נסיעות ששילמתם עליהן, אם תוסיפו אותן, נבדקות מול המתכנן של Kav, כמו חיפוש."), null),
        )))
        add(ui.header(c, t.t("Music in recaps", "המוזיקה בסיכומים")), 12f)
        add(look.rows(Song.TRACKS.map { s -> ui.row(c, "heart", t.t("\"${s.title}\" by ${s.by}", "${t.iso("\"${s.title}\"")} מאת ${t.iso(s.by)}"), t.t("Shortened. Tap for the original", "בגרסה מקוצרת. לחצו למקור")) { Share.link(c, s.link) } } +
            ui.row(c, "info", t.t("License: CC BY 4.0", "רישיון: ${t.iso("CC BY 4.0")}"), null) { Share.link(c, Song.LICENSE) }))
    }
}
