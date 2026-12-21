package yair.myjourneys

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * The first page: the one thing to know, that a trip has to be Started, learned by doing it once. "Got it" wakes up only
 * after the practice trip got where it was going. Seen once, a quiet page waits for the first trip.
 */
internal class FirstSteps(private val look: Look, private val core: Core) : LinearLayout(look.c) {
    private val t = look.t
    private var tried = false
    private var done: View? = null

    init { orientation = VERTICAL; fill(core.store.flag("seen") == "yes") }

    private fun add(v: View, gap: Float) = addView(v, LayoutParams(FILL, WRAP).apply { topMargin = look.px(gap) })

    private fun fill(seen: Boolean) {
        removeAllViews()
        if (seen) {
            addView(FirstRoute(look), LayoutParams(FILL, look.px(170f)))
            add(look.label(t.t("Ready for your first trip", "מוכנים לנסיעה הראשונה"), 24f, 700), 8f)
            add(look.label(t.t("Tap Start on a trip in Kav, and it'll be waiting for you here.", "לחצו על התחלה בנסיעה ב-Kav, והיא תחכה לכם כאן."), 16f, 400, look.second), 8f)
            add(look.button(t.t("Practice again", "תרגול נוסף"), primary = false) { tried = false; fill(false) }, 20f)
            return
        }
        add(look.label(t.t("Two steps and you're set", "שני צעדים ומתחילים"), 26f, 700), 8f)
        add(step(true, "1", t.t("Follow your trips is on", "המעקב אחרי הנסיעות פועל"), null), 16f)
        val number = FrameLayout(look.c)
        add(step(false, "2", t.t("Tap Start on every trip", "לחצו על התחלה בכל נסיעה"), t.t("That's what saves it. A trip you don't Start isn't saved. Try it now:", "ככה היא נשמרת. נסיעה שלא מתחילים לא נשמרת. נסו עכשיו:"), number, Practice(look) { ready(number) }), 12f)
        done = look.button(t.t("Got it", "הבנתי")) { if (tried) { core.store.setFlag("seen", "yes"); fill(true) } else nudge?.invoke() }.also { it.alpha = .35f; add(it, 20f) }
    }

    private var nudge: (() -> Unit)? = null

    private fun ready(number: FrameLayout) {
        tried = true
        mark(number, true, "2")
        done?.animate()?.alpha(1f)?.setDuration(250)?.start()
    }

    private fun mark(into: FrameLayout, ticked: Boolean, n: String) {
        into.removeAllViews()
        into.background = look.shape(if (ticked) look.accent else look.fillStrong, 16f)
        if (ticked) into.addView(Icon(look.c, Icon.CHECK, look.onAccent), FrameLayout.LayoutParams(look.px(18f), look.px(18f), Gravity.CENTER))
        else into.addView(look.label(n, 16f, 700).apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER }, FrameLayout.LayoutParams(FILL, WRAP, Gravity.CENTER))
    }

    private fun step(ticked: Boolean, n: String, title: String, text: String?, number: FrameLayout = FrameLayout(look.c), below: Practice? = null): View {
        mark(number, ticked, n)
        nudge = below?.let { b -> { b.nudge() } }
        return look.card(look.column().apply {
            addView(look.row().apply {
                addView(number, LinearLayout.LayoutParams(look.px(32f), look.px(32f)))
                addView(look.label(title, 18f, 700), LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = look.px(12f) })
            })
            text?.let { addView(look.label(it, 15f, 400, look.second), LinearLayout.LayoutParams(FILL, WRAP).apply { topMargin = look.px(10f) }) }
            below?.let { addView(it, LinearLayout.LayoutParams(FILL, WRAP).apply { topMargin = look.px(14f) }) }
        })
    }

    /** A little trip to Start: the bus goes, and the trip is saved. */
    private class Practice(private val look: Look, private val arrived: () -> Unit) : LinearLayout(look.c) {
        private val t = look.t
        /** Any line at all: nobody's in particular. */
        private val line = "${((1..99) - 29).random()}"
        private val road = Road(look)
        private val say = look.label(t.t("Home to the beach", "מהבית לים"), 16f, 700)
        private val start = look.button(t.t("Start", "התחלה")) { go() }
        private val ride = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2_600; interpolator = android.view.animation.AccelerateDecelerateInterpolator()
            addUpdateListener { road.at = it.animatedValue as Float; road.invalidate(); if (it.animatedFraction >= 1f) there() }
        }
        private var over = false

        init {
            orientation = VERTICAL
            background = look.shape(look.bg, look.rTile, look.edge)
            setPadding(look.px(14f), look.px(14f), look.px(14f), look.px(14f))
            addView(look.row(look.badge(line, Mode.BUS), say.apply { setPadding(look.px(10f), 0, look.px(10f), 0) }))
            addView(road, LayoutParams(FILL, look.px(56f)).apply { topMargin = look.px(8f) })
            addView(start, LayoutParams(FILL, WRAP).apply { topMargin = look.px(8f) })
        }

        private fun go() {
            if (over || ride.isRunning) return
            start.animate().alpha(0f).setDuration(200).withEndAction { start.visibility = View.GONE }.start()
            say.text = t.t("On the way…", "בדרך…")
            // With Android's animations off it ends at once, and says so all the same.
            ride.start()
        }

        private fun there() {
            if (over) return
            over = true
            say.text = t.t("Trip saved", "הנסיעה נשמרה")
            road.done = true; road.invalidate()
            arrived()
        }

        fun nudge() { if (!over) start.animate().scaleX(1.05f).scaleY(1.05f).setDuration(120).withEndAction { start.animate().scaleX(1f).scaleY(1f).setDuration(120).start() }.start() }
        override fun onDetachedFromWindow() { ride.cancel(); super.onDetachedFromWindow() }
    }

    private class Road(private val look: Look) : View(look.c) {
        var at = 0f
        var done = false
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(c: Canvas) {
            val d = look.dp(1f); val y = height / 2f; val a = 14 * d; val b = width - 14 * d
            fun x(v: Float) = if (look.rtl) width - v else v
            val now = a + (b - a) * at
            p.style = Paint.Style.STROKE; p.strokeWidth = 5 * d; p.strokeCap = Paint.Cap.ROUND
            p.color = look.fillStrong; c.drawLine(x(a), y, x(b), y, p)
            p.color = look.mode(Mode.BUS); if (at > 0) c.drawLine(x(a), y, x(now), y, p)
            for (e in listOf(a, b)) {
                p.style = Paint.Style.FILL; p.color = look.bg; c.drawCircle(x(e), y, 9 * d, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 3.5f * d; p.color = look.text; c.drawCircle(x(e), y, 7.5f * d, p)
            }
            val r = 19 * d
            p.style = Paint.Style.FILL; p.color = if (done) look.accent else look.mode(Mode.BUS); c.drawCircle(x(now.coerceIn(r, width - r)), y, r, p)
            Icon.draw(c, if (done) Icon.CHECK else Icon.BUS, x(now.coerceIn(r, width - r)) - 11 * d, y - 11 * d, 22 * d, if (done) look.onAccent else -1)
        }
    }
}

