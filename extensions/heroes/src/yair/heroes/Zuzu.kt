package yair.heroes

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Opens the IDF's Zuzu app, or its website when Kav can't open the app. Answers whether either opened.
 */
internal object Zuzu {
    private const val PACKAGE = "il.idf.zuzu"
    private const val WEBSITE = "https://zuzu.prat.idf.il"

    fun open(context: Context): Boolean {
        val app = (context.packageManager.getLaunchIntentForPackage(PACKAGE)
            ?: Intent().setClassName(PACKAGE, "$PACKAGE.MainActivity"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(app)
            return true
        } catch (e: RuntimeException) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(WEBSITE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (e2: ActivityNotFoundException) {
                // No browser either: nothing to open.
                return false
            }
        }
    }
}
