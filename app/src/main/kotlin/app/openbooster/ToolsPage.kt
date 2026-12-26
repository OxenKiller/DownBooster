// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import kotlin.math.roundToInt

/** What the cards with sound tools share. Each kind of tool has a file of its own; [ToolsActivity] puts them together. */
abstract class ToolsPage : SoundActivity() {
    /** What can play besides a [SoundTest]. */
    protected enum class Play { TONE, HEARING, EYE, PLAIN, PRESET, FIRST, SECOND, QUIZ_PLAIN, QUIZ_CHANGED, CLIP_BEFORE, CLIP_AFTER, METRONOME, TUNING, SYNTH, NOISE }

    protected val sample = Sample()

    /** Starts [what], or stops it. The text says which. */
    protected fun playButton(parent: Int, what: Any, label: Int, enabled: () -> Boolean = { true }, start: () -> Unit) =
        button(parent, { say(if (sounding == what) R.string.stop else label) }, enabled) { if (sounding == what) stopSound() else start() }

    protected fun testButton(parent: Int, test: SoundTest, label: Int, start: () -> Unit = { start(test) }) =
        button(parent, { say(if (test.running) R.string.stop else label) }) { if (test.running) stopSound() else start() }

    /** A text that changes. Screen readers read it aloud then. */
    protected fun report(parent: Int, text: () -> String) {
        val view = note(parent, R.string.tools_nothing_yet)
        view.setTextColor(themeColor(R.attr.obText))
        view.textSize = 16f
        view.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        update(parent) {
            val now = text()
            view.put(now)
            view.visibility = if (now.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    // How loud. Every visit starts quietly again.

    private var loudness = 30
    protected val levelDb get() = -60 + loudness / 2f

    protected fun loudness(parent: Int) = slider(parent, R.string.tools_loudness, 0..100, 5, { loudness }, {
        loudness = it
        (wave as? Leveled)?.levelDb = levelDb
        show()
    }) { "$it%" }

    // Suggested curves

    /** Shows a curve and lets the user take it over. */
    protected fun suggestion(card: Int, curve: () -> List<Pair<Float, Float>>) {
        val density = resources.displayMetrics.density
        val view = EqView(this, null).apply {
            isEnabled = false // Only shows it.
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (150 * density).toInt()).apply { topMargin = (12 * density).toInt() }
        }
        findViewById<ViewGroup>(card).addView(view)
        fun gains(bands: EqBands) = Eq.interpolate(curve(), bands.hz).map { ((it * 2).roundToInt() / 2f).coerceIn(bands.minDb, bands.maxDb) }
        /** The sound from before, and where. */
        var before: Pair<String, Sound>? = null
        val use = button(card, { say(R.string.tools_use_curve) }) {
            val bands = Booster.eqBands ?: return@button toast(R.fraction.eq_missing)
            before = Booster.place to Booster.sound
            set(Booster.sound.copy(eq = gains(bands), eqOn = true))
            toast(R.string.tools_curve_used)
        }
        val undo = button(card, { say(R.fraction.undo) }) {
            before?.let { (_, its) -> set(Booster.sound.copy(eq = its.eq, eqOn = its.eqOn)) }
            before = null
            show()
        }
        val save = button(card, { say(R.fraction.save_preset) }) {
            val bands = Booster.eqBands ?: return@button toast(R.fraction.eq_missing)
            val gains = gains(bands)
            askName(R.fraction.save, R.string.save_hint) {
                val name = PresetText.clean(it)
                Presets.init(this)
                if (name.isNotEmpty()) Presets.put(name, gains, null)
            }
        }
        update(card) {
            val points = curve()
            val bands = Booster.eqBands
            val some = points.isNotEmpty() && bands != null
            for (v in listOf(view, use, save)) v.visibility = if (some) View.VISIBLE else View.GONE
            undo.visibility = if (before?.first == Booster.place) View.VISIBLE else View.GONE
            if (some && bands != null) {
                if (view.bands.hz != bands.hz) view.bands = bands
                view.gains = gains(bands)
                view.contentDescription = Eq.format(view.gains, bands)
            }
        }
    }
}
