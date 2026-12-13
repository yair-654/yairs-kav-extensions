package yair.heroes

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kav.kavapp.api.Kav
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Stay-awake reminders for one trip. Off at the start of every trip; the rider turns them on with the Stay awake button
 * over navigation's map (it needs "Follow your trips"). They come while the rider waits and rides, not while they walk,
 * and stop when the rider turns the button off, the trip ends (or another starts), or 30 minutes after the trip's
 * planned arrival, whichever comes first.
 *
 * Each reminder keeps alerting until the rider taps "I'm awake", or for 5 minutes: its notification is posted
 * insistent (Android repeats its vibration) and posted again every 10 seconds, since pulling down the notifications or a
 * volume button stops an insistent alert. With Ring, the phone's alarm sound plays as well, at the alarm volume the rider
 * set: Soldiers never changes a volume. The next reminder comes the chosen interval after "I'm awake".
 *
 * It never rings or vibrates while its notification can't show (Kav's notifications off, or this reminder's turned
 * off in Android's settings), since "I'm awake" is on the notification: it waits for the next reminder instead.
 *
 * Every way it stops, checked: "I'm awake", the button, the setting, the trip's end or a new trip, Kav's trip file
 * being gone, the 5-minute limit in code and Android's own timeout on the notification (`setTimeoutAfter`), the end time
 * after arrival, and Soldiers being switched off or updated while it rings (see [alive]).
 *
 * The next reminder has three timers for the same moment, the first wins: one of Soldiers' own while Kav runs (on
 * time to the second, as Wake Me Up's), an Android alarm, and Kav's own (`kav.alarm`), which also wakes Kav when it was
 * closed. Android may hold the last two back a little; the first is what makes it punctual during a trip.
 */
