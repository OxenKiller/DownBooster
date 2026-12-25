// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.view.View
import android.view.ViewGroup
import android.view.ViewStub
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** The Boost page, shared by the main screen and the preview in [CustomizeActivity]. */
abstract class BoostPage : PageActivity() {
    protected val power by lazy { findViewById<Switch>(R.id.power).apply { keepWordsWhole() } }
    protected val boost by lazy { findViewById<LevelBar>(R.id.boost) }
    protected val boostDial by lazy { findViewById<KnobView>(R.id.boost_dial) }
    private val limitNote by lazy { findViewById<View>(R.id.limit_note) }

    /** Fills a section that isn't complete in the layout. Only once it is wanted, as most people never see most of them. */
    private var fill: ((Section) -> Unit)? = null
    private val filled = mutableSetOf<Section>()

    /** Shows the sections in the user's order from now on. */
    protected fun addSections(choosePreset: () -> Unit) {
        fill = { fillSection(it, choosePreset) }
    }

    private fun fillSection(section: Section, choosePreset: () -> Unit) = when (section) {
        Section.VOLUME -> slider(
            R.id.volume_slot, R.string.media_volume, 0..audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 1,
            { audio.getStreamVolume(AudioManager.STREAM_MUSIC) }, { setVolume(it) }, { Options.volumeStep },
        ) { it.toString() }
        Section.RING, Section.NOTIFICATION, Section.ALARM -> {
            val stream = checkNotNull(Slot.valueOf(section.name).stream)
            slider(
                section.view, section.label, audio.getStreamMinVolume(stream)..audio.getStreamMaxVolume(stream), 1,
                { audio.getStreamVolume(stream) }, { setVolume(it, stream) }, { Options.volumeStep },
            ) { it.toString() }
        }
        Section.PRESETS -> {
            button(R.id.section_presets, { say(R.string.section_presets) }, action = choosePreset)
            Unit
        }
        Section.BASS -> bassKnobs(R.id.section_bass)
        Section.MAX -> choice(R.id.section_max, R.string.max_boost, MAX_BOOSTS, { Booster.maxBoost }, { Booster.changeSettings(maxBoost = it) }) { db(it) }
        Section.TIMER -> {
            choice(section.view, R.string.timer, TIMERS, { Booster.timerMinutes }, Booster::setTimer, { Booster.on }) {
                if (it > 0) say(R.string.minutes, it) else say(R.string.off)
            }
        }
        Section.BALANCE -> balance(section.view)
        Section.VOICES -> if (Effects.canClearVoices) toggle(section.view, R.string.clear_voices, { Booster.sound.voices }) { set(Booster.sound.copy(voices = it)) } else {
            note(section.view, R.string.voices_missing)
            Unit
        }
        Section.MEMORY -> toggle(section.view, R.string.memory, { Booster.memory }) { Booster.changeSettings(memory = it) }
        Section.KNOB, Section.SPECTRUM, Section.QUICK -> Unit
    }

    /** The place for a setting that is also on another page. Made here, as few people want one. */
    private fun pinned(section: Section): View = LinearLayout(this).apply {
        id = section.view
        orientation = LinearLayout.VERTICAL
    }

    protected fun balance(parent: Int) = slider(parent, R.string.balance, -100..100, 5, { Booster.sound.balance }, { set(Booster.sound.copy(balance = it)) }) {
        when {
            it < 0 -> say(R.string.balance_left, -it)
            it > 0 -> say(R.string.balance_right, it)
            else -> say(R.string.balance_center)
        }
    }

    /** False on pages that don't need the player buttons. */
    protected open val playerFits = true

    protected fun canListen() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    protected fun spectrumOn() = Booster.spectrum && canListen()

    /** Shows a small live copy of a page of the main screen above this one. */
    protected fun pinCopy(tab: Tab = Tab.BOOST, spectrum: () -> Boolean): Pair<ScrollView, Miniature> {
        val copy = layoutInflater.inflate(R.layout.main, null)
        for (other in Tab.entries - tab) copy.findViewById<View>(other.page).visibility = View.GONE
        copy.findViewById<View>(tab.button).isSelected = true
        copy.findViewById<SpectrumView>(R.id.spectrum).apply {
            showExample()
            updates += { visibility = if (spectrum()) View.VISIBLE else View.GONE }
        }
        return pinPreview(copy, 0.5f, fullWidth = true)
    }

