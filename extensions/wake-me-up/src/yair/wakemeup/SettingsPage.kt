package yair.wakemeup

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.Toast

/**
 * Its part of its page in Settings › Extensions, under the settings Kav draws from the manifest. Only Kav's own
 * components (kav.ui()), so it looks like the rest of Kav. Made again when the rider comes back from Android's
 * settings or changes a setting.
 *
 *  - To do on this phone: only what's still missing for the switches that are on, each a tap from the right setting.
 *  - Try it: a test alarm, with Kav closed too.
 *  - How it works: two short lines.
 */
class SettingsPage(c: Context, private val core: Core) : LinearLayout(c) {
    private val listener: () -> Unit = { fill() }
    private var shown = ""

    // While the page is open, every 2 s: did anything on the phone change (a permission turned off again, say)?
    // Redrawn only when it did, so nothing flickers.
    private val recheck = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) return
            if (state() != shown) fill()
            postDelayed(this, 2_000)
        }
    }

    init {
        orientation = VERTICAL
        fill()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        core.ringer.addListener(listener)
        fill()
        postDelayed(recheck, 2_000)
    }

    override fun onDetachedFromWindow() {
        core.ringer.removeListener(listener)
        removeCallbacks(recheck)
        super.onDetachedFromWindow()
    }

    // Back from Android's settings: what's allowed may have changed.
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) fill()
    }

    /** Everything the rows depend on, as one string. */
    private fun state(): String {
        val c = context
        val p = core.prefs
        val nm = c.getSystemService(NotificationManager::class.java)
        val ch = nm?.getNotificationChannel(core.ringer.channelId())
        val am = c.getSystemService(AudioManager::class.java)
        return listOf(
            core.kav.locale(), core.watcher.followSeen, p.fullScreen, p.sound, p.vibrate,
            nm?.areNotificationsEnabled(), ch?.importance, ch?.canBypassDnd(),
            c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION),
            c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION),
            Settings.canDrawOverlays(c), am?.ringerMode,
            am?.getStreamVolume(AudioManager.STREAM_ALARM), core.ringer.current != null,
        ).joinToString("|")
    }

    private fun fill() {
        shown = state()
        val c = context
        val ui = core.kav.ui()
        val t = core::t
        val p = core.prefs
        val pkg = Uri.parse("package:" + c.packageName)
        removeAllViews()

        addView(ui.header(c, t("To do on this phone", "מה לעשות בטלפון")))
        var todo = 0
        fun need(icon: String, title: String, sub: String, go: Intent?) {
            todo++
            addView(ui.row(c, icon, title, sub, go?.let { i -> Runnable { open(i) } }))
        }

        if (!core.watcher.followSeen) {
            need("info", t("Turn on “Follow your trips”", "הפעילו „מעקב אחרי הנסיעות שלכם”"),
                t("Above, or it can't see your rides.", "למעלה, אחרת הוא לא רואה את הנסיעות."), null)
        }

        val nm = c.getSystemService(NotificationManager::class.java)
        val channel = nm?.getNotificationChannel(core.ringer.channelId())
        val notificationsOn = nm != null && nm.areNotificationsEnabled() &&
            (channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE)
        if (!notificationsOn) {
            need("warning", t("Turn on Kav's notifications", "הפעילו את ההתראות של Kav"),
                t("The alarm is a notification.", "הצלצול הוא התראה."), channelSettings())
        }

        val located = c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!located) {
            need("warning", t("Allow location for Kav", "אפשרו ל-Kav גישה למיקום"),
                t("Without it, it rings by time, not distance.", "בלי זה הוא מצלצל לפי זמן, לא לפי מרחק."),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
        }

        if (p.fullScreen && !Settings.canDrawOverlays(c)) {
            // Kav doesn't come from a store, so Android 13 and newer lock this setting until restricted settings are allowed.
            val steps = Build.VERSION.SDK_INT >= 33
            if (steps) {
                need("settings", t("1. Allow restricted settings", "1. אפשרו הגדרות מוגבלות"),
                    t("In Kav's app info, tap ⋮, then allow restricted settings.", "בפרטי האפליקציה של Kav, לחצו על ⋮ ואז אפשרו הגדרות מוגבלות."),
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
            }
            need("settings",
                if (steps) t("2. Allow display over other apps", "2. אפשרו הצגה מעל אפליקציות אחרות")
                else t("Allow display over other apps", "אפשרו הצגה מעל אפליקציות אחרות"),
                t("Needed to open over other apps.", "נדרש כדי לפתוח מעל אפליקציות אחרות."),
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg))
        }

        if (notificationsOn && channel != null && !channel.canBypassDnd()) {
            need("settings", t("Let it through Do Not Disturb", "אפשרו לו לעבור את נא לא להפריע"),
                t("Tap, then allow it to override.", "לחצו ואפשרו לו לעקוף."), channelSettings())
        }

        val am = c.getSystemService(AudioManager::class.java)
        if (p.sound && am != null) {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM).coerceAtLeast(1)
            if (am.getStreamVolume(AudioManager.STREAM_ALARM) * 4 < max) {
                need("warning", t("Your alarm volume is low", "עוצמת השעון המעורר נמוכה"),
                    t("Tap to raise it.", "לחצו כדי להגביר."), Intent(Settings.ACTION_SOUND_SETTINGS))
            }
        }
        if (p.vibrate && !p.sound && am?.ringerMode == AudioManager.RINGER_MODE_SILENT) {
            need("warning", t("Your phone is on silent", "הטלפון במצב שקט"),
                t("So it won't vibrate outside Kav.", "לכן הוא לא ירטוט מחוץ ל-Kav."), null)
        }

        if (todo == 0) addView(ui.row(c, "check", t("Ready", "מוכן"), t("Nothing else to allow.", "אין עוד מה לאפשר."), null))

        addView(ui.header(c, t("Try it", "ניסיון")))
        addView(ui.row(c, "clock", t("Ring in 5 seconds", "צלצול בעוד 5 שניות"),
            t("Works with Kav closed too.", "עובד גם כש-Kav סגורה.")) {
            Toast.makeText(c, t("Ringing in 5 seconds", "מצלצל בעוד 5 שניות"), Toast.LENGTH_SHORT).show()
            core.ringTestSoon()
        })

        addView(ui.header(c, t("How it works", "איך זה עובד")))
        addView(ui.row(c, "pin", t("When it rings", "מתי הוא מצלצל"),
            t("Near your stop, or at Kav's arrival time without GPS.", "ליד התחנה שלכם, או בזמן ההגעה של Kav בלי GPS."), null))
        addView(ui.row(c, "warning", t("Missed your stop", "פספסתם את התחנה"),
            t("If you're clearly still on board past it, it tells you.", "אם ברור שאתם עדיין ברכב אחרי התחנה, הוא יגיד לכם."), null))
    }

    private fun channelSettings(): Intent =
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, core.ringer.channelId())

    private fun open(i: Intent) {
        try { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (x: Exception) {
            core.kav.log("open setting: ${x.message}")
        }
    }
}
