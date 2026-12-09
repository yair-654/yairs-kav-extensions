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

    // The line in navigation's cards, and the notifications

    private fun sideWord(s: Side) = when (s) {
        Side.LEFT -> if (he) "שמאל" else "left"
        Side.RIGHT -> if (he) "ימין" else "right"
    }

    /** "for shade" / "כדי להיות בצל". */
    private fun goal(want: Want) = when (want) {
        Want.SHADE -> if (he) "כדי להיות בצל" else "for shade"
        Want.SUN -> if (he) "כדי להיות בשמש" else "for sun"
    }

    /** The vehicle's own side, by the ride's kind (its GTFS route type): "the bus's" / "של האוטובוס". */
    private fun of(mode: Int) = when (mode) {
        2 -> if (he) "של הרכבת" else "the train's"
        0, 1, 12 -> if (he) "של הרכבת הקלה" else "the light rail's"
        711 -> if (he) "של השאטל" else "the shuttle's"
        715 -> if (he) "של מונית השירות" else "the share taxi's"
        else -> if (he) "של האוטובוס" else "the bus's"
    }

    /** "left side of the bus" in Hebrew, "the bus's left side" in English. */
    private fun sideOf(s: Side, mode: Int) = if (he) "בצד ${sideWord(s)} ${of(mode)}" else "${of(mode)} ${sideWord(s)} side"

    private fun most(answer: Answer.OneSide) = if (answer.allTheWay) "" else if (he) " · רוב הדרך" else " · most of the way"

    private fun stop(name: String) = if (he) "התחנה ${isolate(name)}" else "the stop ${isolate(name)}"

    fun line(answer: Answer, want: Want, mode: Int): String? = when (answer) {
        is Answer.Nothing -> null
        Answer.BothShade -> if (he) "צל בשני הצדדים, אפשר לשבת בכל צד" else "Shade on both sides, sit anywhere"
        Answer.BothSun -> if (he) "שמש בשני הצדדים, בערך באותה מידה" else "Sun on both sides, about the same"
        is Answer.OneSide ->
            if (he) "שבו ${sideOf(answer.side, mode)} ${goal(want)}${most(answer)}"
            else "Sit on ${sideOf(answer.side, mode)} ${goal(want)}${most(answer)}"
        is Answer.Split ->
            if (he) "שבו ${sideOf(answer.first, mode)} ${goal(want)} עד ${stop(answer.stop)}, ואז בצד ${sideWord(answer.then)}"
            else "Sit on ${sideOf(answer.first, mode)} ${goal(want)} until ${stop(answer.stop)}, then the ${sideWord(answer.then)} side"
    }

    val channel = if (he) "איפה לשבת" else "Where to sit"

    /** "On bus 501" / "באוטובוס 501", by the ride's kind and line number. */
    private fun on(mode: Int, line: String) = when (mode) {
        2 -> if (he) "ברכבת" else "On the train"
        0, 1, 12 -> if (he) "ברכבת הקלה" else "On the light rail"
        715 -> if (he) "במונית השירות" else "On the share taxi"
        711 -> if (line.isBlank()) { if (he) "בשאטל" else "On the shuttle" } else { if (he) "בשאטל ${isolate(line)}" else "On shuttle ${isolate(line)}" }
        else -> if (line.isBlank()) { if (he) "באוטובוס" else "On the bus" } else { if (he) "באוטובוס ${isolate(line)}" else "On bus ${isolate(line)}" }
    }

    /** As the ride nears the stop: "On bus 501, sit on the left side for shade." */
    fun near(answer: Answer, want: Want, mode: Int, line: String): String? {
        val on = on(mode, line)
        return when (answer) {
            is Answer.Nothing -> null
            Answer.BothShade -> if (he) "$on: צל בשני הצדדים, אפשר לשבת בכל צד." else "$on: shade on both sides, sit anywhere."
            Answer.BothSun -> if (he) "$on: שמש בשני הצדדים, בערך באותה מידה." else "$on: sun on both sides, about the same."
            is Answer.OneSide -> {
                val how = if (answer.allTheWay) "" else if (he) ", רוב הדרך" else ", most of the way"
                if (he) "$on, שבו בצד ${sideWord(answer.side)} ${goal(want)}$how." else "$on, sit on the ${sideWord(answer.side)} side ${goal(want)}$how."
            }
            is Answer.Split ->
                if (he) "$on, שבו בצד ${sideWord(answer.first)} ${goal(want)} עד ${stop(answer.stop)}, ואז בצד ${sideWord(answer.then)}."
                else "$on, sit on the ${sideWord(answer.first)} side ${goal(want)} until ${stop(answer.stop)}, then the ${sideWord(answer.then)} side."
        }
    }

    /** During a ride that switches sides, a minute before the stop to move at. */
    fun switchNotice(split: Answer.Split, want: Want, mode: Int): String {
        val stop = isolate(split.stop)
        return if (he) "התחנה הבאה $stop: כדאי לעבור לצד ${sideWord(split.then)} ${of(mode)} ${goal(want)}."
        else "Next stop $stop: move to ${of(mode)} ${sideWord(split.then)} side ${goal(want)}."
    }

    // Under the settings: what the notifications need, while something is off. Kav's switch by its own name.

    val needsHeader = if (he) "כדי שהכול יעבוד" else "To make everything work"
    val followTitle = if (he) "מעקב אחרי הנסיעות שלכם" else "Follow your trips"
    val followText = if (he) "נדרש כדי לשלוח את ההתראות." else "Needed to send the notifications."

    // How it works: one row each, with one of Kav's icons, a title and a short line.

    val howHeader = if (he) "איך זה עובד" else "How it works"

    val how: List<Triple<String, String, String>> = if (he) listOf(
        Triple("bus", "איזה צד", "עוקב אחרי מסלול הנסיעה ואחרי מיקום השמש לאורכו, ומוצא איזה צד מקבל את השמש."),
        Triple("info", "ימין ושמאל", "הצדדים של האוטובוס עצמו, לא משנה לאן המושב פונה."),
        Triple("calendar", "צל בקיץ, שמש בחורף", "החורף הוא מדצמבר עד פברואר."),
        Triple("clock", "התראות", "כשהאוטובוס מתקרב לתחנה, ודקה לפני התחנה שבה עוברים צד. כל התראה נעלמת מעצמה אחרי 5 דקות."),
        Triple("pin", "פרטי", "מחושב בטלפון, בלי המיקום שלכם."),
        Triple("warning", "מתי אין שורה", "בלילה, בכרמלית, או כשרוב הנסיעה מתחת לאדמה."),
        Triple("star", "טוב לדעת", "מניח שמיים בהירים, ולא רואה בניינים, עצים או וילונות. הכי טוב עם המסלולים של Kav; מתכננים אחרים עלולים להיות פחות מדויקים."),
    ) else listOf(
        Triple("bus", "Which side", "Follows the ride's road and where the sun will be along it, and finds which side gets the sun."),
        Triple("info", "Left and right", "The bus's own sides, whichever way your seat faces."),
        Triple("calendar", "Summer shade, winter sun", "Winter is December to February."),
        Triple("clock", "Notifications", "As your bus nears the stop, and a minute before the stop where you switch sides. Each goes away by itself after 5 minutes."),
        Triple("pin", "Private", "Worked out on your phone, without your location."),
        Triple("warning", "When there's no line", "At night, on the Carmelit, or when most of the ride is underground."),
        Triple("star", "Good to know", "Assumes a clear sky, and can't see buildings, trees or curtains. Best with Kav's own routes; other planners may be less accurate."),
    )
}
