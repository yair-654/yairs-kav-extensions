package yair.heroes

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.provider.Settings
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import kav.kavapp.api.Kav

/**
 * The extension's part of its page in Settings › Extensions, under the settings Kav draws from the manifest, laid out
 * as Kav lays out its own: cards of rows with a hairline between them, each section under Kav's own header.
 *
 * - The photo: small, with where it's kept, and rows to show, replace or remove it (or add one).
 * - "To make everything work", while one of Kav's switches it needs is off ("Follow your trips", and "Home card" while
 *   the button on Home is on): a row for each, saying what it's for; and, while Stay awake is on, Wake Me Up's two
 *   warnings: an alarm volume under a quarter (a tap opens the phone's sound settings) and silent mode when it
 *   vibrates, the alarm-volume warning first. Kav doesn't tell an extension when the rider taps
 *   its switches or changes a volume, so this looks again every second while the page shows.
 * - "How it works": one short line for each part.
 *
 * Everything is drawn again when a setting or the photo changes, so it always speaks of the rider's choger or Tzav 8.
 *
 * The cards are drawn here, as Kav draws its own (its surface, its corner, a hairline round it), rather than with
 * KavUi.card, which pads its content: rows inside it would sit further in than Kav's own.
 */
internal class SettingsView(
    private val c: Context,
    private val kav: Kav,
    private val store: Store,
    private val config: Config,
    private val photos: Photos,
    private val switches: Switches,
) {
    private val ui = kav.ui()
    private val t = Texts.of(kav)
    private val sectionGap get() = ui.px(c, "gap5")

    private val page = column(c)
    private val photoBox = column(c)
    private val needsBox = column(c)
    private val howBox = column(c)
    /** What the "To make everything work" section shows now, to draw it again only when that changes. */
    private var needsShown: List<Boolean>? = null

    fun view(): View {
        // The rider is on their settings: the Home card's note about the update has done its job.
        store.updateNoticeSeen()
        page.addWithGap(photoBox, 0)
        page.addWithGap(needsBox, 0)
        page.addWithGap(howBox, 0)
        fillAll()

        val refill: () -> Unit = { onMain { fillAll() } }
        val tick = object : Runnable {
            override fun run() {
                if (!page.isAttachedToWindow) return
                fillNeeds()
                page.postDelayed(this, 1000)
            }
        }
        page.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                photos.onChange(refill); config.onChange(refill)
                fillAll()
                page.postDelayed(tick, 1000)
            }
            override fun onViewDetachedFromWindow(v: View) {
                photos.removeListener(refill); config.removeListener(refill)
                page.removeCallbacks(tick)
            }
        })
        return page
    }

    private fun fillAll() {
        fillPhoto()
        needsShown = null
        fillNeeds()
        fillHow()
    }

    // The photo

    private fun fillPhoto() {
        photoBox.removeAllViews()
        val has = store.hasPhoto()
        val tzav8 = config.tzav8

        // The photo small, its name, and where it's kept: padded as Kav pads a row.
        val head = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.px(c, "gap4"), ui.px(c, "gap3"), ui.px(c, "gap4"), ui.px(c, "gap3"))
        }
        val thumb = ImageView(c).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            background = GradientDrawable().apply {
                setColor(ui.color("fill"))
                cornerRadius = ui.dp("rTile") * c.resources.displayMetrics.density
            }
        }
        head.addView(thumb, LinearLayout.LayoutParams(c.dpx(64f), c.dpx(44f)).apply { marginEnd = ui.px(c, "gap3") })
        head.addView(column(c).apply {
            addView(ui.text(c, t.photoTitle(tzav8, config.docChosen), "headline"))
            addView(ui.text(c, if (has) t.photoKept else t.photoNone, "subhead", "textSecondary"))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (has) loadThumb(thumb)

        val rows = mutableListOf<View>(head)
        if (has) {
            rows += ui.row(c, "check", t.showDocument(tzav8, config.docChosen), null) { Viewer.show(c, store.photo, t) }
            rows += ui.row(c, "edit", t.replacePhoto, null) { photos.pick() }
            rows += ui.row(c, "delete", t.removePhoto, null) {
                ui.dialog(c.activity() ?: c, t.removeTitle, t.removeText, t.remove) { photos.remove() }
            }
        } else {
            rows += ui.row(c, "plus", t.addPhoto, null) { photos.pick() }
        }
        photoBox.addView(card(rows))
    }

    /** The photo, small, read on a thread of its own. */
    private fun loadThumb(into: ImageView) {
        val side = c.dpx(88f)
        Thread {
            val bitmap = Viewer.decodeFitting(store.photo, side)
            onMain { if (bitmap != null) into.setImageBitmap(bitmap) }
        }.start()
    }

    // Kav's switches this needs

    private fun fillNeeds() {
        val follow = switches.followOn
        val home = switches.homeCardOn
        // The alarm volume and silent mode are only read, never changed: Soldiers never touches a volume.
        val audio = c.getSystemService(AudioManager::class.java)
        val low = config.ring && audio != null &&
            audio.getStreamVolume(AudioManager.STREAM_ALARM) * 4 < audio.getStreamMaxVolume(AudioManager.STREAM_ALARM).coerceAtLeast(1)
        val silent = config.vibrateOn && audio?.ringerMode == AudioManager.RINGER_MODE_SILENT
        val now = listOf(follow, home, low, silent, config.ring)
        if (needsShown == now) return
        needsShown = now
        needsBox.removeAllViews()
        (needsBox.layoutParams as? LinearLayout.LayoutParams)?.let { it.topMargin = 0; needsBox.layoutParams = it }
        if (follow && home && !low && !silent) return
        val rows = mutableListOf<View>()
        if (!follow) rows += ui.row(c, "map", t.followTitle, t.followText, null)
        if (!home) rows += ui.row(c, "home", t.homeCardTitle, t.homeCardText(config.tzav8, config.docChosen), null)
        if (low) rows += ui.row(c, "warning", t.lowVolumeTitle, t.lowVolumeText) {
            try {
                c.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS).apply { if (c.activity() == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
            } catch (e: Exception) {
                kav.log("Settings: couldn't open the phone's sound settings: ${e.javaClass.simpleName}")
            }
        }
        if (silent) rows += ui.row(c, "warning", t.silentTitle, if (config.ring) t.silentRingText else t.silentVibrateText, null)
        needsBox.addWithGap(ui.header(c, t.switchesHeader), 0)
        needsBox.addWithGap(card(rows), 0)
        (needsBox.layoutParams as? LinearLayout.LayoutParams)?.let { it.topMargin = sectionGap; needsBox.layoutParams = it }
    }

    // How it works

    private fun fillHow() {
        howBox.removeAllViews()
        val tzav8 = config.tzav8
        howBox.addWithGap(ui.header(c, t.howHeader), 0)
        howBox.addWithGap(card(listOf(
            ui.row(c, "bus", t.howZuzu, t.howZuzuText, null),
            ui.row(c, "check", t.howDocument(tzav8, config.docChosen), t.howDocumentText, null),
            ui.row(c, "train", t.howTrips, t.howTripsText, null),
            ui.row(c, "home", t.howWidget, t.howWidgetText, null),
            ui.row(c, "clock", t.howStayAwake, t.howStayAwakeText, null),
            ui.row(c, "heart", t.howBanner, t.howBannerText, null),
        )), 0)
        (howBox.layoutParams as? LinearLayout.LayoutParams)?.let { it.topMargin = sectionGap; howBox.layoutParams = it }
    }

    /**
     * Rows on one card, as Kav's own: its surface and corner, a hairline round it, and one between the rows from where
     * their text starts.
     */
    private fun card(rows: List<View>): View {
        val density = c.resources.displayMetrics.density
        val hairline = (0.5f * density).toInt().coerceAtLeast(1)
        val box = column(c).apply {
            background = GradientDrawable().apply {
                setColor(ui.color("surface"))
                cornerRadius = ui.dp("rCard") * density
                setStroke(hairline, ui.color("separator"))
            }
            clipToOutline = true
        }
        rows.forEachIndexed { i, row ->
            if (i > 0) box.addView(View(c).apply { setBackgroundColor(ui.color("separator")) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, hairline).apply { marginStart = ui.px(c, "gap4") })
            box.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        return box
    }
}
