// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import org.json.JSONException
import org.json.JSONObject

/** Vibrations: a pulse for every step of a control, and patterns drawn by the user for this app's own events. */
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

    /** For Light, Medium and Strong: how long one step of a control is felt, and how hard at its highest level. */
    private val TURN_MS = longArrayOf(20, 30, 45)
    private val TURN_STRENGTH = intArrayOf(150, 205, 255)
    /** Shorter pauses would melt into one long buzz. */
    private const val TURN_EVERY_MS = 60L
    private const val BEAT_MS = 35L
    private var turnedAt = 0L

    /** A control moved one step, to [level] from 0 to 1. The higher, the harder it is felt. */
    fun turned(c: Context, level: Float) {
        val chosen = Booster.vibration - 1
        val now = SystemClock.uptimeMillis()
        if (chosen !in TURN_MS.indices || now - turnedAt < TURN_EVERY_MS) return
        val vibrator = vibrator(c) ?: return
        turnedAt = now
        val part = 0.45f + 0.55f * level.coerceIn(0f, 1f)
        // Without strengths, only a longer time feels like more.
        val effect = if (vibrator.hasAmplitudeControl()) VibrationEffect.createOneShot(TURN_MS[chosen], (TURN_STRENGTH[chosen] * part).toInt())
        else VibrationEffect.createOneShot((TURN_MS[chosen] * 1.3f * part).toLong(), VibrationEffect.DEFAULT_AMPLITUDE)
        // As a touch, so that the phone's own setting for touch vibration counts too.
        if (Build.VERSION.SDK_INT >= 33) vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        else @Suppress("DEPRECATION") vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build())
    }

    /** A short push for a beat of the music, as strong as the vibration that the user chose. */
    fun beat(c: Context, strength: Float) {
        val chosen = Booster.vibration - 1
        val vibrator = vibrator(c) ?: return
        if (chosen !in TURN_MS.indices) return
        val effect = VibrationEffect.createOneShot(
            BEAT_MS, if (vibrator.hasAmplitudeControl()) (TURN_STRENGTH[chosen] * strength).toInt().coerceIn(1, 255) else VibrationEffect.DEFAULT_AMPLITUDE,
        )
        if (Build.VERSION.SDK_INT >= 33) vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA))
        else @Suppress("DEPRECATION") vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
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
