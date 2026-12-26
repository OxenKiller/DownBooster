// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.TextView

/**
 * The list of presets, from the bottom of the screen. It stays open, so that presets can be tried one
 * after another: a tap uses one, and holding plays it until the finger lets go. All else is in the menus.
 */
class PresetSheet(
    private val screen: PageActivity,
    private val bands: EqBands,
    /** The current curve. */
    private val shown: () -> List<Float>,
    private val set: (Sound) -> Unit,
    /** Asks for a file to write [Presets.toExport] to. */
    private val export: () -> Unit,
    /** Leaves out ours. */
    private val ownOnly: Boolean = false,
) {
    private enum class Mode { USE, ARRANGE, SELECT }

    private sealed interface Row
    private class Head(val key: String?, val title: String, val open: Boolean = true) : Row
    private class Item(val preset: Preset) : Row

    private class Views(row: View) {
        val box: View = row.findViewById(R.id.preset_row)
        val curve: CurveView = row.findViewById(R.id.preset_curve)
        val icon: ImageView = row.findViewById(R.id.preset_icon)
        val name: TextView = row.findViewById(R.id.preset_name)
        val about: TextView = row.findViewById(R.id.preset_about)
        val check: CheckBox = row.findViewById(R.id.preset_check)
        val handle: View = row.findViewById(R.id.preset_handle)
        val more: View = row.findViewById(R.id.preset_more)
        var preset: Preset? = null
    }

    private val dialogs = PresetDialogs(screen, set, ::refresh)
    private val sheet = Dialog(screen)
    private val page: View = screen.layoutInflater.inflate(R.layout.presets, null)
    private val list: PresetList = page.findViewById(R.id.preset_list)
    private val search: EditText = page.findViewById(R.id.preset_search)
    private val undo: View = page.findViewById(R.id.preset_undo_bar)
    private val feelWords = PresetDialogs.feelWords(screen).map { words -> words.map { it.lowercase() } }

    private var mode = Mode.USE
    private var rows = emptyList<Row>()
    private val selected = mutableSetOf<String>()
    private var gone: Presets.Deleted? = null
    private val hideUndo = Runnable { undo.visibility = View.GONE }
    private var holding = false
    /** The id of the preset in use. */
    private var now: String? = null
    private val listener = NextFrame(::mark)

    // The rows

    private val adapter = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(at: Int) = rows[at]
        override fun getItemId(at: Int) = at.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(at: Int) = if (rows[at] is Head) 0 else 1
        override fun areAllItemsEnabled() = false
        override fun isEnabled(at: Int) = (rows[at] as? Head)?.let { it.key != null } ?: true

        override fun getView(at: Int, old: View?, parent: ViewGroup): View = when (val row = rows[at]) {
            is Head -> (old ?: screen.layoutInflater.inflate(R.layout.preset_head, parent, false)).also { showHead(it as TextView, row) }
            is Item -> (old ?: screen.layoutInflater.inflate(R.layout.preset_row, parent, false).also { it.tag = Views(it) })
                .also { showItem(it, row.preset, at) }
        }
    }

    private fun showHead(view: TextView, head: Head) {
        view.text = head.title
        val arrow = if (head.key == null) null else screen.getDrawable(R.drawable.ic_expand)?.mutate()?.apply {
            setTint(screen.themeColor(R.attr.obTextDim))
            alpha = if (head.open) 90 else 255
        }
        view.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, arrow, null)
        if (Build.VERSION.SDK_INT >= 30 && head.key != null) view.stateDescription = screen.say(if (head.open) R.string.expanded else R.string.collapsed)
    }

    private fun showItem(row: View, preset: Preset, at: Int) = with(row.tag as Views) {
        this.preset = preset
        val its = preset.details
        val color = its.color.color.takeIf { it != 0 }
        curve.gains = preset.curve
        curve.color = color
        icon.visibility = if (its.icon == null) View.GONE else View.VISIBLE
        its.icon?.let { icon.setImageResource(it.image) }
        icon.imageTintList = color?.let(::tint) ?: screen.getColorStateList(R.color.on_pill)
        name.text = preset.name
        about.text = about(preset)
        about.visibility = if (about.text.isEmpty()) View.GONE else View.VISIBLE
        box.alpha = if (preset.curve.isEmpty() || list.dragged == at) 0.5f else 1f
        check.visibility = if (mode == Mode.SELECT) View.VISIBLE else View.GONE
        check.isChecked = preset.name in selected
        handle.visibility = if (mode == Mode.ARRANGE) View.VISIBLE else View.GONE
        more.visibility = if (mode == Mode.USE) View.VISIBLE else View.GONE
        more.contentDescription = screen.say(R.string.preset_more_for, preset.name)
        more.setOnClickListener { menu(preset) }
        markRow(row)
    }

    /** The accent color behind the preset in use could hide the icon's own color. */
    private fun tint(color: Int) = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf()), intArrayOf(screen.themeColor(R.attr.obOnAccent), color),
    )

    private fun about(preset: Preset): String {
        if (preset.curve.isEmpty()) return screen.say(R.string.wrong_bands)
        val its = preset.details
        return listOfNotNull(
            its.madeFor.takeIf { it != MadeFor.ANY }?.let { screen.say(it.label) },
            if (its.extras != null) screen.say(R.string.preset_has_extras) else null,
            its.note.ifEmpty { preset.about }.ifEmpty { null },
        ).joinToString(" · ")
    }

    private fun markRow(row: View) = with(row.tag as Views) {
        val its = preset ?: return@with
        val on = mode == Mode.USE && its.id == now
        box.isSelected = on
        row.contentDescription = listOfNotNull(its.name, about.text.toString().ifEmpty { null }, if (on) screen.say(R.string.side_now) else null).joinToString(", ")
    }

    /** Shows which preset is in use. Only touches the few rows on the screen. */
    private fun mark() {
        val new = Presets.now(screen, PresetPlayer.coming ?: shown())?.id
        if (new == now) return
        now = new
        for (i in 0 until list.childCount) list.getChildAt(i).let { if (it.tag is Views) markRow(it) }
    }

    /** Everything again, after presets or what is wanted of them changed. */
    private fun refresh() {
        rows = when (mode) {
            Mode.USE -> if (search.text.isBlank()) groups() else found(search.text.toString())
            Mode.ARRANGE -> arranged().map(::Item)
            Mode.SELECT -> Presets.sorted(Presets.all(screen).filter { it.own }).map(::Item)
        }
        now = Presets.now(screen, PresetPlayer.coming ?: shown())?.id
        adapter.notifyDataSetChanged()
        list.movable = mode == Mode.ARRANGE
        fun showIf(id: Int, on: Boolean) { page.findViewById<View>(id).visibility = if (on) View.VISIBLE else View.GONE }
        showIf(R.id.preset_save, mode == Mode.USE)
        showIf(R.id.preset_menu, mode == Mode.USE)
        showIf(R.id.preset_search, mode == Mode.USE)
        showIf(R.id.preset_actions, mode == Mode.SELECT)
        page.findViewById<TextView>(R.id.preset_title).text = when (mode) {
            Mode.USE -> screen.say(if (ownOnly) R.string.manage else R.fraction.presets)
            Mode.ARRANGE -> screen.say(R.string.preset_arrange)
            Mode.SELECT -> screen.say(R.string.preset_selected, selected.size)
        }
        page.findViewById<Button>(R.id.preset_close).text = page.context.say(if (mode == Mode.USE) R.fraction.close else R.string.together_done)
        for (id in listOf(R.id.preset_move, R.id.preset_export, R.id.preset_delete)) page.findViewById<View>(id).run {
            isEnabled = selected.isNotEmpty()
            alpha = if (isEnabled) 1f else 0.4f
        }
    }

    private fun groups(): List<Row> {
        val rows = mutableListOf<Row>()
        fun add(key: String, title: String, presets: List<Preset>, open: Boolean = true) {
            if (presets.isEmpty()) return
            val isOpen = (key in Presets.turned) != open
            rows += Head(key, title, isOpen)
            if (isOpen) Presets.sorted(presets).mapTo(rows, ::Item)
        }
        val (archived, all) = Presets.all(screen).filter { it.own || !ownOnly }.partition { it.details.archived }
        val (favorites, others) = all.partition { it.details.favorite }
        val (own, ours) = others.partition { it.own }
        add("favorites", screen.say(R.string.preset_favorites), favorites)
        if (Presets.daily && !ownOnly) Presets.ofTheDay(screen)?.let { add("daily", screen.say(R.string.preset_daily), listOf(it)) }
        val folders = own.groupBy { it.details.folder }
        add("own", screen.say(R.string.preset_mine), folders[""].orEmpty())
        for (folder in folders.keys.filter { it.isNotEmpty() }.sortedBy { it.lowercase() }) add("folder:$folder", folder, folders.getValue(folder))
        // Jokes stay closed until somebody wants them.
        for (shelf in Shelf.entries) add(shelf.name, screen.say(shelf.label), ours.filter { it.shelf == shelf }, open = shelf != Shelf.FUN)
        add("archive", screen.say(R.string.preset_archive), archived, open = false)
        return rows
    }

    /** Every word must be in the name, folder or note, or describe the sound. */
    private fun found(text: String): List<Row> {
        val words = text.lowercase().split(' ', ',').filter { it.isNotEmpty() }
        val found = Presets.all(screen).filter { preset ->
            if (ownOnly && !preset.own) return@filter false
            val its = preset.details
            val said = listOf(preset.name, preset.about, its.folder, its.note, if (its.madeFor == MadeFor.ANY) "" else screen.say(its.madeFor.label))
                .joinToString(" ").lowercase()
            words.all { word -> word in said || preset.feels.any { feel -> feelWords[feel.ordinal].any { it.startsWith(word) } } }
        }
        return if (found.isEmpty()) listOf(Head(null, screen.say(R.string.preset_nothing_found))) else Presets.sorted(found).map(::Item)
    }

    /** What has a place in the user's own order. */
    private fun arranged() = Presets.all(screen).filter { (it.own || it.details.favorite) && !it.details.archived }.sortedBy { it.details.order }

    private fun saveOrder(presets: List<Preset>) {
        val places = presets.withIndex().associate { (i, preset) -> preset.id to i }
        Presets.changeAll(places.keys.toList()) { id, its -> its.copy(order = places.getValue(id)) }
    }

    // What can be done

    private fun use(preset: Preset) {
        if (preset.curve.isEmpty()) return dialogs.toast(R.string.wrong_bands)
        Presets.change(preset.id) { it.copy(used = System.currentTimeMillis()) }
        PresetPlayer.use(preset::on, set)
        if (preset.own) CurveOrigin.warning(screen, preset.name)?.let(dialogs::toast)
        mark()
    }

    private fun hear(preset: Preset, ms: Long = 0): Boolean {
        if (preset.curve.isEmpty()) dialogs.toast(R.string.wrong_bands)
        else if (PresetPlayer.hold(preset::on, ms)) return true
        else dialogs.toast(R.string.preset_hold_off)
        return false
    }

    private fun menu(preset: Preset) {
        val its = preset.details
        fun change(how: (Details) -> Details) {
            Presets.change(preset.id, how)
            refresh()
        }
        dialogs.list(preset.name, listOfNotNull(
            if (its.favorite) R.string.preset_unfavorite to { change { it.copy(favorite = false, order = if (preset.own) it.order else Details.LAST) } }
            else R.string.preset_favorite to { change { it.copy(favorite = true) } },
            R.string.preset_hear to { hear(preset, HEAR_MS); Unit },
            if (preset.curve.isEmpty()) null else R.string.preset_share to { dialogs.share(preset, bands) },
            if (preset.own) R.string.rename to { dialogs.rename(preset) } else null,
            if (its.archived) R.string.preset_unarchive to { change { it.copy(archived = false) } }
            else R.string.preset_archive_it to { change { it.copy(archived = true) } },
            if (preset.own) R.fraction.delete to { delete(setOf(preset.name)) } else null,
            R.fraction.preset_more to { moreMenu(preset) },
        ))
    }

    private fun moreMenu(preset: Preset) {
        val its = preset.details
        val at = rows.indexOfFirst { (it as? Item)?.preset?.id == preset.id }
        fun move(to: Int): (() -> Unit)? {
            val other = (rows.getOrNull(to) as? Item)?.preset
            val order = arranged()
            if (at < 0 || other == null || search.text.isNotBlank() || Presets.order != Presets.Order.MINE || order.none { it.id == preset.id } || order.none { it.id == other.id }) return null
            return {
                saveOrder((order - preset).toMutableList().apply { add(indexOf(other) + if (to > at) 1 else 0, preset) })
                refresh()
            }
        }
        dialogs.list(preset.name, listOfNotNull(
            R.string.preset_note to { dialogs.note(preset) },
            R.string.preset_look to { dialogs.look(preset) },
            if (preset.own) R.string.preset_folder to { dialogs.folder(listOf(preset)) } else null,
            R.string.preset_for to { dialogs.madeFor(preset) },
            if (preset.curve.isEmpty()) null else R.string.preset_blend to { dialogs.blend(preset, bands) },
            when {
                !preset.own -> null
                its.extras != null -> R.string.preset_extras_off to { Presets.change(preset.id) { it.copy(extras = null) }; refresh() }
                else -> R.string.preset_extras_on to { Presets.change(preset.id) { it.copy(extras = Extras(Booster.sound)) }; refresh() }
            },
            if (preset.own) R.string.replace_preset to { Presets.put(preset.name, shown(), its.extras?.let { Extras(Booster.sound) }); refresh() } else null,
            move(at - 1)?.let { R.string.preset_up to it },
            move(at + 1)?.let { R.string.preset_down to it },
        ))
    }

    private fun mainMenu(button: View) = PopupMenu(screen, button, Gravity.END).run {
        fun item(text: Int, checked: Boolean? = null, action: () -> Unit) = menu.add(screen.say(text)).run {
            if (checked != null) {
                isCheckable = true
                isChecked = checked
            }
            setOnMenuItemClickListener { action(); true }
        }
        item(R.string.preset_surprise) {
            PresetPlayer.use({ it.copy(eq = PresetMath.surprise(bands), eqOn = true) }, set)
            mark()
        }
        item(R.string.preset_from_text) { dialogs.fromText(bands) }
        if (Booster.savedCurves.isNotEmpty()) item(R.string.preset_select) { enter(Mode.SELECT) }
        if (arranged().size > 1) item(R.string.preset_arrange) {
            Presets.order = Presets.Order.MINE
            enter(Mode.ARRANGE)
        }
        menu.addSubMenu(screen.say(R.string.voice_sort)).run {
            for (order in Presets.Order.entries) add(1, order.ordinal, order.ordinal, screen.say(order.label)).run {
                isChecked = order == Presets.order
                setOnMenuItemClickListener { Presets.order = order; refresh(); true }
            }
            setGroupCheckable(1, true, true)
            getItem(Presets.order.ordinal).isChecked = true
        }
        item(R.string.preset_match, Presets.match) {
            Presets.match = !Presets.match
            if (Presets.match) dialogs.toast(R.string.preset_match_hint)
            refresh()
        }
        item(R.string.preset_fade, Presets.fade) { Presets.fade = !Presets.fade }
        item(R.string.preset_daily, Presets.daily) {
            Presets.daily = !Presets.daily
            refresh()
        }
        item(R.string.preset_help) { dialogs.message(R.string.preset_help, R.string.preset_help_text) }
        screen.run { showHere() }
    }

    private fun enter(new: Mode) {
        mode = new
        selected.clear()
        search.setText("")
        refresh()
        list.setSelection(0)
    }

    private fun delete(names: Set<String>) {
        gone = Presets.delete(names)
        page.findViewById<TextView>(R.id.preset_undo_text).text =
            names.singleOrNull()?.let { screen.say(R.string.preset_deleted, it) } ?: screen.say(R.string.preset_deleted_several, names.size)
        undo.visibility = View.VISIBLE
        undo.removeCallbacks(hideUndo)
        undo.postDelayed(hideUndo, UNDO_MS)
        refresh()
    }

    private fun picked() = Presets.all(screen).filter { it.own && it.name in selected }

    // The window

    private fun click(id: Int, action: (View) -> Unit) = page.findViewById<View>(id).setOnClickListener(action)

    fun show() {
        click(R.id.preset_save) { dialogs.save(shown(), bands) }
        click(R.id.preset_menu, ::mainMenu)
        click(R.id.preset_close) { if (mode == Mode.USE) sheet.dismiss() else enter(Mode.USE) }
        click(R.id.preset_undo) {
            gone?.let(Presets::bringBack)
            gone = null
            hideUndo.run()
            refresh()
        }
        click(R.id.preset_all) {
            val all = Booster.savedCurves.keys
            if (selected.size == all.size) selected.clear() else selected += all
            refresh()
        }
        click(R.id.preset_move) { dialogs.folder(picked()) }
        click(R.id.preset_export) {
            Presets.toExport = selected.toSet()
            export()
        }
        click(R.id.preset_delete) {
            val names = selected.toSet()
            enter(Mode.USE)
            delete(names)
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = refresh()
        })
        list.adapter = adapter
        list.setOnItemClickListener { _, _, at, _ ->
            when (val row = rows.getOrNull(at)) {
                is Head -> row.key?.let {
                    Presets.turned = if (it in Presets.turned) Presets.turned - it else Presets.turned + it
                    refresh()
                }
                is Item -> when (mode) {
                    Mode.USE -> use(row.preset)
                    Mode.SELECT -> {
                        if (!selected.add(row.preset.name)) selected -= row.preset.name
                        refresh()
                    }
                    Mode.ARRANGE -> Unit
                }
                null -> Unit
            }
        }
        list.setOnItemLongClickListener { _, _, at, _ ->
            val preset = (rows.getOrNull(at) as? Item)?.preset
            if (preset == null || mode != Mode.USE) return@setOnItemLongClickListener false
            if (list.touched) holding = hear(preset) else menu(preset)
            true
        }
        list.onLetGo = {
            if (holding) PresetPlayer.letGo()
            holding = false
        }
        list.onMove = { from, to ->
            rows = rows.toMutableList().apply { add(to, removeAt(from)) }
            adapter.notifyDataSetChanged()
            true
        }
        list.onDropped = { saveOrder(rows.mapNotNull { (it as? Item)?.preset }) }
        refresh()

        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE)
        sheet.setContentView(page)
        sheet.setOnDismissListener {
            Booster.listeners -= listener
            listener.cancel()
            undo.removeCallbacks(hideUndo)
            dialogs.close()
            PresetPlayer.letGo()
        }
        Booster.listeners += listener
        sheet.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setWindowAnimations(R.style.SheetMotion)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, screen.resources.displayMetrics.heightPixels * 3 / 4)
        }
        sheet.show()
        val at = rows.indexOfFirst { (it as? Item)?.preset?.id == now }
        if (at > 3) list.setSelection(at - 1) // With the one before, to show that there is more above.
    }

    fun dismiss() {
        dialogs.close() // At once: what is set for the end of the sheet comes later, when the screen may be gone.
        sheet.dismiss()
    }

    private companion object {
        const val HEAR_MS = 5000L
        const val UNDO_MS = 10_000L
    }
}
