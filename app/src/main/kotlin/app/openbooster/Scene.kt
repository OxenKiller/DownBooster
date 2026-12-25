// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import kotlin.math.abs

/** This sound on the way from [from], where [part] goes from 0 to 1. */
fun Sound.mixed(from: Sound, part: Float): Sound {
    if (part >= 1) return this
    val done = part.coerceAtLeast(0f)
    fun Sound.plain() = if (eqOn) this else copy(eq = emptyList(), bass = 0, subBass = 0, surround = 0)
    val (a, b) = from.plain() to plain()
    fun mix(x: Float, y: Float) = x + (y - x) * done
    fun mix(x: Int, y: Int) = Math.round(mix(x.toFloat(), y.toFloat()))
    val eq = List(maxOf(a.eq.size, b.eq.size)) { mix(a.eq.getOrElse(it) { 0f }, b.eq.getOrElse(it) { 0f }) }
    return copy(
        boost = mix(a.boost, b.boost), eq = eq, bass = mix(a.bass, b.bass), subBass = mix(a.subBass, b.subBass),
        surround = mix(a.surround, b.surround), balance = mix(a.balance, b.balance),
        // Otherwise what is being faded out would end at once.
        eqOn = eqOn || from.eqOn, voices = voices && eqOn,
        shape = if (eqOn) shape else shape.limiterOnly, layers = if (eqOn) layers else layers.beneath,
    )
}

/** A sound with a name. Whatever it leaves out stays as it is. */
class Scene(
    val id: String,
    private val title: (Context) -> String,
    /** In dB, or null to keep the boost. */
    val boost: Float?,
    /** In percent of each Android volume. */
    val volumes: Map<Int, Int> = emptyMap(),
    /** The boost goes no higher while this scene is used. */
    val cap: Float? = null,
    /** Changes everything except the boost, or null to keep it. */
    private val shape: ((Sound) -> Sound)? = null,
) {
    fun name(c: Context) = title(c)
    val hasShape get() = shape != null
    val hasSound get() = shape != null || boost != null

    fun on(base: Sound) = (shape?.invoke(base) ?: base).copy(boost = boost ?: base.boost)
}

/** Scenes that come with the app. None is loud, and all keep the balance. */
enum class ReadyScene(
    val label: Int, val about: Int, private val boost: Float, private val voices: Boolean,
    private val cap: Float?, private vararg val points: Pair<Int, Float>,
) {
    CAR(R.string.scene_car, R.string.scene_car_about, 4f, false, null, 40 to 0f, 80 to 3f, 200 to 1f, 1000 to 1f, 3000 to 3f, 8000 to 2f),
    LECTURE(R.string.scene_lecture, R.string.scene_lecture_about, 6f, true, null, 60 to -8f, 150 to -4f, 500 to 0f, 2000 to 4f, 4000 to 3f, 9000 to -2f),
    AUDIOBOOK(R.string.scene_audiobook, R.string.scene_audiobook_about, 2f, true, null, 60 to -4f, 200 to 0f, 1000 to 1f, 3000 to 2f, 6000 to -1f, 10000 to -3f),
    CLASSICAL(R.string.scene_classical, R.string.scene_classical_about, 0f, false, null, 40 to 1f, 200 to 0f, 2000 to 0f, 8000 to 1f, 14000 to 2f),
    PARTY(R.string.scene_party, R.string.scene_party_about, 4f, false, 6f, 40 to 3f, 90 to 4f, 250 to 1f, 700 to -1f, 3000 to 1f, 9000 to 3f),
    WHISPER(R.string.scene_whisper, R.string.scene_whisper_about, 8f, true, null, 60 to -8f, 200 to -3f, 1000 to 1f, 3000 to 4f, 7000 to 3f, 12000 to 0f),
    HEARING(R.string.scene_hearing, R.string.scene_hearing_about, 0f, true, null, 60 to 0f, 10000 to 0f);

    val scene get() = Scene("$PREFIX$name", { it.say(label) }, boost, cap = cap) { base ->
        val curve = points.map { (hz, db) -> hz.toFloat() to db }
        val eq = Booster.eqBands?.let { bands ->
            Eq.interpolate(curve, bands.hz).map { (Math.round(it * 2) / 2f).coerceIn(bands.minDb, bands.maxDb) }
        }.orEmpty()
        base.copy(eq = eq, eqOn = true, bass = 0, subBass = 0, surround = 0, voices = voices && Effects.canClearVoices)
    }

    companion object {
        const val PREFIX = "ready:"
    }
}

