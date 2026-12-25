// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import org.json.JSONException
import org.json.JSONObject

/** Remembers for which output or device each saved equalizer curve was made, because the same curve sounds different elsewhere. */
object CurveOrigin {
    const val KEY = "curvesMadeFor"

    private val here get() = Booster.device ?: Booster.output.name

    private var all: Map<String, String>
        get() = try {
            JSONObject(Options.text(KEY) ?: "{}").let { j -> j.keys().asSequence().associateWith { j.getString(it) } }
        } catch (e: JSONException) {
            emptyMap()
        }
        set(value) = Options.setText(KEY, JSONObject(value).toString())

    /** The curve [name] was saved just now. Also forgets curves that are gone. */
    fun saved(name: String) {
        all = all.filterKeys { it in Booster.savedCurves } + (name to here)
    }

    fun renamed(old: String, new: String) {
        all[old]?.let { all = all - old + (new to it) }
    }

    /** What to tell when the curve [name] is used on another device than it was made for, or null. */
    fun warning(c: Context, name: String): String? {
        val made = all[name]?.takeIf { it != here && name in Booster.savedCurves } ?: return null
        val place = Output.entries.find { it.name == made }?.let { c.say(it.label) } ?: made
        return c.say(R.string.curve_other_device, name, place)
    }
}
