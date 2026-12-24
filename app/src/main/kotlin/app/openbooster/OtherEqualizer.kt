// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/**
 * Notices when something else shapes the sound of a player as well, such as Android's own equalizer
 * that many music apps open from their settings. Both add up, so ours seems wrong or without effect.
 */
class OtherEqualizer(private val sessions: () -> Map<Int, String>, private val onChange: () -> Unit) {
    /** The app that has one, or null. */
    var app: String? = null
        private set

    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val look = Runnable {
        val all = sessions()
        worker.execute {
            val found = all.entries.firstOrNull { (session, _) -> shaped(session) }?.value
            handler.post { found(found) }
        }
    }
    private var started = false

    /** Others attach only after the player has announced its sound, so wait a moment. */
    fun lookSoon() {
        started = true
        handler.removeCallbacks(look)
        handler.postDelayed(look, AFTER_MS)
    }

    fun stop() {
        started = false
        handler.removeCallbacks(look)
        app = null
    }

    private fun found(new: String?) {
        if (!started || new == app) return
        app = new
        onChange()
    }

    /**
     * Joins the effect for a moment with a priority too low to take it over. Whoever has it keeps
     * control; if nobody does, we get it, still switched off, and let it go again.
     */
    private fun shaped(session: Int) = used { Equalizer(LOWEST, session) } || used { BassBoost(LOWEST, session) }

    private fun used(join: () -> AudioEffect) = try {
        val fx = join()
        try {
            !fx.hasControl() && fx.enabled
        } finally {
            fx.release()
        }
    } catch (e: RuntimeException) { // No such effect, or the player is gone.
        false
    }

    private companion object {
        const val AFTER_MS = 1500L
        const val LOWEST = -1000
    }
}
