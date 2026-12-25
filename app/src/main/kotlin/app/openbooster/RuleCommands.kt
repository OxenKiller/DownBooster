// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Commands from apps such as Tasker. Any app can send to this, so it only listens to those that know
 * the key, which the user copies from here. Android doesn't even start it while it is switched off.
 */
class RuleCommands : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        if (intent.action != ACTION) return
        Booster.init(c)
        Scenes.init(c)
        val key = commandKey
        if (key.isNullOrEmpty()) return
        val (given, what, value) = try {
            Triple(text(intent, "key"), text(intent, "do"), text(intent, "value"))
        } catch (e: RuntimeException) { // Made to be unreadable.
            return
        }
        if (!MessageDigest.isEqual(given.toByteArray(), key.toByteArray())) return refuse()
        val done = !RuleGuard.on && obey(c.applicationContext, what, value)
        Rules.note { it.say(if (done) R.string.command_done else R.string.command_failed, "$what $value".trim().take(60)) }
        Booster.refresh()
    }

    /** Rarely, or an app that keeps trying would push everything else out of the list. */
    private fun refuse() {
        val now = SystemClock.elapsedRealtime()
        if (refusedAt > 0 && now - refusedAt < TELL_EVERY_MS) return
        refusedAt = now
        Rules.note { it.say(R.string.command_key_wrong) }
    }

    /** Tasker sends numbers as such. */
    @Suppress("DEPRECATION")
    private fun text(intent: Intent, name: String) = intent.extras?.get(name)?.toString().orEmpty().take(100).trim()

    private fun obey(c: Context, what: String, value: String): Boolean {
        when (what.lowercase()) {
            "on" -> if (!Booster.on) Booster.blendTo(Booster.sound, borrow = false)
            "off" -> Booster.turnOff()
            "pause" -> if (Booster.on) Booster.compare(true) else return false
            "resume" -> if (Booster.on) Booster.resumeSlowly() else return false
            "boost" -> {
                val db = value.replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() } ?: return false
                Booster.blendTo(Booster.own.copy(boost = db.coerceIn(0f, Booster.WARN_ABOVE_DB)), borrow = false)
            }
            "scene" -> {
                val scene = Scenes.all.find { it.name(c).equals(value, ignoreCase = true) } ?: return false
                Scenes.use(c, scene, most = Booster.WARN_ABOVE_DB)
            }
            "timer" -> {
                val minutes = value.toIntOrNull()?.takeIf { it in 0..600 } ?: return false
                if (!Booster.on) return false
                Booster.setTimer(minutes)
            }
            else -> return false
        }
        if (Booster.on) {
            BoosterService.keepAlive(c) // Turns it off again if Android doesn't allow that now.
            return Booster.on
        }
        return true
    }

    companion object {
        const val ACTION = "app.openbooster.COMMAND"
        private const val TELL_EVERY_MS = 10 * 60_000L
        private var refusedAt = 0L
        private var commandKey by Saved { it }

        /** What the user has to copy, or null while commands are off. */
        val key get() = commandKey

        fun allow(c: Context, on: Boolean) {
            if (on) newKey() else commandKey = null
            // Never exported while off, not even to refuse.
            c.packageManager.setComponentEnabledSetting(
                ComponentName(c, RuleCommands::class.java),
                if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                PackageManager.DONT_KILL_APP,
            )
        }

        fun newKey() {
            val bytes = ByteArray(12).also { SecureRandom().nextBytes(it) }
            commandKey = Base64.encodeToString(bytes, Base64.NO_WRAP or Base64.URL_SAFE)
        }
    }
}
