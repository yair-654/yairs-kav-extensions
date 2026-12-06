package yair.games

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kav.kavapp.api.Kav
import org.json.JSONObject

/**
 * One game in the menu. Its state lives here, outside any view, so it survives Kav making the overlay again.
 * To add a game later: write a class like Bus2048 or BusSnake and add it to App.games().
 */
interface GameModel {
    val id: String
    fun title(): String
    fun icon(): String
    fun makeView(context: Context): View
    /** Stops anything that runs by itself (the snake's clock) and saves. Safe to call at any time, any number of times. */
    fun pause()
    /** Short how-to lines for the ⓘ card, in Kav's language. */
    fun howTo(): List<String>
    /** True once, when the game wants its how-to card shown by itself the first time it opens. */
    fun firstTimeHowTo(): Boolean = false
}

/** A game's view says which parts of it are the game itself: there, a finger plays; anywhere else it moves the window. */
interface PlayView {
    fun playAreas(): List<View>
}

/** Everything the extension knows, kept for as long as Kav runs. Views and timers use it on the main thread only. */
class App(val kav: Kav) {
    val main = Handler(Looper.getMainLooper())
    // The saves file keeps its first name, so games and scores from earlier builds carry over.
    val prefs: SharedPreferences = kav.context().getSharedPreferences("org.yair.games", Context.MODE_PRIVATE)

    // Settings, as the rider set them.
    /** Where the bubble shows: "trip" (every screen while a trip is under way, the default), "nav" or "all". */
    var bubbleWhere = "trip"
    var pauseMinutes = 0 // 0 = never pause by itself (the default)

    val bus2048 = Bus2048(this)
    val snake = BusSnake(this)
    val hop = BusHop(this)
    val wash = BusWash(this)

    /** Navigation is open, as Kav tells it while the rider allows "Follow your trips". */
    var inNav = false
    /** A trip is under way, as Kav tells it while the rider allows "Follow your trips". */
    var inTrip = false
    /** Set by a long press on the bubble; cleared when another trip starts, and when Kav starts again. */
    var hiddenUntilNextTrip = false
    /** The trip under way when the bubble was hidden (null: none), so the same trip told again doesn't bring it back. */
    var hiddenTrip: String? = null

    val overlay = Overlay(this)
    val trip = TripWatch(this)

    fun hebrew() = kav.locale() == "he"
    fun t(en: String, he: String) = if (hebrew()) he else en
    fun dp(c: Context, v: Float) = v * c.resources.displayMetrics.density

    /** Every game, by name: A to Z in English, א to ת in Hebrew. */
    fun games(): List<GameModel> {
        val collator = java.text.Collator.getInstance(java.util.Locale(if (hebrew()) "he" else "en"))
        return listOf(bus2048, snake, hop, wash).sortedWith { a, b -> collator.compare(a.title(), b.title()) }
    }

    fun applySettings(json: String?) {
        val s = try { JSONObject(json ?: "{}") } catch (e: Exception) { JSONObject() }
        bubbleWhere = s.optString("bubble.where", "trip").let { if (it == "nav" || it == "all") it else "trip" }
        pauseMinutes = s.optString("pause", "off").toIntOrNull() ?: 0 // "off" is 0
    }

    fun settingsChanged(json: String?) {
        applySettings(json)
        trip.reschedule()
        overlay.refresh()
    }

    private val tripListener = Kav.TripListener { event -> trip.onEvent(event) }

    fun listenToTrips() {
        kav.onTrip(tripListener)
    }

    /**
     * Kav came back on screen. A trip can end while Kav's screen is closed (End on the notification) without Kav telling
     * extensions, so ask again: setting the listener again makes Kav tell a trip still under way at once, as "start".
     * When nothing comes, there's no trip: the bubble follows that.
     */
    fun recheckTrip() {
        if (!inTrip && !inNav) return
        val asked = System.currentTimeMillis()
        try {
            kav.onTrip(tripListener)
        } catch (e: Exception) {
            kav.log("Couldn't ask about the trip: $e")
        }
        main.postDelayed({
            if (trip.lastEventAt < asked) {
                trip.ended()
                overlay.refresh()
            }
        }, 800)
    }

    fun hideBubbleUntilNextTrip(c: Context) {
        hiddenUntilNextTrip = true
        hiddenTrip = trip.currentKey
        overlay.refresh()
        Toast.makeText(c, t("Bubble hidden until your next trip", "הבועה מוסתרת עד הנסיעה הבאה"), Toast.LENGTH_SHORT).show()
    }

    /**
     * "How it works" at the bottom of the extension's page in Settings › Extensions, under the settings the manifest
     * declares: rows of Kav's own icons, titles and lines on one card in Kav's look (as Soldiers does it), so the icons
     * are one color and follow the theme.
     */
    fun settingsView(c: Context): View {
        val ui = kav.ui()
        val density = c.resources.displayMetrics.density
        val hairline = (0.5f * density).toInt().coerceAtLeast(1)
        val column = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        column.addView(ui.header(c, t("How it works", "איך זה עובד")))
        val card = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(ui.color("surface"))
                cornerRadius = ui.dp("rCard") * density
                setStroke(hairline, ui.color("separator"))
            }
            clipToOutline = true
        }
        val rows = listOf(
            Triple("bus", t("During trips", "בנסיעות"), t(
                "The bubble shows while you're on a trip, or only in navigation. Needs Follow your trips, on this page.",
                "הבועה מופיעה כשאתם בנסיעה, או רק בניווט. צריך להפעיל את המעקב אחרי הנסיעות שלך, בעמוד הזה.")),
            Triple("clock", t("Pause before your stops", "השהיה לפני התחנות"), t(
                "Optionally, a game pauses before your bus comes and before you get off. Needs Follow your trips too.",
                "אם תבחרו, המשחק נעצר לפני שהאוטובוס מגיע ולפני שיורדים. גם זה צריך את המעקב אחרי הנסיעות.")),
            Triple("pin", t("Hide the bubble", "הסתרת הבועה"), t(
                "Long-press it to hide it until your next trip.",
                "לחיצה ארוכה מסתירה אותה עד הנסיעה הבאה.")),
            Triple("edit", t("Move and resize", "הזזה ושינוי גודל"), t(
                "Drag the window anywhere; pinch or use − and + to resize it.",
                "גררו את החלון לכל מקום; צבטו או השתמשו ב־− וב־+ כדי לשנות את הגודל.")),
            Triple("check", t("Always saved", "תמיד נשמר"), t(
                "X or Back closes a game at once; your games are always saved.",
                "X או „חזרה” סוגרים משחק מיד; המשחקים שלכם תמיד נשמרים.")),
            Triple("info", t("How to play", "איך משחקים"), t(
                "Every game's ⓘ explains how to play it.",
                "ה־ⓘ בכל משחק מסביר איך משחקים בו.")),
        )
        rows.forEachIndexed { i, (icon, title, text) ->
            if (i > 0) card.addView(View(c).apply { setBackgroundColor(ui.color("separator")) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, hairline).apply {
                    marginStart = (ui.dp("gap4") * density).toInt()
                })
            card.addView(ui.row(c, icon, title, text, null),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        column.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        return column
    }
}
