// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import java.util.Random
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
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

/** A note with overtones, so that small speakers can play it too. */
class TuningWave(@Volatile var hz: Float, @Volatile override var levelDb: Float) : Leveled {
    override val fadeInMs get() = 300
    private val level = Smooth()
    private var phase = 0.0
    private var now = hz.toDouble()

    override fun fill(out: FloatArray): Boolean {
        val target = amplitude(levelDb)
        for (i in out.indices step 2) {
            now += (hz - now) * 0.002
            phase = (phase + now / RATE) % 1.0
            var sum = 0.0
            for (n in 1..5) sum += sin(2 * PI * phase * n) / (n * n)
            val sample = (sum * level.next(target) * 0.8).toFloat()
            out[i] = sample
            out[i + 1] = sample
        }
        return true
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

/** Clicks that count a beat. */
class MetronomeWave(@Volatile var tempo: Int, @Volatile var beats: Int, @Volatile override var levelDb: Float) : Leveled {
    private var beat = -1
    private var since = 0
    /** Samples until the next click. The first comes after the fade-in. */
    private var wait = RATE / 5.0

    override fun fill(out: FloatArray): Boolean {
        val volume = amplitude(levelDb)
        for (i in out.indices step 2) {
            if (wait <= 0) {
                beat = (beat + 1) % beats
                since = 0
                wait += RATE * 60.0 / tempo
            }
            wait--
            if (beat >= 0 && since < RATE / 5) {
                val t = since / RATE.toFloat()
                val hz = if (beat == 0 && beats > 1) 1500 else 1000
                val sample = (sin(2 * PI * hz * t)).toFloat() * minOf(1f, t / 0.002f) * exp(-t * 45) * volume
                out[i] = sample
                out[i + 1] = sample
            }
            since++
        }
        return true
    }
}

enum class Voicing(val label: Int) {
    SOFT(R.string.tools_synth_soft), ORGAN(R.string.tools_synth_organ), PLUCK(R.string.tools_synth_pluck)
}

/** A small instrument. [press] and [release] may be called at any time. */
class SynthWave : Wave {
    private class Key(val hz: Double, val voicing: Voicing) {
        @Volatile var held = true
        var age = 0
        var loud = 0f
        var phase = 0.0
    }

    @Volatile var voicing = Voicing.SOFT
    private val keys = ConcurrentHashMap<Int, Key>()
    private val sounding = CopyOnWriteArrayList<Key>()

    /** [note] counts half tones, with 69 for the A of 440 Hz. */
    fun press(note: Int) {
        val key = Key(440 * 2.0.pow((note - 69) / 12.0), voicing)
        keys.put(note, key)?.held = false
        sounding += key
        if (sounding.size > MOST) sounding.first().held = false
    }

    fun release(note: Int) {
        keys.remove(note)?.held = false
    }

    fun releaseAll() = keys.keys.toList().forEach(::release)

    override fun fill(out: FloatArray): Boolean {
        for (key in sounding) {
            val pluck = key.voicing == Voicing.PLUCK
            for (i in out.indices step 2) {
                val t = key.age++ / RATE.toFloat()
                val goal = if (!key.held) 0f else if (pluck) exp(-t * 3) else 1f
                key.loud += (goal - key.loud) * if (!key.held) 0.0006f else if (pluck) 0.01f else 0.002f
                key.phase = (key.phase + key.hz / RATE) % 1.0
                val sample = (tone(key, t) * key.loud).toFloat() * 0.09f
                out[i] += sample
                out[i + 1] += sample
            }
            if (key.loud < 0.0005f && key.age > RATE / 10) sounding -= key
        }
        for (i in out.indices) out[i] = out[i] / (1 + abs(out[i])) // Many keys at once stay soft.
        return true
    }

    private fun tone(key: Key, t: Float): Double {
        fun part(n: Int) = sin(2 * PI * key.phase * n)
        return when (key.voicing) {
            Voicing.SOFT -> part(1) + 0.25 * part(2) + 0.1 * part(3)
            Voicing.ORGAN -> 0.7 * (part(1) + 0.6 * part(2) + 0.4 * part(4) + 0.2 * part(6))
            Voicing.PLUCK -> part(1) + exp(-t * 6.0) * (0.7 * part(2) + 0.5 * part(3)) + exp(-t * 12.0) * 0.4 * part(5)
        }
    }

    private companion object {
        const val MOST = 10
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