/** The user's scenes, saved in a file of their own. */
object Scenes {
    private lateinit var prefs: SharedPreferences
    private const val LIST = "list"
    private const val RECENT = "recent"
    private const val MOST_RECENT = 3

    private var read: List<Scene>? = null

    /** Highest boost that the scene chosen last allows, until another one is chosen or the booster is turned off. */
    var cap: Float? = null
        private set

    fun init(c: Context) {
        if (!::prefs.isInitialized) prefs = c.applicationContext.getSharedPreferences("scenes", Context.MODE_PRIVATE)
    }

    val saved: List<Scene> get() = read ?: load().also { read = it }
    val all get() = saved + ReadyScene.entries.map { it.scene }

    fun find(id: String) = all.find { it.id == id }

    val recent: List<Scene> get() = prefs.getString(RECENT, null)?.split(",").orEmpty().mapNotNull(::find)

    /** Remembers the sound of now as [name], over the scene [id] if there is one. */
    fun save(c: Context, name: String, boost: Boolean, shape: Boolean, media: Boolean, others: Boolean, id: String? = null): Scene {
        val key = id ?: (generateSequence(1) { it + 1 }.map { "s$it" }.first { new -> saved.none { it.id == new } })
        val streams = SceneVolumes.STREAMS.filter { if (it == AudioManager.STREAM_MUSIC) media else others }
        if (shape) Booster.sound.save(prefs, key) else prefs.edit().remove("sound.$key").apply()
        val scene = make(
            key, name, if (boost) (if (Booster.on) Booster.sound.boost else 0f) else null, shape,
            streams.associateWith { SceneVolumes.percent(c, it) },
        )
        write(if (saved.any { it.id == key }) saved.map { if (it.id == key) scene else it } else saved + scene, c)
        return scene
    }

    fun rename(c: Context, scene: Scene, name: String) =
        write(saved.map { if (it.id == scene.id) make(it.id, name, it.boost, it.hasShape, it.volumes) else it }, c)

    /** Also deletes the rules that used it. */
    fun delete(c: Context, scene: Scene) {
        Rules.all = Rules.all.filter { it.act != Act.SCENE || it.scene != scene.id }
        prefs.edit().remove("sound.${scene.id}").apply()
        write(saved.filter { it.id != scene.id }, c)
    }

    /** Because the user or an allowed app asked for it. False if a volume could not be changed. */
    fun use(c: Context, scene: Scene, most: Float = Float.MAX_VALUE): Boolean {
        cap = scene.cap
        SceneVolumes.keep()
        val worked = SceneVolumes.set(c, scene.volumes)
        val sound = scene.on(Booster.own).let { if (scene.boost == null) it else it.copy(boost = minOf(it.boost, most)) }
        if (scene.hasSound) {
            Rules.giveWay()
            Booster.blendTo(sound, borrow = false)
        }
        prefs.edit().putString(RECENT, (listOf(scene.id) + recent.map { it.id }).distinct().take(MOST_RECENT).joinToString(",")).apply()
        val id = scene.id
        Rules.note { it.say(R.string.why_scene, find(id)?.name(it).orEmpty()) }
        Booster.refresh()
        return worked
    }

    fun ended() {
        cap = null
    }

    private fun make(id: String, name: String, boost: Float?, shape: Boolean, volumes: Map<Int, Int>) = Scene(
        id, { name }, boost, volumes, null,
        if (shape) { base -> Sound.load(prefs, id, Output.SPEAKER).copy(boost = base.boost) } else null,
    )

    private fun write(new: List<Scene>, c: Context) {
        read = new
        val json = JSONArray()
        for (s in new) {
            val volumes = JSONObject()
            s.volumes.forEach { (stream, percent) -> volumes.put(stream.toString(), percent) }
            json.put(JSONObject().put("id", s.id).put("name", s.name(c)).put("shape", s.hasShape).put("volumes", volumes).apply {
                if (s.boost != null) put("boost", s.boost.toDouble())
            })
        }
        prefs.edit().putString(LIST, json.toString()).apply()
        Booster.refresh()
    }

