package il.yair.weather

import kotlin.math.cos

/**
 * Israel's towns and villages (the Central Bureau of Statistics' list), so each stop has a town without asking anyone.
 * A stop's town is the one Kav's timetable gives it, as signs and people write it; a regional council, or no name at
 * all, gives the town nearest it. The same as in My Journeys.
 */
internal object Towns {
    private const val AIRPORT = "1748"
    class Town(val code: Int, val he: String, val en: String, val lat: Double, val lon: Double)

    private val all: List<Town> by lazy {
        (LocalityData.CHUNKS + CityNames.MORE).flatMap { it.split('\n') }.mapNotNull { row ->
            val f = row.split('|')
            if (f.size < 5) return@mapNotNull null
            // The list's industrial zones, campuses and regional council areas have no English name: they aren't towns, and a
            // stop in one belongs to the nearest real town. Israel's airport is a place of its own to everyone.
            if (f[0] == AIRPORT) return@mapNotNull Town(AIRPORT.toInt(), "נתב״ג", "Ben Gurion Airport", 32.0004, 34.8706)
            if (f[2].isBlank()) return@mapNotNull null
            val lat = f[3].toDoubleOrNull() ?: return@mapNotNull null
            val lon = f[4].toDoubleOrNull() ?: return@mapNotNull null
            Town(f[0].toIntOrNull() ?: return@mapNotNull null, f[1], f[2], lat, lon)
        }
    }
    private val byCode by lazy { all.associateBy { it.code } }
    private val byName by lazy {
        HashMap<String, Town>().apply { for (t in all) { putIfAbsent(plain(t.he), t); putIfAbsent(plain(t.en), t) } }
    }

    private val timetable by lazy { CityNames.NAMES.flatMap { it.split(' ') }.groupBy({ it.substringBefore('|') }, { it.substringAfter('|').toInt() }) }

    /** Names as Kav and the signs write them, where the list is more particular: הרצליה, not הרצלייה. */
    private val spelled by lazy { CityNames.HEBREW.lines().associate { it.substringBefore('|').toInt() to it.substringAfter('|') } }

    private val stations by lazy { CityNames.STATIONS.split(' ').associate { it.substringBefore('|').toInt() to it.substringAfter('|').toInt() } }
    /** The town a train station is in, by its stop number: the timetable gives stations none. 0 for any other stop. */
    fun ofStation(code: Int): Int = stations[code] ?: 0

