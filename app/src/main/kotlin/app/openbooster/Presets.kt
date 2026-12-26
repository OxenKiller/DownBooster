// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.content.SharedPreferences
import android.os.LocaleList
import java.time.LocalDate
import org.json.JSONException
import org.json.JSONObject

/** What a preset can set besides the curve. */
data class Extras(val bass: Int, val subBass: Int, val surround: Int, val voices: Boolean) {
    constructor(s: Sound) : this(s.bass, s.subBass, s.surround, s.clearVoices)

    fun on(s: Sound) = s.copy(bass = bass, subBass = subBass, surround = surround).clearVoices(voices)
}

/** What a preset was made for. Only a label: it can be used everywhere. */
enum class MadeFor(val label: Int) {
    ANY(R.string.preset_for_any), SPEAKER(R.string.preset_for_speaker), HEADPHONES(R.string.preset_for_headphones)
}

/** Everything about a preset except its name and its curve, which are saved as in older versions. */
data class Details(
    val favorite: Boolean = false,
    val archived: Boolean = false,
    val folder: String = "",
    val note: String = "",
    val icon: PresetIcon? = null,
    val color: PresetColor = PresetColor.THEME,
    val madeFor: MadeFor = MadeFor.ANY,
    val extras: Extras? = null,
    /** Place in the user's own order. */
    val order: Int = LAST,
    /** When it was last chosen, in milliseconds since 1970. */
    val used: Long = 0,
) {
    fun toJson() = JSONObject().apply {
        if (favorite) put("favorite", true)
        if (archived) put("archived", true)
        if (folder.isNotEmpty()) put("folder", folder)
        if (note.isNotEmpty()) put("note", note)
        if (icon != null) put("icon", icon.name)
        if (color != PresetColor.THEME) put("color", color.name)
        if (madeFor != MadeFor.ANY) put("for", madeFor.name)
        if (extras != null) put("extras", JSONObject().put("bass", extras.bass).put("subBass", extras.subBass)
            .put("surround", extras.surround).put("voices", extras.voices))
        if (order != LAST) put("order", order)
        if (used != 0L) put("used", used)
    }

    companion object {
        const val LAST = Int.MAX_VALUE
        const val MAX_NOTE = 300
        const val MAX_FOLDER = 40

        /** Files from others come through here too, so nothing is taken as it is. */
        fun from(json: JSONObject) = Details(
            favorite = json.optBoolean("favorite"),
            archived = json.optBoolean("archived"),
            folder = PresetText.clean(json.optString("folder"), MAX_FOLDER),
            note = PresetText.clean(json.optString("note"), MAX_NOTE),
            icon = PresetIcon.entries.find { it.name == json.optString("icon") },
            color = PresetColor.entries.find { it.name == json.optString("color") } ?: PresetColor.THEME,
            madeFor = MadeFor.entries.find { it.name == json.optString("for") } ?: MadeFor.ANY,
            extras = json.optJSONObject("extras")?.let {
                fun percent(key: String) = it.optInt(key).coerceIn(0, 100)
                Extras(percent("bass"), percent("subBass"), percent("surround"), it.optBoolean("voices"))
            },
            order = json.optInt("order", LAST).coerceAtLeast(0),
            used = json.optLong("used").coerceAtLeast(0),
        )
    }
}

/** A preset of the user ([shelf] is null) or one of ours. */
class Preset(
    /** How its [details] are saved. */
    val id: String, val name: String, val about: String, val shelf: Shelf?,
    /** For the current bands. Empty when it was made for bands that this phone doesn't have. */
    val curve: List<Float>,
    private val bands: EqBands,
) {
    val own get() = shelf == null
    val details get() = Presets.details(id)
    val feels by lazy { PresetMath.feels(curve, bands.hz) }
    private val matched by lazy { PresetMath.matched(curve, bands) }

    /** The curve as it is set when this preset is chosen. */
    val applied get() = if (Presets.match) matched else curve

    fun isNow(eq: List<Float>) = curve.isNotEmpty() && (curve == eq || Presets.match && matched == eq)

    fun on(sound: Sound) = sound.copy(eq = applied, eqOn = true).let { details.extras?.on(it) ?: it }
}

