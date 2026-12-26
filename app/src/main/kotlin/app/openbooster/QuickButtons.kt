// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.Activity
import android.text.InputFilter
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import org.json.JSONException
import org.json.JSONObject

/** The quick volume buttons of the Boost page, whose values and names the user can change by holding them. */
object QuickButtons {
    private const val SAVED = "quickButtons"
    private const val LONGEST = 12
    private val DEFAULTS = mapOf(
        R.id.q0 to 0, R.id.q30 to 30, R.id.q60 to 60, R.id.q100 to 100,
        R.id.q125 to 125, R.id.q150 to 150, R.id.q175 to 175, R.id.q200 to 200,
    )
    val IDS = DEFAULTS.keys

    private var read: Pair<String?, Map<Int, Pair<Int, String>>>? = null

    /** Percent and name by view. They are saved by place, because ids change with every version of the app. */
    private val own: Map<Int, Pair<Int, String>>
        get() {
            val text = Controls.text(SAVED)
            read?.let { if (it.first == text) return it.second }
            val new = try {
                val json = JSONObject(text ?: "{}")
                IDS.withIndex().mapNotNull { (i, id) ->
                    json.optJSONObject("$i")?.let { id to (it.getInt("percent").coerceIn(0, 200) to it.optString("name").take(LONGEST)) }
                }.toMap()
            } catch (e: JSONException) {
                emptyMap()
            }
            read = text to new
            return new
        }

    /** Up to 100 is media volume, above that is boost. */
    fun percent(id: Int) = own[id]?.first ?: DEFAULTS.getValue(id)

    /** Writes the names on the buttons, wherever they are shown. */
    fun name(screen: Activity) {
        for (id in IDS) {
            val button = screen.findViewById<Button>(id) ?: continue // Left out of the page.
            val percent = percent(id)
            val name = own[id]?.second.orEmpty().ifEmpty {
                screen.say(if (percent == 0) R.fraction.mute else if (percent == 200) R.fraction.max else R.string.percent, percent)
            }
            if (button.text.toString() != name) button.text = name
        }
    }

    fun edit(screen: PageActivity, id: Int) {
        val now = percent(id)
        val percent = EditText(screen).apply {
            hint = screen.say(R.string.quick_percent)
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(3))
            setText(now.toString())
        }
        val name = EditText(screen).apply {
            hint = screen.say(R.string.name)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(LONGEST))
            setText(own[id]?.second)
        }
        val space = (20 * screen.resources.displayMetrics.density).toInt()
        val dialog = Ask(screen)
            .setTitle(R.string.quick_edit)
            .setMessage(screen.say(R.string.quick_edit_hint))
            .setView(LinearLayout(screen).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(space, 0, space, 0)
                addView(percent)
                addView(name)
            })
            .setPositiveButton(screen.say(R.fraction.save)) { _, _ ->
                save(id, (percent.text.toString().toIntOrNull() ?: now).coerceIn(0, 200) to name.text.toString().trim())
            }
            .setNeutralButton(R.string.check_original) { _, _ -> save(id, null) }
            .setNegativeButton(android.R.string.cancel, null)
        with(screen) { dialog.showHere() }
    }

    private fun save(id: Int, value: Pair<Int, String>?) {
        val all = if (value == null) own - id else own + (id to value)
        val json = JSONObject()
        IDS.forEachIndexed { i, its ->
            all[its]?.let { (percent, name) -> json.put("$i", JSONObject().put("percent", percent).put("name", name)) }
        }
        Controls.setText(SAVED, json.toString())
    }
}