    private var arranged: List<Section>? = null

    /** Puts the parts of the page in the user's order and leaves out the rest. */
    private fun arrange() {
        val wanted = Options.sections
        if (wanted == arranged) return
        arranged = wanted
        val page = findViewById<ViewGroup>(R.id.page_boost)
        val views = Section.entries.associateWith { sectionViews.getOrPut(it) { page.findViewById(it.view) ?: pinned(it) } }
        views.values.forEach { (it.parent as? ViewGroup)?.removeView(it) }
        Layouts.place(page, wanted.map(views::getValue))
        // Only now, because they are looked up on the page.
        for (section in wanted) if (filled.add(section)) fill?.invoke(section)
    }

    private var arrangedTabs: List<Tab>? = null

    /** Hidden tabs stay in the row, unseen, so that they can still be found. */
    private fun arrangeTabs() {
        val wanted = Options.tabs
        if (wanted == arrangedTabs) return
        arrangedTabs = wanted
        val tabs = Tab.entries - Tab.SETTINGS
        val buttons = tabs.associateWith { findViewById<View>(it.button) }
        val row = buttons.getValue(Tab.BOOST).parent as ViewGroup
        row.removeAllViews()
        for (tab in wanted - Tab.SETTINGS + (tabs - wanted.toSet())) row.addView(buttons.getValue(tab).apply {
            visibility = if (tab in wanted) View.VISIBLE else View.GONE
        })
    }

    protected fun sectionView(section: Section) = sectionViews[section]

    /** Kept here because views left out can't be found on the page any more. */
    private val sectionViews = mutableMapOf<Section, View>()

