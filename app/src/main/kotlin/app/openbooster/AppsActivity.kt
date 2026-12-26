// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.ClipData
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import kotlin.concurrent.thread

/** Chooses which apps are boosted, and a volume for each. */
class AppsActivity : PageActivity() {
    private lateinit var list: LinearLayout
    private val rows = mutableMapOf<String, () -> Unit>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = openPage(R.fraction.apps_title)
        toggle(page, R.string.per_app, { Booster.perApp }) { on ->
            Booster.changeApps(perApp = on)
            if (on && !AppSessions.seesAll(this) && !FrontApp.allowed(this)) access()
        }
        val explanation = note(page, R.string.per_app_hint)
        val others = add(page, R.layout.others_row)
        val switch = others.findViewById<Switch>(R.id.others)
        switch.isSaveEnabled = false
        switch.setOnClickListener { Booster.changeApps(boostOthers = switch.isChecked) }
        switch.countEveryTap()
        click(R.id.add_app) { addApp() }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        findViewById<ViewGroup>(page).addView(list)

        val reach = group(page, "reach", R.string.access, R.drawable.ic_apps) {
            say(
                when {
                    AppSessions.seesAll(this) -> R.string.reach_all
                    FrontApp.allowed(this) -> R.string.reach_front
                    else -> R.string.reach_players
                }
            )
        }
        val reachCard = findViewById<View>(reach).parent as View
        button(reach, { say(R.string.access_ways) }) { access() }
        val shizuku = button(reach, { say(R.string.use_shizuku) }, { Helper.available && !AppSessions.seesAll(this) }) { useShizuku() }
        note(reach, R.string.boost_others_hint)
        updates += {
            switch.put(Booster.boostOthers)
            shizuku.visibility = if (shizuku.isEnabled) View.VISIBLE else View.GONE
            explanation.visibility = if (Booster.perApp) View.GONE else View.VISIBLE
            for (part in listOf(others, list, reachCard)) part.visibility = if (Booster.perApp) View.VISIBLE else View.GONE
        }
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
        val bar = row.findViewById<LevelBar>(R.id.app_volume)
        bar.form = LevelBar.Form.WIDE
        bar.name = say(R.string.volume)
        val state = row.findViewById<TextView>(R.id.app_state)
        val remove = row.findViewById<View>(R.id.app_remove)
        val preset = row.findViewById<Button>(R.id.app_preset)
        preset.setOnClickListener { choosePreset(app, name) }
        switch.isSaveEnabled = false
        switch.text = name
        switch.contentDescription = say(R.string.boost_app, name)
        bar.contentDescription = say(R.string.volume_of, name)
        remove.contentDescription = say(R.string.remove_app, name)
        switch.setOnClickListener { Booster.choose(app, Booster.choiceFor(app).copy(boost = switch.isChecked)) }
        switch.countEveryTap()
        bar.onSlide = {
            Booster.choose(app, Booster.choiceFor(app).copy(volume = it))
        }
        remove.setOnClickListener { Booster.changeApps(apps = Booster.apps - app) }
        rows[app] = {
            val choice = Booster.choiceFor(app)
            switch.put(choice.boost)
            bar.value = choice.volume
            bar.text = say(R.string.percent, choice.volume)
            val its = choice.preset?.let { id -> Presets.all(this).find { it.id == id } }
            preset.put(setting(R.fraction.equalizer, its?.name ?: say(R.string.app_preset_same)))
            state.text = say(R.string.app_playing)
            state.visibility = if (app in Booster.playing) View.VISIBLE else View.GONE
            remove.visibility = if (app in Booster.apps) View.VISIBLE else View.INVISIBLE
        }
    }

    private fun choosePreset(app: String, name: String) {
        val now = Booster.choiceFor(app).preset
        val presets = Presets.all(this).filter { it.curve.isNotEmpty() && (!it.details.archived || it.id == now) }
        Ask(this).setTitle(name)
            .setSingleChoiceItems((listOf(say(R.string.app_preset_same)) + presets.map { it.name }).toTypedArray(), presets.indexOfFirst { it.id == now } + 1) { dialog, i ->
                Booster.choose(app, Booster.choiceFor(app).copy(preset = presets.getOrNull(i - 1)?.id))
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null).showHere()
    }

    private fun addApp() = thread {
        val work = if (AppSessions.seesAll(this)) WorkApps.read(this).sortedBy { Apps.name(this, it).lowercase() } else emptyList()
        val apps = Apps.all(this) + work - Booster.apps.keys
        runOnUiThread {
            if (isFinishing) return@runOnUiThread
            Ask(this)
                .setTitle(R.string.add_app)
                .setItems(apps.map { Apps.name(this, it) }.toTypedArray()) { _, i ->
                    // Choosing one app usually means treating it differently from the rest.
                    Booster.choose(apps[i], AppChoice(!Booster.boostOthers))
                }
                .setNegativeButton(android.R.string.cancel, null)
                .showHere()
        }
    }

    /** Explains the two ways to reach more apps. */
    private fun access() {
        val command = AppSessions.command(this)
        Ask(this)
            .setTitle(R.string.access)
            .setMessage(say(R.string.access_hint, command))
            .setPositiveButton(R.string.usage_access) { _, _ -> openSetting(Settings.ACTION_USAGE_ACCESS_SETTINGS, forThisApp = true) }
            .setNeutralButton(R.string.copy_command) { _, _ ->
                clipboard().setPrimaryClip(ClipData.newPlainText("adb", command))
                toast(R.string.command_copied)
            }
            .setNegativeButton(R.string.not_now, null)
            .showHere()
    }

    /** With Shizuku no computer is needed. */
    private fun useShizuku() = Helper.use(this, { it.seeApps(packageName) }) { worked ->
        toast(if (worked == true) R.string.together_done else R.string.together_failed)
        Booster.findApps()
        show()
    }
}
