// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.util.Log
import java.io.IOException

/** What the app has to remember about itself and this phone. Never part of a backup. */
object Safety {
    const val FILE = "safety"
    private const val VERSION = "version"
    private const val PHONE = "phone"
    private const val NEWS = "news"
    private const val WORKED = "worked"

    /** Things to tell the user once. The names are saved, so keep them. */
    enum class News { FIRST_START, WHATS_NEW, PHONE_UPDATED, COPY_FAILED }

    private lateinit var prefs: SharedPreferences

    /** Call before any setting is read or changed. Does something only after an update of the app or of Android. */
    fun start(c: Context) {
        prefs = c.saved(FILE)
        if (SafeStart.active) return
        val version = c.packageManager.getPackageInfo(c.packageName, 0).longVersionCode.toInt()
        val phone = "${Build.VERSION.SDK_INT} ${Build.VERSION.INCREMENTAL}"
        val before = prefs.getInt(VERSION, 0)
        val phoneBefore = prefs.getString(PHONE, null)
        if (version == before && phone == phoneBefore) return

        val news = mutableSetOf<News>()
        val used = c.saved("booster").all.isNotEmpty() || (c.saved("options").all.keys - Options.KEPT_BY_RESET.toSet()).isNotEmpty()
        if (version != before && used) {
            try {
                Copies.make(c, Copies.Why.UPDATE)
            } catch (e: IOException) {
                Log.w("OpenBooster", "No copy of the settings", e)
                news += News.COPY_FAILED
            }
            if (before < c.resources.getInteger(R.integer.whats_new_version)) news += News.WHATS_NEW
        }
        if (before == 0 && !used) news += News.FIRST_START
        if (phoneBefore != null && phone != phoneBefore) {
            news += News.PHONE_UPDATED
            c.saved("booster").edit().remove(Booster.CONFIRMED).apply() // Asks again whether the boost can be heard.
        }
        prefs.edit().putInt(VERSION, version).putString(PHONE, phone).putString(NEWS, (waiting + news).joinToString(",") { it.name }).apply()
    }

    private val waiting: Set<News>
        get() = prefs.getString(NEWS, null)?.split(",").orEmpty().mapNotNull { name -> News.entries.find { it.name == name } }.toSet()

    /** The next thing to tell, or null. Counts as told from then on. */
    fun next(): News? {
        val news = News.entries.firstOrNull { it in waiting } ?: return null
        prefs.edit().putString(NEWS, (waiting - news).joinToString(",") { it.name }).apply()
        return news
    }

    /** True the first time for this [key]. */
    fun once(key: String): Boolean {
        if (prefs.getBoolean(key, false)) return false
        prefs.edit().putBoolean(key, true).apply()
        return true
    }

    /** The boost method that the user or the sound test last found to work on this phone. */
    var workedMethod: Engine?
        get() = Engine.entries.find { it.name == prefs.getString(WORKED, null) }
        private set(value) = prefs.edit().putString(WORKED, value?.name).apply()

    /** The method in use can be heard. */
    fun methodWorks() {
        val now = Booster.activeEngine
        if (now != null && now != workedMethod) workedMethod = now
    }

    /** A method that worked before, when another one is in use now. */
    val betterMethod get() = workedMethod?.takeIf { Booster.activeEngine != null && it != Booster.activeEngine }
}
