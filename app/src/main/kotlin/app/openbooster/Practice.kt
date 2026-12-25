// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.content.SharedPreferences

/** Turns the bass or the voices of all music down to practise an instrument or singing, and back again. Main thread only. */
object Practice {
    enum class Cut(val label: Int, val hz: ClosedFloatingPointRange<Float>) {
        BASS(R.string.tools_practice_bass, 0f..260f),
        VOICES(R.string.tools_practice_voices, 300f..3800f),
    }

    private const val CUT_DB = -15f

    /** During guest mode or the child lock the sound isn't the user's own, so it is only kept until that ends. */
    private var lent: Pair<String, Sound>? = null

    private fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("tools", Context.MODE_PRIVATE)
    /** The same key as [Sound.save] uses. */
    private fun key(place: String) = "sound.$place"

    private fun saved(c: Context): Sound? {
        val place = Booster.place
        if (RuleGuard.on) return lent?.takeIf { it.first == place }?.second
        lent = null
        return if (prefs(c).contains(key(place))) Sound.load(prefs(c), place, Booster.output) else null
    }

    /** Whether the equalizer of what is playing now waits to be put back. */
    fun active(c: Context) = saved(c) != null

    /** The sound to use for [cut], or null without an equalizer. */
    fun start(c: Context, cut: Cut): Sound? {
        val bands = Booster.eqBands ?: return null
        val now = Booster.own.copy(boost = Booster.sound.boost)
        if (!active(c)) if (RuleGuard.on) lent = Booster.place to now else now.save(prefs(c), Booster.place)
        val before = before(c) ?: now
        // Nothing that was off may start to be heard, now that the equalizer is on.
        val heard = if (before.eqOn) before
        else before.copy(eq = emptyList(), bass = 0, subBass = 0, surround = 0, voices = false, shape = before.shape.limiterOnly, layers = before.layers.beneath)
        fun List<Float>.without() = bands.hz.mapIndexed { i, hz -> if (hz in cut.hz) maxOf(CUT_DB, bands.minDb) else getOrElse(i) { 0f } }
        // Everything else stays as it is, because louder parts would only distort.
        val eq = heard.eq.without()
        val new = heard.copy(eq = eq, eqOn = true, layers = heard.layers.withEars(eq, heard.layers.right(heard.eq).without()))
        return when (cut) {
            Cut.BASS -> new.copy(bass = 0, subBass = 0)
            Cut.VOICES -> new.clearVoices(false)
        }
    }

    /** The sound as it was, with the boost, balance and headphone correction as they are now. */
    fun before(c: Context): Sound? {
        val bands = Booster.eqBands ?: return null
        val old = saved(c) ?: return null
        val now = Booster.sound
        return old.copy(
            boost = now.boost, balance = now.balance, eq = Eq.adapt(old.eq, bands),
            layers = old.layers.adapt(old.eq, bands).copy(correction = now.layers.correction),
        )
    }

    fun forget(c: Context) {
        lent = null
        if (!RuleGuard.on) prefs(c).edit().remove(key(Booster.place)).apply()
    }
}
