// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.View
import android.widget.Switch

/**
 * Makes the text smaller where it would break in the middle of a word or need more than two lines, as on
 * narrow phones with large text. Android's own way to do this ignores the room that a switch takes.
 */
fun Switch.keepWordsWhole() {
    val normal = textSize
    var fitted: Any? = null
    viewTreeObserver.addOnPreDrawListener {
        val room = (parent as View).width - compoundPaddingLeft - compoundPaddingRight
        val now = room to text.toString()
        if (room <= 0 || now == fitted) return@addOnPreDrawListener true
        fitted = now
        val size = SIZES.map { it * normal }.firstOrNull { fits(it, room) } ?: (SIZES.last() * normal)
        if (size == textSize) return@addOnPreDrawListener true
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        false // Measure again before anything is seen.
    }
}

private fun Switch.fits(size: Float, room: Int): Boolean {
    val pen = TextPaint(paint).apply { textSize = size }
    val text = text.toString()
    return text.split(' ').all { pen.measureText(it) <= room } &&
        StaticLayout.Builder.obtain(text, 0, text.length, pen, room).build().lineCount <= 2
}

private val SIZES = List(11) { 1f - it * 0.05f }
