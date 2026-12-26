// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent

/** One setting with its explanation and the value it has in a new installation. */
class Setting<T>(
    /** How it is saved when it is pinned, so it must never change. */
    val key: String, val title: Int, private val help: Int?, private val standard: T,
    private val get: (Context) -> T, private val set: (Context, T) -> Unit, private val format: Context.(T) -> String,
    /** What it can be set to, or null if it can't be pinned because more has to be done or asked first. */
    private val options: List<T>? = null,
) {
    fun changed(c: Context) = get(c) != standard
    fun value(c: Context) = c.format(get(c))
    fun standard(c: Context) = c.format(standard)
    fun reset(c: Context) = set(c, standard)
    val canPin get() = options != null
    val isSwitch get() = standard is Boolean
    fun isOn(c: Context) = get(c) == true
    fun chosen(c: Context) = options.orEmpty().indexOf(get(c))
    fun names(c: Context) = options.orEmpty().map { c.format(it) }
    fun choose(c: Context, at: Int) = options.orEmpty().getOrNull(at)?.let { set(c, it) }
    fun help(c: Context) = help?.let { c.say(it) }.orEmpty()
}

/** The settings that can be explained, compared with a new installation and put back one by one. */
object Catalog {
    private val onOff: Context.(Boolean) -> String = { say(if (it) R.string.yes_on else R.fraction.off) }
    private val db: Context.(Int) -> String = { say(R.string.db, it.toFloat()) }
    private val number: Context.(Int) -> String = { it.toString() }
    private fun oneOf(names: Int): Context.(Int) -> String = { list(names).getOrNull(it) ?: it.toString() }

    private fun switch(key: String, title: Int, help: Int?, standard: Boolean, get: () -> Boolean, set: (Boolean) -> Unit) =
        Setting(key, title, help, standard, { get() }, { _, on -> set(on) }, onOff, if (key in NEED_MORE) null else listOf(false, true))

    private fun level(key: String, title: Int, help: Int?, standard: Int, get: () -> Int, set: (Int) -> Unit, format: Context.(Int) -> String) =
        Setting(key, title, help, standard, { get() }, { _, value -> set(value) }, format, LEVELS[key])

    /** Switches that need a permission, a warning or another choice first. */
    private val NEED_MORE = setOf(
        "loud_ask", "floating", "key_panel", "key_shortcuts", "key_app", "spectrum", "per_app", "boost_others", "timer_song", "stats",
        "float_per_app", "bass_vibration", "pulse", "shake",
    )

    private val LEVELS: Map<String, List<Int>> = mapOf(
        "max_boost" to BoostPage.MAX_BOOSTS, "bass_intensity" to listOf(6, 12, 18, 24), "boost_step" to listOf(5, 10, 20, 30, 50),
        "volume_step" to listOf(1, 2, 3, 5), "vibration" to (0..3).toList(), "control_size" to (0..2).toList(), "eq_bands" to Eq.COUNTS + 0,
        "eq_size" to (0..2).toList(), "shape_rest_after" to Comfort.REST_AFTER, "listen" to listOf(0, 30, 60, 90, 120),
        "idle" to (0..2).toList(), "idle_after" to listOf(10, 20, 30, 60), "float_idle" to listOf(100, 60, 40, 20),
        "panel_time" to listOf(0, 2, 4, 8, 15, 30), "knob_sound" to KnobSound.LABELS.indices.toList(), "look_color" to (0..7).toList(),
        "look_light" to (0..2).toList(), "look_texture" to (0..3).toList(), "look_size" to (0..2).toList(), "look_side" to (0..2).toList(),
    )

