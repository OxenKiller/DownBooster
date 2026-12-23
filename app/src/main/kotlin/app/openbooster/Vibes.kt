// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import org.json.JSONException
import org.json.JSONObject

/** Vibrations drawn by the user, for this app's own events. */
object Vibes {
    /** Length of one step of a pattern. */
    const val STEP_MS = 50
    const val STEPS = 40
    /** Strengths 0 (none) to 3 (high) as Android's 0 to 255. */
    private val STRENGTHS = listOf(0, 70, 150, 255)

    enum class Event(val label: Int) {
        ON(R.string.when_on), OFF(R.string.when_off), LIMIT(R.string.when_limit)
    }

    /** Saved patterns by name: one digit from 0 to 3 for each step. */
    var saved: Map<String, String>
        get() = read("vibes").filterValues { p -> p.length <= STEPS && p.all { it in '0'..'3' } }
        set(value) = Options.setText("vibes", JSONObject(value).toString())

    fun chosen(event: Event): String? = read("vibeEvents")[event.name]?.takeIf { it in saved }

    fun choose(event: Event, name: String?) {
        val all = read("vibeEvents") - event.name
        Options.setText("vibeEvents", JSONObject(if (name == null) all else all + (event.name to name)).toString())
    }

    fun rename(old: String, new: String) {
        val pattern = saved[old] ?: return
        val events = Event.entries.filter { chosen(it) == old }
        saved = saved - old + (new to pattern)
        events.forEach { choose(it, new) }
    }

    fun happened(c: Context, event: Event) {
        chosen(event)?.let { play(c, saved.getValue(it)) }
    }

    fun available(c: Context) = vibrator(c)?.hasVibrator() == true

    /** Without this, every strength above none feels the same. */
    fun hasStrengths(c: Context) = vibrator(c)?.hasAmplitudeControl() == true

    fun play(c: Context, pattern: String) {
        val vibrator = vibrator(c) ?: return
        val steps = pattern.trimEnd('0')
        if (steps.isEmpty()) return vibrator.cancel()
        // Neighbouring steps of the same strength become one.
        val runs = Regex("(.)\\1*").findAll(steps).map { it.value }.toList()
        val times = runs.map { it.length * STEP_MS.toLong() }.toLongArray()
        val strengths = runs.map { STRENGTHS[it[0] - '0'].let { s -> if (s > 0 && !vibrator.hasAmplitudeControl()) 255 else s } }.toIntArray()
        vibrator.vibrate(VibrationEffect.createWaveform(times, strengths, -1))
    }

    @Suppress("DEPRECATION") // VibratorManager needs Android 12 and does the same.
    private fun vibrator(c: Context) = c.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator?

    private fun read(key: String): Map<String, String> = try {
        JSONObject(Options.text(key) ?: "{}").let { json -> json.keys().asSequence().associateWith { json.getString(it) } }
    } catch (e: JSONException) {
        emptyMap()
    }
}
