// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.database.ContentObserver
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Handler

/**
 * Notices volume changes made elsewhere. Register it for all system settings, as Android has a
 * volume for each output: it leaves out the other settings and combines bursts of changes.
 */
class VolumeObserver(private val handler: Handler, private val onChange: () -> Unit) : ContentObserver(handler) {
    private var pending = false
    private val tell = Runnable {
        pending = false
        onChange()
    }

    override fun onChange(selfChange: Boolean, uri: Uri?) {
        val name = uri?.lastPathSegment
        if (pending || (name != null && "volume" !in name && "mute" !in name)) return
        pending = true
        handler.postDelayed(tell, WAIT_MS)
    }

    /** Call after unregistering, so that nothing arrives any more. */
    fun cancel() {
        handler.removeCallbacks(tell)
        pending = false
    }

    private companion object {
        const val WAIT_MS = 50L
    }
}

/** What this [step] of the media volume does on the output in use, in dB. */
fun AudioManager.mediaDb(step: Int = getStreamVolume(AudioManager.STREAM_MUSIC)) = getStreamVolumeDb(
    AudioManager.STREAM_MUSIC, step,
    when (Booster.output) {
        Output.SPEAKER -> AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        Output.WIRED -> AudioDeviceInfo.TYPE_WIRED_HEADPHONES
        Output.BLUETOOTH -> AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
    },
)
