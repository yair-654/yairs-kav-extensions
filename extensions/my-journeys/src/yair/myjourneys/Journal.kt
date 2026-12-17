package yair.myjourneys

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Kav's own note of the trip it follows: a file it keeps from Start until the trip ends, also while its screen is closed,
 * and writes again at each step. Kav tells extensions little while its screen is closed, so this says whether the trip
 * still goes on, and which step it's on. Only ever read. A later Kav that keeps it elsewhere is a Kav whose note was never
 * seen, and then nothing is concluded from it (Recorder.look).
 */
internal class Journal(private val file: File) {
    constructor(app: Context) : this(File(app.filesDir, "journey.json"))

    /** dep: when the trip leaves, as Kav's events say it. cut: its destination was changed on the way. */
    class Note(val step: Int, val dep: Long, val arr: Long, val cut: Boolean)

    /** When it was last written, in seconds; 0 while there is none. */
    fun written(): Long = file.lastModified().let { if (it <= 0) 0 else maxOf(1, it / 1000) }

    fun read(): Note? = runCatching {
        val o = JSONObject(file.readText())
        val trip = o.getJSONObject("trip")
        Note(o.getInt("step"), trip.getLong("dep"), trip.optLong("arr"), !o.isNull("cut"))
    }.getOrNull()
}
