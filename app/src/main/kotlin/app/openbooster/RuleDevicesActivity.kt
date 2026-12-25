// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.AlertDialog
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout

/** The devices that sound plays on: names, limits, and which sound each has. */
class RuleDevicesActivity : PageActivity() {
    private lateinit var list: LinearLayout
    private var shown: List<Pair<String, String>>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = openPage(R.string.devices)
        note(page, R.string.devices_hint)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        findViewById<ViewGroup>(page).addView(list)
        button(page, { say(R.string.new_devices) }) { chooseForNew() }
        note(page, R.string.new_devices_hint)
    }

    override fun onStop() {
        super.onStop()
        if (RuleGuard.child && !isChangingConfigurations) finish() // As in ScenesActivity.
    }

    override fun show() {
        val now = RuleDevices.all.map { it to describe(it) }
        if (now != shown) {
            shown = now
            list.removeAllViews()
            for ((place, text) in now) {
                val row = layoutInflater.inflate(R.layout.setting, list, false) as Button
                row.text = text
                row.setOnClickListener { deviceMenu(place) }
                list.addView(row)
            }
        }
        super.show()
    }

    private fun describe(place: String): String {
        val name = RuleDevices.label(this, place)
        val limit = RuleDevices.limit(place)?.let { say(R.string.device_limited, say(R.string.db, it.toFloat())) }
        val now = if (place == Booster.place) say(R.string.side_now) else null
        val others = RuleDevices.sharing(place).size.takeIf { it > 0 }?.let { say(R.string.device_shared, it) }
        return (listOf(name) + listOfNotNull(now, limit, others)).joinToString(" · ")
    }

    private fun deviceMenu(place: String) {
        val named = ':' in place
        val actions = buildList<Pair<Int, () -> Unit>> {
            add(R.string.device_limit to { chooseLimit(place) })
            add(R.string.device_copy to {
                choose(R.string.device_copy, RuleDevices.all - place) { from ->
                    Booster.copySound(from, place)
                    toast(R.string.together_done)
                }
            })
            if (named) {
                add(R.string.rename to { askName(R.string.rename, null, RuleDevices.name(place)) { RuleDevices.rename(place, it) } })
                add(R.string.device_merge to {
                    val others = RuleDevices.all.filter { ':' in it && it != place }
                    if (others.isEmpty()) toast(R.string.device_no_other)
                    else choose(R.string.device_merge, others) { other -> sure(place, R.string.device_merge_sure, R.string.device_merge) { RuleDevices.merge(place, other) } }
                })
                if (RuleDevices.sharing(place).isNotEmpty()) add(R.string.device_separate to { RuleDevices.separate(place) })
                add(R.string.delete to { sure(place, R.string.device_forget, R.string.delete) { RuleDevices.forget(place) } })
            }
        }
        AlertDialog.Builder(this).setTitle(RuleDevices.label(this, place))
            .setItems(actions.map { say(it.first) }.toTypedArray()) { _, i -> actions[i].second() }
            .setNegativeButton(android.R.string.cancel, null).showHere()
    }

    private fun sure(place: String, text: Int, button: Int, action: () -> Unit) {
        AlertDialog.Builder(this).setTitle(RuleDevices.label(this, place)).setMessage(say(text))
            .setPositiveButton(button) { _, _ -> action() }
            .setNegativeButton(android.R.string.cancel, null).showHere()
    }

    private fun choose(title: Int, places: List<String>, action: (String) -> Unit) {
        AlertDialog.Builder(this).setTitle(title)
            .setItems(places.map { RuleDevices.label(this, it) }.toTypedArray()) { _, i -> action(places[i]) }
            .setNegativeButton(android.R.string.cancel, null).showHere()
    }

    private fun chooseLimit(place: String) {
        val limits = listOf(null, 0, 3, 6, 9, 12, 15, 20)
        AlertDialog.Builder(this).setTitle(R.string.device_limit)
            .setItems(limits.map { if (it == null) say(R.string.device_no_limit) else say(R.string.db, it.toFloat()) }.toTypedArray()) { _, i ->
                RuleDevices.setLimit(place, limits[i])
            }
            .setNegativeButton(android.R.string.cancel, null).showHere()
    }

    private fun chooseForNew() {
        val options = listOf(R.string.new_as_kind, R.string.new_as_now, R.string.new_flat)
        AlertDialog.Builder(this).setTitle(R.string.new_devices)
            .setSingleChoiceItems(options.map { say(it) }.toTypedArray(), Booster.soundForNew) { dialog, i ->
                Booster.soundForNew = i
                toast(R.string.together_done)
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null).showHere()
    }
}
