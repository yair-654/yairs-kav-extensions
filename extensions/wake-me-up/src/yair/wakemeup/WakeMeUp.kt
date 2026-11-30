package yair.wakemeup

import android.content.Context
import android.os.Handler
import android.os.Looper
import kav.kavapp.api.Kav
import kav.kavapp.api.KavExtension
import org.json.JSONObject
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

// How often the ride is checked while you're on one.
const val TICK_MS = 2_000L
// A GPS fix older than this, or rougher than MAX_ACCURACY_M, counts as "no GPS".
const val FRESH_MS = 30_000L
const val MAX_ACCURACY_M = 250f
// Without GPS: rings from EARLY_S before Kav's arrival time until LATE_S after it, and never later.
const val EARLY_S = 20L
const val LATE_S = 180L
// Forget a ride this long after its arrival time.
const val FORGET_S = 20 * 60L
// Walking pace: under this, for "already off before it rang".
const val SLOW_MPS = 2.5f
// A missed stop: on the line's live vehicle for MISSED_MATCHES checks, VEHICLE_EVERY_MS apart, this far past the stop.
const val MISSED_MATCHES = 4
const val VEHICLE_EVERY_MS = 15_000L
const val MISSED_PAST_M = 400f
// The notification is posted again this often while ringing, so opening the shade can't silence it for good.
const val REPOST_MS = 15_000L
const val NOTIFICATION_ID = 47701
const val CH_BUZZ = "ext.wakemeup.buzz"
const val CH_STILL = "ext.wakemeup.still"
// Channels of the test builds under earlier names, removed so they don't linger in Kav's notification settings.
val OLD_CHANNELS = listOf("ext.gettingoffhere.buzz.v2", "ext.gettingoffhere.still.v2", "ext.gettingoffhere.buzz",
    "ext.gettingoffhere.still", "ext.wakeup.buzz", "ext.wakeup.still")
const val ALARM_RIDE = "ride"
const val ALARM_TEST = "test"
const val HOLD_MS = 2_000L
const val FLASH_MS = 450L
const val BUZZ_MS = 350L
val PATTERN = longArrayOf(0, 1000, 250, 1000, 250, 1000, 250)
const val RED = 0xFFD32F2F.toInt()

// Kav makes this class (the manifest's "native" entry) and calls start once each time Kav starts.
class WakeMeUp : KavExtension {
    override fun start(kav: Kav) {
        Core(kav).start()
    }
}

class Core(val kav: Kav) {
    val app: Context = kav.context().applicationContext
    val main = Handler(Looper.getMainLooper())
    val background: ExecutorService = Executors.newSingleThreadExecutor()
    @Volatile var prefs: Prefs = Prefs.from(kav.settings())
    val ringer = Ringer(this)
    val watcher = RideWatcher(this)

    val hebrew: Boolean get() = kav.locale() == "he"
    fun t(en: String, he: String) = if (hebrew) he else en

    fun start() {
        kav.onSettings { all ->
            prefs = Prefs.from(all)
            main.post { ringer.settingsChanged() }
        }
        main.post { ringer.setUp() }
        kav.part("screen.overlay", "after") { context, _ -> AlarmOverlay(context, this) }
        kav.settingsScreen(settingsScreen)
        kav.onAlarm { id ->
            main.post {
                if (id != ALARM_TEST) watcher.check()
                else if (ringer.current?.test == false) kav.log("test skipped: a real alarm is ringing")
                else ringer.ring(testRing())
            }
        }
        kav.onTrip { event -> main.post { watcher.onTrip(event) } }
        kav.log("started (API ${kav.apiVersion()})")
    }

    // Registered with Kav; Kav hands back this same object while this copy of the extension is the live one.
    private val settingsScreen = Kav.Screen { context, _ -> SettingsPage(context, this) }
    private var nativeClass: Class<*>? = null
    private var screenOf: java.lang.reflect.Method? = null

    /**
     * Whether this running copy is still the one Kav runs. Switched off (or updated, or switched off and on again),
     * Kav stops calling it, but what it started keeps going: so the alarm checks this and stops itself. Uses Kav's own
     * record of loaded extensions (Native.settingsScreen). If that can't be read, it says yes and the time limit stops
     * the alarm instead.
     */
    fun alive(): Boolean = try {
        val cls = nativeClass ?: Class.forName("uk.noammm.kav.ext.Native", false, kav.kavClassLoader()).also { nativeClass = it }
        val m = screenOf ?: cls.getMethod("settingsScreen", String::class.java).also { screenOf = it }
        m.invoke(cls.getField("INSTANCE").get(null), kav.id()) === settingsScreen
    } catch (x: Throwable) {
        true
    }

    fun testRing() = Ring("test:" + System.currentTimeMillis(), t("Your stop", "התחנה שלך"), "", test = true)

    /** The test alarm goes through Kav's own alarm, so it rings with Kav closed too. */
    fun ringTestSoon() {
        try {
            kav.alarm(ALARM_TEST, System.currentTimeMillis() + 5_000)
        } catch (x: Exception) {
            kav.log("test alarm: ${x.message}")
            main.postDelayed({ ringer.ring(testRing()) }, 5_000)
        }
    }
}

class Prefs(
    val sound: Boolean,
    val vibrate: Boolean,
    val fullScreen: Boolean,
    val takeover: Boolean,
    val stopWith: String,
    val distance: Int,
    val giveUpMin: Int,
    val minMinutes: Int,
) {
    companion object {
        private val WAYS = setOf("tap", "hold", "number")

        fun from(json: String?): Prefs {
            val o = try { JSONObject(json ?: "{}") } catch (e: Exception) { JSONObject() }
            val way = o.optString("stop_with", "tap")
            return Prefs(
                sound = o.optBoolean("sound", false),
                vibrate = o.optBoolean("vibrate", true),
                fullScreen = o.optBoolean("fullscreen", false),
                takeover = o.optBoolean("takeover", false),
                stopWith = if (way in WAYS) way else "tap",
                distance = o.optInt("distance", 200).coerceIn(50, 1000),
                giveUpMin = o.optInt("give_up", 10).coerceIn(1, 30),
                minMinutes = o.optInt("min_minutes", 0).coerceIn(0, 60),
            )
        }
    }
}
