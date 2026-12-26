// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.format.DateFormat
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.text.DateFormatSymbols
import java.util.Calendar
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** What a rule waits for. */
enum class Trigger(val label: Int) {
    APP(R.string.when_app), KIND(R.string.when_kind), DEVICE(R.string.when_device), TIME(R.string.when_time)
}

/** What a rule does. */
enum class Act { SCENE, VOLUME, NO_BOOST }

/** What a player says about its sound. */
enum class SoundKind(val label: Int) {
    MUSIC(R.string.preset_shelf_music), VIDEO(R.string.kind_video), SPEECH(R.string.kind_speech), GAME(R.string.kind_game)
}

data class Rule(
    val trigger: Trigger,
    /** A package, a [SoundKind] or a place as in [Booster.place]. */
    val value: String = "",
    /** In minutes of the day. The end can be on the next day. */
    val from: Int = 0,
    val to: Int = 0,
    /** One bit for each day on which it starts, beginning with Sunday. */
    val days: Int = EVERY_DAY,
    val act: Act = Act.SCENE,
    val scene: String = "",
    /** In percent. */
    val volume: Int = 0,
    val on: Boolean = true,
) {
    fun because(c: Context): String = when (trigger) {
        Trigger.APP -> c.say(R.string.because_app, Apps.name(c, value))
        Trigger.KIND -> c.say(R.string.because_kind, SoundKind.entries.find { it.name == value }?.let { c.say(it.label) }.orEmpty())
        Trigger.DEVICE -> c.say(R.string.because_device, RuleDevices.label(c, value))
        Trigger.TIME -> {
            val hours = c.say(R.string.because_time, clock(c, from), clock(c, to))
            if (days == EVERY_DAY) hours else {
                val names = DateFormatSymbols.getInstance(c.resources.configuration.locales[0]).shortWeekdays
                "$hours, " + (1..7).filter { days and (1 shl (it - 1)) != 0 }.joinToString { names[it] }
            }
        }
    }

    fun does(c: Context): String = when (act) {
        Act.SCENE -> Scenes.find(scene)?.name(c) ?: c.say(R.string.scene_gone)
        Act.VOLUME -> c.say(R.string.does_volume, volume)
        Act.NO_BOOST -> c.say(R.string.does_no_boost)
    }

    private fun clock(c: Context, minute: Int): String {
        val time = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, minute / 60); set(Calendar.MINUTE, minute % 60) }
        return DateFormat.getTimeFormat(c).format(time.time)
    }

    fun toJson(): JSONObject = JSONObject().put("trigger", trigger.name).put("value", value).put("from", from).put("to", to)
        .put("days", days).put("act", act.name).put("scene", scene).put("volume", volume).put("on", on)

    companion object {
        const val EVERY_DAY = 127

        /** @throws RuntimeException when something in it isn't known, as from a newer version. */
        fun fromJson(j: JSONObject) = Rule(
            Trigger.valueOf(j.getString("trigger")), j.getString("value"), j.getInt("from").coerceIn(0, 1439), j.getInt("to").coerceIn(0, 1439),
            j.getInt("days") and EVERY_DAY, Act.valueOf(j.getString("act")), j.getString("scene"), j.getInt("volume").coerceIn(0, 100), j.getBoolean("on"),
        )
    }
}

/** A setting of the rules, saved as text among the [Options]. */
class Saved<T>(private val read: (String?) -> T) : ReadWriteProperty<Any, T> {
    override fun getValue(thisRef: Any, property: KProperty<*>) = read(Options.text(property.name))
    override fun setValue(thisRef: Any, property: KProperty<*>, value: T) = Options.setText(property.name, value?.toString())

    companion object {
        fun switch() = Saved { it == "true" }
        fun number() = Saved { it?.toIntOrNull() ?: 0 }
    }
}

/**
 * Runs [action] after a while that goes on while the phone sleeps, which it doesn't for a [Handler].
 * It never wakes the phone: then it runs a little after somebody else did.
 */
class Later(c: Context, private val handler: Handler, private val action: () -> Unit) {
    private val alarms = c.applicationContext.getSystemService(AlarmManager::class.java)
    private val alarm = AlarmManager.OnAlarmListener { fire() }
    private val soon = Runnable { fire() }

    fun start(ms: Long) {
        cancel()
        handler.postDelayed(soon, ms)
        alarms.setWindow(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + ms, WINDOW_MS, "DownBooster", alarm, handler)
    }

    fun cancel() {
        handler.removeCallbacks(soon)
        alarms.cancel(alarm)
    }

