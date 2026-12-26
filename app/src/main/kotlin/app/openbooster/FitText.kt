// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.icu.text.BreakIterator
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.View
import android.widget.Switch
import android.widget.TextView

/**
 * Makes the text smaller where it would break in the middle of a word or need more than two lines, as on
 * narrow phones with large text. Android's own way to do this ignores the room that a switch takes.
 */
fun Switch.keepWordsWhole() = keepWordsWhole(2) { (parent as View).width }

/** The same for any text with up to so many [lines] in a certain [width]. */
fun TextView.keepWordsWhole(lines: Int, width: () -> Int = { this.width }) {
    val normal = textSize
    var fitted: Any? = null
    viewTreeObserver.addOnPreDrawListener {
        val room = width() - compoundPaddingLeft - compoundPaddingRight
        val now = room to text.toString()
        if (room <= 0 || now == fitted) return@addOnPreDrawListener true
        fitted = now
        val size = SIZES.map { it * normal }.firstOrNull { fits(it, room, lines) } ?: (SIZES.last() * normal)
        if (size == textSize) return@addOnPreDrawListener true
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        false // Measure again before anything is seen.
    }
}

private fun TextView.fits(size: Float, room: Int, lines: Int): Boolean {
    val pen = TextPaint(paint).apply { textSize = size }
    val text = text.toString()
    return pieces(text).all { pen.measureText(it) <= room } &&
        StaticLayout.Builder.obtain(text, 0, text.length, pen, room).build().lineCount <= lines
}

/** Where a line may end isn't only after a space: Chinese, Japanese and Thai have none. */
private fun TextView.pieces(text: String): List<String> {
    val ends = BreakIterator.getLineInstance(textLocale).apply { setText(text) }
    return generateSequence(ends.first()) { ends.next().takeIf { it != BreakIterator.DONE } }.zipWithNext { from, to -> text.substring(from, to).trim() }.toList()
}

private val SIZES = List(14) { 1f - it * 0.05f }
