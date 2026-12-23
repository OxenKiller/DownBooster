// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import android.util.TypedValue
import java.util.Locale

fun Context.themeColor(attr: Int): Int = TypedValue().also { theme.resolveAttribute(attr, it, true) }.data

private fun looks(c: Context) = c.getSharedPreferences("look", Context.MODE_PRIVATE)

enum class Theme(val label: Int) {
    BLACK_RED(R.string.theme_black_red), LIGHT(R.string.theme_light),
    DARK(R.string.theme_dark), SYSTEM(R.string.theme_system);

    companion object {
        fun chosen(c: Context) = entries.find { it.name == looks(c).getString("theme", null) } ?: BLACK_RED

        fun choose(c: Context, theme: Theme) = looks(c).edit().putString("theme", theme.name).apply()

        fun style(c: Context): Int = when (chosen(c)) {
            BLACK_RED -> R.style.AppTheme
            LIGHT -> R.style.LightTheme
            DARK -> R.style.DarkTheme
            SYSTEM -> {
                val night = c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                if (night == Configuration.UI_MODE_NIGHT_YES) R.style.DarkTheme else R.style.LightTheme
            }
        }
    }
}

/**
 * The app's language. To add one: translate res/values/strings.xml into res/values-xx/,
 * then add "xx" to [ALL] and to res/xml/locales.xml.
 */
object Language {
    const val SYSTEM = ""
    val ALL = listOf(SYSTEM, "en", "es")

    fun chosen(c: Context): String =
        if (Build.VERSION.SDK_INT >= 33) {
            c.getSystemService(LocaleManager::class.java).applicationLocales.let { if (it.isEmpty) SYSTEM else it[0].language }
        } else {
            looks(c).getString("language", SYSTEM).orEmpty()
        }

    /** Returns true when the screen must be recreated by the caller. */
    fun choose(c: Context, tag: String): Boolean {
        if (Build.VERSION.SDK_INT >= 33) {
            c.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag)
            return false
        }
        looks(c).edit().putString("language", tag).apply()
        return true
    }

    /** Applies the choice on Android 12 and older, which can't do it for us. */
    fun wrap(c: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return c
        val tag = chosen(c).ifEmpty { return c }
        return c.createConfigurationContext(Configuration().apply { setLocale(Locale.forLanguageTag(tag)) })
    }

    /** Each language in its own words. */
    fun name(tag: String): String =
        Locale.forLanguageTag(tag).let { l -> l.getDisplayLanguage(l).replaceFirstChar { it.titlecase(l) } }
}
