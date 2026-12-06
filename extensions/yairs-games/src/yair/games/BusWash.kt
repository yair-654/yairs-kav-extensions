package yair.games

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Random
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Bus wash: rub a dirty bus clean with your finger. Each kind of dirt wants its tool: the sponge for mud and bird
 * droppings (it leaves soap), the brush for gum, the hose for leaves and soap. Once it's clean, polish it until it
 * shines; it toots and drives off, and the next, dirtier one pulls in. Sometimes something hides under the dirt.
 *
 * The bus's side is a grid of cells, each with its dirt, soap and shine.
 */
class BusWash(private val app: App) : GameModel {
    override val id = "wash"
    override fun title() = app.t("Bus wash", "שטיפת אוטובוסים")
    override fun icon() = "🧽"

    val cols = 24
    val rows = 10
    private val n = cols * rows
    val dirt = FloatArray(n)
    val kind = IntArray(n)
    val soap = FloatArray(n)
    val shine = FloatArray(n)
    var busType = REGULAR
        private set
    var busColor = 0
        private set
    var surprise = -1 // which surprise is hidden on this bus, or -1
        private set
    var surpriseCell = 0
        private set
    var surpriseFound = false
        private set
    var washed = 0
        private set
    val found = HashSet<Int>()
    var tool = SPONGE
    var done = false
        private set
    private val rnd = Random()
    private var loaded = false

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val p = app.prefs
        washed = p.getInt("wash.washed", 0)
        p.getString("wash.found", "")?.split(",")?.mapNotNull { it.toIntOrNull() }?.let { found.addAll(it) }
        tool = p.getInt("wash.tool", SPONGE).coerceIn(0, 3)
        val d = p.getString("wash.dirt", null)
        val k = p.getString("wash.kind", null)
        val s = p.getString("wash.soap", null)
        val sh = p.getString("wash.shine", null)
        val ok = d != null && k != null && s != null && sh != null && d.length == n && k.length == n && s.length == n && sh.length == n
        if (ok && !p.getBoolean("wash.done", false)) {
            for (i in 0 until n) {
                dirt[i] = unpack(d!![i]); kind[i] = Character.digit(k!![i], 36).coerceIn(0, 4)
                soap[i] = unpack(s!![i]); shine[i] = unpack(sh!![i])
                // Saving rounds amounts up a little: what's left of a speck counts as clean.
                if (dirt[i] <= SPECK) dirt[i] = 0f
                if (soap[i] <= SPECK) soap[i] = 0f
            }
            busType = p.getInt("wash.type", REGULAR).coerceIn(0, 3)
            busColor = p.getInt("wash.color", 0)
            surprise = p.getInt("wash.surprise", -1)
            surpriseCell = p.getInt("wash.surpriseCell", 0).coerceIn(0, n - 1)
            surpriseFound = p.getBoolean("wash.surpriseFound", false)
        } else {
            newBus()
        }
    }

    /** The next bus pulls in: a new shape and color, with dirt splashed over it. */
    fun newBus() {
        done = false
        if (tool == POLISH) tool = SPONGE
        busType = rnd.nextInt(4)
        busColor = COLORS[rnd.nextInt(COLORS.size)]
        dirt.fill(0f); kind.fill(NONE); soap.fill(0f); shine.fill(0f)
        val blobs = 6 + rnd.nextInt(4) + min(washed / 4, 4)
        repeat(blobs) {
            val k = when (rnd.nextInt(10)) { 0, 1, 2, 3 -> MUD; 4, 5 -> LEAVES; 6, 7 -> DROPPINGS; else -> GUM }
            val cx = rnd.nextInt(cols)
            val cy = rnd.nextInt(rows)
            val r = when (k) { GUM -> 1.4f; DROPPINGS -> 1.8f; else -> 2.2f + rnd.nextFloat() * 1.8f }
            for (y in 0 until rows) for (x in 0 until cols) {
                val d = hypot((x - cx).toFloat(), (y - cy) * 1.4f)
                if (d <= r) {
                    val i = y * cols + x
                    val a = 1f - (d / r) * 0.35f
                    if (a > dirt[i]) { dirt[i] = a; kind[i] = k }
                }
            }
        }
        // Sometimes a surprise hides under the dirt.
        surprise = -1
        surpriseFound = false
        if (rnd.nextFloat() < 0.65f) {
            val dirty = (0 until n).filter { dirt[it] > 0.6f && it % cols in 2 until cols - 2 && it / cols in 2 until rows - 2 }
            if (dirty.isNotEmpty()) {
                surprise = rnd.nextInt(SURPRISES.size)
                surpriseCell = dirty[rnd.nextInt(dirty.size)]
            }
        }
        save()
    }

    /**
     * A rub with the chosen tool around (cx, cy), in cells, as strong as the finger moved. Answers a hint to show when
     * the tool can't clean what's under it, or null.
     */
    fun rub(cx: Float, cy: Float, strength: Float): Int {
        if (done) return 0
        var wrong = 0
        var did = false
        val r = 1.7f
        for (y in (cy - r).toInt()..(cy + r).toInt()) for (x in (cx - r).toInt()..(cx + r).toInt()) {
            if (x !in 0 until cols || y !in 0 until rows) continue
            val d = hypot(x + 0.5f - cx, (y + 0.5f - cy) * 1.4f)
            if (d > r) continue
            val f = strength * (1f - d / r * 0.5f)
            val i = y * cols + x
            val hasDirt = dirt[i] > SPECK
            when (tool) {
                SPONGE -> when {
                    hasDirt && (kind[i] == MUD || kind[i] == DROPPINGS) -> { dirt[i] -= f; soap[i] = min(1f, soap[i] + f * 0.8f); did = true }
                    hasDirt && kind[i] == LEAVES -> { dirt[i] -= f * 0.2f; wrong = HINT_HOSE }
                    hasDirt && kind[i] == GUM -> { dirt[i] -= f * 0.05f; wrong = HINT_BRUSH }
                }
                BRUSH -> when {
                    hasDirt && kind[i] == GUM -> { dirt[i] -= f; did = true }
                    hasDirt && kind[i] == LEAVES -> { dirt[i] -= f * 0.4f; did = true }
                    hasDirt -> { dirt[i] -= f * 0.15f; wrong = HINT_SPONGE }
                }
                HOSE -> {
                    if (hasDirt && kind[i] == LEAVES) { dirt[i] -= f; did = true }
                    else if (hasDirt && kind[i] == GUM) wrong = HINT_BRUSH
                    else if (hasDirt) { dirt[i] -= f * 0.1f; wrong = HINT_SPONGE }
                    if (soap[i] > 0f) { soap[i] -= f * 1.3f; did = true }
                }
                POLISH -> {
                    if (hasDirt) wrong = if (kind[i] == GUM) HINT_BRUSH else if (kind[i] == LEAVES) HINT_HOSE else HINT_SPONGE
                    else if (soap[i] > SPECK) wrong = HINT_RINSE
                    else { shine[i] = min(1f, shine[i] + f * 1.2f); did = true }
                }
            }
            // Specks too faint to see count as clean, so a bus that looks clean is clean.
            if (dirt[i] <= SPECK) dirt[i] = 0f
            if (soap[i] <= SPECK) soap[i] = 0f
        }
        if (surprise >= 0 && !surpriseFound && around(surpriseCell) < 0.15f) {
            surpriseFound = true
            found.add(surprise)
            return FOUND
        }
        if (isClean() && shined() >= 0.85f) {
            done = true
            washed++
            save()
            return DONE
        }
        if (tool != POLISH && isClean()) return HINT_POLISH
        return if (did) 0 else wrong
    }

    /** The most dirt on a cell or its neighbours. */
    private fun around(c: Int): Float {
        var m = 0f
        val cx = c % cols
        val cy = c / cols
        for (y in cy - 1..cy + 1) for (x in cx - 1..cx + 1) {
            if (x in 0 until cols && y in 0 until rows) m = max(m, dirt[y * cols + x])
        }
        return m
    }

    fun isClean() = (0 until n).all { dirt[it] <= SPECK && soap[it] <= SPECK }

    /** The cells still dirty or soapy. */
    fun leftCells() = (0 until n).filter { dirt[it] > SPECK || soap[it] > SPECK }

    /** How much of the bus shines, from 0 to 1. */
    fun shined() = (0 until n).count { shine[it] >= 0.6f }.toFloat() / n

    fun save() {
        val d = StringBuilder(n); val k = StringBuilder(n); val s = StringBuilder(n); val sh = StringBuilder(n)
        for (i in 0 until n) {
            d.append(pack(dirt[i])); k.append(Character.forDigit(kind[i], 36))
            s.append(pack(soap[i])); sh.append(pack(shine[i]))
        }
        app.prefs.edit()
            .putString("wash.dirt", d.toString()).putString("wash.kind", k.toString())
            .putString("wash.soap", s.toString()).putString("wash.shine", sh.toString())
            .putInt("wash.type", busType).putInt("wash.color", busColor)
            .putInt("wash.surprise", surprise).putInt("wash.surpriseCell", surpriseCell)
            .putBoolean("wash.surpriseFound", surpriseFound).putBoolean("wash.done", done)
            .putInt("wash.washed", washed).putString("wash.found", found.joinToString(","))
            .putInt("wash.tool", tool)
            .apply()
    }

    private fun pack(v: Float) = Character.forDigit((v.coerceIn(0f, 1f) * 35f + 0.5f).toInt(), 36)
    private fun unpack(c: Char) = (Character.digit(c, 36).coerceAtLeast(0) / 35f)

    override fun pause() {
        if (loaded) save()
    }

    override fun makeView(context: Context): View {
        ensureLoaded()
        if (done) newBus() // closed while the last one drove off
        return BusWashView(context, app, this)
    }

    override fun howTo() = if (app.hebrew()) listOf(
        "👆 שפשפו את האוטובוס עם האצבע",
        "🧽 ספוג: בוץ ולשלשת ציפורים (משאיר סבון)",
        "🧹 מברשת: מסטיק",
        "🚿 צינור: עלים וסבון",
        "✨ הברקה: כשהכול נקי, שפשפו עד שהאוטובוס מבריק, והוא ייסע",
        "🔍 לפעמים מסתתרת תמונה מתחת ללכלוך: אספו את כל השש",
    ) else listOf(
        "👆 Rub the bus with your finger",
        "🧽 Sponge: mud and bird droppings (it leaves soap)",
        "🧹 Brush: gum",
        "🚿 Hose: leaves and soap",
        "✨ Polish: once it's all clean, rub until it shines, and it drives off",
        "🔍 Sometimes a picture hides under the dirt: find all six",
    )

    override fun firstTimeHowTo(): Boolean {
        if (app.prefs.getBoolean("wash.howto", false)) return false
        app.prefs.edit().putBoolean("wash.howto", true).apply()
        return true
    }

    companion object {
        /** Dirt or soap this faint or less is clean (and is hard to see anyway). */
        const val SPECK = 0.1f
        const val SPONGE = 0
        const val BRUSH = 1
        const val HOSE = 2
        const val POLISH = 3
        const val NONE = 0
        const val MUD = 1
        const val LEAVES = 2
        const val DROPPINGS = 3
        const val GUM = 4
        const val REGULAR = 0
        const val MINI = 1
        const val BENDY = 2
        const val DOUBLE = 3
        // What rub() answers.
        const val HINT_SPONGE = 1
        const val HINT_BRUSH = 2
        const val HINT_HOSE = 3
        const val HINT_RINSE = 4
        const val HINT_POLISH = 5
        const val FOUND = 6
        const val DONE = 7
        const val HINT_CLEAN_FIRST = 8
        val SURPRISES = arrayOf("🐱", "🐶", "⭐", "👋", "❤️", "🦆")
        val COLORS = intArrayOf(
            0xFF1D9E75.toInt(), 0xFF378ADD.toInt(), 0xFFEF9F27.toInt(), 0xFFD85A30.toInt(),
            0xFF7F77DD.toInt(), 0xFF639922.toInt(), 0xFFD4537E.toInt(),
        )
    }
}