/**
 * While there are fewer than five trips there isn't much to look back on, so this says what comes next: a little line of
 * five stops, one more reached with each trip.
 */
internal class FirstStops(look: Look, private val n: Int) : Chart(look, 34f) {
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onDraw(c: Canvas) {
        val y = height / 2f; val r = 8 * d
        val from = r + 4 * d; val step = (width - 2 * from) / (OF - 1)
        fun at(i: Float) = x(from + step * i)
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = 6 * d
        p.color = look.fillStrong; c.drawLine(at(0f), y, at(OF - 1f), y, p)
        if (n > 1) { p.color = look.mode(Mode.BUS); c.drawLine(at(0f), y, at((n - 1) * grown), y, p) }
        for (i in 0 until OF) {
            val there = i < n && i <= (n - 1) * grown
            p.style = Paint.Style.FILL; p.color = if (there) look.mode(Mode.BUS) else look.surface; c.drawCircle(at(i.toFloat()), y, r, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d; p.color = if (there) look.mode(Mode.BUS) else look.third; c.drawCircle(at(i.toFloat()), y, r, p)
            if (there) Icon.draw(c, Icon.CHECK, at(i.toFloat()) - 6 * d, y - 6 * d, 12 * d, 0xFFFFFFFF.toInt())
        }
    }

    companion object {
        const val OF = 5
        /**
         * n: trips Started this month. had: an earlier month already had a recap, so this one's isn't the first. before:
         * trips were Started before this month. A recap
         * is promised only as it really comes: once this month has Recap.LEAST trips; a title once it has five.
         */
        fun words(t: Texts, n: Int, had: Boolean = false, before: Boolean = had): Pair<String, String> {
            val left = Recap.LEAST - n
            val next = when {
                left == 1 -> if (had) t.t("1 more trip to this month's recap", "עוד נסיעה אחת והסיכום של החודש מוכן") else t.t("1 more trip to your first recap", "עוד נסיעה אחת והסיכום הראשון מוכן")
                left > 1 -> if (had) t.t("$left more trips to this month's recap", "עוד $left נסיעות והסיכום של החודש מוכן") else t.t("$left more trips to your first recap", "עוד $left נסיעות והסיכום הראשון מוכן")
                n == OF - 1 -> t.t("Your next trip reveals your title", "בנסיעה הבאה תגלו מה התואר שלכם")
                else -> (OF - n).let { k -> t.t("$k more trips to find out your title", "עוד $k נסיעות ותגלו מה התואר שלכם") }
            }
            val lead = when {
                n <= 0 -> t.t("A new month has begun.", "חודש חדש התחיל.")
                n == 1 -> if (before) t.t("The month is under way.", "החודש יצא לדרך.") else t.t("Your story has started.", "הסיפור שלכם התחיל.")
                left > 0 -> t.t("Almost there.", "כמעט שם.")
                n == Recap.LEAST -> if (had) t.t("This month's recap is ready!", "הסיכום של החודש מוכן!") else t.t("Your first recap is ready!", "הסיכום הראשון מוכן!")
                else -> t.t("One more stop.", "עוד תחנה אחת.")
            }
            return lead to next
        }
        fun card(look: Look, n: Int, had: Boolean = false, before: Boolean = had): View = words(look.t, n, had, before).let { (lead, next) -> look.card(look.column(
            look.label(lead, 18f, 700), look.gap(2f), look.label(next, 15f, 400, look.second), look.gap(12f), FirstStops(look, n))) }
    }
}
