// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Space
import java.util.Random
import kotlin.math.exp
import kotlin.math.log2
import kotlin.math.pow

/** The tools about music: comparing curves, ear training and practising. */
abstract class ToolsMusic : ToolsMeasure() {
    /** So that one curve takes over from another in the middle of the music. */
    private val place = ClipWave.Place()
    private val random = Random()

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
        val made = resources.getStringArray(R.array.eq_presets)
        fun curves(): List<Pair<String, List<Float>?>> = made.map { it to null } + Booster.savedCurves.toList()
        fun gains(bands: EqBands): List<Float> {
            val curve = curves().getOrNull(preset)?.second
            return if (curve == null) Eq.preset(preset.takeIf { it in made.indices } ?: 0, bands) else Eq.adapt(curve, bands)
        }
        fun playPreset() {
            val bands = Booster.eqBands ?: return toast(R.string.eq_missing)
            music(Play.PRESET, follow(bands, gains(bands)))
        }
        button(card, {
            if (preset !in curves().indices) preset = 0 // It was deleted.
            setting(R.string.tools_preset, curves()[preset].first)
        }) {
            AlertDialog.Builder(this).setTitle(R.string.tools_preset)
                .setItems(curves().map { it.first }.toTypedArray()) { _, i ->
                    preset = i
                    if (sounding == Play.PRESET) playPreset()
                    show()
                }.showHere()
        }
        playButton(card, Play.PLAIN, R.string.tools_play_plain) { music(Play.PLAIN) { 0f } }
        playButton(card, Play.PRESET, R.string.tools_play_preset) { playPreset() }
        button(card, { say(R.string.tools_preset_use) }) {
            val bands = Booster.eqBands ?: return@button toast(R.string.eq_missing)
            set(Booster.sound.copy(eq = gains(bands), eqOn = true))
            toast(R.string.tools_curve_used)
        }

