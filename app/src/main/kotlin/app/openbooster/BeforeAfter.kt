// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import kotlin.math.abs
import kotlin.math.pow

/** Records the phone's speaker without and with the booster, to listen to both afterwards. [sample] must be ready to use at once. */
class BeforeAfter(context: Context, out: SoundOut, private val sample: () -> FloatArray, onUpdate: () -> Unit) : SoundTest(context, out, onUpdate) {
    var before: FloatArray? = null
        private set
    var after: FloatArray? = null
        private set
    /** How much louder the second one is, in dB. */
    var gain = 0f
        private set
    override val boosted get() = true
    override val speakerOnly get() = true

    private val clips = List(2) { mutableListOf<ShortArray>() }
    private var into: MutableList<ShortArray>? = null
    /** Whether the user had paused the booster, or null while this hasn't touched it. */
    private var wasPaused: Boolean? = null

    fun forget() {
        before = null
        after = null
    }

    override fun begin() {
        forget()
        clips.forEach { it.clear() }
        into = null
        val sound = sample()
        wasPaused = Booster.bypassed
        Booster.compare(true)
        if (!play(ClipWave(sound, loop = true))) return
        after(SETTLE_MS) { into = clips[0] }
        after(SETTLE_MS + CLIP_MS) {
            into = null
            Booster.compare(false)
        }
        after(2 * SETTLE_MS + CLIP_MS) { into = clips[1] }
        after(2 * (SETTLE_MS + CLIP_MS)) {
            into = null
            keep()
        }
    }

    private fun keep() {
        val levels = clips.map { clip -> powerDb(clip.sumOf { 10.0.pow(Microphone.level(it) / 10.0) } / maxOf(1, clip.size)) }
        if (levels[0] < Meter.SILENCE + 5) return finish(State.SILENT)
        gain = levels[1] - levels[0]
        val peak = clips.maxOf { clip -> clip.maxOfOrNull { block -> block.maxOf { abs(it.toInt()) } } ?: 1 }
        // Both by the same amount, or the difference would be gone.
        val scale = minOf(0.5f / maxOf(1, peak), 10f / 32768)
        val (a, b) = clips.map { clip ->
            val all = FloatArray(clip.sumOf { it.size })
            clip.fold(0) { at, block ->
                for (i in block.indices) all[at + i] = block[i] * scale
                at + block.size
            }
            val edge = Microphone.RATE / 50
            for (i in 0 until minOf(edge, all.size / 2)) {
                all[i] *= i / edge.toFloat()
                all[all.size - 1 - i] *= i / edge.toFloat()
            }
            all
        }
        before = a
        after = b
        finish(State.DONE)
    }

    override fun heard(block: ShortArray, time: Long) {
        into?.add(block)
    }

    override fun clean() {
        clips.forEach { it.clear() }
        wasPaused?.let(Booster::compare)
        wasPaused = null
    }

    private companion object {
        const val SETTLE_MS = 900L
        /** About once through the music. */
        const val CLIP_MS = 5500L
    }
}
