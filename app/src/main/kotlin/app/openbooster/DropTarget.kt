// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.TypedValue
import android.view.View

/** A see-through circle to drop the floating button on, with its [name] above. [size] is the circle's, in pixels. */
@SuppressLint("ViewConstructor") // Made in code only.
class DropTarget(context: Context, val kind: Kind, private val size: Int, private val accent: Int) : View(context) {
    enum class Kind(val label: Int) { HIDE(R.string.floating_hide), OFF(R.string.floating_off) }

    /** The finger is on it. */
    var lit = false
        set(new) { field = new; invalidate() }

    private val name = context.getString(kind.label)
    private val density = resources.displayMetrics.density
    private val back = context.themeColor(R.attr.obBackground)
    private val text = context.themeColor(R.attr.obText)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = text
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics)
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO // The button has actions for both.
    }

    /** Where the middle of the circle is within this view: the label needs room above, and the circle to grow. */
    val middleY = (size * GROWN / 2 + letters.textSize * 2f).toInt()
    val fullHeight = middleY + (size * GROWN / 2).toInt()
    val fullWidth = size * 3 / 2

    override fun onDraw(canvas: Canvas) {
        val x = width / 2f
        val y = middleY.toFloat()
        val r = size / 2f * (if (lit) GROWN else 1f) - density
        paint.style = Paint.Style.FILL
        paint.color = clear(if (lit) accent else back, if (lit) 0xE6 else 0xA6)
        canvas.drawCircle(x, y, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2 * density
        paint.color = clear(accent, 0xCC)
        canvas.drawCircle(x, y, r, paint)

        paint.color = if (lit) Colors.strongest(accent) else text
        paint.strokeWidth = size * 0.05f
        val part = size * 0.14f
        when (kind) {
            Kind.HIDE -> {
                canvas.drawLine(x - part, y - part, x + part, y + part, paint)
                canvas.drawLine(x - part, y + part, x + part, y - part, paint)
            }
            Kind.OFF -> { // The usual sign for power.
                val round = size * 0.17f
                canvas.drawArc(x - round, y - round, x + round, y + round, -50f, 280f, false, paint)
                canvas.drawLine(x, y - round * 1.25f, x, y - round * 0.2f, paint)
            }
        }
        val edge = letters.textSize * 0.55f
        letters.textScaleX = minOf(1f, (width - 2 * edge) / (letters.measureText(name) / letters.textScaleX).coerceAtLeast(1f))
        val line = letters.textSize * 1.25f
        val half = letters.measureText(name) / 2 + edge
        // Something behind the words, to read them on any wallpaper or icon.
        paint.style = Paint.Style.FILL
        paint.color = clear(back, 0xD9)
        canvas.drawRoundRect(x - half, line - letters.textSize * 1.15f, x + half, line + letters.textSize * 0.45f, line, line, paint)
        canvas.drawText(name, x, line, letters)
    }

    private fun clear(color: Int, alpha: Int) = color and 0xFFFFFF or (alpha shl 24)

    private companion object {
        const val GROWN = 1.25f
    }
}
