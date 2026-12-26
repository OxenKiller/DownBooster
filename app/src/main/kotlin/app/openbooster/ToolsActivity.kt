// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.provider.Settings
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/** Small tools that make sounds or listen to them, to get to know a speaker, headphones or one's own ears. */
class ToolsActivity : ToolsMusic() {
    /** What the tone does. [octaves] is how far it moves each second. */
    private enum class Tone(val label: Int, val about: Int, val from: Float, val to: Float, val octaves: Float) {
        STEADY(R.string.tools_tone_steady, R.string.tools_tone_steady_about, 440f, 440f, 0f),
        SWEEP(R.string.tools_tone_sweep, R.string.tools_tone_sweep_about, 20f, 16_000f, 0.5f),
        DEEP(R.string.tools_tone_deep, R.string.tools_tone_deep_about, 160f, 20f, 0.2f),
        RATTLE(R.string.tools_tone_rattle, R.string.tools_tone_rattle_about, 50f, 1000f, 0.15f),
        WATER(R.string.tools_tone_water, R.string.tools_tone_water_about, 165f, 165f, 0f),
    }

    private enum class Side(val label: Int, val left: Boolean, val right: Boolean) {
        LEFT(R.string.tools_left, true, false), RIGHT(R.string.tools_right, false, true), BOTH(R.string.tools_both, true, true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = openPage(R.fraction.tools_title)
        note(page, R.string.tools_hint)
        button(page, { say(R.string.tools_stop) }, { sounding != null || testing }) { stopSound() }
        fun card(key: String, title: Int, icon: Int, about: Int, fill: (Int) -> Unit) {
            val card = group(page, "tools.$key", title, icon) { say(about) }
            whenOpen(card) { fill(card) }
        }
        card("sides", R.string.tools_sides, R.drawable.ic_volume, R.string.tools_sides_about, ::addSides)
        card("tone", R.string.tools_tone, R.drawable.ic_wave, R.string.tools_tone_about, ::addTone)
        card("limit", R.string.tools_limit, R.drawable.ic_boost, R.string.tools_limit_about, ::addLimit)
        card("tuning", R.string.tools_speaker, R.drawable.ic_microphone, R.string.tools_speaker_about, ::addSpeaker)
        card("hearing", R.string.tools_hearing, R.drawable.ic_ear, R.string.tools_hearing_about, ::addHearing)
        card("clips", R.string.tools_clips, R.drawable.ic_microphone, R.string.tools_clips_about, ::addClips)
        card("delay", R.string.tools_delay, R.drawable.ic_timer, R.string.tools_delay_about, ::addDelay)
        card("listen", R.string.tools_listen, R.drawable.ic_saved, R.string.tools_listen_about, ::addListen)
        card("quiz", R.string.tools_quiz, R.drawable.ic_help, R.string.tools_quiz_about, ::addQuiz)
        card("practice", R.string.tools_practice, R.drawable.ic_media, R.string.tools_practice_about, ::addPractice)
        card("metronome", R.string.tools_metronome, R.drawable.ic_timer, R.string.tools_metronome_about, ::addMetronome)
        card("synth", R.string.tools_synth, R.drawable.ic_keys, R.string.tools_synth_about, ::addSynth)
        card("noise", R.string.tools_noise, R.drawable.ic_wave, R.string.tools_noise_about, ::addNoise)
        card("output", R.string.tools_output, R.drawable.ic_volume, R.string.tools_output_about, ::addOutput)
    }

    override fun onStop() {
        handler.removeCallbacks(tick)
        handler.removeCallbacks(waterDone)
        super.onStop()
    }

    // Left and right

