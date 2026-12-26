// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

/** The three parts of a sound that everybody knows. */
enum class Region(val label: Int) { BASS(R.string.region_bass), VOICES(R.string.region_voices), TREBLE(R.string.region_treble) }

/** Plain names for ranges of the sound, up to [end] Hz, and what more or less of each one does. */
enum class Zone(val label: Int, val end: Float, val region: Region, val more: Int, val less: Int) {
    RUMBLE(R.string.zone_rumble, 80f, Region.BASS, R.string.zone_rumble_more, R.string.zone_rumble_less),
    PUNCH(R.string.zone_punch, 300f, Region.BASS, R.string.zone_punch_more, R.string.zone_punch_less),
    BODY(R.string.zone_body, 1400f, Region.VOICES, R.string.zone_body_more, R.string.zone_body_less),
    CLARITY(R.string.zone_clarity, 5600f, Region.VOICES, R.string.zone_clarity_more, R.string.zone_clarity_less),
    SPARKLE(R.string.zone_sparkle, 20000f, Region.TREBLE, R.string.zone_sparkle_more, R.string.zone_sparkle_less);

    /** Places in the range where a curve is read to know how loud the whole range is. */
    private val places by lazy {
        val start = if (ordinal == 0) 30f else entries[ordinal - 1].end
        List(5) { start * (end / start).pow((it + 0.5f) / 5) }
    }

    /** What the curve [eq] does to this range on average, in dB. */
    fun level(eq: List<Float>, hz: List<Float>) = Eq.interpolate(hz.zip(eq), places).average().toFloat()

    companion object {
        fun of(hz: Float) = entries.firstOrNull { hz <= it.end } ?: SPARKLE
    }
}

/** Changes to a whole curve. */
object Curves {
    /** Low and high change places. */
    fun mirrored(eq: List<Float>) = eq.reversed()
    fun inverted(eq: List<Float>, bands: EqBands) = eq.map { (-it).coerceIn(bands.minDb, bands.maxDb) + 0f }
    fun halved(eq: List<Float>) = eq.map { Eq.tenth(it / 2) }
    fun smoothed(eq: List<Float>) = eq.indices.map {
        Eq.tenth((eq[maxOf(0, it - 1)] + 2 * eq[it] + eq[minOf(eq.lastIndex, it + 1)]) / 4)
    }

    /** [eq] with the bands of [region] taken from [other]. */
    fun withPart(eq: List<Float>, other: List<Float>, hz: List<Float>, region: Region) =
        eq.indices.map { if (Zone.of(hz[it]).region == region) other[it] else eq[it] }

    /** [new], but with the [old] value for bands that are locked. */
    fun kept(new: List<Float>, old: List<Float>, locked: Set<Int>) = new.mapIndexed { i, db -> if (i in locked) old.getOrElse(i) { 0f } else db }

    /** The average of [db] over the range of the sound that each band stands for, so that narrow shapes aren't missed between bands. */
    fun averaged(bands: EqBands, db: (Float) -> Double): List<Float> {
        val hz = bands.hz
        return hz.indices.map { i ->
            val low = if (i == 0) hz[0] / 1.4f else sqrt(hz[i - 1] * hz[i])
            val high = if (i == hz.lastIndex) minOf(hz[i] * 1.4f, 20000f) else sqrt(hz[i] * hz[i + 1])
            Eq.tenth(List(PLACES) { db(low * (high / low).pow((it + 0.5f) / PLACES)) }.average().toFloat()).coerceIn(bands.minDb, bands.maxDb)
        }
    }

    private const val PLACES = 9

    // In words

    /** The two ranges that change most, such as "Punch +6.0 dB, Sparkle −3.0 dB". */
    fun short(c: Context, eq: List<Float>, hz: List<Float>): String {
        val levels = Zone.entries.map { it to it.level(eq, hz) }.filter { abs(it.second) >= HEARD_DB }.sortedByDescending { abs(it.second) }
        if (levels.isEmpty()) return single(c, eq, hz) ?: c.say(R.string.curve_flat)
        return levels.take(2).joinToString { (zone, db) -> c.say(zone.label) + " " + c.say(R.string.db, db) }
    }

