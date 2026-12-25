// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import kotlin.math.abs

/**
 * Something that can bother somebody about a sound, and the curve that helps, as (Hz, dB) at normal
 * strength. Most help by turning down what is too much, as that can't distort.
 */
enum class Complaint(
    val label: Int, val about: Int, val region: Region, private val shape: List<Pair<Int, Float>>,
    /** For the phone's own speaker, which can't play deep notes at all. */
    private val onSpeaker: List<Pair<Int, Float>>? = null,
    /** How much of the bass boost to take back as well, in percent points. */
    val lessBass: Int = 0,
) {
    BOOMY(R.string.boomy, R.string.boomy_about, Region.BASS, listOf(40 to -2f, 80 to -3.5f, 125 to -4f, 200 to -3f, 350 to -1f, 600 to 0f), lessBass = 25),
    MUDDY(R.string.muddy, R.string.muddy_about, Region.BASS, listOf(100 to 0f, 200 to -2.5f, 320 to -3.5f, 500 to -2f, 800 to 0f, 2000 to 0f, 3000 to 1f, 6000 to 1f, 9000 to 0f), lessBass = 15),
    WEAK_BASS(
        R.string.weak_bass, R.string.weak_bass_about, Region.BASS, listOf(30 to 3f, 60 to 4f, 110 to 3f, 200 to 1f, 350 to 0f),
        onSpeaker = listOf(80 to 0f, 130 to 2f, 220 to 3f, 400 to 1.5f, 700 to 0f),
    ),
    QUIET_VOICES(
        R.string.quiet_voices, R.string.quiet_voices_about, Region.VOICES,
        listOf(60 to -2f, 150 to -2f, 300 to -1f, 700 to 0f, 1500 to 2f, 3000 to 3f, 4500 to 1.5f, 7000 to 0f, 14000 to -1f), lessBass = 20,
    ),
    THIN(R.string.thin, R.string.thin_about, Region.VOICES, listOf(80 to 0f, 130 to 1.5f, 220 to 2.5f, 400 to 2.5f, 700 to 1f, 1200 to 0f, 3000 to -1f, 12000 to -1f)),
    NASAL(R.string.nasal, R.string.nasal_about, Region.VOICES, listOf(400 to 0f, 750 to -2.5f, 1100 to -3f, 1700 to -1.5f, 2600 to 0f)),
    SHARP(R.string.sharp, R.string.sharp_about, Region.TREBLE, listOf(1500 to 0f, 2500 to -2f, 3500 to -3.5f, 5000 to -3f, 8000 to -2f, 14000 to -1f)),
    HISSING(R.string.hissing, R.string.hissing_about, Region.TREBLE, listOf(4000 to 0f, 5500 to -2.5f, 7500 to -4f, 9500 to -2.5f, 13000 to -1f, 16000 to 0f)),
    DULL(R.string.dull, R.string.dull_about, Region.TREBLE, listOf(1500 to 0f, 3000 to 1.5f, 6000 to 3f, 10000 to 4f, 16000 to 3f));

    fun db(hz: Float, speaker: Boolean): Double {
        val points = (onSpeaker?.takeIf { speaker } ?: shape).map { (at, db) -> at.toFloat() to db }
        return Eq.interpolate(points, listOf(hz))[0].toDouble()
    }
}

/**
 * One try at helping with a [complaint], starting from a sound that is kept as [eq], [bass] and [subBass].
 * The answers home in on the right strength: each time the direction changes, the steps get half as large.
 */
class Attempt(val complaint: Complaint, val eq: List<Float>, private val bass: Int, private val subBass: Int, private val speaker: Boolean) {
    private var strength = 1f
    private var step = 0.5f
    private var stronger: Boolean? = null

    val canGrow get() = strength < MOST
    val canShrink get() = strength > LEAST

    fun change(more: Boolean) {
        if (stronger != null && stronger != more) step = maxOf(LEAST, step / 2)
        stronger = more
        strength = (strength + if (more) step else -step).coerceIn(LEAST, MOST)
    }

    /** The sound with the help added. Never touches the boost, or anything else that may have changed meanwhile. */
    fun after(now: Sound, bands: EqBands): Sound {
        val change = Curves.averaged(bands) { complaint.db(it, speaker) * strength }
        val new = eq.zip(change) { old, by -> Eq.tenth(old + by).coerceIn(bands.minDb, bands.maxDb) }
        val less = (complaint.lessBass * strength / 5).toInt() * 5
        return now.copy(eq = Curves.kept(new, eq, EqOptions.locked(eq.size)), bass = lowered(bass, less), subBass = lowered(subBass, less))
    }

    private fun lowered(from: Int, by: Int) = maxOf(0, from - by)

    fun before(now: Sound) = now.copy(eq = eq, bass = bass, subBass = subBass)

    /** The ranges that change by [LEAST_DB] or more, and their largest change in dB, strongest first. */
    fun changes(after: Sound, bands: EqBands): List<Pair<Zone, Float>> {
        val by = after.eq.zip(eq) { new, old -> new - old }
        return bands.hz.indices.groupBy { Zone.of(bands.hz[it]) }
            .map { (zone, its) -> zone to its.map { by[it] }.maxBy { abs(it) } }
            .filter { abs(it.second) >= LEAST_DB }.sortedByDescending { abs(it.second) }
    }

    fun bassChange(after: Sound): List<Triple<Int, Int, Int>> = listOf(Triple(R.string.bass, bass, after.bass), Triple(R.string.sub_bass, subBass, after.subBass))
        .filter { it.second != it.third }

    private companion object {
        const val LEAST = 0.125f
        const val MOST = 3f
        const val LEAST_DB = 0.3f
    }
}
