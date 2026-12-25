// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process

/** Which app is on the screen, for boosting apps that hide their audio session. Needs "usage access". */
class FrontApp(private val context: Context, private val onChange: () -> Unit) {
    /** Stays the same on the home screen, since the app usually plays on in the background. */
    var app: String? = null
        private set

    /** The app on the screen right now, including home screens and ourselves; null when unknown. */
    var onScreen: String? = null
        private set

    private val handler = Handler(Looper.getMainLooper())
    private val usage = context.getSystemService(UsageStatsManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private var started = false
    private var since = 0L
    private var homes = emptySet<String>()

    private val look = object : Runnable {
        override fun run() {
            // Every app can be boosted by itself then. The volume keys look when they need to know.
            if (AppSessions.seesAll(context)) return
            // Nothing can change with the screen off, and nothing matters in silence.
            val screenOn = power.isInteractive
            if (screenOn && audio.isMusicActive) read()
            handler.postDelayed(this, if (screenOn) EVERY_MS else WITH_SCREEN_OFF_MS)
        }
    }

    fun start() {
        if (started || !allowed(context)) return
        started = true
        prepare()
        handler.post(look)
    }

    private fun prepare() {
        since = System.currentTimeMillis() - LOOK_BACK_MS
        homes = context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }.toSet()
    }

    fun stop() {
        started = false
        app = null
        onScreen = null
        handler.removeCallbacks(look)
    }

    /** Looks at once instead of at the next turn. */
    fun lookNow() {
        if (started) read()
    }

    /** Looks once, for [Rules], which don't need this to keep looking. Null without usage access. */
    fun ask(): String? {
        if (!allowed(context)) return null
        if (since == 0L) prepare()
        read()
        return app
    }

    private fun read() {
        val now = System.currentTimeMillis()
        val events = usage.queryEvents(maxOf(since, now - LOOK_BACK_MS), now) ?: return
        since = now - OVERLAP_MS // Events can arrive a little late.
        var new = app
        val event = UsageEvents.Event()
        while (events.getNextEvent(event)) {
            if (event.eventType != UsageEvents.Event.ACTIVITY_RESUMED) continue
            onScreen = event.packageName
            if (counts(event.packageName)) new = event.packageName
        }
        if (new == app) return
        app = new
        onChange()
    }

    private fun counts(app: String) = app != context.packageName && app !in homes &&
        context.packageManager.getLaunchIntentForPackage(app) != null

    companion object {
        private const val EVERY_MS = 1000L
        private const val WITH_SCREEN_OFF_MS = 3000L
        private const val LOOK_BACK_MS = 6 * 3_600_000L
        private const val OVERLAP_MS = 3000L

        @Suppress("DEPRECATION") // The replacement needs Android 10.
        fun allowed(c: Context): Boolean {
            val mode = c.getSystemService(AppOpsManager::class.java)
                .checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
            return mode == AppOpsManager.MODE_ALLOWED || (mode == AppOpsManager.MODE_DEFAULT &&
                c.checkSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED)
        }
    }
}
