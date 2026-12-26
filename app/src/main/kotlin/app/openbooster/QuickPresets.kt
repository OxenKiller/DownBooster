// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import org.json.JSONArray
import org.json.JSONException

/** Going from one equalizer preset to the next without opening the app. */
object QuickPresets {
    private const val CHOSEN = "presetCycle"
    /** Of our own presets: Flat, Bass, Treble, Vocals and Night. */
    private val FIRST = listOf(0, 1, 3, 4, 24).map { "b:eq$it" }

    private fun all(c: Context) = Presets.all(Language.wrap(c)).filter { it.curve.isNotEmpty() && !it.details.archived }

    private fun chosen(all: List<Preset>): Set<String> = saved() ?: (all.filter { it.own }.map { it.id } + FIRST).toSet()

    private fun curve() = Booster.sound.eq.ifEmpty { List(Booster.eqBands?.hz?.size ?: 0) { 0f } }

    /** The name of the preset in use. */
    fun current(c: Context): String {
        val words = Language.wrap(c)
        if (!Booster.sound.eqOn) return words.say(R.fraction.off)
        return Presets.now(words, curve())?.name ?: words.say(R.string.preset_custom)
    }

    /** Goes on to the next one, or back with -1, and says its name. Turns the booster on, as nothing would change without it. */
    fun step(c: Context, by: Int = 1) {
        val all = all(c)
        val chosen = chosen(all)
        val cycle = all.filter { it.id in chosen }.distinctBy { it.applied } // Two alike would hold it up.
        if (cycle.isEmpty()) return QuickAction.tell(c, if (all.isEmpty()) R.fraction.eq_missing else R.string.preset_none)
        val now = curve()
        val at = cycle.indexOfFirst { it.isNow(now) }
        val new = cycle[if (at >= 0) Math.floorMod(at + by, cycle.size) else if (by > 0) 0 else cycle.lastIndex]
        QuickAction.set(c, new.on(Booster.sound))
        QuickAction.tell(c, new.name)
    }

    /** Lets the user choose which ones take part. */
    fun choose(screen: PageActivity) {
        val all = all(screen)
        if (all.isEmpty()) return QuickAction.tell(screen, R.fraction.eq_missing)
        val keys = chosen(all).toMutableSet()
        val dialog = Ask(screen)
            .setTitle(R.string.preset_cycle)
            .setMultiChoiceItems(all.map { it.name }.toTypedArray(), BooleanArray(all.size) { all[it].id in keys }) { _, i, on ->
                if (on) keys += all[i].id else keys -= all[i].id
            }
            .setPositiveButton(screen.say(R.fraction.save)) { _, _ -> save(keys) }
            .setNegativeButton(android.R.string.cancel, null)
        with(screen) { dialog.showHere() }
    }

    /** A preset that takes part goes on doing so under its new id. */
    fun renamed(old: String, new: String) {
        val ids = saved() ?: return
        if (old in ids) save(ids - old + new)
    }

    private fun saved(): Set<String>? = try {
        Controls.text(CHOSEN)?.let { text -> JSONArray(text).let { json -> List(json.length()) { json.getString(it) } }.toSet() }
    } catch (e: JSONException) {
        null
    }

    private fun save(ids: Set<String>) = Controls.setText(CHOSEN, JSONArray(ids.toList()).toString())
}
