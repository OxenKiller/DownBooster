// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.AlertDialog
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.IOException

/** The parts of the main screen that help, explain and keep the settings safe. */
abstract class SafetyPage : EqPage() {
    protected abstract fun pickFile(action: String, type: String, code: Int)
    protected abstract fun read(file: Uri): String
    protected abstract fun write(file: Uri, text: String)

    /** Only one of these at a time. */
    private var notice: AlertDialog? = null

    private fun notice(title: Int, build: AlertDialog.Builder.() -> Unit) {
        notice?.dismiss()
        notice = Ask(this).setTitle(say(title)).apply(build).showHere()
    }

    // Things to tell once

    /** Tells at most one thing each time that the app is opened. */
    protected fun tellNews() {
        if (SafeStart.shouldTell()) return safeStart()
        if (SafeStart.active) return
        when (Safety.next()) {
            Safety.News.FIRST_START -> firstSteps()
            Safety.News.WHATS_NEW -> message(R.string.whats_new, say(R.string.whats_new_text))
            Safety.News.PHONE_UPDATED -> notice(R.string.phone_updated) {
                setMessage(say(R.string.phone_updated_text))
                setPositiveButton(say(R.fraction.check)) { _, _ -> openTest() }
                setNegativeButton(R.string.not_now, null)
            }
            Safety.News.COPY_FAILED -> message(R.string.copies, say(R.string.copy_failed))
            null -> Unit
        }
    }

    protected abstract fun openTest()

    private fun safeStart() = notice(R.string.safe_start) {
        setMessage(say(R.string.safe_start_text))
        setPositiveButton(R.string.safe_start_leave) { _, _ -> SafeStart.leave(this@SafetyPage) }
        setNeutralButton(R.string.copies) { _, _ -> RuleGuard.ask(this@SafetyPage) { chooseCopy() } }
        setNegativeButton(R.string.safe_start_stay, null)
    }

    private fun firstSteps(at: Int = 0) {
        val texts = listOf(R.string.first_1, R.string.first_2, R.string.first_3)
        notice(R.string.first_steps) {
            setMessage(say(R.string.first_of, at + 1, texts.size) + "\n\n" + say(texts[at]))
            if (at < texts.lastIndex) {
                setPositiveButton(R.string.go_on) { _, _ -> firstSteps(at + 1) }
                setNegativeButton(R.string.skip, null)
            } else {
                setPositiveButton(say(R.fraction.close), null)
                setNeutralButton(R.string.easy_setup) { _, _ -> easySetup() }
            }
        }
    }

    // Cards of the Settings page

