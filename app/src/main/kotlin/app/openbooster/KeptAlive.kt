// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log

/**
 * Many phone makers close apps that run in the background, whatever Android promises. The boost is
 * gone then, and it looks as if this app were broken. So notice it, and lead to the maker's own setting.
 */
object KeptAlive {
    /** Set while the boost is on. If it is still set when the app starts, something closed the app meanwhile. */
    private const val RUNNING = "runningSince"
    private const val CLOSED = "closedByPhone"
    private const val PENDING = "yes"
    private const val TOLD = "told"
    /** Says nothing about another phone, or about this one later, so it doesn't belong in a backup. */
    val ABOUT_THIS_PHONE = listOf(RUNNING, CLOSED)

    /** A restart of the phone or an update of the app closes it as well, and is nobody's fault. */
    private fun era(c: Context) =
        "${Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, 0)} " +
            c.packageManager.getPackageInfo(c.packageName, 0).lastUpdateTime

    fun running(c: Context, on: Boolean) {
        if (on == (Options.text(RUNNING) != null)) return
        Options.setText(RUNNING, if (on) era(c) else null)
    }

    /** The boost was on when the app ended the last time, and not by the user. */
    var wasOn = false
        private set

    /** Call once when the app starts. */
    fun look(c: Context) {
        val since = Options.text(RUNNING) ?: return
        wasOn = true
        Options.setText(RUNNING, null)
        if (Options.text(CLOSED) == null && since == era(c) && closedFromOutside(c)) Options.setText(CLOSED, PENDING)
    }

    private fun closedFromOutside(c: Context): Boolean {
        if (Build.VERSION.SDK_INT < 30) return true
        val last = c.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 1).firstOrNull()
        return last == null || last.reason in OUTSIDE
    }

    /** True once, after the phone closed the app while it was boosting. */
    fun shouldTell(): Boolean {
        if (Options.text(CLOSED) != PENDING) return false
        Options.setText(CLOSED, TOLD)
        return true
    }

    /** Whether the maker's pages were looked for since the app started, which is slow. */
    private var looked = false

    /**
     * True once while the booster is on, before the phone has closed the app: when the user or the phone has
     * restricted it, or the maker is known to close apps. Not for Android's usual battery saving, which spares it.
     */
    fun shouldWarn(c: Context): Boolean {
        if (!Booster.on) return false
        val first = !looked
        looked = true
        val restricted = c.getSystemService(ActivityManager::class.java).isBackgroundRestricted
        val key = if (restricted) "warnedRestricted" else "warnedMaker"
        return (restricted || (first && Options.text(CLOSED) == null && makerPage(c) != null)) && Safety.once(key)
    }

    /** The maker's own page for apps in the background, or null. */
    fun makerPage(c: Context): Intent? = PAGES.map { (app, page) -> Intent().setComponent(ComponentName(app, page)) }.firstOrNull {
        c.packageManager.resolveActivity(it, 0)?.activityInfo?.run { exported && enabled && permission == null } == true
    }

    /** Opens [page], or Android's page about this app, which every phone has. */
    fun open(c: Context, page: Intent?) {
        try {
            if (page != null) return c.startActivity(page)
        } catch (e: ActivityNotFoundException) {
            Log.w("OpenBooster", "No such page", e)
        } catch (e: SecurityException) {
            Log.w("OpenBooster", "Page is closed to apps", e)
        }
        c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")))
    }

    private val OUTSIDE = setOf(
        ApplicationExitInfo.REASON_UNKNOWN, ApplicationExitInfo.REASON_SIGNALED, ApplicationExitInfo.REASON_LOW_MEMORY,
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE, ApplicationExitInfo.REASON_USER_REQUESTED,
        ApplicationExitInfo.REASON_OTHER, ApplicationExitInfo.REASON_FREEZER,
    )

    /** Every app here must be in the manifest's queries, or Android hides it. */
    private val PAGES = listOf(
        "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity", // Xiaomi, Redmi, POCO
        "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity",
        "com.hihonor.systemmanager" to "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity", // OPPO, realme
        "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity",
        "com.oneplus.security" to "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity",
        "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
        "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
        "com.samsung.android.lool" to "com.samsung.android.sm.ui.battery.BatteryActivity",
    )
}
