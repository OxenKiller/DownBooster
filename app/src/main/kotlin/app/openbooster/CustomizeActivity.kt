// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout

/** Moves, removes and adds the parts of the Boost page. */
class CustomizeActivity : PageActivity() {
    private lateinit var list: LinearLayout
    private var listed: List<Section>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = openPage(R.string.customize)
        note(page, R.string.customize_hint)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        findViewById<ViewGroup>(page).addView(list)
        button(page, { getString(R.string.customize_reset) }, { Options.sections != Options.DEFAULT_SECTIONS }) {
            Options.sections = Options.DEFAULT_SECTIONS
        }
    }

    override fun show() {
        if (Options.sections != listed) {
            listed = Options.sections
            order(list, Section.entries, Options.sections, { getString(it.label) }, { null }) { Options.sections = it }
        }
        super.show()
    }
}
