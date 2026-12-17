package il.yair.weather

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import il.yair.weather.IMS.Kind
import il.yair.weather.WeatherExtension.KindConfig

/**
 * The extension's own settings view, under the settings Kav draws (units, rain threshold, map icons), laid out as Kav
 * lays out its own: cards of rows with a hairline between them, each section under Kav's header.
 *  - "To make everything work", only while the map icons are on and Kav's "Follow your trips" switch on this page, which
 *    they need in navigation, is off. Kav doesn't tell an extension when the rider taps its switches, so this looks again
 *    every second while the page shows.
 *  - The twelve conditions, each with a ≡ handle to drag it up or down and a switch. The list is built once; a switch or
 *    a drag changes only that row, and saving happens off the main thread, so nothing jumps or stutters. TalkBack users
 *    move a condition with the handle's "Move up" / "Move down" actions instead of dragging.
 *  - "How it works", at the bottom.
 */
class SettingsScreen(private val ext: WeatherExtension, private val c: Context) {

    private fun t(en: String, he: String) = ext.t(en, he)
    private val ui = ext.kav.ui()
    private lateinit var list: LinearLayout

    companion object {
        private val ACTION_UP = View.generateViewId()
        private val ACTION_DOWN = View.generateViewId()
    }

    private val needs = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    private var needsShown: Boolean? = null

