package yair.myjourneys

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import java.io.File
import java.io.OutputStream

/** Sending a picture or a copy of the trips out of Kav, only ever when the rider taps for it. */
internal object Share {
    fun picture(c: Context, b: Bitmap, core: Core) {
        core.io {
            val uri = try { file(c, "my-journeys-${System.currentTimeMillis()}.png") { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                catch (e: Exception) { core.kav.log("Share: ${e.javaClass.simpleName}: ${e.message}"); null }
            core.ui {
                if (uri == null) { say(c, core.texts().t("The picture couldn't be made", "לא הצלחנו ליצור את התמונה")); return@ui }
                try {
                    val i = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    // The clip gives the share sheet itself leave to show the picture.
                    i.clipData = ClipData.newRawUri("", uri)
                    (c.activity() ?: c).startActivity(Intent.createChooser(i, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { if (c.activity() == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
                } catch (e: Exception) { say(c, core.texts().t("There's no app to share with", "אין אפליקציה לשתף איתה")) }
            }
        }
    }

    /**
     * Kav shares files of its own from one folder of its cache, through Android's FileProvider. The pictures made before
     * are removed first: each is only needed until it's sent.
     */
    private fun file(c: Context, name: String, write: (OutputStream) -> Unit): Uri {
        val dir = File(c.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.filter { it.name.startsWith("my-journeys-") && System.currentTimeMillis() - it.lastModified() > 10 * 60_000 }?.forEach { it.delete() }
        File(dir, name).outputStream().use(write)
        val uri = Uri.Builder().scheme("content").authority("${c.packageName}.updates").appendPath("updates").appendPath(name).build()
        // Read back once: a later Kav may share from elsewhere, and then this says so here and not in the other app.
        c.contentResolver.openInputStream(uri)?.close() ?: throw IllegalStateException("no provider")
        return uri
    }

    /** A copy of every trip, as a file in Downloads. */
    fun copy(c: Context, core: Core) {
        val t = core.texts()
        core.io {
            val name = "my-journeys-${core.today()}.json"
            val saved = try {
                val text = core.store.export()
                if (Build.VERSION.SDK_INT >= 29) {
                    val r = c.contentResolver
                    val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, name); put(MediaStore.Downloads.MIME_TYPE, "application/json")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }) ?: throw IllegalStateException("no Downloads")
                    (r.openOutputStream(uri) ?: throw IllegalStateException("no Downloads")).use { it.write(text.toByteArray()) }
                    null
                } else file(c, name) { it.write(text.toByteArray()) }
            } catch (e: Exception) { core.kav.log("Copy: ${e.javaClass.simpleName}: ${e.message}"); core.ui { say(c, t.t("The backup couldn't be saved", "לא הצלחנו לשמור את הגיבוי")) }; return@io }
            core.ui {
                if (saved == null) say(c, t.t("Saved in Downloads: $name", "נשמר בהורדות: $name"))
                else try {
                    val i = Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, saved).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    (c.activity() ?: c).startActivity(Intent.createChooser(i, null))
                } catch (e: Exception) { say(c, t.t("The backup couldn't be saved", "לא הצלחנו לשמור את הגיבוי")) }
            }
        }
    }

    fun link(c: Context, url: String) { try { (c.activity() ?: c).startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply { if (c.activity() == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }) } catch (e: Exception) { say(c, url) } }

    fun say(c: Context, s: String) = Toast.makeText(c.applicationContext, s, Toast.LENGTH_LONG).show()
}