    private fun addSides(card: Int) {
        note(card, R.string.tools_sides_hint)
        for (side in Side.entries) playButton(card, side, side.label) { play(side, SideWave(side.left, side.right)) }
        note(card, R.string.tools_mono_hint)
        button(card, { say(R.string.tools_accessibility) }) { openSetting(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
    }

    // Tones

    private var mode = Tone.STEADY
    private var hz = mode.from
    private var tone: ToneWave? = null

    private val tick = object : Runnable {
        override fun run() {
            val now = tone ?: return
            if (sounding != Play.TONE) return
            hz = now.hz
            show()
            if (now.move != null) handler.postDelayed(this, 150)
        }
    }
    private val waterDone = Runnable { if (sounding == Play.TONE && mode == Tone.WATER) stopSound() }

    private fun addTone(card: Int) {
        choice(card, R.string.tools_tone_kind, Tone.entries.indices.toList(), { mode.ordinal }, {
            if (sounding == Play.TONE) stopSound()
            mode = Tone.entries[it]
            hz = mode.from
            show()
        }) { say(Tone.entries[it].label) }
        report(card) { say(mode.about) }
        playButton(card, Play.TONE, R.string.tools_start) { startTone() }
        button(card, { say(R.string.tools_tone_stay) }, { sounding == Play.TONE && tone?.move != null }) {
            tone?.run { go(hz) }
            handler.removeCallbacks(tick)
            tick.run()
        }
        slider(card, R.string.tools_pitch, 0..HZ_STEPS, 1, { (HZ_STEPS * log2(hz / 20) / log2(1000f)).roundToInt() }, {
            hz = 20 * 1000f.pow(it / HZ_STEPS.toFloat())
            tone?.go(hz)
            show()
        }) { say(R.string.hz, hz.roundToInt()) }
        loudness(card)
    }

    private fun startTone() {
        if (mode == Tone.WATER && Booster.output != Output.SPEAKER) return toast(R.string.check_needs_speaker)
        if (mode.octaves > 0) hz = mode.from
        val wave = ToneWave(hz, levelDb)
        if (mode.octaves > 0) wave.go(hz, ToneWave.Move(mode.to, mode.octaves))
        tone = wave
        play(Play.TONE, wave)
        handler.removeCallbacks(tick)
        handler.post(tick)
        handler.removeCallbacks(waterDone)
        if (mode == Tone.WATER) handler.postDelayed(waterDone, WATER_MS)
    }

    // Soft noise

    private var noiseKind = Noise.SOFT
    private var minutes = 15
    private var noise: NoiseWave? = null

    private fun addNoise(card: Int) {
        note(card, R.string.tools_noise_hint)
        playButton(card, Play.NOISE, R.string.tools_start) {
            val wave = NoiseWave(noiseKind, levelDb)
            if (minutes > 0) wave.left = minutes * 60L * SoundOut.RATE
            noise = wave
            play(Play.NOISE, wave)
        }
        choice(card, R.string.tools_noise_kind, Noise.entries.indices.toList(), { noiseKind.ordinal }, {
            noiseKind = Noise.entries[it]
            noise?.kind = noiseKind
            show()
        }) { say(Noise.entries[it].label) }
        choice(card, R.string.tools_noise_timer, listOf(5, 15, 30, 60, 0), { minutes }, {
            minutes = it
            noise?.left = if (it > 0) it * 60L * SoundOut.RATE else null
            show()
        }) { if (it > 0) say(R.string.minutes, it) else say(R.fraction.off) }
        loudness(card)
    }

    // What Android tells about the output

    private fun addOutput(card: Int) {
        report(card) {
            val type = Booster.output
            val device = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { outputOf(it) == type }
                .let { all -> all.find { RuleDevices.placeOf("$type:${it.productName?.toString()?.trim()}") == Booster.place } ?: all.firstOrNull() }
            val unknown = say(R.string.tools_unknown)
            val rate = audio.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()
            fun rates(all: List<Int>) = all.joinToString { say(R.string.hz, it) }.ifEmpty { unknown }
            listOf(
                say(R.string.tools_output_now, placeName(Booster.place)),
                say(R.string.tools_output_rate, rates(listOfNotNull(rate))),
                say(R.string.tools_output_can, rates(device?.sampleRates.orEmpty().sorted())),
                say(R.string.tools_output_channels, device?.channelCounts.orEmpty().sorted().joinToString().ifEmpty { unknown }),
            ).joinToString("\n")
        }
        note(card, R.string.tools_output_hint)
    }

    private fun IntArray?.orEmpty() = this?.toList().orEmpty()

    private fun outputOf(device: AudioDeviceInfo) = when (device.type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> Output.SPEAKER
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_BLE_BROADCAST, AudioDeviceInfo.TYPE_HEARING_AID -> Output.BLUETOOTH
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_LINE_ANALOG,
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> Output.WIRED
        else -> null
    }

    override fun show() {
        // It is made for the speaker, and headphones may have been connected just now.
        if (sounding == Play.TONE && mode == Tone.WATER && Booster.output != Output.SPEAKER) return stopSound()
        super.show()
    }

    private companion object {
        const val HZ_STEPS = 200
        const val WATER_MS = 30_000L
    }
}
