// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import kotlin.math.roundToInt

/** Asks for the exact color of [part], typed as hex or mixed with three bars. [done] gets null for automatic. */
class ColorDialog(private val screen: Activity, private val part: Part, private val done: (Int?) -> Unit) {
    private val body = LayoutInflater.from(screen).inflate(R.layout.color, null)
    private val field = body.findViewById<EditText>(R.id.color_hex)
    private val sample = body.findViewById<TextView>(R.id.color_sample)
    private val warning = body.findViewById<TextView>(R.id.color_warning)
    private val bars = listOf(R.id.color_hue, R.id.color_strength, R.id.color_light).map { body.findViewById<LevelBar>(it) }
    private val names = listOf(R.string.color_hue, R.string.color_strength, R.string.color_light)
    private val mix = FloatArray(3)
    private lateinit var dialog: AlertDialog
    private var typing = true

    fun show() {
        bars.forEachIndexed { i, bar ->
            bar.form = LevelBar.Form.WIDE
            bar.contentDescription = screen.say(names[i])
            bar.max = if (i == 0) HUES - 1 else STEPS
            bar.onSlide = {
                mix[i] = if (i == 0) it * 360f / HUES else it.toFloat() / STEPS
                typing = false
                field.setText(hex(Color.HSVToColor(mix)))
                typing = true
            }
        }
        field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        field.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        dialog = AlertDialog.Builder(screen)
            .setTitle(part.label)
            .setView(body)
            .setPositiveButton(R.string.save) { _, _ -> parse(field.text.toString())?.let(done) }
            .setNeutralButton(R.string.color_auto) { _, _ -> done(null) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = check()
        })
        field.setText(hex(current(screen, part)))
        field.setSelection(field.text.length)
    }

    private fun check() {
        val color = parse(field.text.toString())
        val contrast = color?.let(::contrast)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = contrast != null && contrast >= UNSEEN
        warning.text = screen.say(when {
            color == null -> R.string.color_format
            contrast!! < UNSEEN -> R.string.color_unseen
            contrast < HARD -> R.string.color_hard
            else -> R.string.color_fine
        })
        if (color == null) return
        if (typing) Color.colorToHSV(color, mix)
        sample.setBackgroundColor(color)
        sample.setTextColor(Colors.strongest(color))
        sample.text = hex(color)
        bars[0].palette = IntArray(HUES) { Color.HSVToColor(floatArrayOf(it * 360f / HUES, 1f, 1f)) }
        bars[1].palette = IntArray(STEPS + 1) { Color.HSVToColor(floatArrayOf(mix[0], it.toFloat() / STEPS, mix[2])) }
        bars[2].palette = IntArray(STEPS + 1) { Color.HSVToColor(floatArrayOf(mix[0], mix[1], it.toFloat() / STEPS)) }
        bars[0].value = (mix[0] / 360 * HUES).roundToInt() % HUES
        for (i in 1..2) bars[i].value = (mix[i] * STEPS).roundToInt()
        bars[0].spoken = screen.hueName(mix[0].toInt())
        for (i in 1..2) bars[i].spoken = screen.say(R.string.percent, (mix[i] * 100).roundToInt())
    }

    /** The lowest contrast that something would have with this color, so that nobody ends up with text they can't see. */
    private fun contrast(color: Int): Double = when (part.place) {
        Part.Place.PAGE, Part.Place.PANEL -> if (part == Part.LINE) 21.0 else Theme.colors(screen, part.place, mapOf(part to color)).worst
        Part.Place.FLOAT -> Theme.colors(screen, part.place, mapOf(part to color)).run {
            val text = if (part == Part.FLOAT_TEXT) color else Theme.exact(screen, Part.FLOAT_TEXT) ?: accent
            Colors.contrast(text, back)
        }
        Part.Place.PIECE -> Colors.contrast(color, screen.themeColor(R.attr.obTrack))
        Part.Place.WIDGET -> {
            fun of(other: Part) = if (other == part) color else current(screen, other)
            minOf(Colors.contrast(of(Part.WIDGET_TEXT), of(Part.WIDGET_BACK)), Colors.contrast(of(Part.WIDGET_LEVEL), of(Part.WIDGET_BACK)))
        }
    }

    companion object {
        private const val HUES = 60
        private const val STEPS = 20
        private const val UNSEEN = 1.4
        private const val HARD = 3.0

        fun hex(color: Int) = "#%06X".format(color and 0xFFFFFF)

        /** #RGB or #RRGGBB, with or without the #. */
        fun parse(text: String): Int? {
            val digits = text.trim().removePrefix("#")
            if (!digits.matches(Regex("[0-9A-Fa-f]{3}|[0-9A-Fa-f]{6}"))) return null
            val full = if (digits.length == 3) digits.map { "$it$it" }.joinToString("") else digits
            return full.toInt(16) or (0xFF shl 24)
        }

        /** What [part] looks like now. */
        fun current(c: Activity, part: Part): Int = Theme.exact(c, part) ?: when (part) {
            Part.WIDGET_BACK -> c.getColor(R.color.surface)
            Part.WIDGET_TEXT -> c.getColor(R.color.text)
            Part.WIDGET_LEVEL -> c.getColor(R.color.accent)
            Part.PANEL_ACCENT -> PanelLook.accent(c)
            else -> Theme.colors(c, part.place).run {
                when (part) {
                    Part.BACK, Part.PANEL_BACK, Part.FLOAT_BACK -> back
                    Part.CARD -> card
                    Part.BAR, Part.PANEL_BAR -> bar
                    Part.LINE -> line
                    Part.TEXT, Part.PANEL_TEXT -> text
                    Part.DIM -> dim
                    Part.ON_ACCENT -> onAccent
                    else -> accent
                }
            }
        }
    }
}
