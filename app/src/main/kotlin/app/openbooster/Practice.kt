// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import org.json.JSONException
import org.json.JSONObject

/** Turns the bass or the voices of all music down to practise an instrument or singing, and back again. Main thread only. */
object Practice {
    enum class Cut(val label: Int, val hz: ClosedFloatingPointRange<Float>) {
        BASS(R.string.tools_practice_bass, 0f..260f),
        VOICES(R.string.tools_practice_voices, 300f..3800f),
    }

    private const val CUT_DB = -15f
    private const val KEY = "practiceBefore"

    private fun prefs(c: Context) = c.getSharedPreferences("tools", Context.MODE_PRIVATE)
    private val place get() = Booster.device?.let { "${Booster.output}:$it" } ?: Booster.output.name

    /** The equalizer from before, by output or device. */
    private fun saved(c: Context) = try {
        JSONObject(prefs(c).getString(KEY, null) ?: "{}")
    } catch (e: JSONException) {
        JSONObject()
    }

    /** Whether the equalizer of what is playing now waits to be put back. */
    fun active(c: Context) = saved(c).has(place)

    /** The sound to use for [cut], or null without an equalizer. */
    fun start(c: Context, cut: Cut): Sound? {
        val bands = Booster.eqBands ?: return null
        val now = Booster.sound
        val all = saved(c)
        if (!all.has(place)) {
            all.put(place, JSONObject().put("eq", Eq.toJson(now.eq)).put("on", now.eqOn).put("bass", now.bass).put("sub", now.subBass).put("surround", now.surround)
                .put("voices", now.voices))
            prefs(c).edit().putString(KEY, all.toString()).apply()
        }
        val before = before(c) ?: now
        // Everything else stays as it is, because louder parts would only distort.
        val eq = bands.hz.mapIndexed { i, hz ->
            if (hz in cut.hz) maxOf(CUT_DB, bands.minDb) else if (before.eqOn) before.eq.getOrElse(i) { 0f } else 0f
        }
        return before.copy(eq = eq, eqOn = true, bass = if (cut == Cut.BASS || !before.eqOn) 0 else before.bass,
            subBass = if (cut == Cut.BASS || !before.eqOn) 0 else before.subBass, surround = if (before.eqOn) before.surround else 0,
            voices = cut != Cut.VOICES && before.voices && before.eqOn)
    }

    /** The sound as it was, with the boost and everything else as they are now. */
    fun before(c: Context): Sound? {
        val bands = Booster.eqBands ?: return null
        return try {
            val j = saved(c).getJSONObject(place)
            Booster.sound.copy(eq = Eq.adapt(Eq.fromJson(j.getJSONArray("eq")), bands), eqOn = j.getBoolean("on"), bass = j.getInt("bass"),
                subBass = j.getInt("sub"), surround = j.getInt("surround"), voices = j.getBoolean("voices"))
        } catch (e: JSONException) {
            null
        }
    }

    fun forget(c: Context) {
        val all = saved(c)
        all.remove(place)
        prefs(c).edit().putString(KEY, all.toString()).apply()
    }
}