    private fun fire() {
        cancel()
        action()
    }

    private companion object {
        /** Android makes shorter ones this long anyway. */
        const val WINDOW_MS = 600_000L
    }
}

/**
 * Changes the sound by itself, for now, while the booster is on. The first rule in the list that fits
 * counts. Everything here follows what Android tells; nothing asks again and again. If the user allows it,
 * a rule also switches the booster on, and off again when it ends.
 */
@SuppressLint("StaticFieldLeak") // Only the application context is kept.
object Rules {
    /** Starting a player causes several events, and the new app may not be in front yet. */
    private const val SETTLE_MS = 400L
    private const val LOOK_AGAIN_MS = 3000L
    private const val TRY_MS = 10_000L
    private const val MOST_NOTES = 12
    /** In silence a player still counts for this long, before a rule for it switches the booster off again. */
    private const val SILENCE_MS = 300_000L
    /** Whatever started the service, such as a tap on the tile, comes first. */
    private const val FIRST_LOOK_MS = 500L

    /** The user paused every rule. */
    var rulesPaused by Saved.switch()
    /** A rule may switch the booster on. */
    var mayStart by Saved.switch()
    /** A rule switched the booster on, so its end switches it off, unless the user changed something. */
    var startedByRule by Saved.switch()
        private set

    /** Whether the service stays while the booster is off, because a rule can switch it on. */
    val waits get() = mayStart && !rulesPaused && all.any(::starts)

    private fun starts(rule: Rule) = rule.on && rule.act == Act.SCENE && Scenes.find(rule.scene)?.hasSound == true

    private var readFrom: String? = null
    private var read = emptyList<Rule>()

    /** In the order in which they count. */
    var all: List<Rule>
        get() {
            val text = Options.text("rules")
            if (text != readFrom) {
                readFrom = text
                read = parse(text)
            }
            return read
        }
        set(value) = Options.setText("rules", JSONArray().apply { value.forEach { put(it.toJson()) } }.toString())

    private fun parse(text: String?): List<Rule> = try {
        val json = JSONArray(text ?: "[]")
        List(json.length()) { i ->
            try {
                Rule.fromJson(json.getJSONObject(i))
            } catch (e: IllegalArgumentException) { // From a newer version.
                null
            } catch (e: JSONException) {
                null
            }
        }.filterNotNull()
    } catch (e: JSONException) {
        emptyList()
    }

    // Why the sound changed

    class Note(val at: Long, val text: (Context) -> String)

    /** The last changes, newest first. Forgotten when the app ends. */
    var notes = emptyList<Note>()
        private set

    fun note(text: (Context) -> String) {
        notes = (listOf(Note(System.currentTimeMillis(), text)) + notes).take(MOST_NOTES)
    }

    /** Why the sound is different from the user's own now, or null. */
    fun why(c: Context): String? = when {
        RuleHabits.pausedForCall -> c.say(R.string.why_call)
        RuleGuard.child -> c.say(R.string.why_child)
        RuleGuard.guest -> c.say(R.string.guest_on)
        hold != null -> hold?.why?.invoke(c)
        else -> active?.let { c.say(R.string.band_name, it.does(c), it.because(c)) }
    }

    // What counts now

    private lateinit var context: Context
    private val handler = Handler(Looper.getMainLooper())
    private val audio by lazy { context.getSystemService(AudioManager::class.java) }
    private val front by lazy { FrontApp(context) {} }
    private val holdEnd by lazy { Later(context, handler, ::endHold) }
    private val nextTime by lazy { Later(context, handler) { scheduled = 0; look() } }
    private val silence by lazy {
        Later(context, handler) {
            app = null
            kind = null
            look()
        }
    }
    private var silent = false
    /** When the next rule for a time starts or ends, as in [System.currentTimeMillis], or 0. */
    private var scheduled = 0L

    /** Something the user started for a while. Rules wait for it. */
    private class Hold(val end: Long, val turnOffAfter: Boolean, val why: (Context) -> String)

    private var hold: Hold? = null
    /** The rule that counts now. */
    var active: Rule? = null
        private set
    /** The user changed the sound during this rule, so it waits until another one counted or none did. */
    private var overruled: Rule? = null
    /** The user just chose something, so a rule that fits already must not take it away again. */
    private var yielding = false
    /** [active] or [hold] changed the sound, not only a volume. */
    private var lent = false
    /** The user turned the booster off during this rule, so it doesn't switch it on again until it has ended. */
    private var refused: Rule? = null
    /** Where a rule started the scene for the car. */
    private var carPlace: String? = null
    /** The controls are larger then. */
    val inCar get() = Booster.on && carPlace == Booster.place
    /** Highest boost while [active] counts. */
    var cap: Float? = null
        private set
    private var place: String? = null
    private var app: String? = null
    private var kind: SoundKind? = null
    private var started = false
    private var busy = false
    private val listener = ::look

