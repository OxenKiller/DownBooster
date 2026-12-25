// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log

/**
 * The real main screen. Everything in the app must open this one: ".MainActivity" is only the name of the first
 * launcher entry, kept so that icons already on a home screen go on working, and it is off while another icon is chosen.
 */
class HomeActivity : MainActivity()

/** The icon in the launcher. Each has an entry of its own in the manifest, of which exactly one is on. */
enum class AppIcon(val label: Int, private val entry: String) {
    BARS(R.string.icon_bars, ".MainActivity"), RED(R.string.icon_red, ".IconRed"), LIGHT(R.string.icon_light, ".IconLight"),
    LIZARD(R.string.icon_lizard, ".IconLizard"), RECORD(R.string.icon_record, ".IconRecord");

    private fun name(c: Context) = ComponentName(c.packageName, "app.openbooster$entry")

    private fun on(c: Context) = when (c.packageManager.getComponentEnabledSetting(name(c))) {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> this == BARS
        else -> false
    }

    private fun turn(c: Context, on: Boolean) = c.packageManager.setComponentEnabledSetting(
        name(c), if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        PackageManager.DONT_KILL_APP,
    )

    companion object {
        fun chosen(c: Context) = entries.find { it.on(c) } ?: BARS

        /** Returns false when Android refuses. There is an entry at every moment: the new one comes before the old one goes. */
        fun choose(c: Context, icon: AppIcon): Boolean = try {
            icon.turn(c, true)
            for (other in entries) if (other != icon && other.on(c)) other.turn(c, false)
            true
        } catch (e: RuntimeException) {
            Log.w("OpenBooster", "Icon refused", e)
            false
        }
    }
}
