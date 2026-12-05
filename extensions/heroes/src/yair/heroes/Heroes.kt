package yair.heroes

import kav.kavapp.api.Kav
import kav.kavapp.api.KavExtension
import java.lang.reflect.Method

/**
 * Soldiers (internal name "heroes"): paying with Zuzu, the choger or Tzav 8 at train and central stations, stay-awake
 * reminders on rides, and a thank-you above search results. API 5, with no hooks into Kav. Kav calls start once each
 * time it starts, on a background thread.
 */
class Heroes : KavExtension {
    override fun start(kav: Kav) {
        val app = kav.context()
        val texts = { Texts.of(kav) }
        val store = Store(app)
        val config = Config(kav, store)
        val photos = Photos(app, store, kav, texts)

        // The settings view comes first: it's also how Soldiers knows Kav still runs this copy (see alive below).
        val switches = Switches(kav, store)
        val settings = Kav.Screen { c, _ -> SettingsView(c, kav, store, config, photos, switches).view() }
        kav.settingsScreen(settings)
        val alive = aliveCheck(kav, settings)

        val trips = Trips(kav, store)
        // Whether the trip is over, as a safety net under Kav's end event, which can be missed (ending from Kav's trip
        // notification while its screen isn't running). Kav keeps the trip under way in its own file, journey.json, and
        // deletes it however the trip ends: only whether it's there is checked, never what's in it.
        val journey = java.io.File(app.filesDir, "journey.json")
        val stayAwake = StayAwake(app, kav, store, config, texts, alive,
            tripOver = { !journey.exists() || (switches.followAllowed == true && trips.noTrip) },
            walking = { trips.walking },
        )
        val views = Views(kav, store, config, stayAwake)
        val documentButton = DocumentButton(kav, store, config, trips, stayAwake, photos)
        val widget = Widget(kav, store, config)

        // Paying: Kav's Pay buttons open Zuzu only while Pay with Zuzu is on. Off, the action isn't registered at all, so
        // Kav's own Pay, or another payment extension, works exactly as without this one.
        val zuzuPay = Kav.Action { activity, _ -> Zuzu.open(activity); true }
        fun updatePay() = onMain { kav.action("pay", if (config.zuzu) zuzuPay else null) }
        updatePay()

        // The trip's end: Kav's End trip in navigation, and with "Follow your trips", any end (the notification's End,
        // arriving) or another trip starting. A new route on the way keeps the reminders on for the new trip.
        kav.action("trip.end", Kav.Action { _, _ -> stayAwake.stop("the trip ended"); false })
        trips.onEvent { event, was, now ->
            when (event) {
                "end" -> stayAwake.stop("the trip ended")
                "start" -> now?.let { stayAwake.started(it.key); stayAwake.stepChanged() }
                "step" -> stayAwake.stepChanged()
                "replan" -> if (was != null && now != null) { stayAwake.moved(was.key, now.key, now.trip.optLong("arr")); stayAwake.stepChanged() }
            }
        }
        // The trip's plan opened over navigation: the document button steps aside. Kav still opens the plan.
        kav.action("nav.plan", Kav.Action { _, _ -> documentButton.planOpened(); false })

        kav.card("home", Kav.Card { c, _ -> views.homeCard(c) })
        kav.part("results.time.shift", "after", Kav.Card { c, _ -> views.banner(c) })
        kav.part("screen.overlay", "after", Kav.Card { c, _ -> documentButton.view(c) })
        Screens(kav, store, config).register()
        widget.register()

        // A setting or the photo changed: everything that shows them is asked again.
        config.onChange {
            updatePay()
            documentButton.update()
            widget.refresh()
        }
        photos.onChange {
            documentButton.update()
            widget.refresh()
        }

        kav.log("Started: API ${kav.apiVersion()}")
    }

    /**
     * Whether Kav still runs this copy of Soldiers. Kav gives no signal when an extension is switched off or updated:
     * it just stops calling it, while what it started (a sound, a notification) carries on. So, as Wake Me Up does,
     * this asks Kav's own record of loaded extensions (`Native.settingsScreen`, found by name through Kav's class
     * loader; nothing is hooked) whether this copy's settings view is still the one it has. When that can't be asked
     * (a Kav that renamed it), it answers yes, and the reminders' own time limits stop them.
     */
    private fun aliveCheck(kav: Kav, mine: Kav.Screen): () -> Boolean {
        var method: Method? = null
        var owner: Any? = null
        return {
            try {
                val m = method ?: kav.kavClassLoader().loadClass("uk.noammm.kav.ext.Native").let { cls ->
                    owner = cls.getField("INSTANCE").get(null)
                    cls.getMethod("settingsScreen", String::class.java)
                }.also { method = it }
                m.invoke(owner, kav.id()) === mine
            } catch (e: Throwable) {
                true
            }
        }
    }
}