        note(card, R.string.tools_compare_hint)
        fun pick(title: Int, get: () -> Int, set: (Int) -> Unit) = button(card, { setting(title, placeName(places().let { it.getOrNull(get()) ?: it[0] })) }) {
            val places = places()
            AlertDialog.Builder(this).setTitle(title).setItems(places.map(::placeName).toTypedArray()) { _, i ->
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
        RuleDevices.label(this, place).let { if (':' in place) it else it.replaceFirstChar { c -> c.titlecase(resources.configuration.locales[0]) } }

    private fun soundOf(place: String) =
        if (place == Booster.place) Booster.sound else Sound.load(saved, place, Output.valueOf(place.substringBefore(':')))

    /** The tone of [sound] without what depends on how loud it is, or on left and right. */
    private fun follow(sound: Sound): (Float) -> Float {
        if (!sound.eqOn) return { 0f }
        val bands = Booster.eqBands
        val curve = if (bands == null || sound.eq.isEmpty()) ({ 0f }) else follow(bands, Eq.adapt(sound.eq, bands))
        val strength = Booster.bassDb / 100f
        return { hz -> curve(hz) + strength * (sound.bass / (1 + (hz / 120).pow(4)) + sound.subBass / (1 + (hz / 55).pow(6))) }
    }

    // Which range was lifted?

    private var lifted = 0
    private var answered: Int? = null
    private var asked = 0
    private var right = 0

    protected fun addQuiz(card: Int) {
        lifted = random.nextInt(QUIZ_HZ.size)
        note(card, R.string.tools_quiz_hint)
        playButton(card, Play.QUIZ_PLAIN, R.string.tools_play_plain) { music(Play.QUIZ_PLAIN) { 0f } }
        playButton(card, Play.QUIZ_CHANGED, R.string.tools_quiz_changed) {
            val middle = QUIZ_HZ[lifted]
            music(Play.QUIZ_CHANGED) { hz -> 9 * exp(-(log2(hz / middle) / 0.8f).pow(2)) }
        }
        QUIZ_HZ.forEachIndexed { i, hz ->
            button(card, { say(QUIZ_NAMES[i], say(R.string.hz, hz.toInt())) }, { answered == null }) {
                answered = i
                asked++
                if (i == lifted) right++
                show()
            }
        }
        report(card) {
            val score = if (asked == 0) "" else say(R.string.tools_quiz_score, right, asked)
            when (answered) {
                null -> score
                lifted -> say(R.string.tools_quiz_right) + " " + score
                else -> say(R.string.tools_quiz_wrong, say(R.string.hz, QUIZ_HZ[lifted].toInt())) + " " + score
            }
        }
        button(card, { say(R.string.tools_quiz_next) }, { answered != null }) {
            stopSound()
            answered = null
            lifted = random.nextInt(QUIZ_HZ.size)
            show()
        }
    }

    // Practising

    protected fun addPractice(card: Int) {
        note(card, R.string.tools_practice_hint)
        for (cut in Practice.Cut.entries) button(card, { say(cut.label) }) {
            val sound = Practice.start(this, cut) ?: return@button toast(R.string.eq_missing)
            set(sound)
            toast(R.string.tools_practice_on)
        }
        button(card, { say(R.string.tools_practice_back) }, { Practice.active(this) }) {
            Practice.before(this)?.let(::set)
            Practice.forget(this)
            show()
        }
    }

    // Metronome and tuning tone

    private var tempo = 100
    private var beats = 4
    private var metronome: MetronomeWave? = null
    private var concertA = 440
    /** Half tones above or below the A. */
    private var noteStep = 0
    private var tuning: TuningWave? = null

    protected fun addMetronome(card: Int) {
        playButton(card, Play.METRONOME, R.string.tools_metronome_start) {
            val wave = MetronomeWave(tempo, beats, levelDb)
            metronome = wave
            play(Play.METRONOME, wave)
        }
        slider(card, R.string.tools_tempo, 40..220, 1, { tempo }, {
            tempo = it
            metronome?.tempo = it
            show()
        }) { it.toString() }
        choice(card, R.string.tools_beats, (1..8).toList(), { beats }, {
            beats = it
            metronome?.beats = it
            show()
        }) { it.toString() }
        note(card, R.string.tools_tuning_hint)
        playButton(card, Play.TUNING, R.string.tools_tuning_start) {
            val wave = TuningWave(tuningHz(), levelDb)
            tuning = wave
            play(Play.TUNING, wave)
        }
        choice(card, R.string.tools_note, (-9..2).toList(), { noteStep }, {
            noteStep = it
            tuning?.hz = tuningHz()
            show()
        }) { NOTES[it + 9] }
        slider(card, R.string.tools_concert, 432..446, 1, { concertA }, {
            concertA = it
            tuning?.hz = tuningHz()
            show()
        }) { say(R.string.hz, it) }
        loudness(card)
    }

    private fun tuningHz() = concertA * 2f.pow(noteStep / 12f)

    // A small instrument

    private var octave = 0
    private val synth = SynthWave()

    protected fun addSynth(card: Int) {
        note(card, R.string.tools_synth_hint)
        choice(card, R.string.tools_synth_sound, Voicing.entries.indices.toList(), { synth.voicing.ordinal }, {
            synth.voicing = Voicing.entries[it]
            show()
        }) { say(Voicing.entries[it].label) }
        slider(card, R.string.tools_synth_octave, -2..2, 1, { octave }, {
            synth.releaseAll()
            octave = it
            show()
        }) { if (it > 0) "+$it" else it.toString() }
        val density = resources.displayMetrics.density
        fun row(keys: List<Int?>, height: Int) {
            val row = LinearLayout(this).apply { layoutDirection = View.LAYOUT_DIRECTION_LTR } // As on every piano.
            for (key in keys) {
                val view = if (key == null) Space(this) else synthKey(key)
                // Half as wide as a white key, so that black keys fit between two of them.
                val wide = if (key == null) 1f else 2f
                row.addView(view, LinearLayout.LayoutParams(0, (height * density).toInt(), wide))
            }
            findViewById<ViewGroup>(card).addView(row)
        }
        row(listOf(null, 1, 3, null, null, 6, 8, 10, null, null, null), 64)
        row(listOf(0, 2, 4, 5, 7, 9, 11, 12), 96)
    }

    @SuppressLint("ClickableViewAccessibility") // Screen readers click instead, which plays a short note.
    private fun synthKey(key: Int): View {
        val view = Button(this, null, 0, R.style.Quick)
        view.text = NOTES[key % 12]
        view.setPadding(0, 0, 0, 0)
        var playing = 0
        fun press() {
            // The first key starts the sound, which goes on silently until the screen is left.
            if (sounding != Play.SYNTH) play(Play.SYNTH, synth, quick = true)
            if (sounding != Play.SYNTH) return
            playing = 60 + key + 12 * octave
            synth.press(playing)
        }
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.isPressed = true
                    press()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.isPressed = false
                    synth.release(playing)
                }
            }
            true
        }
        view.setOnClickListener {
            press()
            val note = playing
            handler.postDelayed({ synth.release(note) }, 400)
        }
        return view
    }

    override fun onStop() {
        synth.releaseAll()
        super.onStop()
    }

    private companion object {
        val QUIZ_HZ = listOf(80f, 300f, 1000f, 3500f, 10_000f)
        val QUIZ_NAMES = listOf(
            R.string.tools_quiz_1, R.string.tools_quiz_2, R.string.tools_quiz_3, R.string.tools_quiz_4, R.string.tools_quiz_5,
        )
        val NOTES = listOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")
    }
}