    private fun load(): List<Scene> = try {
        val json = JSONArray(prefs.getString(LIST, null) ?: "[]")
        List(json.length()) { i ->
            val s = json.getJSONObject(i)
            val volumes = s.getJSONObject("volumes")
            make(
                s.getString("id"), s.getString("name"),
                if (s.has("boost")) s.getDouble("boost").toFloat().takeIf { it.isFinite() } else null, s.getBoolean("shape"),
                SceneVolumes.STREAMS.filter { volumes.has(it.toString()) }.associateWith { volumes.getInt(it.toString()).coerceIn(0, 100) },
            )
        }
    } catch (e: JSONException) {
        emptyList()
    }
}

/** Changes Android's volumes for scenes and rules. The media volume rises over two seconds. */
@SuppressLint("StaticFieldLeak") // Only the application context is kept.
object SceneVolumes {
    val STREAMS = listOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_ALARM)
    private const val MUSIC = AudioManager.STREAM_MUSIC
    private const val RISE_MS = 2000L
    private const val STEPS = 20

    private lateinit var audio: AudioManager
    private val handler = Handler(Looper.getMainLooper())

    /** What a rule changed: the user's volume, and the rule's. */
    private val lent = mutableMapOf<Int, Pair<Int, Int>>()

    private var target = 0
    private var last = 0
    /** The media volume is still on its way up. */
    var rising = false
        private set
    private val rise = object : Runnable {
        override fun run() {
            val now = audio.getStreamVolume(MUSIC)
            if (now != last || now >= target) { // Someone else changed it, or it is done.
                rising = false
                return
            }
            val full = audio.getStreamMaxVolume(MUSIC)
            last = minOf(target, now + maxOf(1, (full + STEPS - 1) / STEPS))
            if (put(MUSIC, last)) handler.postDelayed(this, RISE_MS / minOf(STEPS, full).coerceAtLeast(1)) else rising = false
        }
    }

    private fun prepare(c: Context) {
        if (!::audio.isInitialized) audio = c.applicationContext.getSystemService(AudioManager::class.java)
    }

    fun percent(c: Context, stream: Int): Int {
        prepare(c)
        return Math.round(audio.getStreamVolume(stream) * 100f / audio.getStreamMaxVolume(stream).coerceAtLeast(1))
    }

    /** False if Android refused one. */
    fun set(c: Context, wanted: Map<Int, Int>): Boolean {
        prepare(c)
        return wanted.map { (stream, percent) -> move(stream, steps(stream, percent)) }.all { it }
    }

    /** Sets what a rule wants for now, and gives back what the rule before it had changed. */
    fun lend(c: Context, wanted: Map<Int, Int>) {
        prepare(c)
        for (stream in lent.keys - wanted.keys) giveBack(stream)
        for ((stream, percent) in wanted) {
            val before = lent[stream]?.takeIf { untouched(stream, it.second) }?.first ?: audio.getStreamVolume(stream)
            val new = steps(stream, percent)
            if (move(stream, new)) lent[stream] = before to new
        }
    }

    fun giveBack() = lent.keys.toList().forEach(::giveBack)

    /** What rules changed is the user's own from now on. */
    fun keep() = lent.clear()

    /** Android has a media volume for each output. */
    fun outputChanged() {
        lent.remove(MUSIC)
        handler.removeCallbacks(rise)
        rising = false
    }

    private fun giveBack(stream: Int) {
        val (before, set) = lent.remove(stream) ?: return
        if (untouched(stream, set)) move(stream, before)
    }

    /** Whether the user left it where a rule had put it. */
    private fun untouched(stream: Int, set: Int) = audio.getStreamVolume(stream).let { it == set || (stream == MUSIC && rising && it == last) }

    private fun steps(stream: Int, percent: Int) =
        Math.round(audio.getStreamMaxVolume(stream) * percent / 100f).coerceAtLeast(audio.getStreamMinVolume(stream))

    private fun move(stream: Int, to: Int): Boolean {
        if (stream == MUSIC) {
            handler.removeCallbacks(rise)
            rising = false
            last = audio.getStreamVolume(MUSIC)
            if (to > last) {
                if (audio.isVolumeFixed) return false
                target = to
                rising = true
                rise.run()
                return rising || last == to
            }
        }
        return put(stream, to)
    }

    private fun put(stream: Int, value: Int) = try {
        if (audio.getStreamVolume(stream) != value) audio.setStreamVolume(stream, value, 0)
        abs(audio.getStreamVolume(stream) - value) <= 1
    } catch (e: SecurityException) { // Do Not Disturb protects it.
        Log.w("OpenBooster", "Volume change refused", e)
        false
    }
}
