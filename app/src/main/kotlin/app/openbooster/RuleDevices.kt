// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import org.json.JSONException
import org.json.JSONObject

/** Names, limits and shared sounds of the user's devices. A place is an output, or one device; see [Booster.place]. */
object RuleDevices {
    /** Where the sound for devices never used before is saved. */
    const val NEW = "NEW"
    private const val KEY = "devices"

    private var readFrom: String? = null
    private var names = emptyMap<String, String>()
    private var limits = emptyMap<String, Int>()
    /** Devices that share the sound of another one. */
    private var shared = emptyMap<String, String>()

    private fun read() {
        val text = Options.text(KEY)
        if (text == readFrom) return
        readFrom = text
        try {
            val json = JSONObject(text ?: "{}")
            fun part(name: String) = json.optJSONObject(name)?.let { p -> p.keys().asSequence().associateWith { p.getString(it) } }.orEmpty()
            names = part("names")
            shared = part("shared")
            limits = part("limits").mapNotNull { (place, db) -> db.toIntOrNull()?.let { place to it.coerceIn(0, 30) } }.toMap()
        } catch (e: JSONException) {
            names = emptyMap()
            shared = emptyMap()
            limits = emptyMap()
        }
    }

    private fun write(names: Map<String, String> = this.names, limits: Map<String, Int> = this.limits, shared: Map<String, String> = this.shared) =
        Options.setText(KEY, JSONObject().put("names", JSONObject(names)).put("limits", JSONObject(limits.mapValues { "${it.value}" }))
            .put("shared", JSONObject(shared)).toString())

    /** [place], or the one whose sound it shares. */
    fun placeOf(place: String): String {
        read()
        return shared[place] ?: place
    }

    fun name(place: String): String {
        read()
        return names[place] ?: place.substringAfter(':')
    }

    /** Like [name], but also for outputs without a name of their own. */
    fun label(c: Context, place: String) =
        if (':' in place) name(place) else c.say(Output.entries.find { it.name == place }?.label ?: R.string.speaker)

    /** [label] where it stands alone, not within a sentence. */
    fun title(c: Context, place: String) =
        if (':' in place) name(place) else label(c, place).replaceFirstChar { it.titlecase(c.resources.configuration.locales[0]) }

    fun limit(place: String): Int? {
        read()
        return limits[place]
    }

    /** Everything that can have a sound of its own, with the one in use first. */
    val all get() = (listOf(Booster.place) + Booster.savedDevices + listOf(Output.SPEAKER, Output.WIRED, Output.BLUETOOTH).map { it.name }).distinct()

    fun sharing(place: String): List<String> {
        read()
        return shared.filterValues { it == place }.keys.toList()
    }

    fun rename(place: String, name: String) {
        read()
        write(names = names + (place to name.take(80)))
    }

    /** Reads the user's sound again. A rule that changed it goes on afterwards, as nobody chose another sound. */
    private fun reload() = if (Booster.borrowed) Rules.goOn(Booster::giveBack) else Booster.giveBack()

    /** Null for no limit. */
    fun setLimit(place: String, db: Int?) {
        read()
        write(limits = if (db == null) limits - place else limits + (place to db))
        if (place == Booster.place) reload()
    }

    /** From now on [place] uses the sound of [other], and the lower limit of the two. */
    fun merge(place: String, other: String) {
        read()
        reload() // Saves the sound first.
        val lower = listOfNotNull(limits[place], limits[other]).minOrNull()
        write(
            names - place, if (lower == null) limits else limits - place + (other to lower),
            shared.mapValues { if (it.value == place) other else it.value } + (place to other),
        )
        Rules.all = Rules.all.map { if (it.trigger == Trigger.DEVICE && it.value == place) it.copy(value = other) else it }
        Booster.forgetDevice(place)
        reload()
    }

    /** Gives the devices that share the sound of [place] their own again. They start with a copy of it. */
    fun separate(place: String) {
        val its = sharing(place)
        write(limits = limits + its.mapNotNull { other -> limits[place]?.let { other to it } }, shared = shared - its.toSet())
        its.forEach { Booster.copySound(place, it) }
        reload()
    }

    fun forget(place: String) {
        read()
        write(names - place, limits - place, shared.filterValues { it != place })
        Booster.forgetDevice(place)
        if (place == Booster.place) reload()
    }
}
