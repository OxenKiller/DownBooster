// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Locale
import kotlin.math.ln
import kotlin.math.abs
import kotlin.math.log10

/** Where sound is playing. Each output keeps its own [Sound] settings. */
enum class Output(val label: Int) {
    SPEAKER(R.string.speaker), WIRED(R.string.wired), BLUETOOTH(R.string.bluetooth)
}

/** Everything that shapes the sound. */
data class Sound(
    /** In dB. Saved separately, and only with booster memory on: normally every start is at 0 dB. */
    val boost: Float = 0f,
    /** One gain in dB per equalizer band of this phone; empty means flat. */
    val eq: List<Float> = emptyList(),
    /** Turns [eq], [bass], [subBass], [surround], [voices] and [shape] on or off together. */
    val eqOn: Boolean = true,
    /** In percent, like [subBass] and [surround]. */
    val bass: Int = 0,
    val subBass: Int = 0,
    val surround: Int = 0,
    /** Lifts quiet speech and holds back sudden loud sounds. */
    val voices: Boolean = false,
    /** From -100 (only left) to 100 (only right). Works without the equalizer too. */
    val balance: Int = 0,
    val shape: Shape = Shape(),
    /** What works together with [eq]: a curve of its own for the right ear, precise filters, and headphone correction. */
    val layers: Layers = Layers(),
) {
    /** Without what [eqOn] has turned off. */
    val inUse get() = if (eqOn) this else Sound(boost = boost, balance = balance, shape = shape.limiterOnly, layers = layers.beneath)

    /** How much quieter the left and the right side get, in dB. Neither ever gets louder. */
    val sidesDb: List<Float>
        get() {
            val quieter = maxOf(SIDE_OFF_DB, 20 * log10(maxOf(1e-6f, 1 - abs(balance) / 100f)))
            return listOf(if (balance > 0) quieter else 0f, if (balance < 0) quieter else 0f)
        }

    /** [place] is an output, or one device; see [Booster.place]. */
    fun save(prefs: SharedPreferences, place: String) {
        val json = JSONObject().put("eq", Eq.toJson(eq)).put("bass", bass).put("surround", surround)
            .put("subBass", subBass).put("eqOn", eqOn).put("voices", voices).put("balance", balance)
            .put("shape", shape.toJson()).put("layers", layers.toJson())
        prefs.edit().putString("sound.$place", json.toString()).apply()
    }

    companion object {
        private const val SIDE_OFF_DB = -60f

        /** A device that was never used before starts with what its [output] had. */
        fun load(prefs: SharedPreferences, place: String, output: Output): Sound {
            val text = prefs.getString("sound.$place", null)
                ?: (if (':' in place) prefs.getString("sound.${RuleDevices.NEW}", null) else null) ?: prefs.getString("sound.$output", null) ?: return Sound()
            return try {
                val j = JSONObject(text)
                Sound(eq = Eq.fromJson(j.getJSONArray("eq")), bass = j.getInt("bass").coerceIn(0, 100), surround = j.getInt("surround").coerceIn(0, 100),
                    subBass = j.optInt("subBass").coerceIn(0, 100), eqOn = j.optBoolean("eqOn", true), voices = j.optBoolean("voices"),
                    balance = j.optInt("balance").coerceIn(-100, 100), shape = Shape.fromJson(j.optJSONObject("shape")),
                    layers = Layers.load(j.optJSONObject("layers"), own = prefs.contains("sound.$place")))
            } catch (e: JSONException) {
                Sound()
            }
        }
    }
}

/** What the user wants for one app. [volume] is in percent of the phone's media volume. */
data class AppChoice(
    val boost: Boolean, val volume: Int = 100,
    /** The [Preset.id] of its own equalizer curve, or null for the one that everything has. */
    val preset: String? = null,
) {
    /** The volume as a change in dB. Squared, so that half way sounds about half as loud. */
    val volumeDb get() = if (volume <= 0) SILENT_DB else maxOf(SILENT_DB, 40 * log10(volume / 100f))

    private companion object {
        const val SILENT_DB = -100f
    }
}

/** The equalizer this phone really has. */
class EqBands(val hz: List<Float>, val minDb: Float, val maxDb: Float)

