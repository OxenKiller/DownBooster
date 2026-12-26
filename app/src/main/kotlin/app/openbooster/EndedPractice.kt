// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.abs

/** Version 4.8 could turn the bass or the voices down to play along. Nothing else would bring them back after an update. */
object EndedPractice {
    /** Puts back what each device had, unless its equalizer was changed since. */
    fun putBack(c: Context, sounds: SharedPreferences) {
        val old = c.getSharedPreferences("tools", Context.MODE_PRIVATE)
        val keys = old.all.keys.filter { it.startsWith("sound.") }
        if (keys.isEmpty()) return
        for (key in keys) {
            val place = key.removePrefix("sound.")
            val text = old.all[key] as? String ?: continue
            if (!sounds.contains(key)) continue
            val before = Sound.load(old, place, Output.SPEAKER)
            if (cut(before, Sound.load(sounds, place, Output.SPEAKER))) sounds.edit().putString(key, text).apply()
        }
        old.edit().apply { keys.forEach(::remove) }.apply()
    }

    /** Whether [now] is [before] with nothing but some bands turned all the way down. */
    private fun cut(before: Sound, now: Sound): Boolean {
        val lowest = now.eq.minOrNull() ?: return false
        if (lowest > -9 || !now.eqOn) return false
        fun was(i: Int) = if (before.eqOn) before.eq.getOrElse(i) { 0f } else 0f
        return now.eq.indices.all { i -> now.eq[i] == lowest || abs(now.eq[i] - was(i)) < 0.05f } && now.eq.indices.any { abs(now.eq[it] - was(it)) >= 0.05f }
    }
}
