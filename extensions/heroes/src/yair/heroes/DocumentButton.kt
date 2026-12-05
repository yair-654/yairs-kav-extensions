package yair.heroes

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.TextView
import kav.kavapp.api.Kav
import org.json.JSONArray
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The document button during a trip: "Show choger" (or Tzav 8), floating over navigation's map at the screen's edge,
 * within reach of the thumb. It sits in Kav's own layer over its whole screen (`screen.overlay`, API 5), which takes
 * no touch but the button's, so nothing of Kav's moves or is pushed.
 *
 * Where: just above the tallest the step card can be, so it never covers the card or its Current step button. Kav
 * keeps the map clear of the bottom panel by the same sizes (ui/Navigate.kt: the card at 30% of the screen's height,
 * from 160 to 240 dp, and 88 dp for the End trip row and gaps).
 *
 * When: while navigation shows a step the rider wants it on (at a train or central station's way in, or every step).
 * With no photo saved yet, it says "Add your choger" and opens Android's photo picker. Only one layer draws it
 * ([drawing]).
 *
 * Above it, while Stay awake on rides isn't Off, the Stay awake button: it turns the reminders on or off for the whole
 * trip. Always the same short words; plain while off, filled with Kav's accent while on. When both show they're the
 * same width, so the Stay awake button is never wider than the choger button; alone, it keeps the same place.
 * Kav says which step navigation shows through "Follow your trips" ([Trips]); without it, there's no button.
 */
internal class DocumentButton(
    private val kav: Kav,
    private val store: Store,
    private val config: Config,
    private val trips: Trips,
    private val stayAwake: StayAwake,
    private val photos: Photos,
) {
    private companion object {
        const val CARD_SHARE = 0.30f
        const val CARD_MIN_DP = 160f
        const val CARD_MAX_DP = 240f
        const val BELOW_CARD_DP = 88f
        const val COMPACT_DP = 480f // under this, navigation puts its cards in a side panel: no button then
        const val AGAIN_MS = 700L
    }

    private val layers = CopyOnWriteArrayList<WeakReference<Layer>>()

    /** The trip's plan is open over navigation: the button waits until the rider is back on a step. */
    @Volatile private var planOpen = false

    init {
        stayAwake.onChange { update() }
        trips.onEvent { event, _, _ ->
            if (event != "eta") planOpen = false
            if (event == "eta") return@onEvent
            update()
        }
    }

    fun planOpened() { planOpen = true; update() }

    /** Everything that decides the button changed: each layer on screen looks again. */
    fun update() = onMain {
        layers.removeAll { it.get() == null }
        for (ref in layers) ref.get()?.refresh()
    }

    /**
     * Kav can keep more than one of these layers at once (one behind a page that's open): only the newest one that's
     * actually on screen draws the button, so there's never two.
     */
    private fun drawing(layer: Layer): Boolean {
        val showing = layers.mapNotNull { it.get() }.lastOrNull { it.isAttachedToWindow && it.isShown }
        return showing === layer
    }

    /** Kav's layer over its screen, made again each time the tab changes. */
    fun view(c: Context): View {
        val layer = Layer(c)
        layers += WeakReference(layer)
        return layer
    }

    private fun wanted(): Boolean {
        val now = trips.now ?: return false
        if (planOpen || now.shown < 0) return false
        return when (config.docTrips) {
            "every" -> true
            "stations" -> now.atStation.getOrElse(now.shown) { false }
            else -> false
        }
    }

    private fun awakeWanted(): Boolean {
        val now = trips.now ?: return false
        return config.stayAwake && !planOpen && now.shown >= 0
    }

    private fun toggleStayAwake() {
        val now = trips.now ?: return
        if (stayAwake.isOn(now.key)) stayAwake.stop("turned off with the button")
        else { stayAwake.turnOn(now.key, now.trip.optLong("arr")); stayAwake.stepChanged() }
    }

    /** A see-through layer as big as Kav's screen, holding the buttons only. A touch anywhere else goes on to Kav. */
    private inner class Layer(c: Context) : FrameLayout(c) {
        private val ui get() = kav.ui()
        private var bottomInset = 0

        private val button = TextView(c).apply {
            val h = ui.px(c, "gap4")
            setPaddingRelative(h, 0, h, 0)
            gravity = Gravity.CENTER
            minHeight = c.dpx(44f)
            textSize = ui.textSize("subhead")
            isClickable = true
            isFocusable = true
            elevation = c.dpx(2f).toFloat()
            // With no photo yet, the same button adds one: Android's photo picker, over navigation.
            setOnClickListener { if (store.hasPhoto()) Viewer.show(context, store.photo, Texts.of(kav)) else photos.pick() }
            visibility = GONE
        }

        private val awake = TextView(c).apply {
            val h = ui.px(c, "gap4")
            setPaddingRelative(h, 0, h, 0)
            gravity = Gravity.CENTER
            minHeight = c.dpx(44f)
            textSize = ui.textSize("subhead")
            maxLines = 1
            isClickable = true
            isFocusable = true
            elevation = c.dpx(2f).toFloat()
            setOnClickListener { toggleStayAwake() }
            visibility = GONE
        }

        init {
            addView(button, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END))
            addView(awake, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END))
            refresh()
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            requestApplyInsets()
            update()
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            removeCallbacks(again)
            update()
        }

        override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
            bottomInset = bottomOf(insets)
            place()
            return super.onApplyWindowInsets(insets)
        }

        /** The height of the bars at the bottom of the screen (Android's navigation), as Kav keeps its cards above. */
        private fun bottomOf(insets: WindowInsets): Int = if (Build.VERSION.SDK_INT >= 30) {
            insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).bottom
        } else {
            @Suppress("DEPRECATION") insets.systemWindowInsetBottom
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            place()
        }

        fun refresh() {
            val t = Texts.of(kav)
            // Kav lays its screens out right-to-left in Hebrew itself, but doesn't pass it to views over the screen:
            // this layer takes it from Kav's language, so the buttons sit at the screen's end side (the left in Hebrew).
            val direction = if (kav.locale() == "he") LAYOUT_DIRECTION_RTL else LAYOUT_DIRECTION_LTR
            if (layoutDirection != direction) layoutDirection = direction
            button.text = if (store.hasPhoto()) t.showDocument(config.tzav8, config.docChosen) else t.addDocument(config.tzav8, config.docChosen)
            button.maxLines = 1
            button.contentDescription = button.text
            // It stands out a little (Kav's accent as its border and text) wherever the rider asked for it: at train
            // stations, or on every step.
            val lit = config.docTrips == "every" ||
                trips.now?.let { it.atStation.getOrElse(it.shown) { false } } == true
            button.setTextColor(ui.color(if (lit) "accent" else "text"))
            button.typeface = if (lit) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            button.background = ui.pillBackground(context, false, highlighted = lit)
            val on = trips.now?.let { stayAwake.isOn(it.key) } == true
            awake.text = t.stayAwake
            awake.contentDescription = awake.text
            awake.isSelected = on
            awake.setTextColor(if (on) android.graphics.Color.WHITE else ui.color("text"))
            awake.background = ui.pillBackground(context, on)
            place()
        }

        /** Placed again a little later while a button shows: Kav's card can grow, shrink or be dragged. */
        private val again = Runnable { place() }

        private fun place() {
            removeCallbacks(again)
            // Insets that never reached this layer: read them from the window, so the buttons can't sit too low.
            if (bottomInset == 0) rootWindowInsets?.let { bottomInset = bottomOf(it) }
            val density = resources.displayMetrics.density
            val contentDp = (height - bottomInset) / density
            val room = height > 0 && contentDp >= COMPACT_DP && drawing(this)
            val showDoc = room && wanted()
            val showAwake = room && awakeWanted()
            button.visibility = if (showDoc) VISIBLE else GONE
            awake.visibility = if (showAwake) VISIBLE else GONE
            if (!showDoc && !showAwake) return
            val side = ui.px(context, "gap4")
            val gap = ui.px(context, "gap2")
            // Both: the same width, the wider of the two, so Stay awake is never wider than the choger button.
            val any = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            if (showDoc) button.measure(any, any)
            if (showAwake) awake.measure(any, any)
            val natural = maxOf(if (showDoc) button.measuredWidth else 0, if (showAwake) awake.measuredWidth else 0)
            val width = if (showDoc && showAwake) natural else LayoutParams.WRAP_CONTENT
            val docHeight = if (showDoc) maxOf(button.measuredHeight, button.minHeight) + gap else 0
            val stack = docHeight + if (showAwake) maxOf(awake.measuredHeight, awake.minHeight) else -gap
            // Right above navigation's card, as Kav lays it out now (Kav 5.3's pieces); else where it usually is.
            val bottom = bottomFromPieces(natural, stack, side, gap) ?: run {
                val cardDp = (contentDp * CARD_SHARE).coerceIn(CARD_MIN_DP, CARD_MAX_DP)
                bottomInset + ((cardDp + BELOW_CARD_DP) * density).toInt() + gap
            }
            fun set(view: View, w: Int, b: Int) {
                val p = view.layoutParams as LayoutParams
                if (p.width != w || p.bottomMargin != b || p.marginEnd != side) {
                    p.width = w; p.bottomMargin = b; p.marginEnd = side
                    view.layoutParams = p
                }
            }
            if (showDoc) set(button, width, bottom)
            if (showAwake) set(awake, width, bottom + docHeight)
            postDelayed(again, AGAIN_MS)
        }

        /**
         * How far up from this layer's bottom the buttons go, from the boxes of Kav's screen pieces (`kav.pieces()`,
         * Kav 5.3: boxes only, no picture, nothing of what they say): just above navigation's card (the lowest card
         * at least half the screen wide, in its lower two thirds), and above any of Kav's buttons or cards in the
         * buttons' own column there. null when Kav gives no pieces (an older Kav, or Kav not in front), when there's no
         * such card, or no room: then the usual place.
         */
        private fun bottomFromPieces(stackWidth: Int, stackHeight: Int, side: Int, gap: Int): Int? {
            val pieces = try { JSONArray(kav.pieces()) } catch (e: Throwable) { return null }
            if (pieces.length() == 0 || width <= 0 || height <= 0) return null
            // The pieces are in the screen's content's pixels; this layer may not start at its top.
            val content = rootView.findViewById<View>(android.R.id.content) ?: return null
            val mine = IntArray(2).also { getLocationInWindow(it) }
            val theirs = IntArray(2).also { content.getLocationInWindow(it) }
            val dx = theirs[0] - mine[0]
            val dy = theirs[1] - mine[1]
            class Box(val l: Int, val t: Int, val r: Int, val b: Int, val kind: String)
            val boxes = (0 until pieces.length()).mapNotNull { i ->
                val p = pieces.optJSONObject(i) ?: return@mapNotNull null
                val l = p.optInt("x") + dx; val t = p.optInt("y") + dy
                Box(l, t, l + p.optInt("w"), t + p.optInt("h"), p.optString("kind"))
            }
            val card = boxes
                .filter { it.kind == "card" && it.r - it.l >= width / 2 && it.t > height / 3 }
                .maxByOrNull { it.b } ?: return null
            // The buttons' column: at the screen's end side, as they're laid out (the left in Hebrew).
            val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
            val left = if (rtl) side else width - side - stackWidth
            val right = left + stackWidth
            var bottomEdge = card.t - gap
            // Kav's own buttons in that column (its map buttons, say): above them too.
            repeat(4) {
                val hit = boxes.filter {
                    it !== card && (it.kind == "button" || it.kind == "card" || it.kind == "field") &&
                        it.l < right && left < it.r && it.t < bottomEdge && bottomEdge - stackHeight < it.b
                }
                if (hit.isEmpty()) return@repeat
                bottomEdge = hit.minOf { it.t } - gap
            }
            if (bottomEdge - stackHeight < height / 6) return null
            return height - bottomEdge
        }
    }
}