/** All presets with their details. Main thread only. */
object Presets {
    private const val OWN = "u:"
    private const val OURS = "b:"
    /** More than anybody can use, but a bad file can't fill the phone. */
    private const val MOST = 1000

    enum class Order(val label: Int) { MINE(R.string.preset_sort_mine), NAME(R.string.name), USED(R.string.preset_sort_used) }

    private var prefs: SharedPreferences? = null
    private val details = mutableMapOf<String, Details>()

    fun init(c: Context) {
        if (prefs != null) return
        val saved = c.applicationContext.getSharedPreferences("presets", Context.MODE_PRIVATE)
        prefs = saved
        PresetPlayer.sounds = c.applicationContext.getSharedPreferences("booster", Context.MODE_PRIVATE)
        try {
            val json = JSONObject(saved.getString("details", null) ?: "{}")
            for (id in json.keys()) json.optJSONObject(id)?.let { details[id] = Details.from(it) }
        } catch (e: JSONException) {
            details.clear()
        }
        match = saved.getBoolean("match", false)
        fade = saved.getBoolean("fade", false)
        daily = saved.getBoolean("daily", false)
        order = Order.entries.find { it.name == saved.getString("order", null) } ?: Order.MINE
        turned = saved.getString("turned", null)?.split("\n")?.toSet().orEmpty()
    }

    private fun save(change: SharedPreferences.Editor.() -> Unit) {
        prefs?.edit()?.apply(change)?.apply()
    }

    /** Turn louder presets down to about the same loudness. */
    var match = false
        set(value) { field = value; save { putBoolean("match", value) } }
    /** Go from one preset to the next gradually. */
    var fade = false
        set(value) { field = value; save { putBoolean("fade", value) } }
    /** Suggest one of ours each day. */
    var daily = false
        set(value) { field = value; save { putBoolean("daily", value) } }
    var order = Order.MINE
        set(value) { field = value; save { putString("order", value.name) } }
    /** Headings that the user opened or closed, against how they are at first. */
    var turned = emptySet<String>()
        set(value) { field = value; save { putString("turned", value.joinToString("\n")) } }

    fun details(id: String) = details[id] ?: Details()

    /** What the preset [id] sets the equalizer to, or null if it doesn't exist any more. */
    fun curve(id: String): List<Float>? {
        val bands = Booster.eqBands ?: return null
        val key = id.substringAfter(':')
        val plain = if (id.startsWith(OWN)) Booster.savedCurves[key]?.let { Eq.adapt(it, bands) }
        else Ready.ALL.find { it.key == key }?.curve(bands) ?: key.removePrefix("eq").toIntOrNull()?.takeIf { it in 0 until Eq.presets }?.let { Eq.preset(it, bands) }
        return plain?.takeIf { it.isNotEmpty() }?.let { if (match) PresetMath.matched(it, bands) else it }
    }

    fun change(id: String, how: (Details) -> Details) = changeAll(listOf(id)) { _, it -> how(it) }

    fun changeAll(ids: List<String>, how: (String, Details) -> Details) {
        for (id in ids) details[id] = how(id, details(id))
        saveDetails()
    }

    private fun saveDetails() {
        val names = Booster.savedCurves
        details.entries.removeAll { (id, its) -> its == Details() || id.startsWith(OWN) && id.removePrefix(OWN) !in names }
        val json = JSONObject()
        for ((id, its) in details) json.put(id, its.toJson())
        save { putString("details", json.toString()) }
    }

    private class From(val bands: EqBands, val curves: Map<String, List<Float>>, val language: LocaleList)

    private var from: From? = null
    private var list = emptyList<Preset>()

    /** The user's own first, then ours. Made again only when something changed, because every screen asks on every change. */
    fun all(c: Context): List<Preset> {
        init(c)
        val bands = Booster.eqBands ?: return emptyList()
        val curves = Booster.savedCurves
        val language = c.resources.configuration.locales
        from?.let { if (it.bands === bands && it.curves === curves && it.language == language) return list }
        from = From(bands, curves, language)
        list = curves.map { (name, eq) -> Preset(OWN + name, name, "", null, Eq.adapt(eq, bands), bands) } +
            c.list(R.array.eq_presets).mapIndexed { i, name ->
                Preset("${OURS}eq$i", name, "", Shelf.MUSIC, Eq.preset(i, bands), bands)
            } +
            Ready.ALL.map { Preset(OURS + it.key, c.say(it.name), c.say(it.about), it.shelf, it.curve(bands), bands) }
        return list
    }

