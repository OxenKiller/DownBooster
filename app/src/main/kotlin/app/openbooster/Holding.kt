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

/**
 * What the phone's volume takes away, in dB. Mostly before our effects hear the sound, but [after] them for single apps
 * and for Bluetooth devices, which turn it down themselves. [clearer] is whether soft sounds are lifted at a low volume.
 */
data class Volume(val db: Float = 0f, val after: Boolean = false, val clearer: Boolean = false)

/** What reacts to loudness: the [ranges] and the limiter after them. */
data class Holding(
    val on: Boolean, val ranges: List<Range>, val attack: Float, val release: Float, val ratio: Float, private val thresholdDb: Float,
) {
    fun limiter(frameMs: Float) =
        DynamicsProcessing.Limiter(true, on, 0, attack, release, ratio, thresholdDb - if (frameMs > 10) 1 else 0, 0f)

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
        /** Letting go this slowly evens out whole songs but leaves the beat alone. Each starts where music usually is, to keep the tone. */
        private val STEADY_RANGES = listOf(
            Range(160f, 40f, 4000f, -26f, 3f, 4f), Range(800f, 40f, 4000f, -30f, 3f, 6f),
            Range(3200f, 40f, 4000f, -35f, 3f, 8f), Range(20000f, 40f, 4000f, -42f, 3f, 10f),
        )
        private val QUIET_RANGES = listOf(
            Range(160f, 15f, 700f, -28f, 2f, 6f), Range(800f, 15f, 700f, -32f, 2f, 8f),
            Range(3200f, 15f, 700f, -36f, 2f, 9.5f), Range(20000f, 15f, 700f, -44f, 2f, 12f),
        )
        /** Without any evening out chosen, soft sounds still get lost at a low volume. Much gentler, as music comes through here too. */
        private val SOFT_RANGES = listOf(
            Range(160f, 12f, 450f, -24f, 1.6f, 10f), Range(800f, 10f, 450f, -30f, 2.2f, 11f),
            Range(3200f, 8f, 450f, -32f, 2.5f, 12f), Range(20000f, 5f, 450f, -37f, 2.2f, 12f),
        )
        /**
         * What [Limiting.GENTLE] and [Limiting.LOUD] do to a plain boost. Soft moments are lifted, so that the limiter can start low
         * and cut off next to nothing, or high to be loud. They let go fast, so the loudness moves a little more than usual.
         */
        private val GENTLE_RANGES = listOf(
            Range(160f, 6.8f, 24f, -10f, 2.4f, 7f), Range(800f, 5.1f, 20f, -9.4f, 2.4f, 5.6f),
            Range(3200f, 3.4f, 15.5f, -7.7f, 2.4f, 5.6f), Range(20000f, 1.7f, 12f, -13.5f, 2.4f, 5.6f),
        )
        private val LOUD_RANGES = listOf(
            Range(160f, 6.8f, 24f, -9f, 2f, 7f), Range(800f, 5.1f, 20f, -7.5f, 2f, 8f),
            Range(3200f, 3.4f, 15.5f, -9.2f, 2f, 8f), Range(20000f, 1.7f, 12f, -7.3f, 2f, 8f),
        )
        /** For a boost that [Engine.BOTH] shares: the peaks are tamed already, so these only level what is left. */
        private val SHARED_RANGES = listOf(
            Range(160f, 7f, 10f, -14f, 5.3f, 5.5f), Range(800f, 5.3f, 8.3f, -13.4f, 5.3f, 1f),
            Range(3200f, 3.5f, 6.5f, -13.5f, 5.3f, 1f), Range(20000f, 1.8f, 5f, -16.7f, 5.3f, 1f),
        )
        private const val SHARED_RELEASE_MS = 50f
        private const val SHARED_LIMIT_DB = -9f
        private const val SHARED_WHOLE_FROM_DB = 12f
        private const val STYLED_RELEASE_MS = 25f
        private const val GENTLE_LIMIT_DB = -11.5f
        private const val LOUD_LIMIT_DB = -8f
        /** From this boost on they work fully. Without a boost, nothing may get louder. */
        private const val WHOLE_FROM_DB = 6f

        /** Where the volume comes after the effects, the lifted sound still has to fit below the limiter. */
        private val SOFT_LIFTS_AFTER = listOf(5f, 6f, 6.5f, 7f)

        /**
         * The boost and the phone's volume come before the ranges, which start so early that they would take most of the
         * boost away again, and mistake soft speech at a low volume for noise. So they move along with both.
         */
        private class Moving(
            /** By how much of the boost, in dB. Beyond it, loud moments would crackle. */
            val boost: Float,
            /** How much more is lifted at a low volume, in dB, where nothing can crackle and soft sounds are the first to get lost. */
            val lift: Float,
            /** Up to this boost, half of [lift] still fits where the volume comes after the effects. */
            val room: Float? = null,
        )
        private val MOVING = mapOf(
            Leveling.VOICES_LIGHT to Moving(5f, 4f), Leveling.VOICES to Moving(7f, 9f, 0f), Leveling.SPEECH to Moving(7f, 9f, 0f),
            Leveling.VOICES_STRONG to Moving(12f, 12f, 3f), Leveling.MOVIE to Moving(9f, 11f, 0f), Leveling.STEADY to Moving(6f, 4f),
            Leveling.QUIET to Moving(0f, 6f),
        )
        /**
         * Where the limiter starts. It sees average loudness, and peaks above it are cut off, which crackles. The peaks of
         * speech stand out the most, and the more so the more it was lifted.
         */
        private val LIMIT_DB = mapOf(
            Leveling.VOICES_LIGHT to -9.5f, Leveling.VOICES to -10.5f, Leveling.SPEECH to -10.5f, Leveling.VOICES_STRONG to -11.5f,
            Leveling.MOVIE to -10f, Leveling.STEADY to -7.5f, Leveling.QUIET to -7f,
        )
        private const val LIMIT_SPEAKER_DB = -8f
        private const val LIMIT_HEADPHONES_DB = -6.5f
        /** The limiter has to be faster than the ranges, or the start of each beat and word slips through. */
        private const val LIMITER_FASTER = 5
        private const val LIFT_PER_DB = 0.45f
        /** The part of it that still fits where the volume comes after the effects. */
        private const val LIFT_AFTER = 0.2f
        /** Below this there is nothing left to tell apart. */
        private const val LOWEST_DB = -50f

        /** Where the highest range is divided to hold back sharp sounds: piercing notes, the letter S, and all above. */
        private val SHARP_ENDS = listOf(5000f, 9500f, 20000f)
        private val SHARP_DB = listOf(-17f, -21f, -23f)
        private const val SHARPER_DB = 5f

        /** Whether [Engine.BOTH] is any better: every other way to hold back was made for DynamicsProcessing alone. */
        fun shareable(sound: Sound) = sound.leveling == Leveling.OFF && sound.boost > 0 &&
            sound.shape.run { limiting == Limiting.NORMAL && attack == 0 && release == 0 }

        /** [speaker] is whether the phone's own speaker plays it, and [shared] whether LoudnessEnhancer does a part of the boost. */
        fun of(sound: Sound, speaker: Boolean, volume: Volume, shared: Boolean = false): Holding {
            // It reacts to average loudness, so it needs this much room to keep short peaks from
            // crackling. Untouched sound skips it.
            val on = sound.copy(boost = maxOf(0f, sound.boost), shape = sound.shape.audible) != Sound(eqOn = sound.eqOn)
            val shape = sound.shape
            val limiting = shape.limiting
            val attack = if (shape.attack > 0) shape.attack.toFloat() else limiting.attack
            val release = if (shape.release > 0) shape.release.toFloat() else limiting.release
            val normal = Limiting.NORMAL
            val plain = styled(sound) || shared
            // In steps, as each change is sent to the effect.
            val moving = MOVING[sound.leveling]
            val before = if (volume.after) 0f else volume.db
            val later = if (moving == null) 0f else halves((before + minOf(sound.boost, moving.boost)).coerceAtLeast(LOWEST_DB))
            val fits = if (volume.after) maxOf(LIFT_AFTER * ((12 - sound.boost) / 6).coerceIn(0f, 1f), roomFor(moving, sound.boost)) else 1f
            val more = if (moving == null) 0f else halves(minOf(moving.lift, -volume.db * LIFT_PER_DB) * fits)
            val ranges = ranges(sound, speaker, volume, shared).map {
                // The limiter would hardly be heard, as these act before it.
                val near = it.threshold > NEAR_LIMITER_DB
                if (plain) it.copy(silence = it.silence + later) else it.copy(
                    attack = it.attack * attack / normal.attack,
                    release = if (release == normal.release) it.release else (it.release * release / normal.release).coerceAtMost(SLOWEST_MS),
                    threshold = it.threshold + if (near) limiting.shiftDb else later, silence = it.silence + later,
                    lift = it.lift + more,
                )
            }
            val quick = if (shape.attack > 0) attack else attack / LIMITER_FASTER
            val limit = LIMIT_DB[sound.leveling] ?: if (speaker) LIMIT_SPEAKER_DB else LIMIT_HEADPHONES_DB
            if (shared) {
                val much = sharing(sound.boost)
                return Holding(on, ranges, quick, towards(release, SHARED_RELEASE_MS, much), normal.ratio, towards(limit, SHARED_LIMIT_DB, much))
            }
            if (plain) return Holding(on, ranges, normal.attack / LIMITER_FASTER, towards(release, STYLED_RELEASE_MS, whole(sound.boost)), normal.ratio, towards(limit, if (limiting == Limiting.LOUD) LOUD_LIMIT_DB else GENTLE_LIMIT_DB, whole(sound.boost)))
            return Holding(on, ranges, quick, release, limiting.ratio, limit + limiting.shiftDb)
        }

        /** Beyond it, each dB of boost takes a tenth away. More would crackle. */
        private fun roomFor(moving: Moving?, boost: Float) = moving?.room?.let { 0.5f - 0.1f * maxOf(0f, boost - it) } ?: 0f

        /** Whether [GENTLE_RANGES] or [LOUD_RANGES] are used. Who sets the times by hand gets those instead. */
        private fun styled(sound: Sound) = sound.leveling == Leveling.OFF && sound.boost > 0 &&
            sound.shape.run { limiting != Limiting.NORMAL && attack == 0 && release == 0 }

        private fun whole(boost: Float) = (boost / WHOLE_FROM_DB).coerceIn(0f, 1f)

        private fun sharing(boost: Float) = (boost / SHARED_WHOLE_FROM_DB).coerceIn(0f, 1f)

        private fun towards(from: Float, to: Float, much: Float) = from + (to - from) * much

        private const val NEAR_LIMITER_DB = -17f
        private const val SLOWEST_MS = 5000f

        private fun ranges(sound: Sound, speaker: Boolean, volume: Volume, shared: Boolean): List<Range> {
            val shape = sound.shape
            val all = when (sound.leveling) {
                Leveling.OFF -> clearer(style(sound, shared, if (speaker) SPEAKER_RANGES else withBass(sound.bass + sound.subBass)), sound.boost, volume)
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

        private fun style(sound: Sound, shared: Boolean, usual: List<Range>): List<Range> {
            if (!shared && !styled(sound)) return usual
            val much = if (shared) sharing(sound.boost) else whole(sound.boost)
            val wanted = when {
                shared -> SHARED_RANGES
                sound.shape.limiting == Limiting.LOUD -> LOUD_RANGES
                else -> GENTLE_RANGES
            }
            return usual.zip(wanted) { a, b ->
                a.copy(
                    attack = towards(a.attack, b.attack, much), release = towards(a.release, b.release, much),
                    threshold = towards(a.threshold, b.threshold, much), ratio = towards(a.ratio, b.ratio, much), lift = b.lift * much,
                )
            }
        }

        private fun halves(db: Float) = Math.round(db * 2) / 2f

        /** Moves [usual] towards [SOFT_RANGES] the lower the volume is. Without a boost the sound stays as it was made. */
        private fun clearer(usual: List<Range>, boost: Float, volume: Volume): List<Range> {
            if (!volume.clearer) return usual
            val quiet = if (volume.after) volume.db else volume.db + boost
            val fits = if (volume.after) ((15 - boost) / 9).coerceIn(0f, 1f) else 1f
            // In steps, as each change is sent to the effect.
            val much = Math.round(((-quiet - 6) / 25).coerceIn(0f, 1f) * (boost / 3).coerceIn(0f, 1f) * fits * 20) / 20f
            if (much == 0f) return usual
            val later = halves((if (volume.after) minOf(boost, 6f) else quiet).coerceAtLeast(LOWEST_DB))
            fun towards(from: Float, to: Float) = from + (to - from) * much
            return usual.mapIndexed { i, range ->
                val soft = SOFT_RANGES[i]
                range.copy(
                    attack = towards(range.attack, soft.attack), release = towards(range.release, soft.release),
                    threshold = towards(range.threshold, soft.threshold + later), ratio = towards(range.ratio, soft.ratio),
                    lift = towards(range.lift, if (volume.after) SOFT_LIFTS_AFTER[i] else soft.lift), silence = soft.silence + later,
                )
            }
        }

        /** Who turns up the bass gets more room for it, or much of it would be held back again. [percent] is of both kinds together. */
        private fun withBass(percent: Int) =
            RANGES.mapIndexed { i, range -> if (i == 0) range.copy(threshold = range.threshold + minOf(percent, 100) / 25 * 0.375f) else range }

        /** Lets the hit through and then holds back the tail, which is what sounds boomy. The lift makes up for it, or there would just be less bass. */
        private fun tighter(bass: Range, much: Float): Range {
            if (much == 0f) return bass
            fun towards(from: Float, to: Float) = from + (to - from) * much
            val lower = if (bass.threshold > NEAR_LIMITER_DB) 14f else 6f
            return bass.copy(
                attack = towards(bass.attack, maxOf(bass.attack, 50f)), release = towards(bass.release, minOf(bass.release, 110f)),
                threshold = bass.threshold - lower * much, ratio = towards(bass.ratio, 4f), lift = bass.lift + lower / 3 * much,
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
