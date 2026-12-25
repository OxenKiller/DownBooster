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
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow

/** A curve over the whole range of the sound, with points to drag. Screen readers use the controls below it. */
class PointsView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    /** The curve in dB at any frequency. */
    var curve: (Float) -> Double = { 0.0 }
        set(value) { field = value; invalidate() }
    /** (Hz, dB) of each point. */
    var points = emptyList<Pair<Float, Float>>()
        set(value) { field = value; invalidate() }
    var selected = 0
        set(value) { field = value; invalidate() }
    var onSelect: (Int) -> Unit = {}
    var onMove: (hz: Float, db: Float) -> Unit = { _, _ -> }
    /** Two taps on the same point. */
    var onReset: () -> Unit = {}

    private val density = resources.displayMetrics.density
    private val textScale = density * resources.configuration.fontScale.coerceIn(1f, 1.5f)
    private val labelSpace = 20 * textScale
    private val accent = Theme.exact(context, Part.EQ) ?: context.themeColor(R.attr.obAccent)
    private val plain = context.themeColor(R.attr.obText)
    private val track = context.themeColor(R.attr.obTrack)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = accent; strokeWidth = 3 * density }
    private val thin = Paint().apply { color = context.themeColor(R.attr.obTextDim); strokeWidth = density; alpha = 90 }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.themeColor(R.attr.obTextDim)
        textSize = 12 * textScale
        textAlign = Paint.Align.CENTER
    }
    private val path = Path()
    private var held = false
    private var tapAt = 0L
    private var tapped = -1

    private val bottom get() = height - labelSpace
    private fun x(hz: Float) = width * ln(hz / LOW) / ln(HIGH / LOW)
    private fun hz(x: Float) = LOW * (HIGH / LOW).pow((x / width).coerceIn(0f, 1f))
    private fun y(db: Float) = bottom * (0.5f - db / (2 * SPAN))
    private fun db(y: Float) = ((0.5f - y / bottom) * 2 * SPAN).coerceIn(-MOST, MOST)

    override fun onDraw(canvas: Canvas) {
        fill.color = track
        canvas.drawRoundRect(0f, 0f, width.toFloat(), bottom, 14 * density, 14 * density, fill)
        // Down here the phone has only a few steps for everything.
        fill.color = plain
        fill.alpha = 22
        canvas.drawRect(0f, 0f, x(COARSE_HZ), bottom, fill)
        for (db in listOf(-12f, 0f, 12f)) canvas.drawLine(0f, y(db), width.toFloat(), y(db), thin)
        for ((hz, name) in LABELS) canvas.drawText(name, x(hz), height - 5 * textScale, label)

        path.rewind()
        for (i in 0..STEPS) {
            val at = width * i / STEPS.toFloat()
            val db = y(curve(hz(at)).toFloat()).coerceIn(0f, bottom)
            if (i == 0) path.moveTo(at, db) else path.lineTo(at, db)
        }
        canvas.drawPath(path, line)
        points.forEachIndexed { i, (hz, db) ->
            fill.color = if (i == selected) plain else accent
            canvas.drawCircle(x(hz), y(db), (if (i == selected) 11 else 8) * density, fill)
        }
    }

    @SuppressLint("ClickableViewAccessibility") // The controls below do the same.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || points.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val near = points.indices.minBy { hypot(x(points[it].first) - event.x, y(points[it].second) - event.y) }
                if (hypot(x(points[near].first) - event.x, y(points[near].second) - event.y) > REACH * density) return false
                parent.requestDisallowInterceptTouchEvent(true)
                val again = near == tapped && event.eventTime - tapAt < ViewConfiguration.getDoubleTapTimeout()
                tapped = near
                tapAt = event.eventTime
                held = false
                onSelect(near)
                if (again) onReset()
            }
            MotionEvent.ACTION_MOVE -> {
                // Choosing a point must not move it by accident.
                val (hz, db) = points.getOrNull(selected) ?: return true
                if (!held && hypot(x(hz) - event.x, y(db) - event.y) < SLACK * density) return true
                if (event.eventTime - tapAt < 80 && !held) return true
                held = true
                tapped = -1
                val gain = db(event.y)
                onMove(hz(event.x), if (abs(event.y - y(0f)) < CATCH * density) 0f else gain)
            }
        }
        return true
    }

    companion object {
        /** Below this, points that are close together melt into one on real phones. */
        const val COARSE_HZ = 300f
        const val MOST = 15f
        private const val LOW = 20f
        private const val HIGH = 20000f
        private const val SPAN = 18f
        private const val STEPS = 160
        private const val REACH = 44
        private const val SLACK = 10
        private const val CATCH = 5
        private val LABELS = listOf(50f to "50", 200f to "200", 1000f to "1k", 4000f to "4k", 12000f to "12k")
    }
}
