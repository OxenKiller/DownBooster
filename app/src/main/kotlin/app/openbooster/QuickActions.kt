// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.service.quicksettings.TileService
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast

/** Something done with one gesture: a double tap on the floating button or both volume keys. */
enum class QuickAction(val label: Int) {
    NONE(R.string.quick_none), PAUSE(R.string.pause_boost), PLAY(R.string.play), MUTE(R.string.quick_mute),
    PRESET(R.string.next_preset), TOO_LOUD(R.string.too_loud), CANT_HEAR(R.string.cant_hear);

    fun run(c: Context) {
        when (this) {
            NONE -> Unit
            PAUSE -> Booster.compare(!Booster.bypassed)
            PLAY -> press(c, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            MUTE -> changeVolume(c) { it.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI) }
            PRESET -> QuickPresets.step(c)
            TOO_LOUD -> tooLoud(c)
            CANT_HEAR -> cantHear(c)
        }
    }

    companion object {
        private const val TOO_LOUD_DB = 6f

        fun press(c: Context, key: Int) = c.getSystemService(AudioManager::class.java).run {
            dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }

        fun changeVolume(c: Context, change: (AudioManager) -> Unit) = try {
            change(c.getSystemService(AudioManager::class.java))
        } catch (e: SecurityException) { // Do Not Disturb can forbid it.
            Log.w("OpenBooster", "Volume change refused", e)
            tell(c, R.string.needs_dnd)
        }

        /** Applies [new] from outside the app's own screens. */
        fun set(c: Context, new: Sound) {
            val wasOn = Booster.on
            Booster.change(new)
            if (!wasOn) BoosterService.keepAlive(c)
        }

        /** 6 dB quieter at once: from the boost as far as there is any, and the rest from the media volume. */
        fun tooLoud(c: Context) {
            // A paused boost can't be heard, and changing it would start it again.
            val boost = if (Booster.on && !Booster.bypassed) Booster.sound.boost else 0f
            if (boost > 0) Booster.change(Booster.sound.copy(boost = boost - TOO_LOUD_DB))
            val rest = TOO_LOUD_DB - boost
            if (rest > 0) changeVolume(c) { quieter(it, rest) }
        }

        private fun quieter(audio: AudioManager, by: Float) {
            val stream = AudioManager.STREAM_MUSIC
            val now = audio.getStreamVolume(stream)
            val least = audio.getStreamMinVolume(stream)
            if (now <= least) return
            val device = when (Booster.output) {
                Output.SPEAKER -> AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                Output.WIRED -> AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                Output.BLUETOOTH -> AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
            }
            fun db(step: Int) = audio.getStreamVolumeDb(stream, step, device)
            val wanted = db(now) - by
            val new = (now - 1 downTo least).firstOrNull { db(it) <= wanted } ?: least
            audio.setStreamVolume(stream, new, 0)
        }

        /** Switches Clear voices on, or off again. */
        fun cantHear(c: Context) {
            if (!Effects.canClearVoices) return tell(c, R.string.cant_hear_missing)
            val on = Booster.on && Booster.sound.run { clearVoices && eqOn }
            val eqWasOff = !Booster.sound.eqOn
            set(c, Booster.sound.clearVoices(!on).copy(eqOn = true))
            tell(c, if (on) R.string.voices_off else if (eqWasOff) R.string.voices_on_eq else R.string.voices_on)
        }

        private var last: Toast? = null

        /** Shows [text] in place of the one before, so that quick taps don't line up a queue. */
        fun tell(c: Context, text: CharSequence) {
            last?.cancel()
            last = Toast.makeText(c.applicationContext, text, Toast.LENGTH_SHORT).also { it.show() }
        }

        fun tell(c: Context, text: Int) = tell(c, Language.wrap(c).say(text))
    }
}

/** Turning the booster off, with a question first if the user wants one. */
object TurnOff {
    private val needed get() = Booster.on && Controls.confirmOff

    fun ask(c: Context) {
        if (needed) c.startActivity(intent(c)) else Booster.turnOff()
    }

    private fun intent(c: Context) = Intent(c, ConfirmOffActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun screen(c: Context): PendingIntent = PendingIntent.getActivity(c, 0, intent(c), PendingIntent.FLAG_IMMUTABLE)

    /** For a button in the notification or a widget that does [action], which turns the booster off now. */
    fun pending(c: Context, action: String) = if (needed) screen(c) else BoosterService.pending(c, action)

    /** Returns false if the tile can go on without asking. */
    fun askFrom(tile: TileService): Boolean {
        if (!needed) return false
        tile.openAndCollapse(screen(tile), intent(tile))
        return true
    }
}

/** A window without a page of its own, so that what is behind it stays in view. */
abstract class SeeThroughActivity : Activity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(Theme.base(Language.wrap(base)))

    override fun onCreate(savedInstanceState: Bundle?) {
        Booster.init(this) // The theme depends on the settings.
        Theme.apply(this)
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        @Suppress("DEPRECATION") // From Android 15 on it always is.
        window.statusBarColor = Color.TRANSPARENT
    }
}

class ConfirmOffActivity : SeeThroughActivity() {
    private var dialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Booster.on) { // A widget from before the app was closed still asks.
            BoosterWidget.refresh(this)
            return finish()
        }
        dialog = AlertDialog.Builder(this)
            .setTitle(say(R.string.confirm_off_title))
            .setMessage(say(R.string.confirm_off_message))
            .setPositiveButton(R.string.turn_off) { _, _ -> Booster.turnOff() }
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener {
                Booster.refresh() // Puts a switch back that shows "off" already.
                finish()
            }
            .show()
    }

    override fun onDestroy() {
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        super.onDestroy()
    }
}

/**
 * Only shows the sound panel, above whatever is open. Android opens it when a tile is held, so other
 * apps can start it too: it takes nothing from who starts it, and changes nothing by itself.
 */
class PanelNowActivity : SeeThroughActivity() {
    private val panel by lazy { Panel(this, WindowManager.LayoutParams.TYPE_APPLICATION) { finish() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.action == TileService.ACTION_QS_TILE_PREFERENCES && Controls.tileOpensApp) {
            startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!isFinishing) panel.show(left = false)
    }

    override fun onStop() {
        super.onStop()
        panel.hide()
        finish()
    }

    override fun onDestroy() {
        panel.hide()
        super.onDestroy()
    }

    companion object {
        fun intent(c: Context): Intent = Intent(c, PanelNowActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

/** Does what was chosen after holding the app's icon, and is gone before it could be seen. Not open to other apps. */
class ShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Booster.init(this)
        when (intent?.action) {
            BoosterService.TOGGLE -> if (Booster.on) TurnOff.ask(this) else Booster.start(this)
            BoosterService.PRESET -> QuickPresets.step(this)
            BoosterService.TOO_LOUD -> QuickAction.tooLoud(this)
            PANEL -> startActivity(PanelNowActivity.intent(this))
        }
        finish()
    }

    private companion object {
        const val PANEL = "app.openbooster.PANEL"
    }
}
