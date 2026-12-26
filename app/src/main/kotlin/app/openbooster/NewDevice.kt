// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.widget.Toast

/** Asks once what a device is that was never used before, and suggests a sound for it. */
object NewDevice {
    private const val ASKED = "askedDevices"
    private const val MOST = 50

    /** The device in use if it should be asked about. Then it never is again. */
    fun next(): String? {
        val place = Booster.place
        if (':' !in place || RuleGuard.on || Booster.soundForNew != 0 || Booster.knows(place)) return null
        val asked = Options.text(ASKED)?.split("\n").orEmpty()
        val name = place.replace('\n', ' ')
        if (name in asked || Rules.all.any { it.trigger == Trigger.DEVICE && it.value == place }) return null
        Options.setText(ASKED, (asked + name).takeLast(MOST).joinToString("\n"))
        return place
    }
}

/** Asks what kind of device [place] is. Headphones keep the sound as it is, because they differ too much to guess. */
fun PageActivity.askAboutDevice(place: String) {
    val kinds = listOf(R.string.preset_icon_headphones to null, R.string.preset_small_speaker to "small_speaker", R.string.preset_tv to "tv", R.string.preset_car to "car")
    Ask(this).setTitle(say(R.string.device_new, RuleDevices.name(place)))
        .setItems(kinds.map { say(it.first) }.toTypedArray()) { _, i ->
            val key = kinds[i].second
            if (key == "car") return@setItems askCar(place)
            val preset = Presets.all(this).find { it.id == "b:$key" } ?: return@setItems
            if (Booster.place != place) return@setItems // Gone in the meantime.
            preset.on(Booster.sound).let { if (Booster.on) Booster.change(it) else Booster.correct(it) }
        }
        .setNegativeButton(R.string.not_now, null).showHere()
}

/** Offers to start the booster with the car's scene whenever [place] is connected. */
fun PageActivity.askCar(place: String) {
    Ask(this).setTitle(RuleDevices.name(place)).setMessage(R.string.car_hint)
        .setPositiveButton(android.R.string.ok) { _, _ ->
            Rules.useInCar(place)
            if (Rules.rulesPaused) Toast.makeText(this, say(R.string.rules_paused), Toast.LENGTH_LONG).show()
        }
        .setNegativeButton(android.R.string.cancel, null).showHere()
}
