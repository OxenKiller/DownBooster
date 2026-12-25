// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/** Beeps at regular times. [onBeep] gets when Android should let each be heard, in the time of [System.nanoTime]. */
class BeepWave(private val out: SoundOut, private val beep: FloatArray, private val every: Int, private val onBeep: (Long) -> Unit) : Wave {
    /** The first one waits until Android's queue is full, which makes the time exact. */
    private var at = -SoundOut.RATE

    override fun fill(out: FloatArray): Boolean {
        for (i in out.indices step 2) {
            if (at == 0) onBeep(System.nanoTime() + this.out.queuedNs + i / 2 * 1_000_000_000L / SoundOut.RATE)
            val sample = if (at in beep.indices) beep[at] else 0f
            out[i] = sample
            out[i + 1] = sample
            if (++at == every) at = 0
        }
        return true
    }

    companion object {
        /** Slides from low to high, so that it can be recognized to the millisecond even in noise. */
        fun chirp(ms: Int = 60, level: Float = 0.16f): FloatArray {
            val size = SoundOut.RATE * ms / 1000
            val seconds = ms / 1000.0
            return FloatArray(size) {
                val t = it / SoundOut.RATE.toDouble()
                val edge = sin(PI * it / size)
                (sin(2 * PI * (1000 * t + 4000 / seconds / 2 * t * t)) * edge * edge * level).toFloat()
            }
        }
    }
}

/**
 * Finds how much later headphones play than the phone's own speaker, by letting the microphone hear
 * both. Whatever the microphone itself delays is in both, so it cancels out.
 */
class DelayTest(private val context: Context, out: SoundOut, onUpdate: () -> Unit) : SoundTest(context, out, onUpdate) {
    /** How much later, in milliseconds. */
    var delayMs: Int? = null
        private set
    /** Listening to the headphones now, no longer to the speaker. */
    var second = false
        private set

    private class Part(val time: Long, val sound: ShortArray)

    private val parts = mutableListOf<Part>()
    private val beeps = List(2) { mutableListOf<Long>() }
    private val chirp = BeepWave.chirp()

    override fun begin() {
        delayMs = null
        second = false
        parts.clear()
        beeps.forEach { it.clear() }
        val speaker = context.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .find { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER } ?: return finish(State.FAILED)
        if (!beep(0, speaker)) return
        after(LONG_MS) {
            if (out.routed?.type != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) return@after finish(State.FAILED)
            second = true
            update()
            if (!beep(1, null)) return@after
            after(LONG_MS) {
                if (out.routed?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) return@after finish(State.FAILED)
                val (all, times) = parts.toList() to beeps.map { it.toList() }
                conclude({ compare(all, times) }) {
                    delayMs = it
                    if (it == null) State.UNCLEAR else State.DONE
                }
            }
        }
    }

    private fun beep(which: Int, device: AudioDeviceInfo?) = play(BeepWave(out, chirp, EVERY) { time ->
        handler.post { if (running) beeps[which] += time }
    }, device)

    override fun heard(block: ShortArray, time: Long) {
        parts += Part(time, block)
    }

    override fun clean() = parts.clear()

    private fun compare(parts: List<Part>, beeps: List<List<Long>>): Int? {
        if (parts.isEmpty()) return null
        // The reported times jitter, but the sound has no gaps.
        val size = parts[0].sound.size
        val began = parts.mapIndexed { i, part -> part.time - i * size * NS / Microphone.RATE }.sorted()[parts.size / 2]
        val all = ShortArray(parts.size * size)
        parts.forEachIndexed { i, part -> part.sound.copyInto(all, i * size) }
        val (speaker, headphones) = beeps.map { times ->
            middle(times.mapNotNull { time -> find(all, ((time - began) * Microphone.RATE / NS).toInt()) }) ?: return null
        }
        return Math.round((headphones - speaker) * 1000f / Microphone.RATE).takeIf { it in -30..900 }?.coerceAtLeast(0)
    }

    /** How many samples after [from] the chirp is heard, or null when it can't be made out. */
    private fun find(all: ShortArray, from: Int): Int? {
        val start = from - EARLY
        if (start < 0 || start + SEARCH > all.size) return null
        val re = DoubleArray(SEARCH) { all[start + it].toDouble() }
        val im = DoubleArray(SEARCH)
        val chirpRe = DoubleArray(SEARCH) { chirp.getOrElse(it) { 0f }.toDouble() }
        val chirpIm = DoubleArray(SEARCH)
        Fourier.transform(re, im)
        Fourier.transform(chirpRe, chirpIm)
        for (i in re.indices) {
            val x = re[i] * chirpRe[i] + im[i] * chirpIm[i]
            im[i] = im[i] * chirpRe[i] - re[i] * chirpIm[i]
            re[i] = x
        }
        Fourier.transform(re, im, back = true)
        val last = SEARCH - chirp.size
        var peak = 0.0
        var sum = 0.0
        for (i in 0 until last) {
            peak = maxOf(peak, abs(re[i]))
            sum += re[i] * re[i]
        }
        if (peak < CLEAR * sqrt(sum / last)) return null
        // The first strong one is the direct way; later ones can be echoes.
        return (0 until last).first { abs(re[it]) >= peak * 0.6 } - EARLY
    }

    /** The usual value, or null when they don't agree. */
    private fun middle(values: List<Int>): Int? {
        if (values.size < 4) return null
        val inner = values.sorted().drop(1).dropLast(1)
        return inner[inner.size / 2].takeIf { inner.last() - inner.first() < Microphone.RATE / 25 }
    }

    private companion object {
        const val NS = 1_000_000_000L
        /** Samples between two chirps. */
        const val EVERY = SoundOut.RATE * 3 / 2
        const val LONG_MS = 11_000L
        /** Samples to look through for each, a power of two. */
        const val SEARCH = 1 shl 16
        const val EARLY = SoundOut.RATE / 20
        /** How far a chirp must stand out from everything else. */
        const val CLEAR = 9
    }
}
