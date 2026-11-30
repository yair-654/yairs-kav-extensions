package yair.bestseat

import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import kav.kavapp.api.Kav
import kav.kavapp.api.KavExtension
import org.json.JSONObject

/**
 * Best Seat: which side of the bus or train to sit on, for shade or for sun, worked out from the ride's road and where
 * the sun is. A line inside navigation's cards during a trip: under each line the rider can take on the Wait for card
 * (`nav.wait.details`), and on the Ride card (`nav.ride.details`); and, when the rider turns it on, a notification as the
 * bus nears and when a ride switches sides (Notices.kt). Kav calls start once each time it starts, on a background thread.
 */
class BestSeat : KavExtension {
    private companion object {
        val PARTS = listOf("nav.wait.details", "nav.ride.details")
        /** How often, and how many times, to look for the underground stations until Kav's timetable has loaded. */
        const val LOOK_EVERY_MS = 10_000L
        const val LOOKS = 60
    }

    override fun start(kav: Kav) {
        val prefs = Prefs(kav)
        val underground = Underground(kav)
        val rides = Rides(kav, prefs, underground)
        val main = Handler(Looper.getMainLooper())

        // One card for each part, so the log can say which card asked: the Wait for card's bus option, or the Ride card.
        fun card(part: String) = Kav.Card { c, about ->
            // A ride Kav describes in a way we don't expect shows nothing, rather than counting as a crash.
            try {
                val a = JSONObject(about)
                val leg = a.optJSONObject("leg") ?: return@Card null
                val where = if (part == "nav.wait.details") "Wait for card, leg ${a.optInt("index")}, option ${a.optInt("option")}"
                    else "Ride card, leg ${a.optInt("index")}"
                val worked = rides.answer(leg, where) ?: return@Card null
                val words = Texts(kav.locale() == "he").line(worked.answer, worked.want) ?: return@Card null
                Look.line(c, kav.ui(), words)
            } catch (e: Exception) {
                kav.log("Line: ${e.javaClass.simpleName}: ${e.message}")
                null
            }
        }
        val cards = PARTS.associateWith { card(it) }
        fun register() = PARTS.forEach { kav.part(it, "after", cards.getValue(it)) }
        // Registering again has Kav make the lines anew where they show: after a setting changed, say.
        fun redraw() {
            rides.forget()
            main.post { try { register() } catch (e: Exception) { kav.log("Redraw: ${e.message}") } }
        }
        register()

        kav.settingsScreen(Kav.Screen { c, _ ->
            val t = Texts(kav.locale() == "he")
            val ui = kav.ui()
            LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                addView(ui.header(c, t.howHeader))
                for (p in t.how) addView(Look.explain(c, ui, p))
            }
        })

        prefs.onChange { redraw() }
        Notices(kav.context(), kav, prefs, rides).install()

        // The underground stations are found in Kav's timetable once it has loaded, then every line is made again.
        var looks = 0
        lateinit var look: Runnable
        val background = Handler(android.os.HandlerThread("best-seat-start").apply { start() }.looper)
        look = Runnable {
            val done = try { underground.load() } catch (e: Exception) { kav.log("Underground: ${e.message}"); false }
            if (done) redraw()
            else if (++looks < LOOKS) background.postDelayed(look, LOOK_EVERY_MS)
            else kav.log("Underground: Kav's timetable didn't load")
            if (done || looks >= LOOKS) background.looper.quitSafely()
        }
        background.post(look)

        kav.log("Best Seat started, API ${kav.apiVersion()}")
    }
}