    val ALL: List<Setting<*>> = listOf(
        level("max_boost", R.string.max_boost, R.string.help_max_boost, 12, { Booster.maxBoost }, { Booster.changeSettings(maxBoost = it) }, db),
        level("bass_intensity", R.string.bass_intensity, R.string.help_bass_intensity, 12, { Booster.bassDb }, { Booster.changeSettings(bassDb = it) }, db),
        switch("loud_ask", R.string.loud_ask, R.string.help_loud_ask, true, { !Booster.loudAllowed }) { Booster.allowLoud(!it) },
        level("engine", R.string.engine, R.string.engine_hint, Engine.AUTO.ordinal, { Booster.engine.ordinal }, { Booster.changeSettings(engine = Engine.entries[it]) }) {
            say(Engine.entries[it].label)
        },
        switch("memory", R.string.memory, R.string.memory_hint, false, { Booster.memory }) { Booster.changeSettings(memory = it) },
        switch("manner", R.string.manner, R.string.manner_hint, false, { Options.manner }) { Options.manner = it },
        level("boost_step", R.string.boost_step, R.string.step_hint, 20, { Options.boostStep }, { Options.boostStep = it }) { say(R.string.db, it / 10f) },
        level("volume_step", R.string.volume_step, R.string.step_hint, 1, { Options.volumeStep }, { Options.volumeStep = it }, number),
        switch("floating", R.string.floating, R.string.floating_hint, false, { Booster.floating }) { Booster.changeSettings(floating = it) },
        switch("key_panel", R.string.key_panel, R.string.key_panel_hint, false, { Options.keyPanel }) { Options.keyPanel = it; KeyService.endUnused() },
        switch("key_shortcuts", R.string.key_shortcuts, R.string.key_shortcuts_hint, false, { Options.keyShortcuts }) { Options.keyShortcuts = it; KeyService.endUnused() },
        switch("key_app", R.string.key_app, R.string.key_app_hint, true, { Options.keyApp }) { Options.keyApp = it },
        Setting("language", R.string.language, R.string.help_language, Language.SYSTEM, Language::chosen, { c, tag -> Language.choose(c, tag) }, {
            if (it == Language.SYSTEM) say(R.string.system_language) else Language.name(it)
        }),
        Setting("theme", R.fraction.theme, R.string.help_theme, Theme.BLACK_RED, Theme::chosen, Theme::choose, { say(it.label) }, Theme.entries.filter { it.available && it != Theme.OWN }),
        level("vibration", R.string.vibration, R.string.help_vibration, 2, { Booster.vibration }, { Booster.changeSettings(vibration = it) }, oneOf(R.array.vibration_levels)),
        switch("simple_mode", R.string.simple_mode, R.string.simple_hint, false, { Options.simple }) { Options.simple = it },
        switch("calm", R.string.calm, R.string.calm_hint, false, { Options.calm }) { Options.calm = it },
        level("shape_rest_after", R.string.shape_rest_after, R.string.shape_rest_about, 0, { Comfort.restAfter }, { Comfort.restAfter = it }) {
            if (it > 0) say(R.string.shape_rest_minutes, it) else say(R.fraction.off)
        },
        switch("shape_slow_rise", R.string.shape_slow_rise, R.string.shape_slow_rise_about, false, { Comfort.slowRise }) { Comfort.slowRise = it },
        switch("high_contrast", R.string.high_contrast, R.string.help_high_contrast, false, { Looks.sharp }) { Looks.sharp = it },
        level("control_size", R.string.control_size, R.string.control_size_hint, 0, { Looks.size }, { Looks.size = it }, oneOf(R.array.control_sizes)),
        switch("one_handed", R.string.one_handed, R.string.one_handed_hint, false, { Looks.oneHanded }) { Looks.oneHanded = it },
        switch("swipe_tabs", R.string.swipe_tabs, R.string.swipe_tabs_hint, false, { Looks.swipe }) { Looks.swipe = it },
        switch("columns", R.string.columns, R.string.columns_hint, false, { Looks.columns }) { Looks.columns = it },
        switch("safe_meters", R.string.safe_meters, R.string.safe_meters_hint, false, { Looks.safeMeters }) { Looks.safeMeters = it },
        Setting("percent_first", R.string.percent_first, R.string.help_percent_first, false, { Looks.percentFirst }, { c, on -> Looks.percentFirst = on; BoosterWidget.refresh(c) }, onOff, listOf(false, true)),
        Setting("decimals", R.string.decimals, R.string.help_decimals, true, { Looks.decimals }, { c, on -> Looks.decimals = on; BoosterWidget.refresh(c) }, onOff, listOf(false, true)),
        switch("spectrum", R.string.spectrum, R.string.spectrum_hint, false, { Booster.spectrum }) { Booster.changeSettings(spectrum = it) },
        switch("section_player", R.string.section_player, R.string.help_player, true, { Options.playerBar }) { Options.playerBar = it },
        level("eq_bands", R.string.eq_bands, R.string.eq_bands_hint, 10, { Options.bands }, Booster::chooseBands) {
            if (it > 0) it.toString() else say(R.string.eq_bands_phone, Effects.bands?.hz?.size ?: 0)
        },
        level("eq_size", R.string.eq_size, R.string.help_eq_size, 1, { Options.eqSize }, { Options.eqSize = it }, oneOf(R.array.panel_sizes)),
        switch("per_app", R.string.per_app, R.string.per_app_hint, false, { Booster.perApp }) { Booster.changeApps(perApp = it) },
        switch("boost_others", R.fraction.boost_others, R.string.boost_others_hint, true, { Booster.boostOthers }) { Booster.changeApps(boostOthers = it) },
        switch("dual", R.string.dual, R.string.dual_hint, true, { Options.dualSlider }) { Options.dualSlider = it },
        level("look_color", R.string.look_color, R.string.help_panel_look, 0, { Options.panelColor }, { Options.panelColor = it }, oneOf(R.array.panel_colors)),
        level("look_light", R.string.look_light, R.string.help_panel_look, 1, { Options.panelLight }, { Options.panelLight = it }, oneOf(R.array.panel_lights)),
        level("look_texture", R.string.look_texture, R.string.help_panel_look, 0, { Options.panelTexture }, { Options.panelTexture = it }, oneOf(R.array.panel_textures)),
        level("look_size", R.string.look_size, R.string.help_panel_look, 1, { Options.panelSize }, { Options.panelSize = it }, oneOf(R.array.panel_sizes)),
        level("look_side", R.string.look_side, R.string.help_panel_look, 0, { Options.panelSide }, { Options.panelSide = it }, oneOf(R.array.panel_sides)),
        level("listen", R.string.listen, R.string.listen_hint, 0, { RuleHabits.listenMinutes }, { RuleHabits.listenMinutes = it }) { if (it > 0) say(R.string.minutes, it) else say(R.fraction.off) },
        switch("shape_clearer", R.string.shape_clearer, R.string.shape_clearer_about, true, { Comfort.clearer }) { Comfort.clearer = it },
        switch("shape_fuller", R.string.shape_fuller, R.string.shape_fuller_about, false, { Comfort.fuller }) { Comfort.fuller = it },
        switch("call_pause", R.string.call_pause, R.string.call_pause_hint, false, { RuleHabits.pauseInCalls }) { RuleHabits.pauseInCalls = it },
        switch("volume_boost", R.string.volume_boost, R.string.volume_boost_hint, false, { RuleHabits.boostPerVolume }) { RuleHabits.boostPerVolume = it; if (!it) RuleHabits.forgetBoosts() },
        level("idle", R.string.idle, null, 0, { RuleHabits.idleAction }, { RuleHabits.idleAction = it }) { say(listOf(R.fraction.off, R.string.idle_remind, R.string.idle_off).getOrElse(it) { R.fraction.off }) },
        level("idle_after", R.string.idle_after, null, 30, { RuleHabits.idleMinutes }, { RuleHabits.idleMinutes = it }) { say(R.string.minutes, it) },
        Setting("knob_style", R.string.knob_style, null, KnobStyle.PLAIN, { Looks.knob }, { _, value -> Looks.knob = value }, { say(it.label) }, KnobStyle.entries),
        Setting("spectrum_style", R.string.spectrum_style, R.string.spectrum_style_hint, SpectrumStyle.BARS, { Looks.spectrum }, { _, value -> Looks.spectrum = value }, { say(it.label) }),
        switch("pulse", R.string.pulse, R.string.beat_hint, false, { Looks.pulse }) { Looks.pulse = it },
        switch("bass_vibration", R.string.bass_vibration, R.string.beat_hint, false, { Looks.bassVibration }) { Looks.bassVibration = it },
        switch("lizard", R.string.lizard, R.string.lizard_hint, false, { Looks.lizard }) { Looks.lizard = it },
        switch("seasons", R.string.seasons, R.string.seasons_hint, false, { Looks.seasons }) { Looks.seasons = it },
        switch("intro", R.string.intro, null, false, { Looks.intro }) { Looks.intro = it },
        Setting("eleven", R.string.eleven, R.string.eleven_hint, false, { Looks.eleven }, { c, on -> Looks.eleven = on; BoosterWidget.refresh(c) }, onOff, listOf(false, true)),
        level("knob_sound", R.string.knob_sound, R.string.knob_sound_hint, 0, { Looks.knobSound }, { Looks.knobSound = it }) { say(KnobSound.LABELS.getOrElse(it) { R.fraction.off }) },
        switch("confetti", R.string.confetti, null, false, { Looks.confetti }) { Looks.confetti = it },
        switch("timer_song", R.string.timer_song, R.string.timer_song_hint, false, { Options.timerSong }) { Options.timerSong = it },
        switch("haiku", R.string.haiku, R.string.haiku_hint, false, { Looks.haiku }) { Looks.haiku = it },
        switch("surprises", R.string.surprises, R.string.surprises_hint, false, { Looks.surprises }) { Looks.surprises = it },
        switch("stats", R.string.stats, R.string.stats_hint, false, { Looks.stats }) {
            if (it) Stats.start() else Stats.stop()
            Looks.stats = it
        },
        switch("confirm_off", R.string.confirm_off, R.string.confirm_off_hint, false, { Controls.confirmOff }) { Controls.confirmOff = it },
        Setting("float_shape", R.string.float_shape, null, FloatShape.CIRCLE, { Controls.floatShape }, { _, value -> Controls.floatShape = value }, { say(it.label) }, FloatShape.entries),
        level("float_idle", R.string.float_idle, null, 60, { Controls.floatIdle }, { Controls.floatIdle = it }) { if (it == 100) say(R.string.float_no_fade) else say(R.string.percent, it) },
        Setting("float_double", R.string.float_double, R.string.float_double_hint, QuickAction.NONE, { Controls.floatDouble }, { _, value -> Controls.floatDouble = value }, { say(it.label) }, QuickAction.entries),
        switch("float_swipe", R.string.float_swipe, R.string.float_swipe_hint, false, { Controls.floatSwipe }) { Controls.floatSwipe = it },
        switch("float_per_app", R.string.float_per_app, R.string.float_per_app_hint, false, { Controls.floatPerApp }) { Controls.floatPerApp = it },
        Setting("note_style", R.string.note_style, null, NoteStyle.NORMAL, { Controls.noteStyle }, { _, value -> Controls.noteStyle = value }, { say(it.label) }, NoteStyle.entries),
        Setting("note_tap", R.string.note_tap, null, NoteTap.APP, { Controls.noteTap }, { _, value -> Controls.noteTap = value }, { say(it.label) }, NoteTap.entries),
        Setting("note_lock", R.string.note_lock, R.string.note_lock_hint, LockScreen.ALL, { Controls.lockScreen }, { _, value -> Controls.lockScreen = value }, { say(it.label) }, LockScreen.entries),
        switch("tile_app", R.string.tile_app, R.string.tile_hint, false, { Controls.tileOpensApp }) { Controls.tileOpensApp = it },
        Setting("part_widget_back", R.string.part_widget_back, R.string.widget_hint, 100, { Controls.widgetSolid }, { c, value -> Controls.widgetSolid = value; BoosterWidget.refresh(c) }, { say(R.string.percent, it) }, listOf(0, 25, 50, 75, 100)),
        switch("shake", R.string.shake, R.string.shake_hint, false, { Controls.shakeMutes }) { Controls.shakeMutes = it },
        Setting("face_down", R.string.face_down, R.string.face_hint, FaceDown.NOTHING, { Controls.faceDown }, { _, value -> Controls.faceDown = value }, { say(it.label) }),
        Setting("key_both", R.string.key_both, R.string.key_both_hint, QuickAction.NONE, { Controls.keyBoth }, { _, value -> Controls.keyBoth = value; KeyService.endUnused() }, { say(it.label) }),
        switch("panel_eq", R.string.panel_eq, R.string.panel_eq_hint, false, { Controls.panelEq }) { Controls.panelEq = it },
        switch("panel_lock", R.string.panel_lock, R.string.panel_lock_hint, false, { Controls.panelLocked }) { Controls.panelLocked = it },
        level("panel_time", R.string.panel_time, R.string.panel_time_hint, 0, { Controls.panelSeconds }, { Controls.panelSeconds = it }) { if (it > 0) say(R.string.seconds, it) else say(R.string.automatic) },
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
            R.fraction.boost to c.say(R.string.db, sound.boost), R.fraction.eq_switch to c.onOff(sound.eqOn),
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
        return (listOf(c.say(R.string.sound_for, c.say(Booster.output.label))) + now + listOfNotNull(curve) + "" + c.say(R.fraction.settings) + settings).joinToString("\n")
    }
}

/** Lets the user choose an app to give [text] to. Returns false when there is none. */
fun Activity.shareText(text: String) = try {
    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    true
} catch (e: ActivityNotFoundException) {
    false
}
