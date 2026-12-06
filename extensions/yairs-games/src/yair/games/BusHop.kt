package yair.games

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Random
import kotlin.math.min

/**
 * Bus hop: a little bus drives along a road; tap to jump over cones and barriers, tap again in the air for a second
 * jump. Picking up a passenger floating above the road is worth 5. It speeds up slowly.
 *
 * Sizes are in units of the sky's height (the road at 0, up is positive), so it plays the same at every window size.
 */
class BusHop(private val app: App) : GameModel {
    override val id = "hop"
    override fun title() = app.t("Bus hop", "אוטובוס קופץ")
    override fun icon() = "🚧"

    class Thing(var x: Float, val w: Float, val h: Float, val kind: Int, var taken: Boolean = false)

    val things = ArrayList<Thing>()
    var busY = 0f
        private set
    var vy = 0f
        private set
    private var jumps = 0
    var dist = 0f
        private set
    private var speed = START_SPEED
    var riders = 0
        private set
    var lives = LIVES
        private set
    /** Seconds the bus still blinks after a hit, passing through anything. */
    var blink = 0f
        private set
    var state = READY
        private set
    var best = 0
        private set
    private var crashedAt = 0L
    private var nextIn = 0.6f
    private val rnd = Random()
    private var loaded = false

    val score get() = (dist * 10).toInt() + riders * 5

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        best = app.prefs.getInt("hop.best", 0)
        reset()
    }

    fun reset() {
        things.clear()
        busY = 0f; vy = 0f; jumps = 0
        dist = 0f; speed = START_SPEED; riders = 0
        lives = LIVES; blink = 0f
        nextIn = 0.6f
        state = READY
    }

    /** A tap: start, jump (twice at most before landing), or after a crash, play again. */
    fun tap() {
        when (state) {
            READY -> { state = RUNNING; jump() }
            RUNNING -> jump()
            OVER -> if (System.currentTimeMillis() - crashedAt > 600) { reset(); state = RUNNING }
        }
    }

    private fun jump() {
        if (jumps >= 2) return
        vy = if (jumps == 0) JUMP else JUMP * 0.85f
        jumps++
    }

    /** Moves the world on by dt seconds. width: how many units the road shows. */
    fun step(dt: Float, width: Float) {
        if (state != RUNNING) return
        speed = min(MAX_SPEED, speed + ACCEL * dt)
        val dx = speed * dt
        dist += dx
        for (t in things) t.x -= dx
        things.removeAll { it.x + it.w < -0.3f }
        nextIn -= dx
        if (nextIn <= 0f) spawn(width)

        vy -= GRAVITY * dt
        busY += vy * dt
        // Landed: only on the way down (a jump that just started is still at the road for a moment).
        if (busY <= 0f && vy <= 0f) { busY = 0f; vy = 0f; jumps = 0 }

        if (blink > 0f) blink = (blink - dt).coerceAtLeast(0f)

        // Forgiving: the bus's box is smaller than it's drawn, and so is each obstacle's.
        val left = BUS_X + 0.05f
        val right = BUS_X + BUS_W - 0.05f
        val bottom = busY + 0.03f
        val top = busY + BUS_H
        for (t in things) {
            if (t.kind == PASSENGER) {
                if (t.x > right || t.x + t.w < left) continue
                if (!t.taken && t.h - 0.06f < top && t.h + 0.06f > bottom) { t.taken = true; riders++ }
            } else if (blink <= 0f && t.x + 0.015f < right && t.x + t.w - 0.015f > left && bottom < t.h - 0.02f) {
                // A hit costs a life; the bus blinks a moment and passes through.
                lives--
                if (lives <= 0) {
                    crash()
                    return
                }
                blink = BLINK
            }
        }
    }

    private fun spawn(width: Float) {
        val x = width + 0.15f
        val r = rnd.nextFloat()
        val early = dist < EASY_DIST // the first stretch: cones only, far apart
        val t = when {
            !early && speed > 0.75f && r < 0.15f -> Thing(x, 0.14f, 0.11f, DOUBLE)
            !early && r < 0.32f && r >= 0.15f -> Thing(x, 0.06f, 0.18f, BARRIER) // about 1 in 6
            else -> Thing(x, 0.07f, 0.11f, CONE)
        }
        things.add(t)
        val gap = 1.2f + rnd.nextFloat() * 0.9f + speed * 0.4f + (if (early) 0.4f else 0f)
        if (rnd.nextFloat() < 0.35f) things.add(Thing(x + gap / 2f, 0.07f, 0.28f + rnd.nextFloat() * 0.14f, PASSENGER))
        nextIn = gap
    }

    private fun crash() {
        state = OVER
        crashedAt = System.currentTimeMillis()
        if (score > best) best = score
        save()
    }

    private fun save() {
        app.prefs.edit().putInt("hop.best", best).apply()
    }

    /** The run waits where it is, for a tap. Kept while Kav runs; the best score is saved. */
    override fun pause() {
        if (!loaded) return
        if (state == RUNNING) state = READY
        if (score > best) best = score
        save()
    }

    override fun makeView(context: Context): View {
        ensureLoaded()
        return BusHopView(context, app, this)
    }

    override fun howTo() = if (app.hebrew()) listOf(
        "👆 הקישו על הכביש או על „קפיצה” כדי לקפוץ",
        "⬆️ הקישו שוב באוויר כדי לקפוץ גבוה יותר, למחסומים האדומים",
        "🧍 תפסו נוסעים באוויר: 5 נקודות כל אחד",
        "❤️ יש לכם 3 חיים: כל פגיעה לוקחת אחד",
        "🏁 המהירות עולה ככל שנוסעים",
    ) else listOf(
        "👆 Tap the road or Jump to jump",
        "⬆️ Tap again in the air to jump higher, for the tall red barriers",
        "🧍 Catch passengers in the air: 5 points each",
        "❤️ You have 3 lives: each hit takes one",
        "🏁 It speeds up as you go",
    )

    companion object {
        const val READY = 0
        const val RUNNING = 1
        const val OVER = 2
        const val CONE = 0
        const val DOUBLE = 1
        const val BARRIER = 2
        const val PASSENGER = 3
        const val BUS_X = 0.18f
        const val BUS_W = 0.34f
        const val BUS_H = 0.2f
        // A floaty jump: about 0.38 high and almost a second in the air.
        const val GRAVITY = 3.4f
        const val JUMP = 1.6f
        const val START_SPEED = 0.45f
        const val MAX_SPEED = 1.2f
        const val ACCEL = 0.008f
        const val LIVES = 3
        const val BLINK = 1.5f
        // About the first 20 seconds.
        const val EASY_DIST = 9f
    }
}

