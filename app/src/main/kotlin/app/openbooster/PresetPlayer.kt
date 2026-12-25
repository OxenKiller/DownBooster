// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper

/** Changes the sound to a preset: at once, gradually, or only for as long as it is held. Main thread only. */
object PresetPlayer {
    private const val STEPS = 8
    private const val STEP_MS = 50L
    private const val PAUSE_AGAIN_MS = 100L

    private val handler = Handler(Looper.getMainLooper())

    // Gradually

    private class Fade(val from: List<Float>, val to: List<Float>, val place: Place) {
        var step = 0
        var last = from
    }

    private var fade: Fade? = null

    /** The curve that is on its way, or null. */
    val coming get() = fade?.to

    /** [set] turns the booster on if needed. */
    fun use(how: (Sound) -> Sound, set: (Sound) -> Unit) {
        letGo()
        fade = null
        val now = Booster.sound
        val new = how(now)
        if (!Presets.fade || !Booster.on || Booster.bypassed || !now.eqOn || new.eq == now.eq) return set(new)
        val from = now.eq.takeIf { it.size == new.eq.size } ?: List(new.eq.size) { 0f }
        fade = Fade(from, new.eq, Place())
        set(new.copy(eq = from))
        handler.removeCallbacks(next)
        next.run()
    }

    private val next = object : Runnable {
        override fun run() {
            val f = fade ?: return
            if (!f.place.isHere) { // Other headphones just now. These would otherwise keep a half finished curve.
                fade = null
                return f.place.save { it.copy(eq = f.to) }
            }
            // The user or another part of the app chose something else.
            if (!Booster.on || Booster.sound.eq != f.last) { fade = null; return }
            f.step++
            f.last = if (f.step >= STEPS) f.to else f.from.zip(f.to) { a, b -> a + (b - a) * f.step / STEPS }
            if (f.step >= STEPS) fade = null else handler.postDelayed(this, STEP_MS)
            Booster.change(Booster.sound.copy(eq = f.last))
        }
    }

    private fun finish() {
        val f = fade ?: return
        fade = null
        if (Booster.on && f.place.isHere && Booster.sound.eq == f.last) Booster.change(Booster.sound.copy(eq = f.to))
    }

    // Only while held

    private class Held(val before: Sound, val paused: Boolean, val place: Place)

    private var held: Held? = null
    private val end = Runnable { letGo() }

    /** Until [letGo], or for [ms] if that is given. False when the booster is off. */
    fun hold(new: (Sound) -> Sound, ms: Long = 0): Boolean {
        if (!Booster.on) return false
        letGo()
        finish()
        held = Held(Booster.sound, Booster.bypassed, Place())
        Booster.change(new(Booster.sound))
        if (ms > 0) handler.postDelayed(end, ms)
        return true
    }

    /** Changes what is heard since [hold]. */
    fun adjust(how: (Sound) -> Sound) {
        if (held != null && Booster.on) Booster.change(how(Booster.sound))
    }

    /** Back to how it was before [hold]. The boost stays as it is now. */
    fun letGo() {
        val h = held ?: return
        held = null
        handler.removeCallbacks(end)
        if (!h.place.isHere) return h.place.save { h.before }
        if (!Booster.on) return Booster.correct(h.before) // The sleep timer ended, for example.
        Booster.change(h.before.copy(boost = Booster.sound.boost))
        // Changing the sound ends a pause, but only once it is applied.
        if (h.paused) handler.postDelayed({ if (Booster.on && held == null && fade == null) Booster.compare(true) }, PAUSE_AGAIN_MS)
    }

    /** Where [Booster] saves the sound of each place. */
    lateinit var sounds: SharedPreferences

    /** Where the sound went when something started. */
    private class Place {
        private val output = Booster.output
        private val device = Booster.device
        val isHere get() = output == Booster.output && device == Booster.device

        /** Corrects what is saved for it, now that it isn't in use any more. */
        fun save(change: (Sound) -> Sound) {
            val name = if (device == null) output.name else "$output:$device"
            change(Sound.load(sounds, name, output)).save(sounds, name)
        }
    }
}
