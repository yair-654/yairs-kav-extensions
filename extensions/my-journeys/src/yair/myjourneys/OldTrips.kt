package yair.myjourneys

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import kav.kavapp.api.Kav
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.Reader
import java.time.OffsetDateTime
import java.util.zip.ZipInputStream
import kotlin.math.roundToInt

/** The end of a ride worked out from what came after it, and how the line goes there. */
internal class Found(val place: Place, val metres: Int, val seconds: Int, val road: String) {
    fun json(): JSONObject = JSONObject().put("p", place.json()).put("m", metres).put("s", seconds).put("r", road)
    companion object { fun of(o: JSONObject?): Found? = o?.let { Found(Place.of(it.optJSONObject("p")) ?: return null, it.optInt("m"), it.optInt("s"), it.optString("r")) } }
}

/**
 * A ride in Kav's ride history, copied, with its stops found. kind: BUS, LIGHT, TRAIN_IN, TRAIN_OUT. at: seconds.
 * said: the end on the ticket, as written. to is null when it can't be trusted: what a pay extension was told can be the
 * farthest stop of the fare and not where the rider got off. found is then the end worked out, once it was looked for.
 */
internal class Ticket(val key: String, val kind: String, val line: String, val at: Long, val from: Place?, val to: Place?, val said: String = to?.name.orEmpty(),
    val found: Found? = null, val looked: Boolean = false, val fromSaid: String = from?.name.orEmpty()) {
    fun json(): JSONObject = JSONObject().put("key", key).put("kind", kind).put("line", line).put("at", at)
        .put("a", from?.json()).put("b", to?.json()).put("said", said).put("f", found?.json()).put("looked", looked).put("from", fromSaid)

    /** A stop named but not found in the timetable: looked for again next time. */
    val unfound get() = from?.located == false || to?.located == false
    /** Its end is still to be worked out. */
    val open get() = to == null && !looked && from != null && (kind == "BUS" || kind == "LIGHT")

    private fun sameStart(o: Ticket) = fromSaid.isNotEmpty() && fromSaid == o.fromSaid ||
        from?.located == true && o.from?.located == true && Geo.metres(from.lat, from.lon, o.from.lat, o.from.lon) < 150

    /** Looked at. from: which of the stops of its name it was, when that came out too. */
    fun with(found: Found?, start: Place?) = Ticket(key, kind, line, at, start ?: from, to, said, found, true, fromSaid)
    fun map(place: (Place) -> Place) = Ticket(key, kind, line, at, from?.let(place), to?.let(place), said, found?.let { Found(place(it.place), it.metres, it.seconds, it.road) }, looked, fromSaid)

    /** Still to be looked at, as if it never was. */
    fun anew() = if (to == null && found == null && looked) Ticket(key, kind, line, at, from, to, said, null, false, fromSaid) else this

    companion object {
        /**
         * Without a ride's second ticket: the same line from the same stop within ten minutes is one ride, saved twice or
         * paid for a friend too. The one that knows where it ended stays.
         */
        fun once(l: List<Ticket>): List<Ticket> {
            val out = ArrayList<Ticket>()
            for (t in l.sortedBy { it.at }) {
                val i = if (t.kind != "BUS" && t.kind != "LIGHT" || t.kind == "BUS" && t.line.isEmpty()) -1 else out.indexOfLast { x -> x.kind == t.kind && x.line == t.line && t.at - x.at < 10 * 60 && x.sameStart(t) }
                if (i < 0) out += t else if (out[i].to == null && out[i].found == null && (t.to != null || t.found != null)) out[i] = t
            }
            return out
        }

        fun of(o: JSONObject): Ticket? {
            val at = o.optLong("at").takeIf { it > 0 } ?: return null
            return Ticket(o.optString("key").ifEmpty { return null }, o.optString("kind"), o.optString("line"), at,
                Place.of(o.optJSONObject("a")), Place.of(o.optJSONObject("b")), o.optString("said"), Found.of(o.optJSONObject("f")), o.optBoolean("looked"), o.optString("from").ifEmpty { o.optJSONObject("a")?.optString("n").orEmpty() })
        }
    }
}

/**
 * Trips from before My Journeys was installed. Kav has no history of trips taken, so they are put together from what
 * there is, each only when the rider asks, and all of them estimates:
 *
 *  - Kav's ride history: rides paid for, with line, stops and time. Read from Kav's own file, since no API gives it.
 *  - Kav's recent searches (Kav.trips): where from and where to. The rider says which they took.
 *  - A Timeline file exported from Google Maps: its rides by bus, train and light rail.
 */