    override fun show() {
        val sound = Booster.sound
        power.put(Booster.on)
        power.put(
            if (Booster.bypassed) say(R.string.paused)
            else say(if (Booster.on) R.string.on_for else R.string.off_for, Booster.device ?: say(Booster.output.label))
        )
        findViewById<Button>(R.id.compare).apply {
            visibility = if (Booster.on) View.VISIBLE else View.INVISIBLE
            put(say(if (Booster.bypassed) R.string.hear_boosted else R.string.hear_original))
        }

        boost.form = LevelBar.Form.HUGE
        boost.accent = Theme.exact(this, Part.BOOST)
        boost.max = Booster.maxBoost * 2
        boost.value = Math.round(sound.boost * 2)
        val (level, small) = boostTexts(sound.boost)
        boost.text = level
        boost.smallText = small
        boost.lit = Booster.on && !Booster.bypassed
        boostDial.accent = Theme.exact(this, Part.BOOST)
        boostDial.max = boost.max
        boostDial.value = boost.value
        boostDial.text = boost.text
        boostDial.smallText = boost.smallText
        boostDial.lit = boost.lit
        boost.visibility = if (Options.boostBar) View.VISIBLE else View.GONE
        boostDial.visibility = if (Options.boostBar) View.GONE else View.VISIBLE
        findViewById<View>(R.id.player).visibility = if (Options.playerBar && playerFits) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.player_text).put(say(if (audio.isMusicActive) R.string.playing else R.string.tap_to_play))
        limitNote.visibility =
            if (Booster.on && sound.boost > Booster.WARN_ABOVE_DB) View.VISIBLE else View.GONE
        if (fill != null) { // Before the updates, because it can add some.
            arrange()
            arrangeTabs()
        }
        super.show()
    }

    /** Bass, sub-bass and virtualizer, as [dials] or bars, with the reason when one can't be used. */
    protected fun bassKnobs(page: Int, dials: Boolean = false) {
        val row = LinearLayout(this).apply {
            orientation = if (dials) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            isBaselineAligned = false
        }
        findViewById<ViewGroup>(page).addView(row)
        val reasons = note(page, R.string.headphone_hint)
        val missing = listOf(
            knob(row, R.string.bass, R.string.bass_help, { Booster.sound.bass }, { Booster.sound.copy(bass = it) }) {
                Effects.missing(Kind.BASS)
            },
            knob(row, R.string.sub_bass, R.string.sub_bass_help, { Booster.sound.subBass }, { Booster.sound.copy(subBass = it) }) {
                Effects.subBassMissing()
            },
            knob(row, R.string.surround, R.string.surround_help, { Booster.sound.surround }, { Booster.sound.copy(surround = it) }) {
                Effects.missing(Kind.SURROUND)
            },
        )
        updates += {
            reasons.put(missing.mapNotNull { it() }.joinToString("\n\n") { say(it) })
            reasons.visibility = if (reasons.text.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    /** Adds a bar from 0 to 100%. Returns why the phone can't do it, or null, like [missing]. */
    private fun knob(
        row: LinearLayout, label: Int, help: Int, get: () -> Int, with: (Int) -> Sound, missing: () -> Int?,
    ): () -> Int? {
        if (row.orientation == LinearLayout.HORIZONTAL) return dial(row, label, help, get, with, missing)
        val view = layoutInflater.inflate(R.layout.knob, row, false).also(row::addView)
        val knob = view.findViewById<LevelBar>(R.id.knob)
        knob.form = LevelBar.Form.WIDE
        knob.accent = Theme.exact(this, Part.DIALS)
        knob.name = say(label)
        knob.contentDescription = say(label)
        knob.max = 20
        knob.onSlide = {
            set(with(it * 5))
        }
        view.findViewById<Button>(R.id.help).apply {
            contentDescription = say(R.string.help_for, say(label))
            setOnClickListener { message(label, say(help)) }
        }
        updates += {
            knob.isEnabled = missing() == null && Booster.sound.eqOn
            knob.alpha = if (knob.isEnabled) 1f else 0.4f
            knob.lit = get() > 0
            knob.value = get() / 5
            knob.text = say(R.string.percent, get())
        }
        return missing
    }

    /** The same as a round dial. Its name below opens the explanation. */
    private fun dial(
        row: LinearLayout, label: Int, help: Int, get: () -> Int, with: (Int) -> Sound, missing: () -> Int?,
    ): () -> Int? {
        val view = layoutInflater.inflate(R.layout.dial, row, false).also(row::addView)
        val knob = view.findViewById<KnobView>(R.id.knob)
        knob.contentDescription = say(label)
        knob.max = 20
        knob.onTurn = {
            set(with(it * 5))
        }
        view.findViewById<Button>(R.id.help).apply {
            text = say(label)
            contentDescription = say(R.string.help_for, say(label))
            setOnClickListener { message(label, say(help)) }
        }
        updates += {
            knob.isEnabled = missing() == null && Booster.sound.eqOn
            knob.alpha = if (knob.isEnabled) 1f else 0.4f
            knob.lit = get() > 0
            knob.value = get() / 5
            knob.text = say(R.string.percent, get())
        }
        return missing
    }

    // Equalizer page, below the presets and the switch

    protected val eqView by lazy { findViewById<EqView>(R.id.eq) }
    private val bandText by lazy { findViewById<TextView>(R.id.band) }

    /** Fills the Equalizer page as far as its preview needs it. */
    protected open fun addEqualizer() {
        findViewById<ViewStub>(R.id.page_eq).inflate()
        val parts = EqPart.entries.associateWith { findViewById<ViewGroup>(it.view) }
        val curve = listOf(EqPart.BANDS, EqPart.FINE).map(parts::getValue)
        val some = Booster.eqBands != null
        findViewById<View>(R.id.eq_missing).visibility = if (some) View.GONE else View.VISIBLE
        for (id in listOf(R.id.eq_presets, R.id.eq_save)) findViewById<View>(id).visibility = if (some) View.VISIBLE else View.INVISIBLE
        for (part in curve) part.visibility = if (some) View.VISIBLE else View.GONE

        val dials = LinearLayout(this).apply { id = View.generateViewId(); orientation = LinearLayout.VERTICAL }
        val bars = LinearLayout(this).apply { id = View.generateViewId(); orientation = LinearLayout.VERTICAL }
        for (kind in listOf(dials, bars)) parts.getValue(EqPart.DIALS).addView(kind)
        bassKnobs(dials.id, dials = true)
        bassKnobs(bars.id)

        val voices = findViewById<ViewGroup>(R.id.eq_voices)
        if (Effects.canClearVoices) {
            toggle(voices.id, R.string.clear_voices, { Booster.sound.voices }) { set(Booster.sound.copy(voices = it)) }
            note(voices.id, R.string.clear_voices_about)
        }

        val name = findViewById<TextView>(R.id.eq_presets)
        val switch = findViewById<Switch>(R.id.eq_on)
        switch.isSaveEnabled = false
        val holder = findViewById<ViewGroup>(R.id.eq_parts)
        var arranged: List<EqPart>? = null
        updates += {
            if (Options.eqParts != arranged) {
                arranged = Options.eqParts
                holder.removeAllViews()
                Options.eqParts.forEach { holder.addView(parts.getValue(it)) }
            }
            dials.visibility = if (Options.eqBars) View.GONE else View.VISIBLE
            bars.visibility = if (Options.eqBars) View.VISIBLE else View.GONE
            val screen = resources.displayMetrics
            val height = minOf(EQ_HEIGHTS[Options.eqSize.coerceIn(EQ_HEIGHTS.indices)] * screen.density, screen.heightPixels * 0.5f).toInt()
            if (eqView.layoutParams.height != height) eqView.layoutParams = eqView.layoutParams.also { it.height = height }
            val on = Booster.sound.eqOn
            switch.put(on)
            for (part in curve + voices) {
                enable(part, on)
                part.alpha = if (on) 1f else 0.4f
            }
            Booster.eqBands?.let { showEqualizer(it) }
            val eq = shownEq()
            name.put(presets().firstOrNull { it.second == eq }?.first ?: say(R.string.preset_custom))
        }
    }

    protected fun bandCount(parent: Int) = choice(parent, R.string.eq_bands, Eq.COUNTS + 0, { Options.bands }, Booster::chooseBands) {
        if (it > 0) it.toString() else say(R.string.eq_bands_phone, Effects.bands?.hz?.size ?: 0)
    }

    private fun enable(view: View, on: Boolean) {
        view.isEnabled = on
        if (view is ViewGroup) for (i in 0 until view.childCount) enable(view.getChildAt(i), on)
    }

    /** The current gains, with a flat curve filled in. */
    protected fun shownEq(): List<Float> {
        val count = Booster.eqBands?.hz?.size ?: 0
        return Booster.sound.eq.takeIf { it.size == count } ?: List(count) { 0f }
    }

    private var presets = emptyList<Pair<String, List<Float>>>()
    private var presetsFrom: Pair<EqBands, Map<String, List<Float>>>? = null

    /** Names and curves: the user's own first, then ours. */
    protected fun presets(): List<Pair<String, List<Float>>> {
        val bands = Booster.eqBands ?: return emptyList()
        val from = bands to Booster.savedCurves
        if (from != presetsFrom) {
            presetsFrom = from
            presets = from.second.mapValues { Eq.adapt(it.value, bands) }.filterValues { it.isNotEmpty() }.toList() +
                resources.getStringArray(R.array.eq_presets).mapIndexed { i, name -> name to Eq.preset(i, bands) }
        }
        return presets
    }

    private fun showEqualizer(bands: EqBands) {
        if (eqView.bands.hz != bands.hz) eqView.bands = bands
        val eq = shownEq()
        if (eqView.gains != eq) eqView.gains = eq
        val hz = eqView.bands.hz[eqView.selected]
        bandText.put(say(
            R.string.setting,
            if (hz >= 1000) say(R.string.khz, short(hz / 1000)) else say(R.string.hz, short(hz)),
            say(R.string.db, eq[eqView.selected]),
        ))
    }

    protected fun short(value: Float) = if (value % 1 == 0f) value.toInt().toString() else value.toString()

    fun db(value: Int) = say(R.string.db, value.toFloat())

    companion object {
        val TIMERS = listOf(0, 15, 30, 45, 60, 90)
        val MAX_BOOSTS = listOf(5, 10, 12, 15, 20, 25, 30)
        /** In dp. */
        private val EQ_HEIGHTS = listOf(160, 230, 310)
    }
}
