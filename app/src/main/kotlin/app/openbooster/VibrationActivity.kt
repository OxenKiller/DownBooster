// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.AlertDialog
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout

/** Draws, tries and saves vibration patterns. */
class VibrationActivity : PageActivity() {
    private lateinit var canvas: PatternView
    /** Where the buttons add the next step. */
    private var end = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = openPage(R.string.vibe_title)
        note(page, if (!Vibes.available(this)) R.string.vibe_missing else if (Vibes.hasStrengths(this)) R.string.vibe_hint else R.string.vibe_no_strength)
        val group = findViewById<ViewGroup>(page)
        val density = resources.displayMetrics.density
        canvas = PatternView(this).apply {
            contentDescription = getString(R.string.vibe_timeline)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (180 * density).toInt()).apply { topMargin = (16 * density).toInt() }
            onDrawn = ::moveEnd
        }
        savedInstanceState?.getString("pattern")?.let { canvas.pattern = it }
        moveEnd()
        group.addView(canvas)

        buttons(group, R.string.vibe_none to { add('0') }, R.string.vibe_low to { add('1') }, R.string.vibe_mid to { add('2') }, R.string.vibe_high to { add('3') })
        buttons(group, R.string.vibe_try to { Vibes.play(this, canvas.pattern) }, R.string.vibe_clear to ::clear, R.string.save to ::save)
        button(page, { getString(R.string.manage_vibes) }) { choose() }

        for (event in Vibes.Event.entries) button(page, {
            getString(R.string.setting, getString(event.label), Vibes.chosen(event) ?: getString(R.string.off))
        }) { assign(event) }
        note(page, R.string.vibe_scope)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("pattern", canvas.pattern)
    }

    private fun buttons(group: ViewGroup, vararg actions: Pair<Int, () -> Unit>) {
        val row = LinearLayout(this)
        for ((label, action) in actions) row.addView(Button(this, null, 0, R.style.Quick).apply {
            setText(label)
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(0, (48 * resources.displayMetrics.density).toInt(), 1f).apply { setMargins(6, 0, 6, 0) }
        })
        group.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = (12 * resources.displayMetrics.density).toInt()
        })
    }

    private fun moveEnd() {
        end = canvas.pattern.trimEnd('0').length
    }

    /** Adds a tenth of a second. */
    private fun add(level: Char) {
        val steps = 100 / Vibes.STEP_MS
        if (end + steps > Vibes.STEPS) return toast(R.string.vibe_full)
        canvas.pattern = canvas.pattern.take(end) + level.toString().repeat(steps)
        end += steps
    }

    private fun clear() {
        canvas.pattern = ""
        end = 0
    }

    private fun save() {
        if (canvas.pattern.all { it == '0' }) return toast(R.string.vibe_empty)
        askName(R.string.save, R.string.save_hint) { Vibes.saved += it to canvas.pattern }
    }

    private fun choose() {
        val names = Vibes.saved.keys.sorted()
        if (names.isEmpty()) return toast(R.string.vibe_nothing)
        list(R.string.manage_vibes, names) { manage(names[it]) }
    }

    private fun manage(name: String) {
        val actions = listOf(
            R.string.vibe_try to { Vibes.saved[name]?.let { Vibes.play(this, it) } ?: Unit },
            R.string.vibe_edit to {
                canvas.pattern = Vibes.saved[name].orEmpty()
                moveEnd()
            },
            R.string.rename to {
                askName(R.string.rename, null, name) { new ->
                    if (new != name && new in Vibes.saved) toast(R.string.name_taken) else if (new != name) Vibes.rename(name, new)
                }
            },
            R.string.delete to { Vibes.saved -= name },
        )
        AlertDialog.Builder(this).setTitle(name).setItems(actions.map { getString(it.first) }.toTypedArray()) { _, i -> actions[i].second() }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun assign(event: Vibes.Event) {
        val names = Vibes.saved.keys.sorted()
        if (names.isEmpty()) return toast(R.string.vibe_nothing)
        list(event.label, listOf(getString(R.string.off)) + names) { Vibes.choose(event, names.getOrNull(it - 1)) }
    }

    private fun list(title: Int, names: List<String>, action: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setItems(names.toTypedArray()) { _, i -> action(i) }
            .setNegativeButton(android.R.string.cancel, null).show()
    }
}
