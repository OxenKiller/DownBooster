// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import org.json.JSONException
import org.json.JSONObject

/** Small things that the booster can do by itself while it is on, each switched on by the user. */
@SuppressLint("StaticFieldLeak") // Only the application context is kept.
object RuleHabits {
    var pauseInCalls by Saved.switch()
    var boostPerVolume by Saved.switch()
    /** Minutes of listening between two reminders, or 0. */
    var listenMinutes by Saved.number()
    /** What to do when nothing played for [idleMinutes]: 0 nothing, 1 remind, 2 turn off. */
    var idleAction by Saved.number()
    private var idleAfter by Saved.number()
    var idleMinutes: Int
        get() = idleAfter.takeIf { it > 0 } ?: 30
        set(value) { idleAfter = value }

    private const val BOOSTS = "boostByVolume"
    private const val CHANNEL = "reminders"
    private const val LISTEN_ID = 21
    private const val IDLE_ID = 22
    /** A pause as long as this lets the ears rest, so listening counts from the start again. */
    private const val REST_MS = 10 * 60_000L
    private const val STORE_AFTER_MS = 1000L
    private const val VOLUME_SETTLES_MS = 300L

    private lateinit var context: Context
    private val handler = Handler(Looper.getMainLooper())
    private val audio by lazy { context.getSystemService(AudioManager::class.java) }
    private var started = false

    fun start(c: Context) {
        context = c.applicationContext
        started = true
        boost = null
        quietSince = SystemClock.elapsedRealtime()
        settings = null
    }

    fun stop() {
        started = false
        watchCalls(false)
        watchVolume(false)
        handler.removeCallbacks(store)
        handler.removeCallbacks(recall)
        endListening()
        listened = 0
        idle.cancel()
        pausedForCall = false
        calling = false
    }

    private var watchingCalls = false
    private var watchingVolume = false

    private fun watchCalls(on: Boolean) {
        if (Build.VERSION.SDK_INT < 31 || on == watchingCalls) return
        watchingCalls = on
        val listener = modes as AudioManager.OnModeChangedListener
        if (on) audio.addOnModeChangedListener(context.mainExecutor, listener) else audio.removeOnModeChangedListener(listener)
    }