    /** One sentence for each range that changes. */
    fun explained(c: Context, eq: List<Float>, hz: List<Float>): String {
        val lines = Zone.entries.mapNotNull { zone ->
            val db = zone.level(eq, hz)
            val much = when {
                db >= 7 -> R.string.much_more
                db >= 3 -> R.string.clearly_more
                db >= HEARD_DB -> R.string.little_more
                db <= -7 -> R.string.much_less
                db <= -3 -> R.string.clearly_less
                db <= -HEARD_DB -> R.string.little_less
                else -> return@mapNotNull null
            }
            c.say(R.string.explain_line, c.say(zone.label), c.say(much), c.say(if (db > 0) zone.more else zone.less))
        }
        return if (lines.isEmpty()) single(c, eq, hz) ?: c.say(R.string.explain_flat) else lines.joinToString("\n\n")
    }

    /** The band that changes most, for a change too narrow to matter to a whole range. Null if the curve is flat. */
    private fun single(c: Context, eq: List<Float>, hz: List<Float>): String? {
        val most = eq.indices.maxByOrNull { abs(eq[it]) }?.takeIf { abs(eq[it]) >= HEARD_DB } ?: return null
        return band(c, hz[most]) + " " + c.say(R.string.db, eq[most])
    }

    /** Without a needless ".0". */
    fun plain(value: Float) = if (value % 1 == 0f) value.toInt().toString() else value.toString()

    /** A number as people type it, with a point or a comma and the digits of any language. */
    fun typed(text: String): Float? = text.trim().map {
        when {
            it.isDigit() -> '0' + Character.digit(it, 10)
            it == ',' || it == '٫' -> '.'
            it == '−' -> '-'
            else -> it
        }
    }.joinToString("").toFloatOrNull()?.takeIf { it.isFinite() }

    /** Such as "125 Hz, Punch". */
    fun band(c: Context, hz: Float): String {
        val place = if (hz >= 1000) c.say(R.string.khz, plain(hz / 1000)) else c.say(R.string.hz, plain(hz))
        return c.say(R.string.band_name, place, c.say(Zone.of(hz).label))
    }

    /** What is unusually strong about the sound, or null. */
    fun warning(c: Context, sound: Sound, bands: EqBands, bassDb: Int, speaker: Boolean): String? {
        val left = ends(sound, bands, false)
        val right = ends(sound, bands, true)
        val lifted = CHECKED_HZ.mapIndexed { i, hz ->
            val bass = if (hz <= 100) bassDb * (sound.bass + if (hz <= 50) sound.subBass else 0) / 100f else 0f
            hz to bass + maxOf(left[i], right[i])
        }
        val (hz, most) = lifted.maxBy { it.second }
        val deep = lifted.filter { it.first <= 50 }.maxOf { it.second }
        return when {
            speaker && deep >= 10 -> c.say(R.string.warn_deep)
            most >= EXTREME_DB -> c.say(R.string.warn_strong, c.say(Zone.of(hz).label), c.say(R.string.db, most))
            jumps(sound.eq) || jumps(sound.layers.right(sound.eq)) -> c.say(R.string.warn_jump)
            else -> null
        }
    }

    private fun ends(sound: Sound, bands: EqBands, right: Boolean) = sound.layers.curve(sound.eq, bands.hz, CHECKED_HZ, right)
    private fun jumps(eq: List<Float>) = eq.zipWithNext().any { (a, b) -> abs(a - b) >= if (eq.size > 15) 9 else 14 }

    /** Smaller changes than this are hard to hear. */
    private const val HEARD_DB = 1f
    private const val EXTREME_DB = 15f
    private val CHECKED_HZ = List(31) { 30f * 600f.pow(it / 30f) }
}

/** How the equalizer page looks and works, and which curves were used. Main thread only. */
object EqOptions {
    var fine by Saved("eqFine", false)
    var colors by Saved("eqColors", false)
    /** Draw what the phone really plays over the bars. */
    var played by Saved("eqPlayed", true)
    var music by Saved("eqMusic", true)
    /** Whether each ear has a curve of its own to edit. */
    var ears by Saved("eqEars", false)
    /** Whether precise points stay on musical notes. */
    var notes by Saved("eqNotes", false)

    private class Saved(val key: String, val default: Boolean) {
        operator fun getValue(o: EqOptions, p: Any?) = Options.text(key)?.toBoolean() ?: default
        operator fun setValue(o: EqOptions, p: Any?, value: Boolean) = Options.setText(key, value.toString())
    }

