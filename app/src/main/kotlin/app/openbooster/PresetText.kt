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
    private const val MAX_FILTERS = 200
    private const val MAX_LINE = 400
    const val MAX_NAME = 60

    /** On one line, without invisible characters that could turn other text around. */
    fun clean(name: String, most: Int = MAX_NAME): String {
        val short = name.take(most * 4).map { if (it.isWhitespace() || it.isISOControl()) ' ' else it }
            .filter { it.category != CharCategory.FORMAT || it == '\u200C' || it == '\u200D' } // Those join letters and emoji.
            .joinToString("").replace(Regex(" +"), " ").trim().take(most)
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
        val filters = lines.filter { it.startsWith("Filter", ignoreCase = true) }.take(MAX_FILTERS + 1).toList()
        val graphic = "GraphicEQ:" in start
        if (graphic == filters.isNotEmpty()) throw JSONException("Neither a curve nor filters, or both")
        val curve = if (graphic) Eq.parse(start.replace("\r", ""), bands) ?: throw JSONException("No curve") else {
            if (lines.any { line -> UNSUPPORTED.any { line.startsWith(it, ignoreCase = true) } }) throw JSONException("Not a plain filter list")
            val preamp = lines.find { it.startsWith("Preamp:", ignoreCase = true) }
                ?.let { it.substringAfter(':').trim().substringBefore(' ').number() ?: throw JSONException("Bad preamp") } ?: 0f
            PresetMath.curve(filters.mapNotNull(::filter).ifEmpty { throw JSONException("No filters") }, preamp, bands)
        }
        val given = lines.take(5).find { it.startsWith(NAME) }?.substringAfter(NAME)
        val extras = lines.find { it.startsWith(EXTRAS) }?.let(::extras)
        return listOf(Incoming(clean(given ?: name), curve, Details(extras = extras)))
    }

    /** Settings of Equalizer APO that make a file more than one curve for everything. */
    private val UNSUPPORTED = listOf("Include", "Channel", "Copy", "Delay", "Convolution", "If", "Device", "Stage")

    private fun String.number() = replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() }

    /** Null for a filter that is switched off. */
    private fun filter(line: String): PresetMath.Filter? {
        val words = line.substringAfter(':').trim().split(' ', '\t').filter { it.isNotEmpty() }
        if (words.firstOrNull().equals("OFF", ignoreCase = true)) return null
        fun after(word: String) = words.indexOfFirst { it.equals(word, ignoreCase = true) }.takeIf { it >= 0 }?.let { words.getOrNull(it + 1) }?.number()
        val kind = when (words.getOrNull(1)?.uppercase()) {
            "PK", "PEQ" -> PresetMath.Filter.Kind.PEAK
            "LS", "LSC" -> PresetMath.Filter.Kind.LOW_SHELF
            "HS", "HSC" -> PresetMath.Filter.Kind.HIGH_SHELF
            "NONE" -> return null
            else -> throw JSONException("Unknown filter")
        }
        val hz = after("Fc")?.takeIf { it in 1f..23000f }
        val db = after("Gain")?.takeIf { it in -60f..60f }
        val q = after("Q")?.takeIf { it in 0.01f..100f }
        if (hz == null || db == null || q == null) throw JSONException("Incomplete filter")
        return PresetMath.Filter(kind, hz, db, q)
    }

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
