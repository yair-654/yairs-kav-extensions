package yair.myjourneys

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * The recap, on the whole screen. A tap goes on, a tap on the start side goes back, and holding a finger down stops it.
 * A song goes with it (Song), with a button to turn it off that stays as the rider left it. The last slide stays until the
 * rider leaves; the song fades out on it.
 */
internal class Story(look: Look, private val core: Core, private val stats: Stats, private val slides: List<Slide>) : Full(look) {
    private val t = look.t
    private val view = StoryView()
    private val foot = look.row()

    init {
        val all = FrameLayout(look.c)
        all.addView(view, FrameLayout.LayoutParams(FILL, FILL))
        all.addView(foot, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        val close = look.iconButton(Icon.CLOSE, t.t("Close", "סגירה")) { dismiss() }
        all.addView(close, FrameLayout.LayoutParams(px(44f), px(44f), Gravity.TOP or Gravity.END))
        val sound = FrameLayout(look.c)
        all.addView(sound, FrameLayout.LayoutParams(px(44f), px(44f), Gravity.TOP or Gravity.END))
        fun speaker() {
            val s = slides[view.at]
            val on = core.song.playing
            sound.removeAllViews()
            sound.addView(Icon(look.c, if (on) Icon.SOUND else Icon.MUTE, s.ink), FrameLayout.LayoutParams(px(22f), px(22f), Gravity.CENTER))
            look.tappable(sound, look.shape(s.ink.alpha(.14f), 22f), if (on) t.t("Turn the sound off", "השתקה") else t.t("Turn the sound on", "הפעלת הצליל")) {
                if (core.song.playing) { core.song.on = false; core.song.stop() } else { core.song.on = true; core.song.start(look.c.activity(), asked = true) }
                speaker()
            }
        }
        fun recolor() {
            val s = slides[view.at]
            close.background = look.shape(s.ink.alpha(.14f), 22f)
            (close as FrameLayout).apply { removeAllViews(); addView(Icon(look.c, Icon.CLOSE, s.ink), FrameLayout.LayoutParams(px(20f), px(20f), Gravity.CENTER)) }
            foot.removeAllViews()
            foot.addView(Icon(look.c, Icon.SHARE, s.ink), LinearLayout.LayoutParams(px(18f), px(18f)))
            foot.addView(look.label(t.t("Share", "שיתוף"), 15f, 700, s.ink), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = px(8f) })
            look.tappable(foot, look.shape(s.ink.alpha(.14f), 22f), t.t("Share this picture", "שיתוף התמונה")) { share() }
            foot.setPadding(px(20f), px(12f), px(20f), px(12f))
            speaker()
        }
        view.moved = ::recolor
        view.ended = { core.song.fade() }
        // The volume buttons change the song's own volume, the media one.
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        look.c.activity()?.let { setOwnerActivity(it) }
        setOnDismissListener { core.song.stop() }
        core.song.start(look.c.activity())
        recolor()
        // The song can stop by itself (a call, headphones out), and the button says so.
        root.postDelayed(object : Runnable { var was = core.song.playing; override fun run() { if (!isShowing) return; if (core.song.playing != was) { was = core.song.playing; speaker() }; root.postDelayed(this, 500) } }, 500)
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        open(all, slides[0].bg, true) {
            (close.layoutParams as FrameLayout.LayoutParams).apply { topMargin = top + px(22f); marginEnd = px(14f) }.let { close.layoutParams = it }
            (sound.layoutParams as FrameLayout.LayoutParams).apply { topMargin = top + px(22f); marginEnd = px(68f) }.let { sound.layoutParams = it }
            (foot.layoutParams as FrameLayout.LayoutParams).apply { bottomMargin = bottom + px(18f) }.let { foot.layoutParams = it }
            view.insetTop = top; view.invalidate()
        }
        if (!isShowing) core.song.stop()
    }

    private fun share() {
        view.paused = true
        val at = view.at
        core.io {
            // Drawn again for sharing, with towns in place of stops and addresses.
            val safe = Recap.slides(stats, t, core.today(), safe = true)
            val s = safe.firstOrNull { it.id == slides[at].id } ?: safe.last()
            val picture = picture(s, t)
            core.ui { Share.picture(look.c, picture, core); view.paused = false; view.invalidate() }
        }
    }

