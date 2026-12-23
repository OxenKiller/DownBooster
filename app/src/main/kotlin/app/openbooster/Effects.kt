// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.media.AudioManager
import android.media.AudioTrack
import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.util.Log
import kotlin.math.abs
import kotlin.math.pow

enum class Kind(val label: Int) {
    BOOST(R.string.boost), EQUALIZER(R.string.equalizer), BASS(R.string.bass), SURROUND(R.string.surround)
}

enum class Problem(val text: Int) {
    /** The phone refused the effect or ignored its settings. */
    FAILED(R.string.effect_failed),
    /** Another app took control of the effect. */
    TAKEN(R.string.effect_taken),
    /** Android may ignore global effects until it restarts, without telling us. */
    BLOCKED(R.string.effect_blocked),
}

/** Which effect does the boosting. */
enum class Engine(val label: Int) {
    AUTO(R.string.automatic), LOUDNESS(R.string.loudness_enhancer), DYNAMICS(R.string.dynamics_processing)
}

/**
 * Android's built-in effects on one audio session. Session 0 is the global output mix, so there
 * they affect whatever is playing in any app.
 */
class Effects(private val session: Int = 0, private val onProblem: () -> Unit) {
    private val active = mutableMapOf<Kind, AudioEffect>()

    private var fineGains: List<Float>? = null
    private var fineBands = emptyList<FineBand>()
    private var bassDb = 12
    private var hz = emptyList<Float>()

    /** What isn't working. Anything the phone reports as failed must end up here. */
    val problems = sortedMapOf<Kind, Problem>()

    /** The effect that is boosting now, or null. */
    val engine: Engine?
        get() = when (active[Kind.BOOST]) {
            is LoudnessEnhancer -> Engine.LOUDNESS
            is DynamicsProcessing -> Engine.DYNAMICS
            else -> null
        }

    /** True when the virtualizer is on, but Android isn't using it on the current output. */
    @Suppress("DEPRECATION")
    val surroundIdle: Boolean
        get() = try {
            val fx = active[Kind.SURROUND] as Virtualizer?
            fx != null && fx.enabled && fx.virtualizationMode == Virtualizer.VIRTUALIZATION_MODE_OFF
        } catch (e: RuntimeException) {
            false
        }

    /** [bassDb] is how strong bass and sub-bass are at 100%. [hz] are the frequencies of the equalizer curve. */
    fun apply(wanted: Sound, engine: Engine, bassDb: Int, hz: List<Float>) {
        val sound = if (wanted.eqOn) wanted else Sound(boost = wanted.boost)
        this.bassDb = bassDb
        this.hz = hz
        // Always on, even at 0 dB, so an unsupported phone is noticed straight away.
        use(Kind.BOOST, true) { boost(sound, engine) }
        // DynamicsProcessing does these as well. That matters because Android silently suspends
        // global Equalizer, BassBoost and LoudnessEnhancer effects while a music player has
        // effects of its own, but never DynamicsProcessing.
        val separate = active[Kind.BOOST] !is DynamicsProcessing
        use(Kind.EQUALIZER, separate && sound.eq.any { it != 0f }) { equalize(sound.eq) }
        use(Kind.BASS, separate && sound.bass > 0) {
            val fx = active[Kind.BASS] as BassBoost? ?: BassBoost(0, session).also { keep(Kind.BASS, it) }
            fx.setStrength((sound.bass * 10 * bassDb / MAX_BASS_DB).toShort())
            check(fx.roundedStrength > 0) { "Strength ignored" }
        }
        use(Kind.SURROUND, sound.surround > 0) { surround(sound.surround) }
    }

    /** Turns everything off without forgetting it, to hear the original sound. */
    fun bypass(on: Boolean) = active.values.forEach { it.enabled = !on }

    fun release() {
        active.values.forEach { it.release() }
        active.clear()
        problems.clear()
    }

    /** Applies one effect, or drops it when it isn't [wanted]. */
    private fun use(kind: Kind, wanted: Boolean, configure: () -> Unit) {
        if (!wanted) {
            drop(kind)
            problems.remove(kind)
            return
        }
        try {
            configure()
            enable(active.getValue(kind))
            problems.remove(kind)
        } catch (e: RuntimeException) {
            Log.w(TAG, "$kind failed", e)
            problems[kind] = if (active[kind].lostControl()) Problem.TAKEN else Problem.FAILED
            drop(kind)
        }
    }

    private fun AudioEffect?.lostControl() = try {
        this != null && !hasControl()
    } catch (e: IllegalStateException) {
        false
    }

    private fun enable(fx: AudioEffect) {
        check(fx.setEnabled(true) == AudioEffect.SUCCESS && fx.enabled) { "Not enabled" }
        check(fx.hasControl()) { "No control" }
    }

    private fun keep(kind: Kind, fx: AudioEffect) {
        active[kind] = fx
        fx.setControlStatusListener { _, granted ->
            if (active[kind] !== fx) return@setControlStatusListener
            if (granted) problems.remove(kind) else problems[kind] = Problem.TAKEN
            onProblem()
        }
    }

