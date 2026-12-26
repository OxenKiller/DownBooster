// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.os.Bundle
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/** What the main screen has for easier use and for looks. None of it exists until it is turned on or its card is opened. */
abstract class ExtrasPage : SafetyPage() {
    /** The id of the button of the open tab. */
    protected var tab = 0

    protected abstract fun openTab(id: Int)

    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        if (Looks.lizard) addLizard()
    }

    private fun addLizard() {
        val page = findViewById<ViewGroup>(R.id.page_boost)
        val lizard = LizardView(this)
        page.addView(
            lizard, page.indexOfChild(findViewById(R.id.customize)),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
        )
        val show = {
            val db = Booster.sound.boost
            lizard.show(Booster.on && !Booster.bypassed, db / Booster.maxBoost, Booster.on && db > Booster.WARN_ABOVE_DB)
        }
        updates += show
        show()
    }

    // Tabs without the buttons

    private val swipe by lazy { Swipe(this, ::nextTab) }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (!Looks.swipe) return super.dispatchTouchEvent(event)
        return when (swipe.look(event)) {
            Swipe.Touch.PASS -> super.dispatchTouchEvent(event)
            Swipe.Touch.HELD -> true
            Swipe.Touch.SWIPED -> {
                // Or the button that the finger started on would count it as a tap.
                val end = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                super.dispatchTouchEvent(end)
                end.recycle()
                true
            }
        }
    }

    /** Settings come after the last tab, at the side where their button is. */
    private fun nextTab(moved: Int): Boolean {
        val tabs = wantedTabs
        val leftToRight = window.decorView.layoutDirection == View.LAYOUT_DIRECTION_LTR
        val at = tabs.indexOfFirst { it.button == tab } + if (leftToRight) -moved else moved
        openTab((tabs.getOrNull(at) ?: return false).button)
        return true
    }

    override fun onKeyShortcut(code: Int, event: KeyEvent): Boolean {
        val tab = wantedTabs.getOrNull(code - KeyEvent.KEYCODE_1)
        if (tab == null || !event.hasModifiers(KeyEvent.META_CTRL_ON)) return super.onKeyShortcut(code, event)
        openTab(tab.button)
        return true
    }

    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        data += KeyboardShortcutGroup(say(R.string.tabs), wantedTabs.mapIndexed { i, tab ->
            KeyboardShortcutInfo(say(tab.label), KeyEvent.KEYCODE_1 + i, KeyEvent.META_CTRL_ON)
        })
    }

    // Cards on the Settings page

    protected fun addEasier() {
        val card = group(R.id.page_settings, "easier", R.string.easier, R.drawable.ic_easier) { say(R.string.easier_about) }
        fun rebuilding(label: Int, get: () -> Boolean, set: (Boolean) -> Unit) = toggle(card, label, get) {
            set(it)
            recreate()
        }
        whenOpen(card) {
            addCalmer(card)
            rebuilding(R.string.high_contrast, { Looks.sharp }) { Looks.sharp = it }
            val sizes = list(R.array.control_sizes)
            choice(card, R.string.control_size, sizes.indices.toList(), { Looks.size }, {
                Looks.size = it
                recreate()
            }) { sizes[it.coerceIn(sizes.indices)] }
            note(card, R.string.control_size_hint)
            rebuilding(R.string.one_handed, { Looks.oneHanded }) { Looks.oneHanded = it }
            note(card, R.string.one_handed_hint)
            toggle(card, R.string.swipe_tabs, { Looks.swipe }) { Looks.swipe = it }
            note(card, R.string.swipe_tabs_hint)
            rebuilding(R.string.columns, { Looks.columns }) { Looks.columns = it }
            note(card, R.string.columns_hint)
            rebuilding(R.string.safe_meters, { Looks.safeMeters }) { Looks.safeMeters = it }
            note(card, R.string.safe_meters_hint)
            status(card, R.string.keyboard_hint)
        }
    }

    /** How the boost is written, for the card about the look. */
    protected fun addNumbers(look: Int) {
        toggle(look, R.string.percent_first, { Looks.percentFirst }) {
            Looks.percentFirst = it
            BoosterWidget.refresh(this)
        }
        toggle(look, R.string.decimals, { Looks.decimals }) {
            Looks.decimals = it
            BoosterWidget.refresh(this)
        }
    }
}
