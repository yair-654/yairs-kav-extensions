package yair.rush

import kav.kavapp.api.Kav
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Everything Rush says, in English and Hebrew, in Kav's language at the moment it's said. */
internal class Texts(private val kav: Kav) {
    private val he get() = kav.locale() == "he"
    private fun t(en: String, he: String) = if (this.he) he else en

    private fun kind(k: RunMath.Kind) = when (k) {
        RunMath.Kind.WALK -> t("Walk", "הליכה")
        RunMath.Kind.JOG -> t("Jog", "ריצה קלה")
        RunMath.Kind.RUN -> t("Run", "ריצה")
    }

    fun distance(metres: Int): String =
        if (metres >= 1000) {
            val km = String.format(Locale.US, "%.1f", metres / 1000.0).removeSuffix(".0")
            t("$km km", "$km ק״מ")
        } else t("$metres m", "$metres מ׳")

    fun minutes(seconds: Int): String {
        val m = maxOf(1, (seconds + 59) / 60)
        return t("$m min", "$m דק׳")
    }

    /** How long the rider has at the stop: "40 s to spare", "1 min to spare". */
    fun spare(spare: Int): String = when {
        spare < 60 -> t("$spare s to spare", "נשארו $spare שנ׳")
        spare < 120 -> t("1 min to spare", "נשארה דקה")
        else -> (spare / 60).let { t("$it min to spare", "נשארו $it דק׳") }
    }

    fun chip(savesSeconds: Long) = (savesSeconds / 60).let { t("Rush · Saves $it min", "ממהר · חוסך $it דק׳") }

    /** A run on a route card and a trip's page, with the time to spare as it is now: "Run 350 m · 2 min · 1 min to spare". */
    fun runLine(r: Runs.Run, spare: Int) = "${kind(r.kind)} ${distance(r.metres)} · ${minutes(r.seconds)} · ${spare(spare)}"

    /** Over the walk's card in the step-by-step guide, with the time to spare as it is now: "Run · 1 min to spare · Watch your way". */
    fun guideLine(r: Runs.Run, spare: Int) = "${kind(r.kind)} · ${spare(spare)} · ${t("Watch your way", "שימו לב לדרך")}"

    /**
     * A transfer offer's title, a question: "Rush: catch line 33 at 17:02 when you get off?", or for a walk "Rush: walk to
     * line 33 at 17:02 when you get off?".
     */
    fun offerTitle(kind: RunMath.Kind, line: String, at: Long): String {
        val time = clock(at)
        return when {
            kind == RunMath.Kind.WALK && line.isEmpty() ->
                t("Rush: walk to an earlier connection when you get off?", "ממהר: ללכת לחיבור מוקדם יותר כשתרדו?")
            kind == RunMath.Kind.WALK -> t("Rush: walk to line $line at $time when you get off?", "ממהר: ללכת לקו $line ב־$time כשתרדו?")
            line.isEmpty() -> t("Rush: catch an earlier connection when you get off?", "ממהר: לתפוס חיבור מוקדם יותר כשתרדו?")
            else -> t("Rush: catch line $line at $time when you get off?", "ממהר: לתפוס את קו $line ב־$time כשתרדו?")
        }
    }

    /**
     * A transfer offer's body: "Get off 16:58 · Jog for 2 min · 77 m · 3 min sooner", or for a walk "Get off 16:58 · No need
     * to run · Walk for 2 min · 77 m · 3 min sooner".
     */
    fun offerBody(kind: RunMath.Kind, getOff: Long, metres: Int, seconds: Int, savesSeconds: Long): String {
        val how = when (kind) {
            RunMath.Kind.WALK -> t("No need to run · Walk for ${minutes(seconds)}", "אין צורך לרוץ · הליכה של ${minutes(seconds)}")
            RunMath.Kind.JOG -> t("Jog for ${minutes(seconds)}", "ריצה קלה של ${minutes(seconds)}")
            RunMath.Kind.RUN -> t("Run for ${minutes(seconds)}", "ריצה של ${minutes(seconds)}")
        }
        val off = clock(getOff)
        return "${t("Get off $off", "ירידה ב־$off")} · $how · ${distance(metres)} · " +
            (savesSeconds / 60).let { t("$it min sooner", "$it דק׳ מוקדם יותר") }
    }

    val switch get() = t("Switch trip", "להחליף מסלול")
    val notNow get() = t("Not now", "לא עכשיו")
    val switched get() = t("Rush: trip switched. Run safely.", "ממהר: הנסיעה הוחלפה. רוצו בזהירות.")
    val switchedWalk get() = t("Rush: trip switched.", "ממהר: הנסיעה הוחלפה.")
    val gone get() = t("Rush: that bus can't be caught any more.", "ממהר: כבר אי אפשר לתפוס את האוטובוס הזה.")
    val notSwitched get() = t("Rush couldn't switch your trip. Open the trip in Kav to try again.",
        "״ממהר״ לא הצליח להחליף את הנסיעה. פתחו את הנסיעה ב־Kav כדי לנסות שוב.")
    val channel get() = t("Rush at transfers", "ממהר בהחלפות")

