// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Handler
import kotlin.math.roundToInt

/**
 * Keeps the speaker quiet when headphones are pulled out or disconnect. Android says so shortly before the sound
 * moves to the speaker, where the settings for the headphones could be painfully loud. Afterwards the sound rises
 * slowly to what is set for the speaker.
 */
class Unplug(private val handler: Handler, private val apply: () -> Unit) {
    /** How much of the sound settings is in use, from 0 to 1. */
    private var part = 1f
    private val rise = object : Runnable {
        override fun run() {
            part = minOf(1f, part + 1f / STEPS)
            apply()
            if (part < 1f) handler.postDelayed(this, STEP_MS)
        }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag") // Only Android itself can send this.
    fun listen(c: Context) {
        c.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                quiet()
                apply()
            }
        }, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
    }

    /** The next [soften] gives the original sound. */
    fun quiet() {
        part = 0f
        handler.removeCallbacks(rise)
        handler.postDelayed(rise, LONGEST_MS) // In case the output stays the same after all.
    }

    /** The sound goes where it belongs now. */
    fun settled() {
        if (part >= 1f) return
        handler.removeCallbacks(rise)
        handler.postDelayed(rise, STEP_MS)
    }

    fun soften(s: Sound): Sound {
        val part = part
        if (part >= 1f) return s
        fun some(value: Int) = (value * part).roundToInt()
        return s.copy(
            boost = s.boost * part - (if (part > 0) s.leapFrom(Sound()) * (1 - part) else 0f), eq = s.eq.map { it * part }, bass = some(s.bass), subBass = some(s.subBass),
            surround = some(s.surround), voices = s.voices && part > 0,
            shape = if (part > 0) s.shape else s.shape.limiterOnly, layers = if (part > 0) s.layers else Layers(),
        )
    }

    private companion object {
        const val STEPS = 6
        const val STEP_MS = 200L
        const val LONGEST_MS = 3000L
    }
}
