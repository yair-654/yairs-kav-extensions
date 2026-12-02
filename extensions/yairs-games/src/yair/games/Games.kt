package yair.games

import kav.kavapp.api.Kav
import kav.kavapp.api.KavExtension

/** Kav makes this class (the manifest's "native" entry) and calls start once each time Kav starts, on a background thread. */
class Games : KavExtension {
    override fun start(kav: Kav) {
        val app = App(kav)
        app.applySettings(kav.settings())
        // Told on a thread of Kav's: move to the main thread before touching views.
        kav.onSettings { all -> app.main.post { app.settingsChanged(all) } }
        kav.settingsScreen { context, _ -> app.settingsView(context) }
        // Over the whole screen, under Kav's own dialogs and sheets. Kav makes it again when the tab changes.
        kav.part("screen.overlay", "after") { context, _ -> app.overlay.create(context) }
        // Only told while the rider allows "Follow your trips" on the extension's page.
        kav.onTrip { event -> app.trip.onEvent(event) }
        kav.log("Yair's games started, API ${kav.apiVersion()}")
    }
}
