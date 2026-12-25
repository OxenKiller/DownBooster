// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/** An effect that the user made. [pitch] is in half tones, the rest in percent. */
data class OwnFx(val name: String, val pitch: Int = 0, val robot: Int = 0, val echo: Int = 0, val rough: Int = 0) : VoiceEffect {
    override val key get() = "own"

    override fun apply(voice: FloatArray, rate: Int): FloatArray {
        val live = LiveFx(rate, this)
        // Room for the last echoes.
        return FloatArray(voice.size + if (echo > 0) rate * 2 else 0) { live.next(voice.getOrElse(it) { 0f }) }
    }
}

/** Applies an [OwnFx] to one sample after the other, so that [wanted] can change while it is heard. */
class LiveFx(private val rate: Int, @Volatile var wanted: OwnFx) {
    private val past = FloatArray(rate / 20 * 2)
    private val window = rate / 20f
    private val echoes = FloatArray(rate * 28 / 100)
    private val metal = FloatArray(rate / 110)
    private var at = 0L
    private var delay = 0.0
    /** Each follows what is wanted within a few hundredths of a second, or changing it would click. */
    private var shifted = if (wanted.pitch != 0) 1f else 0f
    private var robot = wanted.robot / 100f
    private var echo = wanted.echo / 100f
    private var rough = wanted.rough / 100f
    private var a = 0f
    private var b = 0f
    private var bass = 0f
    private var held = 0f
    private val low = 1 - exp(-2 * PI * 2800 / rate).toFloat()
    private val high = 1 - exp(-2 * PI * 350 / rate).toFloat()
    private var known = wanted
    private var pitch = 2.0.pow(wanted.pitch / 12.0)

    fun next(x: Float): Float {
        val now = wanted
        if (now !== known) {
            known = now
            if (now.pitch != 0) pitch = 2.0.pow(now.pitch / 12.0) // Otherwise it fades out at the old one.
        }
        shifted += ((if (now.pitch != 0) 1f else 0f) - shifted) * SPEED
        robot += (now.robot / 100f - robot) * SPEED
        echo += (now.echo / 100f - echo) * SPEED
        rough += (now.rough / 100f - rough) * SPEED

        var y = x * (1 - shifted) + shift(x) * shifted
        val buzz = sin(2 * PI * ((at * 55) % rate) / rate).toFloat()
        val i = (at % metal.size).toInt()
        val metallic = tanh(y * buzz * 1.4f + metal[i] * 0.55f)
        metal[i] = metallic
        y += (metallic - y) * robot
        y += (telephone(y) - y) * rough
        val j = (at % echoes.size).toInt()
        y += echoes[j]
        echoes[j] = y * 0.6f * echo
        at++
        return soft(y)
    }

    /** Two windows that take turns reading faster or slower, as in [VoiceFx.DEEP]. */
    private fun shift(x: Float): Float {
        past[(at % past.size).toInt()] = x
        delay = (delay + 1 - pitch) % window
        if (delay < 0) delay += window
        var sum = 0f
        for (half in 0..1) {
            val back = (delay + half * window / 2) % window
            val fade = sin(PI * back / window).toFloat()
            sum += fade * fade * read(at - back)
        }
        return sum
    }

    private fun read(position: Double): Float {
        val i = floor(position).toLong()
        if (i < 0) return 0f
        val part = (position - i).toFloat()
        val next = if (i + 1 > at) i else i + 1
        return past[(i % past.size).toInt()] * (1 - part) + past[(next % past.size).toInt()] * part
    }

    private fun telephone(x: Float): Float {
        a += low * (x - a)
        b += low * (a - b)
        bass += high * (b - bass)
        if (at % maxOf(1, rate / 7000) == 0L) held = Math.round((b - bass) * 48) / 48f
        return tanh(held * 2.2f)
    }

    /** Bends only what is too loud. */
    private fun soft(x: Float): Float {
        val size = abs(x)
        if (size < 0.7f) return x
        return (0.7f + 0.29f * tanh((size - 0.7f) / 0.29f)) * if (x < 0) -1 else 1
    }

    private companion object {
        const val SPEED = 0.001f
    }
}

enum class VoiceSort(val label: Int) {
    NEWEST(R.string.voice_sort_newest), OLDEST(R.string.voice_sort_oldest), NAME(R.string.voice_sort_name), LONGEST(R.string.voice_sort_longest)
}

/** The user's own effects, and names of recordings. */
class VoiceNotes(c: Context) {
    private val prefs = c.getSharedPreferences("voices", Context.MODE_PRIVATE)

    var sort: VoiceSort
        get() = VoiceSort.entries.find { it.name == prefs.getString("sort", null) } ?: VoiceSort.NEWEST
        set(value) = prefs.edit().putString("sort", value.name).apply()

    /** In alphabetical order. */
    var effects: List<OwnFx>
        get() = try {
            val all = JSONArray(prefs.getString("effects", null) ?: "[]")
            List(all.length()) {
                val j = all.getJSONObject(it)
                OwnFx(j.getString("name"), j.getInt("pitch").coerceIn(-12, 12), j.getInt("robot").coerceIn(0, 100),
                    j.getInt("echo").coerceIn(0, 100), j.getInt("rough").coerceIn(0, 100))
            }
        } catch (e: JSONException) {
            emptyList()
        }
        set(value) {
            val all = JSONArray()
            for (fx in value.sortedBy { it.name.lowercase() }) {
                all.put(JSONObject().put("name", fx.name).put("pitch", fx.pitch).put("robot", fx.robot).put("echo", fx.echo).put("rough", fx.rough))
            }
            prefs.edit().putString("effects", all.toString()).apply()
        }

    private fun names() = try {
        JSONObject(prefs.getString("names", null) ?: "{}")
    } catch (e: JSONException) {
        JSONObject()
    }

    /** The name that the user gave to [file], or null. */
    fun name(file: File): String? = names().optString(file.name).ifEmpty { null }

    /** Null forgets the name. */
    fun rename(file: File, name: String?) {
        val all = names()
        if (name == null) all.remove(file.name) else all.put(file.name, name.take(80))
        prefs.edit().putString("names", all.toString()).apply()
    }

    fun forgetNames() = prefs.edit().remove("names").apply()
}
