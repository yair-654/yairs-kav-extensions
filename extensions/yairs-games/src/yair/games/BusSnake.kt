package yair.games

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Random
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Bendy bus snake: steer the bus to pick up passengers; each one adds a section, so the bus grows into a long bendy bus.
 * The bus comes out the other side at the edges; running into itself ends the game. It speeds up as it grows.
 */
class BusSnake(private val app: App) : GameModel {
    override val id = "snake"
    override fun title() = app.t("Bendy bus snake", "נחש האוטובוס")
    override fun icon() = "🐍"

    val cols = 15
    val rows = 13
    val body = ArrayDeque<Int>() // cells, the front of the bus first
    var dir = RIGHT
        private set
    private val turns = ArrayDeque<Int>()
    var food = -1
        private set
    var score = 0
        private set
    var best = 0
        private set
    var state = READY
        private set
    private var stepMs = START_MS
    private val rnd = Random()
    private var loaded = false
    var onChange: (() -> Unit)? = null

    private val tick = object : Runnable {
        override fun run() {
            if (state != RUNNING) return
            step()
            if (state == RUNNING) app.main.postDelayed(this, stepMs)
        }
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val p = app.prefs
        best = p.getInt("snake.best", 0)
        val cells = p.getString("snake.body", null)?.split(",")?.mapNotNull { it.toIntOrNull() }
        if (cells != null && cells.size >= 2 && cells.all { it in 0 until cols * rows } && cells.toSet().size == cells.size) {
            body.clear()
            body.addAll(cells)
            dir = p.getInt("snake.dir", RIGHT).coerceIn(0, 3)
            score = p.getInt("snake.score", 0)
            stepMs = p.getLong("snake.ms", START_MS).coerceIn(MIN_MS, START_MS)
            food = p.getInt("snake.food", -1)
            if (food !in 0 until cols * rows || body.contains(food)) placeFood()
            // A crashed game reopens on its crash screen; any other waits for a tap.
            state = if (p.getBoolean("snake.over", false)) OVER else READY
        } else {
            reset()
        }
    }

    fun reset() {
        app.main.removeCallbacks(tick)
        body.clear()
        val y = rows / 2
        for (x in 5 downTo 3) body.addLast(y * cols + x)
        dir = RIGHT
        turns.clear()
        score = 0
        stepMs = START_MS
        placeFood()
        state = READY
        save()
        changed()
    }

    /** An arrow or a swipe. */
    fun press(d: Int) {
        if (state == OVER) return
        val last = if (turns.isEmpty()) dir else turns.last()
        if (d != last && d != (last + 2) % 4 && turns.size < 2) turns.addLast(d)
        if (state == READY) start()
    }

    /** A tap on the board: start, go on, or play again. */
    fun tap() {
        when (state) {
            READY -> start()
            OVER -> reset()
        }
    }

    private fun start() {
        if (state == RUNNING) return
        state = RUNNING
        app.main.removeCallbacks(tick)
        app.main.postDelayed(tick, stepMs)
        changed()
    }

    override fun pause() {
        if (!loaded) return
        app.main.removeCallbacks(tick)
        if (state == RUNNING) state = READY
        save()
        changed()
    }

    private fun step() {
        if (turns.isNotEmpty()) dir = turns.removeFirst()
        val head = body.first()
        var x = head % cols
        var y = head / cols
        when (dir) {
            UP -> y--
            DOWN -> y++
            LEFT -> x--
            else -> x++
        }
        x = (x + cols) % cols
        y = (y + rows) % rows
        val next = y * cols + x
        val eating = next == food
        // The back of the bus moves on this step unless it picks someone up.
        val hit = if (eating) body.contains(next) else body.indexOf(next).let { it >= 0 && it != body.size - 1 }
        if (hit) {
            state = OVER
            save()
            changed()
            return
        }
        body.addFirst(next)
        if (eating) {
            score++
            stepMs = max(MIN_MS, stepMs - 8)
            if (!placeFood()) state = OVER // the whole board is bus
            save()
        } else {
            body.removeLast()
        }
        changed()
    }

    private fun placeFood(): Boolean {
        val free = (0 until cols * rows).filter { !body.contains(it) }
        if (free.isEmpty()) { food = -1; return false }
        food = free[rnd.nextInt(free.size)]
        return true
    }

    private fun save() {
        if (score > best) best = score
        app.prefs.edit()
            .putString("snake.body", body.joinToString(","))
            .putInt("snake.dir", dir)
            .putInt("snake.food", food)
            .putInt("snake.score", score)
            .putInt("snake.best", best)
            .putLong("snake.ms", stepMs)
            .putBoolean("snake.over", state == OVER)
            .apply()
    }

    private fun changed() = onChange?.invoke()