internal class OldTrips(private val app: Context, private val kav: Kav, private val store: Store, private val stops: Stops) {

    // Kav's ride history

    private fun historyFile() = File(app.noBackupFilesDir, "ride-history.json")

    private fun history(): List<JSONObject> = runCatching {
        val a = JSONObject(historyFile().readText()).getJSONArray("rides")
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i) }
    }.getOrDefault(emptyList())

    /** How many rides Kav's ride history has from before My Journeys. */
    fun historySize(): Int = history().count { it.optLong("at") / 1000 < store.since }

    /**
     * Where riders of Yair's Rav-Pass extension really got off, which it keeps on the phone for this: by Rav-Pass's ride
     * id, the end of that ride's key in Kav's ride history ("ext:<its id>:<ride>"). The stop by the ministry's number, and
     * its name. Rav-Pass writes it only for rides whose stop the rider picked on its pay screen.
     */
    private fun realStops(): Map<String, Pair<Int, String>> = runCatching {
        val a = JSONArray(File(app.filesDir, "ext-shared/ravpass-pay/real-stops.json").readText())
        val out = HashMap<String, Pair<Int, String>>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val code = o.optString("to").toIntOrNull()?.takeIf { it > 0 } ?: continue
            out[o.optString("ride")] = code to (if (o.isNull("toName")) "" else o.optString("toName"))
        }
        out
    }.getOrDefault(emptyMap())

    /** The ride id in a Rav-Pass ride's key, null for anyone else's. */
    private fun ravPass(key: String): String? = key.takeIf { it.startsWith("ext:") && it.substringBeforeLast(':').endsWith("/ravpass-pay") }?.substringAfterLast(':')

    /**
     * Copies rides new in Kav's ride history, and finds stops that weren't found before. A ride stays copied when Kav's
     * own history is cleared. told: how many were gone over, of how many. Off the main thread, one at a time.
     */
    @Synchronized fun syncTickets(told: (Int, Int) -> Unit = { _, _ -> }) {
        if (!store.useTickets) return
        val read = history()
        val real = realStops()
        synchronized(store.ticketsLock) {
        val kept = store.tickets().associateByTo(LinkedHashMap()) { it.key }
        var changes = 0
        val ready = stops.ready()
        fun keep() = store.setTickets(kept.values.sortedBy { it.at })
        read.forEachIndexed { i, o ->
            if (i % 10 == 0) told(i, read.size)
            val key = o.optString("key").ifEmpty { null } ?: return@forEachIndexed
            val was = kept[key]
            // A ride's line or end can be read a little after the ride itself.
            val line = o.text("line"); val from = o.text("from"); val said = o.text("to")
            val known = ravPass(key)?.let { real[it] }
            val same = was != null && line == was.line && from == was.fromSaid && said == was.said && (known == null || was.to != null)
            if (same && !(ready && was!!.unfound && !was.looked)) return@forEachIndexed
            val kind = when (o.optString("kind")) {
                "BUS" -> "BUS"; "LIGHT_RAIL" -> "LIGHT"; "TRAIN_ENTRANCE" -> "TRAIN_IN"; "TRAIN_EXIT" -> "TRAIN_OUT"; else -> return@forEachIndexed
            }
            val train = kind.startsWith("TRAIN")
            // A train ticket's exit is where the gate opened. A bus ticket a pay extension made has the end it was told to give.
            val trust = train || !key.startsWith("ext:")
            val (a, b) = stops.pair(from, if (trust) said else "", train)
            val end = known?.let { (code, name) -> stops.byCode(code) ?: Place(name, 0.0, 0.0, 0, code).takeIf { name.isNotBlank() } }
            // Looked for again and still not found: nothing new.
            if (same && (a == null || a.located == was!!.from?.located && a.name == was.from?.name) && (b == null || b.located == was!!.to?.located)) return@forEachIndexed
            kept[key] = Ticket(key, kind, line, o.optLong("at") / 1000, a, end ?: b, said, fromSaid = from)
            if (++changes % 40 == 0) keep()
        }
        if (changes > 0) keep()
        }
        told(read.size, read.size)
    }

    private fun JSONObject.text(k: String) = if (has(k) && !isNull(k)) optString(k).trim() else ""

    // Kav's recent searches

    /** Every search Kav remembers. Null while the rider hasn't allowed "Read your trip history". */
    fun raw(): List<Trip>? {
        val text = try { kav.trips() } catch (e: Throwable) { kav.log("Trip history: ${e.message}"); null } ?: return null
        val a = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let(::search) }
    }

    /**
     * The searches to choose from, newest first: those from before My Journeys, without any that a known trip already
     * covers, and one for each place and day: looking the same trip up again, or refreshing it, isn't another trip.
     */
    fun searches(): List<Trip>? {
        val all = raw() ?: return null
        val have = store.trips()
        fun near(a: Place, b: Place) = if (a.located && b.located) Geo.metres(a.lat, a.lon, b.lat, b.lon) < 500 else a.name.isNotBlank() && a.name == b.name
        val out = ArrayList<Trip>()
        for (s in all.sortedByDescending { it.dep }) {
            if (s.dep >= store.since) continue
            if (have.any { it.id == s.id || it.source != Source.SEARCH && it.dep in s.dep - 15 * 60..s.dep + 3 * 3600 || it.day == s.day && near(it.to, s.to) }) continue
            if (out.any { it.day == s.day && near(it.to, s.to) }) continue
            out += s
        }
        return out
    }

    private fun search(o: JSONObject): Trip? {
        val at = o.optLong("at").takeIf { it > 0 } ?: return null
        val to = o.optJSONObject("to")?.let(::place) ?: return null
        return Trip("search:$at", Source.SEARCH, o.optJSONObject("from")?.let(::place) ?: Place.NOWHERE, to, at, at, 0, 0, emptyList())
    }

    private fun place(o: JSONObject): Place {
        val lat = o.optDouble("lat", 0.0); val lon = o.optDouble("lon", 0.0)
        return Place(o.optString("name").let { if (nameless(it)) "" else it }, lat, lon, stops.town(0, lat, lon))
    }

    // A file: Google Timeline's, or a copy My Journeys saved

    class BadFile : Exception()

    /**
     * Reads the file and adds its trips. How many were added. Throws BadFile for a file of another kind. Known: Timeline's
     * export on Android, on iPhone, the older one from Google Takeout (a file for each month), a ZIP with any of those, and
     * a copy saved from My Journeys. told: how many rides were gone over, of how many.
     */
    fun addFile(told: (Int, Int) -> Unit = { _, _ -> }, open: () -> InputStream): Int {
        val head = ByteArray(2)
        open().use { var n = 0; while (n < 2) { val r = it.read(head, n, 2 - n); if (r < 0) break; n += r } }
        val rides = ArrayList<Ride>()
        var known = false
        if (head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) ZipInputStream(open().buffered(1 shl 16)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory || !e.name.endsWith(".json", true)) continue
                // Another file in the ZIP, or one that's broken, doesn't stop the rest.
                try { timeline(zip.reader().buffered(1 shl 16))?.let { rides += it; known = true } } catch (x: java.io.IOException) { kav.log("In the ZIP: ${x.message}") } catch (x: IllegalStateException) { kav.log("In the ZIP: ${x.message}") }
            }
        } else open().reader().buffered(1 shl 16).use { r ->
            val j = JsonReader(r)
            if (j.peek() == JsonToken.BEGIN_OBJECT) {
                j.beginObject()
                if (j.hasNext() && j.nextName() == "myJourneys") return open().reader().use { store.restore(JSONObject(it.readText())) }
            }
            open().reader().buffered(1 shl 16).use { timeline(it) }?.let { rides += it; known = true }
        }
        if (!known) throw BadFile()
        val have = store.trips().filter { it.source != Source.SEARCH }
        val fresh = rides.sortedBy { it.dep }.distinctBy { it.dep }.filter { t -> have.none { t.dep <= it.arr + Store.SLACK_S && t.arr >= it.dep - Store.SLACK_S } }
        val named = fresh.mapIndexed { i, r ->
            if (i % 20 == 0) told(i, fresh.size)
            Ride(r.line, r.mode, stops.nearest(r.from.lat, r.from.lon), stops.nearest(r.to.lat, r.to.lon), r.dep, r.arr, 0, r.metres, "", emptyList())
        }
        return store.addOld(chain(named).map { r -> Trip("timeline:${r.first().dep}", Source.TIMELINE, r.first().from, r.last().to, r.first().dep, r.last().arr, 0, 0, r) })
    }

    /** The rides in a Timeline file; null when it isn't one. It can be hundreds of megabytes, so it's read a piece at a time. */
    private fun timeline(r: Reader): List<Ride>? {
        val j = JsonReader(r)
        val rides = ArrayList<Ride>()
        fun pieces() { j.beginArray(); while (j.hasNext()) piece(j)?.let(rides::add); j.endArray() }
        when (j.peek()) {
            // The iPhone's is a plain list. One with nothing Timeline has in it is some other list.
            JsonToken.BEGIN_ARRAY -> { seen = false; pieces(); return rides.takeIf { seen } }
            JsonToken.BEGIN_OBJECT -> {
                j.beginObject()
                while (j.hasNext()) if (j.nextName() in LISTS && j.peek() == JsonToken.BEGIN_ARRAY) { pieces(); return rides } else j.skipValue()
            }
            else -> {}
        }
        return null
    }
    private var seen = false

    /** One entry of the list: a ride by public transport, or null for anything else. */
    private fun piece(j: JsonReader): Ride? {
        var start = ""; var end = ""; var type = ""; var metres = 0.0
        var a: Pair<Double, Double>? = null
        var b: Pair<Double, Double>? = null
        fun obj(each: (String) -> Unit) { if (j.peek() != JsonToken.BEGIN_OBJECT) { j.skipValue(); return }; j.beginObject(); while (j.hasNext()) each(j.nextName()); j.endObject() }
        fun place(): Pair<Double, Double>? {
            if (j.peek() != JsonToken.BEGIN_OBJECT) return point(j.scalar())
            var out: Pair<Double, Double>? = null
            var lat = 0.0; var lon = 0.0
            obj { when (it) { "latLng" -> out = point(j.scalar()); "latitudeE7" -> lat = e7(j.scalar()); "longitudeE7" -> lon = e7(j.scalar()); else -> j.skipValue() } }
            return out ?: if (Geo.good(lat, lon)) lat to lon else null
        }
        fun activity() = obj { when (it) {
            "start", "startLocation" -> a = place()
            "end", "endLocation" -> b = place()
            "distanceMeters", "distance" -> metres = j.scalar().toDoubleOrNull() ?: 0.0
            "activityType" -> type = j.scalar()
            "topCandidate" -> obj { k -> if (k == "type") type = j.scalar() else j.skipValue() }
            "duration" -> obj { k -> when (k) { "startTimestamp", "startTimestampMs" -> start = j.scalar(); "endTimestamp", "endTimestampMs" -> end = j.scalar(); else -> j.skipValue() } }
            else -> j.skipValue()
        } }
        obj { when (it) {
            "startTime" -> { start = j.scalar(); seen = true }
            "endTime" -> end = j.scalar()
            "activity", "activitySegment" -> activity()
            else -> j.skipValue()
        } }
        val mode = when (type.uppercase().replace(' ', '_')) {
            "IN_BUS" -> Mode.BUS
            "IN_TRAIN" -> Mode.TRAIN
            "IN_TRAM", "IN_SUBWAY" -> Mode.LIGHT
            "IN_FERRY", "IN_FUNICULAR", "IN_GONDOLA_LIFT", "IN_CABLECAR" -> Mode.OTHER
            else -> return null
        }
        val (p, q) = (a ?: return null) to (b ?: return null)
        val dep = time(start) ?: return null
        val arr = time(end)?.takeIf { it > dep && it - dep < 12 * 3600 } ?: return null
        val m = if (metres > 0) metres else Geo.metres(p.first, p.second, q.first, q.second) * Geo.DETOUR
        if (m < 200) return null
        return Ride("", mode, Place("", p.first, p.second, 0), Place("", q.first, q.second, 0), dep, arr, 0, m.roundToInt(), "", emptyList())
    }

    private fun JsonReader.scalar(): String = when (peek()) {
        JsonToken.STRING, JsonToken.NUMBER -> nextString()
        else -> { skipValue(); "" }
    }

    companion object {
        /** "32.0853°, 34.7818°" or "geo:32.0853,34.7818". */
        fun point(s: String): Pair<Double, Double>? {
            val f = s.removePrefix("geo:").replace("°", "").split(',')
            if (f.size < 2) return null
            val lat = f[0].trim().toDoubleOrNull() ?: return null
            val lon = f[1].trim().toDoubleOrNull() ?: return null
            return if (Geo.good(lat, lon)) lat to lon else null
        }

        private val LISTS = setOf("semanticSegments", "timelineObjects")
        private fun e7(s: String) = (s.toDoubleOrNull() ?: 0.0) / 1e7

        /** A time written out, or as milliseconds since 1970 in the oldest files. */
        fun time(s: String): Long? = s.toLongOrNull()?.let { it / 1000 } ?: runCatching { OffsetDateTime.parse(s).toEpochSecond() }.getOrNull()

        /** Rides close in time are one trip, unless the next one heads back to where it began. */
        fun chain(rides: List<Ride>, gapS: Long = 40 * 60): List<List<Ride>> {
            val out = ArrayList<ArrayList<Ride>>()
            for (r in rides) {
                val last = out.lastOrNull()
                val start = last?.first()?.from
                val back = start != null && start.located && r.to.located && Geo.metres(start.lat, start.lon, r.to.lat, r.to.lon) < 700
                if (last != null && !back && r.dep - last.last().arr in -30 * 60L..gapS) last.add(r) else out.add(arrayListOf(r))
            }
            return out
        }

        /** Usual door to door speeds in km/h, only to work out how long a ride took when all that's known is when it began. */
        private fun kmh(mode: Mode, km: Double) = when (mode) {
            Mode.TRAIN -> 65.0
            Mode.LIGHT -> 22.0
            else -> when { km < 8 -> 17.0; km < 25 -> 27.0; else -> 50.0 }
        }

        fun fromTickets(tickets: List<Ticket>): List<Trip> {
            val rides = ArrayList<Pair<String, Ride>>()
            val none = Place.NOWHERE
            var entrance: Ticket? = null
            fun ride(key: String, mode: Mode, line: String, from: Place?, to: Place?, at: Long, until: Long?, found: Found? = null) {
                if (from == null && to == null && line.isEmpty()) return
                val a = from ?: none; val b = to ?: none
                val m = found?.metres?.toDouble() ?: if (a.located && b.located) Geo.metres(a.lat, a.lon, b.lat, b.lon) * Geo.DETOUR else 0.0
                val s = found?.seconds?.toLong()?.takeIf { it > 0 } ?: (m / 1000 / kmh(mode, m / 1000) * 3600).toLong()
                // An exit ticket alone is made at the end of its ride.
                val dep = if (until != null) at else if (mode == Mode.TRAIN && key.startsWith("out:")) at - s else at
                rides += key.substringAfter(':') to Ride(line, mode, a, b, dep, until ?: (dep + s), 0, m.roundToInt(), found?.road.orEmpty(), emptyList(), guessed = until == null)
            }
            fun open() { entrance?.let { e -> ride("in:" + e.key, Mode.TRAIN, "", e.from, e.to, e.at, null) }; entrance = null }
            for (t in Ticket.once(tickets)) when (t.kind) {
                "TRAIN_IN" -> { open(); entrance = t }
                "TRAIN_OUT" -> {
                    val e = entrance?.takeIf { t.at - it.at in 120..4 * 3600 }
                    if (e != null) {
                        entrance = null
                        ride("in:" + e.key, Mode.TRAIN, "", e.from ?: t.from, t.to ?: e.to, e.at, t.at)
                    } else { open(); ride("out:" + t.key, Mode.TRAIN, "", t.from, t.to, t.at, null) }
                }
                else -> ride("r:" + t.key, if (t.kind == "LIGHT") Mode.LIGHT else Mode.BUS, t.line, t.from, t.to ?: t.found?.place, t.at, null, if (t.to == null) t.found else null)
            }
            open()
            val sorted = rides.sortedBy { it.second.dep }
            val key = java.util.IdentityHashMap<Ride, String>().apply { for ((k, r) in sorted) put(r, k) }
            return chain(sorted.map { it.second }).map { r ->
                Trip("ticket:" + key[r.first()], Source.TICKETS, r.first().from, r.last().to, r.first().dep, maxOf(r.last().arr, r.first().dep), 0, 0, r)
            }
        }
    }
}

