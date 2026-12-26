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
    fun Sound.plain() = if (eqOn) this
    else copy(eq = emptyList(), bass = 0, subBass = 0, surround = 0, shape = shape.limiterOnly, layers = layers.beneath)
    val (a, b) = from.plain() to plain()
    fun mix(x: Float, y: Float) = x + (y - x) * done
    fun mix(x: Int, y: Int) = Math.round(mix(x.toFloat(), y.toFloat()))
    val eq = List(maxOf(a.eq.size, b.eq.size)) { mix(a.eq.getOrElse(it) { 0f }, b.eq.getOrElse(it) { 0f }) }
    return copy(
        boost = mix(a.boost, b.boost), eq = eq, bass = mix(a.bass, b.bass), subBass = mix(a.subBass, b.subBass),
        surround = mix(a.surround, b.surround), balance = mix(a.balance, b.balance),
        // Otherwise what is being faded out would end at once.
        eqOn = eqOn || from.eqOn, voices = voices && eqOn,
        shape = b.shape.mixed(a.shape, ::mix), layers = b.layers.mixed(a.layers, done),
    )
}

/** What raises or lowers whole ranges changes slowly too. The rest is about how the sound is held back. */
private fun Shape.mixed(from: Shape, mix: (Int, Int) -> Int) = copy(
    tilt = mix(from.tilt, tilt), body = mix(from.body, body), air = mix(from.air, air),
    wideLow = mix(from.wideLow, wideLow), wideVoices = mix(from.wideVoices, wideVoices), wideHigh = mix(from.wideHigh, wideHigh),
)

