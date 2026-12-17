package yair.myjourneys

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The trips, on this phone only, in Kav's own private storage that Android never backs up (as Kav keeps its own ride
 * history). Four parts, each its own file, so one can be taken out whole:
 *
 *  - followed.jsonl: trips followed as they happened, a line each, added to as each ends
 *  - tickets.json: the rides copied from Kav's ride history, while the rider lets it
 *  - old.jsonl: past searches and a Timeline file's trips, which the rider added
 *  - state.json: the trip under way, trips the rider deleted, and small things remembered
 *  - way.json: the route of the trip under way, while there is one
 *
 * Read once and kept in memory. Safe from any thread.
 */
internal class Store(app: Context, private val log: (String) -> Unit) {
    private val dir = File(app.noBackupFilesDir, "yair.myjourneys")
    private val followedFile = File(dir, "followed.jsonl")
    private val ticketsFile = File(dir, "tickets.json")
    private val oldFile = File(dir, "old.jsonl")
    private val stateFile = File(dir, "state.json")
    private val wayFile = File(dir, "way.json")

    private var loaded = false
    private var followed = ArrayList<Trip>()
    private var tickets = ArrayList<Ticket>()
    private var ticketTrips: List<Trip> = emptyList()
    private var old = ArrayList<Trip>()
    private var state = JSONObject()
    private var merged: List<Trip>? = null
    /** Goes up with every change, so what was worked out from the trips is known to be old. */
    @Volatile var version = 0; private set
    private val listeners = LinkedHashSet<() -> Unit>()

    fun onChange(l: () -> Unit) = synchronized(listeners) { listeners.add(l); Unit }
    fun removeListener(l: () -> Unit) = synchronized(listeners) { listeners.remove(l); Unit }
    private fun changed() {
        merged = null
        version++
        synchronized(listeners) { listeners.toList() }.forEach { runCatching(it) }
    }

    @Synchronized private fun load() {
        if (loaded) return
        loaded = true
        dir.mkdirs()
        state = runCatching { JSONObject(stateFile.readText()) }.getOrDefault(JSONObject())
        followed = lines(followedFile)
        old = lines(oldFile)
        tickets = runCatching {
            val a = JSONObject(ticketsFile.readText()).getJSONArray("rides")
            (0 until a.length()).mapNotNullTo(ArrayList()) { Ticket.of(a.getJSONObject(it)) }
        }.getOrDefault(ArrayList())
        if (state.optInt("v") < 2) {
            // My Journeys from here on knows what it followed itself from what it was told about the past. Test builds added
            // every past search and ticket by themselves: those start over, for the rider to choose again.
            state.put("v", 2).put("since", nowS()).put("tickets", false).remove("deleted")
            tickets.clear(); ticketsFile.delete()
            if (old.removeAll { it.source == Source.SEARCH }) saveLines(oldFile, old)
            saveState()
        }
        rebuildTickets()
    }

    private fun lines(f: File): ArrayList<Trip> {
        val out = ArrayList<Trip>()
        val ids = HashSet<String>()
        var bad = 0
        if (f.exists()) runCatching {
            f.forEachLine { l ->
                if (l.isBlank()) return@forEachLine
                val t = runCatching { Trip.of(JSONObject(l)) }.getOrNull()
                if (t == null) bad++ else if (ids.add(t.id)) out += t
            }
        }.onFailure { log("${f.name} can't be read: ${it.javaClass.simpleName}") }
        if (bad > 0) log("${f.name}: $bad lines can't be read and are left out")
        return out
    }

