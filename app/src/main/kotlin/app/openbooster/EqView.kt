// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.roundToInt

/** The equalizer curve as bars. Drag across it to draw a new curve, or tap a band twice to put it back to 0. */
class EqView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    var bands = EqBands(listOf(1000f), -15f, 15f)
        set(value) {
            field = value
            widest = 0f
            gains = List(value.hz.size) { 0f }
            selected = 0
        }
    var gains = listOf(0f)
        set(value) { field = value; invalidate() }
    var selected = 0
        set(value) { field = value; invalidate() }
    var onDraw: (List<Float>) -> Unit = {}
    /** Called when a finger brings a band to exactly 0 dB. */
    var onZero: () -> Unit = {}
    /** Bands that keep their value. */
    var locked = emptySet<Int>()
        set(value) { if (field != value) { field = value; invalidate() } }
    /** Bands that move together when one of them is dragged. */
    var together = emptySet<Int>()
        set(value) { if (field != value) { field = value; invalidate() } }
    /** Steps of 0.1 dB instead of 0.5. */
    var fine = false
    /** A color each for bass, voices and treble. */
    var colored = false
        set(value) { if (field != value) { field = value; invalidate() } }
    /** Another curve to compare with. */
    var other: List<Float>? = null
        set(value) { if (field != value) { field = value; invalidate() } }
    /** What the phone really plays, as (Hz, left dB, right dB). */
    var played: List<Triple<Float, Float, Float>>? = null
        set(value) { if (field != value) { field = value; invalidate() } }
    /** How loud the music is in each band now, from 0 to 1. */
    var music: FloatArray? = null
        set(value) { field = value; invalidate() }
    /** Called at once when the page is closed. Android calls [onVisibilityChanged] before this exists. */
    var onHidden: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    /** The labels grow with the text of the phone, as far as there is room for them. */
    private val textScale = density * resources.configuration.fontScale.coerceIn(1f, 1.5f)
    private val labelSpace = 38 * textScale
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Path()
    /** Marks 0 dB, over full and empty bars alike. */
    private val zero = Paint().apply { color = context.themeColor(R.attr.obBackground); strokeWidth = 2 * density }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.themeColor(R.attr.obTextDim)
        textSize = 12 * textScale
        textAlign = Paint.Align.CENTER
    }
    private val track = context.themeColor(R.attr.obTrack)
    private val accent = Theme.exact(context, Part.EQ) ?: context.themeColor(R.attr.obAccent)
    private val plain = context.themeColor(R.attr.obText)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2 * density; strokeJoin = Paint.Join.ROUND }
    private val dashes = DashPathEffect(floatArrayOf(6 * density, 4 * density), 0f)
    private val zoneNames = Zone.entries.associateWith { context.say(it.label) }
    private val regionColors = Region.entries.associateWith { shade(accent, it) }

    /** The room that the longest label needs, or 0 until it is measured. */
    private var widest = 0f
    private var tapAt = 0L
    private var tapBand = -1
    private var tapStart = 0
    /** The second tap of two: its finger must not draw. */
    private var tappedTwice = false
    /** The curve when a drag of [together] began. */
    private var dragFrom: List<Float>? = null
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.themeColor(R.attr.obBackground) }
    private var lastBand = 0
    private var lastGain = 0f
    private var yDown = 0f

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
            bar.color = if (i == selected) plain else if (colored) regionColors.getValue(Zone.of(bands.hz[i]).region) else accent
            if (i in locked) bar.alpha = 110
            canvas.drawRect(left, y(db), right, bottom, bar)
            music?.getOrNull(i)?.let {
                bar.color = label.color
                bar.alpha = 90
                canvas.drawRect(left, bottom * (1 - it), right, bottom, bar)
            }
            canvas.restore()
            if (i in together) {
                bar.color = label.color
                canvas.drawCircle((left + right) / 2, 8 * density, 3 * density, bar)
            }
            if (i in locked) canvas.drawRect((left + right) / 2 - 4 * density, bottom - 12 * density, (left + right) / 2 + 4 * density, bottom - 5 * density, dot)
        }
        canvas.drawLine(0f, y(0f), width.toFloat(), y(0f), zero)
        drawLines(canvas)
        if (widest == 0f) widest = bands.hz.maxOf { label.measureText(name(it)) } + 3 * density
        val every = maxOf((gains.size + 9) / 10, ceil(widest / each).toInt()) // At most ten labels, and only as many as fit.
        for (i in gains.indices step every) canvas.drawText(name(bands.hz[i]), x(i), height - 22 * textScale, label)
        drawNames(canvas)
    }

    /** The compared curve is dashed. What the phone really plays is a full line, or two when the ears differ. */
    private fun drawLines(canvas: Canvas) {
        other?.takeIf { it.size == gains.size }?.let { curve ->
            line.pathEffect = dashes
            line.color = plain
            draw(canvas, curve.mapIndexed { i, db -> x(i) to db })
        }
        played?.let { points ->
            line.pathEffect = null
            line.color = plain
            line.alpha = 200
            draw(canvas, points.map { (hz, left, _) -> x(hz) to left })
            if (points.any { it.second != it.third }) {
                line.alpha = 110
                draw(canvas, points.map { (hz, _, right) -> x(hz) to right })
            }
        }
    }

    private fun draw(canvas: Canvas, points: List<Pair<Float, Float>>) {
        shape.rewind()
        points.forEachIndexed { i, (x, db) ->
            val y = y(db).coerceIn(0f, height - labelSpace)
            if (i == 0) shape.moveTo(x, y) else shape.lineTo(x, y)
        }
        canvas.drawPath(shape, line)
    }

    /** A plain name under each range that has bands, as large as fits. None where it would be too small to read. */
    private fun drawNames(canvas: Canvas) {
        val size = label.textSize
        bands.hz.indices.groupBy { Zone.of(bands.hz[it]) }.forEach { (zone, its) ->
            val name = zoneNames.getValue(zone)
            val space = width.toFloat() * its.size / gains.size - 4 * density
            label.textSize = minOf(size, size * space / label.measureText(name)).coerceAtLeast(1f)
            if (label.textSize >= LEAST_TEXT * density) canvas.drawText(name, (x(its.first()) + x(its.last())) / 2, height - 5 * textScale, label)
            label.textSize = size
        }
    }

    /** Where [hz] belongs between the bars. */
    private fun x(hz: Float): Float {
        val all = bands.hz
        if (all.size < 2) return width / 2f
        val i = (all.indexOfFirst { it > hz }.let { if (it < 0) all.size else it } - 1).coerceIn(0, all.size - 2)
        return (x(i) + (x(i + 1) - x(i)) * ln(hz / all[i]) / ln(all[i + 1] / all[i])).coerceIn(0f, width.toFloat())
    }

    override fun onVisibilityChanged(changed: View, visibility: Int) {
        super.onVisibilityChanged(changed, visibility)
        if (visibility != VISIBLE) onHidden?.invoke()
    }

    // Screen readers use the band and gain buttons below the curve instead.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                lastBand = bandAt(event.x)
                tappedTwice = lastBand == tapBand && event.eventTime - tapAt < ViewConfiguration.getDoubleTapTimeout()
                tapBand = lastBand
                tapAt = event.eventTime
                tapStart = lastBand
                if (lastBand in together) selected = lastBand
                dragFrom = gains.takeIf { lastBand in together }
                if (tappedTwice) {
                    tapBand = -1
                    val all = if (lastBand in together) together else setOf(lastBand)
                    selected = lastBand
                    move(gains.mapIndexed { i, db -> if (i in all) 0f else db })
                    onDraw(gains)
                    return true
                }
                lastGain = gainAt(event.y)
                yDown = event.y
                drawTo(event.x, event.y)
            }
            MotionEvent.ACTION_MOVE -> {
                if (tappedTwice) return true
                if (abs(event.y - yDown) > ViewConfiguration.get(context).scaledTouchSlop || bandAt(event.x) != tapBand) tapBand = -1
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
        if (abs(y - y(0f)) < CATCH * density) return 0f // Easy to find again, however small the steps are.
        return rounded((0.5f - y / (height - labelSpace)) * span + middle).coerceIn(bands.minDb, bands.maxDb)
    }

    private fun rounded(db: Float) = if (fine) Eq.tenth(db) else (db * 2).roundToInt() / 2f

    /** Shows [new], except for bands that are locked. */
    private fun move(new: List<Float>) {
        val old = gains
        gains = new.mapIndexed { i, db -> if (i in locked) old[i] else db }
        if (old[selected] != 0f && gains[selected] == 0f) onZero()
    }

    /** Moves all bands of [together] by the same amount, as far as every one of them can go. */
    private fun moveTogether(from: List<Float>, y: Float) {
        val its = (together - locked).map { from[it] }
        if (its.isEmpty()) return
        val by = (gainAt(y) - from[tapStart]).coerceIn(bands.minDb - its.min(), bands.maxDb - its.max())
        move(from.mapIndexed { i, db -> if (i in together) Eq.tenth(db + by) else db })
    }

    /** Fills every band the finger passed since the last event, so fast strokes leave no gaps. */
    private fun drawTo(x: Float, y: Float) {
        dragFrom?.let { return moveTogether(it, y) }
        val band = bandAt(x)
        val gain = gainAt(y)
        val new = gains.toMutableList()
        val step = if (band >= lastBand) 1 else -1
        var i = lastBand
        while (i != band) {
            val t = (i - lastBand) / (band - lastBand).toFloat()
            new[i] = rounded(lastGain + (gain - lastGain) * t)
            i += step
        }
        new[band] = gain
        selected = band
        move(new)
        lastBand = band
        lastGain = gain
    }

    private fun name(hz: Float) =
        if (hz >= 1000) "${(hz / 100).roundToInt() / 10f}k".replace(".0k", "k") else hz.roundToInt().toString()

    private companion object {
        /** How near a finger must be to 0 dB to end up exactly there, in dp. */
        const val CATCH = 5
        /** In dp. */
        const val LEAST_TEXT = 7

        /** Neighbours of the accent color, or lighter and darker ones when it is gray. */
        fun shade(accent: Int, region: Region): Int {
            val by = region.ordinal - Region.VOICES.ordinal
            val hsv = FloatArray(3).also { Color.colorToHSV(accent, it) }
            if (hsv[1] < 0.15f) hsv[2] = (hsv[2] * (1 + by * 0.25f)).coerceIn(0.3f, 1f) else hsv[0] = (hsv[0] + by * 40 + 360) % 360
            return Color.HSVToColor(hsv)
        }
    }
}
