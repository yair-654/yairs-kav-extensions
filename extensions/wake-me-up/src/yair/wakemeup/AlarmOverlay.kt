package yair.wakemeup

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Kav's part "screen.overlay": over the whole of Kav's screen. It draws nothing and takes no touch until an alarm
 * rings. Then it fills the screen, flashing and holding every touch and Back until you stop it, or, with "Fill the
 * whole screen" off, it's a card at the bottom and the rest of Kav works under it.
 */
class AlarmOverlay(context: Context, private val core: Core) : FrameLayout(context) {
    private val ui = core.kav.ui()
    private val density = context.resources.displayMetrics.density
    private var state = "-"
    private var bright = false
    private val listener: () -> Unit = { render() }
    private var card: View? = null
    private var scroll: ScrollView? = null
    private var lift = 0
    private val visible = android.graphics.Rect()
    private val where = IntArray(2)

    // The keyboard: how much of this view it covers. The window doesn't make room, so the alarm moves itself.
    private val keyboard = android.view.ViewTreeObserver.OnGlobalLayoutListener {
        getWindowVisibleDisplayFrame(visible)
        getLocationOnScreen(where)
        val covered = (where[1] + height - visible.bottom).coerceAtLeast(0)
        val now = if (covered > px(120f)) covered else 0
        if (now != lift) { lift = now; place() }
    }

    private val red: Int get() = ui.color("critical").takeIf { it != 0 } ?: RED

    private val flash = object : Runnable {
        override fun run() {
            if (core.ringer.current == null || !core.prefs.takeover) return
            bright = !bright
            setBackgroundColor(if (bright) red else Color.BLACK)
            postDelayed(this, FLASH_MS)
        }
    }

    // Kav can't vibrate by itself, but a view in front can give haptic feedback: buzz while the alarm shows.
    private val buzz = object : Runnable {
        override fun run() {
            if (core.ringer.current == null || !core.prefs.vibrate) return
            if (hasWindowFocus()) {
                @Suppress("DEPRECATION")
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)
            }
            postDelayed(this, BUZZ_MS)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        core.ringer.addListener(listener)
        viewTreeObserver.addOnGlobalLayoutListener(keyboard)
        core.ringer.overlayShown(this)
        state = "-"
        render()
    }

    override fun onDetachedFromWindow() {
        core.ringer.removeListener(listener)
        viewTreeObserver.removeOnGlobalLayoutListener(keyboard)
        core.ringer.overlayGone(this)
        removeCallbacks(flash)
        removeCallbacks(buzz)
        super.onDetachedFromWindow()
    }

    private fun render() {
        // Only the newest overlay draws the alarm (Kav may keep another one behind a page): never two at once.
        val r = if (core.ringer.isNewest(this)) core.ringer.current else null
        val p = core.prefs
        val now = if (r == null) "" else "${System.identityHashCode(r)}|${p.takeover}|${p.stopWith}|${p.vibrate}|${core.kav.locale()}"
        if (now == state) return
        state = now
        removeCallbacks(flash)
        removeCallbacks(buzz)
        // The number's keyboard closes with the alarm, whichever way it stopped.
        findEdit(this)?.let { f ->
            context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(f.windowToken, 0)
            f.clearFocus()
        }
        removeAllViews()
        card = null
        scroll = null

        if (r == null) {
            background = null
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
            clearFocus()
            return
        }

        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        if (p.takeover) {
            isClickable = true
            isFocusable = true
            isFocusableInTouchMode = true
            setBackgroundColor(red)
            val sv = ScrollView(context).apply { isFillViewport = true; clipToPadding = false }
            val center = FrameLayout(context)
            center.addView(Panel.build(context, core, r, big = true), FrameLayout.LayoutParams(match, wrap, Gravity.CENTER))
            sv.addView(center, ViewGroup.LayoutParams(match, match))
            addView(sv, FrameLayout.LayoutParams(match, match))
            scroll = sv
            post(flash)
        } else {
            background = null
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
            // Kav's look for a card, drawn here: Kav's own card component doesn't give its content any width.
            val box = FrameLayout(context).apply {
                background = GradientDrawable().apply {
                    setColor(ui.color("surfaceRaised").takeIf { it != 0 } ?: Color.DKGRAY)
                    cornerRadius = px(ui.dp("rCard").takeIf { it > 0 } ?: 22f).toFloat()
                    setStroke(px(1f), ui.color("separator"))
                }
                val pad = px(ui.dp("gap4").takeIf { it > 0 } ?: 16f)
                setPadding(pad, pad, pad, pad)
                elevation = px(6f).toFloat()
                isClickable = true // touches on the card stay on the card
            }
            box.addView(Panel.build(context, core, r, big = false), FrameLayout.LayoutParams(match, wrap))
            addView(box, FrameLayout.LayoutParams(match, wrap, Gravity.BOTTOM))
            card = box
        }
        place()
        focusInput(p.takeover)
        if (p.vibrate) post(buzz)
    }

