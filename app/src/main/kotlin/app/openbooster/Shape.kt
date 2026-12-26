// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import org.json.JSONObject
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow

/** What to do about the difference between quiet and loud. Only one makes sense at a time. */
enum class Leveling(val label: Int, val about: Int) {
    OFF(R.fraction.off, R.string.shape_level_off_about),
    VOICES_LIGHT(R.string.shape_level_voices_light, R.string.shape_level_voices_light_about),
    /** The only one until 4.6.1. Still saved as [Sound.voices]. */
    VOICES(R.string.shape_level_voices, R.string.clear_voices_about),
    VOICES_STRONG(R.string.shape_level_voices_strong, R.string.shape_level_voices_strong_about),
    SPEECH(R.string.shape_level_speech, R.string.shape_level_speech_about),
    MOVIE(R.string.shape_level_movie, R.string.shape_level_movie_about),
    STEADY(R.string.shape_level_steady, R.string.shape_level_steady_about),
    QUIET(R.string.shape_level_quiet, R.string.shape_level_quiet_about),
}

val Sound.leveling get() = if (shape.leveling != Leveling.OFF) shape.leveling else if (voices) Leveling.VOICES else Leveling.OFF

fun Sound.leveled(new: Leveling) =
    copy(voices = new == Leveling.VOICES, shape = shape.copy(leveling = if (new == Leveling.VOICES) Leveling.OFF else new))

/** Whether voices are lifted in any of the ways to do that, for switches that only know on and off. */
val Sound.clearVoices get() = leveling in setOf(Leveling.VOICES_LIGHT, Leveling.VOICES, Leveling.VOICES_STRONG, Leveling.SPEECH)

/** Leaves another way of evening out alone when voices should not be lifted. */
fun Sound.clearVoices(on: Boolean) = if (on == clearVoices) this else leveled(if (on) Leveling.VOICES else Leveling.OFF)

private val LEAP_HZ = List(24) { 25f * 640f.pow(it / 23f) }

/**
 * By how much the parts of this sound that can't change step by step lift some tone above what it was in [before],
 * in dB. Whoever goes from one to the other takes this off the boost at first, so that nothing gets louder at once.
 */
fun Sound.leapFrom(before: Sound): Float {
    val bands = Booster.eqBands?.hz.orEmpty()
    fun lifts(s: Sound): List<Double> {
        val shape = s.shape
        val eased = shape.easedDb(s.boost)
        fun with(eq: List<Float>) = listOf(false, true).map { ear ->
            s.layers.curve(eq, bands, LEAP_HZ, ear).zip(LEAP_HZ) { db, hz -> db + shape.gainAt(hz, eased) }
        }
        // What Effects takes away for the headroom depends on everything together.
        val room = if (!shape.headroom) 0.0 else maxOf(0.0, with(s.eq).maxOf { ear ->
            ear.zip(LEAP_HZ) { db, hz -> db + Booster.bassDb / 100.0 * (s.bass / (1 + (hz / shape.bassHz).pow(4)) + s.subBass / (1 + (hz / 55).pow(6))) }.max()
        })
        return with(emptyList()).flatten().map { it - room }
    }
    return maxOf(0.0, lifts(inUse).zip(lifts(before.inUse)) { new, old -> new - old }.max()).toFloat()
}

enum class Cleanup(val label: Int) { OFF(R.fraction.off), RUMBLE(R.string.shape_cleanup_rumble), OLD(R.string.shape_cleanup_old) }

/** How hard the limiter works, which keeps loud moments from crackling. [shiftDb] moves where it starts. */
enum class Limiting(val label: Int, val shiftDb: Float, val ratio: Float, val attack: Float, val release: Float) {
    GENTLE(R.string.shape_limiter_gentle, -3f, 10f, 10f, 250f),
    NORMAL(R.string.shape_limiter_normal, 0f, 20f, 10f, 120f),
    LOUD(R.string.shape_limiter_loud, 2f, 20f, 5f, 80f),
}

