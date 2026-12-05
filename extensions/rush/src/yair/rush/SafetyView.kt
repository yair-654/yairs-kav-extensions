package yair.rush

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kav.kavapp.api.Kav

/**
 * Rush's own part of its settings page, under Kav's settings, in Kav's cards: "To make everything work" while
 * something Rush needs is off, "Before you rush" always, then "How it works", the defaults last. Made of Kav's
 * components and colours only.
 *
 * Kav doesn't tell an extension when the rider flips one of Kav's own switches on its page, so while the page is on
 * screen Rush looks once a second, and redraws that card only when something changed. It only reads.
 */
internal class SafetyView(private val kav: Kav, private val texts: Texts, private val settings: Settings, private val follow: Follow) {
    fun create(c: Context): View {
        val ui = kav.ui()
        fun px(name: String) = (ui.dp(name) * c.resources.displayMetrics.density).toInt()
        fun full() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        fun spaced(top: String) = full().apply { topMargin = px(top) }
        val page = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }

        // To make everything work: only what's missing.
        val missing = FrameLayout(c)
        page.addView(missing, full())
        var shown: Boolean? = null
        fun needs() = settings.betweenRides && !follow.allowed()
        fun draw(need: Boolean) {
            if (need == shown) return
            shown = need
            missing.removeAllViews()
            if (!need) return
            val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            box.addView(ui.header(c, texts.makeItWork))
            box.addView(ui.card(c, ui.row(c, "warning", texts.followOff, texts.followNeeded, null)), full())
            missing.addView(box, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = px("gap4") })
        }
        draw(needs())
        val main = Handler(Looper.getMainLooper())
        val look = object : Runnable {
            override fun run() {
                if (!page.isAttachedToWindow) return
                draw(needs())
                main.postDelayed(this, 1000)
            }
        }
        page.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { main.removeCallbacks(look); main.postDelayed(look, 1000) }
            override fun onViewDetachedFromWindow(v: View) { main.removeCallbacks(look) }
        })

        // Before you rush: always there.
        val note = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        note.addView(ui.row(c, "warning", texts.beforeYouRush, null, null))
        note.addView(TextView(c).apply {
            text = texts.safety
            setTextColor(ui.color("text"))
            textSize = ui.textSize("subhead")
            setPaddingRelative(0, px("gap1"), 0, 0)
        })
        page.addView(ui.card(c, note), full())

        // How it works, the defaults right under what Rush works only on.
        page.addView(ui.header(c, texts.howItWorks), spaced("gap4"))
        val how = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        how.addView(ui.row(c, "bus", texts.inResults, texts.inResultsText, null))
        how.addView(ui.row(c, "walk", texts.atTransfers, texts.atTransfersText, null))
        how.addView(ui.row(c, "info", texts.worksOnlyTitle, texts.worksOnly, null))
        how.addView(ui.row(c, "settings", texts.defaultsTitle, texts.defaults, null))
        page.addView(ui.card(c, how), full())
        return page
    }
}
