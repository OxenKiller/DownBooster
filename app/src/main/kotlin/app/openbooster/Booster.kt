// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The booster's state and settings. Main thread only; call [init] first. */
@SuppressLint("StaticFieldLeak") // Only the application context is kept.
object Booster {
    /** Going higher needs the user to accept a warning first. */
    const val WARN_ABOVE_DB = 12f
    /** Setting up an output takes a different time on every phone. */
    private val WAKE_AFTER_MS = listOf(150L, 700L, 2500L)
    private const val SWITCH_PAUSE_MS = 150L
    /** Between two changes to the effects while dragging. */
    private const val APPLY_EVERY_MS = 40L
    /** How long the boost takes to fade before the sleep timer ends. */
    private const val FADE_MS = 120_000L
    private const val SHORTEST_FADE_MS = 30_000L
    /** Longer than most songs, but an hour of a podcast is too much. */
    private const val LONGEST_WAIT_MS = 15 * 60_000L
    /** By then the next song has begun and says how long it is. */
    private const val NEXT_SONG_MS = 5000L
    private const val FADE_STEP_MS = 1000L
    private const val APP_EFFECTS = "appEffectsSinceBoot"
    /** Not "methodConfirmed": that was about the other method, which automatic mode used until 4.4.3. */
    const val CONFIRMED = "dynamicsConfirmed"
    const val BLOCKED = "blockedSinceBoot"

    var on = false
        private set
    /** Settings for the current [output]. */
    var sound = Sound()
        private set
    var output = Output.SPEAKER
        private set
    /** The Bluetooth or USB device that is playing, as Android names it, if it does. */
    private var rawDevice: String? = null
    /** Its name, or the one that the user gave it. */
    val device get() = rawDevice?.let { RuleDevices.name(place) }
    /** What settings are saved under: each named device has its own. */
    val place get() = rawDevice?.let { RuleDevices.placeOf("$output:$it") } ?: output.name
    /** True while the effects are switched off but ready, to compare or to pause. */
    var bypassed = false
        private set
    /** Highest boost in dB allowed on any output. */
    var maxBoost = 12
        private set
    /** Set once the user accepts the warning, until they ask for it again in Settings. */
    var loudAllowed = false
        private set
    var engine = Engine.AUTO
        private set
    /** Vibration when turning controls, from 0 (off) to 3 (strong). */
    var vibration = 2
        private set
    /** Start with the last boost instead of 0 dB. */
    var memory = false
        private set
    /** Strength of bass and sub-bass at 100%, in dB. */
    var bassDb = 12
        private set
    var spectrum = false
        private set

    /** Whether to show the floating button, if the user also granted the permission. */
    var floating = false
        private set
    /** Set after switching method, until the user says whether that helped. */
    var askAgain = false

    /** Boost only some apps, each through its own audio session, instead of everything together. */
    var perApp = false
        private set
    /** With [perApp], whether apps without a choice of their own are boosted. */
    var boostOthers = true
        private set
    /** Choices by package name. */
    var apps = emptyMap<String, AppChoice>()
        private set
    /** Apps heard now that [perApp] can control. */
    val playing get() = (sessions.playing + listOfNotNull(wholeOutputFor)).distinct()
    /** The app in front, when it can only be boosted together with everything else. */
    private val wholeOutputFor
        get() = if (!perApp || AppSessions.seesAll(context)) null else front.app.takeIf { it !in sessions.open.values }

    val problems: Map<Kind, Problem>
        get() {
            val found = appEffects.values.fold(effects.problems.toMap()) { all, fx -> all + fx.problems }
            return if (silenced(effects.engine)) mapOf(Kind.BOOST to Problem.BLOCKED) + found else found
        }
    /** Whether [Engine.BOTH] really shares the boost now. */
    val sharing get() = effects.shared
    val activeEngine get() = effects.engine ?: Engine.DYNAMICS.takeIf { on && perApp }
    /** See [Effects.finalCurve]. Null while nothing is changed. */
    val finalCurve get() = if (!on || bypassed) null else (appEffects.values + effects).firstNotNullOfOrNull { it.finalCurve }
    /** The equalizer's bands: as many as the user chose, or the phone's own. */
    val eqBands: EqBands?
        get() = Eq.bands(Options.bands)
    /** Whether the user has told us if the automatic boost method can be heard. */
    var methodConfirmed = false
        private set