    override fun makeView(context: Context): View {
        ensureLoaded()
        return BusSnakeView(context, app, this)
    }

    override fun howTo() = if (app.hebrew()) listOf(
        "👆 החליקו על הלוח או לחצו על החצים כדי לנווט",
        "🧍 אספו נוסעים: כל אחד מאריך את האוטובוס",
        "🔁 מהקצה יוצאים מהצד השני",
        "💥 אל תתנגשו באוטובוס של עצמכם",
    ) else listOf(
        "👆 Swipe on the board or use the arrows to steer",
        "🧍 Pick up passengers: each one makes the bus longer",
        "🔁 The edges lead to the other side",
        "💥 Don't run into your own bus",
    )

    companion object {
        const val UP = 0
        const val RIGHT = 1
        const val DOWN = 2
        const val LEFT = 3
        const val READY = 0
        const val RUNNING = 1
        const val OVER = 2
        const val START_MS = 260L
        const val MIN_MS = 110L
    }
}

class BusSnakeView(context: Context, private val app: App, private val m: BusSnake) : LinearLayout(context), PlayView {
    private val ui = app.kav.ui()
    private val scoreText = TextView(context)
    private val board = SnakeBoard(context, app, m)
    private val message = TextView(context)
    private val listener: () -> Unit = { update() }
    private val frame = FrameLayout(context)
    private val arrows = LinearLayout(context)

