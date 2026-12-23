// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.AlertDialog
import android.content.ClipData
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import kotlin.concurrent.thread

/** Chooses which apps are boosted, and a volume for each. */
class AppsActivity : PageActivity() {
    private lateinit var list: LinearLayout
    private val rows = mutableMapOf<String, () -> Unit>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = openPage(R.string.apps_title)
        toggle(page, R.string.per_app, { Booster.perApp }) { on ->
            Booster.changeApps(perApp = on)
            if (on && !AppSessions.seesAll(this) && !FrontApp.allowed(this)) access()
        }
        note(page, R.string.per_app_hint)
        val reach = note(page, R.string.reach_players)
        reach.setTextColor(themeColor(R.attr.obText))
        updates += {
            reach.setText(
                when {
                    AppSessions.seesAll(this) -> R.string.reach_all
                    FrontApp.allowed(this) -> R.string.reach_front
                    else -> R.string.reach_players
                }
            )
        }
        button(page, { getString(R.string.access) }) { access() }
        button(page, { getString(R.string.use_shizuku) }, { Helper.available && !AppSessions.seesAll(this) }) { useShizuku() }
        val shizuku = findViewById<ViewGroup>(page).run { getChildAt(childCount - 1) }
        updates += { shizuku.visibility = if (shizuku.isEnabled) View.VISIBLE else View.GONE }
        toggle(page, R.string.boost_others, { Booster.boostOthers }) { Booster.changeApps(boostOthers = it) }
        note(page, R.string.boost_others_hint)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        findViewById<ViewGroup>(page).addView(list)
        button(page, { getString(R.string.add_app) }) { addApp() }
    }

    override fun onStart() {
        super.onStart()
        Booster.findApps() // Access may have been granted in the meantime.
    }

    override fun show() {
        val apps = (Booster.playing + Booster.apps.keys.sortedBy { Apps.name(this, it).lowercase() }).distinct()
        if (apps.toSet() != rows.keys) {
            rows.clear()
            list.removeAllViews()
            apps.forEach(::addRow)
        }
        rows.values.forEach { it() }
        super.show()
    }

    private fun addRow(app: String) {
        val row = layoutInflater.inflate(R.layout.app_row, list, false)
        list.addView(row)
        val name = Apps.name(this, app)
        row.findViewById<ImageView>(R.id.icon).setImageDrawable(Apps.icon(this, app))
        val switch = row.findViewById<Switch>(R.id.app_boost)
        val bar = row.findViewById<SeekBar>(R.id.app_volume)
        val value = row.findViewById<TextView>(R.id.app_percent)
        val state = row.findViewById<TextView>(R.id.app_state)
        val remove = row.findViewById<View>(R.id.app_remove)
        switch.isSaveEnabled = false
        bar.isSaveEnabled = false
        switch.text = name
        switch.contentDescription = getString(R.string.boost_app, name)
        bar.contentDescription = getString(R.string.volume_of, name)
        remove.contentDescription = getString(R.string.remove_app, name)
        switch.setOnClickListener { Booster.choose(app, Booster.choiceFor(app).copy(boost = switch.isChecked)) }
        bar.onUserChange { Booster.choose(app, Booster.choiceFor(app).copy(volume = it)) }
        remove.setOnClickListener { Booster.changeApps(apps = Booster.apps - app) }
        rows[app] = {
            val choice = Booster.choiceFor(app)
            switch.isChecked = choice.boost
            bar.progress = choice.volume
            value.text = getString(R.string.percent, choice.volume)
            state.setText(
                when {
                    app in Booster.playing -> R.string.app_playing
                    app in Booster.apps -> R.string.app_quiet
                    else -> R.string.app_quiet
                }
            )
            remove.visibility = if (app in Booster.apps) View.VISIBLE else View.INVISIBLE
            row.alpha = if (Booster.perApp) 1f else 0.5f
        }
    }

    private fun addApp() = thread {
        val apps = Apps.all(this) - Booster.apps.keys
        runOnUiThread {
            if (isFinishing) return@runOnUiThread
            AlertDialog.Builder(this)
                .setTitle(R.string.add_app)
                .setItems(apps.map { Apps.name(this, it) }.toTypedArray()) { _, i ->
                    // Choosing one app usually means treating it differently from the rest.
                    Booster.choose(apps[i], AppChoice(!Booster.boostOthers))
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    /** Explains the two ways to reach more apps. */
    private fun access() {
        val command = AppSessions.command(this)
        AlertDialog.Builder(this)
            .setTitle(R.string.access)
            .setMessage(getString(R.string.access_hint, command))
            .setPositiveButton(R.string.usage_access) { _, _ -> openSetting(Settings.ACTION_USAGE_ACCESS_SETTINGS, forThisApp = true) }
            .setNeutralButton(R.string.copy_command) { _, _ ->
                clipboard().setPrimaryClip(ClipData.newPlainText("adb", command))
                toast(R.string.command_copied)
            }
            .setNegativeButton(R.string.not_now, null)
            .show()
    }

    /** With Shizuku no computer is needed. */
    private fun useShizuku() = Helper.use(this, { it.seeApps(packageName) }) { worked ->
        toast(if (worked == true) R.string.together_done else R.string.together_failed)
        Booster.findApps()
        show()
    }
}
