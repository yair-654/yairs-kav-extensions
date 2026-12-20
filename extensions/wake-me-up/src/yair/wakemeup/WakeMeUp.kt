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
// A GPS fix older than this, or rougher than MAX_ACCURACY_M, counts as "no GPS". (1.0 took 250 m: too rough.)
const val FRESH_MS = 30_000L
const val MAX_ACCURACY_M = 100f
// Farther than this from the ride's road, a fix isn't on the road (a rough fix, or a detour): by Kav's time only.
const val OFF_ROAD_M = 120.0
// Your speed along the road is measured over this long.
const val SPEED_WINDOW_MS = 60_000L
// At the stop by road: ring whatever the times say.
const val AT_STOP_M = 50.0
/** "Only once my stop is next": past the stop before yours by this much on the road. */
const val PAST_PREV_M = 30.0
/** The largest sound file of the rider's own that it keeps. */
const val MAX_OWN_BYTES = 10L * 1024 * 1024
// Never ring more than this long after Kav's arrival time at your stop.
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
// v2: Android keeps a channel's lock-screen and vibration settings from when it was made. v1 hid the ride on the lock
// screen (and with it the button), and its no-vibration channel didn't vibrate at all.
const val CH_BUZZ = "ext.wakemeup.buzz.v2"
const val CH_STILL = "ext.wakemeup.still.v2"
// Channels of the test builds under earlier names, removed so they don't linger in Kav's notification settings.
val OLD_CHANNELS = listOf("ext.wakemeup.buzz", "ext.wakemeup.still", "ext.gettingoffhere.buzz.v2", "ext.gettingoffhere.still.v2", "ext.gettingoffhere.buzz",
    "ext.gettingoffhere.still", "ext.wakeup.buzz", "ext.wakeup.still")
const val ALARM_RIDE = "ride"
const val ALARM_WAIT = "wait"
const val ALARM_TEST = "test"
/** Wakes Kav when the ride's GPS should start, as Kav itself does: 8 minutes before the ride gets there. */
const val ALARM_GPS = "gps"
const val GPS_BEFORE_S = 8 * 60L
/** Moved later by more than this after GPS started: GPS goes off again until its new time. */
const val GPS_LATER_S = 2 * 60L
// The bus you wait for: Kav's live departures at your stop are read this often.
const val DEPARTURES_EVERY_MS = 20_000L
/** While your line is still far (as Kav waits: more than 3 minutes, here past the alarm's time), once a minute. */
const val DEPARTURES_FAR_MS = 60_000L
const val DEPARTURES_NEAR_S = 3 * 60L
const val PREVIEW_MS = 5_000L
const val HOLD_MS = 2_000L
const val FLASH_MS = 450L
const val BUZZ_MS = 350L
val PATTERN = longArrayOf(0, 1000, 250, 1000, 250, 1000, 250)
// With nonstop vibration off: one ordinary buzz.
val ONCE = longArrayOf(0, 400)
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
    val store = app.getSharedPreferences("wakemeup." + kav.id().replace(Regex("[^A-Za-z0-9._-]"), "_"), Context.MODE_PRIVATE)
    val sounds = Sounds(this)
    val ringer = Ringer(this)
    val watcher = RideWatcher(this)
    private var cleaned = false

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
                if (id != ALARM_TEST) { watcher.check(); watcher.checkWaiting() }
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

    /**
     * This copy was switched off, updated or reloaded: stop everything it started itself, so nothing of it is left
     * behind in Kav (its listeners, GPS, sound, its own thread). Kav doesn't do this for it.
     */
    fun cleanUp() {
        if (cleaned) return
        cleaned = true
        ringer.stop("switched off")
        sounds.stopPreview()
        watcher.shutDown()
        ringer.cleanUp()
        try { background.shutdownNow() } catch (x: Exception) {}
        kav.log("cleaned up: switched off or updated")
    }

    fun testRing() = Ring("test:" + System.currentTimeMillis(), t("Test alarm", "צלצול בדיקה"), "", test = true)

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
    /** Ring this many seconds before reaching your stop (and before your ride comes, when waiting). */
    val leadS: Int,
    /** "Wake me": before your stop, when your line is coming, or both. */
    val rideAlarm: Boolean,
    /** "Only once my stop is next": not before you pass the stop before yours (off by default). */
    val nextOnly: Boolean,
    val waitAlarm: Boolean,
    val giveUpMin: Int,
    val minMinutes: Int,
) {
    companion object {
        private val WAYS = setOf("tap", "hold", "number")

        fun from(json: String?): Prefs {
            val o = try { JSONObject(json ?: "{}") } catch (e: Exception) { JSONObject() }
            val way = o.optString("stop_with", "tap")
            // A new setting in 1.1 (it replaced the "wait_alarm" switch), so everyone starts on both.
            val wake = o.optString("wake_for", "both").let { if (it in setOf("line", "stop", "both")) it else "both" }
            return Prefs(
                sound = o.optBoolean("sound", false),
                vibrate = o.optBoolean("vibrate", true),
                fullScreen = o.optBoolean("fullscreen", false),
                takeover = o.optBoolean("takeover", false),
                stopWith = if (way in WAYS) way else "tap",
                leadS = (o.optDouble("lead", 1.0) * 60).toInt().coerceIn(30, 300),
                rideAlarm = wake != "line",
                nextOnly = o.optBoolean("next_only", false),
                waitAlarm = wake != "stop",
                giveUpMin = o.optInt("give_up", 10).coerceIn(1, 30),
                minMinutes = o.optInt("min_minutes", 0).coerceIn(0, 60),
            )
        }
    }
}
