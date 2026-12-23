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

fun lookPrefs(c: Context) = c.getSharedPreferences("look", Context.MODE_PRIVATE)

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

        fun choose(c: Context, theme: Theme) = lookPrefs(c).edit().putString("theme", theme.name).apply()

        /** Switches to the user's own theme, which starts as a copy of the one before. */
        fun chooseOwn(c: Context, background: Background = chosen(c).background(c), accent: Int = chosen(c).accent(c)) =
            lookPrefs(c).edit().putString("theme", OWN.name).putString("ownBackground", background.name).putInt("ownAccent", accent).apply()

        /** Everything that decides the look, to notice when it changes. */
        fun key(c: Context) = chosen(c).run { "${background(c)} ${accent(c)}" }

        fun apply(c: Context) {
            val theme = chosen(c)
            c.setTheme(theme.background(c).style)
            c.theme.applyStyle(Accent.style(c, theme.accent(c)) ?: return, true)
        }

        /** For windows above other apps, which have no screen of ours. */
        fun wrap(base: Context): Context = ContextThemeWrapper(base, chosen(base).background(base).style).also(::apply)
    }
}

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
        fun reads(shade: Int) = under.all { contrast(colors[of(hue(accent), shade)], it) >= LEAST_CONTRAST }
        return (0 until SHADES).filter(::reads).minByOrNull { kotlin.math.abs(it - shade(accent)) }?.let { of(hue(accent), it) } ?: accent
    }

    private fun Resources.Theme.color(attr: Int) = obtainStyledAttributes(intArrayOf(attr)).run { getColor(0, 0).also { recycle() } }

    private fun contrast(a: Int, b: Int): Double {
        val (dark, light) = listOf(a, b).map { Color.luminance(it).toDouble() }.sorted()
        return (light + 0.05) / (dark + 0.05)
    }
}
