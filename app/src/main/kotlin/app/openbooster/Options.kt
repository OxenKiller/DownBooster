// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.media.AudioManager
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** One slider of the panel. */
enum class Slot(val label: Int, val icon: Int, val stream: Int? = null) {
    BOOST(R.fraction.boost, R.drawable.ic_boost),
    MEDIA(R.string.slot_media, R.drawable.ic_media, AudioManager.STREAM_MUSIC),
    APPS(R.string.slot_apps, R.drawable.ic_apps),
    RING(R.string.slot_ring, R.drawable.ic_ring, AudioManager.STREAM_RING),
    NOTIFICATION(R.string.slot_notification, R.drawable.ic_notification, AudioManager.STREAM_NOTIFICATION),
    ALARM(R.string.slot_alarm, R.drawable.ic_alarm, AudioManager.STREAM_ALARM),
    CALL(R.string.slot_call, R.drawable.ic_call, AudioManager.STREAM_VOICE_CALL),
}

/** A button at the bottom of the panel. */
enum class PanelButton(val label: Int) {
    APPS(R.string.apps_short), OPEN(R.string.open_short), CLOSE(R.fraction.close), OFF(R.string.turn_off),
    PRESET(R.fraction.next_preset), TOO_LOUD(R.fraction.too_loud), CANT_HEAR(R.fraction.cant_hear), COMPARE(R.string.matched_short), THEME(R.fraction.theme),
}

/** The pages of the main screen. */
enum class Tab(val label: Int, val button: Int, val page: Int, val canHide: Boolean) {
    BOOST(R.fraction.boost, R.id.tab_boost, R.id.page_boost, false),
    EQUALIZER(R.fraction.equalizer, R.id.tab_eq, R.id.page_eq, true),
    CHECK(R.fraction.check, R.id.tab_check, R.id.page_check, true),
    SETTINGS(R.fraction.settings, R.id.tab_settings, R.id.page_settings, false),
}

/** A part of the Boost page. */
enum class Section(val label: Int, val view: Int) {
    KNOB(R.string.section_knob, R.id.section_knob),
    SPECTRUM(R.string.spectrum, R.id.spectrum),
    QUICK(R.string.section_quick, R.id.section_quick),
    VOLUME(R.string.media_volume, R.id.volume_slot),
    MAX(R.string.max_boost, R.id.section_max),
    BASS(R.string.section_bass, R.id.section_bass),
    PRESETS(R.string.section_presets, R.id.section_presets),
    RING(R.string.slot_ring, R.id.section_ring),
    NOTIFICATION(R.string.slot_notification, R.id.section_notification),
    ALARM(R.string.slot_alarm, R.id.section_alarm),
    TIMER(R.string.timer, R.id.section_timer),
    BALANCE(R.string.balance, R.id.section_balance),
    VOICES(R.string.clear_voices, R.id.section_voices),
    MEMORY(R.string.memory, R.id.section_memory),
    PINNED(R.string.section_pinned, R.id.section_pinned),
}

/** A part of the Equalizer page, below its presets and switch. */
enum class EqPart(val label: Int, val view: Int) {
    DIALS(R.string.section_bass, R.id.eq_dials),
    BANDS(R.string.eq_part_bands, R.id.eq_bands),
    FINE(R.string.eq_part_fine, R.id.eq_fine),
}

/** Simple settings that need nothing done beyond showing them. Main thread only. */
@SuppressLint("StaticFieldLeak")
object Options {
    private lateinit var prefs: SharedPreferences

    fun init(c: Context) {
        prefs = c.applicationContext.getSharedPreferences("options", Context.MODE_PRIVATE)
    }

    /** Boost per press of a button, in tenths of a dB. */
    var boostStep by number(20)
    /** Media volume per press, in steps of the phone's own volume scale. */
    var volumeStep by number(1)
    /** Bands of the equalizer; 0 for the phone's own. */
    var bands by number(10)
    var manner by switch(false)
    /** The sleep timer waits for the end of the song. */
    var timerSong by switch(false)
    /** Manner mode muted the media volume, so it has to undo that. */
    var mannerMuted by switch(false)
    /** Open our panel with the volume keys. */
    var keyPanel by switch(false)
    var keyShortcuts by switch(false)
    /** The volume keys change the volume of the app on the screen, if we control it. */
    var keyApp by switch(true)

    /** Only the boost and the switch on the main screen. */
    var simple by switch(false)
    /** No moving pictures, to save battery. */
    var calm by switch(false)

    // Panel looks
    var panelColor by number(0)
    var panelLight by number(1)
    var panelTexture by number(0)
    var panelSize by number(1)
    var panelSide by number(0)
    var dualSlider by switch(true)

