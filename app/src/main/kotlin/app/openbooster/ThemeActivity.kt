// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout

/** Ready-made themes, and the parts to make one's own, with a small live copy above. */
class ThemeActivity : BoostPage() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = openPage(R.string.theme)
        addThemes(findViewById(page))

        val own = group(page, "ownTheme", R.string.theme_own, R.drawable.ic_look) { getString(R.string.theme_own_about) }
        val backgrounds = Background.entries.filter { it.available }
        choice(own, R.string.background, backgrounds.indices.toList(), { backgrounds.indexOf(Theme.chosen(this).background(this)) }, {
            Theme.chooseOwn(this, background = backgrounds[it])
            Theme.clear(this, Part.entries.filter { p -> p.place == Part.Place.PAGE && p != Part.ACCENT })
            recreate()
        }) { backgrounds.getOrNull(it)?.let { b -> getString(b.label) }.orEmpty() }

        val colors = Accent.colors(this)
        val accent = Theme.chosen(this).accent(this).takeIf { it != Accent.PLAIN } ?: Accent.of(0)
        var hue = Accent.hue(accent)
        var shade = Accent.shade(accent)
        note(own, R.string.accent)
        lateinit var shades: LevelBar
        val hues = palette(own, R.string.accent, hue) {
            hue = it
            shades.palette = IntArray(Accent.SHADES) { s -> colors[Accent.of(hue, s)] }
        }
        hues.palette = IntArray(Accent.HUES + 1) { colors[Accent.of(it)] }
        note(own, R.string.accent_shade)
        shades = palette(own, R.string.accent_shade, shade) { shade = it }
        shades.palette = IntArray(Accent.SHADES) { s -> colors[Accent.of(hue, s)] }
        for (bar in listOf(hues, shades)) bar.onRelease = {
            Theme.chooseOwn(this, accent = Accent.of(hue, shade))
            Theme.clear(this, listOf(Part.ACCENT, Part.ON_ACCENT))
            recreate()
        }
        note(own, R.string.accent_hint)

        val exact = group(page, "exactColors", R.string.exact_colors, R.drawable.ic_look) { getString(R.string.exact_about) }
        for (part in Part.entries) {
            when (part) {
                Part.BACK -> note(exact, R.string.exact_page)
                Part.BOOST -> note(exact, R.string.exact_pieces)
                Part.PANEL_BACK -> note(exact, R.string.exact_windows)
                else -> Unit
            }
            colorRow(exact, part)
        }
        button(exact, { getString(R.string.exact_reset) }, { Part.entries.any { Theme.exact(this, it) != null } }) {
            Theme.clear(this, Part.entries)
            BoosterWidget.refresh(this)
            Booster.refresh()
            recreate()
        }

        pinCopy(spectrum = ::spectrumOn)
        addSections {}
    }

    private fun palette(parent: Int, label: Int, start: Int, choose: (Int) -> Unit) = (add(parent, R.layout.palette) as LevelBar).apply {
        form = LevelBar.Form.WIDE
        contentDescription = getString(label)
        max = if (label == R.string.accent) Accent.HUES else Accent.SHADES - 1
        value = start
        text = "${start + 1}"
        onSlide = {
            tick(this)
            text = "${it + 1}"
            choose(it)
        }
    }

    /** One button per theme, each with a dot in its colors. */
    private fun addThemes(page: ViewGroup) {
        val chosen = Theme.chosen(this)
        val dp = resources.displayMetrics.density
        for (line in Theme.entries.filter { it.available && (it != Theme.OWN || Theme.hasOwn(this)) }.chunked(2)) {
            val row = LinearLayout(this).apply { isBaselineAligned = false }
            page.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = (8 * dp).toInt() })
            for (theme in line) row.addView((layoutInflater.inflate(R.layout.theme_button, row, false) as Button).apply {
                setText(theme.label)
                isSelected = theme == chosen
                val look = resources.newTheme().apply { applyStyle(theme.background(this@ThemeActivity).style, true) }
                Accent.style(this@ThemeActivity, theme.accent(this@ThemeActivity))?.let { look.applyStyle(it, true) }
                val (back, accent) = listOf(R.attr.obBackground, R.attr.obAccent).map { attr ->
                    look.obtainStyledAttributes(intArrayOf(attr)).run { getColor(0, 0).also { recycle() } }
                }
                val size = (24 * dp).toInt()
                val dot = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(accent)
                    setStroke((6 * dp).toInt(), back)
                    setBounds(0, 0, size, size)
                }
                setCompoundDrawablesRelative(dot, null, null, null)
                setOnClickListener {
                    Theme.choose(this@ThemeActivity, theme)
                    recreate()
                }
            })
            if (line.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { setMargins((4 * dp).toInt(), 0, (4 * dp).toInt(), 0) })
        }
    }
}
