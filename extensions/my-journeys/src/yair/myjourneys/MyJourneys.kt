package yair.myjourneys

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon as Glyph
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import kav.kavapp.api.Kav
import kav.kavapp.api.KavExtension
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Kav makes this class (the manifest's "native" entry) and calls start once each time Kav starts. */
class MyJourneys : KavExtension {
    override fun start(kav: Kav) { Core(kav).start() }
}

private fun hand(name: String) = Executors.newSingleThreadExecutor { r -> Thread(r, name).apply { isDaemon = true } }

/** Everything a page says about a period, worked out and ready to show. */
internal class Ready(val period: Period, val version: Int, val day: LocalDate, val words: String, val s: Stats, val was: Stats?, val all: List<Trip>, val marks: List<Milestone>)

/**
 * What every part shares: the trips, their writing down, and the screens. worker does the quick things in turn; slow the
 * long ones (adding old trips), so a page never waits for them. Both null in tests: everything at once, in place.
 */
internal class Core(val kav: Kav, private val worker: ExecutorService? = hand("my-journeys"), private val slow: ExecutorService? = if (worker == null) null else hand("my-journeys-old")) {
    private val app: Context = kav.context().applicationContext
    private val main = Handler(Looper.getMainLooper())
    val store = Store(app) { kav.log(it) }
    private val stops = Stops(kav)
    val old = OldTrips(app, kav, store, stops)
    val finder = Finder(kav, store, stops) { old.raw().orEmpty() }
    val recorder = Recorder(store, stops::town) { kav.log(it) }
    private val where = Where(app, this)
    val song = Song(app, this)
    /** The period last looked at, while Kav runs. */
    var shown: Period? = null
    /** Which closed rows the rider opened, while Kav runs. */
    val opened = HashSet<String>()
    var today: () -> LocalDate = { LocalDate.now(ISRAEL) }

    /** Off the main thread, one thing after the other. A failure is written in the log and never closes Kav. */
    fun io(run: () -> Unit) = on(worker, run)

    private fun on(hand: ExecutorService?, run: () -> Unit) {
        val safe = Runnable { try { run() } catch (e: Throwable) { kav.log("${e.javaClass.simpleName}: ${e.message} at ${e.stackTrace.firstOrNull { it.className.startsWith("yair.") }}") } }
        if (hand == null) safe.run() else try { hand.execute(safe) } catch (e: java.util.concurrent.RejectedExecutionException) { /* Switched off meanwhile. */ }
    }

    fun ui(run: () -> Unit) { if (Looper.myLooper() == Looper.getMainLooper()) run() else main.post { run() } }

    fun texts(): Texts {
        val he = kav.locale() == "he"
        val p = runCatching { JSONObject(kav.prefs()) }.getOrDefault(JSONObject())
        return Texts(he, p.optInt("clock", 24) == 12, p.optString("stopNames", if (he) "he" else "en") == "he")
    }
    fun look(c: Context): Look = Look(c, kav.ui(), texts()) { look(c) }

    // Pages, ready before they're asked for

    private val readies = HashMap<String, Ready>()
    fun ready(p: Period): Ready? = synchronized(readies) { readies[p.key] }?.takeIf { it.version == store.version && it.day == today() && it.words == texts().key }

    /** Off the main thread. */
    fun prepare(p: Period): Ready = ready(p) ?: run {
        val version = store.version
        val day = today()
        val t = texts()
        val trips = named(store.trips(), t)
        Ready(p, version, day, t.key, Stats(p, trips), if (p.kind == Period.Kind.ALL) null else Stats(p.before(), trips), trips, Milestone.shown(trips)).also {
            synchronized(readies) { if (readies.size > 24 || readies.values.any { r -> r.version != version || r.words != t.key }) readies.clear(); readies[p.key] = it }
        }
    }

    /** Trips with their stops' names in the language the rider reads them in now, whatever it was when they were saved. */
    @Synchronized private fun named(l: List<Trip>, t: Texts): List<Trip> {
        fun off(s: String) = s.any { it.isLetter() } && s.any { it in 'א'..'ת' } != t.heStops
        if (l.none { x -> off(x.from.name) || off(x.to.name) || x.rides.any { r -> off(r.from.name) || off(r.to.name) } }) return l
        if (!stops.ready()) { unsaid = true; return l }
        if (spoken != t.heStops) { spoken = t.heStops; stops.forget(); said.clear() }
        // Each name is looked up once; one that isn't a stop's (an address, a place searched for) stays as it was written.
        fun name(code: Int, s: String) = if (!off(s)) s else (if (code > 0) stops.name(code) else null) ?: said.getOrPut(s) { stops.shown(s, t.heStops) ?: s }
        return l.map { x -> x.map({ it.called(name(it.code, it.name)) }) { r -> r.stops.mapIndexed { i, s -> name(r.codes.getOrElse(i) { 0 }, s) } } }
    }
    private var spoken: Boolean? = null
    private val said = HashMap<String, String>()

    /** Past searches to choose from, named as the rider reads them now. Off the main thread. */
    fun searches(): List<Trip>? = old.searches()?.let { named(it, texts()) }
    /** Names in the other language were shown as they are, since Kav's timetable hadn't loaded. */
    @Volatile private var unsaid = false

    // Working out where old rides ended (Finder): only while the rider is in My Journeys or not in Kav at all

    private val asker: ExecutorService? = if (worker == null) null else hand("my-journeys-ask")
    @Volatile private var here = 0
    @Volatile private var front = true
    @Volatile private var asking = false
    private fun free() = here > 0 || !front

    /** One of My Journeys' own pages came up, or went. */
    fun entered() { here++; ask() }
    fun left() { here = maxOf(0, here - 1) }
    fun front(on: Boolean) { front = on; if (!on) ask() }

    fun ask() {
        if (asking || asker == null || !store.useTickets) return
        asking = true
        on(asker) {
            try {
                // Kav loads its timetable for a moment after it starts.
                var waits = 0
                while (free() && alive() && !stops.ready() && waits++ < 60) Thread.sleep(2_000)
                if (waits > 0) sync()
                var busy = 0
                while (free() && alive() && work == null && stops.ready()) {
                    val rest = when (finder.step()) {
                        Finder.Step.DONE -> break
                        Finder.Step.FREE -> { told(work); 0L }
                        Finder.Step.ASKED -> { busy = 0; 4_000L }
                        Finder.Step.BUSY -> { if (++busy > 4) break; 20_000L * busy }
                    }
                    var left = rest
                    while (left > 0 && free()) { Thread.sleep(250); left -= 250 }
                }
            } finally { finder.tell(); asking = false; told(work) }
        }
    }

    // Something long going on: adding old trips

    class Work(val source: Source, val done: Int, val of: Int)
    @Volatile var work: Work? = null; private set
    private val watching = LinkedHashSet<() -> Unit>()
    fun watch(l: () -> Unit) { watching.add(l) }
    fun unwatch(l: () -> Unit) { watching.remove(l) }
    private fun told(w: Work?) { work = w; ui { watching.toList().forEach { it() } } }

    /** Adds old trips, saying how far it got. Only one at a time. */
    fun adding(source: Source, run: ((Int, Int) -> Unit) -> Unit) {
        if (work != null) return
        told(Work(source, 0, 0))
        on(slow) { try { run { done, of -> told(Work(source, done, of)) } } finally { told(null); ask() } }
    }

    /** Quietly: new rides in Kav's ride history, and towns given before Kav's timetable could say them put right. */
    fun sync() = on(slow) {
        var waits = 0
        while (unsaid && slow != null && alive() && !stops.ready() && waits++ < 30) Thread.sleep(1_000)
        if (unsaid && stops.ready()) { unsaid = false; store.touch() }
        if (stops.early) { stops.early = false; store.setFlag("towns", "") }
        if (store.flag("towns") != "3" && stops.ready()) {
            store.correct { p -> if (p.code <= 0 && !p.located) p else stops.town(p.code, p.lat, p.lon).let { if (it > 0 && it != p.town) p.within(it) else p } }
            if (!stops.early) store.setFlag("towns", "3")
        }
        // Rides whose stops weren't found because Kav showed stops in another language than the tickets.
        if (store.useTickets && store.flag("again") != "3" && stops.ready()) {
            synchronized(store.ticketsLock) { store.setTickets(store.tickets().map { it.anew() }) }
            store.setFlag("again", "3")
        }
        old.syncTickets()
        ask()
    }

    /** The card on Kav's Home, only when the rider wants it. Kav has no way to take a card back: it's taken from its list. */
    private fun homeCard() {
        if (setting("home", false)) { kav.card("home") { c, _ -> Living(look(c)) { HomeCard(it, this) } }; carded = true }
        else if (carded) {
            carded = false
            try {
                val k = kav.kavClassLoader().loadClass("uk.noammm.kav.ext.Native")
                val mine = (k.getDeclaredField("loaded").apply { isAccessible = true }.get(k.getField("INSTANCE").get(null)) as Map<*, *>)[kav.id()]!!
                @Suppress("UNCHECKED_CAST") (mine.javaClass.getMethod("getCards").invoke(mine) as MutableMap<String, Any?>).remove("home")
            } catch (e: Throwable) { kav.log("The Home card goes when Kav opens again: ${e.javaClass.simpleName}"); kav.card("home") { _, _ -> null } }
        }
    }
    private var carded = false

    /** The recap that has its place at the very top for now: the year's around New Year, a month's around its end. */
    fun featured(): Period? = featured(today())

    fun start() {
        kav.onTrip { e ->
            val o = JSONObject(e)
            val now = nowS()
            io {
                store.setFlag("follows", "yes")
                recorder.event(o, now)
                where.follow(recorder.going())
            }
        }
        kav.screen("journeys") { c, _ -> Living(look(c)) { Overview(it, this) } }
        homeCard()
        kav.settingsScreen(settings)
        kav.onAlarm { if (it == Reminder.ALARM) io { reminder.check() } }
        kav.onSettings { homeCard(); io { reminder.plan() } }
        reminder.watch()
        io {
            recorder.sweep(nowS())
            where.follow(recorder.going())
            reminder.check()
            prepare(shown ?: Period.of(Period.Kind.MONTH, today()))
        }
        sync()
        kav.log("Started: ${store.trips().size} trips")
    }

    private val settings = Kav.Screen { c, _ -> Living(look(c)) { SettingsView(it, this) } }
    private val reminder by lazy { Reminder(app, this) }

    fun play(look: Look, p: Period) {
        io {
            val s = prepare(p).s
            if (s.empty) return@io
            // Its slides are worked out here, so the recap opens at once.
            val slides = Recap.slides(s, look.t, today(), safe = false)
            ui { Story(look, this, s, slides) }
        }
    }

    /**
     * My Journeys' own page in Settings › Extensions, where its switches are. Kav opens that page for its own links by
     * noting which extension's is wanted; when a later Kav does it another way, its list of extensions opens.
     */
    fun openExtensions(c: Context) {
        try {
            val k = kav.kavClassLoader().loadClass("uk.noammm.kav.ui.ExtUi")
            k.getMethod("setWanted", String::class.java).invoke(k.getField("INSTANCE").get(null), "e:" + kav.id())
        } catch (e: Throwable) { kav.log("Its own page can't be opened: ${e.javaClass.simpleName}") }
        try { kav.kavAction("settings.page.open", c.activity() ?: c, """{"page": "extensions"}""") } catch (e: Throwable) { kav.log("Extensions can't be opened: ${e.message}") }
    }

    /**
     * Whether "Follow your trips" is on. Kav's API has no way to ask, so this reads Kav's own record, and only reads it.
     * When a later Kav keeps it elsewhere: whether a trip was ever told; null, not known, before the first.
     */
    fun followOn(): Boolean? = try {
        val k = kav.kavClassLoader().loadClass("uk.noammm.kav.ext.TripAccess")
        k.getMethod("allows", String::class.java, String::class.java).invoke(k.getField("INSTANCE").get(null), kav.id(), "trips.follow") as Boolean
    } catch (e: Throwable) { if (store.flag("follows") == "yes") true else null }

    /**
     * Whether this is still the copy Kav runs. Switched off or updated, Kav stops calling it, but what it gave Android (its
     * watch for a tapped notification) stays, and has to know to stop.
     */
    fun alive(): Boolean = try {
        val k = kav.kavClassLoader().loadClass("uk.noammm.kav.ext.Native")
        k.getMethod("settingsScreen", String::class.java).invoke(k.getField("INSTANCE").get(null), kav.id()) === settings
    } catch (e: Throwable) { true }

    fun setting(key: String, or: Boolean) = runCatching { JSONObject(kav.settings()).optBoolean(key, or) }.getOrDefault(or)
}

/** Which recap has its place at the very top on a day, if any. */
internal fun featured(today: LocalDate): Period? {
    // The year's: from December 25 to the end of January 5.
    if (today.monthValue == 12 && today.dayOfMonth >= 25) return Period.of(Period.Kind.YEAR, today)
    if (today.monthValue == 1 && today.dayOfMonth <= 5) return Period.of(Period.Kind.YEAR, today.minusYears(1))
    // A month's: its last three days, and the 1st after it; when the 1st is Shabbat, Sunday too.
    val month = Period.of(Period.Kind.MONTH, today)
    if (today.dayOfMonth == 1 || today.dayOfMonth == 2 && today.dayOfWeek == java.time.DayOfWeek.SUNDAY) return month.before()
    return month.takeIf { today > it.end.minusDays(3) }
}

/**
 * "Your November is ready": one notification on the first of a month, at 10 in the morning, for the month that ended, or
 * on January 1 for the whole year. On a Saturday it waits for Sunday. Only with enough trips, only while the setting is
 * on, and never twice. It makes the usual sound once and goes with a tap or a swipe.
 */
internal class Reminder(private val app: Context, private val core: Core) {
    private val kav = core.kav

    /** The first morning after today's, and the period it's for. */
    private fun moment(first: LocalDate) = (if (first.dayOfWeek.value == 6) first.plusDays(1) else first).atTime(LocalTime.of(10, 0)).atZone(ISRAEL).toEpochSecond()
    private fun ended(first: LocalDate) = Period.of(if (first.monthValue == 1) Period.Kind.YEAR else Period.Kind.MONTH, first.minusDays(1))

    /** Sets Kav's alarm for the next one, or takes it out. A restart of the phone drops alarms, so each start of Kav sets it again. */
    fun plan() {
        if (!core.setting("ready", true)) { kav.alarm(ALARM, 0); return }
        val month = core.today().withDayOfMonth(1)
        val next = listOf(month, month.plusMonths(1)).map(::moment).first { it > nowS() }
        kav.alarm(ALARM, next * 1000)
    }

    /** One that is due and wasn't given yet, also when Kav was closed at the time: for up to a week. */
    fun check() {
        plan()
        val first = core.today().withDayOfMonth(1)
        val now = nowS()
        if (!core.setting("ready", true) || now < moment(first) || now > moment(first) + 7 * 86_400) return
        val p = ended(first)
        if (core.store.flag("told") == p.key) return
        val s = Stats(p, core.store.trips())
        core.store.setFlag("told", p.key)
        if (s.trips.size >= Recap.LEAST) post(p, s)
    }

    private fun post(p: Period, s: Stats) {
        if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val t = core.texts()
        val m = app.getSystemService(NotificationManager::class.java) ?: return
        m.createNotificationChannel(NotificationChannel(CHANNEL, t.t("My Journeys: recaps", "המסעות שלי: סיכומים"), NotificationManager.IMPORTANCE_DEFAULT))
        val open = app.packageManager.getLaunchIntentForPackage(app.packageName)?.putExtra(EXTRA, p.key)
            ?.let { PendingIntent.getActivity(app, 7301, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
        val px = (24 * app.resources.displayMetrics.density).toInt()
        val glyph = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { Icon.draw(Canvas(it), Icon.ROAD, 0f, 0f, px.toFloat(), -1) }
        val words = listOfNotNull(if (s.metres > 0) t.km(s.metres) else null, t.trips(s.trips.size), t.towns(s.towns.size)).joinToString(" · ")
        m.notify(NOTE, Notification.Builder(app, CHANNEL).setSmallIcon(Glyph.createWithBitmap(glyph)).setContentTitle(t.t("${Recap.title(t, p, core.today())} is ready", "${Recap.title(t, p, core.today())} מוכן"))
            .setContentText(words).setAutoCancel(true).apply { open?.let(::setContentIntent) }.build())
    }

    /** A tap on the notification opens Kav with the period on its intent; the recap opens once Kav's screen is there. */
    fun watch() {
        val a = app as? Application ?: return
        a.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(x: Activity) {
                if (!core.alive()) { a.unregisterActivityLifecycleCallbacks(this); return }
                core.front(true)
                take(x)
            }
            override fun onActivityCreated(x: Activity, b: Bundle?) {}
            override fun onActivityStarted(x: Activity) {}
            override fun onActivityPaused(x: Activity) { core.front(false) }
            override fun onActivityStopped(x: Activity) {}
            override fun onActivitySaveInstanceState(x: Activity, b: Bundle) {}
            override fun onActivityDestroyed(x: Activity) {}
        })
    }

    fun take(x: Activity) {
        val key = x.intent?.getStringExtra(EXTRA) ?: return
        x.intent.removeExtra(EXTRA)
        val kind = Period.Kind.entries.firstOrNull { it.name == key.substringBefore(':') } ?: return
        val day = runCatching { LocalDate.parse(key.substringAfter(':')) }.getOrNull() ?: return
        core.play(core.look(x), Period.of(kind, day))
    }

    companion object {
        const val ALARM = "ready"
        private const val CHANNEL = "ext.myjourneys.recaps"
        private const val NOTE = 47_730
        const val EXTRA = "yair.myjourneys.RECAP"
    }
}
