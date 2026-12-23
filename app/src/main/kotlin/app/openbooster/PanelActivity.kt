// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.AlertDialog
import android.app.NotificationManager
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** The panel's sliders and looks, and what the volume keys do. */
class PanelActivity : PageActivity() {
    private lateinit var list: LinearLayout
    private var listed: List<Slot>? = null
    private val preview by lazy { Panel(this, WindowManager.LayoutParams.TYPE_APPLICATION) }
    /** Turned on once the user has allowed the accessibility service. */
    private var waiting: (() -> Unit)? = null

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
    }

    override fun onStop() {
        preview.hide()
        super.onStop()
    }

    override fun show() {
        // Android may connect the service a moment after the user returns.
        if (KeyService.running != null) waiting?.let {
            waiting = null
            it()
        }
        if (Options.slots != listed) listSlots()
        super.show()
    }

    private fun heading(page: Int, text: Int) = note(page, text).apply {
        textSize = 18f
        setTextColor(themeColor(R.attr.obAccent))
        isAccessibilityHeading = true
        (layoutParams as LinearLayout.LayoutParams).topMargin = (28 * resources.displayMetrics.density).toInt()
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
                waiting = change
                openSetting(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            }
            .setNegativeButton(R.string.not_now, null)
            .setOnDismissListener { show() } // Puts the switch back.
            .show()
    }

    /** Chosen sliders first, in order, then the others. */
    private fun listSlots() {
        val chosen = Options.slots
        listed = chosen
        list.removeAllViews()
        for (slot in chosen + (Slot.entries - chosen.toSet())) {
            val row = layoutInflater.inflate(R.layout.slot_row, list, false)
            list.addView(row)
            val name = getString(slot.label)
            val at = chosen.indexOf(slot)
            row.findViewById<TextView>(R.id.slot_name).apply {
                text = name
                setCompoundDrawablesRelativeWithIntrinsicBounds(getDrawable(slot.icon)?.mutate()?.apply { setTint(themeColor(R.attr.obText)) }, null, null, null)
            }
            fun control(id: Int, description: Int, enabled: Boolean, new: () -> List<Slot>) = row.findViewById<Button>(id).apply {
                contentDescription = getString(description, name)
                isEnabled = enabled
                alpha = if (enabled) 1f else 0.25f
                setOnClickListener { Options.slots = new() }
            }
            fun moved(by: Int) = chosen.toMutableList().apply { add(at + by, removeAt(at)) }
            control(R.id.slot_up, R.string.move_up, at > 0) { moved(-1) }
            control(R.id.slot_down, R.string.move_down, at >= 0 && at < chosen.lastIndex) { moved(+1) }
            control(R.id.slot_toggle, if (at >= 0) R.string.remove_app else R.string.add_slot, at < 0 || chosen.size > 1) {
                if (at >= 0) chosen - slot else chosen + slot
            }.text = if (at >= 0) "×" else "+"
        }
    }
}