    /** A name to compare by: its letters and digits alone. */
    fun plain(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    fun name(code: Int, hebrew: Boolean): String = byCode[code]?.let { t -> if (hebrew) spelled[code] ?: short(t.he) else short(t.en) }.orEmpty()

    /** "Tel Aviv - Yafo" is Tel Aviv to everyone who lives there; the list's capital Q and W are its own spelling. */
    private fun short(s: String) = when {
        s.startsWith("תל אביב") -> "תל אביב"
        s.startsWith("Tel Aviv") -> "Tel Aviv"
        s.startsWith("מודיעין-מכבים") -> "מודיעין"
        else -> USUAL[s] ?: s.replace("*", "").replace(Regex(" ?- ?(?=[A-Z])"), "-").replace(Regex("\\s*\\("), " (").replace("Newe ", "Neve ").replace("Bene ", "Bnei ").replace("Qiryat ", "Kiryat ").replace("Kefar ", "Kfar ").replace(Regex("^Bet "), "Beit ").replace("iyya", "iya").replace("Q", "K").replace("q", "k")
    }

    /** The list writes English names by a strict system; these are how signs and people write them. */
    private val USUAL = mapOf("Petah Tiqwa" to "Petah Tikva", "Ra'annana" to "Ra'anana", "Rishon LeZiyyon" to "Rishon LeZion", "Teverya" to "Tiberias", "Zefat" to "Safed",
        "Bene Beraq" to "Bnei Brak", "Elat" to "Eilat", "'Akko" to "Akko", "Akko" to "Akko", "Nazerat" to "Nazareth", "Nof HaGalil" to "Nof HaGalil",         "Modi'in-Makkabbim-Re'ut" to "Modi'in", "Giv'atayim" to "Givatayim", "Miqwe Yisra'el" to "Mikve Israel", "Rosh HaAyin" to "Rosh HaAyin", "Ma'ale Adummim" to "Ma'ale Adumim",
        "Sederot" to "Sderot", "Tire" to "Tira", "Giv'at Shemu'el" to "Givat Shmuel", "Ari'el" to "Ariel", "Qiryat Shemona" to "Kiryat Shmona", "Karmi'el" to "Karmiel", "El'ad" to "Elad",
        "Qiryat Mal'akhi" to "Kiryat Malakhi", "Arrabe" to "Arraba", "Kafar Qasem" to "Kafr Qasem", "Qalansawe" to "Qalansawe", "Shefar'am" to "Shfaram", "Tirat Karmel" to "Tirat Carmel",
        "Qiryat Atta" to "Kiryat Ata", "Qazrin" to "Katzrin", "Baqa Al-Gharbiyye" to "Baqa al-Gharbiyye", "Ganne Tiqwa" to "Ganei Tikva", "Mevasseret Ziyyon" to "Mevaseret Zion",
        "Qesaryya" to "Caesarea", "Bet Yannay" to "Beit Yanai", "Betar Illit" to "Beitar Illit", "Zippori" to "Tzipori", "Mughar" to "Maghar", "Nes Ziyyona" to "Ness Ziona")

    /**
     * The town Kav's timetable says a stop is in, by its name in either language. The timetable and the list spell many
     * towns differently (הרצליה and הרצלייה, Herzliya and Herzliyya), so it's the one that sounds most like it among the towns
     * around the stop. 0 when none does.
     */
    fun called(name: String, lat: Double, lon: Double): Int {
        if (name.isBlank()) return 0
        // Two places may share a name in letters alone: the nearer one.
        timetable[plain(name)]?.let { l -> return if (l.size == 1) l[0] else l.minByOrNull { c -> byCode[c]?.let { metres(lat, lon, it.lat, it.lon) } ?: Double.MAX_VALUE }!! }
        byName[plain(name)]?.let { if (!good(lat, lon) || metres(lat, lon, it.lat, it.lon) < AROUND_M) return it.code }
        if (!good(lat, lon)) return 0
        val mine = sound(name)
        return all.filter { metres(lat, lon, it.lat, it.lon) < AROUND_M }
            .map { t -> Triple(t, maxOf(like(mine, sound(t.he)), like(mine, sound(t.en))), metres(lat, lon, t.lat, t.lon)) }
            .filter { it.second >= .8 }.maxWithOrNull(compareBy<Triple<Town, Double, Double>> { it.second }.thenByDescending { it.third })?.first?.code ?: 0
    }
    /**
     * The town an IMS forecast place is, when it is one: by its name, and near that town. 0 for a park, a stream or a ruin
     * (Tel Dan, Yehiam Fortress), which keep IMS's own name. "Tel Aviv Coast" is Tel Aviv.
     */
    fun forPlace(c: IMS.City): Int = places.getOrPut(c.lid) {
        val code = if (c.nameEn.startsWith("Tel Aviv")) 5000 else timetable[plain(c.nameEn)]?.firstOrNull() ?: timetable[plain(c.nameHe)]?.firstOrNull()
            ?: byName[plain(c.nameHe)]?.code ?: byName[plain(c.nameEn)]?.code ?: called(c.nameEn, c.lat, c.lon)
        val t = byCode[code] ?: return@getOrPut 0
        if (metres(c.lat, c.lon, t.lat, t.lon) < 6_000) code else 0
    }
    private val places = java.util.concurrent.ConcurrentHashMap<Int, Int>()

    private const val AROUND_M = 25_000.0

    /** How a name sounds, with what its spellings differ in taken away. */
    private fun sound(s: String): String {
        var x = s.lowercase()
        for ((a, b) in if (x.any { it in 'א'..'ת' }) HEBREW else ENGLISH) x = x.replace(a, b)
        x = x.filter { it.isLetterOrDigit() }
        val out = StringBuilder()
        for (c in x) if (out.isEmpty() || out.last() != c) out.append(c)
        return out.toString()
    }
    private val HEBREW = listOf("קריית" to "קרית", "נצרת עילית" to "נוף הגליל", "יי" to "י", "וו" to "ו")
    private val ENGLISH = listOf("nazareth illit" to "nof hagalil", "tiberias" to "teverya", "safed" to "zefat", "nazareth" to "nazerat", "jerusalem" to "yerushalayim", "acre" to "akko",
        "tz" to "z", "ts" to "z", "ph" to "f", "kh" to "h", "ch" to "h", "ck" to "k", "q" to "k", "c" to "k", "w" to "v", "y" to "i", "j" to "i", "ee" to "i", "oo" to "u", "ei" to "e", "h " to " ", "th" to "t", "x" to "ks")

    /** 0 to 1: how alike two names sound, however they're spelled: Herzliya and Hertsliya. */
    fun alike(a: String, b: String) = like(sound(a), sound(b))

    /** 0 to 1: how much of one is the other. */
    private fun like(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        // "Modi'in Maccabim Re'ut" and "Modi'in", "Tel Aviv Yafo" and "Tel Aviv".
        if (minOf(a.length, b.length) >= 5 && (a.startsWith(b) || b.startsWith(a))) return .9
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val next = IntArray(b.length + 1); next[0] = i
            for (j in 1..b.length) next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            row = next
        }
        return 1.0 - row[b.length].toDouble() / maxOf(a.length, b.length)
    }

    /** The nearest town to a place, 0 when none is within 8 km (at sea, or abroad). */
    fun near(lat: Double, lon: Double): Int {
        if (!good(lat, lon)) return 0
        val k = cos(Math.toRadians(lat))
        val t = all.minByOrNull { val a = it.lat - lat; val b = (it.lon - lon) * k; a * a + b * b } ?: return 0
        return if (metres(lat, lon, t.lat, t.lon) < 8_000) t.code else 0
    }

    private fun good(lat: Double, lon: Double) = lat in 29.0..34.0 && lon in 33.5..36.5

    fun metres(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dy = (lat2 - lat1) * 111_200
        val dx = (lon2 - lon1) * 111_200 * cos(Math.toRadians((lat1 + lat2) / 2))
        return Math.sqrt(dx * dx + dy * dy)
    }
}
