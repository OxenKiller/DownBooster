// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent

/** One setting with its explanation and the value it has in a new installation. */
class Setting<T>(
    val title: Int, private val help: Int?, private val standard: T,
    private val get: (Context) -> T, private val set: (Context, T) -> Unit, private val format: Context.(T) -> String,
) {
    fun changed(c: Context) = get(c) != standard
    fun value(c: Context) = c.format(get(c))
    fun standard(c: Context) = c.format(standard)
    fun reset(c: Context) = set(c, standard)
    fun help(c: Context) = help?.let { c.say(it) }.orEmpty()
}

/** The settings that can be explained, compared with a new installation and put back one by one. */
object Catalog {
    private val onOff: Context.(Boolean) -> String = { say(if (it) R.string.yes_on else R.string.off) }
    private val db: Context.(Int) -> String = { say(R.string.db, it.toFloat()) }
    private val number: Context.(Int) -> String = { it.toString() }
    private fun oneOf(names: Int): Context.(Int) -> String = { list(names).getOrNull(it) ?: it.toString() }

    private fun switch(title: Int, help: Int?, standard: Boolean, get: () -> Boolean, set: (Boolean) -> Unit) =
        Setting(title, help, standard, { get() }, { _, on -> set(on) }, onOff)

    private fun level(title: Int, help: Int?, standard: Int, get: () -> Int, set: (Int) -> Unit, format: Context.(Int) -> String) =
        Setting(title, help, standard, { get() }, { _, value -> set(value) }, format)

