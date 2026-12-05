package yair.wakemeup

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings

/** One sound the rider can pick: its name as the phone gives it, and where it is. */
class Sound(val title: String, val uri: String)

/**
 * The alarm's sound: the phone's default alarm sound unless the rider chose one of the phone's own alarm sounds or
 * ringtones. Kept in Wake Me Up's own storage (Kav's settings have no sound type). A short preview plays when the
 * rider taps one, and always stops: after a few seconds, on another tap, when the page goes, or when an alarm rings.
 */
class Sounds(private val core: Core) {
    private var preview: MediaPlayer? = null
    private val stopPreview = Runnable { stopPreview() }

    /** The chosen sound's address, or "" for the default alarm sound. */
    val chosenUri: String get() = core.store.getString("sound.uri", "") ?: ""

    /** The chosen sound's name, as shown on the settings page. */
    val chosenTitle: String
        get() = if (chosenUri.isEmpty()) defaultTitle() else core.store.getString("sound.title", "") ?: defaultTitle()

    fun defaultTitle() = core.t("Default alarm sound", "צליל השעון המעורר הרגיל")

    fun choose(s: Sound?) {
        core.store.edit().putString("sound.uri", s?.uri ?: "").putString("sound.title", s?.title ?: "").apply()
    }

    /** What the alarm plays: the chosen sound, else the phone's default alarm sound. */
    fun forAlarm(): Uri {
        val chosen = chosenUri
        if (chosen.isNotEmpty()) return Uri.parse(chosen)
        return defaultUri()
    }

    fun defaultUri(): Uri =
        (try { RingtoneManager.getActualDefaultRingtoneUri(core.app, RingtoneManager.TYPE_ALARM) } catch (x: Exception) { null })
            ?: Settings.System.DEFAULT_ALARM_ALERT_URI

    // The phone's alarm sounds and ringtones, read once in the background: reading them took about 2 s on the main
    // thread, so the list was slow to open.
    @Volatile private var cache: Pair<List<Sound>, List<Sound>>? = null

    /** Starts reading the lists ahead of time, so the page opens at once. */
    fun warm() {
        if (cache != null) return
        core.background.execute { if (cache == null) cache = load() }
    }

    /** The alarm sounds and the ringtones, told on the main thread. */
    fun lists(done: (Pair<List<Sound>, List<Sound>>) -> Unit) {
        cache?.let { done(it); return }
        core.background.execute {
            val c = cache ?: load().also { cache = it }
            core.main.post { done(c) }
        }
    }

    private fun load(): Pair<List<Sound>, List<Sound>> {
        val alarms = list(RingtoneManager.TYPE_ALARM)
        val seen = alarms.map { it.uri }.toHashSet()
        return alarms to list(RingtoneManager.TYPE_RINGTONE).filter { it.uri !in seen }
    }

    /** The phone's own sounds of one kind (RingtoneManager.TYPE_ALARM or TYPE_RINGTONE). Empty if Android won't say. */
    fun list(type: Int): List<Sound> {
        val out = ArrayList<Sound>()
        try {
            val rm = RingtoneManager(core.app)
            rm.setType(type)
            val c = rm.cursor
            val seen = HashSet<String>()
            while (c.moveToNext()) {
                val title = c.getString(RingtoneManager.TITLE_COLUMN_INDEX)?.trim().orEmpty()
                val uri = rm.getRingtoneUri(c.position)?.toString().orEmpty()
                if (title.isNotEmpty() && uri.isNotEmpty() && seen.add(uri)) out += Sound(title, uri)
            }
        } catch (x: Exception) {
            core.kav.log("sound list: ${x.message}")
        }
        return out.sortedBy { it.title.lowercase() }
    }

    /** Plays a few seconds of a sound at the alarm volume, as the alarm would. */
    fun preview(uri: Uri) {
        stopPreview()
        try {
            preview = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build())
                setDataSource(core.app, uri)
                prepare()
                start()
            }
            core.main.postDelayed(stopPreview, PREVIEW_MS)
        } catch (x: Exception) {
            core.kav.log("preview: ${x.message}")
            stopPreview()
        }
    }

    fun stopPreview() {
        core.main.removeCallbacks(stopPreview)
        try { preview?.stop() } catch (x: Exception) {}
        try { preview?.release() } catch (x: Exception) {}
        preview = null
    }
}
