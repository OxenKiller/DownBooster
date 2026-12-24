// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.util.Log

/** Mutes the media volume on the speaker while the phone is on silent or vibrate. */
@SuppressLint("StaticFieldLeak") // Only the application context is kept.
object Manner {
    private lateinit var context: Context
    private val audio by lazy { context.getSystemService(AudioManager::class.java) }
    /** How many services keep this running. */
    private var users = 0
    private var quiet = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) = check()
    }
    private val listener = ::check

    fun start(c: Context) {
        if (users++ > 0) return
        context = c.applicationContext
        context.registerReceiver(receiver, IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION))
        Booster.listeners += listener
        check()
    }

    /** Without us nothing would bring the sound back, so do that first. */
    fun stop() {
        if (--users > 0) return
        quiet = false
        context.unregisterReceiver(receiver)
        Booster.listeners -= listener
        if (Options.mannerMuted) restore()
    }

    /** Brings the sound back if this muted it. */
    fun putBack() {
        if (Options.mannerMuted && ::context.isInitialized) restore()
    }

    private fun check() {
        val now = Options.manner && Booster.output == Output.SPEAKER && audio.ringerMode != AudioManager.RINGER_MODE_NORMAL
        if (!now && Options.mannerMuted) restore() // Also after the app was closed by force.
        // Only when it changes: the user may turn the volume up again in the meantime.
        if (now == quiet) return
        quiet = now
        if (now && !audio.isStreamMute(AudioManager.STREAM_MUSIC)) {
            if (mute(AudioManager.ADJUST_MUTE)) Options.mannerMuted = true
        }
    }

    private fun restore() {
        Options.mannerMuted = false
        mute(AudioManager.ADJUST_UNMUTE)
    }

    private fun mute(how: Int) = try {
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, how, 0)
        true
    } catch (e: SecurityException) {
        Log.w("OpenBooster", "Mute refused", e)
        false
    }
}
