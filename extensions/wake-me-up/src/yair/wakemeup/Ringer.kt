package yair.wakemeup

import android.app.Activity
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import java.lang.ref.WeakReference
import kotlin.random.Random

/** One alarm: the stop to get off at, and the number to type when that's how it stops. missed: you rode past it. */
class Ring(val key: String, val stopName: String, val line: String, val test: Boolean, val missed: Boolean = false) {
    val code: String = (1000 + Random.nextInt(9000)).toString()
}

/**
 * Rings: the sound, the notification (which also carries the vibration, since Kav has no permission to vibrate by
 * itself), bringing Kav up over other apps once unlocked, and telling the overlay views to show the alarm.
 */
class Ringer(private val core: Core) {
    var current: Ring? = null
        private set

    private val listeners = LinkedHashSet<() -> Unit>()
    private var overlay: WeakReference<View>? = null
    // Every overlay view Kav has on screen now; only the newest one draws the alarm, so it's never drawn twice.
    private val overlays = ArrayList<WeakReference<View>>()
    private var endsAt = 0L
    private var flagged: WeakReference<Activity>? = null
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null

    private val app get() = core.app
    private val nm get() = app.getSystemService(NotificationManager::class.java)
    private val actionStop get() = app.packageName + ".wakemeup.STOP"
    private val actionGone get() = app.packageName + ".wakemeup.GONE"