    fun view(): View {
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        ext.direct(box)
        val wide = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        fun section(v: View) = box.addView(v, LinearLayout.LayoutParams(wide).apply { topMargin = ext.pxOf(ui.dp("gap5")) })
        box.addView(needs, wide)
        fillNeeds()
        val tick = object : Runnable {
            override fun run() {
                if (!box.isAttachedToWindow) return
                fillNeeds()
                box.postDelayed(this, 1000)
            }
        }
        box.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { fillNeeds(); box.removeCallbacks(tick); box.postDelayed(tick, 1000) }
            override fun onViewDetachedFromWindow(v: View) { box.removeCallbacks(tick) }
        })

        box.addView(ui.header(c, t("What to warn about first", "על מה להזהיר קודם")), wide)
        list = ext.rowsCard(c, emptyList()).apply {
            showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
            dividerDrawable = GradientDrawable().apply { setColor(ui.color("separator")); setSize(0, ext.pxOf(0.5f).coerceAtLeast(1)) }
            dividerPadding = ext.pxOf(ui.dp("gap4"))
        }
        fillList()
        box.addView(list, wide)
        box.addView(ui.button(c, t("Reset to default order", "איפוס לסדר ברירת המחדל"), false) {
            ext.saveKinds(KindConfig(IMS.DEFAULT_ORDER, ext.kinds.enabled))
            fillList()
        }, LinearLayout.LayoutParams(wide).apply { topMargin = ext.pxOf(ui.dp("gap3")) })

        section(ui.header(c, t("How it works", "איך זה עובד")))
        box.addView(ext.rowsCard(c, listOf(
            ui.row(c, "list", t("What to warn about first", "על מה להזהיר קודם"),
                t("Search results name the first of these expected on your trip. Drag to reorder.",
                    "בתוצאות החיפוש יוזכר הראשון מאלה שצפוי בנסיעה. גררו כדי לשנות את הסדר."), null),
            ui.row(c, "info", t("IMS decides", "השירות המטאורולוגי קובע"),
                t("A condition shows only when IMS forecasts it.", "כל תנאי מוצג רק כשהשירות המטאורולוגי חוזה אותו."), null))), wide)
        return box
    }

    private fun fillNeeds() {
        val needed = ext.units.mapIcons && !ext.followOn()
        if (needsShown == needed) return
        needsShown = needed
        needs.removeAllViews()
        needs.setPadding(0, 0, 0, if (needed) ext.pxOf(ui.dp("gap5")) else 0)
        if (!needed) return
        needs.addView(ui.header(c, t("To make everything work", "כדי שהכול יעבוד")))
        needs.addView(ext.rowsCard(c, listOf(ui.row(c, "map", t("Follow your trips", "מעקב אחרי הנסיעות שלכם"),
            t("Needed to show the weather on the map during your trip.", "נדרש כדי להציג את מזג האוויר במפה בזמן הנסיעה."), null))))
    }

    private fun fillList() {
        list.removeAllViews()
        for (id in ext.kinds.order) list.addView(row(id), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun label(id: String): String = Kind.of(id)?.let { ext.kindLabel(it) } ?: id

    private fun row(id: String): View {
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ext.pxOf(52f)
            tag = id
        }
        val handle = TextView(c).apply {
            text = "≡"
            gravity = Gravity.CENTER
            setTextColor(ui.color("textTertiary"))
            textSize = ui.textSize("title")
            typeface = ext.newKav.font(c, 600)
            isFocusable = true
            contentDescription = t("Reorder ${label(id)}", "שינוי המיקום של ${label(id)}")
        }
        handle.setOnTouchListener(Drag(row))
        handle.accessibilityDelegate = MoveActions(row, id)
        row.addView(handle, LinearLayout.LayoutParams(ext.pxOf(44f), ViewGroup.LayoutParams.MATCH_PARENT))
        row.addView(ui.switchRow(c, label(id), null, ext.kinds.isEnabled(id)) { now -> toggle(id, now) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return row
    }

    private fun toggle(id: String, on: Boolean) {
        val cfg = ext.kinds
        val enabled = cfg.enabled.toMutableSet()
        if (on) enabled.add(id) else enabled.remove(id)
        ext.saveKinds(KindConfig(cfg.order, enabled))
    }

    private fun currentOrder(): List<String> = (0 until list.childCount).mapNotNull { list.getChildAt(it).tag as? String }

    private fun saveOrder() {
        val order = currentOrder()
        if (order != ext.kinds.order) ext.saveKinds(KindConfig(order, ext.kinds.enabled))
    }

    /** Moves a row one place, for TalkBack, and says where it landed. */
    private fun move(row: View, id: String, delta: Int): Boolean {
        val i = list.indexOfChild(row)
        val to = i + delta
        if (i < 0 || to < 0 || to >= list.childCount) return false
        list.removeView(row)
        list.addView(row, to)
        saveOrder()
        // Deprecated in Android 16 in favour of live regions, but still the one way to say where a row moved to.
        @Suppress("DEPRECATION")
        row.announceForAccessibility(t("${label(id)}, position ${to + 1} of ${list.childCount}", "${label(id)}, מקום ${to + 1} מתוך ${list.childCount}"))
        return true
    }

    private inner class MoveActions(private val row: View, private val id: String) : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            val i = list.indexOfChild(row)
            if (i > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction(ACTION_UP, t("Move ${label(id)} up", "העברת ${label(id)} למעלה")))
            if (i in 0 until list.childCount - 1) info.addAction(AccessibilityNodeInfo.AccessibilityAction(ACTION_DOWN, t("Move ${label(id)} down", "העברת ${label(id)} למטה")))
        }

        override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean = when (action) {
            ACTION_UP -> move(row, id, -1)
            ACTION_DOWN -> move(row, id, +1)
            else -> super.performAccessibilityAction(host, action, args)
        }
    }

    /**
     * Dragging by the handle. The dragged row follows the finger (translationY); when it passes half of a neighbour,
     * the neighbour is moved to its other side, so the dragged row itself is never taken out of the layout mid-gesture
     * (that would cancel the touch).
     */
    private inner class Drag(private val row: View) : View.OnTouchListener {
        private var startY = 0f

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startY = e.rawY - row.translationY
                    row.animate().cancel()
                    list.requestDisallowInterceptTouchEvent(true)
                    row.background = GradientDrawable().apply {
                        cornerRadius = ui.dp("rTile") * c.resources.displayMetrics.density
                        setColor(ui.color("surfaceRaised"))
                    }
                    row.elevation = ext.pxOf(6f).toFloat()
                    row.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    var dy = e.rawY - startY
                    val i = list.indexOfChild(row)
                    if (dy > 0 && i < list.childCount - 1) {
                        val next = list.getChildAt(i + 1)
                        if (dy > next.height / 2f) {
                            list.removeView(next)
                            list.addView(next, i)
                            startY += next.height
                            dy -= next.height
                            row.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                    } else if (dy < 0 && i > 0) {
                        val prev = list.getChildAt(i - 1)
                        if (-dy > prev.height / 2f) {
                            list.removeView(prev)
                            list.addView(prev, i)
                            startY -= prev.height
                            dy += prev.height
                            row.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                    }
                    row.translationY = dy
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    list.requestDisallowInterceptTouchEvent(false)
                    row.animate().translationY(0f).setDuration(150).withEndAction {
                        row.elevation = 0f
                        row.background = null
                    }.start()
                    saveOrder()
                    return true
                }
            }
            return false
        }
    }
}