    /** Bands of the current layout that keep their value. */
    fun locked(count: Int) = set("eqLocked", count)
    fun lock(count: Int, bands: Set<Int>) = Options.setText("eqLocked", text(count, bands))
    /** Bands that move together. */
    fun together(count: Int) = set("eqTogether", count)
    fun join(count: Int, bands: Set<Int>) = Options.setText("eqTogether", text(count, bands))

    /** Saved with the number of bands, because band 3 of 5 isn't band 3 of 31. */
    private fun text(count: Int, bands: Set<Int>) = if (bands.isEmpty()) null else "$count:" + bands.sorted().joinToString(",")
    private fun set(key: String, count: Int): Set<Int> {
        val (saved, bands) = Options.text(key)?.split(":")?.takeIf { it.size == 2 } ?: return emptySet()
        return if (saved != count.toString()) emptySet() else bands.split(",").mapNotNull { it.toIntOrNull() }.filter { it in 0 until count }.toSet()
    }

    // The last curves

    class Used(val at: Long, val eq: List<Float>)

    private const val KEPT = 20

    /** Newest first. */
    val recent: List<Used>
        get() = try {
            val all = JSONArray(Options.text("eqRecent") ?: "[]")
            List(all.length()) { all.getJSONObject(it).run { Used(getLong("at"), Eq.fromJson(getJSONArray("eq"))) } }
        } catch (e: JSONException) {
            emptyList()
        }

    /** How often the same curve has to be made again before the app offers to save it. */
    private const val OFTEN = 3

    /** Whether [eq] was just listened to again so often that a name would help. Asked only once for each curve. */
    fun often(eq: List<Float>): Boolean {
        val counts = try {
            JSONObject(Options.text("eqAgain") ?: "{}")
        } catch (e: JSONException) {
            JSONObject()
        }
        val old = counts.keys().asSequence().toList()
        if (old.size > KEPT) old.take(old.size - KEPT).forEach(counts::remove)
        val key = Eq.toJson(eq).toString()
        val times = counts.optInt(key) + 1
        Options.setText("eqAgain", counts.put(key, times).toString())
        return times == OFTEN
    }

    fun remember(eq: List<Float>, now: Long) {
        val all = JSONArray()
        (listOf(Used(now, eq)) + recent.filter { it.eq != eq }).take(KEPT).forEach { all.put(JSONObject().put("at", it.at).put("eq", Eq.toJson(it.eq))) }
        Options.setText("eqRecent", all.toString())
    }
}

/** Steps back and forward through the changes to the curve. Kept while the app runs. */
object EqHistory {
    /** What one step brings back. */
    data class State(val eq: List<Float>, val layers: Layers)

    private const val STEPS = 50
    /** Changes that follow each other faster belong to the same movement of the finger. */
    private const val TOGETHER_MS = 600L
    /** Only a curve that somebody listened to for this long is worth remembering. */
    private const val LISTENED_MS = 5000L

    private val before = ArrayDeque<State>()
    private val after = ArrayDeque<State>()
    private var now: State? = null
    private var place = ""
    private var changedAt = 0L

    val canUndo get() = before.isNotEmpty()
    val canRedo get() = after.isNotEmpty()

    /** Must be told about every state. [where] is the device and the number of bands, as steps can't cross those. */
    fun saw(state: State, where: String, time: Long, forget: (State) -> Unit) {
        val old = now
        if (where != place || old == null) {
            before.clear()
            after.clear()
            place = where
            now = state
            changedAt = 0
            return
        }
        if (state == old) return
        if (time - changedAt > TOGETHER_MS || before.isEmpty()) {
            before.addLast(old)
            if (before.size > STEPS) before.removeFirst()
            if (time - changedAt > LISTENED_MS) forget(old)
        }
        after.clear()
        now = state
        changedAt = time
    }

    fun undo(): State? = step(before, after)
    fun redo(): State? = step(after, before)

    private fun step(from: ArrayDeque<State>, to: ArrayDeque<State>): State? {
        val state = from.removeLastOrNull() ?: return null
        now?.let(to::addLast)
        now = state
        changedAt = 0
        return state
    }
}
