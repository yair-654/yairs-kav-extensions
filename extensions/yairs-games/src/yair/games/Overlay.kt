package yair.games

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

private const val BUBBLE_DP = 56f
private const val TEAL = 0xFF1D9E75.toInt()
private const val DARK = 0xFF2C2C2A.toInt()

fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

/** A score line that always fits on one line: its text shrinks as needed (down to 9 sp). */
fun fitOneLine(tv: TextView, sp: Float) {
    tv.maxLines = 1
    tv.setAutoSizeTextTypeUniformWithConfiguration(9, sp.toInt().coerceAtLeast(10), 1, android.util.TypedValue.COMPLEX_UNIT_SP)
}

/** A score, short when big: 12,345 · 154K · 2.4M. */
fun shortNumber(n: Int): String = when {
    n < 100_000 -> java.text.NumberFormat.getIntegerInstance().format(n)
    n < 1_000_000 -> "${n / 1000}K"
    else -> String.format(java.util.Locale.US, "%.1fM", n / 1_000_000.0).replace(".0M", "M")
}

/** Room a game leaves at the end of its top row for the ⓘ button, which sits just under the X. */
fun infoSpace(app: App, c: Context) = app.dp(c, 44f).toInt()

/** Android's "emphasized" easing: quick start, soft landing. */
private fun smooth() = PathInterpolator(0.2f, 0f, 0f, 1f)

/**
 * The bubble and the game window, over Kav's screen. Its state is kept here; the views are made again each time Kav
 * makes the overlay again (when the tab changes).
 *
 * Ways a game stops (none can be skipped): the X in the window's bar, Android's Back while the window is open,
 * Close on the pause screen, and the extension switched off (Kav takes the overlay away).
 *
 * Zoom scales the whole window (bar, buttons, text and game together): the window is laid out once at its full size
 * and drawn smaller or bigger, so everything in it keeps its proportions. − and + move a step, smoothly, around the
 * window's middle; a pinch anywhere on the window zooms freely around the fingers.
 */
class Overlay(val app: App) {
    private var root: OverlayRoot? = null
    private var bubble: BubbleView? = null
    private var window: GameWindow? = null

    var windowOpen = false
        private set
    var currentGame: GameModel? = null
        private set
    var pauseMessage: String? = null
        private set

    // The steps − and + move between; a pinch can stop anywhere from the smallest to the biggest.
    private val steps = floatArrayOf(0.6f, 0.7f, 0.8f, 0.9f, 1f)
    private val minScale = steps.first()
    private val maxScale = steps.last()
    private var scale = app.prefs.getFloat("win.scale", 0.8f).coerceIn(minScale, maxScale)
    private var zoomAnim: ValueAnimator? = null
    // The window's middle, as parts of the screen's width and height; -1: at the bottom, in the middle.
    private var winCx = app.prefs.getFloat("win.cx", -1f)
    private var winCy = app.prefs.getFloat("win.cy", -1f)
    private var bubbleX = app.prefs.getFloat("bubble.x", 1f)
    private var bubbleY = app.prefs.getFloat("bubble.y", 0.62f)

    fun create(context: Context): View = OverlayRoot(context, this)

    fun attach(r: OverlayRoot) {
        val old = root
        if (old != null && old !== r) {
            old.removeAllViews()
            releaseBack(old)
        }
        root = r
        r.removeAllViews()
        val size = app.dp(r.context, BUBBLE_DP).toInt()
        val b = BubbleView(r.context, this)
        bubble = b
        r.addView(b, FrameLayout.LayoutParams(size, size, Gravity.LEFT or Gravity.TOP))
        window = null
        if (windowOpen) buildWindow(false)
        refresh()
    }

    fun detach(r: OverlayRoot) {
        if (root !== r) return
        zoomAnim?.cancel()
        currentGame?.pause()
        root = null
        bubble = null
        window = null
        // Kav makes the overlay again at once when the tab changes; if none comes back, Kav was closed: so was the game.
        app.main.postDelayed({ if (root == null && windowOpen) closeWindow() }, 800)
    }

    /** Kav went to the background or was closed: the game closes (it's saved), and Kav opens again with just the bubble. */
    fun left(r: OverlayRoot) {
        if (root === r && windowOpen) closeWindow()
    }

    /** Shows or hides the bubble, and places everything. */
    fun refresh() {
        val b = bubble ?: return
        val where = when (app.bubbleWhere) {
            "all" -> true
            "nav" -> app.inNav
            else -> app.inTrip
        }
        val show = !windowOpen && !app.hiddenUntilNextTrip && where
        b.visibility = if (show) View.VISIBLE else View.GONE
        layoutAll()
    }

