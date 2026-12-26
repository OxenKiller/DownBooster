// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Finds a better sound by asking what bothers the user. Each answer is heard at once, can be compared
 * with before, and is then made stronger or weaker until it is right.
 */
class GuidedActivity : PageActivity() {
    private var attempt: Attempt? = null
    private var hearsBefore = false
    /** The sound when this screen was opened, to undo everything. */
    private var start: Sound? = null
    /** Each device has its own sound, so changing it ends the attempt. */
    private var place = ""
    private var kept = 0
    /** What "Quiet and loud" was before the attempt, as Clear voices can be a part of it. */
    private var leveling = Leveling.OFF

    /** For when the phone is turned in the middle of an attempt. */
    private class Before(val attempt: Attempt?, val hearsBefore: Boolean, val start: Sound?, val place: String, val kept: Int, val leveling: Leveling)

    override fun onRetainNonConfigurationInstance(): Any = Before(attempt, hearsBefore, start, place, kept, leveling)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = openPage(R.fraction.guided_title)
        place = placeNow()
        start = Booster.sound
        (lastNonConfigurationInstance as? Before)?.let {
            attempt = it.attempt
            hearsBefore = it.hearsBefore
            start = it.start
            place = it.place
            kept = it.kept
            leveling = it.leveling
        }

        val status = note(page, R.string.guided_no_music)
        val turnOn = button(page, { say(R.string.guided_turn_on) }) { set(Booster.sound.copy(eqOn = true)) }
        val ask = box(page)
        val help = box(page)

        // First: what is wrong?
        val question = heading(ask.id)
        note(ask.id, R.string.guided_hint)
        for (region in Region.entries) {
            heading(ask.id).text = say(region.label)
            for (complaint in Complaint.entries.filter { it.region == region }) {
                button(ask.id, { say(complaint.label) }, { Booster.sound.eqOn }) { begin(complaint) }
            }
        }
        button(ask.id, { say(R.string.guided_undo_all) }, { kept > 0 }) { undoAll() }
        button(ask.id, { say(R.string.together_done) }) { finish() }

        // Then: is it better?
        val title = heading(help.id)
        val about = note(help.id, R.string.guided_hint)
        val graph = EqView(this, null).apply {
            isEnabled = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO // The text below says it.
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (180 * resources.displayMetrics.density).toInt())
        }
        help.addView(graph)
        val changes = note(help.id, R.string.guided_hint)
        button(help.id, { say(if (hearsBefore) R.string.guided_hear_after else R.string.guided_hear_before) }) {
            hearsBefore = !hearsBefore
            play()
        }.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        note(help.id, R.string.guided_better).apply { textSize = 18f; setTextColor(themeColor(R.attr.obText)) }
        button(help.id, { say(R.string.guided_keep) }) { end(keep = true) }
        button(help.id, { say(R.string.guided_more) }, { attempt?.canGrow == true }) { answer(more = true) }
        button(help.id, { say(R.string.guided_less) }, { attempt?.canShrink == true }) { answer(more = false) }
        button(help.id, { say(R.string.guided_wrong) }) { end(keep = false) }
        val voices = button(help.id, { say(R.string.guided_clear_voices) }) { set(Booster.sound.clearVoices(true)) }

        updates += update@{
            if (place != placeNow()) {
                attempt = null
                place = placeNow()
                start = Booster.sound
                kept = 0
            }
            val now = attempt
            val bands = Booster.eqBands
            status.visibility = if (audio.isMusicActive) View.GONE else View.VISIBLE
            turnOn.visibility = if (Booster.sound.eqOn) View.GONE else View.VISIBLE
            ask.visibility = if (now == null) View.VISIBLE else View.GONE
            help.visibility = if (now == null) View.GONE else View.VISIBLE
            question.put(say(if (kept == 0) R.string.guided_question else R.string.guided_question_again))
            if (now == null || bands == null) return@update

            title.put(say(now.complaint.label))
            about.put(say(now.complaint.about))
            val after = now.after(Booster.sound, bands)
            if (graph.bands.hz != bands.hz) graph.bands = bands
            graph.gains = after.eq
            graph.selected = -1
            graph.other = now.eq
            val lines = now.changes(after, bands).map { (zone, db) -> say(R.string.setting, say(zone.label), say(R.string.db, db)) } +
                now.bassChange(after).map { (name, from, to) -> say(R.string.guided_bass, say(name), from, to) }
            changes.put(if (lines.isEmpty()) say(R.string.guided_nothing) else say(R.string.guided_changes) + "\n" + lines.joinToString("\n"))
            voices.visibility = if (now.complaint == Complaint.QUIET_VOICES && Effects.canClearVoices && !Booster.sound.clearVoices) View.VISIBLE else View.GONE
        }
    }

    private fun placeNow() = "${Booster.output}:${Booster.device}:${Booster.eqBands?.hz?.size}"

    private fun box(parent: Int) = LinearLayout(this).apply {
        id = View.generateViewId()
        orientation = LinearLayout.VERTICAL
        this@GuidedActivity.findViewById<ViewGroup>(parent).addView(this)
    }

    private fun heading(parent: Int): TextView = note(parent, R.fraction.guided_title).apply {
        textSize = 20f
        setTextColor(themeColor(R.attr.obText))
        isAccessibilityHeading = true
    }

    private fun begin(complaint: Complaint) {
        val bands = Booster.eqBands ?: return toast(R.fraction.eq_missing)
        val sound = Booster.sound
        val eq = sound.eq.takeIf { it.size == bands.hz.size } ?: bands.hz.map { 0f }
        attempt = Attempt(complaint, eq, sound.bass, sound.subBass, Booster.output == Output.SPEAKER)
        leveling = sound.leveling
        hearsBefore = false
        play()
        moved(say(complaint.label))
    }

    private fun answer(more: Boolean) {
        attempt?.change(more)
        hearsBefore = false
        play()
    }

    private fun play() {
        val now = attempt ?: return
        val bands = Booster.eqBands ?: return
        set(if (hearsBefore) now.before(Booster.sound) else now.after(Booster.sound, bands))
        show()
    }

    private fun end(keep: Boolean) {
        hearsBefore = !keep
        play()
        if (!keep) set(Booster.sound.leveled(leveling))
        attempt = null
        if (keep) kept++
        show()
        moved(say(if (keep) R.string.guided_kept else R.string.guided_put_back))
    }

    private fun undoAll() {
        val before = start ?: return
        set(before.copy(boost = Booster.sound.boost))
        kept = 0
        show()
        moved(say(R.string.guided_put_back))
    }

    /** The page now shows something else: go to its top, and tell people who can't see it. */
    private fun moved(news: String) {
        findViewById<View>(R.id.scroll).scrollTo(0, 0)
        findViewById<TextView>(R.id.heading).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            text = news
        }
    }
}
