// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Splits sound into its frequencies and puts it together again. The size must be a power of two. */
object Fourier {
    /** Changes [re] and [im] in place. Back and forth multiplies everything by the size. */
    fun transform(re: DoubleArray, im: DoubleArray, back: Boolean = false) {
        val n = re.size
        require(n.countOneBits() == 1 && im.size == n)
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                re[i] = re[j].also { re[j] = re[i] }
                im[i] = im[j].also { im[j] = im[i] }
            }
        }
        // One table is faster and more exact than turning step by step.
        val turn = if (back) 2 * PI / n else -2 * PI / n
        val cosines = DoubleArray(n / 2) { cos(turn * it) }
        val sines = DoubleArray(n / 2) { sin(turn * it) }
        var size = 2
        while (size <= n) {
            val half = size / 2
            val step = n / size
            for (start in 0 until n step size) for (k in 0 until half) {
                val a = start + k
                val b = a + half
                val c = cosines[k * step]
                val s = sines[k * step]
                val x = re[b] * c - im[b] * s
                val y = re[b] * s + im[b] * c
                re[b] = re[a] - x
                im[b] = im[a] - y
                re[a] += x
                im[a] += y
            }
            size *= 2
        }
    }
}

/**
 * A few seconds of music, made here from scratch so that nothing has to be downloaded or licensed: drums,
 * bass, chords and something like a voice. It repeats without a gap. Making it takes a moment, so not on the main thread.
 */
class Sample {
    private val length = 1 shl 18
    private val beat = length / 8
    private val rate = SoundOut.RATE

    /** As it was made. */
    val plain: FloatArray by lazy { shaped { 0f } }

    /** Its frequencies, kept because every curve starts from them. */
    private val spectrum by lazy {
        val re = compose()
        val im = DoubleArray(length)
        Fourier.transform(re, im)
        re to im
    }
    /** What sounds equally loud to the ear, more or less. */
    private val loudness by lazy { loudness(spectrum.first, spectrum.second) }

    /** With [gain] in dB at each Hz, but as loud as before, so that one compares the tone and not the volume. */
    @Synchronized fun shaped(gain: (Float) -> Float): FloatArray {
        val (re, im) = spectrum.let { it.first.copyOf() to it.second.copyOf() }
        // One gain for each of many narrow ranges is enough.
        val gains = DoubleArray(RANGES + 1) { 10.0.pow(gain(hzOf(it)) / 20.0) }
        for (i in 1..length / 2) {
            val hz = i.toDouble() * rate / length
            val at = (kotlin.math.ln(maxOf(hz, 20.0) / 20) / kotlin.math.ln(1200.0) * RANGES).coerceIn(0.0, RANGES - 1e-6)
            val part = at - at.toInt()
            val g = gains[at.toInt()] * (1 - part) + gains[at.toInt() + 1] * part
            re[i] *= g
            im[i] *= g
            if (i < length / 2) {
                re[length - i] *= g
                im[length - i] *= g
            }
        }
        val scale = loudness / loudness(re, im)
        Fourier.transform(re, im, back = true)
        val out = FloatArray(length) { (re[it] / length * scale * LEVEL).toFloat() }
        val peak = out.maxOf { abs(it) }
        if (peak > 0.7f) for (i in out.indices) out[i] *= 0.7f / peak
        return out
    }

    private fun hzOf(range: Int) = (20 * 1200.0.pow(range.toDouble() / RANGES)).toFloat()

    /** Deep notes count less and bright ones more, as for the ear. */
    private fun loudness(re: DoubleArray, im: DoubleArray): Double {
        var sum = 0.0
        for (i in 1 until length / 2) {
            val hz = i.toDouble() * rate / length
            val deep = hz * hz / (hz * hz + 100 * 100)
            val bright = 1 + 1.5 * hz * hz / (hz * hz + 1500 * 1500)
            sum += (re[i] * re[i] + im[i] * im[i]) * deep * deep * bright
        }
        return sqrt(sum)
    }