class BusWashView(context: Context, private val app: App, private val m: BusWash) : LinearLayout(context), PlayView {
    private val ui = app.kav.ui()
    private val scoreText = TextView(context)
    private val message = TextView(context)
    private val frame = FrameLayout(context)
    private val tools = LinearLayout(context)
    private val toolViews = ArrayList<ToolButton>()
    private val board = WashBoard(context, app, m, { answer -> answered(answer) }, { rubbed() })
    private val hide = Runnable { message.animate().alpha(0f).setDuration(200).withEndAction { message.visibility = View.GONE }.start() }
    private var wasClean = false

    init {
        orientation = VERTICAL
        val p = app.dp(context, 10f).toInt()
        setPadding(p, 0, p, p)
        scoreText.apply {
            setTextColor(ui.color("textSecondary"))
            textSize = ui.textSize("subhead")
            fitOneLine(this, ui.textSize("subhead"))
            setPaddingRelative(0, p / 2, infoSpace(app, context), p / 2)
        }
        addView(scoreText, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        frame.addView(board, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        messageBand(app, context, message)
        message.visibility = View.GONE
        frame.addView(message, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        addView(frame, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        tools.orientation = HORIZONTAL
        tools.setPadding(0, p / 2, 0, 0)
        val names = arrayOf(
            "🧽" to app.t("Sponge", "ספוג"), "🧹" to app.t("Brush", "מברשת"),
            "🚿" to app.t("Hose", "צינור"), "✨" to app.t("Polish", "הברקה"),
        )
        for ((i, pair) in names.withIndex()) {
            val b = ToolButton(context, app, pair.first, pair.second) {
                if (i == BusWash.POLISH && !m.isClean()) {
                    answered(BusWash.HINT_CLEAN_FIRST)
                } else {
                    m.tool = i
                    select()
                }
            }
            toolViews.add(b)
            tools.addView(b, LayoutParams(0, app.dp(context, 58f).toInt(), 1f).apply { marginStart = p / 3; marginEnd = p / 3 })
        }
        addView(tools, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        wasClean = m.isClean()
        select()
        update()
    }

    override fun playAreas(): List<View> = listOf(frame, tools)

    private fun select() {
        val clean = m.isClean()
        for ((i, b) in toolViews.withIndex()) b.setState(i == m.tool, i == BusWash.POLISH && !clean)
    }

    /** After every rub: the score line, and the polish button lights up the moment the bus is clean. */
    private fun rubbed() {
        val clean = m.isClean()
        if (clean != wasClean) {
            wasClean = clean
            if (!clean && m.tool == BusWash.POLISH) m.tool = BusWash.SPONGE
            select()
        }
        update()
    }

    private fun update() {
        val found = BusWash.SURPRISES.indices.filter { it in m.found }.joinToString("") { BusWash.SURPRISES[it] }
        val shine = if (m.isClean() && !m.done) app.t(" · Shine ${(m.shined() / 0.85f * 100).toInt().coerceAtMost(100)}%",
            " · ברק ${(m.shined() / 0.85f * 100).toInt().coerceAtMost(100)}%") else ""
        scoreText.text = app.t("Washed ${m.washed} · Found ${m.found.size}/${BusWash.SURPRISES.size} $found$shine",
            "נשטפו ${m.washed} · מצאתם ${m.found.size}/${BusWash.SURPRISES.size} $found$shine")
    }

    private fun answered(answer: Int) {
        val text = when (answer) {
            BusWash.HINT_SPONGE -> app.t("Mud and droppings come off with the sponge 🧽", "בוץ ולשלשת יורדים עם הספוג 🧽")
            BusWash.HINT_BRUSH -> app.t("Gum needs the brush 🧹", "מסטיק צריך מברשת 🧹")
            BusWash.HINT_HOSE -> app.t("Leaves wash off with the hose 🚿", "עלים נשטפים בצינור 🚿")
            BusWash.HINT_RINSE -> app.t("Rinse the soap with the hose 🚿", "שטפו את הסבון בצינור 🚿")
            BusWash.HINT_POLISH -> app.t("All clean! Now polish it ✨", "נקי! עכשיו הבריקו ✨")
            BusWash.HINT_CLEAN_FIRST -> app.t("Clean it first, then polish ✨", "קודם מנקים, אחר כך מבריקים ✨")
            BusWash.FOUND -> app.t("You found a ${surpriseName()}!", "מצאתם ${surpriseName()}!")
            BusWash.DONE -> app.t("Toot toot! Sparkling clean", "טוט טוט! מבריק")
            else -> null
        }
        rubbed()
        if (answer == BusWash.DONE) post { select() }
        if (text == null) return
        if (message.visibility == View.VISIBLE && message.text == text) {
            removeCallbacks(hide); postDelayed(hide, 1800); return
        }
        message.text = text
        message.alpha = 1f
        message.visibility = View.VISIBLE
        removeCallbacks(hide)
        postDelayed(hide, if (answer == BusWash.DONE || answer == BusWash.FOUND) 2200L else 1800L)
    }

    private fun surpriseName(): String {
        val he = arrayOf("חתול 🐱", "כלב 🐶", "כוכב ⭐", "נוסע מנופף 👋", "לב ❤️", "ברווז 🦆")
        val en = arrayOf("cat 🐱", "dog 🐶", "star ⭐", "waving passenger 👋", "heart ❤️", "duck 🦆")
        val i = m.surprise.coerceIn(0, en.size - 1)
        return app.t(en[i], he[i])
    }

    /** A new bus pulled in: tools and score start over for it. */
    fun newBusShown() {
        wasClean = m.isClean()
        select()
        update()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(hide)
        m.pause()
        super.onDetachedFromWindow()
    }
}

/** A tool in the row: a big emoji with its name under it, lit in Kav's accent when chosen, faded when it can't be used yet. */
class ToolButton(context: Context, private val app: App, emoji: String, label: String, private val action: () -> Unit) : TextView(context) {
    private val ui = app.kav.ui()

    init {
        val all = "$emoji\n$label"
        text = android.text.SpannableString(all).apply {
            setSpan(android.text.style.RelativeSizeSpan(1.9f), 0, emoji.length, 0)
        }
        textSize = 12f
        setTextColor(ui.color("text"))
        gravity = Gravity.CENTER
        setLineSpacing(0f, 0.9f)
        contentDescription = label
        isClickable = true
        setOnClickListener { action() }
    }

    fun setState(chosen: Boolean, faded: Boolean) {
        val r = app.dp(context, 14f)
        background = GradientDrawable().apply {
            cornerRadius = r
            if (chosen) {
                setColor(withAlpha(ui.color("accent"), 0x33))
                setStroke(app.dp(context, 2f).toInt(), ui.color("accent"))
            } else {
                setColor(ui.color("fill"))
            }
        }
        alpha = if (faded) 0.4f else 1f
        animate().scaleX(if (chosen) 1.06f else 1f).scaleY(if (chosen) 1.06f else 1f).setDuration(150).start()
    }
}

class WashBoard(
    context: Context,
    private val app: App,
    private val m: BusWash,
    private val answered: (Int) -> Unit,
    private val rubbed: () -> Unit,
) : View(context) {
    private val ui = app.kav.ui()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val rect = RectF()
    private val body = RectF()
    private val leaf = android.graphics.Path()
    private val gloss = android.graphics.Path()
    private var lastX = 0f
    private var lastY = 0f
    private var drive = 0f // the bus's offset while it drives off and the next one pulls in, in widths
    private var driveAnim: ValueAnimator? = null
    private var lastAnswer = 0
    private var lastAnswerAt = 0L

    init {
        contentDescription = m.title()
    }

    /** Where the bus's side is, by its shape, fitted to the board. */
    private fun place() {
        val aspect = when (m.busType) { BusWash.MINI -> 2.0f; BusWash.BENDY -> 3.4f; BusWash.DOUBLE -> 1.8f; else -> 2.6f }
        val maxW = width * 0.92f
        val maxH = height * 0.72f
        var w = maxW
        var h = w / aspect
        if (h > maxH) { h = maxH; w = h * aspect }
        val left = (width - w) / 2f + drive * width
        val top = (height - h) / 2f - height * 0.04f
        body.set(left, top, left + w, top + h)
    }

    override fun onDraw(canvas: Canvas) {
        if (width == 0 || height == 0) return
        place()
        val b = body
        val cw = b.width() / m.cols
        val ch = b.height() / m.rows
        val wheel = min(cw * 1.6f, b.height() * 0.13f)

        // Wheels, under the body.
        paint.color = 0xFF2C2C2A.toInt()
        val wheels = if (m.busType == BusWash.BENDY) floatArrayOf(0.12f, 0.42f, 0.62f, 0.88f) else floatArrayOf(0.17f, 0.83f)
        for (f in wheels) canvas.drawCircle(b.left + b.width() * f, b.bottom, wheel, paint)
        paint.color = 0xFFB4B2A9.toInt()
        for (f in wheels) canvas.drawCircle(b.left + b.width() * f, b.bottom, wheel * 0.4f, paint)

        // The body, its windows, door and lights.
        paint.color = m.busColor
        canvas.drawRoundRect(b, ch * 1.4f, ch * 1.4f, paint)
        paint.color = 0xFFDDEFF7.toInt()
        val windowRows = if (m.busType == BusWash.DOUBLE) listOf(0.1f, 0.52f) else listOf(0.14f)
        val winH = if (m.busType == BusWash.DOUBLE) 0.28f else 0.36f
        for (top in windowRows) {
            var x = b.left + b.width() * 0.05f
            val end = b.left + b.width() * 0.84f
            val ww = b.width() * (if (m.busType == BusWash.MINI) 0.17f else 0.11f)
            while (x + ww <= end) {
                rect.set(x, b.top + b.height() * top, x + ww * 0.88f, b.top + b.height() * (top + winH))
                canvas.drawRoundRect(rect, ch * 0.4f, ch * 0.4f, paint)
                x += ww
            }
        }
        paint.color = 0xFF2C2C2A.toInt()
        rect.set(b.left + b.width() * 0.87f, b.top + b.height() * 0.1f, b.right - b.width() * 0.025f, b.top + b.height() * 0.55f)
        canvas.drawRoundRect(rect, ch * 0.4f, ch * 0.4f, paint)
        paint.color = withAlpha(0xFF2C2C2A.toInt(), 0x55)
        rect.set(b.left + b.width() * 0.62f, b.top + b.height() * (if (m.busType == BusWash.DOUBLE) 0.52f else 0.58f), b.left + b.width() * 0.7f, b.bottom - ch * 0.5f)
        if (m.busType != BusWash.DOUBLE) canvas.drawRoundRect(rect, ch * 0.3f, ch * 0.3f, paint)
        if (m.busType == BusWash.BENDY) {
            paint.color = 0xFF2C2C2A.toInt()
            canvas.drawRect(b.left + b.width() * 0.5f - cw * 0.6f, b.top + ch, b.left + b.width() * 0.5f + cw * 0.6f, b.bottom - ch, paint)
        }
        paint.color = 0xFFFAC775.toInt()
        canvas.drawCircle(b.right - b.width() * 0.03f, b.bottom - b.height() * 0.18f, ch * 0.45f, paint)

        // The surprise, under the dirt.
        if (m.surprise >= 0) {
            val sx = b.left + (m.surpriseCell % m.cols + 0.5f) * cw
            val sy = b.top + (m.surpriseCell / m.cols + 0.5f) * ch
            text.textSize = ch * 2.4f
            text.color = 0xFF000000.toInt()
            canvas.drawText(BusWash.SURPRISES[m.surprise], sx, sy + ch * 0.85f, text)
        }

        // Soap and dirt, cell by cell. Each cell's blobs sit a little off its middle, so it looks splashed on.
        canvas.save()
        canvas.clipRect(b.left - cw, b.top - ch, b.right + cw, b.bottom + ch)
        for (i in 0 until m.cols * m.rows) {
            val x = b.left + (i % m.cols + 0.5f) * cw
            val y = b.top + (i / m.cols + 0.5f) * ch
            val j1 = jitter(i, 1) * cw * 0.35f
            val j2 = jitter(i, 2) * ch * 0.35f
            val d = m.dirt[i]
            if (d > BusWash.SPECK) {
                val size = cw * 0.95f * sqrt(d)
                val a = (150 + d * 105).toInt()
                when (m.kind[i]) {
                    BusWash.MUD -> {
                        // Brown blobs with darker clumps.
                        paint.color = withAlpha(0xFF8A5A2B.toInt(), a)
                        canvas.drawCircle(x + j1, y + j2, size, paint)
                        canvas.drawCircle(x - j2, y + j1, size * 0.75f, paint)
                        paint.color = withAlpha(0xFF5C3A1A.toInt(), a)
                        canvas.drawCircle(x + j1 * 0.4f, y + j2 * 0.4f, size * 0.38f, paint)
                    }
                    BusWash.LEAVES -> {
                        // A leaf: a pointed oval with a midrib, green or autumn yellow.
                        val lw = cw * (if ((i + i / m.cols) % 2 == 0) 1.5f else 0.95f) * sqrt(d)
                        canvas.save()
                        canvas.translate(x + j1, y + j2)
                        canvas.rotate(jitter(i, 3) * 80f)
                        paint.color = withAlpha(if (i % 3 == 0) 0xFFD99A1E.toInt() else 0xFF4E8C1E.toInt(), a)
                        leaf.reset()
                        leaf.moveTo(-lw, 0f)
                        leaf.quadTo(0f, -lw * 0.6f, lw, 0f)
                        leaf.quadTo(0f, lw * 0.6f, -lw, 0f)
                        canvas.drawPath(leaf, paint)
                        paint.color = withAlpha(0xFF2E5410.toInt(), a)
                        paint.strokeWidth = lw * 0.09f
                        canvas.drawLine(-lw * 0.85f, 0f, lw * 0.85f, 0f, paint)
                        canvas.restore()
                    }
                    BusWash.DROPPINGS -> {
                        // A white splat with drips and a grey middle (smaller on every other spot, so they don't pile up).
                        val size = if (i % 2 == 0) size else size * 0.6f
                        paint.color = withAlpha(0xFFFAFAF7.toInt(), a)
                        canvas.drawCircle(x + j1, y + j2, size * 0.85f, paint)
                        canvas.drawCircle(x + j1 + size * 0.7f, y + j2 + size * 0.35f, size * 0.25f, paint)
                        canvas.drawCircle(x + j1 - size * 0.55f, y + j2 + size * 0.6f, size * 0.2f, paint)
                        canvas.drawCircle(x + j1 - size * 0.2f, y + j2 - size * 0.75f, size * 0.18f, paint)
                        paint.color = withAlpha(0xFF6F6E68.toInt(), a)
                        canvas.drawCircle(x + j1 + size * 0.1f, y + j2 + size * 0.05f, size * 0.28f, paint)
                    }
                    BusWash.GUM -> {
                        // Bright pink, with a shiny spot.
                        paint.color = withAlpha(0xFFE8559A.toInt(), a)
                        canvas.drawCircle(x + j1 * 0.4f, y + j2 * 0.4f, size * 0.8f, paint)
                        paint.color = withAlpha(0xFFFFFFFF.toInt(), (a * 0.8f).toInt())
                        canvas.drawCircle(x + j1 * 0.4f - size * 0.28f, y + j2 * 0.4f - size * 0.28f, size * 0.2f, paint)
                    }
                }
            }
            if (m.soap[i] > BusWash.SPECK) {
                // Soap: little bubbles with a rim.
                val sa = (90 + m.soap[i] * 150).toInt()
                val r1 = cw * 0.42f * sqrt(m.soap[i]) + cw * 0.12f
                paint.color = withAlpha(0xFFFFFFFF.toInt(), sa)
                canvas.drawCircle(x - j1, y - j2, r1, paint)
                canvas.drawCircle(x + j2 * 0.8f, y + j1 * 0.8f, r1 * 0.6f, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = cw * 0.06f
                paint.color = withAlpha(0xFF85B7EB.toInt(), sa / 2)
                canvas.drawCircle(x - j1, y - j2, r1, paint)
                paint.style = Paint.Style.FILL
            }
        }
        canvas.restore()

        // Shine: a glossy streak across the body that grows with the polish, and little four-point glints where it shines.
        val shined = m.shined()
        if (shined > 0.02f) {
            canvas.save()
            canvas.clipRect(b)
            paint.color = withAlpha(0xFFFFFFFF.toInt(), (min(1f, shined / 0.85f) * 80).toInt())
            val sw = b.width() * 0.12f
            for (k in 0 until 2) {
                val sx = b.left + b.width() * (0.25f + k * 0.4f)
                gloss.reset()
                gloss.moveTo(sx, b.bottom); gloss.lineTo(sx + sw, b.bottom)
                gloss.lineTo(sx + sw * 2.2f, b.top); gloss.lineTo(sx + sw * 1.2f, b.top); gloss.close()
                canvas.drawPath(gloss, paint)
            }
            canvas.restore()
        }
        for (i in 0 until m.cols * m.rows) {
            if (m.shine[i] < 0.6f || (i * 7 + i / m.cols) % 9 != 0) continue
            val x = b.left + (i % m.cols + 0.5f) * cw + jitter(i, 4) * cw * 0.4f
            val y = b.top + (i / m.cols + 0.5f) * ch + jitter(i, 5) * ch * 0.4f
            glint(canvas, x, y, ch * 0.9f * m.shine[i], (m.shine[i] * 230).toInt())
        }

        // A few spots left: a soft ring round them, so they're easy to find.
        if (!m.done && drive == 0f) {
            val left = m.leftCells()
            if (left.isNotEmpty() && left.size <= 8) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = cw * 0.25f
                paint.color = withAlpha(ui.color("accent"), 0x99)
                for (i in left) {
                    val x = b.left + (i % m.cols + 0.5f) * cw
                    val y = b.top + (i / m.cols + 0.5f) * ch
                    canvas.drawCircle(x, y, cw * 1.6f, paint)
                }
                paint.style = Paint.Style.FILL
            }
        }

        // Sparkles once it's done.
        if (m.done) {
            text.textSize = ch * 2.6f
            for (k in 0 until 5) {
                val fx = b.left + b.width() * (0.1f + 0.2f * k)
                val fy = b.top - ch * (1f + (k % 2) * 1.2f)
                canvas.drawText("✨", fx, fy, text)
            }
        }
    }

    /** A four-point twinkle. */
    private fun glint(c: Canvas, x: Float, y: Float, r: Float, alpha: Int) {
        paint.color = withAlpha(0xFFFFFFFF.toInt(), alpha.coerceIn(0, 255))
        gloss.reset()
        gloss.moveTo(x, y - r)
        gloss.quadTo(x, y, x + r * 0.7f, y)
        gloss.quadTo(x, y, x, y + r)
        gloss.quadTo(x, y, x - r * 0.7f, y)
        gloss.quadTo(x, y, x, y - r)
        c.drawPath(gloss, paint)
    }

    /** A steady little offset for a cell, from -1 to 1, the same every time. */
    private fun jitter(i: Int, salt: Int): Float {
        var h = i * 374761393 + salt * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        return ((h ushr 8) and 0xFFFF) / 32767.5f - 1f
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (m.done || driveAnim != null) return true
        when (e.actionMasked) {
            // Rubbing starts once the finger moves, so the first finger of a pinch (zooming the window) doesn't rub.
            MotionEvent.ACTION_DOWN -> { lastX = e.x; lastY = e.y }
            MotionEvent.ACTION_MOVE -> {
                val moved = hypot(e.x - lastX, e.y - lastY)
                if (moved > 2f) {
                    rubAt(e.x, e.y, (moved / (body.width() / m.cols * 3f)).coerceIn(0.05f, 0.35f))
                    lastX = e.x; lastY = e.y
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> m.save()
        }
        return true
    }

    private fun rubAt(x: Float, y: Float, strength: Float) {
        place()
        val cx = (x - body.left) / (body.width() / m.cols)
        val cy = (y - body.top) / (body.height() / m.rows)
        if (cx < -2 || cy < -2 || cx > m.cols + 2 || cy > m.rows + 2) return
        val answer = m.rub(cx, cy, strength)
        invalidate()
        rubbed()
        if (answer == BusWash.DONE) driveOff()
        // Hints only now and then, so they don't flicker while rubbing.
        val now = System.currentTimeMillis()
        if (answer != 0 && (answer != lastAnswer || now - lastAnswerAt > 2500 || answer >= BusWash.FOUND)) {
            lastAnswer = answer
            lastAnswerAt = now
            answered(answer)
        }
    }

    /** The clean bus shines a moment, drives off to the side, and the next one pulls in from the other. */
    private fun driveOff() {
        driveAnim?.cancel()
        var swapped = false
        driveAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2200
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                val a = it.animatedValue as Float
                drive = when {
                    a < 0.35f -> 0f
                    a < 0.7f -> (a - 0.35f) / 0.35f * 1.2f
                    else -> {
                        if (!swapped) { swapped = true; m.newBus(); (parent?.parent as? BusWashView)?.newBusShown() }
                        -(1f - (a - 0.7f) / 0.3f) * 1.2f
                    }
                }
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (!swapped) { m.newBus(); (parent?.parent as? BusWashView)?.newBusShown() }
                    drive = 0f
                    driveAnim = null
                    invalidate()
                }
            })
            start()
        }
    }

    override fun onDetachedFromWindow() {
        driveAnim?.cancel() // onAnimationEnd brings the next bus
        super.onDetachedFromWindow()
    }
}
