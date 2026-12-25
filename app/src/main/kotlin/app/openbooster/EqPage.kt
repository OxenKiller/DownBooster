// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.AlertDialog
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import java.text.DateFormat
import java.util.Date

/** The tools of the Equalizer page: editing each ear, undo, comparing, and everything in the menu below the curve. */
abstract class EqPage : BoostPage() {
    private var rightEar = false
    /** Each ear has its own curve, or the user is about to make one. */
    private val split get() = EqOptions.ears || Booster.sound.layers.rightExtra.isNotEmpty()
    private val editsRight get() = split && rightEar
    /** A curve drawn over the bars, by name. */
    private var compared: Pair<String, List<Float>>? = null
    private val spectrumBehind by lazy { EqSpectrum(eqView) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.run {
            rightEar = getBoolean("rightEar")
            bandBefore = getInt("band", -1)
            compared = getString("compared")?.let { it to getFloatArray("comparedEq")?.toList().orEmpty() }
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putBoolean("rightEar", rightEar)
        out.putInt("band", if (findViewById<View?>(R.id.eq) != null) eqView.selected else bandBefore)
        compared?.let { (name, eq) ->
            out.putString("compared", name)
            out.putFloatArray("comparedEq", eq.toFloatArray())
        }
    }

    /** The curve of the ear that is being edited. */
    override fun shownEq(): List<Float> = super.shownEq().let { if (editsRight) Booster.sound.layers.right(it) else it }

    /** The sound with [eq] for the ear that is being edited, or for both when they are the same. Locked bands stay. */
    protected fun edited(eq: List<Float>): Sound {
        val sound = Booster.sound
        val new = Curves.kept(eq, shownEq(), EqOptions.locked(eq.size))
        val left = super.shownEq()
        return when {
            !split -> sound.copy(eq = new)
            rightEar -> sound.copy(eq = left, layers = sound.layers.withEars(left, new))
            else -> sound.copy(eq = new, layers = sound.layers.withEars(new, sound.layers.right(left)))
        }
    }

    protected fun setEq(eq: List<Float>) = set(edited(eq))

    protected fun selectBand(by: Int) {
        eqView.selected = (eqView.selected + by).coerceIn(eqView.gains.indices)
        show()
    }

    /** Moves the band, and those that move together with it, one step up or down. */
    protected fun nudgeBand(steps: Int) {
        val eq = shownEq()
        val band = eqView.selected
        val locked = EqOptions.locked(eq.size)
        if (band in locked) return toast(R.string.band_locked)
        val its = EqOptions.together(eq.size).let { if (band in it) it - locked else setOf(band) }
        val by = steps * if (EqOptions.fine) 0.1f else 0.5f
        val bands = eqView.bands
        val all = its.map { eq[it] }
        val fits = by.coerceIn(minOf(0f, bands.minDb - all.min()), maxOf(0f, bands.maxDb - all.max()))
        setEq(eq.mapIndexed { i, db -> if (i in its) Eq.tenth(db + fits) else db })
        if (fits != 0f && shownEq()[band] == 0f) Vibes.turned(this, 0f)
    }

    override fun addEqualizer() {
        super.addEqualizer()
        eqView.onZero = { Vibes.turned(this, 0f) }
        eqView.onHidden = { spectrumBehind.stop() }
        val part = findViewById<ViewGroup>(R.id.eq_bands)

        val ears = row(part)
        val left = small(ears, R.string.left_ear) { rightEar = false; show() }
        val right = small(ears, R.string.right_ear) { rightEar = true; show() }
        part.removeView(ears)
        part.addView(ears, 0)

        val tools = row(part)
        val undo = small(tools, R.string.undo) { restore(EqHistory.undo()) }
        val redo = small(tools, R.string.redo) { restore(EqHistory.redo()) }
        small(tools, R.string.curve_tools) { openTools() }.apply { (layoutParams as LinearLayout.LayoutParams).weight = 1.8f }
        val comparing = button(part.id, { compared?.let { say(R.string.compared_with, it.first) }.orEmpty() }, { Booster.sound.eqOn }) { comparedMenu() }
        val warning = note(part.id, R.string.warn_jump)
        warning.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        // Right below the curve and its buttons, and usable while the equalizer is off, which it can turn on.
        val page = findViewById<ViewGroup>(R.id.page_eq)
        val guided = button(page.id, { say(R.string.guided_open) }) { open(GuidedActivity::class.java) }
        page.removeView(guided)
        page.addView(guided, page.indexOfChild(findViewById(R.id.eq_voices)))
        guided.visibility = if (Booster.eqBands == null) View.GONE else View.VISIBLE

        updates += update@{
            val bands = Booster.eqBands ?: return@update
            val sound = Booster.sound
            val count = bands.hz.size
            EqHistory.saw(EqHistory.State(sound.eq, sound.layers), "${Booster.output}:${Booster.device}:$count", SystemClock.uptimeMillis()) { old ->
                if (old.eq.any { it != 0f }) {
                    EqOptions.remember(old.eq, System.currentTimeMillis())
                    if (Presets.all(this).none { it.curve == old.eq } && EqOptions.often(old.eq)) offerToSave(old.eq, bands)
                }
            }
            undo.isEnabled = sound.eqOn && EqHistory.canUndo
            redo.isEnabled = sound.eqOn && EqHistory.canRedo
            for (step in listOf(undo, redo)) step.alpha = if (step.isEnabled) 1f else 0.4f
            ears.visibility = if (split) View.VISIBLE else View.GONE
            left.isSelected = !editsRight
            right.isSelected = editsRight

            eqView.locked = EqOptions.locked(count)
            eqView.together = EqOptions.together(count)
            eqView.fine = EqOptions.fine
            eqView.colored = EqOptions.colors
            eqView.other = compared?.let { Eq.adapt(it.second, bands) }
            comparing.visibility = if (compared == null) View.GONE else View.VISIBLE
            val about = say(R.string.graph_shows, Curves.short(this, shownEq(), bands.hz))
            if (eqView.contentDescription != about) eqView.contentDescription = about

            val warn = if (sound.eqOn) Curves.warning(this, sound, bands, Booster.bassDb, Booster.output == Output.SPEAKER) else null
            warning.visibility = if (warn == null) View.GONE else View.VISIBLE
            if (warn != null) warning.put(warn)
            if (EqOptions.music && spectrumOn() && started && eqView.isShown) spectrumBehind.start() else spectrumBehind.stop()
            // The effects follow a moment later.
            handler.removeCallbacks(showPlayed)
            showPlayed.run()
            for (ms in PLAYED_AFTER_MS) handler.postDelayed(showPlayed, ms)
        }
    }

    protected fun correctionButton(parent: Int) = button(parent, {
        val fix = Booster.sound.layers.correction
        setting(R.string.correction, if (fix == null) say(R.string.correction_none) else if (fix.on) fix.name else say(R.string.correction_off))
    }) { open(CorrectionActivity::class.java) }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(showPlayed)
        if (Booster.eqBands != null && findViewById<View?>(R.id.eq) != null) spectrumBehind.stop()
    }

