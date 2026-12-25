// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import kotlin.math.pow

/** Makes one pair of headphones sound more neutral. Either [filters] or [points] of (Hz, dB), with every detail of the file. */
data class Correction(
    val name: String, val on: Boolean = true, val filters: Filters = Filters(), val points: List<Pair<Float, Float>> = emptyList(),
) {
    private fun shape(at: Float) =
        if (points.isEmpty()) filters.db(at) else Eq.interpolate(points, listOf(at))[0].toDouble()

    /** How much everything is turned down, so that the correction makes no tone louder than before. */
    val lower by lazy {
        val peak = List(STEPS + 1) { shape(Filter.HZ.start * 1000f.pow(it / STEPS.toFloat())) } + filters.list.map { shape(it.hz) } + points.map { it.second.toDouble() }
        minOf(0.0, -peak.max())
    }

    fun db(at: Float) = shape(at) + lower

    companion object {
        private const val STEPS = 200
        const val MAX_POINTS = 1000

        /** Reads ParametricEQ or GraphicEQ text, and how many lines couldn't be used. Null when it is neither. */
        fun read(text: String, name: String): Pair<Correction, Int>? {
            Filters.read(text)?.let { return Correction(name, filters = it.filters) to it.unread }
            val all = Eq.points(text) ?: return null
            val points = all.filterIndexed { i, _ -> i % (all.size / MAX_POINTS + 1) == 0 } // Huge files would slow down every change.
            return Correction(name, points = points.map { (hz, db) -> hz to db.coerceIn(-Filter.MAX_DB, Filter.MAX_DB) }) to 0
        }
    }
}

/** What works together with the equalizer's bands. All of it is empty for sounds saved before it existed. */
data class Layers(
    /** How much the right ear's curve differs from [Sound.eq], in dB per band. */
    val rightExtra: List<Float> = emptyList(),
    /** Filters that the user placed by hand. */
    val filters: Filters = Filters(),
    /** Belongs to the headphones and not to the taste, so it stays while the equalizer is off. */
    val correction: Correction? = null,
) {
    /** What stays while the equalizer is off. */
    val beneath get() = Layers(correction = correction)
    val heard get() = rightExtra.any { it != 0f } || filters != Filters() || correction?.on == true

    fun right(eq: List<Float>): List<Float> = when {
        rightExtra.isEmpty() -> eq
        eq.isEmpty() -> rightExtra
        else -> eq.zip(rightExtra) { a, b -> Eq.tenth(a + b) }
    }

    /** With the ears' curves changed. */
    fun withEars(left: List<Float>, right: List<Float>) =
        copy(rightExtra = right.zip(left) { r, l -> Eq.tenth(r - l) }.takeIf { extra -> extra.any { it != 0f } }.orEmpty())

    /** For the child lock: nothing here makes any tone louder. A [correction] never does. */
    fun withoutLifts(eq: List<Float>) =
        withEars(eq.ifEmpty { rightExtra.map { 0f } }, right(eq).map { minOf(it, 0f) }).copy(filters = filters.copy(list = filters.list.filter { it.gain <= 0 }))

    /** Like [Eq.adapt], when the number of bands changes. */
    fun adapt(eq: List<Float>, bands: EqBands): Layers {
        if (rightExtra.isEmpty() || rightExtra.size == bands.hz.size) return this
        val left = eq.ifEmpty { rightExtra.map { 0f } }
        return withEars(Eq.adapt(left, bands), Eq.adapt(right(left), bands))
    }

    /** [eq] with its bands at [hz] and everything here together, in dB at each frequency in [at]. */
    fun curve(eq: List<Float>, hz: List<Float>, at: List<Float>, right: Boolean): List<Float> {
        val its = if (right) right(eq) else eq
        val bands = if (hz.isNotEmpty() && hz.size == its.size) Eq.interpolate(hz.zip(its), at) else at.map { 0f }
        val fix = correction?.takeIf { it.on }
        if (filters.list.isEmpty() && filters.preamp == 0f && fix == null) return bands
        return at.indices.map { i -> (bands[i] + filters.db(at[i]) + (fix?.db(at[i]) ?: 0.0)).toFloat().coerceIn(LOWEST_DB, HIGHEST_DB) }
    }

    /** One curve for equalizers that can't treat the ears differently. */
    fun both(eq: List<Float>, hz: List<Float>, at: List<Float>) =
        curve(eq, hz, at, false).zip(curve(eq, hz, at, true)) { l, r -> (l + r) / 2 }

    /** Null when there is nothing to save. */
    fun toJson(): JSONObject? {
        if (this == Layers()) return null
        val json = JSONObject()
        if (rightExtra.isNotEmpty()) json.put("rightExtra", Eq.toJson(rightExtra))
        if (filters != Filters()) json.put("filters", toJson(filters))
        correction?.let {
            val points = JSONArray()
            it.points.forEach { (hz, db) -> points.put(hz.toDouble()).put(db.toDouble()) }
            json.put("correction", JSONObject().put("name", it.name).put("on", it.on).put("filters", toJson(it.filters)).put("points", points))
        }
        return json
    }

    private fun toJson(filters: Filters): JSONObject {
        val list = JSONArray()
        filters.list.forEach { list.put(JSONArray().put(it.shape.code).put(it.hz.toDouble()).put(it.gain.toDouble()).put(it.q.toDouble())) }
        return JSONObject().put("preamp", filters.preamp.toDouble()).put("list", list)
    }

    companion object {
        private const val LOWEST_DB = -40f
        private const val HIGHEST_DB = 24f

        /** [own] is false when these come from another device, whose headphone correction would be wrong here. */
        fun load(json: JSONObject?, own: Boolean): Layers = try {
            if (json == null) Layers() else Layers(
                json.optJSONArray("rightExtra")?.let(Eq::fromJson).orEmpty().map { it.coerceIn(-Filter.MAX_DB, Filter.MAX_DB) },
                json.optJSONObject("filters")?.let(::filters) ?: Filters(),
                json.optJSONObject("correction")?.takeIf { own }?.let(::correction),
            )
        } catch (e: JSONException) { // The rest of the sound can still be used.
            Layers()
        }

        private fun filters(json: JSONObject): Filters {
            val list = json.getJSONArray("list")
            return Filters(json.getDouble("preamp").toFloat().coerceIn(-Filter.MAX_DB, 0f), List(minOf(list.length(), Filters.MAX)) { i ->
                val f = list.getJSONArray(i)
                val shape = FilterShape.entries.find { it.code == f.getString(0) }
                Filter.of(shape, f.getDouble(1).toFloat(), f.getDouble(2).toFloat(), f.getDouble(3).toFloat()) ?: throw JSONException("Bad filter")
            })
        }

        private fun correction(json: JSONObject): Correction {
            val points = json.getJSONArray("points")
            val all = List(points.length() / 2) { points.getDouble(it * 2).toFloat() to points.getDouble(it * 2 + 1).toFloat() }
            // A restored file can hold anything.
            val good = all.filter { (hz, db) -> hz > 0 && hz.isFinite() && db.isFinite() }.sortedBy { it.first }.distinctBy { it.first }.take(Correction.MAX_POINTS)
            return Correction(
                json.getString("name"), json.getBoolean("on"), filters(json.getJSONObject("filters")),
                good.map { (hz, db) -> hz to db.coerceIn(-Filter.MAX_DB, Filter.MAX_DB) },
            )
        }
    }
}
