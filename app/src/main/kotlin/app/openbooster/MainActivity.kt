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
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.IOException

class MainActivity : PageActivity() {

    private val power by lazy { findViewById<Switch>(R.id.power) }
    private val boost by lazy { findViewById<KnobView>(R.id.boost) }
    private val limitNote by lazy { findViewById<View>(R.id.limit_note) }
    private val eqView by lazy { findViewById<EqView>(R.id.eq) }
    private val spectrum by lazy { findViewById<SpectrumView>(R.id.spectrum) }
    /** Percent for each button: up to 100 is media volume, above that is boost. */
    private val quick = mapOf(
        R.id.q0 to 0, R.id.q30 to 30, R.id.q60 to 60, R.id.q100 to 100,
        R.id.q125 to 125, R.id.q150 to 150, R.id.q175 to 175, R.id.q200 to 200,
    )
    private val tabs = mapOf(
        R.id.tab_boost to R.id.page_boost,
        R.id.tab_eq to R.id.page_eq,
        R.id.tab_check to R.id.page_check,
        R.id.tab_settings to R.id.page_settings,
    )
    private var tab = R.id.tab_boost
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

        power.setOnClickListener { if (power.isChecked) set(Booster.sound) else Booster.turnOff() }
        click(R.id.compare) {
            comparing = !Booster.bypassed
            Booster.compare(comparing)
        }
        tabs.keys.forEach { id -> click(id) { openTab(id) } }
        openTab(savedInstanceState?.getInt("tab") ?: tab)

