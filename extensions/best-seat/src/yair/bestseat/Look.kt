package yair.bestseat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kav.kavapp.api.KavUi
import kotlin.math.cos
import kotlin.math.sin

/** How the extension looks: Kav's own colours and type, so it follows any theme, dark mode and right-to-left. */
internal object Look {
    /**
     * The line in a navigation card, as Kav draws the crowd row above it: a small sun in Kav's secondary text colour, then
     * the words in its subhead size and that colour. Read out whole by screen readers.
     */
    fun line(c: Context, ui: KavUi, words: String): View {
        val density = c.resources.displayMetrics.density
        val icon = (16 * density).toInt()
        val ink = ui.color("textSecondary")
        return LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = words.replace("⁨", "").replace("⁩", "").replace(" · ", ", ")
            addView(ImageView(c).apply {
                setImageBitmap(sun(icon, ink))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(icon, icon).apply { marginEnd = (ui.dp("gap2") * density).toInt() })
            addView(TextView(c).apply {
                text = words
                setTextColor(ink)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, ui.textSize("subhead"))
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    /**
     * "How it works", under the settings: Kav's section header, then one of Kav's cards with each point on its own,
     * a thin line of Kav's between them.
     */
    fun howItWorks(c: Context, ui: KavUi, header: String, points: List<String>): View {
        val density = c.resources.displayMetrics.density
        fun px(name: String) = (ui.dp(name) * density).toInt()
        val inside = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(px("gap4"), px("gap2"), px("gap4"), px("gap2"))
            points.forEachIndexed { i, point ->
                if (i > 0) addView(View(c).apply { setBackgroundColor(ui.color("separator")) },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, maxOf(1, density.toInt())))
                addView(TextView(c).apply {
                    text = point
                    setTextColor(ui.color("text"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, ui.textSize("subhead"))
                    setPaddingRelative(0, px("gap2"), 0, px("gap2"))
                })
            }
        }
        return LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(ui.header(c, header))
            addView(ui.card(c, inside))
        }
    }

    /** A small sun: a ring and eight short rays, in one colour, on nothing. */
    fun sun(size: Int, color: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val s = size / 24f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = 2f * s
            strokeCap = Paint.Cap.ROUND
        }
        val c = 12f * s
        canvas.drawCircle(c, c, 4.5f * s, paint)
        for (k in 0 until 8) {
            val a = Math.PI / 4 * k
            val inner = 7.5f * s
            val outer = 10.5f * s
            canvas.drawLine(c + (inner * cos(a)).toFloat(), c + (inner * sin(a)).toFloat(),
                c + (outer * cos(a)).toFloat(), c + (outer * sin(a)).toFloat(), paint)
        }
        return bmp
    }
}