    /** Above Kav's tab bar, or above the keyboard; while typing, only the stop, the number and the field show. */
    private fun place() {
        val m = px(ui.dp("gap4").takeIf { it > 0 } ?: 16f)
        card?.let { c ->
            (c.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                lp.setMargins(m, m, m, if (lift > 0) lift + m else m + px(72f))
                c.layoutParams = lp
            }
        }
        scroll?.let { sv ->
            sv.setPadding(0, 0, 0, lift)
            if (lift > 0) findEdit(sv)?.let { f -> sv.post { sv.smoothScrollTo(0, (f.bottom + px(24f) - sv.height + lift).coerceAtLeast(0)) } }
        }
        extras(this).forEach { it.visibility = if (lift > 0) View.GONE else View.VISIBLE }
    }

    private fun extras(v: View): List<View> {
        val out = ArrayList<View>()
        fun walk(x: View) {
            if (x.tag == Panel.EXTRA) out.add(x)
            if (x is ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i))
        }
        walk(v)
        return out
    }

    /** The number field, when there is one, is ready to type in at once; else a takeover holds focus for Back. */
    private fun focusInput(takeover: Boolean) {
        val field = findEdit(this)
        if (field == null) {
            if (takeover) requestFocus()
            return
        }
        postDelayed({
            if (!field.isAttachedToWindow) return@postDelayed
            field.requestFocus()
            context.getSystemService(InputMethodManager::class.java)?.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
        }, 300)
    }

    private fun findEdit(v: View): EditText? {
        if (v is EditText) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) findEdit(v.getChildAt(i))?.let { return it }
        return null
    }

    // When it fills the screen, Back doesn't get you out of it.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && core.ringer.current != null && core.prefs.takeover) return true
        return super.dispatchKeyEvent(event)
    }

    private fun px(dp: Float) = (dp * density).toInt()
}

/** The alarm's words and its stop control. big: filling the screen (white on flashing red); else on Kav's card. */
object Panel {
    /** Views hidden while the keyboard is open. */
    const val EXTRA = "extra"

    fun build(c: Context, core: Core, r: Ring, big: Boolean): View {
        val ui = core.kav.ui()
        val d = c.resources.displayMetrics.density
        val ink = if (big) Color.WHITE else ui.color("text")
        val soft = if (big) Color.WHITE else ui.color("textSecondary")
        val stop: (String) -> Unit = { why -> core.main.post { core.ringer.stop(why) } }

        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val pad = ((if (big) 28 else 0) * d).toInt()
            setPadding(pad, pad, pad, pad)
        }

