// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View

/** A vibration as bars on a timeline. Draw with a finger: higher is stronger. */
@SuppressLint("ViewConstructor")
class PatternView(context: Context) : View(context) {
    /** One digit from 0 to 3 for each step. */
    var pattern = "0".repeat(Vibes.STEPS)
        set(value) {
            field = value.take(Vibes.STEPS).padEnd(Vibes.STEPS, '0')
            invalidate()
        }
    var onDrawn: () -> Unit = {}

    private val paint = Paint()
    private val density = resources.displayMetrics.density
    private var last = 0

    override fun onDraw(canvas: Canvas) {
        val step = width.toFloat() / Vibes.STEPS
        val full = height - 4 * density
        paint.color = context.themeColor(R.attr.obSurface)
        for (level in 0..3) (height - full * level / 3 - density).let { canvas.drawRect(0f, it, width.toFloat(), it + density, paint) }
        // A longer mark at every half second.
        for (i in 0..Vibes.STEPS step 500 / Vibes.STEP_MS) canvas.drawRect(i * step, 0f, i * step + density, height.toFloat(), paint)
        paint.color = context.themeColor(R.attr.obAccent)
        pattern.forEachIndexed { i, c ->
            if (c > '0') canvas.drawRect(i * step + density / 2, height - full * (c - '0') / 3, (i + 1) * step - density / 2, height.toFloat(), paint)
        }
    }

    // Screen readers use the buttons below it instead.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val at = (event.x / width * Vibes.STEPS).toInt().coerceIn(0, Vibes.STEPS - 1)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                last = at
            }
            MotionEvent.ACTION_MOVE -> Unit
            else -> return true
        }
        val level = ((1 - event.y / height) * 3 + 0.5f).toInt().coerceIn(0, 3)
        val new = StringBuilder(pattern)
        for (i in minOf(last, at)..maxOf(last, at)) new[i] = '0' + level
        last = at
        pattern = new.toString()
        onDrawn()
        return true
    }
}
