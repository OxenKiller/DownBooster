// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlin.concurrent.thread

/** A sound that [SoundOut] can play. */
fun interface Wave {
    /** How long it takes to fade in. */
    val fadeInMs: Int get() = 40

    /**
     * Fills [out], which is silent, with left and right samples in turn, from -1 to 1. Returns false at the
     * end, where it must be silent already. Not on the main thread.
     */
    fun fill(out: FloatArray): Boolean
}

/**
 * Plays every sound that the app makes itself, one at a time. Each fades in and out, so that nothing clicks.
 * It ends when another app takes over or headphones are pulled out. Main thread only.
 *
 * [onEnd] runs once it is really silent, and gets whether that was because something failed.
 */
class SoundOut(context: Context, private val rate: Int = RATE, content: Int = AudioAttributes.CONTENT_TYPE_MUSIC, private val onEnd: (Boolean) -> Unit = {}) {
    private class Run(@Volatile var wanted: Wave?, val quick: Boolean, val device: AudioDeviceInfo?) {
        /** Too late for another sound. Changes, like [wanted], only while locked. */
        var closed = false
    }

    private val context = context.applicationContext
    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(content).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(attributes).setOnAudioFocusChangeListener { if (it < 0 && it != AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) stop() }.build()
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) = stop()
    }
    private var run: Run? = null
    /** Something can still be heard, or is about to be. */
    val active get() = run != null
    /** Other apps should stay quiet, even while nothing plays. */
    private var held = false

    /** Sound waiting in Android's queue ahead of what [Wave.fill] is asked for, in nanoseconds. */
    @Volatile var queuedNs = 0L
        private set
    /** Where the sound really goes, once it plays. */
    @Volatile var routed: AudioDeviceInfo? = null
        private set

    /** Pauses other apps' sound. Returns false during a call, for example. */
    fun quietOthers(): Boolean {
        held = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return held
    }

    /**
     * Plays [wave] instead of whatever this played before. Returns false when the phone doesn't allow it now.
     * [quick] answers faster, but Android may leave out effects. [device] is where to play instead of the usual output.
     */
    fun play(wave: Wave, quick: Boolean = false, device: AudioDeviceInfo? = null): Boolean {
        Comfort.wake()
        if (!quietOthers()) return false
        val old = run
        if (old != null) synchronized(old) {
            val same = !old.closed && old.quick == quick && old.device?.id == device?.id
            old.wanted = if (same) wave else null
            if (same) return true
        } else {
            context.registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        }
        val new = Run(wave, quick, device)
        run = new
        thread(name = "sound") {
            val failed = work(new)
            handler.post { finished(new, failed) }
        }
        return true
    }

    /** Fades out. Also lets other apps continue. */
    fun stop() {
        held = false
        val now = run ?: return audio.abandonAudioFocusRequest(focus).let {}
        synchronized(now) { now.wanted = null }
    }

    private fun finished(which: Run, failed: Boolean) {
        if (which !== run) return // Another sound has started since.
        run = null
        context.unregisterReceiver(unplugged)
        Booster.testSoundPlaying(0)
        onEnd(failed)
        if (run == null && !held) audio.abandonAudioFocusRequest(focus)
    }

    /** Returns whether it failed. */
    private fun work(run: Run): Boolean {
        var track: AudioTrack? = null
        try {
            val format = AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
            val least = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
            track = AudioTrack.Builder().setAudioAttributes(attributes).setAudioFormat(format)
                .setBufferSizeInBytes(if (run.quick) maxOf(least, FRAME) else maxOf(least, rate / 5 * FRAME))
                // Power saving takes the same path as music players, which is where effects are applied.
                .setPerformanceMode(if (run.quick) AudioTrack.PERFORMANCE_MODE_LOW_LATENCY else AudioTrack.PERFORMANCE_MODE_POWER_SAVING)
                .build()
            check(track.state == AudioTrack.STATE_INITIALIZED) { "No audio track" }
            if (run.device != null) check(track.setPreferredDevice(run.device)) { "Output refused" }
            Booster.testSoundPlaying(track.audioSessionId)
            queuedNs = track.bufferSizeInFrames * 1_000_000_000L / rate
            track.play()
            playAll(run, track)
            track.stop() // Lets the rest play out.
            Thread.sleep(queuedNs / 1_000_000 + 250)
            return false
        } catch (e: RuntimeException) {
            Log.w("OpenBooster", "Sound failed", e)
            return true
        } finally {
            synchronized(run) { run.closed = true }
            track?.release()
        }
    }

    private fun playAll(run: Run, track: AudioTrack) {
        val block = FloatArray(rate / 100 * 2)
        var wave: Wave? = null
        var over = false
        var blocks = 0
        /** From 0 to 1. */
        var faded = 0f
        while (true) {
            if (wave == null || over || faded == 0f) {
                val next = synchronized(run) {
                    if (over && run.wanted === wave) run.wanted = null
                    run.closed = run.wanted == null
                    run.wanted
                } ?: return
                if (next !== wave) faded = 0f
                wave = next
            }
            val stay = run.wanted === wave
            block.fill(0f)
            over = !wave.fill(block)
            val step = if (stay) 1000f / (maxOf(1, wave.fadeInMs) * rate) else -1000f / (FADE_OUT_MS * rate)
            for (i in block.indices step 2) {
                faded = (faded + step).coerceIn(0f, 1f)
                val gain = faded * faded * (3 - 2 * faded)
                block[i] *= gain
                block[i + 1] *= gain
            }
            var at = 0
            while (at < block.size) {
                val count = track.write(block, at, block.size - at, AudioTrack.WRITE_BLOCKING)
                check(count > 0) { "Playback error $count" }
                at += count
            }
            if (blocks++ % 50 == 0) routed = track.routedDevice // Asks Android, so not every time.
        }
    }

    companion object {
        const val RATE = 48_000
        /** Bytes of one left and one right sample. */
        private const val FRAME = 8
        private const val FADE_OUT_MS = 40
    }
}