    private val giveUp = Runnable { stop("time limit") }
    // While it rings, every 2 s: still the copy Kav runs? Switched off, it stops at once.
    private val watchdog = object : Runnable {
        override fun run() {
            if (current == null) return
            if (!core.alive()) { stop("switched off"); core.watcher.shutDown(); return }
            core.main.postDelayed(this, 2_000)
        }
    }
    private val repost = object : Runnable {
        override fun run() {
            if (current == null) return
            // Switched off or reloaded: Kav no longer calls this copy, so it stops its own alarm.
            if (!core.alive()) { stop("switched off"); core.watcher.shutDown(); return }
            notifyNow()
            core.main.postDelayed(this, REPOST_MS)
        }
    }
    private val beep = object : Runnable {
        override fun run() {
            val t = tone ?: return
            try { t.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 900) } catch (x: Exception) {}
            core.main.postDelayed(this, 1100)
        }
    }

    fun setUp() {
        // Kav (re)started: whatever rang before is gone with the old Kav, so no leftover notification may stay.
        try { nm?.cancel(NOTIFICATION_ID) } catch (x: Exception) {}
        try { channels() } catch (x: Exception) { core.kav.log("channels: ${x.message}") }
        try { receiver() } catch (x: Exception) { core.kav.log("receiver: ${x.message}") }
    }

    fun ring(r: Ring) {
        if (r.test && current?.test == false) { core.kav.log("test skipped: a real alarm is ringing"); return }
        if (current != null) stop("another alarm")
        current = r
        endsAt = SystemClock.elapsedRealtime() + core.prefs.giveUpMin * 60_000L
        startSound()
        notifyNow()
        core.main.postDelayed(repost, REPOST_MS)
        core.main.postDelayed(giveUp, core.prefs.giveUpMin * 60_000L)
        core.main.postDelayed(watchdog, 2_000)
        bringForward()
        changed()
    }

    fun stopFor(key: String, why: String) {
        if (current?.key == key) stop(why)
    }

    fun stop(why: String) {
        val r = current ?: return
        current = null
        // Stopped by the rider: they're awake, so no "you missed your stop" for this ride later.
        if (why in RIDER) core.watcher.stoppedByRider(r.key)
        core.main.removeCallbacks(repost)
        core.main.removeCallbacks(giveUp)
        core.main.removeCallbacks(watchdog)
        stopSound()
        try { nm?.cancel(NOTIFICATION_ID) } catch (x: Exception) {}
        flagged?.get()?.let { keepOn(it, false) }
        flagged = null
        core.kav.log("stopped: $why")
        changed()
    }

    fun settingsChanged() {
        if (current != null) {
            if (!core.prefs.sound) stopSound() else if (player == null && tone == null) startSound()
            notifyNow()
        }
        changed()
    }

    private val RIDER = setOf("tapped", "held", "number", "notification")

    fun channelId() = if (core.prefs.vibrate) CH_BUZZ else CH_STILL

    fun overlayGone(v: View) {
        val wasNewest = isNewest(v)
        overlays.removeAll { it.get().let { o -> o == null || o === v || !o.isAttachedToWindow } }
        overlay = overlays.lastOrNull()
        if (wasNewest) changed() // the one before takes over
    }

    fun isNewest(v: View): Boolean = overlays.lastOrNull()?.get() === v

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }

    /** An overlay view was made: the alarm shows there, newest view only. */
    fun overlayShown(v: View) {
        overlays.removeAll { it.get().let { o -> o == null || o === v || !o.isAttachedToWindow } }
        overlays.add(WeakReference(v))
        overlay = WeakReference(v)
        changed() // the older ones clear
        if (current != null) activityOf(v.context)?.let { keepOn(it, true) }
    }

    private fun changed() {
        for (l in listeners.toList()) {
            try { l() } catch (x: Exception) { core.kav.log("overlay: ${x.message}") }
        }
    }

    // The notification

    private fun channels() {
        val m = nm ?: return
        val buzz = NotificationChannel(CH_BUZZ, core.t("Wake Me Up alarm", "ההתראה של תעיר אותי"), NotificationManager.IMPORTANCE_HIGH).apply {
            description = core.t("Rings and vibrates when you have to get off", "מצלצלת ורוטטת כשצריך לרדת")
            setSound(null, null)
            enableVibration(true)
            vibrationPattern = PATTERN
            enableLights(true)
            lightColor = RED
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        val still = NotificationChannel(CH_STILL, core.t("Wake Me Up alarm, no vibration", "ההתראה של תעיר אותי, בלי רטט"), NotificationManager.IMPORTANCE_HIGH).apply {
            description = core.t("When nonstop vibration is off", "כשרטט בלי הפסקה כבוי")
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        for (old in OLD_CHANNELS) try { m.deleteNotificationChannel(old) } catch (x: Exception) {}
        m.createNotificationChannels(listOf(buzz, still))
    }

    private fun receiver() {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val action = i.action
                core.main.post {
                    when (action) {
                        actionStop -> if (current?.test == true || core.prefs.stopWith == "tap") stop("notification")
                        actionGone -> if (current != null && core.alive()) notifyNow() // swiped away: back it comes
                    }
                }
            }
        }
        val f = IntentFilter().apply { addAction(actionStop); addAction(actionGone) }
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED) else app.registerReceiver(r, f)
        // Unlocked while it rings: now Kav may come to the front with the alarm.
        val unlocked = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { core.main.post { bringForward() } }
        }
        val u = IntentFilter(Intent.ACTION_USER_PRESENT)
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(unlocked, u, Context.RECEIVER_NOT_EXPORTED) else app.registerReceiver(unlocked, u)
    }

    private fun notifyNow() {
        val r = current ?: return
        val m = nm ?: return
        val p = core.prefs
        val left = endsAt - SystemClock.elapsedRealtime()
        if (left <= 0) { stop("time limit"); return }
        val where = where(r)
        val how = when {
            r.test -> core.t("A test.", "בדיקה.")
            p.stopWith == "tap" -> core.t("Tap I'm getting off to stop it.", "לחצו על אני יורד/ת כדי לעצור.")
            p.stopWith == "hold" -> core.t("Open Kav and hold the button.", "פתחו את Kav והחזיקו את הכפתור.")
            else -> core.t("Open Kav and type the number.", "פתחו את Kav והקלידו את המספר.")
        }
        val b = Notification.Builder(app, channelId())
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title(r))
            .setContentText(where)
            .setStyle(Notification.BigTextStyle().bigText("$where\n$how"))
            .setCategory(Notification.CATEGORY_ALARM)
            // On the lock screen only the public version shows: its title, no stop, no line.
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(Notification.Builder(app, channelId())
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title(r))
                .setCategory(Notification.CATEGORY_ALARM)
                .setColor(RED)
                .build())
            .setOngoing(true)
            .setOnlyAlertOnce(false)
            .setColor(RED)
            .setDeleteIntent(broadcast(actionGone, 2))
            // Android removes it by itself at the time limit, even if Kav is closed and can't.
            .setTimeoutAfter(left)
        openKav()?.let { b.setContentIntent(it) }
        if (r.test || p.stopWith == "tap") {
            val label = if (r.test) core.t("End test", "סיום הבדיקה") else core.t("I'm getting off", "אני יורד/ת")
            val action = Notification.Action.Builder(
                Icon.createWithResource(app, android.R.drawable.ic_lock_idle_alarm), label, broadcast(actionStop, 1))
            // Android 12 and newer: the button asks to unlock first.
            if (Build.VERSION.SDK_INT >= 31) action.setAuthenticationRequired(true)
            b.addAction(action.build())
        }
        val n = b.build()
        // Insistent: Android repeats the vibration until the notification goes or the shade is opened (then it's posted again).
        n.flags = n.flags or Notification.FLAG_INSISTENT
        try { m.notify(NOTIFICATION_ID, n) } catch (x: Exception) { core.kav.log("notification: ${x.message}") }
    }

    fun title(r: Ring): String =
        if (r.missed) core.t("You missed your stop", "פספסת את התחנה") else core.t("Your stop!", "התחנה שלך!")

    fun where(r: Ring): String {
        val stop = r.stopName.ifBlank { core.t("your stop", "התחנה שלך") }
        return if (r.line.isBlank()) stop else "$stop · " + core.t("Line ${r.line}", "קו ${r.line}")
    }

    private fun broadcast(action: String, code: Int): PendingIntent =
        PendingIntent.getBroadcast(app, code, Intent(action).setPackage(app.packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun kavIntent(): Intent? =
        app.packageManager.getLaunchIntentForPackage(app.packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun openKav(): PendingIntent? {
        val i = kavIntent() ?: return null
        return PendingIntent.getActivity(app, 3, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    // The sound

    private fun startSound() {
        if (!core.prefs.sound) return
        // At the rider's own alarm volume: it never changes their volume.
        val uri = try { RingtoneManager.getActualDefaultRingtoneUri(app, RingtoneManager.TYPE_ALARM) } catch (x: Exception) { null }
            ?: Settings.System.DEFAULT_ALARM_ALERT_URI
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build())
                setDataSource(app, uri)
                isLooping = true
                prepare()
                start()
            }
        } catch (x: Exception) {
            core.kav.log("alarm sound: ${x.message}, beeping instead")
            try { player?.release() } catch (y: Exception) {}
            player = null
            try {
                tone = ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME) // relative to the alarm volume
                core.main.post(beep)
            } catch (y: Exception) { core.kav.log("beep: ${y.message}") }
        }
    }

    private fun stopSound() {
        try { player?.stop() } catch (x: Exception) {}
        try { player?.release() } catch (x: Exception) {}
        player = null
        core.main.removeCallbacks(beep)
        try { tone?.release() } catch (x: Exception) {}
        tone = null
    }

    // Opening over other apps. Never over the lock screen: Kav must never be seen or used without unlocking. Locked,
    // the alarm is only its notification; once the phone is unlocked, Kav comes to the front with the alarm.

    private fun bringForward() {
        if (current == null || !core.prefs.fullScreen) return
        if (app.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) {
            core.kav.log("locked: notification only, Kav opens once unlocked")
            return
        }
        // Opening Kav from the background is only allowed once the rider let Kav "Display over other apps".
        if (!Settings.canDrawOverlays(app)) { core.kav.log("open over other apps: Display over other apps isn't allowed"); return }
        val i = kavIntent() ?: return
        try { app.startActivity(i) } catch (x: Exception) { core.kav.log("open over other apps: ${x.message}") }
    }

    /** Keeps the screen on while the alarm shows in Kav (unlocked only: Kav never shows over the lock screen). */
    private fun keepOn(a: Activity, on: Boolean) {
        try {
            if (on) a.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else a.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (on) flagged = WeakReference(a)
        } catch (x: Exception) {
            core.kav.log("screen on: ${x.message}")
        }
    }

    private fun activityOf(context: Context?): Activity? {
        var c = context
        while (c != null) {
            if (c is Activity) return c
            c = (c as? ContextWrapper)?.baseContext
        }
        return null
    }
}
