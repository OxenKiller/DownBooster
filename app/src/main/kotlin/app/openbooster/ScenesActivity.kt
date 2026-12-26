// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.ClipData
import android.os.Bundle
import android.os.PersistableBundle
import android.provider.Settings
import android.text.format.DateFormat
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.text.DateFormatSymbols
import kotlin.concurrent.thread

/** Scenes, the rules that use them, and everything else that changes the sound by itself. */
class ScenesActivity : PageActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Scenes.init(this)
        val page = openPage(R.fraction.rules_title)
        val now = note(page, R.string.rules_hint)
        updates += {
            val why = if (Booster.on) Rules.why(this) else null
            now.put(say(R.string.rules_hint) + (why?.let { "\n\n" + say(R.string.rules_now, it) } ?: ""))
        }
        button(page, { say(R.string.why_title) }) { showNotes() }
        addScenes(page)
        addRules(page)
        addForNow(page)
        addHabits(page)
        addLock(page)
        addCommands(page)
    }

    /** Whoever opened this knows the PIN, but the next one to look may be the child. */
    override fun onStop() {
        super.onStop()
        if (RuleGuard.child && !isChangingConfigurations) finish()
    }

    private fun showNotes() {
        val time = DateFormat.getTimeFormat(this)
        message(R.string.why_title, Rules.notes.joinToString("\n") { "${time.format(it.at)}  ${it.text(this)}" }.ifEmpty { say(R.string.why_nothing) })
    }

    /** A list inside a card that is only built again when [items] changed. */
    private fun <T> rows(parent: Int, items: () -> List<T>, build: (LinearLayout, T) -> Unit) {
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        findViewById<ViewGroup>(parent).addView(list)
        var shown: List<T>? = null
        update(parent) {
            val now = items()
            if (now == shown) return@update
            shown = now
            list.removeAllViews()
            now.forEach { build(list, it) }
        }
    }

    private fun row(list: LinearLayout, text: CharSequence, action: () -> Unit) =
        (layoutInflater.inflate(R.layout.setting_flat, list, false) as Button).also {
            it.text = text
            it.setOnClickListener { action() }
            list.addView(it)
        }

    private fun menu(title: String, actions: List<Pair<Int, () -> Unit>>, cancel: Int = android.R.string.cancel) {
        Ask(this).setTitle(title)
            .setItems(actions.map { say(it.first) }.toTypedArray()) { _, i -> actions[i].second() }
            .setNegativeButton(cancel, null).showHere()
    }

    // Scenes

    private fun addScenes(page: Int) {
        val card = group(page, "scenes", R.string.scenes, R.drawable.ic_scene) { say(R.string.scenes_about) }
        whenOpen(card) {
            rows(card, { Scenes.recent.map { it.id to it.name(this) } }) { list, (id, name) ->
                row(list, say(R.string.scene_again, name)) { Scenes.find(id)?.let(::use) }
            }
            rows(card, { Scenes.saved.map { it.id to it.name(this) } }) { list, (id, name) ->
                row(list, name) { Scenes.find(id)?.let(::sceneMenu) }
            }
            button(card, { say(R.string.scene_save) }) {
                askName(R.string.scene_save, null) { name ->
                    if (Scenes.all.any { it.name(this).equals(name, ignoreCase = true) }) toast(R.string.scene_taken) else saveScene(name, null)
                }
            }
            note(card, R.string.scene_hint)
        }
        val ready = group(page, "readyScenes", R.string.scenes_ready, R.drawable.ic_saved) { say(R.string.scenes_ready_about) }
        whenOpen(ready) {
            for (its in ReadyScene.entries) button(ready, { say(its.label) }) {
                Ask(this).setTitle(its.label).setMessage(say(its.about))
                    .setPositiveButton(R.string.use_preset) { _, _ -> use(its.scene) }
                    .setNegativeButton(android.R.string.cancel, null).showHere()
            }
        }
    }

    private fun use(scene: Scene) {
        if (!Booster.on && scene.hasSound) set(Booster.sound) // Turns it on, and asks to show notifications.
        if (!Scenes.use(this, scene)) toast(R.string.volume_refused)
        if (scene.hasSound && scene.boost != null && Booster.sound.boost < scene.boost) toast(R.string.scene_less)
    }

    private fun sceneMenu(scene: Scene) = menu(scene.name(this), listOf(
        R.string.use_preset to { use(scene) },
        R.string.scene_replace to { saveScene(scene.name(this), scene.id) },
        R.string.rename to {
            askName(R.string.rename, null, scene.name(this)) { new ->
                if (Scenes.all.any { it.id != scene.id && it.name(this).equals(new, ignoreCase = true) }) toast(R.string.scene_taken)
                else Scenes.rename(this, scene, new.take(Scenes.MAX_NAME))
            }
        },
        R.fraction.delete to {
            Ask(this).setTitle(scene.name(this)).setMessage(say(R.string.scene_delete))
                .setPositiveButton(say(R.fraction.delete)) { _, _ -> Scenes.delete(this, scene) }
                .setNegativeButton(android.R.string.cancel, null).showHere()
        },
    ))

    private fun saveScene(name: String, id: String?) {
        val parts = listOf(R.fraction.boost, R.string.scene_part_shape, R.string.media_volume, R.string.scene_part_others)
        val chosen = booleanArrayOf(true, true, true, false)
        Ask(this).setTitle(R.string.scene_parts)
            .setMultiChoiceItems(parts.map { say(it) }.toTypedArray(), chosen) { _, i, on -> chosen[i] = on }
            .setPositiveButton(say(R.fraction.save)) { _, _ ->
                if (chosen.none { it }) toast(R.string.scene_empty)
                else {
                    Scenes.save(this, name.take(Scenes.MAX_NAME), chosen[0], chosen[1], chosen[2], chosen[3], id)
                    toast(R.string.scene_saved)
                }
            }
            .setNegativeButton(android.R.string.cancel, null).showHere()
    }

    // Rules

    private fun addRules(page: Int) {
        val card = group(page, "rules", R.string.rules, R.drawable.ic_rule) {
            val active = Rules.active
            when {
                Rules.rulesPaused -> say(R.string.rules_paused)
                active != null -> say(R.string.rules_now, active.does(this))
                else -> say(R.string.rules_about)
            }
        }
        whenOpen(card) {
            toggle(card, R.string.rules_pause, { Rules.rulesPaused }) { Rules.rulesPaused = it }
            toggle(card, R.string.rules_start, { Rules.mayStart }) { Rules.mayStart = it }
            note(card, R.string.rules_start_hint)
            rows(card, { Rules.all.map { it to describe(it) } }) { list, (rule, text) -> addRule(list, rule, text) }
            button(card, { say(R.string.rule_add) }) { chooseTrigger() }
            button(card, { say(R.string.car_setup) }) { setUpCar() }
            note(card, R.string.rules_order)
            note(card, R.string.rules_limits)
        }
    }

    private fun setUpCar() {
        val places = RuleDevices.all.filter { ':' in it }
        if (places.isEmpty()) return message(R.string.car_setup, say(R.string.car_none))
        Ask(this).setTitle(R.string.car_setup)
            .setItems(places.map { RuleDevices.title(this, it) }.toTypedArray()) { _, i -> askCar(places[i]) }
            .setNegativeButton(android.R.string.cancel, null).showHere()
    }

    private fun describe(rule: Rule) =
        say(R.string.rule_text, rule.because(this), rule.does(this)) + if (rule.on) "" else " (" + say(R.fraction.off) + ")"

    private fun addRule(list: LinearLayout, rule: Rule, text: String) {
        val row = layoutInflater.inflate(R.layout.slot_row, list, false)
        list.addView(row)
        val at = Rules.all.indexOf(rule)
        row.findViewById<TextView>(R.id.slot_name).apply {
            this.text = text
            alpha = if (rule.on) 1f else 0.6f
            setOnClickListener { ruleMenu(rule, text) }
        }
        fun control(id: Int, description: Int, enabled: Boolean, action: () -> Unit) = row.findViewById<Button>(id).apply {
            contentDescription = say(description, text)
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.25f
            setOnClickListener { action() }
        }
        fun move(by: Int) { Rules.all = Rules.all.toMutableList().apply { if (remove(rule)) add((at + by).coerceIn(0, size), rule) } }
        control(R.id.slot_up, R.string.move_up, at > 0) { move(-1) }
        control(R.id.slot_down, R.string.move_down, at < Rules.all.lastIndex) { move(+1) }
        control(R.id.slot_toggle, R.string.rule_more, true) { ruleMenu(rule, text) }.text = "…"
    }

    private fun ruleMenu(rule: Rule, text: String) {
        fun change(new: Rule) {
            if (Rules.all.any { it != rule && it.same(new) }) toast(R.string.rule_same)
            else Rules.all = Rules.all.map { if (it == rule) new else it }
        }
        menu(text, listOf(
            R.string.rule_try to { Rules.tryOut(this, rule) },
            (if (rule.on) R.string.rule_off else R.string.rule_on) to { change(rule.copy(on = !rule.on)) },
            R.string.rule_change to { chooseAct(rule) { change(it) } },
            R.fraction.delete to { Rules.all -= rule },
        ))
    }

    /** Whether both do the same, no matter if they are on. */
    private fun Rule.same(other: Rule) = copy(on = other.on) == other

    private fun add(rule: Rule) {
        val twin = Rules.all.find { it.same(rule) }
        when {
            twin?.on == true -> toast(R.string.rule_same)
            twin != null -> Rules.all = Rules.all.map { if (it == twin) rule else it } // It was only switched off.
            // First, because it is meant as "never".
            rule.act == Act.NO_BOOST -> Rules.all = listOf(rule) + Rules.all
            else -> Rules.all += rule
        }
    }

    private fun chooseTrigger() = menu(say(R.string.rule_add), Trigger.entries.map { trigger ->
        trigger.label to {
            when (trigger) {
                Trigger.APP -> chooseApp()
                Trigger.KIND -> menu(say(trigger.label), SoundKind.entries.map { kind ->
                    kind.label to { chooseAct(Rule(trigger, kind.name), ::add) }
                })
                Trigger.DEVICE -> {
                    val places = RuleDevices.all
                    Ask(this).setTitle(trigger.label)
                        .setItems(places.map { RuleDevices.title(this, it) }.toTypedArray()) { _, i -> chooseAct(Rule(trigger, places[i]), ::add) }
                        .setNegativeButton(android.R.string.cancel, null).showHere()
                }
                Trigger.TIME -> chooseTime()
            }
        }
    })

    private fun chooseApp() {
        if (!FrontApp.allowed(this)) {
            Ask(this).setTitle(R.string.usage_access).setMessage(say(R.string.rule_needs_usage))
                .setPositiveButton(R.string.usage_access) { _, _ -> openSetting(Settings.ACTION_USAGE_ACCESS_SETTINGS, forThisApp = true) }
                .setNegativeButton(R.string.not_now, null).showHere()
            return
        }
        thread {
            val apps = Apps.all(this)
            val names = apps.map { Apps.name(this, it) }.toTypedArray()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                Ask(this).setTitle(R.string.when_app)
                    .setItems(names) { _, i -> chooseAct(Rule(Trigger.APP, apps[i]), ::add) }
                    .setNegativeButton(android.R.string.cancel, null).showHere()
            }
        }
    }

    private fun chooseTime() = askTime(R.string.time_from, 22 * 60) { from ->
        askTime(R.string.time_to, 7 * 60) { to ->
            if (from == to) toast(R.string.time_same) else chooseDays { days -> chooseAct(Rule(Trigger.TIME, from = from, to = to, days = days), ::add) }
        }
    }

    private fun askTime(title: Int, start: Int, action: (Int) -> Unit) =
        TimePickerDialog(this, { _, hour, minute -> action(hour * 60 + minute) }, start / 60, start % 60, DateFormat.is24HourFormat(this))
            .apply { setTitle(say(title)) }.showHere()

    private fun chooseDays(action: (Int) -> Unit) {
        val names = DateFormatSymbols.getInstance(resources.configuration.locales[0]).weekdays.drop(1).toTypedArray()
        val chosen = BooleanArray(names.size) { true }
        Ask(this).setTitle(R.string.time_days)
            .setMultiChoiceItems(names, chosen) { _, i, on -> chosen[i] = on }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val days = chosen.foldIndexed(0) { i, all, on -> if (on) all or (1 shl i) else all }
                if (days == 0) toast(R.string.time_no_day) else action(days)
            }
            .setNegativeButton(android.R.string.cancel, null).showHere()
    }

    private fun chooseAct(rule: Rule, action: (Rule) -> Unit) {
        val scenes = Scenes.all
        val names = scenes.map { it.name(this) } + say(R.string.act_volume) + say(R.string.does_no_boost)
        Ask(this).setTitle(R.string.act_title)
            .setItems(names.toTypedArray()) { _, i ->
                when (i) {
                    scenes.size -> {
                        val volumes = (1..10).map { it * 10 }
                        Ask(this).setTitle(R.string.act_volume)
                            .setItems(volumes.map { say(R.string.percent, it) }.toTypedArray()) { _, v ->
                                action(rule.copy(act = Act.VOLUME, volume = volumes[v], scene = ""))
                            }
                            .setNegativeButton(android.R.string.cancel, null).showHere()
                    }
                    scenes.size + 1 -> action(rule.copy(act = Act.NO_BOOST, scene = "", volume = 0))
                    else -> action(rule.copy(act = Act.SCENE, scene = scenes[i].id, volume = 0))
                }
            }
            .setNegativeButton(android.R.string.cancel, null).showHere()
    }

    // For a while

    private fun addForNow(page: Int) {
        val card = group(page, "forNow", R.string.for_now, R.drawable.ic_timer) {
            if (RuleGuard.guest) say(R.string.guest_on) else say(R.string.for_now_about)
        }
        whenOpen(card) {
            button(card, {
                if (Booster.on && Rules.holdMinutes > 0) say(R.string.timed_stop, Rules.holdMinutes) else say(R.string.timed)
            }, { !RuleGuard.on }) { if (Booster.on && Rules.holdMinutes > 0) Rules.endHold() else chooseTimed() }
            note(card, R.string.timed_hint)
            toggle(card, R.string.guest, { RuleGuard.guest }) { RuleGuard.beGuest(it) }
            note(card, R.string.guest_hint)
        }
    }

    private fun chooseTimed() {
        val most = minOf(Booster.WARN_ABOVE_DB.toInt(), Booster.maxBoost)
        val boosts = listOf(3, 6, 9, 12).filter { it <= most }
        Ask(this).setTitle(R.string.timed)
            .setItems(boosts.map { say(R.string.db, it.toFloat()) }.toTypedArray()) { _, i ->
                Ask(this).setTitle(R.string.timed_minutes)
                    .setItems(MINUTES.map { say(R.string.minutes, it) }.toTypedArray()) { _, m -> Rules.boostFor(this, boosts[i].toFloat(), MINUTES[m]) }
                    .setNegativeButton(android.R.string.cancel, null).showHere()
            }
            .setNegativeButton(android.R.string.cancel, null).showHere()
    }

    // Calls, volume and reminders

    private fun addHabits(page: Int) {
        val card = group(page, "habits", R.string.habits, R.drawable.ic_call) { say(R.string.habits_about) }
        whenOpen(card) {
            fun minutes(value: Int) = if (value > 0) say(R.string.minutes, value) else say(R.fraction.off)
            toggle(card, R.string.call_pause, { RuleHabits.pauseInCalls }) { RuleHabits.pauseInCalls = it }
            note(card, R.string.call_pause_hint)
            toggle(card, R.string.volume_boost, { RuleHabits.boostPerVolume }) {
                RuleHabits.boostPerVolume = it
                if (!it) RuleHabits.forgetBoosts()
            }
            note(card, R.string.volume_boost_hint)
            choice(card, R.string.listen, listOf(0, 30, 60, 90, 120), { RuleHabits.listenMinutes }, { RuleHabits.listenMinutes = it }, format = ::minutes)
            note(card, R.string.listen_hint)
            val actions = listOf(R.fraction.off, R.string.idle_remind, R.string.idle_off)
            choice(card, R.string.idle, actions.indices.toList(), { RuleHabits.idleAction.coerceIn(actions.indices) }, { RuleHabits.idleAction = it }) { say(actions[it]) }
            choice(card, R.string.idle_after, listOf(10, 20, 30, 60), { RuleHabits.idleMinutes }, { RuleHabits.idleMinutes = it }, { RuleHabits.idleAction > 0 }, ::minutes)
            val silent = note(card, R.string.no_notifications)
            update(card) {
                val needed = RuleHabits.listenMinutes > 0 || RuleHabits.idleAction == 1
                val allowed = getSystemService(NotificationManager::class.java).areNotificationsEnabled()
                silent.visibility = if (needed && !allowed) View.VISIBLE else View.GONE
            }
        }
    }

    // Child lock

    private fun addLock(page: Int) {
        val card = group(page, "childLock", R.string.child, R.drawable.ic_lock) { say(if (RuleGuard.child) R.string.child_on else R.string.child_about) }
        whenOpen(card) {
            button(card, { say(R.fraction.devices) }) { open(RuleDevicesActivity::class.java) }
            note(card, R.string.limits_hint)
            button(card, { say(if (RuleGuard.child) R.string.child_end else R.string.child_start) }) {
                if (RuleGuard.child) RuleGuard.unlock() else startLock()
            }
            note(card, R.string.child_hint)
        }
    }

    private fun startLock() {
        val limits = listOf(0, 3, 6, 9, 12)
        Ask(this).setTitle(R.string.child_limit)
            .setItems(limits.map { say(R.string.db, it.toFloat()) }.toTypedArray()) { _, i ->
                RuleGuard.askPin(this, R.string.pin_new, R.string.pin_new_about) { pin ->
                    RuleGuard.askPin(this, R.string.pin_again, R.string.pin_new_about) { again ->
                        if (pin != again) toast(R.string.pin_different)
                        else RuleGuard.lock(this, pin, limits[i]) {
                            toast(R.string.child_locked)
                            finish()
                        }
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null).showHere()
    }

    // Commands

    private fun addCommands(page: Int) {
        val card = group(page, "commands", R.string.commands, R.drawable.ic_apps) {
            say(if (RuleCommands.key != null) R.string.yes_on else R.string.commands_about)
        }
        whenOpen(card) {
            toggle(card, R.string.commands_allow, { RuleCommands.key != null }) { RuleCommands.allow(this, it) }
            val help = note(card, R.string.commands_hint)
            help.setTextIsSelectable(true)
            update(card) {
                val key = RuleCommands.key
                help.put(if (key == null) say(R.string.commands_hint) else say(R.string.commands_help, RuleCommands.ACTION, packageName, RuleCommands::class.java.name, key))
            }
            button(card, { say(R.string.commands_copy) }, { RuleCommands.key != null }) {
                val clip = ClipData.newPlainText("key", RuleCommands.key)
                // So that Android 13 and newer don't show it on the screen.
                clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
                clipboard().setPrimaryClip(clip)
                toast(R.string.key_copied)
            }
            button(card, { say(R.string.commands_new_key) }, { RuleCommands.key != null }) { RuleCommands.newKey() }
        }
    }

    private companion object {
        val MINUTES = listOf(5, 10, 15, 30, 60, 120)
    }
}
