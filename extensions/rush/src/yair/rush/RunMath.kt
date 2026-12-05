package yair.rush

/**
 * Whether a jog or a run still makes a bus, and which. Plain Kotlin with no Android or Kav in it, so it can be tested
 * on its own.
 *
 * A run's time is its distance at the rider's speed, plus time to get going (standing up, getting off a bus) and time
 * for the crossings on the way, counted from the walk's turns. A station on the way counts as the distance its own time
 * inside (Kav's, from its entrance to its platforms) is at Kav's usual walking pace, run like the rest: Navon's 11
 * minutes are a long way, HaShalom's 2 a short one. It never goes past the speeds and distances the rider set.
 *
 * A walk, at a transfer, is at the rider's own pace in Kav and needs their own time at the stop to spare.
 */
object RunMath {
    enum class Kind { WALK, JOG, RUN }

    class Speeds(val jogKmh: Double, val jogMetres: Int, val runKmh: Double, val runMetres: Int)

    /** How to make the bus: walk, jog or run, how long it takes in seconds, and how many seconds are left at the stop. */
    class Choice(val kind: Kind, val seconds: Int, val spare: Int) {
        val tight get() = kind != Kind.WALK && spare < TIGHT_S
        /** How hard it is: a jog, a run, a tight jog, a tight run. */
        val effort get() = effort(kind, tight)
    }

    fun effort(kind: Kind, tight: Boolean) =
        if (kind == Kind.WALK) -1 else (if (tight) 2 else 0) + (if (kind == Kind.RUN) 1 else 0)

    /** Kav's usual walking pace, at which a station's own time inside it is counted as distance. */
    const val STATION_PACE_MS = 1.33

    /** A walk's distance for running it: its metres outside stations, and each station's time inside as distance. */
    fun effective(outsideMetres: Int, insideSeconds: Int): Int =
        outsideMetres + Math.round(insideSeconds * STATION_PACE_MS).toInt()

    /** Kav's walking paces (its planner's settings' first letter: slow, usual, fast), in metres a second. */
    fun pace(letter: Char): Double = when (letter) { 's' -> 1.0; 'f' -> FAST_WALK_MS; else -> 1.33 }

    /** Kav's time at the stop (its planner's settings' last letter: tight, usual, relaxed), in seconds to spare. */
    fun slack(letter: Char): Int = when (letter) { 't' -> 30; 'r' -> 90; else -> 60 }

    /**
     * Walking to a bus leaving at [board] from [from]: [outsideMetres] at the rider's [paceMs], each station's own
     * [insideSeconds] as they are, and [startS] to get going. Null unless it leaves [slackS] to spare.
     */
    fun walk(outsideMetres: Int, insideSeconds: Int, from: Long, board: Long, paceMs: Double, slackS: Int, startS: Int): Choice? {
        val t = startS + insideSeconds + Math.ceil(outsideMetres / paceMs).toInt()
        val spare = (board - from - t).toInt()
        return if (spare >= slackS) Choice(Kind.WALK, t, spare) else null
    }

    /** Getting going from where a search starts. */
    const val START_S = 20

    /** Getting off a bus and going. */
    const val OFF_BUS_S = 25

    /** Each crossing on the way, at most [CROSSINGS_MAX] of them. */
    const val CROSSING_S = 10
    const val CROSSINGS_MAX = 4

    /** Less than this to spare is tight; less than [MIN_SPARE_S] is never offered. */
    const val TIGHT_S = 60
    const val MIN_SPARE_S = 20

    /** Kav's planner's fast walking pace, the fastest it plans. */
    const val FAST_WALK_MS = 1.6

    /** A little more look-back than the run itself gains, so the bus just out of reach is among the planner's routes. */
    const val LOOKBACK_EXTRA_S = 30L

    /** No run this short. */
    const val MIN_METRES = 30

    /** Running is always at least this much faster than jogging, whatever the settings say. */
    const val RUN_OVER_JOG_KMH = 0.5

    /** Seconds to cover [metres] at [kmh], with [crossings] crossings and [startS] to get going. */
    fun seconds(metres: Int, kmh: Double, crossings: Int, startS: Int): Int =
        startS + minOf(crossings, CROSSINGS_MAX) * CROSSING_S + Math.ceil(metres / (kmh / 3.6)).toInt()

    /**
     * How to make a bus leaving at [board] (seconds since 1970) after [metres] on foot (as [effective] counts them) with
     * [crossings] crossings, setting out at [from]. A jog whenever a jog is enough (a bus a fast walk makes too, since Kav didn't offer it), a run only
     * when it isn't, and a tight one only when [tightOk]. Null when none makes it.
     */
    fun choose(metres: Int, crossings: Int, from: Long, board: Long, speeds: Speeds, tightOk: Boolean, startS: Int): Choice? {
        if (metres < MIN_METRES) return null
        val window = board - from
        val runKmh = maxOf(speeds.runKmh, speeds.jogKmh + RUN_OVER_JOG_KMH)
        val options = listOf(Kind.JOG to (speeds.jogKmh to speeds.jogMetres), Kind.RUN to (runKmh to speeds.runMetres))
            .filter { (_, s) -> metres <= s.second }
            .map { (kind, s) -> val t = seconds(metres, s.first, crossings, startS); Choice(kind, t, (window - t).toInt()) }
            .filter { it.spare >= MIN_SPARE_S }
        return options.firstOrNull { !it.tight } ?: if (tightOk) options.firstOrNull() else null
    }

    /**
     * How far back to ask Kav's planner for routes for a jog or a run at [kmh] up to [metres]: what it gains over Kav's
     * fast walk at its longest, and a little more.
     */
    fun lookback(kmh: Double, metres: Int): Long =
        Math.ceil(metres / FAST_WALK_MS - metres / (kmh / 3.6)).toLong().coerceAtLeast(0) + LOOKBACK_EXTRA_S

    /**
     * Crossings on a walk from its turns' directions (OpenTripPlanner's); without turns, one for each 200 m. Going on
     * straight isn't one, nor anything inside a station (its own time counts that).
     */
    fun crossings(ways: List<String>, metres: Int): Int =
        if (ways.isEmpty()) minOf(CROSSINGS_MAX, (metres + 199) / 200)
        else ways.count { it !in NOT_CROSSINGS }.coerceAtMost(CROSSINGS_MAX)

    private val NOT_CROSSINGS = setOf("DEPART", "CONTINUE", "ELEVATOR", "ENTER_STATION", "EXIT_STATION", "FOLLOW_SIGNS")

    /** [total] seconds shared out over walks of these lengths, the getting going on the first. */
    fun share(total: Int, metres: List<Int>, startS: Int): List<Long> {
        if (metres.isEmpty()) return emptyList()
        val moving = (total - startS).coerceAtLeast(0)
        val all = metres.sum().coerceAtLeast(1)
        val parts = metres.map { (moving.toLong() * it / all) }.toMutableList()
        parts[parts.lastIndex] += moving - parts.sum()
        parts[0] += startS.toLong()
        return parts
    }
}