    /** Only when something works together with the bands. Otherwise the line would say the same as the bars. */
    private val showPlayed = Runnable {
        val sound = Booster.sound
        val more = sound.layers.heard || sound.bass > 0 || sound.subBass > 0 || sound.surround > 0
        val (left, right) = sound.sidesDb // Balance isn't part of the tone.
        eqView.played = if (!EqOptions.played || !sound.eqOn || !more) null
        else Booster.finalCurve?.map { (hz, l, r) -> Triple(hz, l - left, r - right) }
    }

    private fun row(parent: ViewGroup) = LinearLayout(this).apply {
        isBaselineAligned = false
        layoutDirection = View.LAYOUT_DIRECTION_LTR // Left and right are real directions here.
        parent.addView(this, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = (10 * resources.displayMetrics.density).toInt()
        })
    }

    private fun small(row: LinearLayout, text: Int, action: () -> Unit) = Button(this, null, 0, R.style.Quick).apply {
        this.text = say(text)
        setOnClickListener { action() }
        countEveryTap()
        row.addView(this, LinearLayout.LayoutParams(0, (48 * resources.displayMetrics.density).toInt(), 1f).apply {
            marginStart = (4 * resources.displayMetrics.density).toInt()
            marginEnd = marginStart
        })
    }

    private fun restore(state: EqHistory.State?) {
        if (state != null) set(Booster.sound.copy(eq = state.eq, layers = state.layers))
    }

    // The menu

    private fun menu(title: Int, items: List<Pair<Int, () -> Unit>>) {
        AlertDialog.Builder(this)
            .setTitle(say(title))
            .setItems(items.map { say(it.first) }.toTypedArray()) { _, i -> items[i].second() }
            .setNegativeButton(android.R.string.cancel, null)
            .showHere()
    }

    private fun openTools() = menu(R.string.curve_tools, listOfNotNull(
        R.string.tool_explain to ::explain,
        R.string.tool_compare to { chooseCurve(R.string.tool_compare) { name, eq -> compared = name to eq; show() } },
        R.string.tool_recent to ::chooseRecent,
        R.string.tool_change to ::changeAll,
        R.string.tool_part to ::choosePart,
        R.string.tool_lock to {
            val count = shownEq().size
            chooseBands(R.string.tool_lock, EqOptions.locked(count)) { EqOptions.lock(count, it) }
        },
        R.string.tool_together to {
            val count = shownEq().size
            chooseBands(R.string.tool_together, EqOptions.together(count)) { EqOptions.join(count, it) }
        },
        // Only DynamicsProcessing can treat the ears differently.
        (if (split) R.string.tool_ears_end else R.string.tool_ears).takeIf { split || Effects.canClearVoices }?.let { it to ::switchEars },
        R.string.tool_points to { open(PointsActivity::class.java) },
        R.string.tool_view to ::chooseView,
    ))

    private fun explain() {
        val sound = Booster.sound
        val text = Curves.explained(this, shownEq(), eqView.bands.hz)
        val more = sound.layers.heard || sound.bass > 0 || sound.subBass > 0
        message(R.string.tool_explain, if (more) text + "\n\n" + say(R.string.explain_more) else text)
    }

    /** Lets the user pick one of the presets, their own first. */
    protected abstract fun saveCurve(eq: List<Float>, bands: EqBands)

    /** For somebody who makes the same curve again and again. */
    private fun offerToSave(eq: List<Float>, bands: EqBands) {
        AlertDialog.Builder(this).setTitle(R.string.curve_again).setMessage(say(R.string.curve_again_about))
            .setPositiveButton(R.string.save_preset) { _, _ -> saveCurve(eq, bands) }
            .setNegativeButton(android.R.string.cancel, null).showHere()
    }

    private fun chooseCurve(title: Int, action: (String, List<Float>) -> Unit) {
        val all = Presets.all(this).map { it.name to it.curve }
        AlertDialog.Builder(this)
            .setTitle(say(title))
            .setItems(all.map { it.first }.toTypedArray()) { _, i -> action(all[i].first, all[i].second) }
            .setNegativeButton(android.R.string.cancel, null)
            .showHere()
    }

    private fun comparedMenu() {
        val (_, other) = compared ?: return
        menu(R.string.compare_title, listOf(
            R.string.compare_swap to {
                val mine = shownEq()
                val name = Presets.all(this).firstOrNull { it.curve == mine }?.name ?: say(R.string.compare_yours)
                Eq.adapt(other, eqView.bands).takeIf { it.isNotEmpty() }?.let {
                    compared = name to mine
                    setEq(it)
                }
                show()
            },
            R.string.compare_stop to { compared = null; show() },
        ))
    }

    private fun chooseRecent() {
        val bands = Booster.eqBands ?: return
        val all = EqOptions.recent.map { it.at to Eq.adapt(it.eq, bands) }.filter { it.second.isNotEmpty() }
        if (all.isEmpty()) return message(R.string.tool_recent, say(R.string.recent_none))
        val time = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, resources.configuration.locales[0])
        AlertDialog.Builder(this)
            .setTitle(R.string.tool_recent)
            .setItems(all.map { (at, eq) -> time.format(Date(at)) + "\n" + Curves.short(this, eq, bands.hz) }.toTypedArray()) { _, i -> setEq(all[i].second) }
            .setNegativeButton(android.R.string.cancel, null)
            .showHere()
    }

    private fun changeAll() = menu(R.string.tool_change, listOf(
        R.string.change_smooth to { setEq(Curves.smoothed(shownEq())) },
        R.string.change_halve to { setEq(Curves.halved(shownEq())) },
        R.string.change_invert to { setEq(Curves.inverted(shownEq(), eqView.bands)) },
        R.string.change_mirror to { setEq(Curves.mirrored(shownEq())) },
        R.string.change_flat to { setEq(shownEq().map { 0f }) },
    ))

    private fun choosePart() = menu(R.string.tool_part, Region.entries.map { region ->
        region.label to {
            chooseCurve(R.string.part_from) { _, eq -> setEq(Curves.withPart(shownEq(), eq, eqView.bands.hz, region)) }
        }
    })

    private fun chooseBands(title: Int, now: Set<Int>, done: (Set<Int>) -> Unit) {
        val hz = eqView.bands.hz
        val chosen = BooleanArray(hz.size) { it in now }
        AlertDialog.Builder(this)
            .setTitle(say(title))
            .setMultiChoiceItems(hz.map(::bandName).toTypedArray(), chosen) { _, i, on -> chosen[i] = on }
            .setPositiveButton(android.R.string.ok) { _, _ -> done(chosen.indices.filter { chosen[it] }.toSet()) }
            .setNeutralButton(R.string.bands_none) { _, _ -> done(emptySet()) }
            .setNegativeButton(android.R.string.cancel, null)
            .showHere()
    }

    private fun switchEars() {
        if (split) {
            // What is on the screen stays, for both.
            val sound = Booster.sound
            val eq = shownEq()
            rightEar = false
            EqOptions.ears = false
            if (sound.layers.rightExtra.isNotEmpty()) set(sound.copy(eq = eq, layers = sound.layers.copy(rightExtra = emptyList())))
        } else {
            EqOptions.ears = true
            message(R.string.tool_ears, say(R.string.ears_about))
        }
        show()
    }

    private fun chooseView() {
        val options = listOfNotNull(
            R.string.view_fine to EqOptions::fine,
            R.string.view_colors to EqOptions::colors,
            R.string.view_played to EqOptions::played,
            (R.string.view_music to EqOptions::music).takeIf { spectrumOn() },
        )
        AlertDialog.Builder(this)
            .setTitle(R.string.tool_view)
            .setMultiChoiceItems(options.map { say(it.first) }.toTypedArray(), options.map { it.second.get() }.toBooleanArray()) { _, i, on ->
                options[i].second.set(on)
            }
            .setPositiveButton(android.R.string.ok, null)
            .showHere()
    }

    /** Offers what can be done with [text] if it is a ParametricEQ, and returns false if it isn't. */
    protected fun pasteFilters(text: String): Boolean {
        val read = Filters.read(text) ?: return false
        val filters = read.filters
        val layers = Booster.sound.layers
        val choices = listOf(
            R.string.filters_as_correction to { set(Booster.sound.copy(layers = layers.copy(correction = Correction(say(R.string.correction_unnamed), filters = filters)))) },
            R.string.filters_as_points to { set(Booster.sound.copy(layers = layers.copy(filters = filters), eqOn = true)) },
            R.string.filters_as_bands to { setEq(Curves.averaged(eqView.bands, filters::db)) },
        )
        AlertDialog.Builder(this)
            .setTitle(say(R.string.filters_found, filters.list.size) + if (read.unread > 0) "\n" + say(R.string.filters_unread, read.unread) else "")
            .setItems(choices.map { say(it.first) }.toTypedArray()) { _, i -> choices[i].second() }
            .setNegativeButton(android.R.string.cancel, null)
            .showHere()
        return true
    }

    private companion object {
        /** When the effects have usually followed a change, and when they have for sure. */
        val PLAYED_AFTER_MS = listOf(80L, 400L)
    }
}