    private inner class StoryView : View(look.c) {
        var at = 0
        var insetTop = 0
        var moved: () -> Unit = {}
        var ended: () -> Unit = {}
        private var settled: Bitmap? = null
        private var settledAt = -1
        var paused = false
        private var held = false
        private var over = false
        private var since = 0f
        private var last = 0L
        private val still = !android.animation.ValueAnimator.areAnimatorsEnabled()
        /** With a screen reader on, a slide waits for the rider. */
        private val reader = look.c.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)

        init { contentDescription = slides[0].say; isClickable = true; accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE }

        private fun go(to: Int) {
            since = 0f
            if (to !in slides.indices) return
            if (to != at) { at = to; contentDescription = slides[at].say; moved() }
            invalidate()
        }

        override fun onDraw(c: Canvas) {
            val now = SystemClock.uptimeMillis()
            if (last != 0L && !held && !paused) since += (now - last).coerceAtMost(64) / 1000f
            last = now
            val s = slides[at]
            if (since >= s.seconds && at < slides.lastIndex && !reader) { go(at + 1); return }
            if (s.still < 60f && (still || since > s.still)) {
                // Nothing in it moves any more: one picture of it is enough until the next.
                if (settledAt != at || settled == null) { settled = (settled?.takeIf { it.width == width && it.height == height } ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)).also { paint(Canvas(it), s, t, width.toFloat(), height.toFloat(), 99f) }; settledAt = at }
                c.drawBitmap(settled!!, 0f, 0f, null)
            } else paint(c, s, t, width.toFloat(), height.toFloat(), if (still) 99f else since)
            if (at == slides.lastIndex && since > 9f && !over) { over = true; ended() }
            // Where in the recap this is.
            val d = look.dp(1f)
            val edge = 14 * d; val gap = 4 * d; val w = (width - 2 * edge - gap * (slides.size - 1)) / slides.size; val y = insetTop + 10 * d
            for (i in slides.indices) {
                val l = edge + i * (w + gap)
                fun bar(from: Float, to: Float) = if (look.rtl) RectF(width - to, y, width - from, y + 3 * d) else RectF(from, y, to, y + 3 * d)
                p.color = s.ink.alpha(.28f); c.drawRoundRect(bar(l, l + w), 2 * d, 2 * d, p)
                val full = if (i < at) 1f else if (i > at) 0f else if (at == slides.lastIndex) 1f else (since / s.seconds).coerceIn(0f, 1f)
                if (full > 0) { p.color = s.ink; c.drawRoundRect(bar(l, l + w * full), 2 * d, 2 * d, p) }
            }
            if (isAttachedToWindow) { if (at == slides.lastIndex && since > 3.2f) { if (!over) postInvalidateDelayed(60) } else postInvalidateOnAnimation() }
        }

        private var downAt = 0L
        private var downX = 0f
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { held = true; downAt = SystemClock.uptimeMillis(); downX = e.x }
                MotionEvent.ACTION_CANCEL -> { held = false; invalidate() }
                MotionEvent.ACTION_UP -> {
                    held = false
                    val dx = if (look.rtl) downX - e.x else e.x - downX
                    val x = if (look.rtl) width - e.x else e.x
                    when {
                        dx < -look.dp(50f) -> go(at + 1)
                        dx > look.dp(50f) -> go(maxOf(0, at - 1))
                        SystemClock.uptimeMillis() - downAt > 350 -> {}
                        x < width * .3f -> go(maxOf(0, at - 1))
                        else -> if (at < slides.lastIndex) go(at + 1)
                    }
                    invalidate()
                }
            }
            return true
        }

        override fun performClick(): Boolean { super.performClick(); if (at < slides.lastIndex) go(at + 1) else go(0); return true }
    }

    companion object {
        fun paint(c: Canvas, s: Slide, t: Texts, w: Float, h: Float, at: Float) {
            c.drawColor(s.bg)
            c.save()
            c.scale(w / 360f, w / 360f)
            val scene = Scene(c, 360f, h * 360f / w, at, t, 0f, 0f)
            s.draw(scene)
            c.restore()
        }

        /** 1080 by 1920, as stories are. */
        fun picture(s: Slide, t: Texts): Bitmap = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888).also { paint(Canvas(it), s, t, 1080f, 1920f, 99f) }
    }
}