/** Stops in Kav's timetable on the phone, by name, number or place. */
internal class Stops(private val kav: Kav) {
    /** en: "" in a Kav that doesn't say it (up to 5.5). */
    private class Stop(val name: String, val he: String, val en: String, val lat: Double, val lon: Double, val code: Int, val city: String, val mode: Int) {
    }

    /** The town the timetable says; a train station's from the list of them; with neither, that of the nearest stop that has one. */
    private fun town(s: Stop): Int {
        Towns.ofStation(s.code).let { if (it > 0) return it }
        if (s.city.isBlank()) around(s.lat, s.lon)?.let { return it }
        return Towns.called(s.city, s.lat, s.lon).takeIf { it > 0 } ?: Towns.near(s.lat, s.lon)
    }
    private fun around(lat: Double, lon: Double): Int? = ask(JSONObject().put("near", JSONArray().put(lat).put(lon)).put("limit", 12)).orEmpty()
        .firstOrNull { it.city.isNotBlank() && Geo.metres(lat, lon, it.lat, it.lon) < 3_000 }?.let { Towns.called(it.city, it.lat, it.lon) }?.takeIf { it > 0 }
    private fun Stop.place() = Place(name, lat, lon, town(this), code)

    private fun ask(q: JSONObject): List<Stop>? = try {
        kav.stops(q.toString())?.let { s ->
            val a = JSONArray(s)
            (0 until a.length()).map { a.getJSONObject(it) }.map {
                Stop(it.optString("name"), it.optString("nameHe"), it.optString("nameEn"), it.optDouble("lat"), it.optDouble("lon"), it.optInt("code"), it.optString("city"), it.optInt("mode"))
            }
        }
    } catch (e: Throwable) { null }

