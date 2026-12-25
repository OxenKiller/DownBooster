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
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** After an hour of listening with the booster on, reminds the user to give the ears a rest. Only if the user wants that. */
@SuppressLint("StaticFieldLeak") // Only the application context is kept.
object Rest {
    private const val EVERY_MS = 60_000L
    private const val LISTEN_MS = 60 * 60_000L
    /** Silence for this long counts as a rest. */
    private const val REST_MS = 10 * 60_000L
    private const val CHANNEL = "rest"
    private const val ID = 3

    private var context: Context? = null
    private val handler = Handler(Looper.getMainLooper())
    private var heard = 0L
    private var silent = 0L
    private var lookedAt = 0L
    private var running = false
    private val look = object : Runnable {
        override fun run() {
            val c = context ?: return
            val now = SystemClock.elapsedRealtime()
            val passed = now - lookedAt
            lookedAt = now
            if (passed < 2 * EVERY_MS && Booster.on && c.getSystemService(AudioManager::class.java).isMusicActive) {
                heard += passed
                silent = 0
            } else silent += passed // This also waits while the phone sleeps, when nothing plays.
            if (silent >= REST_MS) heard = 0
            if (heard >= LISTEN_MS) {
                heard = 0
                remind(c)
            }
            handler.postDelayed(this, EVERY_MS)
        }
    }
    private val listener = ::check

    /** Runs while the service does. */
    fun start(c: Context) {
        context = c.applicationContext
        Booster.listeners += listener
        check()
    }

    fun stop() {
        Booster.listeners -= listener
        context = null
        check()
    }

    private fun check() {
        // Whoever chose a time of their own gets that reminder, and not two of them.
        val wanted = context != null && Options.restReminder && RuleHabits.listenMinutes == 0
        if (wanted == running) return
        running = wanted
        handler.removeCallbacks(look)
        if (!wanted) return
        heard = 0
        silent = 0
        lookedAt = SystemClock.elapsedRealtime()
        handler.postDelayed(look, EVERY_MS)
    }

    private fun remind(c: Context) {
        val words = Language.wrap(c)
        val manager = c.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, words.say(R.string.rest_reminder), NotificationManager.IMPORTANCE_DEFAULT).apply { setSound(null, null) })
        manager.notify(ID, Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_boost)
            .setContentTitle(words.say(R.string.rest_title))
            .setContentText(words.say(R.string.rest_text))
            .setStyle(Notification.BigTextStyle().bigText(words.say(R.string.rest_text)))
            .setContentIntent(PendingIntent.getActivity(c, 0, Intent(c, HomeActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
            .setTimeoutAfter(REST_MS * 3)
            .build())
    }
}