    private fun drop(kind: Kind) {
        active.remove(kind)?.release()
    }

    private fun boost(sound: Sound, engine: Engine) {
        val current = active[Kind.BOOST]
        val wrong = (engine == Engine.LOUDNESS && current is DynamicsProcessing) ||
            (engine == Engine.DYNAMICS && current is LoudnessEnhancer)
        if (wrong) drop(Kind.BOOST)

        if (engine != Engine.DYNAMICS && active[Kind.BOOST] !is DynamicsProcessing) {
            try {
                return boostWithLoudness(sound.boost)
            } catch (e: RuntimeException) {
                if (engine == Engine.LOUDNESS || active[Kind.BOOST].lostControl()) throw e
                Log.w(TAG, "LoudnessEnhancer failed, trying DynamicsProcessing", e)
                drop(Kind.BOOST)
            }
        }
        useDynamics(sound)
    }

    private fun boostWithLoudness(db: Float) {
        val fx = active[Kind.BOOST] as LoudnessEnhancer?
            ?: LoudnessEnhancer(session).also { keep(Kind.BOOST, it) }
        val millibels = (db * 100).toInt()
        fx.setTargetGain(millibels)
        check(abs(fx.targetGain - millibels) < 1) { "Gain ignored" }
        enable(fx)
    }

    /** Boost, equalizer, bass and limiter in one effect. */
    private fun useDynamics(sound: Sound) {
        val fx = active[Kind.BOOST] as DynamicsProcessing? ?: newDynamics().also {
            fineGains = null
            keep(Kind.BOOST, it)
        }
        fx.setLimiterAllChannelsTo(
            // It reacts to average loudness, so it needs this much room to keep short peaks from
            // crackling. Untouched sound skips it.
            DynamicsProcessing.Limiter(true, sound.copy(boost = maxOf(0f, sound.boost)) != Sound(eqOn = sound.eqOn), 0, 1f, 60f, 50f, -6f, 0f)
        )
        fx.setInputGainAllChannelsTo(sound.boost)
        check(abs(fx.getInputGainByChannelIndex(0) - sound.boost) < 0.1f) { "Gain ignored" }

        // Each band is a separate call to the audio server, so send only what changed.
        val gains = fineGains(sound)
        gains.forEachIndexed { i, gain ->
            if (fineGains?.get(i) == gain) return@forEachIndexed
            fx.setPreEqBandAllChannelsTo(i, DynamicsProcessing.EqBand(true, fineBands[i].cutoff, gain))
            check(abs(fx.getPreEqBandByChannelIndex(0, i).gain - gain) < 0.1f) { "Band $i ignored" }
        }
        fineGains = gains
    }

