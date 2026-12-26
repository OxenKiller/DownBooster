// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings

/**
 * What changes the sound by itself over time: a boost that rises slowly, a rest for the ears, and fuller bass
 * at a low volume. It only ever lowers the chosen boost. Main thread only.
 */
@SuppressLint("StaticFieldLeak") // Only the application context is kept.
object Comfort {
    /** Choices for [restAfter], in minutes. */
    val REST_AFTER = listOf(0, 30, 45, 60, 90, 120)

    private const val RISE_DB_PER_S = 2f
    private const val STEP_MS = 100L
    private const val MINUTE_MS = 60_000L
    /** Every minute while the ears rest, and back again once they had [BREAK_MINUTES] of silence. */
    private const val REST_DB = 0.5f
    private const val BACK_DB = 1f
    private const val BREAK_MINUTES = 10
    /** Longer than the pause between two songs often is. */
    private const val IDLE_MS = 2000L

    /** The part of the full volume where the ear starts to miss bass, and where it misses most. */
    private const val LOW_FROM = 0.6f
    private const val LOW_TO = 0.1f

    private lateinit var context: Context
    private val audio by lazy { context.getSystemService(AudioManager::class.java) }
    private val handler = Handler(Looper.getMainLooper())
    private val volume = VolumeObserver(handler) { if (filled() != fill || takenAway() != taken) Booster.reapply() }
    private var watching = false

    /** What the phone's volume takes away now. Nothing while nobody needs to know. */
    var taken = Volume()
        private set

    var slowRise: Boolean
        get() = Options.text("slowRise") != null
        set(on) {
            if (Booster.on && level < chosen) returning = true // Doesn't jump up when switched off on the way.
            Options.setText("slowRise", if (on) "on" else null)
        }

    var fuller: Boolean
        get() = Options.text("fuller") != null
        set(on) {
            Options.setText("fuller", if (on) "on" else null)
            Booster.reapply()
        }

    /** Lifts soft sounds at a low volume, while there is a boost. */
    var clearer: Boolean
        get() = Options.text("clearer") == null
        set(on) {
            Options.setText("clearer", if (on) null else "off")
            Booster.reapply()
        }

    /** Minutes of listening with boost until the ears get a rest, or 0 for never. */
    var restAfter: Int
        get() = Options.text("restAfter")?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        set(minutes) = Options.setText("restAfter", if (minutes > 0) minutes.toString() else null)

    /** The boost that is really heard, before the sleep timer. */
    var level = 0f
        private set
    private var steppedAt = 0L
    private var rested = 0f
    /** Rising back after a rest, which must be slow whatever the user chose. */
    private var returning = false
    private var listened = 0
    private var silent = 0
    private var minuteAt = 0L
    private var chosen = 0f
    private var place: String? = null
    private var fill = 0

    fun init(c: Context) {
        context = c
        Booster.listeners += ::look
    }

