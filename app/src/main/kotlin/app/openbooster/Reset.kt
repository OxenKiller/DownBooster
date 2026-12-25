// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.app.Activity
import android.app.LocaleManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.LocaleList
import kotlin.system.exitProcess

/** Makes the app as good as newly installed, without having to delete and download it again. */
object Reset {
    /** Deletes everything that the app saved, and starts the app again in a new process. */
    @SuppressLint("ApplySharedPref") // Must be on the storage before the process ends.
    fun now(screen: Activity) {
        val c = stop(screen)
        RuleCommands.allow(c, false) // Android remembers by itself that other apps may send commands.
        for (name in savedFiles(c)) c.saved(name).run {
            val keep = if (name == "options") Options.KEPT_BY_RESET else emptyList()
            edit().apply { all.keys.filter { it !in keep }.forEach(::remove) }.commit()
        }
        listOf(c.filesDir, c.cacheDir, c.codeCacheDir).forEach { folder -> folder.listFiles().orEmpty().forEach { it.deleteRecursively() } }
        if (AppIcon.chosen(c) != AppIcon.BARS) AppIcon.choose(c, AppIcon.BARS)
        BoosterWidget.refresh(c)
        if (Build.VERSION.SDK_INT >= 33) c.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.getEmptyLocaleList()
        restart(screen)
    }

    /** Puts back what reaches beyond this app. Afterwards nothing would remember it. */
    fun stop(screen: Activity): Context {
        val c = screen.applicationContext
        Booster.turnOff(atOnce = true)
        Manner.putBack()
        KeptAlive.running(c, false)
        c.stopService(Intent(c, BoosterService::class.java)) // Or Android would start it again, and so the booster.
        c.getSystemService(NotificationManager::class.java).cancelAll()
        return c
    }

    /** Starts the app in a new process. Nothing may run in between, as it could save something again. */
    fun restart(screen: Activity) {
        screen.startActivity(Intent.makeRestartActivityTask(ComponentName(screen, HomeActivity::class.java)))
        exitProcess(0)
    }
}
