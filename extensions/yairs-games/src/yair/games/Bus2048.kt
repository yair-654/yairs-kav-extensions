package yair.games

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Random
import kotlin.math.abs
import kotlin.math.min

/**
 * Bus 2048: slide the tiles, two of a kind make the next vehicle.
 * Levels: 1 scooter (2), 2 minibus (4), 3 bus (8), 4 bendy bus (16), 5 double-decker (32), 6 train (64),
 * 7 light rail (128), 8 metro (256), 9 plane (512), 10 rocket (1024), then into space: 11 UFO (2048), 12 satellite (4096),
 * 13 moon (8192), 14 planet (16384), 15 star (32768), 16 galaxy (65536 and on).
 */
class Bus2048(private val app: App) : GameModel {
    override val id = "bus2048"
    override fun title() = app.t("Bus 2048", "אוטובוס 2048")
    override fun icon() = "🚌"

    val grid = IntArray(16) // a level per cell, 0 for empty
    var score = 0
        private set
    var best = 0
        private set
    var over = false
        private set
    // The board before the last move and its score, as 17 numbers: one undo. Kept with the game, so it still works after
    // closing and opening again.
    private val history = ArrayList<IntArray>()
    private val rnd = Random()
    private var loaded = false
    var onChange: (() -> Unit)? = null
    /** Set by the move that first makes a 2048 tile; the view celebrates once and clears it. */
    var justReached2048 = false

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val p = app.prefs
        best = p.getInt("g2048.best", 0)
        val parts = p.getString("g2048.grid", null)?.split(",")
        if (parts != null && parts.size == 16) {
            for (i in 0 until 16) grid[i] = (parts[i].toIntOrNull() ?: 0).coerceIn(0, 30)
            score = p.getInt("g2048.score", 0)
            loadHistory(p.getString("g2048.history", null))
            if (grid.all { it == 0 }) newGame() else over = !canMove()
        } else {
            newGame()
        }
    }

    fun newGame() {
        grid.fill(0)
        score = 0
        history.clear()
        over = false
        addTile()
        addTile()
        save()
        onChange?.invoke()
    }

    fun canUndo() = history.isNotEmpty()

    fun undoMove() {
        if (history.isEmpty()) return
        val u = history.removeAt(history.size - 1)
        u.copyInto(grid, 0, 0, 16)
        score = u[16]
        over = false
        save()
        onChange?.invoke()
    }

    fun move(dir: Int) {
        if (over) return
        val before = grid.copyOf()
        val beforeScore = score
        var moved = false
        for (i in 0 until 4) {
            val idx = line(dir, i)
            val values = ArrayList<Int>(4)
            for (k in idx) if (grid[k] > 0) values.add(grid[k])
            val out = ArrayList<Int>(4)
            var k = 0
            while (k < values.size) {
                if (k + 1 < values.size && values[k] == values[k + 1]) {
                    val v = values[k] + 1
                    out.add(v)
                    score += 1 shl v
                    k += 2
                } else {
                    out.add(values[k])
                    k++
                }
            }
            for (j in 0 until 4) {
                val v = if (j < out.size) out[j] else 0
                if (grid[idx[j]] != v) moved = true
                grid[idx[j]] = v
            }
        }
        if (!moved) return
        history.add(before.copyOf(17).also { it[16] = beforeScore })
        while (history.size > MAX_HISTORY) history.removeAt(0)
        addTile()
        if (score > best) best = score
        over = !canMove()
        if (grid.any { it >= 11 } && !app.prefs.getBoolean("g2048.reached", false)) {
            app.prefs.edit().putBoolean("g2048.reached", true).apply()
            justReached2048 = true
        }
        save()
        onChange?.invoke()
    }

    /** The cells of one row or column, in the order the tiles slide towards. */
    private fun line(dir: Int, i: Int): IntArray = when (dir) {
        LEFT -> IntArray(4) { i * 4 + it }
        RIGHT -> IntArray(4) { i * 4 + 3 - it }
        UP -> IntArray(4) { it * 4 + i }
        else -> IntArray(4) { (3 - it) * 4 + i }
    }

    private fun addTile() {
        val empty = (0 until 16).filter { grid[it] == 0 }
        if (empty.isEmpty()) return
        grid[empty[rnd.nextInt(empty.size)]] = if (rnd.nextInt(10) == 0) 2 else 1
    }

    private fun canMove(): Boolean {
        if (grid.any { it == 0 }) return true
        for (r in 0 until 4) for (c in 0 until 4) {
            val v = grid[r * 4 + c]
            if (c < 3 && grid[r * 4 + c + 1] == v) return true
            if (r < 3 && grid[(r + 1) * 4 + c] == v) return true
        }
        return false
    }

    private fun save() {
        if (score > best) best = score
        app.prefs.edit()
            .putString("g2048.grid", grid.joinToString(","))
            .putInt("g2048.score", score)
            .putInt("g2048.best", best)
            .putString("g2048.history", historyText())
            .apply()
    }

    /** Each board as 16 letters (a level per cell, 0 to z) and its score: "00102...:120;..." */
    private fun historyText(): String {
        val b = StringBuilder(history.size * 24)
        for ((n, h) in history.withIndex()) {
            if (n > 0) b.append(';')
            for (i in 0 until 16) b.append(Character.forDigit(h[i].coerceIn(0, 35), 36))
            b.append(':').append(h[16])
        }
        return b.toString()
    }

    private fun loadHistory(text: String?) {
        history.clear()
        if (text.isNullOrEmpty()) return
        for (part in text.split(';')) {
            val colon = part.indexOf(':')
            if (colon != 16) continue
            val h = IntArray(17)
            var ok = true
            for (i in 0 until 16) {
                val v = Character.digit(part[i], 36)
                if (v < 0) { ok = false; break }
                h[i] = v
            }
            h[16] = part.substring(17).toIntOrNull() ?: continue
            if (ok) history.add(h)
        }
        // A save from a build with a longer undo keeps just its last step.
        while (history.size > MAX_HISTORY) history.removeAt(0)
    }

    override fun pause() {
        if (loaded) save()
    }

    override fun makeView(context: Context): View {
        ensureLoaded()
        return Bus2048View(context, app, this)
    }

    override fun howTo() = if (app.hebrew()) listOf(
        "👆 החליקו כדי להזיז את כל המשבצות",
        "🚌 שתיים זהות מתחברות לבאה: קורקינט, מיניבוס, אוטובוס… טיל, ואז לחלל",
        "↩️ „ביטול” מחזיר את המהלך האחרון",
        "🏁 המשחק נגמר כשאין יותר מהלכים",
    ) else listOf(
        "👆 Swipe to slide all the tiles",
        "🚌 Two of the same join into the next: scooter, minibus, bus… rocket, then space",
        "↩️ Undo takes back your last move",
        "🏁 It ends when no move is left",
    )

    companion object {
        const val LEFT = 0
        const val RIGHT = 1
        const val UP = 2
        const val DOWN = 3
        // One undo.
        const val MAX_HISTORY = 1
    }
}

