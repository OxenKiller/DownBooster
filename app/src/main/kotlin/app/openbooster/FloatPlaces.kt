// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.PowerManager

/** Where the floating button belongs: one place for all, or one for each app if the user wants that and gave usage access. */
class FloatPlaces(private val context: Context, private val prefs: SharedPreferences, private val handler: Handler, private val onMove: () -> Unit) {
    private val usage = context.getSystemService(UsageStatsManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    /** The app on the screen, as far as it is known. */
    private var app: String? = null
    private var since = System.currentTimeMillis() - LOOK_BACK_MS

    private val look = object : Runnable {
        override fun run() {
            if (!Controls.floatPerApp || !FrontApp.allowed(context)) return forget()
            if (power.isInteractive) read()
            handler.postDelayed(this, EVERY_MS)
        }
    }

    val x get() = saved("x", 0)
    val y get() = saved("y", 400)

    private fun saved(key: String, default: Int) = prefs.getInt(key, default).let { all -> app?.let { prefs.getInt("$key.$it", all) } ?: all }

    fun save(x: Int, y: Int) {
        val end = app?.let { ".$it" }.orEmpty()
        prefs.edit().putInt("x$end", x).putInt("y$end", y).apply()
    }

    /** Call when the button appears and when the settings may have changed. */
    fun start() {
        handler.removeCallbacks(look)
        look.run()
    }

    fun stop() = handler.removeCallbacks(look)

    private fun forget() {
        if (app == null) return
        app = null
        onMove()
    }

    private fun read() {
        val now = System.currentTimeMillis()
        val events = usage.queryEvents(maxOf(since, now - LOOK_BACK_MS), now) ?: return
        since = now - OVERLAP_MS // Events can arrive a little late.
        var new = app
        val event = UsageEvents.Event()
        while (events.getNextEvent(event)) {
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED && event.packageName != context.packageName) new = event.packageName
        }
        if (new == app) return
        app = new
        onMove()
    }

    private companion object {
        const val EVERY_MS = 1500L
        const val LOOK_BACK_MS = 2 * 3_600_000L
        const val OVERLAP_MS = 3000L
    }
}
