package yair.rush

import android.os.Handler
import android.os.Looper
import kav.kavapp.api.Kav
import kav.kavapp.api.KavExtension

/**
 * Rush: buses you can still catch if you jog or run. Kav calls start once each time it starts, on a background thread.
 * Only Kav's API, no hooks into Kav's own code.
 */
class Rush : KavExtension {
    override fun start(kav: Kav) {
        val app = kav.context()
        val main = Handler(Looper.getMainLooper())
        val settings = Settings(kav)
        val texts = Texts(kav)
        val runs = Runs(app)
        val follow = Follow(kav, app)

        lateinit var views: Views
        fun refreshChip() = main.post { kav.part("results.options", "after", Kav.Card { c, about -> views.chipRow(c, about) }) }
        fun refreshGuide() = main.post {
            kav.part("nav.card", "before", Kav.Card { c, about -> views.guide(c, about) })
            views.offerChanged()
        }
        fun refreshProblem() = main.post { kav.part("nav.problem", "after", Kav.Card { c, about -> views.problem(c, about) }) }

        val search = Search(kav, settings, texts, runs) { refreshChip() }
        val changes = Changes(app, kav, settings, texts, runs, search, follow, { refreshGuide() }, { refreshProblem() })
        views = Views(kav, texts, runs, search, changes)

        search.install()
        changes.install()
        kav.card("results", Kav.Card { c, about -> views.routeLine(c, about) })
        kav.part("results.endpoints", "after", Kav.Card { _, about -> views.endpoints(about) })
        kav.part("trip.walk", "replace", Kav.Card { c, about -> views.tripWalk(c, about) })
        refreshProblem()
        refreshChip()
        refreshGuide()
        kav.part("screen.overlay", "after", Kav.Card { c, _ -> views.overlay(c) })
        kav.action("nav.plan", Kav.Action { _, _ -> changes.planOpened(); false })
        val safety = SafetyView(kav, texts, settings, follow)
        kav.settingsScreen(Kav.Screen { c, _ -> safety.create(c) })
        kav.log("Rush: ready")
    }
}