    /** Sliders shown, in order. */
    var slots: List<Slot>
        get() = (prefs.getString("slots", null) ?: "BOOST,MEDIA,APPS").split(",")
            .mapNotNull { name -> Slot.entries.find { it.name == name } }.distinct()
        set(value) = save { putString("slots", value.joinToString(",") { it.name }) }

    /** Buttons of the panel, in order. */
    var buttons: List<PanelButton>
        get() = (prefs.getString("buttons", null) ?: "APPS,OPEN,CLOSE").split(",")
            .mapNotNull { name -> PanelButton.entries.find { it.name == name } }.distinct()
        set(value) = save { putString("buttons", value.joinToString(",") { it.name }) }

    /** Tabs shown, in order. Those that can't be hidden are always among them. */
    var tabs: List<Tab>
        get() {
            val saved = prefs.getString("tabs", null)?.split(",") ?: return Tab.entries
            val chosen = saved.mapNotNull { name -> Tab.entries.find { it.name == name } }.distinct()
            // Settings has its own place beside the tabs.
            return (chosen + Tab.entries.filter { !it.canHide && it !in chosen }).sortedBy { it == Tab.SETTINGS }
        }
        set(value) = save { putString("tabs", value.joinToString(",") { it.name }) }

    /** Parts of the Boost page, in order. */
    var sections: List<Section>
        get() = prefs.getString("sections", null)?.split(",")?.mapNotNull { name -> if (name == "PLAYER") Section.MAX else Section.entries.find { it.name == name } }?.distinct()
            ?: DEFAULT_SECTIONS
        set(value) = save { putString("sections", value.joinToString(",") { it.name }) }

    /** The [Setting.key] of each setting that the user wants on the Boost page, in order. */
    var pins: List<String>
        get() = prefs.getString("pins", null)?.split(",")?.filter { it.isNotEmpty() }?.distinct().orEmpty()
        set(value) = save { putString("pins", value.joinToString(",")) }

    fun isPinned(key: String) = key in pins && Section.PINNED in sections

    /** Puts a setting on the Boost page, or takes it away. */
    fun pin(key: String, on: Boolean) {
        pins = if (on) pins - key + key else pins - key
        if (on != Section.PINNED in sections && (on || pins.isEmpty())) sections = if (on) sections + Section.PINNED else sections - Section.PINNED
    }

    /** Parts of the Equalizer page, in order. */
    var eqParts: List<EqPart>
        get() = prefs.getString("eqParts", null)?.split(",")?.mapNotNull { name -> EqPart.entries.find { it.name == name } }?.distinct()
            ?: EqPart.entries
        set(value) = save { putString("eqParts", value.joinToString(",") { it.name }) }
    /** The boost as a big bar instead of a dial. */
    var boostBar by switch(false)
    /** The player buttons at the bottom of the Boost and Equalizer pages. */
    var playerBar by switch(true)
    /** Bass and virtualizer as bars instead of dials. */
    var eqBars by switch(false)
    /** Height of the equalizer: small, medium or large. */
    var eqSize by number(1)

    val DEFAULT_SECTIONS = listOf(Section.KNOB, Section.SPECTRUM, Section.VOLUME, Section.QUICK, Section.MAX)

    /** Cards left open. */
    var openGroups: Set<String>
        get() = prefs.getString("openGroups", null)?.split(",")?.filter { it.isNotEmpty() }?.toSet().orEmpty()
        set(value) = save { putString("openGroups", value.joinToString(",")) }

    /**
     * What [Reset] must not delete, as it is about more than this app: how to put other apps back that
     * were changed with [Together], and that Android ignores some effects until the phone restarts.
     */
    val KEPT_BY_RESET = listOf(Together.BEFORE, Booster.BLOCKED)

    val stepDb get() = boostStep / 10f

    fun text(key: String) = prefs.getString(key, null)

    fun setText(key: String, value: String?) = save { putString(key, value) }

    private fun save(change: SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(change).apply()
        Booster.refresh()
    }

    private fun number(default: Int) = object : ReadWriteProperty<Options, Int> {
        override fun getValue(thisRef: Options, property: KProperty<*>) = prefs.getInt(property.name, default)
        override fun setValue(thisRef: Options, property: KProperty<*>, value: Int) = save { putInt(property.name, value) }
    }

    private fun switch(default: Boolean) = object : ReadWriteProperty<Options, Boolean> {
        override fun getValue(thisRef: Options, property: KProperty<*>) = prefs.getBoolean(property.name, default)
        override fun setValue(thisRef: Options, property: KProperty<*>, value: Boolean) = save { putBoolean(property.name, value) }
    }
}
