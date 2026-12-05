package il.yair.weather

import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import android.view.View
import il.yair.weather.IMS.Kind
import kav.kavapp.api.Kav
import kav.kavapp.api.KavExtension
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

/**
 * Weather: a line under each search result with the trip's main weather, a card on the trip's page with the
 * IMS forecast at each place the rider is outside (getting on, getting off, walking), weather icons on the trip's
 * map (the one on a trip's page and in navigation), and a weather row at the top of each stop's departures.
 *
 * Everything slow (the network, Kav's stop data) runs on this class's own threads; views are only touched on the
 * main thread.
 */
class WeatherExtension : KavExtension {

    lateinit var kav: Kav
    lateinit var bridge: KavBridge
    val main = Handler(Looper.getMainLooper())

    /**
     * Cards' work (one task per card), newest first: Kav makes a result's line again each time its live times change, so
     * the newest lines are the ones on screen, and a line already gone skips its work (ResultsLine). Fetches have their
     * own pool and never wait on each other, so the two pools can't deadlock.
     */
    val cardPool: ExecutorService = java.util.concurrent.ThreadPoolExecutor(3, 3, 0L, TimeUnit.MILLISECONDS,
        object : java.util.concurrent.LinkedBlockingDeque<Runnable>() {
            override fun offer(e: Runnable): Boolean = offerFirst(e)
        }) { r -> Thread(r, "Weather-card").apply { isDaemon = true } }
    private val fetchPool: ExecutorService = Executors.newFixedThreadPool(4) { r -> Thread(r, "Weather-fetch").apply { isDaemon = true } }
    private val saver: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "Weather-save").apply { isDaemon = true } }

    val hebrew: Boolean get() = kav.locale() == "he"
    fun t(en: String, he: String): String = if (hebrew) he else en

    companion object {
        private const val VERSION = "2.1.0"
        private const val FORECAST_URL = "https://ims.gov.il/en/full_forecast_data/%d"
        private const val WARNINGS_URL = "https://ims.gov.il/en/warnings"          // carries both languages
        private const val CODES_URL = "https://ims.gov.il/he/weather_codes"        // desc in Hebrew, desc_en in English
        const val FORECAST_TTL_MS = 30L * 60 * 1000           // a forecast is fresh for 30 minutes
        private const val STALE_MAX_MS = 12L * 60 * 60 * 1000   // offline, an older one is still shown up to 12 hours
        private const val RETRY_SHORT_MS = 2L * 60 * 1000       // after a failed fetch, wait this long before trying again
        private const val RETRY_LONG_MS = 10L * 60 * 1000
        private const val PLACES_TTL_MS = 24L * 60 * 60 * 1000  // IMS's place list is downloaded again once a day
        private const val WARNINGS_TTL_MS = 10L * 60 * 1000
        private const val TRIP_TTL_MS = 5L * 60 * 1000           // a trip's forecasts are kept this long (results scroll)
        private const val HOUR_WINDOW_SEC = 2L * 60 * 60         // the nearest hourly block must be within 2 h
        private const val SAME_PLACE_SEC = 45L * 60              // the same IMS place again within 45 min is one tile
        private const val MAX_STATION_KM = 30.0
        private const val MAX_POINTS = 20
        private const val CACHE_MAX = 40
    }

    // ---------------- Settings ----------------

    /**
     * The rider's declared settings: units, the rain threshold, the map icons switch and the temperatures in search
     * results. Replaced wholesale.
     */
    class Units(val celsius: Boolean, val kmh: Boolean, val rainMin: Int, val mapIcons: Boolean, val resultTemps: Boolean)

    @Volatile var units = Units(true, true, 20, true, true)

    /** The kinds' order and on/off set, replaced wholesale, never edited in place. */
    class KindConfig(val order: List<String>, val enabled: Set<String>) {
        fun isEnabled(id: String): Boolean = id in enabled
        fun rank(id: String): Int = order.indexOf(id).let { if (it < 0) Int.MAX_VALUE else it }

        companion object {
            fun default() = KindConfig(IMS.DEFAULT_ORDER, IMS.DEFAULT_ORDER.filter { it !in IMS.DEFAULT_OFF }.toSet())

            /**
             * Cleans a stored order: old ids renamed, unknown dropped, and a kind the rider has never seen (Muggy and
             * Cold, new in 2.0) put right after its default neighbour, switched on. Everything the rider set stays.
             */
            fun from(order: List<String>, off: Set<String>): KindConfig {
                fun rename(id: String) = if (id == "sunny") "clear" else id
                val o = ArrayList<String>()
                for (raw in order) { val id = rename(raw); if (Kind.of(id) != null && id !in o) o.add(id) }
                for ((i, id) in IMS.DEFAULT_ORDER.withIndex()) {
                    if (id in o) continue
                    val before = IMS.DEFAULT_ORDER.subList(0, i).lastOrNull { it in o }
                    o.add(if (before == null) 0 else o.indexOf(before) + 1, id)
                }
                val offIds = off.map { rename(it) }.toSet()
                return KindConfig(o, o.filter { it !in offIds }.toSet())
            }
        }
    }

    @Volatile var kinds: KindConfig = KindConfig.default()

    private fun readUnits(json: String?): Units = try {
        val o = JSONObject(json ?: "{}")
        Units(o.optString("temp", "c") != "f", o.optString("wind", "kmh") != "mph",
            o.optInt("rain", 20).coerceIn(0, 100), o.optBoolean("map", true), o.optBoolean("temps", true))
    } catch (e: Exception) {
        Units(true, true, 20, true, true)
    }

    private fun settingsChanged(all: String?) {
        val was = units.mapIcons
        units = readUnits(all)
        lineMemory.clear()
        if (was && !units.mapIcons) clearMap()
    }

    /** This extension's own file, named by its id so it never meets Kav's files or another extension's. */
    private fun kindsFile(): AtomicFile {
        val safe = kav.id().replace(Regex("[^A-Za-z0-9._-]"), "_")
        return AtomicFile(File(kav.context().filesDir, "ext-$safe-kinds.json"))
    }

    private fun loadKinds() {
        try {
            val f = kindsFile()
            if (!f.baseFile.exists()) { kinds = KindConfig.default(); return }
            val o = JSONObject(String(f.readFully(), Charsets.UTF_8))
            val orderArr = o.optJSONArray("order") ?: JSONArray()
            val offArr = o.optJSONArray("off") ?: JSONArray()
            kinds = KindConfig.from(
                (0 until orderArr.length()).map { orderArr.getString(it) },
                (0 until offArr.length()).map { offArr.getString(it) }.toSet())
        } catch (e: Exception) {
            kav.log("could not read the condition order, using the default: $e")
            kinds = KindConfig.default()
        }
    }

    /** Takes the new order at once and writes it on a thread of its own: the settings screen never waits for the disk. */
    fun saveKinds(cfg: KindConfig) {
        kinds = cfg
        lineMemory.clear()
        saver.execute { writeKinds(cfg) }
    }

    private fun writeKinds(cfg: KindConfig) {
        val f = kindsFile()
        val out = try { f.startWrite() } catch (e: Exception) { kav.log("could not save the condition order: $e"); return }
        try {
            val o = JSONObject()
            o.put("order", JSONArray(cfg.order))
            o.put("off", JSONArray(cfg.order.filter { !cfg.isEnabled(it) }))
            out.write(o.toString().toByteArray(Charsets.UTF_8))
            f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
            kav.log("could not save the condition order: $e")
        }
    }

    // ---------------- Start ----------------

    override fun start(kav: Kav) {
        this.kav = kav
        bridge = KavBridge(kav)
        units = readUnits(kav.settings())
        kav.onSettings { all -> settingsChanged(all) }
        loadKinds()

        kav.card("results") { c, about -> ResultsLine(this, c, JSONObject(about).getJSONObject("trip")).view() }
        kav.card("trip") { c, about -> TripCard(this, c, JSONObject(about).getJSONObject("trip")).view() }
        kav.part("stop.board", "before") { c, about -> StopRow(this, c, JSONObject(about)).view() }
        kav.settingsScreen { c, _ -> SettingsScreen(this, c).view() }
        kav.map().onTap { id, c -> mapItems[id]?.let { Detail(this).show(it, c) } }
        kav.onTrip { event -> tripEvent(event) }
        watchConnection()

        // Load the IMS place list and warnings now, so the first search's lines don't all race to fetch them.
        fetchPool.execute { ensureCities(); currentWarnings() }
        kav.log("Weather $VERSION started, API ${kav.apiVersion()}, language ${kav.locale()}")
    }

    // ---------------- Networking ----------------

    private val loggedFailures = HashSet<String>()
    @Volatile private var connectionChecked = false

    /** When IMS last couldn't be reached (0: it can). For 2 minutes after that, requests don't even try. */
    @Volatile private var imsDownAt = 0L

    private fun imsDown(): Boolean = imsDownAt != 0L && System.currentTimeMillis() - imsDownAt < RETRY_SHORT_MS

    /**
     * A GET to IMS: the body of a 200 answer, or null. A failed request is tried once more at once (IMS sometimes drops
     * a connection that works the next time). When that fails too, IMS counts as unreachable: the other requests skip
     * it for 2 minutes, or until the connection changes or a request gets through. Why it failed goes to the log, once
     * per reason, so a rider's log says what blocks IMS on their phone.
     */
    private fun httpGet(url: String): String? {
        if (imsDown()) return null
        var why = ""
        for (attempt in 1..2) {
            var conn: HttpURLConnection? = null
            try {
                conn = URL(url).openConnection() as HttpURLConnection
                (conn as? HttpsURLConnection)?.let { c -> Trust.factory(kav)?.let { c.sslSocketFactory = it } }
                conn.connectTimeout = 8000
                conn.readTimeout = 15000
                conn.setRequestProperty("Accept", "application/json")
                conn.setRequestProperty("User-Agent", "WeatherKavExt/$VERSION (Kav extension)")
                val code = conn.responseCode
                if (code == 200) {
                    val body = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
                    reached()
                    return body
                }
                // IMS answered, so it's reachable: this is about the one request, not the connection.
                reached()
                why = "HTTP $code"
                break
            } catch (e: Exception) {
                why = describe(e)
                if (attempt == 2) unreachable()
            } finally {
                try { conn?.disconnect() } catch (e: Exception) { }
            }
        }
        val reason = why.substringBefore(':')
        val first = synchronized(loggedFailures) { loggedFailures.add(reason) }
        if (first) kav.log("IMS request failed (${URL(url).path}): $why")
        if (why.startsWith("HTTP")) return null
        if (!connectionChecked) {
            connectionChecked = true
            kav.log("IMS connection check: ${connectionCheck()}")
        }
        return null
    }

    // ---------------- Results lines kept in memory ----------------

    /** What a results line said, and for which departure (seconds). */
    class LineMemory(val dep: Long, val verdict: String, val warning: Pair<String, IMS.Warning>?)

    /**
     * The last thing each route's results line said, so a line Kav makes again (its live times changed) shows it at once
     * and then refreshes. Keyed by the route's legs and places without their times; a departure within 15 minutes counts
     * as the same trip (the forecasts are hourly). Cleared when the rider changes a setting. Any thread.
     */
    val lineMemory = LineMemories()

    inner class LineMemories {
        private val map = object : LinkedHashMap<String, MutableList<LineMemory>>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MutableList<LineMemory>>?): Boolean = size > 150
        }

        private fun key(trip: JSONObject): Pair<String, Long>? {
            val legs = trip.optJSONArray("legs") ?: return null
            val sb = StringBuilder(if (hebrew) "he|" else "en|")
            var dep = 0L
            for (i in 0 until legs.length()) {
                val l = legs.optJSONObject(i) ?: continue
                if (dep == 0L) dep = l.optLong("dep")
                sb.append(l.optString("kind"))
                for (end in listOf("from", "to")) l.optJSONObject(end)?.let {
                    sb.append(String.format(Locale.US, "@%.4f,%.4f", it.optDouble("lat"), it.optDouble("lon")))
                }
                sb.append(';')
            }
            return if (dep > 0) Pair(sb.toString(), dep) else null
        }

        fun get(trip: JSONObject): LineMemory? {
            val (k, dep) = key(trip) ?: return null
            return synchronized(map) { map[k]?.minByOrNull { Math.abs(it.dep - dep) }?.takeIf { Math.abs(it.dep - dep) <= 15 * 60 } }
        }

        fun put(trip: JSONObject, verdict: String, warning: Pair<String, IMS.Warning>?) {
            val (k, dep) = key(trip) ?: return
            synchronized(map) {
                val list = map.getOrPut(k) { ArrayList() }
                list.removeAll { Math.abs(it.dep - dep) <= 15 * 60 }
                list.add(LineMemory(dep, verdict, warning))
                if (list.size > 12) list.removeAt(0)
            }
        }

        fun clear() = synchronized(map) { map.clear() }
    }

    // ---------------- The log ----------------

    private val loggedEmpty = HashSet<String>()

    /** Why a results line has no weather, said once per reason until the connection changes, not once per line. */
    fun logEmptyLine(why: String) {
        if (synchronized(loggedEmpty) { loggedEmpty.add(why) }) kav.log("results line empty: $why")
    }

    // ---------------- Coming back when the connection does ----------------

    /**
     * Lines, cards and rows on screen that are missing weather because IMS couldn't be reached, each with how to load it
     * again. Held weakly by their views, so a closed screen's views just go; the reload never holds its view (it's
     * given it), so it can't keep a screen alive. Main thread only.
     */
    private val waiting = java.util.WeakHashMap<View, (View) -> Unit>()
    private var probing = false

    /** This view needs IMS: load it again once IMS can be reached. Any thread. */
    fun retryWhenBack(v: View, reload: (View) -> Unit) = main.post { waiting[v] = reload; probeLater() }

    /** This view has what it needs. Any thread. */
    fun doneWaiting(v: View) = main.post { waiting.remove(v) }

    /** A request got through: if IMS had been unreachable, everything waiting tries again now. Any thread. */
    private fun reached() {
        if (imsDownAt == 0L && !hadFailure) return
        imsDownAt = 0L
        hadFailure = false
        kav.log("IMS can be reached again: reloading")
        retryNow()
    }

    @Volatile private var hadFailure = false

    private fun unreachable() {
        hadFailure = true
        imsDownAt = System.currentTimeMillis()
        main.post { probeLater() }
    }

    /** What failed is tried again now: the place list, forecasts, warnings, codes, and every view waiting for them. */
    private fun retryNow() {
        citiesTriedAt = 0L
        forecastFailedAt.clear()
        warningsTriedAt = 0L
        codesTriedAt = 0L
        synchronized(loggedEmpty) { loggedEmpty.clear() }
        main.post {
            val all = waiting.entries.map { it.key to it.value }
            waiting.clear()
            for ((v, reload) in all) try { reload(v) } catch (e: Exception) { kav.log("reload: $e") }
        }
    }

    /**
     * While something on screen waits for IMS, tries IMS again every 2 minutes (a VPN changing servers doesn't always
     * change the phone's network, so there may be no other sign the connection is back). Nothing waiting on screen:
     * no tries. Main thread.
     */
    private fun probeLater() {
        if (probing) return
        probing = true
        main.postDelayed({
            probing = false
            if (waiting.keys.none { it.isAttachedToWindow }) return@postDelayed
            fetchPool.execute {
                // Any answer will do: one that gets through reloads everything waiting (reached()).
                imsDownAt = 0L
                httpGet(WARNINGS_URL)
                if (hadFailure) main.post { probeLater() }
            }
        }, RETRY_SHORT_MS + 1000)
    }

    /**
     * The phone's connection changed (a VPN turned on or off, another network): if IMS had been unreachable, it's
     * tried again at once, with the phone's certificates read afresh.
     */
    private fun watchConnection() {
        try {
            val cm = kav.context().getSystemService(android.net.ConnectivityManager::class.java)
            cm.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    if (!hadFailure) return
                    Trust.reset()
                    imsDownAt = 0L
                    kav.log("the phone's connection changed: trying IMS again")
                    retryNow()
                }
            })
        } catch (e: Exception) {
            kav.log("can't follow the phone's connection: $e")
        }
    }

    /** An error and what caused it, down to the root ("SSLHandshakeException: … ← CertPathValidatorException: …"). */
    private fun describe(e: Throwable): String {
        val chain = generateSequence(e) { it.cause?.takeIf { c -> c !== it } }.take(4)
        return chain.joinToString(" ← ") { it.javaClass.simpleName + (it.message?.let { m -> ": " + m.take(120) } ?: "") }
    }

    /**
     * What the phone's connection looks like, said once per Kav start, the first time IMS can't be reached: the Android version,
     * the network in use (Wi-Fi, mobile data, a VPN such as an ad blocker's), whether Android's Private DNS is on, and
     * what the name ims.gov.il resolves to on this phone. Nothing about the rider: no addresses of theirs, no places.
     */
    private fun connectionCheck(): String {
        val parts = ArrayList<String>()
        parts.add("Android ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT})")
        try {
            val cm = kav.context().getSystemService(android.net.ConnectivityManager::class.java)
            val net = cm.activeNetwork
            val caps = cm.getNetworkCapabilities(net)
            if (caps == null) parts.add("no active network")
            else {
                val via = listOfNotNull(
                    "Wi-Fi".takeIf { caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) },
                    "mobile data".takeIf { caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) },
                    "VPN".takeIf { caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) })
                parts.add("network: " + via.ifEmpty { listOf("other") }.joinToString(" + ") +
                    if (caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)) "" else " (not validated)")
            }
            // Private DNS is Android 9 and up; asking an older one would throw an Error, not an Exception.
            if (android.os.Build.VERSION.SDK_INT >= 28) cm.getLinkProperties(net)?.let { lp ->
                parts.add(if (lp.isPrivateDnsActive) "Private DNS on" + (lp.privateDnsServerName?.let { " ($it)" } ?: "") else "Private DNS off")
            }
        } catch (e: Exception) {
            parts.add("network unknown (${e.javaClass.simpleName})")
        }
        parts.add(try {
            "ims.gov.il is " + java.net.InetAddress.getAllByName("ims.gov.il").joinToString(", ") { it.hostAddress ?: "?" }
        } catch (e: Exception) {
            "ims.gov.il doesn't resolve (${e.javaClass.simpleName})"
        })
        return parts.joinToString(" · ")
    }

    // ---------------- IMS places ----------------

    private val cityLock = Any()
    @Volatile private var cities: Map<Int, IMS.City> = emptyMap()
    @Volatile private var citiesAt = 0L          // when the list in use was downloaded
    @Volatile private var citiesTriedAt = 0L
    private var citiesRead = false               // the saved list has been read (under cityLock)
    @Volatile private var citiesRefreshing = false
    private var citiesFailLogged = false

    /** Whether IMS's place list is here; without it, no place has a forecast, as when IMS can't be reached. */
    val placesKnown: Boolean get() = cities.isNotEmpty()

    /**
     * IMS's place list, in both languages. It's kept on the phone, so the first search after Kav opens doesn't wait for
     * it, and downloaded again once a day (in the background, while the saved one is used). With no list at all, it's
     * downloaded now, by one thread while the others wait for it, so nobody reads a half-filled list; when that fails
     * it's tried again after 2 minutes at the soonest, or as soon as IMS can be reached.
     */
    fun ensureCities(): Map<Int, IMS.City> {
        val now = System.currentTimeMillis()
        if (cities.isNotEmpty() && now - citiesAt < PLACES_TTL_MS) return cities
        synchronized(cityLock) {
            if (!citiesRead) { citiesRead = true; readPlaces() }
            if (cities.isNotEmpty()) {
                if (now - citiesAt >= PLACES_TTL_MS && !citiesRefreshing && now - citiesTriedAt >= RETRY_SHORT_MS) {
                    citiesRefreshing = true
                    citiesTriedAt = now
                    fetchPool.execute { try { downloadPlaces() } finally { citiesRefreshing = false } }
                }
                return cities
            }
            if (now - citiesTriedAt < RETRY_SHORT_MS) return cities
            citiesTriedAt = now
            downloadPlaces()
            return cities
        }
    }

    /** Downloads the list in both languages; a whole one replaces the list in use and is saved. */
    private fun downloadPlaces() {
        val enBody = httpGet("https://ims.gov.il/en/locations_info")
        val heBody = httpGet("https://ims.gov.il/he/locations_info")
        val m = IMS.cities(enBody, heBody)
        if (m == null) {
            if (cities.isEmpty() && !citiesFailLogged) {
                citiesFailLogged = true
                kav.log("IMS place list unreachable: no forecasts until IMS can be reached")
            }
            return
        }
        if (enBody != null && heBody != null) {
            cities = m
            citiesAt = System.currentTimeMillis()
            citiesFailLogged = false
            saver.execute { writePlaces(enBody, heBody, citiesAt) }
        } else if (cities.isEmpty()) {
            cities = m   // one language is better than none; the whole list is tried again in 2 minutes
        }
    }

    private fun placesFile(): AtomicFile {
        val safe = kav.id().replace(Regex("[^A-Za-z0-9._-]"), "_")
        return AtomicFile(File(kav.context().filesDir, "ext-$safe-places.json"))
    }

    /** The list saved last time, as IMS sent it, with when it was downloaded. Under cityLock. */
    private fun readPlaces() {
        try {
            val f = placesFile()
            if (!f.baseFile.exists()) return
            val o = JSONObject(String(f.readFully(), Charsets.UTF_8))
            val m = IMS.cities(o.optString("en").ifEmpty { null }, o.optString("he").ifEmpty { null }) ?: return
            cities = m
            citiesAt = o.optLong("at", 0L).takeIf { it <= System.currentTimeMillis() } ?: 0L
        } catch (e: Exception) {
            kav.log("could not read the saved IMS place list: $e")
        }
    }

    private fun writePlaces(en: String, he: String, at: Long) {
        val f = try { placesFile() } catch (e: Exception) { kav.log("could not save the IMS place list: $e"); return }
        val out = try { f.startWrite() } catch (e: Exception) { kav.log("could not save the IMS place list: $e"); return }
        try {
            val o = JSONObject()
            o.put("at", at)
            o.put("en", en)
            o.put("he", he)
            out.write(o.toString().toByteArray(Charsets.UTF_8))
            f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
            kav.log("could not save the IMS place list: $e")
        }
    }

    /** The nearest IMS place by great-circle distance, or null when every place is further than MAX_STATION_KM. */
    fun nearestCity(lat: Double, lon: Double): IMS.City? {
        var best: IMS.City? = null
        var bestKm = Double.MAX_VALUE
        val la = Math.toRadians(lat)
        for ((_, c) in ensureCities()) {
            val ca = Math.toRadians(c.lat)
            val dLa = ca - la
            val dLo = Math.toRadians(c.lon - lon)
            val h = Math.sin(dLa / 2) * Math.sin(dLa / 2) + Math.cos(la) * Math.cos(ca) * Math.sin(dLo / 2) * Math.sin(dLo / 2)
            val km = 2 * 6371.0 * Math.asin(Math.sqrt(h))
            if (km < bestKm) { bestKm = km; best = c }
        }
        return if (bestKm <= MAX_STATION_KM) best else null
    }

    // ---------------- Forecasts ----------------

    private val forecasts = object : LinkedHashMap<Int, IMS.Forecast>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, IMS.Forecast>?): Boolean = size > CACHE_MAX
    }
    private val lidLocks = ConcurrentHashMap<Int, Any>()
    private val forecastFailedAt = ConcurrentHashMap<Int, Long>()

    /**
     * A place's forecast: fresh (30 min), else fetched; when IMS can't be reached, the last one up to 12 hours old.
     * One fetch per place at a time: a second card asking for the same place waits for the first and gets its answer.
     */
    fun forecast(lid: Int): IMS.Forecast? {
        synchronized(lidLocks.getOrPut(lid) { Any() }) {
            val now = System.currentTimeMillis()
            val cached = synchronized(forecasts) { forecasts[lid] }
            if (cached != null && now - cached.fetchedAt < FORECAST_TTL_MS) return cached
            val failed = forecastFailedAt[lid]
            if (failed == null || now - failed > RETRY_SHORT_MS) {
                val body = httpGet(String.format(Locale.US, FORECAST_URL, lid))
                val f = body?.let { IMS.parseForecast(it, lid) }
                if (body != null && f == null) kav.log("IMS forecast for place $lid not readable: ${body.take(150)}")
                if (f != null) {
                    synchronized(forecasts) { forecasts[lid] = f }
                    forecastFailedAt.remove(lid)
                    return f
                }
                forecastFailedAt[lid] = now
            }
            return cached?.takeIf { now - it.fetchedAt < STALE_MAX_MS }
        }
    }

    // ---------------- Weather codes ----------------

    private val codesLock = Any()
    @Volatile private var codes: Map<Int, Pair<String, String>> = IMS.BUILTIN_CODES   // code -> (Hebrew, English)
    @Volatile private var codesFetched = false
    private var codesTriedAt = 0L

    /**
     * A weather code's description in IMS's own words, (Hebrew, English). IMS's list is built in; a code that isn't on
     * it fetches the list again (once, then after 10 minutes at the soonest).
     */
    fun codeDesc(code: Int): Pair<String, String> {
        if (code == 0) return Pair("", "")
        codes[code]?.let { return it }
        synchronized(codesLock) {
            codes[code]?.let { return it }
            val now = System.currentTimeMillis()
            if (!codesFetched && now - codesTriedAt > RETRY_LONG_MS) {
                codesTriedAt = now
                try {
                    val data = JSONObject(httpGet(CODES_URL) ?: "").getJSONObject("data")
                    val m = HashMap(IMS.BUILTIN_CODES)
                    val it = data.keys()
                    while (it.hasNext()) {
                        val o = data.optJSONObject(it.next()) ?: continue
                        val id = o.optString("weather_code").toIntOrNull() ?: continue
                        m[id] = Pair(o.optString("desc").trim(), o.optString("desc_en").trim())
                    }
                    codes = m
                    codesFetched = true
                    if (code !in m) kav.log("IMS weather code $code isn't on IMS's list")
                } catch (e: Exception) { }
            }
        }
        return codes[code] ?: Pair("", "")
    }

    // ---------------- IMS warnings ----------------

    private val warnLock = Any()
    @Volatile private var warnings: List<IMS.Warning> = emptyList()   // the ones riders may see: no hidden types
    @Volatile private var warningsAt = 0L
    private var warningsTriedAt = 0L
    private val loggedWarnings = HashSet<String>()
    private val loggedTypes = HashSet<Int>()
    private val loggedHidden = HashSet<Int>()

    /**
     * IMS's warnings, refreshed every 10 minutes; a failed fetch waits 2 minutes, instead of being retried on every stop.
     * Asked fresh by every line, tile and row as it's shown: they're never kept with a trip's forecasts.
     */
    private fun currentWarnings(): List<IMS.Warning> {
        val now = System.currentTimeMillis()
        if (now - warningsAt < WARNINGS_TTL_MS) return warnings
        synchronized(warnLock) {
            if (now - warningsAt < WARNINGS_TTL_MS) return warnings
            if (now - warningsTriedAt < RETRY_SHORT_MS) return warnings
            warningsTriedAt = now
            val body = httpGet(WARNINGS_URL) ?: return warnings
            val parsed = IMS.parseWarnings(body)
            if (parsed == null) {
                kav.log("IMS warnings feed not readable: ${body.take(300)}")
                return warnings
            }
            for (w in parsed) logOnce(w)
            warnings = parsed.filter { !IMS.hidden(it) && it.regions.isNotEmpty() }
            warningsAt = now
            return warnings
        }
    }

    /**
     * Log lines about warnings, each said once per Kav start: a hidden type (once per type, as IMS reissues the same
     * warning under new numbers), a type not seen before (with its groups and its words in both languages, to learn
     * IMS's wording from), and a color word that disagrees with IMS's number. Under warnLock.
     */
    private fun logOnce(w: IMS.Warning) {
        if (loggedWarnings.size > 500) loggedWarnings.clear()
        if (!loggedWarnings.add(w.key)) return
        val first = w.textEn.substringBefore(". ").take(100)
        if (IMS.hidden(w)) {
            if (loggedHidden.add(w.type)) kav.log("IMS warning type ${w.type} hidden (groups ${w.groups.sorted().joinToString(",")}): $first")
            return
        }
        if (w.regions.isEmpty()) kav.log("IMS warning with no region, not shown: $first")
        if (loggedTypes.add(w.type)) {
            kav.log("IMS warning type ${w.type}, severity ${w.severityId}, groups ${w.groups.sorted().joinToString(",")}, " +
                "regions ${w.regions.sorted().joinToString(",")}: " +
                "$first | ${w.textHe.substringBefore(". ").take(100)}")
        }
        val byText = w.levelFromText
        val byId = w.levelFromId
        if (byText == null) kav.log("IMS warning ${w.key} has no color word, so its color is from severity ${w.severityId}")
        else if (byId != null && byId != byText)
            kav.log("IMS warning ${w.key}: its text says ${byText.name.lowercase(Locale.US)}, severity ${w.severityId} says ${byId.name.lowercase(Locale.US)}")
    }

    /** The most severe IMS warning for a place's land region that holds at that time. Sea regions are never used. */
    fun warningFor(city: IMS.City, atSec: Long): IMS.Warning? {
        val rid = city.rid ?: return null
        return currentWarnings().filter { rid in it.regions && it.holdsAt(atSec) }.minByOrNull { it.level.ordinal }
    }

    /** A place's weather with the IMS warning that holds there and then, looked up now. */
    fun withWarning(w: Weather): Weather = w.city?.let { w.copy(warning = warningFor(it, w.point.time)) } ?: w

    // ---------------- The places on a trip ----------------

    /**
     * One place the rider is outside at: the nearest IMS place (null: none nearby), the stop's name, when (seconds), its
     * town from Kav's timetable ("" when unknown), and whether it's a stop (not the rider's location or a saved place,
     * whose name is borrowed from the nearest stop on the trip).
     */
    class RoutePoint(val city: IMS.City?, val stopName: String, val time: Long, val lat: Double, val lon: Double,
                     val town: String = "", val isStop: Boolean = true)

    /** A JSON field as text, with JSON null, "null" and "" all meaning none (optString turns null into "null"). */
    private fun str(o: JSONObject, key: String): String? =
        if (o.isNull(key)) null else o.optString(key).trim().takeIf { it.isNotEmpty() && it != "null" }

    /**
     * The places the rider is outside: where each walk starts and ends, each stop they wait at (from when they get
     * there), and each stop they get off at. Never the middle of a ride. A start or end with no name (a saved place,
     * the rider's location) takes the name of the nearest named stop on the trip. The same IMS place again within
     * 45 minutes is one tile. A long trip keeps its first and last places and an even spread of the rest, 20 at most.
     */
    fun routePoints(trip: JSONObject): List<RoutePoint> {
        val legs = trip.optJSONArray("legs") ?: return emptyList()
        class Raw(val lat: Double, val lon: Double, var name: String?, val t: Long, val code: Int) { val own = name != null }
        val raw = ArrayList<Raw>()
        fun add(p: JSONObject?, t: Long) {
            if (p == null || t <= 0) return
            val lat = p.optDouble("lat", 0.0)
            val lon = p.optDouble("lon", 0.0)
            if (lat == 0.0 && lon == 0.0) return
            val code = str(p, "stop")?.takeIf { it.startsWith("il.mot/gtfs/stop/") }?.substringAfterLast('/')?.toIntOrNull() ?: 0
            raw.add(Raw(lat, lon, str(p, "name"), t, code))
        }
        for (i in 0 until legs.length()) {
            val leg = legs.optJSONObject(i) ?: continue
            val dep = leg.optLong("dep", 0)
            val arr = leg.optLong("arr", 0)
            when (leg.optString("kind")) {
                "walk", "bike" -> { add(leg.optJSONObject("from"), dep); add(leg.optJSONObject("to"), arr) }
                "wait" -> add(leg.optJSONObject("from"), dep)
                "ride" -> {
                    val waited = i > 0 && legs.optJSONObject(i - 1)?.optString("kind") == "wait"
                    if (!waited) add(leg.optJSONObject("from"), dep)
                    add(leg.optJSONObject("to"), arr)
                }
            }
        }
        val sorted = raw.sortedBy { it.t }
        for ((i, r) in sorted.withIndex()) {
            if (r.name != null) continue
            r.name = sorted.drop(i + 1).firstOrNull { it.name != null }?.name ?: sorted.take(i).lastOrNull { it.name != null }?.name
        }
        val out = ArrayList<RoutePoint>()
        for (r in sorted) {
            val city = nearestCity(r.lat, r.lon)
            val kavTown = (if (r.code > 0) bridge.stop(r.code)?.town else null) ?: bridge.townNear(r.lat, r.lon)
            val town = bridge.town(kavTown, r.lat, r.lon)
            val last = out.lastOrNull()
            // One tile per town (else per IMS place) within 45 minutes: two stops in Bet Shean are one, Bet Shean and
            // Tirat Zvi are two even though both are forecast from Bet Shean.
            val samePlace = last != null && when {
                town.isNotEmpty() || last.town.isNotEmpty() -> last.town == town
                city != null -> last.city?.lid == city.lid
                else -> last.city == null && last.stopName == (r.name ?: "")
            }
            if (samePlace && r.t - last!!.time < SAME_PLACE_SEC) continue
            out.add(RoutePoint(city, r.name ?: "", r.t, r.lat, r.lon, town, r.own))
        }
        if (out.size <= MAX_POINTS) return out
        return (0 until MAX_POINTS).map { out[Math.round(it * (out.size - 1).toDouble() / (MAX_POINTS - 1)).toInt()] }
    }

    // ---------------- Weather at a place ----------------

    data class Weather(
        val point: RoutePoint,
        val status: Status,
        val city: IMS.City?,
        val code: Int = 0,
        val descHe: String = "",
        val descEn: String = "",
        val tempC: Double? = null,
        val minC: Double? = null,
        val maxC: Double? = null,
        val rainChance: Int? = null,
        val feelsC: Double? = null,
        val humidity: Int? = null,
        val windKmh: Double? = null,
        val windDir: Int = -1,
        val gustKmh: Double? = null,
        val uv: String = "",
        val uvMax: String = "",
        val forecastAt: Long? = null,   // the hourly block's time (seconds); null for a day forecast
        val night: Boolean = false,
        val fetchedAt: Long = 0,
        val warning: IMS.Warning? = null
    ) {
        enum class Status { OK, NETWORK, TOO_FAR, NO_STATION }
        val daily: Boolean get() = status == Status.OK && forecastAt == null
    }

    private fun num(o: JSONObject, key: String): Double? =
        if (o.isNull(key)) null else o.optString(key).trim().toDoubleOrNull()

    /** The weather at a place and time, without a warning: the nearest hourly block within 2 hours, else that day's. */
    fun weatherFor(p: RoutePoint): Weather {
        // No place for it: none near, or (with no place list yet) IMS couldn't be reached to say.
        val city = p.city ?: return Weather(p, if (placesKnown) Weather.Status.NO_STATION else Weather.Status.NETWORK, null)
        val f = forecast(city.lid) ?: return Weather(p, Weather.Status.NETWORK, city)
        val night = IMS.isNight(city.lat, city.lon, p.time)
        f.nearestHour(p.time, HOUR_WINDOW_SEC)?.let { (at, h) -> return fromHour(p, city, at, h, night, f.fetchedAt) }
        val day = f.days[IMS.dayKey(p.time * 1000)]?.optJSONObject("daily")
            ?: return Weather(p, Weather.Status.TOO_FAR, city, fetchedAt = f.fetchedAt)
        val code = day.optString("weather_code").toIntOrNull() ?: 0
        val d = codeDesc(code)
        return Weather(p, Weather.Status.OK, city, code = code, descHe = d.first, descEn = d.second,
            minC = num(day, "minimum_temperature"), maxC = num(day, "maximum_temperature"),
            uvMax = str(day, "maximum_uvi") ?: "", night = night, fetchedAt = f.fetchedAt)
    }

    fun fromHour(p: RoutePoint, city: IMS.City, at: Long, h: JSONObject, night: Boolean, fetchedAt: Long): Weather {
        val code = h.optString("weather_code").toIntOrNull() ?: 0
        val d = codeDesc(code)
        // "Feels like" from heat_stress or wind_chill, only when it reads as a temperature.
        val feels = (num(h, "heat_stress") ?: num(h, "wind_chill"))?.takeIf { it in -30.0..60.0 }
        return Weather(p, Weather.Status.OK, city, code = code, descHe = d.first, descEn = d.second,
            tempC = num(h, "temperature"),
            rainChance = num(h, "rain_chance")?.toInt()?.takeIf { it >= 0 },
            feelsC = feels,
            humidity = num(h, "relative_humidity")?.toInt(),
            windKmh = num(h, "wind_speed"), windDir = h.optString("wind_direction_id").toIntOrNull() ?: -1,
            gustKmh = num(h, "gust_speed"), uv = str(h, "u_v_index") ?: "",
            forecastAt = at, night = night, fetchedAt = fetchedAt)
    }

    // ---------------- A trip's weather ----------------

    private val tripCache = object : LinkedHashMap<String, Pair<Long, List<Weather>>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, List<Weather>>>?): Boolean = size > 60
    }

    private fun tripKey(trip: JSONObject): String {
        val legs = trip.optJSONArray("legs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until legs.length()) {
            val l = legs.optJSONObject(i) ?: continue
            sb.append(l.optString("kind")).append(l.optLong("dep")).append('-').append(l.optLong("arr"))
            l.optJSONObject("to")?.let { sb.append('@').append(it.optDouble("lat")).append(',').append(it.optDouble("lon")) }
            sb.append(';')
        }
        return sb.toString()
    }

    /**
     * Every place's weather for a trip, with the warnings that hold there now. The places' forecasts are fetched side
     * by side and kept for 5 minutes, so scrolling the results doesn't fetch again; the warnings are looked up fresh
     * each time, so a line never misses a warning that came in after its forecast. Runs on a card thread.
     */
    fun tripWeather(trip: JSONObject): List<Weather> {
        val key = tripKey(trip)
        val now = System.currentTimeMillis()
        val cached = synchronized(tripCache) { tripCache[key]?.takeIf { now - it.first < TRIP_TTL_MS }?.second }
        val items = cached ?: run {
            val points = routePoints(trip)
            val lids = points.mapNotNull { it.city?.lid }.distinct()
            if (lids.size > 1) {
                val jobs = lids.map { lid -> fetchPool.submit<IMS.Forecast?> { forecast(lid) } }
                for (j in jobs) try { j.get(40, TimeUnit.SECONDS) } catch (e: Exception) { }
            }
            val fresh = points.map { weatherFor(it) }
            if (fresh.none { it.status == Weather.Status.NETWORK }) synchronized(tripCache) { tripCache[key] = Pair(now, fresh) }
            fresh
        }
        return items.map { withWarning(it) }
    }

    // ---------------- Kinds and wording ----------------

    /**
     * A place's kind. Rain with a rain chance under the rider's threshold isn't rain: it's partly cloudy for IMS's
     * "Partly cloudy, possible rain" and cloudy for the other rain codes. Rain with no chance from IMS stays rain.
     */
    fun kindOf(w: Weather): Kind {
        val k = IMS.kindOf(w.code, w.descEn)
        return if (k == Kind.RAIN && underThreshold(w)) (if (w.code == 1530) Kind.PARTLY else Kind.CLOUDY) else k
    }

    private fun underThreshold(w: Weather): Boolean = w.rainChance?.let { it < units.rainMin } ?: false

    fun kindLabel(k: Kind): String = when (k) {
        Kind.THUNDERSTORM -> t("Thunderstorm", "סופת רעמים")
        Kind.SNOW -> t("Snow", "שלג")
        Kind.RAIN -> t("Rain", "גשם")
        Kind.HEAT -> t("Heat", "חום")
        Kind.MUGGY -> t("Muggy", "הביל")
        Kind.COLD -> t("Cold", "קר")
        Kind.DUST -> t("Dust", "אבך")
        Kind.WIND -> t("Strong wind", "רוח חזקה")
        Kind.FOG -> t("Fog", "ערפל")
        Kind.CLOUDY -> t("Cloudy", "מעונן")
        Kind.PARTLY -> t("Partly cloudy", "מעונן חלקית")
        Kind.CLEAR -> t("Clear", "בהיר")
    }

    /** IMS's own words for the weather, or the kind's name when IMS gave none. */
    fun desc(w: Weather): String {
        // Rain shown as cloud (under the rider's threshold) takes IMS's own words for that cloud.
        if (IMS.kindOf(w.code, w.descEn) == Kind.RAIN && underThreshold(w)) {
            val d = codeDesc(if (w.code == 1530) 1220 else 1230)
            return (if (hebrew) d.first else d.second).ifEmpty { kindLabel(kindOf(w)) }
        }
        return (if (hebrew) w.descHe else w.descEn).ifEmpty { if (hebrew) w.descEn else w.descHe }.ifEmpty { kindLabel(kindOf(w)) }
    }

    /** The results line's sentence for a place's kind; Cold says which cold IMS forecasts. */
    private fun verdictSentence(k: Kind, w: Weather): String = when (k) {
        Kind.THUNDERSTORM -> t("Thunderstorms expected on this trip", "צפויות סופות רעמים בנסיעה")
        Kind.SNOW -> t("Snow expected on this trip", "צפוי שלג בנסיעה")
        Kind.RAIN -> t("Rain expected on this trip", "צפוי גשם בנסיעה")
        Kind.HEAT -> t("Heat expected on this trip", "צפוי חום בנסיעה")
        Kind.MUGGY -> t("Muggy weather expected on this trip", "צפוי מזג אוויר הביל בנסיעה")
        Kind.COLD -> when (w.code) {
            IMS.EXTREMELY_COLD -> t("Extreme cold expected on this trip", "צפוי קור קיצוני בנסיעה")
            IMS.FROST -> t("Frost expected on this trip", "צפויה קרה בנסיעה")
            else -> t("Cold weather expected on this trip", "צפוי מזג אוויר קר בנסיעה")
        }
        Kind.DUST -> t("Dust expected on this trip", "צפוי אבך בנסיעה")
        Kind.WIND -> t("Strong wind expected on this trip", "צפויות רוחות חזקות בנסיעה")
        Kind.FOG -> t("Fog expected on this trip", "צפוי ערפל בנסיעה")
        Kind.CLOUDY -> t("Cloudy skies expected on this trip", "צפויה מעוננות בנסיעה")
        Kind.PARTLY -> t("Partly cloudy skies expected on this trip", "צפויה מעוננות חלקית בנסיעה")
        Kind.CLEAR -> if (w.night) t("Clear skies expected on this trip", "צפויים שמיים בהירים בנסיעה")
                      else t("Sunny weather expected on this trip", "צפוי מזג אוויר שמשי בנסיעה")
    }

    fun rainText(chance: Int): String = t("$chance% chance of rain", "$chance% סיכוי לגשם")

    /**
     * The results line, from three parts, each only when it has something to say:
     *  - the worst switched-on condition at the places the rider is outside, by the rider's own order (within Cold,
     *    extremely cold before frost before cold): "Rain expected on this trip"; rain at a place the rider is at within
     *    the next hour is "Rain expected now";
     *  - the highest rain chance at or above the rider's threshold, only while Rain is switched on: ", 40% chance" after
     *    a rain sentence, ", 45% chance of rain" after any other;
     *  - the trip's temperature range, unless the rider turned it off: " · 14–18°".
     * With no switched-on condition, the other two still show, after "On this trip:": a switched-off condition only
     * means it isn't named. Rain counts as rain only at or above the threshold, or when IMS gives it no chance (kindOf).
     * "" when there's nothing at all to say.
     */
    fun verdict(items: List<Weather>): String {
        val oks = items.filter { it.status == Weather.Status.OK }
        if (oks.isEmpty()) return ""
        val cfg = kinds
        val worst = oks.mapNotNull { w -> kindOf(w).takeIf { cfg.isEnabled(it.id) }?.let { Pair(w, it) } }
            .minWithOrNull(compareBy<Pair<Weather, Kind>>({ cfg.rank(it.second.id) }, { if (it.second == Kind.COLD) IMS.coldRank(it.first.code) else 0 }))
        val rain = if (cfg.isEnabled(Kind.RAIN.id)) oks.mapNotNull { it.rainChance }.filter { it >= units.rainMin }.maxOrNull() else null
        val temps = if (units.resultTemps) tempRange(oks) else null
        if (worst == null) {
            val parts = listOfNotNull(rain?.let { rainText(it) }, temps)
            return if (parts.isEmpty()) "" else t("On this trip: ", "בנסיעה: ") + parts.joinToString(" · ")
        }
        val isRain = worst.second == Kind.RAIN
        val sb = StringBuilder(if (isRain && rainNow(oks)) t("Rain expected now", "צפוי גשם עכשיו") else verdictSentence(worst.second, worst.first))
        if (rain != null) sb.append(", ").append(if (isRain) t("$rain% chance", "סיכוי של $rain%") else rainText(rain))
        if (temps != null) sb.append(" · ").append(temps)
        return sb.toString()
    }

    /** Whether it rains (as kindOf counts it) at a place the rider is at from half an hour ago to an hour from now. */
    private fun rainNow(oks: List<Weather>): Boolean {
        val now = System.currentTimeMillis() / 1000
        return oks.any { it.point.time in (now - 1800)..(now + 3600) && kindOf(it) == Kind.RAIN }
    }

    private fun tempRange(oks: List<Weather>): String? {
        val all = oks.flatMap { listOfNotNull(it.tempC, it.minC, it.maxC) }.map { tempNum(it) }
        if (all.isEmpty()) return null
        val lo = all.minOrNull()!!
        val hi = all.maxOrNull()!!
        return if (lo == hi) "$lo°" else "$lo–$hi°"
    }

    /** A place's name as riders see it: the IMS place, else the stop. */
    fun placeName(w: Weather): String = w.city?.name(hebrew) ?: w.point.stopName

    /** A place's title: its town (from Kav's timetable), else the IMS place's name, else the stop's. */
    fun townTitle(w: Weather): String = w.point.town.ifEmpty { placeName(w) }

    /** The stop's name, for the detail page, when it's a real stop and says more than the title; else null. */
    fun stopLine(w: Weather): String? =
        w.point.stopName.takeIf { w.point.isStop && it.isNotEmpty() && Localities.key(it) != Localities.key(townTitle(w)) }

    /** The IMS place the forecast is for, when the title is another town; null when it's the same place, or none. */
    fun forecastPlace(w: Weather): String? {
        val c = w.city ?: return null
        val town = w.point.town.trim().takeIf { it.isNotEmpty() } ?: return null
        val k = Localities.key(town)
        if (k == Localities.key(c.nameEn) || k == Localities.key(c.nameHe)) return null
        return c.name(hebrew).takeIf { it.isNotEmpty() }
    }

    /** "IMS forecast for Bet Shean" / "תחזית השירות המטאורולוגי לבית שאן", for a tile. */
    fun forecastForText(place: String): String =
        t("IMS forecast for $place", "תחזית השירות המטאורולוגי " + (if (place.firstOrNull()?.let { it in 'א'..'ת' } == true) "ל$place" else "ל־$place"))

    /** Hebrew "in <place>": "בהרצליה", with a maqaf before a name that doesn't start with a Hebrew letter ("ב־3"). */
    fun inPlaceHe(place: String): String = if (place.firstOrNull()?.let { it in 'א'..'ת' } == true) "ב$place" else "ב־$place"

    /**
     * The results line's warning, in the most severe warning's color: at one place, what it is and where ("IMS warning
     * in Herzliya: strong winds"); at several, how many places. Null when there's none.
     */
    fun warningLine(items: List<Weather>): Pair<String, IMS.Warning>? {
        val found = items.mapNotNull { w -> w.warning?.let { Pair(it, w) } }
        if (found.isEmpty()) return null
        val top = found.minByOrNull { it.first.level.ordinal }!!
        val places = found.map { placeName(it.second) }.distinct()
        if (places.size > 1) {
            val n = places.size
            return Pair(t("IMS warnings at $n places on this route", "אזהרות של השירות המטאורולוגי ב־$n מקומות במסלול"), top.first)
        }
        val place = places[0]
        val what = top.first.what(hebrew)
        val name = warningName(top.first)
        val text = if (what != null) t("$name in $place: $what", "$name ${inPlaceHe(place)}: $what")
                   else t("$name in $place", "$name ${inPlaceHe(place)}")
        return Pair(text, top.first)
    }

    /** A warning in one short line, for a stop's row and a tile: "IMS warning: strong winds". */
    fun warningShort(w: IMS.Warning): String = warningName(w).let { name -> w.what(hebrew)?.let { "$name: $it" } ?: name }

    /** What IMS calls it: a warning, or an early warning (given a day or more ahead). */
    private fun warningName(w: IMS.Warning): String =
        if (w.early) t("IMS early warning", "התראה מוקדמת של השירות המטאורולוגי") else t("IMS warning", "אזהרת השירות המטאורולוגי")

    /**
     * The leave-later hint: when it rains at a place the rider is outside within the next 3 hours, the first later
     * hour at that place with no rain (and a chance under the threshold), up to 5 hours on. Null when there's none.
     * Runs on a card thread (it may read a forecast).
     */
    fun easeHint(items: List<Weather>): String? {
        val nowSec = System.currentTimeMillis() / 1000
        val w = items.firstOrNull { it.status == Weather.Status.OK && it.city != null && kindOf(it).let { k -> k == Kind.RAIN || k == Kind.THUNDERSTORM } }
            ?: return null
        if (w.point.time > nowSec + 3 * 3600 || w.point.time < nowSec - 3600) return null
        if (!kinds.isEnabled(kindOf(w).id)) return null
        val city = w.city!!
        val f = forecast(city.lid) ?: return null
        for ((at, h) in f.hours) {
            if (at <= w.point.time) continue
            if (at > w.point.time + 5 * 3600) break
            val later = fromHour(w.point, city, at, h, false, f.fetchedAt)
            val k = kindOf(later)
            val chance = later.rainChance
            if (k != Kind.RAIN && k != Kind.THUNDERSTORM && (chance == null || chance < units.rainMin)) {
                val place = city.name(hebrew)
                return t("The rain in $place should ease around ${clock(at)}, so a later trip may keep you dry.",
                    "הגשם ${inPlaceHe(place)} צפוי להיחלש בסביבות ${clock(at)}, כך שנסיעה מאוחרת יותר עשויה להשאיר אתכם יבשים.")
            }
        }
        return null
    }

    // ---------------- Units, time ----------------

    fun tempNum(c: Double): Int = Math.round(if (units.celsius) c else c * 9 / 5 + 32).toInt()
    fun temp(c: Double): String = "${tempNum(c)}°"

    fun tempText(w: Weather): String = when {
        w.tempC != null -> temp(w.tempC)
        w.minC != null && w.maxC != null -> "${tempNum(w.minC)}–${tempNum(w.maxC)}°"
        else -> (w.maxC ?: w.minC)?.let { temp(it) } ?: ""
    }

    fun speed(kmh: Double): String {
        val v = Math.round(if (units.kmh) kmh else kmh * 0.621371)
        return if (units.kmh) "$v ${t("km/h", "קמ״ש")}" else "$v ${t("mph", "מייל לשעה")}"
    }

    /** A time in Kav's own clock format (its 12/24-hour setting), so it reads like every other time in Kav. */
    fun clock(sec: Long): String = SimpleDateFormat(bridge.clockPattern(), Locale.US).format(Date(sec * 1000))

    /** Today, Tomorrow, then the weekday from two days on, then a date from a week on. */
    fun dayLabel(sec: Long): String {
        val zone = ZoneId.systemDefault()
        val d = Instant.ofEpochSecond(sec).atZone(zone).toLocalDate()
        val diff = ChronoUnit.DAYS.between(LocalDate.now(zone), d)
        val loc = if (hebrew) Locale.forLanguageTag("he") else Locale.US
        return when (diff) {
            0L -> t("Today", "היום")
            1L -> t("Tomorrow", "מחר")
            in 2L..6L -> d.dayOfWeek.getDisplayName(TextStyle.FULL, loc)
            else -> d.format(DateTimeFormatter.ofPattern(if (hebrew) "d.M" else "d MMM", loc))
        }
    }

    /** "Updated 40 min ago" for a forecast IMS couldn't refresh (35 minutes old at least); null while it's fresh. */
    fun staleText(w: Weather): String? {
        if (w.fetchedAt <= 0) return null
        val age = System.currentTimeMillis() - w.fetchedAt
        if (age < FORECAST_TTL_MS + 5 * 60 * 1000) return null
        val min = age / 60_000
        if (min < 60) return t("Updated $min min ago", "עודכן לפני $min דקות")
        val h = min / 60
        return when (h) {
            1L -> t("Updated 1 h ago", "עודכן לפני שעה")
            2L -> t("Updated 2 h ago", "עודכן לפני שעתיים")
            else -> t("Updated $h h ago", "עודכן לפני $h שעות")
        }
    }

    // ---------------- The trip map ----------------

    /** What each marker on the trip map shows, for a tap. */
    val mapItems = ConcurrentHashMap<String, Weather>()

    /** What the trip map shows now, and the trip under way (when the rider lets Weather follow trips). Main thread. */
    private var onMap: List<Weather>? = null
    private var underWay: List<Weather>? = null
    private var navigationOpen = false

    /**
     * Kav's trip map ("trip") is one set of shapes for every trip map. It shows the places of the trip page opened last;
     * with "Follow your trips" allowed, the trip under way: drawn as it starts or Kav plans a new route, drawn again each
     * time navigation opens (after the rider looked at another trip's page), and taken off when the trip ends.
     * Kav 5.2 draws extensions' shapes on the trip page's map and Live only, not on navigation's map (ui/Navigate.kt,
     * NavigateMap: its TileMap has no extOn; a change to Kav for it has been sent); this is ready for when navigation's
     * map shows them too. On a thread of Kav's.
     */
    private fun tripEvent(event: String) {
        val e = try { JSONObject(event) } catch (ex: Exception) { return }
        val shown = e.optJSONObject("step")?.optInt("shown", -1) ?: -1
        when (e.optString("event")) {
            "start", "replan" -> {
                val trip = e.optJSONObject("trip") ?: return
                cardPool.execute {
                    try {
                        val items = tripWeather(trip)
                        main.post { underWay = items; navigationOpen = shown >= 0; showOnMap(items) }
                    } catch (ex: Exception) {
                        kav.log("trip under way: $ex")
                    }
                }
            }
            "shown" -> main.post {
                val opened = shown >= 0 && !navigationOpen
                navigationOpen = shown >= 0
                if (opened) underWay?.let { if (onMap !== it) showOnMap(it) }
            }
            "end" -> main.post {
                if (onMap != null && onMap === underWay) clearMap()
                underWay = null
                navigationOpen = false
            }
        }
    }

    /** These places, in place of whatever the trip map showed. Nothing while the rider has map icons off. Main thread. */
    fun showOnMap(items: List<Weather>) {
        if (!units.mapIcons) return
        drawMarkers(items)
        onMap = items
    }

    /** Takes every icon off the trip map. Any thread. */
    fun clearMap() {
        kav.map().clear()
        mapItems.clear()
        main.post { onMap = null }
    }
}
