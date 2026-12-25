// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context

/** Which apps came to the front since the last look. Needs usage access. */
class OpenedApps(context: Context, private val lookBackMs: Long) {
    private val usage = context.getSystemService(UsageStatsManager::class.java)
    private var since = 0L

    /** Forgets when the last look was, so that the next one goes back as far as allowed. */
    fun restart() { since = 0 }

    /** Calls [opened] with each app in turn, the newest last. */
    fun read(opened: (String) -> Unit) {
        val now = System.currentTimeMillis()
        val events = usage.queryEvents(maxOf(since, now - lookBackMs), now) ?: return
        since = now - OVERLAP_MS
        val event = UsageEvents.Event()
        while (events.getNextEvent(event)) if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) opened(event.packageName)
    }

    private companion object {
        /** Events can arrive a little late. */
        const val OVERLAP_MS = 3000L
    }
}