    val ALL: List<Setting<*>> = listOf(
        level(R.string.max_boost, R.string.help_max_boost, 12, { Booster.maxBoost }, { Booster.changeSettings(maxBoost = it) }, db),
        level(R.string.bass_intensity, R.string.help_bass_intensity, 12, { Booster.bassDb }, { Booster.changeSettings(bassDb = it) }, db),
        switch(R.string.loud_ask, R.string.help_loud_ask, true, { !Booster.loudAllowed }) { Booster.allowLoud(!it) },
        level(R.string.engine, R.string.engine_hint, Engine.AUTO.ordinal, { Booster.engine.ordinal }, { Booster.changeSettings(engine = Engine.entries[it]) }) {
            say(Engine.entries[it].label)
        },
        switch(R.string.memory, R.string.memory_hint, false, { Booster.memory }) { Booster.changeSettings(memory = it) },
        switch(R.string.manner, R.string.manner_hint, false, { Options.manner }) { Options.manner = it },
        level(R.string.boost_step, R.string.step_hint, 20, { Options.boostStep }, { Options.boostStep = it }) { say(R.string.db, it / 10f) },
        level(R.string.volume_step, R.string.step_hint, 1, { Options.volumeStep }, { Options.volumeStep = it }, number),
        switch(R.string.floating, R.string.floating_hint, false, { Booster.floating }) { Booster.changeSettings(floating = it) },
        switch(R.string.key_panel, R.string.key_panel_hint, false, { Options.keyPanel }) { Options.keyPanel = it; KeyService.endUnused() },
        switch(R.string.key_shortcuts, R.string.key_shortcuts_hint, false, { Options.keyShortcuts }) { Options.keyShortcuts = it; KeyService.endUnused() },
        switch(R.string.key_app, R.string.key_app_hint, true, { Options.keyApp }) { Options.keyApp = it },
        Setting(R.string.language, R.string.help_language, Language.SYSTEM, Language::chosen, { c, tag -> Language.choose(c, tag) }) {
            if (it == Language.SYSTEM) say(R.string.system_language) else Language.name(it)
        },
        Setting(R.string.theme, R.string.help_theme, Theme.BLACK_RED, Theme::chosen, Theme::choose) { say(it.label) },
        level(R.string.vibration, R.string.help_vibration, 2, { Booster.vibration }, { Booster.changeSettings(vibration = it) }, oneOf(R.array.vibration_levels)),
        switch(R.string.simple_mode, R.string.simple_hint, false, { Options.simple }) { Options.simple = it },
        switch(R.string.calm, R.string.calm_hint, false, { Options.calm }) { Options.calm = it },
        level(R.string.shape_rest_after, R.string.shape_rest_about, 0, { Comfort.restAfter }, { Comfort.restAfter = it }) {
            if (it > 0) say(R.string.shape_rest_minutes, it) else say(R.string.off)
        },
        switch(R.string.shape_slow_rise, R.string.shape_slow_rise_about, false, { Comfort.slowRise }) { Comfort.slowRise = it },
        switch(R.string.high_contrast, R.string.help_high_contrast, false, { Looks.sharp }) { Looks.sharp = it },
        level(R.string.control_size, R.string.control_size_hint, 0, { Looks.size }, { Looks.size = it }, oneOf(R.array.control_sizes)),
        switch(R.string.one_handed, R.string.one_handed_hint, false, { Looks.oneHanded }) { Looks.oneHanded = it },
        switch(R.string.swipe_tabs, R.string.swipe_tabs_hint, false, { Looks.swipe }) { Looks.swipe = it },
        switch(R.string.columns, R.string.columns_hint, false, { Looks.columns }) { Looks.columns = it },
        switch(R.string.safe_meters, R.string.safe_meters_hint, false, { Looks.safeMeters }) { Looks.safeMeters = it },
        Setting(R.string.percent_first, R.string.help_percent_first, false, { Looks.percentFirst }, { c, on -> Looks.percentFirst = on; BoosterWidget.refresh(c) }, onOff),
        Setting(R.string.decimals, R.string.help_decimals, true, { Looks.decimals }, { c, on -> Looks.decimals = on; BoosterWidget.refresh(c) }, onOff),
        switch(R.string.spectrum, R.string.spectrum_hint, false, { Booster.spectrum }) { Booster.changeSettings(spectrum = it) },
        switch(R.string.section_player, R.string.help_player, true, { Options.playerBar }) { Options.playerBar = it },
        level(R.string.eq_bands, R.string.eq_bands_hint, 10, { Options.bands }, Booster::chooseBands) {
            if (it > 0) it.toString() else say(R.string.eq_bands_phone, Effects.bands?.hz?.size ?: 0)
        },
        level(R.string.eq_size, R.string.help_eq_size, 1, { Options.eqSize }, { Options.eqSize = it }, oneOf(R.array.panel_sizes)),
        switch(R.string.per_app, R.string.per_app_hint, false, { Booster.perApp }) { Booster.changeApps(perApp = it) },
        switch(R.string.boost_others, R.string.boost_others_hint, true, { Booster.boostOthers }) { Booster.changeApps(boostOthers = it) },
        switch(R.string.dual, R.string.dual_hint, true, { Options.dualSlider }) { Options.dualSlider = it },
        level(R.string.look_color, R.string.help_panel_look, 0, { Options.panelColor }, { Options.panelColor = it }, oneOf(R.array.panel_colors)),
        level(R.string.look_light, R.string.help_panel_look, 1, { Options.panelLight }, { Options.panelLight = it }, oneOf(R.array.panel_lights)),
        level(R.string.look_texture, R.string.help_panel_look, 0, { Options.panelTexture }, { Options.panelTexture = it }, oneOf(R.array.panel_textures)),
        level(R.string.look_size, R.string.help_panel_look, 1, { Options.panelSize }, { Options.panelSize = it }, oneOf(R.array.panel_sizes)),
        level(R.string.look_side, R.string.help_panel_look, 0, { Options.panelSide }, { Options.panelSide = it }, oneOf(R.array.panel_sides)),
        level(R.string.listen, R.string.listen_hint, 0, { RuleHabits.listenMinutes }, { RuleHabits.listenMinutes = it }) { if (it > 0) say(R.string.minutes, it) else say(R.string.off) },
        switch(R.string.shape_fuller, R.string.shape_fuller_about, false, { Comfort.fuller }) { Comfort.fuller = it },
        switch(R.string.call_pause, R.string.call_pause_hint, false, { RuleHabits.pauseInCalls }) { RuleHabits.pauseInCalls = it },
        switch(R.string.volume_boost, R.string.volume_boost_hint, false, { RuleHabits.boostPerVolume }) { RuleHabits.boostPerVolume = it; if (!it) RuleHabits.forgetBoosts() },
        level(R.string.idle, null, 0, { RuleHabits.idleAction }, { RuleHabits.idleAction = it }) { say(listOf(R.string.off, R.string.idle_remind, R.string.idle_off).getOrElse(it) { R.string.off }) },
        level(R.string.idle_after, null, 30, { RuleHabits.idleMinutes }, { RuleHabits.idleMinutes = it }) { say(R.string.minutes, it) },
        Setting(R.string.knob_style, null, KnobStyle.PLAIN, { Looks.knob }, { _, value -> Looks.knob = value }) { say(it.label) },
        Setting(R.string.spectrum_style, R.string.spectrum_style_hint, SpectrumStyle.BARS, { Looks.spectrum }, { _, value -> Looks.spectrum = value }) { say(it.label) },
        switch(R.string.pulse, R.string.beat_hint, false, { Looks.pulse }) { Looks.pulse = it },
        switch(R.string.bass_vibration, R.string.beat_hint, false, { Looks.bassVibration }) { Looks.bassVibration = it },
        switch(R.string.lizard, R.string.lizard_hint, false, { Looks.lizard }) { Looks.lizard = it },
        switch(R.string.seasons, R.string.seasons_hint, false, { Looks.seasons }) { Looks.seasons = it },
        switch(R.string.intro, null, false, { Looks.intro }) { Looks.intro = it },
        Setting(R.string.eleven, R.string.eleven_hint, false, { Looks.eleven }, { c, on -> Looks.eleven = on; BoosterWidget.refresh(c) }, onOff),
        level(R.string.knob_sound, R.string.knob_sound_hint, 0, { Looks.knobSound }, { Looks.knobSound = it }) { say(KnobSound.LABELS.getOrElse(it) { R.string.off }) },
        switch(R.string.confetti, null, false, { Looks.confetti }) { Looks.confetti = it },
        switch(R.string.timer_song, R.string.timer_song_hint, false, { Options.timerSong }) { Options.timerSong = it },
        switch(R.string.haiku, R.string.haiku_hint, false, { Looks.haiku }) { Looks.haiku = it },
        switch(R.string.surprises, R.string.surprises_hint, false, { Looks.surprises }) { Looks.surprises = it },
        switch(R.string.stats, R.string.stats_hint, false, { Looks.stats }) {
            if (it) Stats.start() else Stats.stop()
            Looks.stats = it
        },
        switch(R.string.confirm_off, R.string.confirm_off_hint, false, { Controls.confirmOff }) { Controls.confirmOff = it },
        Setting(R.string.float_shape, null, FloatShape.CIRCLE, { Controls.floatShape }, { _, value -> Controls.floatShape = value }) { say(it.label) },
        level(R.string.float_idle, null, 60, { Controls.floatIdle }, { Controls.floatIdle = it }) { if (it == 100) say(R.string.float_no_fade) else say(R.string.percent, it) },
        Setting(R.string.float_double, R.string.float_double_hint, QuickAction.NONE, { Controls.floatDouble }, { _, value -> Controls.floatDouble = value }) { say(it.label) },
        switch(R.string.float_swipe, R.string.float_swipe_hint, false, { Controls.floatSwipe }) { Controls.floatSwipe = it },
        switch(R.string.float_per_app, R.string.float_per_app_hint, false, { Controls.floatPerApp }) { Controls.floatPerApp = it },
        Setting(R.string.note_style, null, NoteStyle.NORMAL, { Controls.noteStyle }, { _, value -> Controls.noteStyle = value }) { say(it.label) },
        Setting(R.string.note_tap, null, NoteTap.APP, { Controls.noteTap }, { _, value -> Controls.noteTap = value }) { say(it.label) },
        Setting(R.string.note_lock, R.string.note_lock_hint, LockScreen.ALL, { Controls.lockScreen }, { _, value -> Controls.lockScreen = value }) { say(it.label) },
        switch(R.string.tile_app, R.string.tile_hint, false, { Controls.tileOpensApp }) { Controls.tileOpensApp = it },
        Setting(R.string.part_widget_back, R.string.widget_hint, 100, { Controls.widgetSolid }, { c, value -> Controls.widgetSolid = value; BoosterWidget.refresh(c) }) { say(R.string.percent, it) },
        switch(R.string.shake, R.string.shake_hint, false, { Controls.shakeMutes }) { Controls.shakeMutes = it },
        Setting(R.string.face_down, R.string.face_hint, FaceDown.NOTHING, { Controls.faceDown }, { _, value -> Controls.faceDown = value }) { say(it.label) },
        Setting(R.string.key_both, R.string.key_both_hint, QuickAction.NONE, { Controls.keyBoth }, { _, value -> Controls.keyBoth = value; KeyService.endUnused() }) { say(it.label) },
        switch(R.string.panel_eq, R.string.panel_eq_hint, false, { Controls.panelEq }) { Controls.panelEq = it },
        switch(R.string.panel_lock, R.string.panel_lock_hint, false, { Controls.panelLocked }) { Controls.panelLocked = it },
        level(R.string.panel_time, R.string.panel_time_hint, 0, { Controls.panelSeconds }, { Controls.panelSeconds = it }) { if (it > 0) say(R.string.seconds, it) else say(R.string.automatic) },
    )