/** A rounded band for a message over a board. */
fun messageBand(app: App, context: Context, view: TextView) {
    val ui = app.kav.ui()
    val p = app.dp(context, 12f).toInt()
    view.apply {
        setTextColor(ui.color("text"))
        textSize = ui.textSize("body")
        gravity = Gravity.CENTER
        setPadding(p, p, p, p)
        background = GradientDrawable().apply {
            setColor(withAlpha(ui.color("surfaceRaised"), 0xF2))
            cornerRadius = app.dp(context, 12f)
        }
    }
}

class Bus2048View(context: Context, private val app: App, private val m: Bus2048) : LinearLayout(context), PlayView {
    private val ui = app.kav.ui()
    private val scoreText = TextView(context)
    private val board = Board2048(context, app, m)
    private val message = TextView(context)
    private val cheer = TextView(context)
    private val hideCheer = Runnable { cheer.animate().alpha(0f).setDuration(250).withEndAction { cheer.visibility = View.GONE }.start() }
    private val listener: () -> Unit = { update() }
    private val frame = FrameLayout(context)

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
        row.addView(ui.chip(context, app.t("Undo", "ביטול"), false) { m.undoMove() },
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = p / 2 })
        row.addView(ui.chip(context, app.t("New game", "משחק חדש"), false) { confirmNew() })
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = p / 2 })

        frame.addView(board, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        messageBand(app, context, message)
        message.text = app.t("No moves left. Tap for a new game", "אין עוד מהלכים. הקישו למשחק חדש")
        frame.addView(message, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        messageBand(app, context, cheer)
        cheer.text = app.t("You reached 2048! 🛸", "הגעתם ל־2048! 🛸")
        cheer.textSize = ui.textSize("headline")
        cheer.visibility = View.GONE
        frame.addView(cheer, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(frame, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        update()
    }

    private fun confirmNew() {
        ui.dialog(context, app.t("Start a new game?", "להתחיל משחק חדש?"),
            app.t("This game will be lost.", "המשחק הנוכחי יימחק."), app.t("New game", "משחק חדש")) { m.newGame() }
    }

    override fun playAreas(): List<View> = listOf(frame)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        m.onChange = listener
        update()
    }

    override fun onDetachedFromWindow() {
        if (m.onChange === listener) m.onChange = null
        removeCallbacks(hideCheer)
        m.pause()
        super.onDetachedFromWindow()
    }

    private fun update() {
        if (m.justReached2048) {
            m.justReached2048 = false
            cheer.alpha = 1f
            cheer.visibility = View.VISIBLE
            removeCallbacks(hideCheer)
            postDelayed(hideCheer, 2600)
        }
        scoreText.text = app.t("Score ${shortNumber(m.score)} · Best ${shortNumber(m.best)}", "ניקוד ${shortNumber(m.score)} · שיא ${shortNumber(m.best)}")
        message.visibility = if (m.over) View.VISIBLE else View.GONE
        board.invalidate()
    }
}

class Board2048(context: Context, private val app: App, private val m: Bus2048) : View(context) {
    private val ui = app.kav.ui()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val rect = RectF()
    private val swipe = app.dp(context, 22f)
    private var downX = 0f
    private var downY = 0f

    init {
        contentDescription = m.title()
    }

    override fun onDraw(canvas: Canvas) {
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val left = (width - size) / 2f
        val top = (height - size) / 2f
        val gap = size * 0.025f
        val cell = (size - gap * 5) / 4f
        val rad = cell * 0.16f
        paint.color = ui.color("fillStrong")
        rect.set(left, top, left + size, top + size)
        canvas.drawRoundRect(rect, rad * 1.4f, rad * 1.4f, paint)
        for (i in 0 until 16) {
            val x = left + gap + (i % 4) * (cell + gap)
            val y = top + gap + (i / 4) * (cell + gap)
            rect.set(x, y, x + cell, y + cell)
            val v = m.grid[i]
            if (v == 0) {
                paint.color = ui.color("fill")
                canvas.drawRoundRect(rect, rad, rad, paint)
                continue
            }
            val color = COLORS[min(v, COLORS.size) - 1]
            paint.color = color
            canvas.drawRoundRect(rect, rad, rad, paint)
            vehicle(canvas, v, x + cell / 2f, y + cell * 0.44f, cell)
            text.textSize = cell * 0.17f
            text.color = if (Color.luminance(color) > 0.45f) 0xFF2C2C2A.toInt() else Color.WHITE
            canvas.drawText((1 shl v).toString(), x + cell / 2f, y + cell * 0.9f, text)
        }
    }

    /** The vehicle on a tile. The bendy bus is two buses joined, the double-decker two buses stacked. */
    private fun vehicle(c: Canvas, v: Int, cx: Float, cy: Float, cell: Float) {
        text.color = Color.BLACK
        when (v) {
            4 -> {
                text.textSize = cell * 0.3f
                c.drawText(BUS, cx - cell * 0.14f, cy + cell * 0.1f, text)
                c.drawText(BUS, cx + cell * 0.14f, cy + cell * 0.1f, text)
            }
            5 -> {
                text.textSize = cell * 0.27f
                c.drawText(BUS, cx, cy - cell * 0.04f, text)
                c.drawText(BUS, cx, cy + cell * 0.21f, text)
            }
            else -> {
                text.textSize = cell * 0.42f
                c.drawText(EMOJI[min(v, EMOJI.size) - 1], cx, cy + cell * 0.15f, text)
            }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y }
            MotionEvent.ACTION_UP -> {
                val dx = e.x - downX
                val dy = e.y - downY
                if (abs(dx) < swipe && abs(dy) < swipe) {
                    if (m.over) m.newGame()
                } else if (abs(dx) > abs(dy)) {
                    m.move(if (dx > 0) Bus2048.RIGHT else Bus2048.LEFT)
                } else {
                    m.move(if (dy > 0) Bus2048.DOWN else Bus2048.UP)
                }
            }
        }
        return true
    }

    companion object {
        private const val BUS = "🚌"
        private val EMOJI = arrayOf("🛴", "🚐", "🚌", "🚌", "🚌", "🚆", "🚊", "🚇", "✈️", "🚀", "🛸", "🛰️", "🌕", "🪐", "🌟", "🌌")
        private val COLORS = intArrayOf(
            0xFF9FE1CB.toInt(), 0xFF5DCAA5.toInt(), 0xFFFAC775.toInt(), 0xFFEF9F27.toInt(),
            0xFFF0997B.toInt(), 0xFFD85A30.toInt(), 0xFF85B7EB.toInt(), 0xFF378ADD.toInt(),
            0xFFAFA9EC.toInt(), 0xFFD4537E.toInt(),
            // Space, from 2048 on: deep night colors.
            0xFF534AB7.toInt(), 0xFF185FA5.toInt(), 0xFF3C3489.toInt(), 0xFF0C447C.toInt(), 0xFF854F0B.toInt(), 0xFF26215C.toInt(),
        )
    }
}
