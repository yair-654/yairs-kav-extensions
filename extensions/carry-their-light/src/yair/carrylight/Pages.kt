package yair.carrylight

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import kav.kavapp.api.Kav
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * The extension's own views: its section under the settings Kav draws (where heroes show, Yom HaZikaron and Drishat
 * Shalom), Heroes you met (opened from its page in Settings › Extensions), and Read about a hero (from the widget).
 */
internal class Pages(
    private val kav: Kav,
    private val store: Store,
    private val picker: Picker,
    private val story: Story,
    private val lang: Lang,
    private val follow: Follow,
) {
    private val ui get() = kav.ui()

    /**
     * The hero the Read about a hero page shows, until its story closes (or 10 minutes pass): the same one if Kav makes
     * the page again.
     */
    private var reading: Pair<String, Long>? = null

    /**
     * Under the settings Kav draws, in Kav's own pieces: where heroes show, the Yom HaZikaron rule, and Drishat Shalom,
     * which opens its credit, Visit and Add a sticker in a sheet.
     */
    fun settings(c: Context): View {
        val t = lang.texts
        val needs = column(c)
        return column(c).apply {
            addFill(needs)
            addFill(ui.header(c, t.whereTitle))
            addFill(rows(c, t.wherePoints.map { (icon, title, text) -> ui.row(c, icon, title, text, null) }))
            addView(View(c), LinearLayout.LayoutParams(1, ui.px(c, "gap4")))
            addFill(rows(c, listOf(ui.row(c, "info", t.drishatShalom, null) { ui.sheet(c, t.drishatShalom, drishatShalom(c)) })))
            showNeeds(c, needs)
        }
    }

    /**
     * "To make everything work": a card asking for Follow your trips, only while it's off. Checked again every second
     * while the page is open, so it goes as soon as the rider turns the switch on above it.
     */
    private fun showNeeds(c: Context, box: LinearLayout) {
        var shown: Boolean? = null
        fun fill() {
            val off = !follow.on
            if (off == shown) return
            shown = off
            box.removeAllViews()
            if (!off) return
            val t = lang.texts
            box.addFill(ui.header(c, t.needsTitle))
            box.addFill(rows(c, listOf(ui.row(c, "map", t.followTitle, t.followText, null))))
            box.addView(View(c), LinearLayout.LayoutParams(1, ui.px(c, "gap4")))
        }
        val tick = object : Runnable {
            override fun run() {
                if (!box.isAttachedToWindow) return
                fill()
                box.postDelayed(this, 1000)
            }
        }
        fill()
        box.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                fill()
                box.postDelayed(tick, 1000)
            }
            override fun onViewDetachedFromWindow(v: View) {
                box.removeCallbacks(tick)
            }
        })
    }

    /** Drishat Shalom's sheet: the credit and their site, and a sticker the rider saw, added there in the browser. */
    private fun drishatShalom(c: Context): View {
        val t = lang.texts
        val he = lang.story
        val gap = ui.px(c, "gap3")
        return column(c).apply {
            addFill(paragraph(c, t.credit))
            addFill(ui.button(c, t.visitSite, false) { openOutside(c, Site.home(he)) })
            addView(View(c), LinearLayout.LayoutParams(1, gap))
            addFill(ui.header(c, t.sawSticker))
            addFill(paragraph(c, t.addStickerText))
            addFill(ui.button(c, t.addSticker, true) { openOutside(c, Site.addPage(he)) })
        }
    }

    /** Rows on one card, as Kav's own: its surface and corner, a hairline round it, and one between the rows from
     *  where their text starts. */
    private fun rows(c: Context, rows: List<View>): View {
        val hairline = c.dpx(0.5f).coerceAtLeast(1)
        val box = column(c).apply {
            background = GradientDrawable().apply {
                setColor(ui.color("surface"))
                cornerRadius = ui.px(c, "rCard").toFloat()
                setStroke(hairline, ui.color("separator"))
            }
            clipToOutline = true
        }
        rows.forEachIndexed { i, row ->
            if (i > 0) box.addView(View(c).apply { setBackgroundColor(ui.color("separator")) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, hairline).apply { marginStart = ui.px(c, "gap4") })
            box.addFill(row)
        }
        return box
    }

    /** A hero met: Kav's row (icon, name, their words) with the day they were met at its end. A tap opens the story. */
    private fun metRow(c: Context, icon: String, m: Store.Met, he: Boolean, t: Texts): View {
        val open = Runnable { story.show(c, m.id) }
        return row(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            addWeighted(ui.row(c, icon, m.title.of(he), quoted(m.quote.of(he)), open))
            addView(ui.text(c, metOn(m.at, t), "caption", "textTertiary").apply {
                setPaddingRelative(0, 0, ui.px(c, "gap4"), 0)
                setOnClickListener { open.run() }
            })
        }
    }

    /** Today, Yesterday, or the day in the phone's own short form for Kav's language (with the year when it isn't this one). */
    private fun metOn(at: Long, t: Texts): String {
        val day = Calendar.getInstance().apply { timeInMillis = at }
        val now = Calendar.getInstance()
        fun same(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
        if (same(day, now)) return t.today
        if (same(day, (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) })) return t.yesterday
        val locale = if (lang.ui) Locale("he") else Locale.ENGLISH
        val skeleton = if (day.get(Calendar.YEAR) == now.get(Calendar.YEAR)) "dMMM" else "dMMMy"
        return SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(day.time)
    }

    private fun paragraph(c: Context, s: String) = ui.text(c, s).apply {
        val g = ui.px(c, "gap3")
        setPadding(0, g / 2, 0, g)
    }

    /** Read about a hero, from the widget: its hero (args {"hero"}), else the next one waiting. They're then met. */
    fun read(c: Context, args: String): View {
        val id = try { JSONObject(args).str("hero") } catch (e: Exception) { null }
            ?: reading?.takeIf { System.currentTimeMillis() - it.second < 10 * 60_000L }?.first
        val frame = FrameLayout(c)
        fun load() {
            frame.removeAllViews()
            frame.addView(ProgressBar(c), FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            picker.now(id) { s ->
                frame.removeAllViews()
                if (s == null) {
                    frame.addView(offline(c) { load() }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
                    return@now
                }
                reading = s.id to System.currentTimeMillis()
                // Over the whole screen; under Kav's header only when it can't be.
                if (!story.read(c, s) { reading = null }) {
                    store.open(s, spot = null)
                    picker.ensure(force = true)
                    frame.addView(story.page(c, s.id, onBack = null), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
            }
        }
        load()
        return frame
    }

    private fun offline(c: Context, retry: () -> Unit): View = column(c).apply {
        gravity = Gravity.CENTER
        val g = ui.px(c, "gap6")
        setPadding(g, g, g, g)
        addFill(ui.text(c, lang.texts.noConnection, "body", "textSecondary").apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, ui.px(c, "gap4"))
        })
        addFill(ui.button(c, lang.texts.tryAgain, false) { retry() })
    }

    /** Heroes you met: Read about a hero, the saved ones first, a small search, and Clear the list. A tap opens the
     *  hero's story. */
    fun met(c: Context): View = MetList(c)

    private inner class MetList(c: Context) : ScrollView(c) {
        private val list = column(c)
        private val rows = column(c)
        private var query = ""
        private var field: View? = null
        private var loading = false
        /** The list as it was last drawn: drawn again only when the heroes met change, so a search being typed stays. */
        private var drawn: String? = null
        private val changed: () -> Unit = { main.post { if (isAttachedToWindow) fill() } }

        init {
            addView(list)
            fill()
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            store.onChange(changed)
            fill()
        }

        override fun onDetachedFromWindow() {
            store.removeListener(changed)
            super.onDetachedFromWindow()
        }

        private fun fill(force: Boolean = false) {
            val all = store.met()
            val now = all.joinToString { "${it.id}${it.saved}" }
            if (!force && now == drawn) return
            drawn = now

            val c = context
            val t = lang.texts
            list.removeAllViews()
            val g = ui.px(c, "gap4")
            // Kav's page already keeps its sides clear.
            list.setPadding(0, ui.px(c, "gap2"), 0, g)
            if (all.isEmpty()) {
                list.addFill(ui.button(c, t.readHero, true) { readNow(c) })
                list.addFill(ui.text(c, t.empty, "body", "textSecondary").apply { setPadding(0, g, 0, g) })
                return
            }

            // A name, in Hebrew or English. The field stays as it is while the list under it changes.
            if (field == null) field = ui.textField(c, query, t.search, false, "search") { q -> query = q; showRows(store.met()) }
            (field?.parent as? ViewGroup)?.removeView(field)
            list.addFill(field!!)
            list.addView(View(c), LinearLayout.LayoutParams(1, ui.px(c, "gap3")))
            list.addFill(ui.button(c, t.readHero, true) { readNow(c) })
            list.addFill(ui.text(c, t.metCount(all.size, all.count { it.saved }), "subhead", "textSecondary").apply {
                setPadding(0, ui.px(c, "gap3"), 0, 0)
            })
            list.addFill(rows)
            showRows(all)

            list.addView(View(c), LinearLayout.LayoutParams(1, g))
            list.addFill(ui.text(c, t.clear, "body", "critical").apply {
                gravity = Gravity.CENTER
                val p = ui.px(c, "gap3")
                setPadding(p, p, p, p)
                isClickable = true
                isFocusable = true
                setOnClickListener { ui.dialog(c, t.clear, t.clearText, t.clearConfirm) { store.clearMet() } }
            })
        }

        /** A new hero over the screen, one the trip under way doesn't show; without a connection, say so. */
        private fun readNow(c: Context) {
            if (loading) return
            loading = true
            picker.now(null) { s ->
                loading = false
                if (s != null) story.open(c, s, spot = null)
                else ui.dialog(c, lang.texts.readHero, lang.texts.noConnection, lang.texts.tryAgain) { readNow(c) }
            }
        }

        private fun showRows(all: List<Store.Met>) {
            val box = rows
            val c = context
            val t = lang.texts
            val he = lang.story
            box.removeAllViews()
            val q = query.trim().lowercase()
            val shown = if (q.isEmpty()) all else all.filter { q in it.title.he.lowercase() || q in it.title.en.lowercase() }
            if (shown.isEmpty()) {
                box.addFill(ui.text(c, t.noMatch, "body", "textSecondary").apply { setPadding(0, ui.px(c, "gap4"), 0, 0) })
                return
            }
            fun section(title: String, heroes: List<Store.Met>, icon: String) {
                if (heroes.isEmpty()) return
                box.addFill(ui.header(c, title))
                box.addFill(rows(c, heroes.map { m -> metRow(c, icon, m, he, t) }))
            }
            section(t.savedHeroes, shown.filter { it.saved }, "star")
            section(t.everyone, shown.filter { !it.saved }, "heart")
        }
    }
}
