package yair.heroes

import android.content.Context
import java.io.File

/**
 * What the extension keeps itself, all in Android's "no backup" folder, which Android never puts in the phone's cloud
 * backup: the rider's photo, the stay-awake reminders under way, and two small marks. The rider's settings are Kav's
 * (declared in the manifest, see [Config]). Nothing here is ever sent anywhere: the extension has no network code.
 */
internal class Store(context: Context) {
    private val dir = File(context.noBackupFilesDir, "heroes-extension")

    /** Whether Soldiers ran on this phone before this version: its folder was already there. */
    private val updated = dir.isDirectory

    init { dir.mkdirs() }

    /** The rider's choger or Tzav 8, saved again as a JPEG with no metadata (no location, no camera, no time). */
    val photo = File(dir, "document.jpg")
    val photoTemp = File(dir, "document.tmp")

    /** The stay-awake reminders under way, so they carry on when Android starts Kav again. */
    val stayAwakeFile = File(dir, "stay-awake.json")

    /** Versions 1.x kept their own settings here. */
    private val oldSettings = File(dir, "settings.json")

    /** The Home card's one-time note after the update: there while it should show. */
    private val updateNotice = File(dir, "update-notice")

    /** Set once this version has decided about its note, so the note is only ever shown for one update. */
    private val noticeDecided = File(dir, "notice-2.1")

    /** Set once the rider has picked choger or Tzav 8 in settings. */
    private val docChoice = File(dir, "doc-chosen")

    /** Set the first time Kav tells Soldiers about a trip: "Follow your trips" is on. */
    private val followSeen = File(dir, "follow-seen")

    init {
        if (oldSettings.isFile) {
            oldSettings.delete()
            File(dir, "settings.tmp").delete()
        }
        if (!noticeDecided.isFile) {
            // Updating from an earlier version: one note, that Stay awake on rides is a new choice (it starts off).
            // A new install gets none.
            try {
                if (updated) updateNotice.createNewFile() else updateNotice.delete()
                noticeDecided.createNewFile()
            } catch (e: Exception) { /* no note: nothing else depends on it */ }
        }
    }

    fun hasPhoto() = photo.isFile && photo.length() > 0

    val showUpdateNotice get() = updateNotice.isFile

    /** The rider has seen their settings since the update: the Home card's note goes, for good. */
    fun updateNoticeSeen() { if (updateNotice.isFile) updateNotice.delete() }

    val docChosen get() = docChoice.isFile

    fun chooseDoc() {
        try { docChoice.createNewFile() } catch (e: Exception) { /* the buttons keep saying both */ }
    }

    val followOn get() = followSeen.isFile

    fun followWorks() {
        if (!followSeen.isFile) try { followSeen.createNewFile() } catch (e: Exception) { /* the note stays */ }
    }
}
