// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** How a curve sounds, in one word. The order is that of R.array.preset_feels. */
enum class Feel { BASS, DEEP, WARM, CLEAR, BRIGHT, SOFT, THIN, QUIET, EVEN }

/** Calculations with equalizer curves. */
object PresetMath {
    /** Eight for each octave between 40 Hz and 16 kHz, about where music is. */
    private val POINTS = List(70) { 40f * 2f.pow(it / 8f) }

    /**
     * How much each of [POINTS] adds to loudness: ordinary music, which has less and less treble,
     * as the ear hears it, which is less sensitive to deep notes and more to those above 1.5 kHz.
     */
    private val WEIGHTS = POINTS.map { hz ->
        val low = (hz / 80).pow(4).let { it / (1 + it) }
        val high = (hz / 1500).pow(2).let { (1 + 2.5f * it) / (1 + it) }
        low * high / (1 + (hz / 2000).pow(1.5f))
    }.let { all -> val sum = all.sum(); all.map { it / sum } }

    /**
     * About how many dB louder music gets with this curve. Only an estimate: it depends on the
     * music and on the speaker, and nothing is measured.
     */
    fun louder(eq: List<Float>, hz: List<Float>): Float {
        if (eq.isEmpty() || eq.size != hz.size) return 0f
        val gains = Eq.interpolate(hz.zip(eq), POINTS)
        return 10 * log10(gains.indices.sumOf { (WEIGHTS[it] * 10f.pow(gains[it] / 10)).toDouble() }.toFloat())
    }

    /** Turned down to about as loud as without an equalizer. A quieter curve stays as it is, so nothing gets louder. */
    fun matched(eq: List<Float>, bands: EqBands): List<Float> {
        val by = ceil(louder(eq, bands.hz) * 2 - 0.1f) / 2
        return if (by <= 0) eq else eq.map { (it - by).coerceIn(bands.minDb, bands.maxDb) }
    }

    /** Everything of [a] at 0%, everything of [b] at 100%. */
    fun blend(a: List<Float>, b: List<Float>, percent: Int) =
        a.zip(b) { from, to -> Math.round((from + (to - from) * percent / 100) * 2) / 2f }

    /** A gentle random curve that isn't louder than none. */
    fun surprise(bands: EqBands, random: Random = Random): List<Float> {
        val points = listOf(40f, 120f, 400f, 1300f, 4000f, 12000f).map { it to random.nextInt(-5, 6).toFloat() }
        return matched(Eq.fit(points, bands), bands)
    }

    /** What stands out in a curve, most striking first. */
    fun feels(eq: List<Float>, hz: List<Float>): List<Feel> {
        if (eq.isEmpty() || eq.size != hz.size) return emptyList()
        val curve = hz.zip(eq)
        fun around(vararg at: Float) = Eq.interpolate(curve, at.toList()).average().toFloat()
        val deep = around(35f, 50f)
        val bass = around(70f, 110f, 160f)
        val warm = around(220f, 330f, 500f)
        val clear = around(1800f, 2700f, 4000f)
        val high = around(7000f, 10000f, 13000f)
        val middle = around(600f, 1000f, 1500f)
        val all = around(50f, 110f, 250f, 600f, 1500f, 4000f, 10000f)
        val found = listOf(
            Feel.BASS to bass - middle - 2.5f,
            Feel.DEEP to deep - maxOf(middle, bass) - 1.5f,
            Feel.WARM to warm - maxOf(middle, high) - 1f,
            Feel.CLEAR to clear - maxOf(warm, all) - 1f,
            Feel.BRIGHT to high - middle - 2f,
            Feel.SOFT to middle - high - 2f,
            Feel.THIN to middle - bass - 3f,
            Feel.QUIET to -louder(eq, hz) - 2.5f,
        ).filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
        return found.ifEmpty { listOf(Feel.EVEN) }
    }

    /** One filter of a parametric equalizer. */
    class Filter(val kind: Kind, val hz: Float, val db: Float, val q: Float) {
        enum class Kind { PEAK, LOW_SHELF, HIGH_SHELF }

        private val a = 10.0.pow(db / 40.0)
        private val w = 2 * PI * hz / RATE
        private val alpha = sin(w) / (2 * q)
        private val c = cos(w)
        private val slope = 2 * sqrt(a) * alpha
        /** The formulas from Robert Bristow-Johnson's Audio EQ Cookbook. */
        private val above = when (kind) {
            Kind.PEAK -> listOf(1 + alpha * a, -2 * c, 1 - alpha * a)
            Kind.LOW_SHELF -> listOf(a * (a + 1 - (a - 1) * c + slope), 2 * a * (a - 1 - (a + 1) * c), a * (a + 1 - (a - 1) * c - slope))
            Kind.HIGH_SHELF -> listOf(a * (a + 1 + (a - 1) * c + slope), -2 * a * (a - 1 + (a + 1) * c), a * (a + 1 + (a - 1) * c - slope))
        }
        private val below = when (kind) {
            Kind.PEAK -> listOf(1 + alpha / a, -2 * c, 1 - alpha / a)
            Kind.LOW_SHELF -> listOf(a + 1 + (a - 1) * c + slope, -2 * (a - 1 + (a + 1) * c), a + 1 + (a - 1) * c - slope)
            Kind.HIGH_SHELF -> listOf(a + 1 - (a - 1) * c + slope, 2 * (a - 1 - (a + 1) * c), a + 1 - (a - 1) * c - slope)
        }

        /** What it adds at [hz], in dB. */
        fun at(hz: Float): Double {
            val turn = 2 * PI * hz / RATE
            fun power(k: List<Double>): Double {
                val real = k[0] + k[1] * cos(turn) + k[2] * cos(2 * turn)
                val other = k[1] * sin(turn) + k[2] * sin(2 * turn)
                return real * real + other * other
            }
            return 10 * log10(power(above) / power(below))
        }
    }

    private const val RATE = 48000.0

    /** The curve of several filters together. */
    fun curve(filters: List<Filter>, preamp: Float, bands: EqBands): List<Float> =
        bands.hz.map { hz ->
            val db = preamp + filters.sumOf { it.at(minOf(hz, 20000f)) }.toFloat()
            (Math.round(db * 2) / 2f).coerceIn(bands.minDb, bands.maxDb)
        }

    /** Whether two curves can't be told apart. */
    fun same(a: List<Float>, b: List<Float>) = a.size == b.size && a.indices.all { abs(a[it] - b[it]) < 0.01f }
}
