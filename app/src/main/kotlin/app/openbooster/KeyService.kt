// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.content.res.Configuration
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/**
 * Handles the volume keys, and nothing else: it can't read the screen and gets no events from
 * other apps. Whenever it doesn't handle a key, Android's own volume panel does.
 */
class KeyService : AccessibilityService() {
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val handler = Handler(Looper.getMainLooper())
    private val panel by lazy { Panel(this, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY) }
    private val cameras = mutableSetOf<String>()
    private val camera = object : CameraManager.AvailabilityCallback() {
        override fun onCameraUnavailable(id: String) { cameras += id }
        override fun onCameraAvailable(id: String) { cameras -= id }
    }

    /** Keys whose press we took. Their release belongs to us too. */
    private val held = mutableSetOf<Int>()
    /** The current press already did something, so releasing it must not. */
    private var done = false
    /** When both keys went down together, or 0. */
    private var bothAt = 0L
    private var direction = 0
    /** The app that the current press changes, or null for the media volume. */
    private var app: String? = null
    private val first = Runnable {
        done = true
        stepLater()
    }
    private val later = object : Runnable {
        override fun run() {
            if (Options.keyShortcuts) {
                done = true
                press(if (direction > 0) KeyEvent.KEYCODE_MEDIA_NEXT else KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            } else {
                done = true
                stepLater()
                handler.postDelayed(this, REPEAT_MS)
            }
        }
    }

    override fun onServiceConnected() {
        Booster.init(this)
        running = this
        getSystemService(CameraManager::class.java)?.registerAvailabilityCallback(camera, handler)
        Manner.start(this)
        Booster.refresh()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onConfigurationChanged(new: Configuration) {
        super.onConfigurationChanged(new)
        panel.hide() // It was made for the screen as it was.
    }

    override fun onDestroy() {
        if (running === this) {
            running = null
            Manner.stop()
        }
        handler.removeCallbacksAndMessages(null)
        getSystemService(CameraManager::class.java)?.unregisterAvailabilityCallback(camera)
        panel.hide()
        super.onDestroy()
        Booster.refresh()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val by = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> 1
            KeyEvent.KEYCODE_VOLUME_DOWN -> -1
            else -> return false
        }
        return try {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> event.keyCode in held || (wanted() && down(event.keyCode, by))
                KeyEvent.ACTION_UP -> held.remove(event.keyCode) && up(by)
                else -> false
            }
        } catch (e: RuntimeException) {
            Log.w("OpenBooster", "Volume key failed", e)
            held.clear()
            handler.removeCallbacks(later)
            handler.removeCallbacks(first)
            false
        }
    }

    /** Calls, ringing, the lock screen and the camera's shutter keep the keys as Android has them. */
    private fun wanted() = (Options.keyPanel || Options.keyShortcuts || Controls.keyBoth != QuickAction.NONE) && audio.mode == AudioManager.MODE_NORMAL &&
        cameras.isEmpty() && !audio.isVolumeFixed && !getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun down(key: Int, by: Int): Boolean {
        held += key
        handler.removeCallbacks(later)
        handler.removeCallbacks(first)
        val both = Controls.keyBoth != QuickAction.NONE
        if (held.size > 1) { // Both keys together.
            if (both && !done) bothAt = SystemClock.uptimeMillis()
            if (!both && Options.keyShortcuts && !done) press(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            done = true
            return true
        }
        done = false
        bothAt = 0
        direction = by
        app = if (Options.keyApp && Options.keyPanel) Booster.appForKeys() else null
        // Otherwise wait to see whether it becomes a long press, or for a moment whether the other key follows.
        if (!Options.keyShortcuts) if (both) handler.postDelayed(first, TOGETHER_MS) else step(by)
        handler.postDelayed(later, if (Options.keyShortcuts) LONG_MS else REPEAT_AFTER_MS)
        return true
    }

    private fun up(by: Int): Boolean {
        handler.removeCallbacks(later)
        handler.removeCallbacks(first)
        if (held.isNotEmpty()) return true
        if (bothAt != 0L) {
            // Android has an own shortcut for holding both, so only a short press is ours.
            if (SystemClock.uptimeMillis() - bothAt < BOTH_MS) Controls.keyBoth.run(this)
            bothAt = 0
        } else if (!done && (Options.keyShortcuts || Controls.keyBoth != QuickAction.NONE)) step(by)
        return true
    }

    private fun step(by: Int) {
        if (!Options.keyPanel) return audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, by, AudioManager.FLAG_SHOW_UI)
        val stream = AudioManager.STREAM_MUSIC
        val target = app
        panel.focus = target
        if (target != null) {
            val choice = Booster.choiceFor(target)
            if (by < 0 || choice.volume < 100) {
                Booster.choose(target, choice.copy(volume = (choice.volume + by * APP_STEP * Options.volumeStep).coerceIn(0, 100)))
                return panel.show(left = false, hideAfter = HIDE_MS)
            }
        }
        val new = audio.getStreamVolume(stream) + by * Options.volumeStep
        audio.setStreamVolume(stream, new.coerceIn(audio.getStreamMinVolume(stream), audio.getStreamMaxVolume(stream)), 0)
        panel.show(left = false, hideAfter = HIDE_MS)
        // Never leave the user without any panel.
        if (!panel.showing) audio.adjustStreamVolume(stream, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
    }

    /** A step outside of [onKeyEvent], where nothing else would catch what goes wrong. */
    private fun stepLater() = try {
        step(direction)
    } catch (e: SecurityException) { // Do Not Disturb can forbid it.
        Log.w("OpenBooster", "Volume change refused", e)
    }

    private fun press(key: Int) = QuickAction.press(this, key)

    companion object {
        private const val LONG_MS = 450L
        /** Two keys pressed as one arrive within this time. */
        private const val TOGETHER_MS = 120L
        private const val BOTH_MS = 1000L
        private const val REPEAT_AFTER_MS = 400L
        private const val REPEAT_MS = 120L
        /** Percent of an app's volume for each volume step. */
        private const val APP_STEP = 5
        private const val HIDE_MS = 3500L

        /** The service while Android has it switched on. */
        var running: KeyService? = null
            private set

        /** Switches the service off when nothing needs it any more. */
        fun endUnused() {
            if (!Options.keyPanel && !Options.keyShortcuts && Controls.keyBoth == QuickAction.NONE) running?.disableSelf()
        }
    }
}
