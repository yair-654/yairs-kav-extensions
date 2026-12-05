package yair.heroes

import kav.kavapp.api.Kav
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The rider's settings, as Kav keeps them: declared in manifest.json, drawn by Kav on the extension's page, and read
 * here. Kav answers each one's default until the rider changes it. Read once at start and again each time the rider
 * changes one (Kav tells [onChange]'s listeners, on a thread of Kav's).
 */
internal class Config(private val kav: Kav, private val store: Store) {
    @Volatile var zuzu = false; private set
    @Volatile var tzav8 = false; private set
    @Volatile var docHome = true; private set
    /** Where the document button shows during a trip: "off", "stations" or "every" step. */
    @Volatile var docTrips = "stations"; private set
    /** Stay awake on rides: "off", "vibrate" (nonstop), "ring" (the phone's alarm sound) or "both". */
    @Volatile var alert = "off"; private set
    @Volatile var interval = 5; private set
    @Volatile var banner = false; private set

    val stayAwake get() = alert != "off"
    /** Rings: the phone's alarm sound, at the rider's own alarm volume. */
    val ring get() = alert == "ring" || alert == "both"
    /** Vibrates the whole time it rings. */
    val vibrateOn get() = alert == "vibrate" || alert == "both"

    /** Whether the rider has picked choger or Tzav 8 in settings; until then the buttons say "choger/Tzav 8". */
    val docChosen get() = store.docChosen

    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    /** The settings as last read, to tell what the rider changed. */
    @Volatile private var last = ""

    init {
        read(kav.settings())
        kav.onSettings(Kav.SettingsChanged { all ->
            noteDocChoice(all)
            read(all)
            for (l in listeners) l()
        })
    }

    fun onChange(listener: () -> Unit) { listeners += listener }
    fun removeListener(listener: () -> Unit) { listeners -= listener }

    /**
     * The rider picked choger or Tzav 8: the choice changed, or Kav saved a setting with nothing changed, which is the
     * rider picking the value a choice already had (Kav tells no more). That last can also be another choice picked
     * again; then the buttons simply say the one selected, which is what the setting shows.
     */
    private fun noteDocChoice(all: String?) {
        if (store.docChosen) return
        val was = try { JSONObject(last) } catch (e: Exception) { null } ?: return
        val now = try { JSONObject(all ?: "{}") } catch (e: Exception) { return }
        if (was.optString("doc") != now.optString("doc") || was.toString() == now.toString()) store.chooseDoc()
    }

    private fun read(text: String?) {
        last = text ?: "{}"
        val j = try { JSONObject(text ?: "{}") } catch (e: Exception) { JSONObject() }
        zuzu = j.optBoolean("zuzu", false)
        tzav8 = j.optString("doc", "choger") == "tzav8"
        // Tzav 8 isn't the default, so it was picked.
        if (tzav8 && !store.docChosen) store.chooseDoc()
        docHome = j.optBoolean("doc-home", true)
        docTrips = when (val v = j.optString("doc-trips", "stations")) { "off", "stations", "every" -> v; else -> "stations" }
        alert = when (val v = j.optString("stay-awake-alert", "off")) { "vibrate", "ring", "both" -> v; else -> "off" }
        interval = j.optInt("interval", 5).coerceIn(1, 59)
        banner = j.optBoolean("banner", false)
    }
}
