// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.TypedValue
import android.view.View
import android.view.animation.DecelerateInterpolator

/** A see-through circle to drop the floating button on, with its [name] above. [size] is the circle's, in pixels. */
@SuppressLint("ViewConstructor") // Made in code only.
class DropTarget(context: Context, val kind: Kind, private val size: Int, private val accent: Int) : View(context) {
    enum class Kind(val label: Int) { HIDE(R.string.floating_hide), OFF(R.string.floating_off) }

    /** The finger is on it. */
    var lit = false
        set(new) {
            if (field == new) return
            field = new
            grow.cancel()
            if (Stillness.wanted()) {
                grown = if (new) GROWN else 1f
                return invalidate()
            }
            grow.setFloatValues(grown, if (new) GROWN else 1f)
            grow.start()
        }
    private var grown = 1f
    private val grow = ValueAnimator().apply {
        duration = 60
        interpolator = DecelerateInterpolator()
        addUpdateListener {
            grown = it.animatedValue as Float
            invalidate()
        }
    }

    private val name = context.say(kind.label)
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
        val r = size / 2f * grown - density
        // Clear grey glass: what is behind stays visible, also with the finger on it.
        paint.style = Paint.Style.FILL
        paint.color = if (lit) clear(accent, 0x40) else clear(GREY, 0x26)
        canvas.drawCircle(x, y, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2 * density
        paint.color = if (lit) clear(accent, 0xFF) else clear(Color.WHITE, 0x80)
        canvas.drawCircle(x, y, r, paint)

        // White with a dark edge, to see the sign on any wallpaper or icon.
        val line = size * 0.05f
        paint.strokeWidth = line + 2 * density
        paint.color = clear(Color.BLACK, 0x99)
        drawSign(canvas, x, y)
        paint.strokeWidth = line
        paint.color = Color.WHITE
        drawSign(canvas, x, y)
        drawName(canvas, x)
    }

    private fun drawSign(canvas: Canvas, x: Float, y: Float) {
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
    }

    private fun drawName(canvas: Canvas, x: Float) {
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

    override fun onDetachedFromWindow() {
        grow.cancel()
        super.onDetachedFromWindow()
    }

    private fun clear(color: Int, alpha: Int) = color and 0xFFFFFF or (alpha shl 24)

    private companion object {
        const val GROWN = 1.25f
        const val GREY = 0x808080
    }
}