    private fun side(r: OverlayRoot) = app.dp(r.context, 10f)
    private fun minTop(r: OverlayRoot) = app.dp(r.context, 36f) // under the status bar
    private fun bottomGap(r: OverlayRoot) = app.dp(r.context, 28f) // above the gesture area

    fun layoutAll() {
        val r = root ?: return
        val w = r.width.toFloat()
        val h = r.height.toFloat()
        if (w <= 0f || h <= 0f) return
        bubble?.let { b ->
            val lp = b.layoutParams as FrameLayout.LayoutParams
            lp.leftMargin = ((w - lp.width) * bubbleX.coerceIn(0f, 1f)).toInt()
            lp.topMargin = ((h - lp.height) * bubbleY.coerceIn(0f, 1f)).toInt()
            b.layoutParams = lp
        }
        window?.let { win ->
            // Laid out at full size, close to a square; drawn at the scale, from its top-left corner. The menu is only
            // as tall as its cards.
            val fullW = (w - 2 * side(r)).toInt()
            val fullH = min(fullW * 1.15f, h * 0.72f).toInt()
            val menu = currentGame == null
            val wantH = if (menu) FrameLayout.LayoutParams.WRAP_CONTENT else fullH
            val lp = win.layoutParams as FrameLayout.LayoutParams
            if (lp.width != fullW || lp.height != wantH) {
                lp.width = fullW
                lp.height = wantH
                win.layoutParams = lp
            }
            win.pivotX = 0f
            win.pivotY = 0f
            win.scaleX = scale
            win.scaleY = scale
            val laidH = if (menu) (if (win.height > 0) win.height else fullH / 2) else fullH
            val vw = fullW * scale
            val vh = laidH * scale
            val cx = if (winCx < 0f) w / 2f else winCx * w
            val cy = if (winCy < 0f) h - bottomGap(r) - vh / 2f else winCy * h
            win.translationX = clamp(cx - vw / 2f, side(r), w - side(r) - vw)
            win.translationY = clamp(cy - vh / 2f, minTop(r), h - bottomGap(r) - vh)
        }
    }

    private fun clamp(v: Float, lo: Float, hi: Float) = if (hi < lo) (lo + hi) / 2f else v.coerceIn(lo, hi)

    fun bubbleMoved(b: BubbleView, left: Int, top: Int, save: Boolean) {
        val r = root ?: return
        val lp = b.layoutParams as FrameLayout.LayoutParams
        val maxLeft = (r.width - lp.width).coerceAtLeast(1)
        val maxTop = (r.height - lp.height).coerceAtLeast(1)
        bubbleX = (left.toFloat() / maxLeft).coerceIn(0f, 1f)
        bubbleY = (top.toFloat() / maxTop).coerceIn(0f, 1f)
        layoutAll()
        if (save) app.prefs.edit().putFloat("bubble.x", bubbleX).putFloat("bubble.y", bubbleY).apply()
    }

    /** Dragging the window's bar moves the window anywhere on the screen. */
    fun windowDragged(dx: Float, dy: Float, save: Boolean) {
        val r = root ?: return
        val win = window ?: return
        val w = r.width.toFloat()
        val h = r.height.toFloat()
        if (w <= 0f || h <= 0f) return
        val vw = win.width * scale
        val vh = win.height * scale
        winCx = (win.translationX + vw / 2f + dx) / w
        winCy = (win.translationY + vh / 2f + dy) / h
        layoutAll()
        // Keep where it really is after the screen's edges stopped it.
        winCx = (win.translationX + vw / 2f) / w
        winCy = (win.translationY + vh / 2f) / h
        if (save) app.prefs.edit().putFloat("win.cx", winCx).putFloat("win.cy", winCy).apply()
    }

    fun canZoom(step: Int) = if (step > 0) scale < maxScale - 0.005f else scale > minScale + 0.005f

    /** Zooms the whole window to the next step, smoothly, around its middle (or its bottom, while it sits at the bottom). */
    fun zoomBy(step: Int) {
        if (!canZoom(step)) return
        val target = if (step > 0) steps.firstOrNull { it > scale + 0.005f } ?: maxScale
        else steps.lastOrNull { it < scale - 0.005f } ?: minScale
        app.prefs.edit().putFloat("win.scale", target).apply()
        zoomAnim?.cancel()
        zoomAnim = ValueAnimator.ofFloat(scale, target).apply {
            duration = 260
            interpolator = smooth()
            addUpdateListener {
                scale = it.animatedValue as Float
                layoutAll()
            }
            start()
        }
        window?.zoomChanged()
    }