    /** The heading of Rush's box under Kav's "This connection won't work". */
    val name get() = t("Rush", "ממהר")

    /** In that box: "You can still make line 29: jog 228 m · 1 min to spare". */
    fun stillMake(line: String, kind: RunMath.Kind, metres: Int, spare: Int): String {
        val how = if (kind == RunMath.Kind.JOG) t("jog ${distance(metres)}", "ריצה קלה של ${distance(metres)}")
            else t("run ${distance(metres)}", "ריצה של ${distance(metres)}")
        val what = if (line.isEmpty()) t("the connection", "את החיבור") else t("line $line", "את קו $line")
        return t("You can still make $what: $how · ${spare(spare)}", "עוד אפשר להספיק $what: $how · ${spare(spare)}")
    }

    // Rush's own part of its settings page, under Kav's settings.
    val beforeYouRush get() = t("Before you rush", "לפני שממהרים")
    val safety get() = t(
        "Rush tries to find buses you can catch if you jog or run to the stop, using the bus's live time when there is one.\n\n" +
            "It's a gamble. The times are estimates: buses can come early, lights can hold you up, and you may run slower than set. " +
            "With less than a minute to spare, you might miss it.\n\n" +
            "Stay safe. Run on the pavement, cross only on green, keep your phone in your pocket, and watch out for people, " +
            "kerbs and anything in your way. No bus is worth getting hurt for.",
        "״ממהר״ מנסה למצוא אוטובוסים שאפשר לתפוס אם רצים או עושים ריצה קלה לתחנה, לפי הזמן החי של האוטובוס כשיש כזה.\n\n" +
            "זה הימור. הזמנים הם הערכה: אוטובוסים יכולים להגיע מוקדם, רמזורים יכולים לעכב, ואולי תרוצו לאט יותר ממה שהוגדר. " +
            "כשנשארה פחות מדקה, ייתכן שתפספסו.\n\n" +
            "שמרו על עצמכם. רוצו על המדרכה, חצו רק בירוק, השאירו את הטלפון בכיס, ושימו לב לאנשים, למדרכות ולכל מה שבדרך. " +
            "שום אוטובוס לא שווה פציעה.",
    )
    val worksOnly get() = t(
        "Rush works only on searches for leaving now, without stops on the way, and only when Kav itself found routes. " +
            "It shows only when it finds a run worth it, and adds runs only after you tap it.",
        "״ממהר״ עובד רק בחיפוש של יציאה עכשיו, בלי עצירות בדרך, ורק כש־Kav עצמה מצאה מסלולים. " +
            "הוא מופיע רק כשהוא מוצא ריצה שכדאית, ומוסיף ריצות רק אחרי שמקישים עליו.",
    )
    val defaultsTitle get() = t("Defaults", "ברירת מחדל")
    val defaults get() = t("Jog 8 km/h up to 1 km, run 10 km/h up to 400 m.", "ריצה קלה 8 קמ״ש עד 1 ק״מ, ריצה 10 קמ״ש עד 400 מ׳.")
    val worksOnlyTitle get() = t("Works only", "עובד רק")
    val howItWorks get() = t("How it works", "איך זה עובד")
    val inResults get() = t("In search results", "בתוצאות החיפוש")
    val inResultsText get() = t("A Rush chip appears on a \"leave now\" search when a run saves enough time. Tap it to put the runs first.",
        "כפתור של ״ממהר״ מופיע בחיפוש של יציאה עכשיו כשריצה חוסכת מספיק זמן. הקישו עליו כדי שהריצות יופיעו ראשונות.")
    val atTransfers get() = t("At transfers", "בהחלפות")
    val atTransfersText get() = t("Before you get off, Rush checks whether walking, a jog or a run gets you a sooner connection, and asks before switching.",
        "לפני שיורדים, ״ממהר״ בודק אם הליכה, ריצה קלה או ריצה יביאו אתכם לחיבור מוקדם יותר, ושואל לפני שמחליף.")
    val makeItWork get() = t("To make everything work", "כדי שהכול יעבוד")
    val followOff get() = t("\"Follow your trips\" is off", "\"מעקב אחרי הנסיעות שלכם\" כבוי")
    val followNeeded get() = t("Needed for sooner connections at transfers. Turn it on on this page.",
        "נדרש לחיבורים מוקדמים יותר בהחלפות. הפעילו אותו בעמוד הזה.")

    /** A time of day as Kav shows it: Israel time, 12 or 24 hours as the rider set Kav. */
    fun clock(at: Long): String {
        val twelve = runCatching { JSONObject(kav.prefs()).optInt("clock", 24) == 12 }.getOrDefault(false)
        val f = SimpleDateFormat(if (twelve) "h:mm a" else "HH:mm", Locale.US)
        f.timeZone = TimeZone.getTimeZone("Asia/Jerusalem")
        return f.format(Date(at * 1000))
    }
}
