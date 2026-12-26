// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** The outline of the floating button. */
enum class FloatShape(val label: Int) {
    CIRCLE(R.string.shape_circle), ROUNDED(R.string.shape_rounded), SQUARE(R.string.shape_square), DROP(R.string.shape_drop)
}

/** A button of the notification. Android has room for [MOST]. */
enum class NoteButton(val label: Int) {
    PAUSE(R.string.note_pause), STOP(R.string.stop), PRESET(R.fraction.next_preset), TIMER(R.string.timer),
    TOO_LOUD(R.fraction.too_loud), CANT_HEAR(R.fraction.cant_hear);

    companion object { const val MOST = 3 }
}

enum class NoteStyle(val label: Int) { COMPACT(R.string.note_compact), NORMAL(R.string.note_normal), DETAILED(R.string.note_detailed) }

enum class NoteTap(val label: Int) { APP(R.string.opens_app), PANEL(R.string.opens_panel), PAUSE(R.string.pause_boost) }

enum class LockScreen(val label: Int) { ALL(R.string.simple_leave), LESS(R.string.lock_less), NOTHING(R.string.lock_nothing) }

enum class FaceDown(val label: Int) { NOTHING(R.string.quick_none), MUSIC(R.string.face_music), BOOST(R.string.note_pause) }

/** Settings of the panel, floating button, notification, tiles, widgets and gestures. Main thread only. */
@SuppressLint("StaticFieldLeak")
object Controls {
    private lateinit var prefs: SharedPreferences

    fun init(c: Context) {
        prefs = c.applicationContext.getSharedPreferences("controls", Context.MODE_PRIVATE)
    }

    /** Goes up with every change, to notice that something has to be shown again. */
    var changes = 0
        private set

    // Panel
    var panelLocked by saved(false)
    var panelEq by saved(false)
    /** Seconds without a touch until the panel closes; 0 leaves it to whoever opens it. */
    var panelSeconds by saved(0)

    // Floating button
    var floatShape by oneOf(FloatShape.CIRCLE)
    /** How visible it stays when nobody touches it, in percent. */
    var floatIdle by saved(60)
    var floatDouble by oneOf(QuickAction.NONE)
    var floatSwipe by saved(false)
    var floatPerApp by saved(false)

    /** What both volume keys together do. With NONE they still play or pause if the shortcuts are on. */
    var keyBoth by oneOf(QuickAction.NONE)

    // Notification
    var noteStyle by oneOf(NoteStyle.NORMAL)
    var noteTap by oneOf(NoteTap.APP)
    var lockScreen by oneOf(LockScreen.ALL)
    var noteButtons: List<NoteButton>
        get() = (prefs.getString("noteButtons", null) ?: "PAUSE,STOP").split(",")
            .mapNotNull { name -> NoteButton.entries.find { it.name == name } }.distinct().take(NoteButton.MOST)
        set(value) = setText("noteButtons", value.joinToString(",") { it.name })

    /** Holding a tile opens the app instead of the panel. */
    var tileOpensApp by saved(false)
    /** How solid the background of the widgets is, in percent. */
    var widgetSolid by saved(100)
    var confirmOff by saved(false)

    // Gestures
    var shakeMutes by saved(false)
    var faceDown by oneOf(FaceDown.NOTHING)

    fun text(key: String): String? = prefs.getString(key, null)

    fun setText(key: String, value: String?) = save { putString(key, value) }

    private fun save(change: SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(change).apply()
        changes++
        Booster.refresh()
    }

    private fun saved(default: Int) = object : ReadWriteProperty<Controls, Int> {
        override fun getValue(thisRef: Controls, property: KProperty<*>) = prefs.getInt(property.name, default)
        override fun setValue(thisRef: Controls, property: KProperty<*>, value: Int) = save { putInt(property.name, value) }
    }

    private fun saved(default: Boolean) = object : ReadWriteProperty<Controls, Boolean> {
        override fun getValue(thisRef: Controls, property: KProperty<*>) = prefs.getBoolean(property.name, default)
        override fun setValue(thisRef: Controls, property: KProperty<*>, value: Boolean) = save { putBoolean(property.name, value) }
    }

    private inline fun <reified T : Enum<T>> oneOf(default: T) = object : ReadWriteProperty<Controls, T> {
        override fun getValue(thisRef: Controls, property: KProperty<*>) =
            enumValues<T>().find { it.name == prefs.getString(property.name, null) } ?: default
        override fun setValue(thisRef: Controls, property: KProperty<*>, value: T) = save { putString(property.name, value.name) }
    }
}
