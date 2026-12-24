// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONException
import org.json.JSONObject

/**
 * Lets apps play at the same time. Normally an app that starts playing takes the "audio focus",
 * which tells the others to pause. An app that may not take it interrupts nobody.
 * Only a computer or Shizuku can change that setting.
 */
object Together {
    /**
     * Modes we may write. Not "default": despite its name, that isn't what an untouched app has,
     * and Android 17 then never lets it take the focus.
     */
    val MODES = setOf("allow", "ignore", "deny", "foreground")
    /** What an untouched app has. */
    val USUAL = if (Build.VERSION.SDK_INT >= 36) "foreground" else "allow"
    const val BEFORE = "focusBefore"
    private const val OP = "android:take_audio_focus"

    /** Apps the user chose. */
    var apps: Set<String>
        get() = Options.text("together")?.split(",")?.filter { it.isNotEmpty() }?.toSet().orEmpty()
        set(value) = Options.setText("together", value.joinToString(","))

    /** The setting each changed app had before, to put it back. */
    var originals: Map<String, String>
        get() = try {
            JSONObject(Options.text(BEFORE) ?: "{}").let { j -> j.keys().asSequence().associateWith { j.getString(it) } }
        } catch (e: JSONException) {
            emptyMap()
        }
        private set(value) = Options.setText(BEFORE, JSONObject(value).toString())

    /** The app's setting now, or null when Android doesn't say. */
    fun mode(c: Context, app: String): String? = if (Build.VERSION.SDK_INT < 29) null else try {
        val uid = c.packageManager.getPackageUid(app, 0)
        when (c.getSystemService(AppOpsManager::class.java).unsafeCheckOpRawNoThrow(OP, uid, app)) {
            AppOpsManager.MODE_ALLOWED -> "allow"
            AppOpsManager.MODE_IGNORED -> "ignore"
            AppOpsManager.MODE_ERRORED -> "deny"
            AppOpsManager.MODE_FOREGROUND -> "foreground"
            else -> USUAL
        }
    } catch (e: PackageManager.NameNotFoundException) {
        null
    } catch (e: RuntimeException) {
        null
    }

    /** Apps to change so that exactly the chosen ones play along, with their new settings. */
    fun changes(on: Boolean): Map<String, String> {
        val wanted = if (on) apps else emptySet()
        return wanted.minus(originals.keys).associateWith { "ignore" } + originals.filterKeys { it !in wanted }
    }

    /**
     * Remembers the old settings of changed apps, or forgets those that were put back. All at once,
     * because every screen updates after each time this is saved.
     */
    fun record(before: Map<String, String>) {
        val known = originals
        originals = known - before.keys + (before - known.keys)
    }

    fun commands(changes: Map<String, String>) =
        changes.entries.joinToString("\n") { (app, mode) -> "adb shell cmd appops set $app TAKE_AUDIO_FOCUS $mode" }
}
