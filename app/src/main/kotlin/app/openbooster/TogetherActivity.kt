// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.AlertDialog
import android.content.ClipData
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.concurrent.thread

/** Chooses apps that may play at the same time as others. */
class TogetherActivity : PageActivity() {
    private lateinit var list: LinearLayout
    private var listed: List<String>? = null
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = openPage(R.string.together_title)
        note(page, R.string.together_hint)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        findViewById<ViewGroup>(page).addView(list)
        button(page, { getString(R.string.add_app) }, { !busy }) { pickApps() }
        button(page, { getString(R.string.together_all) }, { !busy }) { chooseAll() }
        button(page, { getString(R.string.together_apply) }, { !busy && Together.changes(true).isNotEmpty() }) { change(true) }
        button(page, { getString(R.string.together_off) }, { !busy && Together.originals.isNotEmpty() }) { change(false) }
        val state = note(page, R.string.together_needs)
        updates += { state.setText(if (Helper.available) R.string.together_shizuku else R.string.together_needs) }
        note(page, R.string.together_warning)
    }

    override fun show() {
        val now = (Together.apps + Together.originals.keys).sortedBy { Apps.name(this, it).lowercase() }
        // Also when only a setting changed outside the app.
        val texts = now.map { it + state(it) }
        if (texts != listed) {
            listed = texts
            list.removeAllViews()
            now.forEach(::addRow)
        }
        super.show()
    }

    private fun state(app: String) = when {
        app !in Together.apps -> R.string.together_undo_waiting
        Together.mode(this, app) == "ignore" -> R.string.together_active
        else -> R.string.together_waiting
    }

    private fun addRow(app: String) {
        val row = layoutInflater.inflate(R.layout.slot_row, list, false)
        list.addView(row)
        val name = Apps.name(this, app)
        row.findViewById<TextView>(R.id.slot_name).text = getString(R.string.setting, name, getString(state(app)))
        row.findViewById<Button>(R.id.slot_up).visibility = android.view.View.GONE
        row.findViewById<Button>(R.id.slot_down).visibility = android.view.View.GONE
        row.findViewById<Button>(R.id.slot_toggle).apply {
            text = if (app in Together.apps) "×" else "+"
            contentDescription = getString(if (app in Together.apps) R.string.remove_app else R.string.add_slot, name)
            setOnClickListener { Together.apps = if (app in Together.apps) Together.apps - app else Together.apps + app }
        }
    }

    private fun pickApps() = thread {
        val apps = Apps.all(this) - Together.apps
        runOnUiThread {
            if (isFinishing) return@runOnUiThread
            val chosen = mutableSetOf<String>()
            AlertDialog.Builder(this).setTitle(R.string.add_app)
                .setMultiChoiceItems(apps.map { Apps.name(this, it) }.toTypedArray(), null) { _, i, on ->
                    if (on) chosen += apps[i] else chosen -= apps[i]
                }
                .setPositiveButton(android.R.string.ok) { _, _ -> Together.apps += chosen }
                .setNegativeButton(android.R.string.cancel, null).show()
        }
    }

    private fun chooseAll() = thread {
        val apps = Apps.all(this).toSet()
        runOnUiThread {
            if (isFinishing) return@runOnUiThread
            AlertDialog.Builder(this).setTitle(R.string.together_all).setMessage(getString(R.string.together_all_sure, apps.size))
                .setPositiveButton(android.R.string.ok) { _, _ -> Together.apps = apps }
                .setNegativeButton(android.R.string.cancel, null).show()
        }
    }

    private fun change(on: Boolean) {
        val changes = Together.changes(on)
        if (Helper.available) withShizuku(changes, on) else withComputer(changes, on)
    }

    private fun withShizuku(changes: Map<String, String>, on: Boolean) {
        busy = true
        show()
        Helper.use(this, { helper ->
            changes.mapValues { (app, mode) -> helper.focus(app).takeIf { helper.setFocus(app, mode) } }
        }) { before ->
            busy = false
            before.orEmpty().forEach { (app, old) -> if (old != null) record(app, old) }
            if (!on) Together.apps = emptySet()
            val worked = before != null && before.values.none { it == null }
            toast(if (worked) R.string.together_done else R.string.together_failed)
            show()
        }
    }

    /** Remembers the old setting of a changed app, or forgets one that was put back. */
    private fun record(app: String, old: String) {
        if (app in Together.originals) Together.forget(app) else Together.remember(app, old)
    }

    private fun withComputer(changes: Map<String, String>, on: Boolean) {
        val text = Together.commands(changes)
        // Read before the user runs the command.
        val before = changes.keys.associateWith { Together.mode(this, it) ?: Together.USUAL }
        AlertDialog.Builder(this).setTitle(if (on) R.string.together_apply else R.string.together_off)
            .setMessage(getString(R.string.together_computer) + "\n\n" + text)
            .setPositiveButton(R.string.copy_command) { _, _ ->
                clipboard().setPrimaryClip(ClipData.newPlainText("adb", text))
                toast(R.string.command_copied)
            }
            .setNeutralButton(R.string.together_did_it) { _, _ ->
                // Trust Android rather than the button where it can tell us.
                val done = changes.filter { (app, mode) -> Together.mode(this, app)?.let { it == mode } ?: true }
                done.keys.forEach { record(it, before.getValue(it)) }
                if (!on && done.size == changes.size) Together.apps = emptySet()
                toast(if (done.size == changes.size) R.string.together_done else R.string.together_failed)
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }
}
