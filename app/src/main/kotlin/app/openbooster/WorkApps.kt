// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.os.Process
import android.util.Log

/**
 * The apps of a work profile. Android keeps them apart from the others, so they have names of their own here:
 * [MARK] and the package. What they play can only be told apart when the app sees every app's sound.
 */
object WorkApps {
    private const val MARK = "work:"

    /** By name. Read again when an unknown app turns up. */
    @Volatile private var known = emptyMap<String, LauncherActivityInfo>()

    fun isWork(app: String) = app.startsWith(MARK)

    /** Slow, so call it off the main thread. */
    fun read(c: Context): Set<String> {
        val launcher = c.getSystemService(LauncherApps::class.java)
        known = try {
            launcher.profiles.filter { it != Process.myUserHandle() }
                .flatMap { launcher.getActivityList(null, it) }.associateBy { MARK + it.applicationInfo.packageName }
        } catch (e: RuntimeException) { // The profile is locked, being removed or none of our business.
            Log.w("OpenBooster", "No work apps", e)
            emptyMap()
        }
        return known.keys
    }

    /** The app that runs as [uid], or null. Not on the main thread. */
    fun of(c: Context, uid: Int): String? {
        fun find() = known.entries.find { it.value.applicationInfo.uid == uid }?.key
        return find() ?: run {
            read(c)
            find()
        }
    }

    /** Named and marked the way this phone does it. */
    fun name(c: Context, app: String) = known[app]?.let { c.packageManager.getUserBadgedLabel(it.label, it.user).toString() }

    fun icon(app: String) = known[app]?.getBadgedIcon(0)
}