    /**
     * Phones may change the setup without refusing it: a Pixel 10a turns 20 ms into 10 ms. So read
     * back what we really got, and ask for less if the equalizer or limiter didn't survive.
     */
    private fun newDynamics(): DynamicsProcessing {
        var failure: RuntimeException? = null
        for (frameMs in FRAMES_MS) {
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, // the only one Android itself provides
                true, FINE_BANDS, // equalizer
                false, 0, false, 0, // compressor and second equalizer unused
                true, // limiter
            ).setPreferredFrameDuration(frameMs).build()
            try {
                val fx = DynamicsProcessing(0, session, config)
                val real = fx.config
                Log.i(TAG, "DynamicsProcessing asked $frameMs ms, got ${real.preferredFrameDuration} ms, " +
                    "bands ${real.preEqBandCount}/${real.mbcBandCount}/${real.postEqBandCount}, " +
                    "in use ${real.isPreEqInUse}/${real.isMbcInUse}/${real.isPostEqInUse}, limiter ${real.isLimiterInUse}")
                if (real.isPreEqInUse && real.preEqBandCount == FINE_BANDS && real.isLimiterInUse &&
                    !real.isMbcInUse && !real.isPostEqInUse
                ) {
                    fineBands = fineBands(real.preferredFrameDuration)
                    return fx
                }
                fx.release()
            } catch (e: RuntimeException) {
                Log.w(TAG, "DynamicsProcessing refused $frameMs ms", e)
                failure = e
            }
        }
        throw failure ?: IllegalStateException("Setup ignored")
    }

    private class FineBand(val low: Float, val high: Float, val cutoff: Float)

    /**
     * DynamicsProcessing works in equal frequency steps: about 47 Hz each with 20 ms frames, 94 Hz
     * with 10 ms. Android skips a band that falls between two steps, so give every low step a band
     * of its own, and let the bands widen towards the top.
     */
    private fun fineBands(frameMs: Float): List<FineBand> {
        val rate = AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC).toFloat()
        val samples = (frameMs * rate / 1000).toInt()
        val block = if (samples.countOneBits() == 1) samples else samples.takeHighestOneBit() * 2
        val step = rate / block
        val last = block / 2
        fun ends(ratio: Float) = generateSequence(0) { maxOf(it + 1, (it * ratio).toInt()) }.takeWhile { it < last }.toList() + last
        val ends = generateSequence(1.05f) { it + 0.01f }.map(::ends).first { it.size <= FINE_BANDS }
        return List(FINE_BANDS) {
            val end = ends[minOf(it, ends.lastIndex)]
            val start = if (it == 0) 0 else ends[minOf(it, ends.lastIndex) - 1] + 1
            // A step reaches halfway to its neighbours.
            FineBand(maxOf(20f, (start - 0.5f) * step), (end + 0.5f) * step, minOf((end + 0.25f) * step, rate / 2))
        }
    }

    /** The equalizer curve and the bass boosts together, averaged over each fine band. */
    private fun fineGains(sound: Sound): List<Float> {
        val curve = hz.zip(sound.eq).takeIf { hz.isNotEmpty() && hz.size == sound.eq.size } ?: listOf(1000f to 0f)
        return fineBands.map { band ->
            val at = List(POINTS) { band.low * (band.high / band.low).pow((it + 0.5f) / POINTS) }
            val eq = Eq.interpolate(curve, at)
            at.indices.sumOf { i ->
                eq[i].toDouble() + bassDb * sound.bass / 100f / (1 + (at[i] / BASS_HZ).pow(4)) +
                    bassDb * sound.subBass / 100f / (1 + (at[i] / SUB_BASS_HZ).pow(6))
            }.toFloat() / POINTS
        }
    }

    private fun equalize(gains: List<Float>) {
        val fx = active[Kind.EQUALIZER] as Equalizer? ?: Equalizer(0, session).also { keep(Kind.EQUALIZER, it) }
        val phone = checkNotNull(bands) { "No equalizer" }
        check(fx.numberOfBands.toInt() == phone.hz.size) { "Band count changed" }
        // The phone's own equalizer may have fewer bands than the curve.
        val fitted = if (phone.hz == hz) gains else Eq.interpolate(hz.zip(gains), phone.hz).map { it.coerceIn(phone.minDb, phone.maxDb) }
        fitted.forEachIndexed { i, db ->
            val millibels = (db * 100).toInt()
            fx.setBandLevel(i.toShort(), millibels.toShort())
            check(abs(fx.getBandLevel(i.toShort()) - millibels) <= 100) { "Band $i ignored" }
        }
    }

    @Suppress("DEPRECATION") // Spatializer, the replacement, can't process other apps' audio.
    private fun surround(percent: Int) {
        val fx = active[Kind.SURROUND] as Virtualizer? ?: Virtualizer(0, session).also { keep(Kind.SURROUND, it) }
        // Some phones have a mode for their own speakers; the rest work only with headphones.
        if (!fx.forceVirtualizationMode(Virtualizer.VIRTUALIZATION_MODE_AUTO)) {
            fx.forceVirtualizationMode(Virtualizer.VIRTUALIZATION_MODE_TRANSAURAL)
        }
        fx.setStrength((percent * 10).toShort())
        check(fx.roundedStrength > 0) { "Strength ignored" }
    }

    companion object {
        private const val TAG = "OpenBooster"
        const val MAX_BASS_DB = 24
        private const val BASS_HZ = 120f
        private const val SUB_BASS_HZ = 55f

        private val types by lazy {
            try {
                AudioEffect.queryEffects().map { it.type }.toSet()
            } catch (e: RuntimeException) {
                emptySet()
            }
        }

        /** Why this phone can't do an effect, as a text to show, or null when it can. */
        fun missing(kind: Kind, dynamics: Boolean): Int? = when {
            kind == Kind.SURROUND && AudioEffect.EFFECT_TYPE_VIRTUALIZER !in types -> R.string.no_surround
            kind == Kind.BASS && !dynamics && AudioEffect.EFFECT_TYPE_BASS_BOOST !in types -> R.string.no_bass
            kind == Kind.EQUALIZER && bands == null -> R.string.eq_missing
            else -> null
        }

        /** Longer frames separate low notes better but delay the sound more. */
        private val FRAMES_MS = listOf(20f, 10f, 5f)
        private const val FINE_BANDS = 31
        /** Places within a fine band where the curve is read. */
        private const val POINTS = 5

        /** Ends an effect that outlived our process. Attaching to it again is what lets Android free it. */
        fun removeLeftover(session: Int) = try {
            DynamicsProcessing(0, session, null).run {
                enabled = false
                release()
            }
        } catch (e: RuntimeException) { // Most likely that player is gone too.
            Log.i(TAG, "Nothing left on session $session: $e")
        }

        /** This phone's equalizer, or null without one. */
        val bands by lazy { readBands() }

        /** Asks the phone about its equalizer; null when it has none that we can use. */
        private fun readBands(): EqBands? = try {
            val fx = Equalizer(0, 0)
            try {
                val (min, max) = fx.bandLevelRange.map { it / 100f }
                EqBands(List(fx.numberOfBands.toInt()) { fx.getCenterFreq(it.toShort()) / 1000f }, min, max)
                    .takeIf { it.hz.isNotEmpty() && min < max }
            } finally {
                fx.release()
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "No equalizer", e)
            null
        }
    }
}
