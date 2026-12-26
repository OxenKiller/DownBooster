// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * Waits for rules again after the phone was restarted or the app updated. Never turns the booster on by
 * itself. Switched off, so that Android doesn't even start the app, unless rules may switch the booster on.
 */
class StartAgain : BroadcastReceiver() {

    override fun onReceive(c: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        Booster.init(c)
        Scenes.init(c)
        BoosterService.standBy(c)
    }

    companion object {
        private var wanted: Boolean? = null

        /** Switches this on or off as the rules need it. */
        fun follow(c: Context) {
            if (wanted == Rules.waits) return
            wanted = Rules.waits
            c.packageManager.setComponentEnabledSetting(
                ComponentName(c, StartAgain::class.java),
                if (Rules.waits) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                PackageManager.DONT_KILL_APP,
            )
        }
    }
}
