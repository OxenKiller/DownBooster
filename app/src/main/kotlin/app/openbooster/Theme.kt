// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.os.Build
import android.view.ContextThemeWrapper

fun Context.themeColor(attr: Int): Int = theme.obtainStyledAttributes(intArrayOf(attr)).run {
    getColor(0, 0).also { recycle() }
}

fun lookPrefs(c: Context) = c.applicationContext.getSharedPreferences("look", Context.MODE_PRIVATE)

/** Something that can have an exact color of its own. The names are saved, so keep them. */
enum class Part(val label: Int, val place: Place) {
    BACK(R.string.background, Place.PAGE), CARD(R.string.part_card, Place.PAGE), BAR(R.string.part_bar, Place.PAGE),
    LINE(R.string.part_line, Place.PAGE), TEXT(R.string.part_text, Place.PAGE), DIM(R.string.part_dim, Place.PAGE),
    ACCENT(R.string.accent, Place.PAGE), ON_ACCENT(R.string.part_on_accent, Place.PAGE),
    BOOST(R.string.section_knob, Place.PIECE), DIALS(R.string.section_bass, Place.PIECE),
    EQ(R.string.eq_part_bands, Place.PIECE), SPECTRUM(R.string.spectrum, Place.PIECE),
    PANEL_BACK(R.string.part_panel_back, Place.PANEL), PANEL_BAR(R.string.part_panel_bar, Place.PANEL),
    PANEL_ACCENT(R.string.part_panel_accent, Place.PANEL), PANEL_TEXT(R.string.part_panel_text, Place.PANEL),
    FLOAT_BACK(R.string.part_float_back, Place.FLOAT), FLOAT_EDGE(R.string.part_float_edge, Place.FLOAT), FLOAT_TEXT(R.string.part_float_text, Place.FLOAT),
    WIDGET_BACK(R.string.part_widget_back, Place.WIDGET), WIDGET_TEXT(R.string.part_widget_text, Place.WIDGET), WIDGET_LEVEL(R.string.part_widget_level, Place.WIDGET);

    enum class Place { PAGE, PIECE, PANEL, FLOAT, WIDGET }
}

/** All colors of a page or window. */
data class Colors(
    val back: Int, val card: Int, val bar: Int, val line: Int, val text: Int, val dim: Int, val accent: Int, val onAccent: Int,
) {
    val list get() = listOf(back, card, bar, line, text, dim, accent, onAccent)
    val dark get() = Color.luminance(back) < 0.18f

    /** The lowest contrast of a text with what is behind it. 1 is invisible, 21 is black on white. */
    val worst get() = minOf(
        listOf(back, card, bar).minOf { contrast(text, it) }, listOf(back, card).minOf { contrast(dim, it) },
        listOf(back, card).minOf { contrast(accent, it) }, contrast(onAccent, accent),
    )

    /** The same in black and white, with lines around everything and an accent that stands out as strongly as text. */
    fun sharp(): Colors {
        val back = if (dark) Color.BLACK else Color.WHITE
        val text = strongest(back)
        val strong = (0..10).map { mix(accent, text, it / 10f) }.first { contrast(it, back) >= 7 }
        return Colors(back, back, mix(back, text, 0.2f), text, text, mix(text, back, 0.12f), strong, strongest(strong))
    }

    /** Puts [own] in, and fits what the user left open to them. */
    fun with(own: Map<Part, Int>, parts: List<Part?> = Part.entries.take(8)): Colors {
        fun of(i: Int) = parts.getOrNull(i)?.let(own::get)
        val back = of(0) ?: back
        val moved = of(0) != null
        val text = of(4) ?: if (moved) readable(back) else text
        val card = of(1) ?: if (moved) mix(back, text, 0.08f) else card
        val bar = of(2) ?: if (moved) mix(back, text, 0.16f) else bar
        val accent = of(6) ?: accent
        return Colors(
            back, card, bar, of(3) ?: if (moved) Color.TRANSPARENT else line, text,
            of(5) ?: if (moved || of(4) != null) mix(text, back, 0.28f) else dim, accent,
            of(7) ?: if (of(6) != null) strongest(accent) else onAccent,
        )
    }

    companion object {
        fun contrast(a: Int, b: Int): Double {
            val (dark, light) = listOf(a, b).map { Color.luminance(it).toDouble() }.sorted()
            return (light + 0.05) / (dark + 0.05)
        }

        fun strongest(under: Int) = if (contrast(Color.WHITE, under) > contrast(Color.BLACK, under)) Color.WHITE else Color.BLACK

        /** A soft white or black, or a pure one where that is hard to read. */
        private fun readable(under: Int) = listOf(0xFFE2E2E2.toInt(), 0xFF1A1A1A.toInt()).maxBy { contrast(it, under) }
            .takeIf { contrast(it, under) >= 7 } ?: strongest(under)

        private fun mix(a: Int, b: Int, part: Float): Int {
            fun one(of: (Int) -> Int) = (of(a) + (of(b) - of(a)) * part).toInt()
            return Color.rgb(one(Color::red), one(Color::green), one(Color::blue))
        }
    }
}

