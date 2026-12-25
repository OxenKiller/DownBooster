// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A perfectly steady hum of notes from deep to high, at [levelDb]. Music varies too much to measure with. */
class TestSound(private val levelDb: Float, override val fadeInMs: Int = 40) : Wave {
    /** Not made on the main thread. */
    private val second by lazy { oneSecond() }
    private var at = 0

    override fun fill(out: FloatArray): Boolean {
        for (i in out.indices) out[i] = second[(at + i) % second.size]
        at = (at + out.size) % second.size
        return true
    }

    /** Whole numbers of Hz, so that one second repeats without a click. */
    private fun oneSecond(): FloatArray {
        val amplitude = 10f.pow(levelDb / 20) * sqrt(2f / NOTES_HZ.size)
        val out = FloatArray(RATE * 2)
        NOTES_HZ.forEachIndexed { n, hz ->
            // Spread phases avoid sharp peaks. Different ones per side give a wide stereo sound.
            val left = PI * n * n / NOTES_HZ.size
            val right = left + PI * log2(n + 2.0)
            for (i in 0 until RATE) {
                val angle = 2 * PI * hz * i / RATE
                out[2 * i] += amplitude * cos(angle + left).toFloat()
                out[2 * i + 1] += amplitude * cos(angle + right).toFloat()
            }
        }
        return out
    }

    companion object {
        /** Quiet enough to leave room for the boost. */
        const val QUIET_DB = -26f
        private const val RATE = SoundOut.RATE
        private const val NOTES = 32
        private const val LOW = 40f
        private const val HIGH = 12_000f
        /** All equally loud. */
        val NOTES_HZ = List(NOTES) { (LOW * (HIGH / LOW).pow(it / (NOTES - 1f))).roundToInt() }.distinct()
    }
}
