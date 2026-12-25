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
import java.io.File
import kotlin.system.exitProcess

/** Makes the app as good as newly installed, without having to delete and download it again. */
object Reset {
    /** Deletes everything that the app saved, does [then], and starts the app again in a new process. */
    @SuppressLint("ApplySharedPref") // Must be on the storage before the process ends.
    fun now(screen: Activity, then: (Context) -> Unit = {}) {
        val c = screen.applicationContext
        // First put back what reaches beyond this app. Afterwards nothing would remember it.
        Booster.turnOff(atOnce = true)
        Manner.putBack()
        c.stopService(Intent(c, BoosterService::class.java)) // Or Android would start it again, and so the booster.
        c.getSystemService(NotificationManager::class.java).cancelAll()

        val keep = Options.KEPT_BY_RESET.associateWith(Options::text)
        // By looking for them, so that none added later is ever forgotten.
        File(c.dataDir, "shared_prefs").list().orEmpty().filter { it.endsWith(".xml") }.forEach {
            c.getSharedPreferences(it.removeSuffix(".xml"), Context.MODE_PRIVATE).edit().clear().commit()
        }
        c.getSharedPreferences("options", Context.MODE_PRIVATE).edit().apply {
            keep.forEach { (key, value) -> if (value != null) putString(key, value) }
        }.commit()
        listOf(c.filesDir, c.cacheDir, c.codeCacheDir).forEach { folder -> folder.listFiles().orEmpty().forEach { it.deleteRecursively() } }
        if (AppIcon.chosen(c) != AppIcon.BARS) AppIcon.choose(c, AppIcon.BARS)
        then(c)
        BoosterWidget.refresh(c)
        if (Build.VERSION.SDK_INT >= 33) c.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.getEmptyLocaleList()

        // Nothing may run in between, as it could save something again.
        screen.startActivity(Intent.makeRestartActivityTask(ComponentName(c, HomeActivity::class.java)))
        exitProcess(0)
    }
}
