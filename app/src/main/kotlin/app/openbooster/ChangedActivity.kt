// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout

/** Every setting that differs from a new installation, with a way to put back each one. */
class ChangedActivity : PageActivity() {
    private lateinit var list: LinearLayout
    private var listed: List<String>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = openPage(R.fraction.changed_title)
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
    }
}

/** What [setting] does, with a way to put it back. */
fun PageActivity.explain(setting: Setting<*>) {
    Ask(this)
        .setTitle(setting.title)
        .setMessage(listOf(setting.help(this), say(R.string.standard_is, setting.standard(this), setting.value(this))).filter { it.isNotEmpty() }.joinToString("\n\n"))
        .setPositiveButton(android.R.string.ok, null)
        .apply {
            if (setting.changed(this@explain)) setNeutralButton(R.string.put_back) { _, _ -> changeSetting { setting.reset(this@explain) } }
            if (setting.canPin) {
                val pinned = Options.isPinned(setting.key)
                setNegativeButton(if (pinned) R.string.pin_remove else R.string.pin_add) { _, _ -> Options.pin(setting.key, !pinned) }
            }
        }
        .showHere()
}

/** Does [change] and builds the screen again if that changed how it looks. */
fun PageActivity.changeSetting(change: () -> Unit) {
    val look = Theme.key(this)
    change()
    Booster.refresh()
    if (Theme.key(this) != look) recreate()
}

/** Shows [text] with a way to share it. */
fun PageActivity.readText(title: Int, text: String) {
    Ask(this)
        .setTitle(title)
        .setMessage(text)
        .setPositiveButton(say(R.fraction.voice_share)) { _, _ -> if (!shareText(text)) message(R.fraction.voice_share, say(R.string.no_share)) }
        .setNegativeButton(say(R.fraction.close), null)
        .showHere()
}

fun PageActivity.readSettings() = readText(R.string.settings_text, Catalog.text(this))