    /** A pinch: zooms by factor around the point between the fingers (in the overlay's pixels), and follows them. */
    fun pinchBy(factor: Float, fx: Float, fy: Float, dx: Float, dy: Float) {
        val r = root ?: return
        val win = window ?: return
        if (r.width <= 0 || r.height <= 0) return
        zoomAnim?.cancel()
        val next = (scale * factor).coerceIn(minScale, maxScale)
        val tx = win.translationX + dx
        val ty = win.translationY + dy
        // Keep the point under the fingers where it is.
        val ntx = fx - (fx - tx) * (next / scale)
        val nty = fy - (fy - ty) * (next / scale)
        winCx = (ntx + win.width * next / 2f) / r.width
        winCy = (nty + win.height * next / 2f) / r.height
        scale = next
        layoutAll()
        winCx = (win.translationX + win.width * scale / 2f) / r.width
        winCy = (win.translationY + win.height * scale / 2f) / r.height
        window?.zoomChanged()
    }

    fun pinchEnded() {
        app.prefs.edit().putFloat("win.scale", scale).putFloat("win.cx", winCx).putFloat("win.cy", winCy).apply()
    }

    fun openWindow() {
        windowOpen = true
        currentGame = null
        pauseMessage = null
        buildWindow(true)
        refresh()
    }

    private fun buildWindow(animate: Boolean) {
        val r = root ?: return
        window?.let { r.removeView(it) }
        val win = GameWindow(r.context, this)
        window = win
        r.addView(win, FrameLayout.LayoutParams(1, 1, Gravity.LEFT or Gravity.TOP))
        win.showContent()
        layoutAll()
        if (animate) {
            win.alpha = 0f
            win.animate().alpha(1f).setDuration(160).setInterpolator(smooth()).start()
        }
        grabBack()
    }

    /** Closes the game at once: saves it, stops its clock, gives Back back to Kav. */
    fun closeWindow() {
        zoomAnim?.cancel()
        scale = app.prefs.getFloat("win.scale", scale).coerceIn(minScale, maxScale)
        currentGame?.pause()
        windowOpen = false
        currentGame = null
        pauseMessage = null
        val r = root
        window?.let { r?.removeView(it) }
        window = null
        if (r != null) releaseBack(r)
        refresh()
    }

    fun showGame(g: GameModel) {
        currentGame = g
        window?.showContent()
        layoutAll()
        // A bus or a stop that's already near pauses the game at once.
        app.trip.reschedule()
    }

    fun showMenu() {
        currentGame?.pause()
        currentGame = null
        window?.showContent()
        layoutAll()
    }

    /** From the trip: only while a game is open, and never when the setting is Off. True when it was shown. */
    fun autoPause(message: String): Boolean {
        if (app.pauseMinutes <= 0 || !windowOpen || currentGame == null) return false
        currentGame?.pause()
        pauseMessage = message
        window?.showPause(message)
        return true
    }

    fun continuePlay() {
        pauseMessage = null
        window?.hidePause()
    }

    /** While the window is open, Back closes it: the overlay takes focus so Back comes to it first. */
    fun grabBack() {
        val r = root ?: return
        if (!windowOpen) return
        r.isFocusable = true
        r.isFocusableInTouchMode = true
        if (!r.hasFocus()) r.requestFocus()
    }

    private fun releaseBack(r: OverlayRoot) {
        r.clearFocus()
        r.isFocusableInTouchMode = false
        r.isFocusable = false
    }
}

/** The overlay's own view, as big as the screen. It takes no touch itself, so touches outside the bubble and window go on to Kav. */
class OverlayRoot(context: Context, private val o: Overlay) : FrameLayout(context) {
    init {
        clipChildren = false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        o.attach(this)
    }

    override fun onDetachedFromWindow() {
        o.detach(this)
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != View.VISIBLE) o.left(this) else o.app.recheckTrip()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        post { o.layoutAll() }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && o.windowOpen) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) o.closeWindow()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}

