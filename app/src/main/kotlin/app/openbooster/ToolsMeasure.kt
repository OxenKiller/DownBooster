// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.AlertDialog
import android.os.SystemClock
import android.view.Gravity
import android.view.View

/** The tools that listen, with the microphone or the user's own ears. */
abstract class ToolsMeasure : ToolsPage() {
    private fun trouble(test: SoundTest) = when (test.state) {
        SoundTest.State.FAILED -> R.string.tools_test_failed
        SoundTest.State.SILENT -> R.string.check_silent
        SoundTest.State.UNCLEAR -> R.string.tools_unclear
        SoundTest.State.TOO_LOUD -> R.string.tools_too_loud
        else -> null
    }?.let { say(it) }

    // The boost where the speaker is at its limit

    private val limit by lazy { BoostLimit(this, out, ::testChanged) }

    /** The best maximum, but at least the lowest that Settings offers. */
    private val useful get() = maxOf(limit.best?.first ?: 0, BoostPage.MAX_BOOSTS.first())

    protected fun addLimit(card: Int) {
        note(card, R.string.tools_limit_hint)
        testButton(card, limit, R.string.tools_start)
        report(card) {
            val best = limit.best
            when {
                limit.running -> limit.trying?.let { say(R.string.tools_limit_trying, say(R.string.db, it.toFloat())) } ?: say(R.string.tools_room)
                limit.state != SoundTest.State.DONE || best == null -> trouble(limit).orEmpty()
                else -> {
                    val louder = say(R.string.db, best.second)
                    limit.gains.drop(1).joinToString("\n") { (boost, gain) ->
                        say(R.string.tools_limit_step, say(R.string.db, boost.toFloat()), say(R.string.db, gain))
                    } + "\n\n" + when {
                        best.first == 0 -> say(R.string.tools_limit_none)
                        limit.found -> say(R.string.tools_limit_found, say(R.string.db, best.first.toFloat()), louder)
                        else -> say(R.string.tools_limit_above, louder)
                    }
                }
            }
        }
        val offer = button(card, { say(R.string.tools_limit_use, say(R.string.db, useful.toFloat())) }) {
            Booster.changeSettings(maxBoost = useful)
            toast(R.string.tools_limit_used)
        }
        update(card) {
            offer.visibility = if (limit.state == SoundTest.State.DONE && limit.found && useful < Booster.maxBoost) View.VISIBLE else View.GONE
        }
        note(card, R.string.check_privacy)
    }

    // Tuning the speaker

    private val speaker by lazy { SpeakerTuning(this, out, ::testChanged) }

    protected fun addSpeaker(card: Int) {
        note(card, R.string.tools_speaker_hint)
        testButton(card, speaker, R.string.tools_start)
        report(card) {
            when {
                speaker.running -> say(R.string.tools_listening)
                speaker.state == SoundTest.State.DONE -> say(R.string.tools_speaker_done)
                else -> trouble(speaker).orEmpty()
            }
        }
        suggestion(card) { speaker.curve }
        note(card, R.string.tools_privacy)
    }

    // Comparing one's hearing

    private val hearing = HearingCheck()

    protected fun addHearing(card: Int) {
        note(card, R.string.tools_hearing_hint)
        playButton(card, Play.HEARING, R.string.tools_start) {
            hearing.begin()
            nextTone()
        }
        button(card, { say(R.string.tools_hearing_heard) }, { sounding == Play.HEARING }) {
            if (!hearing.noticed()) toast(R.string.tools_hearing_early)
            nextTone()
        }
        report(card) {
            when {
                sounding == Play.HEARING -> say(R.string.tools_hearing_progress, hearing.done + 1, HearingCheck.COUNT)
                !hearing.finished -> ""
                hearing.unsure -> say(R.string.tools_hearing_done) + " " + say(R.string.tools_hearing_unsure)
                else -> say(R.string.tools_hearing_done)
            }
        }
        suggestion(card) { if (hearing.finished) hearing.curve else emptyList() }
    }

