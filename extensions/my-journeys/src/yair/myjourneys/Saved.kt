package yair.myjourneys

import android.content.Context
import org.json.JSONArray

/**
 * The places the rider saved in Kav (Home, Work and the rest), read from Kav's own settings on the phone, where Kav keeps
 * them. Only their names and where they are; nothing is written. Kav keeping them another way one day leaves the list empty.
 */
internal object Saved {
    /** One saved place. house: its icon is a home of some kind, so it's where the rider lives. */
    class Place(val name: String, val lat: Double, val lon: Double, val house: Boolean)

    /** Kav's icons that are a home. A home is a building: the rider stands right at it. */
    private val HOUSES = setOf("home", "apartment", "cottage", "villa", "cabin", "castle")

    /** How near a saved place counts as being at it: a home is one door; a school, an office or a base takes more room. */
    const val HOUSE_M = 100.0
    const val PLACE_M = 300.0

    fun read(c: Context, hebrew: Boolean): List<Place> = runCatching {
        val a = JSONArray(c.getSharedPreferences("kav", Context.MODE_PRIVATE).getString("favourites", "[]") ?: "[]")
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val at = o.optJSONObject("place") ?: return@mapNotNull null
            val lat = at.optDouble("lat", 0.0); val lon = at.optDouble("lon", 0.0)
            if (!Geo.good(lat, lon)) return@mapNotNull null
            // Kav names Home in the language it shows, as it does on its own screens.
            val name = if (o.optString("id") == "home") (if (hebrew) "בית" else "Home") else o.optString("name").trim()
            if (name.isEmpty()) null else Place(name, lat, lon, o.optString("icon") in HOUSES || o.optString("id") == "home")
        }
    }.getOrDefault(emptyList())

    /** The saved place a point is at, when it's near enough to one; the nearest of those. */
    fun at(l: List<Place>, lat: Double, lon: Double): Place? {
        if (!Geo.good(lat, lon)) return null
        return l.map { it to Geo.metres(lat, lon, it.lat, it.lon) }.filter { (p, m) -> m <= if (p.house) HOUSE_M else PLACE_M }.minByOrNull { it.second }?.first
    }
}
