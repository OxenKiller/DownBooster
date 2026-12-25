// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10

/**
 * Plays notes that are equally loud and suggests a curve that evens out how the microphone hears them.
 * The microphone has a sound of its own, which nobody measured, so the curve only goes part of the way.
 */
class SpeakerTuning(context: Context, out: SoundOut, onUpdate: () -> Unit) : SoundTest(context, out, onUpdate) {
    /** As dB by Hz. */
    var curve = emptyList<Pair<Float, Float>>()
        private set

    private val room = mutableListOf<ShortArray>()
    private val notes = mutableListOf<ShortArray>()
    /** Where to keep what is heard, or null while the sound changes. */
    private var into: MutableList<ShortArray>? = null

    override fun begin() {
        curve = emptyList()
        room.clear()
        notes.clear()
        into = null
        after(300) { into = room }
        after(ROOM_MS + 500) {
            into = null
            if (room.isNotEmpty() && room.all { Microphone.level(it) < Meter.SILENCE }) return@after finish(State.SILENT)
            if (!play(TestSound(LEVEL_DB, fadeInMs = 800))) return@after
            after(1600) { into = notes }
            after(6000) {
                into = null
                val (quiet, loud) = room.toList() to notes.toList()
                conclude({ evenOut(powers(quiet), powers(loud)) }) {
                    curve = it.orEmpty()
                    if (it == null) State.UNCLEAR else State.DONE
                }
            }
        }
    }

    override fun heard(block: ShortArray, time: Long) {
        if (into === notes && Microphone.clipped(block)) return finish(State.TOO_LOUD)
        into?.add(block)
    }

    override fun clean() {
        room.clear()
        notes.clear()
    }

    companion object {
        private const val LEVEL_DB = -20f
        private const val WINDOW = Microphone.RATE / 4

        /** The strength of every note of the [TestSound]. */
        private fun powers(blocks: List<ShortArray>): List<Double> {
            val sound = ShortArray(blocks.sumOf { it.size })
            blocks.fold(0) { at, block -> block.copyInto(sound, at); at + block.size }
            val window = DoubleArray(WINDOW) { 0.5 - 0.5 * cos(2 * PI * it / WINDOW) }
            val count = sound.size / WINDOW
            return TestSound.NOTES_HZ.map { hz ->
                val turn = 2 * cos(2 * PI * hz / Microphone.RATE)
                (0 until count).sumOf { n ->
                    // Picks one frequency out of the sound, after Goertzel.
                    var a = 0.0
                    var b = 0.0
                    for (i in 0 until WINDOW) {
                        val next = sound[n * WINDOW + i] * window[i] + turn * a - b
                        b = a
                        a = next
                    }
                    a * a + b * b - turn * a * b
                } / maxOf(1, count)
            }
        }

        /** The curve, or null when too few notes stand out from the room. */
        fun evenOut(room: List<Double>, notes: List<Double>): List<Pair<Float, Float>>? {
            val hz = TestSound.NOTES_HZ.map { it.toFloat() }
            val clear = hz.indices.filter { notes[it] > room[it] * 10 && notes[it] > 0 }
            val middle = hz.indices.filter { hz[it] in 300f..6000f }
            if (middle.count { it in clear } < middle.size * 3 / 4) return null
            val levels = hz.indices.map { i ->
                // Neighbours smooth out the peaks that only exist at this one place in the room.
                val near = clear.filter { it in i - 1..i + 1 }
                if (near.isEmpty()) null else near.sumOf { 10 * log10(notes[it]) } / near.size
            }
            val usual = middle.mapNotNull { levels[it] }.average()
            // A small speaker can't play notes this deep at all, and trying would only strain it.
            val deepest = hz.indices.firstOrNull { i -> levels[i].let { it != null && it > usual - 10 } } ?: return null
            return hz.indices.map { i ->
                val wanted = ((usual - (levels[i] ?: usual)) * 0.6).toFloat()
                hz[i] to when {
                    i < deepest -> 0f
                    hz[i] > 8000 -> wanted.coerceIn(-4f, 2f) // Depends too much on where the microphone is.
                    else -> wanted.coerceIn(-6f, 4f)
                }
            }
        }
    }
}
