// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import java.util.Random
import kotlin.math.PI
import kotlin.math.sin

/**
 * Compares how well one hears tones of different height, by raising each from silence until it is noticed.
 * It is no medical test: neither the headphones nor the room are known. Main thread only.
 */
class HearingCheck {
    /** Short tones with pauses between them, each a little louder than the last. */
    private class Rising(private val hz: Float, silence: Int) : Wave {
        @Volatile var levelDb = START_DB
            private set
        private var at = -silence
        private var phase = 0.0

        override fun fill(out: FloatArray): Boolean {
            for (i in out.indices step 2) {
                if (at >= 0) {
                    levelDb = minOf(LOUDEST_DB, START_DB + at / EVERY * STEP_DB)
                    val t = at % EVERY
                    phase = (phase + hz / SoundOut.RATE) % 1.0
                    if (t < TONE) {
                        val edge = minOf(1f, t / FADE, (TONE - t) / FADE)
                        val sample = (sin(2 * PI * phase) * amplitude(levelDb)).toFloat() * edge
                        out[i] = sample
                        out[i + 1] = sample
                    }
                }
                at++
            }
            // Twice at its loudest, then it counts as not heard.
            over = at >= EVERY * (((LOUDEST_DB - START_DB) / STEP_DB).toInt() + 3)
            return !over
        }

        /** It got to its end, rather than being interrupted. */
        @Volatile var over = false
            private set

        val begun get() = levelDb >= START_DB + 2 * STEP_DB
    }

    private val random = Random()
    private val heard = mutableMapOf<Float, MutableList<Float>>()
    private var wave: Rising? = null
    /** Tones done, out of [COUNT]. */
    var done = 0
        private set
    val finished get() = done == COUNT
    /** Whether the two tries for a tone were far apart. */
    val unsure get() = heard.values.any { it.max() - it.min() > 10 }
    val curve get() = suggest(heard.mapValues { it.value.average().toFloat() })

    fun begin() {
        heard.clear()
        done = 0
    }

    /** The next tone. Its pause is never the same, so that nobody can guess when it starts. */
    fun next(): Wave = Rising(ORDER[done % ORDER.size], SoundOut.RATE * (8 + random.nextInt(20)) / 10).also { wave = it }

    /** Returns false when there was nothing to hear yet. */
    fun noticed(): Boolean {
        val wave = wave ?: return false
        if (!wave.begun) return false
        note(wave.levelDb)
        return true
    }

    /** Call when the tone has ended by itself. Returns false when something else ended it. */
    fun missed(): Boolean {
        if (wave?.over != true) return false
        note(LOUDEST_DB)
        return true
    }

    private fun note(db: Float) {
        wave = null
        heard.getOrPut(ORDER[done % ORDER.size]) { mutableListOf() } += db
        done++
    }

    companion object {
        private const val START_DB = -96f
        private const val LOUDEST_DB = -31f
        private const val STEP_DB = 2.5f
        private const val EVERY = SoundOut.RATE * 7 / 10
        private const val TONE = SoundOut.RATE * 4 / 10
        private const val FADE = SoundOut.RATE / 25f
        private val ORDER = listOf(1000f, 2000f, 4000f, 8000f, 500f, 250f)
        /** Each tone twice. */
        val COUNT = ORDER.size * 2

        /**
         * How much louder than 1000 Hz a tone must be for the usual ear to just hear it, from the international
         * standard for equal loudness, rounded.
         */
        private val USUAL = mapOf(250f to 9f, 500f to 2f, 1000f to 0f, 2000f to -4f, 4000f to -8f, 8000f to 10f)

        /**
         * A gentle curve from the quietest levels heard, in dB by Hz: a third of what was missing, so that a
         * mistake or the headphones' own sound can't spoil much.
         */
        fun suggest(heard: Map<Float, Float>): List<Pair<Float, Float>> {
            val lost = heard.toSortedMap().map { (hz, db) -> hz to db - USUAL.getValue(hz) }
            if (lost.isEmpty()) return emptyList()
            val best = lost.map { it.second }.sorted()[lost.size / 3]
            return lost.map { (hz, db) -> hz to ((db - best) / 3).coerceIn(0f, 6f) }
        }
    }
}