    private fun watchVolume(on: Boolean) {
        if (on == watchingVolume) return
        watchingVolume = on
        if (on) {
            context.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volumes)
            volume = mediaVolume
        } else {
            context.contentResolver.unregisterContentObserver(volumes)
            volumes.cancel()
        }
    }

    /** Whether anything here depends on what is playing. */
    val needsPlayers get() = listenMinutes > 0 || idleAction > 0 || pauseInCalls && Build.VERSION.SDK_INT < 31

    private var settings: List<Any>? = null

    /** Something changed in the booster or these settings. */
    fun look() {
        if (!started) return
        if (!Booster.on) {
            endListening()
            idle.cancel()
            pausedForCall = false
            settings = null
            boost = null // Starting at 0 dB again is not a choice.
            return
        }
        noteBoost()
        val now = listOf(pauseInCalls, boostPerVolume, listenMinutes, idleAction, idleMinutes)
        if (now == settings) return
        if (settings == null) quietSince = SystemClock.elapsedRealtime() // Just turned on.
        settings = now
        watchCalls(pauseInCalls)
        watchVolume(boostPerVolume)
        checkCall()
        heard(Rules.playing)
    }

    /** Called when something starts or stops playing. */
    fun heard(playing: Boolean) {
        if (!started || !Booster.on) return
        checkCall() // Before Android 12 there is no other way to notice, but calls interrupt music.
        if (playing) {
            idle.cancel()
            reminded = false
            if (playingSince == 0L) {
                if (SystemClock.elapsedRealtime() - quietSince >= REST_MS) listened = 0
                playingSince = SystemClock.elapsedRealtime()
            }
            if (listenMinutes > 0) listening.start(maxOf(1000L, listenMinutes * 60_000L - listenedNow()))
            else listening.cancel()
        } else {
            if (playingSince > 0) quietSince = SystemClock.elapsedRealtime()
            endListening()
            if (idleAction > 0 && !reminded) {
                idle.start(maxOf(1000L, quietSince + idleMinutes * 60_000L - SystemClock.elapsedRealtime()))
            } else idle.cancel()
        }
    }

    // Calls

    /** The booster is paused because of a call, not by the user. */
    var pausedForCall = false
        private set
    private var calling = false

    /** Kept as [Any] because the type is missing before Android 12. */
    private val modes: Any? = if (Build.VERSION.SDK_INT >= 31) AudioManager.OnModeChangedListener { checkCall() } else null

    private fun checkCall() {
        val now = pauseInCalls && audio.mode.let { it == AudioManager.MODE_IN_CALL || it == AudioManager.MODE_IN_COMMUNICATION }
        val began = now && !calling
        calling = now
        if (began && Booster.on && !Booster.bypassed) {
            pausedForCall = true
            Booster.compare(true)
            Rules.note { it.say(R.string.why_call) }
        } else if (pausedForCall && (!now || !Booster.bypassed)) { // Over, or the user wants to hear it anyway.
            pausedForCall = false
            Booster.resumeSlowly()
        }
    }

    // A boost for each media volume

    private val volumes = VolumeObserver(handler) { volumeChanged() }
    private var volume = 0
    /** The boost seen last, and where. */
    private var boost: Pair<String, Float>? = null
    private var wasBorrowed = false
    private var unstored = false
    private val mediaVolume get() = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
    private val applies get() = started && boostPerVolume && Booster.on && !Booster.borrowed && !Booster.bypassed && !RuleGuard.on

    /** Remembers what the user chooses, a moment later because dragging changes it many times. */
    private fun noteBoost() {
        val now = Booster.place to Booster.sound.boost
        val before = boost
        boost = now
        val returned = wasBorrowed && !Booster.borrowed // The end of a rule is not a choice.
        wasBorrowed = Booster.borrowed
        if (!applies || returned || before == null || before == now || before.first != now.first) return
        unstored = true
        handler.removeCallbacks(store)
        handler.postDelayed(store, STORE_AFTER_MS)
    }

    private val store = Runnable {
        unstored = false
        if (applies) save()
    }

    private fun save() {
        val all = boosts()
        val its = all.optJSONObject(Booster.place) ?: JSONObject().also { all.put(Booster.place, it) }
        its.put(mediaVolume.toString(), Booster.sound.boost.toDouble())
        Options.setText(BOOSTS, all.toString())
    }

    private fun boosts() = try {
        JSONObject(Options.text(BOOSTS) ?: "{}")
    } catch (e: JSONException) {
        JSONObject()
    }

    private fun volumeChanged() {
        val now = mediaVolume
        if (now == volume) return
        volume = now
        // Scenes and rules know what boost belongs to their volume.
        if (!applies || SceneVolumes.rising || unstored) return
        handler.removeCallbacks(recall)
        handler.postDelayed(recall, VOLUME_SETTLES_MS)
    }

    private val recall = Runnable {
        if (!applies || SceneVolumes.rising || unstored) return@Runnable
        val stored = boosts().optJSONObject(Booster.place)?.optDouble(mediaVolume.toString())?.toFloat()?.takeIf { it.isFinite() } ?: return@Runnable
        val new = minOf(stored, Booster.WARN_ABOVE_DB)
        if (new == Booster.sound.boost) return@Runnable
        boost = Booster.place to new // Not chosen by the user just now.
        Booster.blendTo(Booster.sound.copy(boost = new), borrow = false)
        Rules.note { it.say(R.string.why_volume) }
    }

    fun forgetBoosts() = Options.setText(BOOSTS, null)

    // Reminders

    private var listened = 0L
    private var playingSince = 0L
    private var quietSince = 0L
    private var reminded = false
    private val listening by lazy { Later(context, handler, ::remindOfListening) }
    private val idle by lazy { Later(context, handler, ::nothingPlayed) }

    private fun listenedNow() = listened + if (playingSince > 0) SystemClock.elapsedRealtime() - playingSince else 0

    private fun endListening() {
        listened = listenedNow()
        playingSince = 0
        listening.cancel()
    }

    private fun remindOfListening() {
        if (!Booster.on || listenMinutes == 0) return
        val softer = Booster.sound.shape.soften < Shape.SOFTEST && !RuleGuard.on
        remind(LISTEN_ID, R.string.listen_title, R.string.listen_text, listenMinutes, if (softer) R.string.listen_softer to BoosterService.SOFTER else null)
        listened = 0
        if (playingSince > 0) {
            playingSince = SystemClock.elapsedRealtime()
            listening.start(listenMinutes * 60_000L)
        }
    }

    /** High notes tire the ears first. From the reminder. */
    fun softer() {
        context.getSystemService(NotificationManager::class.java).cancel(LISTEN_ID)
        val sound = Booster.sound
        if (Booster.on && sound.shape.soften < Shape.SOFTEST) Booster.change(sound.copy(shape = sound.shape.copy(soften = sound.shape.soften + 1)))
    }

    private fun nothingPlayed() {
        if (!Booster.on || Rules.playing || audio.isMusicActive) return
        reminded = true
        when (idleAction) {
            1 -> remind(IDLE_ID, R.string.idle_title, R.string.idle_text, idleMinutes)
            2 -> {
                Rules.note { it.say(R.string.why_idle) }
                Booster.turnOff()
            }
        }
    }

    private fun remind(id: Int, title: Int, text: Int, minutes: Int, action: Pair<Int, String>? = null) {
        val words = Language.wrap(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, words.say(R.string.reminders), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 0, Intent(context, HomeActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(id, Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_boost)
            .setContentTitle(words.say(title)).setContentText(words.say(text, minutes))
            .setStyle(Notification.BigTextStyle().bigText(words.say(text, minutes)))
            .setContentIntent(open).setAutoCancel(true)
            .apply { if (action != null) addAction(Notification.Action.Builder(null, words.say(action.first), BoosterService.pending(context, action.second)).build()) }
            .build())
    }
}
