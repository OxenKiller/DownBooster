// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.os.SystemClock
import kotlin.math.log10
import kotlin.math.pow

/**
 * Raises the boost step by step and finds where the phone's speaker stops getting louder. The sound is as
 * strong as music, since a quiet one would never reach that point. Never goes above what the user already allows.
 * Every step is only borrowed, so nothing is saved and even a crash can't leave the user with another boost.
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
    private var before = Sound()
    private var wasBorrowed = false
    private var wasPaused = false
    /** The sound with the boost that is being tried. */
    private var trial: Sound? = null

    override fun begin() {
        gains = emptyList()
        steps.clear()
        trying = null
        listenFrom(300)
        after(ROOM_MS) {
            room = power()
            if (10 * log10(room) < Meter.SILENCE) return@after finish(State.SILENT)
            before = Booster.sound
            wasBorrowed = Booster.borrowed
            wasPaused = Booster.bypassed
            attempt(0)
            Booster.compare(false) // Only now, as the boost before may be a loud one.
            if (!play(TestSound(LOUD_DB, fadeInMs = 1500))) return@after
            listenFrom(SETTLE_MS)
            after(SETTLE_MS + LISTEN_MS, ::measured)
        }
    }

    private fun attempt(boost: Int) {
        trying = boost
        Booster.blendTo(before.copy(boost = boost.toFloat()), borrow = true)
        trial = Booster.sound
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
        if (Booster.sound != trial || Booster.sound.boost != now.toFloat() || Booster.bypassed) return finish(State.FAILED)
        val level = power()
        if (steps.isEmpty() && level < room * 10) return finish(State.UNCLEAR)
        steps += now to maxOf(level - room, 1e-10)
        val first = steps[0].second
        gains = steps.map { (boost, power) -> boost to (10 * log10(power / first)).toFloat() }
        val next = now + STEP_DB
        val flat = gains.size > 2 && gains.last().second - gains[gains.size - 3].second < LITTLE_DB / 2
        if (flat || next > highest()) return finish(State.DONE)
        attempt(next)
        listenFrom(SETTLE_MS)
        after(SETTLE_MS + LISTEN_MS, ::measured)
    }

    override fun heard(block: ShortArray, time: Long) {
        if (trying != null && Microphone.clipped(block)) return finish(State.TOO_LOUD)
        if (SystemClock.elapsedRealtime() >= settledAt) levels += Microphone.level(block)
    }

    override fun clean() {
        val tried = trial ?: return
        trial = null
        trying = null
        // Unless the user, a rule or another output changed it meanwhile.
        if (Booster.on && Booster.borrowed && Booster.sound == tried) Booster.blendTo(before, borrow = wasBorrowed)
        if (wasPaused) Booster.compare(true)
    }

    companion object {
        private const val STEP_DB = 2
        /** Hardly anyone hears a smaller difference. */
        private const val LITTLE_DB = 1f
        /** As strong as most music. */
        private const val LOUD_DB = -14f
        /** The boost changes over two seconds, and then takes a moment to reach the microphone. */
        private const val SETTLE_MS = 2500L
        private const val LISTEN_MS = 900L

        private fun highest() = minOf(
            Booster.maxBoost, if (Booster.loudAllowed) Int.MAX_VALUE else Booster.WARN_ABOVE_DB.toInt(), RuleGuard.limit.toInt(),
        )
    }
}
