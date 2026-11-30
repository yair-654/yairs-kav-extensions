package yair.rush

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kav.kavapp.api.Kav

/**
 * Rush's own part of its settings page, under Kav's settings: the default speeds right under them, then the safety note
 * in a card of Kav's, always there, then what Rush can and can't do. Made of Kav's components and colours only.
 */
internal class SafetyView(private val kav: Kav, private val texts: Texts) {
    fun create(c: Context): View {
        val ui = kav.ui()
        fun px(name: String) = (ui.dp(name) * c.resources.displayMetrics.density).toInt()
        fun text(t: String, colour: String, style: String, top: String? = null) = TextView(c).apply {
            text = t
            setTextColor(ui.color(colour))
            textSize = ui.textSize(style)
            if (top != null) setPaddingRelative(0, px(top), 0, 0)
        }
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        box.addView(text(texts.defaults, "textSecondary", "caption"))

        val note = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        note.addView(ui.row(c, "warning", texts.beforeYouRush, null, null))
        note.addView(text(texts.safety, "text", "subhead", top = "gap1"))
        box.addView(ui.card(c, note), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = px("gap4") })

        box.addView(text(texts.worksOnly, "textSecondary", "caption", top = "gap4"))
        box.addView(text(texts.needsFollow, "textSecondary", "caption", top = "gap2"))
        return box
    }
}
