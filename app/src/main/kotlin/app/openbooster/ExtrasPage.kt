// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.random.Random

/** What the main screen has for easier use, for looks and for fun. None of it exists until it is turned on or its card is opened. */
abstract class ExtrasPage : SafetyPage() {
    /** The id of the button of the open tab. */
    protected var tab = 0

    protected abstract fun openTab(id: Int)

    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        if (Looks.lizard) addLizard()
        if (savedInstanceState != null) return
        if (Looks.intro) Overlay.intro(this)
        if (Looks.seasons) Overlay.season(this)
        if (Looks.surprises && Random.nextInt(8) == 0) toast(R.string.loading_joke)
    }

    override fun onStart() {
        super.onStart()
        if (Looks.stats) tellAwards()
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
            val sizes = resources.getStringArray(R.array.control_sizes)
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
            note(card, R.string.keyboard_hint)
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

    /** One button for all cards of the settings. */
    protected fun addOpenAll() {
        fun allOpen() = Options.openGroups.containsAll(cards)
        button(R.id.page_settings, { say(if (allOpen()) R.string.close_all else R.string.open_all) }) {
            Options.openGroups = if (allOpen()) Options.openGroups - cards else Options.openGroups + cards
        }
    }

    protected fun addFun() {
        val card = group(R.id.page_settings, "fun", R.string.fun_title, R.drawable.ic_fun) { say(R.string.fun_about) }
        whenOpen(card) {
            toggle(card, R.string.eleven, { Looks.eleven }) {
                Looks.eleven = it
                BoosterWidget.refresh(this)
            }
            note(card, R.string.eleven_hint)
            choice(card, R.string.knob_sound, KnobSound.LABELS.indices.toList(), { Looks.knobSound }, {
                Looks.knobSound = it
                KnobSound.turned(this) // To try it.
            }) { say(KnobSound.LABELS.getOrElse(it) { R.string.off }) }
            note(card, R.string.knob_sound_hint)
            toggle(card, R.string.stats, { Looks.stats }) {
                if (it) Stats.start() else Stats.stop()
                Looks.stats = it
            }
            note(card, R.string.stats_hint)
            button(card, { say(R.string.stats_show) }, { Looks.stats }) { showStats() }
            toggle(card, R.string.confetti, { Looks.confetti }) {
                Looks.confetti = it
                if (it) Overlay.confetti(this)
            }
            toggle(card, R.string.surprises, { Looks.surprises }) { Looks.surprises = it }
            note(card, R.string.surprises_hint)
            toggle(card, R.string.haiku, { Looks.haiku }) { Looks.haiku = it }
            note(card, R.string.haiku_hint)
            button(card, { say(R.string.cookie) }) { openCookie() }
            button(card, { say(R.string.go_listen) }) { goListen() }
            button(card, { say(R.string.credits) }) { rollCredits() }
        }
    }

    private fun showStats() {
        Stats.count()
        tellAwards()
        val minutes = Stats.count(Stats.Count.SECONDS) / 60
        val lines = listOf(
            say(R.string.stats_time, minutes / 60, minutes % 60),
            say(R.string.stats_starts, Stats.count(Stats.Count.STARTS)),
            say(R.string.stats_cookies, Stats.count(Stats.Count.COOKIES)),
            say(R.string.stats_pats, Stats.count(Stats.Count.PATS)),
        )
        val awards = Stats.Award.entries.map {
            say(if (it.earned) R.string.award_line else R.string.award_open_line, say(it.label), say(it.about))
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.stats)
            .setMessage(lines.joinToString("\n") + "\n\n" + awards.joinToString("\n"))
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.stats_forget) { _, _ -> Stats.forget() }
            .showHere()
    }

    private fun tellAwards() {
        val new = Stats.fresh().ifEmpty { return }
        Toast.makeText(this, say(R.string.award_new, new.joinToString { say(it.label) }), Toast.LENGTH_LONG).show()
        if (Looks.confetti) Overlay.confetti(this)
    }

    /** Like at the end of a film. */
    private fun rollCredits() {
        val dialog = AlertDialog.Builder(this).setTitle(R.string.credits).setMessage(say(R.string.credits_text))
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.credits_melody, null)
            .setOnDismissListener { SillySound.MELODY.stop() }
            .showHere() ?: return
        // Set here, or the button would close the credits.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { SillySound.MELODY.play(this) }
        val text = dialog.findViewById<TextView>(android.R.id.message) ?: return
        text.gravity = Gravity.CENTER_HORIZONTAL
        if (Stillness.wanted()) return
        text.post {
            text.translationY = text.height.toFloat()
            text.animate().translationY(0f).setDuration(9000).setInterpolator(LinearInterpolator()).start()
        }
    }

    private var surprised: Float? = null

    /** Called when the boost was changed with the dial. Each surprise needs a new way there. */
    protected fun surprise() {
        val boost = Booster.sound.boost
        if (boost == surprised) return
        surprised = boost
        if (!Looks.surprises || !Booster.on) return
        if (boost == Booster.maxBoost.toFloat()) {
            SillySound.DRUMS.play(this)
            toast(R.string.neighbors)
        } else if (boost == 0f) Overlay.disco(this)
    }

    private fun openCookie() {
        Stats.add(Stats.Count.COOKIES)
        message(R.string.cookie_title, resources.getStringArray(R.array.cookies).random())
        if (Looks.stats) tellAwards()
    }

    /** The best page of the app is the one that sends people away from it. */
    private fun goListen() {
        AlertDialog.Builder(this)
            .setTitle(R.string.go_listen)
            .setMessage(say(R.string.go_listen_text))
            .setPositiveButton(R.string.listen_open) { _, _ ->
                try {
                    startActivity(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: ActivityNotFoundException) {
                    toast(R.string.listen_missing)
                }
            }
            .setNegativeButton(android.R.string.ok, null)
            .showHere()
    }
}
