// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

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