    /** Called after every change. */
    val listeners = mutableSetOf<() -> Unit>()

    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var audio: AudioManager
    private val handler = Handler(Looper.getMainLooper())
    /** The app was killed while boosting single apps, since the phone started. */
    private var blocked = false
    private val boot get() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0).toString()
    private val effects = Effects(onProblem = ::changed)
    private val sessions by lazy { AppSessions(context, ::announced, ::sessionsChanged) }
    private val others by lazy {
        OtherEqualizer({ sessions.known.filter { (session, app) -> app != context.packageName && appEffects[session]?.separateTone != true } }, ::changed)
    }
    /** Apps whose other equalizer the user wants to keep, until the booster is turned on again. */
    private val keptOthers = mutableSetOf<String>()

    /** An app whose sound also goes through another equalizer, unless the user knows. */
    val otherEqualizer get() = others.app?.takeIf { on && it !in keptOthers }

    fun keepOtherEqualizer() {
        keptOthers += otherEqualizer ?: return
        changed()
    }

    fun lookForOthers() {
        if (on) others.lookSoon()
    }
    private val front by lazy { FrontApp(context) { if (on && perApp && !AppSessions.seesAll(context)) apply(stayPaused = true) else changed() } }
    private val appEffects = mutableMapOf<Int, Effects>()
    /** Boost used on each [place] since the booster was turned on. */
    private val boosts = mutableMapOf<String, Float>()

    fun init(c: Context) {
        if (::context.isInitialized) return
        context = c.applicationContext
        Safety.start(context) // Before anything is read or changed.
        prefs = context.getSharedPreferences("booster", Context.MODE_PRIVATE)
        Options.init(context)
        Scenes.init(context)
        Comfort.init(context)
        Controls.init(context)
        Looks.init(context)
        audio = context.getSystemService(AudioManager::class.java)
        maxBoost = prefs.getInt("maxBoost", maxBoost)
        engine = Engine.entries.find { it.name == prefs.getString("engine", null) } ?: engine
        vibration = prefs.getInt("vibration", vibration)
        memory = prefs.getBoolean("memory", memory)
        loudAllowed = prefs.getBoolean("loudAllowed", loudAllowed)
        bassDb = prefs.getInt("bassDb", bassDb)
        spectrum = prefs.getBoolean("spectrum", spectrum)
        floating = prefs.getBoolean("floating", false)
        methodConfirmed = prefs.getBoolean(CONFIRMED, false)
        perApp = prefs.getBoolean("perApp", perApp)
        boostOthers = prefs.getBoolean("boostOthers", boostOthers)
        apps = loadApps()
        checkLeftovers()
        KeptAlive.look(context)
        if (KeptAlive.wasOn) handler.post { if (!on) BoosterWidget.refresh(context) } // They still show the boost.
        sessions.listen()
        lookAtOutput().let { (now, name) ->
            output = now
            rawDevice = name
        }
        loadSound()
        unplug.listen(context)
        audio.registerAudioDeviceCallback(deviceCallback, handler)
        audio.registerAudioPlaybackCallback(playbackCallback, handler)
    }

    fun turnOn() = change(sound)

    /** Applies and remembers [new], turning the booster on if needed. */
    fun change(new: Sound) {
        val before = sound
        sound = limited(new)
        if (sound != before) borrowed = false // From now on it is the user's own.
        if (sound.boost != before.boost) Vibes.turned(context, sound.boost / maxBoost) // However it was changed.
        if (on && new.boost > sound.boost && before.boost < sound.boost) Vibes.happened(context, Vibes.Event.LIMIT)
        if (!forNow) {
            boosts[place] = sound.boost
            if (sound != before) unsaved = true
        }
        if (on) applySoon() else {
            on = true
            switched()
        }
        changed()
    }

    /** Changes what is remembered while the booster is off, without turning it on. */
    fun correct(new: Sound) {
        if (on) return
        sound = limited(new.copy(boost = sound.boost))
        if (!forNow) unsaved = true
        saveSound()
        changed()
    }

    private var switchedAt = 0L
    private val settle = Runnable {
        Vibes.happened(context, if (on) Vibes.Event.ON else Vibes.Event.OFF)
        if (on) {
            apply(stayPaused = true)
            lookForOthers()
        } else releaseAll()
    }

    /**
     * Makes the effects follow [on]: at once, or after a pause while it is being switched back and
     * forth. Making and removing effects is slow, and only the last position can be heard or felt.
     */
    private fun switched() {
        val now = SystemClock.uptimeMillis()
        val again = now - switchedAt < SWITCH_PAUSE_MS
        switchedAt = now
        handler.removeCallbacks(settle)
        if (again) handler.postDelayed(settle, SWITCH_PAUSE_MS) else settle.run()
    }

    /** [sound] is newer than what is saved. Dragging changes it far more often than is worth writing. */
    private var unsaved = false

    /** Must run before [output] changes or the boost is reset. */
    private fun saveSound() {
        if (!unsaved || forNow) return
        unsaved = false
        sound.save(prefs, place)
        if (memory) prefs.edit().putFloat("boost.$place", sound.boost).apply()
    }

    // Slow changes, for scenes and rules

    private const val BLEND_MS = 2000L
    private const val BLEND_STEP_MS = 100L

    /** A rule changed [sound] only for now. The user's own stays saved, and comes back with [giveBack]. */
    var borrowed = false
        private set
    private val forNow get() = borrowed || RuleGuard.on
    /** The sound that the user chose for this output, whatever a rule made of it. */
    val own get() = if (borrowed) ownSound() else sound

    /** What was heard before a slow change, until that is complete. */
    private var blendFrom: Sound? = null
    /** See [leapFrom]. Null until it is known. */
    private var blendLeap: Float? = null
    private var blendAt = 0L
    private val blendTick = object : Runnable {
        override fun run() {
            if (!on || blendFrom == null) return
            // While paused nothing is heard, and each change would let a moment of sound through.
            if (bypassed || SystemClock.elapsedRealtime() - blendAt >= BLEND_MS) blendFrom = null else handler.postDelayed(this, BLEND_STEP_MS)
            apply(stayPaused = true)
        }
    }

    /** Changes to [new] over two seconds, turning the booster on if needed. With [borrow], only until [giveBack]. */
    fun blendTo(new: Sound, borrow: Boolean) {
        saveSound()
        borrowed = borrow
        blend { sound = limited(fitted(new)) }
        if (!forNow) {
            boosts[place] = sound.boost
            unsaved = true
        }
        if (on) apply(stayPaused = true) else {
            on = true
            switched()
        }
        changed()
    }

    /** Back to the user's own sound, with the limits that count now. */
    fun giveBack() {
        saveSound()
        borrowed = false
        unsaved = false
        blend { loadSound() }
        if (on) apply(stayPaused = true)
        changed()
    }

    /** Ends a pause without the boost coming back all at once. */
    fun resumeSlowly() {
        if (!on || !bypassed) return
        bypassed = false
        blend { }
        blendFrom = Sound(balance = sound.balance)
        blendLeap = null
        apply()
        changed()
    }

    private fun blend(change: () -> Unit) {
        val before = if (on) heard else Sound(balance = sound.balance)
        change()
        blendFrom = if (bypassed) null else before
        blendLeap = null
        blendAt = SystemClock.elapsedRealtime()
        handler.removeCallbacks(blendTick)
        handler.postDelayed(blendTick, BLEND_STEP_MS)
    }

    /** Whether [app] announced a player of its own that it hasn't closed yet. */
    fun hasPlayer(app: String) = sessions.known.containsValue(app)

    /** Whether [place] has a sound of its own already. */
    fun knows(place: String) = prefs.contains("sound.$place")

    /** What is saved for [place]. Its name can come from a file that somebody else made. */
    fun soundOf(place: String) =
        Sound.load(prefs, place, Output.entries.find { it.name == place.substringBefore(':') } ?: Output.SPEAKER)

    /** Gives the device [to] the sound of [from], but not its boost. */
    fun copySound(from: String, to: String) {
        saveSound()
        // The headphone correction belongs to the headphones and not to the sound.
        soundOf(from).run { copy(layers = layers.copy(correction = soundOf(to).layers.correction)) }.save(prefs, to)
        if (to == place) giveBack() else changed()
    }

    /** What devices never used before start with: 0 what their kind of output had, 1 a sound that the user chose, 2 no changes. */
    var soundForNew: Int
        get() = Options.text("soundForNew")?.toIntOrNull() ?: 0
        set(value) {
            if (value == 0) prefs.edit().remove("sound.${RuleDevices.NEW}").apply()
            else (if (value == 1) own else Sound()).save(prefs, RuleDevices.NEW)
            Options.setText("soundForNew", value.toString())
        }

    /** Turns the booster on from outside the app's own screens. */
    fun start(c: Context) = setBoost(c, sound.boost)

    /** Changes the boost from outside the app's own screens, up to the limit that needs no warning. */
    fun setBoost(c: Context, db: Float) {
        val wasOn = on
        change(sound.copy(boost = db))
        if (!wasOn) BoosterService.keepAlive(c)
    }

    /** Releases every effect, always [atOnce] if asked to. The next start is at 0 dB again, unless booster memory is on. */
    fun turnOff(atOnce: Boolean = false) {
        val was = on
        if (was && atOnce) Vibes.happened(context, Vibes.Event.OFF)
        saveSound()
        if (borrowed) sound = ownSound()
        borrowed = false
        blendFrom = null
        on = false
        boosts.clear()
        sound = sound.copy(boost = remembered())
        bypassed = false
        matched = false
        timerEnd = 0
        handler.removeCallbacks(timerTick)
        handler.removeCallbacks(applyNow)
        applyPending = false
        others.stop()
        keptOthers.clear()
        if (atOnce) {
            handler.removeCallbacks(settle)
            releaseAll()
        } else if (was) switched()
        changed()
    }

    fun allowLoud(allow: Boolean = true) {
        if (allow && RuleGuard.child) return changed()
        loudAllowed = allow
        prefs.edit().putBoolean("loudAllowed", allow).apply()
        val before = sound
        sound = limited(sound)
        if (sound != before) {
            if (!forNow) boosts[place] = sound.boost
            if (on) apply()
        }
        changed()
    }

    fun compare(original: Boolean) {
        if (!on || (original == bypassed && !applyPending)) return
        if (original) {
            if (applyPending) apply(stayPaused = true) // Later it would end the pause.
            bypassed = true
            bypassAll(true)
        } else apply() // Time went on during the pause: the sleep timer may be fading by now.
        changed()
    }

    /** While the original is played at about the same loudness. */
    var matched = false
        private set

    fun hearMatched(original: Boolean) {
        if (original == matched || (original && (!on || bypassed))) return
        matched = original
        if (on) apply(stayPaused = true)
        changed()
    }

    fun changeSettings(
        maxBoost: Int = this.maxBoost, engine: Engine = this.engine, vibration: Int = this.vibration,
        floating: Boolean = this.floating, memory: Boolean = this.memory, bassDb: Int = this.bassDb,
        spectrum: Boolean = this.spectrum,
    ) {
        if (engine != this.engine) {
            // The new method may be much louder than a silent old one, so start from 0 dB.
            boosts.clear()
            sound = sound.copy(boost = 0f)
        }
        this.maxBoost = maxBoost
        this.engine = engine
        this.vibration = vibration
        this.memory = memory
        this.bassDb = bassDb
        this.spectrum = spectrum
        this.floating = floating
        prefs.edit().putInt("maxBoost", maxBoost).putString("engine", engine.name)
            .putInt("vibration", vibration).putBoolean("memory", memory)
            .putInt("bassDb", bassDb).putBoolean("spectrum", spectrum).putBoolean("floating", floating).apply()
        sound = limited(sound)
        if (memory && !forNow) prefs.edit().putFloat("boost.$place", sound.boost).apply()
        if (on) apply()
        changed()
    }

    fun confirmMethod() {
        methodConfirmed = true
        askAgain = false
        prefs.edit().putBoolean(CONFIRMED, true).apply()
    }

    // Saved equalizer curves

    /** Read once, because every screen asks for them on every change. */
    private var curves: Map<String, List<Float>>? = null

    /** By name, in alphabetical order. */
    var savedCurves: Map<String, List<Float>>
        get() = curves ?: loadCurves().also { curves = it }
        set(new) {
            curves = new.toSortedMap()
            val json = JSONObject()
            new.forEach { (name, eq) -> json.put(name, Eq.toJson(eq)) }
            prefs.edit().putString("curves", json.toString()).apply()
        }

    private fun loadCurves(): Map<String, List<Float>> = try {
        val json = JSONObject(prefs.getString("curves", null) ?: "{}")
        json.keys().asSequence().sorted().associateWith { Eq.fromJson(json.getJSONArray(it)) }
    } catch (e: JSONException) {
        emptyMap()
    }

    // Sleep timer

    private var timerEnd = 0L
    /** Shorter when a song ends sooner. */
    private var fadeMs = FADE_MS
    private var songAsked = false
    /** How many more songs may begin before the timer ends in the middle of one. */
    private var songsLeft = 0

    /** When the timer is about to fade: moves its end to that of the song. */
    private fun waitForSong() {
        songAsked = true
        if (!Options.timerSong) return
        val left = SongEnd.left(context) ?: return
        val now = SystemClock.elapsedRealtime()
        if (left >= SHORTEST_FADE_MS) {
            if (left > LONGEST_WAIT_MS) return
            fadeMs = minOf(FADE_MS, left)
            timerEnd = now + left
        } else if (songsLeft-- > 0) { // Too close to fade gently, so the next one is the last.
            timerEnd = now + left + NEXT_SONG_MS + fadeMs
            songAsked = false
        }
    }

    /** [sound] as it is heard now: the boost fades away before the timer ends, so that nobody is woken by a sudden change. */
    private val heard: Sound
        get() {
            val now = Comfort.adjust(sound).run { copy(boost = boost * timerLeft) }
            // Last, as [blendFrom] was heard with all of the above already.
            val blended = blendFrom?.let { from ->
                val part = (SystemClock.elapsedRealtime() - blendAt).toFloat() / BLEND_MS
                if (part >= 1) return@let now
                val leap = blendLeap ?: now.leapFrom(from).also { blendLeap = it }
                now.mixed(from, part).run { copy(boost = boost - leap * (1 - part)) }
            } ?: now
            val soft = unplug.soften(if (matched) Matched.original(blended) else blended)
            // LoudnessEnhancer can only make sound louder.
            return if (soft.boost < 0 && effects.engine == Engine.LOUDNESS) soft.copy(boost = 0f) else soft
        }

    /** How much of the boost the sleep timer leaves, from 1 to 0. */
    private val timerLeft
        get() = if (timerEnd == 0L) 1f else ((timerEnd - SystemClock.elapsedRealtime()).toFloat() / fadeMs).coerceIn(0f, 1f)

    /** Whole minutes until the booster turns itself off, or 0 without a timer. */
    val timerMinutes: Int
        get() = if (timerEnd == 0L) 0
        else ((timerEnd - SystemClock.elapsedRealtime() + 59_999) / 60_000).toInt().coerceAtLeast(1)

    // Checks the clock regularly because delayed messages pause while the phone sleeps.
    private val timerTick = object : Runnable {
        private var shown = 0
        override fun run() {
            if (SystemClock.elapsedRealtime() >= timerEnd) return turnOff()
            if (!songAsked && SystemClock.elapsedRealtime() >= timerEnd - fadeMs) waitForSong()
            val untilFade = timerEnd - fadeMs - SystemClock.elapsedRealtime()
            handler.postDelayed(this, if (untilFade > 0) minOf(untilFade, 10_000) else FADE_STEP_MS)
            if (untilFade <= 0 && !bypassed && sound.boost > 0) applySoon()
            if (timerMinutes == shown) return
            shown = timerMinutes
            changed()
        }
    }

    private fun startTimer(end: Long) {
        timerEnd = end
        fadeMs = FADE_MS
        songAsked = false
        songsLeft = 3
    }

    fun setTimer(minutes: Int) {
        handler.removeCallbacks(timerTick)
        val new = if (on && minutes > 0) SystemClock.elapsedRealtime() + minutes * 60_000L else 0
        if (on && timerLeft < 1) {
            blend { startTimer(new) } // Back to the full boost, but slowly: somebody may be nearly asleep.
            apply(stayPaused = true)
        } else startTimer(new)
        if (new > 0) timerTick.run()
        changed()
    }

    // Outputs

    private val deviceCallback = object : AudioDeviceCallback() {
        private var initial = true // Called once with the existing devices on registration.
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            if (initial) initial = false else devicesChanged()
        }
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            if (output != Output.SPEAKER && removed.any { it.isSink && outputOf(it.type) == output }) unplug.quiet()
            devicesChanged()
        }
    }

    private val unplug = Unplug(handler) { if (on) apply(stayPaused = true) }

    /** Makes every effect anew, trying again what the phone refused before. The sound comes back slowly, as it may have been silent. */
    fun repair() {
        if (!on) return
        unplug.quiet()
        releaseAll()
        effects.forget()
        apply()
        unplug.settled()
        changed()
    }

    private val wakeEffects = Runnable { (appEffects.values + effects).forEach { it.wake() } }

    /** Android switches the virtualizer off again while it sets up the output for a new sound. */
    private fun wakeSoon() {
        handler.removeCallbacks(wakeEffects)
        if (on && !bypassed && sound.surround > 0) for (ms in WAKE_AFTER_MS) handler.postDelayed(wakeEffects, ms)
    }

    private val changedLater = Runnable {
        if (on && perApp && !AppSessions.seesAll(context)) sessions.refreshSoon() // It asks Android what is playing, too.
        changed()
    }

    private val playbackCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
            wakeSoon()
            lookForOthers()
            // Android counts sound as playing for a moment after it ends.
            handler.removeCallbacks(changedLater)
            handler.postDelayed(changedLater, 4000)
        }
    }

    private val settleOutput = Runnable {
        switchOutput()
        // Attach afresh, in case the global mix moved to another hardware path.
        if (on) {
            releaseAll()
            apply(stayPaused = true)
        }
        unplug.settled()
        changed()
    }

    private fun devicesChanged() {
        switchOutput() // At once, to protect ears, then again when routing has settled.
        if (on) apply(stayPaused = true)
        changed()
        handler.removeCallbacks(settleOutput)
        handler.postDelayed(settleOutput, 700)
    }

    private fun switchOutput() {
        val (now, name) = lookAtOutput()
        if (now == output && name == rawDevice) return
        saveSound()
        borrowed = false
        blendFrom = null
        output = now
        rawDevice = name
        loadSound()
    }

    /** Where sound goes now, and the name of the device if it has one of its own. */
    private fun lookAtOutput(): Pair<Output, String?> {
        val routed = if (Build.VERSION.SDK_INT >= 33) {
            val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
            audio.getAudioDevicesForAttributes(media)
        } else {
            audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        }
        val outputs = routed.map { outputOf(it.type) }
        val now = when {
            Output.BLUETOOTH in outputs -> Output.BLUETOOTH
            Output.WIRED in outputs -> Output.WIRED
            else -> Output.SPEAKER
        }
        return now to routed.filter { outputOf(it.type) == now }.firstNotNullOfOrNull(::nameOf)
    }

    /** Android gives the phone's own name to outputs that have none, such as the headphone socket. */
    private fun nameOf(info: AudioDeviceInfo): String? {
        if (outputOf(info.type) == Output.SPEAKER) return null
        return info.productName?.toString()?.trim()?.take(80)?.takeIf { it.isNotEmpty() && it != Build.MODEL }
    }

    /** Every device with settings of its own, except the one in use. */
    val savedDevices: List<String>
        get() = prefs.all.keys.filter { it.startsWith("sound.") && ':' in it }.map { it.removePrefix("sound.") }
            .filter { it != place }.sortedBy { it.substringAfter(':').lowercase() }

    fun forgetDevice(place: String) {
        boosts.remove(place)
        prefs.edit().remove("sound.$place").remove("boost.$place").apply()
        changed()
    }

    private fun outputOf(type: Int) = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_BLE_BROADCAST,
        AudioDeviceInfo.TYPE_HEARING_AID -> Output.BLUETOOTH
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_LINE_ANALOG,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET -> Output.WIRED
        else -> Output.SPEAKER
    }

    private fun loadSound() {
        sound = ownSound()
    }

    private fun ownSound() = limited(fitted(Sound.load(prefs, place, output)).copy(boost = boosts[place] ?: remembered()))

    /** With the equalizer curve changed to the current bands. */
    private fun fitted(s: Sound) = eqBands?.let { s.copy(eq = Eq.adapt(s.eq, it), layers = s.layers.adapt(s.eq, it)) } ?: s

    fun chooseBands(count: Int) {
        Options.bands = count
        sound = fitted(sound)
        if (!forNow) sound.save(prefs, place)
        if (on) apply()
        changed()
    }

    private fun remembered() = if (memory) minOf(prefs.getFloat("boost.$place", 0f), WARN_ABOVE_DB) else 0f

    private fun limited(s: Sound): Sound {
        val limit = if (loudAllowed) maxBoost.toFloat() else minOf(maxBoost.toFloat(), WARN_ABOVE_DB)
        val calm = RuleGuard.calmed(s.copy(boost = s.boost.coerceIn(0f, minOf(limit, RuleGuard.limit))))
        return if (RuleGuard.child) calm.copy(shape = calm.shape.withoutLifts, layers = calm.layers.withoutLifts(calm.eq)) else calm
    }

    /** Tells every screen, notification and widget to show the current state. */
    fun refresh() = changed()

    private fun changed() = listeners.toList().forEach { it() }

    private val hz get() = eqBands?.hz.orEmpty()

    private var applyPending = false
    private var appliedAt = 0L
    private val applyNow = Runnable { apply() }

    /** The first change is heard at once. Combines the bursts of changes that dragging causes. */
    private fun applySoon() {
        if (applyPending) return
        applyPending = true
        handler.postDelayed(applyNow, (appliedAt + APPLY_EVERY_MS - SystemClock.uptimeMillis()).coerceIn(0, APPLY_EVERY_MS))
    }

    /** After something besides [sound] changed what should be heard. */
    fun reapply() {
        if (on && !bypassed) applySoon()
    }

    /** What the phone says that it does with loud sound, or null while that isn't running. */
    val holding get() = (listOf(effects) + appEffects.values).firstNotNullOfOrNull { it.real }

    private fun apply(stayPaused: Boolean = false) {
        val paused = stayPaused && bypassed
        handler.removeCallbacks(applyNow)
        applyPending = false
        saveSound()
        bypassed = false
        val before = problems.toMap()
        if (perApp) {
            sessions.start()
            front.start()
            applyToApps()
        } else {
            releaseApps()
            effects.apply(heard, globalEngine, bassDb, hz, output == Output.SPEAKER, Comfort.taken)
        }
        if (paused) {
            bypassed = true
            bypassAll(true)
        }
        appliedAt = SystemClock.uptimeMillis()
        if (problems != before) changed()
        wakeSoon()
    }

    // Single apps

    fun changeApps(perApp: Boolean = this.perApp, boostOthers: Boolean = this.boostOthers, apps: Map<String, AppChoice> = this.apps) {
        this.perApp = perApp
        this.boostOthers = boostOthers
        this.apps = apps
        val json = JSONObject()
        apps.forEach { (app, c) -> json.put(app, JSONObject().put("boost", c.boost).put("volume", c.volume).putOpt("preset", c.preset)) }
        prefs.edit().putBoolean("perApp", perApp).putBoolean("boostOthers", boostOthers).putString("apps", json.toString()).apply()
        if (on) applySoon()
        changed()
    }

    fun choiceFor(app: String) = apps[app] ?: AppChoice(boostOthers)

    /**
     * The app whose own volume the volume keys should change: the one on the screen, if it is
     * playing and can be controlled. Without usage access, the only app that is playing.
     */
    fun appForKeys(): String? {
        if (!on || !perApp || bypassed) return null
        if (!FrontApp.allowed(context)) return playing.singleOrNull()
        front.lookNow()
        return front.onScreen?.takeIf { it in playing }
    }

    fun choose(app: String, choice: AppChoice) = changeApps(apps = apps + (app to choice))

    /** Called with the audio session of our own test sound, or 0 when it ends. Any thread. */
    fun testSoundPlaying(session: Int) {
        handler.post { sessions.setOwn(session) }
    }

    /** Looks for playing apps again, for example after a permission was granted. */
    fun findApps() {
        if (!on || !perApp) return
        sessions.refreshSoon()
        applySoon()
    }

    private fun loadApps(): Map<String, AppChoice> = try {
        val json = JSONObject(prefs.getString("apps", null) ?: "{}")
        json.keys().asSequence().associateWith { app ->
            json.getJSONObject(app).let { AppChoice(it.getBoolean("boost"), it.getInt("volume").coerceIn(0, 100), it.optString("preset").ifEmpty { null }) }
        }
    } catch (e: JSONException) {
        emptyMap()
    }

    /** [Engine.BOTH] depends on what others do. */
    private fun announced() {
        if (!on || perApp || engine != Engine.BOTH || effects.shared != sessions.othersAnnounced) return
        apply(stayPaused = true)
        changed()
    }

    private fun sessionsChanged() {
        if (on && perApp) {
            applyToApps(onlyNew = true)
            if (bypassed) bypassAll(true)
            wakeSoon()
        }
        changed()
    }

    private fun applyToApps(onlyNew: Boolean = false) {
        val whole = wholeOutputFor
        if (whole != null && sessions.open.none { it.value == context.packageName }) {
            // This app doesn't tell us its session, so treat everything the way it should be. Only
            // DynamicsProcessing can also make sound quieter.
            appEffects.values.forEach { it.release() }
            appEffects.clear()
            soundFor(whole)?.let { effects.apply(it, Engine.DYNAMICS, bassDb, hz, output == Output.SPEAKER, Comfort.taken) } ?: effects.release()
            return noteAppEffects()
        }
        effects.release()
        (appEffects.keys - sessions.open.keys).forEach { appEffects.remove(it)?.release() }
        for ((session, app) in sessions.open) {
            if (onlyNew && session in appEffects) continue
            val wanted = soundFor(app)
            if (wanted == null) appEffects.remove(session)?.release()
            // Players often have equalizers of their own in their session. Only DynamicsProcessing
            // stays out of their way. In a session, Android turns the volume down after the effects.
            else appEffects.getOrPut(session) { Effects(session, ::changed) }.apply(wanted, Engine.DYNAMICS, bassDb, hz, output == Output.SPEAKER, Comfort.taken.copy(after = true))
        }
        noteAppEffects()
    }

    /** Null when the app's sound should stay as it is. */
    private fun soundFor(app: String): Sound? {
        if (app == context.packageName) return heard // Our test sound, to check the boost.
        val choice = choiceFor(app)
        // While comparing with the original, that has no preset either.
        val eq = if (matched) null else choice.preset?.let(Presets::curve)
        // Bass and the rest stay off when they are switched off.
        fun Sound.with(eq: List<Float>?) = if (eq == null) this else inUse.copy(eq = eq)
        return when {
            choice.boost -> heard.run { copy(boost = boost + choice.volumeDb) }.with(eq)
            choice.volume < 100 || eq != null -> Sound(boost = choice.volumeDb, balance = heard.balance).with(eq)
            else -> null
        }
    }

    /**
     * Android suspends most global effects while any app's own session has one. If this process dies
     * meanwhile, its effects live on and the suspension stays until the next restart, although our
     * global effect looks enabled. So remember the sessions, to notice and clean up afterwards.
     */
    private fun checkLeftovers() {
        val left = Options.text(APP_EFFECTS)?.split(" ").orEmpty()
        if (left.firstOrNull() == boot) {
            Options.setText(BLOCKED, boot)
            left.drop(1).mapNotNull { it.toIntOrNull() }.forEach { Effects.removeLeftover(it) }
        }
        Options.setText(APP_EFFECTS, null)
        blocked = Options.text(BLOCKED) == boot
    }

    private fun noteAppEffects() {
        val now = if (appEffects.isEmpty()) null else (listOf(boot) + appEffects.keys).joinToString(" ")
        if (now != Options.text(APP_EFFECTS)) Options.setText(APP_EFFECTS, now)
    }

    /** Whether a global effect of this kind may do nothing. Newer Android never suspends DynamicsProcessing. */
    private fun silenced(engine: Engine?) = blocked && (engine == Engine.LOUDNESS || (engine != null && Build.VERSION.SDK_INT < 33))

    private val globalEngine
        get() = when (engine) {
            Engine.AUTO -> if (blocked) Engine.DYNAMICS else engine
            // Android would silence one of the two, and most of the boost with it.
            Engine.BOTH -> if (blocked) Engine.DYNAMICS else if (sessions.othersAnnounced) Engine.AUTO else engine
            else -> engine
        }

    private fun bypassAll(on: Boolean) {
        effects.bypass(on)
        appEffects.values.forEach { it.bypass(on) }
    }

    private fun releaseApps() {
        sessions.stop()
        front.stop()
        appEffects.values.forEach { it.release() }
        appEffects.clear()
        noteAppEffects()
    }

    private fun releaseAll() {
        effects.release()
        releaseApps()
    }
}
