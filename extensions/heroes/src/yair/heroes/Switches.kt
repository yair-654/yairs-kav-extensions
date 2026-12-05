package yair.heroes

import kav.kavapp.api.Kav

/**
 * Whether the rider turned on two of Kav's own switches on the extension's page: "Follow your trips" and "Home card".
 * The API has no way to ask, so, as for whether this copy still runs (Heroes.aliveCheck), this reads Kav's own record
 * through its class loader (`TripAccess.allows`, `Slots.Picks.isOn`): only read, nothing hooked or changed. When a
 * later Kav renames them, it falls back: "Follow your trips" counts as on once a trip event came, and the Home card as
 * on, so the settings page never asks for something that may already be on.
 */
internal class Switches(private val kav: Kav, private val store: Store) {
    private val loader get() = kav.kavClassLoader()

    val followOn: Boolean get() = followAllowed ?: store.followOn

    /** "Follow your trips" as Kav records it, or null when Kav's record can't be read (no guess). */
    val followAllowed: Boolean?
        get() = try {
            val cls = loader.loadClass("uk.noammm.kav.ext.TripAccess")
            val owner = cls.getField("INSTANCE").get(null)
            cls.getMethod("allows", String::class.java, String::class.java).invoke(owner, kav.id(), "trips.follow") as Boolean
        } catch (e: Throwable) {
            null
        }

    val homeCardOn: Boolean
        get() = try {
            val picks = loader.loadClass("uk.noammm.kav.ext.Slots\$Picks")
            val kind = loader.loadClass("uk.noammm.kav.ext.Slots\$Kind")
            val home = kind.getMethod("valueOf", String::class.java).invoke(null, "HOME")
            picks.getMethod("isOn", String::class.java, kind).invoke(picks.getField("INSTANCE").get(null), kav.id(), home) as Boolean
        } catch (e: Throwable) {
            true
        }
}