/** The round teal bubble with the controller. Tap: open the games. Drag: move it. Long press: hide it until the next trip. */
class BubbleView(context: Context, private val o: Overlay) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    // The controller (icon A1), drawn on a 72 by 72 bubble around its middle.
    private val pad = controllerPath()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var startLeft = 0
    private var startTop = 0
    private var dragging = false
    private var longDone = false
    private val longPress = Runnable {
        longDone = true
        o.app.hideBubbleUntilNextTrip(context)
    }

    init {
        contentDescription = o.app.t("Games", "משחקים")
        isClickable = true
        elevation = o.app.dp(context, 6f)
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val r = min(width, height) / 2f
        paint.color = TEAL
        canvas.drawCircle(width / 2f, height / 2f, r, paint)
        if (isPressed) {
            paint.color = withAlpha(Color.BLACK, 0x22)
            canvas.drawCircle(width / 2f, height / 2f, r, paint)
        }
        canvas.save()
        canvas.translate(width / 2f, height / 2f)
        val s = r * 2 / 72f
        canvas.scale(s, s)
        paint.color = Color.WHITE
        canvas.drawPath(pad, paint)
        paint.color = DARK
        canvas.drawRect(-17f, -4.5f, -7f, -1.5f, paint)
        canvas.drawRect(-13.5f, -8f, -10.5f, 2f, paint)
        dot(canvas, 12f, -7.5f, 0xFFE24B4A.toInt())
        dot(canvas, 16.5f, -3f, 0xFFEF9F27.toInt())
        dot(canvas, 7.5f, -3f, 0xFF378ADD.toInt())
        dot(canvas, 12f, 1.5f, 0xFF639922.toInt())
        canvas.restore()
    }

    private fun dot(canvas: Canvas, x: Float, y: Float, color: Int) {
        paint.color = color
        canvas.drawCircle(x, y, 2f, paint)
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val lp = layoutParams as? FrameLayout.LayoutParams ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX; downY = e.rawY
                startLeft = lp.leftMargin; startTop = lp.topMargin
                dragging = false; longDone = false
                isPressed = true
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                if (!dragging && !longDone && hypot(dx, dy) > slop) {
                    dragging = true
                    removeCallbacks(longPress)
                }
                if (dragging) o.bubbleMoved(this, startLeft + dx.toInt(), startTop + dy.toInt(), false)
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                isPressed = false
                if (dragging) {
                    o.bubbleMoved(this, startLeft + (e.rawX - downX).toInt(), startTop + (e.rawY - downY).toInt(), true)
                } else if (!longDone) {
                    performClick()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                isPressed = false
                if (dragging) o.bubbleMoved(this, lp.leftMargin, lp.topMargin, true)
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        o.openWindow()
        return true
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPress)
        super.onDetachedFromWindow()
    }
}

/** The controller of the icon, on a 72 by 72 square around its middle. */
fun controllerPath() = Path().apply {
    moveTo(-24f, -6f); quadTo(-24f, -12f, -17f, -12f); lineTo(17f, -12f); quadTo(24f, -12f, 24f, -6f)
    lineTo(26f, 10f); quadTo(27f, 16f, 21f, 15f); lineTo(12f, 6f); lineTo(-12f, 6f); lineTo(-21f, 15f)
    quadTo(-27f, 16f, -26f, 10f); close()
}

/**
 * A frame that takes every touch in it for one action, with a soft press. Kav's own card is a view of its own kind,
 * which doesn't pass taps on reliably, so the menu's cards sit in one of these.
 */
class TapFrame(context: Context, private val action: () -> Unit) : FrameLayout(context) {
    init {
        isClickable = true
    }

    override fun onInterceptTouchEvent(ev: MotionEvent) = true

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> press(true)
            MotionEvent.ACTION_UP -> {
                press(false)
                if (e.x >= 0 && e.y >= 0 && e.x <= width && e.y <= height) performClick()
            }
            MotionEvent.ACTION_CANCEL -> press(false)
        }
        return true
    }

    private fun press(down: Boolean) {
        isPressed = down
        val s = if (down) 0.96f else 1f
        animate().scaleX(s).scaleY(s).setDuration(if (down) 80 else 140).setInterpolator(smooth()).start()
    }

    override fun performClick(): Boolean {
        super.performClick()
        action()
        return true
    }
}

/** The game window: a bar (back to the games, the title, −, +, X) and the menu or a game under it. */
class GameWindow(context: Context, private val o: Overlay) : LinearLayout(context) {
    private val app = o.app
    private val ui = app.kav.ui()
    private val back: GlyphButton
    private val minus: GlyphButton
    private val plus: GlyphButton
    private val title = TextView(context)
    private val body = FrameLayout(context)
    private var pauseLayer: View? = null
    private var infoLayer: View? = null
    private val info: GlyphButton