    /** The top of the Settings page: search, and help for the most common question. */
    protected fun addSafetyTop(page: Int) {
        val holder = findViewById<ViewGroup>(page)
        holder.isFocusableInTouchMode = true // Or the search field would take the focus, and open the keyboard.
        holder.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO // Not a control itself. What is on it still is.
        val field = EditText(this).apply {
            hint = say(R.string.search_settings)
            inputType = InputType.TYPE_CLASS_TEXT
            minHeight = (48 * resources.displayMetrics.density).toInt()
            isSaveEnabled = false
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable) = search(holder, this@apply, s.toString())
            })
        }
        holder.addView(field)
        nothing = note(page, R.string.search_nothing).apply { visibility = View.GONE }
        note(page, R.string.hold_hint)
        if (SafeStart.active) button(page, { say(R.string.safe_start_leave) }) { safeStart() }
        button(page, { say(R.fraction.no_sound) }) { open(NoSoundActivity::class.java) }
    }

    /** Everything about ears in one place. It is the same for the speaker and all headphones. */
    protected fun addHearing(page: Int) {
        val hearing = group(page, "hearing", R.string.group_hearing, R.drawable.ic_ear) { say(R.string.group_hearing_about) }
        whenOpen(hearing) {
            button(hearing, { say(R.string.easy_setup) }) { easySetup() }
            note(hearing, R.string.easy_setup_hint)
            button(hearing, { say(R.string.one_side) }) { oneSide() }
            toggle(hearing, R.string.shape_slow_rise, { Comfort.slowRise }) { Comfort.slowRise = it }
            note(hearing, R.string.shape_slow_rise_about)
            toggle(hearing, R.string.rest_reminder, { RuleHabits.listenMinutes > 0 }) { RuleHabits.listenMinutes = if (it) 60 else 0 }
            note(hearing, R.string.rest_hint)
            choice(hearing, R.string.shape_rest_after, Comfort.REST_AFTER, { Comfort.restAfter }, { Comfort.restAfter = it }) {
                if (it > 0) say(R.string.shape_rest_minutes, it) else say(R.fraction.off)
            }
            val rest = status(hearing, R.string.shape_rest_about)
            update(hearing) {
                val now = Comfort.resting()?.let { " " + say(R.string.shape_rest_now, say(R.string.db, it)) }.orEmpty()
                rest.put(say(R.string.shape_rest_about) + now)
            }
        }
    }

    protected fun addBackup(page: Int, reset: () -> Unit) {
        val safe = group(page, "safe", R.string.group_safe, R.drawable.ic_shield) { say(R.string.group_safe_about) }
        whenOpen(safe) {
            button(safe, { say(R.string.backup_save) }) { askPassword() }
            button(safe, { say(R.string.backup_restore) }) { RuleGuard.ask(this) { pickFile(Intent.ACTION_OPEN_DOCUMENT, "*/*", RESTORE) } }
            val recordings = OldRecordings(applicationContext)
            if (recordings.exist) {
                button(safe, { say(R.string.voice_title) + ": " + say(R.string.save) }) { pickFile(Intent.ACTION_CREATE_DOCUMENT, "application/zip", RECORDINGS) }
                button(safe, { say(R.string.voice_delete_all) }, { recordings.exist }) {
                    notice(R.string.voice_delete_all) {
                        setMessage(say(R.string.voice_delete_sure))
                        setPositiveButton(say(R.fraction.delete)) { _, _ ->
                            recordings.delete()
                            show()
                        }
                        setNegativeButton(android.R.string.cancel, null)
                    }
                }
            }
            button(safe, { say(R.string.copies) }) { RuleGuard.ask(this) { chooseCopy() } }
            note(safe, R.string.copies_hint)
            button(safe, { say(R.string.move_phone) }) { withFile({ Backup.small(applicationContext) }, ::moveByCode) }
            button(safe, { say(R.string.move_paste) }) { RuleGuard.ask(this) { pasteSettings() } }
            note(safe, R.string.move_hint)
            button(safe, { say(R.fraction.changed_title) }) { open(ChangedActivity::class.java) }
            button(safe, { say(R.string.settings_text) }) { readSettings() }
            button(safe, { say(R.string.reset_app) }, action = reset)
        }
    }

    /** Help that is always at hand, as the first part of the help card. */
    protected fun addSafetyHelp(help: Int) {
        button(help, { say(R.string.fix_sound) }) { fixSound() }
        note(help, R.string.fix_hint)
        button(help, { say(R.string.guide) }) { readText(R.string.guide, say(R.string.guide_text)) }
    }

    /** What is about the app itself, further down on the help card. */
    protected fun addSafetyAbout(help: Int) {
        button(help, { say(R.string.crash_log) }) { showCrashes() }
        button(help, { say(R.string.whats_new) }) { message(R.string.whats_new, say(R.string.whats_new_text)) }
    }

    /** What makes the app calmer and simpler, for the card about using it easily. */
    protected fun addCalmer(card: Int) {
        toggle(card, R.string.simple_mode, { Options.simple }) { Options.simple = it }
        note(card, R.string.simple_hint)
        toggle(card, R.string.calm, { Options.calm }) {
            Options.calm = it
            recreate()
        }
        note(card, R.string.calm_hint)
    }

    private fun showCrashes() {
        val crashes = Crashes.all(this)
        if (crashes.isEmpty()) return message(R.string.crash_log, say(R.string.crash_none))
        val text = Report.withoutNames(crashes.joinToString("\n\n"))
        notice(R.string.crash_log) {
            setMessage(say(R.string.crash_hint) + "\n\n" + text)
            setPositiveButton(say(R.string.voice_share)) { _, _ -> if (!shareText(text)) toast(R.string.no_share) }
            setNeutralButton(say(R.fraction.delete)) { _, _ -> Crashes.delete(this@SafetyPage) }
            setNegativeButton(say(R.fraction.close), null)
        }
    }

    // Search and explanations

    /** Hidden by the search only. */
    private val hidden = mutableListOf<View>()
    private lateinit var nothing: View

    private fun ViewGroup.all() = List(childCount, ::getChildAt)

    /** Everything that can be read on [view]. */
    private fun words(view: View): String = when (view) {
        is ViewGroup -> view.all().joinToString(" ", transform = ::words)
        is TextView -> "${view.text} ${view.contentDescription ?: ""}".trim()
        else -> view.contentDescription?.toString().orEmpty()
    }

    /** Whether [view] is an explanation of the control above it. */
    private fun isNote(view: View) = view is TextView && view !is Button && view !is EditText

    /** Shows only what has all words of [text] in its name or explanation. */
    private fun search(page: ViewGroup, field: View, text: String) {
        hidden.forEach { it.visibility = View.VISIBLE }
        hidden.clear()
        val wanted = text.lowercase().split(" ").filter { it.isNotEmpty() }
        searching = wanted.isNotEmpty()
        show() // Opens all cards and fills them.
        nothing.visibility = View.GONE
        if (!searching) return
        fun hide(view: View) {
            if (view.visibility != View.VISIBLE) return
            view.visibility = View.GONE
            hidden += view
        }
        fun matches(words: String) = words.lowercase().let { all -> wanted.all { it in all } }
        /** Hides what doesn't match and returns whether anything is left. */
        fun filter(rows: List<View>): Boolean {
            var left = false
            var i = 0
            while (i < rows.size) {
                val row = rows[i++]
                val notes = generateSequence { rows.getOrNull(i)?.takeIf(::isNote)?.also { i++ } }.toList()
                val help = (row as? TextView)?.let { Catalog.find(this, it.text) }?.help(this).orEmpty()
                if (row.visibility == View.VISIBLE && matches((listOf(row) + notes).joinToString(" ", transform = ::words) + " " + help)) left = true
                else (notes + row).forEach(::hide)
            }
            return left
        }
        var found = false
        for (view in page.all() - field - nothing) {
            val body = view.findViewWithTag<ViewGroup>(GROUP)
            val head = view.findViewById<View>(R.id.group_head)
            val left = if (body == null || head == null) matches(words(view)) else matches(words(head)) || filter(body.all())
            if (left) found = true else hide(view)
        }
        nothing.visibility = if (found) View.GONE else View.VISIBLE
    }

    /** Rows of the Settings page can be held for an explanation, and have a dot when they were changed. */
    override fun filled(group: Int) {
        val body = findViewById<ViewGroup>(group)
        if ((body.parent as? View)?.parent !== findViewById(R.id.page_settings)) return
        val rows = body.all()
        for (row in rows.filterIsInstance<Button>()) row.setOnLongClickListener { explainRow(rows, row) }
        // Holding the row shows them, and the search still reads them. All at once they would bury the settings.
        rows.zipWithNext { row, below -> if ((row is Button || row.visibility == View.GONE && isNote(row)) && isNote(below) && below.tag != STATUS) below.visibility = View.GONE }
        update(group) {
            for (row in rows.filterIsInstance<Button>()) {
                val changed = Catalog.find(this, row.text)?.changed(this) == true
                if (changed != (row.compoundDrawablesRelative[2] != null)) row.setCompoundDrawablesRelative(null, null, if (changed) dot() else null, null)
            }
        }
    }

    private fun dot() = GradientDrawable().apply {
        val size = (8 * resources.displayMetrics.density).toInt()
        shape = GradientDrawable.OVAL
        setColor(themeColor(R.attr.obAccent))
        setBounds(0, 0, size, size)
    }

    /** False when there is nothing more to say than what the row says itself. */
    private fun explainRow(rows: List<View>, row: Button): Boolean {
        Catalog.find(this, row.text)?.let {
            explain(it)
            return true
        }
        val notes = rows.drop(rows.indexOf(row) + 1).takeWhile(::isNote).joinToString("\n\n", transform = ::words)
        if (notes.isEmpty()) return false
        Ask(this).setTitle(row.text).setMessage(notes).setPositiveButton(android.R.string.ok, null).showHere()
        return true
    }

    // Simple mode

    protected val simple get() = Options.simple
    override val wantedSections get() = if (simple) listOf(Section.KNOB) else super.wantedSections
    override val wantedTabs get() = if (simple) listOf(Tab.BOOST, Tab.SETTINGS) else super.wantedTabs

    /** Call after everything else was shown. [onBoost] is whether the Boost page is open. */
    protected fun showSimple(onBoost: Boolean) {
        if (simple) {
            // Except while the boost is paused, as there would be no way to go on.
            if (!Booster.bypassed) findViewById<View>(R.id.compare).visibility = View.INVISIBLE
        }
        // On the Settings page it is the way back.
        (findViewById<View>(R.id.tab_boost).parent as View).visibility = if (simple && onBoost) View.GONE else View.VISIBLE
        findViewById<View>(R.id.customize).visibility = if (simple) View.VISIBLE else View.GONE
    }

    // Hearing

    private fun easySetup() {
        val names = list(R.array.hard_to_hear).toTypedArray()
        val hard = BooleanArray(names.size)
        notice(R.string.easy_what) {
            setMultiChoiceItems(names, hard) { _, i, on -> hard[i] = on }
            setPositiveButton(R.string.go_on) { _, _ -> askSides(names, hard.indices.filter { hard[it] }.toSet()) }
            setNegativeButton(android.R.string.cancel, null)
        }
    }

    private fun askSides(names: Array<String>, hard: Set<Int>) = notice(R.string.easy_sides) {
        setItems(list(R.array.hearing_sides).toTypedArray()) { _, i ->
            if (i == ONE_SIDE_ONLY) oneSide() else proposeSound(names, hard, intArrayOf(0, -1, 1)[i])
        }
        setNegativeButton(android.R.string.cancel, null)
    }

    private fun proposeSound(names: Array<String>, hard: Set<Int>, weaker: Int) {
        val before = Booster.sound
        val new = EasySetup.sound(before, Booster.eqBands, hard, weaker)
        if (new == before) return message(R.string.easy_setup, say(R.string.easy_nothing))
        val changes = hard.map { names[it] } + when (weaker) {
            -1 -> listOf(say(R.string.easy_right_quieter))
            1 -> listOf(say(R.string.easy_left_quieter))
            else -> emptyList()
        }
        notice(R.string.easy_setup) {
            setMessage(say(R.string.easy_proposal) + "\n\n" + changes.joinToString("\n") { "• $it" })
            setPositiveButton(R.string.vibe_try) { _, _ ->
                set(new)
                askIfBetter(before)
            }
            setNegativeButton(android.R.string.cancel, null)
        }
    }

    private fun askIfBetter(before: Sound) = notice(R.string.easy_better) {
        setMessage(say(R.string.easy_better_text))
        setCancelable(false)
        setPositiveButton(R.string.easy_keep, null)
        setNegativeButton(R.string.put_back) { _, _ -> set(before.copy(boost = Booster.sound.boost)) }
    }

    private fun oneSide() = notice(R.string.one_side) {
        setMessage(say(R.string.one_side_text))
        setPositiveButton(R.string.tools_accessibility) { _, _ -> openSetting(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
        setNegativeButton(say(R.fraction.close), null)
    }

    // Backup

    private fun passwordField(hint: Int) = EditText(this).apply {
        this.hint = say(hint)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        isSaveEnabled = false
    }

    private fun box(vararg views: View) = ScrollView(this).apply {
        val space = (20 * resources.displayMetrics.density).toInt()
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(space, 0, space, 0)
            views.forEach(::addView)
        })
    }

    /** Only until the place for the file has been chosen, and never saved. */
    private var password = ""

    private fun askPassword() {
        val first = passwordField(R.string.password_optional)
        val again = passwordField(R.string.password_again)
        notice(R.string.backup_save) {
            setMessage(say(R.string.password_hint))
            setView(box(first, again))
            setPositiveButton(R.string.go_on) { _, _ ->
                if (first.text.toString() != again.text.toString()) return@setPositiveButton toast(R.string.password_differs)
                password = first.text.toString()
                pickFile(Intent.ACTION_CREATE_DOCUMENT, "application/json", if (password.isEmpty()) SAVE else SAVE_LOCKED)
            }
            setNegativeButton(android.R.string.cancel, null)
        }
    }

    /** Whether the chosen [file] was for one of these. */
    protected fun backupFile(code: Int, file: Uri): Boolean {
        val secret = password
        password = ""
        when (code) {
            // Android may have closed the app while the user chose a place. Never save openly then what should be locked.
            SAVE_LOCKED -> if (secret.isEmpty()) toast(R.string.password_lost) else save(file, secret)
            SAVE -> save(file, "")
            RECORDINGS -> withFile({ OldRecordings(applicationContext).save(file) }) { toast(R.string.voice_saved) }
            RESTORE -> withFile({ read(file).let { if (Backup.locked(it)) it to null else it to Backup.read(it) } }) { (text, found) ->
                if (found == null) unlock(text) else chooseParts(found)
            }
            else -> return false
        }
        return true
    }

    private fun save(file: Uri, secret: String) = withFile({ write(file, Backup.make(applicationContext, secret)) }) { toast(R.string.backup_saved) }

    private fun unlock(text: String) {
        val field = passwordField(R.string.password)
        notice(R.string.backup_restore) {
            setMessage(say(R.string.password_needed))
            setView(box(field))
            setPositiveButton(R.string.go_on) { _, _ ->
                val secret = field.text.toString()
                withFile({ Backup.unlock(text, secret)?.let(Backup::read) }) { found ->
                    if (found != null) return@withFile chooseParts(found)
                    toast(R.string.password_wrong)
                    unlock(text)
                }
            }
            setNegativeButton(android.R.string.cancel, null)
        }
    }

    /** Shows all settings as a code for the camera of another phone, or offers the text when that is too long for one. */
    private fun moveByCode(text: String) {
        val code = QrCode.of(text)
        notice(R.string.move_phone) {
            setMessage(say(if (code == null) R.string.move_long else R.string.move_scan))
            if (code != null) setView(box(QrView(context, code)))
            setPositiveButton(R.string.preset_share_text) { _, _ -> if (!shareText(text)) toast(R.string.no_share) }
            setNegativeButton(say(R.fraction.close), null)
        }
    }

    private fun pasteSettings() {
        val field = EditText(this).apply {
            hint = say(R.string.part_text)
            maxLines = 4
        }
        notice(R.string.move_paste) {
            setView(box(field))
            setPositiveButton(R.string.go_on) { _, _ ->
                val text = field.text.toString()
                withFile({ Backup.fromSmall(text)?.let(Backup::read) }) { found -> if (found == null) toast(R.string.move_wrong) else chooseParts(found) }
            }
            setNegativeButton(android.R.string.cancel, null)
        }
    }

    private fun chooseCopy() {
        val copies = Copies.all(this)
        if (copies.isEmpty()) return message(R.string.copies, say(R.string.copies_none))
        notice(R.string.copies) {
            setItems(copies.map { it.name(context) }.toTypedArray()) { _, i -> withFile({ Backup.read(copies[i].read()) }, ::chooseParts) }
            setNegativeButton(android.R.string.cancel, null)
        }
    }

    /** Shows what is in a backup before anything is changed, and lets the user leave parts out. */
    private fun chooseParts(found: Backup.Found) {
        val parts = found.parts
        if (parts.isEmpty()) return message(R.string.backup_restore, say(R.string.restore_empty))
        val boxes = parts.associateWith { part ->
            CheckBox(this).apply {
                text = say(part.label, found.count(part))
                textSize = 16f
                minHeight = (48 * resources.displayMetrics.density).toInt()
                isChecked = true
            }
        }
        notice(R.string.backup_restore) {
            setMessage(say(R.string.restore_hint) + if (found.dropped > 0) "\n\n" + say(R.string.restore_dropped, found.dropped) else "")
            setView(box(*boxes.values.toTypedArray()))
            setPositiveButton(R.string.backup_replace) { _, _ ->
                val chosen = parts.filter { boxes.getValue(it).isChecked }.toSet()
                if (chosen.isEmpty()) return@setPositiveButton toast(R.string.restore_none)
                try {
                    Backup.restore(this@SafetyPage, found, chosen)
                } catch (e: IOException) {
                    toast(R.string.copy_failed)
                }
            }
            setNegativeButton(android.R.string.cancel, null)
        }
    }

    protected companion object {
        const val SAVE = 5
        const val SAVE_LOCKED = 7
        const val RESTORE = 6
        const val RECORDINGS = 8
        /** In R.array.hearing_sides. */
        const val ONE_SIDE_ONLY = 3
    }
}
