// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.roundToInt

/** The equalizer curve as bars. Drag across it to draw a new curve. */
class EqView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    var bands = EqBands(listOf(1000f), -15f, 15f)
        set(value) {
            field = value
            gains = List(value.hz.size) { 0f }
            selected = 0
        }
    var gains = listOf(0f)
        set(value) { field = value; invalidate() }
    var selected = 0
        set(value) { field = value; invalidate() }
    var onDraw: (List<Float>) -> Unit = {}

    private val density = resources.displayMetrics.density
    private val labelSpace = 20 * density
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Path()
    /** Marks 0 dB, over full and empty bars alike. */
    private val zero = Paint().apply { color = context.themeColor(R.attr.obBackground); strokeWidth = 2 * density }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.themeColor(R.attr.obTextDim)
        textSize = 12 * density
        textAlign = Paint.Align.CENTER
    }
    private val track = context.themeColor(R.attr.obTrack)
    private val accent = Theme.exact(context, Part.EQ) ?: context.themeColor(R.attr.obAccent)
    private val plain = context.themeColor(R.attr.obText)
    private var lastBand = 0
    private var lastGain = 0f

    private fun x(band: Int) = width * (band + 0.5f) / gains.size
    private val span get() = (bands.maxDb - bands.minDb) * 1.1f
    private val middle get() = (bands.maxDb + bands.minDb) / 2
    private fun y(db: Float) = (height - labelSpace) * (0.5f - (db - middle) / span)

    override fun onDraw(canvas: Canvas) {
        val each = width.toFloat() / gains.size
        val gap = minOf(each * 0.18f, 6 * density)
        val round = minOf((each - gap) / 2, 14 * density)
        val bottom = height - labelSpace
        gains.forEachIndexed { i, db ->
            val (left, right) = i * each + gap / 2 to (i + 1) * each - gap / 2
            shape.rewind()
            shape.addRoundRect(left, 0f, right, bottom, round, round, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(shape)
            bar.color = track
            canvas.drawRect(left, 0f, right, bottom, bar)
            bar.color = if (i == selected) plain else accent
            canvas.drawRect(left, y(db), right, bottom, bar)
            canvas.restore()
        }
        canvas.drawLine(0f, y(0f), width.toFloat(), y(0f), zero)
        val every = (gains.size + 9) / 10 // At most ten labels fit.
        for (i in gains.indices step every) canvas.drawText(name(bands.hz[i]), x(i), height - 4 * density, label)
    }

    // Screen readers use the band and gain buttons below the curve instead.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                lastBand = bandAt(event.x)
                lastGain = gainAt(event.y)
                drawTo(event.x, event.y)
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.historySize) drawTo(event.getHistoricalX(i), event.getHistoricalY(i))
                drawTo(event.x, event.y)
            }
            else -> return true
        }
        onDraw(gains)
        return true
    }

    private fun bandAt(x: Float) = (x / width * gains.size).toInt().coerceIn(gains.indices)

    private fun gainAt(y: Float): Float {
        val db = (0.5f - y / (height - labelSpace)) * span + middle
        return ((db * 2).roundToInt() / 2f).coerceIn(bands.minDb, bands.maxDb)
    }

    /** Fills every band the finger passed since the last event, so fast strokes leave no gaps. */
    private fun drawTo(x: Float, y: Float) {
        val band = bandAt(x)
        val gain = gainAt(y)
        val new = gains.toMutableList()
        val step = if (band >= lastBand) 1 else -1
        var i = lastBand
        while (i != band) {
            val t = (i - lastBand) / (band - lastBand).toFloat()
            new[i] = ((lastGain + (gain - lastGain) * t) * 2).roundToInt() / 2f
            i += step
        }
        new[band] = gain
        gains = new
        selected = band
        lastBand = band
        lastGain = gain
    }

    private fun name(hz: Float) =
        if (hz >= 1000) "${(hz / 100).roundToInt() / 10f}k".replace(".0k", "k") else hz.roundToInt().toString()
}