    /** The setting that a row with this [text] is for: "Name" or "Name: value". */
    fun find(c: Context, text: CharSequence): Setting<*>? = ALL.find {
        val name = c.say(it.title)
        text.toString() == name || text.startsWith(c.say(R.string.setting, name, "").trimEnd())
    }

    /** All settings and the sound for the output in use, to read or share. Without names of devices or apps. */
    fun text(c: Context): String {
        val sound = Booster.sound
        fun percent(value: Int) = c.say(R.string.percent, value)
        val now = listOf(
            R.string.boost to c.say(R.string.db, sound.boost), R.string.eq_switch to c.onOff(sound.eqOn),
            R.string.bass to percent(sound.bass), R.string.sub_bass to percent(sound.subBass), R.string.surround to percent(sound.surround),
            R.string.clear_voices to c.onOff(sound.clearVoices),
            R.string.balance to when {
                sound.balance < 0 -> c.say(R.string.balance_left, -sound.balance)
                sound.balance > 0 -> c.say(R.string.balance_right, sound.balance)
                else -> c.say(R.string.balance_center)
            },
        ).map { (name, value) -> c.say(R.string.setting, c.say(name), value) }
        val bands = Booster.eqBands
        val curve = if (bands != null && sound.eq.any { it != 0f }) Eq.format(sound.eq, bands) else null
        val settings = ALL.map {
            c.say(R.string.setting, c.say(it.title), it.value(c)) + if (it.changed(c)) " " + c.say(R.string.normally, it.standard(c)) else ""
        }
        return (listOf(c.say(R.string.sound_for, c.say(Booster.output.label))) + now + listOfNotNull(curve) + "" + c.say(R.string.settings) + settings).joinToString("\n")
    }
}

/** Lets the user choose an app to give [text] to. Returns false when there is none. */
fun Activity.shareText(text: String) = try {
    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    true
} catch (e: ActivityNotFoundException) {
    false
}
