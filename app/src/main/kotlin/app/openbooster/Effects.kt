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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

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

    private var fineGains: List<List<Float>>? = null
    /** Everything that [fineGains] were made from, to skip the work when only the boost changes. */
    private var shapedFrom: List<Any>? = null
    private var limiting: Boolean? = null
    private var hasRanges = false
    /** Whether the phone's own virtualizer does anything, as far as it tells. */
    private var virtualizes = true
    /** How much we widen the sound ourselves, in percent. */
    private var wide = 0
    /** DynamicsProcessing doesn't work beside LoudnessEnhancer here. */
    private var toneRefused = false
    private var fineBands = emptyList<FineBand>()
    private var bassDb = 12
    private var hz = emptyList<Float>()

    /** Whether we use Android's separate equalizer or bass boost, and not only DynamicsProcessing. */
    val separateTone get() = active[Kind.EQUALIZER] is Equalizer || active[Kind.BASS] is BassBoost

    /** What isn't working. Anything the phone reports as failed must end up here. */
    val problems = sortedMapOf<Kind, Problem>()

    /** The effect that is boosting now, or null. */
    val engine: Engine?
        get() = when (active[Kind.BOOST]) {
            is LoudnessEnhancer -> Engine.LOUDNESS
            is DynamicsProcessing -> Engine.DYNAMICS
            else -> null
        }

    /** [bassDb] is how strong bass and sub-bass are at 100%. [hz] are the frequencies of the equalizer curve. */
    fun apply(wanted: Sound, engine: Engine, bassDb: Int, hz: List<Float>) {
        val sound = if (wanted.eqOn) wanted else Sound(boost = wanted.boost)
        this.bassDb = bassDb
        this.hz = hz
        // Effects work in the order they were made, so a new boost must come before the virtualizer.
        if (active[Kind.BOOST] == null) use(Kind.BOOST, true) { boost(sound, engine) }
        use(Kind.SURROUND, sound.surround > 0 && AudioEffect.EFFECT_TYPE_VIRTUALIZER in types) { surround(sound.surround) }
        wide = when {
            active[Kind.SURROUND] == null || !virtualizes -> sound.surround
            // On the global output, Android silences it without a word while a player has effects of its own.
            session == 0 -> sound.surround / 2
            else -> 0
        }
        // Without a virtualizer of the phone's own, ours does the job, so that is not a problem.
        if (problems[Kind.SURROUND] == Problem.FAILED) problems.remove(Kind.SURROUND)

        // Always on, even at 0 dB, so an unsupported phone is noticed straight away.
        use(Kind.BOOST, true) { boost(sound, engine) }
        // DynamicsProcessing does the rest as well. Beside LoudnessEnhancer it gets an effect of its
        // own. That matters because Android silently suspends global Equalizer, BassBoost and
        // LoudnessEnhancer effects while a music player has effects of its own.
        val separate = active[Kind.BOOST] !is DynamicsProcessing
        val shaped = sound.eq.any { it != 0f } || sound.bass > 0 || sound.subBass > 0 || wide > 0
        if (!toneRefused) use(Kind.EQUALIZER, separate && shaped) { useDynamics(sound.copy(boost = 0f), Kind.EQUALIZER) }
        if (problems[Kind.EQUALIZER] == Problem.FAILED) toneRefused = true
        if (!toneRefused) return drop(Kind.BASS)
        use(Kind.EQUALIZER, separate && sound.eq.any { it != 0f }) { equalize(sound.eq) }
        use(Kind.BASS, separate && sound.bass > 0) {
            val fx = active[Kind.BASS] as BassBoost? ?: BassBoost(0, session).also { keep(Kind.BASS, it) }
            fx.setStrength((sound.bass * 10 * bassDb / MAX_BASS_DB).toShort())
            check(fx.roundedStrength > 0) { "Strength ignored" }
        }
    }

    /** Turns everything off without forgetting it, to hear the original sound. */
    fun bypass(on: Boolean) {
        active.values.forEach { it.enabled = !on }
    }

    /**
     * Switches the virtualizer on where Android would leave it out. Android allows it only on
     * outputs that it knows to be headphones, which many Bluetooth ones are not, and decides again
     * each time something starts to play. This only works once the effect is running, so only
     * [judge] the result while something plays. Returns true when [apply] is needed again, because
     * the phone's virtualizer turned out to work or not.
     */
    @Suppress("DEPRECATION")
    fun wake(judge: Boolean): Boolean {
        val fx = active[Kind.SURROUND] as Virtualizer? ?: return false
        val works = try {
            if (!fx.enabled) return false
            fx.forceVirtualizationMode(Virtualizer.VIRTUALIZATION_MODE_BINAURAL) ||
                fx.forceVirtualizationMode(Virtualizer.VIRTUALIZATION_MODE_TRANSAURAL)
            fx.virtualizationMode != Virtualizer.VIRTUALIZATION_MODE_OFF
        } catch (e: RuntimeException) {
            Log.w(TAG, "Virtualizer mode refused", e)
            false
        }
        if (!judge || works == virtualizes) return false
        Log.i(TAG, "Virtualizer of the phone works on session $session: $works")
        virtualizes = works
        return true
    }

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
        useDynamics(sound, Kind.BOOST)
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
    private fun useDynamics(sound: Sound, kind: Kind) {
        // There is never more than one, so its state isn't kept per kind.
        val fx = active[kind] as DynamicsProcessing? ?: newDynamics().also {
            fineGains = null
            shapedFrom = null
            limiting = null
            keep(kind, it)
        }
        // It reacts to average loudness, so it needs this much room to keep short peaks from
        // crackling. Untouched sound skips it.
        val limits = sound.copy(boost = maxOf(0f, sound.boost)) != Sound(eqOn = sound.eqOn)
        if (limits != limiting) {
            if (hasRanges) RANGES.forEachIndexed { i, range -> fx.setMbcBandAllChannelsTo(i, range.held(limits)) }
            fx.setLimiterAllChannelsTo(DynamicsProcessing.Limiter(true, limits, 0, 1f, 60f, 50f, -7.5f, 0f))
        }
        limiting = limits
        fx.setInputGainAllChannelsTo(sound.boost)
        check(abs(fx.getInputGainByChannelIndex(0) - sound.boost) < 0.1f) { "Gain ignored" }

        val from = listOf(sound.copy(boost = 0f), wide, bassDb, hz)
        if (from == shapedFrom) return
        // Each band is a separate call to the audio server, so send only what changed.
        val both = fineGains(sound)
        val gains = listOf(both.mapIndexed { i, db -> db + widening(i) }, both.mapIndexed { i, db -> db - widening(i) })
        gains.forEachIndexed { channel, its ->
            its.forEachIndexed { i, gain ->
                if (fineGains?.get(channel)?.get(i) == gain) return@forEachIndexed
                fx.setPreEqBandByChannelIndex(channel, i, DynamicsProcessing.EqBand(true, fineBands[i].cutoff, gain))
                check(abs(fx.getPreEqBandByChannelIndex(channel, i).gain - gain) < 0.1f) { "Band $i ignored" }
            }
        }
        fineGains = gains
        shapedFrom = from
    }

    /**
     * Phones may change the setup without refusing it: a Pixel 10a turns 20 ms into 10 ms. So read
     * back what we really got, and ask for less if the equalizer or limiter didn't survive.
     */
    private fun newDynamics(): DynamicsProcessing {
        var failure: RuntimeException? = null
        for ((frameMs, ranges) in FRAMES_MS.map { it to true } + FRAMES_MS.map { it to false }) {
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, // the only one Android itself provides
                true, FINE_BANDS, // equalizer
                ranges, if (ranges) RANGES.size else 0, // holds back each range by itself
                false, 0, // second equalizer unused
                true, // limiter
            ).setPreferredFrameDuration(frameMs).build()
            try {
                val fx = DynamicsProcessing(0, session, config)
                val real = fx.config
                Log.i(TAG, "DynamicsProcessing asked $frameMs ms, got ${real.preferredFrameDuration} ms, " +
                    "bands ${real.preEqBandCount}/${real.mbcBandCount}/${real.postEqBandCount}, " +
                    "in use ${real.isPreEqInUse}/${real.isMbcInUse}/${real.isPostEqInUse}, limiter ${real.isLimiterInUse}")
                if (real.isPreEqInUse && real.preEqBandCount == FINE_BANDS && real.isLimiterInUse &&
                    real.isMbcInUse == ranges && (!ranges || real.mbcBandCount == RANGES.size) && !real.isPostEqInUse
                ) {
                    hasRanges = ranges
                    fineBands = fineBands(real.preferredFrameDuration)
                    subScale = subScale()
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

    /**
     * Spreads the sound without a virtualizer: neighbouring ranges lean to opposite sides. Low
     * notes stay in the middle, where they belong. Voices lean less, or they would seem far away.
     */
    private fun widening(band: Int) =
        fineBands[band].run { WIDE_EDGES_HZ.count { it < sqrt(low * high) } }.let { range ->
            if (range == 0) 0f else WIDE_DB[range - 1] * wide / 100f * if (range % 2 == 0) 1 else -1
        }

    /**
     * A range of the sound that is held back when it gets too loud, up to [end] Hz. The limiter works on
     * everything at once, so without this a strong bass would press down the voices and make them muffled.
     */
    private class Range(val end: Float, val attack: Float, val release: Float, val threshold: Float) {
        fun held(on: Boolean) = DynamicsProcessing.MbcBand(on, end, attack, release, HOLD_RATIO, threshold, 6f, -90f, 1f, 0f, 0f)
    }

    private class FineBand(val low: Float, val high: Float, val cutoff: Float) {
        /** Places within it where curves are read. */
        fun points() = List(POINTS) { low * (high / low).pow((it + 0.5f) / POINTS) }
    }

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

    private var subScale = 1f

    private fun subShape(band: FineBand) = band.points().sumOf { 1.0 / (1 + (it / SUB_BASS_HZ).pow(6)) }.toFloat() / POINTS

    /**
     * A deep note always lands on several steps at once, and most of those aren't lifted, so it
     * would come out weaker than chosen: 8.5 instead of 12 dB with 10 ms frames. Finds how much more to ask for.
     */
    private fun subScale(): Float {
        val shapes = fineBands.map(::subShape)
        val step = fineBands[0].high * 2 // The first band reaches half a step.
        fun result(scale: Float): Float {
            val lift = shapes.take(NEAR).mapIndexed { k, shape ->
                val x = SUB_TEST_HZ / step
                // How strongly the note reaches step k, given the sine-shaped window that Android uses.
                fun reach(d: Float): Double {
                    val below = 1 - 4 * d * d
                    val w = if (abs(below) < 1e-4f) PI / 4 else cos(PI * d) / below
                    return w * w * 8 / (PI * PI)
                }
                val weight = if (k == 0) reach(x) else reach(x - k) + reach(x + k)
                weight * (10.0.pow(shape * scale * TEST_DB / 20.0) - 1)
            }.sum()
            return (20 * log10(1 + lift)).toFloat()
        }
        return generateSequence(1f) { it + 0.05f }.takeWhile { it <= 2f }.firstOrNull { result(it) >= TEST_DB } ?: 2f
    }

    /** The equalizer curve and the bass boosts together, averaged over each fine band. */
    private fun fineGains(sound: Sound): List<Float> {
        val curve = hz.zip(sound.eq).takeIf { hz.isNotEmpty() && hz.size == sound.eq.size } ?: listOf(1000f to 0f)
        return fineBands.map { band ->
            val at = band.points()
            val eq = Eq.interpolate(curve, at)
            at.indices.sumOf { i ->
                eq[i].toDouble() + bassDb * sound.bass / 100f / (1 + (at[i] / BASS_HZ).pow(4))
            }.toFloat() / POINTS + bassDb * sound.subBass / 100f * subScale * subShape(band)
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

    /** [wake] makes it heard, once it is enabled. */
    @Suppress("DEPRECATION") // Spatializer, the replacement, can't process other apps' audio.
    private fun surround(percent: Int) {
        val fx = active[Kind.SURROUND] as Virtualizer? ?: Virtualizer(0, session).also { keep(Kind.SURROUND, it) }
        fx.setStrength((percent * 10).toShort())
        check(fx.roundedStrength > 0) { "Strength ignored" }
    }

    companion object {
        private const val TAG = "OpenBooster"
        const val MAX_BASS_DB = 24
        private const val BASS_HZ = 120f
        private const val SUB_BASS_HZ = 55f
        /** The note at which sub-bass gives exactly what was chosen. */
        private const val SUB_TEST_HZ = 40f
        private const val TEST_DB = 12f
        /** Steps that a deep note can reach. */
        private const val NEAR = 6
        /** Uneven, so that notes an octave apart don't all lean the same way. */
        private val WIDE_EDGES_HZ = listOf(300f, 560f, 900f, 1500f, 2400f, 3700f, 5600f, 8500f, 12500f)
        /** How far each range from there on leans at 100%. */
        private val WIDE_DB = listOf(5f, 3f, 2.5f, 2.5f, 3f, 6f, 7.5f, 7.5f, 7.5f)

        private val types by lazy {
            try {
                AudioEffect.queryEffects().map { it.type }.toSet()
            } catch (e: RuntimeException) {
                emptySet()
            }
        }

        /** Why this phone can't do an effect, as a text to show, or null when it can. */
        fun missing(kind: Kind): Int? = when {
            kind == Kind.EQUALIZER -> R.string.eq_missing.takeIf { bands == null }
            AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING in types -> null // It can do them all.
            kind == Kind.SURROUND && AudioEffect.EFFECT_TYPE_VIRTUALIZER !in types -> R.string.no_surround
            kind == Kind.BASS && AudioEffect.EFFECT_TYPE_BASS_BOOST !in types -> R.string.no_bass
            else -> null
        }

        /** Sub-bass has no effect of its own in Android. */
        fun subBassMissing() = R.string.no_sub_bass.takeIf { AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING !in types }

        /** Longer frames separate low notes better but delay the sound more. */
        private val FRAMES_MS = listOf(20f, 10f, 5f)
        private const val FINE_BANDS = 31
        /** Together they stay just below the limiter. Deep notes need slower changes, or they crackle. */
        private val RANGES = listOf(Range(160f, 8f, 120f, -9f), Range(800f, 6f, 100f, -13f), Range(3200f, 4f, 80f, -13f), Range(20000f, 2f, 60f, -13f))
        private const val HOLD_RATIO = 6f
        private const val LEFTOVER_TRIES = 3
        /** Places within a fine band where the curve is read. */
        private const val POINTS = 5

        /**
         * Ends an effect that outlived our process, by attaching to it again. Android still counts it
         * as enabled then, although it has just forgotten it: the first try fails on that and puts it
         * right, so the next one works. Returns false if nothing could be attached.
         */
        fun removeLeftover(session: Int): Boolean {
            repeat(LEFTOVER_TRIES) {
                try {
                    val fx = DynamicsProcessing(0, session, null)
                    try {
                        fx.setInputGainAllChannelsTo(0f)
                        fx.enabled = true // Android ignores switching off what this new connection never switched on.
                        fx.enabled = false
                    } finally {
                        fx.release()
                    }
                    return true
                } catch (e: RuntimeException) { // Or that player is gone too.
                    Log.i(TAG, "Leftover on session $session: $e")
                }
            }
            return false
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
