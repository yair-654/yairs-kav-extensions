package yair.rush

import android.content.Context
import android.os.Build
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import kav.kavapp.api.Kav
import org.json.JSONArray
import java.lang.ref.WeakReference

/**
 * Over the whole of Kav's screen (the part "screen.overlay"), as Soldiers' buttons are: a transfer offer's card while one
 * stands and Kav's navigation is open on the step the trip is on, just above Kav's cards at the bottom so it never takes
 * their room, and above Kav's map buttons and other extensions' buttons there (OfferPlace). Placed again on each frame
 * while it shows, so it moves with Kav's cards. Everywhere else the layer is see-through and takes no touch.
 */
internal class OfferLayer(context: Context, private val kav: Kav, private val card: (Context) -> View?) : FrameLayout(context) {
    companion object {
        // As Kav lays navigation out (Soldiers uses the same): its card is this share of the screen, between these
        // heights, with this much under it; under COMPACT_DP navigation puts its cards in a side panel.
        const val CARD_SHARE = 0.30f
        const val CARD_MIN_DP = 160f
        const val CARD_MAX_DP = 240f
        const val BELOW_CARD_DP = 88f
        const val COMPACT_DP = 480f

        // Kav makes the layer again when the tab changes: only the newest one shows the card.
        private val layers = ArrayList<WeakReference<OfferLayer>>()
        private fun newest(): OfferLayer? = layers.mapNotNull { it.get() }.lastOrNull { it.isAttachedToWindow }

        /** The offer changed, or whether it may show: every layer shows it as it now stands. */
        fun updateAll() { layers.removeAll { it.get() == null }; layers.mapNotNull { it.get() }.forEach { it.update() } }
    }

    private var shown: View? = null
    private val ui = kav.ui()
    private fun px(name: String) = (ui.dp(name) * resources.displayMetrics.density).toInt()

    init { layers += WeakReference(this) }

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(nanos: Long) {
            place()
            if (shown != null && isAttachedToWindow) Choreographer.getInstance().postFrameCallback(this)
        }
    }

    /** The offer as it stands now: shown, changed or gone. */
    fun update() {
        removeAllViews()
        Choreographer.getInstance().removeFrameCallback(frame)
        val v = card(context)
        shown = v
        if (v == null) return
        addView(v, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { marginStart = px("gap4"); marginEnd = px("gap4") })
        v.visibility = View.INVISIBLE // until it has its place
        if (isAttachedToWindow) Choreographer.getInstance().postFrameCallback(frame)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // A newer layer: the older ones let go of the card.
        if (newest() === this) layers.mapNotNull { it.get() }.filter { it !== this && it.shown != null }.forEach { it.update() }
        if (shown != null) Choreographer.getInstance().postFrameCallback(frame)
    }

    override fun onDetachedFromWindow() {
        Choreographer.getInstance().removeFrameCallback(frame)
        super.onDetachedFromWindow()
    }

    private fun hide(v: View) { if (v.visibility != View.INVISIBLE) v.visibility = View.INVISIBLE }

    private fun place() {
        val v = shown ?: return
        if (v.height == 0 || height == 0) return
        val density = resources.displayMetrics.density
        val bottomInset = rootWindowInsets?.let(::bottomOf) ?: 0
        val contentDp = (height - bottomInset) / density
        if (newest() !== this || contentDp < COMPACT_DP) return hide(v)
        val side = px("gap4"); val gap = px("gap2")
        val pieces = runCatching { JSONArray(kav.pieces()) }.getOrNull() ?: JSONArray()
        // Kav's pieces are in its screen's pixels; this layer may not start where it does.
        val content = rootView.findViewById<View>(android.R.id.content)
        val mine = IntArray(2).also { getLocationInWindow(it) }
        val theirs = IntArray(2).also { content?.getLocationInWindow(it) }
        val kavBoxes = OfferPlace.boxes(pieces, theirs[0] - mine[0], theirs[1] - mine[1])
        val others = otherButtons(mine)
        var top = OfferPlace.top(kavBoxes, others, width, height, v.height, side, gap)
        if (top == OfferPlace.USUAL) {
            // No pieces from Kav (not in front, or nothing laid out yet): where navigation's card usually is.
            val cardDp = (contentDp * CARD_SHARE).coerceIn(CARD_MIN_DP, CARD_MAX_DP)
            val edge = height - bottomInset - ((cardDp + BELOW_CARD_DP) * density).toInt() - gap
            top = OfferPlace.above(edge, others, width, height, v.height, side, gap)
        }
        if (top == null) return hide(v) // no room above what's there: the notification still has the offer
        if (v.translationY != (top - v.top).toFloat()) v.translationY = (top - v.top).toFloat()
        if (v.visibility != View.VISIBLE) v.visibility = View.VISIBLE
    }

    // What other extensions show over the screen now (Soldiers' buttons, say): the views their layers hold and show,
    // in this layer's pixels. A layer showing nothing has none.
    private fun otherButtons(mine: IntArray): List<OfferPlace.Box> {
        val holder = parent as? ViewGroup ?: return emptyList()
        val out = ArrayList<OfferPlace.Box>()
        val at = IntArray(2)
        for (i in 0 until holder.childCount) {
            val layer = holder.getChildAt(i) as? ViewGroup ?: continue
            if (layer === this || layer is OfferLayer || !layer.isShown) continue
            for (j in 0 until layer.childCount) {
                val c = layer.getChildAt(j)
                if (!c.isShown || c.width == 0 || c.height == 0 || c.alpha == 0f) continue
                c.getLocationInWindow(at)
                val l = at[0] - mine[0]; val t = at[1] - mine[1]
                out += OfferPlace.Box(l, t, l + c.width, t + c.height, "button")
            }
        }
        return out
    }

    private fun bottomOf(insets: WindowInsets): Int = if (Build.VERSION.SDK_INT >= 30)
        insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).bottom
    else @Suppress("DEPRECATION") insets.systemWindowInsetBottom
}
