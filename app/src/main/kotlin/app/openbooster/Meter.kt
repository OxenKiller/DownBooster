// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.math.log10
import kotlin.math.pow

/**
 * Compares the speaker's real loudness with and without the booster, using the microphone.
 * It measures the room first, then plays a steady sound and switches the booster off and on.
 * Only levels are kept: sound is never stored. Main thread only.
 */
class Meter(context: Context, private val onUpdate: () -> Unit) {
    /** Levels in dB below the loudest the microphone can measure; null until known. */
    var now: Float? = null
        private set
    val room get() = average(rooms)
    val original get() = withoutRoom(originals)
    val boosted get() = withoutRoom(boosteds)
    /** True when the room drowned out the phone, so the result would mean nothing. */
    val tooNoisy: Boolean
        get() {
            val room = room ?: return false
            return (average(originals) ?: return false) < room + 6
        }

    var running = false
        private set
    /** True while switching between original and boosted sound. */
    var comparing = false
        private set
    /** True when the microphone or the sound output couldn't be used. */
    var failed = false
        private set

    /** What was measured, as both can be changed afterwards. */
    var boost = 0f
        private set
    var method: Engine? = null
        private set
    /** True only while [onUpdate] tells about a new result. */
    var justDone = false
        private set

    private val handler = Handler(Looper.getMainLooper())
    private val microphone = Microphone(context)
    /** It ends early when, for example, a call comes in. */
    private val sound = SoundOut(context) { if (playing) fail() }
    private val hum = TestSound(TestSound.QUIET_DB)
    private val rooms = ArrayDeque<Float>()
    private val originals = ArrayDeque<Float>()
    private val boosteds = ArrayDeque<Float>()
    private var session = 0
    private var flipsLeft = 0
    private var playing = false
    private var wasBypassed = false
    /** Whether the user had paused the booster. */
    private var wasPaused = false
    private var settledAt = 0L

    private val flip = object : Runnable {
        override fun run() {
            if (!playing) {
                playing = true
                settledAt = SystemClock.elapsedRealtime() + SETTLE_MS
                if (!sound.play(hum)) return fail()
                handler.postDelayed(this, FLIP_MS)
            } else if (flipsLeft-- > 0) {
                Booster.compare(!Booster.bypassed)
                handler.postDelayed(this, FLIP_MS)
            } else {
                // Another boost or method in the middle of it would make the result wrong.
                val same = Booster.sound.boost == boost && Booster.activeEngine == method
                stop() // The microphone, too.
                if (!same) boosteds.clear() // No result, so it can be started again.
                justDone = same
                onUpdate()
                justDone = false
            }
        }
    }

    fun start() {
        stop()
        if (!sound.quietOthers()) {
            failed = true
            return onUpdate()
        }
        wasPaused = Booster.bypassed
        Booster.compare(false)
        boost = Booster.sound.boost
        method = Booster.activeEngine
        rooms.clear()
        originals.clear()
        boosteds.clear()
        failed = false
        running = true
        comparing = true
        flipsLeft = FLIPS
        settledAt = SystemClock.elapsedRealtime() + SETTLE_MS
        wasBypassed = Booster.bypassed
        val id = ++session
        microphone.start({ block, _ ->
            val level = Microphone.level(block)
            handler.post { onLevel(id, level) }
        }, ::fail)
        handler.postDelayed(flip, FLIP_MS)
        onUpdate()
    }

    fun stop() {
        session++ // Levels still on their way are too late.
        microphone.stop()
        handler.removeCallbacks(flip)
        endComparison()
        running = false
        now = null
    }

    private fun endComparison() {
        if (!comparing) return
        Booster.compare(wasPaused)
        comparing = false
        playing = false
        sound.stop()
    }

    private fun onLevel(id: Int, level: Float) {
        if (id != session) return
        now = level
        val time = SystemClock.elapsedRealtime()
        if (Booster.bypassed != wasBypassed) {
            wasBypassed = Booster.bypassed
            settledAt = time + SETTLE_MS // The change takes a moment to reach the speaker.
        }
        // Later sounds must not change the result.
        if (comparing && time >= settledAt) {
            val levels = if (!playing) rooms else if (Booster.bypassed) originals else boosteds
            levels.addLast(level)
            if (levels.size > KEEP) levels.removeFirst()
        }
        onUpdate()
    }

    private fun fail() {
        stop()
        failed = true
        onUpdate()
    }

    /** Averages power rather than dB, so it matches overall loudness. */
    private fun average(levels: Collection<Float>): Float? =
        if (levels.size < 5) null
        else (10 * log10(levels.sumOf { 10.0.pow(it / 10.0) } / levels.size)).toFloat()

    /** The phone's own share of what the microphone heard. */
    private fun withoutRoom(levels: Collection<Float>): Float? {
        val all = average(levels) ?: return null
        val room = room ?: return all
        return (10 * log10(maxOf(10.0.pow(all / 10.0) - 10.0.pow(room / 10.0), 1e-10))).toFloat()
    }

    companion object {
        /** Below this the microphone is blocked or muted, not just in a quiet room. */
        const val SILENCE = -95f
        private const val FLIP_MS = 1_800L
        private const val SETTLE_MS = 700L
        private const val FLIPS = 7
        /** Tenths of a second to average over. */
        private const val KEEP = 50
    }
}