private fun Layers.mixed(from: Layers, part: Float): Layers {
    fun Filters.weaker(part: Float) = list.map { it.copy(gain = it.gain * part) }
    return copy(
        rightExtra = List(maxOf(rightExtra.size, from.rightExtra.size)) {
            val old = from.rightExtra.getOrElse(it) { 0f }
            old + (rightExtra.getOrElse(it) { 0f } - old) * part
        },
        filters = if (filters == from.filters) filters else Filters(
            from.filters.preamp + (filters.preamp - from.filters.preamp) * part, from.filters.weaker(1 - part) + filters.weaker(part),
        ),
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
    CAR(R.string.preset_car, R.string.scene_car_about, 4f, false, null, 40 to 0f, 80 to 3f, 200 to 1f, 1000 to 1f, 3000 to 3f, 8000 to 2f),
    LECTURE(R.string.scene_lecture, R.string.scene_lecture_about, 6f, true, null, 60 to -8f, 150 to -4f, 500 to 0f, 2000 to 4f, 4000 to 3f, 9000 to -2f),
    AUDIOBOOK(R.string.preset_audiobook, R.string.scene_audiobook_about, 2f, true, null, 60 to -4f, 200 to 0f, 1000 to 1f, 3000 to 2f, 6000 to -1f, 10000 to -3f),
    CLASSICAL(R.string.scene_classical, R.string.scene_classical_about, 0f, false, null, 40 to 1f, 200 to 0f, 2000 to 0f, 8000 to 1f, 14000 to 2f),
    PARTY(R.string.scene_party, R.string.scene_party_about, 4f, false, 6f, 40 to 3f, 90 to 4f, 250 to 1f, 700 to -1f, 3000 to 1f, 9000 to 3f),
    RADIO(R.string.preset_old_radio, R.string.preset_old_radio_about, 0f, false, null, 60 to -15f, 150 to -10f, 300 to -4f, 700 to 3f, 1500 to 5f, 3500 to -2f, 6000 to -15f),
    WHISPER(R.string.scene_whisper, R.string.scene_whisper_about, 8f, true, null, 60 to -8f, 200 to -3f, 1000 to 1f, 3000 to 4f, 7000 to 3f, 12000 to 0f),
    HEARING(R.string.scene_hearing, R.string.scene_hearing_about, 0f, true, null, 60 to 0f, 10000 to 0f);

    val id get() = PREFIX + name

    val scene get() = Scene(id, { it.say(label) }, boost, cap = cap) { base ->
        val curve = points.map { (hz, db) -> hz.toFloat() to db }
        val eq = Booster.eqBands?.let { bands ->
            Eq.interpolate(curve, bands.hz).map { (Math.round(it * 2) / 2f).coerceIn(bands.minDb, bands.maxDb) }
        }.orEmpty()
        // How the limiter works and what each ear needs belong to the user, and not to a scene.
        base.copy(
            eq = eq, eqOn = true, bass = 0, subBass = 0, surround = 0, shape = base.shape.limiterOnly.copy(headroom = base.shape.headroom),
            layers = if (base.eqOn) base.layers.copy(filters = Filters()) else base.layers.beneath,
        ).leveled(if (voices && Effects.canClearVoices) Leveling.VOICES else Leveling.OFF)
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
    const val MAX_NAME = 60
    /** The text about the audiobook scene says the same. */
    private const val SLEEP_MINUTES = 30

    private var read: List<Scene>? = null

    /** Highest boost that the scene chosen last allows, until another one is chosen or the booster is turned off. */
    var cap: Float? = null
        private set

    /** Only the party has a cap, and it goes on while its sound is adjusted. */
    val party get() = Booster.on && (cap != null || Rules.cap != null)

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
        SceneVolumes.prepare(c)
        SceneVolumes.keep(scene.volumes.keys)
        val worked = SceneVolumes.set(c, scene.volumes)
        if (scene.hasSound) {
            val sound = scene.on(Booster.own)
            Rules.giveWay()
            Booster.blendTo(sound.copy(boost = minOf(sound.boost, most)), borrow = false)
            if (scene.id == ReadyScene.AUDIOBOOK.id && Booster.timerMinutes == 0) Booster.setTimer(SLEEP_MINUTES)
        }
        prefs.edit().putString(RECENT, (listOf(scene.id) + recent.map { it.id }).distinct().take(MOST_RECENT).joinToString(",")).apply()
        val id = scene.id
        Rules.note { it.say(R.string.why_scene, find(id)?.name(it).orEmpty()) }
        Booster.refresh()
        return worked
    }

    /** The name of the scene that is heard now, or null once anything about it was changed. */
    fun current(c: Context): String? {
        init(c)
        val now = Booster.sound
        val last = Rules.active?.takeIf { it.act == Act.SCENE }?.let { find(it.scene) } ?: recent.firstOrNull()
        return last?.takeIf { it.hasSound && it.on(now) == now }?.name(c)
    }

    fun ended() {
        cap = null
    }

    private fun make(id: String, name: String, boost: Float?, shape: Boolean, volumes: Map<Int, Int>) = Scene(
        id, { name }, boost, volumes, null,
        if (shape) { base ->
            val its = Sound.load(prefs, id, Output.SPEAKER)
            // Balance and headphone correction belong to the ears and to the device, and a scene can be used on any.
            its.copy(boost = base.boost, balance = base.balance, layers = its.layers.copy(correction = base.layers.correction))
        } else null,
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
            try {
                read(json.getJSONObject(i))
            } catch (e: JSONException) { // The others can still be used.
                null
            }
        }.filterNotNull()
    } catch (e: JSONException) {
        emptyList()
    }

    private fun read(s: JSONObject): Scene {
        val volumes = s.getJSONObject("volumes")
        return make(
            s.getString("id"), s.getString("name"),
            if (s.has("boost")) s.getDouble("boost").toFloat().takeIf { it.isFinite() } else null, s.getBoolean("shape"),
            SceneVolumes.STREAMS.filter { volumes.has(it.toString()) }.associateWith { volumes.getInt(it.toString()).coerceIn(0, 100) },
        )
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

    /** What a rule changed: the user's volume, and the rule's. Also saved, or it would stay changed if the phone closes the app. */
    private val lent = mutableMapOf<Int, Pair<Int, Int>>()
    private lateinit var prefs: SharedPreferences
    private const val LENT = "lent"
    /** After this long, or in an old backup, it says nothing about the volumes of now. */
    private const val LENT_FOR_MS = 2 * 86_400_000L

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

    /** Reads what rules had changed before the app was closed. */
    fun prepare(c: Context) {
        if (::audio.isInitialized) return
        audio = c.applicationContext.getSystemService(AudioManager::class.java)
        prefs = c.applicationContext.getSharedPreferences("scenes", Context.MODE_PRIVATE)
        try {
            val json = JSONObject(prefs.getString(LENT, null) ?: return)
            if (System.currentTimeMillis() - json.getLong("at") !in 0..LENT_FOR_MS) return
            val here = json.getString("place") == Booster.place
            for (stream in STREAMS) if (stream != MUSIC || here) json.optJSONArray(stream.toString())?.let { lent[stream] = it.getInt(0) to it.getInt(1) }
        } catch (e: JSONException) {
            lent.clear()
        }
    }

    private fun remember() {
        val json = JSONObject().put("at", System.currentTimeMillis()).put("place", Booster.place)
        for ((stream, its) in lent) json.put(stream.toString(), JSONArray().put(its.first).put(its.second))
        prefs.edit().putString(LENT, if (lent.isEmpty()) null else json.toString()).apply()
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

    /** Sets what a rule wants for now, and gives back what the rule before it had changed. False if Android refused something. */
    fun lend(c: Context, wanted: Map<Int, Int>): Boolean {
        prepare(c)
        for (stream in lent.keys - wanted.keys) giveBack(stream)
        val worked = wanted.map { (stream, percent) ->
            val before = lent[stream]?.takeIf { untouched(stream, it.second) }?.first ?: audio.getStreamVolume(stream)
            val new = steps(stream, percent)
            move(stream, new).also { if (it) lent[stream] = before to new }
        }.all { it }
        if (wanted.isNotEmpty()) remember()
        return worked
    }

    fun giveBack() {
        if (lent.isEmpty()) return
        lent.keys.toList().forEach(::giveBack)
        remember()
    }

    /** What rules changed of these is the user's own from now on. */
    fun keep(streams: Set<Int>) {
        if (lent.keys.removeAll(streams)) remember()
    }

    /** Android has a media volume for each output. */
    fun outputChanged() {
        if (lent.remove(MUSIC) != null) remember()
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
