// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

/** Changes a voice. Samples go from -1 to 1. */
interface VoiceEffect {
    /** Identifies it, also in file names. */
    val key: String
    fun apply(voice: FloatArray, rate: Int): FloatArray
}

/** Voice effects for recordings, computed here without any library. */
enum class VoiceFx(val label: Int) : VoiceEffect {
    NONE(R.string.voice_none), ROBOT(R.string.voice_robot), DEEP(R.string.voice_deep),
    HIGH(R.string.voice_high), ECHO(R.string.voice_echo), LOFI(R.string.voice_lofi),
    BACKWARDS(R.string.voice_backwards);

    override val key get() = name.lowercase(Locale.ROOT)

    override fun apply(voice: FloatArray, rate: Int): FloatArray = when (this) {
        NONE -> voice
        ROBOT -> robot(voice, rate)
        DEEP -> shift(voice, rate, 0.72f)
        HIGH -> shift(voice, rate, 1.5f)
        ECHO -> echo(voice, rate)
        LOFI -> lofi(voice, rate)
        BACKWARDS -> voice.reversedArray()
    }

    /** Multiplying with a low buzz removes the natural melody; a very short echo adds metal. */
    private fun robot(x: FloatArray, rate: Int): FloatArray {
        val delay = rate / 110
        val out = FloatArray(x.size)
        for (i in x.indices) {
            val buzz = sin(2 * PI * 55 * i / rate).toFloat()
            val back = if (i >= delay) out[i - delay] else 0f
            out[i] = tanh(x[i] * buzz * 1.4f + back * 0.55f)
        }
        return out
    }

    /**
     * Reads the sound faster or slower through two short windows that take turns, each fading out
     * before it jumps back. That changes the pitch but not the length.
     */
    private fun shift(x: FloatArray, rate: Int, pitch: Float): FloatArray {
        val window = rate / 20f // 50 ms, long enough for a low voice
        val drift = 1 - pitch
        return FloatArray(x.size) { i ->
            var sum = 0f
            for (half in 0..1) {
                var delay = (i * drift.toDouble() + half * window / 2) % window
                if (delay < 0) delay += window
                val fade = sin(PI * delay / window).toFloat()
                sum += fade * fade * at(x, i - delay)
            }
            sum
        }
    }

    private fun at(x: FloatArray, position: Double): Float {
        val i = kotlin.math.floor(position).toInt()
        if (i < 0 || i + 1 >= x.size) return 0f
        val part = (position - i).toFloat()
        return x[i] * (1 - part) + x[i + 1] * part
    }

    /** Leaves room at the end for the last echoes. */
    private fun echo(x: FloatArray, rate: Int): FloatArray {
        val delay = rate * 28 / 100
        val out = FloatArray(x.size + delay * 5)
        for (i in out.indices) out[i] = (if (i < x.size) x[i] else 0f) + if (i >= delay) out[i - delay] * 0.45f else 0f
        return limit(out)
    }

    /** Like an old telephone: few highs and lows, rough steps, a little crackle-free distortion. */
    private fun lofi(x: FloatArray, rate: Int): FloatArray {
        val low = 1 - exp(-2 * PI * 2800 / rate).toFloat()
        val high = 1 - exp(-2 * PI * 350 / rate).toFloat()
        val hold = maxOf(1, rate / 7000)
        var a = 0f
        var b = 0f
        var bass = 0f
        var kept = 0f
        return FloatArray(x.size) { i ->
            a += low * (x[i] - a)
            b += low * (a - b)
            bass += high * (b - bass)
            if (i % hold == 0) kept = Math.round((b - bass) * 48) / 48f
            tanh(kept * 2.2f)
        }
    }

    private fun limit(x: FloatArray): FloatArray {
        val peak = x.maxOfOrNull { abs(it) } ?: 0f
        if (peak > 0.99f) for (i in x.indices) x[i] *= 0.99f / peak
        return x
    }
}
