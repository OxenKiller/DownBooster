// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.Manifest
import android.app.AlertDialog
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewStub
import android.view.Window
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.IOException

class MainActivity : BoostPage() {

    private val spectrum by lazy { findViewById<SpectrumView>(R.id.spectrum) }
    /** Its button's id. */
    private var tab = 0
    private var warning: AlertDialog? = null
    private val askLater = Runnable { askIfAudible() }
    private var waitingForOverlay = false
    /** True while this screen, rather than the notification, switched the effects off. */
    private var comparing = false
    private val meter by lazy { Meter(this) { showMeter() } }
    private var showMeter: () -> Unit = {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.main)
        avoidSystemBars()

        power.setOnClickListener { if (power.isChecked) set(Booster.sound) else TurnOff.ask(this) }
        power.countEveryTap()
        click(R.id.compare) {
            comparing = !Booster.bypassed
            Booster.compare(comparing)
        }
        findViewById<ViewStub>(R.id.other_eq).setOnInflateListener { _, _ ->
            click(R.id.other_eq_open) {
                Booster.otherEqualizer?.let(packageManager::getLaunchIntentForPackage)?.let(::startActivity)
            }
            click(R.id.other_eq_keep) { Booster.keepOtherEqualizer() }
        }
        Tab.entries.forEach { click(it.button) { openTab(it.button) } }
        addBoost()
        openTab(savedInstanceState?.getInt("tab") ?: Options.tabs.first().button)
    }

    /** Fill the pages other than the first one. Each waits until it is opened, so that the app starts faster. */
    private val unfilled = mutableMapOf(
        Tab.EQUALIZER to ::addEqualizer, Tab.CHECK to ::addCheck, Tab.SETTINGS to ::addSettings,
    )

    /** Fills the page of [tab] the first time. Its controls are only updated while it is open. */
    private fun fill(tab: Tab) {
        val add = unfilled.remove(tab) ?: return
        val before = updates.size
        add()
        val its = updates.drop(before)
        updates.subList(before, updates.size).clear()
        updates += { if (this.tab == tab.button) its.forEach { it() } }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tab", tab)
    }

    override fun onStart() {
        super.onStart()
        if (waitingForOverlay) {
            waitingForOverlay = false
            if (FloatingButton.allowed(this)) Booster.changeSettings(floating = true)
        }
        if (KeptAlive.shouldTell()) phoneTips(R.string.tip_battery, makerTip(Build.MANUFACTURER, Build.BRAND))
    }

    override fun onResume() {
        super.onResume()
        Booster.lookForOthers() // Perhaps it was switched off just now.
    }

    override fun onStop() {
        handler.removeCallbacks(askLater)
        meter.stop()
        if (comparing) Booster.compare(false) // Don't leave the boost silently bypassed.
        comparing = false
        super.onStop()
        spectrum.stop()
    }

    override fun onDestroy() {
        presetSheet?.dismiss()
        warning?.dismiss()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        val granted = results.firstOrNull() == PackageManager.PERMISSION_GRANTED
        when (code) {
            ASK_MICROPHONE -> if (granted) meter.start() else toast(R.string.check_no_permission)
        }
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val file = data?.data ?: return
        if (result != RESULT_OK) return
        when (code) {
            BACKUP -> return saveBackup(file)
            RESTORE -> return restoreBackup(file)
        }
        val bands = Booster.eqBands ?: return
        when (code) {
            EXPORT -> exportTo(file, bands)
            IMPORT -> importFrom(file, bands)
        }
    }

    override val playerFits get() = (tab == R.id.tab_boost || tab == R.id.tab_eq) && resources.configuration.screenHeightDp >= 480

    private fun openTab(id: Int) {
        if (id != R.id.tab_check && meter.running) meter.stop()
        if (id != tab) findViewById<View>(R.id.scroll).scrollTo(0, 0)
        tab = id
        Tab.entries.find { it.button == id }?.let(::fill)
        Tab.entries.forEach {
            val open = it.button == id
            findViewById<View>(it.page).visibility = if (open) View.VISIBLE else View.GONE
            findViewById<View>(it.button).isSelected = open
        }
        showSpectrum()
        findViewById<View>(R.id.player).visibility = if (Options.playerBar && playerFits) View.VISIBLE else View.GONE
        if (started) show() // What changed while the page was closed.
    }

    // Pages

    private fun addBoost() {
        boost.onSlide = {
            setBoost(it / 2f, dragging = true)
        }
        boost.onRelease = ::askIfAudible
        boostDial.onTurn = {
            setBoost(it / 2f, dragging = true)
        }
        boostDial.onRelease = ::askIfAudible
        click(R.id.player_text) { pressMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
        for (id in QuickButtons.IDS) {
            click(id) { setLoudness(QuickButtons.percent(id)) }
            findViewById<View>(id).setOnLongClickListener { QuickButtons.edit(this, id); true }
        }
        mapOf(
            R.id.previous to KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            R.id.play to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            R.id.next to KeyEvent.KEYCODE_MEDIA_NEXT,
        ).forEach { (id, key) -> click(id) { pressMediaKey(key) } }

        addSections(::choosePreset)
        updates += {
            val volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            val full = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            for (id in QuickButtons.IDS) findViewById<View>(id)?.isSelected = loudnessIs(QuickButtons.percent(id), volume, full)
        }
        findViewById<View>(R.id.customize).setOnClickListener { openCustomize(Tab.BOOST) }
    }

    /** 0 to 100% is the media volume without boost; 200% is full volume with the highest boost. */
    private fun setLoudness(percent: Int) {
        Vibes.turned(this, percent / 200f)
        val full = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        setVolume(Math.round(full * minOf(percent, 100) / 100f))
        if (percent > 100) {
            setBoost(Math.round(Booster.maxBoost * (percent - 100) / 50f) / 2f, dragging = false)
            askIfAudible()
        } else if (Booster.on) {
            setBoost(0f, dragging = false)
        }
        show()
    }

    /** Whether [setLoudness] with this would change nothing. */
    private fun loudnessIs(percent: Int, volume: Int, full: Int): Boolean {
        val boost = if (Booster.on) Booster.sound.boost else 0f
        return volume == Math.round(full * minOf(percent, 100) / 100f) &&
            boost == Math.round(Booster.maxBoost * maxOf(0, percent - 100) / 50f) / 2f
    }

    private fun setBoost(db: Float, dragging: Boolean) {
        set(Booster.sound.copy(boost = db)) // Stops at the warning level until that is accepted.
        if (db <= Booster.WARN_ABOVE_DB || Booster.loudAllowed || warning?.isShowing == true) return
        warning = AlertDialog.Builder(this)
            .setTitle(R.string.loud_title)
            .setMessage(say(R.string.loud_warning))
            .setPositiveButton(R.string.loud_accept) { _, _ ->
                Booster.allowLoud()
                if (!dragging) set(Booster.sound.copy(boost = db)) // Otherwise drag again to choose.
            }
            .setNegativeButton(R.string.loud_decline, null)
            .show()
    }

    /**
     * Android can accept an effect yet ignore it, and only a listener can tell. So ask once in
     * automatic mode, and again after switching method.
     */
    private fun askIfAudible() {
        if (Booster.perApp) return // Silence may simply mean that this app isn't boosted.
        val first = Booster.engine == Engine.AUTO && !Booster.methodConfirmed && Booster.sound.boost >= 6
        val again = Booster.askAgain && Booster.sound.boost >= secondTry()
        if ((!first && !again) || !audio.isMusicActive || !Booster.on || warning?.isShowing == true) return
        warning = AlertDialog.Builder(this)
            .setTitle(R.string.audible_title)
            .setMessage(say(R.string.audible_message))
            .setPositiveButton(R.string.audible_yes) { _, _ ->
                Booster.confirmMethod()
                toast(R.string.thanks)
            }
            .setNegativeButton(R.string.audible_no) { _, _ ->
                if (!again && Booster.activeEngine == Engine.DYNAMICS) switchMethod() else offerReport()
            }
            .show()
    }

    private fun switchMethod() {
        Booster.changeSettings(engine = Engine.LOUDNESS)
        Booster.askAgain = true
        val db = say(R.string.db, secondTry())
        warning = AlertDialog.Builder(this)
            .setTitle(R.string.method_switched)
            .setMessage(say(R.string.method_switched_message, db))
            .setPositiveButton(say(R.string.set_boost, db)) { _, _ ->
                set(Booster.sound.copy(boost = secondTry()))
                handler.postDelayed(askLater, 3000) // Time to listen first.
            }
            .setNegativeButton(R.string.do_it_myself, null)
            .show()
    }

    private fun secondTry() = minOf(9f, Booster.maxBoost.toFloat())

    private fun offerReport() {
        Booster.confirmMethod() // Asked enough; the report stays available in Settings.
        warning = AlertDialog.Builder(this)
            .setTitle(R.string.sorry)
            .setMessage(say(R.string.sorry_message))
            .setPositiveButton(R.string.report) { _, _ -> report() }
            .setNegativeButton(R.string.not_now, null)
            .show()
    }

    /** Shows exactly what would be shared before anything leaves the app. */
    private fun report() {
        val text = Report.text(this, if (meter.original != null) verdict() else "")
        val issue = Report.issue(this)
        AlertDialog.Builder(this)
            .setTitle(R.string.report)
            .setMessage(say(if (issue != null) R.string.report_public else R.string.report_copy_only) + "\n\n" + text)
            .setNeutralButton(R.string.copy_report) { _, _ -> copy(text) }
            .setNegativeButton(android.R.string.cancel, null)
            .apply {
                if (issue != null) setPositiveButton(R.string.open_github) { _, _ ->
                    copy(text)
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, issue))
                    } catch (e: ActivityNotFoundException) {
                        // Copied already, to share in another way.
                    }
                }
            }
            .show()
    }

    private fun copy(text: String) {
        clipboard().setPrimaryClip(ClipData.newPlainText("DownBooster report", text))
        toast(R.string.report_copied)
    }

    override fun addEqualizer() {
        super.addEqualizer()
        val switch = findViewById<Switch>(R.id.eq_on)
        switch.setOnClickListener { set(Booster.sound.copy(eqOn = switch.isChecked)) }
        switch.countEveryTap()
        findViewById<View>(R.id.eq_customize).setOnClickListener { openCustomize(Tab.EQUALIZER) }
        eqView.onDraw = ::setEq
        click(R.id.band_previous) { selectBand(-1) }
        click(R.id.band_next) { selectBand(+1) }
        click(R.id.band_down) { nudgeBand(-0.5f) }
        click(R.id.band_up) { nudgeBand(+0.5f) }
        click(R.id.band) { typeGain() }
        click(R.id.eq_presets) { choosePreset() }
        click(R.id.eq_save) { savePreset() }

        val more = group(R.id.eq_more, "eqMore", R.string.group_eq_more, R.drawable.ic_saved) { say(R.string.group_eq_more_about) }
        bandCount(more)
        note(more, R.string.eq_bands_hint)
        slider(more, R.string.balance, -100..100, 5, { Booster.sound.balance }, { set(Booster.sound.copy(balance = it)) }) {
            when {
                it < 0 -> say(R.string.balance_left, -it)
                it > 0 -> say(R.string.balance_right, it)
                else -> say(R.string.balance_center)
            }
        }
        Matched.attach(button(more, { say(R.string.matched) }) {})
        note(more, R.string.matched_hint)
        if (Booster.eqBands != null) {
            button(more, { say(R.string.manage) }) { Booster.eqBands?.let(::manageCurves) }
            button(more, { say(R.string.import_file) }) { pickFile(Intent.ACTION_OPEN_DOCUMENT, "*/*", IMPORT) }
            button(more, { say(R.string.export_file) }) {
                if (Booster.savedCurves.isEmpty()) toast(R.string.no_saved)
                else pickFile(Intent.ACTION_CREATE_DOCUMENT, "application/json", EXPORT)
            }
            button(more, { say(R.string.copy) }) {
                clipboard().setPrimaryClip(ClipData.newPlainText("GraphicEQ", Eq.format(shownEq(), eqView.bands)))
                toast(R.string.copied)
            }
            button(more, { say(R.string.paste) }) {
                val text = clipboard().primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text // Never opens a copied file or link.
                Eq.parse(text?.toString().orEmpty(), eqView.bands)?.let(::setEq) ?: toast(R.string.paste_failed)
            }
            note(more, R.string.paste_hint)
        }
    }

    private fun openCustomize(tab: Tab) =
        startActivity(Intent(this, CustomizeActivity::class.java).putExtra(CustomizeActivity.TAB, tab.name))

    private fun savePreset() = askName(R.string.save, R.string.save_hint) { Booster.savedCurves += it to shownEq() }

    private fun addCheck() {
        val page = R.id.page_check
        note(page, R.string.check_hint)
        button(page, { say(if (meter.running) R.string.check_stop else R.string.check_start) }) { toggleMeter() }
        val now = level(page, R.string.check_now)
        val original = level(page, R.string.check_original)
        val boosted = level(page, R.string.check_boosted)
        val verdict = note(page, R.string.check_idle)
        verdict.textSize = 18f
        verdict.setTextColor(themeColor(R.attr.obText))
        verdict.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        note(page, R.string.check_privacy)
        showMeter = {
            if (!Booster.on && meter.running) meter.stop()
            now(meter.now)
            original(meter.original)
            boosted(meter.boosted)
            val text = verdict()
            if (verdict.text.toString() != text) verdict.text = text // Announced only when it changes.
        }
        updates += { showMeter() }
    }

    private fun toggleMeter() {
        when {
            meter.running -> meter.stop()
            !Booster.on || Booster.sound.boost < 3 -> toast(R.string.check_needs_boost)
            Booster.output != Output.SPEAKER -> toast(R.string.check_needs_speaker)
            audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0 -> toast(R.string.check_needs_volume)
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ->
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), ASK_MICROPHONE)
            else -> meter.start()
        }
        show()
    }

    private fun verdict(): String {
        val before = meter.original
        val after = meter.boosted
        if (meter.failed) return say(R.string.check_failed)
        if (meter.comparing) return say(R.string.check_comparing)
        if (before == null || after == null) return say(R.string.check_idle)
        if ((meter.room ?: 0f) < Meter.SILENCE) return say(R.string.check_silent)
        if (meter.tooNoisy) return say(R.string.check_noisy)
        val gain = after - before
        val set = Booster.sound.boost
        val result = say(R.string.check_result, say(R.string.db, gain), say(R.string.db, set))
        return result + "\n" + say(
            when {
                gain >= set / 2 -> R.string.check_works
                gain >= 1.5f -> R.string.check_partly
                Booster.activeEngine == Engine.LOUDNESS -> R.string.check_switch
                else -> R.string.check_nothing
            }
        )
    }

    private fun addSettings() {
        fun card(key: String, title: Int, icon: Int, about: Int) = group(R.id.page_settings, key, title, icon) { say(about) }

        val boosting = card("boost", R.string.group_boost, R.drawable.ic_boost, R.string.group_boost_about)
        whenOpen(boosting) {
            choice(boosting, R.string.max_boost, MAX_BOOSTS, { Booster.maxBoost }, { Booster.changeSettings(maxBoost = it) }, format = ::db)
            choice(boosting, R.string.bass_intensity, BASS_LEVELS, { Booster.bassDb }, { Booster.changeSettings(bassDb = it) }, format = ::db)
            toggle(boosting, R.string.loud_ask, { !Booster.loudAllowed }) { Booster.allowLoud(!it) }
            choice(
                boosting, R.string.engine, Engine.entries.indices.toList(),
                { Booster.engine.ordinal }, { Booster.changeSettings(engine = Engine.entries[it]) },
            ) { say(Engine.entries[it].label) }
            val engineNote = note(boosting, R.string.engine_hint)
            update(boosting) {
                val hint = say(R.string.engine_hint)
                engineNote.put(Booster.activeEngine?.let {
                    hint + " " + say(R.string.engine_now, say(it.label))
                } ?: hint)
            }
            note(boosting, R.string.outputs_hint)
            button(boosting, { say(R.string.devices) }) { manageDevices() }
            button(boosting, { say(R.string.side_title) }) { open(SideBySideActivity::class.java) }
        }

        // Its heading shows both settings, so they can be found and read without opening it.
        fun timer(minutes: Int) = if (minutes > 0) say(R.string.minutes, minutes) else say(R.string.off)
        val saving = group(R.id.page_settings, "timer", R.string.group_timer, R.drawable.ic_timer) {
            say(R.string.group_timer_about, timer(Booster.timerMinutes), say(if (Booster.memory) R.string.yes_on else R.string.off))
        }
        whenOpen(saving) {
            choice(saving, R.string.timer, TIMERS, { Booster.timerMinutes }, Booster::setTimer, { Booster.on }, ::timer)
            toggle(saving, R.string.memory, { Booster.memory }) { Booster.changeSettings(memory = it) }
            note(saving, R.string.memory_hint)
        }

        val volume = card("volume", R.string.group_volume, R.drawable.ic_volume, R.string.group_volume_about)
        whenOpen(volume) {
            toggle(volume, R.string.manner, { Options.manner }) { Options.manner = it }
            note(volume, R.string.manner_hint)
            choice(volume, R.string.boost_step, BOOST_STEPS, { Options.boostStep }, { Options.boostStep = it }) {
                say(R.string.db, it / 10f)
            }
            choice(volume, R.string.volume_step, VOLUME_STEPS, { Options.volumeStep }, { Options.volumeStep = it }) { it.toString() }
            note(volume, R.string.step_hint)
        }

        val panel = card("panel", R.string.group_panel, R.drawable.ic_panel, R.string.group_panel_about)
        whenOpen(panel) {
            toggle(panel, R.string.floating, { Booster.floating && FloatingButton.allowed(this) }, ::setFloating)
            note(panel, R.string.floating_hint)
            button(panel, { say(R.string.panel_title) }) { open(PanelActivity::class.java) }
            button(panel, { say(R.string.controls_title) }) { open(ControlsActivity::class.java) }
        }

        val look = card("look", R.string.group_look, R.drawable.ic_look, R.string.group_look_about)
        whenOpen(look) {
            choice(look, R.string.language, List(Language.count) { it }, { Language.ALL.indexOf(Language.chosen(this)) }, {
                if (Language.choose(this, Language.ALL[it])) recreate() else show()
            }) { i -> Language.ALL.getOrNull(i)?.ifEmpty { null }?.let(Language::name) ?: say(R.string.system_language) }
            val inPhoneLanguage by lazy { Language.phoneText(this, R.string.phone_language) }
            val phoneLanguage = button(look, { inPhoneLanguage }) {
                if (Language.choose(this, Language.SYSTEM)) recreate() else show()
            }
            update(look) { phoneLanguage.visibility = if (Language.chosen(this) == Language.SYSTEM) View.GONE else View.VISIBLE }
            button(look, { setting(R.string.theme, say(Theme.chosen(this).label)) }) { open(ThemeActivity::class.java) }
            button(look, { say(R.string.customize_eq) }) { openCustomize(Tab.EQUALIZER) }
            button(look, { say(R.string.customize_boost) }) { openCustomize(Tab.BOOST) }
            val strengths = resources.getStringArray(R.array.vibration_levels)
            choice(look, R.string.vibration, strengths.indices.toList(), { Booster.vibration }, {
                Booster.changeSettings(vibration = it)
                Vibes.turned(this, 1f) // To try it.
            }) { strengths[it] }
            button(look, { say(R.string.vibe_title) }) { open(VibrationActivity::class.java) }
        }

        val tools = card("tools", R.string.group_tools, R.drawable.ic_apps, R.string.group_tools_about)
        whenOpen(tools) {
            button(tools, { say(R.string.together_title) }) { open(TogetherActivity::class.java) }
            button(tools, { say(R.string.apps_title) }) { open(AppsActivity::class.java) }
            button(tools, { say(R.string.voice_title) }) { open(VoiceActivity::class.java) }
            button(tools, { say(R.string.backup_save) }) { pickFile(Intent.ACTION_CREATE_DOCUMENT, "application/json", BACKUP) }
            button(tools, { say(R.string.backup_restore) }) { pickFile(Intent.ACTION_OPEN_DOCUMENT, "*/*", RESTORE) }
        }

        val help = card("help", R.string.group_help, R.drawable.ic_help, R.string.group_help_about)
        whenOpen(help) {
            button(help, { say(R.string.report) }) { report() }
            button(help, { say(R.string.tips) }) { phoneTips() }
            button(help, { say(R.string.faq) }) { message(R.string.faq, pairs(questions())) }
            button(help, { say(R.string.permissions) }) { message(R.string.permissions, permissionList()) }
            button(help, { say(R.string.source) }) { openSource() }
            button(help, { say(R.string.license) }) {
                message(R.string.license, resources.openRawResource(R.raw.license).bufferedReader().use { it.readText() })
            }
        }

        button(R.id.page_settings, { say(R.string.reset_app) }) {
            AlertDialog.Builder(this)
                .setTitle(R.string.reset_app)
                .setMessage(say(R.string.reset_message))
                .setPositiveButton(R.string.reset_now) { _, _ -> Reset.now(this) }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    /** Phone makers add sound processing and battery limits that apps can neither see nor change. */
    private fun phoneTips(
        vararg tips: Int? = arrayOf(makerTip(Build.MANUFACTURER, Build.BRAND), R.string.tip_other_apps, R.string.tip_battery, R.string.tip_bluetooth),
    ) {
        val text = tips.filterNotNull().joinToString("\n\n") { say(it) }
        val page = KeptAlive.makerPage(this)
        AlertDialog.Builder(this)
            .setTitle(R.string.tips)
            .setMessage(text)
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.app_settings) { _, _ -> KeptAlive.open(this, null) }
            .apply { if (page != null) setNegativeButton(R.string.background_start) { _, _ -> KeptAlive.open(this@MainActivity, page) } }
            .show()
    }

    private fun openSource() {
        val project = say(R.string.github_project)
        if (project.isEmpty()) return message(R.string.source, say(R.string.source_unpublished))
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/$project")))
        } catch (e: ActivityNotFoundException) {
            message(R.string.source, "https://github.com/$project")
        }
    }

    /** Read from the installed app, so nothing it can ask for is ever left out. */
    private fun permissionList(): CharSequence {
        val asked = packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
        val reasons = mapOf(
            Manifest.permission.MODIFY_AUDIO_SETTINGS to R.string.why_audio,
            Manifest.permission.FOREGROUND_SERVICE to R.string.why_service,
            Manifest.permission.FOREGROUND_SERVICE_SPECIAL_USE to R.string.why_service,
            Manifest.permission.POST_NOTIFICATIONS to R.string.why_notifications,
            Manifest.permission.SYSTEM_ALERT_WINDOW to R.string.why_overlay,
            Manifest.permission.RECORD_AUDIO to R.string.why_microphone,
            Manifest.permission.ACCESS_NOTIFICATION_POLICY to R.string.why_dnd,
            Manifest.permission.PACKAGE_USAGE_STATS to R.string.why_usage,
            Manifest.permission.VIBRATE to R.string.why_vibrate,
            "moe.shizuku.manager.permission.API_V23" to R.string.why_shizuku,
            Manifest.permission.DUMP to R.string.why_dump,
        )
        val list = asked.flatMap { listOf(it.substringAfterLast('.'), say(reasons[it] ?: R.string.why_unknown)) }
        return pairs(list).append(say(R.string.no_internet))
    }

    /** Alternating headings and texts, with the headings in bold. */
    private fun pairs(texts: List<String>) = SpannableStringBuilder().apply {
        texts.chunked(2).forEach { (heading, text) ->
            append(heading, StyleSpan(Typeface.BOLD), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append("\n").append(text).append("\n\n")
        }
    }

    // Spectrum

    private fun showSpectrum() {
        val on = Booster.spectrum && canListen()
        spectrum.visibility = if (on) View.VISIBLE else View.GONE
        if (!on || !started || tab != R.id.tab_boost) return spectrum.stop()
        if (!spectrum.start()) {
            toast(R.string.spectrum_failed)
            Booster.changeSettings(spectrum = false)
        }
    }

    private fun setFloating(show: Boolean) {
        if (!show || FloatingButton.allowed(this)) return Booster.changeSettings(floating = show)
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            waitingForOverlay = true
            toast(R.string.floating_permission)
        } catch (e: ActivityNotFoundException) { // Some low-memory phones don't have it.
            toast(R.string.floating_unavailable)
            show()
        }
    }

    // Equalizer

    private fun setEq(eq: List<Float>) = set(Booster.sound.copy(eq = eq))

    private fun selectBand(by: Int) {
        eqView.selected = (eqView.selected + by).coerceIn(eqView.gains.indices)
        show()
    }

    private fun nudgeBand(by: Float) {
        val eq = shownEq().toMutableList()
        eq[eqView.selected] = (eq[eqView.selected] + by).coerceIn(eqView.bands.minDb, eqView.bands.maxDb)
        setEq(eq)
    }

    private fun typeGain() {
        val band = eqView.selected
        val field = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            setText(short(shownEq()[band]))
            selectAll()
        }
        ask(R.string.type_gain, field) {
            val db = field.text.toString().replace(',', '.').toFloatOrNull() ?: return@ask
            if (db.isFinite()) setEq(shownEq().toMutableList().also { it[band] = db.coerceIn(eqView.bands.minDb, eqView.bands.maxDb) })
        }
    }

    /** Stays open, so that presets can be tried one after another. */
    private fun choosePreset() {
        val sheet = Dialog(this)
        val list = layoutInflater.inflate(R.layout.presets, null)
        val rows = list.findViewById<LinearLayout>(R.id.preset_list)
        val buttons = mutableListOf<Pair<Button, List<Float>>>()
        for (pair in presets().chunked(2)) {
            val row = LinearLayout(this).apply { isBaselineAligned = false }
            rows.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (8 * resources.displayMetrics.density).toInt()
            })
            for ((name, curve) in pair) row.addView((layoutInflater.inflate(R.layout.theme_button, row, false) as Button).apply {
                text = name
                buttons += this to curve
                setOnClickListener { set(Booster.sound.copy(eq = curve, eqOn = true)) }
            })
            if (pair.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        }
        val mark = {
            val now = shownEq()
            var found = false // Two presets can have the same curve.
            for ((button, curve) in buttons) {
                button.isSelected = !found && curve == now
                found = found || button.isSelected
            }
        }
        mark()
        Booster.listeners += mark
        list.findViewById<View>(R.id.preset_save).setOnClickListener {
            sheet.dismiss()
            savePreset()
        }
        list.findViewById<View>(R.id.preset_close).setOnClickListener { sheet.dismiss() }
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE)
        sheet.setContentView(list)
        sheet.setOnDismissListener { Booster.listeners -= mark }
        presetSheet = sheet
        sheet.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setWindowAnimations(R.style.SheetMotion)
            val screen = resources.displayMetrics
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, screen.heightPixels * 3 / 4)
        }
        sheet.show()
        buttons.firstOrNull { it.first.isSelected }?.let { (button, _) ->
            button.post { list.findViewById<View>(R.id.preset_scroll).scrollTo(0, (button.parent as View).top) }
        }
    }

    private var presetSheet: Dialog? = null

    private fun manageCurves(bands: EqBands) {
        val names = Booster.savedCurves.keys.toList()
        if (names.isEmpty()) return toast(R.string.no_saved)
        AlertDialog.Builder(this)
            .setTitle(R.string.manage)
            .setItems(names.toTypedArray()) { _, i -> manageCurve(names[i], bands) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun manageCurve(name: String, bands: EqBands) {
        val curve = Booster.savedCurves[name] ?: return
        val actions = mapOf(
            R.string.use_preset to { Eq.adapt(curve, bands).let { if (it.isEmpty()) toast(R.string.wrong_bands) else setEq(it) } },
            R.string.replace_preset to { Booster.savedCurves += name to shownEq() },
            R.string.rename to { renameCurve(name, curve) },
            R.string.delete to { Booster.savedCurves -= name },
        )
        AlertDialog.Builder(this)
            .setTitle(name)
            .setItems(actions.keys.map { say(it) }.toTypedArray()) { _, i -> actions.values.elementAt(i)() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun renameCurve(old: String, curve: List<Float>) = askName(R.string.rename, null, old) { new ->
        if (new != old && new in Booster.savedCurves) toast(R.string.name_taken)
        else Booster.savedCurves = Booster.savedCurves - old + (new to curve)
    }

    // Preset files

    private fun pickFile(action: String, type: String, code: Int) {
        val intent = Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType(type)
        if (code == EXPORT) intent.putExtra(Intent.EXTRA_TITLE, "downbooster-presets.json")
        if (code == BACKUP) intent.putExtra(Intent.EXTRA_TITLE, "downbooster-settings.json")
        try {
            startActivityForResult(intent, code)
        } catch (e: ActivityNotFoundException) {
            toast(R.string.file_failed)
        }
    }

    private fun exportTo(file: Uri, bands: EqBands) {
        val text = Eq.toFile(Booster.savedCurves.mapValues { Eq.adapt(it.value, bands) }.filterValues { it.isNotEmpty() }, bands)
        withFile({ write(file, text) }) { toast(R.string.exported) }
    }

    private fun write(file: Uri, text: String) =
        (contentResolver.openOutputStream(file, "wt") ?: throw IOException("No stream")).use { it.write(text.toByteArray()) }

    private fun read(file: Uri): String {
        val bytes = (contentResolver.openInputStream(file) ?: throw IOException("No stream")).use { input ->
            val buffer = ByteArray(MAX_FILE + 1)
            var size = 0
            while (size < buffer.size) {
                val count = input.read(buffer, size, buffer.size - size)
                if (count < 0) break
                size += count
            }
            if (size > MAX_FILE) throw IOException("Too large")
            buffer.copyOf(size)
        }
        return bytes.decodeToString()
    }

    private fun saveBackup(file: Uri) = withFile({ write(file, Backup.make(applicationContext)) }) { toast(R.string.backup_saved) }

    private fun restoreBackup(file: Uri) = withFile({ Backup.read(read(file)) }) { files ->
        if (isFinishing || isDestroyed) return@withFile
        AlertDialog.Builder(this)
            .setTitle(R.string.backup_restore)
            .setMessage(say(R.string.backup_warning))
            .setPositiveButton(R.string.backup_replace) { _, _ -> Backup.restore(this, files) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Lists the devices with a sound of their own; tapping one offers to forget it. */
    private fun manageDevices() {
        val places = Booster.savedDevices
        if (places.isEmpty()) return message(R.string.devices, say(R.string.devices_none))
        val names = places.map { it.substringAfter(':') }
        AlertDialog.Builder(this)
            .setTitle(R.string.devices)
            .setItems(names.toTypedArray()) { _, i ->
                AlertDialog.Builder(this)
                    .setTitle(names[i])
                    .setMessage(say(R.string.device_forget))
                    .setPositiveButton(R.string.delete) { _, _ -> Booster.forgetDevice(places[i]) }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun importFrom(file: Uri, bands: EqBands) = withFile({ Eq.fromFile(read(file), bands) }) { curves ->
        val all = Booster.savedCurves.toMutableMap()
        for ((name, curve) in curves) {
            // Never overwrite a different preset of the same name.
            val free = generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name ($it)" }
                .first { it !in all || all[it] == curve }
            all[free] = curve
        }
        Booster.savedCurves = all
        Toast.makeText(this, say(R.string.imported, curves.size), Toast.LENGTH_LONG).show()
    }

    // Display

    override fun show() {
        if (Options.tabs.none { it.button == tab }) openTab(Options.tabs.first().button) // Hidden just now.
        findViewById<TextView>(R.id.problems).apply {
            put(BoosterService.problemText(this@MainActivity))
            visibility = if (Booster.problems.isEmpty()) View.GONE else View.VISIBLE
        }
        val other = Booster.otherEqualizer
        findViewById<View>(R.id.other_eq).visibility = if (other == null) View.GONE else View.VISIBLE
        if (other != null) {
            val name = Apps.name(this, other)
            findViewById<TextView>(R.id.other_eq_text).text = say(R.string.other_eq, name)
            findViewById<Button>(R.id.other_eq_open).text = say(R.string.open_app, name)
        }
        showSpectrum()
        super.show()
    }

    companion object {
        private const val ASK_MICROPHONE = 1
        private const val EXPORT = 3
        private const val IMPORT = 4
        private const val BACKUP = 5
        private const val RESTORE = 6
        private const val MAX_FILE = 1_000_000
        private val BOOST_STEPS = listOf(5, 10, 20, 30, 50)
        private val VOLUME_STEPS = listOf(1, 2, 3, 5)
        private val TIMERS = listOf(0, 15, 30, 45, 60, 90)
        private val BASS_LEVELS = listOf(6, 12, 18, 24)
    }
}

/** Sound features that a phone maker is known to add, or null. */
private fun makerTip(vararg names: String): Int? {
    fun made(vararg makers: String) = names.any { it.lowercase() in makers }
    return when {
        made("samsung") -> R.string.tip_samsung
        made("xiaomi", "redmi", "poco") -> R.string.tip_xiaomi
        made("oneplus", "oppo", "realme") -> R.string.tip_oppo
        made("huawei", "honor") -> R.string.tip_huawei
        made("sony") -> R.string.tip_sony
        made("google", "android") -> null // Android as Google makes it.
        else -> R.string.tip_dolby // Motorola, vivo, Tecno, ZTE and most others add something like it.
    }
}