    /** The preset with this curve. Of several, the one chosen last. */
    fun now(c: Context, eq: List<Float>): Preset? =
        all(c).filter { it.isNow(eq) }.let { same -> if (same.size < 2) same.firstOrNull() else same.maxBy { it.details.used } }

    /** In the user's order. */
    fun sorted(presets: List<Preset>) = when (order) {
        Order.MINE -> presets.sortedBy { it.details.order }
        // Ours come in a sensible order, with the most common first, until the user wants another one.
        Order.NAME -> presets.sortedBy { it.name.lowercase() }
        Order.USED -> presets.sortedByDescending { it.details.used }
    }

    /** The same one all day. Never a joke or an effect. */
    fun ofTheDay(c: Context): Preset? = all(c).filter { it.shelf == Shelf.MUSIC || it.shelf == Shelf.LISTENING }
        .let { if (it.isEmpty()) null else it[(LocalDate.now().toEpochDay() * 17 % it.size).toInt()] }

    val folders get() = Booster.savedCurves.keys.map { details(OWN + it).folder }.filter { it.isNotEmpty() }.distinct().sortedBy { it.lowercase() }

    // The user's own presets

    /** Under a name that exists, replaces the curve and keeps the rest. */
    fun put(name: String, curve: List<Float>, extras: Extras?) {
        Booster.savedCurves += name to curve
        CurveOrigin.saved(name)
        change(OWN + name) { it.copy(extras = extras, archived = false) }
        Booster.refresh()
    }

    /** False when another preset has that name. */
    fun rename(old: String, new: String): Boolean {
        if (new == old) return true
        val curve = Booster.savedCurves[old] ?: return true
        if (new in Booster.savedCurves) return false
        val its = details(OWN + old)
        Booster.savedCurves = Booster.savedCurves - old + (new to curve)
        CurveOrigin.renamed(old, new)
        QuickPresets.renamed(OWN + old, OWN + new)
        if (Booster.apps.values.any { it.preset == OWN + old }) {
            Booster.changeApps(apps = Booster.apps.mapValues { (_, its) -> if (its.preset == OWN + old) its.copy(preset = OWN + new) else its })
        }
        change(OWN + new) { its }
        Booster.refresh()
        return true
    }

    /** What [delete] took away, to bring it back. */
    class Deleted(val curves: Map<String, List<Float>>, val details: Map<String, Details>)

    fun delete(names: Set<String>): Deleted {
        val gone = Deleted(Booster.savedCurves.filterKeys { it in names }, names.associateWith { details(OWN + it) })
        Booster.savedCurves = Booster.savedCurves - names
        saveDetails()
        Booster.refresh()
        return gone
    }

    fun bringBack(gone: Deleted) {
        // One saved under the same name in the meantime stays.
        val back = gone.curves - Booster.savedCurves.keys
        Booster.savedCurves += back
        for (name in back.keys) gone.details[name]?.let { details[OWN + name] = it }
        saveDetails()
        Booster.refresh()
    }

    /** Never replaces a different preset of the same name. Returns the names they got. */
    fun add(incoming: List<Incoming>): List<String> {
        val all = Booster.savedCurves.toMutableMap()
        val names = mutableListOf<String>()
        val new = mutableMapOf<String, Details>()
        for (preset in incoming) {
            val name = generateSequence(1) { it + 1 }.map { if (it == 1) preset.name else "${preset.name} ($it)" }
                .first { it !in all || all[it] == preset.curve }
            if (name !in all) {
                if (all.size >= MOST) break
                new[OWN + name] = preset.details.copy(used = 0, order = Details.LAST)
            }
            all[name] = preset.curve
            names += name
        }
        Booster.savedCurves = all
        details += new
        saveDetails()
        Booster.refresh()
        return names
    }

    /** Chosen in the list for the next export; empty for all. Here, so that it survives while Android's file page is open. */
    var toExport = emptySet<String>()

    fun exported(c: Context) = all(c).filter { it.own && it.curve.isNotEmpty() && (toExport.isEmpty() || it.name in toExport) }
}
