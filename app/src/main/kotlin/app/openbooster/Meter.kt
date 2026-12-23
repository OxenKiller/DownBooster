// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import kotlin.concurrent.thread
import kotlin.math.log10
import kotlin.math.pow

/**
 * Compares the speaker's real loudness with and without the booster, using the microphone.
 * It measures the room first, then plays a steady sound and switches the booster off and on.
 * Only levels are kept: sound is never stored. Main thread only.
 */
class Meter(private val context: Context, private val onUpdate: () -> Unit) {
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

    private val handler = Handler(Looper.getMainLooper())
    private val sound = TestSound(context)
    private val rooms = ArrayDeque<Float>()
    private val originals = ArrayDeque<Float>()
    private val boosteds = ArrayDeque<Float>()
    @Volatile private var session = 0
    private var flipsLeft = 0
    private var playing = false
    private var wasBypassed = false
    private var settledAt = 0L

    private val flip = object : Runnable {
        override fun run() {
            if (!playing) {
                playing = true
                settledAt = SystemClock.elapsedRealtime() + SETTLE_MS
                sound.play()
                handler.postDelayed(this, FLIP_MS)
            } else if (flipsLeft-- > 0) {
                Booster.compare(!Booster.bypassed)
                handler.postDelayed(this, FLIP_MS)
            } else {
                endComparison()
                onUpdate()
            }
        }
    }

    fun start() {
        stop()
        if (!sound.quietOthers()) {
            failed = true
            return onUpdate()
        }
        Booster.compare(false)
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
        thread(name = "meter") { listen(id) }
        handler.postDelayed(flip, FLIP_MS)
        onUpdate()
    }

    fun stop() {
        session++ // Ends the listening thread.
        handler.removeCallbacks(flip)
        endComparison()
        running = false
        now = null
    }

    private fun endComparison() {
        if (!comparing) return
        Booster.compare(false)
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

    private fun onFailure(id: Int) {
        if (id != session) return
        stop()
        failed = true
        onUpdate()
    }

    @SuppressLint("MissingPermission") // The activity asks before starting; a refusal is caught below.
    private fun listen(id: Int) {
        var record: AudioRecord? = null
        try {
            // Other sources adjust the volume automatically, which would hide the difference.
            val raw = context.getSystemService(AudioManager::class.java)
                .getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
            val source =
                if (raw) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION
            val size = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            record = AudioRecord(
                source, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(size, RATE / 5 * 2)
            )
            check(record.state == AudioRecord.STATE_INITIALIZED) { "Microphone unavailable" }
            record.startRecording()
            val block = ShortArray(RATE / 10)
            while (id == session) {
                val count = record.read(block, 0, block.size)
                check(count > 0) { "Microphone error $count" }
                var sum = 0.0
                for (i in 0 until count) sum += block[i].toDouble() * block[i]
                val level = (10 * log10(sum / count / FULL_SCALE + 1e-10)).toFloat()
                handler.post { onLevel(id, level) }
            }
        } catch (e: RuntimeException) {
            Log.w("OpenBooster", "Meter failed", e)
            handler.post { onFailure(id) }
        } finally {
            record?.release()
        }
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
        private const val RATE = 48_000
        private const val FULL_SCALE = 32_768.0 * 32_768.0
        private const val FLIP_MS = 1_800L
        private const val SETTLE_MS = 700L
        private const val FLIPS = 7
        /** Tenths of a second to average over. */
        private const val KEEP = 50
    }
}
