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
        button(page, { getString(R.string.preview) }) { preview.show(left = false) }

        heading(page, R.string.volume_keys)
        toggle(page, R.string.key_panel, { Options.keyPanel && KeyService.running != null }) { on ->
            withKeys(on) { Options.keyPanel = on }
        }
        note(page, R.string.key_panel_hint)
        toggle(page, R.string.key_shortcuts, { Options.keyShortcuts && KeyService.running != null }) { on ->
            withKeys(on) { Options.keyShortcuts = on }
        }
        note(page, R.string.key_shortcuts_hint)

        heading(page, R.string.sliders)
        note(page, R.string.sliders_hint)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        findViewById<ViewGroup>(page).addView(list)
        toggle(page, R.string.dual, { Options.dualSlider }) { Options.dualSlider = it }
        note(page, R.string.dual_hint)
        button(page, { getString(R.string.dnd_access) }, {
            !getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        }) { openSetting(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) }
        note(page, R.string.dnd_hint)

        heading(page, R.string.panel_buttons)
        note(page, R.string.panel_buttons_hint)
        buttonList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        findViewById<ViewGroup>(page).addView(buttonList)

        heading(page, R.string.looks)
        fun look(title: Int, names: Int, get: () -> Int, set: (Int) -> Unit) {
            val texts = resources.getStringArray(names)
            choice(page, title, texts.indices.toList(), get, set) { texts[it] }
        }
        look(R.string.look_color, R.array.panel_colors, { Options.panelColor }) { Options.panelColor = it }
        look(R.string.look_light, R.array.panel_lights, { Options.panelLight }) { Options.panelLight = it }
        look(R.string.look_texture, R.array.panel_textures, { Options.panelTexture }) { Options.panelTexture = it }
        look(R.string.look_size, R.array.panel_sizes, { Options.panelSize }) { Options.panelSize = it }
        look(R.string.look_side, R.array.panel_sides, { Options.panelSide }) { Options.panelSide = it }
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
            order(list, Slot.entries, Options.slots, { getString(it.label) }, { it.icon }) { Options.slots = it }
        }
        if (Options.buttons != listedButtons) {
            listedButtons = Options.buttons
            order(buttonList, PanelButton.entries, Options.buttons, { getString(it.label) }, { null }, least = 0) { Options.buttons = it }
        }
        example.refresh()
        super.show()
    }

    /** Explains the accessibility service before Android asks, and switches it off when unused. */
    private fun withKeys(on: Boolean, change: () -> Unit) {
        if (!on) {
            change()
            if (!Options.keyPanel && !Options.keyShortcuts) KeyService.running?.disableSelf()
            return
        }
        if (KeyService.running != null) return change()
        AlertDialog.Builder(this)
            .setTitle(R.string.volume_keys)
            .setMessage(R.string.keys_explanation)
            .setPositiveButton(R.string.go_on) { _, _ ->
                change() // Saved now: the user may not come back here. It works once the service is on.
                openSetting(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            }
            .setNegativeButton(R.string.not_now, null)
            .setOnDismissListener { show() } // Puts the switch back.
            .show()
    }
}
