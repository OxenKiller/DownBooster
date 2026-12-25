// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Short sounds that the phone doesn't have itself. They follow the volume of key sounds and are silent when the phone is. */
enum class SillySound(private val seconds: Float) {
    /** A dry hinge: a tone that slides up, rough at the edges. */
    SQUEAK(0.09f) {
        override fun at(t: Float): Float {
            turned += (1300 + 9000 * t) / RATE
            return sin(2 * PI * turned).toFloat() * (0.6f + 0.4f * sin(2 * PI * 95 * t).toFloat()) * sin(PI * t / 0.09).toFloat()
        }
    },
    /** Many quick strokes that grow, and one at the end. */
    DRUMS(1.1f) {
        override fun at(t: Float): Float {
            val last = t > 0.9f
            val since = if (last) t - 0.9f else t % 0.045f
            val strength = if (last) 1f else 0.2f + 0.5f * t
            return strength * (Random.nextFloat() * 2 - 1) * exp(-since * if (last) 18f else 60f)
        }
    };

    protected var turned = 0.0
    protected abstract fun at(t: Float): Float

    private var track: AudioTrack? = null

    /** Main thread only. */
    fun play(c: Context) {
        if (c.getSystemService(AudioManager::class.java).ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        try {
            val its = track ?: made().also { track = it }
            its.stop()
            its.reloadStaticData()
            its.play()
        } catch (e: IllegalStateException) { // Only a joke, so it isn't worth a message.
            Log.w("OpenBooster", "No $name", e)
            track?.release()
            track = null
        } catch (e: UnsupportedOperationException) {
            Log.w("OpenBooster", "No $name", e)
        }
    }

    private fun made(): AudioTrack {
        turned = 0.0
        val samples = ShortArray((RATE * seconds).toInt()) { (at(it / RATE.toFloat()).coerceIn(-1f, 1f) * QUIET * Short.MAX_VALUE).toInt().toShort() }
        return AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 2)
            .build().also { it.write(samples, 0, samples.size) }
    }

    private companion object {
        const val RATE = 22_050
        /** The booster can make them louder. */
        const val QUIET = 0.1f
    }
}
