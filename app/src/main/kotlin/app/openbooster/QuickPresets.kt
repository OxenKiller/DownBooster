// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import org.json.JSONArray
import org.json.JSONException

/** Going from one equalizer preset to the next without opening the app. */
object QuickPresets {
    private const val CHOSEN = "presetCycle"
    /** Of our own presets: Flat, Bass, Treble, Vocals and Night. */
    private val FIRST = listOf(0, 1, 3, 4, 24)

    /** [key] is how a choice is saved: a name can be in any language. */
    private class Preset(val key: String, val name: String, val curve: List<Float>)

    private fun all(c: Context): List<Preset> {
        val bands = Booster.eqBands ?: return emptyList()
        return Booster.savedCurves.map { (name, eq) -> Preset("=$name", name, Eq.adapt(eq, bands)) }.filter { it.curve.isNotEmpty() } +
            Language.wrap(c).resources.getStringArray(R.array.eq_presets).mapIndexed { i, name -> Preset("#$i", name, Eq.preset(i, bands)) }
    }

    private fun chosen(all: List<Preset>): Set<String> = try {
        Controls.text(CHOSEN)?.let { text -> JSONArray(text).let { json -> List(json.length()) { json.getString(it) } }.toSet() }
    } catch (e: JSONException) {
        null
    } ?: (all.map { it.key }.filter { it.startsWith("=") } + FIRST.map { "#$it" }).toSet()

    private fun curve() = Booster.sound.eq.ifEmpty { List(Booster.eqBands?.hz?.size ?: 0) { 0f } }

    /** The name of the preset in use. */
    fun current(c: Context): String {
        val words = Language.wrap(c)
        if (!Booster.sound.eqOn) return words.say(R.string.off)
        val now = curve()
        return all(c).firstOrNull { it.curve == now }?.name ?: words.say(R.string.preset_custom)
    }

    /** Goes on to the next one, or back with -1, and says its name. Turns the booster on, as nothing would change without it. */
    fun step(c: Context, by: Int = 1) {
        val all = all(c)
        val chosen = chosen(all)
        val cycle = all.filter { it.key in chosen }.distinctBy { it.curve } // Two alike would hold it up.
        if (cycle.isEmpty()) return QuickAction.tell(c, if (all.isEmpty()) R.string.eq_missing else R.string.preset_none)
        val now = curve()
        val at = cycle.indexOfFirst { it.curve == now }
        val new = cycle[if (at >= 0) Math.floorMod(at + by, cycle.size) else if (by > 0) 0 else cycle.lastIndex]
        QuickAction.set(c, Booster.sound.copy(eq = new.curve, eqOn = true))
        QuickAction.tell(c, new.name)
    }

    /** Lets the user choose which ones take part. */
    fun choose(screen: Activity) {
        val all = all(screen)
        if (all.isEmpty()) return QuickAction.tell(screen, R.string.eq_missing)
        val keys = chosen(all).toMutableSet()
        AlertDialog.Builder(screen)
            .setTitle(R.string.preset_cycle)
            .setMultiChoiceItems(all.map { it.name }.toTypedArray(), BooleanArray(all.size) { all[it].key in keys }) { _, i, on ->
                if (on) keys += all[i].key else keys -= all[i].key
            }
            .setPositiveButton(R.string.save) { _, _ -> Controls.setText(CHOSEN, JSONArray(keys.toList()).toString()) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
