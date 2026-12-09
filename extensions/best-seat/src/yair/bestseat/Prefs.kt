package yair.bestseat

import kav.kavapp.api.Kav
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList

/** The rider's two settings, which Kav draws and keeps (the manifest's "settings"), followed as they change. */
internal class Prefs(kav: Kav) {
    /** "shade", "sun" or "season" (summer shade, winter sun). */
    @Volatile var side = "shade"; private set
    @Volatile var notify = false; private set

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    init {
        read(kav.settings())
        kav.onSettings(Kav.SettingsChanged { all ->
            read(all)
            for (l in listeners) l()
        })
    }

    private fun read(settings: String) {
        val j = try { JSONObject(settings) } catch (e: Exception) { JSONObject() }
        side = j.optString("side").takeIf { it == "sun" || it == "season" } ?: "shade"
        notify = j.optBoolean("notify", false)
    }

    /** Told when the rider changes a setting, on a thread of Kav's. */
    fun onChange(listener: () -> Unit) { listeners += listener }
    fun removeChange(listener: () -> Unit) { listeners -= listener }

    /** What to look for on a ride leaving at this time: by season, sun in December to February by Israel's date. */
    fun want(atSeconds: Long): Want = when (side) {
        "sun" -> Want.SUN
        "season" -> if (Season.isWinter(atSeconds)) Want.SUN else Want.SHADE
        else -> Want.SHADE
    }
}