    private fun compose(): DoubleArray {
        val out = DoubleArray(length)
        val random = Random(7) // The same every time.

        /** Adds what [sound] gives for each second of [seconds], and goes on at the start past the end. */
        fun add(beats: Double, seconds: Double, sound: (Double) -> Double) {
            val from = (beats * beat).toInt()
            val count = (seconds * rate).toInt()
            for (i in 0 until count) {
                val t = i.toDouble() / rate
                val soft = minOf(1.0, t / 0.004, (seconds - t) / 0.03)
                out[(from + i) % length] += sound(t) * soft
            }
        }
        for (b in 0 until 8 step 2) add(b.toDouble(), 0.35) { t -> 0.75 * sin(2 * PI * (48 * t + 3.2 * (1 - exp(-t * 24)))) * exp(-t * 9) }
        for (b in 1 until 8 step 2) add(b.toDouble(), 0.22) { t -> (random.nextDouble() - 0.5) * 0.45 * exp(-t * 20) + 0.25 * sin(2 * PI * 190 * t) * exp(-t * 28) }
        var last = 0.0
        for (b in 0 until 16) add(b / 2.0, 0.07) { t ->
            val white = random.nextDouble() - 0.5
            ((white - last) * 0.3 * exp(-t * 55)).also { last = white }
        }
        ROOTS.forEachIndexed { bar, root ->
            for ((at, long) in listOf(0.0 to 0.75, 1.0 to 0.3, 1.5 to 0.3)) add(bar * 2 + at, long) { t ->
                (1..5).sumOf { sin(2 * PI * root * it * t) / it } * 0.26 * exp(-t * 1.5)
            }
            for ((n, tone) in CHORDS[bar].withIndex()) add(bar * 2.0, 1.36) { t ->
                (1..4).sumOf { sin(2 * PI * tone * it * t * (1 + n * 0.0007)) / (it * it) } * 0.085 * (0.5 + 0.5 * exp(-t * 2))
            }
        }
        for ((at, long, hz) in MELODY) {
            // Overtones near these frequencies are strong in an open "ah".
            val parts = (1..24).map { it to hz * it }.filter { it.second < 6000 }
                .map { (n, f) -> n to 0.9 / n * (0.12 + VOWEL.sumOf { (middle, wide) -> exp(-((f - middle) / wide).pow(2)) * middle / 700 }) }
            add(at, long) { t ->
                val turns = hz * t + 0.006 * hz / 5.5 * sin(2 * PI * 5.5 * t) * minOf(1.0, t * 3) / (2 * PI)
                parts.sumOf { (n, a) -> a * sin(2 * PI * n * turns) } * 0.3 * minOf(1.0, t / 0.05) * minOf(1.0, (long - t) / 0.12)
            }
        }
        return out
    }

    private companion object {
        const val RANGES = 400
        /** Leaves room for peaks. */
        const val LEVEL = 0.3
        val ROOTS = listOf(55.0, 43.65, 65.41, 49.0)
        val CHORDS = listOf(
            listOf(220.0, 261.63, 329.63), listOf(174.61, 220.0, 261.63), listOf(196.0, 261.63, 329.63), listOf(196.0, 246.94, 293.66),
        )
        /** When, in beats, how long, in seconds, and which note. */
        val MELODY = listOf(
            Triple(0.0, 0.6, 329.63), Triple(1.0, 0.3, 293.66), Triple(1.5, 0.3, 261.63), Triple(2.0, 1.1, 349.23),
            Triple(4.0, 0.6, 392.0), Triple(5.0, 0.6, 329.63), Triple(6.0, 0.6, 293.66), Triple(7.0, 0.5, 246.94),
        )
        val VOWEL = listOf(720.0 to 130.0, 1240.0 to 180.0, 2700.0 to 350.0)
    }
}