/** Equalizer curves as (Hz, dB) points, which can be fitted to any phone's bands. */
object Eq {
    private const val FILE_FORMAT = "open-booster-presets"
    private val PRESET_HZ = listOf(40f, 100f, 250f, 600f, 1500f, 4000f, 8000f, 14000f)

    /** Gains at [PRESET_HZ], in the order of R.array.eq_presets. */
    private val PRESETS = listOf(
        listOf(0, 0, 0, 0, 0, 0, 0, 0), // Flat
        listOf(6, 5, 3, 0, 0, 0, 0, 0), // Bass
        listOf(8, 5, 1, -1, -2, -2, -3, -4), // Deep
        listOf(0, 0, 0, 0, 1, 4, 6, 7), // Treble
        listOf(-5, -3, 0, 2, 5, 4, 1, -1), // Vocals
        listOf(4, 4, 1, -2, 0, 3, 4, 4), // Rock
        listOf(1, 2, 1, 0, 2, 3, 2, 2), // Pop
        listOf(7, 6, 2, -1, 0, 1, 2, 2), // Hip Hop
        listOf(5, 6, 3, -1, 1, 2, 2, 3), // R&B
        listOf(2, 3, 2, 0, -1, 1, 2, 3), // Jazz
        listOf(2, 3, 3, 1, 1, 2, 0, -1), // Blues
        listOf(1, 1, 0, 0, 0, 1, 2, 4), // Classical
        listOf(-1, 1, 2, 1, 2, 3, 2, 1), // Piano
        listOf(1, 3, 2, 0, 1, 2, 3, 2), // Acoustic
        listOf(-1, 2, 2, 1, 2, 2, 1, 1), // Folk
        listOf(1, 3, 1, 0, 2, 4, 3, 1), // Country
        listOf(3, 4, 0, -1, 1, 3, 5, 4), // Latin
        listOf(6, 7, 2, -2, 0, 2, 4, 3), // Dance
        listOf(6, 4, 0, -2, 1, 2, 4, 6), // Electronic
        listOf(3, 5, 0, -3, 1, 5, 4, 2), // Heavy Metal
        listOf(1, 2, 3, 2, 0, -2, -3, -3), // Lounge
        listOf(-3, -1, 2, 3, 1, -1, -3, -5), // Small Room
        listOf(2, 2, -1, -2, -1, 0, -1, -3), // Large Room
        listOf(4, 2, -2, -3, -2, -1, -3, -6), // Hall
        listOf(-4, -2, 0, 1, 1, -1, -3, -5), // Night: no rumble through the wall, nothing sharp
    )

    /** Numbers of bands to choose from besides the phone's own. */
    val COUNTS = listOf(5, 10, 15, 31)

