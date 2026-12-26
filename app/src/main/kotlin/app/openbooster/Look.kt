// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * The app's language. To add one: write its texts with tools/languages.py,
 * then add its tag to [TAGS] and to res/xml/locales.xml.
 */
object Language {
    const val SYSTEM = ""
    /** A code that no language has. As a kind of English, it would be shown on every phone that isn't set to American English. */
    private const val PIRATE = "qaa"

    private val TAGS = listOf(
        "en", "es", "pt-BR", "fr", "de", "it", "ru", "uk", "pl", "nl", "tr", "id", "vi", "ar", "fa", "he", "hi",
        "zh-Hans", "zh-Hant", "ja", "ko", "ro", "cs", "sv", "el", "th", "bn", "ur",
        "ms", "sw", "hu", "bg", "sr", "sr-Latn", "da", "nb", "uz", "ne", PIRATE,
    )

    /** How many entries [ALL] has, known without the slow part. */
    val count get() = TAGS.size + 1

    /** Every translation in the app, ordered by the name each language gives itself. Slow to find out, so only when asked for. */
    val ALL by lazy { listOf(SYSTEM) + TAGS.sortedBy { name(it).lowercase() } }

    fun chosen(c: Context): String =
        if (Build.VERSION.SDK_INT >= 33) {
            c.getSystemService(LocaleManager::class.java).applicationLocales.let { if (it.isEmpty) SYSTEM else known(it[0]) }
        } else {
            lookPrefs(c).getString("language", SYSTEM).orEmpty()
        }

    /** Android may give back a longer or older form of the tag, such as zh-Hant-TW or iw. */
    private fun known(locale: Locale): String {
        val matches = TAGS.filter { Locale.forLanguageTag(it).language == locale.language }
        return matches.find { Locale.forLanguageTag(it).script == locale.script } ?: matches.firstOrNull() ?: SYSTEM
    }

    /** Returns true when the screen must be recreated by the caller. */
    fun choose(c: Context, tag: String): Boolean {
        if (Build.VERSION.SDK_INT >= 33) {
            c.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag)
            return false
        }
        lookPrefs(c).edit().putString("language", tag).apply()
        return true
    }

    /**
     * Applies the choice on Android 12 and older, which can't do it for us. Everywhere, writes numbers
     * with the digits 0 to 9, because only some would change to those of the language.
     */
    fun wrap(c: Context): Context {
        val now = c.resources.configuration.locales[0]
        val chosen = if (Build.VERSION.SDK_INT >= 33) SYSTEM else chosen(c)
        val wanted = withPlainDigits(if (chosen == SYSTEM) now else Locale.forLanguageTag(chosen))
        if (Build.VERSION.SDK_INT < 33) {
            // Decides where words are hyphenated, and the shapes of Chinese and Japanese characters.
            val all = if (chosen == SYSTEM) Resources.getSystem().configuration.locales else LocaleList(wanted)
            if (LocaleList.getDefault() != all) LocaleList.setDefault(all)
        }
        if (wanted == now) return c
        return c.createConfigurationContext(Configuration().apply { setLocale(wanted) })
    }

    private fun withPlainDigits(l: Locale) =
        if (DecimalFormatSymbols.getInstance(l).zeroDigit == '0') l
        else Locale.Builder().setLocale(l).setUnicodeLocaleKeyword("nu", "latn").build()

    /** Changes whenever the texts of [c] would be in another language. */
    fun key(c: Context): String = c.resources.configuration.locales.toLanguageTags() + if (Build.VERSION.SDK_INT >= 33) "" else chosen(c)

    /** A text in the phone's own language, for someone who can't read the one the app is in. */
    fun phoneText(c: Context, text: Int): String {
        val phone = if (Build.VERSION.SDK_INT >= 33) c.getSystemService(LocaleManager::class.java).systemLocales
        else Resources.getSystem().configuration.locales
        return c.createConfigurationContext(Configuration().apply { setLocales(phone) }).say(text)
    }

    /** Each language in its own words. */
    fun name(tag: String): String = if (tag == PIRATE) "Pirate English" else Locale.forLanguageTag(tag).let { l ->
        val name = if (l.script.isEmpty() && l.country.isEmpty()) l.getDisplayLanguage(l) else l.getDisplayName(l)
        name.replaceFirstChar { it.titlecase(l) }
    }
}