internal class StayAwake(
    private val app: Context,
    private val kav: Kav,
    private val store: Store,
    private val config: Config,
    private val texts: () -> Texts,
    /** Whether Kav still runs this copy of Soldiers: false once it's switched off or updated. */
    private val alive: () -> Boolean,
    /**
     * Whether the trip is known to be over: "Follow your trips" is on and Kav follows no trip. A safety net under the
     * trip's end event, checked before each reminder and while one rings.
     */
    private val tripOver: () -> Boolean,
    /** Whether the rider is on a walking step of the trip now: reminders wait until they're waiting or riding again. */
    private val walking: () -> Boolean,
) {
    private companion object {
        const val ALARM = "stay-awake"
        // The reminder's channels carry no sound: the sound is the phone's alarm, played below. One vibrates, one doesn't.
        const val CHANNEL_BUZZ = "soldiers_stay_awake_alarm"
        const val CHANNEL_STILL = "soldiers_stay_awake_still"
        val OLD_CHANNELS = listOf("heroes_stay_awake", "soldiers_stay_awake")
        const val NOTIFICATION_ID = 0x4E52
        const val SECOND = 1000L
        const val MINUTE = 60 * SECOND
        const val RING = 5 * MINUTE
        const val REPOST = 10 * SECOND
        const val TICK = 2 * SECOND
        const val AFTER_ARRIVAL = 30 * MINUTE
        const val NO_ARRIVAL = 4 * 60 * MINUTE
        const val EARLY = 30 * SECOND // a reminder this close to its time counts as due, and two this close are one
        val VIBRATION = longArrayOf(0, 600, 300, 600, 300, 600)
    }

    /** This copy's own name for its alarms and buttons, so a copy left from before an update never acts on them. */
    private val token = UUID.randomUUID().toString()
    private val actionFire = "yair.heroes.STAY_AWAKE_FIRE.$token"
    private val actionAwake = "yair.heroes.STAY_AWAKE_AWAKE.$token"

    /** The trip the reminders are on for, or null. */
    @Volatile var activeTrip: String? = null; private set
    @Volatile private var endAt = 0L
    @Volatile private var nextAt = 0L
    @Volatile private var lastFire = 0L
    /** While a reminder rings: when it stops by itself. 0 when it isn't ringing. */
    @Volatile private var ringUntil = 0L
    private var lastPost = 0L
    @Volatile private var dead = false
    private var player: MediaPlayer? = null
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    private val main = Handler(Looper.getMainLooper())
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                actionFire -> fire()
                actionAwake -> awake()
            }
        }
    }

    /** Soldiers' own timer for the next reminder, while Kav runs. */
    private val due = Runnable { fire() }

    private val tick = object : Runnable {
        override fun run() = ringing()
    }

    init {
        val filter = IntentFilter().apply { addAction(actionFire); addAction(actionAwake) }
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else app.registerReceiver(receiver, filter)
        kav.onAlarm(Kav.Alarm { id -> if (id == ALARM) fire() })
        for (id in OLD_CHANNELS) try { notifications.deleteNotificationChannel(id) } catch (e: Exception) { }
        // A reminder left on screen by a copy that stopped (Kav closed, or an update): this copy starts clean.
        notifications.cancel(NOTIFICATION_ID)
        restore()
        // The rider turned Stay awake off in settings: no more reminders.
        config.onChange { if (!config.stayAwake) stop("Stay awake was turned off") }
    }

    fun onChange(listener: () -> Unit) { listeners += listener }
    fun removeListener(listener: () -> Unit) { listeners -= listener }

    fun isOn(trip: String) = activeTrip == trip

    /** Turns reminders on for this trip. arrivalSec: the trip's planned arrival, seconds since 1970, or 0. */
    @Synchronized
    fun turnOn(trip: String, arrivalSec: Long) {
        if (dead) return
        val now = System.currentTimeMillis()
        activeTrip = trip
        lastFire = 0L
        endAt = if (arrivalSec > 0) arrivalSec * 1000 + AFTER_ARRIVAL else now + NO_ARRIVAL
        if (endAt <= now) endAt = now + AFTER_ARRIVAL
        schedule(minOf(now + config.interval * MINUTE, endAt))
        kav.log("Stay awake: on, every ${config.interval} min")
        changed()
    }

    /** Kav planned a new route on the way: the reminders carry on, now for the new trip and its arrival. */
    @Synchronized
    fun moved(fromTrip: String, toTrip: String, arrivalSec: Long) {
        if (activeTrip != fromTrip || fromTrip == toTrip) return
        activeTrip = toTrip
        if (arrivalSec > 0) endAt = maxOf(endAt, arrivalSec * 1000 + AFTER_ARRIVAL)
        remember()
        changed()
    }

    /** Kav started following a trip: reminders that belong to another trip stop. */
    fun started(trip: String) {
        val on = activeTrip
        if (on != null && on != trip) stop("another trip started")
    }

    /** No more reminders for this trip. why: for the log. */
    @Synchronized
    fun stop(why: String) {
        if (activeTrip == null && ringUntil == 0L) return
        kav.log("Stay awake: stopped, $why")
        activeTrip = null
        quiet()
        main.removeCallbacks(due)
        alarms.cancel(firePending())
        if (!dead) try { kav.alarm(ALARM, 0) } catch (e: Exception) { kav.log("Stay awake: couldn't cancel Kav's alarm: ${e.javaClass.simpleName}") }
        remember()
        changed()
    }

    /**
     * The trip moved to another step. Onto a walk: a reminder ringing stops (the rider is up and walking), and the next
     * comes the interval after. Off a walk: a reminder that came due during the walk rings now.
     */
    fun stepChanged() {
        if (activeTrip == null) return
        if (walking()) { if (ringUntil != 0L) synchronized(this) { quietForWalk() } }
        else if (System.currentTimeMillis() >= nextAt - EARLY) fire()
    }

    @Synchronized
    private fun quietForWalk() {
        if (ringUntil == 0L) return
        kav.log("Stay awake: walking, so this reminder stops")
        quiet()
        if (activeTrip != null) schedule(minOf(System.currentTimeMillis() + config.interval * MINUTE, endAt))
    }

    /** Notifications were turned off while a reminder rang: it stops, since nothing on screen could stop it. */
    @Synchronized
    private fun quietBlocked() {
        if (ringUntil == 0L) return
        kav.log("Stay awake: notifications were turned off, so this reminder stops")
        quiet()
        if (activeTrip != null) schedule(minOf(System.currentTimeMillis() + config.interval * MINUTE, endAt))
    }

    /** "I'm awake": this reminder stops, and the next comes the chosen interval from now. */
    @Synchronized
    private fun awake() {
        if (ringUntil == 0L) return
        kav.log("Stay awake: I'm awake")
        quiet()
        if (activeTrip != null) schedule(minOf(System.currentTimeMillis() + config.interval * MINUTE, endAt))
    }

    @Synchronized
    private fun fire() {
        if (!alive()) { shutDown(); return }
        if (activeTrip == null || ringUntil != 0L) return
        val now = System.currentTimeMillis()
        if (now >= endAt - SECOND) { stop("the trip's time is up"); return }
        if (tripOver()) { stop("the trip is over"); return }
        // Both alarms ring for the same reminder: only the first rings it. Early ones (Android may ring a little
        // early) count as due; one rung long before its time is not, and waits.
        if (now < nextAt - EARLY) return
        if (now - lastFire < EARLY) return
        // Walking: awake, plainly. The reminder waits for the next wait or ride (see stepChanged); an alarm still
        // checks again an interval from now, in case Kav doesn't say.
        if (walking()) { setTimers(minOf(now + config.interval * MINUTE, endAt)); return }
        // A reminder that can't show its notification has no "I'm awake" to stop it: it doesn't ring or vibrate at all.
        if (!canShow()) {
            kav.log("Stay awake: notifications are off for Kav or for its reminders, so this reminder doesn't ring")
            schedule(minOf(now + config.interval * MINUTE, endAt), log = false)
            return
        }
        lastFire = now
        ringUntil = minOf(now + RING, endAt)
        lastPost = 0L
        // If Kav closes while it rings, the next reminder still comes: the interval after this one would have stopped.
        schedule(minOf(ringUntil + config.interval * MINUTE, endAt), log = false)
        kav.log("Stay awake: reminder rings")
        if (config.ring) startSound()
        main.post(tick)
    }

    /** Every 2 seconds while a reminder rings: still ours, still in time, and posted again every 15 seconds. */
    private fun ringing() {
        val stopNow = synchronized(this) {
            when {
                ringUntil == 0L -> return
                !alive() -> null
                System.currentTimeMillis() >= ringUntil -> true
                tripOver() -> { stop("the trip is over"); return }
                walking() -> { quietForWalk(); return }
                !canShow() -> { quietBlocked(); return }
                else -> false
            }
        }
        when (stopNow) {
            null -> shutDown()
            true -> synchronized(this) { quiet() }
            false -> {
                val now = System.currentTimeMillis()
                if (now - lastPost >= REPOST) { lastPost = now; post(ringUntil - now) }
                main.postDelayed(tick, TICK)
            }
        }
    }

    /** The reminder on screen stops: no sound, no notification. The reminders themselves carry on. */
    private fun quiet() {
        ringUntil = 0L
        main.removeCallbacks(tick)
        stopSound()
        notifications.cancel(NOTIFICATION_ID)
    }

    /**
     * Kav no longer runs this copy (switched off, or replaced by an update): everything of this copy stops, and it
     * never acts again. The file of reminders under way stays, so an updated copy carries on with them.
     */
    private fun shutDown() {
        synchronized(this) {
            if (dead) return
            dead = true
            activeTrip = null
            quiet()
            main.removeCallbacks(due)
            alarms.cancel(firePending())
        }
        try { app.unregisterReceiver(receiver) } catch (e: Exception) { }
    }

    /** Both alarms for the next reminder; the time goes in the file too, for when Kav starts again. */
    private fun schedule(at: Long, log: Boolean = true) {
        nextAt = at
        remember()
        if (log) kav.log("Stay awake: next reminder in ${((at - System.currentTimeMillis() + 30_000) / 60_000).coerceAtLeast(0)} min")
        setTimers(at)
    }

    /** The three timers for a check at this time: Soldiers' own, an Android alarm, and Kav's. */
    private fun setTimers(at: Long) {
        main.removeCallbacks(due)
        main.postDelayed(due, (at - System.currentTimeMillis()).coerceAtLeast(0))
        val pending = firePending()
        try {
            if (Build.VERSION.SDK_INT >= 31 && !alarms.canScheduleExactAlarms()) {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            } else {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            }
        } catch (e: SecurityException) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }
        try { kav.alarm(ALARM, at) } catch (e: Exception) { kav.log("Stay awake: couldn't set Kav's alarm: ${e.javaClass.simpleName}") }
    }

    private fun firePending(): PendingIntent = PendingIntent.getBroadcast(
        app, 1, Intent(actionFire).setPackage(app.packageName),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    // Remembering the reminders across Kav being closed

    /** Kav started again with reminders on: carry on, and ring now if a reminder is due. */
    @Synchronized
    private fun restore() {
        try {
            if (!store.stayAwakeFile.isFile) return
            val j = JSONObject(store.stayAwakeFile.readText())
            val trip = j.optString("trip")
            val end = j.optLong("endAt")
            val next = j.optLong("nextAt")
            val now = System.currentTimeMillis()
            if (trip.isEmpty() || end <= now || !config.stayAwake) { store.stayAwakeFile.delete(); return }
            activeTrip = trip
            endAt = end
            nextAt = next
            if (next <= now + EARLY) fire() else schedule(next)
        } catch (e: Exception) {
            store.stayAwakeFile.delete()
        }
    }

    private fun remember() {
        val trip = activeTrip
        try {
            if (trip == null) store.stayAwakeFile.delete()
            else store.stayAwakeFile.writeText(
                JSONObject().put("trip", trip).put("endAt", endAt).put("nextAt", nextAt).toString()
            )
        } catch (e: Exception) {
            // Not remembered: the reminders still run while Kav does.
        }
    }

    private fun awakePending(): PendingIntent = PendingIntent.getBroadcast(
        app, 4, Intent(actionAwake).setPackage(app.packageName),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    // The alarm sound

    /** The phone's alarm sound, looping, at the rider's own alarm volume. Soldiers never changes a volume. */
    private fun startSound() = main.post {
        if (player != null || ringUntil == 0L) return@post
        val uri = RingtoneManager.getActualDefaultRingtoneUri(app, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: return@post
        player = try {
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(app, uri)
                isLooping = true
                prepare()
                start()
            }
        } catch (e: Exception) {
            kav.log("Stay awake: couldn't play the alarm sound: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun stopSound() = main.post {
        player?.let { p -> try { p.stop() } catch (e: Exception) { }; p.release() }
        player = null
    }

    // The notification

    private fun post(leftMs: Long) {
        if (Build.VERSION.SDK_INT >= 33 &&
            app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            kav.log("Stay awake: Kav isn't allowed to show notifications, so the reminder can't show")
            return
        }
        val t = texts()
        val channel = ensureChannel(t)
        val icon = Icon.createWithBitmap(Icons.flag)
        fun builder(title: String, text: String) = Notification.Builder(app, channel)
            .setSmallIcon(icon)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(Notification.CATEGORY_ALARM)
            .setShowWhen(true)
            .setWhen(lastFire)
            .setTimeoutAfter(leftMs.coerceAtLeast(SECOND))
            .addAction(Notification.Action.Builder(icon, t.awake, awakePending()).build())
            .apply {
                app.packageManager.getLaunchIntentForPackage(app.packageName)?.let { open ->
                    setContentIntent(PendingIntent.getActivity(app, 3, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                }
            }
        // Locked, the phone shows the public version: "Stay awake", with no word about a weapon. "I'm awake" works
        // without unlocking, so a tired soldier can answer it at once.
        val public = builder(t.stayAwake, t.notifTextPublic).build()
        val n = builder(t.notifTitle, t.notifText)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .build()
        n.flags = n.flags or Notification.FLAG_INSISTENT
        notifications.notify(NOTIFICATION_ID, n)
    }

    /**
     * Whether a reminder's notification, with its "I'm awake", can show now: Kav may post notifications, they aren't
     * turned off for Kav, and the rider hasn't turned off this reminder's channel. A channel not made yet will be, at
     * high importance, when the reminder posts.
     */
    private fun canShow(): Boolean = try {
        when {
            Build.VERSION.SDK_INT >= 33 &&
                app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED -> false
            !notifications.areNotificationsEnabled() -> false
            else -> notifications.getNotificationChannel(if (config.vibrateOn) CHANNEL_BUZZ else CHANNEL_STILL)
                ?.let { it.importance != NotificationManager.IMPORTANCE_NONE } ?: true
        }
    } catch (e: Exception) {
        false
    }

    /** The channel for "Nonstop vibration" on or off. Its lock-screen setting is fixed when Android first makes it. */
    private fun ensureChannel(t: Texts): String {
        val buzz = config.vibrateOn
        val id = if (buzz) CHANNEL_BUZZ else CHANNEL_STILL
        val channel = NotificationChannel(id, if (buzz) t.channel else t.channelStill, NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(buzz)
            if (buzz) vibrationPattern = VIBRATION
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            setSound(null, null)
        }
        // Creating it again only updates its name: the rider's own choices for the channel are kept.
        notifications.createNotificationChannel(channel)
        return id
    }

    private fun changed() { for (l in listeners) l() }
}
