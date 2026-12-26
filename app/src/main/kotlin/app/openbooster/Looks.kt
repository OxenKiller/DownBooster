// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** Settings for how the app looks and is used, beside the colors of [Theme]. Everything is off or as always until chosen. */
@SuppressLint("StaticFieldLeak")
object Looks {
    private lateinit var prefs: SharedPreferences

    fun init(c: Context) {
        prefs = lookPrefs(c.applicationContext)
        if (stats) Stats.start()
    }

    // Easier to see and use
    var sharp by switch(false)
    var safeMeters by switch(false)
    var oneHanded by switch(false)
    /** 0 is normal, then large and extra large. */
    var size by number(0)
    var columns by switch(false)
    var swipe by switch(false)
    var percentFirst by switch(false)
    var decimals by switch(true)

    // Looks
    var knob: KnobStyle
        get() = KnobStyle.entries.find { it.name == text("knob") } ?: KnobStyle.PLAIN
        set(value) = save { putString("knob", value.name) }
    var spectrum: SpectrumStyle
        get() = SpectrumStyle.entries.find { it.name == text("spectrum") && it.available } ?: SpectrumStyle.BARS
        set(value) = save { putString("spectrum", value.name) }
    var intro by switch(false)
    var seasons by switch(false)
    var lizard by switch(false)

    // Fun
    var eleven by switch(false)
    var stats by switch(false)
    var confetti by switch(false)
    var surprises by switch(false)
    /** Problems are told in a poem first. */
    var haiku by switch(false)
    var pulse by switch(false)
    var bassVibration by switch(false)
    /** 0 is none, then one of [KnobSound]. */
    var knobSound by number(0)

    /** The tab to open first, or null for the first in the row. */
    var firstTab: Tab?
        get() = Options.tabs.find { it.name == text("firstTab") }
        set(value) = save { if (value == null) remove("firstTab") else putString("firstTab", value.name) }

    /** What a screen is built with, so that it notices when it has to be built again. */
    fun key(c: Context) = lookPrefs(c).all.let { all -> BUILT_WITH.joinToString { all[it].toString() } } + Options.calm + Rules.inCar

    private val BUILT_WITH = listOf("sharp", "safeMeters", "oneHanded", "size", "columns", "knob", "spectrum", "lizard")

    fun text(key: String): String? = prefs.getString(key, null)
    fun count(key: String) = prefs.getLong(key, 0)

    /** For what is only counted. Nobody has to be told, and telling would start the next count. */
    fun keep(change: SharedPreferences.Editor.() -> Unit) = prefs.edit().apply(change).apply()

    private fun save(change: SharedPreferences.Editor.() -> Unit) {
        keep(change)
        Booster.refresh()
    }

    private fun number(default: Int) = object : ReadWriteProperty<Looks, Int> {
        override fun getValue(thisRef: Looks, property: KProperty<*>) = prefs.getInt(property.name, default)
        override fun setValue(thisRef: Looks, property: KProperty<*>, value: Int) = save { putInt(property.name, value) }
    }

    private fun switch(default: Boolean) = object : ReadWriteProperty<Looks, Boolean> {
        override fun getValue(thisRef: Looks, property: KProperty<*>) = prefs.getBoolean(property.name, default)
        override fun setValue(thisRef: Looks, property: KProperty<*>, value: Boolean) = save { putBoolean(property.name, value) }
    }
}

object Stillness {
    /** Asked for in this app, or by switching animations off for the whole phone. */
    fun wanted() = Options.calm || !ValueAnimator.areAnimatorsEnabled()
}

/** ".0" at the end of a number, however the language writes it. */
private val NOTHING_AFTER = Regex("[.,٫]0(?![0-9])")

private fun Context.fitting(text: String) = if (Looks.decimals) text else text.replace(NOTHING_AFTER, "")

/** The boost as the user wants to read it: the main text and the smaller one below. */
fun Context.boostTexts(db: Float): Pair<String, String> {
    val level = fitting(say(R.string.db, db))
    val part = db / Booster.maxBoost
    val percent = if (Looks.eleven) say(R.string.of_eleven, part * 11).replace(NOTHING_AFTER, "") else say(R.string.percent, 100 + Math.round(part * 100))
    return if (Looks.percentFirst) percent to level else level to percent
}
