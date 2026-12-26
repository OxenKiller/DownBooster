// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.OpenableColumns
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONException

/** The questions about presets. [set] applies a sound, and [changed] is called after a preset changed. */
class PresetDialogs(private val screen: Activity, private val set: (Sound) -> Unit, private val changed: () -> Unit = {}) {
    private var open: Dialog? = null
    private val density = screen.resources.displayMetrics.density

    /** Must be called before [screen] goes away. */
    fun close() {
        open?.dismiss()
        open = null
    }

    fun toast(text: String) = Toast.makeText(screen, text, Toast.LENGTH_LONG).show()
    fun toast(text: Int) = toast(screen.say(text))

    private fun dp(value: Int) = (value * density).toInt()

    private fun ask(title: String, build: AlertDialog.Builder.() -> Unit): AlertDialog =
        Ask(screen).setTitle(title).apply(build).create().also { open = it }

    fun list(title: String, items: List<Pair<Int, () -> Unit>>) = ask(title) {
        setItems(items.map { screen.say(it.first) }.toTypedArray()) { _, i -> items[i].second() }
        setNegativeButton(android.R.string.cancel, null)
    }.show()

    fun message(title: Int, text: Int) = ask(screen.say(title)) {
        setMessage(screen.say(text))
        setPositiveButton(android.R.string.ok, null)
    }.show()

    /** One of [options], with the [current] one marked. */
    private fun choose(title: String, options: List<String>, current: Int, action: (Int) -> Unit) = ask(title) {
        setSingleChoiceItems(options.toTypedArray(), current) { dialog, i ->
            dialog.dismiss()
            action(i)
        }
        setNegativeButton(android.R.string.cancel, null)
    }.show()