/** The color of the page with everything on it that isn't an accent. */
enum class Background(val label: Int, val style: Int) {
    AMOLED(R.string.theme_amoled, R.style.AmoledTheme), BLACK(R.string.back_black, R.style.BlackTheme),
    DARK(R.string.back_dark, R.style.DarkTheme), MIDNIGHT(R.string.back_midnight, R.style.MidnightTheme),
    FOREST(R.string.back_forest, R.style.ForestTheme), PLUM(R.string.theme_plum, R.style.PlumTheme),
    COFFEE(R.string.back_coffee, R.style.CoffeeTheme), LIGHT(R.string.theme_light, R.style.LightTheme),
    CREAM(R.string.theme_cream, R.style.CreamTheme),
    LIZARD(R.string.back_lizard, R.style.LizardTheme), TERMINAL(R.string.theme_terminal, R.style.TerminalTheme),
    AMBER(R.string.theme_amber, R.style.AmberTheme), POCKET(R.string.theme_pocket, R.style.PocketTheme), SYNTH(R.string.theme_synth, R.style.SynthTheme),
    PHONE_DARK(R.string.back_phone_dark, R.style.PhoneDarkTheme), PHONE_LIGHT(R.string.back_phone_light, R.style.PhoneLightTheme);

    val available get() = this < PHONE_DARK || Build.VERSION.SDK_INT >= 31
}

/** Ready-made themes, and one that the user puts together. The names are saved, so keep them. */
enum class Theme(val label: Int, private val dark: Background, private val light: Background = dark, private val accent: Int = Accent.PLAIN) {
    BLACK_RED(R.string.theme_black_red, Background.BLACK, accent = Accent.of(0)),
    AMOLED(R.string.theme_amoled, Background.AMOLED, accent = Accent.WHITE),
    DARK(R.string.theme_dark, Background.DARK, accent = Accent.of(0, 1)),
    LIGHT(R.string.theme_light, Background.LIGHT, accent = Accent.of(0, 3)),
    SYSTEM(R.string.theme_system, Background.DARK, Background.LIGHT, Accent.of(0)),
    PHONE(R.string.theme_phone, Background.PHONE_DARK, Background.PHONE_LIGHT),
    MIDNIGHT(R.string.theme_midnight, Background.MIDNIGHT, accent = Accent.of(20)),
    FOREST(R.string.theme_forest, Background.FOREST, accent = Accent.of(14)),
    PLUM(R.string.theme_plum, Background.PLUM, accent = Accent.of(27)),
    SUNSET(R.string.theme_sunset, Background.COFFEE, accent = Accent.of(3)),
    CREAM(R.string.theme_cream, Background.CREAM, accent = Accent.of(2, 4)),
    RED_LIZARD(R.string.theme_red_lizard, Background.LIZARD, accent = Accent.of(0)),
    TERMINAL(R.string.theme_terminal, Background.TERMINAL, accent = Accent.of(12)),
    AMBER(R.string.theme_amber, Background.AMBER, accent = Accent.of(4)),
    POCKET(R.string.theme_pocket, Background.POCKET),
    SYNTH(R.string.theme_synth, Background.SYNTH, accent = Accent.of(31)),
    OWN(R.string.theme_own, Background.BLACK);

    val available get() = this != PHONE || Build.VERSION.SDK_INT >= 31

    fun background(c: Context) = when {
        this == OWN -> Background.entries.find { it.name == lookPrefs(c).getString("ownBackground", null) && it.available } ?: dark
        night(c) -> dark
        else -> light
    }

    /** The accent as chosen, or as near to it as can be read on the background. */
    fun accent(c: Context) = Accent.readable(c, if (this == OWN) lookPrefs(c).getInt("ownAccent", Accent.of(0)) else accent, background(c))

