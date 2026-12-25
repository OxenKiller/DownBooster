// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable

/** Names and icons of installed apps. */
object Apps {
    private val names = mutableMapOf<String, String>()

    fun name(c: Context, app: String): String = if (WorkApps.isWork(app)) WorkApps.name(c, app) ?: app else synchronized(names) {
        names.getOrPut(app) {
            try {
                c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(app, 0)).toString()
            } catch (e: PackageManager.NameNotFoundException) {
                app // Uninstalled.
            }
        }
    }

    fun icon(c: Context, app: String): Drawable? = try {
        if (WorkApps.isWork(app)) WorkApps.icon(app) ?: c.getDrawable(R.drawable.ic_apps) else c.packageManager.getApplicationIcon(app)
    } catch (e: PackageManager.NameNotFoundException) {
        c.getDrawable(R.drawable.ic_apps)
    }

    /** Every app with an icon except this one, by name. Slow, so call it off the main thread. */
    fun all(c: Context): List<String> =
        c.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName }.distinct().minus(c.packageName).sortedBy { name(c, it).lowercase() }
}
