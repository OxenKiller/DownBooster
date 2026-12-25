// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.AlertDialog
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/** A parametric equalizer: points anywhere in the sound, each with its own height and width. */
class PointsActivity : PageActivity() {
    private var selected = 0
    private val filters get() = Booster.sound.layers.filters
    private val point get() = filters.list.getOrNull(selected)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selected = savedInstanceState?.getInt("point") ?: 0
        val page = openPage(R.string.tool_points)
        note(page, R.string.points_about)
        toggle(page, R.string.eq_switch, { Booster.sound.eqOn }) { set(Booster.sound.copy(eqOn = it)) }
        val graph = PointsView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (260 * resources.displayMetrics.density).toInt())
        }
        graph.onSelect = { selected = it; show() }
        graph.onMove = { hz, db -> change { it.copy(hz = if (EqOptions.notes) note(hz) else hz, gain = rounded(db)) } }
        graph.onReset = { change { it.copy(gain = 0f) } }
        findViewById<ViewGroup>(page).addView(graph)

        button(page, { setting(R.string.point, point?.let { name(selected, it) } ?: say(R.string.point_none)) }, { point != null }) { choosePoint() }
        button(page, { say(R.string.point_add) }, { filters.list.size < MOST_POINTS }) { add() }
        button(page, { say(R.string.point_remove) }, { point != null }) {
            put(filters.list.filterIndexed { i, _ -> i != selected })
            selected = selected.coerceIn(0, maxOf(0, filters.list.lastIndex))
            show()
        }
        choice(page, R.string.point_shape, FilterShape.entries.indices.toList(), { point?.shape?.ordinal ?: 0 }, { i -> change { it.copy(shape = FilterShape.entries[i]) } }, { point != null }) {
            say(SHAPES[it])
        }
        slider(page, R.string.point_hz, 62..540, 1, { point?.let { quarters(it.hz) } ?: 276 }, { q -> change { it.copy(hz = if (EqOptions.notes) note(hz(q)) else hz(q)) } },
            { if (EqOptions.notes) 4 else 2 }) { _ -> point?.let { frequency(it.hz) } ?: "–" }
        slider(page, R.string.point_gain, -150..150, 1, { point?.let { (it.gain * 10).roundToInt() } ?: 0 }, { tenths -> change { it.copy(gain = rounded(tenths / 10f)) } },
            { if (EqOptions.fine) 1 else 5 }) { say(R.string.db, it / 10f) }
        slider(page, R.string.point_width, 0..Q_STEPS, 1, { point?.let { width(it.q) } ?: 0 }, { w -> change { it.copy(q = q(w)) } }) {
            say(if (it < 8) R.string.width_narrow else if (it < 16) R.string.width_medium else R.string.width_wide, q(it))
        }
        toggle(page, R.string.points_notes, { EqOptions.notes }) { EqOptions.notes = it }
        slider(page, R.string.points_level, -200..0, 5, { (filters.preamp * 10).roundToInt() }, { save(filters.copy(preamp = it / 10f)) }) { say(R.string.db, it / 10f) }
        note(page, R.string.points_level_about)
        note(page, R.string.points_bass)

        updates += {
            val all = filters
            if (selected > all.list.lastIndex) selected = maxOf(0, all.list.lastIndex)
            graph.curve = all::db
            graph.points = all.list.map { it.hz to it.gain }
            graph.selected = selected
            graph.contentDescription = say(R.string.points_shown, all.list.size)
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("point", selected)
    }

    private fun name(i: Int, point: Filter) = say(R.string.point_name, i + 1, frequency(point.hz), say(R.string.db, point.gain))

    private fun choosePoint() {
        AlertDialog.Builder(this)
            .setTitle(R.string.point)
            .setItems(filters.list.mapIndexed(::name).toTypedArray()) { _, i -> selected = i; show() }
            .setNegativeButton(android.R.string.cancel, null)
            .showHere()
    }

    /** At 0 dB, so that nothing is heard before it is moved. In the widest free space, where it can be grabbed. */
    private fun add() {
        val taken = (filters.list.map { log2(it.hz) } + log2(60f) + log2(12000f)).sorted()
        val (from, to) = taken.zipWithNext().maxBy { (a, b) -> b - a }
        put(filters.list + Filter(FilterShape.BELL, 2f.pow((from + to) / 2), 0f, 1f))
        selected = filters.list.lastIndex
        show()
    }

    private fun change(new: (Filter) -> Filter) {
        val old = point ?: return
        val changed = new(old).let { it.copy(hz = it.hz.coerceIn(Filter.HZ)) }
        if (old.gain != 0f && changed.gain == 0f) Vibes.turned(this, 0f)
        put(filters.list.mapIndexed { i, it -> if (i == selected) changed else it })
    }

    private fun put(list: List<Filter>) = save(filters.copy(list = list))

    private fun save(new: Filters) = set(Booster.sound.run { copy(layers = layers.copy(filters = new)) })

    private fun rounded(db: Float) = if (EqOptions.fine) Eq.tenth(db) else (db * 2).roundToInt() / 2f

    /** Quarters of a semitone, counted like the keys of a piano in MIDI. */
    private fun quarters(hz: Float) = ((69 + 12 * log2(hz / 440)) * 4).roundToInt()
    private fun hz(quarters: Int) = 440 * 2f.pow((quarters / 4f - 69) / 12)
    private fun key(hz: Float) = (69 + 12 * log2(hz / 440)).roundToInt()
    private fun note(hz: Float) = hz(key(hz).coerceIn(16, 135) * 4)

    private fun frequency(hz: Float): String {
        val number = if (hz >= 1000) say(R.string.khz, "%.2f".format(resources.configuration.locales[0], hz / 1000)) else say(R.string.hz, hz.roundToInt().toString())
        if (!EqOptions.notes) return number
        val key = key(hz)
        return say(R.string.point_note, number, NOTES[key % 12] + (key / 12 - 1))
    }

    /** From narrow to wide, so that more is wider. */
    private fun q(width: Int) = 10f * (0.03f).pow(width / Q_STEPS.toFloat())
    private fun width(q: Float) = (Q_STEPS * ln(q / 10) / ln(0.03f)).roundToInt().coerceIn(0, Q_STEPS)

    private companion object {
        const val MOST_POINTS = 20
        const val Q_STEPS = 24
        val SHAPES = listOf(R.string.shape_bell, R.string.shape_low, R.string.shape_high)
        val NOTES = listOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")
    }
}
