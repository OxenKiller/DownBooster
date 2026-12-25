// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.math.log10
import kotlin.math.pow

/**
 * Raises the boost step by step and finds where the phone's speaker stops getting louder. The sound is as
 * strong as music, since a quiet one would never reach that point. Never goes above what the user already allows.
 */
class BoostLimit(context: Context, out: SoundOut, onUpdate: () -> Unit) : SoundTest(context, out, onUpdate) {
    /** How much louder it really got, in dB, for each boost that was tried. */
    var gains = emptyList<Pair<Int, Float>>()
        private set
    /** More boost than this adds less than [LITTLE_DB]. */
    val best get() = gains.firstOrNull { gains.maxOf { g -> g.second } - it.second < LITTLE_DB }
    /** Whether the speaker got to its limit at all. */
    val found get() = best != null && best?.first != gains.last().first
    /** What is being tried now, or null while listening to the room. */
    var trying: Int? = null
        private set
    override val boosted get() = true
    override val speakerOnly get() = true

    private val levels = mutableListOf<Float>()
    private val steps = mutableListOf<Pair<Int, Double>>()
    private var room = 0.0
    private var settledAt = 0L
    private var before = 0f

    override fun begin() {
        gains = emptyList()
        steps.clear()
        trying = null
        before = Booster.sound.boost
        listenFrom(300)
        after(ROOM_MS) {
            room = power()
            if (10 * log10(room) < Meter.SILENCE) return@after finish(State.SILENT)
            attempt(0)
            play(TestSound(LOUD_DB, fadeInMs = 1500))
            after(2700, ::measured)
            listenFrom(2000)
        }
    }

    private fun attempt(boost: Int) {
        trying = boost
        Booster.change(Booster.sound.copy(boost = boost.toFloat()))
        update()
    }

    private fun listenFrom(ms: Long) {
        levels.clear()
        settledAt = SystemClock.elapsedRealtime() + ms
    }

    private fun power() = if (levels.isEmpty()) 1e-10 else levels.sumOf { 10.0.pow(it / 10.0) } / levels.size

    private fun measured() {
        val now = trying ?: return
        // Someone else changed it, or it can't go any higher.
        if (Booster.sound.boost != now.toFloat()) return finish(State.FAILED)
        val level = power()
        if (steps.isEmpty() && level < room * 10) return finish(State.UNCLEAR)
        steps += now to maxOf(level - room, 1e-10)
        val first = steps[0].second
        gains = steps.map { (boost, power) -> boost to (10 * log10(power / first)).toFloat() }
        val next = now + STEP_DB
        val flat = gains.size > 2 && gains.last().second - gains[gains.size - 3].second < LITTLE_DB / 2
        if (flat || next > highest()) return finish(State.DONE)
        attempt(next)
        listenFrom(700)
        after(1600, ::measured)
    }

    override fun heard(block: ShortArray, time: Long) {
        if (trying != null && Microphone.clipped(block)) return finish(State.TOO_LOUD)
        if (SystemClock.elapsedRealtime() >= settledAt) levels += Microphone.level(block)
    }

    override fun clean() {
        val tried = trying ?: return
        trying = null
        PutBack(before, tried.toFloat()).start()
    }

    /** Gives the speaker its boost back, even if headphones were connected meanwhile. */
    private class PutBack(private val before: Float, private val tried: Float) : () -> Unit {
        fun start() {
            Booster.listeners += this
            // Not louder until the test sound is gone, but quieter at once.
            if (before > tried) Handler(Looper.getMainLooper()).postDelayed({ ready = true; invoke() }, 700) else {
                ready = true
                invoke()
            }
        }

        private var ready = false

        override fun invoke() {
            if (!ready || Booster.on && (Booster.output != Output.SPEAKER || Booster.bypassed)) return
            Booster.listeners -= this
            if (Booster.on && Booster.sound.boost == tried) Booster.change(Booster.sound.copy(boost = before))
        }
    }

    companion object {
        const val STEP_DB = 2
        /** Hardly anyone hears a smaller difference. */
        private const val LITTLE_DB = 1f
        /** As strong as most music. */
        private const val LOUD_DB = -14f

        fun highest() = if (Booster.loudAllowed) Booster.maxBoost else minOf(Booster.maxBoost, Booster.WARN_ABOVE_DB.toInt())
    }
}