class BusHopView(context: Context, private val app: App, private val m: BusHop) : LinearLayout(context), PlayView {
    private val ui = app.kav.ui()
    private val scoreText = TextView(context)
    private val message = TextView(context)
    private val frame = FrameLayout(context)
    private val board = HopBoard(context, app, m) { update() }
    private val jump = PressButton(context, app) { board.tapNow() }

    init {
        orientation = VERTICAL
        val p = app.dp(context, 10f).toInt()
        setPadding(p, 0, p, p)
        scoreText.apply {
            setTextColor(ui.color("textSecondary"))
            textSize = ui.textSize("subhead")
            fitOneLine(this, ui.textSize("subhead"))
            setPadding(0, p / 2, 0, p / 2)
        }
        scoreText.setPaddingRelative(0, p / 2, infoSpace(app, context), p / 2)
        addView(scoreText, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        frame.addView(board, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        messageBand(app, context, message)
        frame.addView(message, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(frame, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        jump.apply {
            text = app.t("⬆  Jump", "⬆  קפיצה")
            textSize = ui.textSize("headline")
            setTextColor(ui.color("text"))
        }
        addView(jump, LayoutParams(LayoutParams.MATCH_PARENT, app.dp(context, 48f).toInt()).apply { topMargin = p / 2 })
        update()
    }

    override fun playAreas(): List<View> = listOf(frame, jump)

    override fun onDetachedFromWindow() {
        m.pause() // the run never moves without its board on screen
        super.onDetachedFromWindow()
    }

    private fun update() {
        val hearts = "❤️".repeat(m.lives.coerceAtLeast(0)) + "🤍".repeat((BusHop.LIVES - m.lives).coerceAtLeast(0))
        scoreText.text = app.t("Score ${shortNumber(m.score)} · Best ${shortNumber(m.best)} · $hearts", "ניקוד ${shortNumber(m.score)} · שיא ${shortNumber(m.best)} · $hearts")
        when (m.state) {
            BusHop.READY -> {
                message.text = if (m.dist > 0f) app.t("Tap to go on", "הקישו כדי להמשיך")
                else app.t("Tap to jump, tap again in the air to jump higher", "הקישו כדי לקפוץ, ושוב באוויר כדי לקפוץ גבוה יותר")
                message.visibility = View.VISIBLE
            }
            BusHop.OVER -> {
                message.text = app.t("Crash! Score ${m.score}. Tap to play again", "התנגשות! ניקוד ${m.score}. הקישו כדי לשחק שוב")
                message.visibility = View.VISIBLE
            }
            else -> message.visibility = View.GONE
        }
    }
}

class HopBoard(context: Context, private val app: App, private val m: BusHop, private val changed: () -> Unit) : View(context) {
    private val ui = app.kav.ui()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val path = Path()
    private var lastNanos = 0L
    private var lastScore = -1
    private var lastState = -1
    private var lastLives = -1

    init {
        contentDescription = m.title()
    }

    private val frame = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) { looping = false; return }
            val now = System.nanoTime()
            val dt = if (lastNanos == 0L) 0f else ((now - lastNanos) / 1e9f).coerceAtMost(0.05f)
            lastNanos = now
            val unit = unit()
            if (unit > 0f) m.step(dt, width / unit)
            if (m.score != lastScore || m.state != lastState || m.lives != lastLives) {
                lastScore = m.score
                lastState = m.state
                lastLives = m.lives
                changed()
            }
            invalidate()
            if (m.state == BusHop.RUNNING) postOnAnimation(this) else { lastNanos = 0L; looping = false }
        }
    }

    private fun unit() = height * 0.84f
    private fun groundY() = height * 0.84f

    private var looping = false

    /** Starts the frames if they aren't running; a tap while they run doesn't touch the clock. */
    private fun loop() {
        if (looping) return
        looping = true
        lastNanos = 0L
        postOnAnimation(frame)
    }

    fun tapNow() {
        m.tap()
        changed()
        loop()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(frame)
        removeCallbacks(tapSoon)
        looping = false
        super.onDetachedFromWindow()
    }

    // Acts a moment after the finger lands, so the first finger of a pinch (zooming the window) doesn't jump or start.
    private val tapSoon = Runnable { tapNow() }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> postDelayed(tapSoon, 60)
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> removeCallbacks(tapSoon)
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val u = unit()
        if (u <= 0f) return
        val gy = groundY()
        val w = width.toFloat()

        // Sky: a few soft clouds drifting slower than the road.
        paint.color = withAlpha(ui.color("textTertiary"), 0x33)
        val cloudShift = (m.dist * 0.25f * u) % (w + u)
        for (i in 0 until 3) {
            val cx = ((i * 0.45f * w + w - cloudShift) % (w + u)) - u * 0.2f
            val cy = u * (0.18f + 0.12f * (i % 2))
            canvas.drawCircle(cx, cy, u * 0.07f, paint)
            canvas.drawCircle(cx + u * 0.08f, cy - u * 0.03f, u * 0.09f, paint)
            canvas.drawCircle(cx + u * 0.17f, cy, u * 0.065f, paint)
        }

        // The road, with dashes going by.
        paint.color = ui.color("fill")
        canvas.drawRect(0f, gy, w, height.toFloat(), paint)
        paint.color = ui.color("fillStrong")
        canvas.drawRect(0f, gy - u * 0.008f, w, gy + u * 0.008f, paint)
        paint.color = withAlpha(ui.color("textTertiary"), 0x88)
        val dash = u * 0.18f
        val off = (m.dist * u) % (dash * 2)
        var x = -off
        val dy = gy + (height - gy) * 0.55f
        while (x < w) {
            canvas.drawRect(x, dy - u * 0.008f, x + dash, dy + u * 0.008f, paint)
            x += dash * 2
        }

        for (t in m.things) {
            val left = t.x * u
            when (t.kind) {
                BusHop.PASSENGER -> if (!t.taken) person(canvas, left + t.w * u / 2f, gy - t.h * u, u)
                BusHop.BARRIER -> barrier(canvas, left, gy, t.w * u, t.h * u)
                BusHop.DOUBLE -> { cone(canvas, left, gy, t.w * u / 2f, t.h * u); cone(canvas, left + t.w * u / 2f, gy, t.w * u / 2f, t.h * u) }
                else -> cone(canvas, left, gy, t.w * u, t.h * u)
            }
        }

        // After a hit the bus blinks.
        if (m.blink <= 0f || ((m.blink * 10).toInt() % 2 == 0)) bus(canvas, BusHop.BUS_X * u, gy - m.busY * u, u)
    }

