package yair.bestseat

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import kav.kavapp.api.Kav
import java.io.File

/**
 * Best Seat's part of its page in Settings › Extensions, under the two settings Kav draws from the manifest, laid out
 * as Kav lays out its own (and as the other extensions in this source do): cards of rows with a hairline between them,
 * each section under Kav's own header.
 *
 * - "To make everything work", only while the notifications are on and Kav's "Follow your trips" switch on this page,
 *   which they need, is off. Kav doesn't tell an extension when the rider taps its switches, so this looks again every
 *   second while the page shows.
 * - "How it works": one short row for each part.
 *
 * The cards are drawn here, as Kav draws its own (its surface, its corner, a hairline round it), rather than with
 * KavUi.card, which pads its content: rows inside it would sit further in than Kav's own.
 */
internal class SettingsView(private val c: Context, private val kav: Kav, private val prefs: Prefs, private val follow: Follow) {
    private val ui = kav.ui()
    private val t = Texts(kav.locale() == "he")
    private val main = Handler(Looper.getMainLooper())
    private val density = c.resources.displayMetrics.density
    private fun px(name: String) = (ui.dp(name) * density).toInt()

    private val page = column()
    private val needsBox = column()
    private val howBox = column()
    /** What "To make everything work" shows now, to draw it again only when that changes. */
    private var needsShown: List<Boolean>? = null

    fun view(): View {
        page.addView(needsBox, matchWidth())
        page.addView(howBox, matchWidth())
        fillNeeds()
        fillHow()

        val refill = { main.post { needsShown = null; fillNeeds() }; Unit }
        val tick = object : Runnable {
            override fun run() {
                if (!page.isAttachedToWindow) return
                fillNeeds()
                page.postDelayed(this, 1000)
            }
        }
        page.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                prefs.onChange(refill)
                needsShown = null
                fillNeeds()
                page.postDelayed(tick, 1000)
            }
            override fun onViewDetachedFromWindow(v: View) {
                prefs.removeChange(refill)
                page.removeCallbacks(tick)
            }
        })
        return page
    }

    // What the notifications need

    private fun fillNeeds() {
        val on = prefs.notify
        val followOn = !on || follow.on
        val now = listOf(on, followOn)
        if (needsShown == now) return
        needsShown = now
        needsBox.removeAllViews()
        // A gap between the two sections only while this one shows.
        (howBox.layoutParams as? LinearLayout.LayoutParams)?.let { it.topMargin = if (followOn) 0 else px("gap5"); howBox.layoutParams = it }
        if (followOn) return
        needsBox.addView(ui.header(c, t.needsHeader), matchWidth())
        needsBox.addView(card(listOf(ui.row(c, "map", t.followTitle, t.followText, null))), matchWidth())
    }

    // How it works

    private fun fillHow() {
        howBox.removeAllViews()
        howBox.addView(ui.header(c, t.howHeader), matchWidth())
        howBox.addView(card(t.how.map { (icon, title, text) -> ui.row(c, icon, title, text, null) }), matchWidth())
    }

    /**
     * Rows on one card, as Kav's own: its surface and corner, a hairline round it, and one between the rows from where
     * their text starts.
     */
    private fun card(rows: List<View>): View {
        val hairline = (0.5f * density).toInt().coerceAtLeast(1)
        val box = column().apply {
            background = GradientDrawable().apply {
                setColor(ui.color("surface"))
                cornerRadius = ui.dp("rCard") * density
                setStroke(hairline, ui.color("separator"))
            }
            clipToOutline = true
        }
        rows.forEachIndexed { i, row ->
            if (i > 0) box.addView(View(c).apply { setBackgroundColor(ui.color("separator")) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, hairline).apply { marginStart = px("gap4") })
            box.addView(row, matchWidth())
        }
        return box
    }

    private fun column() = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    private fun matchWidth() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
}

/**
 * Whether the rider turned on Kav's "Follow your trips" switch on Best Seat's page: Kav tells it itself (`Kav.allows`).
 * A Kav from before it could has no such method; there this reads Kav's own record through its class loader
 * (`TripAccess.allows`), as the Soldiers extension does: only read, nothing hooked or changed. When neither works, it
 * falls back on whether a trip event ever came (Kav sends them only with the switch on), so the page never asks for
 * something that may already be on.
 */
internal class Follow(private val kav: Kav, context: Context, private val card: Kav.Card) {
    private val seen = File(File(context.noBackupFilesDir, "best-seat-extension").apply { mkdirs() }, "follow-seen")

    val on: Boolean get() = allowed ?: seen.isFile

    /** null when Kav can't be asked. */
    private val allowed: Boolean?
        get() = try {
            // Looked up while Kav runs, so this builds and runs with a Kav from before it too.
            Kav::class.java.getMethod("allows", String::class.java).invoke(kav, "trips.follow") as Boolean
        } catch (e: Throwable) {
            record
        }

    private val record: Boolean?
        get() = try {
            val cls = kav.kavClassLoader().loadClass("uk.noammm.kav.ext.TripAccess")
            val owner = cls.getField("INSTANCE").get(null)
            cls.getMethod("allows", String::class.java, String::class.java).invoke(owner, kav.id(), "trips.follow") as Boolean
        } catch (e: Throwable) {
            null
        }

    /** The rider turned "Follow your trips" off: Kav then tells nothing more, not even the trip's end. */
    val refused: Boolean get() = allowed == false

    /**
     * This copy of the extension was switched off, removed or replaced by an update while Kav runs: Kav stops calling it,
     * but not what it started itself. By Kav's own record: whether the Ride card's line there is still this copy's. false
     * when a later Kav can't be asked.
     */
    val replaced: Boolean get() = !loaded

    private val loaded: Boolean
        get() = try {
            val cls = kav.kavClassLoader().loadClass("uk.noammm.kav.ext.Native")
            val pieces = cls.getMethod("partsOf", String::class.java).invoke(cls.getField("INSTANCE").get(null), "nav.ride.details") as List<*>
            pieces.any { it != null && it.javaClass.getMethod("getCard").invoke(it) === card }
        } catch (e: Throwable) {
            true
        }

    /** A trip event came: the switch is on. */
    fun sawTrip() {
        if (!seen.isFile) try { seen.createNewFile() } catch (e: Exception) { /* the row may show once more */ }
    }
}
