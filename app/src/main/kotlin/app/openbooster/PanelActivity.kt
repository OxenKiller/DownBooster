// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.AlertDialog
import android.app.NotificationManager
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout

/** The panel's sliders and looks, and what the volume keys do. */
class PanelActivity : PageActivity() {
    private lateinit var list: LinearLayout
    private var listed: List<Slot>? = null
    private lateinit var buttonList: LinearLayout
    private var listedButtons: List<PanelButton>? = null
    private val preview by lazy { Panel(this, WindowManager.LayoutParams.TYPE_APPLICATION) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = openPage(R.string.panel_title)
        note(page, R.string.panel_hint)
        button(page, { say(R.string.preview) }) { preview.show(left = false) }
        button(page, { say(R.string.controls_title) }) { open(ControlsActivity::class.java) }

        val keys = group(page, "keys", R.string.volume_keys, R.drawable.ic_volume) { say(R.string.group_keys_about) }
        toggle(keys, R.string.key_panel, { Options.keyPanel && KeyService.running != null }) { on ->
            withKeys(on) { Options.keyPanel = on }
        }
        note(keys, R.string.key_panel_hint)
        toggle(keys, R.string.key_app, { Options.keyApp }) { Options.keyApp = it }
        note(keys, R.string.key_app_hint)
        toggle(keys, R.string.key_shortcuts, { Options.keyShortcuts && KeyService.running != null }) { on ->
            withKeys(on) { Options.keyShortcuts = on }
        }
        note(keys, R.string.key_shortcuts_hint)

        val actions = QuickAction.entries
        choice(keys, R.string.key_both, actions.indices.toList(), { if (KeyService.running == null) 0 else Controls.keyBoth.ordinal }, {
            withKeys(it > 0) { Controls.keyBoth = actions[it] }
        }) { say(actions[it].label) }
        note(keys, R.string.key_both_hint)

        val sliders = group(page, "sliders", R.string.sliders, R.drawable.ic_panel) { say(R.string.group_sliders_about) }
        note(sliders, R.string.sliders_hint)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        findViewById<ViewGroup>(sliders).addView(list)
        toggle(sliders, R.string.dual, { Options.dualSlider }) { Options.dualSlider = it }
        note(sliders, R.string.dual_hint)
        toggle(sliders, R.string.panel_eq, { Controls.panelEq }) { Controls.panelEq = it }
        note(sliders, R.string.panel_eq_hint)
        toggle(sliders, R.string.panel_lock, { Controls.panelLocked }) { Controls.panelLocked = it }
        note(sliders, R.string.panel_lock_hint)
        button(sliders, { say(R.string.dnd_access) }, {
            !getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        }) { openSetting(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) }
        note(sliders, R.string.dnd_hint)

        val buttons = group(page, "buttons", R.string.panel_buttons, R.drawable.ic_tabs) { say(R.string.group_sliders_about) }
        note(buttons, R.string.panel_buttons_hint)
        buttonList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        findViewById<ViewGroup>(buttons).addView(buttonList)

        val looks = group(page, "looks", R.string.looks, R.drawable.ic_look) { say(R.string.group_looks_about) }
        fun look(title: Int, names: Int, get: () -> Int, set: (Int) -> Unit) {
            val texts = resources.getStringArray(names)
            choice(looks, title, texts.indices.toList(), get, set) { texts[it] }
        }
        look(R.string.look_color, R.array.panel_colors, { Options.panelColor }) {
            Theme.paint(this, Part.PANEL_ACCENT, null) // It would hide the choice.
            Options.panelColor = it
            recreate()
        }
        look(R.string.look_light, R.array.panel_lights, { Options.panelLight }) { Options.panelLight = it }
        look(R.string.look_texture, R.array.panel_textures, { Options.panelTexture }) { Options.panelTexture = it }
        look(R.string.look_size, R.array.panel_sizes, { Options.panelSize }) { Options.panelSize = it }
        look(R.string.look_side, R.array.panel_sides, { Options.panelSide }) { Options.panelSide = it }
        choice(looks, R.string.panel_time, listOf(0, 2, 4, 8, 15, 30), { Controls.panelSeconds }, { Controls.panelSeconds = it }) {
            if (it == 0) say(R.string.panel_time_auto) else say(R.string.seconds, it)
        }
        note(looks, R.string.panel_time_hint)
        val exact = group(page, "panelColors", R.string.exact_colors, R.drawable.ic_look) { say(R.string.exact_panel_about) }
        for (part in Part.entries) if (part.place == Part.Place.PANEL || part.place == Part.Place.FLOAT) colorRow(exact, part)
        pinPreview(example.embed(), 0.6f, fullWidth = false)
    }

    private val example by lazy { Panel(this, WindowManager.LayoutParams.TYPE_APPLICATION) }

    override fun onStop() {
        preview.hide()
        super.onStop()
    }

    override fun show() {
        if (Options.slots != listed) {
            listed = Options.slots
            order(list, Slot.entries, Options.slots, { say(it.label) }, { it.icon }) { Options.slots = it }
        }
        if (Options.buttons != listedButtons) {
            listedButtons = Options.buttons
            order(buttonList, PanelButton.entries, Options.buttons, { say(it.label) }, { null }, least = 0) { Options.buttons = it }
        }
        example.refresh()
        super.show()
    }

    /** Explains the accessibility service before Android asks, and switches it off when unused. */
    private fun withKeys(on: Boolean, change: () -> Unit) {
        if (!on) {
            change()
            if (!Options.keyPanel && !Options.keyShortcuts && Controls.keyBoth == QuickAction.NONE) KeyService.running?.disableSelf()
            return
        }
        if (KeyService.running != null) return change()
        AlertDialog.Builder(this)
            .setTitle(R.string.volume_keys)
            .setMessage(say(R.string.keys_explanation))
            .setPositiveButton(R.string.go_on) { _, _ ->
                change() // Saved now: the user may not come back here. It works once the service is on.
                openSetting(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            }
            .setNegativeButton(R.string.not_now, null)
            .setOnDismissListener { show() } // Puts the switch back.
            .show()
    }
}
