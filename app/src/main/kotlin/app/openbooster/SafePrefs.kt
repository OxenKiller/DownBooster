// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.content.SharedPreferences
import java.io.File

/**
 * Saved settings, which can also come from a file that somebody else made. A setting of the wrong type counts
 * as not set, and a number out of its range as the nearest possible one. Android would throw instead, and again at
 * every start, so that the app could never be opened.
 */
class SafePrefs(private val real: SharedPreferences) : SharedPreferences by real {
    override fun getInt(key: String?, default: Int) = typed(default) { Backup.limited(key, real.getInt(key, default)) }
    override fun getLong(key: String?, default: Long) = typed(default) { real.getLong(key, default) }
    override fun getFloat(key: String?, default: Float) = typed(default) { real.getFloat(key, default) }
    override fun getBoolean(key: String?, default: Boolean) = typed(default) { real.getBoolean(key, default) }
    override fun getString(key: String?, default: String?): String? = typed(default) { real.getString(key, default) }

    private inline fun <T> typed(default: T, read: () -> T) = try {
        read()
    } catch (e: ClassCastException) {
        default
    }
}

/** The user's own settings, even during a safe start, when the app uses others. */
fun Context.saved(name: String): SharedPreferences = (applicationContext as App).saved(name)

/** The names of all files with the user's settings. By looking for them, so that none added later is ever forgotten. */
fun savedFiles(c: Context) = File(c.dataDir, "shared_prefs").list().orEmpty()
    .filter { it.endsWith(".xml") && !it.startsWith(SafeStart.PREFIX) }.map { it.removeSuffix(".xml") }