    private fun column(vararg views: View) = LinearLayout(screen).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), 0)
        for (view in views) addView(view, view.layoutParams ?: LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun field(text: String, hint: Int, most: Int, lines: Int = 1) = EditText(screen).apply {
        this.hint = screen.say(hint)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
            if (lines > 1) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
        maxLines = lines
        setText(text)
        filters = arrayOf(InputFilter.LengthFilter(most)) // After the text, which may come from an older version without a limit.
        setSelection(length())
    }

    private fun type(title: Int, content: View, field: EditText, message: Int? = null, ok: Int = R.fraction.save, action: () -> Unit) {
        ask(screen.say(title)) {
            setView(ScrollView(screen).apply { addView(content) })
            if (message != null) setMessage(screen.say(message))
            setPositiveButton(screen.say(ok)) { _, _ -> action() }
            setNegativeButton(android.R.string.cancel, null)
        }.apply { window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE) }.show()
        field.requestFocus()
    }

    // Names

    fun save(curve: List<Float>, bands: EqBands) {
        val name = field("", R.string.name, PresetText.MAX_NAME)
        val row = LinearLayout(screen)
        for (idea in ideas(curve, bands)) row.addView((screen.layoutInflater.inflate(R.layout.theme_button, row, false) as Button).apply {
            text = idea
            setOnClickListener {
                name.setText(idea)
                name.setSelection(name.length())
            }
        })
        val more = CheckBox(screen).apply {
            text = screen.say(R.string.preset_save_extras)
            minHeight = dp(48)
        }
        type(R.fraction.save, column(name, row, more), name, R.string.save_hint) {
            val chosen = PresetText.clean(name.text.toString())
            if (chosen.isNotEmpty()) Presets.put(chosen, curve, if (more.isChecked) Extras(Booster.sound) else null)
            changed()
        }
    }

    /** Names that describe the curve and aren't taken yet. */
    private fun ideas(curve: List<Float>, bands: EqBands): List<String> {
        val words = PresetMath.feels(curve, bands.hz).take(3).map { feelWords(screen)[it.ordinal].first() }
        val pairs = words.zipWithNext { a, b -> screen.say(R.string.preset_blend_title, a, b.lowercase()) }
        return (words.take(1) + pairs).filter { it !in Booster.savedCurves }
    }

    fun rename(preset: Preset) {
        val name = field(preset.name, R.string.name, PresetText.MAX_NAME)
        type(R.string.rename, column(name), name) {
            val new = PresetText.clean(name.text.toString())
            if (new.isNotEmpty() && !Presets.rename(preset.name, new)) toast(R.string.name_taken)
            changed()
        }
    }

    // Details

    private fun change(preset: Preset, how: (Details) -> Details) {
        Presets.change(preset.id, how)
        changed()
    }

    fun note(preset: Preset) {
        val note = field(preset.details.note, R.string.preset_note_hint, Details.MAX_NOTE, lines = 5)
        type(R.string.preset_note, column(note), note) {
            change(preset) { it.copy(note = PresetText.clean(note.text.toString(), Details.MAX_NOTE)) }
        }
    }

    fun madeFor(preset: Preset) =
        choose(screen.say(R.string.preset_for), MadeFor.entries.map { screen.say(it.label) }, preset.details.madeFor.ordinal) { i ->
            change(preset) { it.copy(madeFor = MadeFor.entries[i]) }
        }

    fun folder(presets: List<Preset>) {
        if (presets.isEmpty()) return
        fun move(folder: String) {
            Presets.changeAll(presets.map { it.id }) { _, it -> it.copy(folder = folder) }
            changed()
        }
        val folders = Presets.folders
        val now = presets.map { it.details.folder }.distinct().singleOrNull()
        val options = listOf(screen.say(R.string.preset_folder_none)) + folders + screen.say(R.string.preset_folder_new)
        choose(screen.say(R.string.preset_folder), options, if (now == "") 0 else folders.indexOf(now) + if (now in folders) 1 else 0) { i ->
            if (i < options.lastIndex) return@choose move(if (i == 0) "" else folders[i - 1])
            val name = field("", R.string.name, Details.MAX_FOLDER)
            type(R.string.preset_folder_new, column(name), name) { move(PresetText.clean(name.text.toString(), Details.MAX_FOLDER)) }
        }
    }

    fun look(preset: Preset) {
        val icons = mutableListOf<View>()
        val colors = mutableListOf<View>()
        fun mark() {
            val its = preset.details
            icons.forEachIndexed { i, view -> view.isSelected = i == (its.icon?.ordinal ?: -1) + 1 }
            colors.forEachIndexed { i, view -> view.isSelected = i == its.color.ordinal }
        }
        fun cell(into: MutableList<View>, label: Int, show: ImageButton.() -> Unit, action: (Details) -> Details) = ImageButton(screen).apply {
            into += this
            contentDescription = screen.say(label)
            tooltipText = contentDescription
            setBackgroundResource(R.drawable.pill)
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
            show()
            setOnClickListener {
                change(preset, action)
                mark()
            }
        }
        val pictures = listOf<PresetIcon?>(null) + PresetIcon.entries
        val iconCells = pictures.map { icon ->
            cell(icons, icon?.label ?: R.string.preset_icon_none, {
                if (icon != null) setImageResource(icon.image)
                imageTintList = screen.getColorStateList(R.color.on_pill)
            }) { it.copy(icon = icon) }
        }
        val colorCells = PresetColor.entries.map { color ->
            cell(colors, color.label, {
                setImageDrawable(GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (color.color == 0) screen.themeColor(R.attr.obAccent) else color.color)
                    setStroke(dp(2), screen.themeColor(R.attr.obBackground)) // Seen on a background of the same color.
                    setSize(dp(26), dp(26))
                })
            }) { it.copy(color = color) }
        }
        fun rows(cells: List<View>, across: Int) = cells.chunked(across).map { some ->
            LinearLayout(screen).apply {
                some.forEach(::addView)
                repeat(across - some.size) { addView(View(screen), LinearLayout.LayoutParams(0, 1, 1f).apply { setMargins(dp(3), 0, dp(3), 0) }) }
            }
        }
        val space = View(screen).apply { layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(16)) }
        mark()
        ask(preset.name) {
            setView(ScrollView(screen).apply { addView(column(*(rows(iconCells, 4) + space + rows(colorCells, 4)).toTypedArray())) })
            setPositiveButton(screen.say(R.fraction.close), null)
        }.show()
    }

    // Two together

    fun blend(preset: Preset, bands: EqBands) {
        val others = Presets.all(screen).filter { it.id != preset.id && it.curve.isNotEmpty() && !it.details.archived }
        choose(screen.say(R.string.preset_blend_with, preset.name), others.map { it.name }, -1) { mix(preset, others[it], bands) }
    }

    private fun mix(a: Preset, b: Preset, bands: EqBands) {
        fun curve(percent: Int) = PresetMath.blend(a.applied, b.applied, percent)
        fun Sound.with(eq: List<Float>) = copy(eq = eq, eqOn = true)
        val picture = CurveView(screen, null).apply { layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(90)) }
        val bar = LevelBar(screen, null).apply {
            form = LevelBar.Form.WIDE
            max = 20
            value = 10
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(56)).apply { topMargin = dp(12) }
        }
        fun show() {
            picture.gains = curve(bar.value * 5)
            bar.text = screen.say(R.string.percent, bar.value * 5)
            bar.contentDescription = b.name
        }
        bar.name = b.name
        bar.onSlide = {
            bar.value = it
            show()
            PresetPlayer.adjust { sound -> sound.with(picture.gains) }
        }
        show()
        ask(screen.say(R.string.preset_blend_title, a.name, b.name)) {
            setView(column(picture, bar))
            setPositiveButton(screen.say(R.fraction.save_preset)) { _, _ ->
                PresetPlayer.use({ it.with(picture.gains) }, set)
                save(picture.gains, bands)
            }
            setNeutralButton(R.string.use_preset) { _, _ -> PresetPlayer.use({ it.with(picture.gains) }, set) }
            setNegativeButton(android.R.string.cancel, null)
            // Comes after the buttons, which have already ended the preview then.
            setOnDismissListener { PresetPlayer.letGo() }
        }.show()
        PresetPlayer.hold({ it.with(picture.gains) })
    }

    // As text

    fun share(preset: Preset, bands: EqBands) {
        val text = PresetText.write(PresetText.clean(preset.name), preset.curve, preset.details.extras, bands)
        val code = QrCode.of(text)
        val hint = TextView(screen, null, 0, R.style.Note).apply {
            setText(screen.say(if (code == null) R.string.preset_share_long else R.string.preset_share_hint))
            setPadding(0, dp(12), 0, 0)
        }
        val content = if (code == null) column(hint) else column(
            QrView(screen, code).apply { contentDescription = screen.say(R.string.preset_qr, preset.name) }, hint,
        )
        ask(preset.name) {
            setView(ScrollView(screen).apply { addView(content) })
            setPositiveButton(R.string.preset_share_text) { _, _ ->
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                screen.startActivity(Intent.createChooser(send, preset.name))
            }
            setNeutralButton(R.string.copy_report) { _, _ ->
                screen.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("DownBooster preset", text))
                toast(R.string.preset_text_copied)
            }
            setNegativeButton(screen.say(R.fraction.close), null)
        }.show()
    }

    fun fromText(bands: EqBands) {
        val text = field("", R.string.part_text, MAX_TEXT, lines = 8)
        type(R.string.preset_from_text, column(text), text, R.string.preset_from_text_hint, R.string.preset_add) {
            val found = try {
                PresetText.read(text.text.toString(), "", bands)
            } catch (e: JSONException) {
                return@type toast(R.string.preset_text_failed)
            }
            // Without a name in the text, one that describes the curve.
            val named = found.map { if (it.name.isNotEmpty()) it else Incoming(ideas(it.curve, bands).firstOrNull() ?: screen.say(R.string.preset_imported), it.curve, it.details) }
            val names = Presets.add(named)
            toast(screen.say(R.string.preset_added, names.joinToString(", ").take(200)))
            changed()
        }
    }

    companion object {
        private const val MAX_TEXT = 20_000

        /** For each [Feel], its word for a name and then others to find it by. */
        fun feelWords(c: Context) = c.list(R.array.preset_feels).map { it.split('|') }

        /** The name of a file without its ending. Can be slow. */
        fun fileName(c: Context, file: Uri): String = c.contentResolver.query(file, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty().substringBeforeLast('.')
            .let(PresetText::clean).ifEmpty { "?" }
    }
}
