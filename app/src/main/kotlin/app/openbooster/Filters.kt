// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** The shapes of a filter. [code] is what they are called in ParametricEQ files. */
enum class FilterShape(val code: String) { BELL("PK"), LOW_SHELF("LSC"), HIGH_SHELF("HSC") }

/** One filter of a parametric equalizer: a hill, or a step at the low or the high end. */
data class Filter(val shape: FilterShape, val hz: Float, val gain: Float, val q: Float) {

    /** b0, b1, b2, a0, a1, a2 of the digital filter, by the formulas of Robert Bristow-Johnson that everybody uses. */
    private val parts by lazy {
        val a = 10.0.pow(gain / 40.0)
        val w = 2 * PI * hz / RATE
        val c = cos(w)
        val alpha = sin(w) / (2 * q)
        val s = 2 * sqrt(a) * alpha
        when (shape) {
            FilterShape.BELL -> doubleArrayOf(1 + alpha * a, -2 * c, 1 - alpha * a, 1 + alpha / a, -2 * c, 1 - alpha / a)
            FilterShape.LOW_SHELF -> doubleArrayOf(
                a * (a + 1 - (a - 1) * c + s), 2 * a * (a - 1 - (a + 1) * c), a * (a + 1 - (a - 1) * c - s),
                a + 1 + (a - 1) * c + s, -2 * (a - 1 + (a + 1) * c), a + 1 + (a - 1) * c - s,
            )
            FilterShape.HIGH_SHELF -> doubleArrayOf(
                a * (a + 1 + (a - 1) * c + s), -2 * a * (a - 1 + (a + 1) * c), a * (a + 1 + (a - 1) * c - s),
                a + 1 - (a - 1) * c + s, 2 * (a - 1 - (a + 1) * c), a + 1 - (a - 1) * c - s,
            )
        }
    }

    /** How much this filter changes a tone of [at] Hz, in dB. */
    fun db(at: Float): Double {
        if (gain == 0f) return 0.0
        val half = sin(PI * minOf(at, RATE / 2f) / RATE).pow(2)
        // The size of b0 + b1/z + b2/z² on the unit circle, written so that low notes lose no accuracy.
        fun size(b0: Double, b1: Double, b2: Double) =
            (b0 + b1 + b2).pow(2) - 4 * (b0 * b1 + 4 * b0 * b2 + b1 * b2) * half + 16 * b0 * b2 * half * half
        val p = parts
        return 10 * log10(maxOf(1e-12, size(p[0], p[1], p[2])) / maxOf(1e-12, size(p[3], p[4], p[5])))
    }

    companion object {
        /** What nearly every phone plays, and what these files are made for. */
        private const val RATE = 48000
        val HZ = 20f..20000f
        const val MAX_DB = 30f
        val Q = 0.1f..20f
        const val SHELF_Q = 0.707f

        /** Null when a number is missing or impossible. */
        fun of(shape: FilterShape?, hz: Float?, gain: Float?, q: Float?): Filter? {
            if (shape == null || hz == null || gain == null || q == null) return null
            if (!hz.isFinite() || !gain.isFinite() || !q.isFinite() || hz <= 0 || q <= 0) return null
            return Filter(shape, hz.coerceIn(HZ), gain.coerceIn(-MAX_DB, MAX_DB), q.coerceIn(Q))
        }
    }
}

/** Filters that work together. [preamp] is in dB and never above 0. */
data class Filters(val preamp: Float = 0f, val list: List<Filter> = emptyList()) {
    fun db(at: Float) = preamp + list.sumOf { it.db(at) }

    /** What was read from a file. [unread] counts the lines that ask for something we don't have. */
    class Read(val filters: Filters, val unread: Int)

    companion object {
        const val MAX = 40
        private const val LONGEST_LINE = 400
        private val PREAMP = Regex("""^\s*Preamp\s*:\s*([-+]?[\d.,]+)\s*dB.*""", RegexOption.IGNORE_CASE)
        private val LINE = Regex("""^\s*Filter\s*\d*\s*:\s*(.+)$""", RegexOption.IGNORE_CASE)
        private val FILTER = Regex(
            """ON\s+(PK|PEQ|LSC|HSC)\s+Fc\s+([\d.,]+)\s*Hz\s+Gain\s+([-+]?[\d.,]+)\s*dB(?:\s+Q\s+([\d.,]+))?\s*""", RegexOption.IGNORE_CASE,
        )

        /** Reads the ParametricEQ format of AutoEq, Equalizer APO and others. Null when the text has none. */
        fun read(text: String): Read? {
            var preamp = 0f
            var unread = 0
            val list = mutableListOf<Filter>()
            for (raw in text.lineSequence()) {
                val line = raw.take(LONGEST_LINE).replace('−', '-') // Searching a longer one could take hours.
                PREAMP.matchEntire(line)?.let { preamp = number(it.groupValues[1])?.coerceIn(-Filter.MAX_DB, 0f) ?: 0f }
                val rest = LINE.matchEntire(line)?.groupValues?.get(1)?.trim() ?: continue
                if (rest.startsWith("OFF", ignoreCase = true) || rest.startsWith("ON None", ignoreCase = true)) continue
                val filter = FILTER.matchEntire(rest)?.destructured?.let { (type, hz, gain, q) ->
                    val shape = FilterShape.entries.find { it.code.equals(type, ignoreCase = true) } ?: FilterShape.BELL
                    // Thousands may be written as 1,000.
                    val at = number(hz.replace(Regex(""",(?=\d{3}(\D|$))"""), ""))
                    Filter.of(shape, at, number(gain), number(q) ?: Filter.SHELF_Q.takeIf { shape != FilterShape.BELL && q.isEmpty() })
                }
                if (filter == null || list.size == MAX) unread++ else list += filter
            }
            return if (list.isEmpty()) null else Read(Filters(preamp, list), unread)
        }

        private fun number(text: String) = text.replace(',', '.').toFloatOrNull()
    }
}
