// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.AlertDialog
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.LinearLayout
import kotlin.enums.EnumEntries

/** The floating button, notification, tiles, widgets and gestures. */
class ControlsActivity : PageActivity() {
    private lateinit var noteList: LinearLayout
    private var listed: List<NoteButton>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = openPage(R.string.controls_title)
        val presets = button(page, { say(R.string.preset_cycle) }) { QuickPresets.choose(this) }
        presets.isEnabled = Booster.eqBands != null
        note(page, R.string.preset_cycle_hint)
        toggle(page, R.string.confirm_off, { Controls.confirmOff }) { Controls.confirmOff = it }
        note(page, R.string.confirm_off_hint)

        val floating = group(page, "floatMore", R.string.controls_floating, R.drawable.ic_panel) { say(R.string.controls_floating_about) }
        whenOpen(floating) {
            pick(floating, R.string.float_shape, FloatShape.entries, { Controls.floatShape }, { Controls.floatShape = it }) { it.label }
            choice(floating, R.string.float_idle, listOf(100, 60, 40, 20), { Controls.floatIdle }, { Controls.floatIdle = it }) {
                if (it == 100) say(R.string.float_no_fade) else say(R.string.percent, it)
            }
            pick(floating, R.string.float_double, QuickAction.entries, { Controls.floatDouble }, { Controls.floatDouble = it }) { it.label }
            note(floating, R.string.float_double_hint)
            toggle(floating, R.string.float_swipe, { Controls.floatSwipe }) { Controls.floatSwipe = it }
            note(floating, R.string.float_swipe_hint)
            toggle(floating, R.string.float_per_app, { Controls.floatPerApp && FrontApp.allowed(this) }, ::setPerApp)
            note(floating, R.string.float_per_app_hint)
        }

        val notes = group(page, "note", R.string.controls_note, R.drawable.ic_notification) { say(R.string.controls_note_about) }
        whenOpen(notes) {
            pick(notes, R.string.note_style, NoteStyle.entries, { Controls.noteStyle }, { Controls.noteStyle = it }) { it.label }
            pick(notes, R.string.note_tap, NoteTap.entries, { Controls.noteTap }, { Controls.noteTap = it }) { it.label }
            pick(notes, R.string.note_lock, LockScreen.entries, { Controls.lockScreen }, { Controls.lockScreen = it }) { it.label }
            note(notes, R.string.note_lock_hint)
            note(notes, R.string.note_buttons_hint)
            noteList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            findViewById<ViewGroup>(notes).addView(noteList)
            update(notes) { listButtons() }
        }

        val tiles = group(page, "tiles", R.string.controls_tiles, R.drawable.ic_apps) { say(R.string.controls_tiles_about) }
        whenOpen(tiles) {
            toggle(tiles, R.string.tile_app, { Controls.tileOpensApp }) { Controls.tileOpensApp = it }
            note(tiles, R.string.tile_hint)
            slider(tiles, R.string.widget_solid, 0..100, 10, { Controls.widgetSolid }, {
                Controls.widgetSolid = it
                BoosterWidget.refresh(this)
            }) { say(R.string.percent, it) }
            note(tiles, R.string.widget_hint)
        }

        val gestures = group(page, "gestures", R.string.controls_gestures, R.drawable.ic_volume) { say(R.string.controls_gestures_about) }
        whenOpen(gestures) {
            toggle(gestures, R.string.shake, { Controls.shakeMutes }) { if (!it || hasSensor()) Controls.shakeMutes = it }
            note(gestures, R.string.shake_hint)
            pick(gestures, R.string.face_down, FaceDown.entries, { Controls.faceDown }, {
                if (it == FaceDown.NOTHING || hasSensor()) Controls.faceDown = it
            }) { it.label }
            note(gestures, R.string.face_hint)
        }
    }

    private fun <T : Enum<T>> pick(parent: Int, title: Int, all: EnumEntries<T>, get: () -> T, set: (T) -> Unit, label: (T) -> Int) =
        choice(parent, title, all.indices.toList(), { get().ordinal }, { set(all[it]) }) { say(label(all[it])) }

    private fun hasSensor(): Boolean {
        val has = Motion.available(this)
        if (!has) toast(R.string.motion_missing)
        show() // Puts the switch back.
        return has
    }

    private fun setPerApp(on: Boolean) {
        if (!on || FrontApp.allowed(this)) {
            Controls.floatPerApp = on
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.usage_access)
            .setMessage(say(R.string.float_per_app_access))
            .setPositiveButton(R.string.go_on) { _, _ ->
                Controls.floatPerApp = true // Works once Android has the permission.
                openSetting(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            }
            .setNegativeButton(R.string.not_now, null)
            .setOnDismissListener { show() } // Puts the switch back.
            .show()
    }

    private fun listButtons() {
        if (Controls.noteButtons == listed) return
        listed = Controls.noteButtons
        order(noteList, NoteButton.entries, Controls.noteButtons, { say(it.label) }, { null }, least = 0) {
            if (it.size > NoteButton.MOST) toast(R.string.note_full) else Controls.noteButtons = it
        }
    }
}
