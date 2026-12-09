package yair.carrylight

import kav.kavapp.api.Kav

/**
 * Whether the rider turned on Kav's "Follow your trips" for this extension. The API has no way to ask, so, as Soldiers
 * does, this reads Kav's own record through its class loader (`TripAccess.allows`): only read, nothing hooked or
 * changed. When a later Kav renames it, it counts as on, so nothing ever asks for a switch that may already be on.
 */
internal class Follow(private val kav: Kav) {
    val on: Boolean
        get() = try {
            val cls = kav.kavClassLoader().loadClass("uk.noammm.kav.ext.TripAccess")
            cls.getMethod("allows", String::class.java, String::class.java)
                .invoke(cls.getField("INSTANCE").get(null), kav.id(), "trips.follow") as Boolean
        } catch (e: Throwable) {
            true
        }
}
