// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.AlertDialog
import android.content.Context
import android.os.Bundle
import android.text.Layout
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** What the speaker, wired headphones and Bluetooth are each set to, beside each other. */
class SideBySideActivity : PageActivity() {
    private val prefs by lazy { getSharedPreferences("booster", Context.MODE_PRIVATE) }
    private lateinit var row: LinearLayout
    private var shown: List<Any?>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = openPage(R.string.side_title)
        note(page, R.string.side_hint)
        row = LinearLayout(this).apply {
            isBaselineAligned = false
            if (stacked) orientation = LinearLayout.VERTICAL
        }
        findViewById<ViewGroup>(page).addView(row)
        note(page, R.string.side_copy_hint)
    }

    private val names = mutableListOf<TextView>()

    /** Below each other where large text has no room beside each other. */
    private val stacked get() = resources.configuration.run { screenWidthDp / fontScale < LEAST_WIDTH }

    /** The saved sound of an output. The one in use can be newer than what is saved. */
    private fun soundOf(output: Output) =
        if (output == Booster.output) Booster.sound else Sound.load(prefs, output.name, output)

    override fun show() {
        val sounds = Output.entries.map { it to soundOf(it).copy(boost = 0f) }
        val new = sounds + listOf(Booster.output, Booster.device, Booster.eqBands?.hz)
        if (new != shown) {
            shown = new
            row.removeAllViews()
            names.clear()
            for ((output, sound) in sounds) row.addView(
                column(output, sound),
                if (stacked) LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                else LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            // A name of two lines must not move its column away from the others.
            if (!stacked) row.post {
                val lines = names.maxOf { it.lineCount }
                names.forEach { it.minLines = lines }
            }
        }
        super.show()
    }

    private fun column(output: Output, sound: Sound): LinearLayout {
        val density = resources.displayMetrics.density
        val space = (6 * density).toInt()
        val now = output == Booster.output
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(space, space, space, space)
        }
        fun line(text: String, size: Float, color: Int) = TextView(this).apply {
            this.text = text
            textSize = size
            gravity = Gravity.CENTER
            hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_FULL // The columns are narrow.
            setPadding(0, space, 0, 0)
            setTextColor(themeColor(color))
            column.addView(this)
        }
        fun value(name: Int, value: String) {
            line(say(name), 12f, R.attr.obTextDim)
            line(value, 16f, R.attr.obText)
        }
        val name = (Booster.device.takeIf { now } ?: say(output.label)).replaceFirstChar { it.titlecase(resources.configuration.locales[0]) }
        names += line(name, 16f, if (now) R.attr.obAccent else R.attr.obText)
        if (now || !stacked) line(say(R.string.side_now), 12f, R.attr.obAccent).visibility = if (now) View.VISIBLE else View.INVISIBLE
        fun onOff(on: Boolean) = say(if (on) R.string.yes_on else R.string.off)
        value(R.string.equalizer, onOff(sound.eqOn))
        Booster.eqBands?.let { bands ->
            column.addView(EqView(this, null).apply {
                this.bands = bands
                Eq.adapt(sound.eq, bands).takeIf { it.isNotEmpty() }?.let { gains = it }
                selected = -1
                isEnabled = false
                alpha = if (sound.eqOn) 1f else 0.4f
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (110 * density).toInt()).apply { topMargin = space })
        }
        value(R.string.bass, say(R.string.percent, sound.bass))
        value(R.string.sub_bass, say(R.string.percent, sound.subBass))
        value(R.string.surround, say(R.string.percent, sound.surround))
        value(R.string.clear_voices, onOff(sound.clearVoices))
        value(R.string.balance, when {
            sound.balance < 0 -> say(R.string.balance_left, -sound.balance)
            sound.balance > 0 -> say(R.string.balance_right, sound.balance)
            else -> say(R.string.balance_center)
        })
        if (!now) column.addView(Button(this, null, 0, R.style.Quick).apply {
            text = say(R.string.side_copy)
            setOnClickListener { copyTo(output, name) }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (48 * density).toInt()).apply { topMargin = space * 2 })
        return column
    }

    /**
     * The boost isn't copied: what is right for the speaker can be far too loud in the ears. Headphone correction
     * isn't either, as it fits only the headphones that it was made for.
     */
    private fun copyTo(output: Output, name: String) {
        AlertDialog.Builder(this)
            .setTitle(R.string.side_copy)
            .setMessage(say(R.string.side_copy_sure, name))
            .setPositiveButton(R.string.side_copy) { _, _ ->
                if (output == Booster.output) return@setPositiveButton // Connected in the meantime.
                val its = soundOf(output).layers.correction
                Booster.sound.run { copy(layers = layers.copy(correction = its)) }.save(prefs, output.name)
                show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .showHere()
    }

    private companion object {
        /** For three columns, in dp at the normal size of text. */
        const val LEAST_WIDTH = 300
    }
}
