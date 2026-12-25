// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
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
        addPair(page)
        addTouches(page)

        val own = group(page, "ownTheme", R.string.theme_own, R.drawable.ic_look) { say(R.string.theme_own_about) }
        val backgrounds = Background.entries.filter { it.available }
        choice(own, R.string.background, backgrounds.indices.toList(), { backgrounds.indexOf(Theme.chosen(this).background(this)) }, {
            Theme.chooseOwn(this, background = backgrounds[it])
            Theme.clear(this, Part.entries.filter { p -> p.place == Part.Place.PAGE && p != Part.ACCENT })
            recreate()
        }) { backgrounds.getOrNull(it)?.let { b -> say(b.label) }.orEmpty() }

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
        button(own, { say(R.string.theme_picture) }) { pick(Intent.ACTION_OPEN_DOCUMENT, "image/*", PICTURE) }
        note(own, R.string.theme_picture_hint)
        button(own, { say(R.string.theme_save) }) { pick(Intent.ACTION_CREATE_DOCUMENT, "application/json", SAVE) }
        button(own, { say(R.string.theme_load) }) { pick(Intent.ACTION_OPEN_DOCUMENT, "*/*", LOAD) }
        note(own, R.string.theme_file_hint)

        colorGroup(page, "pageColors", R.string.exact_page_title, R.string.exact_page_about, Part.Place.PAGE).let { note(it, R.string.exact_page) }
        colorGroup(page, "pieceColors", R.string.exact_pieces, R.string.exact_pieces_about, Part.Place.PIECE)
        colorGroup(page, "windowColors", R.string.exact_windows, R.string.exact_windows_about, Part.Place.PANEL, Part.Place.FLOAT, Part.Place.WIDGET)
        button(page, { say(R.string.exact_reset) }, { Part.entries.any { Theme.exact(this, it) != null } }) {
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
        contentDescription = say(label)
        max = if (label == R.string.accent) Accent.HUES else Accent.SHADES - 1
        value = start
        fun name(it: Int) = if (label == R.string.accent) hueName(it * 360 / Accent.HUES, it == Accent.HUES)
            else resources.getStringArray(R.array.shade_names)[it]
        text = "${start + 1}"
        spoken = name(start)
        onSlide = {
            text = "${it + 1}"
            spoken = name(it)
            choose(it)
        }
    }

    /** One theme while the phone is in light mode, another in dark mode. */
    private fun addPair(page: Int) {
        val card = group(page, "themePair", R.string.pair, R.drawable.ic_look) { say(R.string.pair_about) }
        toggle(card, R.string.pair_use, { Theme.paired(this) }) {
            Theme.pair(this, it)
            recreate()
        }
        val themes = Theme.entries.filter { it.available && it != Theme.SYSTEM && it != Theme.PHONE && (it != Theme.OWN || Theme.hasOwn(this)) }
        for ((dark, label) in listOf(false to R.string.pair_light, true to R.string.pair_dark)) {
            choice(card, label, themes.indices.toList(), { themes.indexOf(Theme.half(this, dark)) }, {
                Theme.chooseHalf(this, dark, themes[it])
                recreate()
            }, { Theme.paired(this) }) { say((themes.getOrNull(it) ?: Theme.BLACK_RED).label) }
        }
    }

    private fun addTouches(page: Int) {
        val card = group(page, "touches", R.string.touches, R.drawable.ic_fun) { say(R.string.touches_about) }
        whenOpen(card) {
            choice(card, R.string.app_icon, AppIcon.entries.indices.toList(), { AppIcon.chosen(this).ordinal }, {
                if (!AppIcon.choose(this, AppIcon.entries[it])) toast(R.string.app_icon_refused)
                show()
            }) { say(AppIcon.entries[it].label) }
            note(card, R.string.app_icon_hint)
            toggle(card, R.string.lizard, { Looks.lizard }) { Looks.lizard = it }
            note(card, R.string.lizard_hint)
            toggle(card, R.string.seasons, { Looks.seasons }) { Looks.seasons = it }
            note(card, R.string.seasons_hint)
            toggle(card, R.string.intro, { Looks.intro }) {
                Looks.intro = it
                if (it) Overlay.intro(this)
            }
        }
    }

    private fun pick(action: String, type: String, code: Int) {
        val intent = Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType(type)
        if (code == SAVE) intent.putExtra(Intent.EXTRA_TITLE, "downbooster-theme.json")
        try {
            startActivityForResult(intent, code)
        } catch (e: ActivityNotFoundException) {
            toast(R.string.file_failed)
        }
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val file = data?.data ?: return
        if (result != RESULT_OK) return
        val c: Context = applicationContext
        when (code) {
            SAVE -> {
                val text = ThemeFile.make(this)
                withFile({ ThemeFile.write(c, file, text) }) { toast(R.string.theme_saved) }
            }
            LOAD -> withFile({ ThemeFile.read(c, file) }, ::use)
            PICTURE -> withFile({ ThemeFile.from(c, file) }, ::use)
        }
    }

    private fun use(theme: ThemeFile) {
        if (isFinishing || isDestroyed) return
        if (!Theme.hasOwn(this)) return apply(theme)
        AlertDialog.Builder(this)
            .setTitle(R.string.theme_own)
            .setMessage(say(R.string.theme_replace))
            .setPositiveButton(R.string.theme_replace_yes) { _, _ -> apply(theme) }
            .setNegativeButton(android.R.string.cancel, null)
            .showHere()
    }

    private fun apply(theme: ThemeFile) {
        theme.use(this)
        BoosterWidget.refresh(this)
        Booster.refresh()
        recreate()
    }

    private fun colorGroup(page: Int, key: String, title: Int, about: Int, vararg places: Part.Place): Int {
        val card = group(page, key, title, R.drawable.ic_look) { say(about) }
        for (part in Part.entries) if (part.place in places) colorRow(card, part)
        return card
    }

    /** A drop-down with a dot in each theme's colors. */
    private fun addThemes(page: Int) {
        lateinit var row: Button
        row = button(page, { setting(R.string.theme_ready, say(Theme.chosen(this).label)) }) {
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

    private companion object {
        const val SAVE = 1
        const val LOAD = 2
        const val PICTURE = 3
    }
}

/** A color in words, for [degrees] around the color wheel. */
fun Context.hueName(degrees: Int, gray: Boolean = false): String =
    if (gray) say(R.string.gray) else resources.getStringArray(R.array.hue_names).let { it[(degrees + 15) / 30 % it.size] }
