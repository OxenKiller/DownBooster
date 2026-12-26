// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.Manifest
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewStub
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.IOException

open class MainActivity : ExtrasPage() {

    private val spectrum by lazy { findViewById<SpectrumView>(R.id.spectrum) }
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
        val before = savedInstanceState?.getString("tab")?.let { name -> Tab.entries.find { it.name == name } }
        if (savedInstanceState?.getBoolean("visiting") == true) visited = before
        waitingForOverlay = savedInstanceState?.getBoolean("waitingForOverlay") == true
        openTab((before ?: Looks.firstTab?.takeIf { it in wantedTabs } ?: wantedTabs.first()).button)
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
        val open = Tab.entries.find { it.button == tab }
        out.putString("tab", open?.name) // Not its id, which another version of the app can give to something else.
        out.putBoolean("visiting", open == visited)
        out.putBoolean("waitingForOverlay", waitingForOverlay)
    }

    override fun onStart() {
        super.onStart()
        if (waitingForOverlay) {
            waitingForOverlay = false
            if (FloatingButton.allowed(this)) Booster.changeSettings(floating = true)
        }
        handler.postDelayed(tellLater, 300) // Looking for something to tell is slow, so the page comes first.
    }

    private val inCar = Rules.inCar
    private var lastPlace: String? = null

    /** After something in the car or a new device was connected. */
    private fun showDevice() {
        if (!started) return
        if (inCar != Rules.inCar) return recreate() // The controls get larger, or normal again.
        if (Booster.place == lastPlace) return
        lastPlace = Booster.place
        handler.removeCallbacks(askLaterAboutDevice)
        handler.postDelayed(askLaterAboutDevice, DEVICE_SETTLES_MS)
    }

    private val askLaterAboutDevice = Runnable {
        if (started && !asking && !simple && !SafeStart.active) NewDevice.next()?.let(::askAboutDevice)
    }

    private val tellLater = Runnable {
        when {
            asking -> Unit
            KeptAlive.shouldTell() || KeptAlive.shouldWarn(this) -> phoneTips(R.string.tip_battery, makerTip(Build.MANUFACTURER, Build.BRAND))
            else -> tellNews()
        }
    }

    override fun onResume() {
        super.onResume()
        Booster.lookForOthers() // Perhaps it was switched off just now.
    }

    override fun onStop() {
        handler.removeCallbacks(askLater)
        handler.removeCallbacks(tellLater)
        handler.removeCallbacks(askLaterAboutDevice)
        lastPlace = null
        meter.stop()
        noise.stop()
        if (comparing) Booster.compare(false) // Don't leave the boost silently bypassed.
        comparing = false
        super.onStop()
        spectrum.stop()
    }

    override fun onDestroy() {
        presetSheet?.dismiss()
        presetDialogs.close()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        if (results.isEmpty()) return // The question was interrupted, not answered.
        val granted = results[0] == PackageManager.PERMISSION_GRANTED
        when (code) {
            ASK_MICROPHONE -> if (granted) meter.start() else toast(R.string.check_no_permission)
            ASK_FOR_NOISE -> if (granted) noise.listen() else toast(R.string.why_microphone)
        }
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val file = data?.data ?: return
        if (result != RESULT_OK) return
        if (backupFile(code, file)) return
        val bands = Booster.eqBands ?: return
        when (code) {
            EXPORT -> exportTo(file, bands)
            IMPORT -> importFrom(file, bands)
        }
    }

    override val playerFits get() = !simple && (tab == R.id.tab_boost || tab == R.id.tab_eq) && resources.configuration.screenHeightDp >= 480

    /** A page that is hidden from the row of tabs, or missing in simple mode, but was asked for in another way. */
    private var visited: Tab? = null

    override fun openTest() {
        visited = Tab.CHECK
        openTab(R.id.tab_check)
    }

    override fun openTab(id: Int) {
        if (id != R.id.tab_check && meter.running) meter.stop()
        if (id != tab) findViewById<View>(R.id.scroll).scrollTo(0, 0)
        tab = id
        if (visited?.button != id) visited = null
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
        boost.onRelease = ::released
        boostDial.onTurn = {
            setBoost(it / 2f, dragging = true)
        }
        boostDial.onRelease = ::released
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

        addMute()
        addSections { choosePreset() }
        updates += {
            val volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            val full = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            for (id in QuickButtons.IDS) findViewById<View>(id)?.isSelected = loudnessIs(QuickButtons.percent(id), volume, full)
        }
        findViewById<Button>(R.id.customize).run { // Only shown in simple mode.
            text = say(R.string.simple_leave)
            setOnClickListener { Options.simple = false }
        }
    }

    /** A big button to silence the party at once. */
    private fun addMute() {
        val mute = button(R.id.section_knob, { say(R.string.quick_mute) }) { QuickAction.MUTE.run(this) }
        mute.minimumHeight = (MUTE_HEIGHT * resources.displayMetrics.density).toInt()
        updates += {
            mute.visibility = if (Scenes.party) View.VISIBLE else View.GONE
            val muted = audio.isStreamMute(AudioManager.STREAM_MUSIC)
            mute.isSelected = muted
            if (Build.VERSION.SDK_INT >= 30) mute.stateDescription = if (muted) say(R.string.yes_on) else null
        }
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
        if (RuleGuard.stops(this, db)) return
        if (db <= Booster.WARN_ABOVE_DB || Booster.loudAllowed || warning?.isShowing == true) return
        warning = Ask(this)
            .setTitle(R.string.loud_title)
            .setMessage(say(R.string.loud_warning))
            .setPositiveButton(R.string.loud_accept) { _, _ ->
                Booster.allowLoud()
                if (!dragging) set(Booster.sound.copy(boost = db)) // Otherwise drag again to choose.
            }
            .setNegativeButton(R.string.loud_decline, null)
            .showHere()
    }

    /**
     * Android can accept an effect yet ignore it, and only a listener can tell. So ask once in
     * automatic mode, and again after switching method.
     */
    private fun released() {
        askIfAudible()
        surprise()
    }

    private fun askIfAudible() {
        if (Booster.perApp) return // Silence may simply mean that this app isn't boosted.
        val first = Booster.engine == Engine.AUTO && !Booster.methodConfirmed && Booster.sound.boost >= 6
        val again = Booster.askAgain && Booster.sound.boost >= secondTry()
        if ((!first && !again) || !audio.isMusicActive || !Booster.on || warning?.isShowing == true) return
        warning = Ask(this)
            .setTitle(R.string.audible_title)
            .setMessage(say(R.string.audible_message))
            .setPositiveButton(R.string.audible_yes) { _, _ ->
                Booster.confirmMethod()
                Safety.methodWorks()
                toast(R.string.thanks)
            }
            .setNegativeButton(R.string.audible_no) { _, _ ->
                if (!again && Booster.activeEngine == Engine.DYNAMICS) switchMethod() else offerReport()
            }
            .showHere()
    }

    private fun switchMethod() {
        Booster.changeSettings(engine = Engine.LOUDNESS)
        Booster.askAgain = true
        val db = say(R.string.db, secondTry())
        warning = Ask(this)
            .setTitle(R.string.method_switched)
            .setMessage(say(R.string.method_switched_message, db))
            .setPositiveButton(say(R.string.set_boost, db)) { _, _ ->
                set(Booster.sound.copy(boost = secondTry()))
                handler.postDelayed(askLater, 3000) // Time to listen first.
            }
            .setNegativeButton(R.string.do_it_myself, null)
            .showHere()
    }

    private fun secondTry() = minOf(9f, Booster.maxBoost.toFloat())

    private fun offerReport() {
        Booster.confirmMethod() // Asked enough; the report stays available in Settings.
        warning = Ask(this)
            .setTitle(R.string.sorry)
            .setMessage(say(R.string.sorry_message))
            .setPositiveButton(R.string.report) { _, _ -> report() }
            .setNegativeButton(R.string.not_now, null)
            .showHere()
    }

    /** Shows exactly what would be shared before anything leaves the app. */
    private fun report() {
        val text = Report.text(this, if (meter.original != null) verdict() else "")
        val issue = Report.issue(this)
        Ask(this)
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
            .showHere()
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
        eqView.onDraw = ::setEq
        click(R.id.band_previous) { selectBand(-1) }
        click(R.id.band_next) { selectBand(+1) }
        click(R.id.band_down) { nudgeBand(-1) }
        click(R.id.band_up) { nudgeBand(+1) }
        click(R.id.band) { typeGain() }
        click(R.id.eq_presets) { choosePreset() }
        click(R.id.eq_save) { savePreset() }

        val more = group(R.id.eq_more, "eqMore", R.string.group_eq_more, R.drawable.ic_saved) { say(R.string.group_eq_more_about) }
        whenOpen(more) { addMore(more) }
    }

    private fun addMore(more: Int) {
        val some = Booster.eqBands != null
        if (some) {
            button(more, { say(R.string.curve_tools) }) { openTools() }
            correctionButton(more)
        }
        balance(more)
        Matched.attach(button(more, { say(R.string.matched) }) {})
        note(more, R.string.matched_hint)
        bandCount(more)
        note(more, R.string.eq_bands_hint)
        if (!some) return
        button(more, { say(R.string.manage) }) { if (Booster.savedCurves.isEmpty()) toast(R.string.no_saved) else choosePreset(ownOnly = true) }
        button(more, { say(R.string.import_file) }) { pickFile(Intent.ACTION_OPEN_DOCUMENT, "*/*", IMPORT) }
        note(more, R.string.preset_import_hint)
        button(more, { say(R.string.export_file) }) {
            if (Booster.savedCurves.isEmpty()) toast(R.string.no_saved)
            else {
                Presets.toExport = emptySet()
                exportPresets()
            }
        }
        button(more, { say(R.string.copy) }) {
            clipboard().setPrimaryClip(ClipData.newPlainText("GraphicEQ", Eq.format(shownEq(), eqView.bands)))
            toast(R.string.copied)
        }
        button(more, { say(R.string.paste) }) {
            val text = clipboard().primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text // Never opens a copied file or link.
            if (!pasteFilters(text?.toString().orEmpty())) Eq.parse(text?.toString().orEmpty(), eqView.bands)?.let(::setEq) ?: toast(R.string.paste_failed)
        }
        note(more, R.string.paste_hint)
    }

    private fun openCustomize(tab: Tab) =
        startActivity(Intent(this, CustomizeActivity::class.java).putExtra(CustomizeActivity.TAB, tab.name))

    private fun savePreset() {
        Booster.eqBands?.let { saveCurve(shownEq(), it) }
    }

    override fun saveCurve(eq: List<Float>, bands: EqBands) = presetDialogs.save(eq, bands)

    private fun addCheck() {
        val page = R.id.page_check
        note(page, R.string.check_hint)
        button(page, { say(if (meter.running) R.string.stop else R.string.check_start) }) { toggleMeter() }
        val levels = LinearLayout(this).apply { id = View.generateViewId(); orientation = LinearLayout.VERTICAL }
        findViewById<ViewGroup>(page).addView(levels)
        val now = level(levels.id, R.string.check_now)
        val original = level(levels.id, R.string.check_original)
        val boosted = level(levels.id, R.string.check_boosted)
        val verdict = note(page, R.string.check_idle)
        verdict.textSize = 18f
        verdict.setTextColor(themeColor(R.attr.obText))
        verdict.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        note(page, R.string.check_privacy)
        button(page, { say(R.fraction.tools_title) }) { open(ToolsActivity::class.java) }
        showMeter = {
            if (!Booster.on && meter.running) meter.stop()
            levels.visibility = if (meter.running || meter.original != null) View.VISIBLE else View.GONE
            now(meter.now)
            original(meter.original)
            boosted(meter.boosted)
            findViewById<View>(page).keepScreenOn = meter.running
            val text = verdict()
            if (verdict.text.toString() != text) verdict.text = text // Announced only when it changes.
        }
        updates += { showMeter() }
    }

    private val noise by lazy { Surroundings(this) { set(it) } }

    override fun measureNoise() {
        if (canListen()) noise.listen() else requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), ASK_FOR_NOISE)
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
        val set = meter.boost
        if (meter.justDone && gain >= set / 2) Safety.methodWorks() // Later the method may be another one.
        val result = say(R.string.check_result, say(R.string.db, gain), say(R.string.db, set))
        return result + "\n" + say(
            when {
                gain >= set / 2 -> R.string.check_works
                gain >= 1.5f -> R.string.check_partly
                meter.method == Engine.LOUDNESS -> R.string.check_switch
                else -> R.string.check_nothing
            }
        )
    }

    private fun addSettings() {
        fun card(key: String, title: Int, icon: Int, about: Int) = group(R.id.page_settings, key, title, icon) { say(about) }

        // What people look for most comes first.
        addSafetyTop(R.id.page_settings)
        val boosting = card("boost", R.string.group_boost, R.drawable.ic_boost, R.string.group_boost_about)
        whenOpen(boosting) {
            val most = choice(boosting, R.string.max_boost, MAX_BOOSTS, { Booster.maxBoost }, { Booster.changeSettings(maxBoost = it) }, format = ::db)
            // Usually it is on the Boost page.
            update(boosting) { most.visibility = if (Section.MAX in wantedSections && !searching) View.GONE else View.VISIBLE }
            choice(boosting, R.string.bass_intensity, BASS_LEVELS, { Booster.bassDb }, { Booster.changeSettings(bassDb = it) }, format = ::db)
            toggle(boosting, R.string.loud_ask, { !Booster.loudAllowed }) { Booster.allowLoud(!it) }
            button(boosting, { say(R.fraction.devices) }) { RuleGuard.ask(this) { open(RuleDevicesActivity::class.java) } }
            button(boosting, { say(R.fraction.side_title) }) { open(SideBySideActivity::class.java) }
            note(boosting, R.string.outputs_hint)
            choice(
                boosting, R.string.engine, Engine.entries.indices.toList(),
                { Booster.engine.ordinal }, { Booster.changeSettings(engine = Engine.entries[it]) },
            ) { say(Engine.entries[it].label) }
            val engineNote = status(boosting, R.string.engine_hint)
            update(boosting) {
                val hint = say(if (Booster.engine == Engine.BOTH) R.string.engine_both_hint else R.string.engine_hint)
                engineNote.put(Booster.activeEngine?.let {
                    hint + " " + say(R.string.engine_now, say(if (Booster.sharing) Engine.BOTH.label else it.label))
                } ?: hint)
            }
        }

        val volume = card("volume", R.string.volume, R.drawable.ic_volume, R.string.group_volume_about)
        whenOpen(volume) {
            toggle(volume, R.string.manner, { Options.manner }) { Options.manner = it }
            note(volume, R.string.manner_hint)
            choice(volume, R.string.boost_step, BOOST_STEPS, { Options.boostStep }, { Options.boostStep = it }) {
                say(R.string.db, it / 10f)
            }
            choice(volume, R.string.volume_step, VOLUME_STEPS, { Options.volumeStep }, { Options.volumeStep = it }) { it.toString() }
            note(volume, R.string.step_hint)
        }

        // Its heading shows both settings, so they can be found and read without opening it.
        fun timer(minutes: Int) = if (minutes > 0) say(R.string.minutes, minutes) else say(R.fraction.off)
        val saving = group(R.id.page_settings, "timer", R.string.group_timer, R.drawable.ic_timer) {
            say(R.string.group_timer_about, timer(Booster.timerMinutes), say(if (Booster.memory) R.string.yes_on else R.fraction.off))
        }
        whenOpen(saving) {
            choice(saving, R.string.timer, TIMERS, { Booster.timerMinutes }, Booster::setTimer, { Booster.on }, ::timer)
            toggle(saving, R.string.timer_song, { Options.timerSong && SongEnd.allowed(this) }, ::letSongFinish)
            note(saving, R.string.timer_song_hint)
            toggle(saving, R.string.memory, { Booster.memory }) { Booster.changeSettings(memory = it) }
            note(saving, R.string.memory_hint)
        }

        addHearing(R.id.page_settings)

        val tools = card("tools", R.string.group_tools, R.drawable.ic_apps, R.string.group_tools_about)
        whenOpen(tools) {
            button(tools, { say(R.fraction.apps_title) }) { open(AppsActivity::class.java) }
            button(tools, { say(R.fraction.together_title) }) { open(TogetherActivity::class.java) }
            button(tools, { say(R.fraction.rules_title) }) { RuleGuard.ask(this) { open(ScenesActivity::class.java) } }
            button(tools, { say(R.fraction.voice_title) }) { open(VoiceActivity::class.java) }
            // Usually they are on the Test page.
            val sounds = button(tools, { say(R.fraction.tools_title) }) { open(ToolsActivity::class.java) }
            update(tools) { sounds.visibility = if (Tab.CHECK in wantedTabs && !searching) View.GONE else View.VISIBLE }
        }

        val panel = card("panel", R.string.group_panel, R.drawable.ic_panel, R.string.group_panel_about)
        whenOpen(panel) {
            toggle(panel, R.string.floating, { Booster.floating && FloatingButton.allowed(this) }, ::setFloating)
            note(panel, R.string.floating_hint)
            button(panel, { say(R.fraction.panel_title) }) { open(PanelActivity::class.java) }
            button(panel, { say(R.fraction.controls_title) }) { open(ControlsActivity::class.java) }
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
            button(look, { setting(R.fraction.theme, say(Theme.chosen(this).label)) }) { open(ThemeActivity::class.java) }
            button(look, { say(R.string.customize_boost) }) { openCustomize(Tab.BOOST) }
            button(look, { say(R.string.customize_eq) }) { openCustomize(Tab.EQUALIZER) }
            addNumbers(look)
            val strengths = list(R.array.vibration_levels)
            choice(look, R.string.vibration, strengths.indices.toList(), { Booster.vibration }, {
                Booster.changeSettings(vibration = it)
                Vibes.turned(this, 1f) // To try it.
            }) { strengths[it] }
            button(look, { say(R.fraction.vibe_title) }) { open(VibrationActivity::class.java) }
        }

        addEasier()
        addBackup(R.id.page_settings, ::askReset)

        val help = card("help", R.string.group_help, R.drawable.ic_help, R.string.group_help_about)
        whenOpen(help) {
            addSafetyHelp(help)
            button(help, { say(R.string.tips) }) { phoneTips() }
            button(help, { say(R.string.faq) }) { message(R.string.faq, pairs(questions())) }
            button(help, { say(R.string.report) }) { report() }
            addSafetyAbout(help)
            button(help, { say(R.string.permissions) }) { message(R.string.permissions, permissionList()) }
            button(help, { say(R.string.source) }) { openSource() }
            button(help, { say(R.string.license) }) {
                message(R.string.license, resources.openRawResource(R.raw.license).bufferedReader().use { it.readText() })
            }
        }

        addFun()
    }

    private fun askReset() = RuleGuard.ask(this) {
        Ask(this)
            .setTitle(R.string.reset_app)
            .setMessage(say(R.string.reset_message))
            .setPositiveButton(R.string.reset_now) { _, _ -> Reset.now(this) }
            .setNegativeButton(android.R.string.cancel, null)
            .showHere()
    }

    /** Phone makers add sound processing and battery limits that apps can neither see nor change. */
    private fun phoneTips(
        vararg tips: Int? = arrayOf(makerTip(Build.MANUFACTURER, Build.BRAND), R.string.tip_other_apps, R.string.tip_battery, R.string.tip_bluetooth),
    ) {
        val text = tips.filterNotNull().joinToString("\n\n") { say(it) }
        val page = KeptAlive.makerPage(this)
        Ask(this)
            .setTitle(R.string.tips)
            .setMessage(text)
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.app_settings) { _, _ -> KeptAlive.open(this, null) }
            .apply { if (page != null) setNegativeButton(R.string.background_start) { _, _ -> KeptAlive.open(this@MainActivity, page) } }
            .showHere()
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

    private fun letSongFinish(on: Boolean) {
        Options.timerSong = on
        if (!on || SongEnd.allowed(this)) return
        Ask(this)
            .setTitle(R.string.timer_song)
            .setMessage(say(R.string.song_access_why))
            .setPositiveButton(R.string.go_on) { _, _ -> openSetting(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }
            .setNegativeButton(R.string.not_now) { _, _ -> Options.timerSong = false }
            .setOnCancelListener { Options.timerSong = false }
            .setOnDismissListener { show() } // Puts the switch back.
            .showHere()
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
            Manifest.permission.PACKAGE_USAGE_STATS to R.string.why_usage_places,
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
        val on = Booster.spectrum && canListen() && !Options.calm
        spectrum.visibility = if (on) View.VISIBLE else View.GONE
        if (!on || !started || tab != R.id.tab_boost) return spectrum.stop()
        val pulse = Looks.pulse && !Stillness.wanted()
        val vibrate = Looks.bassVibration
        spectrum.onBeat = if (!pulse && !vibrate) null else { strength ->
            if (pulse) boostDial.pulse(strength)
            if (vibrate) Vibes.beat(this, strength)
        }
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

    private fun typeGain() {
        val band = eqView.selected
        val now = shownEq()
        if (band !in now.indices) return
        if (band in EqOptions.locked(now.size)) return toast(R.string.band_locked)
        val field = EditText(this).apply {
            // Only the keyboard: a full number field drops a comma, and "1,5" would become 15.
            setRawInputType(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED)
            setText(Curves.plain(now[band]))
            selectAll()
        }
        ask(R.string.type_gain, field) {
            val db = Curves.typed(field.text.toString()) ?: return@ask
            val eq = shownEq()
            // Meanwhile another output, with other bands, may be in use.
            if (eq.size == now.size) setEq(eq.toMutableList().also { it[band] = db.coerceIn(eqView.bands.minDb, eqView.bands.maxDb) })
        }
    }

    private fun choosePreset(ownOnly: Boolean = false) {
        val bands = Booster.eqBands ?: return toast(R.fraction.eq_missing)
        presetSheet?.dismiss()
        presetSheet = PresetSheet(this, bands, ::shownEq, ::set, ::exportPresets, ownOnly).also { it.show() }
    }

    private var presetSheet: PresetSheet? = null
    private val presetDialogs by lazy { PresetDialogs(this, ::set) }

    private fun exportPresets() = pickFile(Intent.ACTION_CREATE_DOCUMENT, "application/json", EXPORT)

    // Preset files

    override fun pickFile(action: String, type: String, code: Int) {
        val intent = Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType(type)
        if (code == EXPORT) intent.putExtra(Intent.EXTRA_TITLE, "downbooster-presets.json")
        if (code == SAVE || code == SAVE_LOCKED) intent.putExtra(Intent.EXTRA_TITLE, "downbooster-settings.json")
        try {
            startActivityForResult(intent, code)
        } catch (e: ActivityNotFoundException) {
            toast(R.string.file_failed)
        }
    }

    private fun exportTo(file: Uri, bands: EqBands) {
        val text = PresetText.toFile(Presets.exported(this), bands)
        withFile({ write(file, text) }) { toast(R.string.exported) }
    }

    override fun write(file: Uri, text: String) =
        (contentResolver.openOutputStream(file, "wt") ?: throw IOException("No stream")).use { it.write(text.toByteArray()) }

    override fun read(file: Uri): String {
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

    private fun importFrom(file: Uri, bands: EqBands) =
        withFile({ PresetText.read(read(file), PresetDialogs.fileName(applicationContext, file), bands) }) { found ->
            Toast.makeText(this, say(R.string.imported, Presets.add(found).size), Toast.LENGTH_LONG).show()
        }

    // Display

    override fun show() {
        showDevice()
        if (wantedTabs.none { it.button == tab } && visited?.button != tab) openTab(wantedTabs.first().button) // Hidden just now.
        findViewById<TextView>(R.id.problems).apply {
            put(problemInWords())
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
        showSimple(onBoost = tab == R.id.tab_boost)
    }

    companion object {
        private const val ASK_MICROPHONE = 1
        private const val ASK_FOR_NOISE = 7
        private const val EXPORT = 3
        private const val IMPORT = 4
        private const val MAX_FILE = 1_000_000
        /** Also long enough for news to be told first. */
        private const val DEVICE_SETTLES_MS = 1500L
        private val BOOST_STEPS = listOf(5, 10, 20, 30, 50)
        /** In dp. */
        private const val MUTE_HEIGHT = 96
        private val VOLUME_STEPS = listOf(1, 2, 3, 5)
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