    /** Written beside and moved into place, so a crash half way leaves the file as it was. */
    private fun write(f: File, text: String) {
        dir.mkdirs()
        val tmp = File(dir, f.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    private fun saveState() = write(stateFile, state.toString())
    private fun saveLines(f: File, l: List<Trip>) = write(f, l.joinToString("") { it.json().toString() + "\n" })

    /** Every trip that counts, oldest first. */
    @Synchronized fun trips(): List<Trip> {
        load()
        return merged ?: run {
            val gone = strings("deleted")
            // One journey known from several places counts once, as the one that knows it best.
            val sure = followed.filter { it.id !in gone }.toMutableList()
            for (t in ticketTrips + old.filter { it.source == Source.TIMELINE }) if (t.id !in gone && sure.none { same(it, t) }) sure += t
            val searched = old.filter { s -> s.source == Source.SEARCH && s.id !in gone && sure.none { it.dep in s.dep - 15 * 60..s.dep + 3 * 3600 } }
            (sure + searched).sortedBy { it.dep }.also { merged = it }
        }
    }

    /** A ticket trip that is the same journey as one followed: they overlap in time. */
    private fun same(a: Trip, b: Trip) = b.dep <= a.arr + SLACK_S && b.arr >= a.dep - SLACK_S

    @Synchronized fun add(t: Trip) {
        load()
        if (followed.any { it.id == t.id }) return
        followed.add(t)
        dir.mkdirs()
        followedFile.appendText(t.json().toString() + "\n")
        changed()
    }

    @Synchronized fun delete(t: Trip) {
        load()
        if (last()?.let { id(it) } == t.id) { state.getJSONObject("last").put("deleted", true); saveState() }
        when (t.source) {
            Source.FOLLOWED -> { followed.removeAll { it.id == t.id }; saveLines(followedFile, followed) }
            Source.SEARCH, Source.TIMELINE -> { old.removeAll { it.id == t.id }; saveLines(oldFile, old) }
            // Its rides are still in Kav's ride history and would come back, so it's remembered as deleted.
            Source.TICKETS -> { state.put("deleted", JSONArray(strings("deleted") + t.id)); saveState() }
        }
        changed()
    }

    private fun strings(key: String): Set<String> = state.optJSONArray(key)?.let { a -> (0 until a.length()).mapTo(HashSet()) { a.optString(it) } } ?: emptySet()

    // Old trips

    @Synchronized fun addOld(trips: List<Trip>): Int {
        load()
        val have = old.mapTo(HashSet()) { it.id }
        val new = trips.filter { have.add(it.id) }
        if (new.isEmpty()) return 0
        old.addAll(new)
        saveLines(oldFile, old)
        changed()
        return new.size
    }

    @Synchronized fun old(source: Source): List<Trip> { load(); return old.filter { it.source == source } }

    @Synchronized fun removeOld(source: Source) {
        load()
        if (old.removeAll { it.source == source }) { saveLines(oldFile, old); changed() }
    }

    /** When My Journeys came to this phone: what's before is the past, put together; what's after is followed. */
    val since: Long @Synchronized get() { load(); return state.optLong("since") }

    /** Whether the rider added the rides Kav's ride history has from before. */
    var useTickets: Boolean
        @Synchronized get() { load(); return state.optBoolean("tickets") }
        @Synchronized set(v) {
            load()
            state.put("tickets", v)
            if (!v) { state.remove("deleted"); tickets.clear(); ticketsFile.delete() }
            rebuildTickets()
            saveState()
            changed()
        }

    @Synchronized fun tickets(): List<Ticket> { load(); return tickets.toList() }
    @Synchronized fun ticketTrips(): List<Trip> { load(); return ticketTrips }

    /** Held while the tickets are read, changed and put back: two threads do. */
    val ticketsLock = Any()

    /** tell: whether the pages hear of it now. */
    @Synchronized fun setTickets(l: List<Ticket>, tell: Boolean = true) {
        load()
        if (!useTickets) return
        tickets = ArrayList(l)
        write(ticketsFile, JSONObject().put("rides", JSONArray(l.map { it.json() })).toString())
        if (tell) { rebuildTickets(); changed() }
    }

    private fun rebuildTickets() { ticketTrips = if (useTickets) OldTrips.fromTickets(tickets.filter { it.at < since }) else emptyList() }

    /** Says the trips again: their stops can be named now. */
    @Synchronized fun touch() = changed()

    /** Every kept place changed where it needs to be (a town that was wrong). */
    @Synchronized fun correct(place: (Place) -> Place) {
        load()
        followed = followed.mapTo(ArrayList()) { it.map(place) }
        old = old.mapTo(ArrayList()) { it.map(place) }
        tickets = tickets.mapTo(ArrayList()) { it.map(place) }
        saveLines(followedFile, followed); saveLines(oldFile, old)
        if (tickets.isNotEmpty()) write(ticketsFile, JSONObject().put("rides", JSONArray(tickets.map { it.json() })).toString())
        rebuildTickets()
        changed()
    }

    // The trip under way, and small things

    @Synchronized fun underWay(): JSONObject? { load(); return state.optJSONObject("now") }
    @Synchronized fun setUnderWay(o: JSONObject?) { load(); if (o == null) state.remove("now") else state.put("now", o); saveState() }

    /** The trip under way is over. untold: the same, kept in case it goes on after all; null when its end is known. */
    @Synchronized fun ended(untold: JSONObject?) {
        load()
        state.remove("now")
        if (untold == null) state.remove("last") else state.put("last", untold)
        saveState()
        wayFile.delete()
    }
    @Synchronized fun last(): JSONObject? { load(); return state.optJSONObject("last") }
    @Synchronized fun setLast(o: JSONObject?) { load(); if (o == null && !state.has("last")) return; if (o == null) state.remove("last") else state.put("last", o); saveState() }
    private fun id(o: JSONObject) = "trip:${o.optLong("began")}"

    /** A trip that was saved as over goes on: it's under way again, and saved anew when it ends. */
    @Synchronized fun reopen(o: JSONObject) {
        load()
        state.remove("last"); state.put("now", o); saveState()
        if (followed.removeAll { it.id == id(o) }) { saveLines(followedFile, followed); changed() }
    }

    /** The route of the trip under way, as Kav told it. */
    @Synchronized fun setWay(o: JSONObject) = write(wayFile, o.toString())
    @Synchronized fun way(): JSONObject? = runCatching { JSONObject(wayFile.readText()) }.getOrNull()

    @Synchronized fun flag(key: String): String { load(); return state.optString(key) }
    @Synchronized fun setFlag(key: String, v: String) { load(); if (state.optString(key) == v) return; state.put(key, v); saveState() }

    // All of it

    fun followed(): List<Trip> = synchronized(this) { load(); followed.toList() }

    /** Everything, as one text a later My Journeys can read back. */
    @Synchronized fun export(): String {
        load()
        return JSONObject().put("myJourneys", 1).put("trips", JSONArray(trips().map { it.json() })).toString()
    }

    /** Trips from a copy saved before: ticket trips come back as they were, as old ones. */
    @Synchronized fun restore(o: JSONObject): Int {
        load()
        val a = o.getJSONArray("trips")
        val have = trips()
        val ids = have.mapTo(HashSet()) { it.id }
        val new = (0 until a.length()).mapNotNull { runCatching { Trip.of(a.getJSONObject(it)) }.getOrNull() }
            .filter { t -> ids.add(t.id) && (t.source == Source.SEARCH || have.none { h -> h.source != Source.SEARCH && same(h, t) }) }
        if (new.isEmpty()) return 0
        followed.addAll(new.filter { it.source == Source.FOLLOWED || it.source == Source.TICKETS })
        old.addAll(new.filter { it.source == Source.SEARCH || it.source == Source.TIMELINE })
        saveLines(followedFile, followed); saveLines(oldFile, old)
        changed()
        return new.size
    }

    @Synchronized fun wipe() {
        load()
        followed.clear(); tickets.clear(); old.clear(); ticketTrips = emptyList()
        val keep = state.optJSONObject("now")
        val was = state
        state = JSONObject().put("tickets", false).apply { keep?.let { put("now", it) }; was.optJSONObject("last")?.let { put("last", it.put("deleted", true)) }; for (k in listOf("v", "since", "sound", "song", "seen", "follows", "told", "shut", "towns")) if (was.has(k)) put(k, was.get(k)) }
        listOf(followedFile, ticketsFile, oldFile).forEach { it.delete() }
        saveState()
        changed()
    }

    companion object { const val SLACK_S = 10 * 60L }
}
