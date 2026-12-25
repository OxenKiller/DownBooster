// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.IOException
import java.util.Date

/** Remembers crashes on this phone, so the user can choose to report them. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        SafeStart.look(this)
        val system = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                SafeStart.crashed(this)
                Crashes.add(this, error)
            } catch (e: Exception) {
                // Nothing more can be done while crashing.
            }
            system?.uncaughtException(thread, error)
        }
    }

    override fun getSharedPreferences(name: String, mode: Int) = SafePrefs(super.getSharedPreferences(SafeStart.file(name), mode))

    fun saved(name: String) = SafePrefs(super.getSharedPreferences(name, Context.MODE_PRIVATE))
}

/** The last few crashes. They stay on the phone until the user shares or deletes them. */
object Crashes {
    private const val KEPT = 5
    private const val LONGEST = 2500
    private const val BETWEEN = "\n\n----------\n\n"

    private fun file(c: Context) = File(c.filesDir, "crashes.txt")

    fun add(c: Context, error: Throwable) {
        val new = "${Date()}\n${error.stackTraceToString()}".take(LONGEST)
        file(c).writeText((listOf(new) + all(c)).take(KEPT).joinToString(BETWEEN))
    }

    /** The newest first. */
    fun all(c: Context): List<String> = try {
        file(c).readText().split(BETWEEN).filter { it.isNotBlank() }
    } catch (e: IOException) { // None yet.
        emptyList()
    }

    fun delete(c: Context) = file(c).delete()
}

/**
 * After two crashes shortly after starting, the app starts as if newly installed, because one of the settings may
 * be the reason. The user's settings stay as they are, unused, until the user decides.
 */
object SafeStart {
    const val PREFIX = "safe_"
    private const val CRASHES = 2
    private const val SOON_MS = 60_000L

    var active = false
        private set
    private var told = false
    private val startedAt = SystemClock.elapsedRealtime()

    private fun counter(c: Context) = File(c.filesDir, "early-crashes")

    private fun count(c: Context) = try {
        counter(c).readText().toIntOrNull() ?: 0
    } catch (e: IOException) {
        0
    }

    /** Call before any setting is read. */
    fun look(c: Context) {
        if (!counter(c).exists()) return
        active = count(c) >= CRASHES
        if (active) {
            File(c.dataDir, "shared_prefs").list().orEmpty().filter { it.startsWith(PREFIX) }
                .forEach { c.deleteSharedPreferences(it.removeSuffix(".xml")) }
            // Two crashes must not open the child lock.
            val own = c.saved("options")
            c.getSharedPreferences("options", Context.MODE_PRIVATE).edit()
                .apply { RuleGuard.KEYS.forEach { key -> own.getString(key, null)?.let { putString(key, it) } } }.apply()
        } else Handler(Looper.getMainLooper()).postDelayed({ counter(c).delete() }, SOON_MS)
    }

    fun crashed(c: Context) {
        if (SystemClock.elapsedRealtime() - startedAt < SOON_MS) counter(c).writeText("${count(c) + 1}")
    }

    /** Which file really holds the settings [name]. */
    fun file(name: String) = if (active && name != Safety.FILE) PREFIX + name else name

    /** True once each time that the app starts this way. */
    fun shouldTell() = (active && !told).also { told = told || it }

    fun forget(c: Context) {
        if (counter(c).exists() && !counter(c).delete()) Log.w("OpenBooster", "Can't end the safe start")
    }

    /** Starts again with the user's settings. */
    fun leave(screen: Activity) {
        val c = Reset.stop(screen)
        forget(c)
        Reset.restart(screen)
    }
}
