package yair.wakemeup

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Its part of its page in Settings › Extensions, under the settings Kav draws from the manifest. Only Kav's own
 * components (kav.ui()), so it looks like the rest of Kav, with its explanations as Kav's own rows.
 *
 *  - To do on this phone: only what's still missing for the switches that are on, each a tap from the right setting.
 *  - Sound (with "Alarm sound" on): which sound rings; opens a list of the phone's own sounds.
 *  - How it works: Kav's rows with its gray icons.
 *  - At the very bottom, a test alarm, with Kav closed too.
 *
 * Re-checked every 2 s while open, and redrawn only when something changed, so a row comes back if something is
 * turned off again on the phone.
 */
class SettingsPage(c: Context, private val core: Core) : LinearLayout(c) {
    private val ui = core.kav.ui()
    private val listener: () -> Unit = { fill() }
    private var shown = ""
    private var main = LinearLayout(c).apply { orientation = VERTICAL }
    private val pages = ui.pages(c, main)
    private var onSounds = false

    // While the page is open, every 2 s: did anything on the phone change (a permission turned off again, say)?
    private val recheck = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) return
            if (state() != shown) fill()
            postDelayed(this, 2_000)
        }
    }

    init {
        orientation = VERTICAL
        addView(pages.view(), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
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
        core.sounds.stopPreview() // the page went: the preview stops with it
        super.onDetachedFromWindow()
    }

    // Back from Android's settings: what's allowed may have changed. Leaving Kav: the preview stops.
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) fill() else core.sounds.stopPreview()
    }

    /** Everything the rows depend on, as one string. */
    private fun state(): String {
        val c = context
        val p = core.prefs
        val nm = c.getSystemService(NotificationManager::class.java)
        val ch = nm?.getNotificationChannel(core.ringer.channelId())
        val am = c.getSystemService(AudioManager::class.java)
        return listOf(
            core.kav.locale(), core.watcher.followOn, p.fullScreen, p.sound, p.vibrate, p.rideAlarm, p.nextOnly, p.waitAlarm, p.leadS,
            core.sounds.chosenTitle, nm?.areNotificationsEnabled(), ch?.importance, ch?.canBypassDnd(),
            c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION),
            c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION),
            Settings.canDrawOverlays(c), am?.ringerMode,
            am?.getStreamVolume(AudioManager.STREAM_ALARM), core.ringer.current != null,
        ).joinToString("|")
    }

    private fun fill() {
        shown = state()
        val c = context
        val t = core::t
        val p = core.prefs
        val pkg = Uri.parse("package:" + c.packageName)
        main.removeAllViews()

        // To do on this phone: only what's still missing, each in a card of Kav's rows.
        main.addView(ui.header(c, t("To do on this phone", "מה לעשות בטלפון")))
        val todo = mutableListOf<View>()
        fun need(icon: String, title: String, sub: String, go: Intent?) {
            todo += ui.row(c, icon, title, sub, go?.let { i -> Runnable { open(i) } })
        }

        if (!core.watcher.followOn) {
            need("info", t("Turn on \"Follow your trips\"", "הפעילו \"מעקב אחרי הנסיעות שלכם\""),
                t("The switch is at the top of this page. Without it, it can't see your rides.",
                  "המתג נמצא למעלה בדף הזה. בלעדיו התוסף לא רואה את הנסיעות."), null)
        }

        val nm = c.getSystemService(NotificationManager::class.java)
        val channel = nm?.getNotificationChannel(core.ringer.channelId())
        val notificationsOn = nm != null && nm.areNotificationsEnabled() &&
            (channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE)
        if (!notificationsOn) {
            need("warning", t("Turn on Kav's notifications", "הפעילו את ההתראות של Kav"),
                t("The alarm comes as a notification, so without them you won't hear it.",
                  "הצלצול מגיע כהתראה, ובלעדיהן לא תשמעו אותו."), channelSettings())
        }

        val located = c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!located) {
            need("warning", t("Allow location for Kav", "אפשרו ל-Kav גישה למיקום"),
                t("Without location, it wakes you by Kav's times alone.", "בלי מיקום, הוא מעיר לפי הזמנים של Kav בלבד."),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
        }

        if (p.fullScreen && !Settings.canDrawOverlays(c)) {
            // Kav doesn't come from a store, so Android 13 and newer lock this setting until restricted settings are allowed.
            val steps = Build.VERSION.SDK_INT >= 33
            if (steps) {
                need("settings", t("1. Allow restricted settings", "1. אפשרו הגדרות מוגבלות"),
                    t("In Kav's app info, tap ⋮ and choose this option.", "בפרטי האפליקציה של Kav, לחצו על ⋮ ובחרו באפשרות הזו."),
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
            }
            need("settings",
                if (steps) t("2. Allow display over other apps", "2. אפשרו הצגה מעל אפליקציות אחרות")
                else t("Allow display over other apps", "אפשרו הצגה מעל אפליקציות אחרות"),
                t("This lets it open over other apps.", "כך הוא יכול להיפתח מעל אפליקציות אחרות."),
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg))
        }

        if (notificationsOn && channel != null && !channel.canBypassDnd()) {
            need("settings", t("Let it through \"Do Not Disturb\"", "אפשרו לו לעבור את \"נא לא להפריע\""),
                t("Tap here and allow it to override, so it rings in that mode too.",
                  "לחצו כאן ואפשרו לו לעקוף, כדי שיצלצל גם במצב הזה."), channelSettings())
        }

        val am = c.getSystemService(AudioManager::class.java)
        if (p.sound && am != null) {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM).coerceAtLeast(1)
            if (am.getStreamVolume(AudioManager.STREAM_ALARM) * 4 < max) {
                need("warning", t("Your alarm volume is low", "עוצמת השעון המעורר נמוכה"),
                    t("Tap here to turn it up.", "לחצו כאן כדי להגביר אותה."), Intent(Settings.ACTION_SOUND_SETTINGS))
            }
        }
        if (p.vibrate && !p.sound && am?.ringerMode == AudioManager.RINGER_MODE_SILENT) {
            need("warning", t("Your phone is on silent", "הטלפון במצב שקט"),
                t("So it won't vibrate outside Kav.", "לכן מחוץ ל-Kav הוא לא ירטט."), null)
        }

        if (todo.isEmpty()) todo += ui.row(c, "check", t("Ready", "מוכן"), t("Nothing else to allow.", "אין עוד מה לאפשר."), null)
        main.addView(rowsCard(todo), cardParams())

        // The sound, under the to-do list (only with "Alarm sound" on).
        if (p.sound) {
            core.sounds.warm()
            main.addView(rowsCard(listOf(ui.row(c, "settings", t("Sound", "צליל"), core.sounds.chosenTitle) { openSounds() })), cardParams())
        }

        // How it works: Kav's rows with its gray icons, as in Kav's own pages.
        main.addView(ui.header(c, t("How it works", "איך זה עובד")))
        main.addView(rowsCard(listOf(
            ui.row(c, "bus", t("On a bus or train", "בנסיעה"),
                t("Wakes you before your stop, by Kav's live times.", "מעיר אתכם לפני התחנה שלכם, לפי הזמנים החיים של Kav."), null),
            ui.row(c, "clock", t("At a stop", "בתחנה"),
                t("Wakes you before your line arrives.", "מעיר אתכם לפני שהקו שלכם מגיע."), null),
            ui.row(c, "pin", t("Your stop is next", "התחנה שלכם היא הבאה"),
                t("With \"Only once my stop is next\" on, it rings only after you pass the stop before yours. When stops are close, that can be less than the time you chose.",
                  "כש\"רק כשהתחנה שלי היא הבאה\" פועל, הוא מצלצל רק אחרי שעברתם את התחנה שלפני שלכם. כשהתחנות קרובות, זה יכול להיות פחות מהזמן שבחרתם."), null),
            ui.row(c, "warning", t("Missed your stop", "פספסתם את התחנה"),
                t("If you clearly haven't got off after your stop, it tells you.", "אם ברור שעדיין לא ירדתם אחרי התחנה, הוא יגיד לכם."), null),
            ui.row(c, "check", t("Stopping it", "איך עוצרים"),
                t("As you chose above: a button in the notification (also on the lock screen), or holding or typing a number in Kav.",
                  "כמו שבחרתם למעלה: כפתור בהתראה (גם במסך הנעילה), או החזקה או הקלדת מספר ב-Kav."), null),
        )), cardParams())

        // A test, at the very bottom.
        main.addView(ui.button(c, t("Test alarm in 5 seconds", "צלצול בדיקה בעוד 5 שניות"), false) {
            Toast.makeText(c, t("A test alarm rings in 5 seconds. Works with Kav closed too.", "צלצול בדיקה בעוד 5 שניות. עובד גם כש-Kav סגורה."),
                Toast.LENGTH_SHORT).show()
            core.ringTestSoon()
        }, buttonParams())
    }

    // The list of sounds

    private fun openSounds() {
        onSounds = true
        pages.forward(soundsPage())
    }

    private fun backToMain() {
        core.sounds.stopPreview()
        onSounds = false
        main = LinearLayout(context).apply { orientation = VERTICAL }
        fill()
        pages.back(main)
    }

    private fun soundsPage(): View {
        val c = context
        val t = core::t
        val d = c.resources.displayMetrics.density
        val page = LinearLayout(c).apply { orientation = VERTICAL }
        page.addView(ui.row(c, "back", t("Sound", "צליל"), null) { backToMain() })
        val body = LinearLayout(c).apply { orientation = VERTICAL }
        page.addView(body)
        var alarms = emptyList<Sound>()
        var tones = emptyList<Sound>()
        var loaded = false

        fun refill() {
            body.removeAllViews()
            val sounds = core.sounds
            val chosen = sounds.chosenUri

            // Your choice, on top.
            body.addView(rowsCard(listOf(ui.row(c, "check", sounds.chosenTitle,
                if (sounds.ownChosen) t("Your file", "הקובץ שלכם") else null, null))), cardParams())

            // A sound of your own: pick one, or play, replace or delete the one you have.
            fun pick() {
                core.kav.pickFile(arrayOf("audio/*")) { picked ->
                    if (picked == null) return@pickFile
                    sounds.takeOwn(Uri.parse(picked)) { why ->
                        when (why) {
                            null -> sounds.own?.let { sounds.preview(Uri.parse(it.uri)) }
                            "big" -> Toast.makeText(c, t("This file is over 10 MB. Choose a smaller one.",
                                "הקובץ הזה גדול מ-10MB. בחרו קובץ קטן יותר."), Toast.LENGTH_LONG).show()
                            else -> Toast.makeText(c, t("This file can't be played. Choose another.",
                                "אי אפשר לנגן את הקובץ הזה. בחרו קובץ אחר."), Toast.LENGTH_LONG).show()
                        }
                        refill()
                    }
                }
            }
            val own = sounds.own
            body.addView(rowsCard(if (own == null) listOf(
                ui.row(c, "plus", t("A sound from a file on your phone", "צליל מקובץ בטלפון שלכם"),
                    t("Pick one that's loud from the start.", "כדאי לבחור צליל שחזק כבר מההתחלה.")) { pick() },
            ) else listOf(
                ui.row(c, if (sounds.ownChosen) "check" else null, own.title, t("Your file", "הקובץ שלכם")) {
                    sounds.choose(own); sounds.preview(Uri.parse(own.uri)); refill()
                },
                ui.row(c, "edit", t("Replace", "החלפה"), null) { pick() },
                ui.row(c, "delete", t("Delete", "מחיקה"), null) {
                    ui.dialog(c, t("Delete your sound?", "למחוק את הצליל שלכם?"),
                        t("The default alarm sound will ring instead.", "במקומו יצלצל צליל השעון המעורר הרגיל."),
                        t("Delete", "מחיקה")) { sounds.deleteOwn(); refill() }
                },
            )), cardParams())

            // The phone's own sounds, a check on the chosen one.
            fun item(s: Sound?): View {
                val selected = (s?.uri ?: "") == chosen
                return ui.row(c, if (selected) "check" else null, s?.title ?: sounds.defaultTitle(), null) {
                    sounds.choose(s)
                    sounds.preview(if (s == null) sounds.defaultUri() else Uri.parse(s.uri))
                    refill()
                }
            }
            body.addView(ui.header(c, t("Alarm sounds", "צלילי שעון מעורר")))
            val first = mutableListOf(item(null))
            if (!loaded) first += ui.row(c, "clock", t("Loading your phone's sounds…", "טוען את הצלילים של הטלפון…"), null, null)
            alarms.forEach { first += item(it) }
            body.addView(rowsCard(first), cardParams())
            if (tones.isNotEmpty()) {
                body.addView(ui.header(c, t("Ringtones", "רינגטונים")))
                body.addView(rowsCard(tones.map { item(it) }), cardParams())
            }
            body.addView(TextView(c).apply {
                text = t("Tap a sound to hear it and choose it.", "לחצו על צליל כדי לשמוע ולבחור אותו.")
                setTextColor(ui.color("textSecondary"))
                textSize = ui.textSize("caption").takeIf { it > 0 } ?: 12f
                val p = (12 * d).toInt()
                setPadding(p, 0, p, p)
            })
        }
        refill()
        core.sounds.lists { (a, r) -> alarms = a; tones = r; loaded = true; if (onSounds) refill() }
        return page
    }

    /** Kav's rows in one card, in Kav's colors and corners, with a thin line between them. */
    private fun rowsCard(rows: List<View>): View {
        val c = context
        val d = c.resources.displayMetrics.density
        val col = LinearLayout(c).apply { orientation = VERTICAL }
        rows.forEachIndexed { i, row ->
            if (i > 0) col.addView(View(c).apply { setBackgroundColor(ui.color("separator")) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, d.toInt().coerceAtLeast(1)))
            col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val pad = (4 * d).toInt()
        return FrameLayout(c).apply {
            background = GradientDrawable().apply {
                setColor(ui.color("surfaceRaised").takeIf { it != 0 } ?: Color.DKGRAY)
                cornerRadius = (ui.dp("rCard").takeIf { it > 0 } ?: 22f) * d
                setStroke(d.toInt().coerceAtLeast(1), ui.color("separator"))
            }
            clipToOutline = true
            setPadding(pad, pad, pad, pad)
            addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun buttonParams() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        val m = ((ui.dp("gap2").takeIf { it > 0 } ?: 8f) * context.resources.displayMetrics.density).toInt()
        setMargins(0, m, 0, 0)
    }

    private fun cardParams() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        val m = ((ui.dp("gap4").takeIf { it > 0 } ?: 16f) * context.resources.displayMetrics.density).toInt()
        setMargins(0, m, 0, m)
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
