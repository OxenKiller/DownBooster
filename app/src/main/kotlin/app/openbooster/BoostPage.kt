// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/** The Boost page, shared by the main screen and the preview in [CustomizeActivity]. */
abstract class BoostPage : PageActivity() {
    protected val power by lazy { findViewById<Switch>(R.id.power) }
    protected val boost by lazy { findViewById<KnobView>(R.id.boost) }
    private val limitNote by lazy { findViewById<View>(R.id.limit_note) }

    /** Fills the sections that aren't complete in the layout, and keeps them in the user's order. */
    protected fun addSections(choosePreset: () -> Unit) {
        slider(
            R.id.volume_slot, R.string.media_volume, 0..audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 1,
            { audio.getStreamVolume(AudioManager.STREAM_MUSIC) }, { setVolume(it) }, { Options.volumeStep },
        ) { it.toString() }
        for (section in listOf(Section.RING, Section.NOTIFICATION, Section.ALARM)) {
            val stream = Slot.valueOf(section.name).stream ?: continue
            slider(
                section.view, section.label, audio.getStreamMinVolume(stream)..audio.getStreamMaxVolume(stream), 1,
                { audio.getStreamVolume(stream) }, { setVolume(it, stream) }, { Options.volumeStep },
            ) { it.toString() }
        }
        button(R.id.section_presets, { getString(R.string.section_presets) }, action = choosePreset)
        bassKnobs(R.id.section_bass)
        updates += ::arrange
        updates += ::arrangeTabs
    }

    protected fun canListen() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private var arranged: List<Section>? = null

    /** Puts the parts of the page in the user's order and leaves out the rest. */
    private fun arrange() {
        val wanted = Options.sections
        if (wanted == arranged) return
        arranged = wanted
        val page = findViewById<ViewGroup>(R.id.page_boost)
        val views = Section.entries.associateWith { sectionViews.getOrPut(it) { page.findViewById(it.view) } }
        views.values.forEach(page::removeView)
        wanted.forEachIndexed { i, section -> page.addView(views.getValue(section), i) }
    }

    private var arrangedTabs: List<Tab>? = null

    /** Hidden tabs stay in the row, unseen, so that they can still be found. */
    private fun arrangeTabs() {
        val wanted = Options.tabs
        if (wanted == arrangedTabs) return
        arrangedTabs = wanted
        val buttons = Tab.entries.associateWith { findViewById<View>(it.button) }
        val row = buttons.getValue(Tab.BOOST).parent as ViewGroup
        row.removeAllViews()
        for (tab in wanted + (Tab.entries - wanted.toSet())) row.addView(buttons.getValue(tab).apply {
            visibility = if (tab in wanted) View.VISIBLE else View.GONE
        })
    }

    protected fun sectionView(section: Section) = sectionViews[section]

    /** Kept here because views left out can't be found on the page any more. */
    private val sectionViews = mutableMapOf<Section, View>()

    override fun show() {
        val sound = Booster.sound
        power.isChecked = Booster.on
        power.text = if (Booster.bypassed) getString(R.string.paused)
        else getString(if (Booster.on) R.string.on_for else R.string.off_for, getString(Booster.output.label))
        findViewById<Button>(R.id.compare).apply {
            visibility = if (Booster.on) View.VISIBLE else View.INVISIBLE
            setText(if (Booster.bypassed) R.string.hear_boosted else R.string.hear_original)
        }

        boost.max = Booster.maxBoost * 2
        boost.value = Math.round(sound.boost * 2)
        boost.text = getString(R.string.db, sound.boost)
        boost.smallText = getString(R.string.percent, 100 + Math.round(sound.boost * 100 / Booster.maxBoost))
        boost.lit = Booster.on && !Booster.bypassed
        limitNote.visibility =
            if (Booster.on && sound.boost > Booster.WARN_ABOVE_DB) View.VISIBLE else View.INVISIBLE
        super.show()
    }

    /** Bass, sub-bass and virtualizer, with the reason when one can't be used. */
    protected fun bassKnobs(page: Int) {
        val row = LinearLayout(this)
        findViewById<ViewGroup>(page).addView(row)
        val reasons = note(page, R.string.headphone_hint)
        val missing = listOf(
            knob(row, R.string.bass, R.string.bass_help, { Booster.sound.bass }, { Booster.sound.copy(bass = it) }) {
                Effects.missing(Kind.BASS, usesDynamics())
            },
            knob(row, R.string.sub_bass, R.string.sub_bass_help, { Booster.sound.subBass }, { Booster.sound.copy(subBass = it) }) {
                if (usesDynamics()) null else R.string.sub_needs_dynamics
            },
            knob(row, R.string.surround, R.string.surround_help, { Booster.sound.surround }, { Booster.sound.copy(surround = it) }) {
                Effects.missing(Kind.SURROUND, usesDynamics())
            },
        )
        updates += {
            val idle = R.string.surround_idle.takeIf { Booster.surroundIdle }
            reasons.text = (missing.mapNotNull { it() } + listOfNotNull(idle)).joinToString("\n\n") { getString(it) }
            reasons.visibility = if (reasons.text.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    protected fun usesDynamics() = (Booster.activeEngine ?: Booster.engine) == Engine.DYNAMICS

    /** Adds a knob from 0 to 100%. Returns why the phone can't do it, or null, like [missing]. */
    private fun knob(
        row: LinearLayout, label: Int, help: Int, get: () -> Int, with: (Int) -> Sound, missing: () -> Int?,
    ): () -> Int? {
        val view = layoutInflater.inflate(R.layout.knob, row, false).also(row::addView)
        val knob = view.findViewById<KnobView>(R.id.knob)
        knob.contentDescription = getString(label)
        knob.max = 20
        knob.onTurn = {
            tick(knob)
            set(with(it * 5))
        }
        view.findViewById<Button>(R.id.help).apply {
            text = getString(R.string.help_label, getString(label))
            contentDescription = getString(R.string.help_for, getString(label))
            setOnClickListener { message(label, getString(help)) }
        }
        updates += {
            knob.isEnabled = missing() == null && Booster.sound.eqOn
            knob.alpha = if (knob.isEnabled) 1f else 0.4f
            knob.lit = get() > 0
            knob.value = get() / 5
            knob.text = getString(R.string.percent, get())
        }
        return missing
    }
}
