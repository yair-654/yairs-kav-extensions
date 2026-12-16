package yair.myjourneys

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout

/** A screen of My Journeys over Kav's, the whole of it: its own window, so Back (button or gesture) closes just this one. */
internal open class Full(protected val look: Look) : Dialog(look.c.activity() ?: look.c, android.R.style.Theme_Material_NoActionBar) {
    protected val root = object : FrameLayout(look.c) {
        override fun onApplyWindowInsets(i: WindowInsets): WindowInsets { insets(i); return i }
    }
    protected var top = 0
    /** How to open this page again in Kav's new look, when that changes while it's open. Null for one that has a look of its own. */
    protected open val again: ((Look) -> Unit)? = null
    private val watch = object : Runnable {
        override fun run() {
            if (!isShowing) return
            val a = again
            if (a != null && look.old()) { a(look.now()); dismiss() } else root.postDelayed(this, 700)
        }
    }
    protected var bottom = 0
    private var onInsets: (() -> Unit)? = null

    @Suppress("DEPRECATION")
    private fun insets(i: WindowInsets) {
        if (Build.VERSION.SDK_INT >= 30) {
            val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()); top = b.top; bottom = b.bottom
            root.setPadding(b.left, 0, b.right, 0)
        } else { top = i.systemWindowInsetTop; bottom = i.systemWindowInsetBottom }
        onInsets?.invoke()
    }

    /** dark: light marks on the status bar. */
    @Suppress("DEPRECATION")
    protected fun open(content: View, color: Int, dark: Boolean, whenInsets: () -> Unit) {
        onInsets = whenInsets
        root.layoutDirection = if (look.rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        root.setBackgroundColor(color)
        root.addView(content, FrameLayout.LayoutParams(FILL, FILL))
        setContentView(root, android.view.ViewGroup.LayoutParams(FILL, FILL))
        window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(color))
            w.setLayout(FILL, FILL)
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            w.statusBarColor = Color.TRANSPARENT
            w.navigationBarColor = Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= 29) { w.isNavigationBarContrastEnforced = false }
            if (Build.VERSION.SDK_INT >= 28) w.attributes = w.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
            var f = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            if (!dark) { f = f or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR; if (Build.VERSION.SDK_INT >= 26) f = f or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR }
            w.decorView.systemUiVisibility = f
        }
        whenInsets()
        root.postDelayed(watch, 700)
        try { show() } catch (e: WindowManager.BadTokenException) { /* Kav's screen closed meanwhile. */ }
    }

    /** Told once the screen's edges are known, for a page that scrolls itself. */
    protected open fun settled() {}

    /** A page under a title with Back. content scrolls when it is taller than the screen. */
    protected fun page(title: String, content: View, scroll: Boolean = true, end: View? = null) {
        val bar = look.row().apply {
            setPadding(px(12f), px(6f), px(12f), px(6f))
            addView(look.iconButton(Icon.BACK, look.t.t("Back", "חזרה")) { dismiss() }, LinearLayout.LayoutParams(px(44f), px(44f)))
            addView(look.label(title, 20f, 600, lines = 1), LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = px(12f); marginEnd = px(8f) })
            end?.let { addView(it, LinearLayout.LayoutParams(px(44f), px(44f))) }
        }
        val body = if (scroll) android.widget.ScrollView(look.c).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            addView(content, FrameLayout.LayoutParams(FILL, WRAP))
        } else content
        val all = LinearLayout(look.c).apply {
            orientation = LinearLayout.VERTICAL
            addView(bar, LinearLayout.LayoutParams(FILL, WRAP))
            addView(body, LinearLayout.LayoutParams(FILL, 0, 1f))
        }
        open(all, look.bg, !look.light) {
            all.setPadding(0, top, 0, 0)
            if (scroll) body.setPadding(px(16f), px(4f), px(16f), bottom + px(24f))
            settled()
        }
    }

    protected fun px(v: Float) = look.px(v)
}

/** The map on the whole screen, to move and zoom. */
internal class MapPage(look: Look, trips: List<Trip>, title: String) : Full(look) {
    override val again = { l: Look -> MapPage(l, trips, title); Unit }
    init { page(title, RouteMap(look, trips, explore = true), scroll = false) }
}