    private fun nextTone() = if (hearing.finished) stopSound() else play(Play.HEARING, hearing.next())

    // Before and after

    private val clips by lazy { BeforeAfter(this, out, { sample.plain }, ::testChanged) }

    protected fun addClips(card: Int) {
        note(card, R.string.tools_clips_hint)
        testButton(card, clips, R.string.tools_clips_record) {
            AlertDialog.Builder(this).setTitle(R.string.tools_clips_ask).setMessage(say(R.string.tools_clips_ask_about))
                .setPositiveButton(R.string.voice_record) { _, _ -> prepare({ sample.plain }) { start(clips) } }
                .setNegativeButton(android.R.string.cancel, null).showHere()
        }
        report(card) {
            when {
                clips.running -> say(R.string.tools_clips_recording)
                clips.after != null -> say(R.string.tools_clips_done, say(R.string.db, clips.gain))
                else -> trouble(clips).orEmpty()
            }
        }
        fun clip(what: Play, label: Int, sound: () -> FloatArray?) = playButton(card, what, label, { sound() != null && !clips.running }) {
            sound()?.let { play(what, ClipWave(it, loop = false)) }
        }
        clip(Play.CLIP_BEFORE, R.string.tools_clips_before) { clips.before }
        clip(Play.CLIP_AFTER, R.string.tools_clips_after) { clips.after }
    }

    // How late Bluetooth is

    private val delay by lazy { DelayTest(this, out, ::testChanged) }
    private var flashAfter = 200

    protected fun addDelay(card: Int) {
        note(card, R.string.tools_delay_hint)
        testButton(card, delay, R.string.tools_delay_start) { if (elsewhere()) start(delay) }
        report(card) {
            val ms = delay.delayMs
            when {
                delay.running -> say(if (delay.second) R.string.tools_delay_second else R.string.tools_delay_first)
                delay.state == SoundTest.State.DONE && ms != null -> say(R.string.tools_delay_result, ms)
                delay.state == SoundTest.State.UNCLEAR -> say(R.string.tools_delay_unclear)
                else -> trouble(delay).orEmpty()
            }
        }
        note(card, R.string.tools_eye_hint)
        val light = note(card, R.string.tools_eye_light)
        light.gravity = Gravity.CENTER
        light.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        val dark = light.currentTextColor
        fun shine(on: Boolean) {
            light.setBackgroundColor(themeColor(if (on) R.attr.obAccent else R.attr.obTrack))
            light.setTextColor(if (on) themeColor(R.attr.obBackground) else dark)
        }
        shine(false)
        playButton(card, Play.EYE, R.string.tools_eye_start) {
            val beep = BeepWave.chirp(ms = 25, level = 0.12f)
            play(Play.EYE, BeepWave(out, beep, SoundOut.RATE) { time ->
                handler.post {
                    val wait = (time - System.nanoTime()) / 1_000_000 + flashAfter
                    handler.postAtTime({ shine(started && sounding == Play.EYE) }, SystemClock.uptimeMillis() + maxOf(0, wait))
                    handler.postAtTime({ shine(false) }, SystemClock.uptimeMillis() + maxOf(0, wait) + 90)
                }
            })
        }
        slider(card, R.string.tools_eye_delay, 0..700, 10, { flashAfter }, {
            flashAfter = it
            show()
        }) { say(R.string.tools_ms, it) }
    }

    private fun elsewhere() = (Booster.output != Output.SPEAKER).also { if (!it) toast(R.string.tools_delay_needs) }

    protected val testing get() = listOf(limit, speaker, clips, delay).any { it.running }

    override fun ended(what: Any) {
        if (what == Play.HEARING && hearing.missed()) nextTone()
    }

    override fun onStop() {
        super.onStop()
        clips.forget()
    }
}
