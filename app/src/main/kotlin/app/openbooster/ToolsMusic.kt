// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import kotlin.math.pow

/** Comparing curves on music. */
abstract class ToolsMusic : ToolsMeasure() {
    /** So that one curve takes over from another in the middle of the music. */
    private val place = ClipWave.Place()

    // Curves on music that the app makes itself

    private var preset = 1
    private var first = 0
    private var second = 1

    private fun music(what: Any, gain: (Float) -> Float) = playLater(what) { ClipWave(sample.shaped(gain), loop = true, place) }

    private fun follow(bands: EqBands, eq: List<Float>): (Float) -> Float {
        val points = bands.hz.zip(eq)
        if (points.isEmpty()) return { 0f }
        return { hz -> Eq.interpolate(points, listOf(hz))[0] }
    }

    protected fun addListen(card: Int) {
        note(card, R.string.tools_listen_hint)
        val made = list(R.array.eq_presets)
        fun curves(): List<Pair<String, List<Float>?>> = made.map { it to null } + Booster.savedCurves.toList()
        fun gains(bands: EqBands): List<Float> {
            val curve = curves().getOrNull(preset)?.second
            return if (curve == null) Eq.preset(preset.takeIf { it in made.indices } ?: 0, bands) else Eq.adapt(curve, bands)
        }
        fun playPreset() {
            val bands = Booster.eqBands ?: return toast(R.fraction.eq_missing)
            music(Play.PRESET, follow(bands, gains(bands)))
        }
        button(card, {
            if (preset !in curves().indices) preset = 0 // It was deleted.
            setting(R.string.tools_preset, curves()[preset].first)
        }) {
            Ask(this).setTitle(R.string.tools_preset)
                .setItems(curves().map { it.first }.toTypedArray()) { _, i ->
                    preset = i
                    if (sounding == Play.PRESET) playPreset()
                    show()
                }.showHere()
        }
        playButton(card, Play.PLAIN, R.string.tools_play_plain) { music(Play.PLAIN) { 0f } }
        playButton(card, Play.PRESET, R.string.tools_play_preset) { playPreset() }
        button(card, { say(R.string.tools_preset_use) }) {
            val bands = Booster.eqBands ?: return@button toast(R.fraction.eq_missing)
            set(Booster.sound.copy(eq = gains(bands), eqOn = true))
            toast(R.string.tools_curve_used)
        }

        note(card, R.string.tools_compare_hint)
        fun pick(title: Int, get: () -> Int, set: (Int) -> Unit) = button(card, { setting(title, placeName(places().let { it.getOrNull(get()) ?: it[0] })) }) {
            val places = places()
            Ask(this).setTitle(title).setItems(places.map(::placeName).toTypedArray()) { _, i ->
                set(i)
                if (sounding == Play.FIRST || sounding == Play.SECOND) stopSound()
                show()
            }.showHere()
        }
        pick(R.string.tools_compare_first, { first }) { first = it }
        pick(R.string.tools_compare_second, { second }) { second = it }
        fun hear(what: Play, label: Int, index: () -> Int) = playButton(card, what, label, { places().size > 1 }) {
            val places = places()
            music(what, follow(soundOf(places.getOrNull(index()) ?: places[0])))
        }
        hear(Play.FIRST, R.string.tools_compare_play_first) { first }
        hear(Play.SECOND, R.string.tools_compare_play_second) { second }
        report(card) {
            val places = places()
            if (places.size < 2) say(R.string.tools_compare_none)
            else listOf(first, second).map { places.getOrNull(it) ?: places[0] }.distinct().joinToString("\n") { place ->
                val sound = soundOf(place)
                if (!sound.eqOn) say(R.string.tools_compare_off, placeName(place))
                else say(R.string.tools_compare_line, placeName(place), sound.bass, sound.subBass, sound.surround)
            }
        }
    }

    private val saved by lazy { getSharedPreferences("booster", Context.MODE_PRIVATE) }

    /** Everything with a sound of its own, what plays now first. */
    private fun places() = (listOf(Booster.place) + Booster.savedDevices + Output.entries.map { it.name }.filter { saved.contains("sound.$it") }).distinct()

    protected fun placeName(place: String) =
        RuleDevices.title(this, place)

    private fun soundOf(place: String) =
        if (place == Booster.place) Booster.sound else Booster.soundOf(place)

    /** The tone of [sound] without what depends on how loud it is, or on left and right. */
    private fun follow(sound: Sound): (Float) -> Float {
        if (!sound.eqOn) return { 0f }
        val bands = Booster.eqBands
        val curve = if (bands == null || sound.eq.isEmpty()) ({ 0f }) else follow(bands, Eq.adapt(sound.eq, bands))
        val strength = Booster.bassDb / 100f
        return { hz -> curve(hz) + strength * (sound.bass / (1 + (hz / 120).pow(4)) + sound.subBass / (1 + (hz / 55).pow(6))) }
    }
}
