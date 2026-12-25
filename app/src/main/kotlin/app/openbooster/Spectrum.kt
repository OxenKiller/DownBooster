// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.media.audiofx.Visualizer
import android.os.SystemClock
import android.util.AttributeSet
import android.util.Log
import android.view.View
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sqrt

/** Optional bars, or another picture, that follow the music. Android measures them before the boost is added. */
class SpectrumView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Theme.exact(context, Part.SPECTRUM) ?: context.themeColor(R.attr.obAccent) }
    private val style = Looks.spectrum
    private val painter = if (style == SpectrumStyle.BARS) null else SpectrumPainter(context, style, paint.color)
    private val calm get() = Stillness.wanted()
    private val bars = FloatArray(BARS)
    /** What is on screen: glides to [bars] on every frame, as those change only 20 times a second. */
    private val drawn = FloatArray(BARS)
    private var drawnAt = 0L
    private var visualizer: Visualizer? = null
    /** Between [start] and [stop]. It listens only while the view is also part of a screen. */
    private var wanted = false
    private var fft = ByteArray(0)
    private val loudness = Visualizer.MeasurementPeakRms()
    /** In dB below the loudest that is possible, like what is on screen. */
    private var peak = SpectrumPainter.SILENT
    private var average = SpectrumPainter.SILENT
    private var drawnPeak = peak
    private var drawnAverage = average

    /** Called with each beat of the music, stronger ones closer to 1. */
    var onBeat: ((Float) -> Unit)? = null
        set(value) {
            field = value
            visualizer?.scalingMode = scaling
        }

    /** Android's own scaling makes every moment equally loud, and then a beat looks like the pause after it. */
    private val scaling get() = if (onBeat == null) Visualizer.SCALING_MODE_NORMALIZED else Visualizer.SCALING_MODE_AS_PLAYED
    /** The strongest of the last seconds, which fills the picture when nothing else scales it. */
    private var strongest = 0f
    private var usual = 0f
    private var beatAt = 0L

    private val tick = object : Runnable {
        override fun run() {
            val source = visualizer ?: return
            if (style.levels && source.getMeasurementPeakRms(loudness) == Visualizer.SUCCESS) measureLoudness()
            if ((!style.levels || onBeat != null) && source.getFft(fft) == Visualizer.SUCCESS) measure(source.samplingRate / 1000)
            if (!bars.contentEquals(drawn) || peak != drawnPeak || average != drawnAverage) invalidate() // Nothing to draw in silence.
            postDelayed(this, if (calm) 300 else 50)
        }
    }

    /** Returns false when the phone refuses. Needs the microphone permission. */
    fun start(): Boolean {
        wanted = true
        return !isAttachedToWindow || listen()
    }

    private fun listen(): Boolean {
        if (visualizer != null) return true
        try {
            visualizer = Visualizer(0).apply {
                captureSize = Visualizer.getCaptureSizeRange()[1]
                scalingMode = scaling
                fft = ByteArray(captureSize)
                if (style.levels) measurementMode = Visualizer.MEASUREMENT_MODE_PEAK_RMS
                enabled = true
            }
        } catch (e: RuntimeException) {
            Log.w("OpenBooster", "Spectrum unavailable", e)
            silence()
            return false
        }
        post(tick)
        return true
    }

    fun stop() {
        wanted = false
        silence()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (wanted) listen()
    }

    /** The part can be taken off the page while it is on, such as by simple mode. */
    override fun onDetachedFromWindow() {
        if (visualizer != null) silence()
        super.onDetachedFromWindow()
    }

    private fun silence() {
        removeCallbacks(tick)
        visualizer?.release()
        visualizer = null
        bars.fill(0f)
        drawn.fill(0f)
        peak = SpectrumPainter.SILENT
        average = peak
        drawnPeak = peak
        drawnAverage = peak
        invalidate()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) =
        if (painter == null) super.onMeasure(widthSpec, heightSpec)
        else setMeasuredDimension(MeasureSpec.getSize(widthSpec), (style.height * resources.displayMetrics.density).toInt())

    /** Made-up bars, for a preview without listening. */
    fun showExample() {
        for (i in bars.indices) bars[i] = 0.35f + 0.3f * kotlin.math.sin(i * 0.9f)
        bars.copyInto(drawn)
        example = true
        peak = -8f
        average = -20f
        drawnPeak = peak
        drawnAverage = average
        invalidate()
    }

    private var example = false

    /** The peak jumps up and sinks slowly, so that it can be read. The average is Android's own for each moment, evened out. */
    private fun measureLoudness() {
        val top = (loudness.mPeak / 100f).coerceIn(SpectrumPainter.SILENT, 0f)
        val now = (loudness.mRms / 100f).coerceIn(SpectrumPainter.SILENT, 0f)
        peak = maxOf(top, peak - 0.6f, SpectrumPainter.SILENT)
        average = if (now <= SpectrumPainter.SILENT && average < SpectrumPainter.SILENT + 1) now else average + (now - average) * 0.3f
    }

    /** A beat is when the bass is suddenly stronger than it usually is. */
    private fun listenForBeat(strength: Float) {
        val more = strength - usual
        usual += more * if (more > 0) 0.25f else 0.1f
        val now = SystemClock.uptimeMillis()
        if (more < 0.1f || now - beatAt < SHORTEST_BEAT_MS) return
        beatAt = now
        onBeat?.invoke((0.4f + more * 2).coerceAtMost(1f))
    }

    private fun measure(rate: Int) {
        val hzPerBin = rate.toFloat() / fft.size
        var bass = 0f
        val full = if (onBeat == null) FULL else strongest.coerceIn(FULL / 32, FULL)
        strongest *= 0.99f
        for (i in 0 until BARS) {
            val from = (EDGES_HZ[i] / hzPerBin).toInt().coerceIn(1, fft.size / 2 - 1)
            val to = (EDGES_HZ[i + 1] / hzPerBin).toInt().coerceIn(from + 1, fft.size / 2)
            var peak = 0f
            for (bin in from until to) peak = maxOf(peak, hypot(fft[2 * bin].toFloat(), fft[2 * bin + 1].toFloat()))
            strongest = maxOf(strongest, peak)
            val height = sqrt(peak / full).coerceIn(0f, 1f) // Loud notes stand out, quiet ones still show.
            if (EDGES_HZ[i] < BASS_HZ) bass = maxOf(bass, height)
            bars[i] = maxOf(height, bars[i] - 0.08f) // Rise at once, fall slowly.
        }
        if (onBeat != null) listenForBeat(bass)
    }

    override fun onDraw(canvas: Canvas) {
        val slot = width / BARS.toFloat()
        val moving = glide()
        // Some pictures move by themselves, but only while there is something to hear.
        val alive = style.alive && !calm && !example && (average > SpectrumPainter.SILENT || drawn.any { it > 0 })
        if (moving || alive) postInvalidateOnAnimation()
        if (painter != null) return painter.draw(canvas, width.toFloat(), height.toFloat(), drawn, drawnPeak, drawnAverage, SystemClock.uptimeMillis())
        drawn.forEachIndexed { i, h ->
            canvas.drawRect(i * slot + slot * 0.15f, height * (1 - h) - 2, (i + 1) * slot - slot * 0.15f, height.toFloat(), paint)
        }
    }

    /** Moves the bars on by the time since the last frame. Returns true while they are still moving. */
    private fun glide(): Boolean {
        val now = SystemClock.uptimeMillis()
        val part = if (calm) 1f else 1 - exp(-(now - drawnAt).coerceIn(0, 50) / 30f)
        drawnAt = now
        var moving = false
        for (i in drawn.indices) {
            val left = bars[i] - drawn[i]
            if (abs(left) < 0.004f) drawn[i] = bars[i] else {
                drawn[i] += left * part
                moving = true
            }
        }
        drawnPeak = if (abs(peak - drawnPeak) > 0.05f) drawnPeak + (peak - drawnPeak) * part else peak
        drawnAverage = if (abs(average - drawnAverage) > 0.05f) drawnAverage + (average - drawnAverage) * part else average
        return moving || peak != drawnPeak || average != drawnAverage
    }

    private companion object {
        const val BARS = 24
        const val BASS_HZ = 130f
        const val SHORTEST_BEAT_MS = 200L
        /** The most that Android gives for one frequency. */
        const val FULL = 128f
        /** Between the bars, from 40 Hz to 16 kHz. */
        val EDGES_HZ = FloatArray(BARS + 1) { 40f * 400f.pow(it / BARS.toFloat()) }
    }
}