    private fun cone(c: Canvas, left: Float, gy: Float, w: Float, h: Float) {
        paint.color = 0xFFEF9F27.toInt()
        path.reset()
        path.moveTo(left + w / 2f, gy - h)
        path.lineTo(left + w * 0.95f, gy)
        path.lineTo(left + w * 0.05f, gy)
        path.close()
        c.drawPath(path, paint)
        paint.color = 0xFFFFFFFF.toInt()
        c.drawRect(left + w * 0.3f, gy - h * 0.55f, left + w * 0.7f, gy - h * 0.4f, paint)
    }

    private fun barrier(c: Canvas, left: Float, gy: Float, w: Float, h: Float) {
        paint.color = 0xFFE24B4A.toInt()
        rect.set(left, gy - h, left + w, gy)
        c.drawRoundRect(rect, w * 0.2f, w * 0.2f, paint)
        paint.color = 0xFFFFFFFF.toInt()
        var y = gy - h + h * 0.15f
        while (y < gy - h * 0.1f) {
            c.drawRect(left, y, left + w, y + h * 0.1f, paint)
            y += h * 0.28f
        }
    }

    private fun person(c: Canvas, cx: Float, cy: Float, u: Float) {
        paint.color = 0xFFD85A30.toInt()
        rect.set(cx - u * 0.03f, cy - u * 0.005f, cx + u * 0.03f, cy + u * 0.06f)
        c.drawRoundRect(rect, u * 0.02f, u * 0.02f, paint)
        paint.color = 0xFFF0997B.toInt()
        c.drawCircle(cx, cy - u * 0.03f, u * 0.024f, paint)
    }

