// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import java.util.Random
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/** Small tools that make sounds or listen to them, to get to know a speaker, headphones or one's own ears. */
class ToolsActivity : SoundActivity() {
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

    /** What can play besides those. */
    private enum class Play { TONE, HEARING, EYE, PLAIN, PRESET, FIRST, SECOND, QUIZ_PLAIN, QUIZ_CHANGED, CLIP_BEFORE, CLIP_AFTER, METRONOME, TUNING, SYNTH, NOISE }

    private val sample = Sample()
    /** So that one curve takes over from another in the middle of the music. */
    private val place = ClipWave.Place()
    private val random = Random()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = openPage(R.string.tools_title)
        note(page, R.string.tools_hint)
        button(page, { say(R.string.tools_stop) }, { sounding != null || tests.any { it.running } }) { stopSound() }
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
        synth.releaseAll()
        super.onStop()
        clips.forget()
    }

    override fun ended(what: Any) {
        if (what == Play.HEARING && hearing.missed()) nextTone()
    }

    /** Starts [what], or stops it. The text says which. */
    private fun playButton(parent: Int, what: Any, label: Int, enabled: () -> Boolean = { true }, start: () -> Unit) =
        button(parent, { say(if (sounding == what) R.string.stop else label) }, enabled) { if (sounding == what) stopSound() else start() }

    private fun testButton(parent: Int, test: SoundTest, label: Int, start: () -> Unit = { start(test) }) =
        button(parent, { say(if (test.running) R.string.stop else label) }) { if (test.running) stopSound() else start() }

    /** A text that changes. Screen readers read it aloud then. */
    private fun report(parent: Int, text: () -> String) {
        val view = note(parent, R.string.tools_nothing_yet)
        view.setTextColor(themeColor(R.attr.obText))
        view.textSize = 16f
        view.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        update(parent) {
            val now = text()
            view.put(now)
            view.visibility = if (now.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    private fun trouble(test: SoundTest) = when (test.state) {
        SoundTest.State.FAILED -> R.string.tools_test_failed
        SoundTest.State.SILENT -> R.string.check_silent
        SoundTest.State.UNCLEAR -> R.string.tools_unclear
        SoundTest.State.TOO_LOUD -> R.string.tools_too_loud
        else -> null
    }?.let { say(it) }

    // How loud. Every visit starts quietly again.

    private var loudness = 30
    private val levelDb get() = -60 + loudness / 2f

    private fun loudness(parent: Int) = slider(parent, R.string.tools_loudness, 0..100, 5, { loudness }, {
        loudness = it
        tone?.levelDb = levelDb
        tuning?.levelDb = levelDb
        metronome?.levelDb = levelDb
        noise?.levelDb = levelDb
        show()
    }) { "$it%" }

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

    // The boost where the speaker is at its limit

    private val limit by lazy { BoostLimit(this, out, ::testChanged) }

    private fun addLimit(card: Int) {
        note(card, R.string.tools_limit_hint)
        testButton(card, limit, R.string.tools_start)
        report(card) {
            val best = limit.best
            when {
                limit.running -> limit.trying?.let { say(R.string.tools_limit_trying, say(R.string.db, it.toFloat())) } ?: say(R.string.tools_room)
                limit.state != SoundTest.State.DONE || best == null -> trouble(limit).orEmpty()
                else -> {
                    val louder = say(R.string.db, best.second)
                    limit.gains.drop(1).joinToString("\n") { (boost, gain) ->
                        say(R.string.tools_limit_step, say(R.string.db, boost.toFloat()), say(R.string.db, gain))
                    } + "\n\n" + when {
                        best.first == 0 -> say(R.string.tools_limit_none)
                        limit.found -> say(R.string.tools_limit_found, say(R.string.db, best.first.toFloat()), louder)
                        else -> say(R.string.tools_limit_above, louder)
                    }
                }
            }
        }
        val offer = button(card, { say(R.string.tools_limit_use, say(R.string.db, (limit.best?.first ?: 0).toFloat())) }) {
            limit.best?.let { Booster.changeSettings(maxBoost = it.first) }
            toast(R.string.tools_limit_used)
        }
        update(card) {
            val best = limit.best?.first ?: 0
            offer.visibility = if (limit.state == SoundTest.State.DONE && limit.found && best in 1 until Booster.maxBoost) View.VISIBLE else View.GONE
        }
        note(card, R.string.check_privacy)
    }

    // Suggested curves

    /** Shows a curve and lets the user take it over. */
    private fun suggestion(card: Int, curve: () -> List<Pair<Float, Float>>) {
        val density = resources.displayMetrics.density
        val view = EqView(this, null).apply {
            isEnabled = false // Only shows it.
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (150 * density).toInt()).apply { topMargin = (12 * density).toInt() }
        }
        findViewById<ViewGroup>(card).addView(view)
        fun gains(bands: EqBands) = Eq.interpolate(curve(), bands.hz).map { ((it * 2).roundToInt() / 2f).coerceIn(bands.minDb, bands.maxDb) }
        var before: Sound? = null
        val use = button(card, { say(R.string.tools_use_curve) }) {
            val bands = Booster.eqBands ?: return@button toast(R.string.eq_missing)
            before = Booster.sound
            set(Booster.sound.copy(eq = gains(bands), eqOn = true))
            toast(R.string.tools_curve_used)
        }
        val undo = button(card, { say(R.string.tools_undo) }) {
            before?.let { set(Booster.sound.copy(eq = it.eq, eqOn = it.eqOn)) }
            before = null
            show()
        }
        val save = button(card, { say(R.string.save_preset) }) {
            val bands = Booster.eqBands ?: return@button toast(R.string.eq_missing)
            val gains = gains(bands)
            askName(R.string.save, R.string.save_hint) { Booster.savedCurves += it to gains }
        }
        update(card) {
            val points = curve()
            val bands = Booster.eqBands
            val some = points.isNotEmpty() && bands != null
            for (v in listOf(view, use, save)) v.visibility = if (some) View.VISIBLE else View.GONE
            undo.visibility = if (before != null) View.VISIBLE else View.GONE
            if (some && bands != null) {
                if (view.bands.hz != bands.hz) view.bands = bands
                view.gains = gains(bands)
                view.contentDescription = Eq.format(view.gains, bands)
            }
        }
    }

    // Tuning the speaker

    private val speaker by lazy { SpeakerTuning(this, out, ::testChanged) }

    private fun addSpeaker(card: Int) {
        note(card, R.string.tools_speaker_hint)
        testButton(card, speaker, R.string.tools_start)
        report(card) {
            when {
                speaker.running -> say(R.string.tools_listening)
                speaker.state == SoundTest.State.DONE -> say(R.string.tools_speaker_done)
                else -> trouble(speaker).orEmpty()
            }
        }
        suggestion(card) { speaker.curve }
        note(card, R.string.check_privacy)
    }

    // Comparing one's hearing

    private val hearing = HearingCheck()

    private fun addHearing(card: Int) {
        note(card, R.string.tools_hearing_hint)
        playButton(card, Play.HEARING, R.string.tools_start) {
            hearing.begin()
            nextTone()
        }
        button(card, { say(R.string.tools_hearing_heard) }, { sounding == Play.HEARING }) {
            if (!hearing.noticed()) toast(R.string.tools_hearing_early)
            nextTone()
        }
        report(card) {
            when {
                sounding == Play.HEARING -> say(R.string.tools_hearing_progress, hearing.done + 1, HearingCheck.COUNT)
                !hearing.finished -> ""
                hearing.unsure -> say(R.string.tools_hearing_done) + " " + say(R.string.tools_hearing_unsure)
                else -> say(R.string.tools_hearing_done)
            }
        }
        suggestion(card) { if (hearing.finished) hearing.curve else emptyList() }
    }

    private fun nextTone() = if (hearing.finished) stopSound() else play(Play.HEARING, hearing.next())

    // Before and after

    private val clips by lazy { BeforeAfter(this, out, { sample.plain }, ::testChanged) }

    private fun addClips(card: Int) {
        note(card, R.string.tools_clips_hint)
        testButton(card, clips, R.string.tools_clips_record) {
            AlertDialog.Builder(this).setTitle(R.string.tools_clips_ask).setMessage(say(R.string.tools_clips_ask_about))
                .setPositiveButton(R.string.voice_record) { _, _ -> prepare({ sample.plain }) { start(clips) } }
                .setNegativeButton(android.R.string.cancel, null).show()
        }
        report(card) {
            when {
                clips.running -> say(R.string.tools_clips_recording)
                clips.after != null -> say(R.string.tools_clips_done, say(R.string.db, clips.gain))
                else -> trouble(clips).orEmpty()
            }
        }
        fun clip(what: Play, label: Int, sound: () -> FloatArray?) = playButton(card, what, label, { sound() != null && !clips.running }) {
            sound()?.let { play(what, ClipWave(it, loop = false)) }
        }
        clip(Play.CLIP_BEFORE, R.string.tools_clips_before) { clips.before }
        clip(Play.CLIP_AFTER, R.string.tools_clips_after) { clips.after }
    }

    // How late Bluetooth is

    private val delay by lazy { DelayTest(this, out, ::testChanged) }
    private var flashAfter = 200

    private fun addDelay(card: Int) {
        note(card, R.string.tools_delay_hint)
        testButton(card, delay, R.string.tools_delay_start) { if (elsewhere()) start(delay) }
        report(card) {
            val ms = delay.delayMs
            when {
                delay.running -> say(if (delay.second) R.string.tools_delay_second else R.string.tools_delay_first)
                delay.state == SoundTest.State.DONE && ms != null -> say(R.string.tools_delay_result, ms)
                delay.state == SoundTest.State.UNCLEAR -> say(R.string.tools_delay_unclear)
                else -> trouble(delay).orEmpty()
            }
        }
        note(card, R.string.tools_eye_hint)
        val light = note(card, R.string.tools_eye_light)
        light.gravity = Gravity.CENTER
        light.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        val dark = light.currentTextColor
        fun shine(on: Boolean) {
            light.setBackgroundColor(themeColor(if (on) R.attr.obAccent else R.attr.obTrack))
            light.setTextColor(if (on) themeColor(R.attr.obBackground) else dark)
        }
        shine(false)
        playButton(card, Play.EYE, R.string.tools_eye_start) {
            val beep = BeepWave.chirp(ms = 25, level = 0.12f)
            play(Play.EYE, BeepWave(out, beep, SoundOut.RATE) { time ->
                handler.post {
                    val wait = (time - System.nanoTime()) / 1_000_000 + flashAfter
                    handler.postAtTime({ shine(started && sounding == Play.EYE) }, SystemClock.uptimeMillis() + maxOf(0, wait))
                    handler.postAtTime({ shine(false) }, SystemClock.uptimeMillis() + maxOf(0, wait) + 90)
                }
            })
        }
        slider(card, R.string.tools_eye_delay, 0..700, 10, { flashAfter }, {
            flashAfter = it
            show()
        }) { say(R.string.tools_ms, it) }
    }

    private fun elsewhere() = (Booster.output != Output.SPEAKER).also { if (!it) toast(R.string.tools_delay_needs) }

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

    private fun addListen(card: Int) {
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
                }.show()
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
            }.show()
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
    private val current get() = Booster.device?.let { "${Booster.output}:$it" } ?: Booster.output.name

    /** Everything with a sound of its own, what plays now first. */
    private fun places() = (listOf(current) + Booster.savedDevices + Output.entries.map { it.name }.filter { saved.contains("sound.$it") }).distinct()

    private fun placeName(place: String) =
        if (':' in place) place.substringAfter(':') else say(Output.valueOf(place).label).replaceFirstChar { it.titlecase(resources.configuration.locales[0]) }

    private fun soundOf(place: String) =
        if (place == current) Booster.sound else Sound.load(saved, place, Output.valueOf(place.substringBefore(':')))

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

    private fun addQuiz(card: Int) {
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

    private fun addPractice(card: Int) {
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

    private fun addMetronome(card: Int) {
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

    private fun addSynth(card: Int) {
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
        }) { if (it > 0) say(R.string.minutes, it) else say(R.string.off) }
        loudness(card)
    }

    // What Android tells about the output

    private fun addOutput(card: Int) {
        report(card) {
            val type = Booster.output
            val device = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { outputOf(it) == type }
                .let { all -> all.find { it.productName?.toString()?.trim() == Booster.device } ?: all.firstOrNull() }
            val unknown = say(R.string.tools_unknown)
            val rate = audio.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()
            fun rates(all: List<Int>) = all.joinToString { say(R.string.hz, it) }.ifEmpty { unknown }
            listOf(
                say(R.string.tools_output_now, placeName(current)),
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

    private val tests by lazy { listOf(limit, speaker, clips, delay) }

    private companion object {
        const val HZ_STEPS = 200
        const val WATER_MS = 30_000L
        val QUIZ_HZ = listOf(80f, 300f, 1000f, 3500f, 10_000f)
        val QUIZ_NAMES = listOf(
            R.string.tools_quiz_1, R.string.tools_quiz_2, R.string.tools_quiz_3, R.string.tools_quiz_4, R.string.tools_quiz_5,
        )
        val NOTES = listOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")
    }
}
