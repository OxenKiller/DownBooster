// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlin.concurrent.thread
import kotlin.math.log10

/** Listens during a test. Nothing is stored here. Main thread only. */
class Microphone(context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    /** Whether the phone gives us the sound as it is, and not as speech recognition wants it. */
    val raw = audio.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
    @Volatile private var session = 0

    /**
     * [heard] gets each tenth of a second, and when it began in the time of [System.nanoTime]. It runs on a
     * thread of its own, and must copy what it wants to keep. [failed] runs on the main thread.
     */
    fun start(heard: (ShortArray, Long) -> Unit, failed: () -> Unit) {
        val id = ++session
        thread(name = "microphone") {
            try {
                listen(id, heard)
            } catch (e: RuntimeException) {
                Log.w("OpenBooster", "Microphone failed", e)
                handler.post {
                    if (id == session) {
                        stop()
                        failed()
                    }
                }
            }
        }
    }

    fun stop() {
        session++ // Ends the thread.
    }

    @SuppressLint("MissingPermission") // The screen asks before starting; a refusal ends in an exception.
    private fun listen(id: Int, heard: (ShortArray, Long) -> Unit) {
        // Other sources adjust the volume automatically, which would hide the difference.
        val source = if (raw) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION
        val size = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val record = AudioRecord(source, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(size, RATE / 5 * 2))
        try {
            check(record.state == AudioRecord.STATE_INITIALIZED) { "Microphone unavailable" }
            audio.getDevices(AudioManager.GET_DEVICES_INPUTS).find { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }?.let(record::setPreferredDevice)
            record.startRecording()
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Microphone in use" }
            val block = ShortArray(RATE / 10)
            val time = AudioTimestamp()
            var frames = 0L
            while (id == session) {
                val count = record.read(block, 0, block.size)
                check(count == block.size) { "Microphone error $count" }
                val known = record.getTimestamp(time, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS
                val began = if (known) time.nanoTime + (frames - time.framePosition) * NS / RATE else System.nanoTime() - block.size * NS / RATE
                frames += count
                if (id == session) heard(block, began)
            }
        } finally {
            record.release()
        }
    }

    companion object {
        const val RATE = 48_000
        private const val NS = 1_000_000_000L
        private const val FULL_SCALE = 32_768.0 * 32_768.0

        /** In dB below the loudest that the microphone can measure. */
        fun level(block: ShortArray): Float {
            var sum = 0.0
            for (it in block) sum += it.toDouble() * it
            return (10 * log10(sum / block.size / FULL_SCALE + 1e-10)).toFloat()
        }

        /** Whether it was too loud for the microphone. */
        fun clipped(block: ShortArray) = block.count { it > 32_100 || it < -32_100 } > 3
    }
}
