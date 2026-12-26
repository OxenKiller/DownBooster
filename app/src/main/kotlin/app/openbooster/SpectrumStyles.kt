// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.TypedValue
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * What the spectrum shows. The names are saved, so keep them. All of it comes from the music as it is before
 * the boost: [levels] are for how loud it is, the others for its deep to high notes.
 */
enum class SpectrumStyle(val label: Int, val height: Int = 64, val levels: Boolean = false) {
    BARS(R.string.spectrum_bars), WAVE(R.string.spectrum_wave), CIRCLE(R.string.shape_circle, 160), DOTS(R.string.spectrum_dots),
    LEVELS(R.string.spectrum_levels, levels = true), NEEDLE(R.string.spectrum_needle, 150, levels = true),
}

/** Draws every [SpectrumStyle] but the bars, which [SpectrumView] does itself. */
class SpectrumPainter(private val context: Context, private val style: SpectrumStyle, private val color: Int) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.themeColor(R.attr.obText)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, context.resources.displayMetrics)
    }
    private val density = context.resources.displayMetrics.density
    private val back = context.themeColor(R.attr.obBackground)
    private val track = context.themeColor(R.attr.obTrack)
    private val dim = context.themeColor(R.attr.obTextDim)
    private val path = Path()
    private val box = RectF()
    private val peakName = context.say(R.string.level_peak)
    private val averageName = context.say(R.string.level_average)

    /** Blue and orange can be told apart by nearly everyone, and the stripes by all. */
    private val quiet: Int
    private val loud: Int

    init {
        val dark = Color.luminance(back) < 0.18f
        quiet = if (!Looks.safeMeters) color else if (dark) 0xFF56B4E9.toInt() else 0xFF0072B2.toInt()
        loud = if (!Looks.safeMeters) context.themeColor(R.attr.obText) else if (dark) 0xFFE69F00.toInt() else 0xFF9A4F00.toInt()
    }

    /** [notes] from deep to high, each from 0 to 1. [peak] and [average] in dB below the loudest that is possible. */
    fun draw(canvas: Canvas, w: Float, h: Float, notes: FloatArray, peak: Float, average: Float) {
        paint.style = Paint.Style.FILL
        paint.color = color
        when (style) {
            SpectrumStyle.BARS -> Unit
            SpectrumStyle.WAVE -> wave(canvas, w, h, notes)
            SpectrumStyle.CIRCLE -> circle(canvas, w, h, notes)
            SpectrumStyle.DOTS -> dots(canvas, w, h, notes)
            SpectrumStyle.LEVELS -> levels(canvas, w, h, peak, average)
            SpectrumStyle.NEEDLE -> needle(canvas, w, h, peak, average)
        }
    }

    private fun strength(db: Float) = ((db - SILENT) / -SILENT).coerceIn(0f, 1f)

    private fun wave(canvas: Canvas, w: Float, h: Float, notes: FloatArray) {
        val slot = w / (notes.size - 1)
        val middle = h / 2
        path.rewind()
        path.moveTo(0f, middle - notes[0] * middle)
        fun to(i: Int, before: Int, side: Int) {
            val y = middle - side * (notes[i] * middle).coerceAtLeast(density)
            val old = middle - side * (notes[before] * middle).coerceAtLeast(density)
            path.cubicTo((i + before) / 2f * slot, old, (i + before) / 2f * slot, y, i * slot, y)
        }
        for (i in 1 until notes.size) to(i, i - 1, 1)
        path.lineTo(w, middle + notes.last() * middle)
        for (i in notes.size - 2 downTo 0) to(i, i + 1, -1)
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun circle(canvas: Canvas, w: Float, h: Float, notes: FloatArray) {
        val inner = h * 0.22f
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = h * 0.025f
        // The same on both sides, from the deep notes below to the high ones above.
        for ((i, note) in notes.withIndex()) for (side in SIDES) {
            val turned = PI / 2 + side * PI * (i + 0.5) / notes.size
            val dx = cos(turned).toFloat()
            val dy = sin(turned).toFloat()
            val end = inner + (0.02f + note * 0.24f) * h
            canvas.drawLine(w / 2 + dx * inner, h / 2 + dy * inner, w / 2 + dx * end, h / 2 + dy * end, paint)
        }
    }

    private fun dots(canvas: Canvas, w: Float, h: Float, notes: FloatArray) {
        val slot = w / notes.size
        val each = h / ROWS
        val size = minOf(slot, each) * 0.36f
        for ((i, note) in notes.withIndex()) for (row in 0 until ROWS) {
            val on = note * ROWS > row + 0.4f
            paint.color = if (on) color else track
            canvas.drawCircle((i + 0.5f) * slot, h - (row + 0.5f) * each, if (on) size else size * 0.6f, paint)
        }
    }

    private val written = mutableMapOf<Int, String>()

    /** Kept, because the same few hundred texts are drawn again and again. */
    private fun db(value: Float) = if (value <= SILENT) "–" else written.getOrPut((value * 10).roundToInt()) { context.say(R.string.db, value) }

    private fun levels(canvas: Canvas, w: Float, h: Float, peak: Float, average: Float) {
        val label = maxOf(letters.measureText(peakName), letters.measureText(averageName)) + 12 * density
        val value = letters.measureText(db(-88.8f)) + 12 * density
        val each = h / 2
        for (i in 0..1) {
            val name = if (i == 0) peakName else averageName
            val level = if (i == 0) peak else average
            val top = (i + 0.2f) * each
            val bottom = (i + 0.8f) * each
            val line = (top + bottom) / 2 - (letters.ascent() + letters.descent()) / 2
            letters.textAlign = Paint.Align.LEFT
            canvas.drawText(name, 0f, line, letters)
            letters.textAlign = Paint.Align.RIGHT
            canvas.drawText(db(level), w, line, letters)
            val left = label
            val room = (w - label - value).coerceAtLeast(1f)
            paint.color = track
            canvas.drawRect(left, top, left + room, bottom, paint)
            val end = left + room * strength(level)
            val limit = left + room * strength(LOUD)
            paint.color = quiet
            canvas.drawRect(left, top, minOf(end, limit), bottom, paint)
            if (end > limit) {
                paint.color = loud
                canvas.drawRect(limit, top, end, bottom, paint)
                if (Looks.safeMeters) stripes(canvas, limit, top, end, bottom)
            }
        }
    }

    private fun stripes(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float) {
        canvas.save()
        canvas.clipRect(left, top, right, bottom)
        paint.color = back
        paint.strokeWidth = 2 * density
        var x = left - (bottom - top)
        while (x < right) {
            canvas.drawLine(x, bottom, x + bottom - top, top, paint)
            x += 6 * density
        }
        canvas.restore()
    }

    private fun needle(canvas: Canvas, w: Float, h: Float, peak: Float, average: Float) {
        val r = minOf(h * 0.95f, w * 0.6f)
        val x = w / 2
        val y = h * 1.02f
        fun angle(db: Float) = 270 - SPREAD + 2 * SPREAD * strength(db)
        box.set(x - r * 0.8f, y - r * 0.8f, x + r * 0.8f, y + r * 0.8f)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.BUTT
        paint.strokeWidth = 3 * density
        paint.color = quiet
        canvas.drawArc(box, angle(SILENT), angle(LOUD) - angle(SILENT), false, paint)
        paint.color = loud
        paint.strokeWidth = 8 * density // Thicker too, not only another color.
        canvas.drawArc(box, angle(LOUD), angle(0f) - angle(LOUD), false, paint)
        letters.textAlign = Paint.Align.CENTER
        for (mark in MARKS) {
            val turned = Math.toRadians(angle(mark.toFloat()).toDouble())
            canvas.drawText(mark.toString(), x + cos(turned).toFloat() * r * 0.92f, y + sin(turned).toFloat() * r * 0.9f, letters)
        }
        fun hand(db: Float, width: Float, color: Int, from: Float) {
            val turned = Math.toRadians(angle(db).toDouble())
            val dx = cos(turned).toFloat()
            val dy = sin(turned).toFloat()
            paint.strokeWidth = width * density
            paint.color = color
            canvas.drawLine(x + dx * r * from, y + dy * r * from, x + dx * r * 0.78f, y + dy * r * 0.78f, paint)
        }
        hand(peak, 2f, dim, 0.62f) // Short: the loudest moments. Long: the average.
        hand(average, 3f, letters.color, 0.12f)
        canvas.drawText(averageName + " " + db(average), x, y - r * 0.3f, letters)
    }

    companion object {
        /** In dB: the quietest and the start of the loud part of the meters. */
        const val SILENT = -60f
        private const val LOUD = -6f
        private const val SPREAD = 50f
        private const val ROWS = 8
        private val SIDES = listOf(-1, 1)
        private val MARKS = listOf(-60, -40, -20, -6, 0)
    }
}