    companion object {
        private fun night(c: Context) = c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

        fun chosen(c: Context) = if (paired(c)) half(c, night(c)) else named(c, "theme") ?: BLACK_RED

        private fun named(c: Context, key: String) = entries.find { it.name == lookPrefs(c).getString(key, null) && it.available }

        /** Whether one theme is for the light and another for the dark mode of the phone. */
        fun paired(c: Context) = lookPrefs(c).getBoolean("pair", false)

        fun pair(c: Context, on: Boolean) = lookPrefs(c).edit().putBoolean("pair", on).apply()

        fun half(c: Context, dark: Boolean) = named(c, half(dark)) ?: if (dark) BLACK_RED else LIGHT

        fun chooseHalf(c: Context, dark: Boolean, theme: Theme) = lookPrefs(c).edit().putString(half(dark), theme.name).apply()

        private fun half(dark: Boolean) = if (dark) "pairDark" else "pairLight"

        /** The exact color that the user gave [part], or null. Those of whole pages belong to the user's own theme. */
        fun exact(c: Context, part: Part): Int? = lookPrefs(c).run {
            val key = "color.${part.name}"
            if (!contains(key) || (part.place == Part.Place.PAGE && chosen(c) != OWN)) null else getInt(key, 0)
        }

        private fun exact(c: Context) = Part.entries.mapNotNull { part -> exact(c, part)?.let { part to it } }.toMap()

        /** Gives [part] a color, or takes it away with null. */
        fun paint(c: Context, part: Part, color: Int?) {
            if (part.place == Part.Place.PAGE && chosen(c) != OWN) {
                chooseOwn(c)
                clear(c, Part.entries.filter { it.place == Part.Place.PAGE })
            }
            lookPrefs(c).edit().run { if (color == null) remove("color.${part.name}") else putInt("color.${part.name}", color) }.apply()
        }

        fun clear(c: Context, parts: List<Part>) = lookPrefs(c).edit().apply { parts.forEach { remove("color.${it.name}") } }.apply()

        fun hasOwn(c: Context) = lookPrefs(c).contains("ownBackground")

        private fun stock(c: Context, background: Background = chosen(c).background(c), accent: Int = chosen(c).accent(c)): Colors {
            val look = c.resources.newTheme().apply {
                applyStyle(background.style, true)
                Accent.style(c, accent)?.let { applyStyle(it, true) }
            }
            val (back, card, bar, line, text) = listOf(R.attr.obBackground, R.attr.obSurface, R.attr.obTrack, R.attr.obLine, R.attr.obText).map(look::color)
            return Colors(back, card, bar, line, text, look.color(R.attr.obTextDim), look.color(R.attr.obAccent), look.color(R.attr.obOnAccent))
        }

        /** The colors in use, with [change] tried on top. */
        fun colors(c: Context, place: Part.Place, change: Map<Part, Int?> = emptyMap()): Colors {
            val own = (exact(c) + change).mapNotNull { (part, color) -> color?.let { part to it } }.toMap()
            val page = stock(c).with(own)
            return when (place) {
                Part.Place.PANEL -> page.with(own, PANEL)
                Part.Place.FLOAT -> page.copy(accent = PanelLook.accent(c, page.accent)).with(own, FLOAT)
                else -> page
            }
        }

        /** Makes a whole theme the user's own, in place of all exact colors there were. */
        fun adopt(c: Context, background: Background, accent: Int, own: Map<Part, Int>) {
            chooseOwn(c, background, accent)
            lookPrefs(c).edit().apply {
                Part.entries.forEach { remove("color.${it.name}") }
                own.forEach { (part, color) -> putInt("color.${part.name}", color) }
            }.apply()
        }

        /** Whether nothing would vanish in what is behind it. */
        fun canBeRead(c: Context, background: Background, accent: Int, own: Map<Part, Int>): Boolean {
            val page = stock(c, background, accent).with(own)
            val panel = page.with(own, PANEL)
            val float = page.with(own, FLOAT)
            val widget = own[Part.WIDGET_BACK] ?: c.getColor(R.color.surface)
            return minOf(page.worst, panel.worst) >= SEEN &&
                Colors.contrast(own[Part.FLOAT_TEXT] ?: float.accent, float.back) >= SEEN &&
                own.filterKeys { it.place == Part.Place.PIECE }.values.all { Colors.contrast(it, page.bar) >= SEEN } &&
                Colors.contrast(own[Part.WIDGET_TEXT] ?: c.getColor(R.color.text), widget) >= SEEN &&
                Colors.contrast(own[Part.WIDGET_LEVEL] ?: c.getColor(R.color.accent), widget) >= SEEN
        }

        private const val SEEN = 1.4

        private val PANEL = listOf(Part.PANEL_BACK, Part.CARD, Part.PANEL_BAR, Part.LINE, Part.PANEL_TEXT, null, Part.PANEL_ACCENT)
        private val FLOAT = listOf(Part.FLOAT_BACK, null, null, null, Part.FLOAT_TEXT, null, Part.FLOAT_EDGE)

        /** The colors of [place] when they differ from a ready-made theme, else null. */
        private fun special(c: Context, place: Part.Place): Colors? {
            val own = exact(c).keys.any { it.place == Part.Place.PAGE || it.place == place }
            val sharp = lookPrefs(c).getBoolean("sharp", false)
            return if (sharp) colors(c, place).sharp() else if (own) colors(c, place) else null
        }

        /** To attach a screen to, so that it finds the user's exact colors. */
        fun base(c: Context): Context = special(c, Part.Place.PAGE)?.let { ExactColors.apply(c, it.list, Part.Place.PAGE) } ?: c

        fun choose(c: Context, theme: Theme) = lookPrefs(c).edit().putString("theme", theme.name).remove("pair").apply()

        /** Switches to the user's own theme, which starts as a copy of the one before. */
        fun chooseOwn(c: Context, background: Background = chosen(c).background(c), accent: Int = chosen(c).accent(c)) =
            lookPrefs(c).edit().putString("theme", OWN.name).putString("ownBackground", background.name).putInt("ownAccent", accent).remove("pair").apply()

        /** Everything that decides the look, to notice when it changes. */
        fun key(c: Context) = chosen(c).run { "${background(c)} ${accent(c)} ${exact(c)} ${Language.key(c)} ${Looks.key(c)}" }

        fun apply(c: Context) {
            applyColors(c)
            c.theme.applyStyle(R.style.Menus, true)
            if (Stillness.wanted()) c.theme.applyStyle(R.style.Still, true)
        }

        private fun applyColors(c: Context) {
            special(c, Part.Place.PAGE)?.let { return c.setTheme(it.style) }
            val theme = chosen(c)
            c.setTheme(theme.background(c).style)
            c.theme.applyStyle(Accent.style(c, theme.accent(c)) ?: return, true)
        }

        private val Colors.style get() = if (dark) R.style.OwnDarkTheme else R.style.OwnLightTheme

        /** For windows above other apps, which have no screen of ours. */
        fun wrap(plain: Context, place: Part.Place): Context {
            val base = Language.wrap(plain)
            val colors = special(base, place) ?: return ContextThemeWrapper(base, chosen(base).background(base).style).also {
                Accent.style(base, chosen(base).accent(base))?.let { style -> it.theme.applyStyle(style, true) }
            }
            // A copy first, because these colors are for this window only.
            val copy = base.createConfigurationContext(Configuration(base.resources.configuration))
            return ContextThemeWrapper(ExactColors.apply(copy, colors.list, place), colors.style)
        }
    }
}