    init {
        orientation = VERTICAL
        val p = app.dp(context, 10f).toInt()
        setPadding(p, 0, p, p)
        scoreText.apply {
            setTextColor(ui.color("textSecondary"))
            textSize = ui.textSize("subhead")
            fitOneLine(this, ui.textSize("subhead"))
        }
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(0, 0, infoSpace(app, context), 0)
        }
        row.addView(scoreText, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        row.addView(ui.chip(context, app.t("New game", "משחק חדש"), false) { confirmNew() })
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = p / 2 })

        frame.addView(board, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        messageBand(app, context, message)
        frame.addView(message, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(frame, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        // Arrows, left to right in every language.
        arrows.apply {
            orientation = HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(0, p / 2, 0, 0)
        }
        val fill = ui.color("fill")
        val text = ui.color("text")
        fun arrow(g: Glyph, label: String, d: Int) {
            arrows.addView(GlyphButton(context, g, label, fill, text, true) { m.press(d) },
                LayoutParams(0, app.dp(context, 44f).toInt(), 1f).apply { marginStart = p / 3; marginEnd = p / 3 })
        }
        arrow(Glyph.LEFT, app.t("Left", "שמאלה"), BusSnake.LEFT)
        arrow(Glyph.UP, app.t("Up", "למעלה"), BusSnake.UP)
        arrow(Glyph.DOWN, app.t("Down", "למטה"), BusSnake.DOWN)
        arrow(Glyph.RIGHT, app.t("Right", "ימינה"), BusSnake.RIGHT)
        addView(arrows, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        update()
    }

    private fun confirmNew() {
        m.pause()
        ui.dialog(context, app.t("Start a new game?", "להתחיל משחק חדש?"),
            app.t("This game will be lost.", "המשחק הנוכחי יימחק."), app.t("New game", "משחק חדש")) { m.reset() }
    }

    override fun playAreas(): List<View> = listOf(frame, arrows)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        m.onChange = listener
        update()
    }

    override fun onDetachedFromWindow() {
        if (m.onChange === listener) m.onChange = null
        m.pause() // the clock never runs without a board on screen
        super.onDetachedFromWindow()
    }

    private fun update() {
        scoreText.text = app.t("Passengers ${m.score} · Best ${m.best}", "נוסעים ${m.score} · שיא ${m.best}")
        when (m.state) {
            BusSnake.READY -> {
                val going = m.score > 0
                message.text = if (going) app.t("Tap or press an arrow to go on", "הקישו או לחצו על חץ כדי להמשיך")
                else app.t("Tap or press an arrow to start", "הקישו או לחצו על חץ כדי להתחיל")
                message.visibility = View.VISIBLE
            }
            BusSnake.OVER -> {
                message.text = app.t("Crash! ${m.score} passengers. Tap to play again", "התנגשות! ${m.score} נוסעים. הקישו כדי לשחק שוב")
                message.visibility = View.VISIBLE
            }
            else -> message.visibility = View.GONE
        }
        board.invalidate()
    }
}

class SnakeBoard(context: Context, private val app: App, private val m: BusSnake) : View(context) {
    private val ui = app.kav.ui()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val swipe = app.dp(context, 20f)
    private var downX = 0f
    private var downY = 0f
    private var swiped = false

    init {
        contentDescription = m.title()
    }

    override fun onDraw(canvas: Canvas) {
        val cell = min(width.toFloat() / m.cols, height.toFloat() / m.rows)
        if (cell <= 0f) return
        val ox = (width - cell * m.cols) / 2f
        val oy = (height - cell * m.rows) / 2f
        paint.color = ui.color("fill")
        rect.set(ox, oy, ox + cell * m.cols, oy + cell * m.rows)
        canvas.drawRoundRect(rect, cell * 0.5f, cell * 0.5f, paint)

        // A passenger waiting.
        if (m.food >= 0) {
            val cx = ox + (m.food % m.cols + 0.5f) * cell
            val cy = oy + (m.food / m.cols + 0.5f) * cell
            paint.color = 0xFFD85A30.toInt()
            rect.set(cx - cell * 0.2f, cy - cell * 0.02f, cx + cell * 0.2f, cy + cell * 0.4f)
            canvas.drawRoundRect(rect, cell * 0.12f, cell * 0.12f, paint)
            paint.color = 0xFFF0997B.toInt()
            canvas.drawCircle(cx, cy - cell * 0.2f, cell * 0.17f, paint)
        }

        // The bus: a section per cell, with a window, and dark joints between sections.
        val inset = cell * 0.1f
        val body = m.body
        for (k in body.indices.reversed()) {
            val c = body[k]
            val x = ox + (c % m.cols) * cell
            val y = oy + (c / m.cols) * cell
            paint.color = if (k == 0) HEAD else BODY
            rect.set(x + inset, y + inset, x + cell - inset, y + cell - inset)
            canvas.drawRoundRect(rect, cell * 0.2f, cell * 0.2f, paint)
            if (k > 0) {
                paint.color = WINDOW
                rect.set(x + cell * 0.28f, y + cell * 0.32f, x + cell * 0.72f, y + cell * 0.6f)
                canvas.drawRoundRect(rect, cell * 0.06f, cell * 0.06f, paint)
            }
        }
        paint.color = JOINT
        for (k in 0 until body.size - 1) {
            val a = body[k]
            val b = body[k + 1]
            val ax = a % m.cols; val ay = a / m.cols
            val bx = b % m.cols; val by = b / m.cols
            if (ay == by && abs(ax - bx) == 1) {
                val jx = ox + max(ax, bx) * cell
                val top = oy + ay * cell
                rect.set(jx - inset * 1.3f, top + cell * 0.24f, jx + inset * 1.3f, top + cell * 0.76f)
                canvas.drawRect(rect, paint)
            } else if (ax == bx && abs(ay - by) == 1) {
                val jy = oy + max(ay, by) * cell
                val left = ox + ax * cell
                rect.set(left + cell * 0.24f, jy - inset * 1.3f, left + cell * 0.76f, jy + inset * 1.3f)
                canvas.drawRect(rect, paint)
            }
        }
        // The front: a windshield and two lights on the side it drives towards.
        if (body.isNotEmpty()) {
            val h = body.first()
            val x = ox + (h % m.cols) * cell
            val y = oy + (h / m.cols) * cell
            val a = cell * 0.62f
            val b = cell * 0.84f
            paint.color = JOINT
            when (m.dir) {
                BusSnake.RIGHT -> rect.set(x + a, y + cell * 0.22f, x + b, y + cell * 0.78f)
                BusSnake.LEFT -> rect.set(x + cell - b, y + cell * 0.22f, x + cell - a, y + cell * 0.78f)
                BusSnake.DOWN -> rect.set(x + cell * 0.22f, y + a, x + cell * 0.78f, y + b)
                else -> rect.set(x + cell * 0.22f, y + cell - b, x + cell * 0.78f, y + cell - a)
            }
            canvas.drawRoundRect(rect, cell * 0.05f, cell * 0.05f, paint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; swiped = false }
            MotionEvent.ACTION_MOVE -> {
                // Turn as soon as the swipe is long enough, without waiting for the finger to lift.
                val dx = e.x - downX
                val dy = e.y - downY
                if (abs(dx) >= swipe || abs(dy) >= swipe) {
                    m.press(if (abs(dx) > abs(dy)) (if (dx > 0) BusSnake.RIGHT else BusSnake.LEFT)
                    else (if (dy > 0) BusSnake.DOWN else BusSnake.UP))
                    downX = e.x; downY = e.y
                    swiped = true
                }
            }
            MotionEvent.ACTION_UP -> if (!swiped) m.tap()
        }
        return true
    }

    companion object {
        private const val BODY = 0xFF1D9E75.toInt()
        private const val HEAD = 0xFF0F6E56.toInt()
        private const val WINDOW = 0xFFE1F5EE.toInt()
        private const val JOINT = 0xFF2C2C2A.toInt()
    }
}
