package yair.heroes

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import kav.kavapp.api.Kav
import org.json.JSONArray
import org.json.JSONObject

/**
 * The widget for the phone's home screen (API 5), drawn by Kav in its own look: under the title, one row for each thing,
 * like a button: "Show choger" (or Tzav 8; "Add your choger" while there's no photo), and "Pay in Zuzu" while Pay with
 * Zuzu is on, the photo first. Kav fits as many rows as the widget's height allows (40 dp each, under its title), so
 * where a launcher's two cells are too short for both, the rider makes it a cell taller. Each opens one of the extension's two screens in Kav (the
 * photo, or Zuzu), since only a screen of Kav's can show the photo bright and full size, or start another app.
 */
internal class Widget(
    private val kav: Kav,
    private val store: Store,
    private val config: Config,
) {
    companion object {
        const val ID = "soldiers"
    }

    fun register() {
        kav.widget(ID, object : Kav.Widget {
            override fun content(args: String): String {
                val t = Texts.of(kav)
                val photo = store.hasPhoto()
                val document = if (photo) JSONObject().put("page", "document") else JSONObject().put("settings", true)
                val rows = JSONArray()
                rows.put(JSONObject()
                    .put("title", if (photo) t.showDocument(config.tzav8, config.docChosen) else t.addDocument(config.tzav8, config.docChosen))
                    .put("icon", if (photo) "check" else "plus")
                    .put("action", document))
                if (config.zuzu) rows.put(JSONObject().put("title", t.payInZuzu).put("icon", "bus").put("action", JSONObject().put("page", "zuzu")))
                return JSONObject()
                    .put("title", t.name)
                    .put("rows", rows)
                    .put("action", document)
                    .toString()
            }
        })
    }

    /** Asks Kav to draw the widget again: a setting or the photo changed. */
    fun refresh() {
        try { kav.refreshWidget(ID) } catch (e: Exception) { kav.log("Widget: couldn't refresh: ${e.javaClass.simpleName}") }
    }
}

/** The extension's two screens, opened by the widget. Kav shows each under its own header, with Back. */
internal class Screens(
    private val kav: Kav,
    private val store: Store,
    private val config: Config,
) {
    fun register() {
        kav.screen("document", Kav.Screen { c, _ -> document(c) })
        kav.screen("zuzu", Kav.Screen { c, _ -> zuzu(c) })
    }

    /** The photo, as big as the screen allows, at full brightness while it shows. */
    private fun document(c: Context): View {
        val t = Texts.of(kav)
        val ui = kav.ui()
        if (!store.hasPhoto()) return column(c).apply { addView(ui.explain(c, t.noPhoto)) }
        val frame = FrameLayout(c).apply {
            setBackgroundColor(Color.BLACK)
            minimumHeight = c.resources.displayMetrics.heightPixels * 2 / 3
        }
        val image = ZoomImageView(c)
        frame.addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        var before: Viewer.Before? = null
        frame.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                before = v.context.activity()?.window?.let { Viewer.brighten(it) }
                val metrics = v.resources.displayMetrics
                val maxSide = maxOf(metrics.widthPixels, metrics.heightPixels) * 2
                Thread {
                    val bitmap = Viewer.decodeFitting(store.photo, maxSide)
                    onMain {
                        if (bitmap == null) return@onMain
                        if (frame.isAttachedToWindow) image.setImageBitmap(bitmap) else bitmap.recycle()
                    }
                }.start()
            }

            override fun onViewDetachedFromWindow(v: View) {
                val was = before
                if (was != null) v.context.activity()?.window?.let { Viewer.restore(it, was) }
                before = null
                image.setImageDrawable(null)
            }
        })
        frame.contentDescription = t.showDocument(config.tzav8, config.docChosen)
        return frame
    }

    /**
     * Opens Zuzu at once. While Kav is in front, this page closes first (Kav's own Back), so coming back from Zuzu lands
     * where Kav was, not here; Back goes before Zuzu opens because Kav ignores its pages' Back once it's behind another
     * app. If Kav isn't in front, the page stays, with a button to open Zuzu again.
     */
    private fun zuzu(c: Context): View {
        val t = Texts.of(kav)
        val ui = kav.ui()
        val box = column(c).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            val g = ui.px(c, "gap4")
            setPadding(g, g, g, g)
        }
        box.addView(ui.text(c, t.openingZuzu, "body", "textSecondary"))
        box.addWithGap(ui.button(c, t.openZuzu, true) { Zuzu.open(c) }, ui.px(c, "gap3"))
        var opened = false
        box.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                if (opened) return
                opened = true
                v.post {
                    val activity = v.context.activity()
                    if (v.isAttachedToWindow && activity != null && activity.hasWindowFocus()) {
                        @Suppress("DEPRECATION") activity.onBackPressed()
                        if (!Zuzu.open(activity)) Toast.makeText(activity, t.couldntOpenZuzu, Toast.LENGTH_LONG).show()
                    } else {
                        Zuzu.open(v.context)
                    }
                }
            }
            override fun onViewDetachedFromWindow(v: View) {}
        })
        return box
    }
}
