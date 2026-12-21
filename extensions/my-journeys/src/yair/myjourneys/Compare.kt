package yair.myjourneys

import java.util.Locale
import kotlin.math.roundToInt

/**
 * What a distance is like, in trips people know: the pair of places closest to it, never one the rider rode between in
 * that time, and another one each month when a few fit. As the crow flies, worked out from the map.
 */
internal object Compare {
    private class P(val lat: Double, val lon: Double, val en: String, val he: String)

    private val JERUSALEM = P(31.778, 35.220, "Jerusalem", "ירושלים")
    private val TEL_AVIV = P(32.080, 34.780, "Tel Aviv", "תל אביב")
    private val HAIFA = P(32.794, 34.990, "Haifa", "חיפה")
    private val BEER_SHEVA = P(31.252, 34.791, "Be'er Sheva", "באר שבע")
    private val EILAT = P(29.557, 34.952, "Eilat", "אילת")
    private val METULA = P(33.279, 35.579, "Metula", "מטולה")
    private val TIBERIAS = P(32.795, 35.531, "Tiberias", "טבריה")
    private val DEAD_SEA = P(31.200, 35.362, "the Dead Sea", "ים המלח")
    private val MASADA = P(31.316, 35.354, "Masada", "מצדה")
    private val HEBRON = P(31.531, 35.095, "Hebron", "חברון")
    private val ARIEL = P(32.106, 35.185, "Ariel", "אריאל")
    private val MAALE_ADUMIM = P(31.777, 35.298, "Ma'ale Adumim", "מעלה אדומים")
    private val ROSH_HANIKRA = P(33.093, 35.105, "Rosh HaNikra", "ראש הנקרה")
    private val CAESAREA = P(32.500, 34.892, "Caesarea", "קיסריה")
    private val MITZPE_RAMON = P(30.610, 34.801, "Mitzpe Ramon", "מצפה רמון")
    private val HERMON = P(33.310, 35.770, "Mount Hermon", "החרמון")
    private val AIRPORT = P(32.005, 34.885, "Ben Gurion Airport", "נתב״ג")
    private val AKKO = P(32.927, 35.083, "Akko", "עכו")
    private val BEIT_SHEMESH = P(31.747, 34.988, "Beit Shemesh", "בית שמש")
    private val NETANYA = P(32.330, 34.857, "Netanya", "נתניה")
    private val KIRYAT_SHMONA = P(33.208, 35.570, "Kiryat Shmona", "קריית שמונה")

    private val CYPRUS = P(34.916, 33.630, "Cyprus", "קפריסין")
    private val ATHENS = P(37.98, 23.73, "Athens", "אתונה")
    private val ISTANBUL = P(41.01, 28.98, "Istanbul", "איסטנבול")
    private val ROME = P(41.90, 12.50, "Rome", "רומא")
    private val BERLIN = P(52.52, 13.40, "Berlin", "ברלין")
    private val LONDON = P(51.51, -0.13, "London", "לונדון")
    private val NEW_YORK = P(40.71, -74.01, "New York", "ניו יורק")
    private val TOKYO = P(35.68, 139.69, "Tokyo", "טוקיו")
    private val SYDNEY = P(-33.87, 151.21, "Sydney", "סידני")
    private val PARIS = P(48.86, 2.35, "Paris", "פריז")
    private val WASHINGTON = P(38.91, -77.04, "Washington", "וושינגטון")
    private val AMSTERDAM = P(52.37, 4.90, "Amsterdam", "אמסטרדם")
    private val LOS_ANGELES = P(34.05, -118.24, "Los Angeles", "לוס אנג'לס")
    private val BOSTON = P(42.36, -71.06, "Boston", "בוסטון")
    private val SAN_FRANCISCO = P(37.77, -122.42, "San Francisco", "סן פרנסיסקו")
    private val BRUSSELS = P(50.85, 4.35, "Brussels", "בריסל")
    private val VIENNA = P(48.21, 16.37, "Vienna", "וינה")
    private val BUDAPEST = P(47.50, 19.04, "Budapest", "בודפשט")
    private val PRAGUE = P(50.08, 14.44, "Prague", "פראג")
    private val FLORENCE = P(43.77, 11.26, "Florence", "פירנצה")
    private val DUBAI = P(25.20, 55.27, "Dubai", "דובאי")
    private val ABU_DHABI = P(24.45, 54.38, "Abu Dhabi", "אבו דאבי")
    private val OSAKA = P(34.69, 135.50, "Osaka", "אוסקה")
    private val EDINBURGH = P(55.95, -3.19, "Edinburgh", "אדינבורו")
    private val MADRID = P(40.42, -3.70, "Madrid", "מדריד")
    private val BARCELONA = P(41.39, 2.17, "Barcelona", "ברצלונה")
    private val MUNICH = P(48.14, 11.58, "Munich", "מינכן")
    private val THESSALONIKI = P(40.64, 22.94, "Thessaloniki", "סלוניקי")
    private val MELBOURNE = P(-37.81, 144.96, "Melbourne", "מלבורן")
    private val MOSCOW = P(55.76, 37.62, "Moscow", "מוסקבה")

