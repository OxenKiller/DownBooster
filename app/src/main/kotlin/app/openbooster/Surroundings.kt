// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.AlertDialog
import android.media.AudioManager
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.roundToInt

/** Listens to the room for a moment and suggests what keeps speech clearest in that much noise. */
class Surroundings(private val screen: PageActivity, private val use: (Sound) -> Unit) {
    /** What helps from [from] dB of noise on. See docs/MEASUREMENTS.md. */
    private enum class Help(val from: Int, val leveling: Leveling, val boost: Float) {
        SOME(42, Leveling.VOICES_LIGHT, 3f), BUSY(52, Leveling.VOICES, 6f),
        /** Only for the speaker. At the ear, this much more would be too much. */
        LOUD(66, Leveling.VOICES_STRONG, 12f),
    }

    private val microphone = Microphone(screen)
    /** Pauses the music, which would be measured too. */
    private val quiet = SoundOut(screen)
    private var dialog: AlertDialog? = null

    fun listen() {
        if (dialog != null) return
        if (!quiet.quietOthers()) return screen.toast(R.string.check_failed)
        val levels = ArrayList<Float>()
        val filter = LowCut()
        dialog = Ask(screen).setTitle(R.string.noisy).setMessage(screen.say(R.string.tools_room) + "\n\n" + screen.say(R.string.tools_privacy))
            .setNegativeButton(android.R.string.cancel, null).setOnDismissListener { stop() }.run { with(screen) { showHere() } }
        val listening = dialog
        microphone.start({ block, _ ->
            levels += filter.level(block) // Only this thread uses it until the last one.
            if (levels.size == SKIPPED + BLOCKS) {
                // The middle one, as a cough or a door says nothing about the room.
                val level = levels.drop(SKIPPED).sorted()[BLOCKS / 2]
                screen.runOnUiThread { if (dialog === listening) heard(level) }
            }
        }) {
            dialog?.dismiss()
            screen.toast(R.string.check_failed)
        }
    }

    fun stop() {
        microphone.stop()
        quiet.stop()
        dialog?.run {
            dialog = null
            dismiss()
        }
    }

    private fun heard(level: Float) {
        stop()
        if (level < SILENT_DB) return screen.toast(R.string.check_silent)
        val db = (level + if (microphone.raw) RAW_DB else VOICE_DB).roundToInt()
        val speaker = Booster.output == Output.SPEAKER
        val help = Help.entries.lastOrNull { db >= it.from && (speaker || it != Help.LOUD) }
        val ask = Ask(screen).setTitle(screen.say(R.string.noisy_level, db))
        if (help == null) {
            ask.setMessage(R.string.noisy_quiet).setPositiveButton(android.R.string.ok, null)
            with(screen) { ask.showHere() }
            return
        }
        val now = Booster.sound
        val wanted = now.leveled(help.leveling).copy(boost = maxOf(now.boost, minOf(help.boost, Booster.maxBoost.toFloat())), eqOn = true)
        val warning = if (db >= HARMFUL_DB) "\n\n" + screen.say(R.string.noisy_harmful) else ""
        // On the speaker, the volume itself helps more than any boost.
        val audio = screen.getSystemService(AudioManager::class.java)
        val low = speaker && audio.getStreamVolume(AudioManager.STREAM_MUSIC) < audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * 3 / 4
        val first = if (low) screen.say(R.string.check_needs_volume) + "\n\n" else ""
        ask.setMessage(first + screen.say(R.string.noisy_suggest, screen.say(help.leveling.label), screen.say(R.string.db, wanted.boost)) + warning)
            .setPositiveButton(R.string.use_preset) { _, _ -> use(wanted) }.setNegativeButton(R.string.not_now, null)
        with(screen) { ask.showHere() }
    }

    /** Traffic and wind are mostly rumble, which hides little of what people say. Roughly how the ear weighs it. */
    private class LowCut {
        private var last = 0f
        private var out = 0f

        fun level(block: ShortArray): Float {
            var sum = 0.0
            for (it in block) {
                out = KEEP * (out + it - last)
                last = it.toFloat()
                sum += out.toDouble() * out
            }
            return (10 * log10(sum / block.size / FULL_SCALE + 1e-10)).toFloat()
        }

        private companion object {
            const val HZ = 500
            const val KEEP = (1 / (1 + 2 * PI * HZ / Microphone.RATE)).toFloat()
            const val FULL_SCALE = 32_768.0 * 32_768.0
        }
    }

    private companion object {
        /** Tenths of a second. The first ones still have the end of the music in them. */
        const val SKIPPED = 8
        const val BLOCKS = 30
        const val SILENT_DB = -95f
        /** What Android asks phone makers for: 94 dB of sound gives 520 in raw sound, 90 dB gives 2500 in sound meant for speech. */
        const val RAW_DB = 130f
        const val VOICE_DB = 112.4f
        const val HARMFUL_DB = 85
    }
}
