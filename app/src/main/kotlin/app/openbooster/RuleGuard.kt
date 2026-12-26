// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.text.InputType
import android.util.Base64
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.concurrent.thread

/**
 * Limits for the boost, the child lock and guest mode. With either of the last two, what is changed
 * is never saved, so the user's own sound returns at the end.
 */
object RuleGuard {
    /** The PIN itself is never saved, only this salted hash of it. */
    private var childPin by Saved { it }
    private var childLimit by Saved.number()
    private var childTries by Saved.number()
    /** Never part of a backup: a restored one must neither lock nor unlock anything. */
    val KEYS = listOf("childPin", "childLimit", "childTries")

    const val SHORTEST_PIN = 4
    private const val ROUNDS = 120_000
    private const val FREE_TRIES = 5
    private const val WAIT_MS = 30_000L
    private const val TELL_EVERY_MS = 4000L

    val child get() = childPin != null

    var guest = false
        private set

    val on get() = guest || child

    /** The highest boost in dB for the output in use. */
    val limit: Float
        get() = minOf(
            RuleDevices.limit(Booster.place)?.toFloat() ?: Float.MAX_VALUE, if (child) childLimit.toFloat() else Float.MAX_VALUE,
            Rules.cap ?: Float.MAX_VALUE, Scenes.cap ?: Float.MAX_VALUE,
        )

    /**
     * Whatever changes the tone can raise loudness just like the boost can, so a child can only lower it. Evening
     * out quiet and loud stays, because it holds back what is loud.
     */
    fun calmed(sound: Sound): Sound {
        if (!child) return sound
        fun List<Float>.lowered() = map { minOf(it, 0f) }
        val its = sound.layers
        val right = its.right(sound.eq).lowered()
        val left = if (sound.eq.isEmpty()) right.map { 0f } else sound.eq.lowered()
        return sound.copy(
            eq = left, bass = 0, subBass = 0,
            shape = sound.shape.run { copy(tilt = 0, body = minOf(body, 0), air = 0, limiting = if (limiting == Limiting.LOUD) Limiting.NORMAL else limiting) },
            layers = its.withEars(left, right).copy(filters = its.filters.copy(list = its.filters.list.map { it.copy(gain = minOf(it.gain, 0f)) })),
        )
    }

    private var told = 0L

    /** Whether one of the limits stops a boost of [db], and tells the user why. */
    fun stops(c: Context, db: Float): Boolean {
        val most = limit
        if (db <= most || (db > Booster.maxBoost)) return false
        val now = SystemClock.uptimeMillis()
        if (now - told > TELL_EVERY_MS) {
            told = now
            val why = when (most) {
                childLimit.toFloat().takeIf { child } -> R.string.stopped_child
                RuleDevices.limit(Booster.place)?.toFloat() -> R.string.stopped_device
                else -> R.string.stopped_scene
            }
            Toast.makeText(c, c.say(why, c.say(R.string.db, most)), Toast.LENGTH_LONG).show()
        }
        return true
    }

    // Guest mode

    fun beGuest(on: Boolean) = switch { guest = on }

    /** Saves the user's own sound before, and brings it back after. */
    private fun switch(change: () -> Unit) {
        Rules.release()
        Booster.giveBack()
        change()
        Booster.giveBack()
    }

    // Child lock

    /** Turns the lock on. [done] runs on the main thread. */
    fun lock(screen: Activity, pin: String, limit: Int, done: () -> Unit) = thread {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val saved = encoded(salt) + ":" + encoded(hash(pin, salt))
        screen.runOnUiThread {
            switch {
                childLimit = limit
                childTries = 0
                childPin = saved
            }
            done()
        }
    }

    fun unlock() = switch {
        childPin = null
        childTries = 0
    }

    private fun encoded(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun hash(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ROUNDS, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun matches(pin: String, saved: String): Boolean {
        val (salt, right) = saved.split(":", limit = 2).map { Base64.decode(it, Base64.NO_WRAP) }
        return MessageDigest.isEqual(hash(pin, salt), right)
    }

    /** When the next try is allowed. Also after the app was closed, as the number of tries is saved. */
    private var waitUntil = -1L

    /** Does [action] at once, or after the right PIN while the child lock is on. */
    fun ask(screen: PageActivity, action: () -> Unit) {
        val saved = childPin ?: return action()
        val now = SystemClock.elapsedRealtime()
        if (waitUntil < 0) waitUntil = if (childTries >= FREE_TRIES) now + WAIT_MS else 0
        if (now < waitUntil) {
            val seconds = (waitUntil - now + 999) / 1000
            return Toast.makeText(screen, screen.say(R.string.pin_wait, seconds.toInt()), Toast.LENGTH_LONG).show()
        }
        askPin(screen, R.string.pin_enter, R.string.pin_enter_about) { pin ->
            childTries += 1 // First, so that closing the app doesn't make it free.
            if (childTries >= FREE_TRIES) waitUntil = SystemClock.elapsedRealtime() + WAIT_MS
            thread {
                val right = matches(pin, saved)
                screen.runOnUiThread {
                    if (right) {
                        childTries = 0
                        waitUntil = 0
                    }
                    if (screen.isFinishing || screen.isDestroyed) return@runOnUiThread
                    if (right) action() else Toast.makeText(screen, screen.say(R.string.pin_wrong), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun askPin(screen: PageActivity, title: Int, about: Int, action: (String) -> Unit) {
        val field = EditText(screen).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = screen.say(R.string.pin)
        }
        val space = (20 * screen.resources.displayMetrics.density).toInt()
        val box = FrameLayout(screen).apply {
            setPadding(space, 0, space, 0)
            addView(field)
        }
        val dialog = Ask(screen).setTitle(title).setMessage(screen.say(about)).setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val pin = field.text.toString()
                if (pin.length >= SHORTEST_PIN) action(pin) else Toast.makeText(screen, screen.say(R.string.pin_short), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
        with(screen) { dialog.showHere() }
        field.requestFocus()
    }
}
