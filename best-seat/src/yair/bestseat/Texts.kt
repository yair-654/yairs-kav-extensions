package yair.bestseat

/**
 * Every word the extension shows, in Kav's language. Settings' own words (labels and options) are in the manifest, where
 * Kav draws them.
 */
internal class Texts(private val he: Boolean) {
    companion object {
        /** A stop's name inside a sentence: kept apart from the sentence's direction, so a Hebrew name in English (or the
         *  other way round) shows in the right order; and cut when it's very long. */
        fun isolate(name: String): String {
            val n = name.trim().let { if (it.length > 28) it.take(27).trimEnd() + "…" else it }
            return "⁨$n⁩"
        }
    }

    val name = if (he) "המקום הנכון" else "Best Seat"

    // The line in navigation's cards

    private fun sideWord(s: Side) = when (s) {
        Side.LEFT -> if (he) "שמאל" else "left"
        Side.RIGHT -> if (he) "ימין" else "right"
    }

    private fun what(want: Want) = when (want) {
        Want.SHADE -> if (he) "צל" else "Shade"
        Want.SUN -> if (he) "שמש" else "Sun"
    }

    fun line(answer: Answer, want: Want): String? = when (answer) {
        is Answer.Nothing -> null
        Answer.BothShade -> if (he) "צל בשני הצדדים" else "Shade on both sides"
        Answer.BothSun -> if (he) "שמש בשני הצדדים, בערך באותה מידה" else "Sun on both sides, about the same"
        is Answer.OneSide -> {
            // The whole ride says nothing more; only a ride that's partly the other way says "most of the way".
            val how = if (answer.allTheWay) "" else if (he) " · רוב הדרך" else " · most of the way"
            if (he) "${what(want)}: צד ${sideWord(answer.side)}, בכיוון הנסיעה$how"
            else "${what(want)}: ${sideWord(answer.side)} side, facing forward$how"
        }
        is Answer.Split -> {
            val stop = isolate(answer.stop)
            if (he) "${what(want)}: ${sideWord(answer.first)} עד $stop, ואז ${sideWord(answer.then)}, בכיוון הנסיעה"
            else "${what(want)}: ${sideWord(answer.first)} until $stop, then ${sideWord(answer.then)}, facing forward"
        }
    }

    // The notification

    val channel = if (he) "לפני העלייה" else "Before boarding"

    /** What's almost here, by the ride's kind (its GTFS route type) and line number. */
    fun arriving(mode: Int, line: String): String = when (mode) {
        2 -> if (he) "הרכבת שלכם כמעט כאן." else "Your train is almost here."
        0, 1, 12 -> if (he) "הרכבת הקלה כמעט כאן." else "Your light rail is almost here."
        715 -> if (he) "הנסיעה שלכם כמעט כאן." else "Your ride is almost here."
        else -> if (line.isBlank()) { if (he) "האוטובוס שלכם כמעט כאן." else "Your bus is almost here." }
        else { if (he) "קו ${Texts.isolate(line)} כמעט כאן." else "Bus ${Texts.isolate(line)} is almost here." }
    }

    /** During a ride that switches sides, a minute before the stop to move at. */
    fun switchNotice(split: Answer.Split, want: Want): String {
        val stop = isolate(split.stop)
        val side = sideWord(split.then)
        return if (he) "התחנה הבאה $stop: כדאי לעבור לצד $side כדי להיות ${if (want == Want.SHADE) "בצל" else "בשמש"}."
        else "Next stop $stop: move to the $side side for ${if (want == Want.SHADE) "shade" else "sun"}."
    }

    // How it works, under the settings

    val howHeader = if (he) "איך זה עובד" else "How it works"

    val how: List<String> = if (he) listOf(
        "הוא עוקב אחרי מסלול האוטובוס ואחרי מיקום השמש לאורך הדרך, ומוצא איזה צד מקבל את השמש.",
        "מחושב בטלפון, בלי המיקום שלכם. מניח שמיים בהירים; לא רואה בניינים, עצים או וילונות.",
        "ימין ושמאל: בכיוון הנסיעה. צל בקיץ, שמש בחורף: שמש מדצמבר עד פברואר.",
        "אין שורה בלילה, בכרמלית, או כשרוב הנסיעה מתחת לאדמה.",
        "הכי טוב עם המסלולים של Kav; עם מתכננים אחרים הוא עלול להיות פחות מדויק או לא להציג כלום.",
        "ההתראות (לפני העלייה, וכשצריך לעבור צד בנסיעה) צריכות את ההרשאה \"מעקב אחרי הנסיעות שלכם\".",
    ) else listOf(
        "It follows the bus's route and where the sun will be along the way, and finds which side gets the sun.",
        "Worked out on your phone, without your location. Assumes a clear sky; can't see buildings, trees or curtains.",
        "Left and right: facing forward. Summer shade, winter sun: sun from December to February.",
        "No line at night, on the Carmelit, or mostly underground.",
        "Best with Kav's own routes; with other planners it may be less accurate or show nothing.",
        "Notifications (before boarding, and when a ride switches sides) need the \"Follow your trips\" permission.",
    )
}
