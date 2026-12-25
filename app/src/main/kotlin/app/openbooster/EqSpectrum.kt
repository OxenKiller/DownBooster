// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.media.audiofx.Visualizer
import android.util.Log
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Shows the music inside the bars of [view]. Only for users who already turned on the spectrum of the
 * Boost page, which asks for the permission. Android measures the sound before our changes.
 */
class EqSpectrum(private val view: EqView) {
    private var visualizer: Visualizer? = null
    private var fft = ByteArray(0)
    private var levels = FloatArray(0)
    /** Trying again with every change would only slow the page down. */
    private var refused = false

    private val tick = object : Runnable {
        override fun run() {
            val source = visualizer ?: return
            if (source.getFft(fft) == Visualizer.SUCCESS) measure(source.samplingRate / 1000f)
            view.postDelayed(this, 50)
        }
    }

    fun start() {
        if (visualizer != null || refused) return
        try {
            visualizer = Visualizer(0)
            visualizer?.apply { // Kept first, so that it is released if this fails.
                captureSize = Visualizer.getCaptureSizeRange()[1]
                scalingMode = Visualizer.SCALING_MODE_NORMALIZED
                fft = ByteArray(captureSize)
                enabled = true
            }
            view.post(tick)
        } catch (e: RuntimeException) {
            Log.w("OpenBooster", "No spectrum behind the equalizer", e)
            stop()
            refused = true
        }
    }

    fun stop() {
        view.removeCallbacks(tick)
        visualizer?.release()
        visualizer = null
        if (view.music != null) view.music = null
        levels = FloatArray(0)
    }

    private fun measure(rate: Float) {
        val hz = view.bands.hz
        if (levels.size != hz.size) levels = FloatArray(hz.size)
        val step = rate / fft.size
        var changed = false
        for (i in hz.indices) {
            val low = if (i == 0) hz[0] / 1.4f else sqrt(hz[i - 1] * hz[i])
            val high = if (i == hz.lastIndex) hz[i] * 1.4f else sqrt(hz[i] * hz[i + 1])
            val from = (low / step).toInt().coerceIn(1, fft.size / 2 - 1)
            val to = (high / step).toInt().coerceIn(from + 1, fft.size / 2)
            var peak = 0f
            for (bin in from until to) peak = maxOf(peak, hypot(fft[2 * bin].toFloat(), fft[2 * bin + 1].toFloat()))
            val now = maxOf(sqrt(peak / 128).coerceIn(0f, 1f), levels[i] - 0.08f) // Rises at once, falls slowly.
            if (now != levels[i]) changed = true
            levels[i] = now
        }
        if (changed) view.music = levels
    }
}
