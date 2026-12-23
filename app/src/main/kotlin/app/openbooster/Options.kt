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
    BOOST(R.string.boost, R.drawable.ic_boost),
    MEDIA(R.string.slot_media, R.drawable.ic_media, AudioManager.STREAM_MUSIC),
    APPS(R.string.slot_apps, R.drawable.ic_apps),
    RING(R.string.slot_ring, R.drawable.ic_ring, AudioManager.STREAM_RING),
    NOTIFICATION(R.string.slot_notification, R.drawable.ic_notification, AudioManager.STREAM_NOTIFICATION),
    ALARM(R.string.slot_alarm, R.drawable.ic_alarm, AudioManager.STREAM_ALARM),
    CALL(R.string.slot_call, R.drawable.ic_call, AudioManager.STREAM_VOICE_CALL),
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
    /** Manner mode muted the media volume, so it has to undo that. */
    var mannerMuted by switch(false)
    /** Open our panel with the volume keys. */
    var keyPanel by switch(false)
    var keyShortcuts by switch(false)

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
