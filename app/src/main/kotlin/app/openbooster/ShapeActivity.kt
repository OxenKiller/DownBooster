// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.AlertDialog
import android.os.Bundle

/** The finer controls of the sound, in a few cards. */
class ShapeActivity : PageActivity() {
    private val shape get() = Booster.sound.shape

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = openPage(R.string.shape_title)
        if (!Effects.canClearVoices) {
            note(page, R.string.shape_missing)
            return
        }
        val hint = note(page, R.string.shape_hint)
        update(page) {
            hint.put(say(when {
                !Booster.sound.eqOn -> R.string.shape_eq_off
                Effects.refusesRanges -> R.string.shape_refused
                else -> R.string.shape_hint
            }))
        }
        addLevels(page)
        addTone(page)
        addBass(page)
        addWidth(page)
        addEars(page)
        addLimiter(page)
        button(page, { say(R.string.shape_reset) }) {
            AlertDialog.Builder(this).setTitle(R.string.shape_reset).setMessage(say(R.string.shape_reset_sure))
                .setPositiveButton(R.string.shape_reset_yes) { _, _ -> set(Booster.sound.copy(voices = false, shape = Shape())) }
                .setNegativeButton(android.R.string.cancel, null).show()
        }
    }

    private fun change(new: Shape) {
        set(Booster.sound.copy(shape = new))
        // The effect follows a moment later, and only then can its values be read.
        handler.removeCallbacks(showLater)
        handler.postDelayed(showLater, 300)
    }

    private val showLater = Runnable { if (started) show() }

    private fun percent(value: Int) = say(R.string.percent, value)

    private fun addLevels(page: Int) {
        val card = group(page, "shapeLevels", R.string.shape_level_title, R.drawable.ic_volume) { say(Booster.sound.leveling.label) }
        whenOpen(card) {
            levelingChoice(card)
            choice(card, R.string.shape_soften, SOFTEN.indices.toList(), { shape.soften }, { change(shape.copy(soften = it)) }) { say(SOFTEN[it]) }
            note(card, R.string.shape_soften_about)
        }
    }

    private fun addTone(page: Int) {
        val card = group(page, "shapeTone", R.string.shape_tone_title, R.drawable.ic_look) { say(R.string.shape_tone_about) }
        whenOpen(card) {
            slider(card, R.string.shape_tilt, -100..100, 10, { shape.tilt }, { change(shape.copy(tilt = it)) }) {
                when {
                    it < 0 -> say(R.string.shape_tilt_warm, -it)
                    it > 0 -> say(R.string.shape_tilt_bright, it)
                    else -> say(R.string.shape_tone_neutral)
                }
            }
            note(card, R.string.shape_tilt_about)
            slider(card, R.string.shape_body, -100..100, 10, { shape.body }, { change(shape.copy(body = it)) }) {
                when {
                    it < 0 -> say(R.string.shape_body_less, -it)
                    it > 0 -> say(R.string.shape_body_more, it)
                    else -> say(R.string.shape_tone_neutral)
                }
            }
            note(card, R.string.shape_body_about)
            slider(card, R.string.shape_air, 0..100, 10, { shape.air }, { change(shape.copy(air = it)) }, format = ::percent)
            note(card, R.string.shape_air_about)
            choice(card, R.string.shape_cleanup, Cleanup.entries.indices.toList(), { shape.cleanup.ordinal }, {
                change(shape.copy(cleanup = Cleanup.entries[it]))
            }) { say(Cleanup.entries[it].label) }
            note(card, R.string.shape_cleanup_about)
        }
    }

    private fun addBass(page: Int) {
        val card = group(page, "shapeBass", R.string.shape_bass_title, R.drawable.ic_media) { say(R.string.shape_bass_about) }
        whenOpen(card) {
            slider(card, R.string.shape_tight, 0..100, 10, { shape.tight }, { change(shape.copy(tight = it)) }, format = ::percent)
            note(card, R.string.shape_tight_about)
            slider(card, R.string.shape_bass_hz, Shape.BASS_RANGE_HZ, 20, { shape.bassHz }, { change(shape.copy(bassHz = it)) }) {
                say(R.string.hz, it.toString())
            }
            note(card, R.string.shape_bass_hz_about)
            toggle(card, R.string.shape_ease_bass, { shape.easeBass }) { change(shape.copy(easeBass = it)) }
            note(card, R.string.shape_ease_bass_about)
            toggle(card, R.string.shape_fuller, { Comfort.fuller }) { Comfort.fuller = it }
            note(card, R.string.shape_fuller_about)
        }
    }

    private fun addWidth(page: Int) {
        val card = group(page, "shapeWidth", R.string.shape_wide_title, R.drawable.ic_apps) { say(R.string.shape_wide_about) }
        whenOpen(card) {
            note(card, R.string.shape_wide_hint)
            slider(card, R.string.shape_wide_low, Shape.WIDE_RANGE, 10, { shape.wideLow }, { change(shape.copy(wideLow = it)) }, format = ::percent)
            slider(card, R.string.shape_wide_voices, Shape.WIDE_RANGE, 10, { shape.wideVoices }, { change(shape.copy(wideVoices = it)) }, format = ::percent)
            slider(card, R.string.shape_wide_high, Shape.WIDE_RANGE, 10, { shape.wideHigh }, { change(shape.copy(wideHigh = it)) }, format = ::percent)
        }
    }

    private fun addEars(page: Int) {
        val card = group(page, "shapeEars", R.string.shape_ears_title, R.drawable.ic_timer) { say(R.string.shape_ears_about) }
        whenOpen(card) {
            toggle(card, R.string.shape_slow_rise, { Comfort.slowRise }) { Comfort.slowRise = it }
            note(card, R.string.shape_slow_rise_about)
            choice(card, R.string.shape_rest_after, REST_AFTER, { Comfort.restAfter }, { Comfort.restAfter = it }) {
                if (it > 0) say(R.string.shape_rest_minutes, it) else say(R.string.off)
            }
            val rest = note(card, R.string.shape_rest_about)
            update(card) {
                val now = Comfort.resting()?.let { " " + say(R.string.shape_rest_now, say(R.string.db, it)) }.orEmpty()
                rest.put(say(R.string.shape_rest_about) + now)
            }
        }
    }

    private fun addLimiter(page: Int) {
        val card = group(page, "shapeLimiter", R.string.shape_limiter_title, R.drawable.ic_gear) { say(shape.limiting.label) }
        whenOpen(card) {
            choice(card, R.string.shape_limiter, Limiting.entries.indices.toList(), { shape.limiting.ordinal }, {
                change(shape.copy(limiting = Limiting.entries[it]))
            }) { say(Limiting.entries[it].label) }
            note(card, R.string.shape_limiter_about)
            toggle(card, R.string.shape_headroom, { shape.headroom }) { change(shape.copy(headroom = it)) }
            note(card, R.string.shape_headroom_about)
        }

        val expert = group(page, "shapeExpert", R.string.shape_expert_title, R.drawable.ic_help) { say(R.string.shape_expert_about) }
        whenOpen(expert) {
            fun ms(value: Int) = if (value > 0) say(R.string.shape_ms, value.toFloat()) else say(R.string.automatic)
            slider(expert, R.string.shape_attack, Shape.ATTACK_MS, 5, { shape.attack }, { change(shape.copy(attack = it)) }, format = ::ms)
            slider(expert, R.string.shape_release, Shape.RELEASE_MS, 50, { shape.release }, { change(shape.copy(release = it)) }, format = ::ms)
            note(expert, R.string.shape_attack_about)
            val values = note(expert, R.string.shape_values_none)
            values.setTextIsSelectable(true)
            update(expert) { values.put(values()) }
        }
    }

    /** Read back from the phone, so it is what really happens. */
    private fun values(): String {
        val real = Booster.holding ?: return say(R.string.shape_values_none)
        val lines = mutableListOf(say(R.string.shape_values_frame, real.frameMs))
        fun line(name: String, on: Boolean, threshold: Float, ratio: Float, attack: Float, release: Float, lift: Float) {
            lines += if (on) say(R.string.shape_values_line, name, threshold, ratio, attack, release, lift) else say(R.string.shape_values_idle, name)
        }
        var from = 0f
        for (range in real.ranges) {
            val name = say(R.string.shape_values_range, from, range.cutoffFrequency)
            line(name, range.isEnabled, range.threshold, range.ratio, range.attackTime, range.releaseTime, range.postGain)
            from = range.cutoffFrequency
        }
        real.limiter.run { line(say(R.string.shape_limiter), isEnabled, threshold, ratio, attackTime, releaseTime, postGain) }
        return lines.joinToString("\n\n")
    }

    private companion object {
        val SOFTEN = listOf(R.string.off, R.string.shape_light, R.string.shape_medium, R.string.shape_strong)
        val REST_AFTER = listOf(0, 30, 45, 60, 90, 120)
    }
}