        fun text(s: String, size: Float, color: Int, bold: Boolean = false, gap: Float = 6f) = TextView(c).apply {
            text = s
            textSize = size
            setTextColor(color)
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, (gap * d).toInt())
        }
        fun full() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        fun add(v: View) = col.addView(v, full())
        fun extra(v: View) { v.tag = EXTRA; add(v) }
        val gap = ((ui.dp("gap3").takeIf { it > 0 } ?: 12f) * d).toInt()

        val title = ui.textSize("title").takeIf { it > 0 } ?: 22f
        val body = ui.textSize("body").takeIf { it > 0 } ?: 16f
        val caption = ui.textSize("caption").takeIf { it > 0 } ?: 12f
        val stopName = r.stopName.ifBlank { core.t("your stop", "התחנה שלך") }

        extra(text(core.ringer.title(r), if (big) 46f else title + 4, ink, bold = true))
        // A test has no stop: its name is "Test alarm", so no "Get off at" above it.
        if (!r.test) extra(text(when (r.kind) {
            Ring.Kind.MISSED -> core.t("Your stop was", "התחנה שלך הייתה")
            Ring.Kind.WAIT -> core.t("Board at", "עולים בתחנה")
            Ring.Kind.RIDE -> core.t("Get off at", "יורדים בתחנה")
        },
            if (big) 22f else body, soft))
        add(text(stopName, if (big) 34f else title, ink, bold = true))
        if (r.line.isNotBlank()) extra(text(core.t("Line ${r.line}", "קו ${r.line}"), if (big) 20f else body, soft))
        View(c).also { it.tag = EXTRA; col.addView(it, LinearLayout.LayoutParams(1, ((if (big) 24 else 10) * d).toInt())) }

        val label = core.ringer.button(r)
        when (core.prefs.stopWith) {
            "hold" -> {
                extra(text(core.t("Hold for 2 seconds", "החזיקו 2 שניות"), body, soft))
                val fill = if (big) Color.WHITE else ui.color("fill")
                val done = if (big) Color.BLACK else ui.color("accent")
                val words = if (big) Color.BLACK else ui.color("text")
                add(HoldButton(c, label, fill, done, words) { stop("held") })
            }
            "number" -> {
                add(text(core.t("Type this number", "הקלידו את המספר"), body, soft))
                add(text(r.code.toCharArray().joinToString(" "), if (big) 44f else title + 8, ink, bold = true))
                add(numberField(c, core, r, big) { stop("number") })
                val locked = c.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
                if (locked) extra(text(core.t("No keyboard? Tap the field.", "אין מקלדת? לחצו על השדה."), caption, soft, gap = 0f))
            }
            else -> add(ui.button(c, label, true) { stop("tapped") })
        }
        // Room between the stop control and End test, so one is never hit for the other.
        if (r.test) {
            col.addView(ui.button(c, core.t("End test", "סיום הבדיקה"), false) { stop("test ended") },
                full().apply { topMargin = gap * 2 })
        }
        extra(text(core.t("Stops by itself after ${core.prefs.giveUpMin} min", "נעצר מעצמו אחרי ${core.prefs.giveUpMin} דק׳"),
            caption, soft, gap = 0f).apply { setPadding(0, (10 * d).toInt(), 0, 0) })
        return col
    }

    private fun numberField(c: Context, core: Core, r: Ring, big: Boolean, done: () -> Unit): EditText {
        val ui = core.kav.ui()
        val d = c.resources.displayMetrics.density
        return EditText(c).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(4))
            hint = core.t("The number", "המספר")
            gravity = Gravity.CENTER
            textSize = 28f
            setTextColor(if (big) Color.BLACK else ui.color("text"))
            setHintTextColor(if (big) Color.GRAY else ui.color("textTertiary"))
            background = GradientDrawable().apply {
                setColor(if (big) Color.WHITE else ui.color("fill"))
                cornerRadius = (ui.dp("rTile").takeIf { it > 0 } ?: 12f) * d
            }
            val pad = (12 * d).toInt()
            setPadding(pad, pad, pad, pad)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) { if (s?.toString()?.trim() == r.code) done() }
            })
        }
    }
}

/** A button that must be held down for HOLD_MS, filling as it's held; letting go early starts it again. */
class HoldButton(
    c: Context,
    private val label: String,
    private val fill: Int,
    private val done: Int,
    private val labelColor: Int,
    private val onDone: () -> Unit,
) : View(c) {
    private val d = c.resources.displayMetrics.density
    private val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill }
    private val front = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = done }
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 18 * d * c.resources.configuration.fontScale
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val box = RectF()
    private var progress = 0f
    private var downAt = 0L
    private var finished = false

    private val grow = object : Runnable {
        override fun run() {
            if (downAt == 0L || finished) return
            progress = ((SystemClock.uptimeMillis() - downAt).toFloat() / HOLD_MS).coerceAtMost(1f)
            invalidate()
            if (progress >= 1f) {
                finished = true
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onDone()
            } else {
                postOnAnimation(this)
            }
        }
    }

    init {
        isClickable = true
        contentDescription = label
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // A parent that doesn't say how wide gets a proper button, not a sliver.
        val w = if (View.MeasureSpec.getMode(widthMeasureSpec) == View.MeasureSpec.UNSPECIFIED) (300 * d).toInt()
                else View.MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (64 * d).toInt())
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downAt = SystemClock.uptimeMillis()
                postOnAnimation(grow)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                downAt = 0L
                removeCallbacks(grow)
                if (!finished) { progress = 0f; invalidate() }
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val radius = h / 2
        box.set(0f, 0f, w, h)
        canvas.drawRoundRect(box, radius, radius, back)
        val baseline = h / 2 - (words.descent() + words.ascent()) / 2
        words.color = labelColor
        canvas.drawText(label, w / 2, baseline, words)
        if (progress > 0f) {
            val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
            val filled = w * progress
            canvas.save()
            if (rtl) canvas.clipRect(w - filled, 0f, w, h) else canvas.clipRect(0f, 0f, filled, h)
            canvas.drawRoundRect(box, radius, radius, front)
            words.color = Color.WHITE
            canvas.drawText(label, w / 2, baseline, words)
            canvas.restore()
        }
    }
}
