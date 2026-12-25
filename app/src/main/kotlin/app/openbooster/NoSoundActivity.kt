// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.NotificationManager
import android.media.AudioManager
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/** Looks for every reason for silence that Android tells an app, and leads to what puts it right. */
class NoSoundActivity : PageActivity() {
    private class Cause(val text: String, val fix: String? = null, val act: () -> Unit = {})

    private lateinit var list: LinearLayout
    private var listed: List<String>? = null
    /** Also ends by itself, for example when headphones are pulled out. */
    private val hum by lazy { SoundOut(this) { stopHum() } }
    private var humming = false
    private val endHum = Runnable { stopHum() }
    /** Android doesn't tell when calls or music start. */
    private val lookAgain = object : Runnable {
        override fun run() {
            show()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = openPage(R.string.no_sound)
        note(page, R.string.no_sound_hint)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        findViewById<LinearLayout>(page).addView(list)
        updates += ::showCauses

        note(page, R.string.no_sound_more)
        button(page, { say(if (humming) R.string.stop else R.string.hum_play) }) { if (humming) stopHum() else playHum() }
        note(page, R.string.hum_hint)
        button(page, { say(R.string.fix_sound) }) { fixSound() }
        note(page, R.string.fix_hint)
        button(page, { say(R.string.phone_sound_settings) }) { openSetting(Settings.ACTION_SOUND_SETTINGS) }
        note(page, R.string.no_sound_restart)
    }

    override fun onStart() {
        super.onStart()
        handler.postDelayed(lookAgain, 1000)
        Booster.lookForOthers()
    }

    override fun onStop() {
        handler.removeCallbacks(lookAgain)
        stopHum()
        super.onStop()
    }

    private fun playHum() {
        if (!hum.play(TestSound(TestSound.QUIET_DB))) return toast(R.string.hum_failed)
        humming = true
        handler.postDelayed(endHum, HUM_MS)
        show()
    }

    private fun stopHum() {
        handler.removeCallbacks(endHum)
        if (!humming) return
        humming = false
        hum.stop()
        if (started) show()
    }

    private fun showCauses() {
        val causes = causes()
        val texts = causes.map { it.text }
        if (texts == listed) return
        listed = texts
        list.removeAllViews()
        if (causes.isEmpty()) add(R.string.no_sound_fine)
        for (cause in causes) {
            (layoutInflater.inflate(R.layout.note, list, false) as TextView).apply {
                text = cause.text
                textSize = 17f
                setTextColor(themeColor(R.attr.obText))
                (layoutParams as LinearLayout.LayoutParams).topMargin = (24 * resources.displayMetrics.density).toInt()
                list.addView(this)
            }
            if (cause.fix != null) list.addView((layoutInflater.inflate(R.layout.setting, list, false) as Button).apply {
                text = cause.fix
                setOnClickListener { cause.act() }
            })
        }
    }

    private fun add(text: Int) = list.addView((layoutInflater.inflate(R.layout.note, list, false) as TextView).apply {
        this.text = say(text)
        textSize = 17f
        setTextColor(themeColor(R.attr.obText))
    })

    /** Those that explain complete silence come first. */
    private fun causes(): List<Cause> = buildList {
        val full = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val on = Booster.on
        val sound = Booster.sound
        val some = maxOf(1, full * SOME_PERCENT / 100)

        if (Options.manner && Options.mannerMuted) this += Cause(say(R.string.ns_manner), say(R.string.ns_manner_fix)) { Options.manner = false }
        else if (volume == 0 || audio.isStreamMute(AudioManager.STREAM_MUSIC)) {
            this += Cause(say(R.string.ns_volume), say(R.string.ns_volume_fix, SOME_PERCENT).takeIf { !audio.isVolumeFixed }) { setVolume(some) }
        }
        if (getSystemService(NotificationManager::class.java).currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_NONE) {
            this += Cause(say(R.string.ns_dnd), say(R.string.phone_sound_settings)) { openSetting(Settings.ACTION_SOUND_SETTINGS) }
        }
        if (audio.mode != AudioManager.MODE_NORMAL) this += Cause(say(R.string.ns_call))
        when (Booster.output) {
            Output.BLUETOOTH -> this += Cause(
                say(R.string.ns_bluetooth, Booster.device ?: say(R.string.bluetooth)), say(R.string.ns_bluetooth_fix),
            ) { openSetting(Settings.ACTION_BLUETOOTH_SETTINGS) }
            Output.WIRED -> this += Cause(say(R.string.ns_wired))
            Output.SPEAKER -> Unit
        }
        if (!audio.isMusicActive) this += Cause(say(R.string.ns_idle), say(R.string.ns_idle_fix)) { pressMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY) }
        if (volume in 1..full * LOW_PERCENT / 100 && volume < some) {
            this += Cause(say(R.string.ns_low), say(R.string.ns_volume_fix, SOME_PERCENT).takeIf { !audio.isVolumeFixed }) { setVolume(some) }
        }
        if (on && Booster.perApp) Booster.apps.filterValues { it.volume == 0 }.keys.forEach { app ->
            this += Cause(say(R.string.ns_app, Apps.name(this@NoSoundActivity, app)), say(R.string.apps_title)) { open(AppsActivity::class.java) }
        }
        if (on && sound.balance.let { it <= -ONE_SIDE || it >= ONE_SIDE }) {
            this += Cause(say(if (sound.balance < 0) R.string.ns_left_only else R.string.ns_right_only), say(R.string.ns_balance_fix)) { set(Booster.sound.copy(balance = 0)) }
        }
        if (phoneSetting("master_mono") { Settings.System.getInt(contentResolver, it) } == 1) {
            this += Cause(say(R.string.ns_mono), say(R.string.tools_accessibility)) { openSetting(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
        }
        if (phoneSetting("master_balance") { Settings.System.getFloat(contentResolver, it) }.let { it != null && abs(it) > PHONE_LEANS }) {
            this += Cause(say(R.string.ns_phone_balance), say(R.string.tools_accessibility)) { openSetting(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
        }
        if (on && sound.eqOn && sound.eq.isNotEmpty() && sound.eq.average() < -QUIET_EQ_DB) {
            this += Cause(say(R.string.ns_eq), say(R.string.ns_eq_fix)) { set(Booster.sound.copy(eq = emptyList())) }
        }
        // From here on, these make the boost do nothing, but don't silence anything.
        if (Booster.problems.isNotEmpty()) this += Cause(problemInWords(), say(R.string.fix_sound)) { fixSound() }
        Safety.betterMethod?.let { method ->
            this += Cause(say(R.string.ns_method, say(method.label)), say(R.string.ns_method_fix, say(method.label))) { Booster.changeSettings(engine = method) }
        }
        Booster.otherEqualizer?.let { app ->
            val name = Apps.name(this@NoSoundActivity, app)
            val page = packageManager.getLaunchIntentForPackage(app)
            this += Cause(say(R.string.other_eq, name), say(R.string.open_app, name).takeIf { page != null }) { page?.let(::startActivity) }
        }
        if (Booster.bypassed) this += Cause(say(R.string.ns_paused), say(R.string.ns_paused_fix)) { Booster.compare(false) }
        else if (!on) this += Cause(say(R.string.ns_off))
    }

    /** Not every phone has them or lets apps read them. */
    private fun <T> phoneSetting(name: String, read: (String) -> T): T? = try {
        read(name)
    } catch (e: Settings.SettingNotFoundException) {
        null
    } catch (e: SecurityException) {
        null
    }

    private companion object {
        /** How far the phone's own balance, from -1 to 1, may be off before it is worth a word. */
        const val PHONE_LEANS = 0.05f
        const val HUM_MS = 4000L
        /** Loud enough to hear, and no shock for someone with headphones on. */
        const val SOME_PERCENT = 30
        const val LOW_PERCENT = 12
        const val ONE_SIDE = 90
        const val QUIET_EQ_DB = 8
    }
}

/** What is wrong with the effects, after a poem for those who want one. */
fun PageActivity.problemInWords(): String {
    val reason = BoosterService.problemText(this)
    if (!Looks.haiku) return reason
    val poems = resources.getStringArray(R.array.haikus)
    return poems[Math.floorMod(reason.hashCode(), poems.size)] + "\n\n" + reason // The same problem keeps its poem.
}

/** Makes all effects anew, then says what came of it. */
fun PageActivity.fixSound() {
    if (!Booster.on) return message(R.string.fix_sound, say(R.string.fix_off))
    Booster.repair()
    toast(R.string.fix_running)
    window.decorView.postDelayed({ if (!isFinishing && !isDestroyed) tellFixed() }, FIXED_AFTER_MS) // The sound has come back by then.
}

private const val FIXED_AFTER_MS = 2000L

private fun PageActivity.tellFixed() {
    val method = Booster.activeEngine?.let { say(it.label) }
    message(R.string.fix_sound, listOfNotNull(
        say(R.string.fix_done), method?.let { say(R.string.engine_now, it) },
        if (Booster.problems.isEmpty()) say(R.string.fix_good) else problemInWords() + "\n\n" + say(R.string.fix_bad),
    ).joinToString("\n\n"))
}
