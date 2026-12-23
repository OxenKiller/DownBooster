// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView

/** Arranges the tabs and the parts of the Boost page, with a small live copy above. */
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
        note(page, R.string.customize_hint)
        val tabs = group(page, "tabs", R.string.tabs) { getString(R.string.tabs_about) }
        note(tabs, R.string.tabs_hint)
        tabList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        findViewById<ViewGroup>(tabs).addView(tabList)
        val parts = group(page, "parts", R.string.parts) { getString(R.string.parts_about) }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        findViewById<ViewGroup>(parts).addView(list)
        button(page, { getString(R.string.customize_reset) }, { Options.sections != Options.DEFAULT_SECTIONS || Options.tabs != Tab.entries }) {
            Options.sections = Options.DEFAULT_SECTIONS
            Options.tabs = Tab.entries
        }

        val copy = layoutInflater.inflate(R.layout.main, null)
        for (other in listOf(R.id.page_eq, R.id.page_check, R.id.page_settings)) copy.findViewById<View>(other).visibility = View.GONE
        copy.findViewById<Button>(R.id.tab_boost).setTextColor(themeColor(R.attr.obAccent))
        copy.findViewById<SpectrumView>(R.id.spectrum).apply {
            visibility = if (Booster.spectrum) View.VISIBLE else View.GONE
            showExample()
        }
        pinPreview(copy, 0.5f, fullWidth = true).let { (scroller, picture) ->
            preview = scroller
            small = picture
        }
        addSections {}
    }

    override fun show() {
        if (Options.tabs != listedTabs) {
            if (listedTabs != null) preview.smoothScrollTo(0, 0)
            listedTabs = Options.tabs
            order(tabList, Tab.entries, Options.tabs, { getString(it.label) }, { null }, canRemove = Tab::canHide) { Options.tabs = it }
        }
        val before = listed
        val now = Options.sections
        if (now != before) {
            listed = now
            order(list, Section.entries, now, { getString(it.label) }, { null }) { Options.sections = it }
        }
        super.show()
        if (before != null && now != before) now.withIndex().firstOrNull { (i, s) -> before.getOrNull(i) != s }?.let { reveal(it.value) }
    }

    /** Brings the part that changed into view and flashes it. */
    private fun reveal(section: Section) {
        val part = sectionView(section) ?: return
        handler.post { // Its new place is known after the next layout.
            preview.smoothScrollTo(0, ((part.top + (part.parent as View).top) * small.scale).toInt())
            part.alpha = 0.2f
            part.animate().alpha(1f).setDuration(500).start()
        }
    }
}
