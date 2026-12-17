package il.yair.weather

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import kav.kavapp.api.Kav
import kav.kavapp.api.KavMap
import kav.kavapp.api.KavUi
import org.json.JSONObject
import java.lang.reflect.Method

/**
 * What newer versions of Kav offer that the one in front of the rider may not have yet. Each is looked up once by name,
 * as the kit this is built with doesn't know them, and has a way without it:
 *  - `KavUi.typeface`: the font Kav's text is in now (a theme may change it); else Kav's own Open Sans from its
 *    resources, else the phone's.
 *  - `KavMap.marker` with an offset: an icon above its place; else the icon on its place.
 *  - `Kav.allows`: whether the rider turned on "Follow your trips"; else Kav's own record of it, only read.
 */
internal class NewKav(private val kav: Kav) {

    private fun find(on: Class<*>, name: String, vararg types: Class<*>): Method? =
        try { on.getMethod(name, *types) } catch (e: Throwable) { null }

    // ---------------- The font ----------------

    private val typeface by lazy { find(KavUi::class.java, "typeface", Context::class.java, Int::class.javaPrimitiveType!!) }
    private val weights = HashMap<Int, Typeface>()
    private var openSans: Typeface? = null

    /** Kav's font at a weight: 400 for text, 500 for small text, 600 for headings. Main thread. */
    fun font(c: Context, weight: Int): Typeface {
        typeface?.let { m -> try { (m.invoke(kav.ui(), c, weight) as? Typeface)?.let { return it } } catch (e: Throwable) { } }
        return weights.getOrPut(weight) { ownFont(weight) }
    }

    private fun ownFont(weight: Int): Typeface {
        val base = openSans ?: try {
            val app = kav.context()
            app.resources.getIdentifier("open_sans", "font", app.packageName).takeIf { it != 0 }?.let { app.resources.getFont(it) }
        } catch (e: Exception) { null }
        openSans = base
        // Open Sans here is one variable font; on one that isn't, setFontVariationSettings says no.
        if (base != null) Paint().run { typeface = base; if (setFontVariationSettings("'wght' $weight")) return typeface }
        val from = base ?: Typeface.DEFAULT
        return if (Build.VERSION.SDK_INT >= 28) Typeface.create(from, weight, false)
               else Typeface.create(from, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
    }

    // ---------------- The map ----------------

    private val offsetMarker by lazy {
        val d = Double::class.javaPrimitiveType!!
        val f = Float::class.javaPrimitiveType!!
        find(KavMap::class.java, "marker", String::class.java, String::class.java, d, d, Int::class.javaPrimitiveType!!, Bitmap::class.java, f, f)
    }

    /** A marker on the trip map, this many dp above its place where Kav can, so the stop's own mark stays in sight. */
    fun markerAbove(id: String, lat: Double, lon: Double, icon: Bitmap, dp: Float) {
        val map = kav.map()
        offsetMarker?.let { m -> try { m.invoke(map, id, "trip", lat, lon, 0, icon, 0f, -dp); return } catch (e: Throwable) { } }
        map.marker(id, "trip", lat, lon, 0, icon)
    }

    // ---------------- "Follow your trips" ----------------

    private val allows by lazy { find(Kav::class.java, "allows", String::class.java) }

    /** Whether the rider turned on "Follow your trips" for Weather; null when Kav can't say. Any thread. */
    fun followAllowed(): Boolean? {
        allows?.let { m -> try { return m.invoke(kav, "trips.follow") as Boolean } catch (e: Throwable) { } }
        return try {
            val cls = kav.kavClassLoader().loadClass("uk.noammm.kav.ext.TripAccess")
            cls.getMethod("allows", String::class.java, String::class.java)
                .invoke(cls.getField("INSTANCE").get(null), kav.id(), "trips.follow") as Boolean
        } catch (e: Throwable) {
            null
        }
    }

    /** Opens Weather's own page in Settings › Extensions; a Kav that can't open one page opens the list. */
    fun openOwnPage(c: Context) {
        try {
            kav.kavAction("settings.page.open", activity(c) ?: c, JSONObject().put("page", "extensions").put("extension", kav.id()).toString())
        } catch (e: Throwable) {
            kav.log("Weather's page can't be opened: $e")
        }
    }

    private fun activity(c: Context): Activity? {
        var x: Context? = c
        while (x is ContextWrapper) { if (x is Activity) return x; x = x.baseContext }
        return null
    }
}
