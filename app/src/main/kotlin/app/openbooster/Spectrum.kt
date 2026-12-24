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

/** Optional bars that follow the music. Android measures them before the boost is added. */
class SpectrumView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Theme.exact(context, Part.SPECTRUM) ?: context.themeColor(R.attr.obAccent) }
    private val bars = FloatArray(BARS)
    /** What is on screen: glides to [bars] on every frame, as those change only 20 times a second. */
    private val drawn = FloatArray(BARS)
    private var drawnAt = 0L
    private var visualizer: Visualizer? = null
    private var fft = ByteArray(0)

    private val tick = object : Runnable {
        override fun run() {
            val source = visualizer ?: return
            if (source.getFft(fft) == Visualizer.SUCCESS) measure(source.samplingRate / 1000)
            if (!bars.contentEquals(drawn)) invalidate() // Nothing to draw in silence.
            postDelayed(this, 50)
        }
    }

    /** Returns false when the phone refuses. Needs the microphone permission. */
    fun start(): Boolean {
        if (visualizer != null) return true
        try {
            visualizer = Visualizer(0).apply {
                captureSize = Visualizer.getCaptureSizeRange()[1]
                scalingMode = Visualizer.SCALING_MODE_NORMALIZED
                fft = ByteArray(captureSize)
                enabled = true
            }
        } catch (e: RuntimeException) {
            Log.w("OpenBooster", "Spectrum unavailable", e)
            stop()
            return false
        }
        post(tick)
        return true
    }

    fun stop() {
        removeCallbacks(tick)
        visualizer?.release()
        visualizer = null
        bars.fill(0f)
        drawn.fill(0f)
        invalidate()
    }

    /** Made-up bars, for a preview without listening. */
    fun showExample() {
        for (i in bars.indices) bars[i] = 0.35f + 0.3f * kotlin.math.sin(i * 0.9f)
        bars.copyInto(drawn)
        invalidate()
    }

    private fun measure(rate: Int) {
        val hzPerBin = rate.toFloat() / fft.size
        for (i in 0 until BARS) {
            val from = (EDGES_HZ[i] / hzPerBin).toInt().coerceIn(1, fft.size / 2 - 1)
            val to = (EDGES_HZ[i + 1] / hzPerBin).toInt().coerceIn(from + 1, fft.size / 2)
            var peak = 0f
            for (bin in from until to) peak = maxOf(peak, hypot(fft[2 * bin].toFloat(), fft[2 * bin + 1].toFloat()))
            val height = sqrt(peak / 128).coerceIn(0f, 1f) // Loud notes stand out, quiet ones still show.
            bars[i] = maxOf(height, bars[i] - 0.08f) // Rise at once, fall slowly.
        }
    }

    override fun onDraw(canvas: Canvas) {
        val slot = width / BARS.toFloat()
        if (glide()) postInvalidateOnAnimation()
        drawn.forEachIndexed { i, h ->
            canvas.drawRect(i * slot + slot * 0.15f, height * (1 - h) - 2, (i + 1) * slot - slot * 0.15f, height.toFloat(), paint)
        }
    }

    /** Moves the bars on by the time since the last frame. Returns true while they are still moving. */
    private fun glide(): Boolean {
        val now = SystemClock.uptimeMillis()
        val part = 1 - exp(-(now - drawnAt).coerceIn(0, 50) / 30f)
        drawnAt = now
        var moving = false
        for (i in drawn.indices) {
            val left = bars[i] - drawn[i]
            if (abs(left) < 0.004f) drawn[i] = bars[i] else {
                drawn[i] += left * part
                moving = true
            }
        }
        return moving
    }

    private companion object {
        const val BARS = 24
        /** Between the bars, from 40 Hz to 16 kHz. */
        val EDGES_HZ = FloatArray(BARS + 1) { 40f * 400f.pow(it / BARS.toFloat()) }
    }
}