/** The finer controls of the sound. With nothing changed here, everything sounds as it did before they existed. */
data class Shape(
    val leveling: Leveling = Leveling.OFF,
    /** From -100 (warm) to 100 (bright). */
    val tilt: Int = 0,
    /** From -100 (less mud) to 100 (more warmth): both are about the same low middle notes. */
    val body: Int = 0,
    /** In percent, like [tight]. */
    val air: Int = 0,
    val tight: Int = 0,
    /** Up to where the bass boost reaches, in Hz. */
    val bassHz: Int = BASS_HZ,
    val easeBass: Boolean = false,
    val cleanup: Cleanup = Cleanup.OFF,
    /** Holds back sharp sounds, from 0 (off) to 3 (strong). */
    val soften: Int = 0,
    /** In percent of what the virtualizer does. */
    val wideLow: Int = 0,
    val wideVoices: Int = 100,
    val wideHigh: Int = 100,
    val headroom: Boolean = false,
    val limiting: Limiting = Limiting.NORMAL,
    /** In ms; 0 for what [limiting] chooses. */
    val attack: Int = 0,
    val release: Int = 0,
    /** Bass and treble that the ear misses at a low volume, from 0 to 10. [Comfort] sets it, and it is never saved. */
    val fill: Int = 0,
) {
    /** Without what does nothing by itself, to tell whether the sound is changed at all. */
    val audible
        get() = copy(
            bassHz = BASS_HZ, easeBass = false, wideLow = 0, wideVoices = 100, wideHigh = 100, headroom = false,
            limiting = Limiting.NORMAL, attack = 0, release = 0,
        )

    /** What stays while the equalizer is off, as the boost needs it too. */
    val limiterOnly get() = Shape(limiting = limiting, attack = attack, release = release)

    /** For the child lock: nothing here makes any tone louder. */
    val withoutLifts get() = copy(tilt = 0, body = minOf(body, 0), air = 0)

    /** How much bass to take away at this [boost], in dB. In steps, as each change is sent to the effect. */
    fun easedDb(boost: Float) = if (easeBass) Math.round(((boost - EASE_FROM_DB) * 0.4f).coerceIn(0f, 8f) * 2) / 2f else 0f

    /** The change at this frequency in dB. [eased] comes from [easedDb]. */
    fun gainAt(hz: Float, eased: Float): Double {
        var db = tilt / 100.0 * (1.6 * log2(hz / 800.0)).coerceIn(-6.0, 6.0)
        db += if (body > 0) body / 100.0 * 5 * hump(hz, 220f, 1f) else body / 100.0 * 7 * hump(hz, 300f, 0.8f)
        db += air / 100.0 * 7 / (1 + (11000.0 / hz).pow(4))
        db -= eased / (1 + (hz / (bassHz * 1.3)).pow(4))
        db += fill / 10.0 * (8 / (1 + (hz / 110.0).pow(4)) + 3 / (1 + (8000.0 / hz).pow(2)))
        db += when (cleanup) {
            Cleanup.OFF -> 0.0
            Cleanup.RUMBLE -> without(hz / 45.0, 8)
            Cleanup.OLD -> without(hz / 90.0, 6) + without(7000.0 / hz, 6)
        }
        db += when (leveling) {
            Leveling.SPEECH -> without(hz / 110.0, 4) + 3 * hump(hz, 2800f, 1.2f) + without(9000.0 / hz, 4)
            Leveling.MOVIE -> 2 * hump(hz, 2800f, 1.2f) - 3 / (1 + (hz / 120.0).pow(4))
            Leveling.VOICES_STRONG -> 2 * hump(hz, 2800f, 1.2f) - 2 * hump(hz, 280f, 0.8f)
            else -> 0.0
        }
        return db
    }

    fun toJson(): JSONObject = JSONObject().put("leveling", leveling.name).put("tilt", tilt).put("body", body).put("air", air)
        .put("tight", tight).put("bassHz", bassHz).put("easeBass", easeBass).put("cleanup", cleanup.name).put("soften", soften)
        .put("wideLow", wideLow).put("wideVoices", wideVoices).put("wideHigh", wideHigh).put("headroom", headroom)
        .put("limiting", limiting.name).put("attack", attack).put("release", release)

    companion object {
        /** The most for [soften]. */
        const val SOFTEST = 3
        const val BASS_HZ = 120
        val BASS_RANGE_HZ = 60..240
        val WIDE_RANGE = 0..150
        val ATTACK_MS = 0..50
        val RELEASE_MS = 0..1000
        private const val EASE_FROM_DB = 3f
        private const val MOST_CUT_DB = 24.0

        private fun hump(hz: Float, middle: Float, octaves: Float) = exp(-(log2(hz / middle) / octaves).pow(2)).toDouble()

        /** Cuts what lies below 1. [slope] is how steeply. */
        private fun without(x: Double, slope: Int) = -minOf(MOST_CUT_DB, 10 * log10(1 + x.pow(-slope)))

        /** Null for sounds saved before all this. Anything missing or out of range becomes harmless. */
        fun fromJson(json: JSONObject?): Shape {
            if (json == null) return Shape()
            fun percent(key: String, least: Int = 0) = json.optInt(key).coerceIn(least, 100)
            fun wide(key: String, default: Int) = json.optInt(key, default).coerceIn(WIDE_RANGE)
            return Shape(
                leveling = Leveling.entries.find { it.name == json.optString("leveling") } ?: Leveling.OFF,
                tilt = percent("tilt", -100), body = percent("body", -100), air = percent("air"), tight = percent("tight"),
                bassHz = json.optInt("bassHz", BASS_HZ).coerceIn(BASS_RANGE_HZ), easeBass = json.optBoolean("easeBass"),
                cleanup = Cleanup.entries.find { it.name == json.optString("cleanup") } ?: Cleanup.OFF,
                soften = json.optInt("soften").coerceIn(0, SOFTEST),
                wideLow = wide("wideLow", 0), wideVoices = wide("wideVoices", 100), wideHigh = wide("wideHigh", 100),
                headroom = json.optBoolean("headroom"),
                limiting = Limiting.entries.find { it.name == json.optString("limiting") } ?: Limiting.NORMAL,
                attack = json.optInt("attack").coerceIn(ATTACK_MS), release = json.optInt("release").coerceIn(RELEASE_MS),
            )
        }
    }
}
