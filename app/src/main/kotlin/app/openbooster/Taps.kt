// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View

/**
 * Makes every tap count, however fast. Android shows a view as pressed for a moment after a tap. When
 * that ends while the next tap is already down, Android takes it for lifted and ignores that tap.
 */
class EveryTap {
    private var left = false

    /** Call with each touch before the view gets it. Only corrects the state: Android still does the click. */
    fun see(v: View, event: MotionEvent) {
        val inside = event.x >= 0 && event.y >= 0 && event.x < v.width && event.y < v.height
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> left = false
            MotionEvent.ACTION_MOVE -> if (!inside) left = true // Slid away, to not tap after all.
            MotionEvent.ACTION_UP -> if (inside && !left && v.isEnabled && !v.isPressed) v.isPressed = true
        }
    }
}

@SuppressLint("ClickableViewAccessibility")
fun View.countEveryTap() {
    val taps = EveryTap()
    setOnTouchListener { v, event ->
        taps.see(v, event)
        false
    }
}