    /** Nothing has played for a moment, so with [slowRise] the next sound starts without boost. */
    private var idle = false
    private val fallIdle = object : Runnable {
        override fun run() {
            if (audio.isMusicActive) handler.postDelayed(this, IDLE_MS) // Android can take a moment to notice.
            else {
                idle = true
                Booster.reapply()
            }
        }
    }
    private val players = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) = heardPlayers(configs.orEmpty().isNotEmpty())
    }
    private var following = false

    private fun heardPlayers(any: Boolean) {
        handler.removeCallbacks(fallIdle)
        if (!any) handler.postDelayed(fallIdle, IDLE_MS)
        else if (idle) {
            idle = false
            steppedAt = SystemClock.elapsedRealtime()
            Booster.reapply()
        }
    }

    /** For sounds of this app that are measured, which must have the whole boost at once. */
    fun wake() {
        handler.removeCallbacks(fallIdle)
        if (!idle) return
        idle = false
        level = chosen
        Booster.reapply()
    }

    private fun follow(on: Boolean) {
        if (on == following) return
        following = on
        if (on) {
            audio.registerAudioPlaybackCallback(players, handler)
            heardPlayers(audio.activePlaybackConfigurations.isNotEmpty())
        } else {
            audio.unregisterAudioPlaybackCallback(players)
            handler.removeCallbacks(fallIdle)
            idle = false
        }
    }

    private var rising = false
    private val step = Runnable {
        rising = false
        Booster.reapply()
    }
    private val minute = object : Runnable {
        override fun run() {
            handler.postDelayed(this, MINUTE_MS)
            countMinute()
        }
    }

    /** [sound] as it should be heard at this moment. */
    fun adjust(sound: Sound): Sound {
        val now = SystemClock.elapsedRealtime()
        val here = Booster.place
        if (here != place) {
            place = here
            level = 0f // Another device can be much louder.
            rested = 0f
            returning = false
        } else if (sound.boost != chosen) {
            // Turning it down must never make it louder, but turning it up means that the rest is unwanted.
            if (sound.boost < chosen) rested = if (rested > 0) maxOf(0f, sound.boost - level) else 0f
            else {
                returning = returning || rested > 0
                rested = 0f
                listened = 0
            }
        }
        chosen = sound.boost
        val target = if (idle) 0f else maxOf(0f, sound.boost - rested)
        if (target > level && (slowRise || returning)) {
            level = minOf(target, level + RISE_DB_PER_S * (now - steppedAt).coerceIn(0, 3 * STEP_MS) / 1000)
        } else level = target
        if (level == target) returning = false
        steppedAt = now
        handler.removeCallbacks(step)
        rising = false
        rise()
        fill = filled()
        taken = takenAway()
        return if (level == sound.boost && fill == 0) sound else sound.copy(boost = level, shape = sound.shape.copy(fill = fill))
    }

    private fun rise() {
        if (rising || idle || level >= maxOf(0f, chosen - rested)) return
        rising = true
        handler.postDelayed(step, STEP_MS)
    }

    private val needsVolume get() = Booster.sound.run { inUse.leveling != Leveling.OFF || clearer && boost > 0 }

    private fun takenAway(): Volume {
        if (!needsVolume || audio.isVolumeFixed) return Volume()
        return Volume(audio.mediaDb().coerceIn(-60f, 0f), Booster.output == Output.BLUETOOTH, clearer && !RuleGuard.child)
    }

    private fun filled(): Int {
        if (!fuller || RuleGuard.child) return 0
        val part = audio.getStreamVolume(AudioManager.STREAM_MUSIC) / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat()
        return Math.round((LOW_FROM - part) / (LOW_FROM - LOW_TO) * 10).coerceIn(0, 10)
    }

    /** Called after every change of the booster. Must not cause one itself. */
    private fun look() {
        val watch = Booster.on && (fuller || needsVolume)
        if (watch != watching) {
            watching = watch
            if (watch) context.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volume)
            else {
                context.contentResolver.unregisterContentObserver(volume)
                volume.cancel()
            }
        }
        follow(Booster.on && slowRise)
        if (!Booster.on) {
            handler.removeCallbacks(step)
            rising = false
            level = 0f
            rested = 0f
            listened = 0
            silent = 0
            returning = false
        } else if (!Booster.bypassed) {
            rise() // It waited while the original was heard.
            if (filled() != fill || takenAway() != taken) Booster.reapply()
        }
        val count = Booster.on && (restAfter > 0 || rested > 0)
        if (count == (minuteAt > 0)) return
        handler.removeCallbacks(minute)
        minuteAt = if (count) SystemClock.elapsedRealtime() else 0
        listened = 0
        if (count) handler.postDelayed(minute, MINUTE_MS)
    }

    private fun countMinute() {
        val now = SystemClock.elapsedRealtime()
        // Messages pause while the phone sleeps, which it only does in silence.
        val passed = ((now - minuteAt + MINUTE_MS / 2) / MINUTE_MS).toInt().coerceAtLeast(1)
        minuteAt = now
        val before = rested
        val hearing = audio.isMusicActive && !Booster.bypassed && Booster.sound.boost > 0
        if (hearing) {
            silent = 0
            listened++
        } else {
            silent += passed
            if (silent >= BREAK_MINUTES) listened = 0
        }
        rested = when {
            restAfter == 0 || listened <= restAfter -> maxOf(0f, rested - BACK_DB * passed)
            hearing -> minOf(Booster.sound.boost, rested + REST_DB)
            else -> rested
        }
        if (rested == before) return
        if (rested < before) returning = true
        Booster.reapply()
        Booster.refresh() // For the screens that show it.
    }

    /** Something to show while the boost is lower than chosen, or null. */
    fun resting() = level.takeIf { Booster.on && rested > 0 }
}