    /** Whether the timetable has loaded. */
    fun ready(): Boolean = (try { kav.stops("""{"code": 0, "limit": 1}""") != null } catch (e: Throwable) { false }).also { if (!it) synchronized(this) { names.clear(); places.clear() } }

    // The same few stops come up again and again in a rider's rides: each is looked up once.
    private val names = HashMap<String, List<Stop>>()
    private val places = HashMap<String, Place>()

    @Synchronized private fun named(name: String, train: Boolean): List<Stop> = if (name.isEmpty()) emptyList() else names["$train|$name"] ?: run {
        // Not kept while the timetable is still loading.
        val all = ask(JSONObject().put("name", name).put("limit", 200).apply { if (train) put("mode", 2) }) ?: return emptyList()
        all.filter { it.name.equals(name, true) || it.he == name || it.en.equals(name, true) }
            // Saved in the other language than Kav's is now.
            .ifEmpty { hebrew(name, train).flatMap { he -> ask(JSONObject().put("name", he).put("limit", 200).apply { if (train) put("mode", 2) }).orEmpty().filter { it.he == he } } }
            .ifEmpty { if (train || all.mapTo(HashSet()) { it.he }.size == 1) all else emptyList() }.also { names["$train|$name"] = it }
    }

    /**
     * The timetable's own Hebrew names of the stops with this English one, for a Kav whose API doesn't give the English
     * names: read from Kav's timetable; nothing when it's kept elsewhere.
     */
    private fun hebrew(name: String, train: Boolean): Set<String> = try {
        fun plain(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
        val mine = plain(name)
        if (mine.isEmpty() || name.any { it in 'א'..'ת' }) emptySet() else {
            val k = kav.kavClassLoader().loadClass("uk.noammm.kav.Loaded")
            val net = k.getMethod("getNet").invoke(k.getField("INSTANCE").get(null))!!
            val en = net.javaClass.getMethod("getNameEn").invoke(net) as Array<*>
            val he = net.javaClass.getMethod("getName").invoke(net) as Array<*>
            if (!train) en.indices.filter { (en[it] as String).let { e -> e.firstOrNull()?.equals(name[0], true) == true && plain(e) == mine } }.mapTo(LinkedHashSet()) { he[it] as String }
            else {
                // Few, and spelled one way on a train ticket and another in the timetable: the one that sounds most like it.
                val stations = ask(JSONObject().put("mode", 2).put("limit", 300)).orEmpty().mapTo(HashSet()) { it.he }
                he.indices.filter { he[it] in stations }.map { he[it] as String to Towns.alike(name, en[it] as String) }.filter { it.second >= .8 }.maxByOrNull { it.second }?.let { setOf(it.first) }.orEmpty()
            }
        }
    } catch (e: Throwable) { emptySet() }

    /**
     * A name as Kav shows it now, from its name in either language. Where one English name has several Hebrew ones, Kav picks
     * one, and so this asks Kav itself; when a later Kav has no such thing, its stops, when they agree. Null for a name that
     * isn't in the timetable: an address, or a place the rider named.
     */
    fun shown(name: String, hebrew: Boolean): String? = kavs(name, hebrew) ?: named(name, false).mapTo(HashSet()) { it.name }.singleOrNull()
    private fun kavs(name: String, hebrew: Boolean): String? = try {
        val k = kav.kavClassLoader().loadClass("uk.noammm.kav.Loaded")
        val net = k.getMethod("getNet").invoke(k.getField("INSTANCE").get(null))!!
        (net.javaClass.getMethod("shown", String::class.java, Boolean::class.javaPrimitiveType).invoke(net, name, !hebrew) as String).takeIf { it.isNotBlank() && it != name }
    } catch (e: Throwable) { null }

    /** Both ends of a ride by their names. Several towns have stops of the same name: the two closest together. */
    fun pair(from: String, to: String, train: Boolean): Pair<Place?, Place?> {
        val a = named(from, train)
        val b = named(to, train)
        val best = a.flatMap { p -> b.map { q -> Triple(p, q, Geo.metres(p.lat, p.lon, q.lat, q.lon)) } }
            .let { l -> l.filter { it.third > 250 }.ifEmpty { l } }.minByOrNull { it.third }
        // With only one end found, a name that several stops have isn't a place.
        fun one(l: List<Stop>, name: String) = if (name.isEmpty()) null
            else l.firstOrNull()?.takeIf { f -> l.all { Geo.metres(f.lat, f.lon, it.lat, it.lon) < 1_000 } }?.place() ?: Place(l.mapTo(HashSet()) { it.name }.singleOrNull() ?: name, 0.0, 0.0, 0)
        return (best?.first?.place() ?: one(a, from)) to (best?.second?.place() ?: one(b, to))
    }

    /** The ministry's stop of that number, where it is and in its town. Null when the timetable doesn't have it. */
    @Synchronized fun byCode(code: Int): Place? = ask(JSONObject().put("code", code).put("limit", 1))?.firstOrNull { it.code == code }?.place()

    /** The stop nearest a place, when it's close; otherwise the place by its town. */
    @Synchronized fun nearest(lat: Double, lon: Double): Place = places.getOrPut("%.4f,%.4f".format(java.util.Locale.US, lat, lon)) {
        val s = ask(JSONObject().put("near", JSONArray().put(lat).put(lon)).put("limit", 1))?.firstOrNull()
        if (s != null && Geo.metres(lat, lon, s.lat, s.lon) < 300) s.place() else Place("", lat, lon, town(0, lat, lon))
    }

    /** Every stop of a name, those close together as one. */
    fun all(name: String): List<Place> {
        val out = ArrayList<Stop>()
        for (s in named(name, false)) if (out.none { Geo.metres(it.lat, it.lon, s.lat, s.lon) < 400 }) out.add(s)
        return out.map { it.place() }
    }

    private val towns = HashMap<String, Int>()
    /** A town was asked for before Kav's timetable had loaded: the answer was only the nearest one. */
    @Volatile var early = false

    /**
     * The town of a place. A stop's is the one Kav's timetable says; any other place's is that of the stop nearest it, so a
     * home in Herzliya is in Herzliya though a kibbutz's middle is nearer. With no stop around, the nearest town.
     */
    fun town(code: Int, lat: Double, lon: Double): Int {
        val key = if (code > 0) "$code" else "%.3f,%.3f".format(java.util.Locale.US, lat, lon)
        synchronized(towns) { towns[key]?.let { return it } }
        val l = ask(JSONObject().apply { if (code > 0) put("code", code) else { if (!Geo.good(lat, lon)) return 0; put("near", JSONArray().put(lat).put(lon)) } }.put("limit", 1))
        if (l == null) { early = true; return Towns.near(lat, lon) }
        val s = l.firstOrNull()?.takeIf { code > 0 || Geo.metres(lat, lon, it.lat, it.lon) < 1_500 }
        return (s?.let(::town) ?: if (code > 0 && Geo.good(lat, lon)) town(0, lat, lon) else Towns.near(lat, lon)).also { synchronized(towns) { towns[key] = it } }
    }

    private val shown = HashMap<Int, String?>()
    /** A stop's name as Kav shows it now. Null when it can't say. */
    fun name(code: Int): String? = synchronized(shown) { if (code in shown) return shown[code]; ask(JSONObject().put("code", code).put("limit", 1))?.let { l -> l.firstOrNull()?.name.also { shown[code] = it } } }
    fun forget() { synchronized(shown) { shown.clear() }; synchronized(this) { names.clear(); places.clear() } }
}
