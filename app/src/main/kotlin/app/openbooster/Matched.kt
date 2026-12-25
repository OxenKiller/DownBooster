// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import kotlin.math.log10
import kotlin.math.pow

/**
 * The original at about the loudness of the boosted sound, because louder always seems better. The
 * original is kept at the same boost without the equalizer, bass and the rest. How loud that is can
 * only be estimated, so whatever isn't certain makes it quieter, never louder.
 */
object Matched {
    private val HZ = listOf(63f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f)
    /** Roughly how much each of [HZ] adds to the loudness of music. */
    private val WEIGHTS = listOf(0.04f, 0.08f, 0.13f, 0.16f, 0.18f, 0.19f, 0.14f, 0.08f)
    /** Evening out quiet and loud holds loud sound back by about this much. */
    private const val HELD_DB = 8f
    private const val MARGIN_DB = 1f
    /** For those who can't hold: screen readers and keyboards. */
    private const val LISTEN_MS = 4000L

    fun original(s: Sound) = Sound(boost = s.boost - louder(s), balance = s.balance)

    /** By how much the plain sound would be louder than [s] at the same boost, in dB. Never below 0. */
    private fun louder(s: Sound): Float {
        if (s == Sound(boost = s.boost, balance = s.balance)) return 0f
        val shaped = s.layers.both(s.eq, Booster.eqBands?.hz.orEmpty(), HZ).zip(HZ) { db, hz -> db + s.shape.gainAt(hz, s.shape.easedDb(s.boost)).toFloat() }
        val room = if (s.shape.headroom) maxOf(0f, shaped.max()) + (s.bass + s.subBass) / 100f * Booster.bassDb else 0f
        val change = 10 * log10(shaped.zip(WEIGHTS) { db, weight -> weight * 10f.pow(db / 10) }.sum() / WEIGHTS.sum()) - room
        return maxOf(0f, -change) + MARGIN_DB + (if (s.leveling != Leveling.OFF) HELD_DB else 0f) + s.shape.soften
    }

    private fun start(v: View) {
        when {
            !Booster.on || Booster.bypassed -> QuickAction.tell(v.context, R.string.matched_needs)
            // LoudnessEnhancer can only make sound louder.
            Booster.activeEngine == Engine.LOUDNESS && original(Booster.sound).boost < 0 -> QuickAction.tell(v.context, R.string.matched_cant)
            else -> Booster.hearMatched(true)
        }
    }

    /** Makes [view] play the matched original for as long as it is held. */
    @SuppressLint("ClickableViewAccessibility") // Its click works too.
    fun attach(view: View) {
        val stop = Runnable { Booster.hearMatched(false) }
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.removeCallbacks(stop)
                    v.parent.requestDisallowInterceptTouchEvent(true)
                    v.isPressed = true
                    start(v)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    stop.run()
                }
            }
            true
        }
        view.setOnClickListener {
            start(it)
            it.removeCallbacks(stop)
            it.postDelayed(stop, LISTEN_MS)
        }
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                v.removeCallbacks(stop)
                if (Booster.matched) stop.run()
            }
        })
    }
}
