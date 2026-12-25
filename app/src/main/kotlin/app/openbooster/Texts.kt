// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.os.LocaleList
import android.util.SparseIntArray

/**
 * The translations. Android keeps its own texts uncompressed, all languages at once, which would take most of the
 * app's size. These are in compressed files for each language instead: the short ones, and the long ones, which are
 * read when the first of them is shown. English is in Android's table, as are the few texts that layouts use.
 */
private class Texts(private val file: Int, ids: IntArray) {
    private class Lines(val of: LocaleList, val texts: List<String>)

    private val numbers = SparseIntArray(ids.size).apply { ids.forEachIndexed { line, id -> put(id, line) } }
    @Volatile private var last: Lines? = null

    /** Empty in English. */
    fun lines(c: Context): List<String> {
        val locales = c.resources.configuration.locales
        last?.let { if (it.of == locales) return it.texts }
        val texts = c.resources.openRawResource(file).bufferedReader().useLines { all ->
            all.map { it.replace("\\n", "\n") }.toList()
        }
        last = Lines(locales, texts)
        return texts
    }

    fun has(id: Int) = numbers.indexOfKey(id) >= 0

    fun find(c: Context, id: Int): String? = lines(c).getOrNull(numbers.get(id, -1))
}

private val short by lazy { Texts(R.raw.texts, SHORT_TEXTS) }
private val long by lazy { Texts(R.raw.long_texts, LONG_TEXTS) }

/** The text [id] in the app's language. Use this rather than getString, which knows most texts only in English. */
fun Context.say(id: Int): String = (if (long.has(id)) long else short).find(this, id) ?: getString(id)

fun Context.say(id: Int, vararg values: Any?): String = say(id).format(resources.configuration.locales[0], *values)

/** The items of the list [id] in the app's language. */
fun Context.list(id: Int): List<String> {
    val english = resources.getStringArray(id).toList()
    val at = LISTS.indexOf(id)
    val lines = short.lines(this)
    if (at < 0 || lines.isEmpty()) return english
    val from = SHORT_TEXTS.size + LISTS.take(at).sumOf { resources.getStringArray(it).size }
    return lines.subList(from, from + english.size)
}

/** Questions, each followed by its answer. */
fun Context.questions(): List<String> =
    long.lines(this).drop(LONG_TEXTS.size).ifEmpty { resources.getStringArray(R.array.faq).toList() }

/** A dialog whose texts are in the app's language. Android's own would look only in its table. */
class Ask(context: Context) : AlertDialog.Builder(context) {
    override fun setTitle(title: Int): AlertDialog.Builder = setTitle(context.say(title))
    override fun setMessage(message: Int): AlertDialog.Builder = setMessage(context.say(message))
    override fun setPositiveButton(text: Int, action: DialogInterface.OnClickListener?): AlertDialog.Builder = setPositiveButton(context.say(text), action)
    override fun setNegativeButton(text: Int, action: DialogInterface.OnClickListener?): AlertDialog.Builder = setNegativeButton(context.say(text), action)
    override fun setNeutralButton(text: Int, action: DialogInterface.OnClickListener?): AlertDialog.Builder = setNeutralButton(context.say(text), action)
}
