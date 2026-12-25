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
    AMOLED(R.string.back_amoled, R.style.AmoledTheme), BLACK(R.string.back_black, R.style.BlackTheme),
    DARK(R.string.back_dark, R.style.DarkTheme), MIDNIGHT(R.string.back_midnight, R.style.MidnightTheme),
    FOREST(R.string.back_forest, R.style.ForestTheme), PLUM(R.string.back_plum, R.style.PlumTheme),
    COFFEE(R.string.back_coffee, R.style.CoffeeTheme), LIGHT(R.string.back_light, R.style.LightTheme),
    CREAM(R.string.back_cream, R.style.CreamTheme),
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
    OWN(R.string.theme_own, Background.BLACK);

    val available get() = this != PHONE || Build.VERSION.SDK_INT >= 31

    fun background(c: Context) = when {
        this == OWN -> Background.entries.find { it.name == lookPrefs(c).getString("ownBackground", null) && it.available } ?: dark
        c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES -> dark
        else -> light
    }

    /** The accent as chosen, or as near to it as can be read on the background. */
    fun accent(c: Context) = Accent.readable(c, if (this == OWN) lookPrefs(c).getInt("ownAccent", Accent.of(0)) else accent, background(c))

    companion object {
        fun chosen(c: Context) = entries.find { it.name == lookPrefs(c).getString("theme", null) && it.available } ?: BLACK_RED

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

        private fun stock(c: Context): Colors {
            val theme = chosen(c)
            val look = c.resources.newTheme().apply {
                applyStyle(theme.background(c).style, true)
                Accent.style(c, theme.accent(c))?.let { applyStyle(it, true) }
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

        private val PANEL = listOf(Part.PANEL_BACK, Part.CARD, Part.PANEL_BAR, Part.LINE, Part.PANEL_TEXT, null, Part.PANEL_ACCENT)
        private val FLOAT = listOf(Part.FLOAT_BACK, null, null, null, Part.FLOAT_TEXT, null, Part.FLOAT_EDGE)

        /** The colors of [place] when they differ from a ready-made theme, else null. */
        private fun special(c: Context, place: Part.Place): Colors? {
            val own = exact(c).keys.any { it.place == Part.Place.PAGE || it.place == place }
            return if (own) colors(c, place) else null
        }

        /** To attach a screen to, so that it finds the user's exact colors. */
        fun base(c: Context): Context = special(c, Part.Place.PAGE)?.let { ExactColors.apply(c, it.list, Part.Place.PAGE) } ?: c

        fun choose(c: Context, theme: Theme) = lookPrefs(c).edit().putString("theme", theme.name).apply()

        /** Switches to the user's own theme, which starts as a copy of the one before. */
        fun chooseOwn(c: Context, background: Background = chosen(c).background(c), accent: Int = chosen(c).accent(c)) =
            lookPrefs(c).edit().putString("theme", OWN.name).putString("ownBackground", background.name).putInt("ownAccent", accent).apply()

        /** Everything that decides the look, to notice when it changes. */
        fun key(c: Context) = chosen(c).run { "${background(c)} ${accent(c)} ${exact(c)} ${Language.key(c)}" }

        fun apply(c: Context) {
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