    private fun bus(c: Canvas, left: Float, bottom: Float, u: Float) {
        val w = BusHop.BUS_W * u
        val h = BusHop.BUS_H * u
        val wheel = u * 0.035f
        c.save()
        // Noses up a little going up, down coming down.
        c.rotate((-m.vy * 5f).coerceIn(-10f, 10f), left + w / 2f, bottom - h / 2f)
        paint.color = 0xFF1D9E75.toInt()
        rect.set(left, bottom - h - wheel * 0.6f, left + w, bottom - wheel * 0.6f)
        c.drawRoundRect(rect, h * 0.22f, h * 0.22f, paint)
        // Windows, and the windshield at the front.
        paint.color = 0xFFE1F5EE.toInt()
        val top = bottom - h - wheel * 0.6f
        rect.set(left + w * 0.06f, top + h * 0.16f, left + w * 0.78f, top + h * 0.5f)
        c.drawRoundRect(rect, h * 0.06f, h * 0.06f, paint)
        paint.color = 0xFF2C2C2A.toInt()
        rect.set(left + w * 0.82f, top + h * 0.14f, left + w * 0.95f, top + h * 0.58f)
        c.drawRoundRect(rect, h * 0.06f, h * 0.06f, paint)
        paint.color = 0xFFFAC775.toInt()
        c.drawCircle(left + w * 0.95f, top + h * 0.78f, h * 0.06f, paint)
        // Wheels.
        paint.color = 0xFF2C2C2A.toInt()
        c.drawCircle(left + w * 0.22f, bottom - wheel * 0.6f, wheel, paint)
        c.drawCircle(left + w * 0.78f, bottom - wheel * 0.6f, wheel, paint)
        paint.color = 0xFFB4B2A9.toInt()
        c.drawCircle(left + w * 0.22f, bottom - wheel * 0.6f, wheel * 0.4f, paint)
        c.drawCircle(left + w * 0.78f, bottom - wheel * 0.6f, wheel * 0.4f, paint)
        c.restore()
    }
}
