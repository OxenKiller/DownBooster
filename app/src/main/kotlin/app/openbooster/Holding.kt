// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.media.audiofx.DynamicsProcessing

/**
 * A range of the sound that is held back when it gets too loud, up to [end] Hz. The limiter works on
 * everything at once, so without this a strong bass would press down the voices and make them muffled.
 */
data class Range(
    val end: Float, val attack: Float, val release: Float, val threshold: Float, val ratio: Float = 6f, val lift: Float = 0f,
    /** Below this it is only noise, which shouldn't be lifted. */
    val silence: Float = -65f,
) {
    fun band(on: Boolean) = DynamicsProcessing.MbcBand(
        on, end, attack, release, ratio, threshold, 6f, if (lift > 0) silence else -90f, if (lift > 0) 2f else 1f, 0f, lift,
    )
}

/** What reacts to loudness: the [ranges] and the limiter after them. */
data class Holding(
    val on: Boolean, val ranges: List<Range>, val attack: Float, val release: Float, val ratio: Float, private val shiftDb: Float,
) {
    fun limiter(frameMs: Float) =
        DynamicsProcessing.Limiter(true, on, 0, attack, release, ratio, (if (frameMs > 10) -7f else -6f) + shiftDb, 0f)

    companion object {
        /** Together they stay just below the limiter. Bass may use the most room, so that a strong boost doesn't sound thin. */
        private val RANGES = listOf(
            Range(160f, 6f, 200f, -8.5f), Range(800f, 4.5f, 165f, -14f), Range(3200f, 3f, 130f, -16f, 8f), Range(20000f, 1.5f, 100f, -16f, 8f),
        )
        /** The same for the phone's own speaker, which can't play deep bass: its room is of more use to everything else. */
        private val SPEAKER_RANGES = listOf(
            Range(160f, 4f, 200f, -14f), Range(800f, 3f, 165f, -13f), Range(3200f, 2f, 130f, -12.5f, 8f), Range(20000f, 1f, 100f, -13.5f, 8f),
        )
        /**
         * The same for clear voices: quiet speech is lifted, and what is loud already is held back early. The low middle is
         * lifted as much as the rest: without it voices sound thin, and are no easier to follow.
         */
        private val VOICE_RANGES = listOf(
            Range(160f, 11f, 540f, -30f, 2f), Range(800f, 8.5f, 450f, -36.5f, 5f, 14f), Range(3200f, 7f, 450f, -38.5f, 7.5f, 13.5f), Range(20000f, 4.5f, 360f, -40f, 3f, 11f),
        )
        private val LIGHT_RANGES = listOf(
            Range(160f, 10f, 400f, -19.5f, 2f), Range(800f, 8f, 340f, -29.5f, 3f, 7f), Range(3200f, 6.5f, 340f, -30.5f, 4f, 6f), Range(20000f, 4f, 270f, -35f, 3f, 7f),
        )
        /** Stronger by holding back more, not by lifting more. */
        private val STRONG_RANGES = listOf(
            Range(160f, 8f, 300f, -38f, 4f), Range(800f, 6f, 250f, -40f, 4f, 11f), Range(3200f, 5f, 250f, -44f, 4f, 14f), Range(20000f, 3f, 200f, -44f, 4f, 10f),
        )
        /** Explosions are mostly bass. Slower to let go, so that the background doesn't rise between two of them. */
        private val MOVIE_RANGES = listOf(
            Range(160f, 4f, 780f, -24.5f, 4f), Range(800f, 4f, 780f, -36.5f, 4.5f, 13.5f), Range(3200f, 4f, 780f, -41f, 5.5f, 14.5f), Range(20000f, 2f, 780f, -40f, 7f, 11.5f),
        )
        /** Letting go this slowly evens out whole songs but leaves the beat alone. Alike everywhere, to keep the tone. */
        private val STEADY_RANGES = listOf(160f, 800f, 3200f, 20000f).map { Range(it, 40f, 4000f, -32f, 3f, 7f) }
        private val QUIET_RANGES = listOf(160f, 800f, 3200f, 20000f).map { Range(it, 15f, 700f, -34f, 2f, 9f) }

        /**
         * The boost and the phone's volume come before the ranges, which start so early that they would take most of the
         * boost away again, and mistake soft speech at a low volume for noise. So they move along with both.
         */
        private class Moving(
            /** By how much of the boost, in dB. Beyond it, loud moments would crackle. */
            val boost: Float,
            /** How much more is lifted at a low volume, in dB, where nothing can crackle and soft sounds are the first to get lost. */
            val lift: Float,
        )
        private val MOVING = mapOf(
            Leveling.VOICES_LIGHT to Moving(5f, 4f), Leveling.VOICES to Moving(7f, 9f), Leveling.SPEECH to Moving(7f, 9f),
            Leveling.VOICES_STRONG to Moving(12f, 12f), Leveling.MOVIE to Moving(9f, 11f), Leveling.STEADY to Moving(6f, 4f),
            Leveling.QUIET to Moving(0f, 6f),
        )
        private const val LIFT_PER_DB = 0.45f
        /** Below this there is nothing left to tell apart. */
        private const val LOWEST_DB = -50f

        /** Where the highest range is divided to hold back sharp sounds: piercing notes, the letter S, and all above. */
        private val SHARP_ENDS = listOf(5000f, 9500f, 20000f)
        private val SHARP_DB = listOf(-17f, -21f, -23f)
        private const val SHARPER_DB = 5f

        /** [speaker] is whether the phone's own speaker plays it, and [volumeDb] what the phone's volume took away before. */
        fun of(sound: Sound, speaker: Boolean, volumeDb: Float): Holding {
            // It reacts to average loudness, so it needs this much room to keep short peaks from
            // crackling. Untouched sound skips it.
            val on = sound.copy(boost = maxOf(0f, sound.boost), shape = sound.shape.audible) != Sound(eqOn = sound.eqOn)
            val shape = sound.shape
            val limiting = shape.limiting
            val attack = if (shape.attack > 0) shape.attack.toFloat() else limiting.attack
            val release = if (shape.release > 0) shape.release.toFloat() else limiting.release
            val normal = Limiting.NORMAL
            // In steps, as each change is sent to the effect.
            val moving = MOVING[sound.leveling]
            val later = if (moving == null) 0f else Math.round((volumeDb + minOf(sound.boost, moving.boost)).coerceAtLeast(LOWEST_DB) * 2) / 2f
            val more = if (moving == null) 0f else minOf(moving.lift, Math.round(-volumeDb * LIFT_PER_DB * 2) / 2f)
            val ranges = ranges(sound, speaker).map {
                // The limiter would hardly be heard, as these act before it.
                val near = it.threshold > NEAR_LIMITER_DB
                it.copy(
                    attack = it.attack * attack / normal.attack,
                    release = if (release == normal.release) it.release else (it.release * release / normal.release).coerceAtMost(SLOWEST_MS),
                    threshold = it.threshold + if (near) limiting.shiftDb else later, silence = it.silence + later,
                    lift = it.lift + more,
                )
            }
            return Holding(on, ranges, attack, release, limiting.ratio, limiting.shiftDb)
        }

        private const val NEAR_LIMITER_DB = -17f
        private const val SLOWEST_MS = 5000f

        private fun ranges(sound: Sound, speaker: Boolean): List<Range> {
            val shape = sound.shape
            val all = when (sound.leveling) {
                Leveling.OFF -> if (speaker) SPEAKER_RANGES else withBass(sound.bass + sound.subBass)
                Leveling.VOICES, Leveling.SPEECH -> VOICE_RANGES
                Leveling.VOICES_LIGHT -> LIGHT_RANGES
                Leveling.VOICES_STRONG -> STRONG_RANGES
                Leveling.MOVIE -> MOVIE_RANGES
                Leveling.STEADY -> STEADY_RANGES
                Leveling.QUIET -> QUIET_RANGES
            }
            val bass = tighter(all[0].copy(end = shape.bassHz * 4 / 3f), shape.tight / 100f)
            return listOf(bass) + all.subList(1, 3) + softer(all[3], shape.soften)
        }

        /** Who turns up the bass gets more room for it, or much of it would be held back again. [percent] is of both kinds together. */
        private fun withBass(percent: Int) =
            RANGES.mapIndexed { i, range -> if (i == 0) range.copy(threshold = range.threshold + minOf(percent, 100) / 25 * 0.375f) else range }

        /** Lets the hit through and then holds back the tail, which is what sounds boomy. */
        private fun tighter(bass: Range, much: Float): Range {
            if (much == 0f) return bass
            fun towards(from: Float, to: Float) = from + (to - from) * much
            val lower = if (bass.threshold > NEAR_LIMITER_DB) 14f else 6f
            return bass.copy(
                attack = towards(bass.attack, maxOf(bass.attack, 35f)), release = towards(bass.release, minOf(bass.release, 110f)),
                threshold = bass.threshold - lower * much, ratio = towards(bass.ratio, 3f),
            )
        }

        private fun softer(high: Range, much: Int): List<Range> {
            if (much == 0) return listOf(high)
            return SHARP_ENDS.zip(SHARP_DB) { end, db ->
                high.copy(
                    end = end, attack = minOf(high.attack, 1.5f), release = minOf(high.release, 100f),
                    threshold = minOf(high.threshold, db - SHARPER_DB * much),
                    ratio = if (high.lift > 0) high.ratio + much else 2f + much,
                    lift = maxOf(0f, high.lift - 1.5f * much),
                )
            }
        }
    }
}