private fun Resources.Theme.color(attr: Int) = obtainStyledAttributes(intArrayOf(attr)).run { getColor(0, 0).also { recycle() } }

/** The accent colors of res/values/themes.xml: every hue in a few shades, then grays. */
object Accent {
    const val HUES = 36
    /** From light to dark. */
    const val SHADES = 5
    /** The one that comes with the background. */
    const val PLAIN = -1
    const val WHITE = HUES * SHADES
    private const val VIVID = 2
    private const val LEAST_CONTRAST = 4.0

    /** [hue] counts from red in steps of 10 degrees; [HUES] means gray. */
    fun of(hue: Int, shade: Int = VIVID) = hue * SHADES + shade

    fun hue(accent: Int) = accent.coerceAtLeast(0) / SHADES
    fun shade(accent: Int) = accent.coerceAtLeast(0) % SHADES

    fun colors(c: Context): IntArray = c.resources.getIntArray(R.array.accent_colors)

    fun style(c: Context, accent: Int): Int? = if (accent == PLAIN) null else c.resources.obtainTypedArray(R.array.accents).run {
        getResourceId(accent.coerceIn(0, length() - 1), 0).also { recycle() }
    }

    fun readable(c: Context, accent: Int, background: Background): Int {
        if (accent == PLAIN) return accent
        val look = c.resources.newTheme().apply { applyStyle(background.style, true) }
        val under = listOf(R.attr.obBackground, R.attr.obSurface).map { look.color(it) }
        val colors = colors(c)
        fun reads(shade: Int) = under.all { Colors.contrast(colors[of(hue(accent), shade)], it) >= LEAST_CONTRAST }
        return (0 until SHADES).filter(::reads).minByOrNull { kotlin.math.abs(it - shade(accent)) }?.let { of(hue(accent), it) } ?: accent
    }

}
