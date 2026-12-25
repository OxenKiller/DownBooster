// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.ComponentName
import android.content.Context
import android.app.NotificationManager
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.service.notification.NotificationListenerService

/**
 * Empty on purpose. Android tells how far a song is only to apps with access to notifications, so the app needs
 * something to give that access to. From Android 12 on, the manifest says that no notifications are wanted.
 */
class SongAccess : NotificationListenerService()

/** How long the song that is playing goes on, for a sleep timer that lets it finish. */
object SongEnd {
    private fun access(c: Context) = ComponentName(c, SongAccess::class.java)

    fun allowed(c: Context) = c.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(access(c))

    /** In milliseconds, or null when nothing plays, or it has no end, like radio. */
    fun left(c: Context): Long? = try {
        c.getSystemService(MediaSessionManager::class.java).getActiveSessions(access(c)).firstNotNullOfOrNull { player ->
            val state = player.playbackState?.takeIf { it.state == PlaybackState.STATE_PLAYING } ?: return@firstNotNullOfOrNull null
            val length = player.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0 } ?: return@firstNotNullOfOrNull null
            val speed = state.playbackSpeed.takeIf { it > 0 } ?: 1f
            val at = state.position + (SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * speed
            ((length - at) / speed).toLong().takeIf { it > 0 }
        }
    } catch (e: SecurityException) { // The access was taken away.
        null
    }
}
