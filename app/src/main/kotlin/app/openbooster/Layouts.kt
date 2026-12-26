// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.roundToInt

/** Fits the screens to large, small and wide displays, and to hands that need more room. */
object Layouts {
    private val SIZES = listOf(1f, 1.15f, 1.3f)
    /** The buttons in a row need this much, in dp. */
    private const val LEAST_WIDTH = 300f
    private const val WIDE = 600
    private const val SHORT = 480

    /** [c], or a copy that draws everything larger. Where even normal controls have no room, as on a cover screen, smaller. */
    fun wrap(c: Context): Context {
        val now = c.resources.configuration
        if (now.screenWidthDp == Configuration.SCREEN_WIDTH_DP_UNDEFINED) return c
        val wanted = if (Rules.inCar) SIZES.last() else SIZES[lookPrefs(c).getInt("size", 0).coerceIn(SIZES.indices)]
        val factor = minOf(wanted, now.screenWidthDp / LEAST_WIDTH).coerceAtLeast(0.75f)
        if (abs(factor - 1) < 0.01f) return c
        return c.createConfigurationContext(Configuration().apply {
            densityDpi = (now.densityDpi * factor).roundToInt()
            screenWidthDp = (now.screenWidthDp / factor).toInt()
            screenHeightDp = (now.screenHeightDp / factor).toInt()
            smallestScreenWidthDp = (now.smallestScreenWidthDp / factor).toInt()
        })
    }

    private fun inColumns(c: Context) = Looks.columns && c.resources.configuration.screenWidthDp >= WIDE

    /** Moves the parts of a new screen to where they fit best. */
    fun fit(screen: Activity) {
        val root = screen.findViewById<LinearLayout>(R.id.root) ?: return
        val height = screen.resources.configuration.screenHeightDp
        val tabs = root.findViewById<View>(R.id.tab_boost)?.parent as View?
        val head = root.getChildAt(0)
        val top = mutableListOf(head)
        if (tabs != null && inColumns(screen) && height < SHORT) { // One row instead of two.
            root.removeView(head)
            root.removeView(tabs)
            top[0] = LinearLayout(screen).apply {
                isBaselineAligned = false
                for (part in listOf(tabs, head)) addView(part, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
            root.addView(top[0], 0, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        } else if (tabs != null) top += tabs
        if (Looks.oneHanded) for (row in top.reversed()) { // Within reach of the thumb.
            root.removeView(row)
            root.addView(row)
        }
        if (height < SHORT) for (id in listOf(R.id.boost, R.id.boost_dial)) screen.findViewById<View>(id)?.run {
            val most = (150 * resources.displayMetrics.density).toInt()
            if (layoutParams.height > most) layoutParams = layoutParams.also { it.height = most }
        }
    }

    /** Puts [views] first on the [page], below each other or in two columns. */
    fun place(page: ViewGroup, views: List<View>) {
        page.findViewWithTag<View>(COLUMNS)?.let(page::removeView)
        if (!inColumns(page.context)) return views.forEachIndexed { i, view -> page.addView(view, i) }
        val row = LinearLayout(page.context).apply {
            tag = COLUMNS
            isBaselineAligned = false
        }
        val left = (views.size / 2).coerceAtLeast(1)
        val space = (8 * page.resources.displayMetrics.density).toInt()
        for (half in listOf(views.take(left), views.drop(left))) row.addView(LinearLayout(page.context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(space, 0, space, 0)
            half.forEach(::addView)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        page.addView(row, 0)
    }

    private const val COLUMNS = "columns"
}