    /** Something that can be heard as media is playing. */
    var playing = false
        private set

    private val players = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
            handler.removeCallbacks(settle)
            handler.postDelayed(settle, SETTLE_MS)
        }
    }

    private val settle = Runnable {
        listen()
        handler.removeCallbacks(lookAgain)
        if (playing && all.any { it.on && it.trigger == Trigger.APP }) handler.postDelayed(lookAgain, LOOK_AGAIN_MS)
    }
    private val lookAgain = Runnable {
        lookAtApp()
        look()
    }

    private val clock = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            scheduled = 0
            look()
        }
    }

    private fun prepare(c: Context) {
        if (!::context.isInitialized) context = c.applicationContext
        Scenes.init(context)
        SceneVolumes.prepare(context)
    }

    fun start(c: Context) {
        prepare(c)
        handler.removeCallbacks(firstLook)
        if (started) return
        started = true
        if (startedByRule) startedByRule = false // From before the app was closed.
        if (hold == null) place = null
        context.registerReceiver(clock, IntentFilter(Intent.ACTION_TIME_CHANGED).apply { addAction(Intent.ACTION_TIMEZONE_CHANGED) })
        RuleHabits.start(context)
        handler.postDelayed(firstLook, FIRST_LOOK_MS)
    }

    private val firstLook = Runnable {
        Booster.listeners += listener
        look()
    }

    fun stop() {
        if (!started) return
        started = false
        handler.removeCallbacks(firstLook)
        Booster.listeners -= listener
        context.unregisterReceiver(clock)
        nextTime.cancel()
        scheduled = 0
        RuleHabits.stop()
        forget()
        watch(false)
        silence.cancel()
        silent = false
        refused = null
    }

    private var watching = false

    /** Android only has to tell about players while something here depends on them. */
    private fun watch(wanted: Boolean) {
        if (wanted == watching) return
        watching = wanted
        if (wanted) {
            audio.registerAudioPlaybackCallback(players, handler)
            readPlayers()
        } else {
            audio.unregisterAudioPlaybackCallback(players)
            handler.removeCallbacks(settle)
            handler.removeCallbacks(lookAgain)
            playing = false
            app = null
            kind = null
        }
    }

    private fun listen() {
        readPlayers()
        look()
        RuleHabits.heard(playing)
    }

    /** Android tells the kind of what plays now, but not which app it is. */
    private fun readPlayers() {
        val kinds = audio.activePlaybackConfigurations.map { it.audioAttributes }.filter { it.usage in HEARD }.map(::kindOf)
        playing = kinds.isNotEmpty()
        // In silence the last one still counts, or every pause between two songs would change the sound.
        if (playing && kind !in kinds) kind = kinds.firstNotNullOfOrNull { it }
        if (playing) lookAtApp()
    }

    private fun kindOf(its: AudioAttributes) = when {
        its.usage == AudioAttributes.USAGE_GAME -> SoundKind.GAME
        its.contentType == AudioAttributes.CONTENT_TYPE_MUSIC -> SoundKind.MUSIC
        its.contentType == AudioAttributes.CONTENT_TYPE_MOVIE -> SoundKind.VIDEO
        its.contentType == AudioAttributes.CONTENT_TYPE_SPEECH -> SoundKind.SPEECH
        else -> null
    }

    private fun lookAtApp() {
        val apps = all.filter { it.on && it.trigger == Trigger.APP }.map { it.value }
        if (apps.isEmpty()) return
        val now = front.ask() ?: return
        // A music app plays on while another app is opened, and its next song isn't from that one.
        val before = app
        if (now !in apps && before != null && before in apps && Booster.hasPlayer(before)) return
        app = now
    }

    private fun fits(rule: Rule) = when (rule.trigger) {
        Trigger.APP -> rule.value == app
        Trigger.KIND -> rule.value == kind?.name
        Trigger.DEVICE -> rule.value == Booster.place
        Trigger.TIME -> {
            val now = Calendar.getInstance()
            val minute = now[Calendar.HOUR_OF_DAY] * 60 + now[Calendar.MINUTE]
            val today = now[Calendar.DAY_OF_WEEK] - 1
            fun starts(day: Int) = rule.days and (1 shl day) != 0
            if (rule.from < rule.to) minute in rule.from until rule.to && starts(today)
            else (minute >= rule.from && starts(today)) || (minute < rule.to && starts((today + 6) % 7))
        }
    }

    /** Called after every change in the app, so it must be quick when nothing is new. */
    private fun look() {
        if (busy || !::context.isInitialized) return
        busy = true
        try {
            if (!Booster.on) {
                forget()
                return standBy()
            }
            refused = null
            if (started) watch(RuleHabits.needsPlayers || followsPlayers)
            notice()
            choose()
            if (Booster.on) RuleHabits.look()
        } finally {
            busy = false
        }
    }

    private val followsPlayers get() = !rulesPaused && all.any { it.on && (it.trigger == Trigger.APP || it.trigger == Trigger.KIND) }

    /** While the booster is off: switches it on when a rule wants that. */
    private fun standBy() {
        if (!started || !waits) return
        watch(followsPlayers)
        scheduleTime()
        noteSilence()
        val best = if (RuleGuard.on) null else all.firstOrNull { it.on && fits(it) }
        if (best != refused) refused = null
        if (best == null || best == refused || !starts(best)) return
        place = Booster.place
        active = best
        startedByRule = true
        apply(best)
        note { it.say(R.string.band_name, best.does(it), best.because(it)) }
    }

    /** What played last can't count forever, or a rule for it would never end. */
    private fun noteSilence() {
        val now = watching && !playing && (app != null || kind != null)
        if (now == silent) return
        silent = now
        if (now) silence.start(SILENCE_MS) else silence.cancel()
    }

    /** Finds out whether the user, or another output, ended what counted. */
    private fun notice() {
        if (place != Booster.place) {
            val moved = place != null
            place = Booster.place
            if (moved) SceneVolumes.outputChanged()
            endedBy(null)
        } else if (lent && !Booster.borrowed) {
            val its = active
            endedBy(its)
            if (startedByRule) startedByRule = false // From now on it is the user's own.
            note { it.say(R.string.why_yourself) }
        }
    }

    private fun endedBy(rule: Rule?) {
        overruled = rule
        active = null
        cap = null
        lent = false
        if (hold != null) holdEnd.cancel()
        hold = null
    }

    private fun choose() {
        scheduleTime()
        if (startedByRule) noteSilence()
        if (hold != null) return
        val best = if (rulesPaused || RuleGuard.on) null else all.firstOrNull { it.on && fits(it) }
        if (yielding) {
            yielding = false
            if (active == null) overruled = best
        }
        if (best != overruled) overruled = null
        // Another output, or a change by the user, can have ended the last rule without this.
        if (best == null && active == null) SceneVolumes.giveBack()
        if (best == null && startedByRule) return switchOff()
        if (best == active || (best != null && best == overruled)) return
        active = best
        if (best == null) {
            back()
            note { it.say(R.string.why_back) }
        } else {
            apply(best)
            note { it.say(R.string.band_name, best.does(it), best.because(it)) }
        }
    }

    /** The rule that had switched the booster on has ended. */
    private fun switchOff() {
        Booster.turnOff()
        forget()
        note { it.say(R.string.why_back) }
    }

    private fun apply(rule: Rule) {
        if (rule.scene == ReadyScene.CAR.id && rule.trigger == Trigger.DEVICE && rule.value == Booster.place) carPlace = rule.value
        val scene = if (rule.act == Act.SCENE) Scenes.find(rule.scene) else null
        cap = scene?.cap
        val own = Booster.own
        val new = when {
            rule.act == Act.NO_BOOST -> own.copy(boost = 0f)
            scene != null && scene.hasSound -> scene.on(own).let {
                if (scene.boost == null) it else it.copy(boost = minOf(it.boost, Booster.WARN_ABOVE_DB))
            }
            else -> null
        }
        val volumes = if (rule.act == Act.VOLUME) mapOf(AudioManager.STREAM_MUSIC to rule.volume) else scene?.volumes.orEmpty()
        if (!SceneVolumes.lend(context, volumes)) note { it.say(R.string.volume_refused) }
        lent = new != null
        if (new != null) Booster.blendTo(new, borrow = true) else if (Booster.borrowed) Booster.giveBack()
    }

    private fun back() {
        cap = null
        lent = false
        SceneVolumes.giveBack()
        if (Booster.borrowed) Booster.giveBack()
    }

    /** The booster is off, so nothing is lent any more. */
    private fun forget() {
        Scenes.ended()
        yielding = false
        if (place == null) return
        // Nothing fits when a rule ended by itself, so then none has to wait.
        refused = if (RuleGuard.on || rulesPaused) null else all.firstOrNull { it.on && fits(it) }
        endedBy(null)
        place = null
        carPlace = null
        if (startedByRule) startedByRule = false
        SceneVolumes.giveBack()
        nextTime.cancel()
        scheduled = 0
        RuleHabits.look()
    }

    private fun scheduleTime() {
        val times = if (rulesPaused) emptyList() else all.filter { it.on && it.trigger == Trigger.TIME }.flatMap { listOf(it.from, it.to) }
        if (times.isEmpty()) {
            if (scheduled > 0) nextTime.cancel()
            scheduled = 0
            return
        }
        val now = System.currentTimeMillis()
        val next = times.distinct().minOf { next(it, now) }
        if (next == scheduled) return
        scheduled = next
        nextTime.start(next - now + 500)
    }

    /** When it is [minute] of the day again. Not a sum of minutes, as days with a clock change are longer or shorter. */
    private fun next(minute: Int, now: Long): Long = Calendar.getInstance().run {
        fun setTime() {
            set(Calendar.HOUR_OF_DAY, minute / 60)
            set(Calendar.MINUTE, minute % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        timeInMillis = now
        setTime()
        if (timeInMillis <= now) {
            add(Calendar.DAY_OF_MONTH, 1)
            setTime()
        }
        timeInMillis
    }

    /** Starts the booster with the scene for the car whenever [place] is connected. */
    fun useInCar(place: String) {
        val rule = Rule(Trigger.DEVICE, place, scene = ReadyScene.CAR.id)
        all = listOf(rule) + all.filterNot { it.trigger == Trigger.DEVICE && it.value == place && it.scene == rule.scene }
        mayStart = true
    }

    // For a while

    /** Minutes left of a boost for a set time, or 0. */
    val holdMinutes get() = hold?.let { ((it.end - SystemClock.elapsedRealtime() + 59_999) / 60_000).toInt().coerceAtLeast(1) } ?: 0

    /** Boosts by [db] for some [minutes]. Afterwards everything is as before, also if that was off. */
    fun boostFor(c: Context, db: Float, minutes: Int) {
        val until = System.currentTimeMillis() + minutes * 60_000L
        holdFor(c, minutes * 60_000L, { it.say(R.string.why_timed, DateFormat.getTimeFormat(it).format(until)) }) {
            SceneVolumes.giveBack()
            cap = null
            lent = true
            Booster.blendTo(Booster.own.copy(boost = minOf(db, Booster.WARN_ABOVE_DB)), borrow = true)
        }
    }

    /** Lets the user hear [rule] for ten seconds. */
    fun tryOut(c: Context, rule: Rule) = holdFor(c, TRY_MS, { it.say(R.string.why_try, rule.does(it)) }) {
        apply(rule)
        if (!Booster.on) { // It only changes a volume, but rules need the booster.
            lent = true
            Booster.blendTo(Booster.own, borrow = true)
        }
    }

    private fun holdFor(c: Context, ms: Long, why: (Context) -> String, change: () -> Unit) {
        prepare(c)
        busy = true
        active = null
        overruled = null
        hold = Hold(SystemClock.elapsedRealtime() + ms, hold?.turnOffAfter ?: !Booster.on, why)
        place = Booster.place
        change()
        busy = false
        note(why)
        holdEnd.start(ms)
        BoosterService.keepAlive(c)
        if (!Booster.on) { // Android didn't allow it.
            endedBy(null)
            SceneVolumes.giveBack()
        }
        Booster.refresh()
    }

    fun endHold() {
        val its = hold ?: return
        holdEnd.cancel()
        if (its.turnOffAfter) return Booster.turnOff()
        hold = null
        look()
        if (active == null) {
            busy = true
            back()
            busy = false
            note { it.say(R.string.why_back) }
            Booster.refresh()
        }
    }

    fun giveWay() {
        yielding = true
    }

    /** Does [change] to the user's own sound, which isn't a choice by the user: the rule that fits goes on from there. */
    fun goOn(change: () -> Unit) {
        busy = true
        endedBy(null)
        change()
        busy = false
        look()
    }

    /** Before the child lock or guest mode starts: everything back to the user's own. */
    fun release() {
        if (!::context.isInitialized) return
        busy = true
        endedBy(null)
        if (startedByRule) startedByRule = false
        back()
        busy = false
    }

    private val HEARD = setOf(AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_GAME, AudioAttributes.USAGE_UNKNOWN)
}
