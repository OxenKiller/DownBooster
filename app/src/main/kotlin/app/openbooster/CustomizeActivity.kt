// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView

/** Arranges the tabs and the parts of the Boost or the Equalizer page, with a small live copy above. */
class CustomizeActivity : BoostPage() {
    private lateinit var list: LinearLayout
    private lateinit var preview: ScrollView
    private lateinit var small: Miniature
    private var listed: List<Section>? = null
    private lateinit var tabList: LinearLayout
    private var listedTabs: List<Tab>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = openPage(R.string.customize)
        if (intent.getStringExtra(TAB) == Tab.EQUALIZER.name) return arrangeEqualizer(page)
        note(page, R.string.customize_hint)
        val tabs = group(page, "tabs", R.string.tabs, R.drawable.ic_tabs) { getString(R.string.tabs_about) }
        note(tabs, R.string.tabs_hint)
        tabList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        findViewById<ViewGroup>(tabs).addView(tabList)
        val parts = group(page, "parts", R.string.parts, R.drawable.ic_boost) { getString(R.string.parts_about) }
        val shapes = resources.getStringArray(R.array.boost_shapes)
        choice(parts, R.string.section_knob, listOf(0, 1), { if (Options.boostBar) 1 else 0 }, { Options.boostBar = it == 1 }) { shapes[it] }
        toggle(parts, R.string.section_player, { Options.playerBar }) { Options.playerBar = it }
        toggle(parts, R.string.spectrum, ::spectrumOn, ::setSpectrum)
        note(parts, R.string.spectrum_hint)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        findViewById<ViewGroup>(parts).addView(list)
        button(page, { getString(R.string.customize_reset) }, { shown(Options.sections) != shown(Options.DEFAULT_SECTIONS) || Options.tabs != Tab.entries || Options.boostBar || !Options.playerBar }) {
            Options.sections = Options.DEFAULT_SECTIONS
            Options.tabs = Tab.entries
            Options.boostBar = false
            Options.playerBar = true
        }

        pinCopy(spectrum = ::spectrumOn).let { (scroller, picture) ->
            preview = scroller
            small = picture
        }
        addSections {}
    }

    private var eqList: LinearLayout? = null
    private var listedEq: List<EqPart>? = null

    private fun arrangeEqualizer(page: Int) {
        note(page, R.string.customize_eq_hint)
        val parts = group(page, "eqParts", R.string.customize_eq_parts, R.drawable.ic_boost) { getString(R.string.customize_eq_parts_about) }
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        findViewById<ViewGroup>(parts).addView(rows)
        eqList = rows
        val styles = resources.getStringArray(R.array.eq_dial_styles)
        choice(page, R.string.section_bass, listOf(0, 1), { if (Options.eqBars) 1 else 0 }, { Options.eqBars = it == 1 }) { styles[it] }
        val sizes = resources.getStringArray(R.array.panel_sizes)
        choice(page, R.string.eq_size, sizes.indices.toList(), { Options.eqSize }, { Options.eqSize = it }) { sizes[it] }
        bandCount(page)
        button(page, { getString(R.string.customize_reset) }, { Options.eqParts != EqPart.entries || Options.eqBars || Options.eqSize != 1 }) {
            Options.eqParts = EqPart.entries
            Options.eqBars = false
            Options.eqSize = 1
        }
        pinCopy(Tab.EQUALIZER, ::spectrumOn)
        addSections {}
        addEqualizer()
    }

    override fun show() {
        eqList?.let { rows ->
            if (Options.eqParts != listedEq) {
                listedEq = Options.eqParts
                order(rows, EqPart.entries, Options.eqParts, { getString(it.label) }, { null }) { Options.eqParts = it }
            }
            return super.show()
        }
        if (Options.tabs != listedTabs) {
            if (listedTabs != null) preview.smoothScrollTo(0, 0)
            listedTabs = Options.tabs
            order(tabList, Tab.entries - Tab.SETTINGS, Options.tabs - Tab.SETTINGS, { getString(it.label) }, { null }, canRemove = Tab::canHide) { Options.tabs = it }
        }
        val before = listed
        val now = shown(Options.sections)
        if (now != before) {
            listed = now
            order(list, shown(Section.entries), now, { getString(it.label) }, { null }) {
                if (spectrumOn() && Section.SPECTRUM !in it) useSpectrum(false) // First, so that its row goes too.
                Options.sections = it
            }
        }
        super.show()
        if (before != null && now != before) now.withIndex().firstOrNull { (i, s) -> before.getOrNull(i) != s }?.let { reveal(it.value) }
    }

    /** The spectrum bars are listed only while they are on, so that one switch decides. */
    private fun shown(sections: List<Section>) = sections.filter { it != Section.SPECTRUM || spectrumOn() }

    private fun useSpectrum(on: Boolean) {
        Booster.changeSettings(spectrum = on)
        if (on && Section.SPECTRUM !in Options.sections) {
            val at = Options.sections.indexOf(Section.KNOB) + 1 // Below the knob, or first without it.
            Options.sections = Options.sections.toMutableList().apply { add(at, Section.SPECTRUM) }
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) return useSpectrum(true)
        toast(R.string.spectrum_no_permission)
        show()
    }

    private fun setSpectrum(on: Boolean) {
        if (!on || canListen()) return useSpectrum(on)
        AlertDialog.Builder(this)
            .setTitle(R.string.spectrum)
            .setMessage(R.string.spectrum_explanation)
            .setPositiveButton(R.string.go_on) { _, _ ->
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 0)
            }
            .setNegativeButton(R.string.not_now, null)
            .setOnDismissListener { show() } // Puts the switch back.
            .show()
    }

    /** Brings the part that changed into view and flashes it. */
    private fun reveal(section: Section) {
        val part = sectionView(section) ?: return
        handler.post { // Its new place is known after the next layout.
            preview.smoothScrollTo(0, ((part.top + (part.parent as View).top) * small.scale).toInt())
            part.alpha = 0.2f
            part.animate().alpha(1f).setDuration(150).start()
        }
    }

    companion object {
        /** Extra: name of the [Tab] to arrange. */
        const val TAB = "tab"
    }
}
