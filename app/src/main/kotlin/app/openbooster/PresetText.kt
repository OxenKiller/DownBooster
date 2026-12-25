// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import org.json.JSONException
import org.json.JSONObject

/** A preset that came from outside. */
class Incoming(val name: String, val curve: List<Float>, val details: Details = Details())

/** Presets as text and files. Everything read here may be broken or made to do harm. */
object PresetText {
    private const val NAME = "DownBooster preset:"
    private const val EXTRAS = "Extras:"
    private const val MAX_LINE = 400
    const val MAX_NAME = 60

    /**
     * On one line, without invisible characters that could turn other text around, and without those that Android
     * can't read back from saved settings: it would lose all of them at the next start.
     */
    fun clean(name: String, most: Int = MAX_NAME): String {
        val short = name.take(most * 4).map { if (it.isWhitespace() || it.isISOControl()) ' ' else it }
            .filter { it.category != CharCategory.FORMAT || it == '\u200C' || it == '\u200D' } // Those join letters and emoji.
            .filter { it < '\uFFFE' }.joinToString("").toByteArray().decodeToString() // Leaves no halves of characters.
            .replace(Regex(" +"), " ").trim().take(most)
        return if (short.lastOrNull()?.isHighSurrogate() == true) short.dropLast(1) else short
    }

    /** A preset that people and other apps can read: the curve is in the GraphicEQ format. */
    fun write(name: String, curve: List<Float>, extras: Extras?, bands: EqBands) = buildString {
        append(NAME).append(' ').append(name).append('\n').append(Eq.format(curve, bands))
        if (extras != null) append('\n').append(EXTRAS)
            .append(" bass=${extras.bass} sub=${extras.subBass} wide=${extras.surround} voices=${if (extras.voices) 1 else 0}")
    }

    /**
     * Reads our own files and texts, GraphicEQ curves, and the filter lists of Equalizer APO and AutoEq.
     * @throws JSONException when it is none of them, or has parts that can't be turned into a curve.
     */
    fun read(text: String, name: String, bands: EqBands): List<Incoming> {
        val start = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (start.startsWith("{")) return file(start, bands)
        val lines = start.lineSequence().map { it.trim().take(MAX_LINE) }
        val graphic = "GraphicEQ:" in start
        if (graphic == lines.any { it.startsWith("Filter", ignoreCase = true) }) throw JSONException("Neither a curve nor filters, or both")
        val curve = if (graphic) Eq.parse(start.replace("\r", ""), bands) ?: throw JSONException("No curve") else {
            if (lines.any { line -> UNSUPPORTED.any { line.startsWith(it, ignoreCase = true) } }) throw JSONException("Not a plain filter list")
            // Older lists call shelves LS and HS.
            val its = Filters.read(lines.joinToString("\n") { it.replace(SHORT_SHELF, "ON $1C ") }) ?: throw JSONException("No filters")
            if (its.unread > 0) throw JSONException("Unknown or incomplete filter")
            PresetMath.curve(its.filters, bands)
        }
        val given = lines.take(5).find { it.startsWith(NAME) }?.substringAfter(NAME)
        val extras = lines.find { it.startsWith(EXTRAS) }?.let(::extras)
        return listOf(Incoming(clean(given ?: name), curve, Details(extras = extras)))
    }

    private val SHORT_SHELF = Regex("ON\\s+([LH]S)\\s", RegexOption.IGNORE_CASE)

    /** Settings of Equalizer APO that make a file more than one curve for everything. */
    private val UNSUPPORTED = listOf("Include", "Channel", "Copy", "Delay", "Convolution", "If", "Device", "Stage")

    private fun extras(line: String): Extras {
        val values = line.substringAfter(EXTRAS).trim().split(' ').associate { it.substringBefore('=') to (it.substringAfter('=', "").toIntOrNull() ?: 0) }
        fun percent(key: String) = (values[key] ?: 0).coerceIn(0, 100)
        return Extras(percent("bass"), percent("sub"), percent("wide"), values["voices"] == 1)
    }

    /** Like the files of older versions, which leave out the details they don't know. */
    fun toFile(presets: List<Preset>, bands: EqBands): String {
        val json = JSONObject(Eq.toFile(presets.associate { it.name to it.curve }, bands))
        val details = JSONObject()
        for (preset in presets) preset.details.copy(used = 0).takeIf { it != Details() }?.let { details.put(preset.name, it.toJson()) }
        return json.put("details", details).toString(2)
    }

    private fun file(text: String, bands: EqBands): List<Incoming> {
        val curves = Eq.fromFile(text, bands)
        val details = JSONObject(text).optJSONObject("details")
        return curves.map { (name, curve) ->
            Incoming(clean(name).ifEmpty { "?" }, curve, details?.optJSONObject(name)?.let(Details::from) ?: Details())
        }
    }
}
