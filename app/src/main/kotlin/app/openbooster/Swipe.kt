// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.Activity
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.SeekBar
import kotlin.math.abs

/**
 * Notices a quick swipe to the side anywhere but on a control that is itself moved with a finger.
 * [swiped] gets -1 for a finger moving left and 1 for right, and returns whether that did anything.
 */
class Swipe(private val screen: Activity, private val swiped: (Int) -> Boolean) {
    enum class Touch { PASS, SWIPED, HELD }

    private val slop = ViewConfiguration.get(screen).scaledTouchSlop
    private val far = 72 * screen.resources.displayMetrics.density
    private var watching = false
    private var done = false
    private var startX = 0f
    private var startY = 0f

    fun look(event: MotionEvent): Touch {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x
                startY = event.y
                done = false
                watching = !slides(screen.window.decorView, event.x.toInt(), event.y.toInt())
            }
            MotionEvent.ACTION_POINTER_DOWN -> watching = false
            MotionEvent.ACTION_MOVE -> if (watching) {
                val across = event.x - startX
                val along = abs(event.y - startY)
                if ((along > slop && along > abs(across)) || event.eventTime - event.downTime > SLOW_MS) watching = false
                else if (abs(across) > far && abs(across) > along * 2.5f) {
                    watching = false
                    done = swiped(if (across < 0) -1 else 1)
                    if (done) return Touch.SWIPED
                }
            }
        }
        return if (done) Touch.HELD else Touch.PASS
    }

    private val area = Rect()

    /** Whether something that slides or turns is at this point of the window. */
    private fun slides(view: View, x: Int, y: Int): Boolean {
        if (view.visibility != View.VISIBLE || !view.getGlobalVisibleRect(area) || !area.contains(x, y)) return false
        return when (view) {
            is LevelBar -> !view.readOnly
            is KnobView, is EqView, is SeekBar, is HorizontalScrollView -> true
            is ViewGroup -> (0 until view.childCount).any { slides(view.getChildAt(it), x, y) }
            else -> false
        }
    }

    private companion object {
        const val SLOW_MS = 600
    }
}