    private val LAYOUTS: Map<Int, EqBands> = mapOf(
        5 to listOf(60, 230, 910, 3600, 14000),
        10 to listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000),
        15 to listOf(25, 40, 63, 100, 160, 250, 400, 630, 1000, 1600, 2500, 4000, 6300, 10000, 16000),
        31 to listOf(20, 25, 31, 40, 50, 63, 80, 100, 125, 160, 200, 250, 315, 400, 500, 630, 800, 1000, 1250, 1600,
            2000, 2500, 3150, 4000, 5000, 6300, 8000, 10000, 12500, 16000, 20000),
    ).mapValues { (_, hz) -> EqBands(hz.map { it.toFloat() }, -RANGE_DB, RANGE_DB) }

    /** The bands for the chosen [count], or the phone's own (null when it has none) for 0. */
    fun bands(count: Int): EqBands? = LAYOUTS[count] ?: Effects.bands

    /** Changes a curve made with another number of bands to fit [bands]. */
    fun adapt(eq: List<Float>, bands: EqBands): List<Float> {
        if (eq.isEmpty()) return eq
        if (eq.size == bands.hz.size) return eq.map { it.coerceIn(bands.minDb, bands.maxDb) } // A restored file can hold anything.
        val hz = Effects.bands?.hz?.takeIf { it.size == eq.size } ?: LAYOUTS[eq.size]?.hz ?: return emptyList()
        return fit(hz.zip(eq), bands)
    }

    private const val RANGE_DB = 15f

    val presets get() = PRESETS.size

    fun preset(index: Int, bands: EqBands) = fit(PRESET_HZ.zip(PRESETS[index].map { it.toFloat() }), bands)

    fun fit(points: List<Pair<Float, Float>>, bands: EqBands) = interpolate(points, bands.hz).map { db ->
        (Math.round(db * 2) / 2f).coerceIn(bands.minDb, bands.maxDb)
    }

    /** The gain at each frequency in [at], interpolated over log frequency. */
    fun interpolate(points: List<Pair<Float, Float>>, at: List<Float>) = at.map { hz ->
        val above = points.indexOfFirst { it.first >= hz }
        when (above) {
            -1 -> points.last().second
            0 -> points.first().second
            else -> {
                val (lowHz, lowDb) = points[above - 1]
                val (highHz, highDb) = points[above]
                lowDb + (highDb - lowDb) * ln(hz / lowHz) / ln(highHz / lowHz)
            }
        }
    }

    /** In steps of 0.1 dB, so that adding and taking away leaves no crumbs. */
    fun tenth(db: Float) = Math.round(db * 10) / 10f

    /** Reads the "GraphicEQ: 20 -1.5; 21 -1.4; ..." format used by AutoEq and others. */
    fun parse(text: String, bands: EqBands): List<Float>? = points(text)?.let { fit(it, bands) }

    /** The same with every point as (Hz, dB), or null when there are fewer than two. */
    fun points(text: String): List<Pair<Float, Float>>? =
        text.substringAfter("GraphicEQ:").split(";", "\n").mapNotNull { entry ->
            val parts = entry.trim().split(Regex("\\s+"))
            val hz = parts[0].toFloatOrNull()
            val db = parts.getOrNull(1)?.toFloatOrNull()
            if (parts.size == 2 && hz != null && db != null && hz > 0 && hz.isFinite() && db.isFinite()) hz to db
            else null
        }.sortedBy { it.first }.distinctBy { it.first }.takeIf { it.size >= 2 }

    fun format(eq: List<Float>, bands: EqBands) = "GraphicEQ: " + bands.hz.zip(eq).joinToString("; ") { (hz, db) ->
        String.format(Locale.US, "%.0f %.1f", hz, db)
    }

    /** Saved curves as a file any phone can read, whatever its bands are. */
    fun toFile(curves: Map<String, List<Float>>, bands: EqBands): String {
        val presets = JSONObject()
        for ((name, eq) in curves) {
            val points = JSONArray()
            bands.hz.zip(eq).forEach { (hz, db) -> points.put(JSONArray().put(hz.toDouble()).put(db.toDouble())) }
            presets.put(name, points)
        }
        return JSONObject().put("format", FILE_FORMAT).put("version", 1).put("presets", presets).toString(2)
    }

    /** @throws JSONException when this isn't a preset file. */
    fun fromFile(text: String, bands: EqBands): Map<String, List<Float>> {
        val json = try {
            JSONObject(text)
        } catch (e: StackOverflowError) { // Made with thousands of brackets inside each other.
            throw JSONException("Nested too deeply")
        }
        if (json.optString("format") != FILE_FORMAT) throw JSONException("Not a preset file")
        val presets = json.getJSONObject("presets")
        return presets.keys().asSequence().take(500).associate { name ->
            val list = presets.getJSONArray(name)
            val points = List(list.length()) {
                val point = list.getJSONArray(it)
                point.getDouble(0).toFloat() to point.getDouble(1).toFloat()
            }.filter { it.first > 0 && it.first.isFinite() && it.second.isFinite() }.sortedBy { it.first }.distinctBy { it.first }
            if (points.isEmpty()) throw JSONException("Empty preset")
            name.take(60) to fit(points, bands)
        }
    }

    fun toJson(eq: List<Float>) = JSONArray().apply { eq.forEach { put(it.toDouble()) } }

    fun fromJson(json: JSONArray) = List(json.length()) { json.getDouble(it).toFloat().let { db -> if (db.isFinite()) db else 0f } }
}