    private val PAIRS: List<Pair<P, P>> = listOf(
        // In Israel
        JERUSALEM to MAALE_ADUMIM, TEL_AVIV to AIRPORT, HAIFA to AKKO, JERUSALEM to BEIT_SHEMESH, JERUSALEM to HEBRON, TEL_AVIV to NETANYA, TEL_AVIV to ARIEL, HAIFA to ROSH_HANIKRA, TEL_AVIV to CAESAREA,
        JERUSALEM to DEAD_SEA, JERUSALEM to MASADA, TIBERIAS to HERMON, BEER_SHEVA to MITZPE_RAMON, TEL_AVIV to HAIFA,
        TEL_AVIV to BEER_SHEVA, MITZPE_RAMON to EILAT, JERUSALEM to TIBERIAS, JERUSALEM to KIRYAT_SHMONA, TEL_AVIV to HERMON,
        JERUSALEM to EILAT, HAIFA to EILAT, METULA to EILAT,
        // From Jerusalem
        JERUSALEM to CYPRUS, JERUSALEM to ISTANBUL, JERUSALEM to ATHENS, JERUSALEM to ROME, JERUSALEM to BERLIN, JERUSALEM to LONDON,
        JERUSALEM to NEW_YORK, JERUSALEM to TOKYO, JERUSALEM to SYDNEY,
        // Elsewhere
        NEW_YORK to BOSTON, LOS_ANGELES to SAN_FRANCISCO, AMSTERDAM to BRUSSELS, VIENNA to BUDAPEST, PRAGUE to VIENNA, ROME to FLORENCE,
        DUBAI to ABU_DHABI, TOKYO to OSAKA, LONDON to PARIS, NEW_YORK to WASHINGTON, PARIS to AMSTERDAM, LONDON to EDINBURGH,
        MADRID to BARCELONA, BERLIN to MUNICH, ATHENS to THESSALONIKI, SYDNEY to MELBOURNE, PARIS to BARCELONA, PARIS to ROME,
        LONDON to ROME, MADRID to MOSCOW, NEW_YORK to LOS_ANGELES, LONDON to NEW_YORK, TOKYO to SYDNEY,
    )

    private const val WORLD = 40_075_000.0
    private const val MOON = 384_400_000.0
    /** A rider's trip's ends this near a place are at it. */
    private const val NEAR_M = 15_000.0

    private fun d(a: P, b: P) = Geo.metres(a.lat, a.lon, b.lat, b.lon)

    /**
     * m: the metres to compare. ever: the "All" view, where the Moon can come up. seed: changes the pick when a few fit,
     * the same for the same month. rode: the trips of that time, whose own pairs of places are never used.
     */
    fun like(t: Texts, m: Long, ever: Boolean, seed: Int, rode: List<Trip>): String? {
        fun times(x: Double) = if (x >= 10) t.num(x.roundToInt()) else String.format(Locale.US, "%.1f", x).removeSuffix(".0")
        if (ever && m >= 19_000_000) return (m / MOON * 100).roundToInt().let { t.t("That's $it% of the way to the Moon", "זה $it% מהדרך לירח") }
        if (m >= WORLD * .5) return times(m / WORLD).let { t.t("That's $it times around the world", "זה $it פעמים סביב העולם") }
        fun at(p: Place, x: P) = p.located && Geo.metres(p.lat, p.lon, x.lat, x.lon) <= NEAR_M
        val ends = rode.flatMap { x -> listOf(x.from to x.to) + x.rides.map { it.from to it.to } }
        fun ridden(a: P, b: P) = ends.any { (f, g) -> at(f, a) && at(g, b) || at(f, b) && at(g, a) }
        val open = PAIRS.map { it to d(it.first, it.second) }.filter { (p, km) -> km <= m && !ridden(p.first, p.second) }
        // The fitting ones: the distance is that trip to 1.5 times it. With none, the longest that's shorter.
        val fit = open.filter { m <= it.second * 1.5 }.sortedBy { it.second }
        val (pair, km) = if (fit.isNotEmpty()) fit[Math.floorMod(seed, fit.size)] else open.maxByOrNull { it.second } ?: return null
        val n = times(m / km)
        val (a, b) = pair
        return if (n == "1") t.t("That's ${a.en} to ${b.en}", "זה מ${a.he} עד ${b.he}") else t.t("That's ${a.en} to ${b.en}, $n times", "זה מ${a.he} עד ${b.he}, $n פעמים")
    }

    /** For a recap or a screen of one period. */
    fun like(t: Texts, s: Stats): String? =
        like(t, s.metres, s.period.kind == Period.Kind.ALL, s.period.start.year * 12 + s.period.start.monthValue, s.trips)
}
