package yair.bestseat

import android.os.Handler
import android.os.Looper
import kav.kavapp.api.Kav
import kav.kavapp.api.KavExtension
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Best Seat: which side of the bus or train to sit on, for shade or for sun, worked out from the ride's road and where
 * the sun is. A line inside navigation's cards during a trip: under each line the rider can take on the Wait for card
 * (`nav.wait.details`), and on the Ride card (`nav.ride.details`); and, when the rider turns it on, a notification as the
 * bus nears and when a ride switches sides (Notices.kt). Kav calls start once each time it starts, on a background thread.
 */
class BestSeat : KavExtension {
    private companion object {
        val PARTS = listOf("nav.wait.details", "nav.ride.details")
        /** How often, and how many times, to look for the underground stations until Kav's timetable has loaded. After
         *  that, again each time a light rail ride is shown while they're still missing. */
        const val LOOK_EVERY_MS = 10_000L
        const val LOOKS = 60
        /** A line that switches sides ends with the side to move to: it may take more lines, so that's never cut off. */
        const val SWITCH_LINES = 4
    }

    override fun start(kav: Kav) {
        val prefs = Prefs(kav)
        val underground = Underground(kav)
        val background = Handler(android.os.HandlerThread("best-seat-start").apply { start() }.looper)
        lateinit var look: Runnable
        val looking = AtomicBoolean(false)
        fun lookForTunnels() { if (!underground.ready && looking.compareAndSet(false, true)) background.post(look) }
        val rides = Rides(kav, prefs, underground) { lookForTunnels() }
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
                val words = Texts(kav.locale() == "he").line(worked.answer, worked.want, worked.mode) ?: return@Card null
                if (worked.answer is Answer.Split) Look.line(c, kav.ui(), words, SWITCH_LINES) else Look.line(c, kav.ui(), words)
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
        // The underground stations are found in Kav's timetable once it has loaded, then every line is made again.
        var looks = 0
        look = Runnable {
            val done = try { underground.load() } catch (e: Exception) { kav.log("Underground: ${e.message}"); false }
            if (done) redraw()
            else if (++looks < LOOKS) { background.postDelayed(look, LOOK_EVERY_MS); return@Runnable }
            else kav.log("Underground: Kav's timetable didn't load yet; looking again when a light rail ride is shown")
            looks = 0
            looking.set(false)
        }

        register()

        val follow = Follow(kav, kav.context(), cards.getValue("nav.ride.details"))
        kav.settingsScreen(Kav.Screen { c, _ -> SettingsView(c, kav, prefs, follow).view() })

        prefs.onChange { redraw() }
        Notices(kav.context(), kav, prefs, rides, follow).install()
        lookForTunnels()

        kav.log("Best Seat started, API ${kav.apiVersion()}")
    }
}