        addBoost()
        addEqualizer()
        addCheck()
        addSettings()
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
        warning?.dismiss()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        val granted = results.firstOrNull() == PackageManager.PERMISSION_GRANTED
        when (code) {
            ASK_MICROPHONE -> if (granted) meter.start() else toast(R.string.check_no_permission)
            ASK_SPECTRUM -> if (granted) Booster.changeSettings(spectrum = true) else {
                toast(R.string.spectrum_no_permission)
                show()
            }
        }
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val file = data?.data ?: return
        val bands = Booster.eqBands ?: return
        if (result != RESULT_OK) return
        when (code) {
            EXPORT -> exportTo(file, bands)
            IMPORT -> importFrom(file, bands)
        }
    }

    private fun openTab(id: Int) {
        if (id != R.id.tab_check && meter.running) meter.stop()
        if (id != tab) findViewById<View>(R.id.scroll).scrollTo(0, 0)
        tab = id
        tabs.forEach { (button, page) ->
            findViewById<View>(page).visibility = if (button == id) View.VISIBLE else View.GONE
            findViewById<Button>(button).apply {
                isSelected = button == id
                setTextColor(themeColor(if (button == id) R.attr.obAccent else R.attr.obText))
            }
        }
        showSpectrum()
    }

    // Pages

    private fun addBoost() {
        boost.onTurn = {
            tick(boost)
            setBoost(it / 2f, dragging = true)
        }
        boost.onRelease = ::askIfAudible
        quick.forEach { (id, percent) -> click(id) { setLoudness(percent) } }
        slider(
            R.id.volume_slot, R.string.media_volume, 0..audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 1,
            { audio.getStreamVolume(AudioManager.STREAM_MUSIC) }, { setVolume(it) }, { Options.volumeStep },
        ) { it.toString() }
        mapOf(
            R.id.previous to KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            R.id.play to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            R.id.next to KeyEvent.KEYCODE_MEDIA_NEXT,
        ).forEach { (id, key) -> click(id) { pressMediaKey(key) } }

        for (section in listOf(Section.RING, Section.NOTIFICATION, Section.ALARM)) {
            val stream = Slot.valueOf(section.name).stream ?: continue
            slider(
                section.view, section.label, audio.getStreamMinVolume(stream)..audio.getStreamMaxVolume(stream), 1,
                { audio.getStreamVolume(stream) }, { setVolume(it, stream) }, { Options.volumeStep },
            ) { it.toString() }
        }
        button(R.id.section_presets, { getString(R.string.section_presets) }) { Booster.eqBands?.let(::choosePreset) }
        bassKnobs(R.id.section_bass)
        updates += ::arrange
        findViewById<View>(R.id.customize).setOnClickListener { open(CustomizeActivity::class.java) }
    }

    private var arranged: List<Section>? = null

    /** Puts the parts of the page in the user's order and leaves out the rest. */
    private fun arrange() {
        val wanted = Options.sections
        if (wanted == arranged) return
        arranged = wanted
        val page = findViewById<ViewGroup>(R.id.page_boost)
        val views = Section.entries.associateWith { sectionViews.getOrPut(it) { page.findViewById(it.view) } }
        views.values.forEach(page::removeView)
        wanted.forEachIndexed { i, section -> page.addView(views.getValue(section), i) }
    }

    /** Kept here because views left out can't be found on the page any more. */
    private val sectionViews = mutableMapOf<Section, View>()

    /** 0 to 100% is the media volume without boost; 200% is full volume with the highest boost. */
    private fun setLoudness(percent: Int) {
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

    private fun setBoost(db: Float, dragging: Boolean) {
        set(Booster.sound.copy(boost = db)) // Stops at the warning level until that is accepted.
        if (db <= Booster.WARN_ABOVE_DB || Booster.loudAllowed || warning?.isShowing == true) return
        warning = AlertDialog.Builder(this)
            .setTitle(R.string.loud_title)
            .setMessage(R.string.loud_warning)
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
            .setMessage(R.string.audible_message)
            .setPositiveButton(R.string.audible_yes) { _, _ ->
                Booster.confirmMethod()
                toast(R.string.thanks)
            }
            .setNegativeButton(R.string.audible_no) { _, _ ->
                if (!again && Booster.activeEngine == Engine.LOUDNESS) switchMethod() else offerReport()
            }
            .show()
    }

    private fun switchMethod() {
        Booster.changeSettings(engine = Engine.DYNAMICS)
        Booster.askAgain = true
        val db = getString(R.string.db, secondTry())
        warning = AlertDialog.Builder(this)
            .setTitle(R.string.method_switched)
            .setMessage(getString(R.string.method_switched_message, db))
            .setPositiveButton(getString(R.string.set_boost, db)) { _, _ ->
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
            .setMessage(R.string.sorry_message)
            .setPositiveButton(R.string.report) { _, _ -> report() }
            .setNegativeButton(R.string.not_now, null)
            .show()
    }

    /** Shows exactly what would be shared before anything leaves the app. */
    private fun report() {
        val text = Report.text(this, if (meter.original != null) verdict() else "")
        val issue = Report.issue(this, text)
        AlertDialog.Builder(this)
            .setTitle(R.string.report)
            .setMessage(getString(if (issue != null) R.string.report_public else R.string.report_copy_only) + "\n\n" + text)
            .setNeutralButton(R.string.copy_report) { _, _ -> copy(text) }
            .setNegativeButton(android.R.string.cancel, null)
            .apply {
                if (issue != null) setPositiveButton(R.string.open_github) { _, _ ->
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, issue))
                    } catch (e: ActivityNotFoundException) {
                        copy(text)
                    }
                }
            }
            .show()
    }

    private fun copy(text: String) {
        clipboard().setPrimaryClip(ClipData.newPlainText("Open Booster report", text))
        toast(R.string.report_copied)
    }

    private fun addEqualizer() {
        val bands = Booster.eqBands
        findViewById<View>(R.id.eq_group).visibility = if (bands != null) View.VISIBLE else View.GONE
        findViewById<View>(R.id.eq_missing).visibility = if (bands == null) View.VISIBLE else View.GONE
        if (bands != null) {
            eqView.onDraw = ::setEq
            click(R.id.band_previous) { selectBand(-1) }
            click(R.id.band_next) { selectBand(+1) }
            click(R.id.band_down) { nudgeBand(-0.5f) }
            click(R.id.band_up) { nudgeBand(+0.5f) }
            click(R.id.band) { typeGain() }
            click(R.id.eq_presets) { Booster.eqBands?.let(::choosePreset) }
            click(R.id.eq_save) { askName(R.string.save, R.string.save_hint) { Booster.savedCurves += it to shownEq() } }
            click(R.id.eq_manage) { Booster.eqBands?.let(::manageCurves) }
            click(R.id.eq_import) { pickFile(Intent.ACTION_OPEN_DOCUMENT, "*/*", IMPORT) }
            click(R.id.eq_export) {
                if (Booster.savedCurves.isEmpty()) toast(R.string.no_saved)
                else pickFile(Intent.ACTION_CREATE_DOCUMENT, "application/json", EXPORT)
            }
            click(R.id.eq_copy) {
                clipboard().setPrimaryClip(ClipData.newPlainText("GraphicEQ", Eq.format(shownEq(), eqView.bands)))
                toast(R.string.copied)
            }
            click(R.id.eq_paste) {
                val text = clipboard().primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)
                Eq.parse(text?.toString().orEmpty(), eqView.bands)?.let(::setEq) ?: toast(R.string.paste_failed)
            }
            updates += { showEqualizer() }
        }
        choice(R.id.eq_bands_slot, R.string.eq_bands, Eq.COUNTS + 0, { Options.bands }, Booster::chooseBands) {
            if (it > 0) it.toString() else getString(R.string.eq_bands_phone, Effects.bands?.hz?.size ?: 0)
        }
        note(R.id.eq_bands_slot, R.string.eq_bands_hint)
        val group = findViewById<View>(R.id.eq_group)
        val switch = findViewById<Switch>(R.id.eq_on)
        switch.isSaveEnabled = false
        switch.setOnClickListener { set(Booster.sound.copy(eqOn = switch.isChecked)) }
        updates += {
            switch.isChecked = Booster.sound.eqOn
            enable(group, Booster.sound.eqOn)
            group.alpha = if (Booster.sound.eqOn) 1f else 0.4f
        }

        bassKnobs(R.id.page_eq)
        note(R.id.page_eq, R.string.headphone_hint)
    }

    /** Bass, sub-bass and virtualizer, with the reason when one can't be used. */
    private fun bassKnobs(page: Int) {
        val row = LinearLayout(this)
        findViewById<ViewGroup>(page).addView(row)
        val reasons = note(page, R.string.headphone_hint)
        val missing = listOf(
            knob(row, R.string.bass, R.string.bass_help, { Booster.sound.bass }, { Booster.sound.copy(bass = it) }) {
                Effects.missing(Kind.BASS, usesDynamics())
            },
            knob(row, R.string.sub_bass, R.string.sub_bass_help, { Booster.sound.subBass }, { Booster.sound.copy(subBass = it) }) {
                if (usesDynamics()) null else R.string.sub_needs_dynamics
            },
            knob(row, R.string.surround, R.string.surround_help, { Booster.sound.surround }, { Booster.sound.copy(surround = it) }) {
                Effects.missing(Kind.SURROUND, usesDynamics())
            },
        )
        updates += {
            val idle = R.string.surround_idle.takeIf { Booster.surroundIdle }
            reasons.text = (missing.mapNotNull { it() } + listOfNotNull(idle)).joinToString("\n\n") { getString(it) }
            reasons.visibility = if (reasons.text.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    private fun usesDynamics() = (Booster.activeEngine ?: Booster.engine) == Engine.DYNAMICS

    /** Adds a knob from 0 to 100%. Returns why the phone can't do it, or null, like [missing]. */
    private fun knob(
        row: LinearLayout, label: Int, help: Int, get: () -> Int, with: (Int) -> Sound, missing: () -> Int?,
    ): () -> Int? {
        val view = layoutInflater.inflate(R.layout.knob, row, false).also(row::addView)
        val knob = view.findViewById<KnobView>(R.id.knob)
        knob.contentDescription = getString(label)
        knob.max = 20
        knob.onTurn = {
            tick(knob)
            set(with(it * 5))
        }
        view.findViewById<Button>(R.id.help).apply {
            text = getString(R.string.help_label, getString(label))
            contentDescription = getString(R.string.help_for, getString(label))
            setOnClickListener { message(label, getString(help)) }
        }
        updates += {
            knob.isEnabled = missing() == null && Booster.sound.eqOn
            knob.alpha = if (knob.isEnabled) 1f else 0.4f
            knob.lit = get() > 0
            knob.value = get() / 5
            knob.text = getString(R.string.percent, get())
        }
        return missing
    }

    private fun enable(view: View, on: Boolean) {
        view.isEnabled = on
        if (view is ViewGroup) for (i in 0 until view.childCount) enable(view.getChildAt(i), on)
    }

    private fun addCheck() {
        val page = R.id.page_check
        note(page, R.string.check_hint)
        button(page, { getString(if (meter.running) R.string.check_stop else R.string.check_start) }) { toggleMeter() }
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
        if (meter.failed) return getString(R.string.check_failed)
        if (meter.comparing) return getString(R.string.check_comparing)
        if (before == null || after == null) return getString(R.string.check_idle)
        if ((meter.room ?: 0f) < Meter.SILENCE) return getString(R.string.check_silent)
        if (meter.tooNoisy) return getString(R.string.check_noisy)
        val gain = after - before
        val set = Booster.sound.boost
        val result = getString(R.string.check_result, getString(R.string.db, gain), getString(R.string.db, set))
        return result + "\n" + getString(
            when {
                gain >= set / 2 -> R.string.check_works
                gain >= 1.5f -> R.string.check_partly
                Booster.activeEngine == Engine.LOUDNESS -> R.string.check_switch
                else -> R.string.check_nothing
            }
        )
    }

    private fun addSettings() {
        val page = R.id.page_settings
        button(page, { getString(R.string.apps_title) }) { open(AppsActivity::class.java) }
        button(page, { getString(R.string.together_title) }) { open(TogetherActivity::class.java) }
        button(page, { getString(R.string.panel_title) }) { open(PanelActivity::class.java) }
        button(page, { getString(R.string.voice_title) }) { open(VoiceActivity::class.java) }
        choice(page, R.string.max_boost, MAX_BOOSTS, { Booster.maxBoost }, { Booster.changeSettings(maxBoost = it) }) {
            getString(R.string.db, it.toFloat())
        }
        choice(page, R.string.timer, TIMERS, { Booster.timerMinutes }, Booster::setTimer, { Booster.on }) {
            if (it > 0) getString(R.string.minutes, it) else getString(R.string.off)
        }
        choice(
            page, R.string.engine, Engine.entries.indices.toList(),
            { Booster.engine.ordinal }, { Booster.changeSettings(engine = Engine.entries[it]) },
        ) { getString(Engine.entries[it].label) }
        val engineNote = note(page, R.string.engine_hint)
        updates += {
            val hint = getString(R.string.engine_hint)
            engineNote.text = Booster.activeEngine?.let {
                hint + " " + getString(R.string.engine_now, getString(it.label))
            } ?: hint
        }
        toggle(page, R.string.floating, { Booster.floating && FloatingButton.allowed(this) }, ::setFloating)
        note(page, R.string.floating_hint)
        choice(page, R.string.boost_step, BOOST_STEPS, { Options.boostStep }, { Options.boostStep = it }) {
            getString(R.string.db, it / 10f)
        }
        choice(page, R.string.volume_step, VOLUME_STEPS, { Options.volumeStep }, { Options.volumeStep = it }) { it.toString() }
        note(page, R.string.step_hint)
        toggle(page, R.string.manner, { Options.manner }) { Options.manner = it }
        note(page, R.string.manner_hint)
        toggle(page, R.string.memory, { Booster.memory }) { Booster.changeSettings(memory = it) }
        note(page, R.string.memory_hint)
        choice(page, R.string.bass_intensity, BASS_LEVELS, { Booster.bassDb }, { Booster.changeSettings(bassDb = it) }) {
            getString(R.string.db, it.toFloat())
        }
        val strengths = resources.getStringArray(R.array.vibration_levels)
        button(page, { getString(R.string.vibe_title) }) { open(VibrationActivity::class.java) }
        choice(page, R.string.vibration, strengths.indices.toList(), { Booster.vibration }, {
            Booster.changeSettings(vibration = it)
            tick(boost)
        }) { strengths[it] }
        choice(page, R.string.theme, Theme.entries.indices.toList(), { Theme.chosen(this).ordinal }, {
            Theme.choose(this, Theme.entries[it])
            recreate()
        }) { getString(Theme.entries[it].label) }
        choice(page, R.string.language, Language.ALL.indices.toList(), { Language.ALL.indexOf(Language.chosen(this)) }, {
            if (Language.choose(this, Language.ALL[it])) recreate()
        }) { i -> Language.ALL.getOrNull(i)?.ifEmpty { null }?.let(Language::name) ?: getString(R.string.system_language) }
        toggle(page, R.string.spectrum, { Booster.spectrum && canListen() }, ::setSpectrum)
        note(page, R.string.spectrum_hint)
        note(page, R.string.outputs_hint)
        button(page, { getString(R.string.report) }) { report() }
        button(page, { getString(R.string.tips) }) { phoneTips() }
        button(page, { getString(R.string.faq) }) { message(R.string.faq, pairs(resources.getStringArray(R.array.faq).toList())) }
        button(page, { getString(R.string.permissions) }) { message(R.string.permissions, permissionList()) }
        button(page, { getString(R.string.source) }) { openSource() }
        button(page, { getString(R.string.license) }) {
            message(R.string.license, resources.openRawResource(R.raw.license).bufferedReader().use { it.readText() })
        }
    }

    /** Phone makers add sound processing and battery limits that apps can neither see nor change. */
    private fun phoneTips() {
        val text = listOfNotNull(makerTip(Build.MANUFACTURER, Build.BRAND), R.string.tip_other_apps, R.string.tip_battery, R.string.tip_bluetooth)
            .joinToString("\n\n") { getString(it) }
        AlertDialog.Builder(this)
            .setTitle(R.string.tips)
            .setMessage(text)
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.app_settings) { _, _ ->
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
            .show()
    }

    private fun openSource() {
        val project = getString(R.string.github_project)
        if (project.isEmpty()) return message(R.string.source, getString(R.string.source_unpublished))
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
        val list = asked.flatMap { listOf(it.substringAfterLast('.'), getString(reasons[it] ?: R.string.why_unknown)) }
        return pairs(list).append(getString(R.string.no_internet))
    }

    /** Alternating headings and texts, with the headings in bold. */
    private fun pairs(texts: List<String>) = SpannableStringBuilder().apply {
        texts.chunked(2).forEach { (heading, text) ->
            append(heading, StyleSpan(Typeface.BOLD), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append("\n").append(text).append("\n\n")
        }
    }

    // Spectrum

    private fun canListen() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun setSpectrum(on: Boolean) {
        if (!on || canListen()) return Booster.changeSettings(spectrum = on)
        AlertDialog.Builder(this)
            .setTitle(R.string.spectrum)
            .setMessage(R.string.spectrum_explanation)
            .setPositiveButton(R.string.go_on) { _, _ ->
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), ASK_SPECTRUM)
            }
            .setNegativeButton(R.string.not_now, null)
            .setOnDismissListener { show() } // Puts the switch back.
            .show()
    }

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

    /** The current gains, with a flat curve filled in. */
    private fun shownEq(): List<Float> {
        val count = Booster.eqBands?.hz?.size ?: 0
        return Booster.sound.eq.takeIf { it.size == count } ?: List(count) { 0f }
    }

    private fun showEqualizer() {
        val bands = Booster.eqBands ?: return
        if (eqView.bands.hz != bands.hz) eqView.bands = bands
        val eq = shownEq()
        if (eqView.gains != eq) eqView.gains = eq
        val hz = eqView.bands.hz[eqView.selected]
        findViewById<TextView>(R.id.band).text = getString(
            R.string.setting,
            if (hz >= 1000) getString(R.string.khz, short(hz / 1000)) else getString(R.string.hz, short(hz)),
            getString(R.string.db, eq[eqView.selected]),
        )
    }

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

    private fun choosePreset(bands: EqBands) {
        val saved = Booster.savedCurves.mapValues { Eq.adapt(it.value, bands) }.filterValues { it.isNotEmpty() }
        val builtIn = resources.getStringArray(R.array.eq_presets)
        val names = saved.keys.toList() + builtIn
        AlertDialog.Builder(this)
            .setTitle(R.string.presets)
            .setItems(names.toTypedArray()) { _, i ->
                setEq(if (i < saved.size) saved.getValue(names[i]) else Eq.preset(i - saved.size, bands))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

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
            .setItems(actions.keys.map(::getString).toTypedArray()) { _, i -> actions.values.elementAt(i)() }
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
        if (code == EXPORT) intent.putExtra(Intent.EXTRA_TITLE, "open-booster-presets.json")
        try {
            startActivityForResult(intent, code)
        } catch (e: ActivityNotFoundException) {
            toast(R.string.file_failed)
        }
    }

    private fun exportTo(file: Uri, bands: EqBands) {
        val text = Eq.toFile(Booster.savedCurves.mapValues { Eq.adapt(it.value, bands) }.filterValues { it.isNotEmpty() }, bands)
        withFile({
            (contentResolver.openOutputStream(file, "wt") ?: throw IOException("No stream")).use { it.write(text.toByteArray()) }
        }) { toast(R.string.exported) }
    }

    private fun importFrom(file: Uri, bands: EqBands) = withFile({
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
        Eq.fromFile(bytes.decodeToString(), bands)
    }) { curves ->
        val all = Booster.savedCurves.toMutableMap()
        for ((name, curve) in curves) {
            // Never overwrite a different preset of the same name.
            val free = generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name ($it)" }
                .first { it !in all || all[it] == curve }
            all[free] = curve
        }
        Booster.savedCurves = all
        Toast.makeText(this, getString(R.string.imported, curves.size), Toast.LENGTH_LONG).show()
    }

    // Display

    override fun show() {
        val sound = Booster.sound
        power.isChecked = Booster.on
        power.text = if (Booster.bypassed) getString(R.string.paused)
        else getString(if (Booster.on) R.string.on_for else R.string.off_for, getString(Booster.output.label))
        findViewById<Button>(R.id.compare).apply {
            visibility = if (Booster.on) View.VISIBLE else View.INVISIBLE
            setText(if (Booster.bypassed) R.string.hear_boosted else R.string.hear_original)
        }

        boost.max = Booster.maxBoost * 2
        boost.value = Math.round(sound.boost * 2)
        boost.text = getString(R.string.db, sound.boost)
        boost.smallText = getString(R.string.percent, 100 + Math.round(sound.boost * 100 / Booster.maxBoost))
        boost.lit = Booster.on && !Booster.bypassed
        findViewById<TextView>(R.id.problems).apply {
            text = BoosterService.problemText(this@MainActivity)
            visibility = if (Booster.problems.isEmpty()) View.GONE else View.VISIBLE
        }
        limitNote.visibility =
            if (Booster.on && sound.boost > Booster.WARN_ABOVE_DB) View.VISIBLE else View.INVISIBLE
        showSpectrum()
        super.show()
    }

    /** Drops the decimals from whole numbers. */
    private fun short(value: Float) = if (value % 1 == 0f) value.toInt().toString() else value.toString()

    companion object {
        private const val ASK_MICROPHONE = 1
        private const val ASK_SPECTRUM = 2
        private const val EXPORT = 3
        private const val IMPORT = 4
        private const val MAX_FILE = 1_000_000
        private val BOOST_STEPS = listOf(5, 10, 20, 30, 50)
        private val VOLUME_STEPS = listOf(1, 2, 3, 5)
        private val TIMERS = listOf(0, 15, 30, 45, 60, 90)
        private val MAX_BOOSTS = listOf(5, 10, 12, 15, 20, 25, 30)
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
        made("motorola", "lenovo", "vivo", "iqoo", "asus", "nothing", "tecno", "infinix", "itel") -> R.string.tip_dolby
        else -> null
    }
}
