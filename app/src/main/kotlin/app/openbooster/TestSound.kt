// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A perfectly steady hum of notes from deep to high. Music varies too much to measure with. */
class TestSound(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(attributes).setOnAudioFocusChangeListener { }.build()
    @Volatile private var session = 0

    /** Pauses other apps' sound. Returns false during a call, for example. */
    fun quietOthers() = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

    fun play() {
        val id = ++session
        thread(name = "test sound") { play(id) }
    }

    /** Also lets other apps continue. */
    fun stop() {
        session++
        audio.abandonAudioFocusRequest(focus)
    }

    private fun play(id: Int) {
        var track: AudioTrack? = null
        try {
            val format = AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
            track = AudioTrack.Builder().setAudioAttributes(attributes).setAudioFormat(format)
                .setBufferSizeInBytes(RATE / 5 * 8) // 0.2 seconds of stereo floats
                // Takes the same path as music players, which is where effects are applied.
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_POWER_SAVING).build()
            check(track.state == AudioTrack.STATE_INITIALIZED) { "No audio track" }
            Booster.testSoundPlaying(track.audioSessionId)
            track.play()
            val second = oneSecond()
            var at = 0
            while (id == session) {
                val count = track.write(second, at, minOf(RATE / 10 * 2, second.size - at), AudioTrack.WRITE_BLOCKING)
                check(count > 0) { "Playback error $count" }
                at = (at + count) % second.size
            }
        } catch (e: RuntimeException) {
            Log.w("OpenBooster", "Test sound failed", e)
        } finally {
            Booster.testSoundPlaying(0)
            track?.release()
        }
    }

    /** Whole numbers of Hz, so that one second repeats without a click. */
    private fun oneSecond(): FloatArray {
        val notes = List(NOTES) { (LOW * (HIGH / LOW).pow(it / (NOTES - 1f))).roundToInt() }.distinct()
        val amplitude = 10f.pow(LEVEL_DB / 20) * sqrt(2f / notes.size)
        val out = FloatArray(RATE * 2)
        notes.forEachIndexed { n, hz ->
            // Spread phases avoid sharp peaks. Different ones per side give a wide stereo sound.
            val left = PI * n * n / notes.size
            val right = left + PI * log2(n + 2.0)
            for (i in 0 until RATE) {
                val angle = 2 * PI * hz * i / RATE
                out[2 * i] += amplitude * cos(angle + left).toFloat()
                out[2 * i + 1] += amplitude * cos(angle + right).toFloat()
            }
        }
        return out
    }

    private companion object {
        const val RATE = 48_000
        const val NOTES = 32
        const val LOW = 40f
        const val HIGH = 12_000f
        /** Quiet enough to leave room for the boost. */
        const val LEVEL_DB = -26f
    }
}
