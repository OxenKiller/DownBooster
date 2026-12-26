// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.sin

/** How a dial is drawn. The names are saved, so keep them. */
enum class KnobStyle(val label: Int) {
    PLAIN(R.string.knob_plain), VINTAGE(R.string.preset_old_radio), MINIMAL(R.string.knob_minimal),
    NEON(R.string.knob_neon),
}

/** Draws every [KnobStyle] but the plain one, which [KnobView] does itself. */
class KnobPainter(context: Context, private val style: KnobStyle) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val track = context.themeColor(R.attr.obTrack)
    private val plain = context.themeColor(R.attr.obText)
    private val dim = context.themeColor(R.attr.obTextDim)
    private val box = RectF()

    /** The color for the text in the middle. */
    var ink = plain
        private set
    /** The color for the small text. */
    var smallInk = dim
        private set

    private lateinit var canvas: Canvas
    private var x = 0f
    private var y = 0f
    private var r = 0f

    /** [part] of the way from the lowest to the highest value, with [color] for what is lit. */
    fun draw(canvas: Canvas, x: Float, y: Float, r: Float, part: Float, color: Int, on: Boolean) {
        this.canvas = canvas
        this.x = x
        this.y = y
        this.r = r
        ink = if (on) plain else dim
        smallInk = dim
        val angle = KnobView.START + KnobView.SWEEP * part
        when (style) {
            KnobStyle.PLAIN -> Unit
            KnobStyle.VINTAGE -> vintage(angle, color, on)
            KnobStyle.MINIMAL -> {
                arc(0.92f, 0.035f, KnobView.SWEEP, track)
                arc(0.92f, 0.035f, KnobView.SWEEP * part, color)
                dot(angle, 0.92f, 0.06f, color)
            }
            KnobStyle.NEON -> {
                arc(0.9f, 0.02f, KnobView.SWEEP, track)
                if (on) for ((width, strength) in GLOW) arc(0.9f, width, KnobView.SWEEP * part, faded(color, strength))
                arc(0.9f, 0.05f, KnobView.SWEEP * part, color)
                ring(0.7f, 0.05f, faded(color, if (on) 60 else 30))
                ring(0.7f, 0.015f, color)
            }
        }
    }

    private fun vintage(angle: Float, color: Int, on: Boolean) {
        for (i in 0..10) ray(KnobView.START + KnobView.SWEEP * i / 10, 0.9f, 1.02f, 0.03f, dim)
        disc(0.8f, 0xFF2B211B.toInt())
        for (i in 0 until 36) ray(angle + i * 10, 0.72f, 0.79f, 0.035f, 0xFF4A3A30.toInt())
        val cap = if (on) 0xFFE8D9B5.toInt() else 0xFFB3AB98.toInt()
        disc(0.6f, cap)
        ring(0.6f, 0.03f, 0xFFB89B5E.toInt())
        ray(angle, 0.64f, 0.88f, 0.06f, color)
        ink = 0xFF2B1D10.toInt()
        smallInk = 0xFF4A3A2A.toInt()
    }

    private fun around(size: Float) = box.set(x - r * size, y - r * size, x + r * size, y + r * size)

    private fun disc(size: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawCircle(x, y, r * size, paint)
    }

    private fun ring(size: Float, width: Float, color: Int) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * width
        paint.color = color
        canvas.drawCircle(x, y, r * size, paint)
    }

    private fun arc(size: Float, width: Float, sweep: Float, color: Int) {
        if (sweep <= 0f) return
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * width
        paint.color = color
        around(size)
        canvas.drawArc(box, KnobView.START, sweep, false, paint)
    }

    private fun ray(angle: Float, from: Float, to: Float, width: Float, color: Int) {
        val turned = Math.toRadians(angle.toDouble())
        val dx = cos(turned).toFloat() * r
        val dy = sin(turned).toFloat() * r
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * width
        paint.color = color
        canvas.drawLine(x + dx * from, y + dy * from, x + dx * to, y + dy * to, paint)
    }

    private fun dot(angle: Float, from: Float, size: Float, color: Int) {
        val turned = Math.toRadians(angle.toDouble())
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawCircle(x + cos(turned).toFloat() * r * from, y + sin(turned).toFloat() * r * from, r * size, paint)
    }

    private fun faded(color: Int, strength: Int) = Color.argb(strength, Color.red(color), Color.green(color), Color.blue(color))

    private companion object {
        /** Width and strength of each layer of light. */
        val GLOW = listOf(0.2f to 28, 0.14f to 46, 0.09f to 80)
    }
}
