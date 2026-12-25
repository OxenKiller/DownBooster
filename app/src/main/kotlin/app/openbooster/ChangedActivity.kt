// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.AlertDialog
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout

/** Every setting that differs from a new installation, with a way to put back each one. */
class ChangedActivity : PageActivity() {
    private lateinit var list: LinearLayout
    private var listed: List<String>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = openPage(R.string.changed_title)
        val about = note(page, R.string.changed_hint)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        findViewById<LinearLayout>(page).addView(list)
        updates += {
            val changed = Catalog.ALL.filter { it.changed(this) }
            about.put(say(if (changed.isEmpty()) R.string.changed_none else R.string.changed_hint))
            val rows = changed.map { say(R.string.setting, say(it.title), it.value(this)) }
            if (rows != listed) {
                listed = rows
                list.removeAllViews()
                changed.forEachIndexed { i, setting ->
                    list.addView((layoutInflater.inflate(R.layout.setting, list, false) as Button).apply {
                        text = rows[i]
                        setOnClickListener { explain(setting) }
                    })
                }
            }
        }
        button(page, { say(R.string.settings_text) }) { readSettings() }
    }
}

/** What [setting] does, with a way to put it back. */
fun PageActivity.explain(setting: Setting<*>) {
    AlertDialog.Builder(this)
        .setTitle(setting.title)
        .setMessage(setting.help(this) + "\n\n" + say(R.string.standard_is, setting.standard(this), setting.value(this)))
        .setPositiveButton(android.R.string.ok, null)
        .apply {
            if (setting.changed(this@explain)) setNeutralButton(R.string.put_back) { _, _ ->
                val look = Theme.key(this@explain)
                setting.reset(this@explain)
                Booster.refresh()
                if (Theme.key(this@explain) != look) recreate()
            }
        }
        .show()
}

/** Shows [text] with a way to share it. */
fun PageActivity.readText(title: Int, text: String) {
    AlertDialog.Builder(this)
        .setTitle(title)
        .setMessage(text)
        .setPositiveButton(R.string.voice_share) { _, _ -> if (!shareText(text)) message(R.string.voice_share, say(R.string.no_share)) }
        .setNegativeButton(R.string.close, null)
        .show()
}

fun PageActivity.readSettings() = readText(R.string.settings_text, Catalog.text(this))
