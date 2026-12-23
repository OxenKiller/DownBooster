// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.PopupMenu

/** Ready-made themes, and the parts to make one's own, with a small live copy above. */
class ThemeActivity : BoostPage() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = openPage(R.string.theme)
        addThemes(page)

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

        colorGroup(page, "pageColors", R.string.exact_page_title, R.string.exact_page_about, Part.Place.PAGE).let { note(it, R.string.exact_page) }
        colorGroup(page, "pieceColors", R.string.exact_pieces, R.string.exact_pieces_about, Part.Place.PIECE)
        colorGroup(page, "windowColors", R.string.exact_windows, R.string.exact_windows_about, Part.Place.PANEL, Part.Place.FLOAT, Part.Place.WIDGET)
        button(page, { getString(R.string.exact_reset) }, { Part.entries.any { Theme.exact(this, it) != null } }) {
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

    private fun colorGroup(page: Int, key: String, title: Int, about: Int, vararg places: Part.Place): Int {
        val card = group(page, key, title, R.drawable.ic_look) { getString(about) }
        for (part in Part.entries) if (part.place in places) colorRow(card, part)
        return card
    }

    /** A drop-down with a dot in each theme's colors. */
    private fun addThemes(page: Int) {
        lateinit var row: Button
        row = button(page, { setting(R.string.theme_ready, getString(Theme.chosen(this).label)) }) {
            val menu = PopupMenu(this, row, Gravity.END)
            val themes = Theme.entries.filter { it.available && (it != Theme.OWN || Theme.hasOwn(this)) }
            themes.forEachIndexed { i, theme -> menu.menu.add(1, i, i, theme.label).icon = dot(theme) }
            menu.menu.setGroupCheckable(1, true, true)
            menu.menu.getItem(themes.indexOf(Theme.chosen(this)).coerceAtLeast(0)).isChecked = true
            if (Build.VERSION.SDK_INT >= 29) menu.setForceShowIcon(true)
            menu.setOnMenuItemClickListener {
                Theme.choose(this, themes[it.itemId])
                recreate()
                true
            }
            menu.show()
        }
    }

    private fun dot(theme: Theme): GradientDrawable {
        val look = resources.newTheme().apply { applyStyle(theme.background(this@ThemeActivity).style, true) }
        Accent.style(this, theme.accent(this))?.let { look.applyStyle(it, true) }
        val (back, accent) = listOf(R.attr.obBackground, R.attr.obAccent).map { attr ->
            look.obtainStyledAttributes(intArrayOf(attr)).run { getColor(0, 0).also { recycle() } }
        }
        val size = (24 * resources.displayMetrics.density).toInt()
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(accent)
            setStroke(size / 4, back)
            setSize(size, size)
        }
    }
}
