// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

/** Turns what somebody finds hard to hear into sound settings. Not a hearing test, and it never turns up the boost. */
object EasySetup {
    /** What can be hard to hear, in the order of R.array.hard_to_hear. */
    private const val SPEECH = 0
    private const val HIGH = 1
    private const val DEEP = 2
    private const val SHARP = 3
    /** Percent that the stronger side gets quieter: 6 dB. */
    private const val LEAN = 50

    /** Points of a curve in Hz and dB for each of them. */
    private val CURVES = mapOf(
        SPEECH to listOf(150f to 0f, 300f to -2f, 1000f to 0f, 2500f to 3f, 4000f to 3f, 8000f to 0f),
        HIGH to listOf(1500f to 0f, 3500f to 3f, 7000f to 5f),
        DEEP to listOf(120f to 4f, 350f to 0f),
        SHARP to listOf(2500f to 0f, 5000f to -4f, 8000f to -6f),
    )

    /** [weaker] is the side that hears less: -1 for left, 1 for right, 0 for none. */
    fun sound(now: Sound, bands: EqBands?, hard: Set<Int>, weaker: Int): Sound {
        val eq = bands?.let { b ->
            val each = hard.mapNotNull(CURVES::get).map { Eq.interpolate(it, b.hz) }
            b.hz.indices.map { i -> (Math.round(each.sumOf { it[i].toDouble() } * 2) / 2f).coerceIn(b.minDb, b.maxDb) }
        }
        val new = if (hard.isEmpty()) now else now.copy(
            eq = eq ?: now.eq, eqOn = true,
            layers = if (eq == null) now.layers else now.layers.copy(rightExtra = emptyList()), // The curve is for both ears.
        )
        return new.clearVoices(now.clearVoices || (SPEECH in hard && Effects.canClearVoices))
            .copy(balance = if (weaker == 0) now.balance else weaker * LEAN)
    }
}