    init {
        orientation = VERTICAL
        isClickable = true // touches on the window stay in the window
        val radius = app.dp(context, ui.dp("rSheet").takeIf { it > 0f } ?: 20f)
        background = GradientDrawable().apply {
            setColor(ui.color("surfaceRaised"))
            cornerRadius = radius
            setStroke(app.dp(context, 1f).toInt().coerceAtLeast(1), ui.color("separator"))
        }
        elevation = app.dp(context, 12f)
        clipToOutline = true

        val text = ui.color("text")
        val fill = ui.color("fill")
        val gap = app.dp(context, 6f).toInt()
        val size = app.dp(context, 36f).toInt()
        back = GlyphButton(context, Glyph.BACK, app.t("Back to games", "חזרה למשחקים"), fill, text) { o.showMenu() }
        minus = GlyphButton(context, Glyph.MINUS, app.t("Smaller", "הקטנה"), fill, text) { o.zoomBy(-1) }
        plus = GlyphButton(context, Glyph.PLUS, app.t("Bigger", "הגדלה"), fill, text) { o.zoomBy(1) }
        val close = GlyphButton(context, Glyph.CLOSE, app.t("Close game", "סגירת המשחק"), fill, text) { o.closeWindow() }
        info = GlyphButton(context, Glyph.INFO, app.t("How to play", "איך משחקים"), fill, text) { showInfo() }
        title.apply {
            setTextColor(text)
            textSize = ui.textSize("headline")
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(gap, 0, gap, 0)
        }
        val bar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(gap * 2, gap, gap * 2, gap)
        }
        fun lp() = LayoutParams(size, size).apply { marginStart = gap / 2; marginEnd = gap / 2 }
        bar.addView(back, lp())
        bar.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(minus, lp())
        bar.addView(plus, lp())
        bar.addView(close, lp())
        addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        zoomChanged()
        // The menu's height follows its cards: place the window again when it changes.
        addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) post { o.layoutAll() }
        }
    }

    // A Kav dialog (New game?) took the focus; when it closes, Back is the game's again.
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) o.grabBack()
    }

    /** − and + fade when the window can't get any smaller or bigger. */
    fun zoomChanged() {
        minus.setDimmed(!o.canZoom(-1))
        plus.setDimmed(!o.canZoom(1))
    }

    // Touches on the window itself: one finger anywhere outside the game moves the window; two fingers anywhere
    // (over the game too) zoom it. Buttons outside the game still take a tap; a drag that starts on one moves the window.
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var mode = NONE
    private var downInPlay = false
    private var startX = 0f
    private var startY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var lastSpan = 0f
    private var lastFx = 0f
    private var lastFy = 0f
    private val hit = Rect()

    private fun inPlay(x: Float, y: Float): Boolean {
        val areas = (body.getChildAt(0) as? PlayView)?.playAreas() ?: return false
        if (pauseLayer != null || infoLayer != null) return false
        for (a in areas) {
            if (a.visibility != View.VISIBLE || a.width == 0) continue
            hit.set(0, 0, a.width, a.height)
            offsetDescendantRectToMyCoords(a, hit)
            if (hit.contains(x.toInt(), y.toInt())) return true
        }
        return false
    }

    private fun begin(ev: MotionEvent) {
        mode = NONE
        downInPlay = inPlay(ev.x, ev.y)
        startX = ev.rawX; startY = ev.rawY
        lastX = ev.rawX; lastY = ev.rawY
    }

    // A pointer's place in the overlay's pixels (the window is drawn scaled from its top-left corner).
    private fun px(ev: MotionEvent, i: Int) = translationX + ev.getX(i) * scaleX
    private fun py(ev: MotionEvent, i: Int) = translationY + ev.getY(i) * scaleY

    private fun startPinch(ev: MotionEvent) {
        if (ev.pointerCount < 2) return
        mode = PINCH
        lastSpan = hypot(px(ev, 0) - px(ev, 1), py(ev, 0) - py(ev, 1))
        lastFx = (px(ev, 0) + px(ev, 1)) / 2f
        lastFy = (py(ev, 0) + py(ev, 1)) / 2f
    }

    private fun pinchMove(ev: MotionEvent) {
        if (ev.pointerCount < 2) return
        val span = hypot(px(ev, 0) - px(ev, 1), py(ev, 0) - py(ev, 1))
        val fx = (px(ev, 0) + px(ev, 1)) / 2f
        val fy = (py(ev, 0) + py(ev, 1)) / 2f
        if (lastSpan > 10f && span > 10f) o.pinchBy(span / lastSpan, fx, fy, fx - lastFx, fy - lastFy)
        // Measured again after the window moved, so the next step starts from where the fingers are now.
        lastSpan = hypot(px(ev, 0) - px(ev, 1), py(ev, 0) - py(ev, 1))
        lastFx = (px(ev, 0) + px(ev, 1)) / 2f
        lastFy = (py(ev, 0) + py(ev, 1)) / 2f
    }

    private fun movedFar(ev: MotionEvent) = hypot(ev.rawX - startX, ev.rawY - startY) > slop

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                o.grabBack() // any touch in the window makes sure Back still closes it
                begin(ev)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                startPinch(ev)
                return true
            }
            MotionEvent.ACTION_MOVE -> if (mode == NONE && !downInPlay && movedFar(ev)) {
                mode = DRAG
                lastX = ev.rawX; lastY = ev.rawY
                return true
            }
        }
        return mode != NONE
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> begin(ev)
            MotionEvent.ACTION_POINTER_DOWN -> if (mode == NONE || mode == DRAG) {
                if (mode == DRAG) o.windowDragged(0f, 0f, true)
                startPinch(ev)
            }
            MotionEvent.ACTION_MOVE -> when (mode) {
                NONE -> if (!downInPlay && movedFar(ev)) { mode = DRAG; lastX = ev.rawX; lastY = ev.rawY }
                DRAG -> {
                    o.windowDragged(ev.rawX - lastX, ev.rawY - lastY, false)
                    lastX = ev.rawX; lastY = ev.rawY
                }
                PINCH -> pinchMove(ev)
            }
            MotionEvent.ACTION_POINTER_UP -> if (mode == PINCH) {
                o.pinchEnded()
                mode = DONE // the finger left on the screen does nothing until it lifts
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (mode == DRAG) o.windowDragged(0f, 0f, true)
                if (mode == PINCH) o.pinchEnded()
                mode = NONE
            }
        }
        return true
    }

    fun showContent() {
        body.removeAllViews()
        pauseLayer = null
        val g = o.currentGame
        back.visibility = if (g == null) View.GONE else View.VISIBLE
        title.text = g?.title() ?: app.t("Yair's games", "המשחקים של יאיר")
        val content = if (g == null) menu() else try {
            g.makeView(context)
        } catch (e: Exception) {
            app.kav.log("Couldn't open ${g.id}: ${e.stackTraceToString().take(1500)}")
            note(app.t("This game couldn't open. Its details are in the extension's log.", "המשחק לא נפתח. הפרטים ביומן של התוסף."))
        }
        val h = if (g == null) FrameLayout.LayoutParams.WRAP_CONTENT else FrameLayout.LayoutParams.MATCH_PARENT
        body.addView(content, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, h))
        infoLayer = null
        if (g != null) {
            // Just under the X: the same distance from the window's edge, at the top of the game.
            (info.parent as? android.view.ViewGroup)?.removeView(info)
            val size = app.dp(context, 32f).toInt()
            val gap = app.dp(context, 6f).toInt()
            body.addView(info, FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.END).apply {
                marginEnd = gap * 2 + gap / 2 + app.dp(context, 2f).toInt()
            })
        }
        o.pauseMessage?.let { showPause(it) }
        if (g != null && o.pauseMessage == null && g.firstTimeHowTo()) showInfo()
    }

    private fun note(s: String) = TextView(context).apply {
        text = s
        setTextColor(ui.color("textSecondary"))
        textSize = ui.textSize("body")
        gravity = Gravity.CENTER
        val p = app.dp(context, 16f).toInt()
        setPadding(p, p, p, p)
    }

    /** The games as cards, two in a row, sorted by name; the window is only as tall as they are. */
    private fun menu(): View {
        val c = context
        val p = app.dp(c, 12f).toInt()
        val m = app.dp(c, 4f).toInt()
        val list = LinearLayout(c).apply { orientation = VERTICAL; setPadding(p - m, 0, p - m, p - m) }
        val games = app.games()
        var row: LinearLayout? = null
        for ((i, g) in games.withIndex()) {
            if (i % 2 == 0) {
                val r = LinearLayout(c).apply { orientation = HORIZONTAL }
                list.addView(r, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                row = r
            }
            val inner = LinearLayout(c).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                setPadding(p / 2, p, p / 2, p)
            }
            inner.addView(TextView(c).apply {
                text = g.icon()
                textSize = 30f
                gravity = Gravity.CENTER
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            inner.addView(TextView(c).apply {
                text = g.title()
                setTextColor(ui.color("text"))
                textSize = ui.textSize("subhead")
                gravity = Gravity.CENTER
                textAlignment = View.TEXT_ALIGNMENT_CENTER
                setPadding(0, p / 3, 0, 0)
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            val tap = TapFrame(c) { o.showGame(g) }
            tap.contentDescription = g.title()
            tap.background = GradientDrawable().apply {
                setColor(ui.color("fill"))
                cornerRadius = app.dp(c, ui.dp("rCard").takeIf { it > 0f } ?: 16f)
            }
            tap.addView(inner, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            row?.addView(tap, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(m, m, m, m) })
        }
        if (games.size % 2 == 1) row?.addView(View(c), LayoutParams(0, 1, 1f).apply { setMargins(m, m, m, m) })
        return list
    }

    /** The game's how-to card, in a frame over it. The game waits; a tap anywhere closes the card. */
    fun showInfo() {
        val g = o.currentGame ?: return
        g.pause()
        infoLayer?.let { body.removeView(it) }
        val c = context
        val p = app.dp(c, 14f).toInt()
        val layer = FrameLayout(c).apply {
            setBackgroundColor(withAlpha(ui.color("bg"), 0xCC))
            isClickable = true
            setOnClickListener { hideInfo() }
        }
        val card = LinearLayout(c).apply {
            orientation = VERTICAL
            setPadding(p, p, p, p)
            background = GradientDrawable().apply {
                setColor(ui.color("surfaceRaised"))
                cornerRadius = app.dp(c, ui.dp("rCard").takeIf { it > 0f } ?: 16f)
                setStroke(app.dp(c, 1f).toInt().coerceAtLeast(1), ui.color("separator"))
            }
        }
        card.addView(TextView(c).apply {
            text = app.t("How to play", "איך משחקים")
            setTextColor(ui.color("text"))
            textSize = ui.textSize("headline")
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, 0, p / 2)
        })
        for (line in g.howTo()) card.addView(TextView(c).apply {
            text = line
            setTextColor(ui.color("text"))
            textSize = ui.textSize("subhead")
            setPadding(0, p / 4, 0, p / 4)
        })
        card.addView(TextView(c).apply {
            text = app.t("Tap anywhere to close", "הקישו בכל מקום כדי לסגור")
            setTextColor(ui.color("textSecondary"))
            textSize = ui.textSize("caption")
            gravity = Gravity.CENTER
            setPadding(0, p / 2, 0, 0)
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val scroll = android.widget.ScrollView(c).apply {
            isFillViewport = false
            addView(card)
            setOnClickListener { hideInfo() }
        }
        card.isClickable = true
        card.setOnClickListener { hideInfo() }
        layer.addView(scroll, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
            setMargins(p, p, p, p)
        })
        layer.alpha = 0f
        body.addView(layer, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        layer.animate().alpha(1f).setDuration(150).start()
        infoLayer = layer
        pauseLayer?.bringToFront()
    }

    fun hideInfo() {
        infoLayer?.let { body.removeView(it) }
        infoLayer = null
    }

    fun showPause(message: String) {
        pauseLayer?.let { body.removeView(it) }
        val c = context
        val p = app.dp(c, 14f).toInt()
        val layer = FrameLayout(c).apply {
            setBackgroundColor(withAlpha(ui.color("bg"), 0xEE))
            isClickable = true // the game under it takes no touches while paused
        }
        val box = LinearLayout(c).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(p, p, p, p)
        }
        box.addView(TextView(c).apply {
            text = app.t("Game paused", "המשחק מושהה")
            setTextColor(ui.color("textSecondary"))
            textSize = ui.textSize("subhead")
            gravity = Gravity.CENTER
        })
        box.addView(TextView(c).apply {
            text = message
            setTextColor(ui.color("text"))
            textSize = ui.textSize("title")
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, p / 2, 0, p)
        })
        val buttons = LinearLayout(c).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
        buttons.addView(ui.button(c, app.t("Continue", "המשך"), true) { o.continuePlay() },
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = p / 2 })
        buttons.addView(ui.button(c, app.t("Close", "סגירה"), false) { o.closeWindow() })
        box.addView(buttons)
        box.addView(TextView(c).apply {
            text = app.t("Games are always saved when paused", "המשחקים תמיד נשמרים כשהם מושהים")
            setTextColor(ui.color("textSecondary"))
            textSize = ui.textSize("caption")
            gravity = Gravity.CENTER
            setPadding(0, p / 2, 0, 0)
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        layer.addView(box, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        body.addView(layer, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        pauseLayer = layer
    }

    fun hidePause() {
        pauseLayer?.let { body.removeView(it) }
        pauseLayer = null
    }
}

private const val NONE = 0
private const val DRAG = 1
private const val PINCH = 2
private const val DONE = 3

enum class Glyph { CLOSE, MINUS, PLUS, BACK, INFO, UP, DOWN, LEFT, RIGHT }

/** A wide pill button that acts the moment a finger lands on it (for quick game controls), with a soft press. */
class PressButton(context: Context, private val app: App, private val action: () -> Unit) : TextView(context) {
    init {
        gravity = Gravity.CENTER
        isClickable = true
        background = GradientDrawable().apply {
            setColor(app.kav.ui().color("fill"))
            cornerRadius = app.dp(context, 24f)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isPressed = true
                animate().scaleX(0.97f).scaleY(0.94f).setDuration(60).start()
                action()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isPressed = false
                animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        action()
        return true
    }
}

/**
 * A round (or pill) button that draws its own sign, in Kav's colors, and sinks a little under the finger.
 * onDown: acts as the finger lands (for steering). Dimmed: faded, and a tap does nothing.
 */
class GlyphButton(
    context: Context,
    private val glyph: Glyph,
    label: String,
    private val bg: Int,
    private val fg: Int,
    private val onDown: Boolean = false,
    private val action: () -> Unit,
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var dimmed = false

    init {
        contentDescription = label
        isClickable = true
    }

    fun setDimmed(d: Boolean) {
        if (d == dimmed) return
        dimmed = d
        animate().alpha(if (d) 0.35f else 1f).setDuration(180).setInterpolator(smooth()).start()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                press(true)
                if (onDown && !dimmed) action()
            }
            MotionEvent.ACTION_UP -> {
                val inside = e.x >= 0 && e.y >= 0 && e.x <= width && e.y <= height
                press(false)
                if (!onDown && inside) performClick()
            }
            MotionEvent.ACTION_CANCEL -> press(false)
        }
        return true
    }

    private fun press(down: Boolean) {
        isPressed = down
        if (dimmed) return
        val s = if (down) 0.86f else 1f
        animate().scaleX(s).scaleY(s).setDuration(if (down) 70 else 160).setInterpolator(smooth()).start()
    }

    override fun performClick(): Boolean {
        super.performClick()
        if (!dimmed) action()
        return true
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = min(w, h) / 2f
        paint.style = Paint.Style.FILL
        paint.color = bg
        canvas.drawRoundRect(0f, 0f, w, h, r, r, paint)
        if (isPressed && !dimmed) {
            paint.color = withAlpha(fg, 0x26)
            canvas.drawRoundRect(0f, 0f, w, h, r, r, paint)
        }
        val cx = w / 2f
        val cy = h / 2f
        val s = min(w, h) * 0.22f
        paint.color = fg
        paint.strokeWidth = min(w, h) * 0.08f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        when (glyph) {
            Glyph.CLOSE -> {
                paint.style = Paint.Style.STROKE
                canvas.drawLine(cx - s, cy - s, cx + s, cy + s, paint)
                canvas.drawLine(cx - s, cy + s, cx + s, cy - s, paint)
            }
            Glyph.MINUS -> {
                paint.style = Paint.Style.STROKE
                canvas.drawLine(cx - s, cy, cx + s, cy, paint)
            }
            Glyph.PLUS -> {
                paint.style = Paint.Style.STROKE
                canvas.drawLine(cx - s, cy, cx + s, cy, paint)
                canvas.drawLine(cx, cy - s, cx, cy + s, paint)
            }
            Glyph.INFO -> {
                paint.style = Paint.Style.FILL
                canvas.drawCircle(cx, cy - s * 0.95f, paint.strokeWidth * 0.75f, paint)
                paint.style = Paint.Style.STROKE
                canvas.drawLine(cx, cy - s * 0.25f, cx, cy + s, paint)
            }
            Glyph.BACK -> {
                paint.style = Paint.Style.STROKE
                val d = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) -1f else 1f
                path.reset()
                path.moveTo(cx + s * 0.5f * d, cy - s)
                path.lineTo(cx - s * 0.5f * d, cy)
                path.lineTo(cx + s * 0.5f * d, cy + s)
                canvas.drawPath(path, paint)
            }
            else -> {
                paint.style = Paint.Style.FILL
                path.reset()
                when (glyph) {
                    Glyph.UP -> { path.moveTo(cx, cy - s); path.lineTo(cx + s, cy + s * 0.7f); path.lineTo(cx - s, cy + s * 0.7f) }
                    Glyph.DOWN -> { path.moveTo(cx, cy + s); path.lineTo(cx + s, cy - s * 0.7f); path.lineTo(cx - s, cy - s * 0.7f) }
                    Glyph.LEFT -> { path.moveTo(cx - s, cy); path.lineTo(cx + s * 0.7f, cy - s); path.lineTo(cx + s * 0.7f, cy + s) }
                    else -> { path.moveTo(cx + s, cy); path.lineTo(cx - s * 0.7f, cy - s); path.lineTo(cx - s * 0.7f, cy + s) }
                }
                path.close()
                canvas.drawPath(path, paint)
            }
        }
    }
}
