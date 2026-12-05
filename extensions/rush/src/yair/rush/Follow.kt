package yair.rush

import android.content.Context
import kav.kavapp.api.Kav
import java.io.File

/**
 * Whether the rider allowed "Follow your trips" on Rush's page. Kav's API has no way to ask, so Rush reads Kav's own
 * record of it through Kav's class loader (TripAccess.allows), only reading, never changing anything. If a Kav update
 * moves that, Rush counts it as allowed once Kav has told it about a trip, which Kav does only when it's allowed, and
 * remembers that on this phone.
 */
internal class Follow(private val kav: Kav, context: Context) {
    private val seen = File(File(context.noBackupFilesDir, "rush-extension").apply { mkdirs() }, "follows")

    /** Kav told Rush about a trip: following is allowed. */
    fun told() {
        if (!seen.exists()) runCatching { seen.createNewFile() }
    }

    fun allowed(): Boolean = runCatching {
        val c = Class.forName("uk.noammm.kav.ext.TripAccess", true, kav.kavClassLoader())
        c.getMethod("allows", String::class.java, String::class.java)
            .invoke(c.getField("INSTANCE").get(null), kav.id(), "trips.follow") as Boolean
    }.getOrElse { seen.exists() }
}
