// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import java.util.Random
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

private const val RATE = SoundOut.RATE

fun amplitude(db: Float) = 10f.pow(db / 20)

/** A sound that can become louder or quieter while it plays. */
interface Leveled : Wave {
    /** In dB below the loudest possible. */
    var levelDb: Float
}

/** Follows a value that the user changes, so gradually that it doesn't click. */
private class Smooth(private var now: Float = 0f) {
    fun next(target: Float): Float {
        now += (target - now) * 0.002f // About 10 ms.
        return now
    }
}

/** A pure tone that stands still or moves, always starting silent. */
class ToneWave(hz: Float, @Volatile override var levelDb: Float) : Leveled {
    /** Where the tone moves to, where it stops, and how many octaves it moves per second. */
    class Move(val to: Float, val octaves: Float)

    @Volatile var hz = hz
        private set
    @Volatile var move: Move? = null
        private set
    override val fadeInMs get() = 600
    private val level = Smooth()
    private var phase = 0.0
    private var now = hz.toDouble()

    /** Goes to [hz], and on from there if it should [move]. */
    @Synchronized fun go(hz: Float, move: Move? = null) {
        this.hz = hz
        this.move = move
    }

    /** Where to be at the end of the next [seconds]. */
    @Synchronized private fun step(seconds: Double): Double {
        val move = move ?: return hz.toDouble()
        val left = ln(move.to / hz) / ln(2.0)
        val step = move.octaves * seconds
        if (abs(left) <= step) go(move.to) else hz *= 2.0.pow(if (left > 0) step else -step).toFloat()
        return hz.toDouble()
    }

    override fun fill(out: FloatArray): Boolean {
        val from = now
        val goal = step(out.size / 2.0 / RATE)
        val target = amplitude(minOf(levelDb, safeDb(goal.toFloat())))
        for (i in out.indices step 2) {
            now = from + (goal - from) * i / out.size
            phase = (phase + now / RATE) % 1.0
            val sample = (sin(2 * PI * phase) * level.next(target)).toFloat()
            out[i] = sample
            out[i + 1] = sample
        }
        now = goal
        return true
    }

    companion object {
        /** High tones carry more risk, and become hard to hear before they become harmless. */
        fun safeDb(hz: Float) = when {
            hz <= 500 -> -10f
            hz >= 4000 -> -26f
            else -> -10f - 16f * (ln(hz / 500) / ln(8f))
        }
    }
}

/** Three notes on the left, the right, or both sides. */
class SideWave(private val left: Boolean, private val right: Boolean) : Wave {
    private var at = 0

    override fun fill(out: FloatArray): Boolean {
        for (i in out.indices step 2) {
            val note = at / NOTE
            val t = at % NOTE / RATE.toFloat()
            if (note < HZ.size) {
                val shape = minOf(1f, t / 0.02f) * exp(-t * 5) * minOf(1f, (0.45f - t) / 0.05f).coerceAtLeast(0f)
                val sample = (sin(2 * PI * HZ[note] * t) + 0.3 * sin(4 * PI * HZ[note] * t)).toFloat() * shape * 0.12f
                if (left) out[i] = sample
                if (right) out[i + 1] = sample
            }
            at++
        }
        return at < NOTE * HZ.size + RATE / 10
    }

    private companion object {
        const val NOTE = RATE * 45 / 100
        val HZ = listOf(523.25, 659.25, 783.99)
    }
}

enum class Noise(val label: Int) {
    SOFT(R.string.tools_noise_soft), RAIN(R.string.tools_noise_rain), HISS(R.string.tools_noise_hiss)
}

/** Steady noise that is different on both sides. */
class NoiseWave(@Volatile var kind: Noise, @Volatile override var levelDb: Float) : Leveled {
    /** Counts down to silence, or null to go on. In samples. */
    @Volatile var left: Long? = null
    override val fadeInMs get() = 2000
    private val level = Smooth()
    private val random = Random()
    private val sides = List(2) { FloatArray(5) }
    private val parts = FloatArray(Noise.entries.size)
    private val mix = List(Noise.entries.size) { Smooth(if (it == kind.ordinal) 1f else 0f) }

    override fun fill(out: FloatArray): Boolean {
        val target = amplitude(levelDb)
        for (i in out.indices step 2) {
            val remaining = left
            val ending = if (remaining == null) 1f else (remaining - i / 2).coerceIn(0, FADE).toFloat() / FADE
            val volume = level.next(target) * ending * ending
            for (n in mix.indices) parts[n] = mix[n].next(if (n == kind.ordinal) 1f else 0f)
            for (side in 0..1) {
                val s = sides[side]
                val white = random.nextFloat() * 2 - 1
                // Three slow followers of the noise add up to equal energy in every octave.
                s[0] = 0.99765f * s[0] + white * 0.0990460f
                s[1] = 0.96300f * s[1] + white * 0.2965164f
                s[2] = 0.57000f * s[2] + white * 1.0526913f
                val pink = s[0] + s[1] + s[2] + white * 0.1848f
                s[3] += 0.02f * (white - s[3]) // Deep noise, without what is too deep to hear.
                s[4] += 0.003f * (s[3] - s[4])
                val deep = s[3] - s[4]
                out[i + side] = (deep * 5f * parts[0] + pink * 0.18f * parts[1] + white * 0.35f * parts[2]).coerceIn(-1f, 1f) * volume
            }
        }
        val remaining = left ?: return true
        left = remaining - out.size / 2
        return remaining > out.size / 2
    }

    private companion object {
        const val FADE = 20L * RATE
    }
}

/** Plays samples for both sides, once or again and again. Sounds that share a [place] take over from each other in time. */
class ClipWave(private val sound: FloatArray, private val loop: Boolean, private val place: Place = Place()) : Wave {
    class Place { @Volatile var at = 0 }

    override fun fill(out: FloatArray): Boolean {
        for (i in out.indices step 2) {
            val at = place.at + i / 2
            val sample = if (loop) sound[at % sound.size] else sound.getOrElse(at) { 0f }
            out[i] = sample
            out[i + 1] = sample
        }
        place.at += out.size / 2
        if (loop) place.at %= sound.size
        return loop || place.at < sound.size
    }
}

/** The level of power [value] in dB. */
fun powerDb(value: Double) = (10 * log10(value + 1e-20)).toFloat()
