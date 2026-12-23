// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The booster's state and settings. Main thread only; call [init] first. */
@SuppressLint("StaticFieldLeak") // Only the application context is kept.
object Booster {
    /** Change per press of the notification and widget buttons. */
    const val STEP_DB = 2f
    /** Going higher needs the user to accept a warning first. */
    const val WARN_ABOVE_DB = 12f

    var on = false
        private set
    /** Settings for the current [output]. */
    var sound = Sound()
        private set
    var output = Output.SPEAKER
        private set
    /** True while the effects are switched off but ready, to compare or to pause. */
    var bypassed = false
        private set
    /** Highest boost in dB allowed on any output. */
    var maxBoost = 12
        private set
    /** Set once the user accepts the warning, until the booster is turned off. */
    var loudAllowed = false
        private set
    var engine = Engine.AUTO
        private set
    /** Vibration when turning controls, from 0 (off) to 3 (strong). */
    var vibration = 1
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

    val problems: Map<Kind, Problem> get() = effects.problems
    val activeEngine get() = effects.engine
    val surroundIdle get() = effects.surroundIdle
    val eqBands get() = Effects.bands
    /** Whether the user has told us if the automatic boost method can be heard. */
    var methodConfirmed = false
        private set

    /** Called after every change. */
    val listeners = mutableSetOf<() -> Unit>()

    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var audio: AudioManager
    private val handler = Handler(Looper.getMainLooper())
    private val effects = Effects(::changed)
    /** Boost used on each output since the booster was turned on. */
    private val boosts = mutableMapOf<Output, Float>()

    fun init(c: Context) {
        if (::context.isInitialized) return
        context = c.applicationContext
        prefs = context.getSharedPreferences("booster", Context.MODE_PRIVATE)
        audio = context.getSystemService(AudioManager::class.java)
        maxBoost = prefs.getInt("maxBoost", maxBoost)
        engine = Engine.entries.find { it.name == prefs.getString("engine", null) } ?: engine
        vibration = prefs.getInt("vibration", vibration)
        memory = prefs.getBoolean("memory", memory)
        bassDb = prefs.getInt("bassDb", bassDb)
        spectrum = prefs.getBoolean("spectrum", spectrum)
        floating = prefs.getBoolean("floating", false)
        methodConfirmed = prefs.getBoolean("methodConfirmed", false)
        output = currentOutput()
        loadSound()
        audio.registerAudioDeviceCallback(deviceCallback, handler)
    }

    fun turnOn() = change(sound)

    /** Applies and remembers [new], turning the booster on if needed. */
    fun change(new: Sound) {
        sound = limited(new)
        sound.save(prefs, output)
        boosts[output] = sound.boost
        if (memory) prefs.edit().putFloat("boost.$output", sound.boost).apply()
        if (on) applySoon() else {
            on = true
            apply()
        }
        changed()
    }

    /** Releases every effect. The next start is at 0 dB again, unless booster memory is on. */
    fun turnOff() {
        on = false
        loudAllowed = false
        boosts.clear()
        sound = sound.copy(boost = remembered())
        bypassed = false
        timerEnd = 0
        handler.removeCallbacks(timerTick)
        handler.removeCallbacks(applyNow)
        applyPending = false
        effects.release()
        changed()
    }

    fun allowLoud() {
        loudAllowed = true
    }

    fun compare(original: Boolean) {
        if (!on) return
        bypassed = original
        effects.bypass(original)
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
        if (memory) prefs.edit().putFloat("boost.$output", sound.boost).apply()
        if (on) apply()
        changed()
    }

    fun confirmMethod() {
        methodConfirmed = true
        askAgain = false
        prefs.edit().putBoolean("methodConfirmed", true).apply()
    }

    // Saved equalizer curves

    var savedCurves: Map<String, List<Float>>
        get() = try {
            val json = JSONObject(prefs.getString("curves", null) ?: "{}")
            json.keys().asSequence().sorted().associateWith { Eq.fromJson(json[it] as JSONArray) }
        } catch (e: JSONException) {
            emptyMap()
        }
        set(curves) {
            val json = JSONObject()
            curves.forEach { (name, eq) -> json.put(name, Eq.toJson(eq)) }
            prefs.edit().putString("curves", json.toString()).apply()
        }

    // Sleep timer

    private var timerEnd = 0L

    /** Whole minutes until the booster turns itself off, or 0 without a timer. */
    val timerMinutes: Int
        get() = if (timerEnd == 0L) 0
        else ((timerEnd - SystemClock.elapsedRealtime() + 59_999) / 60_000).toInt().coerceAtLeast(1)

    // Checks the clock regularly because delayed messages pause while the phone sleeps.
    private val timerTick = object : Runnable {
        override fun run() {
            if (SystemClock.elapsedRealtime() >= timerEnd) return turnOff()
            handler.postDelayed(this, 10_000)
            changed()
        }
    }

    fun setTimer(minutes: Int) {
        handler.removeCallbacks(timerTick)
        timerEnd = 0
        if (on && minutes > 0) {
            timerEnd = SystemClock.elapsedRealtime() + minutes * 60_000L
            timerTick.run()
        } else changed()
    }

    // Outputs

    private val deviceCallback = object : AudioDeviceCallback() {
        private var initial = true // Called once with the existing devices on registration.
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            if (initial) initial = false else devicesChanged()
        }
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = devicesChanged()
    }

    private val settleOutput = Runnable {
        switchOutput()
        // Attach afresh, in case the global mix moved to another hardware path.
        if (on) {
            effects.release()
            apply(stayPaused = true)
        }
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
        val now = currentOutput()
        if (now == output) return
        output = now
        loadSound()
    }

    private fun currentOutput(): Output {
        val routed = if (Build.VERSION.SDK_INT >= 33) {
            val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
            audio.getAudioDevicesForAttributes(media)
        } else {
            audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        }
        val outputs = routed.map { outputOf(it.type) }
        return when {
            Output.BLUETOOTH in outputs -> Output.BLUETOOTH
            Output.WIRED in outputs -> Output.WIRED
            else -> Output.SPEAKER
        }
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
        sound = limited(Sound.load(prefs, output).copy(boost = boosts[output] ?: remembered()))
    }

    private fun remembered() = if (memory) minOf(prefs.getFloat("boost.$output", 0f), WARN_ABOVE_DB) else 0f

    private fun limited(s: Sound): Sound {
        val limit = if (loudAllowed) maxBoost.toFloat() else minOf(maxBoost.toFloat(), WARN_ABOVE_DB)
        return s.copy(boost = s.boost.coerceIn(0f, limit))
    }

    private fun changed() = listeners.toList().forEach { it() }

    private var applyPending = false
    private val applyNow = Runnable { apply() }

    /** Combines the bursts of changes that dragging causes. */
    private fun applySoon() {
        if (applyPending) return
        applyPending = true
        handler.postDelayed(applyNow, 40)
    }

    private fun apply(stayPaused: Boolean = false) {
        val paused = stayPaused && bypassed
        handler.removeCallbacks(applyNow)
        applyPending = false
        bypassed = false
        val before = problems.toMap()
        effects.apply(sound, engine, bassDb)
        if (paused) {
            bypassed = true
            effects.bypass(true)
        }
        if (problems != before) changed()
    }
}
